package com.solidplayer.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.solidplayer.R
import com.solidplayer.core.data.network.dto.MatchResultV2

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
                    style = MaterialTheme.typography.bodySmall,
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
                // 两个次要入口放在内容区：M3 的对话框只留「一个主动作 + 一个取消」，
                // 之前把三个文字按钮都塞在 dismissButton 里，窄屏上会挤成一团。
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onManualMatch,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.identify_match_by_name), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onOpenSearch,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.identify_open_search), maxLines = 1)
                    }
                }
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.identify_in_progress),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = pluralStringResource(
                        R.plurals.identify_candidates_summary,
                        dialog.candidates.size,
                        dialog.candidates.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 候选多时必须能滚：之前是 Column + forEach，候选一多就把按钮挤出屏幕
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    itemsIndexed(dialog.candidates) { index, candidate ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    text = candidate.animeTitle?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.common_unknown_work),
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
                            trailingContent = if (index == 0) {
                                {
                                    Badge(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ) {
                                        Text(stringResource(R.string.identify_candidate_recommended))
                                    }
                                }
                            } else {
                                null
                            },
                            modifier = Modifier.clickable { onSelect(candidate) },
                        )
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
