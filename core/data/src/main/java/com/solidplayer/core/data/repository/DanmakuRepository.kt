package com.solidplayer.core.data.repository

import com.solidplayer.core.danmaku.filter.DanmakuFilter
import com.solidplayer.core.danmaku.model.DanmakuItem
import com.solidplayer.core.danmaku.model.DanmakuTimeline
import com.solidplayer.core.danmaku.parser.PFieldParser
import com.solidplayer.core.data.db.AnimeDao
import com.solidplayer.core.data.db.DanmakuCacheDao
import com.solidplayer.core.data.db.DanmakuCacheEntity
import com.solidplayer.core.data.db.PlayHistoryDao
import com.solidplayer.core.data.db.PlayHistoryEntity
import com.solidplayer.core.data.di.IoDispatcher
import com.solidplayer.core.data.network.ApiResult
import com.solidplayer.core.data.network.DandanplayApi
import com.solidplayer.core.data.network.DandanplayRateLimiter
import com.solidplayer.core.data.network.SingleFlight
import com.solidplayer.core.data.network.dto.CommentResponseV2
import com.solidplayer.core.data.network.safeApiCall
import com.solidplayer.core.data.preference.DanmakuPreferenceStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** 弹幕加载结果。 */
data class DanmakuLoadResult(
    val timeline: DanmakuTimeline,
    /** 服务端返回的条数（未套屏蔽词前的原始规模） */
    val count: Int,
    val fromCache: Boolean,
    /** 被屏蔽词挡掉的条数，用于给用户一个「确实生效了」的反馈 */
    val blocked: Int = 0,
    /** 是否因网络受限/限流回退使用了已过期的本地旧缓存 */
    val staleFallback: Boolean = false,
    /** 缓存落盘时间戳（毫秒），0 表示刚拉取或未知 */
    val fetchedAt: Long = 0L,
)

/**
 * 弹幕缓存概况（P2 设置页展示用）。
 *
 * `bytes` 是**落盘占用**，不是弹幕条数 —— 用户想清缓存时关心的是「占了我多少存储」。
 */
data class DanmakuCacheStats(
    val episodes: Int = 0,
    val bytes: Long = 0L,
) {
    val isEmpty: Boolean get() = episodes == 0 && bytes == 0L
}

/**
 * 弹幕拉取与缓存（文档 §4.3 / §10）。
 *
 * 弹弹play 官方明确提示：**调用量过大或过于频繁会触发检测与拦截机制**。
 * 缓存与节流策略：
 * - **分级 TTL**：连载中番剧 24 小时、已完结番剧 7 天、空弹幕结果 7 天；
 * - **Single-Flight**：同一 `episodeId` 的并发拉取合并为一次网络请求；
 * - **Stale-While-Error**：缓存过期但联网失败/触发 429 时，优先回退使用本地旧缓存；
 * - **启动清理宽限**：只清理超过 30 天未更新的陈旧文件，保留过期旧缓存作为断网兜底；
 * - **手动刷新冷却**：同一剧集 60 秒内限制重复 `forceRefresh`，防手抖连点。
 */
@Singleton
class DanmakuRepository @Inject constructor(
    private val api: DandanplayApi,
    private val cacheDao: DanmakuCacheDao,
    private val animeDao: AnimeDao,
    private val cacheStore: DanmakuCacheStore,
    private val playHistoryDao: PlayHistoryDao,
    private val preferenceStore: DanmakuPreferenceStore,
    private val rateLimiter: DandanplayRateLimiter,
    @IoDispatcher private val io: CoroutineDispatcher,
) {

    /** 同一 episodeId 的并发弹幕拉取合并为一次请求。 */
    private val commentSingleFlight = SingleFlight<Long, ApiResult<DanmakuLoadResult>>()

    /** 手动强制刷新冷却记录（episodeId → 上次刷新时间）。 */
    private val lastForceRefreshAt = ConcurrentHashMap<Long, Long>()

    /** 手动强制刷新剩余冷却秒数；`0` 表示允许刷新。 */
    fun remainingReloadCooldownSeconds(episodeId: Long, now: Long = System.currentTimeMillis()): Long {
        val last = lastForceRefreshAt[episodeId] ?: return 0L
        val elapsed = now - last
        if (elapsed >= RELOAD_COOLDOWN_MS) return 0L
        return ((RELOAD_COOLDOWN_MS - elapsed + 999L) / 1000L).coerceAtLeast(1L)
    }

    /**
     * 取某个弹幕库的时间轴。
     *
     * @param forceRefresh 忽略缓存强制重新拉取
     */
    suspend fun loadTimeline(
        episodeId: Long,
        forceRefresh: Boolean = false,
    ): ApiResult<DanmakuLoadResult> = withContext(io) {
        if (episodeId <= 0L) {
            return@withContext ApiResult.Success(DanmakuLoadResult(DanmakuTimeline.EMPTY, 0, false))
        }

        if (!forceRefresh) {
            readFromCache(episodeId, allowExpired = false)?.let { return@withContext ApiResult.Success(it) }
        }

        commentSingleFlight.execute(episodeId) {
            // Single-Flight 入口内再查一次未过期缓存，避免前一个并发请求刚落盘又重复拉
            if (!forceRefresh) {
                readFromCache(episodeId, allowExpired = false)?.let { return@execute ApiResult.Success(it) }
            }

            if (forceRefresh) {
                lastForceRefreshAt[episodeId] = System.currentTimeMillis()
            }

            when (val transport = safeApiCall(rateLimiter) {
                api.comments(
                    episodeId = episodeId,
                    from = 0L,
                    // 固定 true：第三方弹幕已全部并入，v2 里没有 /related 与 /extcomment
                    withRelated = true,
                    chConvert = 0,
                )
            }) {
                is ApiResult.Failure -> {
                    // 网络失败 / 429 限流时，优先回退使用本地已过期的旧缓存，避免无弹幕
                    if (!transport.isCredentialMissing) {
                        readFromCache(episodeId, allowExpired = true)?.let { stale ->
                            return@execute ApiResult.Success(stale.copy(staleFallback = true))
                        }
                    }
                    transport
                }

                is ApiResult.Success -> {
                    val response = transport.data
                    val fetchedAt = System.currentTimeMillis()
                    persist(episodeId, response, fetchedAt)
                    ApiResult.Success(buildTimeline(response, fromCache = false, fetchedAt = fetchedAt))
                }
            }
        }
    }

    private suspend fun readFromCache(
        episodeId: Long,
        allowExpired: Boolean,
    ): DanmakuLoadResult? {
        val index = cacheDao.find(episodeId) ?: return null
        if (!allowExpired && isExpired(index)) return null

        val response = cacheStore.readResponse(episodeId)
        if (response == null) {
            // 索引在、文件丢了：清掉脏索引，让调用方走网络
            cacheDao.delete(episodeId)
            return null
        }
        return buildTimeline(response, fromCache = true, fetchedAt = index.fetchedAt)
    }

    private suspend fun persist(episodeId: Long, response: CommentResponseV2, fetchedAt: Long) {
        val path = cacheStore.writeResponse(episodeId, response) ?: return
        cacheDao.upsert(
            DanmakuCacheEntity(
                episodeId = episodeId,
                source = "dandanplay",
                withRelated = true,
                chConvert = 0,
                count = response.count,
                filePath = path,
                fetchedAt = fetchedAt,
            ),
        )
    }

    // ── 每集弹幕时轴偏移（文档 §8.6）──────────────────────────────

    suspend fun danmakuOffset(mediaFileId: Long): Long = withContext(io) {
        playHistoryDao.find(mediaFileId)?.danmakuOffsetMs ?: 0L
    }

    /** 断点续播用的上次播放位置（`play_history.positionMs`）。 */
    suspend fun playPosition(mediaFileId: Long): Long = withContext(io) {
        playHistoryDao.find(mediaFileId)?.positionMs ?: 0L
    }

    suspend fun setDanmakuOffset(mediaFileId: Long, offsetMs: Long) = withContext(io) {
        val now = System.currentTimeMillis()
        val existing = playHistoryDao.find(mediaFileId)
        if (existing == null) {
            playHistoryDao.upsert(
                PlayHistoryEntity(mediaFileId = mediaFileId, danmakuOffsetMs = offsetMs, updatedAt = now),
            )
        } else {
            playHistoryDao.updateDanmakuOffset(mediaFileId, offsetMs, now)
        }
        Unit
    }

    suspend fun savePlayPosition(mediaFileId: Long, positionMs: Long, durationMs: Long) =
        withContext(io) {
            val now = System.currentTimeMillis()
            val existing = playHistoryDao.find(mediaFileId)
            if (existing == null) {
                playHistoryDao.upsert(
                    PlayHistoryEntity(
                        mediaFileId = mediaFileId,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        updatedAt = now,
                    ),
                )
            } else {
                playHistoryDao.upsert(
                    existing.copy(
                        positionMs = positionMs,
                        durationMs = durationMs,
                        updatedAt = now,
                    ),
                )
            }
            Unit
        }

    private suspend fun buildTimeline(
        response: CommentResponseV2,
        fromCache: Boolean,
        fetchedAt: Long,
    ): DanmakuLoadResult {
        val comments = response.comments
        if (comments.isEmpty()) {
            return DanmakuLoadResult(
                timeline = DanmakuTimeline.EMPTY,
                count = response.count,
                fromCache = fromCache,
                blocked = 0,
                fetchedAt = fetchedAt,
            )
        }

        val parsed = ArrayList<DanmakuItem>(comments.size)
        for (comment in comments) {
            val p = comment.p ?: continue
            val m = comment.m ?: continue
            PFieldParser.parseItem(p, m)?.let(parsed::add)
        }

        // 屏蔽词在**解析期**过滤：过滤一次就省下内存、轨道与每帧判断，
        // 代价只是改屏蔽词要重新解析，而原始 JSON 就在本地，重解析零网络开销。
        val filter = DanmakuFilter.of(preferenceStore.blockRules.first())
        val kept = filter.apply(parsed)

        return DanmakuLoadResult(
            timeline = DanmakuTimeline.of(kept),
            count = response.count,
            fromCache = fromCache,
            blocked = parsed.size - kept.size,
            fetchedAt = fetchedAt,
        )
    }

    /**
     * 分级 TTL 判定：
     * - 空弹幕：7 天
     * - 连载中（`anime.isOnAir == true`）：24 小时
     * - 已完结 / 未知连载状态：7 天
     */
    private suspend fun isExpired(
        index: DanmakuCacheEntity,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        val isOnAir = if (index.count > 0) {
            animeDao.findAnimeByEpisodeId(index.episodeId)?.isOnAir == true
        } else {
            false
        }
        return DanmakuCachePolicy.isExpired(
            count = index.count,
            isOnAir = isOnAir,
            fetchedAt = index.fetchedAt,
            now = now,
        )
    }

    // ── 缓存治理（P2）────────────────────────────────────────────

    /** 缓存概况：剧集数 + 落盘占用。 */
    suspend fun cacheStats(): DanmakuCacheStats = withContext(io) {
        DanmakuCacheStats(episodes = cacheDao.count(), bytes = cacheStore.totalBytes())
    }

    /**
     * 清空全部弹幕缓存（DB 索引 + 落盘文件），返回清掉的剧集数。
     *
     * UI 侧必须二次确认：清掉之后下次播放要么重新联网拉，要么就是「无弹幕」。
     */
    suspend fun clearCache(): Int = withContext(io) {
        val episodes = cacheDao.count()
        cacheStore.clearAll()
        cacheDao.deleteAll()
        lastForceRefreshAt.clear()
        episodes
    }

    /**
     * 启动时清理陈旧缓存：只回收超过 30 天未更新的文件。
     *
     * 为什么不按 24h/7d 立刻物理删除：保留近期刚过期的文件可在断网或触发 429 限流时
     * 作为 Stale-While-Error 兜底，避免用户直接看到「无弹幕」。
     */
    suspend fun pruneExpiredCache(): Int = withContext(io) {
        val now = System.currentTimeMillis()
        val stale = cacheDao.all().filter {
            DanmakuCachePolicy.shouldPrune(it.fetchedAt, now)
        }
        if (stale.isEmpty()) return@withContext 0

        cacheStore.deleteAll(stale.map { it.episodeId })
        for (index in stale) {
            cacheDao.delete(index.episodeId)
        }
        stale.size
    }

    companion object {
        /** 手动强制刷新单集冷却：60 秒，避免手抖连点打 API。 */
        const val RELOAD_COOLDOWN_MS = 60_000L
    }
}

/**
 * 弹幕缓存 TTL 与物理回收策略（纯函数，可 JVM 单测）。
 */
object DanmakuCachePolicy {
    /** 连载中番剧缓存 TTL：24 小时 */
    const val ON_AIR_TTL_MS = 24L * 60L * 60L * 1000L

    /** 已完结番剧缓存 TTL：7 天 */
    const val COMPLETED_TTL_MS = 7L * 24L * 60L * 60L * 1000L

    /** 空结果缓存 TTL：7 天 */
    const val EMPTY_TTL_MS = 7L * 24L * 60L * 60L * 1000L

    /** 磁盘物理回收窗口：30 天（过期但未满 30 天的文件保留做 Stale 兜底） */
    const val PRUNE_RETENTION_MS = 30L * 24L * 60L * 60L * 1000L

    fun ttlFor(count: Int, isOnAir: Boolean): Long = when {
        count == 0 -> EMPTY_TTL_MS
        isOnAir -> ON_AIR_TTL_MS
        else -> COMPLETED_TTL_MS
    }

    fun isExpired(count: Int, isOnAir: Boolean, fetchedAt: Long, now: Long): Boolean =
        now - fetchedAt > ttlFor(count, isOnAir)

    fun shouldPrune(fetchedAt: Long, now: Long): Boolean =
        now - fetchedAt > PRUNE_RETENTION_MS
}
