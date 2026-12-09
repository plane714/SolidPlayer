package com.solidplayer.core.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import io.github.peerless2012.ass.AssRender
import io.github.peerless2012.ass.AssTex
import io.github.peerless2012.ass.AssTexType
import io.github.peerless2012.ass.media.AssHandler
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** ASS 字幕绘制缩放比例。 */
internal data class AssDrawScale(
    val scaleX: Float,
    val scaleY: Float,
) {
    val isIdentity: Boolean get() = scaleX == 1f && scaleY == 1f
}

/**
 * ASS 字幕渲染所需的纯数学转换逻辑（纯 JVM 可测）。
 */
internal object AssRenderMath {

    /**
     * 将 libass 输出的 `0xRRGGBBAA`（Alpha 反转：`0` 为不透明、`255` 为全透明）
     * 转为 Android `Canvas`/`Paint` 使用的 `0xAARRGGBB`。
     */
    fun assColorToAndroidArgb(assColor: Int): Int {
        val r = (assColor ushr 24) and 0xFF
        val g = (assColor ushr 16) and 0xFF
        val b = (assColor ushr 8) and 0xFF
        val a = (255 - assColor) and 0xFF
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * 计算将 `frameRenderWidth × frameRenderHeight` 帧绘制到 `viewWidth × viewHeight` 视图上的缩放比例。
     * 任一维度非正数时安全回退为 `1f`。
     */
    fun computeDrawScale(
        viewWidth: Int,
        viewHeight: Int,
        frameRenderWidth: Int,
        frameRenderHeight: Int,
    ): AssDrawScale {
        val scaleX = if (viewWidth > 0 && frameRenderWidth > 0) {
            viewWidth.toFloat() / frameRenderWidth
        } else {
            1f
        }
        val scaleY = if (viewHeight > 0 && frameRenderHeight > 0) {
            viewHeight.toFloat() / frameRenderHeight
        } else {
            1f
        }
        return AssDrawScale(scaleX = scaleX, scaleY = scaleY)
    }
}

/** 单次 ASS 渲染请求（时间戳 + 目标渲染尺寸）。 */
internal data class AssRenderRequest(
    val timeUs: Long,
    val renderWidth: Int,
    val renderHeight: Int,
)

/**
 * 记录上一次传入 `AssRender.setFrameSize(w, h)` 的渲染对象与尺寸，
 * 避免播放期间每帧重复跨 JNI 调用 `setFrameSize`（纯 JVM 可测）。
 */
internal class AssFrameSizeTracker {

    private var lastRenderRef: Any? = null
    private var lastWidth: Int = 0
    private var lastHeight: Int = 0

    fun needsUpdate(render: Any, width: Int, height: Int): Boolean =
        render !== lastRenderRef || width != lastWidth || height != lastHeight

    fun markUpdated(render: Any, width: Int, height: Int) {
        lastRenderRef = render
        lastWidth = width
        lastHeight = height
    }

    fun reset() {
        lastRenderRef = null
        lastWidth = 0
        lastHeight = 0
    }
}

/**
 * 「只保留最新请求」的线程安全合并邮箱（纯 JVM 可测）。
 *
 * 旋转屏幕或暂停态连续拖动进度条时，布局/时间回调可能在后台渲染尚未完成前连续到达；
 * 本邮箱保证不丢弃最后一次请求的尺寸与时间戳，同时把积压中间帧合并为最新一帧。
 */
internal class AssLatestRenderMailbox {

    private val lock = Any()
    private var running = false
    private var closed = false
    private var pending: AssRenderRequest? = null

    /**
     * 入队最新请求。返回 `true` 表示当前无工作线程正在消费，调用方需要启动一次消费循环；
     * 返回 `false` 表示已关闭或已有消费循环运行中（本次请求已覆盖 `pending`，稍后会被消费）。
     */
    fun enqueue(request: AssRenderRequest): Boolean = synchronized(lock) {
        if (closed) return false
        pending = request
        if (running) return false
        running = true
        true
    }

    /** 取出待处理的最新请求；若队列已空或已关闭则结束本轮消费并返回 `null`。 */
    fun pollNextOrFinish(): AssRenderRequest? = synchronized(lock) {
        if (closed) {
            pending = null
            running = false
            return null
        }
        val next = pending
        if (next != null) {
            pending = null
            next
        } else {
            running = false
            null
        }
    }

    /** 清空尚未执行的挂起请求。 */
    fun clearPending() = synchronized(lock) {
        pending = null
    }

    /** 关闭邮箱并清空挂起请求，后续 [enqueue] 一律返回 `false`。 */
    fun close() = synchronized(lock) {
        closed = true
        pending = null
    }
}

/**
 * 自定义 libass Canvas 叠加层视图，替代 `ass-media` 内置的 `AssSubtitleView`。
 *
 * 解决原生 `AssSubtitleCanvasView` 的两处缺陷：
 * 1. `onSizeChanged` 只更新 `renderSize` 并调用 `setFrameSize`，**不触发重绘**，且不记录已缓存帧
 *    渲染时使用的尺寸；导致暂停态竖屏切横屏后，仍按旧竖屏坐标以 `1:1` 绘制直到恢复播放。
 * 2. 内置 `AssExecutor` 在 `executorBusy == true` 时直接丢弃请求，多轮布局或快速 seek 可能丢失终态。
 */
@OptIn(UnstableApi::class)
internal class AssSubtitleOverlayView(
    context: Context,
    private val assHandler: AssHandler,
    private val currentPositionUs: () -> Long,
) : View(context) {

    private class DisplayedAssFrame(
        val images: Array<AssTex>,
        val renderWidth: Int,
        val renderHeight: Int,
    )

    private class RenderSession(
        val executor: ExecutorService,
        val mailbox: AssLatestRenderMailbox,
        val frameSizeTracker: AssFrameSizeTracker = AssFrameSizeTracker(),
    ) {
        fun shutdown() {
            mailbox.close()
            frameSizeTracker.reset()
            executor.shutdown()
        }
    }

    private val paint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_OVER)
    }

    /** `onDraw` 内复用的目标矩形，避免渲染循环分配对象。 */
    private val dstRect = RectF()

    @Volatile
    private var overlayVisible: Boolean = (visibility == VISIBLE)

    @Volatile
    private var targetRenderSize: Size = Size.ZERO

    @Volatile
    private var activeRender: AssRender? = null

    @Volatile
    private var renderSession: RenderSession? = null

    @Volatile
    private var displayedFrame: DisplayedAssFrame? = null

    private val invalidateRunnable = Runnable {
        if (isAttachedToWindow) invalidate()
    }

    private val refreshRunnable = Runnable {
        if (isAttachedToWindow) requestRefresh()
    }

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
    }

    override fun setVisibility(visibility: Int) {
        val wasVisible = this.visibility == VISIBLE
        super.setVisibility(visibility)
        val nowVisible = visibility == VISIBLE
        overlayVisible = nowVisible
        if (!nowVisible) {
            renderSession?.mailbox?.clearPending()
        } else if (!wasVisible && isAttachedToWindow) {
            requestRefresh()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        overlayVisible = (visibility == VISIBLE)
        val session = RenderSession(
            executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "AssOverlayWorker").apply { isDaemon = true }
            },
            mailbox = AssLatestRenderMailbox(),
        )
        renderSession = session
        activeRender = assHandler.render

        assHandler.renderCallback = { newRender ->
            activeRender = newRender
            if (newRender == null) {
                renderSession?.mailbox?.clearPending()
                if (displayedFrame != null) {
                    displayedFrame = null
                    post(invalidateRunnable)
                }
            } else {
                // renderCallback 可能在 ExoPlayer 加载线程回调；切回主线程读取 currentPositionUs。
                post(refreshRunnable)
            }
        }
        assHandler.videoTimeCallback = { timeUs ->
            onVideoTime(timeUs)
        }

        if (width > 0 && height > 0) {
            targetRenderSize = assHandler.computeRenderSize(width, height)
            assHandler.onSurfaceSizeChanged(width, height)
            requestRefresh()
        }
    }

    override fun onDetachedFromWindow() {
        assHandler.videoTimeCallback = null
        assHandler.renderCallback = null
        renderSession?.shutdown()
        renderSession = null
        activeRender = null
        displayedFrame = null
        removeCallbacks(invalidateRunnable)
        removeCallbacks(refreshRunnable)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        targetRenderSize = assHandler.computeRenderSize(w, h)
        assHandler.onSurfaceSizeChanged(w, h)
        requestRefresh()
    }

    private fun requestRefresh() {
        if (!overlayVisible) return
        if ((activeRender ?: assHandler.render) == null || assHandler.track == null) return
        val size = targetRenderSize
        if (size.width <= 0 || size.height <= 0) return
        enqueueRender(AssRenderRequest(currentPositionUs(), size.width, size.height))
    }

    private fun onVideoTime(timeUs: Long) {
        // 叠加层不可见或当前无活跃 ASS 轨道时立即短路，零分配零唤醒工作线程
        if (!overlayVisible) return
        if ((activeRender ?: assHandler.render) == null || assHandler.track == null) return
        val size = targetRenderSize
        if (size.width <= 0 || size.height <= 0) return
        enqueueRender(AssRenderRequest(timeUs, size.width, size.height))
    }

    private fun enqueueRender(request: AssRenderRequest) {
        val session = renderSession ?: return
        if (!session.mailbox.enqueue(request)) return
        try {
            session.executor.execute { drainRenderLoop(session) }
        } catch (_: RejectedExecutionException) {
            session.mailbox.close()
        }
    }

    private fun drainRenderLoop(session: RenderSession) {
        while (true) {
            val request = session.mailbox.pollNextOrFinish() ?: return
            val render = activeRender ?: assHandler.render ?: continue
            // 字幕暂时关闭或叠加层隐藏时不触发渲染，避免抹掉恢复前或同时间戳下已有的有效状态。
            if (!overlayVisible || assHandler.track == null) continue

            val frame = try {
                if (session.frameSizeTracker.needsUpdate(render, request.renderWidth, request.renderHeight)) {
                    render.setFrameSize(request.renderWidth, request.renderHeight)
                    session.frameSizeTracker.markUpdated(render, request.renderWidth, request.renderHeight)
                }
                render.renderFrame(
                    request.timeUs / 1000L,
                    AssTexType.BITMAP_ALPHA,
                    assHandler.videoColorSpace,
                )
            } catch (_: Exception) {
                session.frameSizeTracker.reset()
                null
            }

            if (renderSession !== session) return

            if (frame == null) {
                if (displayedFrame != null) {
                    displayedFrame = null
                    post(invalidateRunnable)
                }
                continue
            }

            // changed == 0 时 images 可能为 null，绝不能覆盖当前已显示的帧。
            if (frame.changed == 0) continue

            val images = frame.images
            if (images == null || images.isEmpty()) {
                if (displayedFrame != null) {
                    displayedFrame = null
                    post(invalidateRunnable)
                }
                continue
            }

            for (tex in images) {
                tex.bitmap?.prepareToDraw()
            }
            displayedFrame = DisplayedAssFrame(
                images = images,
                renderWidth = request.renderWidth,
                renderHeight = request.renderHeight,
            )
            post(invalidateRunnable)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val snapshot = displayedFrame ?: return
        val scale = AssRenderMath.computeDrawScale(
            viewWidth = width,
            viewHeight = height,
            frameRenderWidth = snapshot.renderWidth,
            frameRenderHeight = snapshot.renderHeight,
        )
        for (tex in snapshot.images) {
            val bitmap = tex.bitmap ?: continue
            if (bitmap.isRecycled) continue
            paint.color = AssRenderMath.assColorToAndroidArgb(tex.color)
            if (scale.isIdentity) {
                paint.isFilterBitmap = false
                canvas.drawBitmap(bitmap, tex.x.toFloat(), tex.y.toFloat(), paint)
            } else {
                paint.isFilterBitmap = true
                dstRect.set(
                    tex.x * scale.scaleX,
                    tex.y * scale.scaleY,
                    (tex.x + bitmap.width) * scale.scaleX,
                    (tex.y + bitmap.height) * scale.scaleY,
                )
                canvas.drawBitmap(bitmap, null, dstRect, paint)
            }
        }
    }
}
