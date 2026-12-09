package com.solidplayer.core.danmaku.render

/**
 * 弹幕帧调度与休眠决策（纯 JVM 逻辑，零 Android 依赖）。
 *
 * 所有方法仅接收和返回基本类型，严格遵守渲染循环「零对象分配」红线（文档 §14）。
 */
internal object DanmakuFrameScheduler {

    /** 彻底停止 VSync 与定时唤醒（暂停 / 关闭弹幕 / 空时间轴 / 播完后无后续弹幕）。 */
    const val SCHEDULE_STOP = -1L

    /** 紧接着挂下一帧 Choreographer VSync。 */
    const val SCHEDULE_NEXT_VSYNC = 0L

    /**
     * 14ms 最小帧间隔：
     * - 60Hz 屏帧间隔约 16.67ms，允许 ±2ms 抖动仍稳跑满帧；
     * - 90/120Hz 高刷屏帧间隔 11.1ms/8.3ms，自动隔帧降至 ~45–60fps，省下一半重绘开销。
     */
    const val MIN_FRAME_INTERVAL_NANOS = 14_000_000L

    /** 距下一个弹幕事件超过该墙钟阈值时挂起连续 VSync，改用定时唤醒。 */
    const val SLEEP_THRESHOLD_MS = 40L

    /** 提前唤醒余量（约 1 帧 @ 60Hz），确保弹幕准时进入轨道不晚点。 */
    const val WAKE_LEAD_MS = 16L

    /** 单次最大休眠时长，定期校对时钟防长片漂移或状态脱节。 */
    const val MAX_SLEEP_MS = 10_000L

    const val MIN_SPEED = 0.25f

    /**
     * 决定当前 VSync 回调是否需要真正 `invalidate()` 绘制弹幕。
     */
    fun shouldDrawFrame(
        frameTimeNanos: Long,
        lastDrawFrameNanos: Long,
        minIntervalNanos: Long = MIN_FRAME_INTERVAL_NANOS,
    ): Boolean {
        if (lastDrawFrameNanos <= 0L) return true
        val elapsed = frameTimeNanos - lastDrawFrameNanos
        if (elapsed < 0L) return true
        return elapsed >= minIntervalNanos
    }

    /**
     * 基于上一帧结束时的活跃状态与下一事件时间点，决定下一次渲染调度方式：
     * - 返回 [SCHEDULE_STOP]：停止全部回调；
     * - 返回 [SCHEDULE_NEXT_VSYNC]：挂载下一帧 VSync；
     * - 返回 `> 0L`：停掉 VSync，延迟该毫秒数后单次唤醒。
     */
    fun computeNextSchedule(
        enabled: Boolean,
        hasTimeline: Boolean,
        isPlaying: Boolean,
        hasActiveScroll: Boolean,
        nowMs: Long,
        nextEventTimeMs: Long,
        speed: Float,
    ): Long {
        if (!enabled || !hasTimeline || !isPlaying) return SCHEDULE_STOP
        if (hasActiveScroll) return SCHEDULE_NEXT_VSYNC
        if (nextEventTimeMs == Long.MAX_VALUE) return SCHEDULE_STOP
        val deltaContentMs = nextEventTimeMs - nowMs
        if (deltaContentMs <= 0L) return SCHEDULE_NEXT_VSYNC
        val safeSpeed = if (speed.isNaN() || speed < MIN_SPEED) 1f else speed
        val wallDelayMs = (deltaContentMs / safeSpeed).toLong()
        if (wallDelayMs <= SLEEP_THRESHOLD_MS) return SCHEDULE_NEXT_VSYNC
        return (wallDelayMs - WAKE_LEAD_MS).coerceIn(WAKE_LEAD_MS, MAX_SLEEP_MS)
    }

    /**
     * 判断本次渲染是否发生了 seek / 长卡顿，需要清空活跃集合并二分重定位游标。
     *
     * 若上一帧因为画面无滚动弹幕而进入了**计划内空档休眠**（记录了 [plannedIdleUntilMs]），
     * 醒来时（或醒来前因长空档达 [MAX_SLEEP_MS] 提前校对时）只要尚未明显越过计划点，
     * 就不应误判为掉帧漂移，从而保留仍在屏上的静态顶部/底部弹幕及轨道占用状态。
     */
    fun shouldResetForDrift(
        nowMs: Long,
        lastPositionMs: Long,
        plannedIdleUntilMs: Long,
        backwardToleranceMs: Long,
        driftResetMs: Long,
    ): Boolean {
        if (lastPositionMs == Long.MIN_VALUE || nowMs < lastPositionMs - backwardToleranceMs) {
            return true
        }
        val driftAnchor = if (plannedIdleUntilMs != Long.MIN_VALUE && plannedIdleUntilMs > lastPositionMs) {
            plannedIdleUntilMs
        } else {
            lastPositionMs
        }
        return nowMs - driftAnchor > driftResetMs
    }
}
