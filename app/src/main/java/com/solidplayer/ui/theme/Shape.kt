package com.solidplayer.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp

/**
 * 圆角体系（Material 3 shape scale）。
 *
 * 取值与 M3 规范一致：4 / 8 / 12 / 16 / 28dp。
 *
 * 存在的意义不是「换了圆角」，而是**给全 App 一个统一的取值入口**：
 * 之前各处硬编码 3 / 6 / 8 / 12 / 14dp，五个数字散在十几个文件里，
 * 改一处圆角要全局搜索、还得想「这个 6dp 是不是故意的」。
 * 之后新代码一律写 `MaterialTheme.shapes.medium` 或 `ExpressiveTheme.shapes.*`。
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

/**
 * Material 3 Expressive 扩展圆角体系。
 *
 * ### 为什么放在主题层自声明，而不是直接读 `Shapes.largeIncreased`
 * 在稳定版 `material3-android:1.4.0` 中，`Shapes.largeIncreased` / `extraLargeIncreased` /
 * `extraExtraLarge` 仍为 `internal`。这里严格对齐官方 `ShapeTokens` 数值（20 / 32 / 48dp），
 * 并集中提供 M3E 分组列表卡片（外大内小圆角）与胶囊形控件的统一入口，避免页面散落 `RoundedCornerShape(...)`。
 */
@Immutable
data class ExpressiveShapes(
    /** 增强大圆角（20dp，对齐官方 `CornerLargeIncreased`）：横幅卡片、分组容器外角、重点内容卡片 */
    val largeIncreased: CornerBasedShape = RoundedCornerShape(LARGE_INCREASED_DP),
    /** 增强超大圆角（32dp，对齐官方 `CornerExtraLargeIncreased`）：全屏卡片、大尺寸弹层容器 */
    val extraLargeIncreased: CornerBasedShape = RoundedCornerShape(EXTRA_LARGE_INCREASED_DP),
    /** 特大圆角（48dp，对齐官方 `CornerExtraExtraLarge`）：Hero 图标容器、视觉焦点块 */
    val extraExtraLarge: CornerBasedShape = RoundedCornerShape(EXTRA_EXTRA_LARGE_DP),
    /** 全圆角 / 胶囊形（对齐官方 `CornerFull`）：计数胶囊、圆形图标底板、强调按钮 */
    val full: CornerBasedShape = CircleShape,
    /** 分组列表卡片 —— 单一项（四角 20dp） */
    val groupedSingle: CornerBasedShape = RoundedCornerShape(GROUPED_OUTER_DP),
    /** 分组列表卡片 —— 首项（上 20dp、下 4dp） */
    val groupedTop: CornerBasedShape = RoundedCornerShape(
        topStart = GROUPED_OUTER_DP,
        topEnd = GROUPED_OUTER_DP,
        bottomStart = GROUPED_INNER_DP,
        bottomEnd = GROUPED_INNER_DP,
    ),
    /** 分组列表卡片 —— 中间项（四角 4dp） */
    val groupedMiddle: CornerBasedShape = RoundedCornerShape(GROUPED_INNER_DP),
    /** 分组列表卡片 —— 末项（上 4dp、下 20dp） */
    val groupedBottom: CornerBasedShape = RoundedCornerShape(
        topStart = GROUPED_INNER_DP,
        topEnd = GROUPED_INNER_DP,
        bottomStart = GROUPED_OUTER_DP,
        bottomEnd = GROUPED_OUTER_DP,
    ),
) {
    /**
     * 按条目在分组内的位置返回对应的 M3E 分组卡片圆角。
     *
     * - 仅 1 项 → [groupedSingle]
     * - 首项 → [groupedTop]
     * - 末项 → [groupedBottom]
     * - 其余中间项 → [groupedMiddle]
     */
    fun groupedItem(index: Int, count: Int): CornerBasedShape {
        require(count > 0) { "count must be > 0, got $count" }
        require(index in 0 until count) { "index $index out of range 0 until $count" }
        return when {
            count == 1 -> groupedSingle
            index == 0 -> groupedTop
            index == count - 1 -> groupedBottom
            else -> groupedMiddle
        }
    }

    companion object {
        val LARGE_INCREASED_DP = 20.dp
        val EXTRA_LARGE_INCREASED_DP = 32.dp
        val EXTRA_EXTRA_LARGE_DP = 48.dp
        val GROUPED_OUTER_DP = LARGE_INCREASED_DP
        val GROUPED_INNER_DP = 4.dp
    }
}

/** 默认的 M3 Expressive 扩展圆角实例。 */
internal val SolidPlayerExpressiveShapes = ExpressiveShapes()

/** 供 [ExpressiveTheme.shapes] 读取的 CompositionLocal。 */
internal val LocalExpressiveShapes = staticCompositionLocalOf { SolidPlayerExpressiveShapes }
