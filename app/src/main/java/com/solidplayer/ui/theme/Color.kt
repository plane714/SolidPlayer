package com.solidplayer.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 静态配色（Material 3 tonal palette）。
 *
 * ### 为什么要把**全部**角色都显式写出来
 * `lightColorScheme()` / `darkColorScheme()` 里没给的角色会落到 M3 基线默认值 ——
 * 那是一套**紫色调**的色板（`primaryContainer = #EADDFF`、`surfaceVariant = #E7E0EC` …）。
 * 早先只覆盖 primary / secondary / background / surface 四个角色，于是蓝灰底色上
 * 混着紫色容器：横幅、文件夹图标底色、缩略图占位、设置里的状态卡全是紫的。
 * 现在每个角色都由同一颗种子色推导，整套配色同源。
 *
 * ### 这些值是怎么来的
 * 种子色 [Seed]（沿用旧版 primary `#4C6FBF`），变体 **TonalSpot**（Android 12+ 动态取色
 * 默认用的那一种），由官方算法库 `@material/material-color-utilities` 算出：
 *
 * ```
 * scripts/gen-theme-palette.mjs "#4C6FBF" tonalSpot
 * ```
 *
 * 产物是**静态 hex**，不引入运行时依赖，构建照旧离线可用。
 * 换种子色 / 换变体时重新跑一次脚本，把输出整段替换到下面两个 scheme 里即可。
 *
 * ### 与动态取色的关系
 * Android 12+ 且用户没关「动态取色」时，运行时用的是系统壁纸色板（见 [SolidPlayerTheme]），
 * 这两套静态值只在 Android 7~11、或用户主动关掉动态取色时生效。
 * 两者的角色语义完全一致，所以页面代码不需要区分自己在用哪一套。
 */
internal val Seed = Color(0xFF4C6FBF)

// ── 浅色 ────────────────────────────────────────────────────────

internal val LightColors = lightColorScheme(
    primary = Color(0xFF475D92),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD9E2FF),
    onPrimaryContainer = Color(0xFF2F4578),
    inversePrimary = Color(0xFFB1C5FF),
    secondary = Color(0xFF585E71),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE2F9),
    onSecondaryContainer = Color(0xFF404659),
    tertiary = Color(0xFF725572),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFDD7FA),
    onTertiaryContainer = Color(0xFF593D59),
    background = Color(0xFFFAF8FF),
    onBackground = Color(0xFF1A1B21),
    surface = Color(0xFFFAF8FF),
    onSurface = Color(0xFF1A1B21),
    surfaceVariant = Color(0xFFE1E2EC),
    onSurfaceVariant = Color(0xFF44464F),
    surfaceTint = Color(0xFF475D92),
    inverseSurface = Color(0xFF2F3036),
    inverseOnSurface = Color(0xFFF1F0F7),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    outline = Color(0xFF757780),
    outlineVariant = Color(0xFFC5C6D0),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFAF8FF),
    surfaceDim = Color(0xFFDAD9E0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F3FA),
    surfaceContainer = Color(0xFFEEEDF4),
    surfaceContainerHigh = Color(0xFFE8E7EF),
    surfaceContainerHighest = Color(0xFFE2E2E9),
    primaryFixed = Color(0xFFD9E2FF),
    primaryFixedDim = Color(0xFFB1C5FF),
    onPrimaryFixed = Color(0xFF001946),
    onPrimaryFixedVariant = Color(0xFF2F4578),
    secondaryFixed = Color(0xFFDCE2F9),
    secondaryFixedDim = Color(0xFFC0C6DC),
    onSecondaryFixed = Color(0xFF151B2C),
    onSecondaryFixedVariant = Color(0xFF404659),
    tertiaryFixed = Color(0xFFFDD7FA),
    tertiaryFixedDim = Color(0xFFE0BBDD),
    onTertiaryFixed = Color(0xFF2A122C),
    onTertiaryFixedVariant = Color(0xFF593D59),
)

// ── 深色 ────────────────────────────────────────────────────────

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFB1C5FF),
    onPrimary = Color(0xFF162E60),
    primaryContainer = Color(0xFF2F4578),
    onPrimaryContainer = Color(0xFFD9E2FF),
    inversePrimary = Color(0xFF475D92),
    secondary = Color(0xFFC0C6DC),
    onSecondary = Color(0xFF2A3042),
    secondaryContainer = Color(0xFF404659),
    onSecondaryContainer = Color(0xFFDCE2F9),
    tertiary = Color(0xFFE0BBDD),
    onTertiary = Color(0xFF412742),
    tertiaryContainer = Color(0xFF593D59),
    onTertiaryContainer = Color(0xFFFDD7FA),
    background = Color(0xFF121318),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF44464F),
    onSurfaceVariant = Color(0xFFC5C6D0),
    surfaceTint = Color(0xFFB1C5FF),
    inverseSurface = Color(0xFFE2E2E9),
    inverseOnSurface = Color(0xFF2F3036),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF8F9099),
    outlineVariant = Color(0xFF44464F),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF38393F),
    surfaceDim = Color(0xFF121318),
    surfaceContainerLowest = Color(0xFF0C0E13),
    surfaceContainerLow = Color(0xFF1A1B21),
    surfaceContainer = Color(0xFF1E1F25),
    surfaceContainerHigh = Color(0xFF282A2F),
    surfaceContainerHighest = Color(0xFF33343A),
    primaryFixed = Color(0xFFD9E2FF),
    primaryFixedDim = Color(0xFFB1C5FF),
    onPrimaryFixed = Color(0xFF001946),
    onPrimaryFixedVariant = Color(0xFF2F4578),
    secondaryFixed = Color(0xFFDCE2F9),
    secondaryFixedDim = Color(0xFFC0C6DC),
    onSecondaryFixed = Color(0xFF151B2C),
    onSecondaryFixedVariant = Color(0xFF404659),
    tertiaryFixed = Color(0xFFFDD7FA),
    tertiaryFixedDim = Color(0xFFE0BBDD),
    onTertiaryFixed = Color(0xFF2A122C),
    onTertiaryFixedVariant = Color(0xFF593D59),
)
