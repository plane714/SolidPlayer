package com.solidplayer.ui.player

import com.solidplayer.core.data.db.MatchState
import com.solidplayer.core.data.db.MatchType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPowerPolicyTest {

    @Test
    fun `DisplayRefreshRatePolicy 在暂停或交互期交还系统默认刷新率`() {
        val rates = listOf(24f, 48f, 60f, 120f)
        assertEquals(
            0f,
            DisplayRefreshRatePolicy.selectPreferredRefreshRate(
                videoFps = 23.976f,
                playing = false,
                controlsInteractive = false,
                danmakuActive = false,
                candidateRates = rates,
            ),
            0f,
        )
        assertEquals(
            0f,
            DisplayRefreshRatePolicy.selectPreferredRefreshRate(
                videoFps = 23.976f,
                playing = true,
                controlsInteractive = true,
                danmakuActive = false,
                candidateRates = rates,
            ),
            0f,
        )
        assertEquals(
            0f,
            DisplayRefreshRatePolicy.selectPreferredRefreshRate(
                videoFps = 23.976f,
                playing = true,
                controlsInteractive = false,
                danmakuActive = false,
                candidateRates = emptyList(),
            ),
            0f,
        )
    }

    @Test
    fun `DisplayRefreshRatePolicy 针对 LTPO、60_120Hz 屏与弹幕场景选择最优低功耗刷新率`() {
        val ltpoRates = listOf(24f, 30f, 48f, 60f, 90f, 120f)
        // LTPO 播 23.976fps 且无弹幕 → 精确落到 24Hz
        assertEquals(
            24f,
            DisplayRefreshRatePolicy.selectPreferredRefreshRate(
                videoFps = 23.976f,
                playing = true,
                controlsInteractive = false,
                danmakuActive = false,
                candidateRates = ltpoRates,
            ),
            0f,
        )
        // 仅支持 48/60/120Hz → 选 48Hz（2x 整数倍）
        assertEquals(
            48f,
            DisplayRefreshRatePolicy.selectPreferredRefreshRate(
                videoFps = 23.976f,
                playing = true,
                controlsInteractive = false,
                danmakuActive = false,
                candidateRates = listOf(48f, 60f, 120f),
            ),
            0f,
        )
        // 仅支持 60/120Hz → 避免锁 120Hz，落 60Hz 省电档
        assertEquals(
            60f,
            DisplayRefreshRatePolicy.selectPreferredRefreshRate(
                videoFps = 23.976f,
                playing = true,
                controlsInteractive = false,
                danmakuActive = false,
                candidateRates = listOf(60f, 120f),
            ),
            0f,
        )
        // 弹幕活跃 → 对齐 P0 60fps 上限，选 60Hz 不升 120Hz
        assertEquals(
            60f,
            DisplayRefreshRatePolicy.selectPreferredRefreshRate(
                videoFps = 23.976f,
                playing = true,
                controlsInteractive = false,
                danmakuActive = true,
                candidateRates = ltpoRates,
            ),
            0f,
        )
        // 120fps 高帧率视频 → 保留 120Hz 流畅度
        assertEquals(
            120f,
            DisplayRefreshRatePolicy.selectPreferredRefreshRate(
                videoFps = 120f,
                playing = true,
                controlsInteractive = false,
                danmakuActive = false,
                candidateRates = ltpoRates,
            ),
            0f,
        )
        // 未知帧率 → 上限 60Hz
        assertEquals(
            60f,
            DisplayRefreshRatePolicy.selectPreferredRefreshRate(
                videoFps = 0f,
                playing = true,
                controlsInteractive = false,
                danmakuActive = false,
                candidateRates = listOf(60f, 90f, 120f),
            ),
            0f,
        )
    }

    @Test
    fun `PlayerGestureMath 正确区分横滑进度、左侧亮度调节与边缘保护区`() {
        // 移动量未达 touchSlop → NONE
        assertEquals(
            PlayerGestureMath.DragGestureMode.NONE,
            PlayerGestureMath.classifyDragGesture(
                dx = 5f,
                dy = 8f,
                touchSlop = 16f,
                downX = 200f,
                downY = 500f,
                width = 1080f,
                height = 1920f,
                verticalEdgeMarginPx = 120f,
            ),
        )
        // 横向位移占优 → HORIZONTAL_SEEK
        assertEquals(
            PlayerGestureMath.DragGestureMode.HORIZONTAL_SEEK,
            PlayerGestureMath.classifyDragGesture(
                dx = 30f,
                dy = 12f,
                touchSlop = 16f,
                downX = 200f,
                downY = 500f,
                width = 1080f,
                height = 1920f,
                verticalEdgeMarginPx = 120f,
            ),
        )
        // 左半屏安全区内竖滑 → LEFT_BRIGHTNESS
        assertEquals(
            PlayerGestureMath.DragGestureMode.LEFT_BRIGHTNESS,
            PlayerGestureMath.classifyDragGesture(
                dx = 4f,
                dy = -32f,
                touchSlop = 16f,
                downX = 300f,
                downY = 500f,
                width = 1080f,
                height = 1920f,
                verticalEdgeMarginPx = 120f,
            ),
        )
        // 顶部或底部边缘安全带内竖滑 → IGNORED_VERTICAL（不劫持通知栏/手势条）
        assertEquals(
            PlayerGestureMath.DragGestureMode.IGNORED_VERTICAL,
            PlayerGestureMath.classifyDragGesture(
                dx = 0f,
                dy = 40f,
                touchSlop = 16f,
                downX = 300f,
                downY = 60f,
                width = 1080f,
                height = 1920f,
                verticalEdgeMarginPx = 120f,
            ),
        )
        // 右半屏竖滑 → IGNORED_VERTICAL
        assertEquals(
            PlayerGestureMath.DragGestureMode.IGNORED_VERTICAL,
            PlayerGestureMath.classifyDragGesture(
                dx = 0f,
                dy = -40f,
                touchSlop = 16f,
                downX = 800f,
                downY = 500f,
                width = 1080f,
                height = 1920f,
                verticalEdgeMarginPx = 120f,
            ),
        )
    }

    @Test
    fun `computeAdjustedBrightness 正确计算增亮变暗与边界钳位`() {
        // 满行程 = 1000 * 0.65 = 650px；上滑 325px → +0.5
        assertEquals(
            0.8f,
            PlayerGestureMath.computeAdjustedBrightness(
                startBrightness = 0.3f,
                deltaY = -325f,
                containerHeightPx = 1000f,
            ),
            0.001f,
        )
        // 下滑超界 → 钳位到 MIN_BRIGHTNESS (0.01f)
        assertEquals(
            PlayerGestureMath.MIN_BRIGHTNESS,
            PlayerGestureMath.computeAdjustedBrightness(
                startBrightness = 0.2f,
                deltaY = 800f,
                containerHeightPx = 1000f,
            ),
            0.0001f,
        )
        // 上滑超界 → 钳位到 MAX_BRIGHTNESS (1.0f)
        assertEquals(
            PlayerGestureMath.MAX_BRIGHTNESS,
            PlayerGestureMath.computeAdjustedBrightness(
                startBrightness = 0.7f,
                deltaY = -800f,
                containerHeightPx = 1000f,
            ),
            0.0001f,
        )
        assertEquals(1, PlayerGestureMath.brightnessPercent(0.01f))
        assertEquals(50, PlayerGestureMath.brightnessPercent(0.5f))
        assertEquals(100, PlayerGestureMath.brightnessPercent(1.0f))
    }

    @Test
    fun `AutoIdentifyDeferPolicy 仅对需要重算哈希或过期的自动识别延迟`() {
        val now = 10_000_000_000L
        // PENDING 且自动播放触发 → 延迟 1.5s 避开起播峰值
        assertTrue(
            AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = null,
                matchType = MatchType.NONE,
                matchState = MatchState.PENDING,
                matchCheckedAt = 0L,
                forceIdentify = false,
                nowMs = now,
            ),
        )
        // 已过期的 NOT_FOUND → 会发起重识，延迟
        assertTrue(
            AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = null,
                matchType = MatchType.NONE,
                matchState = MatchState.NOT_FOUND,
                matchCheckedAt = now - MatchState.NOT_FOUND_TTL_MS - 1L,
                forceIdentify = false,
                nowMs = now,
            ),
        )
        // 冷却期内的 NOT_FOUND → 立即返回负缓存结果，不延迟
        assertFalse(
            AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = null,
                matchType = MatchType.NONE,
                matchState = MatchState.NOT_FOUND,
                matchCheckedAt = now - 60_000L,
                forceIdentify = false,
                nowMs = now,
            ),
        )
        // 用户手动点击重识 → 立即执行不延迟
        assertFalse(
            AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = null,
                matchType = MatchType.NONE,
                matchState = MatchState.PENDING,
                matchCheckedAt = 0L,
                forceIdentify = true,
                nowMs = now,
            ),
        )
        // 已有绑定、手动绑定或已跳过/忽略/多候选 → 无需计算哈希，不延迟
        assertFalse(
            AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = 12345L,
                matchType = MatchType.HASH,
                matchState = MatchState.MATCHED,
                matchCheckedAt = now,
                forceIdentify = false,
                nowMs = now,
            ),
        )
        assertFalse(
            AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = null,
                matchType = MatchType.MANUAL,
                matchState = MatchState.PENDING,
                matchCheckedAt = 0L,
                forceIdentify = false,
                nowMs = now,
            ),
        )
        assertFalse(
            AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = null,
                matchType = MatchType.NONE,
                matchState = MatchState.IGNORED,
                matchCheckedAt = now,
                forceIdentify = false,
                nowMs = now,
            ),
        )
        assertFalse(
            AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = null,
                matchType = MatchType.NONE,
                matchState = MatchState.AMBIGUOUS,
                matchCheckedAt = now,
                forceIdentify = false,
                nowMs = now,
            ),
        )
        assertFalse(
            AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = null,
                matchType = MatchType.NONE,
                matchState = MatchState.SKIPPED_AUTO,
                matchCheckedAt = now,
                forceIdentify = false,
                nowMs = now,
            ),
        )
    }
}
