package com.solidplayer.core.danmaku.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuFrameSchedulerTest {

    @Test
    fun `shouldDrawFrame 首帧必绘并在 60Hz 抖动内放行、在 120Hz 下隔帧降至 60fps`() {
        assertTrue(DanmakuFrameScheduler.shouldDrawFrame(frameTimeNanos = 100_000_000L, lastDrawFrameNanos = 0L))
        // 60Hz 屏幕偶发 15ms 帧间隔（±1.6ms 抖动）：放行
        assertTrue(
            DanmakuFrameScheduler.shouldDrawFrame(
                frameTimeNanos = 115_000_000L,
                lastDrawFrameNanos = 100_000_000L,
            ),
        )
        // 120Hz 屏幕 8.33ms 间隔：跳过
        assertFalse(
            DanmakuFrameScheduler.shouldDrawFrame(
                frameTimeNanos = 108_333_333L,
                lastDrawFrameNanos = 100_000_000L,
            ),
        )
        // 120Hz 隔一帧 16.67ms：放行
        assertTrue(
            DanmakuFrameScheduler.shouldDrawFrame(
                frameTimeNanos = 116_666_666L,
                lastDrawFrameNanos = 100_000_000L,
            ),
        )
        // 时钟回退兜底：必绘
        assertTrue(
            DanmakuFrameScheduler.shouldDrawFrame(
                frameTimeNanos = 90_000_000L,
                lastDrawFrameNanos = 100_000_000L,
            ),
        )
    }

    @Test
    fun `computeNextSchedule 在关闭、空轴、暂停或播完无后续弹幕时彻底停止`() {
        assertEquals(
            DanmakuFrameScheduler.SCHEDULE_STOP,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = false,
                hasTimeline = true,
                isPlaying = true,
                hasActiveScroll = true,
                nowMs = 1_000L,
                nextEventTimeMs = 1_500L,
                speed = 1f,
            ),
        )
        assertEquals(
            DanmakuFrameScheduler.SCHEDULE_STOP,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = true,
                hasTimeline = false,
                isPlaying = true,
                hasActiveScroll = false,
                nowMs = 1_000L,
                nextEventTimeMs = 1_500L,
                speed = 1f,
            ),
        )
        assertEquals(
            DanmakuFrameScheduler.SCHEDULE_STOP,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = true,
                hasTimeline = true,
                isPlaying = false,
                hasActiveScroll = true,
                nowMs = 1_000L,
                nextEventTimeMs = 1_500L,
                speed = 1f,
            ),
        )
        assertEquals(
            DanmakuFrameScheduler.SCHEDULE_STOP,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = true,
                hasTimeline = true,
                isPlaying = true,
                hasActiveScroll = false,
                nowMs = 10_000L,
                nextEventTimeMs = Long.MAX_VALUE,
                speed = 1f,
            ),
        )
    }

    @Test
    fun `computeNextSchedule 有滚动弹幕或即将触发事件时走连续 VSync，空档期按倍速精确休眠`() {
        // 画面上仍有滚动弹幕：必须跟 VSync 平滑推进
        assertEquals(
            DanmakuFrameScheduler.SCHEDULE_NEXT_VSYNC,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = true,
                hasTimeline = true,
                isPlaying = true,
                hasActiveScroll = true,
                nowMs = 1_000L,
                nextEventTimeMs = 5_000L,
                speed = 1f,
            ),
        )

        // 40ms 阈值内不值得休眠：直接挂下一帧 VSync
        assertEquals(
            DanmakuFrameScheduler.SCHEDULE_NEXT_VSYNC,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = true,
                hasTimeline = true,
                isPlaying = true,
                hasActiveScroll = false,
                nowMs = 1_000L,
                nextEventTimeMs = 1_040L,
                speed = 1f,
            ),
        )

        // 1x 倍速下距离下一事件 2000ms → 提前 16ms 唤醒 = 1984ms
        assertEquals(
            1_984L,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = true,
                hasTimeline = true,
                isPlaying = true,
                hasActiveScroll = false,
                nowMs = 1_000L,
                nextEventTimeMs = 3_000L,
                speed = 1f,
            ),
        )

        // 2x 倍速下距离下一事件 2000ms（墙钟 1000ms）→ 提前 16ms 唤醒 = 984ms
        assertEquals(
            984L,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = true,
                hasTimeline = true,
                isPlaying = true,
                hasActiveScroll = false,
                nowMs = 1_000L,
                nextEventTimeMs = 3_000L,
                speed = 2f,
            ),
        )

        // 3x 长按加速 + 超长空档钳位 MAX_SLEEP_MS
        assertEquals(
            DanmakuFrameScheduler.MAX_SLEEP_MS,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = true,
                hasTimeline = true,
                isPlaying = true,
                hasActiveScroll = false,
                nowMs = 1_000L,
                nextEventTimeMs = 100_000L,
                speed = 3f,
            ),
        )

        // 异常倍速（NaN / 0）安全回退为 1x
        assertEquals(
            1_984L,
            DanmakuFrameScheduler.computeNextSchedule(
                enabled = true,
                hasTimeline = true,
                isPlaying = true,
                hasActiveScroll = false,
                nowMs = 1_000L,
                nextEventTimeMs = 3_000L,
                speed = Float.NaN,
            ),
        )
    }

    @Test
    fun `shouldResetForDrift 区分计划内空档休眠唤醒与异常掉帧或 seek 回退`() {
        // 首帧未设置或向后 seek 超容差：必须重置
        assertTrue(
            DanmakuFrameScheduler.shouldResetForDrift(
                nowMs = 1_000L,
                lastPositionMs = Long.MIN_VALUE,
                plannedIdleUntilMs = Long.MIN_VALUE,
                backwardToleranceMs = 50L,
                driftResetMs = 1_000L,
            ),
        )
        assertTrue(
            DanmakuFrameScheduler.shouldResetForDrift(
                nowMs = 4_900L,
                lastPositionMs = 5_000L,
                plannedIdleUntilMs = 8_000L,
                backwardToleranceMs = 50L,
                driftResetMs = 1_000L,
            ),
        )

        // 非计划内跳变 > 1000ms：触发重置
        assertTrue(
            DanmakuFrameScheduler.shouldResetForDrift(
                nowMs = 6_200L,
                lastPositionMs = 5_000L,
                plannedIdleUntilMs = Long.MIN_VALUE,
                backwardToleranceMs = 50L,
                driftResetMs = 1_000L,
            ),
        )

        // 计划内休眠到 8_000ms，提前或准点醒来（7_984ms / 8_020ms）：不重置，保留在屏顶部/底部弹幕
        assertFalse(
            DanmakuFrameScheduler.shouldResetForDrift(
                nowMs = 7_984L,
                lastPositionMs = 5_000L,
                plannedIdleUntilMs = 8_000L,
                backwardToleranceMs = 50L,
                driftResetMs = 1_000L,
            ),
        )
        assertFalse(
            DanmakuFrameScheduler.shouldResetForDrift(
                nowMs = 8_020L,
                lastPositionMs = 5_000L,
                plannedIdleUntilMs = 8_000L,
                backwardToleranceMs = 50L,
                driftResetMs = 1_000L,
            ),
        )

        // 超长空档（计划到 40_000ms，MAX_SLEEP_MS=10s 校对醒来在 15_000ms）：不重置
        assertFalse(
            DanmakuFrameScheduler.shouldResetForDrift(
                nowMs = 15_000L,
                lastPositionMs = 5_000L,
                plannedIdleUntilMs = 40_000L,
                backwardToleranceMs = 50L,
                driftResetMs = 1_000L,
            ),
        )

        // 醒来时已明显越过计划点超过 driftResetMs（如外部拖进度条或长卡顿）：安全重置
        assertTrue(
            DanmakuFrameScheduler.shouldResetForDrift(
                nowMs = 9_500L,
                lastPositionMs = 5_000L,
                plannedIdleUntilMs = 8_000L,
                backwardToleranceMs = 50L,
                driftResetMs = 1_000L,
            ),
        )
    }
}
