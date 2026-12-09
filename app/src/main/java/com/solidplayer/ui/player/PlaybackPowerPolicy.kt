package com.solidplayer.ui.player

import com.solidplayer.core.data.db.MatchState
import com.solidplayer.core.data.db.MatchType
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * 播放页无感屏幕刷新率匹配策略（纯 JVM 可测）。
 *
 * 目标：在非互动、视频正常播放期将窗口 `preferredRefreshRate` 降至与片源帧率匹配的
 * 低功耗档位（如 24fps 番剧在 LTPO 屏上降至 24/48/60Hz，弹幕开启时匹配 60Hz），
 * 避免全屏看番时屏幕维持 120Hz 空耗。
 */
internal object DisplayRefreshRatePolicy {

    const val LOW_POWER_MAX_HZ = 62f
    private const val MULTIPLE_TOLERANCE = 0.02f

    fun selectPreferredRefreshRate(
        videoFps: Float,
        playing: Boolean,
        controlsInteractive: Boolean,
        danmakuActive: Boolean,
        candidateRates: List<Float>,
    ): Float {
        if (!playing || controlsInteractive) return 0f
        val validRates = candidateRates
            .filter { it.isFinite() && it >= 20f }
            .sorted()
        if (validRates.isEmpty()) return 0f

        if (danmakuActive) {
            return validRates.firstOrNull { it >= 58f } ?: validRates.last()
        }

        if (videoFps.isFinite() && videoFps >= 10f) {
            val lowPowerRates = validRates.filter { it <= LOW_POWER_MAX_HZ }
            lowPowerRates.firstOrNull { isNearIntegerMultiple(it, videoFps) }?.let { return it }
            lowPowerRates.firstOrNull { it >= videoFps - 0.5f }?.let { return it }
            return validRates.firstOrNull { it >= videoFps - 0.5f } ?: validRates.last()
        }

        return validRates.lastOrNull { it <= LOW_POWER_MAX_HZ } ?: validRates.first()
    }

    internal fun isNearIntegerMultiple(displayRate: Float, videoFps: Float): Boolean {
        if (videoFps <= 0f || displayRate <= 0f) return false
        val ratio = displayRate / videoFps
        val nearest = round(ratio)
        if (nearest < 1f) return false
        return abs(ratio - nearest) / nearest <= MULTIPLE_TOLERANCE
    }
}

/**
 * 播放页手势分区与亮度调节数学逻辑（纯 JVM 可测）。
 *
 * 与既有四手势（单击 / 双击 / 长按 3x / 横滑 seek）共用同一个 `awaitEachGesture`，
 * 增加「左半屏上下滑调亮度」，并避开顶部/底部系统栏边缘安全区。
 */
internal object PlayerGestureMath {

    const val MIN_BRIGHTNESS = 0.01f
    const val MAX_BRIGHTNESS = 1.0f
    const val BRIGHTNESS_SWEEP_HEIGHT_RATIO = 0.65f

    enum class DragGestureMode {
        NONE,
        HORIZONTAL_SEEK,
        LEFT_BRIGHTNESS,
        IGNORED_VERTICAL,
    }

    fun classifyDragGesture(
        dx: Float,
        dy: Float,
        touchSlop: Float,
        downX: Float,
        downY: Float,
        width: Float,
        height: Float,
        verticalEdgeMarginPx: Float,
    ): DragGestureMode {
        val absDx = abs(dx)
        val absDy = abs(dy)
        if (absDx <= touchSlop && absDy <= touchSlop) return DragGestureMode.NONE
        if (absDx >= absDy) return DragGestureMode.HORIZONTAL_SEEK

        if (height > 0f && (downY < verticalEdgeMarginPx || downY > height - verticalEdgeMarginPx)) {
            return DragGestureMode.IGNORED_VERTICAL
        }
        return if (width > 0f && downX < width * 0.5f) {
            DragGestureMode.LEFT_BRIGHTNESS
        } else {
            DragGestureMode.IGNORED_VERTICAL
        }
    }

    fun computeAdjustedBrightness(
        startBrightness: Float,
        deltaY: Float,
        containerHeightPx: Float,
    ): Float {
        val base = startBrightness.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
        val sweep = (containerHeightPx * BRIGHTNESS_SWEEP_HEIGHT_RATIO).coerceAtLeast(1f)
        val delta = -deltaY / sweep
        return (base + delta).coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
    }

    fun brightnessPercent(brightness: Float): Int =
        (brightness.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS) * 100f)
            .roundToInt()
            .coerceIn(1, 100)
}

/**
 * 起播自动识别延迟策略（纯 JVM 可测）。
 *
 * 仅对需要真正读盘算 16MB MD5 或联网匹配的条目延迟 [AUTO_IDENTIFY_DEFER_MS] 启动，
 * 错开 ExoPlayer 起播解复用、硬解初始化与首波缓冲峰值；已匹配/手动重识/已缓存状态保持 0 延迟。
 */
internal object AutoIdentifyDeferPolicy {

    const val AUTO_IDENTIFY_DEFER_MS = 1_500L

    fun shouldDefer(
        episodeId: Long?,
        matchType: String,
        matchState: String,
        matchCheckedAt: Long,
        forceIdentify: Boolean,
        nowMs: Long,
        notFoundTtlMs: Long = MatchState.NOT_FOUND_TTL_MS,
    ): Boolean {
        if (forceIdentify) return false
        if (episodeId != null || matchType == MatchType.MANUAL) return false
        return when (matchState) {
            MatchState.PENDING -> true
            MatchState.NOT_FOUND -> matchCheckedAt <= 0L || (nowMs - matchCheckedAt) >= notFoundTtlMs
            MatchState.MATCHED,
            MatchState.AMBIGUOUS,
            MatchState.SKIPPED_AUTO,
            MatchState.IGNORED,
            -> false
            else -> true
        }
    }
}
