package com.solidplayer.core.danmaku.model

/**
 * 弹幕渲染配置。P0 只暴露渲染必需项；透明度/字号/速度的外部 UI 调参放在 P2（文档 §13）。
 */
data class DanmakuConfig(
    /** 基准字号（sp） */
    val textSizeSp: Float = 16f,
    /** 字号缩放，最终字号 = [textSizeSp] × [textScale] */
    val textScale: Float = 1f,
    /**
     * 整体不透明度 [0f, 1f]。
     *
     * 默认 **0.8**（80% 不透明），与 B 站默认的轻盈通透感一致，避免压过画面主体与正片字幕。
     */
    val alpha: Float = DEFAULT_ALPHA,
    /**
     * 描边宽度（dp）。**默认 0.6f —— 轻描边 + 柔光投影**。
     *
     * 文字用弹幕自带色填充（没带颜色时是纯白 RGB(255,255,255)，见 `PFieldParser.DEFAULT_COLOR`），
     * 外面套一层柔和投影与半透明细描边：白色弹幕落在亮背景上依然清晰，同时避免粗纯黑描边把多笔画汉字糊成黑团。
     *
     * 注意 Android 的 `STROKE` 描边是**沿字形轮廓居中**画的，随后被填充层盖住内侧一半，
     * 所以实际露在外面的细边约为本值的一半 —— 0.6dp（基准 16sp）对应 `0.6 / 16 / 2 = 1.875%` 字号，
     * 在 1080p 横屏（50px 字号）下约等于 0.94px 的精致细边，搭配柔影兼顾通透与可读性。
     *
     * `0f` 表示「实心」（只画填充，不画描边与投影）—— 面板上的滑杆可以拖到这个值。
     * 渲染器只在 `strokeWidthPx > 0` 时才画描边与投影层（文档 §8.5 第 6 步）。
     */
    val strokeWidthDp: Float = DEFAULT_STROKE_WIDTH_DP,
    /** 顶部/底部弹幕固定展示时长 */
    val fixedDurationMs: Long = 4_000L,
    /** 同一轨道相邻两条滚动弹幕的最小间隔，用于控制视觉密度 */
    val minGapMs: Long = 0L,
    /** 滚动弹幕横穿屏幕所需秒数，速度 v = 屏幕宽度 / 该值 */
    val scrollDurationSeconds: Float = 8f,
    /** 弹幕总开关 */
    val enabled: Boolean = true,
    /**
     * 弹幕显示区域占画面高度的比例（**从顶部起算**），`1f` = 整屏。
     *
     * ### 为什么需要它
     * 原来的弹幕铺满整屏 —— 轨道数等于「画面高度 / 行高」，热番一集能铺十几二十条，
     * 画面主体（人脸、字幕）全被盖住。缩小区域后轨道数变少，轨道用尽时超出的弹幕
     * 被直接丢弃（`TrackAllocator` 返回 `null` 的约定），**同屏条数随之下降**，
     * 下半屏彻底让给视频。
     *
     * ### 三种弹幕共用同一块区域
     * 滚动 / 顶部 / 底部弹幕都排在这块区域里：底部弹幕贴的是**区域**的下边缘，
     * 而不是画布下边缘 —— 否则「区域」对底部弹幕就没有任何约束力了。
     */
    val displayAreaRatio: Float = 1f,
) {
    /**
     * 行间距（px），按「25px 基准字号配 6px 行间距（0.24× 字号）」等比缩放。
     *
     * 单行总高约 `1.41×` 字号，与 B 站横屏的舒展行距接近，多行并发时不显拥挤。
     */
    fun lineSpacingPx(textSizePx: Float): Float = textSizePx * LINE_SPACING_RATIO

    /**
     * 顶部安全边距（px），按字号等比缩放（0.24× 字号）。
     *
     * 既给首行弹幕留出顶部呼吸感，也防止第 0 行上方的描边/柔影被画布顶边裁平。
     */
    fun topPaddingPx(textSizePx: Float): Float = textSizePx * TOP_PADDING_RATIO

    /**
     * 同轨道相邻两条滚动弹幕的默认最小水平像素间隔（1.8× 字号）。
     *
     * 防止同轨前后两条弹幕首尾零间距黏在一起难以区分；按字号比例换算，字号或倍速变化时视觉留白保持稳定。
     */
    fun horizontalGapPx(textSizePx: Float): Float = textSizePx * HORIZONTAL_GAP_RATIO

    /**
     * 单行弹幕占用的高度（含行间距）。
     *
     * 入参是**已经算好的字号 px**（含字号的按屏高自适应结果），而不是 density ——
     * 这样大屏上字号被自适应放大时，行高与行间距会同步放大，才不会出现「字大了、行还挤在一起」的叠字。
     *
     * @param textSizePx 已按画面短边自适应算好的字号（px）
     * @param lineHeightPx 实际字形行高（`fontMetrics.descent - fontMetrics.ascent`）；
     *   纯计算场景未传或为 0 时按中文字形典型高度 [DEFAULT_GLYPH_HEIGHT_RATIO] 估算。
     */
    fun trackHeightPx(
        textSizePx: Float,
        lineHeightPx: Float = 0f,
    ): Float {
        val contentHeight = if (lineHeightPx > 0f) {
            maxOf(textSizePx, lineHeightPx)
        } else {
            textSizePx * DEFAULT_GLYPH_HEIGHT_RATIO
        }
        return contentHeight + lineSpacingPx(textSizePx)
    }

    /**
     * 弹幕显示区域高度（px）。
     *
     * 比例下限钳在 [MIN_DISPLAY_AREA_RATIO]：0 会让轨道数归零（`TrackAllocator` 兜底成 1 条），
     * 负值则会把轨道排到画面之外 —— 两种情况都是「弹幕凭空消失」，不如留一条可见的轨道。
     */
    fun displayAreaHeightPx(canvasHeightPx: Int): Float =
        canvasHeightPx * displayAreaRatio.coerceIn(MIN_DISPLAY_AREA_RATIO, 1f)

    companion object {
        /** 默认整体不透明度（80%）。 */
        const val DEFAULT_ALPHA = 0.8f

        /** 默认描边宽度（dp）：精致细边 + 柔光投影。 */
        const val DEFAULT_STROKE_WIDTH_DP = 0.6f

        /** 经典基准字号（px @ 540p）。 */
        const val REFERENCE_TEXT_SIZE_PX = 25f

        /** 基准行间距（px @ 540p）：6px / 25px = 0.24× 字号，行距舒展通透。 */
        const val REFERENCE_LINE_SPACING_PX = 6f

        /**
         * 行间距相对字号的比例：`6px / 25px = 0.24`。
         */
        const val LINE_SPACING_RATIO = REFERENCE_LINE_SPACING_PX / REFERENCE_TEXT_SIZE_PX

        /** 顶部安全边距相对字号的比例：`0.24`（540p 下 6px，1080p 下 12px）。 */
        const val TOP_PADDING_RATIO = 0.24f

        /** 同轨两条滚动弹幕的最小水平间距（字号倍数）：约 1.8 个汉字宽度。 */
        const val HORIZONTAL_GAP_RATIO = 1.8f

        /**
         * 无 `FontMetrics` 时的中文字形典型高度比例（`ascent + descent` 实际约 1.17× 字号）。
         * 加上 [LINE_SPACING_RATIO]（0.24）后单行总高约 1.41× 字号，舒展且不叠字。
         */
        const val DEFAULT_GLYPH_HEIGHT_RATIO = 1.17f

        /** 显示区域下限：约等于「至少留一行弹幕」。UI 的最小档位是 25%，这里是脏数据兜底。 */
        private const val MIN_DISPLAY_AREA_RATIO = 0.05f
    }
}
