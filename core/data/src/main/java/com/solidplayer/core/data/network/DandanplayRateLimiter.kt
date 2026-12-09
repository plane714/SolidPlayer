package com.solidplayer.core.data.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/** 全局限流状态快照，供 UI（如首页横幅）观察。 */
data class RateLimitState(
    /** 冷却截止时刻（epoch millis）；`0` 或 `<= now` 表示当前未限流。 */
    val blockedUntilMs: Long = 0L,
) {
    fun isBlocked(now: Long = System.currentTimeMillis()): Boolean = blockedUntilMs > now

    fun remainingSeconds(now: Long = System.currentTimeMillis()): Long =
        ((blockedUntilMs - now + 999L) / 1000L).coerceAtLeast(0L)
}

/**
 * 弹弹play 全局 429 限流熔断器。
 *
 * 一旦服务端返回 HTTP 429，不再激进重试，而是进入全应用冷却窗口：
 * - 冷却期内所有网络请求直接本地短路，避免继续撞限流导致凭据被封；
 * - 优先尊重服务端 `Retry-After`（秒），否则按连续命中次数阶梯退避（60s → 180s → 300s）；
 * - 任一请求成功后清零连续命中计数。
 */
@Singleton
class DandanplayRateLimiter(
    private val nowProvider: () -> Long,
) {
    @Inject
    constructor() : this({ System.currentTimeMillis() })

    private val blockedUntil = AtomicLong(0L)
    private val consecutiveHits = AtomicInteger(0)

    private val _state = MutableStateFlow(RateLimitState())
    val state: StateFlow<RateLimitState> = _state.asStateFlow()

    /**
     * 请求前检查：若仍在冷却期内，返回限流 [ApiResult.Failure]，调用方应直接短路不发请求；
     * 否则返回 `null` 表示允许发请求。
     */
    fun checkAvailable(): ApiResult.Failure? {
        val now = nowProvider()
        val until = blockedUntil.get()
        if (until <= now) {
            if (_state.value.blockedUntilMs != 0L) {
                _state.value = RateLimitState(0L)
            }
            return null
        }
        val remaining = ((until - now + 999L) / 1000L).coerceAtLeast(1L)
        return ApiResult.Failure(
            code = ApiResult.CODE_RATE_LIMITED,
            message = "弹弹play 请求过于频繁，请 ${remaining} 秒后再试",
            retryAfterSeconds = remaining,
        )
    }

    /** 收到 HTTP 429 时记录冷却窗口。 */
    fun onRateLimited(retryAfterSeconds: Long? = null): Long {
        val hits = consecutiveHits.incrementAndGet()
        val waitSeconds = if (retryAfterSeconds != null && retryAfterSeconds > 0L) {
            retryAfterSeconds.coerceIn(MIN_COOLDOWN_SECONDS, MAX_COOLDOWN_SECONDS)
        } else {
            when (hits) {
                1 -> FIRST_BACKOFF_SECONDS
                2 -> SECOND_BACKOFF_SECONDS
                else -> MAX_BACKOFF_SECONDS
            }
        }
        val until = nowProvider() + waitSeconds * 1000L
        // 若已有更长的冷却截止时刻，取较大值，避免并发 429 把长冷却缩短
        val effectiveUntil = blockedUntil.accumulateAndGet(until, ::maxOf)
        _state.value = RateLimitState(effectiveUntil)
        return waitSeconds
    }

    /** 任一请求成功时清零连续限流计数并解除冷却。 */
    fun onSuccess() {
        consecutiveHits.set(0)
        if (blockedUntil.getAndSet(0L) != 0L) {
            _state.value = RateLimitState(0L)
        }
    }

    /** 仅用于清理/重置（如用户更换了新凭据）。 */
    fun reset() {
        onSuccess()
    }

    companion object {
        const val MIN_COOLDOWN_SECONDS = 15L
        const val FIRST_BACKOFF_SECONDS = 60L
        const val SECOND_BACKOFF_SECONDS = 180L
        const val MAX_BACKOFF_SECONDS = 300L
        const val MAX_COOLDOWN_SECONDS = 600L
    }
}
