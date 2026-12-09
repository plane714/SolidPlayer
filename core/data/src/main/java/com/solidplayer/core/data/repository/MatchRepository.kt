package com.solidplayer.core.data.repository

import com.solidplayer.core.data.db.AnimeDao
import com.solidplayer.core.data.db.AnimeEntity
import com.solidplayer.core.data.db.EpisodeEntity
import com.solidplayer.core.data.db.MatchState
import com.solidplayer.core.data.db.MatchType
import com.solidplayer.core.data.db.MediaFileDao
import com.solidplayer.core.data.db.MediaFileEntity
import com.solidplayer.core.data.db.PlayHistoryDao
import com.solidplayer.core.data.db.PlayHistoryEntity
import com.solidplayer.core.data.db.isNotFoundCoolingDown
import com.solidplayer.core.data.di.IoDispatcher
import com.solidplayer.core.data.network.ApiResult
import com.solidplayer.core.data.network.DandanplayApi
import com.solidplayer.core.data.network.DandanplayRateLimiter
import com.solidplayer.core.data.network.SingleFlight
import com.solidplayer.core.data.network.dto.BatchMatchRequest
import com.solidplayer.core.data.network.dto.MatchMode
import com.solidplayer.core.data.network.dto.MatchRequest
import com.solidplayer.core.data.network.dto.MatchResultV2
import com.solidplayer.core.data.network.dto.SearchEpisodeDetails
import com.solidplayer.core.data.network.dto.SearchEpisodesAnime
import com.solidplayer.core.data.network.mapResponse
import com.solidplayer.core.data.network.safeApiCall
import com.solidplayer.core.data.parser.FileNameParser
import com.solidplayer.core.data.preference.DanmakuPreferenceStore
import com.solidplayer.core.data.scanner.MediaFileEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** 识别结果。**不做自动绑定决策**，决策表在 ViewModel 里，UI 才能按需弹窗（文档 §4.2）。 */
data class MatchOutcome(
    /** true = 已精确关联到某个弹幕库，`candidates` 只有 1 条，应直接自动绑定 */
    val isMatched: Boolean,
    /** 按可能性从高到低排序的候选 */
    val candidates: List<MatchResultV2>,
) {
    /**
     * 「无需询问用户即可直接绑定」的那条候选，没有就是 `null`。
     *
     * 判据必须**只有这一处**：媒体库的单文件识别与播放页的「点开即识别」共用它。
     * 两处各写一遍 `isMatched && candidates.size == 1` 的话，
     * 任何一处放宽（比如「多候选也挑第一条」）都会让另一处悄悄错绑到别的剧集上。
     */
    val autoBind: MatchResultV2?
        get() = candidates.singleOrNull()?.takeIf { isMatched }
}

/** 播放页自动识别（含本地预检、负缓存与同哈希复用）的精细结果。 */
sealed interface AutoIdentifyResult {
    /** 已成功绑定（或复用本地同哈希绑定），可直接加载弹幕 */
    data class Matched(val episodeId: Long, val reusedLocal: Boolean = false) : AutoIdentifyResult

    /** 0 候选未匹配（[fromCache] = true 表示命中 7 天负缓存，未发网络请求） */
    data class NotFound(val fromCache: Boolean) : AutoIdentifyResult

    /** 返回多个候选（或非精确单条），已写入内存缓存并标记 ambiguous，不再自动请求 */
    data class Ambiguous(
        val candidates: List<MatchResultV2>,
        val fromCache: Boolean,
    ) : AutoIdentifyResult

    /** 被本地非影视规则跳过自动识别（照常显示在列表，可随时手动匹配） */
    data class SkippedNonAnime(val reason: DanmakuEligibilityClassifier.SkipReason?) : AutoIdentifyResult

    /** 用户手动标记为无弹幕 / 不再自动识别 */
    data object Ignored : AutoIdentifyResult

    /** 服务端返回非法 episodeId */
    data object InvalidMatch : AutoIdentifyResult

    /** 传输层 / 鉴权 / 限流 / 读文件失败（不写负缓存） */
    data class Failed(val failure: ApiResult.Failure) : AutoIdentifyResult
}

/** 批量识别汇总，用于给用户一个可验收的结果。 */
data class BatchIdentifySummary(
    /** 输入文件数 */
    val total: Int,
    /** 成功绑定 episodeId 的文件数（含本地同哈希复用） */
    val matched: Int,
    /** 服务端返回了结果但没能绑定（无匹配 / 结果异常 / 同哈希负缓存） */
    val failed: Int,
    /** 本地阶段就放弃的（文件已删、权限失效、读指纹失败、本地非影视跳过） */
    val skipped: Int,
    /**
     * 失败的具体文件 id（P2：给「仅重试失败项」用）。
     *
     * **只活在内存里**，不落库：它是「上一次识别的结果」，重启后自然失效，
     * 而重试入口本来也只是为了让用户少等一遍全量识别。
     */
    val failedIds: List<Long> = emptyList(),
    /** 通过本地同哈希直接复用、未发网络请求的数量 */
    val reusedLocal: Int = 0,
    /** 因本地非影视规则跳过的数量（含在 [skipped] 中） */
    val skippedNonAnime: Int = 0,
) {
    val attempted: Int get() = total - skipped
}

/** 组好的一条批量请求，保留同一哈希对应的所有 mediaFileId 以便去重后统一回填。 */
private data class DeduplicatedBatchItem(
    val mediaFileIds: MutableList<Long>,
    val request: MatchRequest,
)

private data class CachedSearchEntry(
    val fetchedAt: Long,
    val animes: List<SearchEpisodesAnime>,
)

/**
 * 文件识别（文档 §4.2 / §9.1 / §9.2）。
 *
 * 承担三条路径：
 * - 播放页自动识别：[autoIdentifyForPlayback]（带负缓存、本地非影视预检、同哈希复用、Single-Flight）
 * - 单文件手动识别：[matchByHashAndName] / [matchByFileName]
 * - 批量识别：[identifyBatch]（本地过滤 + 同哈希复用 + 批内去重 + 负缓存回写）
 *
 * 所有路径统一经过 [DandanplayRateLimiter]，并在成功绑定时共用 [applyMatch] 回填目录表。
 */
@Singleton
class MatchRepository @Inject constructor(
    private val api: DandanplayApi,
    private val mediaFileDao: MediaFileDao,
    private val animeDao: AnimeDao,
    private val playHistoryDao: PlayHistoryDao,
    private val mediaRepository: MediaRepository,
    private val rateLimiter: DandanplayRateLimiter,
    private val candidateCache: MatchCandidateCache,
    private val preferenceStore: DanmakuPreferenceStore,
    @IoDispatcher private val io: CoroutineDispatcher,
) {

    /** 同一 fileHash 的并发 `/api/v2/match` 请求合并为一次。 */
    private val matchSingleFlight = SingleFlight<String, ApiResult<MatchOutcome>>()

    /** 手动搜索短时内存缓存（避免反复输入相同关键词重复打接口）。 */
    private val searchCache = object : LinkedHashMap<String, CachedSearchEntry>(SEARCH_CACHE_MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedSearchEntry>?): Boolean =
            size > SEARCH_CACHE_MAX
    }

    // ── 播放页自动识别（带六道节流闸门）──────────────────────────

    /**
     * 为播放页识别单个视频的弹幕库。
     *
     * @param skipNonAnime 是否启用本地非影视启发式预检
     * @param force `true` = 用户显式点击「重新尝试识别」，绕过负缓存与非影视预检，
     *   但仍保留同哈希本地复用、Single-Flight 与 429 限流保护。
     */
    suspend fun autoIdentifyForPlayback(
        entity: MediaFileEntity,
        skipNonAnime: Boolean = true,
        force: Boolean = false,
        knownDurationMs: Long = 0L,
    ): AutoIdentifyResult = withContext(io) {
        val now = System.currentTimeMillis()
        entity.episodeId?.let { existingEp ->
            return@withContext AutoIdentifyResult.Matched(existingEp, reusedLocal = true)
        }

        if (!force) {
            when (entity.matchState) {
                MatchState.IGNORED -> return@withContext AutoIdentifyResult.Ignored

                MatchState.AMBIGUOUS -> {
                    val cached = candidateCache.get(entity.id).orEmpty()
                    return@withContext AutoIdentifyResult.Ambiguous(cached, fromCache = true)
                }

                MatchState.NOT_FOUND -> if (entity.isNotFoundCoolingDown(now)) {
                    return@withContext AutoIdentifyResult.NotFound(fromCache = true)
                }

                MatchState.SKIPPED_AUTO -> if (skipNonAnime) {
                    return@withContext AutoIdentifyResult.SkippedNonAnime(reason = null)
                }
            }

            if (skipNonAnime) {
                val verdict = DanmakuEligibilityClassifier.classify(
                    displayName = entity.displayName,
                    folderPath = entity.folderPath ?: entity.relativePath,
                    durationMs = if (knownDurationMs > 0L) knownDurationMs else entity.durationMs,
                )
                if (verdict is DanmakuEligibilityClassifier.Result.Skip) {
                    mediaFileDao.updateMatchState(entity.id, MatchState.SKIPPED_AUTO, now, now)
                    return@withContext AutoIdentifyResult.SkippedNonAnime(verdict.reason)
                }
            }
        }

        // 先尝试利用已落库的 fileHash 做 0 网络、0 磁盘的本地同哈希复用
        val existingHash = entity.fileHash?.takeIf { it.isNotBlank() }
        if (existingHash != null) {
            tryReuseByHash(entity.id, existingHash, now, allowNegativeReuse = !force)?.let {
                return@withContext it
            }
        }

        // 真正要走网络前先检查全局 429 冷却，冷却期连 16MB 哈希都不必白算
        rateLimiter.checkAvailable()?.let { return@withContext AutoIdentifyResult.Failed(it) }

        val entry = mediaRepository.toEntry(entity)
        val fingerprint = try {
            mediaRepository.fingerprint(entry, knownDurationMs)
        } catch (e: Exception) {
            return@withContext AutoIdentifyResult.Failed(
                ApiResult.Failure(ApiResult.CODE_UNKNOWN, "读取文件失败：${e.message}", e),
            )
        }

        // 刚算出指纹（或之前未命中）再查一遍本地同哈希复用
        if (fingerprint.hash != existingHash) {
            tryReuseByHash(entity.id, fingerprint.hash, now, allowNegativeReuse = !force)?.let {
                return@withContext it
            }
        }

        val request = MatchRequest(
            fileName = entry.displayName,
            fileHash = fingerprint.hash,
            fileSize = entry.sizeBytes,
            videoDuration = fingerprint.durationSeconds,
            matchMode = MatchMode.HASH_AND_FILE_NAME,
        )

        val apiResult = matchSingleFlight.execute(fingerprint.hash) { requestMatch(request) }
        when (apiResult) {
            // 网络/鉴权/限流故障不写负缓存，避免短暂断网把有效番剧锁死 7 天
            is ApiResult.Failure -> AutoIdentifyResult.Failed(apiResult)

            is ApiResult.Success -> {
                val outcome = apiResult.data
                val pick = outcome.autoBind
                val checkedAt = System.currentTimeMillis()
                when {
                    pick != null -> {
                        if (pick.episodeId <= 0L) {
                            AutoIdentifyResult.InvalidMatch
                        } else {
                            applyMatch(entity.id, pick, MatchType.HASH, confidence = 1f)
                            AutoIdentifyResult.Matched(pick.episodeId, reusedLocal = false)
                        }
                    }

                    outcome.candidates.isNotEmpty() -> {
                        candidateCache.put(entity.id, outcome.candidates)
                        mediaFileDao.updateMatchState(entity.id, MatchState.AMBIGUOUS, checkedAt, checkedAt)
                        AutoIdentifyResult.Ambiguous(outcome.candidates, fromCache = false)
                    }

                    else -> {
                        candidateCache.remove(entity.id)
                        mediaFileDao.updateMatchState(entity.id, MatchState.NOT_FOUND, checkedAt, checkedAt)
                        AutoIdentifyResult.NotFound(fromCache = false)
                    }
                }
            }
        }
    }

    /** 尝试用本地已有同哈希记录复用绑定（或负缓存），未命中返回 `null`。 */
    private suspend fun tryReuseByHash(
        mediaFileId: Long,
        hash: String,
        now: Long,
        allowNegativeReuse: Boolean,
    ): AutoIdentifyResult? {
        val matched = mediaFileDao.findMatchedByHash(hash)
        val matchedEpId = matched?.episodeId
        if (matched != null && matchedEpId != null && matchedEpId > 0L) {
            val affected = mediaFileDao.updateMatch(
                id = mediaFileId,
                animeId = matched.animeId,
                episodeId = matchedEpId,
                matchType = MatchType.HASH,
                confidence = matched.confidence.coerceAtLeast(1f),
                now = now,
            )
            if (affected > 0) {
                candidateCache.remove(mediaFileId)
                return AutoIdentifyResult.Matched(matchedEpId, reusedLocal = true)
            }
        }
        if (allowNegativeReuse) {
            val recentNotFound = mediaFileDao.findRecentNotFoundByHash(
                hash = hash,
                since = now - MatchState.NOT_FOUND_TTL_MS,
            )
            if (recentNotFound != null) {
                mediaFileDao.updateMatchState(
                    id = mediaFileId,
                    matchState = MatchState.NOT_FOUND,
                    checkedAt = recentNotFound.matchCheckedAt,
                    now = now,
                )
                return AutoIdentifyResult.NotFound(fromCache = true)
            }
        }
        return null
    }

    // ── 单文件手动识别 ────────────────────────────────────────────

    /**
     * 走哈希 + 文件名识别（媒体库弹窗主动触发）。
     *
     * `matchMode` 固定用 `hashAndFileName`：服务端逻辑本身就是「先按 hash 精确查找，
     * 失败后按文件名模糊搜索」，一次调用覆盖两种策略，客户端不需要自己重试。
     */
    suspend fun matchByHashAndName(entry: MediaFileEntry): ApiResult<MatchOutcome> = withContext(io) {
        rateLimiter.checkAvailable()?.let { return@withContext it }

        val fingerprint = try {
            mediaRepository.fingerprint(entry)
        } catch (e: Exception) {
            return@withContext ApiResult.Failure(ApiResult.CODE_UNKNOWN, "读取文件失败：${e.message}", e)
        }
        val request = MatchRequest(
            fileName = entry.displayName,
            fileHash = fingerprint.hash,
            fileSize = entry.sizeBytes,
            videoDuration = fingerprint.durationSeconds,
            matchMode = MatchMode.HASH_AND_FILE_NAME,
        )
        matchSingleFlight.execute(fingerprint.hash) { requestMatch(request) }
    }

    /**
     * 「手填文件名」入口（P0 的验收路径之一）。
     *
     * 用户手里没有文件、或者文件在别处时，直接拿一个文件名去撞库。
     * 此时没有 hash，所以固定用 `fileNameOnly`，hash 字段留空、size 传 0。
     */
    suspend fun matchByFileName(fileName: String): ApiResult<MatchOutcome> = requestMatch(
        MatchRequest(
            fileName = fileName.trim(),
            fileHash = "",
            fileSize = 0L,
            videoDuration = 0,
            matchMode = MatchMode.FILE_NAME_ONLY,
        ),
    )

    private suspend fun requestMatch(request: MatchRequest): ApiResult<MatchOutcome> =
        safeApiCall(rateLimiter) { api.match(request) }
            .mapResponse { MatchOutcome(isMatched = it.isMatched, candidates = it.matches) }

    // ── 批量识别（带本地过滤 + 同哈希复用 + 批内去重 + 负缓存回写）──

    /**
     * 批量识别一批文件（文档 §9.2）。
     *
     * 流程：本地非影视预检 → 算指纹（三元组缓存）→ 本地同哈希复用 → 批内按 hash 去重
     * → 按 [DandanplayApi.BATCH_LIMIT] 切批 → 逐批提交 → 回填结果并写负缓存。
     *
     * 任何一批鉴权/网络/限流失败会**立刻中止**并原样返回失败，不继续打服务端（文档 §10）。
     * 中止前已回填的部分保留 —— 下次重跑时 `findUnmatched()` 天然只会捞剩下的。
     *
     * @param onProgress `(done, total)`，总数为「实际进入处理的条数」
     */
    suspend fun identifyBatch(
        entries: List<MediaFileEntry>,
        awaitResume: suspend () -> Unit = {},
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ApiResult<BatchIdentifySummary> = withContext(io) {
        if (entries.isEmpty()) {
            return@withContext ApiResult.Success(BatchIdentifySummary(0, 0, 0, 0))
        }

        val skipNonAnime = preferenceStore.preferences.first().skipNonAnimeAutoIdentify
        val now = System.currentTimeMillis()
        val dedupByHash = LinkedHashMap<String, DeduplicatedBatchItem>()

        var matched = 0
        var reusedLocal = 0
        var failed = 0
        var skipped = 0
        var skippedNonAnime = 0
        val failedIds = ArrayList<Long>()

        // 1. 本地预检 + 指纹 + 同哈希复用 + 批内去重
        for (entry in entries) {
            awaitResume()
            val entity = mediaFileDao.findByUri(entry.uriString)
            if (entity == null || entity.episodeId != null || entity.matchType == MatchType.MANUAL) {
                skipped++
                continue
            }

            if (entity.matchState == MatchState.IGNORED) {
                skipped++
                continue
            }

            if (skipNonAnime) {
                val verdict = DanmakuEligibilityClassifier.classify(
                    displayName = entity.displayName,
                    folderPath = entity.folderPath ?: entity.relativePath,
                    durationMs = entity.durationMs,
                )
                if (verdict is DanmakuEligibilityClassifier.Result.Skip) {
                    mediaFileDao.updateMatchState(entity.id, MatchState.SKIPPED_AUTO, now, now)
                    skipped++
                    skippedNonAnime++
                    continue
                }
            }

            val fingerprint = runCatching { mediaRepository.fingerprint(entry) }.getOrNull()
            if (fingerprint == null) {
                skipped++
                continue
            }

            // 本地同哈希复用：已绑定直接本地复制，7 天内无匹配直接记负缓存
            when (tryReuseByHash(entity.id, fingerprint.hash, now, allowNegativeReuse = true)) {
                is AutoIdentifyResult.Matched -> {
                    matched++
                    reusedLocal++
                    continue
                }

                is AutoIdentifyResult.NotFound -> {
                    failed++
                    failedIds += entity.id
                    continue
                }

                else -> Unit
            }

            // 批内按 hash 去重：同批多个相同文件只发一条请求
            val existing = dedupByHash[fingerprint.hash]
            if (existing != null) {
                existing.mediaFileIds += entity.id
            } else {
                dedupByHash[fingerprint.hash] = DeduplicatedBatchItem(
                    mediaFileIds = mutableListOf(entity.id),
                    request = MatchRequest(
                        fileName = entry.displayName,
                        fileHash = fingerprint.hash,
                        fileSize = entry.sizeBytes,
                        videoDuration = fingerprint.durationSeconds,
                        matchMode = MatchMode.HASH_AND_FILE_NAME,
                    ),
                )
            }
            onProgress(0, dedupByHash.values.sumOf { it.mediaFileIds.size })
        }

        val uniqueItems = dedupByHash.values.toList()
        val networkTotal = uniqueItems.sumOf { it.mediaFileIds.size }
        if (uniqueItems.isEmpty()) {
            return@withContext ApiResult.Success(
                BatchIdentifySummary(
                    total = entries.size,
                    matched = matched,
                    failed = failed,
                    skipped = skipped,
                    failedIds = failedIds,
                    reusedLocal = reusedLocal,
                    skippedNonAnime = skippedNonAnime,
                ),
            )
        }

        var done = 0
        val batches = BatchIdentifyPlanner.batches(uniqueItems, DandanplayApi.BATCH_LIMIT)
        batches.forEachIndexed { index, batch ->
            awaitResume()
            val transport = safeApiCall(rateLimiter) {
                api.matchBatch(BatchMatchRequest(batch.map { it.request }))
            }.mapResponse { it.results }

            when (transport) {
                // 鉴权失败 / 限流 / 网络不可达：立刻停，别继续打服务端
                is ApiResult.Failure -> {
                    onProgress(done, networkTotal)
                    return@withContext transport
                }

                is ApiResult.Success -> {
                    val checkedAt = System.currentTimeMillis()
                    val aligned = BatchIdentifyPlanner.align(batch, transport.data) { it.request.fileHash }
                    for ((item, response) in aligned) {
                        val result = response?.matchResult
                        val hasValidResult = response?.success == true && result != null
                        for (fileId in item.mediaFileIds) {
                            done++
                            val ok = hasValidResult &&
                                applyMatch(fileId, result!!, MatchType.HASH, confidence = 1f)
                            if (ok) {
                                matched++
                            } else {
                                mediaFileDao.updateMatchState(fileId, MatchState.NOT_FOUND, checkedAt, checkedAt)
                                failed++
                                failedIds += fileId
                            }
                            onProgress(done, networkTotal)
                        }
                    }
                }
            }

            // 批间间隔：官方明确提示调用过于频繁会触发拦截（文档 §10）
            if (index != batches.lastIndex) delay(BATCH_INTERVAL_MS)
        }

        ApiResult.Success(
            BatchIdentifySummary(
                total = entries.size,
                matched = matched,
                failed = failed,
                skipped = skipped,
                failedIds = failedIds,
                reusedLocal = reusedLocal,
                skippedNonAnime = skippedNonAnime,
            ),
        )
    }

    // ── 手动搜索兜底（带短时内存缓存 + 限流保护）──────────────────

    /**
     * 手动搜索：哈希与文件名都没命中时，用解析出的标题 + 集数调搜索接口（文档 §4.2）。
     */
    suspend fun searchEpisodes(
        animeKeyword: String,
        episode: String? = null,
    ): ApiResult<List<SearchEpisodesAnime>> {
        val keyword = animeKeyword.trim()
        if (keyword.isEmpty()) return ApiResult.Success(emptyList())

        val cacheKey = "${keyword.lowercase()}|${episode?.trim().orEmpty()}"
        val now = System.currentTimeMillis()
        synchronized(searchCache) {
            searchCache[cacheKey]?.takeIf { now - it.fetchedAt < SEARCH_CACHE_TTL_MS }?.let {
                return ApiResult.Success(it.animes)
            }
        }

        val result = safeApiCall(rateLimiter) { api.searchEpisodes(anime = keyword, episode = episode) }
            .mapResponse { it.animes }
        if (result is ApiResult.Success) {
            synchronized(searchCache) {
                searchCache[cacheKey] = CachedSearchEntry(System.currentTimeMillis(), result.data)
            }
        }
        return result
    }

    /** 用文件名解析结果直接发起搜索，省掉调用方自己拼关键词。 */
    suspend fun searchByFileName(rawFileName: String): ApiResult<List<SearchEpisodesAnime>> {
        val parsed = FileNameParser.parse(rawFileName)
        return searchEpisodes(parsed.searchKeyword(), parsed.episode)
    }

    // ── 候选缓存与状态管理 ────────────────────────────────────────

    fun cachedCandidates(mediaFileId: Long): List<MatchResultV2>? = candidateCache.get(mediaFileId)

    /** 查询本地目录表中已记录的作品标题与剧集标题（纯本地查询，不发网络请求）。 */
    suspend fun findCatalogLabel(animeId: Long?, episodeId: Long?): Pair<String?, String?> = withContext(io) {
        val animeTitle = animeId?.let { animeDao.findAnime(it)?.title }
        val episodeTitle = episodeId?.let { animeDao.findEpisode(it)?.episodeTitle }
        animeTitle to episodeTitle
    }

    /** 记录媒体库单文件识别产生的多候选/无匹配状态，防止之后再重复自动请求。 */
    suspend fun recordNonExactOutcome(mediaFileId: Long, candidates: List<MatchResultV2>) = withContext(io) {
        val now = System.currentTimeMillis()
        if (candidates.isNotEmpty()) {
            candidateCache.put(mediaFileId, candidates)
            mediaFileDao.updateMatchState(mediaFileId, MatchState.AMBIGUOUS, now, now)
        } else {
            candidateCache.remove(mediaFileId)
            mediaFileDao.updateMatchState(mediaFileId, MatchState.NOT_FOUND, now, now)
        }
    }

    /** 用户手动标记某视频「无弹幕（不再自动识别）」或恢复为「待识别」。 */
    suspend fun setIgnored(mediaFileId: Long, ignored: Boolean) = withContext(io) {
        val state = if (ignored) MatchState.IGNORED else MatchState.PENDING
        if (ignored) candidateCache.remove(mediaFileId)
        mediaFileDao.setUserMatchState(mediaFileId, state, System.currentTimeMillis())
        Unit
    }

    // ── 结果回填 ──────────────────────────────────────────────────

    /**
     * 写入自动识别结果。**`manual` 优先**：已有的手动绑定不会被自动识别覆盖（文档 §7.2）。
     *
     * @return true = 真的写进去了（false 表示被 `manual` 保护挡下，或 episodeId 非法）
     */
    suspend fun persistMatch(
        mediaFileId: Long,
        result: MatchResultV2,
        matchType: String = MatchType.HASH,
        confidence: Float = 1f,
    ): Boolean = withContext(io) { applyMatch(mediaFileId, result, matchType, confidence) }

    /**
     * 用户从**匹配候选**里选一条：写 manual 标记（此后不再被自动识别覆盖）+ 落目录表。
     */
    suspend fun bindManually(mediaFileId: Long, result: MatchResultV2): Boolean = withContext(io) {
        val episodeId = result.episodeId.takeIf { it > 0L } ?: return@withContext false
        val animeId = result.animeId.takeIf { it > 0L }
        upsertCatalog(animeId, result.animeTitle, episodeId, result.episodeTitle, result.type, result.imageUrl)
        mediaFileDao.bindManually(mediaFileId, animeId, episodeId, System.currentTimeMillis())
        applyServerShift(mediaFileId, result.shift)
        candidateCache.remove(mediaFileId)
        true
    }

    /**
     * 用户从**搜索结果**里选定某一集：写 manual 标记 + 落目录表。
     *
     * 搜索响应里没有海报，`imageUrl` 留空 —— 目录表里的海报只用于展示，缺了不影响识别。
     */
    suspend fun bindFromSearch(
        mediaFileId: Long,
        anime: SearchEpisodesAnime,
        episode: SearchEpisodeDetails,
    ): Boolean = withContext(io) {
        if (episode.episodeId <= 0L) return@withContext false
        val animeId = anime.animeId.takeIf { it > 0L }
        upsertCatalog(animeId, anime.animeTitle, episode.episodeId, episode.episodeTitle, anime.type, null)
        mediaFileDao.bindManually(mediaFileId, animeId, episode.episodeId, System.currentTimeMillis())
        candidateCache.remove(mediaFileId)
        true
    }

    private suspend fun applyMatch(
        mediaFileId: Long,
        result: MatchResultV2,
        matchType: String,
        confidence: Float,
    ): Boolean {
        val episodeId = result.episodeId.takeIf { it > 0L } ?: return false
        val animeId = result.animeId.takeIf { it > 0L }
        val affected = mediaFileDao.updateMatch(
            id = mediaFileId,
            animeId = animeId,
            episodeId = episodeId,
            matchType = matchType,
            confidence = confidence,
            now = System.currentTimeMillis(),
        )
        if (affected <= 0) return false
        upsertCatalog(animeId, result.animeTitle, episodeId, result.episodeTitle, result.type, result.imageUrl)
        applyServerShift(mediaFileId, result.shift)
        candidateCache.remove(mediaFileId)
        return true
    }

    private suspend fun applyServerShift(mediaFileId: Long, shiftSeconds: Double) {
        val offsetMs = MatchShift.toOffsetMs(shiftSeconds)
        if (offsetMs == 0L) return
        playHistoryDao.insertOffsetIfAbsent(
            PlayHistoryEntity(
                mediaFileId = mediaFileId,
                danmakuOffsetMs = offsetMs,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun upsertCatalog(
        animeId: Long?,
        animeTitle: String?,
        episodeId: Long?,
        episodeTitle: String?,
        animeType: String?,
        imageUrl: String?,
    ) {
        if (animeId == null) return
        animeDao.upsertAnime(
            AnimeEntity(
                animeId = animeId,
                title = animeTitle.orEmpty().ifBlank { UNKNOWN_ANIME_TITLE },
                type = animeType,
                imageUrl = imageUrl,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        if (episodeId == null) return
        animeDao.upsertEpisodes(
            listOf(
                EpisodeEntity(
                    episodeId = episodeId,
                    animeId = animeId,
                    episodeTitle = episodeTitle,
                ),
            ),
        )
    }

    private companion object {
        /** 单批之间的间隔，避免批量识别把服务端打满（文档 §10） */
        const val BATCH_INTERVAL_MS = 500L

        const val SEARCH_CACHE_MAX = 32
        const val SEARCH_CACHE_TTL_MS = 10L * 60L * 1000L

        const val UNKNOWN_ANIME_TITLE = "未知作品"
    }
}
