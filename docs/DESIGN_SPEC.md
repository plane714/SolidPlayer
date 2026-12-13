# SolidPlayer UI 与主题设计规范（Material Design 3 & Material 3 Expressive）

> 本项目采用 **Kotlin + Jetpack Compose + Material 3** 开发，严格遵循 **Google Material Design 3（M3）** 官方规范，并在此基础上落地 **Material 3 Expressive（M3E）** 设计语言。
>
> 关联文档：[`ARCHITECTURE.md`](./ARCHITECTURE.md)（系统架构）｜ [`DEVELOPMENT.md`](./DEVELOPMENT.md)（构建与踩坑）
> 当前基线：`material3-android:1.4.0`（Compose BOM `2026.09.00`）｜ 最后核对：2026-12-08

---

## 一、技术要求

1. 使用 **Kotlin** 原生 Android 开发。
2. 100% 使用 **Jetpack Compose** 构建 UI，禁止使用 XML 布局作为主要 UI 实现方式（XML 仅限入口窗口主题、字符串/颜色资源、矢量/启动图标及备份规则等系统清单所需文件）。
3. 使用 **Jetpack Compose Material 3** 组件库（`androidx.compose.material3`）。
4. 仅使用**稳定版本**的 Compose BOM 与 Material 3 依赖，确保 Kotlin / Compose Compiler / Compose UI / Material 3 / AGP / Gradle 严格兼容。
5. **不盲目升级依赖**：本项目采用离线构建基线，任何依赖升级须有明确收益并验证离线缓存与全链路兼容性（见 [`MAINTENANCE.md`](./MAINTENANCE.md)）。

---

## 二、设计规范（M3 + M3E）

### 2.1 Material Design 3 基础规范

1. **完整 48 角色 `ColorScheme`**：统一管理 `primary` / `secondary` / `tertiary` / `background` / `surface` / `surfaceContainer*` / `error` / `outline` / `*Fixed*` 等全部语义角色。静态色板由种子 `#4C6FBF`（TonalSpot 变体）经 `scripts/gen-theme-palette.mjs` 生成并固化在 `Color.kt`。
2. **主题模式与动态取色**：支持「跟随系统 / 浅色 / 深色」三档模式与 Android 12+（API 31+）动态取色（默认开启；关闭或低于 API 31 时回落静态色板）。
3. **统一 Scale 与触控规范**：遵循 4dp / 8dp 间距网格、Shape Scale、Type Scale 与最小 `48dp × 48dp` 触控热区。
4. **优先采用官方组件**：如 `Button` / `FilledTonalButton` / `ElevatedButton` / `OutlinedButton` / `TextButton`、`Card`、`Surface`、`Scaffold`、`MediumTopAppBar`、`ListItem`、`SingleChoiceSegmentedButtonRow`、`Badge` / `BadgedBox`、`Slider`、`Switch`、`AlertDialog`、`DropdownMenu`、`SnackbarHost`、`PullToRefreshBox`。

### 2.2 Material 3 Expressive（M3E）设计语言

- **更有表现力的形状与分组容器**：运用大圆角容器、胶囊形（Pill）主按钮与计数条、以及外大内小的分组列表卡片圆角层级（首/中/尾圆角）。
- **弹簧物理动效**：以 Spatial / Effects Spring 替代生硬线性补间，覆盖页面切换、内容展开/收起、控制层切换与状态变化。
- **清晰的表面容器层次**：通过 `surfaceContainerLowest` → `surfaceContainerHighest` 与 Emphasized 字重区分前景与背景，减少扁平堆叠与多余硬分隔线。
- **克制使用强调色**：主操作、置顶标识、选中态与图标底板善用 `primaryContainer` / `secondaryContainer` / `tertiaryContainer`，避免高饱和色块造成视觉疲劳与过度装饰。

### 2.3 API 与依赖纪律（强制）

- **优先使用官方稳定 API**。
- **绝不虚构当前稳定版不存在的 API，也绝不随意引入 alpha / beta 依赖**。
- 对稳定版暂为 `internal` 或尚未公开的 M3E 令牌（如 `ExpressiveMotionTokens`、`largeIncreased` 等圆角、`*Emphasized` 字体），在 `ui/theme/` 中按官方参数维护**项目内对齐层**，待未来稳定版公开后平滑替换。

---

## 三、现行 UI 架构与共享组件

### 3.1 主题层（`app/src/main/java/com/solidplayer/ui/theme/`）

| 文件 | 职责与核心内容 |
|---|---|
| `Color.kt` | 浅/深两套完整 48 角色 `ColorScheme`（与 `res/values*/colors.xml` 窗口底色同源） |
| `Motion.kt` | 与官方 `ExpressiveMotionTokens` 一致的 6 档弹簧规范（见 §四） |
| `Shape.kt` | M3 5 档 `Shapes` + `ExpressiveShapes`（`largeIncreased = 20.dp`、`extraLargeIncreased = 32.dp`、`extraExtraLarge = 48.dp`、`full`、`groupedItem(index, count)`） |
| `Type.kt` | M3 15 档 `Typography` + `ExpressiveTypography`（15 档 Emphasized 强调样式） |
| `Theme.kt` | `SolidPlayerTheme(themeMode, dynamicColor)`、`ExpressiveTheme` 访问入口、`LocalOverlayColorScheme`（播放页专用深色档）及系统栏/窗口底色同步 `SideEffect` |

### 3.2 共享组件层（`app/src/main/java/com/solidplayer/ui/common/`）

跨页面复用的 UI 组件统一沉淀于 `ui/common/`，避免页面重复实现：

| 文件 | 共享能力 |
|---|---|
| `EmptyStateView.kt` | `EmptyStateView`（80dp 大圆角图标底板 + 弹簧状态切换 + 胶囊按钮）与 `InlineLoadingRow` |
| `ExpressiveGroupedList.kt` | `ExpressiveGroupedSection`、`ExpressiveGroupedCard`、`ExpressiveGroupedItem`（外 20dp / 内 4dp 分组圆角 + 2dp 间隙 + 40dp 图标底板） |
| `ExpressiveBannerCard.kt` | `ExpressiveBannerCard`、`ExpressiveLabeledSlider` 及宽屏内容限宽 `expressiveReadableWidth()`（最大 640dp） |
| `UiText.kt` | `UiText.Raw` / `UiText.Res(resId, args)`，统一 ViewModel 到 Compose 的资源字符串解析 |
| `VideoThumbnails.kt` / `ThumbnailCacheStore.kt` | 缩略图异步抽帧、内存 `LruCache` 与磁盘缓存 |

---

## 四、`material3 1.4.0` 公开 API 边界与弹簧令牌（实测核验）

| 类别 | `material3 1.4.0` **已公开稳定 API** | `material3 1.4.0` **未公开（`internal` 或不存在，禁止调用）** |
|---|---|---|
| 主题与动效 | `MaterialTheme(colorScheme, shapes, typography)`、48 角色 `ColorScheme`、`dynamicLightColorScheme` / `dynamicDarkColorScheme` | `MaterialExpressiveTheme`、`MaterialTheme.motionScheme`、`MotionScheme.expressive()` |
| 形状与字体 | `Shapes`（5 档）、`Typography`（15 档） | `Shapes.largeIncreased` / `extraLargeIncreased` / `extraExtraLarge`、`Typography.*Emphasized` |
| 顶栏与导航 | `TopAppBar`、`CenterAlignedTopAppBar`、`MediumTopAppBar`、`LargeTopAppBar`、`BottomAppBar`、`NavigationBar`、`ShortNavigationBar`、`NavigationRail`、`WideNavigationRail` | `MediumFlexibleTopAppBar`、`LargeFlexibleTopAppBar`、`TwoRowsTopAppBar`、`FlexibleBottomAppBar` |
| 按钮与输入 | `Button`、`FilledTonalButton`、`ElevatedButton`、`OutlinedButton`、`TextButton`、`IconButton`、`FilledIconButton`、`FilledTonalIconButton`、`OutlinedIconButton`、`FloatingActionButton`、`ExtendedFloatingActionButton`、`SingleChoiceSegmentedButtonRow`、`MultiChoiceSegmentedButtonRow`、`SegmentedButton`、`Slider`、`Switch`、`RadioButton`、`OutlinedTextField` | `ButtonGroup`、`ToggleButton`、`SplitButtonLayout`、`FloatingToolbar`、`FloatingActionButtonMenu`、`VerticalSlider` |
| 反馈与容器 | `Card`、`ElevatedCard`、`OutlinedCard`、`Surface`、`ListItem`、`Badge`、`BadgedBox`、`AlertDialog`、`ModalBottomSheet`、`DropdownMenu`、`SnackbarHost`、`PullToRefreshBox`、`LinearProgressIndicator`、`CircularProgressIndicator`、`Carousel` | `LoadingIndicator`、`ContainedLoadingIndicator`、`LinearWavyProgressIndicator`、`CircularWavyProgressIndicator` |

**项目内标准弹簧令牌**（定义于 `ui/theme/Motion.kt`，由 `ExpressiveTheme.motion` 暴露，单测 `ExpressiveThemeTokensTest` 守护；含 6 档官方对齐 M3E 令牌 + 1 档全屏推拉专用的 `noOvershootSpatial`）：

| 令牌 | 参数 | 典型用途 |
|---|---|---|
| `defaultSpatial` | `spring(dampingRatio = 0.8f, stiffness = 380f)` | 普通页面 Shared Axis X 切换、面板滑入滑出、卡片展开 |
| `noOvershootSpatial` | `spring(dampingRatio = 1.0f, stiffness = 380f)` | 播放页全屏贴边推拉转场（临界阻尼无过冲，防止边缘露出底色缝） |
| `fastSpatial` | `spring(dampingRatio = 0.6f, stiffness = 800f)` | 轻快微交互、小型图标/状态弹动 |
| `slowSpatial` | `spring(dampingRatio = 0.8f, stiffness = 200f)` | 大范围容器过渡 |
| `defaultEffects` | `spring(dampingRatio = 1.0f, stiffness = 1600f)` | 透明度/颜色过渡（无过冲） |
| `fastEffects` | `spring(dampingRatio = 1.0f, stiffness = 3800f)` | 瞬时显隐反馈 |
| `slowEffects` | `spring(dampingRatio = 1.0f, stiffness = 800f)` | 柔和背景淡变 |

---

## 五、开发约束与不可破坏的 UI 不变量

每次新增页面、修改组件或重构 UI 时，必须遵守以下硬约束：

1. **禁止散落硬编码**：颜色、字号、圆角、动效统一经 `MaterialTheme` 与 `ExpressiveTheme` 取值；压在视频画面上的专用浮层配色集中收敛在播放页 `Overlay` 常量对象中。
2. **保持窗口与 edge-to-edge 一致**：不得破坏状态栏/导航栏图标明暗同步与 `safeDrawingPadding()`；播放页退出只恢复系统栏可见，不还原 edge-to-edge 状态。
3. **保留 `FolderRow` 性能与手势不变量**：首页文件夹行刻意不改用重量级 `ListItem`，保持轻量节点结构、分隔线 `drawBehind` 与自研 `awaitPressIntent` / `dragUntilUp` 拖拽手势。
4. **保留 `PlayerScreen` 深色浮层与 `SurfaceView` 转场不变量**：
   - 播放页整体包裹 `MaterialTheme(colorScheme = LocalOverlayColorScheme.current)`，不受应用浅色模式影响；
   - 涉及播放页的进出转场必须保持无过冲纯位移（`noOvershootSpatial` 贴边推拉），预测性返回保持线性跟手纯位移，**禁止改回淡入淡出或缩放**，否则 `SurfaceView` 会穿透半透明/缩放图层；
   - 其余普通 Compose 路由（媒体库首页、文件夹详情、设置一级菜单、设置二级子页）由 `AppNav` 两阶段预测性返回宿主 + `NavTransitionMath` 统一驱动：侧滑不放时当前页居中偏非起手侧跟手缩至 `0.89f`、前 18% 进度显现 `32.dp` 大圆角 + `18.dp` 阴影 + `outlineVariant` 细描边并支持轻度纵向浮动，**全程保持 `alpha = 1f` 实体不虚化**，底层页保持 `1f` 全屏并叠 `0.20f` 暗幕；松手提交从当前姿态零跳帧续接缩出淡出，取消则平滑弹回全屏直角；前进与点击返回分别采用轻快卡片浮入与同源小窗收起；
   - 缩略图时长角标与画面叠加文字维持深色半透明底 + 白字对比度语义。
5. **宽屏与多模式自检**：每次 UI 改动后，必须核对浅色模式、深色模式、动态取色开/关，以及竖屏/横屏/宽屏（640dp 限宽）下的排版与触控热区。
6. **文案必须资源化**：`app` 模块新增界面文字与无障碍描述统一写入 `app/src/main/res/values/strings.xml`，禁止硬编码中文文案。
