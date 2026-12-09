package com.solidplayer.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.solidplayer.ui.theme.ExpressiveTheme

/**
 * 统一的 M3 Expressive 空态 / 加载中占位视图。
 *
 * 用于媒体库首页与文件夹详情页等列表空态，收口视觉层级与间距，避免各页面重复拼装：
 * - 图标放在大圆角色调容器（`secondaryContainer` + `extraLargeIncreased`）中建立清晰焦点；
 * - 标题使用 Emphasized 字重，说明使用 `onSurfaceVariant`；
 * - 加载态与空态之间使用 [ExpressiveTheme.motion] 效果弹簧平滑过渡；
 * - 操作按钮保留至少 48dp 触控高度，方便直接触发重新扫描等主动作。
 */
@Composable
fun EmptyStateView(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    loadingMessage: String? = null,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    onAction: (() -> Unit)? = null,
) {
    val motion = ExpressiveTheme.motion

    AnimatedContent(
        targetState = loading,
        modifier = modifier,
        transitionSpec = {
            fadeIn(animationSpec = motion.defaultEffectsSpec()) togetherWith
                fadeOut(animationSpec = motion.defaultEffectsSpec())
        },
        label = "EmptyStateTransition",
    ) { isLoading ->
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (isLoading) {
                Surface(
                    shape = ExpressiveTheme.shapes.extraLargeIncreased,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(80.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            strokeWidth = 3.dp,
                        )
                    }
                }
                if (!loadingMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.size(20.dp))
                    Text(
                        text = loadingMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                Surface(
                    shape = ExpressiveTheme.shapes.extraLargeIncreased,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(80.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.size(20.dp))
                Text(
                    text = title,
                    style = ExpressiveTheme.typography.titleLargeEmphasized,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (actionLabel != null && onAction != null) {
                    Spacer(modifier = Modifier.size(24.dp))
                    Button(
                        onClick = onAction,
                        shape = ExpressiveTheme.shapes.full,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        if (actionIcon != null) {
                            Icon(
                                imageVector = actionIcon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                        }
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}

/**
 * 弹窗或表单内使用的轻量「进度圈 + 说明」单行加载提示。
 *
 * 替代各弹窗里手写的 `Row { CircularProgressIndicator + Text }`，保证间距与色彩一致。
 */
@Composable
fun InlineLoadingRow(
    message: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
