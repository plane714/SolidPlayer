package com.solidplayer.core.danmaku.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.SparseArray
import com.solidplayer.core.danmaku.model.DanmakuColor
import com.solidplayer.core.danmaku.model.DanmakuConfig
import com.solidplayer.core.danmaku.model.DanmakuItem
import com.solidplayer.core.danmaku.model.DanmakuMode
import com.solidplayer.core.danmaku.model.DanmakuTimeline
import com.solidplayer.core.danmaku.track.TrackAllocator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * 弹幕渲染器：一帧的完整处理流程（文档 §8.5）。
 *
 * ```
 * 1. now = 播放位置 - 时轴偏移
 * 2. 游标单向前进，取出 [上一帧, now] 区间内新激活的弹幕（seek 时才二分重定位）
 * 3. 为新弹幕分配轨道
 * 4. 更新活跃集合中每条弹幕的位置
 * 5. 移除已离屏的弹幕，对象回收到池
 * 6. 贴文字位图（位图里是「黑边 + 原色填充」的不透明合成结果，用户透明度在贴图时整体乘）
 * ```
 *
 * **渲染循环内三条铁律**（文档 §8.5）：
 * 1. 零分配 —— 活跃弹幕用对象池 + 交换删除；文字位图命中缓存时不 new 对象、不拼字符串
 * 2. 文字宽度只测一次 —— 测完写入 `DanmakuItem.textWidth`
 * 3. `Paint` 按颜色缓存复用；文字位图按文本 LRU 缓存
 *
 * ### 为什么文字要先光栅化成位图
 * 直接用半透明画笔 `drawText` 画「描边 + 填充」两层时，字形内部**重叠的部分会被合成两次**
 * （笔画交叉处、圆角连接处、描边压在填充下的那一半）。透明度一低，两次合成的差异就露出来，
 * 看起来像「字是由一笔一笔拼起来的」而不是一个整体。
 * 先在位图里按不透明合成、再把整张位图乘上透明度，任何一处都只合成一次，问题从根上消失；
 * 顺带还省掉了每帧的文字光栅化。
 *
 * 位置全部由「播放位置」直接推导（`x = W - v × (now - startMs)`），
 * 而不是「上一帧位置 + 速度 × 帧间隔」的积分方式 —— 因此**不存在累计漂移**，
 * 帧率抖动、掉帧、倍速切换都不会让弹幕跑偏。
 */
class DanmakuRenderer {

    private val allocator = TrackAllocator()

    private var config = DanmakuConfig()
    private var density = 1f
    private var textSizePx = 0f
    private var lineHeightPx = 0f
    private var alphaValue = (config.alpha.coerceIn(0f, 1f) * 255f).toInt()
    private var strokeWidthPx = 0f
    private var strokeLayerAlpha = 0
    private var shadowRadiusPx = 0f
    private var shadowDxPx = 0f
    private var shadowDyPx = 0f
    private var baselineOffset = 0f

    private var canvasWidth = 0
    private var canvasHeight = 0

    /** 当前时间轴（升序） */
    private var timeline: DanmakuTimeline = DanmakuTimeline.EMPTY

    /** 时轴偏移：`effectiveTime = 播放位置 - offsetMs`（正数表示弹幕整体延后出现） */
    private var offsetMs = 0L

    /** 游标：指向下一个尚未激活的时间轴条目 */
    private var cursor = 0
    private var lastPositionMs = UNSET

    private val typeface: Typeface = createDanmakuTypeface()
    private val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fillPaints = SparseArray<Paint>(8)

    /** 复用离屏 Canvas，避免每次光栅化新弹幕文本时分配 Canvas 对象。 */
    private val rasterCanvas = Canvas()
    private var cachedAscent = 0f
    private var cachedDescent = 0f

    private var lastFrameHasActiveScroll = false
    private var lastFrameNextEventTimeMs = Long.MAX_VALUE
    private var plannedIdleUntilMs = UNSET

    /** 画文字位图用的画笔：只负责把「用户透明度」乘到整张位图上 */
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /**
     * 文字位图缓存（LRU，accessOrder = true）。
     *
     * key 是弹幕文本，value 里带着颜色 / 字号 / 描边宽度用于校验 ——
     * 任何一项对不上就重新光栅化（同一句话换个颜色出现时宁可重画，也不做多级 key）。
     */
    private val glyphCache = LinkedHashMap<String, Glyph>(32, 0.75f, true)
    private var glyphCacheBytes = 0

    /** 活跃弹幕对象池，`[0, activeCount)` 为有效区间 */
    private val pool = ArrayList<Active>(INITIAL_POOL_SIZE)
    private var activeCount = 0

    val activeSize: Int get() = activeCount

    val allocatorRef: TrackAllocator get() = allocator

    internal val isEnabled: Boolean get() = config.enabled

    internal val hasTimeline: Boolean get() = !timeline.isEmpty

    internal fun nextScheduleDelayMs(
        positionMs: Long,
        isPlaying: Boolean,
        speed: Float,
    ): Long {
        if (canvasWidth <= 0 || canvasHeight <= 0) {
            return DanmakuFrameScheduler.SCHEDULE_STOP
        }
        val delayMs = DanmakuFrameScheduler.computeNextSchedule(
            enabled = config.enabled,
            hasTimeline = !timeline.isEmpty,
            isPlaying = isPlaying,
            hasActiveScroll = lastFrameHasActiveScroll,
            nowMs = positionMs - offsetMs,
            nextEventTimeMs = lastFrameNextEventTimeMs,
            speed = speed,
        )
        if (delayMs > 0L) {
            plannedIdleUntilMs = lastFrameNextEventTimeMs
        }
        return delayMs
    }

    private class Active {
        var item: DanmakuItem? = null
        var track = 0
        var startMs = 0L
        var lifeMs = 0L
        var width = 0f
        var mode = DanmakuMode.SCROLL

        /**
         * 出场时锁定的滚动速度（px/s）。
         *
         * 位置与生命都按它算，因此**中途调速度不会让已经在飘的弹幕发生跳变**（P2 速度设置）。
         */
        var speed = 0f
    }

    /**
     * 一条弹幕文字的光栅化结果。
     *
     * 位图里是**不透明**的「黑边 + 原色填充」合成结果，用户透明度在贴图时整体乘上去
     * （见 [DanmakuRenderer.bitmapPaint]）—— 这样字形内部任何一处重叠都只合成一次。
     */
    private class Glyph(
        val bitmap: Bitmap,
        val color: Int,
        val textSizePx: Float,
        val strokeWidthPx: Float,
        val strokeLayerAlpha: Int,
        /** 位图左上角相对「文字绘制原点 (x, baseline)」的偏移 */
        val offsetX: Float,
        val offsetY: Float,
    ) {
        val byteCount: Int get() = bitmap.byteCount
    }

    init {
        measurePaint.typeface = typeface
        strokePaint.typeface = typeface
        shadowPaint.typeface = typeface
        strokePaint.style = Paint.Style.STROKE
        // ★ 圆角连接/端帽是「B 站味」的关键细节：
        // 默认 MITER 会在汉字撇捺、「的」「A」「V」「W」等尖角处伸出黑色毛刺，
        // 看起来像描边炸开。改成 ROUND 后黑边顺着字形圆润收口。
        strokePaint.strokeJoin = Paint.Join.ROUND
        strokePaint.strokeCap = Paint.Cap.ROUND
        // 描边画笔本身保持纯黑不透明，整体半透明由离屏 saveLayerAlpha 一次性施加，
        // 彻底避免笔画交叉处半透明二次叠加出现接缝。
        strokePaint.color = DanmakuColor.withAlpha(STROKE_RGB, 255)
        shadowPaint.style = Paint.Style.FILL
        bitmapPaint.alpha = alphaValue
    }

    // ── 配置与布局 ────────────────────────────────────────────────

    /**
     * 应用新配置。
     *
     * **刻意做成差异失效**：P2 的透明度/字号/速度滑杆会在拖动过程中连续调用本方法，
     * 若无脑清空 `fillPaints` 并把整条时间轴的 `textWidth` 归零，
     * 每拖一格就要对上万条弹幕重测一次文字宽度，帧率会直接塌掉。
     * 现在只有「真的变了的那个维度」才失效对应缓存。
     */
    fun setConfig(config: DanmakuConfig, density: Float) {
        val previous = this.config

        val newAlphaValue = (config.alpha.coerceIn(0f, 1f) * 255f).toInt()
        // 显示区域变了 → 轨道数可能跟着变：这是**轨道布局**变化，不只是「参数」变化
        val areaChanged = config.displayAreaRatio != previous.displayAreaRatio

        this.config = config
        this.density = density
        alphaValue = newAlphaValue
        // 透明度不再烘进任何 Paint：整张文字位图在贴图时统一乘（见 [bitmapPaint]）
        bitmapPaint.alpha = alphaValue

        // 字号 / 描边 / 基线都依赖「配置 + 画布尺寸」，统一由 applyTextMetrics 重算
        val textSizeChanged = applyTextMetrics()

        // 行高由字号密度决定；速度与固定时长直接喂给轨道分配器
        val layoutChanged = textSizeChanged ||
            areaChanged ||
            config.scrollDurationSeconds != previous.scrollDurationSeconds ||
            config.fixedDurationMs != previous.fixedDurationMs ||
            config.minGapMs != previous.minGapMs

        if (layoutChanged) {
            val tracksRebuilt = applyAllocatorLayout()
            // 行高变了 → 轨道落点整体上移/下移 → 重置一次最干净（P2 字号设置就是这么做的）。
            // 显示区域则只在**轨道数真的变了**时才重置：区域滑杆按 1% 步进，
            // 多数档位算出的轨道数与上一档相同，此时轨道下标全部有效、落点也没变，
            // 重置只是白白把游标退回 60s 重扫一遍（那些弹幕还要重新分配轨道，
            // 分不到的那几条会当场消失）。
            // 轨道数变少时那些越界的下标必须清理 —— 否则 `trackTop(越界下标)` 会把弹幕画到区域之外。
            // 只改速度则不重置：在飘的弹幕按自己出场时的速度继续走完（见 Active.speed）。
            if (textSizeChanged || (areaChanged && tracksRebuilt)) reset()
        }
    }

    fun resize(width: Int, height: Int) {
        if (width == canvasWidth && height == canvasHeight) return
        canvasWidth = width
        canvasHeight = height
        // 画布尺寸变了 → 自适应字号可能变化：重算字号，并失效所有「依赖字号」的缓存
        // （文字宽度是按旧字号测的、按色 Paint 的 textSize 也是旧的）。
        applyTextMetrics()
        applyAllocatorLayout()
        reset()
    }

    /**
     * 依据当前配置与画布尺寸重算字号 / 描边 / 基线，并失效依赖字号的缓存。
     *
     * 「画布」在 `DanmakuView` 里就是**视频画面矩形**（见 `DanmakuView.setContentRect`），
     * 所以竖屏下字号是按视频本身算的，而不是按铺满整屏的容器算的。
     *
     * @return 字号是否变化（调用方据此决定要不要重置轨道落点）
     */
    private fun applyTextMetrics(): Boolean {
        val newTextSizePx = computeTextSizePx()
        // 描边宽度与字号**同比**（而不是固定的 dp）：字号被自适应放大/缩小后，
        // 黑边与字形的比例保持不变 —— 否则小画面上黑边会把字糊成一团，
        // 大屏上又细得几乎看不见。参考点：字号 = 16sp 时描边 = strokeWidthDp。
        val newStrokeWidthPx = config.strokeWidthDp * newTextSizePx / REFERENCE_TEXT_SIZE_SP
        val newStrokeLayerAlpha = computeStrokeLayerAlpha(config.strokeWidthDp)
        val hasEdgeEffect = newStrokeWidthPx > 0f
        val newShadowRadiusPx = if (hasEdgeEffect) newTextSizePx * SHADOW_RADIUS_RATIO else 0f
        val newShadowDxPx = if (hasEdgeEffect) newTextSizePx * SHADOW_DX_RATIO else 0f
        val newShadowDyPx = if (hasEdgeEffect) newTextSizePx * SHADOW_DY_RATIO else 0f

        val textSizeChanged = newTextSizePx != textSizePx
        val strokeChanged = newStrokeWidthPx != strokeWidthPx ||
            newStrokeLayerAlpha != strokeLayerAlpha ||
            newShadowRadiusPx != shadowRadiusPx
        textSizePx = newTextSizePx
        strokeWidthPx = newStrokeWidthPx
        strokeLayerAlpha = newStrokeLayerAlpha
        shadowRadiusPx = newShadowRadiusPx
        shadowDxPx = newShadowDxPx
        shadowDyPx = newShadowDyPx

        measurePaint.textSize = textSizePx
        strokePaint.textSize = textSizePx
        strokePaint.strokeWidth = strokeWidthPx
        shadowPaint.textSize = textSizePx
        if (shadowRadiusPx > 0f) {
            shadowPaint.setShadowLayer(
                shadowRadiusPx,
                shadowDxPx,
                shadowDyPx,
                DanmakuColor.withAlpha(STROKE_RGB, SHADOW_ALPHA),
            )
        } else {
            shadowPaint.clearShadowLayer()
        }
        val metrics = measurePaint.fontMetrics
        cachedAscent = metrics.ascent
        cachedDescent = metrics.descent
        baselineOffset = -cachedAscent
        lineHeightPx = cachedDescent - cachedAscent

        if (textSizeChanged) {
            // 字号进了这两份缓存：文字宽度缓存与按色 Paint 缓存
            for (item in timeline.items) item.textWidth = 0f
            fillPaints.clear()
        }
        if (textSizeChanged || strokeChanged) {
            // 文字位图是按旧字号 / 旧描边光栅化的
            glyphCache.clear()
            glyphCacheBytes = 0
        }
        return textSizeChanged
    }

    /**
     * 计算最终字号（px）= **画面短边 × 比例 × 用户字号滑杆**。
     *
     * ```
     * 字号 = 画面短边 × (25 / 540) × textScale × (textSizeSp / 16)
     * ```
     *
     * ### 为什么是「比例 × 滑杆」而不是「滑杆夹在某个区间里」
     * 早年的写法是 `clamp(画高 × 3.8%, 逻辑字号, 逻辑字号 × 2)` —— 目标值一旦落在区间外，
     * 滑杆在那一段就**完全失效**：竖屏下 50% 与 100% 算出来是同一个字号，
     * 拖到 200% 又突然跳到两倍大。改成乘法后，滑杆在**任何屏幕、任何方向上都是线性的**：
     * 50% 就是一半，200% 就是两倍。
     *
     * ### 为什么按短边
     * - 横屏全屏 / 平板：短边是画面高度；
     * - 竖屏下的 16:9 视频：短边是那条窄窄的视频高度 —— 字号跟着视频一起变小，
     *   才不会出现「一条弹幕占掉半个画面」；
     * - 竖版视频（9:16）：短边是宽度，按高度算会把字撑得过大。
     *
     * 上下限（[MIN_FONT_RATIO] / [MAX_FONT_RATIO]）只是脏数据兜底：
     * 滑杆 50%~200% 对应 2.25%~9%，落在区间之内，正常使用中永远碰不到。
     */
    private fun computeTextSizePx(): Float {
        val shortSide = if (canvasWidth > 0 && canvasHeight > 0) {
            minOf(canvasWidth, canvasHeight)
        } else {
            canvasHeight
        }
        val logical = config.textSizeSp * config.textScale * density
        if (shortSide <= 0) return logical
        val scaled = shortSide * ADAPTIVE_FONT_RATIO * config.textScale *
            (config.textSizeSp / REFERENCE_TEXT_SIZE_SP)
        return scaled.coerceIn(shortSide * MIN_FONT_RATIO, shortSide * MAX_FONT_RATIO)
    }

    /**
     * 把配置里的布局参数推给轨道分配器。
     *
     * @return 轨道数组是否被重建（= 轨道数变了）。调用方据此决定要不要 `reset()`。
     */
    private fun applyAllocatorLayout(): Boolean {
        val speed = if (config.scrollDurationSeconds > 0f) {
            canvasWidth / config.scrollDurationSeconds
        } else {
            0f
        }
        // 同轨道最小水平留白：按字号比例换算为时间间隔，防止前后两条弹幕零间距黏在一起
        val horizontalGapMs = if (speed > 0f) {
            (config.horizontalGapPx(textSizePx) / speed * 1000f).toLong()
        } else {
            0L
        }
        val effectiveMinGapMs = maxOf(config.minGapMs, horizontalGapMs)
        // 喂给分配器的是**显示区域高度**而不是画布高度：轨道只在区域内排，
        // 区域之外（画面下半部）自然就不会出现任何弹幕（P9 显示区域设置）。
        return allocator.updateLayout(
            widthPx = canvasWidth,
            heightPx = config.displayAreaHeightPx(canvasHeight).toInt(),
            trackHeightPx = config.trackHeightPx(textSizePx, lineHeightPx),
            speedPxPerSecond = speed,
            fixedDurationMs = config.fixedDurationMs,
            minGapMs = effectiveMinGapMs,
            topPaddingPx = config.topPaddingPx(textSizePx),
        )
    }

    // ── 时间轴 / 偏移 ─────────────────────────────────────────────

    fun setTimeline(timeline: DanmakuTimeline) {
        this.timeline = timeline
        reset()
    }

    /** 时轴偏移调整后必须重置，否则活跃弹幕会带着旧时轴继续飘。 */
    fun setOffset(offsetMs: Long) {
        if (this.offsetMs == offsetMs) return
        this.offsetMs = offsetMs
        reset()
    }

    val currentOffsetMs: Long get() = offsetMs

    /**
     * 清空活跃弹幕并重定位游标。seek / 旋屏 / 时间轴或偏移变更后调用（文档 §8.6）。
     */
    fun reset() {
        clearActive()
        allocator.reset()
        cursor = 0
        lastPositionMs = UNSET
        lastFrameHasActiveScroll = false
        lastFrameNextEventTimeMs = Long.MAX_VALUE
        plannedIdleUntilMs = UNSET
    }

    // ── 渲染主流程 ────────────────────────────────────────────────

    /**
     * 渲染一帧。[positionMs] 必须直接来自 `PlayerClock.positionMs`，不可自行推算。
     */
    fun renderFrame(canvas: Canvas, positionMs: Long) {
        if (!config.enabled || timeline.isEmpty || canvasWidth <= 0 || canvasHeight <= 0) {
            clearActive()
            cursor = 0
            lastPositionMs = positionMs
            lastFrameHasActiveScroll = false
            lastFrameNextEventTimeMs = Long.MAX_VALUE
            plannedIdleUntilMs = UNSET
            return
        }

        val now = positionMs - offsetMs

        // 位置跳变（seek / 播放器重建）或非计划内的长时间无帧（>1s）时重置游标与活跃集合（§8.6 / §12.2）
        if (DanmakuFrameScheduler.shouldResetForDrift(
                nowMs = now,
                lastPositionMs = lastPositionMs,
                plannedIdleUntilMs = plannedIdleUntilMs,
                backwardToleranceMs = BACKWARD_TOLERANCE_MS,
                driftResetMs = DRIFT_RESET_MS,
            )
        ) {
            resetCursorAt(now)
        }
        plannedIdleUntilMs = UNSET

        val items = timeline.items

        // 2 + 3. 游标单向前进，激活新增弹幕并分配轨道
        while (cursor < items.size && items[cursor].timeMs <= now) {
            activate(items[cursor])
            cursor++
        }

        // 4 + 5. 回收已离屏的，剩下的位置在 draw 里按播放位置直接算
        var i = 0
        while (i < activeCount) {
            val a = pool[i]
            if (now - a.startMs >= a.lifeMs) recycle(i) else i++
        }

        // 6. 绘制：先描边后填充，同时记录活跃滚动态与下一个固定弹幕过期时间点供帧调度使用
        var hasScroll = false
        var earliestFixedExpiry = Long.MAX_VALUE
        for (k in 0 until activeCount) {
            val active = pool[k]
            if (active.mode == DanmakuMode.SCROLL) {
                hasScroll = true
            } else {
                val expiry = active.startMs + active.lifeMs
                if (expiry < earliestFixedExpiry) earliestFixedExpiry = expiry
            }
            drawOne(canvas, active, now)
        }

        lastFrameHasActiveScroll = hasScroll
        val nextArrival = if (cursor < items.size) items[cursor].timeMs else Long.MAX_VALUE
        lastFrameNextEventTimeMs = minOf(earliestFixedExpiry, nextArrival)
        lastPositionMs = now
    }

    /**
     * 重定位游标：把游标退回到「可能仍在屏幕上」的最早条目，让随后的一帧统一激活。
     * 用二分查找而非从头线性扫描，避免长视频上 seek 时扫过上万个条目。
     */
    private fun resetCursorAt(now: Long) {
        clearActive()
        allocator.reset()
        val items = timeline.items
        cursor = lowerBound(items, now - MAX_LOOKBACK_MS)
    }

    private fun activate(item: DanmakuItem) {
        // 铁律 2：文字宽度只测一次，结果缓存回 DanmakuItem
        if (item.textWidth <= 0f) {
            item.textWidth = measurePaint.measureText(item.text)
            if (item.textWidth <= 0f) item.textWidth = 1f
        }
        val width = item.textWidth

        val track = when (item.mode) {
            DanmakuMode.SCROLL -> allocator.allocateScroll(item.timeMs, width)
            DanmakuMode.TOP, DanmakuMode.BOTTOM -> allocator.allocateFixed(item.mode, item.timeMs)
        } ?: return   // 无可用轨道 → 直接丢弃（文档 §8.4）

        val active = obtain()
        active.item = item
        active.track = track
        // 以时间轴上的计划时间作为起点，而不是当前帧时间 —— 这样帧抖动不会让弹幕「晚出场」
        active.startMs = item.timeMs
        active.width = width
        active.mode = item.mode
        // 速度在此刻锁定：之后拖速度滑杆不影响这一条
        active.speed = allocator.speed
        active.lifeMs = when (item.mode) {
            DanmakuMode.SCROLL -> allocator.leaveDurationMs(width, active.speed)
            DanmakuMode.TOP, DanmakuMode.BOTTOM -> allocator.fixedDuration
        }
    }

    private fun drawOne(canvas: Canvas, active: Active, now: Long) {
        val item = active.item ?: return
        val elapsedMs = now - active.startMs

        val x = when (active.mode) {
            DanmakuMode.SCROLL -> canvasWidth - active.speed * elapsedMs / 1000f
            DanmakuMode.TOP, DanmakuMode.BOTTOM -> (canvasWidth - active.width) / 2f
        }
        val top = when (active.mode) {
            DanmakuMode.SCROLL, DanmakuMode.TOP -> allocator.trackTop(active.track)
            DanmakuMode.BOTTOM -> allocator.trackBottom(active.track) - allocator.trackHeight
        }
        val baseline = top + baselineOffset

        // 文字先在位图里按「不透明的黑边 + 原色填充」合成好，再整体乘上用户透明度贴上去。
        // 详见 [Glyph]：这样字形内部任何重叠都只合成一次，低透明度下不会出现笔画接缝。
        val glyph = obtainGlyph(item)
        canvas.drawBitmap(glyph.bitmap, x + glyph.offsetX, baseline + glyph.offsetY, bitmapPaint)
    }

    /**
     * 取（或光栅化）一条弹幕的文字位图。
     *
     * 命中缓存时**零分配**（`HashMap.get` 不建对象）；未命中才光栅化 —— 那是这条弹幕
     * 第一次出现在屏幕上的那一帧，之后一路复用。
     */
    private fun obtainGlyph(item: DanmakuItem): Glyph {
        val cached = glyphCache[item.text]
        if (cached != null &&
            cached.color == item.color &&
            cached.textSizePx == textSizePx &&
            cached.strokeWidthPx == strokeWidthPx &&
            cached.strokeLayerAlpha == strokeLayerAlpha
        ) {
            return cached
        }

        val glyph = rasterize(item.text, item.color, item.textWidth)
        val previous = glyphCache.put(item.text, glyph)
        if (previous != null) glyphCacheBytes -= previous.byteCount
        glyphCacheBytes += glyph.byteCount
        // accessOrder = true → 迭代器的第一个元素就是最久没被用过的那个
        while (glyphCacheBytes > MAX_GLYPH_CACHE_BYTES && glyphCache.size > 1) {
            val eldest = glyphCache.entries.first()
            glyphCacheBytes -= eldest.value.byteCount
            glyphCache.remove(eldest.key)
        }
        return glyph
    }

    /**
     * 把一条弹幕画进一张 ARGB_8888 位图。
     *
     * 位图内**不带用户透明度**（描边纯黑、填充纯色），透明度在贴图阶段统一乘 ——
     * 这样半透明叠半透明导致的「笔画拼接缝」就不存在了。
     */
    private fun rasterize(text: String, color: Int, textWidth: Float): Glyph {
        val ascent: Float
        val descent: Float
        if (cachedAscent == 0f && cachedDescent == 0f) {
            val metrics = measurePaint.fontMetrics
            ascent = metrics.ascent
            descent = metrics.descent
        } else {
            ascent = cachedAscent
            descent = cachedDescent
        }
        // 描边沿字形轮廓居中向外扩半个线宽；柔影向外扩 blur + offset；两者取大再留 2px 给抗锯齿
        val strokeHalf = ceil(strokeWidthPx / 2f).toInt()
        val shadowExtent = if (shadowRadiusPx > 0f) {
            ceil(shadowRadiusPx + max(abs(shadowDxPx), abs(shadowDyPx))).toInt()
        } else {
            0
        }
        val pad = max(strokeHalf, shadowExtent) + GLYPH_PADDING_PX
        val width = max(1, ceil(textWidth).toInt() + pad * 2)
        val height = max(1, ceil(descent - ascent).toInt() + pad * 2)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val baseline = pad - ascent
        val fillPaint = paintFor(color)
        rasterCanvas.setBitmap(bitmap)
        try {
            // 柔光投影 + 均匀半透明圆角细描边（拖到 0 就是「实心」，只画填充层）
            if (strokeWidthPx > 0f) {
                if (shadowRadiusPx > 0f) {
                    shadowPaint.color = fillPaint.color
                    rasterCanvas.drawText(text, pad.toFloat(), baseline, shadowPaint)
                }
                val layer = rasterCanvas.saveLayerAlpha(
                    0f,
                    0f,
                    width.toFloat(),
                    height.toFloat(),
                    strokeLayerAlpha,
                )
                rasterCanvas.drawText(text, pad.toFloat(), baseline, strokePaint)
                rasterCanvas.restoreToCount(layer)
            }
            rasterCanvas.drawText(text, pad.toFloat(), baseline, fillPaint)
        } finally {
            rasterCanvas.setBitmap(null)
        }
        bitmap.prepareToDraw()
        return Glyph(
            bitmap = bitmap,
            color = color,
            textSizePx = textSizePx,
            strokeWidthPx = strokeWidthPx,
            strokeLayerAlpha = strokeLayerAlpha,
            offsetX = -pad.toFloat(),
            // 位图顶边 = baseline - (pad - ascent)
            offsetY = ascent - pad,
        )
    }

    private fun paintFor(color: Int): Paint {
        val cached = fillPaints.get(color)
        if (cached != null) return cached
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        paint.typeface = typeface
        paint.textSize = textSizePx
        paint.style = Paint.Style.FILL
        // ★ 颜色与透明度**必须一次合成**：`Paint.color` 是 32 位整体赋值，
        // 拆成「先 paint.alpha = … 再 paint.color = …」会把 alpha 覆盖成 0 ——
        // 弹幕数据里的颜色高 8 位恒为 0（见 DanmakuColor / 文档 §17.3）。
        // 这里固定填不透明：用户透明度由 [bitmapPaint] 在贴图时整体乘。
        paint.color = DanmakuColor.withAlpha(color, 255)
        fillPaints.put(color, paint)
        return paint
    }

    // ── 对象池（铁律 1：帧内零分配）────────────────────────────────

    private fun obtain(): Active {
        if (activeCount == pool.size) pool.add(Active())
        return pool[activeCount++]
    }

    private fun recycle(index: Int) {
        val last = activeCount - 1
        val removed = pool[index]
        if (index != last) {
            pool[index] = pool[last]
            pool[last] = removed
        }
        removed.item = null
        activeCount--
    }

    private fun clearActive() {
        for (i in 0 until activeCount) pool[i].item = null
        activeCount = 0
    }

    private companion object {
        const val UNSET = Long.MIN_VALUE

        /** 位置回退容差：播放器偶发回退 1~2ms 不应触发重置 */
        const val BACKWARD_TOLERANCE_MS = 50L

        /** 单帧间隔超过此值视为停滞（掉帧 / 后台恢复），重置游标 */
        const val DRIFT_RESET_MS = 1_000L

        /**
         * seek 后向前回看的时间窗口，必须覆盖**最长的弹幕生命周期**，否则 seek 回来会漏掉仍在屏上的长弹幕。
         *
         * 生命周期 `tLeave = (W + w) / v`，而 `v = W / scrollDuration`，
         * 于是 `tLeave = scrollDuration × (1 + w / W)`：
         * 滚动时长上限 12s（P2 速度设置），一条 3 倍屏宽的长弹幕就是 `12 × 4 = 48s`。
         * 因此取 60s 兜住 —— 代价只是 seek 那一帧多激活几条已经过期的弹幕，随即被回收。
         */
        const val MAX_LOOKBACK_MS = 60_000L

        const val INITIAL_POOL_SIZE = 256

        /** 经典 B 站弹幕基准画幅短边（540p）。 */
        const val REFERENCE_CANVAS_SHORT_SIDE_PX = 540f

        /**
         * 默认字号 = 画面**短边** × (25 / 540) ≈ 4.63%，按 B 站 540p 下 25px 字号等比自适应。
         * 画布 = 视频画面矩形，见 [computeTextSizePx]。
         */
        const val ADAPTIVE_FONT_RATIO =
            DanmakuConfig.REFERENCE_TEXT_SIZE_PX / REFERENCE_CANVAS_SHORT_SIDE_PX

        /**
         * 字号下限：画面短边的 1.5%。
         *
         * 只是脏数据兜底 —— 字号滑杆 50% 对应 2.25%，正常使用时碰不到这条线。
         */
        const val MIN_FONT_RATIO = 0.015f

        /**
         * 字号上限：画面短边的 12%。
         *
         * 同上，滑杆 200% 对应 9%，离这条线还很远；它的作用是防止异常配置把字撑到半屏。
         */
        const val MAX_FONT_RATIO = 0.12f

        /**
         * 字号与描边的换算基准：`textSizeSp = 16` 时描边宽度 = `strokeWidthDp`。
         *
         * 与 `DanmakuConfig.textSizeSp` 的默认值保持一致（改一处必须改两处）。
         */
        const val REFERENCE_TEXT_SIZE_SP = 16f

        /** 文字位图四周留的抗锯齿余量（px），描边自身的半个线宽另算。 */
        const val GLYPH_PADDING_PX = 2

        /**
         * 文字位图缓存的内存上限（字节）。
         *
         * 一条 20 字、字号 48px 的弹幕约 270 KB，8 MB 大约能存 30 条 ——
         * 屏幕上的同屏弹幕通常也就十几二十条，够用；超出后按 LRU 淘汰。
         */
        const val MAX_GLYPH_CACHE_BYTES = 8 * 1024 * 1024

        /** 描边色（RGB）：黑 */
        const val STROKE_RGB = 0x000000

        /** 柔光投影参数（按字号等比缩放）：提供 B 站同款柔和立体感与亮底可读性。 */
        const val SHADOW_RADIUS_RATIO = 0.055f
        const val SHADOW_DX_RATIO = 0.015f
        const val SHADOW_DY_RATIO = 0.025f
        const val SHADOW_ALPHA = 185

        /**
         * 描边图层不透明度随描边宽度平滑过渡：
         * - 默认细边（≤ 0.6dp）用约 69% 黑，轻盈不糊字；
         * - 拉宽到重墨（≥ 2.0dp）逐渐趋近实黑（96%），保留高对比兜底能力。
         */
        const val DEFAULT_STROKE_ALPHA_START_DP = 0.6f
        const val HEAVY_STROKE_ALPHA_END_DP = 2.0f
        const val MIN_STROKE_LAYER_ALPHA = 175
        const val MAX_STROKE_LAYER_ALPHA = 245

        /** 中等偏粗字重（Medium-SemiBold），兼顾清晰骨感与轻盈观感。 */
        const val FONT_WEIGHT_MEDIUM_SEMIBOLD = 550

        fun computeStrokeLayerAlpha(strokeWidthDp: Float): Int {
            if (strokeWidthDp <= 0f) return 0
            val t = ((strokeWidthDp - DEFAULT_STROKE_ALPHA_START_DP) /
                (HEAVY_STROKE_ALPHA_END_DP - DEFAULT_STROKE_ALPHA_START_DP)).coerceIn(0f, 1f)
            return (MIN_STROKE_LAYER_ALPHA + t * (MAX_STROKE_LAYER_ALPHA - MIN_STROKE_LAYER_ALPHA))
                .toInt()
        }

        fun createDanmakuTypeface(): Typeface =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(Typeface.SANS_SERIF, FONT_WEIGHT_MEDIUM_SEMIBOLD, false)
            } else {
                Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }

        /** 二分查找第一个 `timeMs >= target` 的下标 */
        fun lowerBound(items: List<DanmakuItem>, target: Long): Int {
            var lo = 0
            var hi = items.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (items[mid].timeMs < target) lo = mid + 1 else hi = mid
            }
            return lo
        }
    }
}
