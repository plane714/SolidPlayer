package com.solidplayer.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.filled.BrightnessMedium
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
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
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.PresentationState
import androidx.media3.ui.compose.state.rememberPresentationState
import com.solidplayer.R
import com.solidplayer.core.danmaku.DanmakuEngine
import com.solidplayer.core.danmaku.model.DanmakuTimeline
import com.solidplayer.core.danmaku.render.DanmakuView
import com.solidplayer.core.data.network.dto.MatchResultV2
import com.solidplayer.core.data.preference.DanmakuPreferenceCodec
import com.solidplayer.core.data.preference.DanmakuPreferences
import com.solidplayer.core.data.preference.PlaybackPreferences
import com.solidplayer.core.data.preference.SubtitleLanguage
import com.solidplayer.core.data.preference.SubtitlePreferenceCodec
import com.solidplayer.core.data.preference.SubtitlePreferences
import com.solidplayer.core.player.SolidPlayer
import com.solidplayer.core.player.SubtitleTrackOption
import com.solidplayer.core.player.VideoPlaybackStats
import com.solidplayer.ui.common.UiText
import com.solidplayer.ui.theme.ExpressiveTheme
import com.solidplayer.ui.theme.LocalOverlayColorScheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val OFFSET_STEP_MS = 500L

/** 长按画面时的临时倍速。 */
private const val LONG_PRESS_SPEED = 3f

/** 播放中控制层的自动隐藏延时。 */
private const val CONTROLS_AUTO_HIDE_MS = 3_500L

/**
 * 视频就绪后，加载遮挡层淡出的时长（ms）。
 *
 * 盖了这么久，突然撤掉会「啪」地亮起来；淡出让首帧平滑地透出来。
 * 200ms 足够看出是过渡、又不至于让用户多等一个明显的一拍。
 */
private const val SURFACE_REVEAL_FADE_MS = 200

/**
 * 视频加载遮罩（黑幕 + 转圈指示）的显示状态。
 *
 * 由 Media3 Compose 的 [PresentationState] 驱动，区分「正在等首帧」「纯音频」「出错」三种语义，
 * 避免纯音频或解码失败时一直显示转圈，也避免 `videoSizeDp` 尚未到位前提前揭开未缩放画面。
 */
internal data class VideoCoverState(
    val showCover: Boolean,
    val showLoadingSpinner: Boolean,
)

internal fun computeVideoCoverState(
    hasMediaUri: Boolean,
    coverSurface: Boolean,
    hasVideoSize: Boolean,
    audioOnly: Boolean,
    hasError: Boolean,
): VideoCoverState {
    if (hasError) {
        return VideoCoverState(showCover = true, showLoadingSpinner = false)
    }
    if (!hasMediaUri) {
        return VideoCoverState(showCover = true, showLoadingSpinner = true)
    }
    if (audioOnly) {
        // 纯音频没有视频帧可揭示：无字幕轨时 coverSurface 为 true（保持纯黑底且不转圈）；
        // 有字幕轨时 PresentationState 会把 coverSurface 置 false，顺势揭开以显示字幕。
        return VideoCoverState(showCover = coverSurface, showLoadingSpinner = false)
    }
    val waitingFirstFrame = coverSurface || !hasVideoSize
    return VideoCoverState(showCover = waitingFirstFrame, showLoadingSpinner = waitingFirstFrame)
}

private fun Tracks.hasVideoTrack(): Boolean = groups.any { it.type == C.TRACK_TYPE_VIDEO }

/**
 * 进度条位置轮询间隔。
 *
 * 200ms 是「肉眼看不出跳格」与「不白白唤醒主线程」之间的折中。
 * 仅在控制栏可见、设置面板未遮挡、正在播放且未在拖动时轮询（见 [shouldPollPlaybackProgress]）；
 * 控制栏隐藏或暂停期间零唤醒。
 */
private const val POSITION_POLL_MS = 200L

/** 是否允许启动 200ms 周期性进度轮询（纯函数，可直接 JVM 单测）。 */
internal fun shouldPollPlaybackProgress(
    controlsVisible: Boolean,
    showSettings: Boolean,
    playing: Boolean,
    scrubbing: Boolean,
): Boolean = controlsVisible && !showSettings && playing && !scrubbing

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
@OptIn(UnstableApi::class)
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
    // Media3 官方 Compose 呈现状态：统一跟踪视频真实显示尺寸（含 SAR / 旋转）与首帧遮罩时机，
    // 切集重置轨道时自动重新拉上遮罩（keepContentOnReset = false）。
    val presentationState = rememberPresentationState(
        player = solidPlayer.player,
        keepContentOnReset = false,
    )
    var engine by remember { mutableStateOf<DanmakuEngine?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }

    /**
     * 当前视频的字幕轨道列表（容器内嵌 + 同目录外挂）+ 字幕轨道菜单展开状态。
     *
     * 列表随 `onTracksChanged` 刷新 —— 换集（原地换源）后轨道会整体换掉，必须重新读一遍。
     */
    var subtitleTracks by remember { mutableStateOf<List<SubtitleTrackOption>>(emptyList()) }
    var assOverlayActive by remember { mutableStateOf(false) }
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
    /** 左侧竖滑调亮度的临时浮层（0.01..1.0）；null 表示当前未在调节 */
    var brightnessPreview by remember { mutableStateOf<Float?>(null) }
    /** 当前视频轨解码与信号统计（硬解/软解、帧率、HDR）。 */
    var videoStats by remember { mutableStateOf(solidPlayer.currentVideoStats) }
    /** 当前生效的无感刷新率（Hz，0f 表示跟随系统）。 */
    var activeRefreshRateHz by remember { mutableFloatStateOf(0f) }
    /** 方向策略；默认跟随系统（尊重系统方向锁定），不强制旋转 */
    var orientationMode by remember { mutableStateOf(OrientationMode.FOLLOW) }

    /** 当前源是否为纯音频（无视频轨）：避免一直显示视频加载转圈。 */
    var audioOnly by remember { mutableStateOf(false) }
    /** 播放/解码失败时的可读错误；非 null 时保持黑色画面并显示提示。 */
    var playbackError by remember { mutableStateOf<String?>(null) }

    val coroutineScope = rememberCoroutineScope()
    val frameCaptureHost = remember { VideoFrameCaptureHost() }
    var latestScreenshot by remember { mutableStateOf<PlayerScreenshotRecord?>(null) }
    var previewScreenshot by remember { mutableStateOf<PlayerScreenshotRecord?>(null) }
    var capturingScreenshot by remember { mutableStateOf(false) }
    var deletingScreenshot by remember { mutableStateOf(false) }
    var pausedForScreenshotPreview by remember { mutableStateOf(false) }
    var controlsInteractionNonce by remember { mutableIntStateOf(0) }

    /**
     * 窄屏走紧凑控件（见 [COMPACT_WIDTH_DP]）。
     *
     * 用 `LocalConfiguration` 而不是 `BoxWithConstraints`：屏宽本来就是 Configuration 的一部分，
     * 旋转时它自己会变、Compose 也会跟着重组，不需要再引一层 subcomposition 去量。
     */
    val configuration = LocalConfiguration.current
    val compact = configuration.screenWidthDp < COMPACT_WIDTH_DP
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    // ── 沉浸式：隐藏系统栏（方向交给用户/传感器）──────────────────
    // 这套逻辑挂在本 Composable 上而不是导航路由上，且不随「下一集」重跑，
    // 因此切集时不会出现方向翻转与系统栏闪现。
    val initialColorMode = remember(activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity?.window?.colorMode
        } else {
            null
        }
    }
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
            if (window != null) {
                val attrs = window.attributes
                var attrsChanged = false
                if (attrs.preferredRefreshRate != 0f) {
                    attrs.preferredRefreshRate = 0f
                    attrsChanged = true
                }
                if (attrs.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                    attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    attrsChanged = true
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
                    attrs.desiredHdrHeadroom != 0f
                ) {
                    attrs.desiredHdrHeadroom = 0f
                    attrsChanged = true
                }
                if (attrsChanged) {
                    window.attributes = attrs
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && initialColorMode != null) {
                    window.colorMode = initialColorMode
                }
            }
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

    // 播放中不让屏幕熄灭；暂停/后台交给系统正常休眠，同时让后台批量识别暂避播放高峰
    DisposableEffect(playing) {
        val window = activity?.window
        if (playing) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        viewModel.setPlaybackActive(playing)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            viewModel.setPlaybackActive(false)
        }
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
            if (event != Lifecycle.Event.ON_STOP) return@LifecycleEventObserver
            // 退到后台或离开页面（含跳往系统分享页）后不再由截图预览恢复播放，尊重「回前台不自动出声」。
            pausedForScreenshotPreview = false
            val player = solidPlayer.player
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
    val scrubbingRef = rememberUpdatedState(scrubbing)
    val durationRef = rememberUpdatedState(durationMs)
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
                        val d = player.safeDuration()
                        durationMs = d
                        if (d > 0L) viewModel.reportPlaybackDuration(d)
                    }

                    Player.STATE_ENDED -> {
                        ended = true
                        controlsVisible = true
                    }
                }
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                player.safeDuration().takeIf { it > 0L }?.let { d ->
                    durationMs = d
                    viewModel.reportPlaybackDuration(d)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (scrubbingRef.value == null) {
                    positionMs = player.currentPosition
                    bufferedMs = player.bufferedPosition
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                // 每次轨道可用性变化（起播 / 换集 / 手动切轨）都重读一遍字幕轨列表与 ASS 叠层状态。
                subtitleTracks = solidPlayer.subtitleTracks()
                assOverlayActive = solidPlayer.isAssOverlayActive()
                audioOnly = tracks.groups.isNotEmpty() && !tracks.hasVideoTrack()
            }

            override fun onPlayerError(error: PlaybackException) {
                playbackError = context.getString(R.string.player_error_video_unavailable)
            }
        }
        player.addListener(listener)
        solidPlayer.setOnVideoStatsChangedListener { videoStats = it }
        player.safeDuration().takeIf { it > 0L }?.let { d ->
            durationMs = d
            viewModel.reportPlaybackDuration(d)
        }
        onDispose {
            solidPlayer.setOnVideoStatsChangedListener(null)
            player.removeListener(listener)
        }
    }

    // ── 无缝刷新率匹配 & HDR 峰值增亮抑制 ──────────────────────
    val danmakuActive = state.danmakuEnabled && state.timeline != null && !state.timeline!!.isEmpty
    val controlsInteractive = controlsVisible || showSettings || seekPreview != null ||
        brightnessPreview != null || accelerating || previewScreenshot != null
    LaunchedEffect(
        activity,
        videoStats.frameRate,
        playing,
        controlsInteractive,
        danmakuActive,
    ) {
        val act = activity ?: return@LaunchedEffect
        val window = act.window ?: return@LaunchedEffect
        val targetRate = DisplayRefreshRatePolicy.selectPreferredRefreshRate(
            videoFps = videoStats.frameRate,
            playing = playing,
            controlsInteractive = controlsInteractive,
            danmakuActive = danmakuActive,
            candidateRates = act.seamlessRefreshRates(),
        )
        activeRefreshRateHz = targetRate
        val attrs = window.attributes
        if (attrs.preferredRefreshRate != targetRate) {
            attrs.preferredRefreshRate = targetRate
            window.attributes = attrs
        }
    }

    LaunchedEffect(activity, state.playbackPrefs.hdrBoostDisabled) {
        val window = activity?.window ?: return@LaunchedEffect
        val disabled = state.playbackPrefs.hdrBoostDisabled
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.colorMode = if (disabled) {
                ActivityInfo.COLOR_MODE_DEFAULT
            } else {
                initialColorMode ?: ActivityInfo.COLOR_MODE_DEFAULT
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val desiredHeadroom = if (disabled) 1.0f else 0f
            val attrs = window.attributes
            if (attrs.desiredHdrHeadroom != desiredHeadroom) {
                attrs.desiredHdrHeadroom = desiredHeadroom
                window.attributes = attrs
            }
        }
    }

    // ── 起播：交给 PlayerSurface 与 PresentationState 同步首帧与比例 ──
    //
    // 标题 / 副标题一并塞进 MediaItem 的元数据：系统媒体控件上显示的就是它们
    // （见 PlaybackMediaSession）。若加载触发时页面已退到后台，不自动起播。
    LaunchedEffect(state.uri, state.startPositionMs) {
        val uri = state.uri ?: return@LaunchedEffect
        playbackError = null
        audioOnly = false
        durationMs = 0L
        bufferedMs = 0L
        positionMs = state.startPositionMs
        val shouldAutoPlay = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        solidPlayer.setMedia(
            uri = Uri.parse(uri),
            startPositionMs = state.startPositionMs,
            autoPlay = shouldAutoPlay,
            title = state.fileName,
            subtitle = episodeLabelText,
            externalSubtitles = state.externalSubtitles,
            externalFonts = state.externalFonts,
            assNativeStyleEnabled = state.subtitlePrefs.assNativeStyleEnabled,
        )
        assOverlayActive = false
    }

    // 播放中途切换「ASS 特效原样渲染」开关时原地重载，保持当前进度即时生效。
    LaunchedEffect(state.subtitlePrefs.assNativeStyleEnabled, state.uri) {
        if (state.uri == null) return@LaunchedEffect
        val desired = state.subtitlePrefs.assNativeStyleEnabled
        if (solidPlayer.assNativeStyleEnabled != desired) {
            solidPlayer.setAssNativeStyleEnabled(
                enabled = desired,
                externalFonts = if (desired) state.externalFonts else null,
            )
            assOverlayActive = solidPlayer.isAssOverlayActive()
        }
    }

    // 通知上的两行文字跟着当前文件与集数走（「下一集」原地换源后要跟着换）
    LaunchedEffect(state.fileName, episodeLabelText) {
        mediaSession.updateMetadata(state.fileName, episodeLabelText.orEmpty())
    }

    // 进度与缓冲位置按需轮询：仅控制栏可见且正在播放时运行；隐藏/暂停期间零唤醒
    val controlsShown = controlsVisible && !showSettings && previewScreenshot == null
    val isScrubbing = scrubbing != null
    LaunchedEffect(solidPlayer, controlsShown, playing, isScrubbing) {
        if (!controlsShown || isScrubbing) return@LaunchedEffect
        val player = solidPlayer.player
        positionMs = player.currentPosition
        bufferedMs = player.bufferedPosition
        if (durationMs <= 0L) durationMs = player.safeDuration()
        if (!shouldPollPlaybackProgress(controlsVisible, showSettings || previewScreenshot != null, playing, isScrubbing)) {
            return@LaunchedEffect
        }
        while (true) {
            delay(POSITION_POLL_MS)
            positionMs = player.currentPosition
            bufferedMs = player.bufferedPosition
            if (durationMs <= 0L) durationMs = player.safeDuration()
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
        val match = subtitleTracks.firstOrNull {
            language.matches(it.language) || language.matches(it.label)
        }
        if (match != null && !match.selected) {
            solidPlayer.selectSubtitleTrack(match)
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

    val showPlayerSnackbar: suspend (String) -> Unit = { msg ->
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(msg)
    }

    val screenshotSavedMessage = stringResource(R.string.player_screenshot_saved)
    val screenshotNotReadyMessage = stringResource(R.string.player_screenshot_not_ready)
    val screenshotFailedMessage = stringResource(R.string.player_screenshot_failed)
    val screenshotShareFailedMessage = stringResource(R.string.player_screenshot_share_failed)
    val screenshotDeletedMessage = stringResource(R.string.player_screenshot_deleted)
    val screenshotDeleteFailedMessage = stringResource(R.string.player_screenshot_delete_failed)
    val screenshotLoadFailedMessage = stringResource(R.string.player_screenshot_load_failed)

    val closeScreenshotPreview = {
        val dismissed = previewScreenshot
        previewScreenshot = null
        deletingScreenshot = false
        controlsInteractionNonce++
        if (shouldClearScreenshotThumbnailOnPreviewDismiss(latestScreenshot?.contentUri, dismissed?.contentUri)) {
            latestScreenshot = null
        }
        if (pausedForScreenshotPreview) {
            pausedForScreenshotPreview = false
            solidPlayer.play()
        }
    }

    val deleteIntentSenderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val target = previewScreenshot
        deletingScreenshot = false
        if (result.resultCode == Activity.RESULT_OK && target != null) {
            if (latestScreenshot?.contentUri == target.contentUri) {
                latestScreenshot = null
            }
            closeScreenshotPreview()
            coroutineScope.launch {
                showPlayerSnackbar(screenshotDeletedMessage)
            }
        } else if (result.resultCode != Activity.RESULT_CANCELED) {
            coroutineScope.launch {
                showPlayerSnackbar(screenshotDeleteFailedMessage)
            }
        }
    }

    val coverState = computeVideoCoverState(
        hasMediaUri = state.uri != null,
        coverSurface = presentationState.coverSurface,
        hasVideoSize = presentationState.videoSizeDp != null,
        audioOnly = audioOnly,
        hasError = playbackError != null,
    )

    val canCaptureScreenshot = isLandscape &&
        !coverState.showCover &&
        !audioOnly &&
        playbackError == null &&
        state.uri != null &&
        presentationState.videoSizeDp != null

    val captureScreenshot = {
        if (!capturingScreenshot) {
            if (!canCaptureScreenshot) {
                coroutineScope.launch {
                    showPlayerSnackbar(screenshotNotReadyMessage)
                }
            } else {
                capturingScreenshot = true
                controlsInteractionNonce++
                coroutineScope.launch {
                    val result = try {
                        captureAndSavePlayerScreenshot(
                            context = context,
                            host = frameCaptureHost,
                            videoTitle = state.fileName,
                        )
                    } finally {
                        capturingScreenshot = false
                    }
                    when (result) {
                        is ScreenshotCaptureResult.Saved -> {
                            latestScreenshot = result.record
                            controlsInteractionNonce++
                            showPlayerSnackbar(screenshotSavedMessage)
                        }
                        ScreenshotCaptureResult.NotReady -> {
                            showPlayerSnackbar(screenshotNotReadyMessage)
                        }
                        ScreenshotCaptureResult.Failed -> {
                            showPlayerSnackbar(screenshotFailedMessage)
                        }
                    }
                }
            }
        }
    }

    val openScreenshotPreview = {
        latestScreenshot?.let { shot ->
            if (solidPlayer.player.isPlaying) {
                solidPlayer.pause()
                viewModel.savePosition(
                    solidPlayer.player.currentPosition,
                    solidPlayer.player.safeDuration(),
                )
                pausedForScreenshotPreview = true
            } else {
                pausedForScreenshotPreview = false
            }
            previewScreenshot = shot
        }
        Unit
    }

    val shareCurrentScreenshot = {
        previewScreenshot?.let { shot ->
            if (!shareScreenshot(context, shot)) {
                coroutineScope.launch {
                    showPlayerSnackbar(screenshotShareFailedMessage)
                }
            }
        }
        Unit
    }

    val deleteCurrentScreenshot = {
        val target = previewScreenshot
        if (target != null && !deletingScreenshot) {
            deletingScreenshot = true
            coroutineScope.launch {
                when (val result = deleteScreenshot(context, target)) {
                    ScreenshotDeleteResult.Deleted -> {
                        if (latestScreenshot?.contentUri == target.contentUri) {
                            latestScreenshot = null
                        }
                        closeScreenshotPreview()
                        showPlayerSnackbar(screenshotDeletedMessage)
                    }
                    is ScreenshotDeleteResult.RequiresConfirmation -> {
                        deleteIntentSenderLauncher.launch(
                            IntentSenderRequest.Builder(result.intentSender).build(),
                        )
                    }
                    ScreenshotDeleteResult.Failed -> {
                        deletingScreenshot = false
                        showPlayerSnackbar(screenshotDeleteFailedMessage)
                    }
                }
            }
        }
    }

    val onPreviewLoadFailed = {
        val target = previewScreenshot
        if (target != null && latestScreenshot?.contentUri == target.contentUri) {
            latestScreenshot = null
        }
        closeScreenshotPreview()
        coroutineScope.launch {
            showPlayerSnackbar(screenshotLoadFailedMessage)
        }
        Unit
    }

    // ── 返回的优先级链：截图预览 > 设置面板 > 横屏全屏 > 交给导航栈 ──────────
    //
    // 两个 BackHandler 只是「声明各自启用时返回该做什么」；按键与边缘手势的分发
    // 全部由系统的 OnBackPressedDispatcher 完成（Android 13+ 预测性返回下，被启用的
    // 回调在手势期间收到 onBackStarted/Progressed，系统播放默认的返回指示动画，
    // 松手提交才执行 —— 不需要、也不应该自己去监听边缘滑动）。
    //
    // 组合顺序决定优先级：**后组合的 BackHandler 先收到返回**。所以把「全屏」放在
    // 「设置面板」之前组合：
    // 1. 弹幕设置面板开着 → 返回先收面板（原来用 ModalBottomSheet 时它自带这个
    //    行为，换成自绘浮层后必须自己补上）；
    // 2. 面板关着且处于横屏全屏 → 返回先退回「跟随系统」（与 bilibili / YouTube 的
    //    全屏返回一致），再按一次才离开播放页。这也避免了「pop 之后 onDispose 才
    //    恢复方向」造成的「先横屏看一眼列表、再转回竖屏」的二次旋转；
    // 3. 两者都不成立 → 不拦截，交给 NavHost 的预测性返回：侧滑时文件夹页跟手
    //    滑入（见 AppNav），返回键则走 popExitTransition 滑出。
    //
    // 控制栏的显隐**刻意不参与**这条链：它是瞬态浮层（点画面即切），若返回先唤出
    // 控制栏，离开播放页就要按两次。底栏的倍速 / 字幕菜单也不用管 —— Compose 的
    // Popup 在 Android 13+ 会自己注册 OnBackInvokedCallback、旧版本走按键事件，
    // 菜单开着时返回先收菜单。
    //
    // 与边缘手势的相处方式：画面上的横滑调进度**不抢占**系统保留的边缘区
    // （没有用 systemGestureExclusion 之类去偷返回手势）；从边缘起手的滑动被系统
    // 认领时，指针流会被取消，下面的手势层在取消路径里只做清理、不落 seek。
    BackHandler(enabled = orientationMode.isFullscreen) {
        orientationMode = OrientationMode.FOLLOW
    }
    BackHandler(enabled = showSettings) { dismissSettings() }
    BackHandler(enabled = previewScreenshot != null) { closeScreenshotPreview() }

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
        capturingScreenshot,
        previewScreenshot != null,
        controlsInteractionNonce,
    ) {
        val keepVisible = !controlsVisible || !playing || scrubbing != null ||
            accelerating || speedMenuOpen || showSettings ||
            capturingScreenshot || previewScreenshot != null
        if (keepVisible) return@LaunchedEffect
        delay(CONTROLS_AUTO_HIDE_MS)
        controlsVisible = false
    }

    // 截图缩略图自动隐藏：未点击进入大图预览且保持 3 秒未替换时自动收起。
    LaunchedEffect(
        latestScreenshot?.contentUri,
        latestScreenshot?.createdAtMs,
        previewScreenshot != null,
    ) {
        val current = latestScreenshot
        if (!shouldAutoHideScreenshotThumbnail(
                hasThumbnail = current != null,
                previewOpen = previewScreenshot != null,
            )
        ) {
            return@LaunchedEffect
        }
        delay(SCREENSHOT_THUMBNAIL_AUTO_HIDE_MS)
        if (latestScreenshot?.contentUri == current?.contentUri &&
            latestScreenshot?.createdAtMs == current?.createdAtMs &&
            previewScreenshot == null
        ) {
            latestScreenshot = null
        }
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
                solidPlayer = solidPlayer,
                presentationState = presentationState,
                subtitlePrefs = state.subtitlePrefs,
                showAssOverlay = assOverlayActive && !coverState.showCover,
                captureHost = frameCaptureHost,
                onDanmakuViewReady = { danmakuView ->
                    if (engine == null) engine = DanmakuEngine(danmakuView)
                },
                modifier = Modifier.fillMaxSize(),
            )

            // 首帧与比例就绪前的遮挡层：由 Media3 Compose 的 PresentationState 驱动，
            // 在首帧渲染完成且视频显示尺寸就位前保持纯黑 + 转圈，避免 SurfaceView 重排期的闪烁；
            // 就绪后平滑淡出（200ms），淡出期间不拦截任何手势。
            // 纯音频与解码出错时收起转圈（出错时在上方展示可读错误文案）。
            AnimatedVisibility(
                visible = coverState.showCover,
                enter = EnterTransition.None,
                exit = fadeOut(tween(SURFACE_REVEAL_FADE_MS)),
            ) {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                    if (coverState.showLoadingSpinner) {
                        // semantics 的 lambda 不是 @Composable，描述文字要先在 Composable 体里取好
                        val loadingDescription = stringResource(R.string.player_cd_loading)
                        CircularProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(48.dp)
                                .semantics { contentDescription = loadingDescription },
                            color = Color.White,
                            trackColor = Color.Transparent,
                        )
                    }
                }
            }

            // 解码/播放失败时保持黑色底并展示可读错误文案。
            playbackError?.let { message ->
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
            val verticalEdgeMarginPx = with(LocalDensity.current) { 48.dp.toPx() }
            val gesturesDisabled = showSettings || previewScreenshot != null
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(solidPlayer, gesturesDisabled, activity) {
                        if (gesturesDisabled) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()

                            // ── 判定期：在「长按阈值」之内先看手指往哪走 ──────────
                            // 去向：抬手（单击 / 双击候选）、横向滑动（调进度）、
                            // 左侧竖滑（调亮度）、超时未动（长按 3 倍速）。
                            var dx = 0f
                            var dy = 0f
                            var dragMode = PlayerGestureMath.DragGestureMode.NONE
                            val width = size.width.toFloat().coerceAtLeast(1f)
                            val height = size.height.toFloat().coerceAtLeast(1f)
                            val timedOut = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                    if (change == null || !change.pressed) break
                                    dx = change.position.x - down.position.x
                                    dy = change.position.y - down.position.y
                                    val classified = PlayerGestureMath.classifyDragGesture(
                                        dx = dx,
                                        dy = dy,
                                        touchSlop = viewConfiguration.touchSlop,
                                        downX = down.position.x,
                                        downY = down.position.y,
                                        width = width,
                                        height = height,
                                        verticalEdgeMarginPx = verticalEdgeMarginPx,
                                    )
                                    if (classified != PlayerGestureMath.DragGestureMode.NONE) {
                                        dragMode = classified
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

                                dragMode == PlayerGestureMath.DragGestureMode.HORIZONTAL_SEEK -> {
                                    // 拖动中只更新浮层与进度条，**松手才 seek** ——
                                    // 每拖一像素就 seek 一次会让播放器反复重建缓冲区，表现为卡顿
                                    // （与手绘进度条同一条约定）。
                                    val duration = durationRef.value
                                    val startPosition = solidPlayer.player.currentPosition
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

                                dragMode == PlayerGestureMath.DragGestureMode.LEFT_BRIGHTNESS -> {
                                    val window = activity?.window
                                    val startBrightness = if (window != null) {
                                        val current = window.attributes.screenBrightness
                                        if (current >= 0f) {
                                            current.coerceIn(
                                                PlayerGestureMath.MIN_BRIGHTNESS,
                                                PlayerGestureMath.MAX_BRIGHTNESS,
                                            )
                                        } else {
                                            readSystemBrightnessFraction(context)
                                        }
                                    } else {
                                        0.5f
                                    }
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed) break
                                            change.consume()
                                            dy = change.position.y - down.position.y
                                            val next = PlayerGestureMath.computeAdjustedBrightness(
                                                startBrightness = startBrightness,
                                                deltaY = dy,
                                                containerHeightPx = height,
                                            )
                                            brightnessPreview = next
                                            if (window != null) {
                                                val attrs = window.attributes
                                                if (attrs.screenBrightness != next) {
                                                    attrs.screenBrightness = next
                                                    window.attributes = attrs
                                                }
                                            }
                                        }
                                    } finally {
                                        brightnessPreview = null
                                    }
                                }

                                dragMode == PlayerGestureMath.DragGestureMode.IGNORED_VERTICAL -> {
                                    waitForUpOrCancellation()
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
            val motion = ExpressiveTheme.motion
            val showControlsOverlay = controlsVisible && !showSettings && previewScreenshot == null
            AnimatedVisibility(
                visible = showControlsOverlay,
                enter = fadeIn(animationSpec = motion.defaultEffectsSpec()),
                exit = fadeOut(animationSpec = motion.defaultEffectsSpec()),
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
                visible = showControlsOverlay,
                enter = fadeIn(animationSpec = motion.defaultEffectsSpec()),
                exit = fadeOut(animationSpec = motion.defaultEffectsSpec()),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                PlayerBottomBar(
                    positionMsProvider = { positionMs },
                    durationMs = durationMs,
                    bufferedMsProvider = { bufferedMs },
                    scrubbingFractionProvider = { scrubbing },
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
                    onSubtitleTrackSelected = { track ->
                        solidPlayer.selectSubtitleTrack(track)
                        assOverlayActive = solidPlayer.assNativeStyleEnabled && track.isAss
                        // 手动选择后不再接受自动套用，尊重用户的显式表达
                        subtitleAutoApplied = true
                    },
                    onSubtitleOff = {
                        solidPlayer.disableSubtitles()
                        assOverlayActive = false
                        subtitleAutoApplied = true
                    },
                    onNextEpisode = goToNextEpisode,
                    onSpeedMenuOpenChange = { speedMenuOpen = it },
                    onSpeedSelected = viewModel::setSpeed,
                    isFullscreen = orientationMode.isFullscreen,
                    onToggleFullscreen = { orientationMode = orientationMode.toggle() },
                )
            }

            // 右侧截图按钮 + 缩略图：仅在横屏播放时随控制层显隐。
            AnimatedVisibility(
                visible = shouldShowScreenshotControl(
                    isLandscape = isLandscape,
                    controlsVisible = controlsVisible,
                    showSettings = showSettings,
                    previewOpen = previewScreenshot != null,
                ),
                enter = fadeIn(animationSpec = motion.defaultEffectsSpec()),
                exit = fadeOut(animationSpec = motion.defaultEffectsSpec()),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(end = 16.dp),
            ) {
                PlayerScreenshotControl(
                    latestScreenshot = latestScreenshot,
                    canCapture = canCaptureScreenshot,
                    capturing = capturingScreenshot,
                    onCapture = captureScreenshot,
                    onOpenPreview = openScreenshotPreview,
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

            brightnessPreview?.let { brightness ->
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(color = Color(0xCC000000), shape = MaterialTheme.shapes.small)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BrightnessMedium,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(
                                R.string.player_overlay_brightness,
                                PlayerGestureMath.brightnessPercent(brightness),
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                        )
                    }
                }
            }

            // 播放设置面板放在所有常驻控制层之上：
            // 它要盖住画面、盖住控制栏，并且面板外侧的点击层要能挡住下层所有手势
            PlaySettingsPanel(
                visible = showSettings,
                episodeId = state.episodeId,
                matchedAnimeTitle = state.matchedAnimeTitle,
                matchedEpisodeTitle = state.matchedEpisodeTitle,
                danmakuStatusText = danmakuStatusText,
                identifying = state.identifying,
                cachedCandidates = state.cachedCandidates,
                prefs = state.danmakuPrefs,
                subtitlePrefs = state.subtitlePrefs,
                playbackPrefs = state.playbackPrefs,
                videoStats = videoStats,
                activeRefreshRateHz = activeRefreshRateHz,
                assOverlayActive = assOverlayActive,
                blockedCount = state.blockedCount,
                offsetMs = state.offsetMs,
                onRetryIdentify = viewModel::manualRetryIdentify,
                onReloadDanmaku = viewModel::reloadDanmaku,
                onSelectCandidate = viewModel::selectCachedCandidate,
                onAlphaChange = viewModel::setAlphaPercent,
                onTextScaleChange = viewModel::setTextScalePercent,
                onScrollSecondsChange = viewModel::setScrollSeconds,
                onStrokeWidthChange = viewModel::setStrokeWidthDp,
                onDisplayAreaChange = viewModel::setDisplayAreaPercent,
                onSubtitleAssNativeStyleChange = viewModel::setSubtitleAssNativeStyleEnabled,
                onSubtitleTextSizeChange = viewModel::setSubtitleTextSizeSp,
                onSubtitleOutlineChange = viewModel::setSubtitleOutlineEnabled,
                onHdrBoostDisabledChange = viewModel::setHdrBoostDisabled,
                // 滑杆松手 / 开关切换 / 面板关闭时落库。拖动过程中只改内存，见 PlayerViewModel 里的说明。
                onCommitStyle = viewModel::persistDanmakuStyle,
                onCommitSubtitleStyle = viewModel::persistSubtitleStyle,
                onApplyBlockRules = viewModel::applyBlockRules,
                onNudgeOffset = viewModel::nudgeOffset,
                onResetOffset = viewModel::resetOffset,
                onReset = viewModel::resetStyles,
                onDismiss = dismissSettings,
            )

            AnimatedVisibility(
                visible = previewScreenshot != null,
                enter = fadeIn(animationSpec = motion.defaultEffectsSpec()),
                exit = fadeOut(animationSpec = motion.defaultEffectsSpec()),
            ) {
                previewScreenshot?.let { shot ->
                    ScreenshotPreviewOverlay(
                        record = shot,
                        deleting = deletingScreenshot,
                        onDismiss = closeScreenshotPreview,
                        onShare = shareCurrentScreenshot,
                        onConfirmDelete = deleteCurrentScreenshot,
                        onLoadFailed = onPreviewLoadFailed,
                    )
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 104.dp),
            )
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
    positionMsProvider: () -> Long,
    durationMs: Long,
    bufferedMsProvider: () -> Long,
    scrubbingFractionProvider: () -> Float?,
    playing: Boolean,
    compact: Boolean,
    danmakuEnabled: Boolean,
    episodeLabel: UiText?,
    speed: Float,
    speedMenuOpen: Boolean,
    subtitleTracks: List<SubtitleTrackOption>,
    subtitleMenuOpen: Boolean,
    hasNext: Boolean,
    nextEpisodeTitle: String?,
    onScrub: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit,
    onTogglePlay: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onOpenSettings: () -> Unit,
    onSubtitleMenuOpenChange: (Boolean) -> Unit,
    onSubtitleTrackSelected: (SubtitleTrackOption) -> Unit,
    onSubtitleOff: () -> Unit,
    onNextEpisode: () -> Unit,
    onSpeedMenuOpenChange: (Boolean) -> Unit,
    onSpeedSelected: (Float) -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
) {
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
        PlayerTimeRow(
            durationMs = durationMs,
            episodeLabelText = episodeLabelText,
            positionMsProvider = positionMsProvider,
            scrubbingFractionProvider = scrubbingFractionProvider,
        )

        PlayerProgressBar(
            durationMs = durationMs,
            positionMsProvider = positionMsProvider,
            bufferedMsProvider = bufferedMsProvider,
            scrubbingFractionProvider = scrubbingFractionProvider,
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
 * 隔离时间文案重组作用域：仅在「整秒」变化时才重组一次 Text，
 * 避免 200ms 轮询顺带触发整个 [PlayerBottomBar] 按钮行重组。
 */
@Composable
private fun PlayerTimeRow(
    durationMs: Long,
    episodeLabelText: String,
    positionMsProvider: () -> Long,
    scrubbingFractionProvider: () -> Float?,
) {
    val shownSeconds by remember(durationMs, positionMsProvider, scrubbingFractionProvider) {
        derivedStateOf {
            val ms = scrubbingFractionProvider()?.let { (durationMs * it).toLong() }
                ?: positionMsProvider()
            (ms / 1000L).coerceAtLeast(0L)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatTime(shownSeconds * 1000L),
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
}

/**
 * 可拖动的进度条。
 *
 * 用 `Canvas` 手绘而不是 Material3 的 `Slider`：后者的轨道/滑块尺寸与内边距是为**表单**设计的，
 * 放进播放器要么过粗、要么靠 `Modifier.scale` 硬缩（连带把触摸区也缩掉）。
 *
 * 在 `Canvas` 绘制阶段读取 [positionMsProvider] / [bufferedMsProvider] / [scrubbingFractionProvider]，
 * 做到进度条推进零重组。
 *
 * 触摸区高度 28dp，视觉轨道 3dp —— 手指按得准，画面看着细。
 */
@Composable
private fun PlayerProgressBar(
    durationMs: Long,
    positionMsProvider: () -> Long,
    bufferedMsProvider: () -> Long,
    scrubbingFractionProvider: () -> Float?,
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
        val shownPositionMs = scrubbingFractionProvider()?.let { (durationMs * it).toLong() }
            ?: positionMsProvider()
        val playedFraction = if (durationMs > 0L) {
            (shownPositionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        } else {
            0f
        }
        val bufferedFraction = if (durationMs > 0L) {
            (bufferedMsProvider().toFloat() / durationMs).coerceIn(0f, 1f)
        } else {
            0f
        }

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
            size = segment(bufferedFraction),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = accent,
            topLeft = Offset(left, centerY - barHeight / 2f),
            size = segment(playedFraction),
            cornerRadius = corner,
        )
        if (radius > 0f) {
            drawCircle(
                color = accent,
                radius = radius,
                center = Offset(left + barWidth * playedFraction, centerY),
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
    tracks: List<SubtitleTrackOption>,
    expanded: Boolean,
    compact: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onTrackSelected: (SubtitleTrackOption) -> Unit,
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
                            onTrackSelected(track)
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
    episodeId: Long?,
    matchedAnimeTitle: String?,
    matchedEpisodeTitle: String?,
    danmakuStatusText: String,
    identifying: Boolean,
    cachedCandidates: List<MatchResultV2>,
    prefs: DanmakuPreferences,
    subtitlePrefs: SubtitlePreferences,
    playbackPrefs: PlaybackPreferences,
    videoStats: VideoPlaybackStats,
    activeRefreshRateHz: Float,
    assOverlayActive: Boolean,
    blockedCount: Int,
    offsetMs: Long,
    onRetryIdentify: () -> Unit,
    onReloadDanmaku: () -> Unit,
    onSelectCandidate: (MatchResultV2) -> Unit,
    onAlphaChange: (Int) -> Unit,
    onTextScaleChange: (Int) -> Unit,
    onScrollSecondsChange: (Float) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onDisplayAreaChange: (Int) -> Unit,
    onSubtitleAssNativeStyleChange: (Boolean) -> Unit,
    onSubtitleTextSizeChange: (Int) -> Unit,
    onSubtitleOutlineChange: (Boolean) -> Unit,
    onHdrBoostDisabledChange: (Boolean) -> Unit,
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
    val motion = ExpressiveTheme.motion

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // 横屏给固定宽度（约占 1/3 屏宽），竖屏按比例 —— 竖屏手机上固定 320dp 会占满整块屏幕
        val panelWidth = if (maxWidth > 600.dp) 320.dp else maxWidth * 0.86f

        // 面板外侧的点击层：点一下就收起。未展开时整块不参与测量，也不会挡住下层手势
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = motion.defaultEffectsSpec()),
            exit = fadeOut(animationSpec = motion.defaultEffectsSpec()),
        ) {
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
            enter = slideInHorizontally(
                animationSpec = motion.defaultSpatialSpec(),
                initialOffsetX = { it },
            ),
            exit = slideOutHorizontally(
                animationSpec = motion.defaultSpatialSpec(),
                targetOffsetX = { it },
            ),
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
                        style = ExpressiveTheme.typography.titleSmallEmphasized,
                        color = Overlay.Label,
                    )
                    TextButton(
                        onClick = onReset,
                        colors = ButtonDefaults.textButtonColors(contentColor = Overlay.Accent),
                    ) {
                        Text(stringResource(R.string.common_reset))
                    }
                }

                // ── 当前视频弹幕来源与多候选直选（不打扰看片，打开面板才可见）──────
                DanmakuSourceCard(
                    episodeId = episodeId,
                    matchedAnimeTitle = matchedAnimeTitle,
                    matchedEpisodeTitle = matchedEpisodeTitle,
                    statusText = danmakuStatusText,
                    identifying = identifying,
                    cachedCandidates = cachedCandidates,
                    onRetryIdentify = onRetryIdentify,
                    onReloadDanmaku = onReloadDanmaku,
                    onSelectCandidate = onSelectCandidate,
                )

                SectionDivider()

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

                // ── 字幕（ASS 原生特效层 + 普通字幕层）──────────────────────
                // 与弹幕刻意用同一套滑杆 / 开关形态：都是「调一个显示参数」，长得一样才好上手。
                SectionTitle(stringResource(R.string.subtitle_title))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.subtitle_ass_native_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Overlay.Label,
                        )
                        Text(
                            text = if (subtitlePrefs.assNativeStyleEnabled) {
                                stringResource(R.string.subtitle_ass_native_on)
                            } else {
                                stringResource(R.string.subtitle_ass_native_off)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Overlay.Hint,
                        )
                    }
                    Switch(
                        checked = subtitlePrefs.assNativeStyleEnabled,
                        onCheckedChange = onSubtitleAssNativeStyleChange,
                    )
                }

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
                    text = stringResource(
                        if (assOverlayActive) {
                            R.string.player_panel_subtitle_ass_active_hint
                        } else {
                            R.string.player_panel_subtitle_hint
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = Overlay.Hint,
                )

                SectionDivider()

                SectionTitle(stringResource(R.string.player_panel_power_title))

                PlaybackPowerCard(
                    videoStats = videoStats,
                    activeRefreshRateHz = activeRefreshRateHz,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.player_panel_hdr_boost_disable_label),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Overlay.Label,
                        )
                        Text(
                            text = if (playbackPrefs.hdrBoostDisabled) {
                                stringResource(R.string.player_panel_hdr_boost_disable_on)
                            } else {
                                stringResource(R.string.player_panel_hdr_boost_disable_off)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Overlay.Hint,
                        )
                    }
                    Switch(
                        checked = playbackPrefs.hdrBoostDisabled,
                        onCheckedChange = onHdrBoostDisabledChange,
                    )
                }

                Text(
                    text = stringResource(R.string.player_panel_brightness_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Overlay.Hint,
                )
            }
        }
    }
}

@Composable
private fun PlaybackPowerCard(
    videoStats: VideoPlaybackStats,
    activeRefreshRateHz: Float,
) {
    val isSoftware = videoStats.isSoftwareFallback
    val containerColor = if (isSoftware) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f)
    }
    val titleColor = if (isSoftware) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        Overlay.Label
    }
    val bodyColor = if (isSoftware) {
        MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
    } else {
        Overlay.Hint
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val decoderStatus = when (videoStats.isHardwareAccelerated) {
                true -> stringResource(R.string.player_panel_decoder_hw)
                false -> stringResource(R.string.player_panel_decoder_sw)
                null -> stringResource(R.string.player_panel_decoder_pending)
            }
            Text(
                text = decoderStatus,
                style = ExpressiveTheme.typography.bodyMediumEmphasized,
                color = titleColor,
            )

            val signalParts = buildList {
                videoStats.codecShortLabel?.let { add(it) }
                if (videoStats.width > 0 && videoStats.height > 0) {
                    add("${videoStats.width}×${videoStats.height}")
                }
                if (videoStats.frameRate > 0f) {
                    add(String.format(Locale.US, "%.2ffps", videoStats.frameRate))
                }
                videoStats.hdrFormatLabel?.let { add(it) }
            }
            if (signalParts.isNotEmpty()) {
                Text(
                    text = signalParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = bodyColor,
                )
            }

            videoStats.decoderName?.let { name ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelSmall,
                    color = bodyColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = if (activeRefreshRateHz > 0f) {
                    stringResource(
                        R.string.player_panel_refresh_rate_matched,
                        activeRefreshRateHz.roundToInt(),
                    )
                } else {
                    stringResource(R.string.player_panel_refresh_rate_system)
                },
                style = MaterialTheme.typography.labelSmall,
                color = bodyColor,
            )
        }
    }
}

/**
 * 播放页侧边面板顶部的「弹幕来源与状态」卡片：
 * - 已匹配：展示作品/剧集名与状态，提供受冷却保护的「刷新弹幕」按钮；
 * - 未匹配/已跳过/仅手动：清晰解释原因，提供显式「立即尝试识别」按钮；
 * - 命中多候选且内存有缓存：直接列出候选供一键绑定（0 次额外 API 调用）。
 */
@Composable
private fun DanmakuSourceCard(
    episodeId: Long?,
    matchedAnimeTitle: String?,
    matchedEpisodeTitle: String?,
    statusText: String,
    identifying: Boolean,
    cachedCandidates: List<MatchResultV2>,
    onRetryIdentify: () -> Unit,
    onReloadDanmaku: () -> Unit,
    onSelectCandidate: (MatchResultV2) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.player_panel_source_title),
                style = MaterialTheme.typography.labelMedium,
                color = Overlay.Accent,
            )

            if (episodeId != null) {
                val catalogTitle = listOfNotNull(
                    matchedAnimeTitle?.takeIf { it.isNotBlank() },
                    matchedEpisodeTitle?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                Text(
                    text = catalogTitle.ifBlank {
                        stringResource(R.string.player_panel_source_matched_unknown, episodeId)
                    },
                    style = ExpressiveTheme.typography.bodyMediumEmphasized,
                    color = Overlay.Label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = Overlay.Hint,
            )

            if (episodeId == null && cachedCandidates.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.player_panel_source_candidates_title),
                    style = MaterialTheme.typography.labelSmall,
                    color = Overlay.Accent,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    cachedCandidates.take(5).forEachIndexed { index, candidate ->
                        Surface(
                            onClick = { onSelectCandidate(candidate) },
                            shape = MaterialTheme.shapes.small,
                            color = if (index == 0) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = candidate.animeTitle?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.common_unknown_work),
                                    style = if (index == 0) {
                                        ExpressiveTheme.typography.bodySmallEmphasized
                                    } else {
                                        MaterialTheme.typography.bodySmall
                                    },
                                    color = if (index == 0) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        Overlay.Label
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                candidate.episodeTitle?.takeIf { it.isNotBlank() }?.let { epTitle ->
                                    Text(
                                        text = epTitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (index == 0) {
                                            MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                        } else {
                                            Overlay.Hint
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (identifying) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = stringResource(R.string.player_panel_source_identifying),
                        style = MaterialTheme.typography.labelSmall,
                        color = Overlay.Hint,
                    )
                }
            } else if (episodeId != null) {
                FilledTonalButton(
                    onClick = onReloadDanmaku,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.player_panel_source_refresh))
                }
            } else {
                FilledTonalButton(
                    onClick = onRetryIdentify,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.player_panel_source_retry_identify))
                }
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
 * 视频 + 字幕 + 弹幕叠加层（基于 Media3 Compose `PlayerSurface`）。
 *
 * - 视频层使用 `PlayerSurface(SURFACE_TYPE_SURFACE_VIEW)` + `resizeWithContentScale(ContentScale.Fit)`，
 *   按 [PresentationState.videoSizeDp]（已含 SAR 与旋转）等比适应，并在 Android 14+ 自动接入
 *   `SurfaceSyncGroup` 同步 Surface 尺寸变化与 Compose 帧绘制。
 * - 字幕层使用独立的 [SubtitleView] 与视频层共用同一块缩放后的视频画框 `Box`，竖屏下字幕严格落在
 *   画面内、不会掉进下方黑边；后续接入 ASS 叠加层也可直接复用这块视频画框区域。
 * - 弹幕层（[DanmakuView]）铺满外层容器：通过 Compose `onGloballyPositioned` 把视频画框矩形换算到
 *   容器坐标系后经 [computeDanmakuBounds] 交给 [DanmakuView.setContentRect]，实现竖屏贴合画面、
 *   横屏放宽至整屏宽度。
 * - 由于 `SurfaceView` 的内容位于宿主窗口之下，后绘制的 `SubtitleView` 与 `DanmakuView` 天然叠在
 *   视频画面之上，无需 `setZOrderMediaOverlay`。
 */
@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(
    solidPlayer: SolidPlayer,
    presentationState: PresentationState,
    subtitlePrefs: SubtitlePreferences,
    showAssOverlay: Boolean,
    captureHost: VideoFrameCaptureHost,
    onDanmakuViewReady: (DanmakuView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val player = solidPlayer.player
    val hostView = LocalView.current
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var containerRootPos by remember { mutableStateOf(Offset.Zero) }
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }
    var surfaceRootPos by remember { mutableStateOf(Offset.Zero) }
    var subtitleView by remember { mutableStateOf<SubtitleView?>(null) }
    var danmakuView by remember { mutableStateOf<DanmakuView?>(null) }

    SideEffect {
        captureHost.rootHostView = hostView
    }
    DisposableEffect(captureHost) {
        onDispose {
            captureHost.rootHostView = null
            captureHost.subtitleView = null
            captureHost.assOverlayView = null
            captureHost.danmakuView = null
        }
    }

    // 偏好变化（例如设置面板拖动字号滑杆）即时套用到独立字幕层。
    LaunchedEffect(subtitleView, subtitlePrefs) {
        subtitleView?.applySubtitleStyle(subtitlePrefs)
    }

    // 独立 SubtitleView 不挂在 PlayerView 下，显式订阅播放器 Cue 流。
    DisposableEffect(player, subtitleView) {
        val view = subtitleView
        if (view == null) {
            onDispose { }
        } else {
            view.setCues(player.currentCues.cues)
            val listener = object : Player.Listener {
                override fun onCues(cueGroup: CueGroup) {
                    view.setCues(cueGroup.cues)
                }
            }
            player.addListener(listener)
            onDispose { player.removeListener(listener) }
        }
    }

    // 视频画框或容器几何变化（起播拿到宽高、旋屏、换集）时重新同步弹幕可用矩形与截图坐标。
    LaunchedEffect(danmakuView, containerSize, containerRootPos, surfaceSize, surfaceRootPos) {
        val surfaceOffsetX = (surfaceRootPos.x - containerRootPos.x).roundToInt()
        val surfaceOffsetY = (surfaceRootPos.y - containerRootPos.y).roundToInt()
        captureHost.surfaceWidth = surfaceSize.width
        captureHost.surfaceHeight = surfaceSize.height
        captureHost.surfaceOffsetX = surfaceOffsetX
        captureHost.surfaceOffsetY = surfaceOffsetY

        val view = danmakuView ?: return@LaunchedEffect
        if (surfaceSize.width <= 0 || surfaceSize.height <= 0) return@LaunchedEffect
        val bounds = computeDanmakuBounds(
            containerWidth = containerSize.width,
            containerHeight = containerSize.height,
            surfaceLeft = surfaceOffsetX,
            surfaceTop = surfaceOffsetY,
            surfaceWidth = surfaceSize.width,
            surfaceHeight = surfaceSize.height,
        )
        view.setContentRect(bounds.left, bounds.top, bounds.right, bounds.bottom)
    }

    Box(
        modifier = modifier.onGloballyPositioned { coords ->
            containerSize = coords.size
            containerRootPos = coords.positionInRoot()
        },
    ) {
        // 视频画面与内嵌字幕共享同一块按视频真实比例缩放的画框。
        // `.fillMaxSize()` 放在 `resizeWithContentScale` 之后，把后者放宽后的 max 约束收紧为精确画框尺寸，
        // 避免 SubtitleView 在无字幕时被测成 0×0，同时确保 onGloballyPositioned 拿到精确的视频矩形。
        Box(
            modifier = Modifier
                .resizeWithContentScale(
                    contentScale = ContentScale.Fit,
                    sourceSizeDp = presentationState.videoSizeDp,
                )
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    surfaceSize = coords.size
                    surfaceRootPos = coords.positionInRoot()
                },
        ) {
            PlayerSurface(
                player = player,
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
                modifier = Modifier.fillMaxSize(),
            )

            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    SubtitleView(ctx).apply {
                        isClickable = false
                        isFocusable = false
                        applySubtitleStyle(subtitlePrefs)
                        subtitleView = this
                        captureHost.subtitleView = this
                    }
                },
                update = { view ->
                    // ASS 原生特效层激活时隐去普通 SubtitleView，避免双层叠字。
                    view.visibility = if (showAssOverlay) View.GONE else View.VISIBLE
                },
            )

            // libass ASS 字幕叠加层：与视频画面共享精确缩放画框，
            // 确保屏幕字、看板追踪、OPED 动效严格贴合视频帧而非飘进黑边。
            // 隐藏时用 INVISIBLE 而非 GONE：保证视图从起播即参与测量与 layout，
            // 让 AssSubtitleCanvasView 提前拿到精确 frameSize，避免切可见瞬间的 0x0 竞态。
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    solidPlayer.createAssSubtitleView(ctx).apply {
                        visibility = if (showAssOverlay) View.VISIBLE else View.INVISIBLE
                        captureHost.assOverlayView = this
                    }
                },
                update = { view ->
                    // 仅由 setVisibility 在 false -> true 时主动补刷单帧，避免每次重组冗余唤醒工作线程
                    view.visibility = if (showAssOverlay) View.VISIBLE else View.INVISIBLE
                },
            )
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                DanmakuView(ctx).also { view ->
                    danmakuView = view
                    captureHost.danmakuView = view
                    onDanmakuViewReady(view)
                }
            },
        )
    }
}

/**
 * 弹幕渲染矩形（`DanmakuView` 坐标系）。
 *
 * 竖屏下严格贴合视频画面（防止弹幕飘进上下大黑边）；
 * 横屏且左右存在黑边（如 20:9 手机播 16:9 视频）时，横向放开到整屏宽度（与 B 站横屏一致），
 * 纵向依然贴合视频画面，避免弹幕在画面左右边缘被一刀切。
 */
internal data class DanmakuBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

internal fun computeDanmakuBounds(
    containerWidth: Int,
    containerHeight: Int,
    surfaceLeft: Int,
    surfaceTop: Int,
    surfaceWidth: Int,
    surfaceHeight: Int,
): DanmakuBounds {
    val isLandscape = containerWidth > containerHeight
    return if (isLandscape && containerWidth > 0 && surfaceWidth < containerWidth) {
        DanmakuBounds(
            left = 0,
            top = surfaceTop,
            right = containerWidth,
            bottom = surfaceTop + surfaceHeight,
        )
    } else {
        DanmakuBounds(
            left = surfaceLeft,
            top = surfaceTop,
            right = surfaceLeft + surfaceWidth,
            bottom = surfaceTop + surfaceHeight,
        )
    }
}

/**
 * 把字幕样式偏好套到独立 [SubtitleView] 字幕层上。
 *
 * ### 白字、无黑底
 * `SubtitleView` 默认用 `CaptionStyleCompat.DEFAULT`，那是「白字 + **不透明黑底方块**」，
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
@OptIn(UnstableApi::class)
private fun SubtitleView.applySubtitleStyle(prefs: SubtitlePreferences) {
    setApplyEmbeddedStyles(false)
    setApplyEmbeddedFontSizes(false)
    setStyle(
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
    setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, prefs.textSizeSp.toFloat())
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

@Suppress("DEPRECATION")
private fun Activity.seamlessRefreshRates(): List<Float> {
    val display: Display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        this.display
    } else {
        windowManager.defaultDisplay
    } ?: return emptyList()
    val activeMode = display.mode ?: return emptyList()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val altRates = activeMode.alternativeRefreshRates
        if (altRates.isNotEmpty()) {
            return (altRates.toList() + activeMode.refreshRate).distinct()
        }
    }
    return display.supportedModes
        .filter {
            it.physicalWidth == activeMode.physicalWidth &&
                it.physicalHeight == activeMode.physicalHeight
        }
        .map { it.refreshRate }
        .distinct()
}

private fun readSystemBrightnessFraction(context: Context): Float {
    val raw = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    }.getOrDefault(128)
    return (raw / 255f).coerceIn(
        PlayerGestureMath.MIN_BRIGHTNESS,
        PlayerGestureMath.MAX_BRIGHTNESS,
    )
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
