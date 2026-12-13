package com.solidplayer.ui.navigation

import androidx.compose.animation.core.CubicBezierEasing
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 单层页面在转场某一时刻的不可变视觉变换快照。
 *
 * 所有值均由纯函数从转场进度推导，仅在绘制 / 图层阶段读取，避免拖动或动画期间触发重组。
 */
internal data class PageLayerTransform(
    val translationXFraction: Float = 0f,
)

/**
 * 双层页面转场的完整视觉快照（[top] 叠在 [bottom] 之上，[underlayScrimAlpha] 为底层暗幕）。
 */
internal data class TransitionVisualState(
    val top: PageLayerTransform = PageLayerTransform(),
    val bottom: PageLayerTransform = PageLayerTransform(),
    val underlayScrimAlpha: Float = 0f,
    val clipTopCorners: Boolean = false,
)

// 参照 NextPlayer 的系统 Activity 视差滑屏参数（320ms 推进 / 360ms 返回）
internal const val NAV_PUSH_DURATION_MS = 320
internal const val NAV_POP_DURATION_MS = 360
internal const val NAV_CANCEL_MIN_DURATION_MS = 160
internal const val NAV_PARALLAX_FRACTION = 0.3f
internal const val NAV_PREDICTIVE_PARALLAX_FRACTION = 0.25f
internal const val NAV_MAX_SCRIM_ALPHA = 0.5f
internal const val NAV_FALLBACK_PREDICTIVE_PROGRESS_SCALE = 0.4f
private const val TOUCH_MOVED_SLOP_PX = 0.5f

internal val NavPushEasing = CubicBezierEasing(0.3f, 0.7f, 0.5f, 1f)
internal val NavPopEasing = CubicBezierEasing(0.3f, 0.3f, 0.3f, 1f)

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

internal fun computeRemainingPopDurationMs(startProgress: Float): Int {
    val remaining = 1f - startProgress.coerceIn(0f, 1f)
    return (NAV_POP_DURATION_MS * remaining).roundToInt().coerceAtLeast(1)
}

internal fun computeCancelPopDurationMs(currentProgress: Float): Int {
    val progress = currentProgress.coerceIn(0f, 1f)
    if (progress <= 0f) return 0
    return (NAV_CANCEL_MIN_DURATION_MS + (NAV_POP_DURATION_MS - NAV_CANCEL_MIN_DURATION_MS) * progress)
        .roundToInt()
}

/**
 * 将预测性返回手势映射为 1:1 贴合指尖的实际位移比例（`0f..1f`）。
 *
 * 系统 `BackEvent.progress` 往往在短距离边缘滑动内就加速推满 `1f`，若直接乘以整屏宽度会导致页面
 * 严重超前于手指；因此优先使用真实触点横移 `|touchX - initialTouchX| / containerWidthPx` 驱动，
 * 仅在无有效触点位移（如辅助功能/合成事件）时温和回落到按比例缩放的系统 `progress`。
 */
internal fun computePredictiveDragProgress(
    touchX: Float,
    initialTouchX: Float,
    fromLeft: Boolean,
    containerWidthPx: Int,
    systemProgress: Float,
    hasTouchMoved: Boolean,
): Float {
    if (containerWidthPx > 0 && touchX.isFinite() && initialTouchX.isFinite()) {
        val deltaPx = if (fromLeft) touchX - initialTouchX else initialTouchX - touchX
        if (hasTouchMoved || abs(touchX - initialTouchX) > TOUCH_MOVED_SLOP_PX) {
            return (deltaPx / containerWidthPx.toFloat()).coerceIn(0f, 1f)
        }
    }
    return systemProgress.coerceIn(0f, 1f) * NAV_FALLBACK_PREDICTIVE_PROGRESS_SCALE
}

/**
 * 预测性返回手势拖动阶段（[progress] ∈ [0, 1]）：
 * 无论从左边缘还是右边缘起手，始终沿进入的反方向水平滑出，底层页从 `0.25f` 视差归位并线性褪去 `0.5f` 黑色遮罩。
 */
internal fun computePredictiveDragVisual(
    progress: Float,
    directionSign: Int,
): TransitionVisualState {
    val p = progress.coerceIn(0f, 1f)
    val sign = if (directionSign < 0) -1 else 1
    return TransitionVisualState(
        top = PageLayerTransform(
            translationXFraction = p * sign,
        ),
        bottom = PageLayerTransform(
            translationXFraction = -NAV_PREDICTIVE_PARALLAX_FRACTION * (1f - p) * sign,
        ),
        underlayScrimAlpha = NAV_MAX_SCRIM_ALPHA * (1f - p),
        clipTopCorners = true,
    )
}

/**
 * 预测性返回松手提交阶段（[t] ∈ [0, 1]）：
 * 从 [startProgress] 无缝续接 [NavPopEasing] 完成滑出，底层遮罩线性降为 `0f`。
 */
internal fun computePredictiveCommitVisual(
    startProgress: Float,
    directionSign: Int,
    t: Float,
): TransitionVisualState {
    val p = startProgress.coerceIn(0f, 1f)
    val k = t.coerceIn(0f, 1f)
    val sign = if (directionSign < 0) -1 else 1
    val slideProgress = lerpFloat(p, 1f, NavPopEasing.transform(k))
    val scrimProgress = lerpFloat(p, 1f, k)
    return TransitionVisualState(
        top = PageLayerTransform(
            translationXFraction = slideProgress * sign,
        ),
        bottom = PageLayerTransform(
            translationXFraction = -NAV_PREDICTIVE_PARALLAX_FRACTION * (1f - slideProgress) * sign,
        ),
        underlayScrimAlpha = NAV_MAX_SCRIM_ALPHA * (1f - scrimProgress),
        clipTopCorners = true,
    )
}

/**
 * 非手势返回（点击顶栏箭头 / 三键返回）转场（[t] ∈ [0, 1]）：
 * 360ms [NavPopEasing] 水平滑出，底层页从 `0.3f` 视差归位并线性褪去 `0.5f` 黑色遮罩。
 */
internal fun computeTapPopVisual(
    t: Float,
    directionSign: Int,
): TransitionVisualState {
    val k = t.coerceIn(0f, 1f)
    val eased = NavPopEasing.transform(k)
    val sign = if (directionSign < 0) -1 else 1
    return TransitionVisualState(
        top = PageLayerTransform(
            translationXFraction = eased * sign,
        ),
        bottom = PageLayerTransform(
            translationXFraction = -NAV_PARALLAX_FRACTION * (1f - eased) * sign,
        ),
        underlayScrimAlpha = NAV_MAX_SCRIM_ALPHA * (1f - k),
        clipTopCorners = true,
    )
}

/**
 * 前进推入转场（[t] ∈ [0, 1]）：
 * 320ms [NavPushEasing] 从右侧整屏滑入，旧页面向左视差退出 `0.3f` 并线性叠加 `0.5f` 黑色遮罩。
 */
internal fun computeForwardVisual(
    t: Float,
    directionSign: Int,
): TransitionVisualState {
    val k = t.coerceIn(0f, 1f)
    val eased = NavPushEasing.transform(k)
    val sign = if (directionSign < 0) -1 else 1
    return TransitionVisualState(
        top = PageLayerTransform(
            translationXFraction = (1f - eased) * sign,
        ),
        bottom = PageLayerTransform(
            translationXFraction = -NAV_PARALLAX_FRACTION * eased * sign,
        ),
        underlayScrimAlpha = NAV_MAX_SCRIM_ALPHA * k,
        clipTopCorners = true,
    )
}
