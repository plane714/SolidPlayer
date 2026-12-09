package com.solidplayer.core.danmaku.render

import android.content.Context
import android.graphics.Canvas
import android.os.Build
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View

/**
 * 弹幕渲染宿主 View。
 *
 * **与文档 §3.3 / §8.5 的差异（P0 取舍，需确认）**：
 * 文档写的是 `DanmakuSurfaceView`（SurfaceView + 硬件加速 Canvas）。
 * 但本项目播放器使用 Media3 Compose 的 `PlayerSurface(SURFACE_TYPE_SURFACE_VIEW)`，视频输出走的也是 SurfaceView，
 * 两个 SurfaceView 叠加要额外处理 `setZOrderMediaOverlay` / 透明挖洞，在 P0 属于纯风险无收益。
 * 这里改用**普通 View + 硬件加速 Canvas**：普通 SurfaceView 默认位于宿主窗口之下，
 * 因此本 View 天然绘制在视频画面之上，且 `onDraw` 的 Canvas 本身就是硬件加速的。
 *
 * 帧驱动采用**按需 VSync + 空档精确休眠 + 60fps 节流**（文档 §8.3）：
 * - 暂停、关闭弹幕、空时间轴或窗口不可见时彻底停止绘制循环，并将自身设为 `View.GONE`，释放 LTPO 高刷；
 * - 画面无滚动弹幕且下一条弹幕还在未来时，停止连续 VSync，改用 `postDelayed` 定时唤醒；
 * - 位置一律取自 `PlayerClock`，不自建计时器。
 */
class DanmakuView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    internal val renderer = DanmakuRenderer()

    private var positionProvider: (() -> Long)? = null
    private var isPlayingProvider: (() -> Boolean)? = null
    private var speedProvider: (() -> Float)? = null

    private var vsyncRunning = false
    private var wakeScheduled = false
    private var lastDrawFrameNanos = 0L
    private var requesting60Fps = false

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
            if (!vsyncRunning) return
            if (!DanmakuFrameScheduler.shouldDrawFrame(frameTimeNanos, lastDrawFrameNanos)) {
                choreographer.postFrameCallback(this)
                return
            }
            lastDrawFrameNanos = frameTimeNanos
            // 单次交由本帧 onDraw 结尾的 updateScheduleAfterDraw 决定是否继续挂下一帧
            vsyncRunning = false
            invalidate()
        }
    }

    private val wakeRunnable = Runnable {
        wakeScheduled = false
        if (!isAttachedToWindow || visibility != VISIBLE) return@Runnable
        lastDrawFrameNanos = 0L
        invalidate()
    }

    init {
        // 弹幕层必须透出下层视频，因此不能有背景
        setBackgroundColor(0)
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
    }

    /** 绑定播放时钟信号（位置 / 播放态 / 倍速）。 */
    fun bindClockProviders(
        position: (() -> Long)?,
        isPlaying: (() -> Boolean)? = null,
        speed: (() -> Float)? = null,
    ) {
        positionProvider = position
        isPlayingProvider = isPlaying
        speedProvider = speed
    }

    /** 绑定播放位置来源；传 `null` 表示暂停读取（此时不再绘制弹幕）。 */
    fun bindPositionProvider(provider: (() -> Long)?) {
        bindClockProviders(position = provider, isPlaying = null, speed = null)
    }

    /**
     * 设置弹幕的渲染矩形（本 View 坐标系）。
     *
     * ### 为什么需要它
     * - 竖屏下一个 16:9 的视频只占屏幕中间一条、上下都是黑边；此时传入视频画面矩形，
     *   弹幕的轨道数、滚动速度与自适应字号全部按视频算，不会飘进上下黑边；
     * - 横屏且左右存在黑边（如超宽屏播 16:9）时，调用方（`PlayerScreen`）会把横向放开到
     *   整屏宽度、纵向保持贴合画面，让弹幕顺畅滑过左右黑边，不再在画面边缘被一刀切。
     *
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
        if (visibility == VISIBLE) {
            requestRenderAndSync()
        }
    }

    fun start() {
        requestRenderAndSync()
    }

    fun stop() {
        vsyncRunning = false
        wakeScheduled = false
        lastDrawFrameNanos = 0L
        choreographer.removeFrameCallback(frameCallback)
        removeCallbacks(wakeRunnable)
        applyFrameRateHint(active60Fps = false)
    }

    /**
     * 同步可见性并请求一次渲染重算调度。
     *
     * 暂停态调参 / seek / 切集时会触发单次 `invalidate()` 绘制定格画面，并在 `onDraw` 结尾自动停机；
     * 关闭弹幕或空时间轴时立即停表并隐藏为 `View.GONE`，防止空白层维持 UI 窗口合成或拉高刷新率。
     */
    fun requestRenderAndSync() {
        vsyncRunning = false
        wakeScheduled = false
        lastDrawFrameNanos = 0L
        choreographer.removeFrameCallback(frameCallback)
        removeCallbacks(wakeRunnable)

        val shouldShow = renderer.isEnabled && renderer.hasTimeline && positionProvider != null
        if (!shouldShow) {
            stop()
            if (visibility != GONE) visibility = GONE
            return
        }

        if (visibility != VISIBLE) {
            // 由 VISIBLE 触发的布局/重绘会进入 onDraw -> updateScheduleAfterDraw
            visibility = VISIBLE
        } else if (isAttachedToWindow) {
            invalidate()
        }
    }

    /** 倍速切换（含长按 3x）时若正处于空档休眠或等待态，立即按新倍速重算唤醒时机。 */
    fun rescheduleIfSleeping() {
        if (wakeScheduled || (!vsyncRunning && isPlayingProvider?.invoke() == true)) {
            requestRenderAndSync()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // 已经知道视频画面在哪：画布尺寸由 setContentRect 说了算，本 View 的尺寸不参与
        if (contentWidth > 0 && contentHeight > 0) return
        renderer.resize(w, h)
        if (visibility == VISIBLE) {
            requestRenderAndSync()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestRenderAndSync()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) {
            stop()
        } else {
            requestRenderAndSync()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val provider = positionProvider ?: return
        val posMs = provider()
        if (contentWidth > 0 && contentHeight > 0) {
            val saveCount = canvas.save()
            canvas.translate(contentLeft.toFloat(), contentTop.toFloat())
            canvas.clipRect(0f, 0f, contentWidth.toFloat(), contentHeight.toFloat())
            renderer.renderFrame(canvas, posMs)
            canvas.restoreToCount(saveCount)
        } else {
            renderer.renderFrame(canvas, posMs)
        }
        updateScheduleAfterDraw(posMs)
    }

    private fun updateScheduleAfterDraw(posMs: Long) {
        val delayMs = renderer.nextScheduleDelayMs(
            positionMs = posMs,
            isPlaying = isPlayingProvider?.invoke() == true,
            speed = speedProvider?.invoke() ?: 1f,
        )
        when {
            delayMs == DanmakuFrameScheduler.SCHEDULE_STOP -> stop()
            delayMs == DanmakuFrameScheduler.SCHEDULE_NEXT_VSYNC -> {
                if (wakeScheduled) {
                    wakeScheduled = false
                    removeCallbacks(wakeRunnable)
                }
                if (!vsyncRunning && isAttachedToWindow && visibility == VISIBLE) {
                    vsyncRunning = true
                    choreographer.postFrameCallback(frameCallback)
                }
                applyFrameRateHint(active60Fps = true)
            }
            delayMs > 0L -> {
                vsyncRunning = false
                choreographer.removeFrameCallback(frameCallback)
                removeCallbacks(wakeRunnable)
                if (isAttachedToWindow && visibility == VISIBLE) {
                    wakeScheduled = true
                    postDelayed(wakeRunnable, delayMs)
                } else {
                    wakeScheduled = false
                }
                applyFrameRateHint(active60Fps = false)
            }
        }
    }

    private fun applyFrameRateHint(active60Fps: Boolean) {
        if (requesting60Fps == active60Fps) return
        requesting60Fps = active60Fps
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            requestedFrameRate = if (active60Fps) {
                60f
            } else {
                REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE
            }
        }
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }
}
