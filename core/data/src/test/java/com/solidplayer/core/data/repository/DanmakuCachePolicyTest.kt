package com.solidplayer.core.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuCachePolicyTest {

    private val hour = 60L * 60L * 1000L
    private val day = 24L * hour

    @Test
    fun `连载中番剧 24 小时过期，已完结番剧 7 天过期`() {
        assertEquals(day, DanmakuCachePolicy.ttlFor(count = 100, isOnAir = true))
        assertEquals(7 * day, DanmakuCachePolicy.ttlFor(count = 100, isOnAir = false))

        val fetchedAt = 1_000_000L
        // 36 小时后：连载中已过期，完结番未过期
        val after36h = fetchedAt + 36 * hour
        assertTrue(DanmakuCachePolicy.isExpired(count = 100, isOnAir = true, fetchedAt = fetchedAt, now = after36h))
        assertFalse(DanmakuCachePolicy.isExpired(count = 100, isOnAir = false, fetchedAt = fetchedAt, now = after36h))

        // 8 天后：完结番也过期
        val after8d = fetchedAt + 8 * day
        assertTrue(DanmakuCachePolicy.isExpired(count = 100, isOnAir = false, fetchedAt = fetchedAt, now = after8d))
    }

    @Test
    fun `空弹幕缓存无论连载与否均保留 7 天`() {
        assertEquals(7 * day, DanmakuCachePolicy.ttlFor(count = 0, isOnAir = true))
        assertEquals(7 * day, DanmakuCachePolicy.ttlFor(count = 0, isOnAir = false))
    }

    @Test
    fun `物理回收窗口为 30 天，8 天过期但未满 30 天的旧缓存保留做兜底`() {
        val fetchedAt = 1_000_000L
        assertFalse(DanmakuCachePolicy.shouldPrune(fetchedAt, fetchedAt + 8 * day))
        assertFalse(DanmakuCachePolicy.shouldPrune(fetchedAt, fetchedAt + 29 * day))
        assertTrue(DanmakuCachePolicy.shouldPrune(fetchedAt, fetchedAt + 31 * day))
    }
}
