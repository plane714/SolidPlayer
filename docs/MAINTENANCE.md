# SolidPlayer 长期维护规划与技术债路线图

> 本文档面向长期演进与稳定维护，系统梳理当前审计发现的技术债、架构拆分触发条件、依赖升级纪律、日常维护 SOP 与后续功能路线。
>
> 当前基线：`0.5.20`（`versionCode = 31`）｜ 最后更新：2026-12-09

---

## 一、长期维护总原则

1. **稳定优先于追新**：离线构建基线（AGP 9.4.1 / Kotlin 2.2.10 / Compose BOM 2026.09.00 / Material 3 1.4.0 / Media3 1.11.1）已稳定跑通，不为追求新版本号而盲目升级依赖。
2. **守住核心不变量**：
   - 一个视频 ↔ 一个 `episodeId`；
   - 弹幕引擎与播放内核解耦、渲染循环零分配；
   - 任何弹幕/网络失败绝不阻塞本地播放；
   - 凭据绝不入库、绝不进 APK、绝不进日志与云备份。
3. **单一事实来源（SSOT）**：所有设计以 `docs/` 对应文档为准，改架构直接更新 `ARCHITECTURE.md` 原文，变更流水只记入 `CHANGELOG.md`，不再允许临时笔记或历史日记在仓库内堆积。
4. **纯逻辑必可回归**：每次新增算法、状态机、过滤规则或修复隐蔽坑点，同步补齐 JVM 单元测试。

---

## 二、当前技术债与优先清理清单

经 2026-12-08 全仓代码审计，按优先级排列待清理项（每项须在可运行离线 Gradle 单测的环境中逐项验证提交）：

### P0 — 建议近期优先清理（直接提升代码健康度与构建信号质量）

| 编号 | 问题与涉及文件 | 建议动作与验收标准 |
|---|---|---|
| **TD-01** | **遗留 SAF 孤立死代码**：`core/data/.../repository/LibraryFolder.kt`、`LibraryFolderStore.kt`、`LibraryFolderCodecTest.kt` 已无任何主业务调用；`MediaScanner.kt` 及 `MediaRepository.scanTree()` / `scanFolders()` / `observeLibraryDetailed()` / `ScanSummary` 仅在早期 P0/P1 SAF 流程使用；`gradle/libs.versions.toml` 与 `app`/`core:data` 中的 `androidx-documentfile` 依赖已无任何代码引用 | 确认不再恢复旧 SAF 手动选目录入口后，删除上述孤立文件与无用方法，移除 `DataModule.provideMediaScanner()` 与 `androidx-documentfile` 依赖；跑通 `test` + `assembleRelease --offline` |
| **TD-02** | **`:app:lintDebug` 存在 3 处既有错误**：Media3 `UnstableApi` 未 opt-in（`PlayerScreen`）、`Environment.isExternalStorageManager` `NewApi` 检查、通知 `POST_NOTIFICATIONS` `MissingPermission` | 逐一补齐 `@OptIn(UnstableApi::class)`、版本守卫与显式权限检查，将 `:app:lintDebug` 恢复为 0 Error，此后纳入发版前检查 |
| **TD-03** | **Windows 下 DataStore 单测 6 例长期失败**：`DanmakuPreferenceStoreTest` / `SubtitlePreferenceStoreTest` 中同一实例二次写入触发 `File.renameTo` 失败 | 将重复写入逻辑拆为独立测试目录/单实例单次写入，或抽离内存 `DataStore` 测试替身，使 `./gradlew test --offline` 在 Windows 上达到 **100% 全绿** |
| **TD-04** | **`scripts/build-release-and-publish.ps1` 顶部注释过时**：第 2 行仍写 `pwsh -File`（本机仅 PowerShell 5.1），第 6 行仍写「debug keystore 签名」（0.5.4 起已用固定发布签名） | 更新脚本注释（**务必保留 UTF-8 with BOM**），避免误导后续维护 |

### P1 — 中期结构治理（降低单文件复杂度与维护成本）

| 编号 | 问题与涉及文件 | 建议动作与验收标准 |
|---|---|---|
| **TD-05** | **`PlayerScreen.kt` 体积过大（2,652 行）**：单文件同时承载首帧门控、媒体生命周期、手势层、顶底控制栏、右侧弹幕与字幕设置面板、错误/音频态及全屏方向状态 | 按职责垂直拆分为 `ui/player/` 子文件：`PlayerVideoSurface.kt`（首帧门控 + `SurfaceView` + 字幕配置）、`PlayerGestures.kt`（四手势合一）、`PlayerControls.kt`（顶栏 + 底栏 + 菜单）、`PlaySettingsPanel.kt`（侧边状态卡 + 弹幕/字幕面板）、`PlayerOrientation.kt`（`OrientationMode`）；保持行为与单测零回归 |
| **TD-06** | **国际化与 core 错误提示资源化**：目前仅有一份中文 `values/strings.xml`；`core:data` 中 `LibraryIdentifyCoordinator` / `ApiCall` / `DandanplayCredentialRepository` / `VideoLibraryRepository` / `SubtitleLanguage.displayName` 的文案仍为硬编码中文经 `UiText.Raw` 透传 | 若需多语言支持，先将 `core:data` 失败/进度改为结构化枚举/错误码，由 `app` 层统一映射到 `strings.xml`，再补齐 `values-en/strings.xml` |
| **TD-07** | **真机回归验证清单落地**：首帧门控（0.5.14）、预测性返回（0.5.15）、窄屏 360dp 底部控制栏（0.5.3）、六道节流与 429 冷却（0.5.18）等关键路径尚缺标准化真机测试步骤 | 建立固定真机验收用例表（见 §五），每次涉及播放内核或导航的改动按表抽测 |

---

## 三、架构演进触发条件

避免过早复杂化，同时明确何时需要演进：

1. **何时从 4 模块拆分 `:feature:*`**：
   - 当前 `:app` 下页面文件数约 20 个，单模块编译仍快，**维持 4 模块即可**。
   - 当 `:app` 页面超过 35 个文件，或需要独立调试/动态交付某一功能域时，再拆出 `:feature:library`、`:feature:player`、`:feature:settings`，同时抽离 `:core:ui` 承载 `ui/theme/` 与 `ui/common/`。
2. **何时升级 Room Schema（v4 → v5+）**：
   - 仅当字段具备强查询/索引需求或与单个视频强绑定时入库；全局偏好一律继续走 DataStore（零 Migration）。
   - 每次升版必须同时提供 `MIGRATION_x_y`、更新 `DataModule.addMigrations(...)`、提交 `core/data/schemas/<n>.json`，并仿照 `Migration3To4Test` 补齐迁移与 schema 一致性单测。
3. **何时替换 M3E 项目内对齐层**：
   - 当未来某次明确计划升级稳定版 Compose BOM 后，`material3` 稳定版正式公开 `MaterialExpressiveTheme` / `MotionScheme` / `ExpressiveShapes` / `Emphasized Typography` 时，只需在 `ui/theme/` 内原地替换为官方 API，业务页面无需大改。

---

## 四、依赖与 SDK 升级纪律

1. **升级前评估三问**：是否修复安全/崩溃缺陷？是否解锁明确刚需特性？是否与当前 AGP / Kotlin / KSP / Compose 编译器完全兼容？
2. **离线缓存同步**：每次有意升级依赖后，必须在联网环境执行一次完整 `./gradlew test :app:assembleDebug :app:assembleRelease` 预热 `E:\0files\gradle-home`，再切换 `--offline` 验证全量构建与单测通过。
3. **targetSdk 年度跟进**：Android 每年强制提升 `targetSdk` 时，重点复核三项高敏区域：存储权限（`MANAGE_EXTERNAL_STORAGE` / 分区存储）、媒体通知与 `POST_NOTIFICATIONS`、预测性返回与 edge-to-edge 窗口边距。

---

## 五、日常维护与发版 SOP

### 5.1 单次功能/修复开发闭环

1. **改前核对**：先查 [`ARCHITECTURE.md`](./ARCHITECTURE.md) 对应章节与 [`DEVELOPMENT.md`](./DEVELOPMENT.md) 避坑清单；涉及 UI 先核对 [`DESIGN_SPEC.md`](./DESIGN_SPEC.md)。
2. **编码与单测**：同步补齐或更新对应 JVM 单测。
3. **本地验证**：离线运行 `./gradlew.bat test --offline`（以及相关模块 `:app:assembleDebug --offline`）。
4. **文档同步**：按 [`docs/README.md`](./README.md) 联动表原地更新文档，不在仓库内遗留临时截图、脚本或日志。
5. **规范提交**：每完成一项独立任务即提交一次 Git commit，且**每次迭代版本号（递增 `versionName` / `versionCode`）必须提交一次本地 Git 仓库**；中文 message 采用 `<type>: <简明描述>`（`feat` / `fix` / `refactor` / `docs` / `chore` / `build` / `test`）。

### 5.2 版本发布 Checklist

- [ ] 确认未提交改动完整且无临时文件（`.workbuddy/`、`*.log` 等未污染工作区）
- [ ] 全量离线单测通过（`./gradlew.bat test --offline`）
- [ ] 使用 `scripts\build-release-and-publish.ps1` 构建并自动归档至 `E:\02code\0A 安装包\solidplayer-z\`
- [ ] 核验签名证书与上一正式版一致（可覆盖升级不丢数据）
- [ ] 在 [`CHANGELOG.md`](./CHANGELOG.md) 补齐本版本条目（版本号、`versionCode`、日期、变更摘要）
- [ ] 完成本地 Git 提交（每次迭代版本号必须提交一次仓库，包含版本号变更与 `CHANGELOG.md` 更新）
- [ ] 若改动涉及播放页/手势/权限，完成真机抽测：
  - 冷启动扫描、下拉刷新、全库搜索、置顶与拖拽排序；
  - 竖屏/横屏打开视频无首帧拉伸、切集正常、退后台自动暂停、系统媒体控件正常；
  - Android 13+ 侧滑预测性返回跟手、返回后列表位置恢复；
  - 浅色 / 深色 / 动态取色开关切换无闪烁与对比度异常。

---

## 六、后续功能迭代路线（按需排期）

> 以下条目按用户价值与工程投入分层，均为可选迭代方向，保持纯本地轻量定位不膨胀。

| 优先级 | 方向 | 候选特性 |
|---|---|---|
| **近期（体验补齐）** | 播放体验增强 | 播放页内选集抽屉（直接切换同目录/同番剧集数）、侧滑调节亮度与音量、播放页锁屏防误触、画面填充模式（适应 / 裁切 / 拉伸）、方向偏好持久化 |
| **中期（媒体库增强）** | 媒体库管理 | 首页视图切换（列表 / 网格）、未匹配文件集中筛查入口、时长缺失条目后台低优先补探测、批量清理失效记录 |
| **长期（进阶扩展）** | 弹幕与扩展能力 | 外部本地弹幕 XML 导入（兼容 B 站/弹弹play XML）、播放页展示/调节 `shift` 偏移来源标记、可选的弹弹play 账号登录与发弹幕、局域网（SMB / WebDAV）只读片源支持（需另开模块设计） |
