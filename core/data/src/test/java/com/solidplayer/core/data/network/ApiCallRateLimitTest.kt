package com.solidplayer.core.data.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.util.concurrent.atomic.AtomicInteger

class ApiCallRateLimitTest {

    private fun httpException(code: Int, retryAfter: String? = null): HttpException {
        val rawBuilder = okhttp3.Response.Builder()
            .code(code)
            .message("HTTP $code")
            .protocol(Protocol.HTTP_1_1)
            .request(Request.Builder().url("https://api.dandanplay.net/api/v2/match").build())
        if (retryAfter != null) {
            rawBuilder.headers(Headers.headersOf("Retry-After", retryAfter))
        }
        val body = "{}".toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<Any>(body, rawBuilder.build()))
    }

    @Test
    fun `收到 429 时不重试并立即进入冷却窗口短路后续请求`() = runBlocking {
        var now = 1_000_000L
        val limiter = DandanplayRateLimiter { now }
        val calls = AtomicInteger(0)

        val first = safeApiCall(limiter) {
            calls.incrementAndGet()
            throw httpException(429, retryAfter = "90")
        }

        // 绝不重试：只打 1 次
        assertEquals(1, calls.get())
        assertTrue(first is ApiResult.Failure)
        val firstFailure = first as ApiResult.Failure
        assertTrue(firstFailure.isRateLimited)
        assertEquals(90L, firstFailure.retryAfterSeconds)

        // 冷却期内第二次请求直接本地短路，不执行 block
        val second = safeApiCall(limiter) {
            calls.incrementAndGet()
            "should-not-run"
        }
        assertEquals(1, calls.get())
        assertTrue(second is ApiResult.Failure && second.isRateLimited)

        // 过完 90s 冷却期后放行并成功清零限流计数
        now += 90_000L
        val third = safeApiCall(limiter) {
            calls.incrementAndGet()
            "ok"
        }
        assertEquals(2, calls.get())
        assertEquals(ApiResult.Success("ok"), third)
    }

    @Test
    fun `收到 401 鉴权失败不重试也不触发 429 冷却`() = runBlocking {
        val limiter = DandanplayRateLimiter { 1_000_000L }
        val calls = AtomicInteger(0)

        val result = safeApiCall(limiter) {
            calls.incrementAndGet()
            throw httpException(401)
        }

        assertEquals(1, calls.get())
        assertTrue(result is ApiResult.Failure && result.isAuthFailure)
        assertEquals(null, limiter.checkAvailable())
    }

    @Test
    fun `收到 500 会退避重试，重试成功后返回成功`() = runBlocking {
        val limiter = DandanplayRateLimiter { 1_000_000L }
        val calls = AtomicInteger(0)

        val result = safeApiCall(limiter) {
            if (calls.incrementAndGet() == 1) {
                throw httpException(500)
            }
            "recovered"
        }

        assertEquals(2, calls.get())
        assertEquals(ApiResult.Success("recovered"), result)
    }

    @Test
    fun `CancellationException 必须原样抛出不被吞掉`() {
        val limiter = DandanplayRateLimiter { 1_000_000L }
        var caught = false
        try {
            runBlocking {
                safeApiCall(limiter) {
                    throw CancellationException("cancelled")
                }
            }
        } catch (_: CancellationException) {
            caught = true
        }
        assertTrue(caught)
    }
}
