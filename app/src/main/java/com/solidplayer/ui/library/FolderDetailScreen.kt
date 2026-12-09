package com.solidplayer.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solidplayer.R
import com.solidplayer.core.data.db.FolderVideoItem
import com.solidplayer.core.data.db.MatchState
import com.solidplayer.core.data.db.isNew
import com.solidplayer.core.data.repository.VideoLibraryRepository
import com.solidplayer.ui.common.EmptyStateView
import com.solidplayer.ui.common.VideoThumbnail
import com.solidplayer.ui.theme.ExpressiveTheme

private val THUMB_WIDTH = 124.dp
private val THUMB_HEIGHT = 70.dp

/**
 * 文件夹详情页（图二）：一个目录下的视频列表。
 *
 * 缩略图刻意固定 16:9 的盒子：竖屏手机的视频、录屏、番剧混在一个目录里很常见，
 * 让每行自适应高度会让整列看起来像被咬过一口。裁切（`ContentScale.Crop`）比留黑边整齐。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderDetailScreen(
    onBack: () -> Unit,
    onOpenPlayer: (Long) -> Unit,
    viewModel: FolderDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // NEW 的判定窗口在进入页面时算一次即可（同一次浏览里不该跳变）。
    // 是否真的挂 NEW 还要看「有没有点开过」（`isNew`）—— 那个条件随用户操作变，
    // 但它是写在文件行自己的数据上，漏掉的只是「窗口本身不跳」这件事。
    val newSince = remember { System.currentTimeMillis() - VideoLibraryRepository.NEW_WINDOW_MS }

    // 一次性提示：**先消费、再显示**（理由见 FolderListScreen 里的同款说明）。
    // `UiText.asString()` 是 @Composable，不能在副作用里调 —— 先在组合体里取好 `String`。
    val messageText = state.message?.asString()
    LaunchedEffect(state.message) {
        val message = messageText ?: return@LaunchedEffect
        viewModel.consumeMessage()
        snackbarHostState.showSnackbar(message)
    }

    val openPlayer: (Long) -> Unit = remember(onOpenPlayer) { { onOpenPlayer(it) } }
    val openIdentify: (Long) -> Unit = remember { { viewModel.openIdentify(it) } }
    val openCachedCandidates: (Long) -> Unit = remember { { viewModel.openCachedCandidates(it) } }
    val toggleIgnored: (Long) -> Unit = remember { { viewModel.toggleIgnored(it) } }
    val askDelete: (Long) -> Unit = remember { { viewModel.askDeleteOriginal(it) } }

    // `semantics { }` 里不是 Composable 作用域，描述文字要先在组合体里取好
    val cancelIdentifyLabel = stringResource(R.string.library_menu_cancel_identify)

    // 顶栏随列表滚动折叠：停在顶部时展开（目录名有更大的地方放），往下滚收成普通高度。
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                title = {
                    Text(
                        text = state.folderName.ifBlank { stringResource(R.string.folder_name_fallback) },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_cd_back),
                        )
                    }
                },
                actions = {
                    if (state.identify.running) {
                        // 识别中这个按钮是「取消识别」，只有一个转圈 —— 必须自己给无障碍描述
                        IconButton(
                            onClick = viewModel::cancelIdentify,
                            modifier = Modifier.semantics {
                                contentDescription = cancelIdentifyLabel
                            },
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    } else {
                        IconButton(
                            onClick = viewModel::identifyFolder,
                            enabled = state.pendingCount > 0,
                        ) {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = stringResource(R.string.folder_cd_identify),
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        // 下拉刷新 = 重扫全机（与首页同一个入口），本目录列表随 Room Flow 自动更新。
        // 页面顶部固定着计数栏，下拉手势由列表提供嵌套滚动 —— 空列表时也走 LazyColumn，
        // 否则整块不可滚动，用户在最需要刷新的空目录里反而拉不动。
        PullToRefreshBox(
            isRefreshing = state.scanning,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                VideoCountBar(
                    total = state.videos.size,
                    matched = state.matchedCount,
                    pending = state.pendingCount,
                    onIdentify = viewModel::identifyFolder,
                    enabled = !state.busy,
                )

                if (state.identify.running) {
                    if (state.identify.total > 0 && state.identify.done > 0) {
                        LinearProgressIndicator(
                            progress = { state.identify.percent },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        text = if (state.identify.total > 0 && state.identify.done > 0) {
                            stringResource(
                                R.string.library_identify_progress_running,
                                state.identify.done,
                                state.identify.total,
                            )
                        } else {
                            stringResource(R.string.library_identify_progress_preparing)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }

                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    if (state.videos.isEmpty()) {
                        item(contentType = CONTENT_EMPTY) {
                            EmptyStateView(
                                icon = Icons.Filled.VideoLibrary,
                                title = stringResource(R.string.folder_empty_title),
                                subtitle = stringResource(R.string.folder_empty_subtitle),
                                actionLabel = stringResource(R.string.folder_empty_rescan),
                                actionIcon = Icons.Filled.Refresh,
                                onAction = viewModel::refresh,
                                modifier = Modifier.fillParentMaxSize(),
                            )
                        }
                    } else {
                        items(
                            items = state.videos,
                            key = { it.file.id },
                            contentType = { CONTENT_VIDEO },
                        ) { item ->
                            VideoRow(
                                item = item,
                                cachedCandidateCount = state.cachedCandidateCounts[item.file.id] ?: 0,
                                isNew = item.file.isNew(newSince),
                                onPlay = openPlayer,
                                onPickCachedCandidates = openCachedCandidates,
                                onIdentify = openIdentify,
                                onToggleIgnored = toggleIgnored,
                                onDeleteFile = askDelete,
                            )
                        }
                    }
                }
            }
        }
    }

    when (val dialog = state.dialog) {
        null -> Unit

        is LibraryDialog.Identify -> IdentifyDialog(
            dialog = dialog,
            busy = state.matching,
            onManualNameChange = viewModel::onManualNameChange,
            onAutoMatch = viewModel::runAutoMatch,
            onManualMatch = viewModel::runManualMatch,
            onOpenSearch = { viewModel.openSearch(dialog.fileId) },
            onDismiss = viewModel::dismissDialog,
        )

        is LibraryDialog.Candidates -> CandidatesDialog(
            dialog = dialog,
            onSelect = viewModel::selectCandidate,
            onDismiss = viewModel::dismissDialog,
        )

        is LibraryDialog.Search -> ManualSearchDialog(
            dialog = dialog,
            onKeywordChange = viewModel::onSearchKeywordChange,
            onSearch = viewModel::runSearch,
            onToggleAnime = viewModel::toggleAnimeExpanded,
            onPick = viewModel::bindSearchEpisode,
            onDismiss = viewModel::dismissDialog,
        )

        is LibraryDialog.DeleteOriginal -> DeleteOriginalDialog(
            dialog = dialog,
            onConfirm = viewModel::confirmDeleteOriginal,
            onDismiss = viewModel::dismissDialog,
        )
    }
}

/**
 * 删除原文件的确认框：**必须点名文件**，且说明不可恢复 —— 这一下删的是磁盘上的真实视频，
 * 不是库里的记录，误删只能靠用户自己找回来。
 */
@Composable
private fun DeleteOriginalDialog(
    dialog: LibraryDialog.DeleteOriginal,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.folder_delete_title)) },
        text = {
            Text(
                stringResource(R.string.folder_delete_message, dialog.fileName),
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(stringResource(R.string.folder_delete_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

private const val CONTENT_VIDEO = "video-row"

/** 空态那一项：与文件行分槽位，避免复用池把整块空态当成文件行复用 */
private const val CONTENT_EMPTY = "video-empty"

@Composable
private fun VideoCountBar(
    total: Int,
    matched: Int,
    pending: Int,
    onIdentify: () -> Unit,
    enabled: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Surface(
            shape = ExpressiveTheme.shapes.full,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Text(
                text = if (pending > 0) {
                    pluralStringResource(R.plurals.folder_count_pending, total, total, matched, pending)
                } else {
                    pluralStringResource(R.plurals.folder_count_all_identified, total, total, matched)
                },
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        if (pending > 0) {
            FilledTonalButton(
                onClick = onIdentify,
                enabled = enabled,
            ) {
                Text(stringResource(R.string.folder_action_identify))
            }
        }
    }
}

/**
 * 视频行：缩略图（含时长 / NEW 角标）+ 文件名 + 弹幕状态/字幕角标 + 溢出菜单。
 *
 * 整行点击 = 播放（与旧媒体库一致：能少一次点击就少一次），所以溢出菜单里**不再重复放「播放」**。
 */
@Composable
private fun VideoRow(
    item: FolderVideoItem,
    cachedCandidateCount: Int,
    isNew: Boolean,
    onPlay: (Long) -> Unit,
    onPickCachedCandidates: (Long) -> Unit,
    onIdentify: (Long) -> Unit,
    onToggleIgnored: (Long) -> Unit,
    onDeleteFile: (Long) -> Unit,
) {
    val video = item.file
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPlay(video.id) }
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(THUMB_WIDTH, THUMB_HEIGHT)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium),
        ) {
            VideoThumbnail(
                uri = video.uri,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.medium),
                contentDescription = video.displayName,
            )

            if (isNew) {
                // NEW 角标：M3 的 Badge（容器 error / 内容 onError，由主题给）
                Badge(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp),
                ) {
                    Text(stringResource(R.string.folder_row_new_badge))
                }
            }

            if (video.durationMs > 0L) {
                // 压在缩略图上的时长：白字 + 半透明黑底，不跟主题走（底是画面，不是应用背景）
                Text(
                    text = formatDuration(video.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(Color(0x99000000), MaterialTheme.shapes.extraSmall)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.displayName,
                style = ExpressiveTheme.typography.bodyMediumEmphasized,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (video.durationMs > 0L) {
                Text(
                    text = formatDuration(video.durationMs) + sizeSuffix(video.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            val subtitles = video.subtitleFormats
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            val showDanmakuBadge = video.episodeId != null ||
                video.matchState != MatchState.PENDING ||
                cachedCandidateCount > 0

            if (showDanmakuBadge || subtitles.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (showDanmakuBadge) {
                        DanmakuStatusBadge(
                            item = item,
                            cachedCandidateCount = cachedCandidateCount,
                        )
                    }
                    // 「有字幕」标签：M3 的 Badge，容器与内容取 tertiary 这一组角色
                    subtitles.forEach { format ->
                        Badge(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ) {
                            Text(format)
                        }
                    }
                }
            }
        }

        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.common_cd_more_actions))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (cachedCandidateCount > 0 && video.episodeId == null) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    R.string.folder_menu_pick_cached_candidates,
                                    cachedCandidateCount,
                                ),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onPickCachedCandidates(video.id)
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.folder_menu_identify)) },
                    onClick = {
                        menuOpen = false
                        onIdentify(video.id)
                    },
                )
                if (video.episodeId == null) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (video.matchState == MatchState.IGNORED) {
                                        R.string.folder_menu_restore_auto
                                    } else {
                                        R.string.folder_menu_mark_ignored
                                    },
                                ),
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onToggleIgnored(video.id)
                        },
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.folder_menu_delete_original),
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                    onClick = {
                        menuOpen = false
                        onDeleteFile(video.id)
                    },
                )
            }
        }
    }
}

/** 视频行内的极简弹幕状态角标，一眼区分缓存/匹配/待选/跳过/忽略。 */
@Composable
private fun DanmakuStatusBadge(
    item: FolderVideoItem,
    cachedCandidateCount: Int,
) {
    val file = item.file
    val (label, containerColor, contentColor) = when {
        file.episodeId != null && (item.cachedDanmakuCount ?: -1) > 0 -> Triple(
            stringResource(R.string.folder_badge_danmaku_count, formatCompactCount(item.cachedDanmakuCount!!)),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )

        file.episodeId != null && item.cachedDanmakuCount == 0 -> Triple(
            stringResource(R.string.folder_badge_danmaku_empty),
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )

        file.episodeId != null -> Triple(
            stringResource(R.string.folder_badge_matched),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )

        cachedCandidateCount > 0 -> Triple(
            stringResource(R.string.folder_badge_candidates_count, cachedCandidateCount),
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )

        file.matchState == MatchState.AMBIGUOUS -> Triple(
            stringResource(R.string.folder_badge_ambiguous),
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )

        file.matchState == MatchState.NOT_FOUND -> Triple(
            stringResource(R.string.folder_badge_not_found),
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )

        file.matchState == MatchState.SKIPPED_AUTO -> Triple(
            stringResource(R.string.folder_badge_skipped_auto),
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )

        file.matchState == MatchState.IGNORED -> Triple(
            stringResource(R.string.folder_badge_ignored),
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )

        else -> return
    }

    Badge(
        containerColor = containerColor,
        contentColor = contentColor,
    ) {
        Text(label)
    }
}

private fun formatCompactCount(count: Int): String = when {
    count >= 10_000 -> "%.1fw".format(count / 10_000.0)
    count >= 1_000 -> "%.1fk".format(count / 1_000.0)
    else -> count.toString()
}

internal fun sizeSuffix(bytes: Long): String = if (bytes <= 0L) {
    ""
} else {
    " · " + when {
        bytes >= 1024L * 1024L * 1024L -> "%.2f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
        bytes >= 1024L * 1024L -> "%.0f MB".format(bytes / 1024.0 / 1024.0)
        else -> "%.0f KB".format(bytes / 1024.0)
    }
}

/** `23:40` / `1:02:03` */
internal fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
    val seconds = totalSeconds % 60L
    val minutes = (totalSeconds / 60L) % 60L
    val hours = totalSeconds / 3600L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
