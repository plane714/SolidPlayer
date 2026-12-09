package com.solidplayer.ui.navigation

/**
 * 单层页面在转场某一时刻的不可变视觉变换快照。
 *
 * 所有值均由纯函数从转场进度推导，仅在绘制 / 图层阶段读取，避免拖动期间触发重组。
 */
internal data class PageLayerTransform(
    val scale: Float = 1f,
    val pivotX: Float = 0.5f,
    val pivotY: Float = 0.5f,
    val translationXFraction: Float = 0f,
    val translationYPx: Float = 0f,
    val cornerRadiusDp: Float = 0f,
    val shadowElevationDp: Float = 0f,
    val borderAlpha: Float = 0f,
    val alpha: Float = 1f,
)

/**
 * 双层页面转场的完整视觉快照（[top] 叠在 [bottom] 之上，[underlayScrimAlpha] 为底层暗幕）。
 */
internal data class TransitionVisualState(
    val top: PageLayerTransform = PageLayerTransform(),
    val bottom: PageLayerTransform = PageLayerTransform(),
    val underlayScrimAlpha: Float = 0f,
)

private const val DRAG_CARD_RAMP_END = 0.18f
private const val DRAG_TARGET_SCALE = 0.89f
private const val DRAG_MAX_CORNER_DP = 32f
private const val DRAG_MAX_SHADOW_DP = 18f
private const val DRAG_MAX_BORDER_ALPHA = 0.35f
private const val DRAG_UNDERLAY_SCRIM_ALPHA = 0.20f

private const val COMMIT_TARGET_SCALE = 0.82f
private const val COMMIT_TRANSLATION_X_FRACTION = 0.12f

private const val TAP_POP_TARGET_SCALE = 0.86f
private const val TAP_POP_TRANSLATION_X_FRACTION = 0.08f
private const val TAP_POP_RAMP_END = 0.30f
private const val TAP_POP_SHADOW_DP = 16f
private const val TAP_POP_SCRIM_ALPHA = 0.18f

private const val FORWARD_START_SCALE = 0.96f
private const val FORWARD_TRANSLATION_X_FRACTION = 0.16f
private const val FORWARD_CORNER_DP = 20f
private const val FORWARD_ALPHA_RAMP_END = 0.45f
private const val FORWARD_BOTTOM_SHIFT_FRACTION = 0.04f
private const val FORWARD_SCRIM_ALPHA = 0.16f

private const val VERTICAL_SHIFT_DAMPING = 0.08f

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction

/**
 * 将预测性返回手势中的纵向触点位移映射为柔和阻尼偏移（受 [maxShiftPx] 限幅）。
 */
internal fun computeVerticalShiftPx(
    touchY: Float,
    initialTouchY: Float,
    maxShiftPx: Float,
): Float {
    val limit = maxShiftPx.coerceAtLeast(0f)
    return ((touchY - initialTouchY) * VERTICAL_SHIFT_DAMPING).coerceIn(-limit, limit)
}

/**
 * 阶段一：手指侧滑不放的预测性返回预览态（[progress] ∈ [0, 1]）。
 *
 * - 普通页：当前页随进度居中偏非起手侧缩至 `0.89f`，前 18% 进度快速切换为 `32.dp` 大圆角 +
 *   `18.dp` 阴影 + 细描边悬浮小窗，**全程保持 `alpha = 1f` 实体不虚化**；底层页保持 `1f`
 *   全屏并叠加 `0.20f` 柔和暗幕。
 * - 涉及播放页（[involvesPlayer] = true）：严格保持 `SurfaceView` 安全的纯横向推拉位移，
 *   不启用缩放、圆角、阴影或透明度。
 */
internal fun computePredictiveDragVisual(
    progress: Float,
    fromLeft: Boolean,
    verticalShiftPx: Float,
    involvesPlayer: Boolean,
): TransitionVisualState {
    val p = progress.coerceIn(0f, 1f)
    if (involvesPlayer) {
        return TransitionVisualState(
            top = PageLayerTransform(
                translationXFraction = if (fromLeft) p else -p,
            ),
            bottom = PageLayerTransform(
                translationXFraction = if (fromLeft) -(1f - p) else (1f - p),
            ),
            underlayScrimAlpha = 0f,
        )
    }

    val cardRamp = (p / DRAG_CARD_RAMP_END).coerceIn(0f, 1f)
    return TransitionVisualState(
        top = PageLayerTransform(
            scale = lerpFloat(1f, DRAG_TARGET_SCALE, p),
            pivotX = if (fromLeft) 0.80f else 0.20f,
            pivotY = 0.50f,
            translationYPx = verticalShiftPx,
            cornerRadiusDp = DRAG_MAX_CORNER_DP * cardRamp,
            shadowElevationDp = DRAG_MAX_SHADOW_DP * cardRamp,
            borderAlpha = DRAG_MAX_BORDER_ALPHA * cardRamp,
            alpha = 1f,
        ),
        bottom = PageLayerTransform(),
        underlayScrimAlpha = DRAG_UNDERLAY_SCRIM_ALPHA * cardRamp,
    )
}

/**
 * 阶段二（提交退场）：松手确认后从 [startProgress] 对应的小窗姿态**零跳帧**无缝续接（[t] ∈ [0, 1]）。
 */
internal fun computePredictiveCommitVisual(
    startProgress: Float,
    fromLeft: Boolean,
    startVerticalShiftPx: Float,
    t: Float,
    involvesPlayer: Boolean,
): TransitionVisualState {
    val k = t.coerceIn(0f, 1f)
    val p = startProgress.coerceIn(0f, 1f)
    if (involvesPlayer) {
        val currentP = lerpFloat(p, 1f, k)
        return computePredictiveDragVisual(
            progress = currentP,
            fromLeft = fromLeft,
            verticalShiftPx = 0f,
            involvesPlayer = true,
        )
    }

    val hold = computePredictiveDragVisual(
        progress = p,
        fromLeft = fromLeft,
        verticalShiftPx = startVerticalShiftPx,
        involvesPlayer = false,
    )
    return TransitionVisualState(
        top = PageLayerTransform(
            scale = lerpFloat(hold.top.scale, COMMIT_TARGET_SCALE, k),
            pivotX = hold.top.pivotX,
            pivotY = 0.50f,
            translationXFraction = (if (fromLeft) COMMIT_TRANSLATION_X_FRACTION else -COMMIT_TRANSLATION_X_FRACTION) * k,
            translationYPx = hold.top.translationYPx * (1f - k),
            cornerRadiusDp = lerpFloat(hold.top.cornerRadiusDp, DRAG_MAX_CORNER_DP, k),
            shadowElevationDp = hold.top.shadowElevationDp * (1f - k),
            borderAlpha = hold.top.borderAlpha * (1f - k),
            alpha = 1f - k,
        ),
        bottom = PageLayerTransform(),
        underlayScrimAlpha = hold.underlayScrimAlpha * (1f - k),
    )
}

/**
 * 非手势返回（点击顶栏箭头 / 三键返回）的退场动画（[t] ∈ [0, 1]），与侧滑小窗同源收起。
 */
internal fun computeTapPopVisual(
    t: Float,
    directionSign: Int,
    involvesPlayer: Boolean,
): TransitionVisualState {
    val k = t.coerceIn(0f, 1f)
    val sign = if (directionSign < 0) -1 else 1
    if (involvesPlayer) {
        return TransitionVisualState(
            top = PageLayerTransform(translationXFraction = k * sign),
            bottom = PageLayerTransform(translationXFraction = -(1f - k) * sign),
            underlayScrimAlpha = 0f,
        )
    }

    val ramp = (k / TAP_POP_RAMP_END).coerceIn(0f, 1f)
    return TransitionVisualState(
        top = PageLayerTransform(
            scale = lerpFloat(1f, TAP_POP_TARGET_SCALE, k),
            pivotX = if (sign > 0) 0.75f else 0.25f,
            pivotY = 0.50f,
            translationXFraction = TAP_POP_TRANSLATION_X_FRACTION * sign * k,
            cornerRadiusDp = DRAG_MAX_CORNER_DP * ramp,
            shadowElevationDp = TAP_POP_SHADOW_DP * (1f - k) * ramp,
            borderAlpha = DRAG_MAX_BORDER_ALPHA * (1f - k) * ramp,
            alpha = 1f - k,
        ),
        bottom = PageLayerTransform(),
        underlayScrimAlpha = TAP_POP_SCRIM_ALPHA * (1f - k),
    )
}

/**
 * 前进导航动画（[t] ∈ [0, 1]）：普通页轻快卡片浮入，播放页纯位移贴边推入。
 */
internal fun computeForwardVisual(
    t: Float,
    directionSign: Int,
    involvesPlayer: Boolean,
): TransitionVisualState {
    val k = t.coerceIn(0f, 1f)
    val sign = if (directionSign < 0) -1 else 1
    if (involvesPlayer) {
        return TransitionVisualState(
            top = PageLayerTransform(translationXFraction = (1f - k) * sign),
            bottom = PageLayerTransform(translationXFraction = -k * sign),
            underlayScrimAlpha = 0f,
        )
    }

    val alphaK = (k / FORWARD_ALPHA_RAMP_END).coerceIn(0f, 1f)
    return TransitionVisualState(
        top = PageLayerTransform(
            scale = lerpFloat(FORWARD_START_SCALE, 1f, k),
            pivotX = 0.50f,
            pivotY = 0.50f,
            translationXFraction = FORWARD_TRANSLATION_X_FRACTION * sign * (1f - k),
            cornerRadiusDp = FORWARD_CORNER_DP * (1f - k),
            alpha = alphaK,
        ),
        bottom = PageLayerTransform(
            translationXFraction = -FORWARD_BOTTOM_SHIFT_FRACTION * sign * k,
        ),
        underlayScrimAlpha = FORWARD_SCRIM_ALPHA * k,
    )
}
