package com.solidplayer.core.data.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SingleFlightTest {

    @Test
    fun `同一 key 的并发请求合并为一次执行并共享结果`() = runBlocking {
        val sf = SingleFlight<String, String>()
        val counter = AtomicInteger(0)
        val leaderEntered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        // 先启动 leader 并确认其已进入 block（占位 inFlight）
        val leader = async(Dispatchers.Default) {
            sf.execute("hash-abc") {
                counter.incrementAndGet()
                leaderEntered.complete(Unit)
                release.await()
                "result-ok"
            }
        }
        leaderEntered.await()

        // 再并发挂起 4 个同 key 的等待者，确保它们都在 release 前进入 execute
        val enteredFollowers = AtomicInteger(0)
        val followers = (1..4).map {
            async(Dispatchers.Default) {
                enteredFollowers.incrementAndGet()
                sf.execute("hash-abc") {
                    counter.incrementAndGet()
                    "should-not-run"
                }
            }
        }
        while (enteredFollowers.get() < 4) {
            yield()
        }
        // 给等待者一小拍进入 mutex 并 await deferred
        Thread.sleep(30L)
        release.complete(Unit)

        val results = (listOf(leader) + followers).awaitAll()
        assertEquals(1, counter.get())
        assertTrue(results.all { it == "result-ok" })

        // 完成后再次请求应重新执行
        val second = sf.execute("hash-abc") {
            counter.incrementAndGet()
            "second-ok"
        }
        assertEquals(2, counter.get())
        assertEquals("second-ok", second)
    }

    @Test
    fun `不同 key 互不阻塞各自执行`() = runBlocking {
        val sf = SingleFlight<String, String>()
        val counter = AtomicInteger(0)

        val a = async { sf.execute("k1") { counter.incrementAndGet(); "v1" } }
        val b = async { sf.execute("k2") { counter.incrementAndGet(); "v2" } }

        assertEquals(listOf("v1", "v2"), listOf(a.await(), b.await()))
        assertEquals(2, counter.get())
    }

    @Test
    fun `异常传播且清理在飞表不阻塞后续重试`() = runBlocking {
        val sf = SingleFlight<String, String>()
        var caught = false
        try {
            sf.execute("boom") { throw IllegalStateException("fail") }
        } catch (_: IllegalStateException) {
            caught = true
        }
        assertTrue(caught)

        val recovered = sf.execute("boom") { "recovered" }
        assertEquals("recovered", recovered)
    }
}
