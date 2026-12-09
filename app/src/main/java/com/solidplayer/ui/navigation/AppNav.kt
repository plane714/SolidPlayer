package com.solidplayer.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.IntOffset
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
import com.solidplayer.ui.settings.SettingsScreen

object Routes {
    const val LIBRARY = "library"
    const val SETTINGS = "settings"
    const val PLAYER_ARG_ID = "mediaFileId"
    const val PLAYER = "player/{$PLAYER_ARG_ID}"

    /** 文件夹详情：参数是**绝对路径**，必须整体编码（见 [folder]）。 */
    const val FOLDER_ARG_PATH = "folderPath"
    const val FOLDER = "folder/{$FOLDER_ARG_PATH}"

    fun player(mediaFileId: Long): String = "player/$mediaFileId"

    /**
     * 目录路径里带 `/`，直接拼进路由会把它当成路径分隔符，
     * 「folder/A/B/C」就匹配不上只有一个参数位的 `folder/{folderPath}` 了。
     */
    fun folder(path: String): String = "folder/${Uri.encode(path)}"
}

/**
 * 播放页这条边（文件夹页 ↔ 播放页）四个方向共用的时长与曲线。
 *
 * 前进（播放页从右滑入）与让位（底下的页面向左滑出）两侧必须共用同一条曲线：
 * 播放页的左边缘要全程贴着上一页的右边缘一起推进（经典 push），
 * 曲线不一致中途就会露出一条底色缝。
 *
 * 位移动画的规格是 `FiniteAnimationSpec<IntOffset>`（新版 Compose 把横向滑动的
 * 动画值改成了偏移量），不是 `Int`。
 */
private val PlayerPushSpec: FiniteAnimationSpec<IntOffset> =
    tween(durationMillis = 300, easing = FastOutSlowInEasing)

/**
 * 预测性返回（侧滑手势）那一组滑入/滑出专用的曲线：**线性**。
 *
 * 手势进度不是直接当位移用的：NavHost 把进度喂给 `SeekableTransitionState.seekTo`，
 * 转场会先按动画曲线取值、再映射到位移。用 FastOutSlowIn 这类「先快后慢」的曲线，
 * 手指才挪 20% 页面就已经滑出去一半 —— 页面永远冲在手指前面；线性才能让
 * **页面边缘贴着手指走**，这正是侧滑返回该有的手感（系统的跨 Activity
 * 预测性返回动画也是按手势进度线性驱动的）。
 */
private val PredictivePopSpec: FiniteAnimationSpec<IntOffset> =
    tween(durationMillis = 300, easing = LinearEasing)

/**
 * `BackEvent.EDGE_LEFT`：返回手势从**左**边缘起手（LTR 布局下的常态）。
 * 另一档是 `EDGE_RIGHT`（1），RTL 布局 / 反手操作时出现。
 *
 * 不直接引用 `android.window.BackEvent` 的常量：那是 API 33 才有的类，
 * 引用它要么被 lint 拦下、要么得加 `@RequiresApi`；而它本来就是编译期内联的
 * `public static final int`，这里按值声明并注明出处即可。
 */
private const val SWIPE_EDGE_LEFT = 0

/**
 * 导航宿主。
 *
 * ## 返回的两条路径（AndroidX 各有默认，这里只覆盖播放页那条边）
 *
 * 1. **屏幕边缘返回手势（Android 13+ 预测性返回）**：manifest 里
 *    `enableOnBackInvokedCallback="true"` 打开系统通道后，NavHost 内置的
 *    `NavHostEventHandler` 会收到系统推来的手势进度与起手边缘，并用一个
 *    可寻址转场（`SeekableTransitionState`）驱动 pop 过渡 —— 手指拖动时页面
 *    **跟手**预览、松手提交、中途放弃则滑回原位。整套机制是 Navigation Compose
 *    的内置能力，这里只声明「手势期间用哪组转场」
 *    （`predictivePopEnter/ExitTransition`，本版本只能在 NavHost 一级声明）。
 *
 *    AndroidX 默认给的是「当前页缩到 90% + 上一页淡入」——但播放页的画面走
 *    SurfaceView，**不参与 Compose 图层的 alpha/scale 合成**（见 PLAYER 路由的
 *    说明），缩放会让全尺寸的视频「戳出」缩小中的页面。所以这里统一换成
 *    **跟手滑动**：位移是唯一已验证能带着 SurfaceView 走的变换（Android 12+
 *    Surface 位置随视图帧同步，与前进方向的推入动画同一依据），方向跟随起手
 *    边缘（swipeEdge 参数），与推入正好互逆 —— 全 App 一条规则：侧滑返回 = 页面跟手滑。
 *
 * 2. **返回键 / 顶栏返回箭头（没有手势进度）**：走各路由自己的
 *    `popEnter/popExitTransition`。未声明的路由（媒体库 ↔ 文件夹、媒体库 ↔ 设置）
 *    用 NavHost 默认的淡入淡出；只有播放页那条边声明了滑动（同样因为 SurfaceView）。
 *
 * ## 返回后的列表状态
 *
 * 每个路由的内容都包在 NavHost 的 `SaveableStateProvider` 里（按 back stack
 * entry 的稳定 id 存取）：进播放页时文件夹页离开组合、其 `rememberSaveable`
 * 状态（LazyColumn 的滚动位置、MediumTopAppBar 的折叠位置）被暂存；返回时
 * 同一个 entry 重新入组合，状态原样恢复 —— 不需要手工搬运滚动位置。
 */
@Composable
fun SolidPlayerNavHost(navController: NavHostController = rememberNavController()) {
    NavHost(
        navController = navController,
        startDestination = Routes.LIBRARY,
        // 手势返回的转场是 NavHost 一级的（见上）：上一页从起手边缘滑入，
        // 当前页朝手指方向滑出。左边缘起手 → 上一页从左进、当前页向右走，
        // 与「播放页从右推入」互为逆过程；RTL（右边缘起手）自动镜像。
        predictivePopEnterTransition = { swipeEdge ->
            if (swipeEdge == SWIPE_EDGE_LEFT) {
                slideInHorizontally(PredictivePopSpec) { -it }
            } else {
                slideInHorizontally(PredictivePopSpec) { it }
            }
        },
        predictivePopExitTransition = { swipeEdge ->
            if (swipeEdge == SWIPE_EDGE_LEFT) {
                slideOutHorizontally(PredictivePopSpec) { it }
            } else {
                slideOutHorizontally(PredictivePopSpec) { -it }
            }
        },
    ) {

        composable(
            route = Routes.LIBRARY,
            // 从首页搜索结果直接点开播放页时，与文件夹页 → 播放页保持同一组经典 push/pop 位移，
            // 避免 SurfaceView 在默认淡入淡出期间穿透控件层；进入文件夹/设置页仍沿用默认转场。
            exitTransition = {
                if (targetState.destination.route == Routes.PLAYER) {
                    slideOutHorizontally(PlayerPushSpec) { -it }
                } else {
                    null
                }
            },
            popEnterTransition = {
                if (initialState.destination.route == Routes.PLAYER) {
                    slideInHorizontally(PlayerPushSpec) { -it }
                } else {
                    null
                }
            },
        ) {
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
            // 文件夹页 ↔ 播放页这条边的四个方向都配成经典 push/pop：
            // 进播放页时本页向左滑出让位（与播放页的 enterTransition 一组）；
            // 返回（返回键 / 顶栏箭头）时本页从左滑回（与播放页的 popExitTransition 一组）。
            // 两侧共用 [PlayerPushSpec]，页面边缘全程贴合，不露底色。
            // 文件夹页的前进导航只有「进播放页」这一条边，所以可以无条件写死。
            exitTransition = { slideOutHorizontally(PlayerPushSpec) { -it } },
            popEnterTransition = { slideInHorizontally(PlayerPushSpec) { -it } },
        ) {
            FolderDetailScreen(
                onBack = { navController.popBackStack() },
                onOpenPlayer = { mediaFileId -> navController.navigate(Routes.player(mediaFileId)) },
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Routes.PLAYER,
            arguments = listOf(navArgument(Routes.PLAYER_ARG_ID) { type = NavType.LongType }),
            // 播放页整页从屏幕右侧推入（从右往左移入），底下的文件夹页同步向左让位。
            //
            // **为什么用位移、不用默认的 700ms 淡入**：视频画面走 SurfaceView，不参与
            // Compose 图层的 alpha 合成 —— 淡入期间控件与加载遮罩都是半透明，而视频一旦
            // 就绪就以全不透明「穿透」页面亮起来，表现为「视频比控件还早出现、突然从黑屏
            // 里蹦出来」。纯位移对 SurfaceView 同样生效（Android 12+ Surface 位置随视图帧
            // 同步；且滑动这几百毫秒里视频通常还没揭示，见 PlayerScreen 的启动门控），
            // 整页作为一块不透明的板移动，控件与画面不存在谁先谁后。
            //
            // 返回方向（popExitTransition）同理：默认的淡出会让视频以全不透明
            // 「浮」在渐隐的页面之上，这里改成向右滑出，与推入互逆。
            enterTransition = { slideInHorizontally(PlayerPushSpec) { it } },
            popExitTransition = { slideOutHorizontally(PlayerPushSpec) { it } },
        ) {
            PlayerScreen(onBack = { navController.popBackStack() })
        }
    }
}
