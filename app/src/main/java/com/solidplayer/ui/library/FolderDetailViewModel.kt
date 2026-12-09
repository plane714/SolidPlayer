package com.solidplayer.ui.library

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solidplayer.R
import com.solidplayer.core.data.db.FolderVideoItem
import com.solidplayer.core.data.db.MatchState
import com.solidplayer.core.data.db.MatchType
import com.solidplayer.core.data.db.needsAutoIdentify
import com.solidplayer.core.data.credential.DandanplayCredentialRepository
import com.solidplayer.core.data.network.ApiResult
import com.solidplayer.core.data.network.dto.MatchResultV2
import com.solidplayer.core.data.network.dto.SearchEpisodeDetails
import com.solidplayer.core.data.network.dto.SearchEpisodesAnime
import com.solidplayer.core.data.parser.FileNameParser
import com.solidplayer.core.data.repository.DeleteOriginalFileResult
import com.solidplayer.core.data.repository.LibraryIdentifyCoordinator
import com.solidplayer.core.data.repository.MatchOutcome
import com.solidplayer.core.data.repository.MatchRepository
import com.solidplayer.core.data.repository.MediaRepository
import com.solidplayer.core.data.repository.VideoLibraryRepository
import com.solidplayer.ui.common.UiText
import com.solidplayer.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FolderDetailUiState(
    val folderPath: String = "",
    val folderName: String = "",
    val videos: List<FolderVideoItem> = emptyList(),
    /** 内存中已有可免联网直选的候选数量（mediaFileId -> 候选条数） */
    val cachedCandidateCounts: Map<Long, Int> = emptyMap(),
    val credentialsConfigured: Boolean = false,
    /** 下拉刷新触发的全机重扫正在进行（列表外只显示一条进度线） */
    val scanning: Boolean = false,
    val matching: Boolean = false,
    val identify: LibraryIdentifyCoordinator.Progress = LibraryIdentifyCoordinator.Progress(),
    val dialog: LibraryDialog? = null,
    val message: UiText? = null,
) {
    /** 已绑定到弹幕库的视频数 */
    val matchedCount: Int
        get() = videos.count { it.file.episodeId != null }

    /** 本目录里真正待自动识别的（排除已匹配、负缓存冷却中、多候选、自动跳过与手动忽略） */
    val pendingCount: Int
        get() = videos.count { it.file.needsAutoIdentify() }

    val busy: Boolean get() = scanning || matching || identify.running
}

/**
 * 文件夹详情页（图二）：一个目录下的视频列表 + 逐文件识别。
 *
 * 识别逻辑整体沿用 P0/P1 的三条路径（哈希自动识别 / 手填文件名 / 手动搜索），
 * 只是把「当前文件」的载体从「全库列表」换成了「本目录列表」。
 * 批量识别交给应用级的 [LibraryIdentifyCoordinator]，切页不中断。
 */
@HiltViewModel
class FolderDetailViewModel @Inject constructor(
    private val repository: VideoLibraryRepository,
    private val mediaRepository: MediaRepository,
    private val matchRepository: MatchRepository,
    private val credentialRepository: DandanplayCredentialRepository,
    private val coordinator: LibraryIdentifyCoordinator,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    /**
     * 路由参数是 `Uri.encode` 过的（目录路径里有 `/`，不编码会被当成路由分隔符）。
     * 这里解回来 —— Navigation 是否已经解过一次取决于版本，对不含 `%` 的常规路径两者等价。
     */
    val folderPath: String = Uri.decode(
        savedStateHandle.get<String>(Routes.FOLDER_ARG_PATH).orEmpty(),
    )

    private val _state = MutableStateFlow(FolderDetailUiState(folderPath = folderPath))
    val state: StateFlow<FolderDetailUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeFolderVideoItems(folderPath).collect { videos ->
                val candidateCounts = buildMap {
                    for (item in videos) {
                        val size = matchRepository.cachedCandidates(item.file.id)?.size ?: 0
                        if (size > 0) put(item.file.id, size)
                    }
                }
                _state.update {
                    it.copy(
                        videos = videos,
                        cachedCandidateCounts = candidateCounts,
                        // 兜底的「文件夹」是可翻译文案，交给界面层（`folder_name_fallback`）处理
                        folderName = videos.firstOrNull()?.file?.folderName
                            ?: folderPath.substringAfterLast('/'),
                    )
                }
            }
        }
        viewModelScope.launch {
            credentialRepository.isConfigured.collect { configured ->
                _state.update { it.copy(credentialsConfigured = configured) }
            }
        }
        viewModelScope.launch {
            coordinator.progress.collect { progress ->
                _state.update {
                    it.copy(
                        identify = progress,
                        message = progress.message?.let { text -> UiText.Raw(text) } ?: it.message,
                    )
                }
                if (progress.message != null) coordinator.consumeMessage()
            }
        }
    }

    // ── 本目录批量识别 ────────────────────────────────────────────

    fun identifyFolder() {
        if (!requireCredentials()) return
        val ids = _state.value.videos
            .filter { it.file.needsAutoIdentify() }
            .map { it.file.id }
        if (ids.isEmpty()) {
            _state.update { it.copy(message = UiText.res(R.string.folder_message_no_pending)) }
            return
        }
        coordinator.identifyFiles(ids)
    }

    /** 直接打开内存缓存的多候选列表（0 次网络请求）；缓存失效时回退到单文件识别弹窗。 */
    fun openCachedCandidates(fileId: Long) {
        val candidates = matchRepository.cachedCandidates(fileId)
        if (!candidates.isNullOrEmpty()) {
            _state.update {
                it.copy(dialog = LibraryDialog.Candidates(fileId, candidates, manual = true))
            }
        } else {
            openIdentify(fileId)
        }
    }

    /** 切换「标记为无弹幕（不再自动识别）」与「恢复自动识别」。 */
    fun toggleIgnored(fileId: Long) {
        val entity = _state.value.videos.firstOrNull { it.file.id == fileId }?.file ?: return
        if (entity.episodeId != null) return
        val markIgnored = entity.matchState != MatchState.IGNORED
        viewModelScope.launch {
            matchRepository.setIgnored(fileId, markIgnored)
            _state.update {
                it.copy(
                    message = UiText.res(
                        if (markIgnored) {
                            R.string.folder_message_marked_ignored
                        } else {
                            R.string.folder_message_restored_auto
                        },
                    ),
                )
            }
        }
    }

    fun cancelIdentify() = coordinator.cancel()

    // ── 下拉刷新（重扫全机）────────────────────────────────────────

    /**
     * 下拉刷新：重扫全机，再让当前目录的列表跟着更新。
     *
     * 刻意**不做「只扫本目录」的捷径**：扫描的产物是「本机有哪些含视频的文件夹」，
     * 只扫一个目录并不能回答「这个目录里新加进来的文件是不是已经入库了」之外的任何问题，
     * 却要额外维护一套「局部扫描不得删除其它目录的失效行」的规则。
     * 复用首页同一个入口，行为一致、也不会漏掉「文件被移到别的目录」这种情况。
     *
     * 这里是**手动**入口，与首页的「进入软件自动扫一次」是两回事：
     * 本页不自动触发扫描（见 `VideoLibraryRepository.claimAutoScan` 的说明）。
     */
    fun refresh() {
        if (_state.value.scanning) return
        _state.update { it.copy(scanning = true, message = null) }
        viewModelScope.launch {
            val text = runCatching { repository.refresh() }.fold(
                onSuccess = { summary ->
                    if (summary.removed > 0) {
                        UiText.res(
                            R.string.library_scan_done_with_removed,
                            summary.folders,
                            summary.videos,
                            summary.removed,
                        )
                    } else {
                        UiText.res(R.string.library_scan_done, summary.folders, summary.videos)
                    }
                },
                onFailure = {
                    UiText.res(R.string.library_scan_failed, it.message ?: it.javaClass.simpleName)
                },
            )
            _state.update { it.copy(scanning = false, message = text) }
        }
    }

    // ── 删除原文件 ────────────────────────────────────────────────

    /** 先弹确认框 —— 删的是磁盘上的真实视频，不可恢复，不能只凭菜单一点就删。 */
    fun askDeleteOriginal(fileId: Long) {
        val entity = _state.value.videos.firstOrNull { it.file.id == fileId }?.file ?: return
        _state.update {
            it.copy(dialog = LibraryDialog.DeleteOriginal(fileId = fileId, fileName = entity.displayName))
        }
    }

    /** 确认删除：先关弹窗，再真正删盘；结果用一次性 snackbar 告知，行会随 Room Flow 自动消失。 */
    fun confirmDeleteOriginal() {
        val dialog = _state.value.dialog as? LibraryDialog.DeleteOriginal ?: return
        _state.update { it.copy(dialog = null) }
        viewModelScope.launch {
            when (val result = repository.deleteOriginalFile(dialog.fileId)) {
                DeleteOriginalFileResult.Deleted ->
                    _state.update { it.copy(message = UiText.res(R.string.folder_message_deleted, dialog.fileName)) }

                is DeleteOriginalFileResult.Failed ->
                    _state.update {
                        it.copy(message = UiText.res(R.string.folder_message_delete_failed, result.message))
                    }
            }
        }
    }

    // ── 单文件识别（P0 路径）──────────────────────────────────────

    fun openIdentify(fileId: Long) {
        val entity = _state.value.videos.firstOrNull { it.file.id == fileId }?.file ?: return
        _state.update {
            it.copy(
                dialog = LibraryDialog.Identify(
                    fileId = fileId,
                    fileName = entity.displayName,
                    manualName = entity.displayName,
                ),
            )
        }
    }

    fun onManualNameChange(value: String) {
        val dialog = _state.value.dialog as? LibraryDialog.Identify ?: return
        _state.update { it.copy(dialog = dialog.copy(manualName = value)) }
    }

    /** 「自动识别」：上传前 16MB 哈希 + 文件名（`matchMode = hashAndFileName`）。 */
    fun runAutoMatch() {
        val dialog = _state.value.dialog as? LibraryDialog.Identify ?: return
        val entity = _state.value.videos.firstOrNull { it.file.id == dialog.fileId }?.file ?: return
        launchMatch(dialog.fileId, manual = false) {
            matchRepository.matchByHashAndName(mediaRepository.toEntry(entity))
        }
    }

    /** 「按手填名字匹配」：不带哈希，`matchMode = fileNameOnly`，识别结果记为 manual。 */
    fun runManualMatch() {
        val dialog = _state.value.dialog as? LibraryDialog.Identify ?: return
        val name = dialog.manualName.trim()
        if (name.isEmpty()) {
            _state.update { it.copy(message = UiText.res(R.string.folder_message_enter_filename)) }
            return
        }
        launchMatch(dialog.fileId, manual = true) { matchRepository.matchByFileName(name) }
    }

    private fun launchMatch(fileId: Long, manual: Boolean, request: suspend () -> ApiResult<MatchOutcome>) {
        _state.update { it.copy(matching = true) }
        viewModelScope.launch {
            when (val result = request()) {
                is ApiResult.Failure -> _state.update {
                    it.copy(matching = false, message = describeFailure(result))
                }

                is ApiResult.Success -> {
                    val outcome = result.data
                    val pick = outcome.autoBind
                    when {
                        // 精确关联：直接自动绑定，不弹窗打扰（文档 §4.2）
                        // 判据与播放页的「点开即识别」共用 MatchOutcome.autoBind
                        pick != null -> {
                            bind(fileId, pick, manual, MatchType.HASH)
                            _state.update {
                                it.copy(
                                    matching = false,
                                    dialog = null,
                                    message = UiText.res(R.string.folder_message_auto_matched),
                                )
                            }
                        }

                        outcome.candidates.isNotEmpty() -> {
                            matchRepository.recordNonExactOutcome(fileId, outcome.candidates)
                            _state.update {
                                it.copy(
                                    matching = false,
                                    dialog = LibraryDialog.Candidates(fileId, outcome.candidates, manual),
                                )
                            }
                        }

                        else -> {
                            matchRepository.recordNonExactOutcome(fileId, emptyList())
                            _state.update {
                                it.copy(
                                    matching = false,
                                    dialog = null,
                                    message = UiText.res(R.string.folder_message_no_match),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun selectCandidate(candidate: MatchResultV2) {
        val dialog = _state.value.dialog as? LibraryDialog.Candidates ?: return
        bind(
            fileId = dialog.fileId,
            result = candidate,
            manual = dialog.manual,
            autoMatchType = MatchType.FILENAME,
        )
        _state.update { it.copy(dialog = null, message = candidate.boundMessage()) }
    }

    private fun bind(fileId: Long, result: MatchResultV2, manual: Boolean, autoMatchType: String) {
        if (result.episodeId <= 0L) return
        viewModelScope.launch {
            if (manual) {
                matchRepository.bindManually(fileId, result)
            } else {
                matchRepository.persistMatch(mediaFileId = fileId, result = result, matchType = autoMatchType)
            }
        }
    }

    // ── 手动搜索（P1）─────────────────────────────────────────────

    fun openSearch(fileId: Long) {
        val entity = _state.value.videos.firstOrNull { it.file.id == fileId }?.file ?: return
        val parsed = FileNameParser.parse(entity.displayName)
        val keyword = entity.parsedTitle.orEmpty().ifBlank { parsed.title }.ifBlank { entity.displayName }

        _state.update {
            it.copy(
                dialog = LibraryDialog.Search(
                    fileId = fileId,
                    fileName = entity.displayName,
                    keyword = keyword,
                ),
            )
        }
        // 不再一弹窗就自动发网络请求：很多原始文件名清洗后仍需用户微调，
        // 预填好关键词由用户确认后点击「搜索」或回车再发请求，减少无效调用。
    }

    fun onSearchKeywordChange(value: String) {
        updateSearchDialog { it.copy(keyword = value) }
    }

    fun toggleAnimeExpanded(animeId: Long) {
        val dialog = _state.value.dialog as? LibraryDialog.Search ?: return
        val next = if (dialog.expandedAnimeId == animeId) null else animeId
        _state.update { it.copy(dialog = dialog.copy(expandedAnimeId = next)) }
    }

    fun runSearch() {
        val dialog = _state.value.dialog as? LibraryDialog.Search ?: return
        val keyword = dialog.keyword.trim()
        if (keyword.isEmpty()) {
            _state.update {
                it.copy(dialog = dialog.copy(error = UiText.res(R.string.search_error_empty_keyword)))
            }
            return
        }
        updateSearchDialog { it.copy(searching = true, error = null) }

        viewModelScope.launch {
            when (val result = matchRepository.searchEpisodes(keyword, episode = null)) {
                is ApiResult.Failure -> updateSearchDialog {
                    it.copy(searching = false, error = describeFailure(result))
                }

                is ApiResult.Success -> updateSearchDialog {
                    it.copy(
                        searching = false,
                        searched = true,
                        animes = result.data,
                        expandedAnimeId = result.data.firstOrNull()?.animeId,
                        error = if (result.data.isEmpty()) {
                            UiText.res(R.string.search_error_no_result)
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    fun bindSearchEpisode(anime: SearchEpisodesAnime, episode: SearchEpisodeDetails) {
        val dialog = _state.value.dialog as? LibraryDialog.Search ?: return
        viewModelScope.launch {
            val ok = matchRepository.bindFromSearch(dialog.fileId, anime, episode)
            _state.update {
                it.copy(
                    dialog = null,
                    message = if (ok) {
                        UiText.res(
                            R.string.folder_message_manual_bound,
                            anime.animeTitle.orEmpty(),
                            episode.episodeTitle.orEmpty(),
                        )
                    } else {
                        UiText.res(R.string.folder_message_bind_failed)
                    },
                )
            }
        }
    }

    private fun updateSearchDialog(transform: (LibraryDialog.Search) -> LibraryDialog.Search) {
        val dialog = _state.value.dialog as? LibraryDialog.Search ?: return
        _state.update { it.copy(dialog = transform(dialog)) }
    }

    fun dismissDialog() = _state.update { it.copy(dialog = null) }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun requireCredentials(): Boolean {
        if (_state.value.credentialsConfigured) return true
        _state.update { it.copy(message = UiText.res(R.string.common_credentials_missing)) }
        return false
    }

    private fun describeFailure(failure: ApiResult.Failure): UiText = when {
        failure.isCredentialMissing -> UiText.res(R.string.common_credentials_missing)
        failure.isAuthFailure -> UiText.res(R.string.common_credentials_auth_failed)
        failure.isRateLimited -> UiText.res(
            R.string.common_rate_limited,
            failure.retryAfterSeconds ?: 60L,
        )
        else -> UiText.res(R.string.folder_message_identify_failed, failure.message)
    }
}

/**
 * 绑定成功后的提示文案（候选的展示名嵌在里面）。
 *
 * 兜底词（未知作品 / `episodeId=`）本身是可翻译的，而 `UiText` 不能嵌套，
 * 所以按「哪几段有值」拆成四条资源变体，而不是在这里拼字符串。
 */
private fun MatchResultV2.boundMessage(): UiText {
    val anime = animeTitle?.takeIf { it.isNotBlank() }
    val episode = episodeTitle?.takeIf { it.isNotBlank() }
    return when {
        anime != null && episode != null -> UiText.res(R.string.folder_message_bound, anime, episode)
        anime != null -> UiText.res(R.string.folder_message_bound_episode_id, anime, episodeId)
        episode != null -> UiText.res(R.string.folder_message_bound_unknown_work, episode)
        else -> UiText.res(R.string.folder_message_bound_unknown_work_episode_id, episodeId)
    }
}
