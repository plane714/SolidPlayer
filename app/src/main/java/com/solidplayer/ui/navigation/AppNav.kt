package com.solidplayer.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.solidplayer.ui.library.FolderDetailScreen
import com.solidplayer.ui.library.FolderListScreen
import com.solidplayer.ui.permission.StorageAccessGate
import com.solidplayer.ui.player.PlayerScreen
import com.solidplayer.ui.settings.SettingsDetailScreen
import com.solidplayer.ui.settings.SettingsScreen
import com.solidplayer.ui.settings.SettingsSection
import com.solidplayer.ui.settings.SettingsViewModel
import com.solidplayer.ui.theme.ExpressiveShapes
import com.solidplayer.ui.theme.ExpressiveTheme

object Routes {
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val SETTINGS_ARG_SECTION = "section"
    const val SETTINGS_SECTION = "settings/{$SETTINGS_ARG_SECTION}"
    const val PLAYER_ARG_ID = "mediaFileId"
    const val PLAYER = "player/{$PLAYER_ARG_ID}"

    /** 文件夹详情：参数是**绝对路径**，必须整体编码（见 [folder]）。 */
    const val FOLDER_ARG_PATH = "folderPath"
    const val FOLDER = "folder/{$FOLDER_ARG_PATH}"

    fun player(mediaFileId: Long): String = "player/$mediaFileId"

    fun settingsSection(section: SettingsSection): String = "settings/${section.name}"

    /**
     * 目录路径里带 `/`，直接拼进路由会把它当成路径分隔符，
     * 「folder/A/B/C」就匹配不上只有一个参数位的 `folder/{folderPath}` 了。
     */
    fun folder(path: String): String = "folder/${Uri.encode(path)}"
}

private const val PREDICTIVE_DURATION_MS = 300
private const val PREDICTIVE_CARD_RAMP_MS = 75
private const val PREDICTIVE_FADE_OUT_DELAY_MS = 215
private const val PREDICTIVE_FADE_OUT_DURATION_MS = 85
private const val PREDICTIVE_CARD_TARGET_SCALE = 0.80f
private const val PREDICTIVE_UNDERLAY_INITIAL_SCALE = 1.03f
private const val PREDICTIVE_CARD_BORDER_ALPHA = 0.45f
private const val PREDICTIVE_UNDERLAY_SCRIM_ALPHA = 0.28f
private val PREDICTIVE_CARD_ELEVATION_DP = 16.dp

/**
 * 预测性返回（侧滑手势）专用的线性曲线。
 *
 * 手势进度不是直接当位移用的：NavHost 把进度喂给 `SeekableTransitionState.seekTo`，
 * 转场会先按动画曲线取值、再映射到位移 / 缩放 / 圆角 / 阴影 / 透明度。用 FastOutSlowIn
 * 这类「先快后慢」的曲线会让页面冲在手指前面；线性才能让**小窗形态紧贴手指进度**。
 */
private val PredictiveSlideSpec: FiniteAnimationSpec<IntOffset> =
    tween(durationMillis = PREDICTIVE_DURATION_MS, easing = LinearEasing)

private val PredictiveScaleSpec: FiniteAnimationSpec<Float> =
    tween(durationMillis = PREDICTIVE_DURATION_MS, easing = LinearEasing)

private val PredictiveCardDpSpec: FiniteAnimationSpec<Dp> =
    tween(durationMillis = PREDICTIVE_CARD_RAMP_MS, easing = LinearEasing)

private val PredictiveCardAlphaSpec: FiniteAnimationSpec<Float> =
    tween(durationMillis = PREDICTIVE_CARD_RAMP_MS, easing = LinearEasing)

private val PredictiveScrimSpec: FiniteAnimationSpec<Float> =
    tween(durationMillis = PREDICTIVE_DURATION_MS, easing = LinearEasing)

private val PredictiveFadeOutSpec: FiniteAnimationSpec<Float> =
    tween(
        durationMillis = PREDICTIVE_FADE_OUT_DURATION_MS,
        delayMillis = PREDICTIVE_FADE_OUT_DELAY_MS,
        easing = LinearEasing,
    )

/**
 * `BackEvent.EDGE_LEFT`：返回手势从**左**边缘起手（LTR 布局下的常态）。
 * 另一档是 `EDGE_RIGHT`（1），RTL 布局 / 反手操作时出现。
 *
 * 不直接引用 `android.window.BackEvent` 的常量：那是 API 33 才有的类，
 * 引用它要么被 lint 拦下、要么得加 `@RequiresApi`；而它本来就是编译期内联的
 * `public static final int`，这里按值声明并注明出处即可。
 */
private const val SWIPE_EDGE_LEFT = 0

private fun AnimatedContentTransitionScope<NavBackStackEntry>.involvesPlayer(): Boolean =
    initialState.destination.route == Routes.PLAYER || targetState.destination.route == Routes.PLAYER

/**
 * 判定当前页是否正处于「预测性返回手势驱动的退场起始/预览期」。
 *
 * 仅当 `NavHost` 的 `SeekableTransitionState` 已开始朝 [EnterExitState.PostExit] 寻址、
 * 而 `popBackStack()` 尚未执行（`activeEntryId == entryId`）时为 `true`。
 * 普通前进或点击返回箭头会先更新栈顶条目再播转场，不会误判。
 */
internal fun isPredictiveBackExitStart(
    currentState: EnterExitState,
    targetState: EnterExitState,
    activeEntryId: String?,
    entryId: String,
): Boolean =
    currentState == EnterExitState.Visible &&
        targetState == EnterExitState.PostExit &&
        activeEntryId == entryId

/**
 * 判定当前底层页是否正被「非播放页的预测性返回手势」揭露出来。
 *
 * 排除来自 `Routes.PLAYER` 的预测性返回，确保播放页线性侧滑退出时不给底层页叠加暗幕。
 */
internal fun isPredictiveBackRevealStart(
    currentState: EnterExitState,
    targetState: EnterExitState,
    activeEntryId: String?,
    activeRoute: String?,
    entryId: String,
): Boolean =
    currentState == EnterExitState.PreEnter &&
        targetState == EnterExitState.Visible &&
        activeEntryId != null &&
        activeEntryId != entryId &&
        activeRoute != Routes.PLAYER

/**
 * 锁存预测性返回标记：拖拽期间即刻激活；松手提交触发 `popBackStack()` 后至动画结束前
 * 保持 `true` 避免视觉闪烁；动画归位或完成（[isSettled]）后自动清零。
 */
internal fun resolvePredictiveFlag(
    isSeeking: Boolean,
    isSettled: Boolean,
    latched: Boolean,
): Boolean = isSeeking || (!isSettled && latched)

private class PredictiveTransitionLatch {
    var exit: Boolean = false
    var reveal: Boolean = false
}

/**
 * 为普通 Compose 路由提供 Android Cross-Activity / M3 Pre-commit 风格的「悬浮小窗」
 * 预测性返回绘制容器（大圆角、投影、细描边与底层暗幕）。
 *
 * 所有动态值均通过 `State.value` 仅在 `graphicsLayer` 与 `drawWithContent` 阶段读取，
 * 拖动过程中不触发页面内容重组。**禁止用于 `Routes.PLAYER`**。
 */
@Composable
private fun AnimatedContentScope.PredictiveBackPageContainer(
    navController: NavHostController,
    entryId: String,
    content: @Composable () -> Unit,
) {
    val latch = remember(entryId) { PredictiveTransitionLatch() }
    val activeEntry = navController.currentBackStackEntry
    val activeEntryId = activeEntry?.id
    val activeRoute = activeEntry?.destination?.route

    val currentState = transition.currentState
    val targetState = transition.targetState
    val isSettled = currentState == targetState

    val isSeekingExit = isPredictiveBackExitStart(
        currentState = currentState,
        targetState = targetState,
        activeEntryId = activeEntryId,
        entryId = entryId,
    )
    val isSeekingReveal = isPredictiveBackRevealStart(
        currentState = currentState,
        targetState = targetState,
        activeEntryId = activeEntryId,
        activeRoute = activeRoute,
        entryId = entryId,
    )

    val isPredictiveExit = resolvePredictiveFlag(isSeekingExit, isSettled, latch.exit)
    val isPredictiveReveal = resolvePredictiveFlag(isSeekingReveal, isSettled, latch.reveal)

    SideEffect {
        latch.exit = isPredictiveExit
        latch.reveal = isPredictiveReveal
    }

    val cornerRadiusState = transition.animateDp(
        transitionSpec = { PredictiveCardDpSpec },
        label = "PredictiveCardCorner",
    ) { state ->
        if (isPredictiveExit && state == EnterExitState.PostExit) {
            ExpressiveShapes.EXTRA_LARGE_INCREASED_DP
        } else {
            0.dp
        }
    }

    val elevationState = transition.animateDp(
        transitionSpec = { PredictiveCardDpSpec },
        label = "PredictiveCardElevation",
    ) { state ->
        if (isPredictiveExit && state == EnterExitState.PostExit) {
            PREDICTIVE_CARD_ELEVATION_DP
        } else {
            0.dp
        }
    }

    val borderAlphaState = transition.animateFloat(
        transitionSpec = { PredictiveCardAlphaSpec },
        label = "PredictiveCardBorderAlpha",
    ) { state ->
        if (isPredictiveExit && state == EnterExitState.PostExit) {
            PREDICTIVE_CARD_BORDER_ALPHA
        } else {
            0f
        }
    }

    val scrimAlphaState = transition.animateFloat(
        transitionSpec = { PredictiveScrimSpec },
        label = "PredictiveUnderlayScrimAlpha",
    ) { state ->
        if (isPredictiveReveal && state == EnterExitState.PreEnter) {
            PREDICTIVE_UNDERLAY_SCRIM_ALPHA
        } else {
            0f
        }
    }

    val fullWindowShape = ExpressiveTheme.shapes.extraLargeIncreased
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val corner = cornerRadiusState.value
                val elev = elevationState.value
                if (corner > 0.dp || elev > 0.dp) {
                    shape = if (corner >= ExpressiveShapes.EXTRA_LARGE_INCREASED_DP) {
                        fullWindowShape
                    } else {
                        RoundedCornerShape(corner)
                    }
                    clip = corner > 0.dp
                    shadowElevation = elev.toPx()
                } else {
                    shape = RectangleShape
                    clip = false
                    shadowElevation = 0f
                }
            }
            .drawWithContent {
                drawContent()
                val borderAlpha = borderAlphaState.value
                val cornerPx = cornerRadiusState.value.toPx()
                if (borderAlpha > 0.001f && cornerPx > 0f) {
                    val strokePx = 1.dp.toPx()
                    val insetPx = strokePx / 2f
                    drawRoundRect(
                        color = outlineColor.copy(alpha = borderAlpha),
                        topLeft = Offset(insetPx, insetPx),
                        size = Size(
                            width = (size.width - strokePx).coerceAtLeast(0f),
                            height = (size.height - strokePx).coerceAtLeast(0f),
                        ),
                        cornerRadius = CornerRadius(
                            x = (cornerPx - insetPx).coerceAtLeast(0f),
                            y = (cornerPx - insetPx).coerceAtLeast(0f),
                        ),
                        style = Stroke(width = strokePx),
                    )
                }
                val scrimAlpha = scrimAlphaState.value
                if (scrimAlpha > 0.001f) {
                    drawRect(color = Color.Black.copy(alpha = scrimAlpha))
                }
            },
    ) {
        content()
    }
}

/**
 * 导航宿主。
 *
 * ## 双路径转场策略（守住播放页 `SurfaceView` 不变量，其余页面对齐 M3 / M3E 规范）
 *
 * 1. **普通 Compose 页面（首页 ↔ 文件夹页、首页 ↔ 设置一级页 ↔ 设置二级子页）**：
 *    - **前进 / 点击返回 / 返回键**：统一使用 [ExpressiveTheme.motion] 的 M3E Shared Axis X
 *      （`defaultSpatialSpec` 1/4 屏横向位移 + `defaultEffectsSpec` 淡入淡出，按布局方向镜像）。
 *    - **屏幕边缘返回手势（Android 13+ 预测性返回）**：采用「悬浮小窗缩放预览」——
 *      当前页居中微缩至 `0.80f` + 1/25 屏轻度跟手偏移，并经 [PredictiveBackPageContainer]
 *      在前 25% 进度快速切换为 `32.dp` 大圆角、`16.dp` 阴影与 `outlineVariant` 细描边悬浮卡片，
 *      预览阶段保持实体不虚化、松手提交尾段淡出；底层页由 `1.03f` 平滑归位至 `1.0f` 并褪去
 *      `0.28f` 暗色遮罩。
 *
 * 2. **播放页这条边（任意页 ↔ `Routes.PLAYER`）**：
 *    - 播放页视频画面走 `SurfaceView`，**不参与 Compose 图层的 alpha / scale / 圆角裁剪合成** ——
 *      半透明、缩放或圆角裁剪期间视频会以全不透明「穿透」控件层或戳出容器。
 *    - 因此进出播放页强制走**无过冲纯位移**（`noOvershootSpatialSpec` 临界阻尼 100% 整页贴边推拉）；
 *      预测性返回时也退化为**线性跟手整页横滑**（`PredictiveSlideSpec`，方向跟随起手边缘），
 *      整页作为不透明平面移动，与推入完全互逆。
 *
 * ## 返回后的列表状态
 *
 * 每个路由的内容都包在 NavHost 的 `SaveableStateProvider` 里（按 back stack
 * entry 的稳定 id 存取）：离开页面再返回时，同一个 entry 重新入组合，
 * `rememberSaveable` 状态（LazyColumn 滚动位置、MediumTopAppBar 折叠状态等）原样恢复。
 */
@Composable
fun SolidPlayerNavHost(navController: NavHostController = rememberNavController()) {
    val motion = ExpressiveTheme.motion
    val directionSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1

    NavHost(
        navController = navController,
        startDestination = Routes.LIBRARY,
        enterTransition = {
            if (involvesPlayer()) {
                slideInHorizontally(motion.noOvershootSpatialSpec()) { it * directionSign }
            } else {
                slideInHorizontally(motion.defaultSpatialSpec()) { it / 4 * directionSign } +
                    fadeIn(motion.defaultEffectsSpec())
            }
        },
        exitTransition = {
            if (involvesPlayer()) {
                slideOutHorizontally(motion.noOvershootSpatialSpec()) { -it * directionSign }
            } else {
                slideOutHorizontally(motion.defaultSpatialSpec()) { -it / 4 * directionSign } +
                    fadeOut(motion.defaultEffectsSpec())
            }
        },
        popEnterTransition = {
            if (involvesPlayer()) {
                slideInHorizontally(motion.noOvershootSpatialSpec()) { -it * directionSign }
            } else {
                slideInHorizontally(motion.defaultSpatialSpec()) { -it / 4 * directionSign } +
                    fadeIn(motion.defaultEffectsSpec())
            }
        },
        popExitTransition = {
            if (involvesPlayer()) {
                slideOutHorizontally(motion.noOvershootSpatialSpec()) { it * directionSign }
            } else {
                slideOutHorizontally(motion.defaultSpatialSpec()) { it / 4 * directionSign } +
                    fadeOut(motion.defaultEffectsSpec())
            }
        },
        predictivePopEnterTransition = { swipeEdge ->
            val fromLeft = swipeEdge == SWIPE_EDGE_LEFT
            if (involvesPlayer()) {
                slideInHorizontally(PredictiveSlideSpec) { if (fromLeft) -it else it }
            } else {
                scaleIn(
                    animationSpec = PredictiveScaleSpec,
                    initialScale = PREDICTIVE_UNDERLAY_INITIAL_SCALE,
                )
            }
        },
        predictivePopExitTransition = { swipeEdge ->
            val fromLeft = swipeEdge == SWIPE_EDGE_LEFT
            if (involvesPlayer()) {
                slideOutHorizontally(PredictiveSlideSpec) { if (fromLeft) it else -it }
            } else {
                scaleOut(
                    animationSpec = PredictiveScaleSpec,
                    targetScale = PREDICTIVE_CARD_TARGET_SCALE,
                    transformOrigin = TransformOrigin.Center,
                ) +
                    slideOutHorizontally(PredictiveSlideSpec) { if (fromLeft) it / 25 else -it / 25 } +
                    fadeOut(animationSpec = PredictiveFadeOutSpec)
            }
        },
    ) {

        composable(route = Routes.LIBRARY) { backStackEntry ->
            PredictiveBackPageContainer(navController = navController, entryId = backStackEntry.id) {
                // 首页就是「自动发现的视频文件夹」，没有存储权限时用图三那张授权页挡住
                StorageAccessGate {
                    FolderListScreen(
                        onOpenFolder = { path -> navController.navigate(Routes.folder(path)) },
                        onOpenPlayer = { mediaFileId -> navController.navigate(Routes.player(mediaFileId)) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    )
                }
            }
        }

        composable(
            route = Routes.FOLDER,
            arguments = listOf(navArgument(Routes.FOLDER_ARG_PATH) { type = NavType.StringType }),
        ) { backStackEntry ->
            PredictiveBackPageContainer(navController = navController, entryId = backStackEntry.id) {
                FolderDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenPlayer = { mediaFileId -> navController.navigate(Routes.player(mediaFileId)) },
                )
            }
        }

        composable(Routes.SETTINGS) { backStackEntry ->
            PredictiveBackPageContainer(navController = navController, entryId = backStackEntry.id) {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenSection = { section ->
                        navController.navigate(Routes.settingsSection(section)) {
                            launchSingleTop = true
                        }
                    },
                )
            }
        }

        composable(
            route = Routes.SETTINGS_SECTION,
            arguments = listOf(navArgument(Routes.SETTINGS_ARG_SECTION) { type = NavType.StringType }),
        ) { backStackEntry ->
            PredictiveBackPageContainer(navController = navController, entryId = backStackEntry.id) {
                val section = SettingsSection.fromRouteArg(
                    backStackEntry.arguments?.getString(Routes.SETTINGS_ARG_SECTION),
                ) ?: SettingsSection.APPEARANCE
                val settingsEntry = remember(backStackEntry) {
                    runCatching { navController.getBackStackEntry(Routes.SETTINGS) }.getOrNull()
                }
                val settingsViewModel: SettingsViewModel = if (settingsEntry != null) {
                    hiltViewModel(settingsEntry)
                } else {
                    hiltViewModel()
                }
                SettingsDetailScreen(
                    section = section,
                    onBack = { navController.popBackStack() },
                    viewModel = settingsViewModel,
                )
            }
        }

        composable(
            route = Routes.PLAYER,
            arguments = listOf(navArgument(Routes.PLAYER_ARG_ID) { type = NavType.LongType }),
        ) {
            PlayerScreen(onBack = { navController.popBackStack() })
        }
    }
}
