package com.solidplayer.core.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.solidplayer.core.data.db.AnimeDao
import com.solidplayer.core.data.db.AnimeEntity
import com.solidplayer.core.data.db.DanmakuCacheDao
import com.solidplayer.core.data.db.DanmakuCacheEntity
import com.solidplayer.core.data.db.EpisodeEntity
import com.solidplayer.core.data.db.PlayHistoryDao
import com.solidplayer.core.data.db.PlayHistoryEntity
import com.solidplayer.core.data.network.ApiResult
import com.solidplayer.core.data.network.DandanplayApi
import com.solidplayer.core.data.network.DandanplayRateLimiter
import com.solidplayer.core.data.network.dto.BangumiDetailsResponse
import com.solidplayer.core.data.network.dto.BatchMatchRequest
import com.solidplayer.core.data.network.dto.BatchMatchResponse
import com.solidplayer.core.data.network.dto.CommentData
import com.solidplayer.core.data.network.dto.CommentResponseV2
import com.solidplayer.core.data.network.dto.MatchRequest
import com.solidplayer.core.data.network.dto.MatchResponseV2
import com.solidplayer.core.data.network.dto.SearchEpisodesResponse
import com.solidplayer.core.data.preference.DanmakuPreferenceStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * [DanmakuRepository] 端到端单测：验证分级 TTL、Stale-While-Error 兜底、Single-Flight、
 * 30 天物理回收与 60s 手动刷新冷却。
 */
class DanmakuRepositoryTest {

    private lateinit var tempDir: File
    private lateinit var prefFile: File
    private lateinit var scope: CoroutineScope
    private lateinit var cacheDao: InMemoryDanmakuCacheDao
    private lateinit var animeDao: InMemoryAnimeDao
    private lateinit var cacheStore: DanmakuCacheStore
    private lateinit var rateLimiter: DandanplayRateLimiter
    private lateinit var api: FakeDandanplayApi
    private lateinit var repo: DanmakuRepository

    private val day = 24L * 60L * 60L * 1000L

    @Before
    fun setUp() {
        val base = File(System.getProperty("java.io.tmpdir") ?: ".")
        val stamp = System.nanoTime()
        tempDir = File(base, "danmaku-repo-test-$stamp").apply { mkdirs() }
        prefFile = File(base, "danmaku-repo-prefs-$stamp.preferences_pb")
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        cacheDao = InMemoryDanmakuCacheDao()
        animeDao = InMemoryAnimeDao()
        cacheStore = DanmakuCacheStore(
            directoryProvider = { tempDir },
            json = Json { ignoreUnknownKeys = true; encodeDefaults = true },
        )
        rateLimiter = DandanplayRateLimiter()
        api = FakeDandanplayApi()
        val prefs = DanmakuPreferenceStore(
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { prefFile }),
        )
        repo = DanmakuRepository(
            api = api,
            cacheDao = cacheDao,
            animeDao = animeDao,
            cacheStore = cacheStore,
            playHistoryDao = InMemoryPlayHistoryDao(),
            preferenceStore = prefs,
            rateLimiter = rateLimiter,
            io = Dispatchers.IO,
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        tempDir.deleteRecursively()
        prefFile.delete()
    }

    @Test
    fun `完结番 3 天内命中本地缓存 0 网络，过期后断网自动回退旧缓存`() = runBlocking {
        val episodeId = 10001L
        val sample = CommentResponseV2(
            count = 1,
            comments = listOf(CommentData(cid = 1L, p = "12.5,1,16777215,100", m = "前方高能")),
        )
        api.nextResponse = { sample }

        // 首次拉取走网络并落盘
        val first = repo.loadTimeline(episodeId) as ApiResult.Success
        assertEquals(1, api.commentCalls.get())
        assertFalse(first.data.fromCache)
        assertFalse(first.data.staleFallback)

        // 模拟 3 天前落盘（完结番 TTL=7 天，未过期）
        val threeDaysAgo = System.currentTimeMillis() - 3 * day
        cacheDao.updateFetchedAt(episodeId, threeDaysAgo)

        val second = repo.loadTimeline(episodeId) as ApiResult.Success
        assertEquals(1, api.commentCalls.get()) // 0 网络请求
        assertTrue(second.data.fromCache)
        assertFalse(second.data.staleFallback)

        // 模拟 8 天前落盘（已过期），此时断网 → 自动回退本地旧缓存（Stale-While-Error）
        val eightDaysAgo = System.currentTimeMillis() - 8 * day
        cacheDao.updateFetchedAt(episodeId, eightDaysAgo)
        api.nextResponse = { throw IOException("offline") }

        val third = repo.loadTimeline(episodeId) as ApiResult.Success
        assertEquals(2, api.commentCalls.get())
        assertTrue(third.data.fromCache)
        assertTrue(third.data.staleFallback)
        assertEquals(1, third.data.count)
    }

    @Test
    fun `连载中番剧超过 24 小时后刷新而完结番不刷新`() = runBlocking {
        val epOnAir = 20001L
        val epDone = 20002L
        animeDao.put(AnimeEntity(animeId = 20L, title = "连载新番", isOnAir = true), EpisodeEntity(epOnAir, 20L))
        animeDao.put(AnimeEntity(animeId = 21L, title = "完结老番", isOnAir = false), EpisodeEntity(epDone, 21L))

        val payload = CommentResponseV2(
            count = 1,
            comments = listOf(CommentData(cid = 1L, p = "1.0,1,16777215,1", m = "test")),
        )
        api.nextResponse = { payload }

        repo.loadTimeline(epOnAir)
        repo.loadTimeline(epDone)
        assertEquals(2, api.commentCalls.get())

        val twoDaysAgo = System.currentTimeMillis() - 2 * day
        cacheDao.updateFetchedAt(epOnAir, twoDaysAgo)
        cacheDao.updateFetchedAt(epDone, twoDaysAgo)

        // 完结番 2 天内不重拉
        val doneRes = repo.loadTimeline(epDone) as ApiResult.Success
        assertTrue(doneRes.data.fromCache)
        assertEquals(2, api.commentCalls.get())

        // 连载番超过 24h 触发重拉
        val onAirRes = repo.loadTimeline(epOnAir) as ApiResult.Success
        assertFalse(onAirRes.data.fromCache)
        assertEquals(3, api.commentCalls.get())
    }

    @Test
    fun `并发拉取同一剧集通过 Single-Flight 合并为 1 次请求`() = runBlocking {
        val episodeId = 30001L
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        api.nextResponse = {
            entered.complete(Unit)
            release.await()
            CommentResponseV2(count = 0, comments = emptyList())
        }

        val leader = async(Dispatchers.Default) { repo.loadTimeline(episodeId) }
        entered.await()
        val followers = (1..3).map { async(Dispatchers.Default) { repo.loadTimeline(episodeId) } }
        yield()
        Thread.sleep(30L)
        release.complete(Unit)

        val all = (listOf(leader) + followers).awaitAll()
        assertEquals(1, api.commentCalls.get())
        assertTrue(all.all { it is ApiResult.Success })
    }

    @Test
    fun `启动清理保留 8 天过期旧缓存，只物理删除超过 30 天的文件`() = runBlocking {
        val epRecent = 40001L
        val epAncient = 40002L
        api.nextResponse = { CommentResponseV2(count = 0, comments = emptyList()) }

        repo.loadTimeline(epRecent)
        repo.loadTimeline(epAncient)

        val now = System.currentTimeMillis()
        cacheDao.updateFetchedAt(epRecent, now - 8 * day)
        cacheDao.updateFetchedAt(epAncient, now - 35 * day)

        val removed = repo.pruneExpiredCache()
        assertEquals(1, removed)
        assertTrue(cacheStore.fileFor(epRecent).exists())
        assertFalse(cacheStore.fileFor(epAncient).exists())
    }

    @Test
    fun `手动强制刷新后进入 60 秒冷却窗口`() = runBlocking {
        val episodeId = 50001L
        api.nextResponse = { CommentResponseV2(count = 0, comments = emptyList()) }

        assertEquals(0L, repo.remainingReloadCooldownSeconds(episodeId))
        repo.loadTimeline(episodeId, forceRefresh = true)
        val remaining = repo.remainingReloadCooldownSeconds(episodeId)
        assertTrue("expected remaining in 1..60, got $remaining", remaining in 1L..60L)
    }

    // ── 轻量内存 Fake ────────────────────────────────────────────

    private class FakeDandanplayApi : DandanplayApi {
        val commentCalls = AtomicInteger(0)
        var nextResponse: suspend () -> CommentResponseV2 = { CommentResponseV2() }

        override suspend fun comments(
            episodeId: Long,
            from: Long,
            withRelated: Boolean,
            chConvert: Int,
        ): CommentResponseV2 {
            commentCalls.incrementAndGet()
            return nextResponse()
        }

        override suspend fun match(request: MatchRequest): MatchResponseV2 = error("unused")
        override suspend fun matchBatch(request: BatchMatchRequest): BatchMatchResponse = error("unused")
        override suspend fun searchEpisodes(anime: String?, episode: String?, v2: Boolean): SearchEpisodesResponse =
            error("unused")
        override suspend fun bangumi(bangumiId: String): BangumiDetailsResponse = error("unused")
    }

    private class InMemoryDanmakuCacheDao : DanmakuCacheDao {
        private val map = java.util.concurrent.ConcurrentHashMap<Long, DanmakuCacheEntity>()

        override suspend fun find(episodeId: Long): DanmakuCacheEntity? = map[episodeId]

        override suspend fun upsert(entity: DanmakuCacheEntity) {
            map[entity.episodeId] = entity
        }

        override suspend fun delete(episodeId: Long) {
            map.remove(episodeId)
        }

        override suspend fun deleteFetchedBefore(before: Long) {
            map.entries.removeIf { it.value.fetchedAt < before }
        }

        override suspend fun all(): List<DanmakuCacheEntity> = map.values.toList()

        override suspend fun count(): Int = map.size

        override suspend fun deleteAll() {
            map.clear()
        }

        fun updateFetchedAt(episodeId: Long, fetchedAt: Long) {
            map[episodeId]?.let { map[episodeId] = it.copy(fetchedAt = fetchedAt) }
        }
    }

    private class InMemoryAnimeDao : AnimeDao {
        private val animes = HashMap<Long, AnimeEntity>()
        private val episodes = HashMap<Long, EpisodeEntity>()

        fun put(anime: AnimeEntity, episode: EpisodeEntity) {
            animes[anime.animeId] = anime
            episodes[episode.episodeId] = episode
        }

        override suspend fun upsertAnime(anime: AnimeEntity) {
            animes[anime.animeId] = anime
        }

        override suspend fun upsertEpisodes(episodes: List<EpisodeEntity>) {
            for (ep in episodes) this.episodes[ep.episodeId] = ep
        }

        override suspend fun findEpisode(episodeId: Long): EpisodeEntity? = episodes[episodeId]

        override suspend fun findAnime(animeId: Long): AnimeEntity? = animes[animeId]

        override suspend fun findAnimeByEpisodeId(episodeId: Long): AnimeEntity? =
            episodes[episodeId]?.animeId?.let { animes[it] }

        override suspend fun deleteAnime(animeId: Long) {
            animes.remove(animeId)
        }
    }

    private class InMemoryPlayHistoryDao : PlayHistoryDao {
        private val map = HashMap<Long, PlayHistoryEntity>()
        override suspend fun find(mediaFileId: Long): PlayHistoryEntity? = map[mediaFileId]
        override suspend fun upsert(entity: PlayHistoryEntity) {
            map[entity.mediaFileId] = entity
        }
        override suspend fun updateDanmakuOffset(mediaFileId: Long, offsetMs: Long, now: Long) {
            map[mediaFileId]?.let { map[mediaFileId] = it.copy(danmakuOffsetMs = offsetMs, updatedAt = now) }
        }
        override suspend fun insertOffsetIfAbsent(entity: PlayHistoryEntity): Long =
            if (map.containsKey(entity.mediaFileId)) 0L else {
                map[entity.mediaFileId] = entity
                1L
            }
    }
}
