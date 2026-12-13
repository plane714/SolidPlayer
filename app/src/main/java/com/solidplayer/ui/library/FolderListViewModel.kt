package com.solidplayer.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.solidplayer.R
import com.solidplayer.core.data.credential.DandanplayCredentialRepository
import com.solidplayer.core.data.db.FolderVideoItem
import com.solidplayer.core.data.db.LastPlayedVideo
import com.solidplayer.core.data.db.VideoFolderSummary
import com.solidplayer.core.data.network.DandanplayRateLimiter
import com.solidplayer.core.data.repository.LibraryIdentifyCoordinator
import com.solidplayer.core.data.repository.PinnedFolderCodec
import com.solidplayer.core.data.repository.PinnedFolderStore
import com.solidplayer.core.data.repository.VideoLibraryRepository
import com.solidplayer.ui.common.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 首页列表的一行：目录聚合 + 它是否被置顶。
 *
 * 为什么不把 `pinned` 直接塞进 [VideoFolderSummary]：那是 Room 的查询投影
 * （`MediaFileDao.observeFolderSummaries` 的返回类型），多一个字段就要让 Room
 * 去游标里找一列根本不存在的值。置顶是 DataStore 里的偏好，**两条数据在这里合流**。
 */
data class FolderEntry(
    val folder: VideoFolderSummary,
    val pinned: Boolean,
)

data class FolderListUiState(
    val folders: List<FolderEntry> = emptyList(),
    val lastPlayed: LastPlayedVideo? = null,
    val scanning: Boolean = false,
    /** 只读到系统媒体库索引（分区存储下读不到真实目录）时为 true，首页要给一句提示 */
    val degraded: Boolean = false,
    val credentialsConfigured: Boolean = false,
    /** 429 限流冷却截止时刻（epoch millis）；0 或过期表示未限流 */
    val rateLimitUntilMs: Long = 0L,
    val identify: LibraryIdentifyCoordinator.Progress = LibraryIdentifyCoordinator.Progress(),
    val searchActive: Boolean = false,
    val searchQuery: String = "",
    val searchResults: List<FolderVideoItem> = emptyList(),
    val message: UiText? = null,
) {
    val totalVideos: Int get() = folders.sumOf { it.folder.videoCount }

    val totalNew: Int get() = folders.sumOf { it.folder.newCount }

    /** 首页右下角「继续播放」FAB 的有效目标；搜索模式或空库时不展示。 */
    val resumeTarget: LastPlayedVideo?
        get() = lastPlayed?.takeIf { !searchActive && folders.isNotEmpty() }
}

/**
 * 媒体库首页（图一）：自动发现的「含视频的文件夹」列表，支持全库文件搜索。
 *
 * 页面**不持有识别任务** —— 批量识别在应用级的 [LibraryIdentifyCoordinator] 上跑，
 * 用户点进文件夹、再退回来，进度都还在。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FolderListViewModel @Inject constructor(
    private val repository: VideoLibraryRepository,
    private val credentialRepository: DandanplayCredentialRepository,
    private val rateLimiter: DandanplayRateLimiter,
    private val coordinator: LibraryIdentifyCoordinator,
    private val pinnedStore: PinnedFolderStore,
) : ViewModel() {

    private val _state = MutableStateFlow(FolderListUiState(degraded = repository.canTraverse().not()))
    val state: StateFlow<FolderListUiState> = _state.asStateFlow()

    private val _searchActive = MutableStateFlow(false)
    private val _searchQuery = MutableStateFlow("")

    init {
        // 三路合流：目录聚合（Room Flow）、图钉、显式顺序（DataStore 两个 key）。
        // 任何一边变了都会重发，所以「刚置顶完点心爱的目录」与「扫到一个新目录」
        // 走的是同一条刷新路径，不需要在动作之后手动补一次查询。
        viewModelScope.launch {
            combine(
                repository.observeFolders(),
                pinnedStore.pinned,
                pinnedStore.order,
            ) { folders, pinned, order ->
                mergeFolders(folders, PinnedFolderCodec.effectiveOrder(order, pinned), pinned)
            }.collect { entries -> _state.update { it.copy(folders = entries) } }
        }
        viewModelScope.launch {
            repository.observeLastPlayed().collect { lastPlayed ->
                _state.update { it.copy(lastPlayed = lastPlayed) }
            }
        }
        // 文件搜索：仅在进入搜索模式时订阅全库视频 Flow，关闭搜索后立即释放订阅。
        viewModelScope.launch {
            _searchActive
                .flatMapLatest { active ->
                    if (active) repository.observeAllVideoItems() else flowOf(emptyList())
                }
                .combine(_searchQuery) { allVideos, query ->
                    filterSearchVideos(allVideos, query)
                }
                .flowOn(Dispatchers.Default)
                .collect { results ->
                    _state.update { it.copy(searchResults = results) }
                }
        }
        viewModelScope.launch {
            credentialRepository.isConfigured.collect { configured ->
                _state.update { it.copy(credentialsConfigured = configured) }
            }
        }
        viewModelScope.launch {
            rateLimiter.state.collect { limit ->
                _state.update { it.copy(rateLimitUntilMs = limit.blockedUntilMs) }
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

    /**
     * 首页首次出现时自动扫描一次。
     *
     * 闸门放在**仓库（单例）**上而不是本 VM 的字段里：扫描时机被明确收敛成
     * 「每次进入软件一次 + 用户手动下拉」，而 VM 是导航栈条目的作用域 ——
     * 旋转、系统回收后恢复、导航图重建都会换出新实例，记在 VM 里就变成
     * 「某些重建顺带重扫一遍全机」。真正的手动重扫入口为下拉刷新。
     */
    fun autoScanOnce() {
        if (!repository.claimAutoScan()) return
        refresh()
    }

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
            _state.update {
                it.copy(
                    scanning = false,
                    degraded = repository.canTraverse().not(),
                    message = text,
                )
            }

            // 刻意**不在扫描后顺带识别**：扫描是纯本地动作（遍历 + 入库），
            // 而识别要按文件算 16MB 哈希再打弹弹play —— 一次全机扫描会瞬间产生
            // 几十上百次请求（官方明确会限流拦截，见文档 §10）。
            // 识别只认显式入口：文件夹详情页的「识别本目录」，
            // 以及播放页的「点开即识别」（见 PlayerViewModel.identifyAndLoad）。
        }
    }

    fun openSearch() {
        _searchActive.value = true
        _state.update { it.copy(searchActive = true) }
    }

    fun closeSearch() {
        _searchActive.value = false
        _searchQuery.value = ""
        _state.update { it.copy(searchActive = false, searchQuery = "", searchResults = emptyList()) }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
        _state.update { it.copy(searchQuery = query) }
    }

    fun cancelIdentify() = coordinator.cancel()

    // ── 置顶（长按菜单）与排序（长按拖拽）──────────────────────────

    /**
     * 置顶 / 取消置顶。**只有长按菜单走这里** —— 拖拽永远不会调它，
     * 这正是「拖一下就被置顶」的根治法（见 `PinnedFolderStore` 的 key 分工）。
     *
     * 「现在是哪种状态」从**当前列表**读（那正是用户长按看到的那一行），而不是在仓库里
     * 再查一次 —— 一旦列表还没加载完就被长按，查出来的状态可能与用户看到的不符。
     * 菜单项本身也是按这个状态渲染的，两者同源。
     */
    fun togglePin(folderPath: String) {
        if (folderPath.isBlank()) return
        val entry = _state.value.folders.firstOrNull { it.folder.folderPath == folderPath }
        val currentlyPinned = entry?.pinned ?: return
        viewModelScope.launch { pinnedStore.toggle(folderPath, currentlyPinned) }
    }

    /**
     * 长按拖拽落点提交。
     *
     * **先乐观改内存、再落盘**：写盘 → Flow 回环 → 重新合并至少隔一两帧，先落盘会看到
     * 列表「弹回旧顺序再跳成新顺序」闪一下。
     *
     * 贴到内存上的就是 [ReorderDrop.target] —— **松手那一刻界面上的顺序**。盘上算出来的结果
     * 与它逐字相同（[PinnedFolderCodec.moveOrder] 只截出「落点之前的这一段」并要求它等于
     * 界面上那份的前缀），所以 Flow 随后送回来的那份不需要比对、也不会来回抖。
     * 「所见即所存」是这一整条链路唯一的正确性依据：别再自己从下标重算一遍被拖项是谁。
     *
     * 参数是模块内部的拖拽会话产物（[ReorderDrop]），所以这里也是 `internal`：
     * 首页之外没有第二个入口，拖拽这条线整体不对外暴露。
     */
    internal fun commitReorder(drop: ReorderDrop) {
        if (drop.from == drop.to) return
        _state.update { it.copy(folders = reorderEntries(it.folders, drop.target)) }
        viewModelScope.launch { pinnedStore.reorder(drop.target, drop.from, drop.to) }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}

/**
 * 首页本地文件搜索过滤与排序（纯函数，供 ViewModel 与单测共用）。
 *
 * 支持空格分隔的多关键词 AND 匹配（忽略大小写），并按相关度排序：
 * 0. 文件名前缀命中完整关键词；
 * 1. 文件名命中全部关键词；
 * 2. 文件名 / 所在目录名 / 已匹配作品名 / 剧集名联合命中全部关键词。
 */
internal fun filterSearchVideos(
    videos: List<FolderVideoItem>,
    query: String,
): List<FolderVideoItem> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return emptyList()
    val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return emptyList()

    return videos.mapNotNull { item ->
        val name = item.file.displayName
        val folder = item.file.folderName.orEmpty()
        val anime = item.animeTitle.orEmpty()
        val episode = item.episodeTitle.orEmpty()

        val rank = when {
            name.startsWith(trimmed, ignoreCase = true) -> 0
            tokens.all { token -> name.contains(token, ignoreCase = true) } -> 1
            tokens.all { token ->
                name.contains(token, ignoreCase = true) ||
                    folder.contains(token, ignoreCase = true) ||
                    anime.contains(token, ignoreCase = true) ||
                    episode.contains(token, ignoreCase = true)
            } -> 2
            else -> return@mapNotNull null
        }
        rank to item
    }
        .sortedWith(compareBy({ it.first }, { it.second.file.displayName.lowercase() }))
        .map { it.second }
}

/**
 * 把「目录聚合」「图钉」「显式顺序」并成首页要渲染的那一份列表。
 *
 * 图钉对渲染只有两件事：那一行画不画图钉图标，以及它**永远待在顶部区块里**
 * （见 [reorderEntries] 的第一键）。区块内的排位完全由 [order] 说了算 ——
 * 图钉本身仍是一个独立标记，拖拽永远不会让它出现或消失
 * （见 `PinnedFolderCodec` 的 key 分工）。
 *
 * [order] 里那些已经不存在的目录（文件被删 / 换存储根）在这里自然失配、不显示，
 * 只影响展示、不回写盘。
 */
private fun mergeFolders(
    folders: List<VideoFolderSummary>,
    order: List<String>,
    pinned: List<String>,
): List<FolderEntry> {
    if (folders.isEmpty()) return emptyList()
    val flags = pinned.toHashSet()
    return reorderEntries(
        entries = folders.map { FolderEntry(folder = it, pinned = it.folderPath in flags) },
        order = order,
    )
}

/**
 * 按显式顺序 [order] 重排 [entries]，**各行的图钉状态原样保留**。
 *
 * 排序规则两条，且 Kotlin 的排序是**稳定**的（比较键相等的行保持原相对顺序，
 * 所以不在 [order] 里的那批仍是目录名序，不用在这里再写一遍 —— 第二套排序规则
 * 就是第二个会漂移的地方）：
 *
 * 1. **置顶（图钉）行永远构成顶部区块**。第一键把它们整体提到最前 —— 「置顶」
 *    的含义就是「在所有人之上」，旧版本拖出来的「非置顶压在置顶之上」的数据
 *    在这里自然归位，手势层的「区块分界线」（`FolderReorderState.minIndex/maxIndex`）
 *    才有确定含义；
 * 2. 区块内与区块外都按 [order] 里的位置排，没位置的排在最后（同一个
 *    `Int.MAX_VALUE`，稳定排序保住名称序）。
 *
 * 拖拽落点的乐观更新与「目录聚合 × 偏好」的合流共用这一个函数：两处各写一份排序，
 * 就是两处会各自漂移的地方（见 `FolderListViewModel.commitReorder`）。
 * 落盘侧不用配合改：`moveOrder` 的输入（松手时界面上的顺序）已经被手势层钳在
 * 区块内，渲染侧再钉一次得到的还是同一份，「所见即所存」不破。
 */
internal fun reorderEntries(
    entries: List<FolderEntry>,
    order: List<String>,
): List<FolderEntry> {
    if (order.isEmpty()) return entries
    val rank = order.withIndex().associate { (index, path) -> path to index }
    return entries.sortedWith(
        compareBy(
            { entry -> if (entry.pinned) 0 else 1 },
            { entry -> rank[entry.folder.folderPath] ?: Int.MAX_VALUE },
        ),
    )
}
