package com.solidplayer.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.solidplayer.ui.theme.ExpressiveTheme

/**
 * 宽屏 / 平板 / 折叠屏横屏下表单与设置页的最大舒适阅读宽度。
 *
 * 遵循 M3 响应式布局原则：窄屏全宽铺满，宽屏居中限宽，避免单行开关、输入框与滑杆被过度拉宽。
 */
val EXPRESSIVE_CONTENT_MAX_WIDTH = 640.dp

/** 将内容约束在 [EXPRESSIVE_CONTENT_MAX_WIDTH] 以内，在窄屏上等价于 `fillMaxWidth()`。 */
fun Modifier.expressiveReadableWidth(): Modifier =
    widthIn(max = EXPRESSIVE_CONTENT_MAX_WIDTH).fillMaxWidth()

/**
 * 统一的 M3 Expressive 提示横幅卡片（图标徽标 + 标题/说明 + 可选主操作按钮）。
 *
 * 适用于媒体库凭据提醒、分区存储降级说明等页面顶部提示，统一采用 `largeIncreased` 圆角、
 * 语义容器色与清晰的图标圆形底板，确保在 `errorContainer` / `secondaryContainer` /
 * `primaryContainer` 下均具备足够对比度。
 */
@Composable
fun ExpressiveBannerCard(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = contentColorFor(containerColor),
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        shape = ExpressiveTheme.shapes.largeIncreased,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 16.dp,
                    end = if (actionLabel != null && onAction != null) 8.dp else 16.dp,
                    top = 14.dp,
                    bottom = 14.dp,
                ),
            verticalAlignment = if (title != null || actionLabel != null) {
                Alignment.CenterVertically
            } else {
                Alignment.Top
            },
        ) {
            Surface(
                shape = ExpressiveTheme.shapes.full,
                color = contentColor.copy(alpha = 0.12f),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        style = ExpressiveTheme.typography.titleSmallEmphasized,
                    )
                }
                Text(
                    text = message,
                    style = if (title != null) {
                        MaterialTheme.typography.bodySmall
                    } else {
                        MaterialTheme.typography.bodyMedium
                    },
                )
            }
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.width(4.dp))
                TextButton(
                    onClick = onAction,
                    colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
                ) {
                    Text(
                        text = actionLabel,
                        style = ExpressiveTheme.typography.labelLargeEmphasized,
                    )
                }
            }
        }
    }
}

/**
 * 带胶囊数值徽标的 M3 Expressive 滑杆组件。
 *
 * 将参数名与当前数值分离展示：当前数值放在 `secondaryContainer` 胶囊中并用强调字重突出，
 * 拖动时数值一目了然；[onChangeFinished] 挂在松手回调上，便于区分「实时预览」与「落盘保存」。
 */
@Composable
fun ExpressiveLabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = ExpressiveTheme.typography.bodyLargeEmphasized,
            )
            Surface(
                shape = ExpressiveTheme.shapes.full,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Text(
                    text = valueText,
                    style = ExpressiveTheme.typography.labelMediumEmphasized,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = range,
            enabled = enabled,
        )
    }
}
