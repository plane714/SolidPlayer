package com.solidplayer.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.solidplayer.R
import com.solidplayer.core.data.network.dto.SearchEpisodeDetails
import com.solidplayer.core.data.network.dto.SearchEpisodesAnime

/**
 * P1 手动搜索弹窗（文档 §4.2 决策表的「`matches` 为空」分支）。
 *
 * 哈希和文件名都没命中时，这是唯一的兜底路径：拿解析出的标题去
 * `/api/v2/search/episodes` 搜，用户点某一集 → 写 `manual` 绑定。
 */
@Composable
internal fun ManualSearchDialog(
    dialog: LibraryDialog.Search,
    onKeywordChange: (String) -> Unit,
    onSearch: () -> Unit,
    onToggleAnime: (Long) -> Unit,
    onPick: (SearchEpisodesAnime, SearchEpisodeDetails) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!dialog.searching) onDismiss() },
        title = { Text(stringResource(R.string.search_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.common_local_file, dialog.fileName),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = dialog.keyword,
                        onValueChange = onKeywordChange,
                        label = { Text(stringResource(R.string.search_keyword_label)) },
                        singleLine = true,
                        enabled = !dialog.searching,
                        // 软键盘的「搜索」键直接触发搜索，不必再伸手去点按钮
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Button(onClick = onSearch, enabled = !dialog.searching) {
                        Text(stringResource(R.string.common_search))
                    }
                }

                if (dialog.searching) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.search_in_progress),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                dialog.error?.let {
                    Text(
                        text = it.asString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (dialog.animes.isNotEmpty()) {
                    // 结果列表用 LazyColumn：弹窗高度有限，候选多时内部滚动，
                    // 并且只组合看得见的那几行（之前是 Column + verticalScroll，全量组合）
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                    ) {
                        items(items = dialog.animes, key = { it.animeId }) { anime ->
                            AnimeResultRow(
                                anime = anime,
                                expanded = dialog.expandedAnimeId == anime.animeId,
                                onToggle = { onToggleAnime(anime.animeId) },
                                onPick = { episode -> onPick(anime, episode) },
                            )
                        }
                    }
                }
            }
        },
        // M3 的 AlertDialog 要求必须有 confirmButton（只有一个动作时也放它）
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        },
    )
}

@Composable
private fun AnimeResultRow(
    anime: SearchEpisodesAnime,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPick: (SearchEpisodeDetails) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = {
                Text(
                    text = anime.animeTitle?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.common_unknown_work),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                )
            },
            supportingContent = {
                Text(
                    text = listOfNotNull(
                        anime.typeDescription?.takeIf { it.isNotBlank() },
                        pluralStringResource(
                            R.plurals.search_episode_count,
                            anime.episodes.size,
                            anime.episodes.size,
                        ),
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                )
            },
            trailingContent = {
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(
                        if (expanded) R.string.search_cd_collapse else R.string.search_cd_expand,
                    ),
                )
            },
            modifier = Modifier.clickable(onClick = onToggle),
        )

        if (expanded) {
            anime.episodes.forEach { episode ->
                ListItem(
                    headlineContent = {
                        Text(
                            text = episode.episodeTitle?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.common_episode_id, episode.episodeId),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier
                        .padding(start = 24.dp)
                        .clickable { onPick(episode) },
                )
            }
        }
    }
}
