package com.solidplayer.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * 圆角体系（Material 3 shape scale）。
 *
 * 取值与 M3 规范一致：4 / 8 / 12 / 16 / 28dp。
 *
 * 存在的意义不是「换了圆角」，而是**给全 App 一个统一的取值入口**：
 * 之前各处硬编码 3 / 6 / 8 / 12 / 14dp，五个数字散在十几个文件里，
 * 改一处圆角要全局搜索、还得想「这个 6dp 是不是故意的」。
 * 之后新代码一律写 `MaterialTheme.shapes.medium`，旧代码逐步替换。
 */
internal val SolidPlayerShapes = Shapes(
    /** 角标、进度条等小元件 */
    extraSmall = RoundedCornerShape(4.dp),
    /** 按钮、输入框 */
    small = RoundedCornerShape(8.dp),
    /** 卡片、列表里的图标底板 */
    medium = RoundedCornerShape(12.dp),
    /** 横幅、面板 */
    large = RoundedCornerShape(16.dp),
    /** 底部弹层、对话框 */
    extraLarge = RoundedCornerShape(28.dp),
)
