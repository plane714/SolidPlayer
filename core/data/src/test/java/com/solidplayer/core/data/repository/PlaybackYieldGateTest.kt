package com.solidplayer.core.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackYieldGateTest {

    @Test
    fun `空闲态立即放行，单或多 token 活跃期间挂起直到全部释放`() = runTest {
        val gate = PlaybackYieldGate()
        assertFalse(gate.isYielding.value)
        gate.awaitIfYielding()

        val tokenA = Any()
        val tokenB = Any()
        gate.setPlaybackActive(tokenA, true)
        gate.setPlaybackActive(tokenA, true)
        assertTrue(gate.isYielding.value)

        var resumed = false
        val waiter = launch {
            gate.awaitIfYielding()
            resumed = true
        }
        runCurrent()
        assertFalse(resumed)

        gate.setPlaybackActive(tokenB, true)
        gate.setPlaybackActive(tokenA, false)
        gate.setPlaybackActive(tokenA, false)
        runCurrent()
        assertTrue(gate.isYielding.value)
        assertFalse(resumed)

        gate.setPlaybackActive(tokenB, false)
        runCurrent()
        assertFalse(gate.isYielding.value)
        assertTrue(resumed)
        waiter.join()
    }

    @Test
    fun `挂起等待期间取消协程正常传播 CancellationException`() = runTest {
        val gate = PlaybackYieldGate()
        val token = Any()
        gate.setPlaybackActive(token, true)

        val deferred = async {
            gate.awaitIfYielding()
        }
        runCurrent()
        deferred.cancel()

        val cancelled = try {
            deferred.await()
            false
        } catch (_: CancellationException) {
            true
        }
        assertTrue(cancelled)
        gate.setPlaybackActive(token, false)
        assertFalse(gate.isYielding.value)
    }

    @Test
    fun `resolveKnownDurationSeconds 优先使用播放器已知时长再退回库内记录`() {
        assertEquals(1420, resolveKnownDurationSeconds(knownDurationMs = 1_420_500L, existingDurationMs = 900_000L))
        assertEquals(900, resolveKnownDurationSeconds(knownDurationMs = 0L, existingDurationMs = 900_000L))
        assertEquals(900, resolveKnownDurationSeconds(knownDurationMs = 500L, existingDurationMs = 900_000L))
        assertEquals(0, resolveKnownDurationSeconds(knownDurationMs = 0L, existingDurationMs = 0L))
        assertEquals(0, resolveKnownDurationSeconds(knownDurationMs = -1000L, existingDurationMs = -500L))
    }
}
