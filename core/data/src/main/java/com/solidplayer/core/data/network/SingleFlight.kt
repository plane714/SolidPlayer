package com.solidplayer.core.data.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 轻量 Single-Flight（并发单飞合并，文档 §10）。
 *
 * 同一时刻对同一 [key] 的多次并发调用只执行一次 [block]，其余调用挂起共享同一次结果；
 * 结束后自动从在飞表移除，不影响下一次真实调用。
 *
 * 使用 [CompletableDeferred] 而非 `async`：避免某个等待者被取消时连带取消正在执行的共享请求
 * （除非发起者本身被取消，此时会把异常传播给等待者并清理表项）。
 */
class SingleFlight<K, V> {

    private val mutex = Mutex()
    private val inFlight = HashMap<K, CompletableDeferred<V>>()

    suspend fun execute(key: K, block: suspend () -> V): V {
        var leader = false
        val deferred = mutex.withLock {
            inFlight[key] ?: CompletableDeferred<V>().also {
                inFlight[key] = it
                leader = true
            }
        }

        if (!leader) {
            return deferred.await()
        }

        return try {
            val result = block()
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            mutex.withLock {
                if (inFlight[key] === deferred) {
                    inFlight.remove(key)
                }
            }
        }
    }
}
