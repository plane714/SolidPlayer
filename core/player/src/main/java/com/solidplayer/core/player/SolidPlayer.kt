package com.solidplayer.core.player

import android.content.Context
import android.net.Uri
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.factory.AssRenderersFactory
import io.github.peerless2012.ass.media.type.AssRenderType

/** 一条可选字幕轨道（涵盖视频容器内嵌轨与同目录外挂字幕文件）。 */
data class SubtitleTrackOption(
    /** 在 `player.currentTracks.groups` 中的下标，用于精准定向对应的 TrackGroup */
    val groupIndex: Int,
    /** 在该 TrackGroup 内的下标 */
    val indexInGroup: Int,
    /** 语言标记（来自容器元数据或外挂文件名后缀，如 `chi` / `sc` / `eng`，可能为空） */
    val language: String?,
    /**
     * 展示用标签：**优先用轨道原名**（容器里的 `Format.label` 或外挂字幕标签）；
     * 没有标题时退回语言码，再没有才用 `字幕 N`。
     */
    val label: String,
    /** 是否为 ASS / SSA 格式（支持 libass 特效渲染） */
    val isAss: Boolean,
    /** 是否为外挂（旁挂）字幕文件 */
    val isExternal: Boolean,
    /** 是否当前选中的轨道 */
    val selected: Boolean,
)

/**
 * Media3 ExoPlayer + libass 生命周期封装（文档 §3.3）。
 *
 * - 保持单核 Media3 ExoPlayer 架构，不引入 ijkplayer / libVLC；
 * - 通过 `ass-media`（`AssRenderType.OVERLAY_CANVAS`）为 ASS / SSA 字幕提供完整的特效、排版、动效与 MKV 内嵌字体渲染；
 * - 支持在「ASS 原生特效」与「统一纯文本样式」之间按偏好切换；
 * - 支持同目录外挂字幕（`.ass` / `.ssa` / `.srt` / `.vtt`）及外置字体加载。
 */
@OptIn(UnstableApi::class)
class SolidPlayer(context: Context) {

    private val appContext: Context = context.applicationContext

    private val assHandler: AssHandler = AssHandler(
        renderType = AssRenderType.OVERLAY_CANVAS,
        config = AssHandlerConfig(maxRenderPixels = MAX_ASS_RENDER_PIXELS),
    )

    private val subtitleParserFactory: SwitchableAssSubtitleParserFactory =
        SwitchableAssSubtitleParserFactory(assHandler = assHandler, nativeAssEnabled = true)

    private data class LoadedMediaRequest(
        val uri: Uri,
        val title: String?,
        val subtitle: String?,
        val externalSubtitles: List<ExternalSubtitleSource>,
        val externalFonts: List<ExternalFontSource>,
    )

    private var lastLoadedRequest: LoadedMediaRequest? = null

    var currentVideoStats: VideoPlaybackStats = VideoPlaybackStats()
        private set

    private var videoStatsListener: ((VideoPlaybackStats) -> Unit)? = null

    private val videoStatsAnalyticsListener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            updateVideoStats(
                currentVideoStats.copy(
                    decoderName = decoderName,
                    isHardwareAccelerated = resolveHardwareAccelerated(decoderName),
                ),
            )
        }

        override fun onVideoInputFormatChanged(
            eventTime: AnalyticsListener.EventTime,
            format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?,
        ) {
            val colorTransfer = format.colorInfo?.colorTransfer ?: Format.NO_VALUE
            val hdrLabel = VideoDecoderClassifier.hdrFormatLabel(format.sampleMimeType, colorTransfer)
            updateVideoStats(
                currentVideoStats.copy(
                    mimeType = format.sampleMimeType,
                    width = format.width.coerceAtLeast(0),
                    height = format.height.coerceAtLeast(0),
                    frameRate = if (format.frameRate > 0f) format.frameRate else currentVideoStats.frameRate,
                    isHdr = hdrLabel != null,
                    hdrFormatLabel = hdrLabel,
                ),
            )
        }

        override fun onVideoDisabled(
            eventTime: AnalyticsListener.EventTime,
            decoderCounters: DecoderCounters,
        ) {
            updateVideoStats(
                currentVideoStats.copy(
                    decoderName = null,
                    isHardwareAccelerated = null,
                ),
            )
        }
    }

    private val assRefreshListener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            if (!player.isPlaying && isAssOverlayActive()) {
                refreshAssFrame()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (!player.isPlaying && isAssOverlayActive()) {
                refreshAssFrame()
            }
        }
    }

    val player: ExoPlayer = run {
        val dataSourceFactory = DefaultDataSource.Factory(appContext)
        val extractorsFactory = DefaultExtractorsFactory()
            .withSafeAssMkvSupport(subtitleParserFactory, assHandler)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
            .setSubtitleParserFactory(subtitleParserFactory)
        val renderersFactory = AssRenderersFactory(assHandler, DefaultRenderersFactory(appContext))
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                LOCAL_MIN_BUFFER_MS,
                LOCAL_MAX_BUFFER_MS,
                LOCAL_BUFFER_FOR_PLAYBACK_MS,
                LOCAL_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .setBackBuffer(/* backBufferDurationMs = */ 0, /* retainBackBufferFromKeyframe = */ false)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .setRenderersFactory(renderersFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .setUsePlatformDiagnostics(false)
            // 拔耳机自动暂停，避免外放尴尬
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also {
                assHandler.init(it)
                it.addListener(assRefreshListener)
                it.addAnalyticsListener(videoStatsAnalyticsListener)
            }
    }

    fun setOnVideoStatsChangedListener(listener: ((VideoPlaybackStats) -> Unit)?) {
        videoStatsListener = listener
        listener?.invoke(currentVideoStats)
    }

    private fun updateVideoStats(next: VideoPlaybackStats) {
        if (next == currentVideoStats) return
        currentVideoStats = next
        videoStatsListener?.invoke(next)
    }

    /** 弹幕引擎订阅的时钟 */
    val clock: Media3PlayerClock = Media3PlayerClock(player)

    /** 当前是否启用 libass 原生 ASS 样式渲染。 */
    val assNativeStyleEnabled: Boolean
        get() = subtitleParserFactory.nativeAssEnabled

    /**
     * 创建绑定到当前 [AssHandler] 的 ASS 字幕叠加层视图（Canvas Overlay）。
     *
     * 调用方应将其放置在与视频画面严格等比对齐的容器内（位于 `SubtitleView` 同级或之上、`DanmakuView` 之下）。
     */
    fun createAssSubtitleView(context: Context): View = AssSubtitleOverlayView(
        context = context,
        assHandler = assHandler,
        currentPositionUs = { player.currentPosition.coerceAtLeast(0L) * 1000L },
    )

    /**
     * 主动请求 ASS 叠加层按当前播放位置刷新一帧。
     *
     * 用于暂停态切换字幕轨或恢复叠加层可见后，避免等待下一视频帧才刷新。
     */
    fun refreshAssFrame() {
        if (!assNativeStyleEnabled) return
        val positionUs = player.currentPosition.coerceAtLeast(0L) * 1000L
        assHandler.videoTimeCallback?.invoke(positionUs)
    }

    /**
     * 加载媒体并起播。[uri] 可以是 `content://` 或 `file://`。
     *
     * [title] / [subtitle] 写入 `MediaItem` 的 `MediaMetadata`，供系统控制中心 / 通知栏展示。
     * [externalSubtitles] 通过 `SubtitleConfiguration` 挂载为额外字幕轨；
     * [externalFonts] 在 `setMediaItem` 之后、`prepare` 之前注入 `AssHandler`，
     * 避免被 `onMediaItemTransition` 清空，并在首个 ASS 轨创建时一并注册进 libass。
     */
    fun setMedia(
        uri: Uri,
        startPositionMs: Long = 0L,
        autoPlay: Boolean = true,
        title: String? = null,
        subtitle: String? = null,
        externalSubtitles: List<ExternalSubtitleSource> = emptyList(),
        externalFonts: List<ExternalFontSource> = emptyList(),
        assNativeStyleEnabled: Boolean = true,
    ) {
        updateVideoStats(VideoPlaybackStats())
        subtitleParserFactory.nativeAssEnabled = assNativeStyleEnabled
        lastLoadedRequest = LoadedMediaRequest(
            uri = uri,
            title = title,
            subtitle = subtitle,
            externalSubtitles = externalSubtitles,
            externalFonts = externalFonts,
        )

        val mediaItem = buildMediaItem(
            uri = uri,
            title = title,
            subtitle = subtitle,
            externalSubtitles = externalSubtitles,
        )

        // 播放意图必须先于 prepare 落下：false 表示这次起播不自动出声。
        player.playWhenReady = autoPlay
        player.setMediaItem(mediaItem)
        for (font in externalFonts) {
            assHandler.addFont(font.name, font.bytes)
        }
        player.prepare()
        if (startPositionMs > 0L) {
            // prepare 之后再 seek，避免 seek 落在未准备好的时间轴上被丢弃
            player.seekTo(startPositionMs)
        }
    }

    /**
     * 播放中途切换「ASS 特效原样渲染」开关时原地重载当前媒体。
     *
     * Media3 的 `SubtitleParser` 在轨道准备阶段创建，因此切换解析器模式需要重新 prepare；
     * 这里保留当前播放位置与播放意图，切换过程无须离开播放页。
     */
    fun setAssNativeStyleEnabled(
        enabled: Boolean,
        externalFonts: List<ExternalFontSource>? = null,
    ) {
        if (subtitleParserFactory.nativeAssEnabled == enabled) return
        subtitleParserFactory.nativeAssEnabled = enabled
        val loaded = lastLoadedRequest ?: return
        val resumePositionMs = player.currentPosition.coerceAtLeast(0L)
        val shouldPlay = player.playWhenReady
        setMedia(
            uri = loaded.uri,
            startPositionMs = resumePositionMs,
            autoPlay = shouldPlay,
            title = loaded.title,
            subtitle = loaded.subtitle,
            externalSubtitles = loaded.externalSubtitles,
            externalFonts = externalFonts ?: loaded.externalFonts,
            assNativeStyleEnabled = enabled,
        )
    }

    fun play() {
        player.play()
    }

    fun pause() {
        player.pause()
    }

    /**
     * 跳转到指定位置（进度条拖动 / 快进快退）。
     *
     * 弹幕层通过 [Media3PlayerClock] 转发的 `onPositionDiscontinuity` 自动重置；
     * ASS 叠加层额外在暂停态触发一次刷新，确保松手后字幕立刻对齐目标时间点。
     */
    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        player.seekTo(target)
        if (!player.isPlaying && assNativeStyleEnabled) {
            assHandler.videoTimeCallback?.invoke(target * 1000L)
        }
    }

    fun setSpeed(speed: Float) {
        player.playbackParameters = PlaybackParameters(speed)
    }

    // ── 字幕轨道（容器内嵌 + 同目录外挂）────────────────────────────

    /**
     * 当前视频的全部可用字幕轨道列表（空列表 = 无内嵌与外挂字幕）。
     *
     * MKV 容器中的每条内嵌字幕轨以及每份外挂字幕在 Media3 中通常是独立的 `TRACK_TYPE_TEXT`
     * `Tracks.Group`，因此必须遍历全部字幕 Group 而不能只取第一个。
     */
    fun subtitleTracks(): List<SubtitleTrackOption> {
        val tracks: Tracks = player.currentTracks
        val result = ArrayList<SubtitleTrackOption>()
        var ordinal = 0
        tracks.groups.forEachIndexed { groupIndex, group ->
            if (group.type != C.TRACK_TYPE_TEXT) return@forEachIndexed
            for (i in 0 until group.length) {
                val format = group.getTrackFormat(i)
                val language = format.language?.takeIf { it.isNotBlank() }
                val isExternal = format.id?.startsWith(EXTERNAL_SUBTITLE_ID_PREFIX) == true
                result += SubtitleTrackOption(
                    groupIndex = groupIndex,
                    indexInGroup = i,
                    language = language,
                    label = subtitleTrackLabel(format.label, language, ordinal),
                    isAss = SubtitleMimeTypes.isAssFormat(format.sampleMimeType, format.codecs),
                    isExternal = isExternal,
                    selected = group.isTrackSelected(i),
                )
                ordinal++
            }
        }
        return result
    }

    /** 当前是否正在以 libass 原生特效模式渲染一条选中的 ASS / SSA 字幕轨。 */
    fun isAssOverlayActive(): Boolean =
        assNativeStyleEnabled && subtitleTracks().any { it.selected && it.isAss }

    /** 是否存在任意可用字幕轨（含内嵌与外挂）。 */
    fun hasSubtitleGroup(): Boolean =
        player.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT }

    /**
     * 选中某一条字幕轨道（[track] 取自 [subtitleTracks]）。
     *
     * 用 `TrackSelectionOverride` 显式钉住目标 `TrackGroup` 与轨道下标，
     * 覆盖所有其它字幕 Group，保证多内嵌轨与外挂轨之间精准切换。
     */
    fun selectSubtitleTrack(track: SubtitleTrackOption) {
        val group = player.currentTracks.groups.getOrNull(track.groupIndex) ?: return
        if (group.type != C.TRACK_TYPE_TEXT) return
        if (track.indexInGroup !in 0 until group.length) return
        val mediaTrackGroup: TrackGroup = group.mediaTrackGroup
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(mediaTrackGroup, track.indexInGroup))
            .build()
        refreshAssFrame()
    }

    /** 关闭字幕（保留视频内的字幕轨道，只是不渲染）。 */
    fun disableSubtitles() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .build()
    }

    fun release() {
        videoStatsListener = null
        clock.release()
        player.removeListener(assRefreshListener)
        player.removeAnalyticsListener(videoStatsAnalyticsListener)
        assHandler.release()
        player.release()
    }

    private fun buildMediaItem(
        uri: Uri,
        title: String?,
        subtitle: String?,
        externalSubtitles: List<ExternalSubtitleSource>,
    ): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title?.takeIf { it.isNotBlank() })
            .setArtist(subtitle?.takeIf { it.isNotBlank() } ?: DEFAULT_ARTIST)
            .build()

        val subtitleConfigs = externalSubtitles.mapIndexed { index, source ->
            MediaItem.SubtitleConfiguration.Builder(source.uri)
                .setId("$EXTERNAL_SUBTITLE_ID_PREFIX$index")
                .setMimeType(source.mimeType)
                .setLanguage(source.language?.takeIf { it.isNotBlank() })
                .setLabel(source.label?.takeIf { it.isNotBlank() })
                .build()
        }

        return MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(metadata)
            .setSubtitleConfigurations(subtitleConfigs)
            .build()
    }

    internal companion object {
        /** 元数据里没有副标题时的兜底（系统媒体控件的第二行）。 */
        const val DEFAULT_ARTIST = "SolidPlayer"

        /** 外挂字幕的 Track ID 前缀，用于在 Track 列表里区分内嵌与外挂。 */
        const val EXTERNAL_SUBTITLE_ID_PREFIX = "solidplayer_ext_sub:"

        /**
         * ASS 渲染画布像素上限（1920 × 1080 ≈ 2.07M 像素）：
         * 1080p 满清晰度渲染，1.5K/2K/4K 屏温和降采样后由硬件 Canvas 双线性拉伸绘制，
         * 显著降低复杂 ASS `\blur`/`\clip`/卡拉 OK 特效的 CPU 软光栅化功耗。
         */
        const val MAX_ASS_RENDER_PIXELS = 1920 * 1080

        /**
         * 本地视频迟滞缓冲窗口：15s–60s，让闪存与解复用线程在批量预读后进入较长休眠期，
         * 避免默认 50s/50s 紧阈值导致频繁唤醒；同时关闭回溯缓冲（0ms）减少常驻内存占用。
         */
        const val LOCAL_MIN_BUFFER_MS = 15_000
        const val LOCAL_MAX_BUFFER_MS = 60_000
        const val LOCAL_BUFFER_FOR_PLAYBACK_MS = 1_000
        const val LOCAL_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 2_000

        /**
         * 轨道标签：**优先用字幕轨原来的名字**（容器里的轨道标题 `Format.label` 或外挂标签原样照搬），
         * 其次退回语言码，最后才是 `字幕 N`。
         */
        fun subtitleTrackLabel(originalLabel: String?, language: String?, index: Int): String {
            val original = originalLabel?.trim().orEmpty()
            if (original.isNotEmpty()) return original
            val byLanguage = language?.trim()?.takeIf { it.isNotEmpty() }
            return byLanguage ?: "字幕 ${index + 1}"
        }
    }
}
