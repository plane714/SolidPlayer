package com.solidplayer.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.solidplayer.R
import com.solidplayer.core.data.network.dto.MatchResultV2
import com.solidplayer.ui.common.ExpressiveGroupedCard
import com.solidplayer.ui.common.InlineLoadingRow
import com.solidplayer.ui.theme.ExpressiveTheme

/**
 * 单文件识别的两个弹窗（识别 / 多候选）。
 *
 * 只依赖 [LibraryDialog] 与几个回调，谁持有状态（首页还是文件夹详情页）都能复用。
 */
@Composable
internal fun IdentifyDialog(
    dialog: LibraryDialog.Identify,
    busy: Boolean,
    onManualNameChange: (String) -> Unit,
    onAutoMatch: () -> Unit,
    onManualMatch: () -> Unit,
    onOpenSearch: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.identify_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.common_local_file, dialog.fileName),
                    style = ExpressiveTheme.typography.bodySmallEmphasized,
                )
                Text(
                    text = stringResource(R.string.identify_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = dialog.manualName,
                    onValueChange = onManualNameChange,
                    label = { Text(stringResource(R.string.identify_filename_label)) },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                // 两个次要入口放在内容区并使用 FilledTonalButton 区分主次层级：
                // M3 对话框底部只留「一个主动作 + 一个取消」，窄屏也不会拥挤。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onManualMatch,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.identify_match_by_name),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    FilledTonalButton(
                        onClick = onOpenSearch,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.identify_open_search),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (busy) {
                    InlineLoadingRow(message = stringResource(R.string.identify_in_progress))
                }
            }
        },
        confirmButton = {
            Button(onClick = onAutoMatch, enabled = !busy) {
                Text(stringResource(R.string.identify_auto_match))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

@Composable
internal fun CandidatesDialog(
    dialog: LibraryDialog.Candidates,
    onSelect: (MatchResultV2) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.identify_candidates_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = pluralStringResource(
                        R.plurals.identify_candidates_summary,
                        dialog.candidates.size,
                        dialog.candidates.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 候选多时必须能滚；采用 M3E 分组卡片与色调层级突出第一条推荐项
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(dialog.candidates) { index, candidate ->
                        val isRecommended = index == 0
                        ExpressiveGroupedCard(
                            index = index,
                            count = dialog.candidates.size,
                            containerColor = if (isRecommended) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            onClick = { onSelect(candidate) },
                        ) {
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = candidate.animeTitle?.takeIf { it.isNotBlank() }
                                            ?: stringResource(R.string.common_unknown_work),
                                        style = if (isRecommended) {
                                            ExpressiveTheme.typography.bodyMediumEmphasized
                                        } else {
                                            MaterialTheme.typography.bodyMedium
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = stringResource(
                                            R.string.identify_candidate_detail,
                                            candidate.episodeTitle.orEmpty(),
                                            stringResource(R.string.common_episode_id, candidate.episodeId),
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                                trailingContent = if (isRecommended) {
                                    {
                                        Badge(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                        ) {
                                            Text(stringResource(R.string.identify_candidate_recommended))
                                        }
                                    }
                                } else {
                                    null
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            )
                        }
                    }
                }
            }
        },
        // M3 的 AlertDialog 要求必须有 confirmButton（只有一个动作时也放它）
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}
