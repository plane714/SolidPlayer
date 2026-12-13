package com.solidplayer.ui.navigation

import android.net.Uri
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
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
import com.solidplayer.ui.theme.ExpressiveTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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

private val MAX_VERTICAL_DRAG_SHIFT_DP = 14.dp

private sealed interface NavTransitionPhase {
    data object Idle : NavTransitionPhase

    class PredictiveDragging(
        val exiting: NavBackStackEntry,
        val underlay: NavBackStackEntry,
        val involvesPlayer: Boolean,
    ) : NavTransitionPhase {
        var progress by mutableFloatStateOf(0f)
        var fromLeft by mutableStateOf(true)
        var verticalShiftPx by mutableFloatStateOf(0f)
    }

    class PredictiveCancelling(
        val id: Long,
        val exiting: NavBackStackEntry,
        val underlay: NavBackStackEntry,
        val fromLeft: Boolean,
        val involvesPlayer: Boolean,
        val progressAnim: Animatable<Float, AnimationVector1D>,
        val shiftAnim: Animatable<Float, AnimationVector1D>,
    ) : NavTransitionPhase

    class PredictiveCommit(
        val id: Long,
        val exiting: NavBackStackEntry,
        val underlay: NavBackStackEntry,
        val startProgress: Float,
        val fromLeft: Boolean,
        val startVerticalShiftPx: Float,
        val involvesPlayer: Boolean,
        val anim: Animatable<Float, AnimationVector1D>,
    ) : NavTransitionPhase

    class TapPop(
        val id: Long,
        val exiting: NavBackStackEntry,
        val underlay: NavBackStackEntry,
        val involvesPlayer: Boolean,
        val anim: Animatable<Float, AnimationVector1D>,
    ) : NavTransitionPhase

    class Forward(
        val id: Long,
        val exiting: NavBackStackEntry,
        val entering: NavBackStackEntry,
        val involvesPlayer: Boolean,
        val anim: Animatable<Float, AnimationVector1D>,
    ) : NavTransitionPhase
}

private class NavTransitionController {
    var phase by mutableStateOf<NavTransitionPhase>(NavTransitionPhase.Idle)
    var settledEntry: NavBackStackEntry? = null
    var nextId: Long = 1L
    var activeJob: Job? = null
}

private fun entryInvolvesPlayer(first: NavBackStackEntry, second: NavBackStackEntry): Boolean =
    first.destination.route == Routes.PLAYER || second.destination.route == Routes.PLAYER

private fun resolveVisualState(
    phase: NavTransitionPhase,
    directionSign: Int,
): TransitionVisualState = when (phase) {
    NavTransitionPhase.Idle -> TransitionVisualState()

    is NavTransitionPhase.PredictiveDragging -> computePredictiveDragVisual(
        progress = phase.progress,
        fromLeft = phase.fromLeft,
        verticalShiftPx = phase.verticalShiftPx,
        involvesPlayer = phase.involvesPlayer,
    )

    is NavTransitionPhase.PredictiveCancelling -> computePredictiveDragVisual(
        progress = phase.progressAnim.value,
        fromLeft = phase.fromLeft,
        verticalShiftPx = phase.shiftAnim.value,
        involvesPlayer = phase.involvesPlayer,
    )

    is NavTransitionPhase.PredictiveCommit -> computePredictiveCommitVisual(
        startProgress = phase.startProgress,
        fromLeft = phase.fromLeft,
        startVerticalShiftPx = phase.startVerticalShiftPx,
        t = phase.anim.value,
        involvesPlayer = phase.involvesPlayer,
    )

    is NavTransitionPhase.TapPop -> computeTapPopVisual(
        t = phase.anim.value,
        directionSign = directionSign,
        involvesPlayer = phase.involvesPlayer,
    )

    is NavTransitionPhase.Forward -> computeForwardVisual(
        t = phase.anim.value,
        directionSign = directionSign,
        involvesPlayer = phase.involvesPlayer,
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
 * 导航宿主（基于两阶段预测性返回 + 统一 M3E 悬浮卡片转场）。
 *
 * ## 为什么不直接使用 `NavHost` 默认转场
 *
 * `NavHost` 内置的单阶段 `SeekableTransitionState` 将手势 `progress`（0..1）直接映射为
 * 最终退场状态，`fraction = 1.0` 无法同时表达「侧滑不放时的实体悬浮小窗」与「松手后的退场消散」，
 * 且松手或取消会立刻重置状态并切回另一组过渡曲线，造成新旧动画混杂与跳变。
 *
 * 这里保留标准的 [NavHostController]、[ComposeNavigator] 与 [LocalOwnersProvider]
 * （完整的 Hilt ViewModel 作用域、`SavedStateHandle`、生命周期同步与 `SaveableStateHolder`
 * 滚动状态恢复全部保留），仅将页面渲染与 [PredictiveBackHandler] 升级为严格的两阶段转场：
 *
 * 1. **普通 Compose 页面（首页 ↔ 文件夹页、首页 ↔ 设置一级页 ↔ 设置二级子页）**：
 *    - **阶段一（侧滑不放）**：当前页跟手缩至 `0.89f`、四边脱离屏幕、前 18% 进度显现 `32.dp`
 *      大圆角 + `18.dp` 阴影 + `outlineVariant` 细描边，支持轻度纵向浮动，**全程保持 `alpha = 1f`
 *      实体不虚化**；底层上一页保持 `1f` 全屏并叠加 `0.20f` 暗色遮罩。
 *    - **阶段二（松手提交 / 取消回弹）**：提交时从当前小窗姿态零跳帧续接退场（微缩至 `0.82f`
 *      + 轻滑 + 平滑淡出，同时褪去暗幕）；取消时由弹簧平滑弹回全屏与直角。
 *    - **前进 / 点击返回**：分别采用轻快卡片浮入与同源小窗收起，全应用视觉语言完全一致。
 *
 * 2. **播放页这条边（任意页 ↔ `Routes.PLAYER`）**：
 *    - 播放页画面走 `SurfaceView`，不参与 Compose 的 `scale` / `alpha` / 圆角裁剪合成。
 *    - 因此涉及播放页的任一转场（拖动、提交、点击返回、前进）均严格锁定为**纯横向位移**，
 *      不启用圆角、阴影、缩放或透明度，守住不穿透不变量。
 */
@Composable
fun SolidPlayerNavHost(navController: NavHostController = rememberNavController()) {
    val motion = ExpressiveTheme.motion
    val directionSign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val maxVerticalShiftPx = with(LocalDensity.current) { MAX_VERTICAL_DRAG_SHIFT_DP.toPx() }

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

    // 必须放在页面内容之前组合：保证首页搜索与播放页全屏/面板的内部 BackHandler 优先级更高
    PredictiveBackHandler(enabled = backStack.size > 1) { progressFlow ->
        var hasEmitted = false
        var initialTouchY = 0f
        var lastProgress = 0f
        var lastFromLeft = true
        var lastVerticalShift = 0f
        var dragState: NavTransitionPhase.PredictiveDragging? = null

        try {
            progressFlow.collect { event ->
                if (!hasEmitted) {
                    val snapshot = composeNavigator.backStack.value
                    if (snapshot.size < 2) return@collect
                    val exiting = snapshot.last()
                    val underlay = snapshot[snapshot.lastIndex - 1]
                    val involvesPlayer = entryInvolvesPlayer(exiting, underlay)
                    initialTouchY = event.touchY
                    hasEmitted = true

                    controller.activeJob?.cancel()
                    completePhaseEntries(composeNavigator, controller.phase)
                    composeNavigator.prepareForTransition(exiting)
                    composeNavigator.prepareForTransition(underlay)

                    dragState = NavTransitionPhase.PredictiveDragging(
                        exiting = exiting,
                        underlay = underlay,
                        involvesPlayer = involvesPlayer,
                    )
                    controller.phase = dragState!!
                }

                val activeDrag = dragState ?: return@collect
                val p = event.progress.coerceIn(0f, 1f)
                val fromLeft = event.swipeEdge != BackEventCompat.EDGE_RIGHT
                val vShift = if (activeDrag.involvesPlayer) {
                    0f
                } else {
                    computeVerticalShiftPx(
                        touchY = event.touchY,
                        initialTouchY = initialTouchY,
                        maxShiftPx = maxVerticalShiftPx,
                    )
                }
                activeDrag.progress = p
                activeDrag.fromLeft = fromLeft
                activeDrag.verticalShiftPx = vShift
                lastProgress = p
                lastFromLeft = fromLeft
                lastVerticalShift = vShift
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
                    startVerticalShiftPx = lastVerticalShift,
                    involvesPlayer = activeDrag.involvesPlayer,
                    anim = anim,
                )
                controller.settledEntry = activeDrag.underlay
                controller.phase = commitPhase
                composeNavigator.popBackStack(activeDrag.exiting, false)
                controller.activeJob = hostScope.launch {
                    try {
                        anim.animateTo(1f, motion.noOvershootSpatialSpec())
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
                val progressAnim = Animatable(lastProgress)
                val shiftAnim = Animatable(lastVerticalShift)
                val cancelPhase = NavTransitionPhase.PredictiveCancelling(
                    id = controller.nextId++,
                    exiting = activeDrag.exiting,
                    underlay = activeDrag.underlay,
                    fromLeft = lastFromLeft,
                    involvesPlayer = activeDrag.involvesPlayer,
                    progressAnim = progressAnim,
                    shiftAnim = shiftAnim,
                )
                controller.phase = cancelPhase
                controller.activeJob = hostScope.launch {
                    try {
                        coroutineScope {
                            launch { progressAnim.animateTo(0f, motion.noOvershootSpatialSpec()) }
                            launch { shiftAnim.animateTo(0f, motion.noOvershootSpatialSpec()) }
                        }
                    } finally {
                        if (controller.phase === cancelPhase) {
                            controller.phase = NavTransitionPhase.Idle
                            completePhaseEntries(composeNavigator, cancelPhase)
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
            val involvesPlayer = entryInvolvesPlayer(prev, topEntry)
            val anim = Animatable(0f)
            val nextPhase = if (isPop) {
                NavTransitionPhase.TapPop(
                    id = controller.nextId++,
                    exiting = prev,
                    underlay = topEntry,
                    involvesPlayer = involvesPlayer,
                    anim = anim,
                )
            } else {
                NavTransitionPhase.Forward(
                    id = controller.nextId++,
                    exiting = prev,
                    entering = topEntry,
                    involvesPlayer = involvesPlayer,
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
                    activePhase.anim.animateTo(1f, motion.noOvershootSpatialSpec())
                } finally {
                    if (controller.phase === activePhase) {
                        controller.phase = NavTransitionPhase.Idle
                        completePhaseEntries(composeNavigator, activePhase)
                    }
                }
            }
            is NavTransitionPhase.TapPop -> {
                try {
                    activePhase.anim.animateTo(1f, motion.noOvershootSpatialSpec())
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

    Box(modifier = Modifier.fillMaxSize()) {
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
    val fullWindowShape = ExpressiveTheme.shapes.extraLargeIncreased
    val mediumCardShape = ExpressiveTheme.shapes.largeIncreased
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val vs = visualStateProvider()
                val layer = if (isTopLayer) vs.top else vs.bottom
                translationX = layer.translationXFraction * size.width
                if (!isPlayerEntry) {
                    translationY = layer.translationYPx
                    scaleX = layer.scale
                    scaleY = layer.scale
                    transformOrigin = TransformOrigin(layer.pivotX, layer.pivotY)
                    alpha = layer.alpha
                    val corner = layer.cornerRadiusDp
                    val elev = layer.shadowElevationDp
                    if (corner > 0f || elev > 0f) {
                        shape = when {
                            corner >= 32f -> fullWindowShape
                            corner == 20f -> mediumCardShape
                            else -> RoundedCornerShape(corner.dp)
                        }
                        clip = corner > 0f
                        shadowElevation = elev.dp.toPx()
                    } else {
                        shape = RectangleShape
                        clip = false
                        shadowElevation = 0f
                    }
                }
            }
            .drawWithContent {
                drawContent()
                if (!isPlayerEntry) {
                    val vs = visualStateProvider()
                    if (isTopLayer) {
                        val borderAlpha = vs.top.borderAlpha
                        val cornerPx = vs.top.cornerRadiusDp.dp.toPx()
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
                    } else {
                        val scrimAlpha = vs.underlayScrimAlpha
                        if (scrimAlpha > 0.001f) {
                            drawRect(color = Color.Black.copy(alpha = scrimAlpha))
                        }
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
