package com.solidplayer.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.solidplayer.ui.theme.ExpressiveTheme

/** M3 Expressive 分组列表条目之间的标准间隙（替代生硬的 `HorizontalDivider`）。 */
private val GROUPED_ITEM_SPACING = 2.dp

/**
 * M3 Expressive 分组列表区块：可选的强调分组标题 + 2dp 间隙堆叠的条目容器。
 *
 * 配合 [ExpressiveGroupedItem] 或 [ExpressiveGroupedCard] 使用，
 * 通过外大内小圆角与表面容器层级建立清晰的分组边界，减少细线视觉噪声。
 */
@Composable
fun ExpressiveGroupedSection(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = ExpressiveTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(GROUPED_ITEM_SPACING),
            content = content,
        )
    }
}

/**
 * M3 Expressive 分组卡片容器：按条目位置自动应用 `ExpressiveTheme.shapes.groupedItem(index, count)`。
 *
 * 适合自定义内容（如权限要点、状态详情或二级设置区块）纳入统一的分组圆角与容器色体系。
 */
@Composable
fun ExpressiveGroupedCard(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = contentColorFor(containerColor),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = ExpressiveTheme.shapes.groupedItem(index, count)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            modifier = modifier.fillMaxWidth(),
            content = content,
        )
    } else {
        Surface(
            shape = shape,
            color = containerColor,
            contentColor = contentColor,
            modifier = modifier.fillMaxWidth(),
            content = content,
        )
    }
}

/**
 * M3 Expressive 分组列表标准条目（基于官方 `ListItem` + 分组圆角 `Surface`）。
 *
 * - 点击态直接由 `Surface(onClick = ...)` 承载，水波纹严格裁切在当前条目的外大内小圆角内；
 * - 前置图标放入 40dp 圆形色调底板（默认 `secondaryContainer`），增强层次感与辨识度；
 * - 标题采用 `bodyLargeEmphasized`，副标题沿用 `ListItem` 默认的 `onSurfaceVariant` 次级层级。
 */
@Composable
fun ExpressiveGroupedItem(
    index: Int,
    count: Int,
    headline: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    leadingIcon: ImageVector? = null,
    leadingContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    leadingIconTint: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    trailingContent: (@Composable () -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null,
) {
    ExpressiveGroupedCard(
        index = index,
        count = count,
        modifier = modifier,
        containerColor = containerColor,
        onClick = onClick,
    ) {
        ListItem(
            headlineContent = {
                Text(
                    text = headline,
                    style = ExpressiveTheme.typography.bodyLargeEmphasized,
                )
            },
            supportingContent = supporting?.let {
                { Text(text = it) }
            },
            leadingContent = leadingIcon?.let { icon ->
                {
                    Surface(
                        shape = ExpressiveTheme.shapes.full,
                        color = leadingContainerColor,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = leadingIconTint,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            },
            trailingContent = trailingContent,
            // 容器色让给外层分组 Surface，避免双重底色覆盖圆角裁切
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}
