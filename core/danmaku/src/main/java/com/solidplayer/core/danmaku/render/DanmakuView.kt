package com.solidplayer.core.danmaku.render

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View

/**
 * 弹幕渲染宿主 View。
 *
 * **与文档 §3.3 / §8.5 的差异（P0 取舍，需确认）**：
 * 文档写的是 `DanmakuSurfaceView`（SurfaceView + 硬件加速 Canvas）。
 * 但本项目播放器用 Media3 的 `PlayerView`，其视频输出走的也是 SurfaceView，
 * 两个 SurfaceView 叠加要额外处理 `setZOrderMediaOverlay` / 透明挖洞，在 P0 属于纯风险无收益。
 * 这里改用**普通 View + 硬件加速 Canvas**：普通 SurfaceView 默认位于宿主窗口之下，
 * 因此本 View 天然绘制在视频画面之上，且 `onDraw` 的 Canvas 本身就是硬件加速的。
 *
 * 结论：只有将来弹幕密度高到 CPU 绘制成为瓶颈时，才需要换成 SurfaceView / GLES 方案。
 *
 * 帧驱动用 `Choreographer`（与系统 vsync 对齐），位置一律取自 `PlayerClock`，
 * **不自建计时器**（文档 §8.3）。
 */
class DanmakuView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    internal val renderer = DanmakuRenderer()

    private var positionProvider: (() -> Long)? = null
    private var running = false
    private val choreographer: Choreographer = Choreographer.getInstance()

    /**
     * 视频画面在本 View 内的矩形（px）。
     *
     * 宽高为 0 表示「还不知道视频画面在哪」—— 此时按整块 View 画（改动前的行为）。
     */
    private var contentLeft = 0
    private var contentTop = 0
    private var contentWidth = 0
    private var contentHeight = 0

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            // invalidate → 本帧的 onDraw 会在同一个 vsync 内执行
            invalidate()
            choreographer.postFrameCallback(this)
        }
    }

    init {
        // 弹幕层必须透出下层视频，因此不能有背景
        setBackgroundColor(0)
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
    }

    /** 绑定播放位置来源；传 `null` 表示暂停读取（此时不再绘制弹幕）。 */
    fun bindPositionProvider(provider: (() -> Long)?) {
        positionProvider = provider
    }

    /**
     * 把弹幕限制在**视频画面**的矩形内（本 View 坐标系）。
     *
     * ### 为什么需要它
     * 播放器按「等比适应」摆放画面：竖屏下一个 16:9 的视频只占屏幕中间一条，
     * 上下都是黑边；`DanmakuView` 却铺满整个容器，于是弹幕会飘到黑边上、
     * 字号也按整屏高度算（比视频本身还大）。
     *
     * 传入真实画面矩形后，本 View 做了三件事：
     * 1. 渲染器的画布尺寸 = 画面尺寸 —— 轨道数、滚动速度、**自适应字号**全部按视频算；
     * 2. 绘制前平移到画面左上角；
     * 3. 裁剪到画面之内 —— 正在入场的弹幕不会从黑边上冒出来。
     *
     * 由调用方（`PlayerScreen`）在视频 Surface 的布局变化时同步过来；
     * 宽高为 0 表示「回到铺满整块 View」。
     */
    fun setContentRect(left: Int, top: Int, right: Int, bottom: Int) {
        val width = (right - left).coerceAtLeast(0)
        val height = (bottom - top).coerceAtLeast(0)
        if (width == contentWidth && height == contentHeight &&
            left == contentLeft && top == contentTop
        ) {
            return
        }
        contentLeft = left
        contentTop = top
        contentWidth = width
        contentHeight = height
        if (width > 0 && height > 0) renderer.resize(width, height)
        invalidate()
    }

    fun start() {
        if (running) return
        running = true
        choreographer.postFrameCallback(frameCallback)
    }

    fun stop() {
        running = false
        choreographer.removeFrameCallback(frameCallback)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 已经知道视频画面在哪：画布尺寸由 setContentRect 说了算，本 View 的尺寸不参与
        if (contentWidth > 0 && contentHeight > 0) return
        renderer.resize(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val provider = positionProvider ?: return
        if (contentWidth > 0 && contentHeight > 0) {
            val saveCount = canvas.save()
            canvas.translate(contentLeft.toFloat(), contentTop.toFloat())
            canvas.clipRect(0f, 0f, contentWidth.toFloat(), contentHeight.toFloat())
            renderer.renderFrame(canvas, provider())
            canvas.restoreToCount(saveCount)
        } else {
            renderer.renderFrame(canvas, provider())
        }
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
