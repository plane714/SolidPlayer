package com.solidplayer.ui.navigation

import android.net.Uri
import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.LocalOwnersProvider
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.createGraph
import androidx.navigation.navArgument
import com.solidplayer.ui.library.FolderDetailScreen
import com.solidplayer.ui.library.FolderListScreen
import com.solidplayer.ui.permission.StorageAccessGate
import com.solidplayer.ui.player.PlayerScreen
import com.solidplayer.ui.settings.SettingsDetailScreen
import com.solidplayer.ui.settings.SettingsScreen
import com.solidplayer.ui.settings.SettingsSection
import com.solidplayer.ui.settings.SettingsViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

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

private sealed interface NavTransitionPhase {
    data object Idle : NavTransitionPhase

    class PredictiveDragging(
        val exiting: NavBackStackEntry,
        val underlay: NavBackStackEntry,
    ) : NavTransitionPhase {
        var progress by mutableFloatStateOf(0f)
        var fromLeft by mutableStateOf(true)
    }

    class PredictiveCancelling(
        val id: Long,
        val exiting: NavBackStackEntry,
        val underlay: NavBackStackEntry,
        val fromLeft: Boolean,
        val progressAnim: Animatable<Float, AnimationVector1D>,
    ) : NavTransitionPhase

    class PredictiveCommit(
        val id: Long,
        val exiting: NavBackStackEntry,
        val underlay: NavBackStackEntry,
        val startProgress: Float,
        val fromLeft: Boolean,
        val anim: Animatable<Float, AnimationVector1D>,
    ) : NavTransitionPhase

    class TapPop(
        val id: Long,
        val exiting: NavBackStackEntry,
        val underlay: NavBackStackEntry,
        val anim: Animatable<Float, AnimationVector1D>,
    ) : NavTransitionPhase

    class Forward(
        val id: Long,
        val exiting: NavBackStackEntry,
        val entering: NavBackStackEntry,
        val anim: Animatable<Float, AnimationVector1D>,
    ) : NavTransitionPhase
}

private class NavTransitionController {
    var phase by mutableStateOf<NavTransitionPhase>(NavTransitionPhase.Idle)
    var settledEntry: NavBackStackEntry? = null
    var nextId: Long = 1L
    var activeJob: Job? = null
}

private fun resolveVisualState(
    phase: NavTransitionPhase,
    directionSign: Int,
): TransitionVisualState = when (phase) {
    NavTransitionPhase.Idle -> TransitionVisualState()

    is NavTransitionPhase.PredictiveDragging -> computePredictiveDragVisual(
        progress = phase.progress,
        fromLeft = phase.fromLeft,
    )

    is NavTransitionPhase.PredictiveCancelling -> computePredictiveDragVisual(
        progress = phase.progressAnim.value,
        fromLeft = phase.fromLeft,
    )

    is NavTransitionPhase.PredictiveCommit -> computePredictiveCommitVisual(
        startProgress = phase.startProgress,
        fromLeft = phase.fromLeft,
        t = phase.anim.value,
    )

    is NavTransitionPhase.TapPop -> computeTapPopVisual(
        t = phase.anim.value,
        directionSign = directionSign,
    )

    is NavTransitionPhase.Forward -> computeForwardVisual(
        t = phase.anim.value,
        directionSign = directionSign,
    )
}

private fun resolveRenderEntries(
    phase: NavTransitionPhase,
    topEntry: NavBackStackEntry?,
): List<NavBackStackEntry> = when (phase) {
    NavTransitionPhase.Idle -> listOfNotNull(topEntry)
    is NavTransitionPhase.PredictiveDragging -> listOf(phase.underlay, phase.exiting)
    is NavTransitionPhase.PredictiveCancelling -> listOf(phase.underlay, phase.exiting)
    is NavTransitionPhase.PredictiveCommit -> listOf(phase.underlay, phase.exiting)
    is NavTransitionPhase.TapPop -> listOf(phase.underlay, phase.exiting)
    is NavTransitionPhase.Forward -> listOf(phase.exiting, phase.entering)
}

private fun completePhaseEntries(
    composeNavigator: ComposeNavigator,
    phase: NavTransitionPhase,
) {
    when (phase) {
        NavTransitionPhase.Idle -> Unit
        is NavTransitionPhase.PredictiveDragging -> {
            composeNavigator.onTransitionComplete(phase.exiting)
            composeNavigator.onTransitionComplete(phase.underlay)
        }
        is NavTransitionPhase.PredictiveCancelling -> {
            composeNavigator.onTransitionComplete(phase.exiting)
            composeNavigator.onTransitionComplete(phase.underlay)
        }
        is NavTransitionPhase.PredictiveCommit -> {
            composeNavigator.onTransitionComplete(phase.exiting)
            composeNavigator.onTransitionComplete(phase.underlay)
        }
        is NavTransitionPhase.TapPop -> {
            composeNavigator.onTransitionComplete(phase.exiting)
            composeNavigator.onTransitionComplete(phase.underlay)
        }
        is NavTransitionPhase.Forward -> {
            composeNavigator.onTransitionComplete(phase.exiting)
            composeNavigator.onTransitionComplete(phase.entering)
        }
    }
}

/**
 * 导航宿主（参照 NextPlayer 的系统 Activity 视差滑屏 + 底层遮罩 + 物理圆角裁剪转场）。
 *
 * 保留标准的 [NavHostController]、[ComposeNavigator] 与 [LocalOwnersProvider]
 * （完整的 Hilt ViewModel 作用域、`SavedStateHandle`、生命周期同步与 `SaveableStateHolder`
 * 滚动状态恢复全部保留），将页面切换与 [PredictiveBackHandler] 统一为：
 *
 * 1. **前进推入**：新页面 `320ms`（[NavPushEasing]）从右侧整屏滑入，旧页面向左视差退出 `30%` 并线性叠加 `0.5f` 黑色遮罩。
 * 2. **点击/按键返回**：当前页面 `360ms`（[NavPopEasing]）向右侧滑出，下层页从 `-30%` 视差归位并线性褪去 `0.5f` 黑色遮罩。
 * 3. **预测性返回**：拖动期间线性跟手滑动（底层 `-25%` 视差 + 线性淡出遮罩），松手无缝续接 [NavPopEasing] 完成退场，取消平滑滑回。
 * 4. **圆角与 `SurfaceView` 守恒**：普通 Compose 页面在滑动期间按屏幕物理圆角（API 31+）裁剪顶层页边缘；
 *    播放页（`Routes.PLAYER`）全程锁定为无过冲纯横向位移，不裁剪圆角、不叠加遮罩、不改缩放或透明度，守住 `SurfaceView` 不穿透不变量。
 */
@Composable
fun SolidPlayerNavHost(navController: NavHostController = rememberNavController()) {
    val directionSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1

    val lifecycleOwner = LocalLifecycleOwner.current
    val viewModelStoreOwner = checkNotNull(LocalViewModelStoreOwner.current) {
        "SolidPlayerNavHost requires a ViewModelStoreOwner via LocalViewModelStoreOwner"
    }
    val saveableStateHolder = rememberSaveableStateHolder()
    val hostScope = rememberCoroutineScope()
    val controller = remember(navController) { NavTransitionController() }

    // 绑定 ViewModelStore 与路由图（保持与标准 NavHost 完全一致的 NavBackStackEntry 语义）
    remember(navController, viewModelStoreOwner) {
        navController.setViewModelStore(viewModelStoreOwner.viewModelStore)
        val builtGraph = navController.createGraph(startDestination = Routes.LIBRARY) {
            composable(route = Routes.LIBRARY) { }
            composable(
                route = Routes.FOLDER,
                arguments = listOf(navArgument(Routes.FOLDER_ARG_PATH) { type = NavType.StringType }),
            ) { }
            composable(route = Routes.SETTINGS) { }
            composable(
                route = Routes.SETTINGS_SECTION,
                arguments = listOf(navArgument(Routes.SETTINGS_ARG_SECTION) { type = NavType.StringType }),
            ) { }
            composable(
                route = Routes.PLAYER,
                arguments = listOf(navArgument(Routes.PLAYER_ARG_ID) { type = NavType.LongType }),
            ) { }
        }
        navController.setGraph(builtGraph, startDestinationArgs = null)
        true
    }

    DisposableEffect(navController, lifecycleOwner) {
        navController.setLifecycleOwner(lifecycleOwner)
        onDispose { }
    }

    val composeNavigator = remember(navController) {
        navController.navigatorProvider.getNavigator<ComposeNavigator>("composable")
    }
    val backStack by composeNavigator.backStack.collectAsState()
    val visibleEntries by navController.visibleEntries.collectAsState()
    val topEntry = backStack.lastOrNull()
    var containerWidthPx by remember { mutableIntStateOf(0) }

    // 必须放在页面内容之前组合：保证首页搜索与播放页全屏/面板的内部 BackHandler 优先级更高
    PredictiveBackHandler(enabled = backStack.size > 1) { progressFlow ->
        var hasEmitted = false
        var initialTouchX = 0f
        var hasTouchMoved = false
        var lastProgress = 0f
        var lastFromLeft = true
        var dragState: NavTransitionPhase.PredictiveDragging? = null

        try {
            progressFlow.collect { event ->
                if (!hasEmitted) {
                    val snapshot = composeNavigator.backStack.value
                    if (snapshot.size < 2) return@collect
                    val exiting = snapshot.last()
                    val underlay = snapshot[snapshot.lastIndex - 1]
                    initialTouchX = event.touchX
                    lastFromLeft = event.swipeEdge != BackEventCompat.EDGE_RIGHT
                    hasEmitted = true

                    controller.activeJob?.cancel()
                    completePhaseEntries(composeNavigator, controller.phase)
                    composeNavigator.prepareForTransition(exiting)
                    composeNavigator.prepareForTransition(underlay)

                    dragState = NavTransitionPhase.PredictiveDragging(
                        exiting = exiting,
                        underlay = underlay,
                    ).also { it.fromLeft = lastFromLeft }
                    controller.phase = dragState!!
                }

                val activeDrag = dragState ?: return@collect
                if (abs(event.touchX - initialTouchX) > 0.5f) {
                    hasTouchMoved = true
                }
                val p = computePredictiveDragProgress(
                    touchX = event.touchX,
                    initialTouchX = initialTouchX,
                    fromLeft = lastFromLeft,
                    containerWidthPx = containerWidthPx,
                    systemProgress = event.progress,
                    hasTouchMoved = hasTouchMoved,
                )
                activeDrag.progress = p
                lastProgress = p
            }

            if (hasEmitted && dragState != null) {
                val activeDrag = dragState!!
                val anim = Animatable(0f)
                val commitPhase = NavTransitionPhase.PredictiveCommit(
                    id = controller.nextId++,
                    exiting = activeDrag.exiting,
                    underlay = activeDrag.underlay,
                    startProgress = lastProgress,
                    fromLeft = lastFromLeft,
                    anim = anim,
                )
                controller.settledEntry = activeDrag.underlay
                controller.phase = commitPhase
                composeNavigator.popBackStack(activeDrag.exiting, false)
                controller.activeJob = hostScope.launch {
                    try {
                        anim.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = computeRemainingPopDurationMs(lastProgress),
                                easing = LinearEasing,
                            ),
                        )
                    } finally {
                        if (controller.phase === commitPhase) {
                            controller.phase = NavTransitionPhase.Idle
                            completePhaseEntries(composeNavigator, commitPhase)
                        }
                    }
                }
            } else {
                // 无拖动事件（如三键返回 / Android 12 及以下）：走统一样式的 TapPop 动画
                navController.popBackStack()
            }
        } catch (e: CancellationException) {
            if (hasEmitted && dragState != null) {
                val activeDrag = dragState!!
                if (lastProgress <= 0.001f) {
                    if (controller.phase === activeDrag) {
                        controller.phase = NavTransitionPhase.Idle
                        completePhaseEntries(composeNavigator, activeDrag)
                    }
                } else {
                    val progressAnim = Animatable(lastProgress)
                    val cancelPhase = NavTransitionPhase.PredictiveCancelling(
                        id = controller.nextId++,
                        exiting = activeDrag.exiting,
                        underlay = activeDrag.underlay,
                        fromLeft = lastFromLeft,
                        progressAnim = progressAnim,
                    )
                    controller.phase = cancelPhase
                    controller.activeJob = hostScope.launch {
                        try {
                            progressAnim.animateTo(
                                targetValue = 0f,
                                animationSpec = tween(
                                    durationMillis = computeCancelPopDurationMs(lastProgress),
                                    easing = NavPopEasing,
                                ),
                            )
                        } finally {
                            if (controller.phase === cancelPhase) {
                                controller.phase = NavTransitionPhase.Idle
                                completePhaseEntries(composeNavigator, cancelPhase)
                            }
                        }
                    }
                }
            }
            throw e
        }
    }

    // 同步检测非手势触发的栈变化（前进 navigate / 点击返回 popBackStack），确保首帧即处于 t=0
    if (topEntry != null) {
        val prev = controller.settledEntry
        if (prev == null) {
            controller.settledEntry = topEntry
        } else if (prev.id != topEntry.id) {
            controller.activeJob?.cancel()
            completePhaseEntries(composeNavigator, controller.phase)
            val isPop = backStack.none { it.id == prev.id }
            val anim = Animatable(0f)
            val nextPhase = if (isPop) {
                NavTransitionPhase.TapPop(
                    id = controller.nextId++,
                    exiting = prev,
                    underlay = topEntry,
                    anim = anim,
                )
            } else {
                NavTransitionPhase.Forward(
                    id = controller.nextId++,
                    exiting = prev,
                    entering = topEntry,
                    anim = anim,
                )
            }
            controller.settledEntry = topEntry
            controller.phase = nextPhase
        }
    }

    val activePhase = controller.phase

    LaunchedEffect(activePhase, visibleEntries) {
        when (activePhase) {
            is NavTransitionPhase.Forward -> {
                try {
                    activePhase.anim.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = NAV_PUSH_DURATION_MS,
                            easing = LinearEasing,
                        ),
                    )
                } finally {
                    if (controller.phase === activePhase) {
                        controller.phase = NavTransitionPhase.Idle
                        completePhaseEntries(composeNavigator, activePhase)
                    }
                }
            }
            is NavTransitionPhase.TapPop -> {
                try {
                    activePhase.anim.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = NAV_POP_DURATION_MS,
                            easing = LinearEasing,
                        ),
                    )
                } finally {
                    if (controller.phase === activePhase) {
                        controller.phase = NavTransitionPhase.Idle
                        completePhaseEntries(composeNavigator, activePhase)
                    }
                }
            }
            NavTransitionPhase.Idle -> {
                visibleEntries.forEach { entry ->
                    composeNavigator.onTransitionComplete(entry)
                }
            }
            is NavTransitionPhase.PredictiveDragging,
            is NavTransitionPhase.PredictiveCancelling,
            is NavTransitionPhase.PredictiveCommit -> Unit
        }
    }

    val renderEntries = resolveRenderEntries(activePhase, topEntry)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerWidthPx = it.width },
    ) {
        renderEntries.forEachIndexed { index, entry ->
            val isTopLayer = renderEntries.size == 1 || index == renderEntries.lastIndex
            val isPoppingPhase = activePhase is NavTransitionPhase.PredictiveCommit ||
                activePhase is NavTransitionPhase.TapPop
            val blockTouches = activePhase !is NavTransitionPhase.Idle && (!isTopLayer || isPoppingPhase)
            val isPlayerEntry = entry.destination.route == Routes.PLAYER

            key(entry.id) {
                TransitionPageSlot(
                    isTopLayer = isTopLayer,
                    isPlayerEntry = isPlayerEntry,
                    blockTouches = blockTouches,
                    visualStateProvider = { resolveVisualState(controller.phase, directionSign) },
                ) {
                    entry.LocalOwnersProvider(saveableStateHolder) {
                        RenderNavDestination(
                            entry = entry,
                            navController = navController,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransitionPageSlot(
    isTopLayer: Boolean,
    isPlayerEntry: Boolean,
    blockTouches: Boolean,
    visualStateProvider: () -> TransitionVisualState,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val vs = visualStateProvider()
                val layer = if (isTopLayer) vs.top else vs.bottom
                translationX = layer.translationXFraction * size.width
            }
            // 保持 drawWithCache 常驻节点，避免滑动收尾瞬间切换图层导致闪烁
            .drawWithCache {
                val cornerShape = if (isPlayerEntry) null else resolveDisplayCornerShape(view)
                val cornerPath = cornerShape?.let { shape ->
                    val outline = shape.createOutline(
                        size = size,
                        layoutDirection = layoutDirection,
                        density = this,
                    )
                    Path().apply { addOutline(outline) }
                }
                onDrawWithContent {
                    val vs = visualStateProvider()
                    if (!isPlayerEntry && isTopLayer && vs.clipTopCorners && cornerPath != null) {
                        clipPath(cornerPath) { this@onDrawWithContent.drawContent() }
                    } else {
                        drawContent()
                    }
                    if (!isPlayerEntry && !isTopLayer && vs.underlayScrimAlpha > 0.001f) {
                        drawRect(
                            color = Color.Black,
                            alpha = vs.underlayScrimAlpha,
                        )
                    }
                }
            }
            .then(
                if (blockTouches) {
                    Modifier.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent().changes.forEach { it.consume() }
                            }
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        content()
    }
}

private fun resolveDisplayCornerShape(view: View): Shape? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val insets = view.rootWindowInsets ?: return null
    fun radius(position: Int): Float = insets.getRoundedCorner(position)?.radius?.toFloat() ?: 0f
    val topLeft = radius(RoundedCorner.POSITION_TOP_LEFT)
    val topRight = radius(RoundedCorner.POSITION_TOP_RIGHT)
    val bottomRight = radius(RoundedCorner.POSITION_BOTTOM_RIGHT)
    val bottomLeft = radius(RoundedCorner.POSITION_BOTTOM_LEFT)
    if (topLeft + topRight + bottomRight + bottomLeft == 0f) return null
    return AbsoluteRoundedCornerShape(
        topLeft = topLeft,
        topRight = topRight,
        bottomRight = bottomRight,
        bottomLeft = bottomLeft,
    )
}

@Composable
private fun RenderNavDestination(
    entry: NavBackStackEntry,
    navController: NavHostController,
) {
    when (entry.destination.route) {
        Routes.LIBRARY -> {
            // 首页就是「自动发现的视频文件夹」，没有存储权限时用授权页挡住
            StorageAccessGate {
                FolderListScreen(
                    onOpenFolder = { path -> navController.navigate(Routes.folder(path)) },
                    onOpenPlayer = { mediaFileId ->
                        if (navController.currentDestination?.route != Routes.PLAYER) {
                            navController.navigate(Routes.player(mediaFileId))
                        }
                    },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
        }

        Routes.FOLDER -> {
            FolderDetailScreen(
                onBack = { navController.popBackStack() },
                onOpenPlayer = { mediaFileId ->
                    if (navController.currentDestination?.route != Routes.PLAYER) {
                        navController.navigate(Routes.player(mediaFileId))
                    }
                },
            )
        }

        Routes.SETTINGS -> {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenSection = { section ->
                    navController.navigate(Routes.settingsSection(section)) {
                        launchSingleTop = true
                    }
                },
            )
        }

        Routes.SETTINGS_SECTION -> {
            val section = SettingsSection.fromRouteArg(
                entry.arguments?.getString(Routes.SETTINGS_ARG_SECTION),
            ) ?: SettingsSection.APPEARANCE
            val settingsEntry = remember(entry) {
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

        Routes.PLAYER -> {
            PlayerScreen(onBack = { navController.popBackStack() })
        }
    }
}
