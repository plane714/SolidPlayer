package com.solidplayer.ui.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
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
private const val PREDICTIVE_FADE_IN_DURATION_MS = 150
private const val PREDICTIVE_FADE_OUT_DELAY_MS = 180
private const val PREDICTIVE_FADE_OUT_DURATION_MS = 120

/**
 * 预测性返回（侧滑手势）专用的线性曲线。
 *
 * 手势进度不是直接当位移用的：NavHost 把进度喂给 `SeekableTransitionState.seekTo`，
 * 转场会先按动画曲线取值、再映射到位移 / 缩放 / 透明度。用 FastOutSlowIn 这类
 * 「先快后慢」的曲线会让页面冲在手指前面；线性才能让**页面边缘紧贴手指进度**。
 */
private val PredictiveSlideSpec: FiniteAnimationSpec<IntOffset> =
    tween(durationMillis = PREDICTIVE_DURATION_MS, easing = LinearEasing)

private val PredictiveScaleSpec: FiniteAnimationSpec<Float> =
    tween(durationMillis = PREDICTIVE_DURATION_MS, easing = LinearEasing)

private val PredictiveFadeInSpec: FiniteAnimationSpec<Float> =
    tween(durationMillis = PREDICTIVE_FADE_IN_DURATION_MS, easing = LinearEasing)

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
 * 导航宿主。
 *
 * ## 双路径转场策略（守住播放页 `SurfaceView` 不变量，其余页面对齐 M3 / M3E 规范）
 *
 * 1. **普通 Compose 页面（首页 ↔ 文件夹页、首页 ↔ 设置一级页 ↔ 设置二级子页）**：
 *    - **前进 / 点击返回 / 返回键**：统一使用 [ExpressiveTheme.motion] 的 M3E Shared Axis X
 *      （`defaultSpatialSpec` 1/4 屏横向位移 + `defaultEffectsSpec` 淡入淡出，按布局方向镜像）。
 *    - **屏幕边缘返回手势（Android 13+ 预测性返回）**：由系统推送进度驱动 `SeekableTransitionState`，
 *      当前页朝手指相对侧枢轴微缩至 `0.88f` + 1/12 屏微移 + 尾段淡出，底层页以 `0.75f` 起淡入并
 *      同步 1/10 屏轻移入位，建立与系统返回一致的景深和空间连续性。
 *
 * 2. **播放页这条边（任意页 ↔ `Routes.PLAYER`）**：
 *    - 播放页视频画面走 `SurfaceView`，**不参与 Compose 图层的 alpha / scale 合成** ——
 *      半透明或缩放期间视频会以全不透明「穿透」控件层或戳出容器。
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
                slideInHorizontally(PredictiveSlideSpec) { if (fromLeft) -it / 10 else it / 10 } +
                    fadeIn(animationSpec = PredictiveFadeInSpec, initialAlpha = 0.75f)
            }
        },
        predictivePopExitTransition = { swipeEdge ->
            val fromLeft = swipeEdge == SWIPE_EDGE_LEFT
            if (involvesPlayer()) {
                slideOutHorizontally(PredictiveSlideSpec) { if (fromLeft) it else -it }
            } else {
                scaleOut(
                    animationSpec = PredictiveScaleSpec,
                    targetScale = 0.88f,
                    transformOrigin = TransformOrigin(
                        pivotFractionX = if (fromLeft) 1f else 0f,
                        pivotFractionY = 0.5f,
                    ),
                ) +
                    slideOutHorizontally(PredictiveSlideSpec) { if (fromLeft) it / 12 else -it / 12 } +
                    fadeOut(animationSpec = PredictiveFadeOutSpec)
            }
        },
    ) {

        composable(route = Routes.LIBRARY) {
            // 首页就是「自动发现的视频文件夹」，没有存储权限时用图三那张授权页挡住
            StorageAccessGate {
                FolderListScreen(
                    onOpenFolder = { path -> navController.navigate(Routes.folder(path)) },
                    onOpenPlayer = { mediaFileId -> navController.navigate(Routes.player(mediaFileId)) },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
        }

        composable(
            route = Routes.FOLDER,
            arguments = listOf(navArgument(Routes.FOLDER_ARG_PATH) { type = NavType.StringType }),
        ) {
            FolderDetailScreen(
                onBack = { navController.popBackStack() },
                onOpenPlayer = { mediaFileId -> navController.navigate(Routes.player(mediaFileId)) },
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenSection = { section ->
                    navController.navigate(Routes.settingsSection(section)) {
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(
            route = Routes.SETTINGS_SECTION,
            arguments = listOf(navArgument(Routes.SETTINGS_ARG_SECTION) { type = NavType.StringType }),
        ) { backStackEntry ->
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

        composable(
            route = Routes.PLAYER,
            arguments = listOf(navArgument(Routes.PLAYER_ARG_ID) { type = NavType.LongType }),
        ) {
            PlayerScreen(onBack = { navController.popBackStack() })
        }
    }
}
