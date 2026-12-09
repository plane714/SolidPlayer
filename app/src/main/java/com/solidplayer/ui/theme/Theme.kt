package com.solidplayer.ui.theme

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import com.solidplayer.core.data.preference.ThemeMode

/**
 * 播放页浮层用的配色方案。
 *
 * 播放页的控件永远压在**画面**上而不是 App 的背景上，所以它不跟应用的明暗模式走：
 * 无论 App 是浅色还是深色，这里给的都是**同一套色板的深色档**（`DarkColors`，
 * 或动态取色下的 `dynamicDarkColorScheme`）。
 *
 * 播放页用它包一层 `MaterialTheme`，于是菜单、滑杆、开关、输入框这些 M3 组件
 * 自动就是深底 + 主题强调色，不再需要给每个组件单独指定颜色。
 *
 * 默认值只为了让预览 / 单测环境不崩，真实值由 [SolidPlayerTheme] 提供。
 */
internal val LocalOverlayColorScheme = staticCompositionLocalOf { DarkColors }

/** 当前系统版本是否支持动态取色（Material You，Android 12+）。 */
internal val supportsDynamicColor: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Material 3 Expressive 主题扩展令牌统一读取入口（与 [MaterialTheme] 并列使用）。
 *
 * 标准 M3 角色继续从 `MaterialTheme.colorScheme` / `MaterialTheme.shapes` / `MaterialTheme.typography` 读取；
 * `material3 1.4.0` 稳定版中暂未公开的 M3E 扩展令牌统一从这里读取，避免各页面硬编码弹簧参数、圆角与字重：
 * - [motion]：6 档官方对齐弹簧规范（[SolidPlayerMotion]）
 * - [shapes]：增强大圆角与分组列表卡片圆角（[ExpressiveShapes]）
 * - [typography]：15 档 Emphasized 强调字体（[ExpressiveTypography]）
 */
object ExpressiveTheme {
    val motion: SolidPlayerMotion
        @Composable
        @ReadOnlyComposable
        get() = LocalSolidPlayerMotion.current

    val shapes: ExpressiveShapes
        @Composable
        @ReadOnlyComposable
        get() = LocalExpressiveShapes.current

    val typography: ExpressiveTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalExpressiveTypography.current
}

/**
 * 应用主题。
 *
 * @param themeMode 浅色 / 深色 / 跟随系统（设置页「外观」里选）。
 * @param dynamicColor 是否用系统壁纸色板；Android 12 以下恒为 false（走静态色板）。
 */
@Composable
fun SolidPlayerTheme(
    themeMode: ThemeMode = ThemeMode.FOLLOW_SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    // 判据用 themeMode 而不是再读一次 isSystemInDarkTheme()：它是这份配色的唯一真源，
    // 用户在设置里手动指定浅/深色时，这里不用改。
    val darkTheme = when (themeMode) {
        ThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val useDynamic = dynamicColor && supportsDynamicColor

    val colorScheme = when {
        useDynamic && darkTheme -> dynamicDarkColorScheme(context)
        useDynamic -> dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }
    // 浮层：永远取深色档（见 LocalOverlayColorScheme 的说明）。
    val overlayScheme = if (useDynamic) dynamicDarkColorScheme(context) else DarkColors

    // 状态栏/导航栏的「图标明暗」由系统按**窗口主题**决定，Compose 的配色改不到它，
    // 所以要在运行时补一刀（themes.xml 里的 windowLightStatusBar 只管窗口主题那一份）。
    //
    // 为什么不能只靠 values-night 覆盖：manifest 里 MainActivity 的 configChanges 含 uiMode，
    // 切系统深浅色时 Activity 不重建 → XML 主题不会重载 → 图标会一直停在旧的一档
    // （表现为「切了系统主题，得重启 App 状态栏图标才变」）。
    // 同理，用户在设置里手动指定了与系统相反的明暗，XML 那份更是无从得知。
    val view = LocalView.current
    val activity = LocalActivity.current
    SideEffect {
        // 把判断放进 lambda 而不是写成 if (…) SideEffect { … }：避免条件式调用副作用 API。
        if (view.isInEditMode) return@SideEffect
        val window = activity?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
        // 窗口底色也一起对齐：colors.xml 只能按**系统**深浅色给一份，
        // 开了动态取色或手动指定明暗后，窗口自己画的那几块像素（冷启动首帧前、窗口重绘时）
        // 必须跟着实际配色走，否则会闪一下异色。
        window.setBackgroundDrawable(colorScheme.background.toArgb().toDrawable())
    }

    CompositionLocalProvider(
        LocalOverlayColorScheme provides overlayScheme,
        LocalSolidPlayerMotion provides ExpressiveMotion,
        LocalExpressiveShapes provides SolidPlayerExpressiveShapes,
        LocalExpressiveTypography provides SolidPlayerExpressiveTypography,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SolidPlayerTypography,
            shapes = SolidPlayerShapes,
            content = content,
        )
    }
}
