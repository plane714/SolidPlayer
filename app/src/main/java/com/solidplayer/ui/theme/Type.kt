package com.solidplayer.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 字体体系（Material 3 type scale）。
 *
 * 取值就是 M3 规范的那张表，这里**逐条显式写出来**，不依赖 `Typography()` 的默认值：
 * 全 App 的字号 / 行高 / 字重第一次有了单一出处，要调某一级只改这一处。
 *
 * `fontFamily` 刻意不指定 —— 交给系统默认字体（Android 上是 Roboto，中文走系统回退字体），
 * 与之前的行为完全一致。
 */
internal val SolidPlayerTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp,
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 45.sp,
        lineHeight = 52.sp,
    ),
    displaySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 36.sp,
        lineHeight = 44.sp,
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 32.sp,
        lineHeight = 40.sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 36.sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
)

/**
 * Material 3 Expressive 强调字体体系（Emphasized type scale）。
 *
 * ### 为什么放在主题层自声明，而不是直接读 `Typography.*Emphasized`
 * 在稳定版 `material3-android:1.4.0` 中，`Typography.displayLargeEmphasized` 等 15 个强调属性仍为 `internal`。
 * 这里从 [SolidPlayerTypography] 派生出完整 15 档强调样式，字重严格对齐官方 `TypeScaleTokens.*EmphasizedWeight`：
 * - 基线为 `Normal` 的角色（Display / Headline / TitleLarge / Body）→ 提升为 [FontWeight.Medium]
 * - 基线为 `Medium` 的角色（TitleMedium / TitleSmall / Label）→ 提升为 [FontWeight.Bold]
 *
 * 用于页面大标题、分组标题、状态卡标题、空态标题、关键数值标签等需要突出视觉层次的位置。
 */
@Immutable
data class ExpressiveTypography(
    val displayLargeEmphasized: TextStyle,
    val displayMediumEmphasized: TextStyle,
    val displaySmallEmphasized: TextStyle,
    val headlineLargeEmphasized: TextStyle,
    val headlineMediumEmphasized: TextStyle,
    val headlineSmallEmphasized: TextStyle,
    val titleLargeEmphasized: TextStyle,
    val titleMediumEmphasized: TextStyle,
    val titleSmallEmphasized: TextStyle,
    val bodyLargeEmphasized: TextStyle,
    val bodyMediumEmphasized: TextStyle,
    val bodySmallEmphasized: TextStyle,
    val labelLargeEmphasized: TextStyle,
    val labelMediumEmphasized: TextStyle,
    val labelSmallEmphasized: TextStyle,
) {
    companion object {
        /** 从标准 M3 [Typography] 派生对应的 15 档 M3E Emphasized 样式。 */
        fun from(base: Typography): ExpressiveTypography = ExpressiveTypography(
            displayLargeEmphasized = base.displayLarge.copy(fontWeight = FontWeight.Medium),
            displayMediumEmphasized = base.displayMedium.copy(fontWeight = FontWeight.Medium),
            displaySmallEmphasized = base.displaySmall.copy(fontWeight = FontWeight.Medium),
            headlineLargeEmphasized = base.headlineLarge.copy(fontWeight = FontWeight.Medium),
            headlineMediumEmphasized = base.headlineMedium.copy(fontWeight = FontWeight.Medium),
            headlineSmallEmphasized = base.headlineSmall.copy(fontWeight = FontWeight.Medium),
            titleLargeEmphasized = base.titleLarge.copy(fontWeight = FontWeight.Medium),
            titleMediumEmphasized = base.titleMedium.copy(fontWeight = FontWeight.Bold),
            titleSmallEmphasized = base.titleSmall.copy(fontWeight = FontWeight.Bold),
            bodyLargeEmphasized = base.bodyLarge.copy(fontWeight = FontWeight.Medium),
            bodyMediumEmphasized = base.bodyMedium.copy(fontWeight = FontWeight.Medium),
            bodySmallEmphasized = base.bodySmall.copy(fontWeight = FontWeight.Medium),
            labelLargeEmphasized = base.labelLarge.copy(fontWeight = FontWeight.Bold),
            labelMediumEmphasized = base.labelMedium.copy(fontWeight = FontWeight.Bold),
            labelSmallEmphasized = base.labelSmall.copy(fontWeight = FontWeight.Bold),
        )
    }
}

/** 默认的 M3 Expressive 强调字体实例。 */
internal val SolidPlayerExpressiveTypography = ExpressiveTypography.from(SolidPlayerTypography)

/** 供 [ExpressiveTheme.typography] 读取的 CompositionLocal。 */
internal val LocalExpressiveTypography = staticCompositionLocalOf { SolidPlayerExpressiveTypography }
