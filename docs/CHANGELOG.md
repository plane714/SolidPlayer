# 版本日志

每次发布在此记录一条：**版本号（versionCode）· 日期 · 变更**。

- 安装包命名：`solidplayer-<版本>-release.apk`
- 现行系统架构见 [`ARCHITECTURE.md`](./ARCHITECTURE.md)，UI 规范见 [`DESIGN_SPEC.md`](./DESIGN_SPEC.md)，发布流程见 [`DEVELOPMENT.md`](./DEVELOPMENT.md)

---

## 0.5.34（versionCode 45）· 2026-12-13

### 修复

- **统一侧滑返回方向与进入方向严格相反**：
  - 将 `computePredictiveDragVisual` 与 `computePredictiveCommitVisual` 的视觉滑出方向由起手边缘（`fromLeft`）解耦为 `directionSign`，使左边缘与右边缘起手的预测性返回均沿进入方向的反方向滑出（LTR 下统一向右滑出），同时 `computePredictiveDragProgress` 仍保持 1:1 向内指尖位移跟踪。
  - 更新 `PredictiveBackPolicyTest`（7 例）、`ARCHITECTURE.md` 与 `DESIGN_SPEC.md`。

---

## 0.5.33（versionCode 44）· 2026-12-13

### 优化

- **优化预测性返回手势为 1:1 真实指尖跟手滑行**：
  - `NavTransitionMath.kt` 新增 `computePredictiveDragProgress`，在 `AppNav.kt` 中通过根容器 `onSizeChanged` 采集屏宽并优先按真实触点横移 `|touchX - initialTouchX| / containerWidthPx` 驱动侧滑预览，消除系统 `BackEvent.progress` 短阈值提前放大导致的页面前冲与急促感（无有效触点位移时温和回落至 `0.4f * progress`）。
  - 锁存有效位移标志 `hasTouchMoved` 防止拖回起手侧时跳变，并优化取消回弹时长（`160ms–360ms` 随进度平顺过渡）；补充 `PredictiveBackPolicyTest` 用例（共 7 例）并同步更新 `ARCHITECTURE.md` 与 `DESIGN_SPEC.md`。

---

## 0.5.32（versionCode 43）· 2026-12-13

### 优化与修复

- **截图缩略图自动消失策略**：
  - 新增两种缩略图自动消失触发条件：点击缩略图进入全屏大图预览并返回播放页后立即清除缩略图；弹出后若 3 秒内未点击进入预览（连续截图则重置 3 秒计时）自动收起缩略图。
  - 修复 `PlayerScreenshotControl` 中缩略图退场动画期间因状态立即置空导致跳过 `fadeOut + scaleOut` 退场动画的问题，并在退场期间禁用重复点击。
  - 扩充 `PlayerScreenshotTest`（共 8 例单元测试），并同步更新 `ARCHITECTURE.md` 与 `README.md`。

---

## 0.5.31（versionCode 42）· 2026-12-13

### 新增

- **横屏播放界面截图（含弹幕与字幕）**：
  - 新增 `PlayerScreenshot.kt` 与 `PlayerScreenshotOverlay.kt`，在横屏播放界面右侧提供圆形截图按钮（仅横屏且控制层可见时显示，自动避让挖孔区）。
  - 点击截图后通过 `PixelCopy` 抓取 `PlayerSurface` 底层 `SurfaceView` 当前视频帧（不含播放控制层），并按视频画框坐标依次叠加绘制可见的 `SubtitleView`、原生特效 `AssSubtitleOverlayView` 与 `DanmakuView` 弹幕，保存为 PNG 至手机 `Pictures/SolidPlayer`（API 29+ 走 `MediaStore`，API 24–28 写入公共目录并经 `MediaScannerConnection` 入库及 `FileProvider` 备援）。
  - 保存成功后在截图按钮左侧弹出圆角缩略图并重置控制栏自动隐藏计时；点击缩略图可暂停播放并全屏查看大图，支持调用系统分享（`ACTION_SEND`）或经二次确认后永久删除图片（兼容 Android 10+ 系统删除确认授权）。
  - 补充 `PlayerScreenshotTest`（6 例单元测试），并同步更新 `ARCHITECTURE.md` 与 `README.md`。

---

## 0.5.30（versionCode 41）· 2026-12-13

### 变更

- **参照 NextPlayer 统一页面切换视差滑屏动画**：
  - 重构 `NavTransitionMath.kt` 与 `AppNav.kt`（保留 `NavHostController`、`ComposeNavigator`、`LocalOwnersProvider` 与动画/拖动零重组架构），前进推入采用 `320ms` `CubicBezierEasing(0.3f, 0.7f, 0.5f, 1f)`（底层页向左视差退出 `30%` 并线性叠加 `0.5f` 黑色遮罩），返回采用 `360ms` `CubicBezierEasing(0.3f, 0.3f, 0.3f, 1f)`（底层页从 `-30%` 归位并褪去遮罩），预测性返回维持线性跟手滑出（底层 `25%` 视差 + 线性淡出遮罩），松手无缝续接退场、取消平滑滑回。
  - `TransitionPageSlot` 通过常驻 `drawWithCache` 在滑动期间对普通页面上层按设备屏幕物理圆角（API 31+ `rootWindowInsets.getRoundedCorner`）进行 `clipPath` 裁剪，播放页（`Routes.PLAYER`）全程保持无过冲纯横向位移、不裁剪圆角且不叠加遮罩/缩放/透明度，守住 `SurfaceView` 不穿透不变量。
  - 更新 `PredictiveBackPolicyTest`（6 例）、`ARCHITECTURE.md` 与 `DESIGN_SPEC.md`。

---

## 0.5.29（versionCode 40）· 2026-12-13

### 新增与修复

- **首页右下角「继续播放」悬浮按钮（FAB）**：
  - `:core:data` 新增 `LastPlayedVideo` 投影、`MediaFileDao.observeLastPlayed()` 与 `VideoLibraryRepository.observeLastPlayed()`（基于 `lastViewedAt` 并兼容存量 `play_history.positionMs > 0`，刻意排除仅后台批量识别写入 `shift` 而未播放过的条目，并在文件删除时自动回退上一条已播记录）。
  - `FolderListScreen` 右下角新增 M3 `ExtendedFloatingActionButton`（列表顶部展开显示「继续播放」，下滚收起为图标按钮，搜索态与空库自动隐藏，列表底部增加 `88.dp` 避让留白，无障碍描述带当前视频名），支持一键直达播放页断点续播。
  - 修复不暂停直接返回退出播放页时的进度保存竞态：`PlayerViewModel.savePosition()` 改为通过 `@ApplicationScope` 落库，避免 `AppNav` 完成退场动画销毁 `NavBackStackEntry` 取消 `viewModelScope` 后导致 `onDispose` 丢进度；并为 `AppNav` 的 `onOpenPlayer` 增加当前路由防重保护。
  - 新增单元测试 `LastPlayedVideoTest`（3 例）与 `FolderListUiStateTest`（4 例）。

---

## 0.5.28（versionCode 39）· 2026-12-10

### 优化

- **全面降低手机端视频播放功耗（P0 / P1 / P2）**：
  - **P0（消除窗口高频空刷与 CPU 空转）**：
    - `:core:danmaku` 新增 `DanmakuFrameScheduler`，实现弹幕按需 VSync 启停、暂停/关闭/空轴自动停机并置 `View.GONE`、空档按倍速精确休眠（防 `DRIFT_RESET_MS` 误重置）、高刷屏 60fps 节流与 Android 15+ `requestedFrameRate` 提示，并复用 `rasterCanvas` / `fontMetrics` 与 `bitmap.prepareToDraw()`。
    - `PlayerScreen` 将 200ms 进度轮询收紧至控制栏可见且播放态，拆出 `PlayerTimeRow`（按秒重组）并将 `PlayerProgressBar` 下沉至 `Canvas` 绘制阶段零重组。
    - `AssSubtitleOverlayView` 增加隐藏/空轨零唤醒短路与 `AssFrameSizeTracker`（仅尺寸/实例变化跨 JNI 调用 `setFrameSize`），`SolidPlayer.MAX_ASS_RENDER_PIXELS` 下调至 `1920 × 1080`，`AssSupport` 通过 `MatroskaZlibInflater` + `ReleasingAssMatroskaExtractor` 复用原生 `Inflater`，外置字体改为按需/懒加载。
  - **P1（解码观测、缓冲/音频与显示控电）**：
    - `:core:player` 新增 `VideoPlaybackStats` / `VideoDecoderClassifier` 实时识别硬解/软解、编码、分辨率、帧率与 HDR；配置本地迟滞缓冲 `DefaultLoadControl`（15s–60s、回溯 0ms）、`AudioAttributes(USAGE_MEDIA, AUDIO_CONTENT_TYPE_MOVIE)` 与音频焦点并关闭平台诊断会话。
    - `:core:data` 新增 `PlaybackPreferenceStore`（`hdrBoostDisabled`，零 Migration）。
    - `PlayerScreen` 新增 `DisplayRefreshRatePolicy` 无感刷新率匹配（LTPO 24/48/60Hz，弹幕开启 60Hz，交互/暂停归零）、左半屏竖滑亮度手势与中央浮层（合入单 `awaitEachGesture`，避开上下 48dp 边缘）、HDR 峰值增亮抑制（`COLOR_MODE_DEFAULT` + Android 15+ `desiredHdrHeadroom = 1.0f`），并在侧边面板新增「播放与省电」卡片（含软解告警）。
  - **P2（起播削峰与后台避让）**：
    - `:core:data` 新增 `PlaybackYieldGate`，前台播放视频期间暂缓 `LibraryIdentifyCoordinator` 的后台 16MB MD5 哈希与批量请求，暂停或退页自动续跑。
    - `PlayerViewModel` 新增 `AutoIdentifyDeferPolicy` 对需读盘/联网的未匹配条目延迟 1.5s 启动识别，并将 ExoPlayer 解析的 `durationMs` 复用至非影视预检与 `MediaRepository.fingerprint()`，免去 `MediaMetadataRetriever` 二次容器探测。
  - 新增纯 JVM 单元测试：`DanmakuFrameSchedulerTest`、`VideoDecoderClassifierTest`、`PlaybackPollingPolicyTest`、`PlaybackPowerPolicyTest`、`PlaybackYieldGateTest`，并扩充 `AssSubtitleOverlayTest`、`ZlibSubtitleBlockTest`、`SubtitleMimeTypesTest`。

---

## 0.5.27（versionCode 38）· 2026-12-09

### 修复与变更

- **修复 ASS 字幕在暂停态切换横竖屏时位置不更新的问题**：
  - 在 `:core:player` 显式声明已缓存的 `ass-kt` 依赖，新增自定义 `AssSubtitleOverlayView`（替代 `ass-media` 内置 `AssSubtitleView`），在 `onSizeChanged` / `onAttachedToWindow` 同步画框尺寸后立即按当前播放位置触发重绘，并在异步帧返回前按旧帧自身渲染尺寸做等比缩放过渡，消除暂停切横屏后字幕停留在旧竖屏位置或左上角闪烁的现象。
  - 新增 `AssLatestRenderMailbox` 在后台渲染忙时合并中间请求并保留终态，避免多轮布局或暂停态连续 seek/切轨丢帧；在 `SolidPlayer` 补齐暂停态 `onTracksChanged` / `onPositionDiscontinuity` 刷新监听，并新增 `AssSubtitleOverlayTest`（5 例）覆盖颜色转换、绘制缩放与邮箱合并逻辑。

---

## 0.5.26（versionCode 37）· 2026-12-09

### 修复与变更

- **重构两阶段悬浮小窗预测性返回并统一全应用页面转场**：
  - 新增纯计算模块 `NavTransitionMath.kt`，并重构 `AppNav.kt`（保留 `NavHostController`、`ComposeNavigator` 与 `LocalOwnersProvider` 完整生命周期/状态恢复能力），由 `PredictiveBackHandler` 直接驱动严格两阶段转场，彻底消除 `NavHost` 单阶段 `SeekableTransitionState` 带来的拖动淡出与松手动画混杂跳变。
  - **阶段一（侧滑不放）**：普通路由跟手缩至 `0.89f`、四边脱离屏边并显现 `32.dp` 大圆角 + `18.dp` 阴影 + `outlineVariant` 细描边，支持 `touchY` 阻尼纵向浮动（`±14.dp`），**全程保持 `alpha = 1f` 实体不虚化**；底层页保持全屏并叠 `0.20f` 柔和暗幕。
  - **阶段二（松手提交 / 取消回弹）**：提交从当前小窗姿态零跳帧续接缩出淡出并褪去暗幕；取消平滑弹回全屏直角；点击返回与前进导航统一采用同源小窗收起与轻快卡片浮入。
  - 播放页（`Routes.PLAYER`）全程保持无过冲纯横向位移，守住 `SurfaceView` 不穿透不变量；`PredictiveBackPolicyTest` 扩充至 6 例，并同步更新 `DESIGN_SPEC.md` 与 `ARCHITECTURE.md`。

---

## 0.5.25（versionCode 36）· 2026-12-09

### 变更

- **普通页面预测性返回升级为悬浮小窗缩放预览**：
  - `AppNav.kt` 新增 `PredictiveBackPageContainer`（仅在 `graphicsLayer` 与 `drawWithContent` 阶段读取动画状态，拖动过程零重组），普通 Compose 路由（媒体库首页、文件夹详情、设置一级/二级页）侧滑时居中微缩至 `0.80f` + 1/25 屏微移，并在前 25% 进度快速显现 `32.dp` 大圆角、`16.dp` 投影与 `outlineVariant` 细描边，预览期间保持实体不虚化、松手提交尾段平滑淡出；底层页由 `1.03f` 归位并褪去 `0.28f` 暗色遮罩。
  - 播放页继续保持 `SurfaceView` 安全纯位移与线性跟手横滑；补齐 `PredictiveBackPolicyTest`（3 例），并同步更新 `DESIGN_SPEC.md` 与 `ARCHITECTURE.md`。
- **发布包架构锁定 `arm64-v8a`**：
  - `app/build.gradle.kts` 通过 `defaultConfig.ndk.abiFilters` 锁定仅打包 `arm64-v8a` 以显著减小引入 `ass-media`（`libass`）后的安装包体积，并同步更新 `AGENTS.md`、`README.md` 与 `docs/DEVELOPMENT.md`。

---

## 0.5.24（versionCode 35）· 2026-12-09

### 变更

- **统一 M3E 页面转场与预测性返回体验**：
  - 在 `Motion.kt` 新增 `noOvershootSpatialSpec()`（临界阻尼 `1.0f` / 刚度 `380f`），用于播放页全屏贴边推拉转场，替代 `AppNav.kt` 中硬编码的 `tween` 补间。
  - `AppNav.kt` 按路由分流转场策略：普通 Compose 路由（媒体库首页、文件夹详情、设置一级/二级页）统一走 M3E Shared Axis X 转场，预测性返回采用 M3 微缩（`0.88f`）+ 微移 + 尾段淡出与底层轻移淡入；涉及播放页（`Routes.PLAYER`）保留无过冲纯位移与线性跟手整页横滑，守住 `SurfaceView` 不穿透不变量。
  - 将设置二级子页拆分为独立导航子路由 `settings/{section}`（`SettingsDetailScreen`，与一级页共享 `SettingsViewModel`），打通全设置模块的预测性返回跟手预览与独立滚动状态。
  - 补齐 `ExpressiveThemeTokensTest` 与 `SettingsRouteTest` 单元测试，并同步更新 `DESIGN_SPEC.md` 与 `ARCHITECTURE.md`。

---

## 0.5.20（versionCode 31）· 2026-12-08

### 新增

- **媒体库首页全库本地视频搜索**：
  - 首页顶栏新增搜索入口；进入搜索模式后按需订阅全库视频 Flow（退出搜索立即释放），支持忽略大小写、空格分隔的多关键词 AND 匹配。
  - 搜索结果按相关度排序（文件名前缀命中 > 文件名全词命中 > 目录/作品/剧集名联合命中），点击结果直接进入播放页（沿用 `PlayerPushSpec` 推入位移转场，避免 `SurfaceView` 穿透）。
  - 补齐 `FolderSearchFilterTest` 单元测试（3 例）。

---

## 0.5.19（versionCode 30）· 2026-12-08

### 变更

- **调整默认弹幕样式**：
  - 字体改为系统无衬线常规黑体（`Typeface.SANS_SERIF`，不加粗）。
  - 字号按 540p 画幅 25px 等比自适应（画面短边 × `25 / 540` ≈ 4.63%）。
  - 行间距按 25px 字号配 2px 等比缩放，按实际 `fontMetrics` 行高叠加行间距计算轨道高度。
  - 默认描边调整为重墨（`1.3dp`，对应 25px 基准字号下约 1px 纯黑可见外边框）。
  - 默认不透明度调整为 `100%`（透明度 0%，完全不透明），设置项文案同步改为「不透明度」；默认颜色保持纯白 `RGB(255, 255, 255)`，默认滚动时长保持 `8s`。

---

## 0.5.18（versionCode 29）· 2026-12-08

### 优化

- **弹幕识别节流与全链路提示升级**（大幅减少对弹弹play API 的无效与重复调用，详见 [`ARCHITECTURE.md`](./ARCHITECTURE.md) §10）：
  - **六道节流闸门**：
    - Room 数据库升级至 v4（`MIGRATION_3_4`），为 `media_file` 增加识别状态机（`pending / matched / not_found / ambiguous / skipped_auto / ignored`）与 7 天无匹配负缓存；文件改名或变动时自动重置。
    - 弹幕开关关闭时进入播放页不发任何识别/拉取请求，中途开启开关再按需懒加载；支持在设置页切换「播放时自动 / 仅手动」。
    - 本地启发式跳过相机、录屏、社交目录与不足 60 秒视频的自动识别（保留全部视频在文件列表展示与本地播放，随时支持手动匹配）。
    - 落地同哈希本地复用、批量识别批内按 hash 去重与 500ms 批间间隔、并发 Single-Flight、多候选内存 LRU 缓存、手动搜索确认后触发 + 10 分钟缓存。
    - HTTP 429 不再盲目重试，改为全局冷却熔断器（尊重 `Retry-After` 或 60s → 180s → 300s 阶梯退避）。
    - 弹幕缓存改为分级 TTL（连载中 24h、已完结 7 天、空弹幕 7 天），30 天内过期旧缓存支持断网/限流 Stale-While-Error 兜底；单集手动刷新增加 60s 冷却防连点。
  - **全链路提示与交互**：
    - 文件夹详情页新增行内弹幕状态角标（`弹幕 1.2k` / `已匹配` / `暂无弹幕` / `N 个候选` / `无匹配` / `已跳过` / `已忽略`）、精准待识别计数、免联网候选直选与「标记为无弹幕 / 恢复自动识别」。
    - 媒体库首页新增批量识别二次确认弹窗、带数字的识别进度与取消条、429 限流倒计时横幅。
    - 播放页侧边设置面板顶部新增「弹幕状态」卡片，展示已绑定作品/剧集或未匹配原因，支持面板内免联网多候选直选与手动重识。
    - 设置页新增「识别与请求策略」开关与「未匹配记忆」统计/一键重置。

---

## 0.5.17（versionCode 28）· 2026-12-08

### 变更

- **正式引入 Material Design 3 & Material 3 Expressive（M3E）设计规范并完成全应用升级**（详见 [`DESIGN_SPEC.md`](./DESIGN_SPEC.md)）：
  - **主题架构**：在稳定版 `material3 1.4.0` 基线上（不引入 alpha 依赖）新增 `Motion.kt` 6 档弹簧物理规范、扩展 `Shape.kt`（20/32/48dp 增强圆角与分组列表首/中/尾圆角）与 `Type.kt`（15 档 Emphasized 强调字体），统一通过 `ExpressiveTheme` 暴露。
  - **共享组件**：在 `ui/common/` 沉淀 `EmptyStateView` / `InlineLoadingRow`、`ExpressiveGroupedSection` / `ExpressiveGroupedCard` / `ExpressiveGroupedItem`、`ExpressiveBannerCard` / `ExpressiveLabeledSlider` 及宽屏 640dp 限宽辅助，消除多页面重复实现。
  - **页面体验**：设置页升级为 M3E 分组卡片、主题模式改用 `SingleChoiceSegmentedButtonRow`、二级页改弹簧转场并合并缓存卡片；媒体库首页与详情页强化置顶色调分层、胶囊计数条与主次按钮层次；识别/搜索弹窗接入分组卡片与弹簧展开动画；授权引导页卡片化并适配横屏/宽屏；播放页浮层与设置面板对齐弹簧动效（保留 `SurfaceView` 与深色浮层不变量）。

---

## 0.5.16（versionCode 27）· 2026-12-07

### 变更

- **移除播放页顶部的弹幕异常提示条**：
  - 删除与顶栏副标题（`danmakuStatus`）信息重复的顶部黑底 `OverlayBanner` 及对应状态字段（`retryable` / `matching` / `ambiguous`）与 `retryDanmaku()`，保留顶栏小字与 Snackbar 提示，减少画面遮挡。

---

## 0.5.15（versionCode 26）· 2026-12-07

### 变更

- **返回交互遵循 Android 规范（系统返回键 + 边缘手势 + Android 13+ 预测性返回）**：
  - `AndroidManifest.xml` 显式启用 `android:enableOnBackInvokedCallback="true"`，拆除早期禁用预测性返回的临时方案。
  - `NavHost` 全局声明线性跟手滑动的 `predictivePopEnterTransition` / `predictivePopExitTransition`（兼容播放页 `SurfaceView` 位移不穿透），并借助 Navigation `SaveableStateProvider` 自动恢复文件列表滚动与顶栏折叠位置。
  - 播放页内部建立明确返回优先级链：侧边设置面板 → 退出横屏全屏 → 离开播放页。

---

## 0.5.14（versionCode 25）· 2026-12-07

### 修复

- **首帧 Surface 不再先按全屏尺寸接收视频**。打开视频 / 换集时先断开视频输出并以暂停态 prepare，从当前视频轨道（含 SAR、旋转）取得真实显示比例，先完成不可见布局，再重新绑定 Surface；只有实际 Surface 尺寸、首帧和下一次 preDraw 都就绪后才显示并起播。移除 0.5.11/0.5.13 的猜测性等待定时逻辑。
- 首帧尚未就绪时退到后台会取消待自动起播，避免 Surface 在后台完成后突然出声；纯音频与播放失败分别直接走音频播放和错误界面，不再因等待视频尺寸而永久黑屏。
- 新增 `VideoDisplayRatioTest`（7 例）。

---

## 0.5.13（versionCode 24）· 2026-12-07

### 修复

- 尝试以「宽高稳定 250ms」策略消除打开视频时的首帧拉伸帧（后于 0.5.14 复核测量证据并升级为确定性的「先定比例再绑定 Surface」门控方案）。

---

## 0.5.12（versionCode 23）· 2026-12-07

### 修复

- **拖动文件夹时不能再越过置顶项，置顶项本身也不可拖动**。置顶（图钉）项永远构成顶部区块：拖其它文件夹到区块下沿即停止；长按置顶项只弹「取消置顶」菜单，不再进入拖拽。旧数据里「非置顶压在置顶之上」的顺序在渲染时自动归位。

---

## 0.5.11（versionCode 22）· 2026-12-07

### 修复

- 修复首帧拉伸黑幕方案的三个漏洞：切集重置遮幕标志位、等待重排落到 `SurfaceView`、放宽兜底定时窗口（后于 0.5.14 替换为确定性门控方案）。

---

## 0.5.10（versionCode 21）· 2026-12-07

### 变更

- **顶栏随列表滚动折叠**：首页、文件夹详情、设置页的顶栏升级为 M3 `MediumTopAppBar`。
- **设置二级页转场与独立滚动位置**：接入 shared axis X 滑动转场，每个二级页各自持有滚动状态。
- **空态补齐图标与操作**：首页与文件夹详情空态支持「重新扫描」与扫描中进度提示。
- **app 模块文案全部资源化至 `strings.xml`**（222 条 string + 13 条 plurals），ViewModel 提示改用 `UiText`；设置页与播放页面板共用 `danmaku_*` / `subtitle_*` 词条。

---

## 0.5.9（versionCode 20）· 2026-12-07

### 变更

- **组件 M3 化（P1）**：设置一级菜单改用 `ListItem` + 前置图标 + 分组；角标改用 `Badge` / `BadgedBox`；首页提示改用卡片；文件夹行补齐按压 ripple 反馈；授权页去除假开关改为要点说明；识别弹窗收敛主次按钮并改用 `LazyColumn`；播放页字幕/倍速菜单增加勾选图标、底栏文字按钮高度补至 48dp、字号圆角统一走 scale；移除溢出菜单中的 `episodeId=` 调试信息。

---

## 0.5.8（versionCode 19）· 2026-12-07

### 新增

- **外观设置**：设置页新增「外观」一级菜单，支持「跟随系统 / 浅色 / 深色」及 Android 12+ 动态取色（Material You），默认「跟随系统 + 动态取色开」。
- **完整 Material 3 48 角色配色**：由种子色 `#4C6FBF`（TonalSpot）推导完整浅/深色板，并建立 `Shape.kt` / `Type.kt` 统一入口。

### 变更

- **播放页强调色统一走应用主色**，菜单与 Snackbar 通过 `LocalOverlayColorScheme` 保持深色浮层语义；角标与字幕标签改用 `error` / `tertiaryContainer` 角色。

---

## 0.5.7（versionCode 18）· 2026-12-07

### 新增

- **系统媒体控件**：接入 `MediaSession` 与媒体通知，在通知栏 / 控制中心提供播放控件（标题、进度条、播放/暂停、快退/快进 15 秒）；Android 13+ 在首次进入播放页时申请通知权限。

### 修复

- **退到后台 / 熄屏后自动暂停并保存进度**（`ON_STOP`），回到前台不自动恢复播放。

---

## 0.5.6（versionCode 17）· 2026-12-07

### 修复

- **弹幕文字位图化**：先光栅化不透明「黑边 + 填充」位图再按透明度贴图，彻底消除半透明状态下笔画交叉与描边重叠的接缝，同时省去每帧文字光栅化。
- **字号滑杆线性化**：重写为 `画面短边 × 比例 × 字号滑杆`，修复旧 clamp 公式导致的区间失效与跳变；描边宽度随字号等比缩放。

---

## 0.5.5（versionCode 16）· 2026-12-07

### 新增

- **弹幕裁剪在视频画面之内**：将视频 Surface 真实矩形同步给弹幕层，显示范围、轨道数、滚动速度、字号均按视频画面计算，竖屏播放横屏视频时弹幕不再飘出黑边。

---

## 0.5.4（versionCode 15）· 2026-12-06

- 改用项目固定发布签名（密钥与口令不入库），保证覆盖安装不丢数据。

---

## 0.5.3（versionCode 14）· 2026-12-06

- 播放页顶栏三态旋转按钮 → 右下角全屏按钮（「跟随系统 ↔ 横屏全屏」两态切换）。
- 设置页整合弹幕 / 字幕偏好，新增缩略图落盘缓存。
- 发布脚本 `JAVA_HOME` 改用系统 JDK 17；新增 `README.md`。

---

## 0.5.2（versionCode 13）· 2026-11-01

- 文件夹详情溢出菜单支持「删除原文件」（二次确认点名文件，先清 MediaStore 再 `File.delete` 兜底，确认文件消失后才删 DB 行；API ≤ 28 补 `WRITE_EXTERNAL_STORAGE`）。
- 新增发布脚本 `scripts/build-release-and-publish.ps1`（版本号自增 + 离线构建 + 发布复制到安装包目录）。

---

## 0.5.1-p10（versionCode 12）· 2026-10-16

- 播放页「跟随」方向由 `SCREEN_ORIENTATION_SENSOR` 改为 `SCREEN_ORIENTATION_UNSPECIFIED`，尊重系统旋转锁定开关。
- 初始化 Git 仓库（此前为无版本管理阶段）。

---

## 早期里程碑速查（P0 – P9，2026-10-13 ～ 2026-10-15）

> 以下阶段早于 Git 仓库初始化，原记录分散在旧版设计文档 §15–§27 中，现浓缩归档于此便于追溯。

| 阶段 | 日期 | 核心交付 |
|---|---|---|
| **P0** | 2026-10-13 | 4 模块骨架、弹弹play 签名拦截器、凭据 DataStore、前 16MB MD5、文件名解析器、Room v1、Media3 封装、自研 Canvas 弹幕引擎 MVP |
| **P1** | 2026-10-14 | Room 媒体库联表查询、`match/batch` 批量识别（单批 ≤ 32）、手动搜索选集弹窗 |
| **P2** | 2026-10-14 | 弹幕右侧滑出设置面板、样式偏好与每集时轴偏移、解析期屏蔽词、5xx/超时退避重试、弹幕本地缓存与 TTL、颜色 ARGB 一次合成修复、Media3 字幕样式定制 |
| **P3** | 2026-10-14 | 沉浸式播放页（单击显隐/3.5s 自动隐藏、双击暂停/播放、长按 3 倍速、横滑调进度、底部「下一集」原地换源）、媒体库列表性能调优 |
| **P4** | 2026-10-14 | 媒体库自动发现（Room v2 `MIGRATION_1_2`、`DiskVideoScanner` + `MediaStoreVideoScanner` 双源按绝对路径合并、API 30+ `MANAGE_EXTERNAL_STORAGE` / API 29 降级）、自写缩略图 `LruCache` |
| **P5 / P5.1** | 2026-10-14 | 播放页竖屏适配、NEW 角标「点开即消」（Room v3 `MIGRATION_2_3`）、双页下拉刷新、进程级 `claimAutoScan()` 闸门、全局 `enableEdgeToEdge()` |
| **P6** | 2026-10-14 | 扫描与识别彻底解耦：扫描改为纯本地动作，识别仅由显式动作或播放页点开触发；收敛自动绑定判据 `MatchOutcome.autoBind` |
| **P7** | 2026-10-15 | 文件夹长按置顶、播放页多候选静默降级不打扰 |
| **P8 – P8.3** | 2026-10-15 | 首页文件夹长按拖拽排序（`pinned_folders` 与 `folder_order` 双 key 解耦）、边缘自动滚动、自研统一按压/拖拽手势（`awaitPressIntent` / `dragUntilUp` / `resolveHoldOutcome`） |
| **P9** | 2026-10-15 | 弹幕显示区域比例可调（`displayAreaRatio` 自顶部起算，轨道溢出丢弃） |
