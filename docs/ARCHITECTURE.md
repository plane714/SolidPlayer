# SolidPlayer 架构设计文档

> Android 纯本地番剧播放器 —— 自动发现本地视频文件，识别番剧集数，从弹弹play 开放弹幕网络拉取并渲染弹幕。
>
> 文档版本：v2.1（现行基线核对版）｜ 对应代码版本：`0.5.28`（`versionCode = 39`）｜ 最后更新：2026-12-10
> 关联文档：[`DESIGN_SPEC.md`](./DESIGN_SPEC.md)（UI 规范）｜ [`DEVELOPMENT.md`](./DEVELOPMENT.md)（构建与避坑）｜ [`MAINTENANCE.md`](./MAINTENANCE.md)（长期维护规划）｜ [`CHANGELOG.md`](./CHANGELOG.md)（版本记录）

---

## 1. 项目概述

### 1.1 定位与目标

SolidPlayer 是一款**纯本地**的 Android 番剧与视频播放器（不提供在线片源、无账号体系、不上传视频）。核心链路为：

1. **自动发现**：扫描本地存储中的视频文件，按所在目录聚合成「文件夹」，支持全库本地搜索、置顶与拖拽排序。
2. **智能识别**：通过文件前 16MB MD5 哈希 + 文件名规则解析，识别「哪部番剧的第几集」，获取 `episodeId`。
3. **弹幕拉取与节流**：以 `episodeId` 从弹弹play 拉取弹幕并分级缓存，辅以六道节流闸门避免无效请求与 429 限流。
4. **同步渲染与沉浸播放**：使用自研位图化 Canvas 引擎，按播放时钟严格同步渲染弹幕，同时保持普通本地视频的零阻塞播放体验。

### 1.2 核心不变量

整个架构围绕一条核心不变量展开：

> **一个视频文件最多对应一个 `episodeId`；`episodeId` 是「识别线」与「弹幕线」之间唯一的耦合点。**

```text
本地视频 ──[识别线：前 16MB MD5 + 文件名解析]──> episodeId ──[弹幕线：拉取 + 缓存 + 渲染]──> 画面内弹幕
                                                   ▲
                                             唯一的耦合点
```

由此推导出两条硬约束：

- **约束 A（引擎解耦）**：`:core:danmaku` 不依赖 `:core:player` 或 Compose，只依赖自身定义的 `PlayerClock`（位置、倍速、状态）与视频画面尺寸。
- **约束 B（结果持久化）**：`episodeId` 与识别状态机（`MatchState`）持久化在 Room 中；同一个未改动文件二次打开时不重复联网识别。

---

## 2. 技术选型

| 维度 | 现行选型与版本 | 说明 |
|---|---|---|
| 语言 | Kotlin `2.2.10` | 由 AGP 9.4.1 内置 KGP 提供（禁止再应用 `org.jetbrains.kotlin.android`） |
| 构建基线 | Gradle `9.6.0` / AGP `9.4.1` / KSP `2.3.12` | `compileSdk = 37`、`targetSdk = 37`、`minSdk = 24`、`jvmTarget = 17` |
| UI | Jetpack Compose（BOM `2026.09.00`）+ Material 3 `1.4.0` | 100% Compose，遵循 M3 & M3E 规范（见 [`DESIGN_SPEC.md`](./DESIGN_SPEC.md)） |
| 播放内核 | Media3 / ExoPlayer `1.11.1`（单核）+ `media3-ui-compose` + `media3-session` | Compose 原生 `PlayerSurface` / `PresentationState`；提供系统媒体通知与控制中心控件 |
| 弹幕渲染 | 自研位图化 Canvas 引擎 | `SurfaceView` 叠加 + 硬件加速 + 文字位图 LRU 缓存 |
| 网络 | Retrofit `3.0.0` + OkHttp `5.5.0` + Okio `3.18.2` + kotlinx.serialization `1.11.0` | 签名拦截器 + 全局 429 熔断器 + Single-Flight |
| 数据库 | Room `2.8.5`（当前 Schema **v4**） | `exportSchema = true`，`core/data/schemas/` 纳入版本管理 |
| 配置与凭据 | DataStore Preferences `1.2.1` | 凭据、弹幕/字幕/主题偏好、置顶与目录顺序；`@Volatile` 快照供同步首帧/拦截器读取 |
| 依赖注入 | Hilt `2.60.1` + `hilt-navigation-compose 1.4.0` | 统一装配单向依赖 |
| 异步与后台 | Coroutines `1.11.0` + Flow + `@ApplicationScope` | **不引入 WorkManager**（离线构建基线约束；长驻识别由 `LibraryIdentifyCoordinator` 托管） |
| 凭据交付 | **用户手动填入并持久化于 DataStore** | `AppId` / `AppSecret` 绝不打包进 APK |

---

## 3. 工程结构与模块划分

### 3.1 Gradle 模块（4 模块单向依赖）

当前保持精简的 4 模块结构（详见 `settings.gradle.kts`）：

```text
solidplayer/
├── app/                 # :app          Compose UI、导航、主题、ViewModel、Hilt 入口、MediaSession
└── core/
    ├── data/            # :core:data    网络/签名/熔断、凭据、哈希、文件名解析、扫描、Room、DataStore、Repository
    ├── player/          # :core:player  Media3 ExoPlayer 封装、Media3PlayerClock
    └── danmaku/         # :core:danmaku 弹幕模型、p 字段解析、过滤、轨道分配、位图化渲染器、DanmakuView
```

### 3.2 分层与依赖规则

```text
:app  ──┬──> :core:data   ──> :core:danmaku
        ├──> :core:player ──> :core:danmaku
        └──> :core:danmaku
```

- **单向向下，禁止反向依赖**。
- `:core:danmaku` 是纯弹幕逻辑与渲染模块，**不依赖** `:core:player`、`:core:data` 或 Jetpack Compose，仅通过 `PlayerClock` 接口与播放内核交互。
- UI 层不直接发起网络请求，不直接操作 DAO 或读取原始凭据。

### 3.3 核心包结构

```text
com.solidplayer
├── MainActivity.kt / SolidPlayerApplication.kt
├── ui/
│   ├── common/          # EmptyStateView / ExpressiveGroupedList / ExpressiveBannerCard / UiText / VideoThumbnails / ThumbnailCacheStore
│   ├── library/         # FolderListScreen+VM / FolderDetailScreen+VM / FolderReorderState / IdentifyDialogs / ManualSearchDialog / LibraryDialog
│   ├── navigation/      # AppNav（NavHost、push/pop 与预测性返回转场）
│   ├── permission/      # StorageAccess（分级存储权限引导）
│   ├── player/          # PlayerScreen+VM / PlaybackMediaSession / PlaybackActionReceiver
│   ├── settings/        # SettingsScreen+VM（外观、弹幕、字幕、凭据、缓存）
│   └── theme/           # Color / Motion / Shape / Type / Theme（M3 + M3E）
├── core.player/         # SolidPlayer / Media3PlayerClock
├── core.danmaku/        # DanmakuEngine / PlayerClock / model/ / parser/ / filter/ / track/ / render/
└── core.data/
    ├── credential/      # DandanplayCredentials / DandanplayCredentialStore / DandanplayCredentialRepository
    ├── db/              # SolidPlayerDatabase(v4) / Entities / Daos / Migrations / Projections / EpisodeOrder
    ├── di/              # DataModule / Qualifiers（@ApplicationScope / @IoDispatcher / @BareClient）
    ├── hash/            # FileHashCalculator
    ├── media/           # MediaProbe
    ├── network/         # DandanplayApi / DandanplaySigner / DandanplaySignInterceptor / DandanplayRateLimiter / RetryPolicy / SingleFlight / ApiCall / ApiResult / dto/
    ├── parser/          # FileNameParser / ParsedFileName
    ├── preference/      # DanmakuPreferenceStore+Codec / SubtitlePreferenceStore+Codec / ThemePreferenceStore
    ├── repository/      # VideoLibraryRepository / MediaRepository / MatchRepository / DanmakuRepository / DanmakuCacheStore / DanmakuCacheJanitor / DanmakuEligibilityClassifier / BatchIdentifyPlanner / LibraryIdentifyCoordinator / MatchCandidateCache / MatchShift / PinnedFolderStore+Codec
    └── scanner/         # VideoScanner / DiskVideoScanner / MediaStoreVideoScanner / StorageRoots / VideoExtensions / VideoFolders
```

> 说明：早期 P0/P1 遗留的 SAF 目录管理类（`LibraryFolder` / `LibraryFolderStore` / `MediaScanner`）已不再被主流程调用，纳入 [`MAINTENANCE.md`](./MAINTENANCE.md) 清理清单。

---

## 4. 弹弹play 开放平台接入

### 4.1 接口清单

基地址：`https://api.dandanplay.net`（定义于 `DandanplayApi.kt`）

| 用途 | 接口 | 说明 |
|---|---|---|
| 单文件识别 | `POST /api/v2/match` | 固定 `matchMode = "hashAndFileName"` |
| 批量识别 | `POST /api/v2/match/batch` | **单批上限 `32`**（`DandanplayApi.BATCH_LIMIT`） |
| 手动搜索剧集 | `GET /api/v2/search/episodes` | `anime`、`episode`、`v2=true` |
| 番剧详情 | `GET /api/v2/bangumi/{bangumiId}` | 含剧集列表与连载状态 |
| 拉取弹幕 | `GET /api/v2/comment/{episodeId}` | 固定 `withRelated=true`，返回 302 跳转加速节点 |
| 凭据探针 | `GET /api/v2/bangumi/shin` | 轻量免登录接口，用于设置页「测试连接」 |

> ⚠️ v2 中不存在 `/api/v2/related` 和 `/api/v2/extcomment`，第三方弹幕已全部并入 `withRelated=true`。

### 4.2 文件识别 `POST /api/v2/match`

- **请求字段**：`fileName`（含扩展名、不含路径）、`fileHash`（前 16MB 小写 32 位 MD5）、`fileSize`（总字节数）、`videoDuration`（时长秒数）、`matchMode = "hashAndFileName"`。
- **自动绑定唯一判据（`MatchOutcome.autoBind`）**：
  - `isMatched == true` 且返回唯一有效结果 → 自动绑定，写入 `media_file`（`matchState = matched`）。
  - 返回多候选（`matches.size > 1`）→ **不猜**，写入 `matchState = ambiguous`，同时将候选列表存入内存 LRU 缓存（`MatchCandidateCache`），供用户在详情页或播放页侧边栏 0 请求直选。
  - 返回 0 候选 → 写入 `matchState = not_found` + `matchCheckedAt = now`（7 天负缓存冷却），用户随时可手动搜索或强制重识。
  - 请求失败 → 不覆盖已有绑定，不阻塞播放。

### 4.3 拉取弹幕 `GET /api/v2/comment/{episodeId}`

- 固定 `withRelated = true`，OkHttp 必须开启 `followRedirects(true)` 与 `followSslRedirects(true)` 以跟随 302 重定向。
- 响应 `CommentResponseV2 { count, comments: [{ cid, p, m }] }`。
- **`p` 字段格式**（与 B 站 XML 不同）：`"出现时间(秒),模式,颜色(R*65536+G*256+B),用户ID"`，其中模式 `1 = SCROLL`、`4 = BOTTOM`、`5 = TOP`。

### 4.4 鉴权与签名

所有指向 `api.dandanplay.net` 的请求均附加三个请求头：`X-AppId`、`X-Timestamp`（Unix 秒）、`X-Signature`。

```text
Signature = Base64( SHA256( AppId + Timestamp + Path + AppSecret ) )
```

三个关键约束：
1. **`Path` 使用 `request.url.encodedPath`**，绝不含域名与查询参数。
2. **仅对 `api.dandanplay.net` 签名**：`DandanplaySignInterceptor` 检查 `request.url.host`，302 跳转后的弹幕加速域名不附带签名头。
3. **纯 JVM 可测**：`DandanplaySigner` 使用 Okio `ByteString.base64()`（不用 `android.util.Base64`），确保签名算法可直接跑 JVM 单元测试（`DandanplaySignerTest`）。

### 4.5 凭据配置（AppId / AppSecret）

- **唯一读写出口**：`DandanplayCredentialStore`（DataStore Preferences + `@Volatile` 内存缓存 + `@ApplicationScope` 预热收集 Flow）。
- **禁止在拦截器内阻塞读盘**：`DandanplaySignInterceptor` 同步读取 `credentialStore.current()`，未配置时抛 `MissingCredentialException`，由 `ApiCall` 统一转为友好 `ApiResult.Failure`。
- **测试连接**：`DandanplayCredentialRepository.verify()` 使用 `@BareClient`（不挂签名拦截器的裸 `OkHttpClient`）手动签名访问 `/api/v2/bangumi/shin`，从而支持在保存前校验用户输入。
- **降级原则**：凭据未配置时，本地扫描、文件夹浏览、搜索、本地播放与字幕完全可用，仅阻断识别与在线弹幕拉取，并在首页顶部展示可点击引导卡片。

---

## 5. 文件哈希计算

- **算法**：流式读取文件**前 16MB**（`16 * 1024 * 1024` 字节，小于 16MB 则读到 EOF）计算 MD5，输出 32 位小写十六进制（`FileHashCalculator.kt`）。
- **流式读取**：经 `ContentResolver.openInputStream(uri)` 按 64KB 缓冲分块读取，兼容 `content://` 与 `file://`，杜绝 OOM。
- **指纹缓存与合并探测**：`MediaRepository.fingerprint()` 以 `(uri, sizeBytes, lastModified)` 三元组校验数据库已有 `fileHash`；未命中时一次性完成前 16MB MD5 计算与 `MediaProbe.durationSeconds()` 时长探测并落库，避免重复重 I/O。

---

## 6. 文件名解析规则引擎

位于 `core/data/parser/FileNameParser.kt`，用于哈希未命中时的本地预处理及手动搜索默认关键词：

1. **预处理**：去扩展名 → 剥离方括号/圆括号内的画质（`1080p`/`4K`）、编码（`x264`/`HEVC`/`10bit`）、片源（`BDRip`/`WEB-DL`）、音频（`FLAC`/`AAC`）、字幕语言（`CHS`/`BIG5`/`JPSC`）、容器（`MKV`/`MP4`）等噪声词表。
2. **有序集数提取规则（命中即停）**：`S02E07` 季集标记 → `第07话/集` 中文话数 → `][07][` 方括号集数 → 分隔符集数 → 结尾纯数字 → 剧场版/OVA 无集数。
3. **特殊形态**：保留 `C1`/`S1`/`O1` 等字符串集数；剥离 `v2`/`v3` 修订后缀；忽略大于 999 的数字（防止将年份/分辨率误判为集数）。
4. **输出**：`ParsedFileName(raw, title, season, episode, confidence)`，由 `FileNameParserTest` 持续回归。

---

## 7. 数据库设计与偏好存储

### 7.1 Room 数据库（当前 Schema v4）

`SolidPlayerDatabase`（`solidplayer.db`，`exportSchema = true`，schema JSON 存于 `core/data/schemas/`）包含 5 张表，实体类 `Entities.kt` 为唯一事实来源：

| 表名 | 职责 | 关键字段与索引 |
|---|---|---|
| `media_file` | 核心视频元数据与识别绑定 | `UNIQUE(uri)`；索引：`fileHash`、`episodeId`、`documentId`、`folderPath`；含 `folderPath` / `folderName` / `dateAdded` / `subtitleFormats` / `source` / `lastSeenAt`（v2）、`lastViewedAt`（v3）、`matchState` / `matchCheckedAt`（v4） |
| `anime` | 识别关联的番剧元数据 | `animeId`（PK）、`title`、`type`、`imageUrl`、`rating`、`isOnAir`、`updatedAt` |
| `episode` | 剧集元数据 | `episodeId`（PK）、`animeId`（FK `CASCADE`）、`episodeTitle`、`episodeNumber`、`airDate` |
| `danmaku_cache` | 弹幕文件缓存索引（原文不入库） | `episodeId`（PK）、`count`、`filePath`（指向 `filesDir/danmaku/<id>.json`）、`fetchedAt`、`etag` |
| `play_history` | 播放进度与每集弹幕时轴偏移 | `mediaFileId`（PK/FK `CASCADE`）、`positionMs`、`durationMs`、`danmakuOffsetMs`、`updatedAt` |

**版本迁移链（严禁破坏性重建）**：
- `MIGRATION_1_2`：新增自动发现目录与时间列（`folderPath`、`folderName`、`dateAdded`、`subtitleFormats`、`source`、`lastSeenAt`）及 `folderPath` 索引。
- `MIGRATION_2_3`：新增 `lastViewedAt INTEGER NOT NULL DEFAULT 0`，实现 NEW 角标「点开即消」。
- `MIGRATION_3_4`：新增 `matchState TEXT NOT NULL DEFAULT 'pending'` 与 `matchCheckedAt INTEGER NOT NULL DEFAULT 0`，并将已有 `episodeId` 的存量行迁移为 `matched`。

**三项数据口径不变量**：
- **NEW 判定唯一口径**：`MediaFileEntity.isNew(newSince)` —— `lastViewedAt == 0L && dateAdded >= newSince`（7 天窗口），DAO 聚合 SQL 必须与其逐字一致（`NewBadgeTest` 守护）。
- **手动绑定保护**：`matchType = 'manual'` 优先级最高，重扫与「重新识别」SQL 层均禁止覆盖。
- **集数排序唯一口径**：同一番剧的连播与展示排序统一走 `db/EpisodeOrder.kt`。

### 7.2 DataStore 偏好分工（零 Migration）

全部非内容绑定的全局偏好统一落于 `solidplayer_settings` DataStore（读取侧做范围钳位与缺 key 默认回落）：

| Store | 管理的配置 |
|---|---|
| `DandanplayCredentialStore` | `dandanplay_app_id`、`dandanplay_app_secret`（带 `@Volatile` 缓存） |
| `DanmakuPreferenceStore` | 开关、不透明度（0–100%，默认 100%）、字号缩放（50–200%，默认 100%）、滚动时长（3–12s，默认 8s）、描边宽度（0–3dp，默认 1.3dp）、显示区域（10–100%，默认 100%）、屏蔽词、`autoIdentifyMode`（`ON_PLAY` / `MANUAL_ONLY`）、`skipNonAnimeAutoIdentify` |
| `SubtitlePreferenceStore` | 字幕字号（12–40sp，默认 22sp）、描边开关、ASS 原生特效开关、默认字幕语言（`SubtitleLanguage` 别名表，默认简体中文） |
| `PlaybackPreferenceStore` | `hdrBoostDisabled`（抑制 HDR 视频触发的屏幕峰值亮度增亮，默认关闭） |
| `ThemePreferenceStore` | `ThemeMode`（跟随系统 / 浅色 / 深色）、动态取色开关（带 `@Volatile` 首帧快照） |
| `PinnedFolderStore` | 拆分双 key：`pinned_folders`（图钉，上限 50，仅长按菜单改）与 `folder_order`（显式顺序，上限 400，拖拽与置顶改）；`effectiveOrder()` 在顺序为空时兼容回落到图钉列表 |

---

## 8. 自研弹幕引擎设计

### 8.1 数据模型

- `DanmakuMode`：`SCROLL`、`TOP`、`BOTTOM`。
- `DanmakuItem(timeMs, mode, color, text, textWidth)`：不可变条目，其中 `textWidth` 懒测量缓存。
- `DanmakuTimeline(items)`：按 `timeMs` 升序排列的不可变时间轴，解析期即完成屏蔽词过滤（`DanmakuFilter`）。

### 8.2 `p` 字段解析

`PFieldParser` 容错解析 `"时间(秒),模式,颜色,用户ID"`：单条脏数据跳过而不中断整集；默认颜色为纯白 `0xFFFFFF`。颜色绘制必须通过 `DanmakuColor.withAlpha(rgb, alpha)` 一次合成 32 位 ARGB。

### 8.3 时钟抽象 `PlayerClock`

弹幕引擎唯一的时钟来源是 `player.currentPosition`（经 `Media3PlayerClock` 转发），**严禁自建 `Handler`/`Timer` 积分计时**，杜绝长时间播放累计漂移。

### 8.4 轨道分配与显示区域

- 轨道分配器 `TrackAllocator` 接收**显示区域高度** `config.displayAreaHeightPx(videoRectHeight)`，而非整屏高度。
- 行高计算：`trackHeightPx = max(textSizePx, fontMetricsLineHeight) + textSizePx * (2 / 25)`。
- 滚动弹幕校验尾随防追尾条件；顶部/底部弹幕分别自显示区域顶/底边缘起独占轨道（默认 4s）；无空闲轨道时直接丢弃避免叠字。
- `updateLayout` 返回「轨道数是否变化」，仅在轨道数真变或字号变化时重置轨道占用。

### 8.5 位图化渲染循环与默认样式（0.5.19 现行规格）

- **画面内裁剪**：视频 Surface 真实显示矩形同步给 `DanmakuView`，弹幕字号、轨道、滚速与裁剪全部约束在视频画面矩形内，竖屏播放横屏片时弹幕不越界至黑边。
- **文字位图化（消除半透明重影）**：先将每条弹幕的「不透明纯黑描边 + 不透明填充」光栅化到 LRU `Bitmap` 缓存（`glyphCache`），绘制时由 `bitmapPaint` 整体乘以用户不透明度，彻底避免笔画交叉与描边二次合成接缝，同时省去每帧文字光栅化与拖透明度滑杆时的缓存失效。
- **渲染循环铁律与按需调度**：活跃弹幕使用对象池 + 交换删除（零分配）；位置由 `x = W - v × (now - startMs)` 直接推导（出场锁定速度 `v`，中途调速不跳变）。通过 `DanmakuFrameScheduler` 实现按需 VSync 启停、暂停/关闭/空轴停机并置 `View.GONE`、空档按倍速精确休眠、高刷屏 60fps 节流（Android 15+ 附带 `requestedFrameRate` 提示）及 `rasterCanvas` / `fontMetrics` 复用。
- **现行默认样式（0.5.19）**：
  - 字体：系统无衬线常规黑体（`Typeface.SANS_SERIF`，非粗体）
  - 字号：`画面短边 × (25 / 540) × textScale`（540p 下 25px 等比自适应，滑杆全区间线性）
  - 行间距：`2 / 25 × 字号`（25px 配 2px 等比缩放）
  - 描边：默认 `1.3dp`（随字号等比缩放，重墨约 1px 可见外边框，0 = 纯实心）
  - 不透明度：默认 `100%`；滚动时长：默认 `8s`；颜色：默认纯白 `RGB(255, 255, 255)`

### 8.6 同步重置时机

| 事件 | 是否重置活跃弹幕 | 说明 |
|---|---|---|
| Seek / 快进快退 / 切集 | **重置** | `onPositionDiscontinuity` 清空活跃集合并二分重定位游标 |
| 画面尺寸变化（旋屏 / 比例变化） | **重置** | 重新计算字号与轨道布局 |
| 时轴偏移调整 / 切换弹幕时间轴 | **重置** | `effectiveTime = positionMs - offsetMs`，写入 `play_history.danmakuOffsetMs` |
| 暂停 / 恢复 / 倍速切换 | **不重置** | 位置由 `PlayerClock.positionMs` 直接推导，保持画面弹幕原地停顿或平滑变速 |

---

## 9. 核心业务与播放交互架构

### 9.1 播放页全链路（`PlayerScreen` / `PlayerViewModel`）

1. **首帧呈现与防拉伸（Media3 Compose）**：
   - 使用 `media3-ui-compose` 的 `PlayerSurface(SURFACE_TYPE_SURFACE_VIEW)` + `rememberPresentationState(keepContentOnReset = false)` + `resizeWithContentScale(ContentScale.Fit)`；视频真实显示尺寸（含 SAR 与旋转）及首帧遮罩时机统一由官方 `PresentationState` 管理，Android 14+ 自动接入 `SurfaceSyncGroup` 同步 Surface 尺寸与 Compose 帧绘制。
   - 在首帧渲染完成且 `videoSizeDp` 就位前，用黑底 + 转圈遮罩盖住画布，就绪后 200ms 平滑淡出；纯音频自动隐藏转圈，解码失败保持黑底并展示可读错误页。
   - 独立 `SubtitleView` 与 `PlayerSurface` 共用同一块按视频比例缩放后的画框 `Box`（通过 `Player.Listener.onCues` 喂入字幕）；`DanmakuView` 通过 `onGloballyPositioned` 同步同一视频画框矩形。
2. **手势与控件**：
   - 单击切控制栏显隐（3.5s 自动隐藏）、双击暂停/播放、长按 3 倍速、横滑调进度（满屏 ≈ 90s）、左半屏安全区上下滑调亮度统一在同一个 `awaitEachGesture` 内判定；侧边设置面板打开时停用画面手势层。
   - 进度轮询仅在控制栏可见且播放态运行（隐藏/暂停期间零唤醒），时间文案按秒重组、进度条在 `Canvas` 绘制阶段零重组读取；侧边面板提供「播放与省电」卡片（实时显示硬解/软解、编码、分辨率、帧率、HDR 与匹配刷新率）及「抑制 HDR 峰值增亮」开关；正常播放且未交互时由 `DisplayRefreshRatePolicy` 无感匹配低功耗窗口刷新率（LTPO 24/48/60Hz，弹幕开启对齐 60Hz）；同时通过 `PlaybackYieldGate` 在播片期间暂缓后台批量识别，未匹配视频延迟 1.5s 起播识别并复用播放器已知 `durationMs`。
   - 底部控制栏支持原地「下一集」换源（`switchEpisode()`）、倍速/字幕菜单（勾选态）、右下角两态全屏按钮（`FOLLOW` ↔ `LANDSCAPE`；其中 `FOLLOW` 使用 `SCREEN_ORIENTATION_UNSPECIFIED`，严格尊重系统旋转锁定）。
   - 横屏播放时右侧控制区提供截图入口（`PlayerScreenshot` / `PlayerScreenshotOverlay`）：通过 `PixelCopy` 抓取当前 `SurfaceView` 视频帧并按视频画框坐标叠加合成普通/ASS 字幕与 `DanmakuView` 弹幕，保存至系统相册 `Pictures/SolidPlayer`（API 29+ 走 `MediaStore`，API 24–28 写公共目录并同步扫描/备援 `FileProvider`），在按钮左侧弹出缩略图（未点击 3s 后或从大图预览返回后自动消失）并支持点击全屏查看大图、调用系统分享（`ACTION_SEND`）或删除图片。
3. **返回交互与全应用视差转场（参照 NextPlayer）**：
   - `AndroidManifest.xml` 显式启用 `enableOnBackInvokedCallback="true"`，`AppNav` 保留 `NavHostController` / `ComposeNavigator` / `LocalOwnersProvider` 体系并由 `PredictiveBackHandler` + `NavTransitionMath` 驱动统一视差滑屏（仅在 `graphicsLayer` 与 `drawWithCache` 阶段读取状态，动画/拖动零重组）：前进 `320ms`（`CubicBezierEasing(0.3f, 0.7f, 0.5f, 1f)`）从右侧滑入、旧页向左视差退出 `30%` 并线性叠加 `0.5f` 黑色遮罩；返回 `360ms`（`CubicBezierEasing(0.3f, 0.3f, 0.3f, 1f)`）向右滑出、底层页从 `-30%` 归位并褪去遮罩；预测性返回拖动阶段基于真实指尖向内横移 `|touchX - initialTouchX| / 屏宽` 实现 1:1 跟手进度，并无论从左边缘还是右边缘起手均严格沿进入反方向水平滑出（底层 `-25%` 视差 + 线性淡出遮罩，无有效触点位移时温和回落到 `0.4f * progress`），松手无缝续接退场、取消按 `160ms–360ms` 平滑滑回；普通 Compose 路由在滑动期间按屏幕物理圆角（API 31+）裁剪顶层页，播放页（`Routes.PLAYER`）全程保持无过冲纯横向位移且不裁剪圆角/不加缩放或透明度，守住 `SurfaceView` 不穿透不变量，返回后借助 `SaveableStateHolder` 自动恢复滚动与顶栏折叠状态。
   - 播放页内部 `BackHandler` 优先级：收起弹幕设置面板 → 退出横屏全屏 → 返回上一页（控制栏不拦截，下拉菜单由 Compose Popup 自行响应返回）。
4. **系统媒体控件与生命周期（0.5.7）**：
   - `PlaybackMediaSession` 挂载 `MediaSession` 与媒体通知（快退 15s / 播放暂停 / 快进 15s，经 `PlaybackActionReceiver` 回传）；Android 13+ 首次进入播放页时请求 `POST_NOTIFICATIONS`。
   - `ON_STOP`（退后台 / 熄屏）自动暂停并保存播放进度，回到前台不自动恢复出声。
5. **字幕层**：
   - 复用 Media3 `SubtitleView`，同时关闭内嵌样式与内嵌字号覆盖、透明背景，按 `SubtitlePreferenceStore` 应用 sp 字号、描边开关与默认语言匹配（`SubtitleLanguage` 别名表）。

### 9.2 媒体库自动发现与文件夹交互

1. **双源全机扫描**：`VideoScanner` 合并 `DiskVideoScanner`（文件系统遍历）与 `MediaStoreVideoScanner`（系统媒体库索引），按绝对路径对齐，顺带采集同目录旁挂字幕格式与 `dateAdded`。
2. **扫描闸门与纯本地原则**：冷启动通过进程级单例 `VideoLibraryRepository.claimAutoScan()` 自动扫描一次，后续由双页下拉刷新手动触发。**扫描是纯本地动作，绝不顺带发起网络识别**。
3. **全库本地搜索（0.5.20）**：首页进入搜索态时才订阅全库视频 Flow（退出即释放），在 `Dispatchers.Default` 上按多关键词 AND 规则（文件名 / 目录名 / 作品名 / 剧集名）过滤并按相关度排序，点击直达播放页。
4. **置顶区块与自研拖拽排序**：置顶（图钉）项永远构成顶部不可越过区块，置顶项本身不可拖拽；普通文件夹支持长按拖拽排序与边缘自动滚动。手势由自研 `awaitPressIntent`（一次判定 Tap / Hold / Cancelled）与 `dragUntilUp` 驱动，遵循「所见即所存」不变量。
5. **删除原文件（安全顺序）**：`VideoLibraryRepository.deleteOriginalFile()` 仅在二次确认后执行——先 `ContentResolver.delete` 清 MediaStore 索引，再以绝对路径 `File.delete` 兜底，**确认磁盘文件已消失后才删除 DB 行**。
6. **继续播放悬浮入口（0.5.29）**：首页通过 `MediaFileDao.observeLastPlayed()` 实时追踪最近打开/连播的视频（排除未播放仅识别写入 `shift` 的条目），在右下角展示可随滚动收放的 `ExtendedFloatingActionButton`，一键断点续播；同时 `PlayerViewModel.savePosition()` 使用 `@ApplicationScope` 落库，保证退场时进度不丢失。

---

## 10. 识别节流、缓存与限流策略

弹弹play 官方对高频调用实施严格拦截，本项目通过**六道节流闸门**把无效与重复请求压到最低：

| 闸门 | 组件 | 策略 |
|---|---|---|
| **1. DB v4 状态机与负缓存** | `Entities.kt` / `MatchRepository` | `matchState` 区分 `pending / matched / not_found / ambiguous / skipped_auto / ignored`。`not_found` 享 **7 天**负缓存冷却，`ambiguous / skipped_auto / ignored` 不再自动重复发请求；文件改名、体积或修改时间变动时自动重置为 `pending` |
| **2. 关闭弹幕懒加载 + 识别策略** | `DanmakuPreferenceStore` / `PlayerViewModel` | 弹幕总开关关闭时进入播放页不发任何请求也不算 16MB 哈希，中途开启再按需懒加载；支持设置切换「播放时自动 / 仅手动」 |
| **3. 本地非影视启发式跳过** | `DanmakuEligibilityClassifier` | 纯本地跳过相机（DCIM/Camera）、录屏、社交目录、拍摄命名及不足 60 秒视频的自动识别（不误杀 `Download`/`Movies` 及明确季集命名）；全部视频仍正常展示与本地播放，随时可手动识别 |
| **4. 复用、去重与并发合并** | `MatchRepository` / `SingleFlight` / `MatchCandidateCache` / `BatchIdentifyPlanner` | 优先复用本地同 MD5 的绑定或负缓存；批量识别单批 ≤ 32、批内按 hash 去重、批间 **500ms** 间隔；`SingleFlight` 合并同键并发 `match` 与 `comments` 请求；多候选缓存于内存 LRU 供免联网直选；手动搜索改为用户确认后触发 + 10 分钟缓存 |
| **5. 全局 429 限流熔断** | `DandanplayRateLimiter` / `ApiCall` | HTTP 429 **不再重试**，优先尊重 `Retry-After`（15s–300s），否则按连续命中阶梯退避 **60s → 180s → 300s**；冷却期内所有请求本地短路，首页顶部展示倒计时横幅 |
| **6. 分级弹幕缓存 + Stale 兜底** | `DanmakuRepository` / `DanmakuCacheStore` / `DanmakuCacheJanitor` | 弹幕原文 JSON 落盘于 `filesDir/danmaku/<episodeId>.json`；TTL 分级：**连载中 24 小时 / 已完结 7 天 / 空弹幕 7 天**；过期但在 **30 天**内的旧缓存保留用于断网或限流时的 Stale-While-Error 兜底；单集手动强制刷新带 **60 秒**冷却 |

---

## 11. 错误处理与降级约定

- **统一返回类型**：网络层不抛业务异常，统一经 `ApiCall` 封装为 `ApiResult.Success` / `ApiResult.Failure(code, message, retryAfterSeconds)`。
- **退避重试策略（`RetryPolicy`）**：仅对 **5xx** 与 **读超时（`SocketTimeoutException`）** 执行退避重试，**总计最多尝试 3 次**（间隔 `1s → 2s`）。HTTP 429 走全局熔断器，其他 4xx、网络不可达与未配置凭据均不重试，实现快速降级。
- **核心降级原则**：**任何弹幕或识别异常绝不阻塞视频播放**。播放页不叠加顶部异常警告条，识别状态收敛至顶栏副标题小字与右侧设置面板顶部的「弹幕状态」卡片，失败详情通过 Snackbar 一次性提示。

---

## 12. 安全、权限与核心风险对策

### 12.1 凭据与发布签名底线

- **不进 APK**：`BuildConfig`、`strings.xml`、`AndroidManifest.xml` 中禁止任何 `AppId`/`AppSecret` 字面量。
- **不进日志**：严禁打印 `AppSecret` 或 `X-Signature`。
- **不进备份**：`android:allowBackup="false"` 且通过 `backup_rules.xml` / `data_extraction_rules.xml` 排除 DataStore。
- **固定发布签名**：本地 `solidplayer-release.jks` 与 `keystore.properties` 已由 `.gitignore` 排除，绝不入库，且必须做好本机外备份以保证后续版本可覆盖升级。

### 12.2 弹幕与画面时钟漂移

严格以 `PlayerClock.positionMs` 推导渲染位置，不维护独立推进计时器。

### 12.3 存储与通知权限分级

| Android 版本 | 权限与行为 |
|---|---|
| Android 11+（API 30+） | `MANAGE_EXTERNAL_STORAGE`（系统设置页手动授权，`ON_RESUME` 重判）+ `READ_MEDIA_VIDEO`；支持全盘目录发现与删除原文件 |
| Android 10（API 29） | 分区存储死角（无全文件访问权）→ 自动降级为仅读 MediaStore 索引，首页提示降级状态 |
| Android 7–9（API 24–28） | 运行时合并申请 `READ_EXTERNAL_STORAGE` + `WRITE_EXTERNAL_STORAGE`（`maxSdkVersion=28`） |
| Android 13+（API 33+） | 首次进入播放页时按需申请 `POST_NOTIFICATIONS` 以显示系统媒体控件，拒绝不影响播放 |

### 12.4 文件名解析与本地过滤边界

文件名规则表与 `DanmakuEligibilityClassifier` 启发式规则均保持为纯 JVM 可测模块，任何边界调整必须同步补充回归用例。

### 12.5 列表与缩略图性能不变量

- 媒体库 `LazyColumn` 必须区分 `contentType`、避免在 `items` 中现写高分配 lambda；文件夹行保持轻量自定义布局。
- 缩略图按像素字节计量缓存（内存 `LruCache` + `cacheDir` 落盘），抽帧先缩至展示尺寸，并发解码限制在 `Semaphore(2)`。

---

## 13. 已完成演进阶段总览

| 时期 | 版本范围 | 关键架构里程碑 |
|---|---|---|
| 奠基期（P0–P3） | 2026-10-13 ～ 10-14 | 4 模块骨架、弹弹play 接入、Room v1、自研弹幕引擎、沉浸式播放页与 Media3 字幕 |
| 自动发现与手势期（P4–P11） | 0.5.0 ～ 0.5.2 | 双源全机扫描（DB v2）、NEW 点开即消（DB v3）、扫识解耦、自研拖拽手势与置顶区块、弹幕区域可调、方向尊重系统锁定、删除原文件 |
| 体验精修与 M3E 升级期 | 0.5.3 ～ 0.5.17 | 右下角两态全屏、固定签名、弹幕画面内裁剪与位图化、系统媒体控件与后台暂停、完整 M3/M3E 主题与文案资源化、首帧防拉伸门控、Android 13+ 预测性返回 |
| 节流、样式与搜索期 | 0.5.18 ～ 0.5.20 | DB v4 识别状态机与六道节流闸门、429 熔断、分级弹幕缓存、540p 等比默认弹幕样式、首页全库本地搜索 |

逐版本详细变更见 [`CHANGELOG.md`](./CHANGELOG.md)；后续演进与技术债清理计划见 [`MAINTENANCE.md`](./MAINTENANCE.md)。

---

## 14. 编码与架构红线

1. **凭据唯一出口**：只允许通过 `DandanplayCredentialStore` 读写凭据，禁止字面量或绕过直读。
2. **I/O 线程隔离**：全部磁盘、数据库与网络 I/O 显式切至 `@IoDispatcher`（`Dispatchers.IO`），拦截器禁止阻塞。
3. **网络契约**：网络层不抛业务异常，统一返回 `ApiResult`；任何弹幕侧异常禁止阻塞视频播放。
4. **渲染零分配**：`DanmakuRenderer` 每帧渲染循环内禁止新建对象与拼字符串。
5. **不变量带单测**：签名、哈希、文件名解析、轨道分配、节流分类、限流熔断、迁移与手势决策等纯逻辑必须具备 JVM 单元测试。
6. **UI 规范一致**：UI 与主题开发严格遵循 [`DESIGN_SPEC.md`](./DESIGN_SPEC.md)，禁止硬编码颜色/字号/圆角，禁止引入不稳定依赖或虚构未公开 API。
7. **离线构建基线**：不得随意引入未进入离线 Gradle 缓存的新依赖（详见 [`DEVELOPMENT.md`](./DEVELOPMENT.md)）。

---

## 附录 A：弹弹play 核心接口字段速查

```text
POST /api/v2/match
  req:  { fileName, fileHash, fileSize, videoDuration, matchMode }
  resp: { errorCode, success, errorMessage, isMatched, matches[] }
        matches[]: { episodeId, animeId, animeTitle, episodeTitle,
                     type, typeDescription, shift, imageUrl }

POST /api/v2/match/batch   (单批上限 32)
  req:  { requests: [ MatchRequest ] }
  resp: { errorCode, success, results[] }
        results[]: { success, fileHash, matchResult }

GET  /api/v2/search/episodes?anime=&episode=&v2=true
  resp: { hasMore, animes[] }
        animes[]: { animeId, animeTitle, type, typeDescription,
                    episodes[]: { episodeId, episodeTitle } }

GET  /api/v2/bangumi/{bangumiId}
  resp: { animeId, bangumiId, animeTitle, imageUrl, rating,
          type, typeDescription, summary, isOnAir,
          episodes[]: { seasonId, episodeId, episodeTitle, episodeNumber, airDate } }

GET  /api/v2/comment/{episodeId}?from=0&withRelated=true&chConvert=0
  resp: { count, comments[] }
        comments[]: { cid, p, m }
        p = "出现时间(秒),模式(1/4/5),颜色(R*65536+G*256+B),用户ID"
```

## 附录 B：参考资料

- 弹弹play 开放平台文档：https://doc.dandanplay.com/open/
- 开放平台 Swagger 定义：https://api.dandanplay.net/swagger/v2/swagger.json
- 开发者中心（申请 AppId / AppSecret）：https://www.dandanplay.com/open.html
- 参考思路项目（代码独立实现）：https://github.com/xyoye/DanDanPlayForAndroid
