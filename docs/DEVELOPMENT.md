# SolidPlayer 开发、构建、发布与工程避坑指南

> 本文档收口本地构建环境、离线发版流程、测试基线以及经过真实排查沉淀的工程踩坑清单，替代原未入库的 `.workbuddy/memory/`，作为长期维护的实操手册。
>
> 关联文档：[`ARCHITECTURE.md`](./ARCHITECTURE.md) ｜ [`DESIGN_SPEC.md`](./DESIGN_SPEC.md) ｜ [`MAINTENANCE.md`](./MAINTENANCE.md)
> 最后更新：2026-12-09

---

## 一、本地构建环境与硬约束

### 1.1 关键工具链与本地路径

| 项 | 当前约定 | 说明 |
|---|---|---|
| JDK | `E:\study\jdk17`（JDK 17） | **`JAVA_HOME` 路径严禁带空格**（`gradlew` 内 `[ -x "$JAVA_HOME/bin/java" ]` 遇空格会误报 invalid directory） |
| Gradle 离线缓存 | `E:\0files\gradle-home` | 构建必须设置 `GRADLE_USER_HOME` 指向此目录并附带 `--offline` |
| Android SDK | `E:\study\androidsdk` | 配置于本地未入库的 `local.properties`（`sdk.dir`） |
| Git 可执行文件 | `E:\study\Git\cmd\git.exe` | 若系统 `PATH` 未包含 `git`，可直接使用此路径 |
| 安装包归档目录 | `E:\02code\0A 安装包\solidplayer-z\` | 每次 Release 构建后的 APK 均归档于此 |

### 1.2 AGP 9 / Kotlin / KSP / Hilt 硬约束

1. **禁止应用 `org.jetbrains.kotlin.android`**：AGP `9.4.1` 已内置 Kotlin（KGP `2.2.10`），额外声明该插件会直接导致构建失败。
2. **KSP 独立版本**：必须保持 KSP ≥ `2.3.x`（当前 `2.3.12`），旧版 `2.2.10-2.0.2` 与 AGP 9 内置 Kotlin 冲突。
3. **Compose 编译器插件对齐**：`kotlin-compose` 插件版本必须与内置 KGP（`2.2.10`）一致。
4. **不引入 WorkManager**：离线缓存中不含 WorkManager，后台长驻任务一律走 Hilt `@ApplicationScope` 协程。
5. **Hilt / Compose 细节**：
   - 自定义限定符（`Qualifiers.kt`）不加显式 `@Target(PROPERTY)`；
   - `hiltViewModel` 导入自 `androidx.hilt.lifecycle.viewmodel.compose`；
   - 同类中不写仅泛型参数不同的重载。
6. **换行符纪律**：`.gitattributes` 锁定普通文本为 **LF**，`*.bat` / `*.cmd` 为 **CRLF**；编辑文件勿引入多余 CRLF。

---

## 二、常用命令与发布流程

### 2.1 离线构建与测试（Windows PowerShell 5.1）

```powershell
$env:JAVA_HOME = 'E:\study\jdk17'
$env:GRADLE_USER_HOME = 'E:\0files\gradle-home'

# 运行全部模块单元测试（离线）
.\gradlew.bat test --offline

# 仅跑 app / core:danmaku 单元测试
.\gradlew.bat :app:testDebugUnitTest :core:danmaku:testDebugUnitTest --offline

# 构建 Debug APK
.\gradlew.bat :app:assembleDebug --offline

# 构建 Release APK（含 R8 混淆与资源裁剪）
.\gradlew.bat :app:assembleRelease --offline
```

### 2.2 一键发版脚本

本机使用 Windows PowerShell 5.1（无 `pwsh`）：

```powershell
# 自动递增 versionName (+0.0.1) 与 versionCode (+1)，离线构建 Release 并复制到 0A 安装包目录
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\build-release-and-publish.ps1

# 仅重新打包当前版本（不递增版本号）
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\build-release-and-publish.ps1 -NoBump
```

> **重要注意事项**：
> - **每次迭代版本号必提交仓库**：每次递增 `versionName` / `versionCode`（含运行发版脚本）后，必须同步更新 `docs/CHANGELOG.md` 并提交一次本地 Git 仓库，确保每个版本在 Git 历史中均有对应记录。
> - `scripts/build-release-and-publish.ps1` **必须保存为 UTF-8 with BOM**，否则 Windows PowerShell 5.1 按 ANSI 解析中文注释会报语法错误。
> - **固定发布签名**：根目录 `solidplayer-release.jks` 与 `keystore.properties`（均已在 `.gitignore` 排除）用于保持覆盖安装签名一致；缺失时自动回退 debug 签名。**务必做好本机外备份**。
> - **目标架构固定 `arm64-v8a`**：因引入 `ass-media` 原生 `libass` 库，`app/build.gradle.kts` 已通过 `defaultConfig.ndk.abiFilters` 锁定仅打包 `arm64-v8a`（输出仍为标准 `app-release.apk`，与发版脚本直接兼容，勿再配置互斥的 `splits.abi`）。
> - **核验包内改动不要只看文件大小**：zip 对齐填充可能吸收数百字节差异，应对比版本号、manifest 或 dex CRC。

### 2.3 重新生成 M3 静态配色脚本

如需调整主题种子色（当前 `#4C6FBF` / `tonalSpot`），在**仓库外临时目录**安装 `@material/material-color-utilities@0.3.0`（锁定 0.3.0，0.4.0 ESM 缺少 `.js` 扩展名无法直接跑）运行 `scripts/gen-theme-palette.mjs`，将生成的 48 角色静态色写回 `Color.kt`，并同步更新 `res/values/colors.xml` 与 `res/values-night/colors.xml` 的 `app_window_background`。

---

## 三、测试基线与已知环境限制

- **单测规模**：截至 `0.5.20`，全仓共 292 例单元测试（覆盖 `app`、`core:danmaku`、`core:data`，含 Room `MIGRATION_3_4` schema 校验、429 冷却、Single-Flight、分级缓存、M3E 令牌、首帧比例、方向常量、拖拽排序与首页搜索）。
- **Windows DataStore 已知限制**：`datastore-preferences 1.2.1` 在 JVM 单测环境下 `Build.VERSION.SDK_INT == 0`，其 `atomicMoveTo` 退化为 `File.renameTo`，在 Windows 上覆盖已存在目标文件会返回 `false`（真机 API ≥ 26 走 `Os.rename` 不受影响）。因此写 DataStore 单元测试时，**单个测试实例只执行一次写入**，或改测纯编解码 `Codec`；`DanmakuPreferenceStoreTest` / `SubtitlePreferenceStoreTest` 的历史多次写入用例修复见 [`MAINTENANCE.md`](./MAINTENANCE.md)。
- **Lint 既有错误**：`:app:lintDebug` 当前存在 3 处历史遗留问题（Media3 `UnstableApi` opt-in、`Environment.isExternalStorageManager` NewApi、通知 `MissingPermission`），修复计划见 [`MAINTENANCE.md`](./MAINTENANCE.md)。

---

## 四、工程踩坑清单（禁止重犯）

### 4.1 弹幕引擎与渲染

- **颜色必须一次合成 ARGB**：弹幕颜色为 24 位 RGB，必须使用 `DanmakuColor.withAlpha(rgb, alpha)` 一次赋值；先设 `paint.alpha` 再设 `paint.color` 会把 alpha 抹成 0，导致弹幕全透明不可见且不报错。
- **文字半透明不能双层直接 `drawText`**：必须维持「不透明位图光栅化 + 贴图时整体乘透明度」，避免笔画交叉处与描边重合区二次合成出现接缝。
- **轨道高度传入显示区域高度**：`TrackAllocator.updateLayout` 接收的是 `displayAreaHeightPx()` 而非整屏高度；仅在返回值 `true`（轨道数真变）或字号变化时 `reset()`。
- **样式调参内存先行、松手落库**：DataStore 仅暴露完整写入入口，禁止高频拖动中做「读-改-写」。

### 4.2 播放页、手势与媒体内核

- **四手势必须合一**：单击、双击、长按 3 倍速、横滑调进度必须在同一个 `awaitEachGesture` 内判定；弹幕设置面板置于根 `Box` 最后子项，打开时收起控制栏并禁用画面手势层（防止拖滑杆误触 3 倍速）。
- **方向常量勿用 `SENSOR`**：`SCREEN_ORIENTATION_SENSOR` 会无视用户系统旋转锁定；尊重系统锁定必须用 `SCREEN_ORIENTATION_UNSPECIFIED`（两者只在锁定开启时分岔，已由 `OrientationModeTest` 锁定）。
- **首帧防拉伸使用 Media3 Compose 官方状态**：视频渲染统一走 `PlayerSurface(SURFACE_TYPE_SURFACE_VIEW)` + `rememberPresentationState(keepContentOnReset = false)` + `resizeWithContentScale(ContentScale.Fit)`，禁止退回猜测性固定延时；独立 `SubtitleView` 与 `PlayerSurface` 共用缩放后的画框 `Box`。
- **`SurfaceView` 转场只用位移**：进入/退出播放页与预测性返回禁止改为淡入淡出或缩放，否则视频层会穿透半透明/缩放中的页面。
- **Media3 字幕覆盖**：`SubtitleView` 必须同时调用 `setApplyEmbeddedStyles(false)` + `setApplyEmbeddedFontSizes(false)` + 透明背景；Media3 1.11 `CaptionStyleCompat` 为 6 参数。

### 4.3 媒体库列表、手势与权限

- **同一手势禁止双 detector 并行判定**：点击与长按/拖拽必须走统一的 `awaitPressIntent` + `dragUntilUp`（消费检查放 `Final` pass 让位滚动）；判断是否进入拖拽须用语义事件「真的换过位」，不能用「手指像素抖动」。
- **拖拽行手势层与位移层必须分离**：外层无变换 `Box` 收手势，内层 `Row` 做 `graphicsLayer.translationY`（位移用 `localY - grabY` 计算，不累加）；被拖行关闭 `animateItem`，邻居保留让位动画；边缘自动滚动时须同步补偿位移与行内局部坐标。
- **`pointerInput(key)` 闭包捕获**：当 key 为行路径时，块内读取的下标与列表状态必须通过 `rememberUpdatedState` 现读 `.value`，防止冻在首次组合快照。
- **自研手势发 ripple 只能用 `tryEmit`**：`AwaitPointerEventScope` 是受限挂起作用域，不能调用 `interactionSource.emit()`；foundation `1.12.1` 类名为 `PressInteraction.Press / Release / Cancel`。
- **删除原文件先删磁盘再删库**：`content://` 优先 `ContentResolver.delete` 同步清 MediaStore 索引，避免幽灵条目；确认磁盘文件已消失后才删 Room 记录。
- **自动扫描闸门放进程单例**：不能放在 ViewModel 中，否则页面/导航重建会触发重复全机扫描。

### 4.4 Room、Compose、资源与窗口

- **Room 非空列迁移**：`ALTER TABLE ... ADD COLUMN ... NOT NULL` 必须带 `DEFAULT`，且 Entity 侧必须同步标注 `@ColumnInfo(defaultValue = ...)` 以保持导出 schema JSON 与迁移一致。
- **空态下拉刷新**：空态须作为 `LazyColumn` 的单个 `fillParentMaxSize` item，否则 `PullToRefreshBox` 无法触发下拉。
- **系统栏与 edge-to-edge**：`themes.xml`（含 `-night`）与 `Theme.kt` 的 `SideEffect` 需双侧对齐；edge-to-edge 是全局态，播放页退出只 show 系统栏，不还原 edge-to-edge。
- **M3 `AlertDialog`**：`confirmButton` 必须非空，单按钮弹窗也放 `confirmButton`。
- **文案与 `UiText`**：`UiText.asString()` 仅限 `@Composable` 作用域调用（`LaunchedEffect` 或语义块需先在组合体取值）；`strings.xml` 带参数时字面 `%` 写 `%%`、不带参数保持单个 `%`，首尾空格用双引号包裹。
