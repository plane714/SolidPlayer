package com.solidplayer.ui.player

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solidplayer.R
import com.solidplayer.core.danmaku.model.DanmakuConfig
import com.solidplayer.core.danmaku.model.DanmakuTimeline
import com.solidplayer.core.data.credential.DandanplayCredentialRepository
import com.solidplayer.core.data.db.MediaFileEntity
import com.solidplayer.core.data.di.ApplicationScope
import com.solidplayer.core.data.network.ApiResult
import com.solidplayer.core.data.network.dto.MatchResultV2
import com.solidplayer.core.data.preference.AutoIdentifyMode
import com.solidplayer.core.data.preference.DanmakuPreferenceCodec
import com.solidplayer.core.data.preference.DanmakuPreferenceStore
import com.solidplayer.core.data.preference.DanmakuPreferences
import com.solidplayer.core.data.preference.PlaybackPreferenceStore
import com.solidplayer.core.data.preference.PlaybackPreferences
import com.solidplayer.core.data.preference.SubtitlePreferenceCodec
import com.solidplayer.core.data.preference.SubtitlePreferenceStore
import com.solidplayer.core.data.preference.SubtitlePreferences
import com.solidplayer.core.data.repository.AutoIdentifyResult
import com.solidplayer.core.data.repository.DanmakuRepository
import com.solidplayer.core.data.repository.MatchRepository
import com.solidplayer.core.data.repository.MediaRepository
import com.solidplayer.core.data.repository.PlaybackYieldGate
import com.solidplayer.core.data.scanner.SidecarSubtitleFinder
import com.solidplayer.core.player.ExternalFontSource
import com.solidplayer.core.player.ExternalSubtitleSource
import com.solidplayer.core.player.SubtitleMimeTypes
import com.solidplayer.ui.common.UiText
import com.solidplayer.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** 连播列表里的一项。 */
data class PlaylistEntry(
    val mediaFileId: Long,
    /** 集数，可能是 `C1` / `O1` 这类非纯数字；取不到就是 null */
    val episodeNumber: String?,
    /** 展示用标题：优先剧集名，退化为文件名 */
    val title: String,
)

data class PlayerUiState(
    val ready: Boolean = false,
    val fileName: String = "",
    val uri: String? = null,
    /** 与视频同目录发现的外挂字幕列表（.ass / .ssa / .srt / .vtt） */
    val externalSubtitles: List<ExternalSubtitleSource> = emptyList(),
    /** 与视频同目录或 Fonts/ 子目录发现的外置字体列表（供 libass 渲染 ASS） */
    val externalFonts: List<ExternalFontSource> = emptyList(),
    val episodeId: Long? = null,
    /** 已绑定作品与剧集名（用于设置面板展示弹幕来源，纯本地查表） */
    val matchedAnimeTitle: String? = null,
    val matchedEpisodeTitle: String? = null,
    /** 多候选内存缓存（允许在播放页设置面板内免联网直接点选绑定） */
    val cachedCandidates: List<MatchResultV2> = emptyList(),
    /** 是否正在执行弹幕库识别（用于面板内按钮防重与加载反馈） */
    val identifying: Boolean = false,
    val startPositionMs: Long = 0L,
    /** 弹幕样式偏好（全局，来自 DataStore）。开关也在这里面 —— P2 起是持久的。 */
    val danmakuPrefs: DanmakuPreferences = DanmakuPreferences(),
    /** 字幕样式偏好（全局，来自 DataStore）。作用于播放页独立的 SubtitleView 字幕层。 */
    val subtitlePrefs: SubtitlePreferences = SubtitlePreferences(),
    /** 播放省电偏好（全局，来自 DataStore）。 */
    val playbackPrefs: PlaybackPreferences = PlaybackPreferences(),
    val offsetMs: Long = 0L,
    /** 服务端返回的弹幕条数 */
    val danmakuCount: Int = 0,
    /** 被屏蔽词挡掉的条数 */
    val blockedCount: Int = 0,
    val danmakuStatus: UiText = UiText.res(R.string.player_status_preparing),
    val timeline: DanmakuTimeline? = null,
    /** 当前倍速。不持久化：它是「这一次观看」的参数，不是偏好 */
    val speed: Float = 1f,
    /** 同番剧连播列表（按集数排序，含当前文件）；未识别出番剧时为 null */
    val playlist: List<PlaylistEntry>? = null,
    /** 当前文件在连播列表里的下标；-1 表示不在列表里（未识别） */
    val currentIndex: Int = -1,
    val message: UiText? = null,
) {
    val danmakuEnabled: Boolean get() = danmakuPrefs.enabled

    val danmakuConfig: DanmakuConfig get() = danmakuPrefs.config

    val nextEpisodeId: Long? get() = playlist?.getOrNull(currentIndex + 1)?.mediaFileId

    /** 下一集的标题，用作「下一集」按钮的无障碍描述。 */
    val nextEpisodeTitle: String? get() = playlist?.getOrNull(currentIndex + 1)?.title

    val prevEpisodeId: Long? get() = playlist?.getOrNull(currentIndex - 1)?.mediaFileId

    /** 「第 7 集 / 共 12 集」；没有列表或集数解析不出来时为 null。 */
    val episodeLabel: UiText?
        get() {
            val list = playlist ?: return null
            val number = list.getOrNull(currentIndex)?.episodeNumber ?: return null
            if (number.isBlank()) return null
            return UiText.res(R.string.player_episode_label, number, list.size)
        }
}

/**
 * 播放页（文档 §9.1）。
 *
 * 关键设计：**播放器启动不等待弹幕拉取**。
 * 第 6 步启动播放器与第 7 步拉弹幕是并行的，弹幕晚到就晚渲染，绝不阻塞起播；
 * 网络慢的时候用户先看到画面，弹幕随后出现。
 *
 * 识别（`match`）也走同一条原则 —— **点开即识别**（见 [identifyAndLoad]）：
 * 全机扫描只做本地入库、一个请求都不发，用户真正点开某个文件时才为它发一次识别。
 *
 * P2 起弹幕样式（透明度 / 字号 / 滚动速度 / 开关 / 屏蔽词）统一从
 * [DanmakuPreferenceStore] 派生，改完立即作用于当前画面，同时成为下次打开的默认值。
 */
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val mediaRepository: MediaRepository,
    private val danmakuRepository: DanmakuRepository,
    private val matchRepository: MatchRepository,
    private val credentialRepository: DandanplayCredentialRepository,
    private val preferenceStore: DanmakuPreferenceStore,
    private val subtitleStore: SubtitlePreferenceStore,
    private val playbackStore: PlaybackPreferenceStore,
    private val playbackYieldGate: PlaybackYieldGate,
    @ApplicationScope private val appScope: CoroutineScope,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    /** 可变的：支持「下一集」原地换源，不重建页面（见 [switchEpisode]）。 */
    private var mediaFileId: Long = savedStateHandle.get<Long>(Routes.PLAYER_ARG_ID) ?: 0L

    /** 当前已加载到的媒体实体，供关闭弹幕后中途开启时按需懒加载。 */
    private var currentEntity: MediaFileEntity? = null

    /** 记录哪个 mediaFileId 已启动过弹幕识别/拉取，防止偏好流重复触发。 */
    private var danmakuWorkStartedForId: Long? = null

    /** 记录哪个 mediaFileId 已完成外置字体加载/确认无需加载，关闭 ASS 特效起播时延迟到开启再加载。 */
    private var externalFontsLoadedForId: Long? = null

    /** 用于向后台批量识别宣告本播放页正在积极播片。 */
    private val yieldToken = Any()

    /** 由播放器回调回传的精确时长（ms），供未匹配视频复用免去 MediaMetadataRetriever 二次探测。 */
    private var knownDurationMs: Long = 0L

    /** 当前挂起或运行中的弹幕识别管线任务，切集或手动重识时先取消旧任务。 */
    private var danmakuPipelineJob: Job? = null

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            preferenceStore.preferences.collect { prefs ->
                _state.update { it.copy(danmakuPrefs = prefs) }
                // 懒加载：若打开视频时弹幕关闭而跳过请求，用户中途开启弹幕时再按需识别与拉取
                val entity = currentEntity
                if (prefs.enabled &&
                    entity != null &&
                    entity.id == mediaFileId &&
                    danmakuWorkStartedForId != mediaFileId
                ) {
                    launchDanmakuPipeline(entity, prefs)
                }
            }
        }
        viewModelScope.launch {
            subtitleStore.preferences.collect { prefs ->
                _state.update { it.copy(subtitlePrefs = prefs) }
            }
        }
        viewModelScope.launch {
            playbackStore.preferences.collect { prefs ->
                _state.update { it.copy(playbackPrefs = prefs) }
            }
        }
        loadMedia()
    }

    private fun loadMedia() {
        viewModelScope.launch {
            // ★ 先钉住本次要加载的文件：识别/拉弹幕都要跨网络，期间用户可能已经
            // switchEpisode 换成下一集了。所有状态写回都要拿它跟当前 mediaFileId 比一次。
            val target = mediaFileId
            val entity = mediaRepository.findById(target)
            if (entity == null) {
                _state.update {
                    it.copy(ready = false, message = UiText.res(R.string.player_error_media_not_found))
                }
                return@launch
            }

            if (target != mediaFileId) return@launch
            currentEntity = entity
            danmakuWorkStartedForId = null
            externalFontsLoadedForId = null
            knownDurationMs = 0L
            danmakuPipelineJob?.cancel()
            danmakuPipelineJob = null

            val prefs = preferenceStore.preferences.first()
            val subtitlePrefs = subtitleStore.preferences.first()
            val offset = danmakuRepository.danmakuOffset(target)
            val startPosition = danmakuRepository.playPosition(target)
            val (externalSubtitles, externalFonts, fontsResolved) =
                loadSidecarAssets(entity, loadFonts = subtitlePrefs.assNativeStyleEnabled)
            if (fontsResolved && target == mediaFileId) {
                externalFontsLoadedForId = target
            }
            val playlist = loadPlaylist(entity)
            val (animeTitle, episodeTitle) = matchRepository.findCatalogLabel(entity.animeId, entity.episodeId)
            val cachedCandidates = if (entity.episodeId == null) {
                matchRepository.cachedCandidates(target).orEmpty()
            } else {
                emptyList()
            }

            val initialStatus = when {
                !prefs.enabled -> UiText.res(R.string.player_status_danmaku_disabled)
                entity.episodeId != null -> UiText.res(R.string.player_status_loading)
                prefs.autoIdentifyMode == AutoIdentifyMode.MANUAL_ONLY ->
                    UiText.res(R.string.player_status_manual_only)
                else -> UiText.res(R.string.player_status_identifying)
            }

            updateIfCurrent(target) {
                it.copy(
                    ready = true,
                    fileName = entity.displayName,
                    uri = entity.uri,
                    externalSubtitles = externalSubtitles,
                    externalFonts = externalFonts,
                    episodeId = entity.episodeId,
                    matchedAnimeTitle = animeTitle,
                    matchedEpisodeTitle = episodeTitle,
                    cachedCandidates = cachedCandidates,
                    identifying = false,
                    startPositionMs = startPosition,
                    offsetMs = offset,
                    playlist = playlist,
                    currentIndex = playlist?.indexOfFirst { entry -> entry.mediaFileId == target } ?: -1,
                    danmakuStatus = initialStatus,
                )
            }

            // NEW 角标「点开即消」：进页就算打开过。写库会让媒体库的 Room Flow 重发，
            // 于是详情页行内的 NEW 与首页文件夹角标会自动各减一个。
            //
            // 放在这里而不是 onDispose：onDispose 在「下一集」原地换源时**不会触发**，
            // 而切过去的那一集同样已经被用户打开了。
            mediaRepository.markViewed(entity.id)

            // 闸门 1：用户关闭了弹幕时零请求、零哈希计算；中途打开开关再按需加载
            if (!prefs.enabled) return@launch

            launchDanmakuPipeline(entity, prefs)
        }
    }

    private fun launchDanmakuPipeline(
        entity: MediaFileEntity,
        prefs: DanmakuPreferences,
        forceIdentify: Boolean = false,
    ) {
        danmakuPipelineJob?.cancel()
        danmakuPipelineJob = viewModelScope.launch {
            startDanmakuPipeline(entity, prefs, forceIdentify)
        }
    }

    private suspend fun startDanmakuPipeline(
        entity: MediaFileEntity,
        prefs: DanmakuPreferences,
        forceIdentify: Boolean = false,
    ) {
        val target = entity.id
        if (target != mediaFileId) return
        danmakuWorkStartedForId = target

        val episodeId = entity.episodeId
        if (episodeId != null) {
            updateIfCurrent(target) { it.copy(danmakuStatus = UiText.res(R.string.player_status_loading)) }
            loadTimeline(episodeId)
            return
        }

        if (!forceIdentify && prefs.autoIdentifyMode == AutoIdentifyMode.MANUAL_ONLY) {
            updateIfCurrent(target) { it.copy(danmakuStatus = UiText.res(R.string.player_status_manual_only)) }
            return
        }

        if (AutoIdentifyDeferPolicy.shouldDefer(
                episodeId = entity.episodeId,
                matchType = entity.matchType,
                matchState = entity.matchState,
                matchCheckedAt = entity.matchCheckedAt,
                forceIdentify = forceIdentify,
                nowMs = System.currentTimeMillis(),
            )
        ) {
            delay(AutoIdentifyDeferPolicy.AUTO_IDENTIFY_DEFER_MS)
            if (target != mediaFileId) return
            if (!_state.value.danmakuEnabled) {
                if (danmakuWorkStartedForId == target) danmakuWorkStartedForId = null
                return
            }
        }

        updateIfCurrent(target) { it.copy(danmakuStatus = UiText.res(R.string.player_status_identifying)) }
        identifyAndLoad(
            entity = entity,
            skipNonAnime = prefs.skipNonAnimeAutoIdentify,
            force = forceIdentify,
        )
    }

    // ── 点开即识别（带六道节流闸门）──────────────────────────────

    /**
     * 供播放页显式触发一次手动重识（绕过负缓存与非影视预检，仍受限流保护）。
     */
    fun manualRetryIdentify() {
        if (_state.value.identifying) return
        val entity = currentEntity ?: return
        if (entity.id != mediaFileId) return
        val prefs = _state.value.danmakuPrefs
        launchDanmakuPipeline(entity, prefs, forceIdentify = true)
    }

    /**
     * 在播放页侧边面板直接选定内存缓存的多候选之一：
     * **0 次额外 match API 调用**，写 manual 绑定后立即拉取弹幕并更新连播列表。
     */
    fun selectCachedCandidate(candidate: MatchResultV2) {
        val target = mediaFileId
        if (candidate.episodeId <= 0L) return
        viewModelScope.launch {
            val ok = matchRepository.bindManually(target, candidate)
            if (!ok) return@launch
            val updated = mediaRepository.findById(target)
            if (updated != null && target == mediaFileId) {
                currentEntity = updated
            }
            val playlist = updated?.let { loadPlaylist(it) }
            val boundLabel = listOfNotNull(
                candidate.animeTitle?.takeIf { it.isNotBlank() },
                candidate.episodeTitle?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            updateIfCurrent(target) {
                it.copy(
                    episodeId = candidate.episodeId,
                    matchedAnimeTitle = candidate.animeTitle,
                    matchedEpisodeTitle = candidate.episodeTitle,
                    cachedCandidates = emptyList(),
                    playlist = playlist ?: it.playlist,
                    currentIndex = playlist?.indexOfFirst { entry -> entry.mediaFileId == target }
                        ?: it.currentIndex,
                    danmakuStatus = UiText.res(R.string.player_status_loading),
                    message = if (boundLabel.isNotBlank()) {
                        UiText.res(R.string.player_panel_source_bound, boundLabel)
                    } else {
                        null
                    },
                )
            }
            loadTimeline(candidate.episodeId)
        }
    }

    private suspend fun identifyAndLoad(
        entity: MediaFileEntity,
        skipNonAnime: Boolean,
        force: Boolean,
    ) {
        val target = entity.id

        if (!credentialRepository.isConfigured.first()) {
            updateIfCurrent(target) {
                it.copy(
                    identifying = false,
                    danmakuStatus = UiText.res(R.string.player_status_credential_missing),
                )
            }
            return
        }

        updateIfCurrent(target) { it.copy(identifying = true) }

        when (
            val result = matchRepository.autoIdentifyForPlayback(
                entity = entity,
                skipNonAnime = skipNonAnime,
                force = force,
                knownDurationMs = knownDurationMs,
            )
        ) {
            is AutoIdentifyResult.Matched -> {
                val updated = mediaRepository.findById(target)
                if (updated != null && target == mediaFileId) {
                    currentEntity = updated
                }
                val playlist = updated?.let { loadPlaylist(it) }
                val (animeTitle, episodeTitle) = matchRepository.findCatalogLabel(
                    updated?.animeId,
                    result.episodeId,
                )
                updateIfCurrent(target) {
                    it.copy(
                        identifying = false,
                        episodeId = result.episodeId,
                        matchedAnimeTitle = animeTitle,
                        matchedEpisodeTitle = episodeTitle,
                        cachedCandidates = emptyList(),
                        playlist = playlist ?: it.playlist,
                        currentIndex = playlist?.indexOfFirst { entry -> entry.mediaFileId == target }
                            ?: it.currentIndex,
                        danmakuStatus = UiText.res(R.string.player_status_loading),
                    )
                }
                loadTimeline(result.episodeId)
            }

            is AutoIdentifyResult.NotFound -> updateIfCurrent(target) {
                it.copy(
                    identifying = false,
                    cachedCandidates = emptyList(),
                    danmakuStatus = UiText.res(R.string.player_status_no_match),
                )
            }

            is AutoIdentifyResult.Ambiguous -> updateIfCurrent(target) {
                it.copy(
                    identifying = false,
                    cachedCandidates = result.candidates,
                    danmakuStatus = UiText.res(R.string.player_status_ambiguous),
                )
            }

            is AutoIdentifyResult.SkippedNonAnime -> updateIfCurrent(target) {
                it.copy(
                    identifying = false,
                    danmakuStatus = UiText.res(R.string.player_status_skipped_non_anime),
                )
            }

            AutoIdentifyResult.Ignored -> updateIfCurrent(target) {
                it.copy(
                    identifying = false,
                    danmakuStatus = UiText.res(R.string.player_status_ignored),
                )
            }

            AutoIdentifyResult.InvalidMatch -> updateIfCurrent(target) {
                it.copy(
                    identifying = false,
                    danmakuStatus = UiText.res(R.string.player_status_match_invalid),
                )
            }

            is AutoIdentifyResult.Failed -> {
                val failure = result.failure
                val statusText = if (failure.isRateLimited) {
                    UiText.res(R.string.player_status_rate_limited)
                } else {
                    describe(failure)
                }
                updateIfCurrent(target) {
                    it.copy(
                        identifying = false,
                        danmakuStatus = statusText,
                        message = describe(failure),
                    )
                }
            }
        }
    }


    // ── 连播（「下一集」）──────────────────────────────────────────

    /**
     * 拼连播列表：同番剧下已识别的文件，按集数排序。
     *
     * 未识别出番剧（`animeId`/`episodeId` 为空）时返回 null ——
     * 这时「下一集」无从谈起，UI 直接把按钮置灰，而不是猜一个顺序。
     */
    private suspend fun loadPlaylist(entity: MediaFileEntity): List<PlaylistEntry>? {
        val animeId = entity.animeId ?: return null
        if (entity.episodeId == null) return null

        return mediaRepository.siblingsOf(animeId).map { display ->
            PlaylistEntry(
                mediaFileId = display.file.id,
                episodeNumber = display.episodeNumber,
                title = display.episodeTitle?.takeIf { it.isNotBlank() } ?: display.file.displayName,
            )
        }
    }

    /**
     * 切到另一集（「下一集」按钮 / 播完自动连播）。
     *
     * **刻意不走导航**：复用同一个 PlayerScreen 与同一个 `ExoPlayer` 实例。
     * 如果改成 `navigate(player/{id})`，每次切集都会把播放器与弹幕引擎重建一遍 ——
     * 表现为大约几百毫秒的黑屏，以及方向与系统栏的重设闪烁。
     *
     * 代价：导航参数 `player/{mediaFileId}` 会停留在用户最初点进来的那一集，
     * 若此刻发生进程重建会从那一集开始。进度本身按文件存库，不会丢。
     */
    fun switchEpisode(mediaFileId: Long) {
        if (mediaFileId == this.mediaFileId) return
        this.mediaFileId = mediaFileId
        this.currentEntity = null
        this.danmakuWorkStartedForId = null
        this.externalFontsLoadedForId = null
        this.knownDurationMs = 0L
        this.danmakuPipelineJob?.cancel()
        this.danmakuPipelineJob = null

        // 先把状态清成「准备中」，让 UI 立刻退出上一集的弹幕与进度；
        // uri 置空会让播放侧的 LaunchedEffect 等新 uri 到位后再起播
        _state.update {
            it.copy(
                ready = false,
                uri = null,
                externalSubtitles = emptyList(),
                externalFonts = emptyList(),
                episodeId = null,
                matchedAnimeTitle = null,
                matchedEpisodeTitle = null,
                cachedCandidates = emptyList(),
                identifying = false,
                startPositionMs = 0L,
                timeline = null,
                danmakuCount = 0,
                blockedCount = 0,
                danmakuStatus = UiText.res(R.string.player_status_preparing),
                message = null,
            )
        }
        loadMedia()
    }

    fun setSpeed(speed: Float) {
        _state.update { it.copy(speed = speed.coerceIn(MIN_SPEED, MAX_SPEED)) }
    }

    // ── 弹幕加载 ─────────────────────────────────────────────────

    fun reloadDanmaku() {
        val episodeId = _state.value.episodeId ?: return
        val cooldown = danmakuRepository.remainingReloadCooldownSeconds(episodeId)
        if (cooldown > 0L) {
            _state.update {
                it.copy(message = UiText.res(R.string.player_error_reload_cooldown, cooldown))
            }
            return
        }
        loadTimeline(episodeId, forceRefresh = true)
    }

    private fun loadTimeline(episodeId: Long, forceRefresh: Boolean = false) {
        val target = mediaFileId
        if (forceRefresh) {
            updateIfCurrent(target) {
                it.copy(danmakuStatus = UiText.res(R.string.player_status_reloading))
            }
        }
        viewModelScope.launch {
            when (val result = danmakuRepository.loadTimeline(episodeId, forceRefresh)) {
                is ApiResult.Success -> {
                    val data = result.data
                    updateIfCurrent(target) {
                        it.copy(
                            timeline = data.timeline,
                            danmakuCount = data.count,
                            blockedCount = data.blocked,
                            danmakuStatus = describeLoad(
                                count = data.count,
                                blocked = data.blocked,
                                fromCache = data.fromCache,
                                staleFallback = data.staleFallback,
                            ),
                        )
                    }
                }

                is ApiResult.Failure -> updateIfCurrent(target) {
                    it.copy(
                        timeline = DanmakuTimeline.EMPTY,
                        danmakuCount = 0,
                        blockedCount = 0,
                        danmakuStatus = if (result.isRateLimited) {
                            UiText.res(R.string.player_status_rate_limited)
                        } else {
                            UiText.res(R.string.player_status_load_failed)
                        },
                        message = describe(result),
                    )
                }
            }
        }
    }

    /**
     * 只在「这次异步结果对应的文件仍然是当前播放的文件」时才写状态。
     *
     * 识别与拉弹幕都要跨网络，用户完全可能在等待期间按了「下一集」——
     * 迟到的结果若照写不误，下一集的开头就会短暂出现上一集的弹幕与进度。
     */
    private inline fun updateIfCurrent(mediaFileId: Long, transform: (PlayerUiState) -> PlayerUiState) {
        if (mediaFileId != this.mediaFileId) return
        _state.update(transform)
    }

    private fun describeLoad(
        count: Int,
        blocked: Int,
        fromCache: Boolean,
        staleFallback: Boolean,
    ): UiText = when {
        count == 0 -> UiText.res(R.string.player_status_episode_empty)
        staleFallback && blocked > 0 ->
            UiText.res(R.string.player_status_danmaku_count_blocked_stale, count, blocked)
        staleFallback -> UiText.res(R.string.player_status_danmaku_count_stale, count)
        blocked > 0 && fromCache ->
            UiText.res(R.string.player_status_danmaku_count_blocked_cache, count, blocked)
        blocked > 0 -> UiText.res(R.string.player_status_danmaku_count_blocked, count, blocked)
        fromCache -> UiText.res(R.string.player_status_danmaku_count_cache, count)
        else -> UiText.res(R.string.player_status_danmaku_count, count)
    }

    // ── 弹幕样式（P2）────────────────────────────────────────────
    //
    // 三个样式参数走「先改内存、松手再落库」两段式：
    //
    // 1. `Slider` 是**完全受控**的组件 —— 拖动时它只把新值通过 `onValueChange` 抛出来，
    //    自己不记住（Material3 的 `dispatchRawDelta` 里，只要 `onValueChange != null`
    //    就不写内部 `value`）。所以「改一下 → 写 DataStore → 等 Flow 绕一圈回来 → 界面刷新」
    //    这种写法会让滑杆要等一次磁盘往返才动，拖起来发滞；更糟的是只要链路里任何一环
    //    没把值原样写回去，滑杆就**一动不动**。
    // 2. 因此这里同步更新 `_state`（当帧就能看到滑杆跟手 + 弹幕即时预览），
    //    真正的持久化留到 [`persistDanmakuStyle`]，由滑杆的 `onValueChangeFinished` 触发。

    fun toggleDanmaku() {
        val enabled = _state.value.danmakuEnabled
        viewModelScope.launch { preferenceStore.setEnabled(!enabled) }
    }

    fun setAlphaPercent(percent: Int) {
        val value = percent.coerceIn(
            DanmakuPreferenceCodec.MIN_ALPHA_PERCENT,
            DanmakuPreferenceCodec.MAX_ALPHA_PERCENT,
        )
        _state.update { it.copy(danmakuPrefs = it.danmakuPrefs.copy(alphaPercent = value)) }
    }

    fun setTextScalePercent(percent: Int) {
        val value = percent.coerceIn(
            DanmakuPreferenceCodec.MIN_TEXT_SCALE_PERCENT,
            DanmakuPreferenceCodec.MAX_TEXT_SCALE_PERCENT,
        )
        _state.update { it.copy(danmakuPrefs = it.danmakuPrefs.copy(textScalePercent = value)) }
    }

    fun setScrollSeconds(seconds: Float) {
        val value = if (seconds.isNaN()) {
            DanmakuPreferenceCodec.DEFAULT_SCROLL_SECONDS
        } else {
            seconds.coerceIn(
                DanmakuPreferenceCodec.MIN_SCROLL_SECONDS,
                DanmakuPreferenceCodec.MAX_SCROLL_SECONDS,
            )
        }
        _state.update { it.copy(danmakuPrefs = it.danmakuPrefs.copy(scrollSeconds = value)) }
    }

    /**
     * 描边宽度（dp），0 = 实心。
     *
     * 内存里保留滑杆抛来的连续值（拖动跟手），**量化到 0.1dp 只在落库时做**
     * （见 [DanmakuPreferenceStore.setStyle]）—— 否则拖到手感会一格一格跳。
     */
    fun setStrokeWidthDp(dp: Float) {
        val value = if (dp.isNaN()) {
            DanmakuPreferenceCodec.DEFAULT_STROKE_DP
        } else {
            dp.coerceIn(
                DanmakuPreferenceCodec.MIN_STROKE_DP,
                DanmakuPreferenceCodec.MAX_STROKE_DP,
            )
        }
        _state.update { it.copy(danmakuPrefs = it.danmakuPrefs.copy(strokeWidthDp = value)) }
    }

    /**
     * 弹幕显示区域（画面高度的百分比，自顶部起算）。
     *
     * 拖动时只改内存 → `DanmakuConfig.displayAreaRatio` 变 → 引擎按新区域重建轨道并重置，
     * 画面上的弹幕密度**当帧就能看到变化**（与其他样式滑杆同一套「内存先行」套路）。
     */
    fun setDisplayAreaPercent(percent: Int) {
        val value = percent.coerceIn(
            DanmakuPreferenceCodec.MIN_DISPLAY_AREA_PERCENT,
            DanmakuPreferenceCodec.MAX_DISPLAY_AREA_PERCENT,
        )
        _state.update { it.copy(danmakuPrefs = it.danmakuPrefs.copy(displayAreaPercent = value)) }
    }

    /**
     * 把当前样式整体写回 DataStore。
     *
     * 由弹幕设置面板在**滑杆松手**与**面板关闭**时调用 —— 拖动过程中每帧写盘没有意义，
     * 反而会把 DataStore 的写队列堆满。读的是 `_state` 里的最新值，
     * 所以最后停在哪一格就存哪一格。
     */
    fun persistDanmakuStyle() {
        val prefs = _state.value.danmakuPrefs
        viewModelScope.launch {
            preferenceStore.setStyle(
                alphaPercent = prefs.alphaPercent,
                textScalePercent = prefs.textScalePercent,
                scrollSeconds = prefs.scrollSeconds,
                strokeWidthDp = prefs.strokeWidthDp,
                displayAreaPercent = prefs.displayAreaPercent,
            )
        }
    }

    /**
     * 应用屏蔽词。
     *
     * 屏蔽词走的是**解析期**过滤，所以改完必须重建时间轴 ——
     * 但只是重读本地那份原始 JSON，不发任何网络请求（见 `DanmakuRepository.buildTimeline`）。
     */
    fun applyBlockRules(raw: String) {
        val episodeId = _state.value.episodeId
        viewModelScope.launch {
            preferenceStore.setBlockRules(raw)
            episodeId?.let { loadTimeline(it) }
        }
    }

    // ── 字幕样式 ─────────────────────────────────────────────────
    //
    // 与弹幕样式同一条约定：**内存先行、松手落库**（见上面的长注释）。
    // 字幕由播放页独立的 SubtitleView 渲染，改完立刻反映到当前画面。

    fun setSubtitleTextSizeSp(sp: Int) {
        val value = SubtitlePreferenceCodec.normalizeTextSizeSp(sp)
        _state.update { it.copy(subtitlePrefs = it.subtitlePrefs.copy(textSizeSp = value)) }
    }

    fun setSubtitleOutlineEnabled(enabled: Boolean) {
        _state.update { it.copy(subtitlePrefs = it.subtitlePrefs.copy(outlineEnabled = enabled)) }
    }

    fun setSubtitleAssNativeStyleEnabled(enabled: Boolean) {
        val entity = currentEntity
        val target = mediaFileId
        if (!enabled || externalFontsLoadedForId == target || entity == null || entity.id != target) {
            _state.update {
                it.copy(subtitlePrefs = it.subtitlePrefs.copy(assNativeStyleEnabled = enabled))
            }
            viewModelScope.launch { subtitleStore.setAssNativeStyleEnabled(enabled) }
            return
        }
        viewModelScope.launch {
            val fonts = loadExternalFonts(entity, _state.value.externalSubtitles)
            if (target == mediaFileId) {
                externalFontsLoadedForId = target
            }
            updateIfCurrent(target) {
                it.copy(
                    externalFonts = fonts,
                    subtitlePrefs = it.subtitlePrefs.copy(assNativeStyleEnabled = true),
                )
            }
            subtitleStore.setAssNativeStyleEnabled(true)
        }
    }

    /** 把当前字幕样式整体写回 DataStore（滑杆松手 / 切换开关 / 面板关闭时调用）。 */
    fun persistSubtitleStyle() {
        val prefs = _state.value.subtitlePrefs
        viewModelScope.launch {
            subtitleStore.setStyle(
                textSizeSp = prefs.textSizeSp,
                outlineEnabled = prefs.outlineEnabled,
            )
        }
    }

    /** 恢复默认：弹幕与字幕一起回到默认值（面板只有一个「重置」入口）。 */
    fun resetStyles() {
        viewModelScope.launch {
            preferenceStore.reset()
            subtitleStore.reset()
        }
    }

    fun setHdrBoostDisabled(disabled: Boolean) {
        _state.update {
            it.copy(playbackPrefs = it.playbackPrefs.copy(hdrBoostDisabled = disabled))
        }
        viewModelScope.launch { playbackStore.setHdrBoostDisabled(disabled) }
    }

    // ── 时轴偏移（文档 §8.6）─────────────────────────────────────

    /** UI 手动微调 ±0.5s 后写入 `play_history.danmaku_offset_ms`，下次打开自动生效。 */
    fun nudgeOffset(deltaMs: Long) {
        val target = mediaFileId
        val newOffset = _state.value.offsetMs + deltaMs
        _state.update { it.copy(offsetMs = newOffset) }
        viewModelScope.launch { danmakuRepository.setDanmakuOffset(target, newOffset) }
    }

    fun resetOffset() {
        val target = mediaFileId
        _state.update { it.copy(offsetMs = 0L) }
        viewModelScope.launch { danmakuRepository.setDanmakuOffset(target, 0L) }
    }

    /**
     * 落库播放进度。
     *
     * **播完的文件记为「未开始」**：否则连播到下一集后，用户再点开这一集
     * 会直接跳到片尾 —— 断点续播在这种场景下反而是反效果。
     */
    fun savePosition(positionMs: Long, durationMs: Long) {
        if (positionMs <= 0L) return

        // ★ 必须在 launch **之前**捕获：协程体真正执行时 mediaFileId 可能已经被
        // switchEpisode 改成下一集了，那样这一集的进度就会写进下一集的记录
        val target = mediaFileId
        val position = if (durationMs > 0L && positionMs >= durationMs - FINISH_TOLERANCE_MS) {
            0L
        } else {
            positionMs
        }
        // 使用应用级作用域落库：AppNav 退场动画完成会先销毁 NavBackStackEntry（取消 viewModelScope），
        // 随后一帧才触发 PlayerScreen 的 DisposableEffect.onDispose；若继续用 viewModelScope，
        // 未先暂停直接返回会丢失进度。
        appScope.launch {
            danmakuRepository.savePlayPosition(target, position, durationMs)
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    fun setPlaybackActive(active: Boolean) {
        playbackYieldGate.setPlaybackActive(yieldToken, active)
    }

    fun reportPlaybackDuration(durationMs: Long) {
        if (durationMs > 0L) knownDurationMs = durationMs
    }

    override fun onCleared() {
        playbackYieldGate.setPlaybackActive(yieldToken, false)
        super.onCleared()
    }

    private fun describe(failure: ApiResult.Failure): UiText = when {
        failure.isCredentialMissing -> UiText.res(R.string.player_status_credential_missing)
        failure.isAuthFailure -> UiText.res(R.string.player_error_auth_failed)
        failure.isRateLimited -> UiText.res(
            R.string.player_error_rate_limited,
            failure.retryAfterSeconds ?: 60L,
        )
        else -> UiText.res(R.string.player_error_load_failed, failure.message)
    }

    private data class SidecarAssetsResult(
        val subtitles: List<ExternalSubtitleSource>,
        val fonts: List<ExternalFontSource>,
        val fontsResolved: Boolean,
    )

    private suspend fun loadSidecarAssets(
        entity: MediaFileEntity,
        loadFonts: Boolean,
    ): SidecarAssetsResult = withContext(Dispatchers.IO) {
        val localPath = resolveLocalVideoPath(entity)
            ?: return@withContext SidecarAssetsResult(emptyList(), emptyList(), fontsResolved = true)
        val subtitles = SidecarSubtitleFinder.findSubtitles(localPath).mapNotNull { item ->
            val mimeType = SubtitleMimeTypes.fromExtension(item.extension) ?: return@mapNotNull null
            ExternalSubtitleSource(
                uri = Uri.fromFile(File(item.path)),
                mimeType = mimeType,
                language = item.languageHint,
                label = item.label,
            )
        }
        val mayUseAss = subtitles.any { SubtitleMimeTypes.isAssFormat(it.mimeType, null) } ||
            SubtitleMimeTypes.isAssCapableContainerPath(localPath)
        if (!mayUseAss) {
            return@withContext SidecarAssetsResult(subtitles, emptyList(), fontsResolved = true)
        }
        if (!loadFonts) {
            return@withContext SidecarAssetsResult(subtitles, emptyList(), fontsResolved = false)
        }
        val fonts = readExternalFonts(localPath)
        SidecarAssetsResult(subtitles, fonts, fontsResolved = true)
    }

    private suspend fun loadExternalFonts(
        entity: MediaFileEntity,
        subtitles: List<ExternalSubtitleSource>,
    ): List<ExternalFontSource> = withContext(Dispatchers.IO) {
        val localPath = resolveLocalVideoPath(entity) ?: return@withContext emptyList()
        val mayUseAss = subtitles.any { SubtitleMimeTypes.isAssFormat(it.mimeType, null) } ||
            SubtitleMimeTypes.isAssCapableContainerPath(localPath)
        if (!mayUseAss) return@withContext emptyList()
        readExternalFonts(localPath)
    }

    private fun readExternalFonts(localPath: String): List<ExternalFontSource> {
        val fonts = ArrayList<ExternalFontSource>()
        var totalFontBytes = 0L
        for (font in SidecarSubtitleFinder.findFonts(localPath)) {
            val file = File(font.path)
            val size = runCatching { file.length() }.getOrDefault(0L)
            if (size <= 0L || totalFontBytes + size > MAX_TOTAL_FONT_BYTES) continue
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
            totalFontBytes += bytes.size
            fonts += ExternalFontSource(name = font.fileName, bytes = bytes)
        }
        return fonts
    }

    private fun resolveLocalVideoPath(entity: MediaFileEntity): String? {
        val folder = entity.folderPath?.takeIf { it.isNotBlank() }
        if (folder != null && entity.displayName.isNotBlank()) {
            return File(folder, entity.displayName).absolutePath
        }
        val parsed = runCatching { Uri.parse(entity.uri) }.getOrNull()
        if (parsed != null && parsed.scheme.equals("file", ignoreCase = true)) {
            return parsed.path?.takeIf { it.isNotBlank() }
        }
        return null
    }

    private companion object {
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2f

        /** 距片尾这么近就认为「已播完」。留一点余量，避免拖动到 99.9% 被误判成未看完。 */
        const val FINISH_TOLERANCE_MS = 3_000L

        /** 单集外置字体总内存预算（64 MB），防止异常目录撑爆进程堆内存。 */
        const val MAX_TOTAL_FONT_BYTES = 64L * 1024L * 1024L
    }
}
