package com.solidplayer.ui.navigation

import androidx.compose.animation.core.CubicBezierEasing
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
internal const val NAV_PARALLAX_FRACTION = 0.3f
internal const val NAV_PREDICTIVE_PARALLAX_FRACTION = 0.25f
internal const val NAV_MAX_SCRIM_ALPHA = 0.5f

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
    return (NAV_POP_DURATION_MS * progress).roundToInt().coerceAtLeast(1)
}

/**
 * 预测性返回手势拖动阶段（[progress] ∈ [0, 1]）：
 * 上层页线性跟手水平滑出，底层页从 `0.25f` 视差滑回并线性褪去 `0.5f` 黑色遮罩。
 */
internal fun computePredictiveDragVisual(
    progress: Float,
    fromLeft: Boolean,
): TransitionVisualState {
    val p = progress.coerceIn(0f, 1f)
    val edgeSign = if (fromLeft) 1 else -1
    return TransitionVisualState(
        top = PageLayerTransform(
            translationXFraction = p * edgeSign,
        ),
        bottom = PageLayerTransform(
            translationXFraction = -NAV_PREDICTIVE_PARALLAX_FRACTION * (1f - p) * edgeSign,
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
    fromLeft: Boolean,
    t: Float,
): TransitionVisualState {
    val p = startProgress.coerceIn(0f, 1f)
    val k = t.coerceIn(0f, 1f)
    val edgeSign = if (fromLeft) 1 else -1
    val slideProgress = lerpFloat(p, 1f, NavPopEasing.transform(k))
    val scrimProgress = lerpFloat(p, 1f, k)
    return TransitionVisualState(
        top = PageLayerTransform(
            translationXFraction = slideProgress * edgeSign,
        ),
        bottom = PageLayerTransform(
            translationXFraction = -NAV_PREDICTIVE_PARALLAX_FRACTION * (1f - slideProgress) * edgeSign,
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
