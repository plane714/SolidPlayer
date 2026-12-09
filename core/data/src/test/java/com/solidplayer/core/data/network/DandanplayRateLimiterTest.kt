package com.solidplayer.core.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DandanplayRateLimiterTest {

    @Test
    fun `未限流时放行并按阶梯退避`() {
        var now = 1_000_000L
        val limiter = DandanplayRateLimiter { now }

        assertNull(limiter.checkAvailable())

        // 第 1 次 429：默认 60s
        assertEquals(60L, limiter.onRateLimited(null))
        val firstBlock = limiter.checkAvailable()
        assertNotNull(firstBlock)
        assertTrue(firstBlock!!.isRateLimited)
        assertEquals(60L, firstBlock.retryAfterSeconds)

        // 过了 30s 仍在冷却期，剩余 30s
        now += 30_000L
        assertEquals(30L, limiter.checkAvailable()?.retryAfterSeconds)

        // 过完 60s 后恢复放行
        now += 30_000L
        assertNull(limiter.checkAvailable())

        // 连续第 2 次 429：退避 180s
        assertEquals(180L, limiter.onRateLimited(null))
        assertEquals(180L, limiter.checkAvailable()?.retryAfterSeconds)

        // 连续第 3 次 429：封顶 300s
        now += 180_000L
        assertEquals(300L, limiter.onRateLimited(null))

        // 成功后重置计数，下次重新从 60s 开始
        limiter.onSuccess()
        assertNull(limiter.checkAvailable())
        assertEquals(60L, limiter.onRateLimited(null))
    }

    @Test
    fun `尊重 Retry-After 并钳位在合理范围`() {
        val now = 1_000_000L
        val limiter = DandanplayRateLimiter { now }

        assertEquals(15L, limiter.onRateLimited(5L))
        limiter.reset()
        assertEquals(120L, limiter.onRateLimited(120L))
        limiter.reset()
        assertEquals(600L, limiter.onRateLimited(9999L))
    }
}
