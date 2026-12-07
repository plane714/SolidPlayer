package com.solidplayer.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.solidplayer.R
import com.solidplayer.core.danmaku.DanmakuEngine
import com.solidplayer.core.danmaku.model.DanmakuTimeline
import com.solidplayer.core.danmaku.render.DanmakuView
import com.solidplayer.core.data.preference.DanmakuPreferenceCodec
import com.solidplayer.core.data.preference.DanmakuPreferences
import com.solidplayer.core.data.preference.SubtitleLanguage
import com.solidplayer.core.data.preference.SubtitlePreferenceCodec
import com.solidplayer.core.data.preference.SubtitlePreferences
import com.solidplayer.core.player.EmbeddedSubtitleTrack
import com.solidplayer.core.player.SolidPlayer
import com.solidplayer.ui.common.UiText
import com.solidplayer.ui.theme.LocalOverlayColorScheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val OFFSET_STEP_MS = 500L

/** 长按画面时的临时倍速。 */
private const val LONG_PRESS_SPEED = 3f

/** 播放中控制层的自动隐藏延时。 */
private const val CONTROLS_AUTO_HIDE_MS = 3_500L

/** 与 Media3 `AspectRatioFrameLayout` 相同的显示比例容差。 */
private const val ASPECT_RATIO_TOLERANCE = 0.01f

/** 初始化超时只显示错误，绝不靠它强行揭示视频。 */
private const val SURFACE_STARTUP_TIMEOUT_MS = 10_000L

/**
 * 计算旋转后实际显示到屏幕上的宽高比。
 *
 * 不能只看编码宽高：变形片源要乘 SAR；旋转 90°/270° 后显示宽高还要互换。
 */
internal fun displayAspectRatio(
    width: Int,
    height: Int,
    pixelWidthHeightRatio: Float,
    rotationDegrees: Int,
): Float? {
    if (width <= 0 || height <= 0 ||
        !pixelWidthHeightRatio.isFinite() || pixelWidthHeightRatio <= 0f
    ) {
        return null
    }
    val unrotatedRatio = width * pixelWidthHeightRatio / height
    val rotation = ((rotationDegrees % 360) + 360) % 360
    return if (rotation == 90 || rotation == 270) 1f / unrotatedRatio else unrotatedRatio
}

/** 当前 Surface 是否已经按目标显示比例布局（允许 Media3 同款的 1% 舍入/形变余量）。 */
internal fun matchesDisplayAspectRatio(width: Int, height: Int, targetRatio: Float): Boolean {
    if (width <= 0 || height <= 0 || !targetRatio.isFinite() || targetRatio <= 0f) return false
    val actualRatio = width.toFloat() / height
    return abs(actualRatio / targetRatio - 1f) <= ASPECT_RATIO_TOLERANCE
}

private fun Tracks.selectedVideoAspectRatio(): Float? {
    for (group in groups) {
        if (group.type != C.TRACK_TYPE_VIDEO || group.length == 0) continue
        // 正常情况下视频轨一定被选中；个别容器第一轮 onTracksChanged 还没打上选中标记，
        // 此时第一条视频轨就是即将播放的那条（本应用不会主动禁用视频轨）。
        val selectedIndex = (0 until group.length).firstOrNull(group::isTrackSelected) ?: 0
        val format = group.getTrackFormat(selectedIndex)
        return displayAspectRatio(
            width = format.width,
            height = format.height,
            pixelWidthHeightRatio = format.pixelWidthHeightRatio,
            rotationDegrees = format.rotationDegrees,
        )
    }
    return null
}

private fun Tracks.hasVideoTrack(): Boolean = groups.any { it.type == C.TRACK_TYPE_VIDEO }

/**
 * 进度条位置轮询间隔。
 *
 * 200ms 是「肉眼看不出跳格」与「不白白唤醒主线程」之间的折中。
 * 位置读数本身是 O(1)（直接读播放器的 currentPosition），
 * 写回 State 时若值未变 Compose 不会触发重组，所以暂停时轮询也不产生任何绘制。
 */
private const val POSITION_POLL_MS = 200L

/** 倍速候选。 */
private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/**
 * 紧凑控件的屏宽分界（dp）。
 *
 * 与设置面板「屏宽 > 600dp 就给固定 320dp 宽」用的是同一条线 —— 语义一致：
 * 线以下是手机（竖屏时尤其窄），线以上是横屏手机 / 平板，控件可以铺开。
 */
private const val COMPACT_WIDTH_DP = 600

/**
 * 播放页的方向策略：现在只有两态 —— 跟随系统、横屏全屏。
 *
 * 早先是「跟随 → 锁横屏 → 锁竖屏」三态循环，由顶栏一个旋转按钮切换；按用户要求改成
 * 控制栏右下角一个「全屏」按钮：**未全屏时点一下进入横屏全屏（[LANDSCAPE]），已在横屏时
 * 点一下退出、回到跟随系统（[FOLLOW]）**。「锁竖屏」这一档随之去掉 —— 竖屏视频默认就跟随
 * 系统，本就不需要再硬锁。
 *
 * 默认 [FOLLOW]：**不强制旋转**。竖屏视频、录屏、竖屏短视频在这个 App 的目标里占相当比例，
 * 一进页就锁横屏会把它们压在屏幕中间一条。想看横屏就点右下角的全屏按钮。
 *
 * `FOLLOW` 用 `UNSPECIFIED` 而不是 `SENSOR`：两者的区别只在**系统方向锁定**（「自动旋转」
 * 开关 / 快捷开关）打开时 —— `SENSOR` 的官方定义明确写着「Ignores user's setting to turn off
 * sensor-based rotation」，即无视用户锁定的方向照转；`UNSPECIFIED` 则尊重它：
 * 锁定开着就跟随当前锁定方向，关掉才按传感器来。**锁定是用户的显式表达，不该被播放页推翻**，
 * 所以这里选后者。
 *
 * `internal` 而不是 `private`：常量映射是「刻意反选」过的一条判据（P10 之前用的是 `SENSOR`），
 * 抽出来给 [OrientationModeTest] 钉住，避免以后再被改回去。
 */
internal enum class OrientationMode {
    FOLLOW,
    LANDSCAPE,
    ;

    /** 全屏按钮点击后切到另一态（两态互相切换）。 */
    fun toggle(): OrientationMode = when (this) {
        FOLLOW -> LANDSCAPE
        LANDSCAPE -> FOLLOW
    }

    /** 是否处于「横屏全屏」态 —— 决定全屏按钮显示「展开」还是「收起」图标。 */
    val isFullscreen: Boolean
        get() = this == LANDSCAPE

    /** 交给 `Activity.requestedOrientation` 的系统常量。 */
    val activityOrientation: Int
        get() = when (this) {
            FOLLOW -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
}


/**
 * 横滑调进度的灵敏度：**横向滑满整个屏幕宽度 ≈ 前进/后退 90 秒**。
 *
 * 用「占屏宽的比例」而不是「每 dp 多少秒」，是为了让手感与屏幕尺寸无关 ——
 * 手机上滑半屏和折叠屏上滑半屏，跳过的时长是一致的。
 */
private const val SEEK_FULL_SWEEP_MS = 90_000L

/** 横滑调进度时画面中央的浮层内容。 */
private data class SeekPreview(
    /** 松手后会跳到的时间点 */
    val positionMs: Long,
    /** 相对当前播放位置的偏移（正数快进、负数后退） */
    val deltaMs: Long,
)

/**
 * 横滑调进度的偏移色：快进偏暖、后退偏冷（与「涨红跌绿」同一套直觉）。
 *
 * 这两个是**压在画面上的语义信号色**，不是主题色：M3 的角色里没有「涨/跌」这一对，
 * 也不该让动态取色把「快进」染成壁纸的颜色。所以它们和角标一样保持固定值。
 */
private val SeekForward = Color(0xFFFF8A80)
private val SeekBackward = Color(0xFF9CCC9C)

/**
 * 播放页浮层配色。
 *
 * 浮层永远盖在画面上，**不跟应用的明暗模式走**，所以整页由
 * [com.solidplayer.ui.theme.LocalOverlayColorScheme]（当前色板的深色档）包一层
 * `MaterialTheme` —— 菜单、滑杆、开关、输入框这些 M3 组件于是自动就是深底 + 主题强调色。
 *
 * 这里是那层方案之外的补充：面板底色要**半透明**（画面仍隐约透出来），
 * 其余全部取自配色角色，不再写死粉色。
 */
private object Overlay {

    /** 面板底色：接近不透明的深色，画面仍隐约透出来。 */
    val Background: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)

    /** 面板正文（滑杆标题、按钮文字）。 */
    val Label: Color
        @Composable get() = MaterialTheme.colorScheme.onSurface

    /** 面板里的说明文字。 */
    val Hint: Color
        @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

    /** 分组分隔线。 */
    val Divider: Color
        @Composable get() = MaterialTheme.colorScheme.outlineVariant

    /** 强调色：进度条已播放段、选中态、滑杆与填充按钮。 */
    val Accent: Color
        @Composable get() = MaterialTheme.colorScheme.primary
}

/**
 * 播放页（沉浸式控制层）。
 *
 * 布局取向与「视频 + 顶栏 + 控制栏」的传统写法相反：**画面铺满整屏，控件浮在画面上**。
 * 原来的写法里，顶栏与三行控制条会把画面挤掉近一半高度，对一个以「看」为主的页面来说
 * 是本末倒置 —— 控制栏只是辅助，需要时才出现。
 *
 * 交互：
 * - 单击画面：切换控制层显隐；播放中 3.5s 无操作自动隐藏
 * - 双击画面：播放 / 暂停（与底部按钮同一份实现）
 * - 横滑画面：调进度。拖动中只显示浮层与目标时间，松手才真正 seek
 *   （滑满整屏 ≈ 90 秒，见 [SEEK_FULL_SWEEP_MS]）
 * - 长按画面：临时 3 倍速，松手恢复
 * - 拖动进度条：拖动中只更新画面上的数字，松手才真正 seek
 *   （每拖一像素就 seek 一次会让播放器持续重建缓冲区，表现为卡顿）
 *
 * 方向**不强制旋转**：默认跟随系统（系统方向锁定开着就不转，关着才按传感器；
 * 竖屏视频、录屏在竖屏下才不被压成中间一条），控制栏右下角的全屏按钮在「横屏全屏 ↔ 跟随系统」之间切换。
 * 窄屏（低于 [COMPACT_WIDTH_DP]）下上下控制栏整体收紧一档，控制项才在一行里排得开。
 */
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    // 状态里的文案（UiText）先在 Composable 体里解析成 String：`asString()` 是 @Composable，
    // 不能在下面那些 LaunchedEffect 的协程块里调用。
    val episodeLabelUiText = state.episodeLabel
    val messageUiText = state.message
    val episodeLabelText = if (episodeLabelUiText != null) episodeLabelUiText.asString() else null
    val danmakuStatusText = state.danmakuStatus.asString()
    val messageText = if (messageUiText != null) messageUiText.asString() else null

    // 播放器与弹幕引擎的生命周期都挂在 Composable 上，离开页面即释放。
    // 「下一集」是原地换源（见 PlayerViewModel.switchEpisode），不会重建这两者。
    val solidPlayer = remember { SolidPlayer(context) }

    // 媒体会话 + 系统媒体通知（控制中心 / 通知栏的播放控件），与播放器同生共死。
    val mediaSession = remember(solidPlayer) { PlaybackMediaSession(context, solidPlayer.player) }
    var engine by remember { mutableStateOf<DanmakuEngine?>(null) }
    /** 拿到 PlayerView 才能设置内置字幕层的样式（字号 / 描边 / 去黑底） */
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }

    /**
     * 当前视频的**内嵌字幕轨道**列表 + 字幕轨道菜单展开状态。
     *
     * 字幕轨道来自视频容器本身（不是旁挂字幕文件），所以列表随 `onTracksChanged` 刷新 ——
     * 换集（原地换源）后轨道会整体换掉，必须重新读一遍。
     */
    var subtitleTracks by remember { mutableStateOf<List<EmbeddedSubtitleTrack>>(emptyList()) }
    var subtitleMenuOpen by remember { mutableStateOf(false) }
    /** 本集是否已经按「默认字幕语言」自动套用过一次，避免用户手动关字幕后又被自动打开。 */
    var subtitleAutoApplied by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    var controlsVisible by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    /** 拖动中的进度（0..1）；null 表示没在拖 */
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var accelerating by remember { mutableStateOf(false) }
    /** 横滑调进度的浮层内容；null 表示当前没在横滑 */
    var seekPreview by remember { mutableStateOf<SeekPreview?>(null) }
    /** 方向策略；默认跟随系统（尊重系统方向锁定），不强制旋转 */
    var orientationMode by remember { mutableStateOf(OrientationMode.FOLLOW) }

    /**
     * 当前源是否可以把视频画面交给用户看。
     *
     * Surface 会先与播放器断开，等显示比例和布局都确定后才重新绑定；黑幕只覆盖这段
     * 初始化过程，不再用固定延时猜测 Surface 何时就绪。
     */
    var surfaceRevealed by remember { mutableStateOf(false) }
    /** 当前源是否应在首帧就绪后自动起播；退到后台或用户暂停会取消这次自动起播。 */
    var autoStartPending by remember { mutableStateOf(true) }
    /** 视频初始化/解码失败时的可读错误；非 null 时保持黑色画面并显示提示。 */
    var startupError by remember { mutableStateOf<String?>(null) }

    /**
     * 窄屏走紧凑控件（见 [COMPACT_WIDTH_DP]）。
     *
     * 用 `LocalConfiguration` 而不是 `BoxWithConstraints`：屏宽本来就是 Configuration 的一部分，
     * 旋转时它自己会变、Compose 也会跟着重组，不需要再引一层 subcomposition 去量。
     */
    val compact = LocalConfiguration.current.screenWidthDp < COMPACT_WIDTH_DP

    // ── 沉浸式：隐藏系统栏（方向交给用户/传感器）──────────────────
    // 这套逻辑挂在本 Composable 上而不是导航路由上，且不随「下一集」重跑，
    // 因此切集时不会出现方向翻转与系统栏闪现。
    DisposableEffect(Unit) {
        val window = activity?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            // 只把系统栏显示回来，**不要**再把 setDecorFitsSystemWindows 还原成 true：
            // edge-to-edge 已由 MainActivity.enableEdgeToEdge() 全局生效，还原会让
            // 退出播放页后整个 App（首页/详情页）退回非 edge-to-edge 布局。
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
            viewModel.savePosition(solidPlayer.player.currentPosition, solidPlayer.player.safeDuration())
            engine?.release()
            // 先撤会话与通知，再释放播放器：会话还握着播放器的引用，反过来会漏一个会话。
            mediaSession.release()
            solidPlayer.release()
        }
    }

    // 方向：默认跟随系统，右下角的全屏按钮在「横屏全屏 ↔ 跟随系统」之间切换。
    //
    // 默认态下发的是 UNSPECIFIED：**尊重**系统的方向锁定开关（锁定开着就不转，
    // 关掉才按传感器）。横屏全屏档是显式的，用户点了才生效。
    //
    // 翻转**不会重建 Activity**：manifest 的 `configChanges` 已含 `orientation|screenSize`，
    // 所以转手机时画面、播放进度、弹幕时间轴都不会断。
    LaunchedEffect(orientationMode) {
        activity?.requestedOrientation = orientationMode.activityOrientation
    }

    // 播放中不让屏幕熄灭；暂停/后台交给系统正常休眠
    DisposableEffect(playing) {
        val window = activity?.window
        if (playing) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // ── 退到后台 / 熄屏：自动暂停（文档 §33）─────────────────────
    //
    // 播放页不提供后台播放：切到后台还继续出声，既没有画面、也谈不上「在看」，
    // 之前还因为没有媒体会话导致用户连一个能按暂停的地方都没有。
    // `ON_STOP` 是「界面完全不可见」的那一刻 —— 按 Home、回桌面、熄屏都会走到；
    // 分屏 / 弹窗这类「还看得见」的情况只到 `ON_PAUSE`，不打断播放。
    //
    // 回到前台**不自动恢复**：用户可能已经忘了自己停在哪儿，交给他们点一下播放。
    // 通知栏的播放按钮是显式动作，那种情况下恢复播放是用户自己的选择。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, solidPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            val player = solidPlayer.player
            if (event == Lifecycle.Event.ON_RESUME) {
                // 只补「进页时尚未 RESUMED」这一条路径。ON_STOP 会清掉 autoStartPending，
                // 所以从后台回来不会因为这里而自动恢复播放。
                if (surfaceRevealed && autoStartPending) {
                    autoStartPending = false
                    solidPlayer.play()
                }
                return@LifecycleEventObserver
            }
            if (event != Lifecycle.Event.ON_STOP) return@LifecycleEventObserver
            // 首帧尚未就绪就退后台时，也要取消待自动起播；否则 Surface 在后台就绪会突然出声。
            autoStartPending = false
            // playWhenReady 而不是 isPlaying：正在缓冲、还没出声时也要一并按停，
            // 否则缓冲一完成就会在后台自己响起来
            if (!player.playWhenReady) return@LifecycleEventObserver
            solidPlayer.pause()
            viewModel.savePosition(player.currentPosition, player.safeDuration())
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // ── 通知权限（Android 13+）──────────────────────────────────
    //
    // 没有它媒体通知不会显示，系统控制中心也就没有那块播放控件。
    // 放在进入播放页时申请：这个权限只服务于「播放控件」，在首页弹没有任何上下文。
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 拒绝就算了：播放本身不受影响，只是没有系统控件 */ }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        val granted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    // ── 播放状态：来自播放器回调，不靠按钮点击手动维护 ────────────
    // （原来只在点按钮时翻转 isPlaying，视频播完或拔耳机自动暂停后图标不会跟着变）
    DisposableEffect(solidPlayer) {
        val player = solidPlayer.player
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        ended = false
                        durationMs = player.safeDuration()
                    }

                    Player.STATE_ENDED -> {
                        ended = true
                        controlsVisible = true
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                // 每次轨道可用性变化（起播 / 换集 / 手动切轨）都重读一遍内嵌字幕轨列表。
                subtitleTracks = solidPlayer.embeddedSubtitleTracks()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // 首帧尚未揭示时，通知栏/耳机/控制栏的显式暂停必须取消待自动播放；
                // 反过来，门控期间用户主动点播放也表达了下述意图，就绪后应继续。
                if (!surfaceRevealed) autoStartPending = playWhenReady
            }
        }
        player.addListener(listener)
        player.safeDuration().takeIf { it > 0L }?.let { durationMs = it }
        onDispose { player.removeListener(listener) }
    }

    // ── 视频 Surface 初始化：先定比例，再绑定输出 ─────────────────
    //
    // 初始比例未知时，PlayerView 的 SurfaceView 是 MATCH_PARENT。若直接绑定播放器，
    // 首帧可能先在这个全屏 Surface 上渲染，随后比例重排才把它缩回正常大小。
    //
    // 这里先在无视频输出的情况下 prepare；拿到当前源的显示比例后，先让不可见的
    // PlayerView 完成布局，再绑定 Surface。最终揭示必须同时等到：Surface 的真实尺寸
    // 符合目标比例、首帧已渲染、下一次 preDraw 已发生。没有固定延时或强制揭示兜底。
    DisposableEffect(state.uri, playerView) {
        val uri = state.uri
        val currentPlayerView = playerView
        val player = solidPlayer.player

        surfaceRevealed = false
        autoStartPending = true
        startupError = null
        // PlayerView.setPlayer() 在 factory 里已经绑定过 Surface；准备新媒体前显式断开，
        // 避免 Android 14+ 的 attachment 生命周期让隐藏 Surface 仍继续接收首帧。
        (currentPlayerView?.videoSurfaceView as? SurfaceView)?.let(player::clearVideoSurfaceView)
        currentPlayerView?.visibility = View.INVISIBLE

        if (uri == null || currentPlayerView == null) {
            onDispose { }
        } else {
            var active = true
            var targetRatio: Float? = null
            var ratioVersion = 0L
            var surfaceAttached = false
            var surfaceLayoutMatches = false
            var surfaceSizeMatches = false
            var firstFrameRendered = false
            var revealScheduled = false
            var reportedSurfaceWidth = 0
            var reportedSurfaceHeight = 0

            fun isCurrentSource(): Boolean = active &&
                player.currentMediaItem?.localConfiguration?.uri?.toString() == uri

            fun startPlaybackIfNeeded() {
                if (!active || !autoStartPending ||
                    !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                ) {
                    return
                }
                autoStartPending = false
                player.play()
            }

            fun failStartup() {
                if (!active) return
                active = false
                autoStartPending = false
                (currentPlayerView.videoSurfaceView as? SurfaceView)
                    ?.let(player::clearVideoSurfaceView)
                player.pause()
                currentPlayerView.visibility = View.INVISIBLE
                startupError = context.getString(R.string.player_error_video_unavailable)
            }

            fun maybeRevealSurface() {
                if (!active || surfaceRevealed || revealScheduled ||
                    !firstFrameRendered || !surfaceLayoutMatches || !surfaceSizeMatches
                ) {
                    return
                }
                val surface = currentPlayerView.videoSurfaceView ?: return
                val expectedVersion = ratioVersion
                revealScheduled = true
                surface.doOnPreDraw {
                    if (!active) return@doOnPreDraw
                    if (expectedVersion != ratioVersion) {
                        // 等 preDraw 期间比例又变了：旧放行作废，按新比例重新检查。
                        revealScheduled = false
                        maybeRevealSurface()
                        return@doOnPreDraw
                    }
                    revealScheduled = false
                    surfaceRevealed = true
                    startPlaybackIfNeeded()
                }
            }

            /**
             * 不能只等 `onSurfaceSizeChanged`：比例变化后如果整数像素尺寸恰好不变，
             * Android 不会再发一次回调。这里直接读 SurfaceHolder 的当前 frame，并和
             * 已收到的回调尺寸一起作为同一份「真实 Surface 已就绪」判据。
             */
            fun refreshSurfaceSize() {
                val ratio = targetRatio
                val surface = currentPlayerView.videoSurfaceView as? SurfaceView
                if (!surfaceAttached || ratio == null || surface == null) {
                    surfaceSizeMatches = false
                    return
                }

                val frame = runCatching { surface.holder.surfaceFrame }.getOrNull()
                val holderSurfaceValid = runCatching { surface.holder.surface.isValid }
                    .getOrDefault(false)
                val holderMatches = holderSurfaceValid && frame != null &&
                    frame.width() > 0 && frame.height() > 0 &&
                    frame.width() == surface.width && frame.height() == surface.height &&
                    matchesDisplayAspectRatio(frame.width(), frame.height(), ratio)
                val reportedMatches = reportedSurfaceWidth > 0 && reportedSurfaceHeight > 0 &&
                    reportedSurfaceWidth == surface.width &&
                    reportedSurfaceHeight == surface.height &&
                    matchesDisplayAspectRatio(
                        reportedSurfaceWidth,
                        reportedSurfaceHeight,
                        ratio,
                    )
                surfaceSizeMatches = holderMatches || reportedMatches
            }

            fun updateSurfaceLayout() {
                if (!active) return
                val ratio = targetRatio
                val surface = currentPlayerView.videoSurfaceView
                surfaceLayoutMatches = ratio != null && surface != null && surface.isLaidOut &&
                    matchesDisplayAspectRatio(surface.width, surface.height, ratio)

                if (surfaceLayoutMatches && !surfaceAttached && surface is SurfaceView) {
                    // 此时不可见布局已经采用正确比例；Surface 第一次接收视频就是这个尺寸。
                    surfaceAttached = true
                    currentPlayerView.visibility = View.VISIBLE
                    player.setVideoSurfaceView(surface)
                }
                refreshSurfaceSize()
                maybeRevealSurface()
            }

            fun prepareSurface(ratio: Float) {
                if (!active || surfaceRevealed || startupError != null) return
                val previous = targetRatio
                if (previous == null || abs(previous - ratio) > 0.0001f) {
                    targetRatio = ratio
                    ratioVersion++
                    surfaceSizeMatches = false
                    surfaceLayoutMatches = false
                    currentPlayerView
                        .findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
                        .setAspectRatio(ratio)
                }
                updateSurfaceLayout()
            }

            val listener = object : Player.Listener {
                override fun onTracksChanged(tracks: Tracks) {
                    if (!isCurrentSource()) return
                    if (tracks.groups.isNotEmpty() && !tracks.hasVideoTrack()) {
                        // 纯音频没有视频比例可等：保持黑色画面，但不能因此永远不起播。
                        surfaceRevealed = true
                        startPlaybackIfNeeded()
                        return
                    }
                    tracks.selectedVideoAspectRatio()?.let(::prepareSurface)
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (!isCurrentSource()) return
                    displayAspectRatio(
                        width = videoSize.width,
                        height = videoSize.height,
                        pixelWidthHeightRatio = videoSize.pixelWidthHeightRatio,
                        rotationDegrees = 0, // Media3 已在 VideoSize 内应用旋转
                    )?.let(::prepareSurface)
                }

                override fun onSurfaceSizeChanged(width: Int, height: Int) {
                    if (!isCurrentSource()) return
                    reportedSurfaceWidth = width
                    reportedSurfaceHeight = height
                    refreshSurfaceSize()
                    maybeRevealSurface()
                }

                override fun onRenderedFirstFrame() {
                    if (!isCurrentSource() || !surfaceAttached) return
                    firstFrameRendered = true
                    maybeRevealSurface()
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!isCurrentSource()) return
                    failStartup()
                }
            }

            val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                updateSurfaceLayout()
            }
            val startupTimeout = Runnable {
                if (active && !surfaceRevealed) failStartup()
            }
            player.addListener(listener)
            currentPlayerView.addOnLayoutChangeListener(layoutListener)
            currentPlayerView.videoSurfaceView?.addOnLayoutChangeListener(layoutListener)
            currentPlayerView.postDelayed(startupTimeout, SURFACE_STARTUP_TIMEOUT_MS)

            onDispose {
                active = false
                currentPlayerView.removeCallbacks(startupTimeout)
                player.removeListener(listener)
                currentPlayerView.removeOnLayoutChangeListener(layoutListener)
                currentPlayerView.videoSurfaceView?.removeOnLayoutChangeListener(layoutListener)
            }
        }
    }

    // ── 起播：先 prepare，首帧就绪后由上面的门控恢复播放 ──────────
    //
    // 标题 / 副标题一并塞进 MediaItem 的元数据：系统媒体控件上显示的就是它们
    // （见 PlaybackMediaSession）。playerView 未创建前不加载，保证尺寸监听器先注册。
    LaunchedEffect(state.uri, state.startPositionMs, playerView) {
        val uri = state.uri ?: return@LaunchedEffect
        if (playerView == null) return@LaunchedEffect
        solidPlayer.setMedia(
            uri = Uri.parse(uri),
            startPositionMs = state.startPositionMs,
            autoPlay = false,
            title = state.fileName,
            subtitle = episodeLabelText,
        )
    }

    // 通知上的两行文字跟着当前文件与集数走（「下一集」原地换源后要跟着换）
    LaunchedEffect(state.fileName, episodeLabelText) {
        mediaSession.updateMetadata(state.fileName, episodeLabelText.orEmpty())
    }

    // 进度与缓冲位置轮询（拖动期间让位给手指）
    val scrubbingRef = rememberUpdatedState(scrubbing)
    val durationRef = rememberUpdatedState(durationMs)
    LaunchedEffect(solidPlayer) {
        val player = solidPlayer.player
        while (true) {
            if (scrubbingRef.value == null) {
                positionMs = player.currentPosition
                bufferedMs = player.bufferedPosition
                if (durationMs <= 0L) durationMs = player.safeDuration()
            }
            delay(POSITION_POLL_MS)
        }
    }

    // 倍速走播放器参数。弹幕引擎对倍速变化**不重置**时间轴
    // （弹幕 x 由播放位置直接推导，不存在需要纠正的累计误差）
    LaunchedEffect(state.speed, solidPlayer) {
        solidPlayer.setSpeed(state.speed)
    }

    // ── 弹幕引擎接线 ─────────────────────────────────────────────
    LaunchedEffect(engine) {
        engine?.attach(solidPlayer.clock)
    }

    // 时间轴为 null（切集瞬间）时必须显式喂一份空时间轴：
    // 「什么都不做」会让引擎继续拿着上一集的弹幕渲染，而播放位置已经跳到新集开头
    LaunchedEffect(engine, state.timeline) {
        engine?.setTimeline(state.timeline ?: DanmakuTimeline.EMPTY)
    }

    // 样式（含开关）走同一条通路：DanmakuConfig 是 data class，改哪一项就只影响哪一项
    LaunchedEffect(engine, state.danmakuConfig) {
        engine?.setConfig(state.danmakuConfig)
    }

    // ── 字幕样式接线 ─────────────────────────────────────────────
    // 字幕由 PlayerView 内置的字幕层渲染，偏好一变就重新套一遍样式，
    // 所以在设置面板里拖字号滑杆时，画面上的字幕是**即时**跟着变的。
    LaunchedEffect(playerView, state.subtitlePrefs) {
        playerView?.applySubtitleStyle(state.subtitlePrefs)
    }

    // ── 默认字幕语言：每集只自动套用一次 ────────────────────────────
    //
    // 轨道列表在起播后由 `onTracksChanged` 填充。本集第一次拿到非空轨道列表时，
    // 按「默认字幕语言」找一条匹配的轨道选中；一条都对不上就保持播放器默认
    // （通常是第一条，也可能是无字幕），不去强行关掉视频自带的字幕。
    //
    // 用一个「本集是否已套用」的标记兜住重复触发：用户手动关掉字幕后，
    // 不应因为后续一次 onTracksChanged 又把它自动打开。换集时随 uri 重置。
    LaunchedEffect(state.uri) {
        subtitleAutoApplied = false
    }
    LaunchedEffect(subtitleTracks, state.subtitlePrefs.defaultLanguage, subtitleAutoApplied) {
        if (subtitleAutoApplied || subtitleTracks.isEmpty()) return@LaunchedEffect
        val language = state.subtitlePrefs.defaultLanguage
        val match = subtitleTracks.firstOrNull { language.matches(it.language) }
        if (match != null && !match.selected) {
            solidPlayer.selectSubtitleTrack(match.indexInGroup)
        }
        // 无论是否命中都标记为已处理：命中就固定住，没命中就尊重播放器默认选择。
        subtitleAutoApplied = true
    }

    LaunchedEffect(engine, state.offsetMs) {
        engine?.setOffset(state.offsetMs)
    }

    // 一次性提示：**先消费、再显示**（见 FolderListScreen 里的同款说明）。
    // 反过来的话，`showSnackbar` 挂起期间页面一旦离开组合（退出去/换页），
    // 协程被取消、`consumeMessage()` 永远不会执行，这条消息会在下次进页时再弹一遍。
    LaunchedEffect(state.message) {
        val message = messageText ?: return@LaunchedEffect
        viewModel.consumeMessage()
        snackbarHostState.showSnackbar(message)
    }

    // ── 抽出来给多处复用的动作 ───────────────────────────────────
    val goToNextEpisode = {
        state.nextEpisodeId?.let { next ->
            // 切集前先把当前进度落库：原地换源不会触发本页的 onDispose
            viewModel.savePosition(solidPlayer.player.currentPosition, solidPlayer.player.safeDuration())
            // 立刻停住画面：新一集的 uri 要等一次 DB 查询才到位，
            // 不停的话用户点完「下一集」还会看到上一集继续播几十毫秒
            solidPlayer.pause()
            viewModel.switchEpisode(next)
        }
        Unit
    }

    /** 收起弹幕设置面板。顺带把样式落库 —— 面板可能一直开着就被关掉了。 */
    val dismissSettings = {
        viewModel.persistDanmakuStyle()
        viewModel.persistSubtitleStyle()
        showSettings = false
    }

    /** 播放 / 暂停。底部按钮与「双击画面」共用一份实现（含暂停时落库进度）。 */
    val togglePlayPause = {
        if (solidPlayer.player.isPlaying) {
            solidPlayer.pause()
            viewModel.savePosition(
                solidPlayer.player.currentPosition,
                solidPlayer.player.safeDuration(),
            )
        } else {
            solidPlayer.play()
        }
    }

    // 面板打开时返回键先收面板，而不是直接退出播放页。
    // （原来用的是 ModalBottomSheet，它自带这个行为；换成自绘浮层后必须自己补上）
    BackHandler(enabled = showSettings) { dismissSettings() }

    // 播完自动接下一集
    LaunchedEffect(ended) {
        if (ended && state.nextEpisodeId != null) goToNextEpisode()
    }

    // 控制层自动隐藏：暂停、拖动、长按加速、菜单展开时都不隐藏。
    // 键用「是否在拖动」这个布尔量而不是 scrubbing 本身 —— 后者每移动一像素就变一次，
    // 会把本 Effect 按帧重启一遍（虽然每次都立即 return，但白建白拆协程）
    LaunchedEffect(
        controlsVisible,
        playing,
        scrubbing != null,
        accelerating,
        speedMenuOpen,
        showSettings,
    ) {
        val keepVisible = !controlsVisible || !playing || scrubbing != null ||
            accelerating || speedMenuOpen || showSettings
        if (keepVisible) return@LaunchedEffect
        delay(CONTROLS_AUTO_HIDE_MS)
        controlsVisible = false
    }

    // 整页包在浮层方案里（见 Overlay）：控制栏、菜单、设置面板、Snackbar 都压在画面上，
    // 不跟应用的明暗模式走；M3 组件因此自动是深底 + 主题强调色。
    MaterialTheme(colorScheme = LocalOverlayColorScheme.current) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            VideoSurface(
                player = solidPlayer.player,
                onPlayerViewReady = { playerView = it },
                onDanmakuViewReady = { danmakuView ->
                    if (engine == null) engine = DanmakuEngine(danmakuView)
                },
                modifier = Modifier.fillMaxSize(),
            )

            // 初始化期间最后一道黑色遮挡。真正的防拉伸由上面的启动门控保证：
            // 先断开视频输出、按比例完成不可见布局，再绑定 Surface；这里只负责把
            // 「Surface 已绑定，但真实尺寸/首帧/preDraw 尚未全部就绪」的空档盖住。
            // 这一层没有任何指针输入修饰符，不参与命中测试，不会挡住下面的手势层。
            if (!surfaceRevealed) {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black))
            }

            // 视频初始化超时 / 解码失败时只显示这句话，保持黑色底，绝不强行揭示视频。
            startupError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                )
            }

            // 手势层：单击切控制层 / 双击播放暂停 / 横滑调进度 / 长按临时加速。
            // 放在控件之前（也就是控件之下），点在按钮上时事件被按钮吃掉，不会误触发。
            //
            // **面板打开时必须关掉**：手势层用的是 `awaitFirstDown(requireUnconsumed = false)`，
            // 它不理会事件是否已被上层（滑杆）消费 —— 不停用的话，在滑杆上按住不放
            // 会一边拖滑杆一边触发 3 倍速，点一下滑杆还会顺手把控制层切没。
            //
            // 四种手势必须在**同一个 awaitEachGesture 循环**里判定：拆成多个 pointerInput
            // 会互相消费事件（拖动一旦被别人消费，判定期就会把这一手势当成「事件被吃掉」，
            // 反过来又触发长按加速）。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(solidPlayer, showSettings) {
                        if (showSettings) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()

                            // ── 判定期：在「长按阈值」之内先看手指往哪走 ──────────
                            // 三种去向：抬手（单击 / 双击候选）、横向超过 slop（拖动调进度）、
                            // 超时未动（长按加速）。
                            var dx = 0f
                            var horizontalDrag = false
                            val timedOut = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change == null || !change.pressed) break
                                    dx = change.position.x - down.position.x
                                    if (abs(dx) > viewConfiguration.touchSlop) {
                                        horizontalDrag = true
                                        break
                                    }
                                }
                            } == null

                            when {
                                // 超时未动：长按临时加速，松手恢复
                                timedOut -> {
                                    val previousSpeed = solidPlayer.player.playbackParameters.speed
                                    solidPlayer.setSpeed(LONG_PRESS_SPEED)
                                    accelerating = true
                                    try {
                                        waitForUpOrCancellation()
                                    } finally {
                                        solidPlayer.setSpeed(previousSpeed)
                                        accelerating = false
                                    }
                                }

                                horizontalDrag -> {
                                    // 拖动中只更新浮层与进度条，**松手才 seek** ——
                                    // 每拖一像素就 seek 一次会让播放器反复重建缓冲区，表现为卡顿
                                    // （与手绘进度条同一条约定）。
                                    val duration = durationRef.value
                                    val startPosition = solidPlayer.player.currentPosition
                                    val width = size.width.toFloat().coerceAtLeast(1f)
                                    var target: Long? = null
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        change.consume()
                                        // 时长还没就绪时拖了也不知道往哪跳，只把手势吃掉
                                        if (duration <= 0L) continue
                                        dx = change.position.x - down.position.x
                                        val next =
                                            (startPosition + (dx / width * SEEK_FULL_SWEEP_MS).toLong())
                                                .coerceIn(0L, duration)
                                        target = next
                                        seekPreview = SeekPreview(next, next - startPosition)
                                        scrubbing = (next.toFloat() / duration).coerceIn(0f, 1f)
                                    }
                                    seekPreview = null
                                    scrubbing = null
                                    target?.let {
                                        solidPlayer.seekTo(it)
                                        positionMs = it
                                    }
                                }

                                // 抬手：等一个双击窗口。等到了是双击（播放/暂停），等不到是单击（切控制层）。
                                // 代价是单击最多晚 doubleTapTimeout（约 300ms）才切控制层 ——
                                // 「同一个手势位既要点一下又要双击两下」避不开这个取舍。
                                else -> {
                                    val secondDown =
                                        withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
                                            awaitFirstDown(requireUnconsumed = false)
                                        }
                                    if (secondDown != null) {
                                        secondDown.consume()
                                        waitForUpOrCancellation()
                                        togglePlayPause()
                                    } else {
                                        controlsVisible = !controlsVisible
                                    }
                                }
                            }
                        }
                    },
            )

            // 弹幕设置面板打开时收起上下控制栏：面板纵向铺满整屏，
            // 留着控制栏会被面板盖掉右半边，看起来像按钮凭空断了一截
            AnimatedVisibility(
                visible = controlsVisible && !showSettings,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                val defaultTitle = stringResource(R.string.player_topbar_default_title)
                val subtitleSeparator = stringResource(R.string.player_topbar_subtitle_separator)
                PlayerTopBar(
                    fileName = state.fileName.ifBlank { defaultTitle },
                    subtitle = listOfNotNull(episodeLabelText, danmakuStatusText)
                        .joinToString(subtitleSeparator),
                    compact = compact,
                    canReloadDanmaku = state.episodeId != null,
                    onBack = onBack,
                    onReloadDanmaku = viewModel::reloadDanmaku,
                )
            }

            AnimatedVisibility(
                visible = controlsVisible && !showSettings,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                PlayerBottomBar(
                    positionMs = positionMs,
                    durationMs = durationMs,
                    bufferedMs = bufferedMs,
                    scrubbingFraction = scrubbing,
                    playing = playing,
                    compact = compact,
                    danmakuEnabled = state.danmakuEnabled,
                    episodeLabel = state.episodeLabel,
                    speed = state.speed,
                    speedMenuOpen = speedMenuOpen,
                    subtitleTracks = subtitleTracks,
                    subtitleMenuOpen = subtitleMenuOpen,
                    hasNext = state.nextEpisodeId != null,
                    nextEpisodeTitle = state.nextEpisodeTitle,
                    onScrub = { scrubbing = it },
                    onScrubFinished = { fraction ->
                        val target = (durationMs * fraction).toLong()
                        solidPlayer.seekTo(target)
                        positionMs = target
                        scrubbing = null
                    },
                    onTogglePlay = togglePlayPause,
                    onToggleDanmaku = viewModel::toggleDanmaku,
                    onOpenSettings = { showSettings = true },
                    onSubtitleMenuOpenChange = { subtitleMenuOpen = it },
                    onSubtitleTrackSelected = { index ->
                        solidPlayer.selectSubtitleTrack(index)
                        // 手动选择后不再接受自动套用，尊重用户的显式表达
                        subtitleAutoApplied = true
                    },
                    onSubtitleOff = {
                        solidPlayer.disableSubtitles()
                        subtitleAutoApplied = true
                    },
                    onNextEpisode = goToNextEpisode,
                    onSpeedMenuOpenChange = { speedMenuOpen = it },
                    onSpeedSelected = viewModel::setSpeed,
                    isFullscreen = orientationMode.isFullscreen,
                    onToggleFullscreen = { orientationMode = orientationMode.toggle() },
                )
            }

            if (accelerating) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(color = Color(0x99000000), shape = MaterialTheme.shapes.small)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.player_overlay_accelerating,
                            formatSpeed(LONG_PRESS_SPEED),
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                    )
                }
            }

            // 横滑调进度的浮层：位置与「加速中」一致，形态也一致。
            // 必须给出**目标时间**而不是只给一个偏移量 —— 隔几分钟调一次时轴，
            // 用户需要知道「松手会跳到哪儿」，否则只能靠试。
            seekPreview?.let { preview ->
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(color = Color(0xCC000000), shape = MaterialTheme.shapes.small)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(
                                R.string.player_overlay_seek_position,
                                formatTime(preview.positionMs),
                                formatTime(durationMs),
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                        )
                        Text(
                            text = formatDelta(preview.deltaMs)
                                ?: stringResource(R.string.player_overlay_seek_no_change),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (preview.deltaMs >= 0L) SeekForward else SeekBackward,
                        )
                    }
                }
            }

            // 弹幕侧的异常提示：只在控制层可见时出现，避免长时间遮挡画面
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                OverlayBanner(
                    state = state,
                    onRetry = viewModel::retryDanmaku,
                    modifier = Modifier.padding(top = 64.dp),
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 104.dp),
            )

            // 播放设置面板放在本 Box 的**最后一个子项**（也就是最上层）：
            // 它要盖住画面、盖住控制栏，并且面板外侧的点击层要能挡住下层所有手势
            PlaySettingsPanel(
                visible = showSettings,
                prefs = state.danmakuPrefs,
                subtitlePrefs = state.subtitlePrefs,
                blockedCount = state.blockedCount,
                offsetMs = state.offsetMs,
                onAlphaChange = viewModel::setAlphaPercent,
                onTextScaleChange = viewModel::setTextScalePercent,
                onScrollSecondsChange = viewModel::setScrollSeconds,
                onStrokeWidthChange = viewModel::setStrokeWidthDp,
                onDisplayAreaChange = viewModel::setDisplayAreaPercent,
                onSubtitleTextSizeChange = viewModel::setSubtitleTextSizeSp,
                onSubtitleOutlineChange = viewModel::setSubtitleOutlineEnabled,
                // 滑杆松手 / 开关切换 / 面板关闭时落库。拖动过程中只改内存，见 PlayerViewModel 里的说明。
                onCommitStyle = viewModel::persistDanmakuStyle,
                onCommitSubtitleStyle = viewModel::persistSubtitleStyle,
                onApplyBlockRules = viewModel::applyBlockRules,
                onNudgeOffset = viewModel::nudgeOffset,
                onResetOffset = viewModel::resetOffset,
                onReset = viewModel::resetStyles,
                onDismiss = dismissSettings,
            )
        }
    }
}

/**
 * 画面顶部的提示条。
 *
 * 三种情况会露头：「点开即识别」正在跑（纯提示，不给按钮）、
 * 文件没能识别出弹幕库（给「重试」= 再发一次识别）、弹幕加载失败（给「重试」= 再拉一次）。
 * 其余情况不打扰用户 —— 文档 §11「任何弹幕相关的失败都不能阻塞播放」。
 *
 * **多候选是个例外：一律不露头**（见 [PlayerUiState.ambiguous]）。那种情况多提示一句
 * 只是噪音 —— 用户此刻正要开始看片，而他能做的动作只有「回媒体库手动选」，
 * 不如直接按无弹幕播过去。注意它挡不住：这时 `episodeId == null`，
 * 下面 `noEpisode` 那半边本来就会让提示条弹出来。
 */
@Composable
private fun OverlayBanner(
    state: PlayerUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.ready) return
    if (state.ambiguous) return

    val noEpisode = state.episodeId == null
    // 识别中一定显示；其余只在「未识别」或「弹幕加载失败」时显示
    if (!state.matching && !noEpisode && !state.retryable) return

    Row(
        modifier = modifier
            .background(color = Color(0x99000000), shape = MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = state.danmakuStatus.asString(),
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
        )
        // 识别中不给重试：请求还在飞，再点一下只会多打一次服务端
        if (state.retryable) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.common_retry)) }
        }
    }
}

/**
 * 顶部：返回、标题与弹幕状态、重新拉取。
 *
 * 竖屏（[compact]）只把图标按钮收紧到 44dp；两行文字走 type scale（`titleSmall` / `bodySmall`），
 * 不再为紧凑态另设一套字号。
 *
 * 挖孔内边距加在**渐变的后面**：背景铺满刘海区（否则顶部会缺一条渐变），只把内容推进安全区。
 * 横屏时挖孔在左右两侧，同一行代码顺带把返回按钮从刘海下面挪出来。
 */
@Composable
private fun PlayerTopBar(
    fileName: String,
    subtitle: String,
    compact: Boolean,
    canReloadDanmaku: Boolean,
    onBack: () -> Unit,
    onReloadDanmaku: () -> Unit,
) {
    val iconButtonSize = if (compact) 44.dp else 48.dp

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
            .windowInsetsPadding(WindowInsets.displayCutout)
            .padding(horizontal = 4.dp)
            .padding(top = 2.dp, bottom = if (compact) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(iconButtonSize)) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.common_cd_back),
                tint = Color.White,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = fileName,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xB3FFFFFF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onReloadDanmaku,
            enabled = canReloadDanmaku,
            modifier = Modifier.size(iconButtonSize),
        ) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = stringResource(R.string.player_cd_reload_danmaku),
                tint = if (canReloadDanmaku) Color.White else Color(0x59FFFFFF),
            )
        }
    }
}

/** 底部：时间、进度条、播放控制行。 */
@Composable
private fun PlayerBottomBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    scrubbingFraction: Float?,
    playing: Boolean,
    compact: Boolean,
    danmakuEnabled: Boolean,
    episodeLabel: UiText?,
    speed: Float,
    speedMenuOpen: Boolean,
    subtitleTracks: List<EmbeddedSubtitleTrack>,
    subtitleMenuOpen: Boolean,
    hasNext: Boolean,
    nextEpisodeTitle: String?,
    onScrub: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit,
    onTogglePlay: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onOpenSettings: () -> Unit,
    onSubtitleMenuOpenChange: (Boolean) -> Unit,
    onSubtitleTrackSelected: (Int) -> Unit,
    onSubtitleOff: () -> Unit,
    onNextEpisode: () -> Unit,
    onSpeedMenuOpenChange: (Boolean) -> Unit,
    onSpeedSelected: (Float) -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
) {
    // 拖动中显示手指指向的位置，松手后回到播放器的真实位置
    val shownPositionMs = scrubbingFraction?.let { (durationMs * it).toLong() } ?: positionMs
    val playedFraction = if (durationMs > 0L) {
        (shownPositionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedFraction = if (durationMs > 0L) {
        (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    val iconButtonSize = if (compact) 44.dp else 48.dp
    // 集数标签是 ViewModel 产出的 UiText，在这里换成真正的文本
    val episodeLabelText = if (episodeLabel != null) episodeLabel.asString() else ""

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000))))
            .windowInsetsPadding(WindowInsets.displayCutout)
            .padding(horizontal = 12.dp)
            .padding(top = if (compact) 16.dp else 24.dp, bottom = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatTime(shownPositionMs),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
            )
            Text(
                text = stringResource(R.string.player_bottombar_duration, formatTime(durationMs)),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xB3FFFFFF),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = episodeLabelText,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xB3FFFFFF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        PlayerProgressBar(
            playedFraction = playedFraction,
            bufferedFraction = bufferedFraction,
            enabled = durationMs > 0L,
            onScrub = onScrub,
            onScrubFinished = onScrubFinished,
            modifier = Modifier.fillMaxWidth(),
        )

        // 控制行：按参考图重排 —— 左侧是「弹幕开关 / 弹幕设置」两个图标，
        // 右侧依次是「下一集 / 字幕 / 倍速」，全屏按钮固定在整行最右（屏幕右下角）。
        // 两个弹幕图标做成 B 站那种「带天线的屏幕 + 弹字 + 右下角徽标」的样式且不带文字，
        // 字幕与倍速只留文字，竖屏一行才排得开。
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onTogglePlay, modifier = Modifier.size(iconButtonSize)) {
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) {
                        stringResource(R.string.player_cd_pause)
                    } else {
                        stringResource(R.string.player_cd_play)
                    },
                    tint = Color.White,
                )
            }
            DanmakuToggle(enabled = danmakuEnabled, compact = compact, onClick = onToggleDanmaku)
            // semantics 的 lambda 不是 @Composable，描述文字要先在 Composable 体里取好
            val danmakuSettingsCd = stringResource(R.string.player_cd_danmaku_settings)
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(iconButtonSize)) {
                DanmakuScreenIcon(
                    badge = DanmakuGlyphBadge.Gear,
                    frameTint = Color.White,
                    badgeTint = Color.White,
                    compact = compact,
                    modifier = Modifier.semantics { contentDescription = danmakuSettingsCd },
                )
            }
            Spacer(Modifier.weight(1f))
            NextEpisodeButton(
                enabled = hasNext,
                nextEpisodeTitle = nextEpisodeTitle,
                compact = compact,
                onClick = onNextEpisode,
            )
            SubtitleTrackButton(
                tracks = subtitleTracks,
                expanded = subtitleMenuOpen,
                compact = compact,
                onExpandedChange = onSubtitleMenuOpenChange,
                onTrackSelected = onSubtitleTrackSelected,
                onSubtitleOff = onSubtitleOff,
            )
            SpeedButton(
                speed = speed,
                expanded = speedMenuOpen,
                compact = compact,
                onExpandedChange = onSpeedMenuOpenChange,
                onSelected = onSpeedSelected,
            )
            // 全屏按钮：占控制行最右（即屏幕右下角），图标用「展开四角 ↔ 收起四角」，
            // 与图片右下角的全屏按钮一致。横屏即全屏，再点一次退回跟随系统。
            IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(iconButtonSize)) {
                Icon(
                    imageVector = if (isFullscreen) {
                        Icons.Filled.FullscreenExit
                    } else {
                        Icons.Filled.Fullscreen
                    },
                    contentDescription = if (isFullscreen) {
                        stringResource(R.string.player_cd_exit_fullscreen)
                    } else {
                        stringResource(R.string.player_cd_enter_fullscreen)
                    },
                    tint = Color.White,
                )
            }
        }
    }
}

/**
 * 可拖动的进度条。
 *
 * 用 `Canvas` 手绘而不是 Material3 的 `Slider`：后者的轨道/滑块尺寸与内边距是为**表单**设计的，
 * 放进播放器要么过粗、要么靠 `Modifier.scale` 硬缩（连带把触摸区也缩掉）。
 *
 * 触摸区高度 28dp，视觉轨道 3dp —— 手指按得准，画面看着细。
 */
@Composable
private fun PlayerProgressBar(
    playedFraction: Float,
    bufferedFraction: Float,
    enabled: Boolean,
    onScrub: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackColor = Color(0x59FFFFFF)
    val bufferedColor = Color(0x99FFFFFF)
    val accent = Overlay.Accent
    val thumbRadius = if (enabled) 6.5f else 0f

    Canvas(
        modifier = modifier
            .height(28.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var fraction = (down.position.x / size.width).coerceIn(0f, 1f)
                    onScrub(fraction)
                    down.consume()

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        val next = (change.position.x / size.width).coerceIn(0f, 1f)
                        if (next != fraction) {
                            fraction = next
                            onScrub(fraction)
                        }
                        change.consume()
                    }
                    onScrubFinished(fraction)
                }
            },
    ) {
        val centerY = size.height / 2f
        val barHeight = 3.dp.toPx()
        val radius = thumbRadius.dp.toPx()
        val left = radius
        val barWidth = (size.width - radius * 2f).coerceAtLeast(0f)
        val corner = CornerRadius(barHeight / 2f)

        fun segment(fraction: Float): Size = Size((barWidth * fraction).coerceAtLeast(0f), barHeight)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(left, centerY - barHeight / 2f),
            size = Size(barWidth, barHeight),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = bufferedColor,
            topLeft = Offset(left, centerY - barHeight / 2f),
            size = segment(bufferedFraction.coerceIn(0f, 1f)),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = accent,
            topLeft = Offset(left, centerY - barHeight / 2f),
            size = segment(playedFraction.coerceIn(0f, 1f)),
            cornerRadius = corner,
        )
        if (radius > 0f) {
            drawCircle(
                color = accent,
                radius = radius,
                center = Offset(left + barWidth * playedFraction.coerceIn(0f, 1f), centerY),
            )
        }
    }
}

/** 弹幕图标右下角的小徽标：开关用对勾、设置用齿轮。 */
private enum class DanmakuGlyphBadge { Check, Gear }

/**
 * B 站风格的「弹幕」图标：一只带兔耳天线的电视屏幕框，屏内是「弹」字，
 * 右下角叠一枚小徽标（开关 → 对勾；设置 → 齿轮）。
 *
 * 参照参考图里弹幕开关 / 弹幕设置两枚图标绘制，而不是套一个通用 Material 图标 ——
 * 「弹幕」这个概念没有通用的图形符号，而「屏幕 + 弹字」一眼就能认出来。
 *
 * @param frameTint 屏幕框、天线、「弹」字的颜色
 * @param badgeTint 右下角徽标的颜色（开关打开时用强调色，关闭时压暗）
 */
@Composable
private fun DanmakuScreenIcon(
    badge: DanmakuGlyphBadge,
    frameTint: Color,
    badgeTint: Color,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val glyphSize = if (compact) 22.dp else 24.dp
    val strokeDp = if (compact) 1.4.dp else 1.6.dp
    val badgeSize = if (compact) 11.dp else 12.dp
    Box(modifier = modifier.size(glyphSize)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val sw = strokeDp.toPx()
            // 屏幕区占下方约 3/4，顶部留出天线高度
            val screenTop = h * 0.26f
            val screenLeft = sw / 2f + w * 0.04f
            val screenRight = w - sw / 2f - w * 0.04f
            val screenBottom = h - sw / 2f
            val corner = CornerRadius(w * 0.16f, w * 0.16f)
            // 兔耳天线：两道斜线从屏幕上沿向左右上方张开
            drawLine(
                color = frameTint,
                start = Offset(w * 0.34f, screenTop + sw * 0.2f),
                end = Offset(w * 0.15f, h * 0.03f),
                strokeWidth = sw,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = frameTint,
                start = Offset(w * 0.66f, screenTop + sw * 0.2f),
                end = Offset(w * 0.85f, h * 0.03f),
                strokeWidth = sw,
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                color = frameTint,
                topLeft = Offset(screenLeft, screenTop),
                size = Size(screenRight - screenLeft, screenBottom - screenTop),
                cornerRadius = corner,
                style = Stroke(width = sw),
            )
        }
        // 「弹」字放在屏幕区正中（比整框中心略低，让开天线）
        Text(
            text = "弹",
            color = frameTint,
            fontSize = if (compact) 9.sp else 10.sp,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = glyphSize * 0.12f),
        )
        // 右下角徽标
        Icon(
            imageVector = when (badge) {
                DanmakuGlyphBadge.Check -> Icons.Filled.Check
                DanmakuGlyphBadge.Gear -> Icons.Filled.Settings
            },
            contentDescription = null,
            tint = badgeTint,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(badgeSize),
        )
    }
}

/** 弹幕开关。图标样式照参考图：带天线的屏幕 + 「弹」字，右下角对勾随开关变色。 */
@Composable
private fun DanmakuToggle(enabled: Boolean, compact: Boolean, onClick: () -> Unit) {
    // semantics 的 lambda 不是 @Composable，描述文字要先在 Composable 体里取好
    val toggleDescription = if (enabled) {
        stringResource(R.string.player_cd_danmaku_off)
    } else {
        stringResource(R.string.player_cd_danmaku_on)
    }
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(if (compact) 44.dp else 48.dp)
            .semantics {
                contentDescription = toggleDescription
            },
    ) {
        DanmakuScreenIcon(
            badge = DanmakuGlyphBadge.Check,
            frameTint = if (enabled) Color.White else Color(0x99FFFFFF),
            badgeTint = if (enabled) Overlay.Accent else Color(0x59FFFFFF),
            compact = compact,
        )
    }
}

/**
 * 字幕轨道选择按钮：列出**内嵌字幕轨道**（视频容器自带）+ 一个「关闭字幕」项。
 *
 * 为什么放底栏而不是设置面板：字幕轨是「这一集就选一次」的动作，和倍速、下一集同级；
 * 而设置面板里管的是**样式**（字号 / 描边），是跨集通用的偏好，两者语义不同。
 *
 * 轨道为空（视频没有内嵌字幕）时按钮**仍然可点**，菜单里只给一句「本视频没有内嵌字幕」——
 * 而不是把按钮置灰：置灰会让用户以为「功能坏了」，点开看到说明才知道是片源本身没有。
 */
@Composable
private fun SubtitleTrackButton(
    tracks: List<EmbeddedSubtitleTrack>,
    expanded: Boolean,
    compact: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onTrackSelected: (Int) -> Unit,
    onSubtitleOff: () -> Unit,
) {
    // 有任一条轨道被选中 → 认为字幕是「开」的，用亮白；否则用暗白
    val active = tracks.any { it.selected }
    // 选中态用勾选图标表示（M3 菜单的惯例），不再靠文字变色
    val check: @Composable () -> Unit = {
        Icon(
            imageVector = Icons.Filled.Check,
            contentDescription = null,
            tint = Overlay.Accent,
        )
    }
    Box {
        TextButton(
            onClick = { onExpandedChange(true) },
            contentPadding = toggleContentPadding(compact),
            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
        ) {
            // 参考图里「字幕」是纯文字、不带图标
            Text(
                text = stringResource(R.string.player_bottombar_subtitle),
                style = toggleTextStyle(compact),
                color = if (active) Color.White else Color(0x99FFFFFF),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            if (tracks.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.player_subtitle_menu_empty)) },
                    enabled = false,
                    onClick = {},
                )
            } else {
                tracks.forEach { track ->
                    DropdownMenuItem(
                        text = { Text(track.label) },
                        trailingIcon = if (track.selected) check else null,
                        onClick = {
                            onTrackSelected(track.indexInGroup)
                            onExpandedChange(false)
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.player_subtitle_menu_off)) },
                    trailingIcon = if (active) null else check,
                    onClick = {
                        onSubtitleOff()
                        onExpandedChange(false)
                    },
                )
            }
        }
    }
}

@Composable
private fun NextEpisodeButton(
    enabled: Boolean,
    nextEpisodeTitle: String?,
    compact: Boolean,
    onClick: () -> Unit,
) {
    // 有标题就把标题带进描述（「下一集：xxx」），没有就只说「下一集」—— 两条资源变体，不做拼接
    val nextDescription = if (nextEpisodeTitle != null) {
        stringResource(R.string.player_cd_next_episode_title, nextEpisodeTitle)
    } else {
        stringResource(R.string.player_cd_next_episode)
    }
    TextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = toggleContentPadding(compact),
        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.SkipNext,
            contentDescription = nextDescription,
            tint = if (enabled) Color.White else Color(0x59FFFFFF),
            modifier = Modifier.size(if (compact) 16.dp else 18.dp),
        )
        Spacer(Modifier.width(if (compact) 2.dp else 4.dp))
        Text(
            text = stringResource(R.string.player_bottombar_next_episode),
            style = toggleTextStyle(compact),
            color = if (enabled) Color.White else Color(0x59FFFFFF),
        )
    }
}

@Composable
private fun SpeedButton(
    speed: Float,
    expanded: Boolean,
    compact: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelected: (Float) -> Unit,
) {
    Box {
        TextButton(
            onClick = { onExpandedChange(true) },
            contentPadding = toggleContentPadding(compact),
            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
        ) {
            // 参考图里「倍速」是纯文字；当前倍速在展开菜单里用勾选标出
            Text(
                text = stringResource(R.string.player_bottombar_speed),
                style = toggleTextStyle(compact),
                color = Color.White,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            SPEED_OPTIONS.forEach { option ->
                DropdownMenuItem(
                    text = { Text(formatSpeed(option)) },
                    trailingIcon = if (option == speed) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = Overlay.Accent,
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        onSelected(option)
                        onExpandedChange(false)
                    },
                )
            }
        }
    }
}

/** 底栏那几个文字按钮的内边距：紧凑态左右各收 4dp，一行多个控件才排得下。 */
private fun toggleContentPadding(compact: Boolean): PaddingValues = if (compact) {
    PaddingValues(horizontal = 8.dp, vertical = 4.dp)
} else {
    ButtonDefaults.TextButtonContentPadding
}

/**
 * 底栏文字按钮的字样：紧凑态 12sp、非紧凑 14sp，都取自 type scale（labelMedium / labelLarge）。
 *
 * 之前是写死的 `12.sp` / `13.sp`；现在字重、行高、字距都跟着体系走，只留「紧凑态小一号」这一条取舍。
 */
@Composable
private fun toggleTextStyle(compact: Boolean) =
    if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge

/**
 * 播放设置面板（**右侧滑出**）：弹幕与字幕两块。
 *
 * 放在播放页而不是设置页，是为了**即时预览**：拖滑杆时画面上的弹幕/字幕立刻跟着变，
 * 不需要「改完再退出去重进一次」这种反馈闭环。形态照弹弹play —— 贴在屏幕右侧纵向铺满，
 * 画面留在左边，调参时能直接看到效果；比底部弹出的面板少挡画面（横屏下底栏本来就在下半屏）。
 *
 * 字幕只有两项（字号 / 描边），刻意**复用弹幕那套滑杆与开关的形态和配色**：
 * 两块参数是同一类操作，长得一样用户才不用重新学一遍。
 * 但两者的渲染路径完全不同 —— 弹幕是自研 Canvas 引擎，字幕走 `PlayerView` 内置字幕层，
 * 所以选项粒度也不同（弹幕的描边能连续调，字幕只能选有没有）。
 *
 * 三处配套约定，改动前先看一眼：
 * 1. 面板打开时**上下控制栏收起**（见 [PlayerScreen] 里 `visible = controlsVisible && !showSettings`）；
 * 2. 面板打开时**画面手势层停用**（`pointerInput(solidPlayer, showSettings)`），
 *    否则在滑杆上长按会连带触发 3 倍速；
 * 3. 点面板外侧任意位置收起 —— 那层点击层覆盖全屏，因此它必须是最上层，且只能在面板打开时存在。
 *
 * 面板永远盖在画面上，所以配色**不跟应用的明暗模式走**：整页包在
 * [com.solidplayer.ui.theme.LocalOverlayColorScheme]（当前色板的深色档）里，
 * 组件一律用它的角色上色（见 [Overlay]）。
 */
@Composable
private fun PlaySettingsPanel(
    visible: Boolean,
    prefs: DanmakuPreferences,
    subtitlePrefs: SubtitlePreferences,
    blockedCount: Int,
    offsetMs: Long,
    onAlphaChange: (Int) -> Unit,
    onTextScaleChange: (Int) -> Unit,
    onScrollSecondsChange: (Float) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onDisplayAreaChange: (Int) -> Unit,
    onSubtitleTextSizeChange: (Int) -> Unit,
    onSubtitleOutlineChange: (Boolean) -> Unit,
    onCommitStyle: () -> Unit,
    onCommitSubtitleStyle: () -> Unit,
    onApplyBlockRules: (String) -> Unit,
    onNudgeOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    // 屏蔽词是「编辑 → 应用」两段式：滑杆要即时反馈，屏蔽词却需要重建时间轴，不适合每敲一个字就跑一次
    var rulesDraft by remember(prefs.blockRulesRaw) { mutableStateOf(prefs.blockRulesRaw) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // 横屏给固定宽度（约占 1/3 屏宽），竖屏按比例 —— 竖屏手机上固定 320dp 会占满整块屏幕
        val panelWidth = if (maxWidth > 600.dp) 320.dp else maxWidth * 0.86f

        // 面板外侧的点击层：点一下就收起。未展开时整块不参与测量，也不会挡住下层手势
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x33000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(initialOffsetX = { it }),
            exit = slideOutHorizontally(targetOffsetX = { it }),
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            Column(
                modifier = Modifier
                    .width(panelWidth)
                    .fillMaxHeight()
                    .background(Overlay.Background)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.player_panel_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = Overlay.Label,
                    )
                    TextButton(
                        onClick = onReset,
                        colors = ButtonDefaults.textButtonColors(contentColor = Overlay.Accent),
                    ) {
                        Text(stringResource(R.string.common_reset))
                    }
                }

                SectionTitle(stringResource(R.string.danmaku_title))

                LabeledSlider(
                    label = stringResource(R.string.danmaku_alpha_label),
                    valueText = stringResource(R.string.danmaku_percent_value, prefs.alphaPercent),
                    value = prefs.alphaPercent.toFloat(),
                    range = DanmakuPreferenceCodec.MIN_ALPHA_PERCENT.toFloat()..
                        DanmakuPreferenceCodec.MAX_ALPHA_PERCENT.toFloat(),
                    onChange = { onAlphaChange(it.toInt()) },
                    onChangeFinished = onCommitStyle,
                )

                LabeledSlider(
                    label = stringResource(R.string.common_text_size_label),
                    valueText = stringResource(
                        R.string.danmaku_percent_value,
                        prefs.textScalePercent,
                    ),
                    value = prefs.textScalePercent.toFloat(),
                    range = DanmakuPreferenceCodec.MIN_TEXT_SCALE_PERCENT.toFloat()..
                        DanmakuPreferenceCodec.MAX_TEXT_SCALE_PERCENT.toFloat(),
                    onChange = { onTextScaleChange(it.toInt()) },
                    onChangeFinished = onCommitStyle,
                )

                LabeledSlider(
                    label = stringResource(R.string.danmaku_display_area_label),
                    valueText = if (prefs.displayAreaPercent >=
                        DanmakuPreferenceCodec.MAX_DISPLAY_AREA_PERCENT
                    ) {
                        stringResource(R.string.danmaku_display_area_full)
                    } else {
                        stringResource(R.string.danmaku_percent_value, prefs.displayAreaPercent)
                    },
                    value = prefs.displayAreaPercent.toFloat(),
                    range = DanmakuPreferenceCodec.MIN_DISPLAY_AREA_PERCENT.toFloat()..
                        DanmakuPreferenceCodec.MAX_DISPLAY_AREA_PERCENT.toFloat(),
                    onChange = { onDisplayAreaChange(it.toInt()) },
                    onChangeFinished = onCommitStyle,
                )

                Text(
                    text = stringResource(R.string.player_panel_display_area_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Overlay.Hint,
                )

                LabeledSlider(
                    label = stringResource(R.string.danmaku_scroll_seconds_label),
                    valueText = stringResource(
                        R.string.player_panel_scroll_seconds_value,
                        prefs.scrollSeconds,
                    ),
                    value = prefs.scrollSeconds,
                    range = DanmakuPreferenceCodec.MIN_SCROLL_SECONDS..
                        DanmakuPreferenceCodec.MAX_SCROLL_SECONDS,
                    onChange = onScrollSecondsChange,
                    onChangeFinished = onCommitStyle,
                )

                Text(
                    text = stringResource(R.string.player_panel_scroll_seconds_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Overlay.Hint,
                )

                LabeledSlider(
                    label = stringResource(R.string.danmaku_stroke_width_label),
                    valueText = if (prefs.strokeWidthDp <= 0f) {
                        stringResource(R.string.danmaku_stroke_solid)
                    } else {
                        stringResource(R.string.player_panel_stroke_width_value, prefs.strokeWidthDp)
                    },
                    value = prefs.strokeWidthDp,
                    range = DanmakuPreferenceCodec.MIN_STROKE_DP..
                        DanmakuPreferenceCodec.MAX_STROKE_DP,
                    onChange = onStrokeWidthChange,
                    onChangeFinished = onCommitStyle,
                )
                Text(
                    text = stringResource(R.string.player_panel_stroke_width_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Overlay.Hint,
                )

                SectionDivider()

                // ── 时轴偏移（按集保存）────────────────────────────────
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.player_panel_offset_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Overlay.Label,
                    )
                    Text(
                        text = formatOffset(offsetMs),
                        style = MaterialTheme.typography.labelLarge,
                        color = Overlay.Accent,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onNudgeOffset(-OFFSET_STEP_MS) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) { Text(stringResource(R.string.player_panel_offset_minus)) }
                    Button(
                        onClick = { onNudgeOffset(OFFSET_STEP_MS) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) { Text(stringResource(R.string.player_panel_offset_plus)) }
                    TextButton(
                        onClick = onResetOffset,
                        colors = ButtonDefaults.textButtonColors(contentColor = Overlay.Accent),
                    ) { Text(stringResource(R.string.player_panel_offset_reset)) }
                }
                Text(
                    text = stringResource(R.string.player_panel_offset_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Overlay.Hint,
                )

                SectionDivider()

                OutlinedTextField(
                    value = rulesDraft,
                    onValueChange = { rulesDraft = it },
                    label = { Text(stringResource(R.string.danmaku_block_rules_label)) },
                    placeholder = {
                        Text(stringResource(R.string.danmaku_block_rules_placeholder))
                    },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 88.dp),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onApplyBlockRules(rulesDraft) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.danmaku_block_rules_apply))
                    }
                    TextButton(
                        onClick = onReset,
                        colors = ButtonDefaults.textButtonColors(contentColor = Overlay.Accent),
                    ) { Text(stringResource(R.string.common_restore_defaults)) }
                }

                Text(
                    text = if (blockedCount > 0) {
                        stringResource(R.string.danmaku_block_rules_desc_blocked, blockedCount)
                    } else {
                        stringResource(R.string.danmaku_block_rules_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Overlay.Hint,
                )

                SectionDivider()

                // ── 字幕（走 PlayerView 内置的字幕层）──────────────────────
                // 与弹幕刻意用同一套滑杆 / 开关形态：都是「调一个显示参数」，长得一样才好上手。
                SectionTitle(stringResource(R.string.subtitle_title))

                LabeledSlider(
                    label = stringResource(R.string.common_text_size_label),
                    valueText = SubtitlePreferenceCodec.describeTextSize(subtitlePrefs.textSizeSp),
                    value = subtitlePrefs.textSizeSp.toFloat(),
                    range = SubtitlePreferenceCodec.MIN_TEXT_SIZE_SP.toFloat()..
                        SubtitlePreferenceCodec.MAX_TEXT_SIZE_SP.toFloat(),
                    onChange = { onSubtitleTextSizeChange(it.roundToInt()) },
                    onChangeFinished = onCommitSubtitleStyle,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.subtitle_outline_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Overlay.Label,
                        )
                        Text(
                            text = if (subtitlePrefs.outlineEnabled) {
                                stringResource(R.string.subtitle_outline_on)
                            } else {
                                stringResource(R.string.subtitle_outline_off)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Overlay.Hint,
                        )
                    }
                    Switch(
                        checked = subtitlePrefs.outlineEnabled,
                        onCheckedChange = {
                            onSubtitleOutlineChange(it)
                            onCommitSubtitleStyle()
                        },
                    )
                }
                Text(
                    text = stringResource(R.string.player_panel_subtitle_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Overlay.Hint,
                )
            }
        }
    }
}

/** 面板内的分组分隔线。 */
@Composable
private fun SectionDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .height(1.dp)
            .background(Overlay.Divider),
    )
}

/** 面板内的分组标题（「弹幕」/「字幕」）：M3 的分组标题样式 = titleSmall + 强调色。 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = Overlay.Accent,
        modifier = Modifier.padding(top = 2.dp, bottom = 2.dp),
    )
}

/**
 * 带标题与数值的滑杆（面板内专用）。
 *
 * [onChangeFinished] 挂在 `Slider` 的 `onValueChangeFinished` 上（松手时才回调），
 * 用来把「拖动中的每帧改动」和「落库」分开 —— 前者只改内存，后者一次写盘。
 */
@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = Overlay.Label)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = Overlay.Accent,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = range,
        )
    }
}

/**
 * 视频 + 弹幕叠加层。
 *
 * `PlayerView`（内部是 SurfaceView）与 [DanmakuView] 都放在同一个 FrameLayout 里。
 * 由于 SurfaceView 的内容默认位于宿主窗口**之下**，后添加的 DanmakuView 天然绘制在画面之上，
 * 不需要 `setZOrderMediaOverlay` 之类的技巧。
 *
 * 控制层则完全交给上层的 Compose 浮层：`PlayerView` 自带控件已关闭，
 * 它既不受 DanmakuView 遮挡，也不需要在两种坐标系之间做换算。
 *
 * **弹幕只画在视频画面之内**：弹幕层铺满整个容器，而画面是等比适应摆放的
 * （竖屏下一个 16:9 视频只占中间一条，上下都是黑边）。所以这里监听视频 Surface 的布局，
 * 把它的真实矩形同步给 [DanmakuView.setContentRect] —— 弹幕的显示范围、轨道数、
 * 字号全部按视频本身算，不会飘到黑边上。
 *
 * **字幕**由 `PlayerView` 内置的字幕层渲染（`PlayerView.subtitleView`），
 * 所以这里要把 PlayerView 也交出去 —— 只有拿到它才能改字幕字号与描边（见 [applySubtitleStyle]）。
 */
@Composable
private fun VideoSurface(
    player: ExoPlayer,
    onPlayerViewReady: (PlayerView) -> Unit,
    onDanmakuViewReady: (DanmakuView) -> Unit,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            FrameLayout(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                val playerView = PlayerView(ctx).apply {
                    useController = false          // 控制层由 Compose 浮层实现
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    this.player = player
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
                addView(playerView)
                val danmakuView = DanmakuView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
                addView(danmakuView)

                // 视频 Surface 的矩形一变（起播拿到宽高、旋屏、换集）就重新同步。
                // 容器自己也挂一个：旋屏时根布局先变，Surface 的位置可能后一步才更新，
                // 两个监听一起兜住「位置变了但尺寸没变」的情况。
                val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    syncDanmakuContentRect(playerView, danmakuView)
                }
                playerView.videoSurfaceView?.addOnLayoutChangeListener(layoutListener)
                addOnLayoutChangeListener(layoutListener)

                onPlayerViewReady(playerView)
                onDanmakuViewReady(danmakuView)
            }
        },
    )
}

/**
 * 把视频画面的真实矩形（换算到弹幕层坐标系）交给弹幕层。
 *
 * 用 `getLocationInWindow` 而不是直接读 `left/top`：视频 Surface 嵌在 `PlayerView`
 * 内部的 `AspectRatioFrameLayout` 里，直接读拿到的是相对那个父容器的坐标。
 *
 * 拿不到 Surface（尚未布局 / 宽高为 0）时什么都不做 —— 弹幕层保持「铺满容器」的旧行为，
 * 等下一次布局回调再纠正。
 */
private fun syncDanmakuContentRect(playerView: PlayerView, danmakuView: DanmakuView) {
    val surface = playerView.videoSurfaceView ?: return
    if (surface.width <= 0 || surface.height <= 0) return
    val surfacePos = IntArray(2)
    val danmakuPos = IntArray(2)
    surface.getLocationInWindow(surfacePos)
    danmakuView.getLocationInWindow(danmakuPos)
    val left = surfacePos[0] - danmakuPos[0]
    val top = surfacePos[1] - danmakuPos[1]
    danmakuView.setContentRect(left, top, left + surface.width, top + surface.height)
}

/**
 * 把字幕样式偏好套到 PlayerView 内置的字幕层上。
 *
 * ### 白字、无黑底
 * `PlayerView` 默认用 `CaptionStyleCompat.DEFAULT`，那是「白字 + **不透明黑底方块**」，
 * 而且 `SubtitleView.applyEmbeddedStyles` 默认是 true —— 字幕文件（ASS/SSA）自带的
 * 字体、字号、颜色乃至黑底会被照单全收。所以「黑底」有两个来源，必须一起关：
 *
 * | 来源 | 关掉的开关 |
 * |---|---|
 * | 字幕文件自带的边缘样式 | `setApplyEmbeddedStyles(false)` |
 * | 字幕文件自带的字号 | `setApplyEmbeddedFontSizes(false)` |
 * | 内置层默认的黑底 | `CaptionStyleCompat` 的背景色设为透明 |
 *
 * 关掉前两项之后，样式才完全由这里说了算；否则调字号滑杆会出现
 * 「有的字幕跟着变、有的不变」这种玄学现象。
 *
 * ### 字号用 sp 而不是「视口高度的百分比」
 * Media3 的 `setFractionalTextSize` 把字号定义成视口高度的一个比例，
 * 同一个数字在手机上是 21sp、在平板上就是 42sp。用户能感知的是「多大号的字」，
 * 所以这里用 `setFixedTextSize(SP, …)`（理由详见 `SubtitlePreferenceCodec`）。
 *
 * ### 描边
 * `CaptionStyleCompat` 只有「哪种边」和「边的颜色」，**没有线宽** ——
 * 内置字幕层的描边粗细是库写死的。所以面板上给它的是一个开关而不是滑杆：
 * 开 = `EDGE_TYPE_OUTLINE` + 黑边，关 = `EDGE_TYPE_NONE`（纯白字）。
 * 想要连续可调的描边，只能像弹幕那样自研渲染层。
 */
private fun PlayerView.applySubtitleStyle(prefs: SubtitlePreferences) {
    val captions = subtitleView ?: return
    captions.setApplyEmbeddedStyles(false)
    captions.setApplyEmbeddedFontSizes(false)
    captions.setStyle(
        // Media3 1.11 起 CaptionStyleCompat 是 6 参数。逐个写清楚，顺序容易记错：
        //   foreground / background / window / edgeType / edgeColor / typeface
        // 内置层默认的那块「黑底」是 **background = BLACK**（见 CaptionStyleCompat.DEFAULT），
        // 所以把 background 与 window 都给透明色，才是真的「白字无黑底」。
        CaptionStyleCompat(
            /* foregroundColor = */ android.graphics.Color.WHITE,
            /* backgroundColor = */ android.graphics.Color.TRANSPARENT,
            /* windowColor = */ android.graphics.Color.TRANSPARENT,
            /* edgeType = */ if (prefs.outlineEnabled) {
                CaptionStyleCompat.EDGE_TYPE_OUTLINE
            } else {
                CaptionStyleCompat.EDGE_TYPE_NONE
            },
            /* edgeColor = */ android.graphics.Color.BLACK,
            /* typeface = */ null,
        ),
    )
    captions.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, prefs.textSizeSp.toFloat())
}

/** 播放器时长：未就绪时 Media3 返回 `C.TIME_UNSET`（负数），统一归零。 */
private fun ExoPlayer.safeDuration(): Long = duration.takeIf { it > 0L } ?: 0L

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/** `mm:ss`，超过一小时才带上小时位。 */
private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun formatSpeed(speed: Float): String {
    val text = when {
        speed % 1f == 0f -> "%.1f"
        speed * 10f % 1f == 0f -> "%.1f"
        else -> "%.2f"
    }
    return String.format(Locale.US, text, speed) + "x"
}

private fun formatOffset(offsetMs: Long): String {
    val sign = if (offsetMs > 0) "+" else if (offsetMs < 0) "-" else ""
    val abs = kotlin.math.abs(offsetMs)
    return "$sign%.1fs".format(abs / 1000.0)
}

/**
 * 横滑浮层上的位移文案，如「+00:35」「-02:10」；位移为 0 时返回 null，
 * 由调用处换成资源里的「原位」（这个词是文案，不该留在格式化函数里）。
 */
private fun formatDelta(deltaMs: Long): String? = when {
    deltaMs == 0L -> null
    deltaMs > 0L -> "+${formatTime(deltaMs)}"
    else -> "-${formatTime(-deltaMs)}"
}
