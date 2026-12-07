package com.solidplayer.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solidplayer.R
import com.solidplayer.core.data.preference.DanmakuPreferenceCodec
import com.solidplayer.core.data.preference.DanmakuPreferences
import com.solidplayer.core.data.preference.SubtitleLanguage
import com.solidplayer.core.data.preference.SubtitlePreferenceCodec
import com.solidplayer.core.data.preference.SubtitlePreferences
import com.solidplayer.core.data.preference.ThemeMode
import com.solidplayer.core.data.preference.ThemePreferences
import com.solidplayer.core.data.repository.DanmakuCacheStats
import com.solidplayer.ui.common.ThumbnailCacheStats
import com.solidplayer.ui.theme.supportsDynamicColor
import kotlin.math.roundToInt

private const val APPLY_URL = "https://www.dandanplay.com/open.html"

/** 设置二级页切换的时长（M3 shared axis 的推荐值）。 */
private const val SETTINGS_TRANSITION_MS = 300

/**
 * 设置页内的「二级页面」。
 *
 * 一级页面是一张菜单列表（字幕 / 弹幕 / 弹弹play 凭据 / 缓存），点进去才展开具体设置。
 * 用本地状态做二级页而不是引入导航路由：设置页内部层级很浅，一个 `when` 就够，
 * 还免去了「返回键」与导航栈同步的麻烦（见 [SettingsScreen] 里的 BackHandler）。
 */
private enum class SettingsPage { ROOT, APPEARANCE, SUBTITLE, DANMAKU, CREDENTIALS, CACHE, THUMBNAIL_CACHE }

/**
 * 软件设置页。
 *
 * 一级菜单按产品要求收敛为两类核心偏好：
 *   1. 字幕 —— 默认字幕语言（默认简体中文 / sc）、字幕样式；
 *   2. 弹幕 —— 原来放在播放页「弹幕设置」面板里的全部弹幕参数搬到这里。
 *
 * 另外保留「弹弹play 凭据」与「弹幕缓存」两项，它们不是「偏好」而是「配置 / 维护」，
 * 跟产品无关但删不掉，所以作为独立一级入口保留下来，不塞进上面两个菜单。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val uriHandler = LocalUriHandler.current

    var page by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }

    // 二级菜单（字幕 / 弹幕 / 凭据 / 缓存）里，系统返回手势 / 返回键应先回到一级菜单，
    // 而不是直接把设置页 pop 掉退回文件夹列表。只有停在一级菜单时才把返回交给导航栈。
    BackHandler(enabled = page != SettingsPage.ROOT) {
        page = SettingsPage.ROOT
    }

    // asString() 是 @Composable，先在组合里取好 String，副作用里直接用
    val hintText = state.hint?.asString()
    LaunchedEffect(state.hint) {
        if (hintText != null) {
            snackbarHostState.showSnackbar(hintText)
            viewModel.consumeHint()
        }
    }

    // 顶栏随内容滚动折叠；一级菜单与二级页共用一个顶栏，标题随页面切换淡入淡出
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                title = {
                    AnimatedContent(
                        targetState = page,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                    ) { target ->
                        Text(
                            when (target) {
                                SettingsPage.ROOT -> stringResource(R.string.common_settings)
                                SettingsPage.APPEARANCE -> stringResource(R.string.settings_appearance_title)
                                SettingsPage.SUBTITLE -> stringResource(R.string.subtitle_title)
                                SettingsPage.DANMAKU -> stringResource(R.string.danmaku_title)
                                SettingsPage.CREDENTIALS -> stringResource(R.string.settings_credentials_title)
                                SettingsPage.CACHE -> stringResource(R.string.settings_danmaku_cache_title)
                                SettingsPage.THUMBNAIL_CACHE ->
                                    stringResource(R.string.settings_thumbnail_cache_title)
                            },
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (page == SettingsPage.ROOT) onBack() else page = SettingsPage.ROOT
                        },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_cd_back),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        // 二级页切换：M3 的 shared axis X —— 前进时新页从右、返回时从左，各带 1/4 屏位移 + 淡入淡出。
        // 每个页面各自持有滚动状态（rememberScrollState 跟着 targetState 走），
        // 否则从长页面滚到一半切到短页面时会停在半空。
        AnimatedContent(
            targetState = page,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            transitionSpec = {
                val sign = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(tween(SETTINGS_TRANSITION_MS)) { it / 4 * sign } +
                    fadeIn(tween(SETTINGS_TRANSITION_MS)))
                    .togetherWith(
                        slideOutHorizontally(tween(SETTINGS_TRANSITION_MS)) { -it / 4 * sign } +
                            fadeOut(tween(SETTINGS_TRANSITION_MS)),
                    )
                    .using(SizeTransform(clip = false))
            },
        ) { target ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (target) {
                    SettingsPage.ROOT -> SettingsRoot(
                        state = state,
                        onOpenAppearance = { page = SettingsPage.APPEARANCE },
                        onOpenSubtitle = { page = SettingsPage.SUBTITLE },
                        onOpenDanmaku = { page = SettingsPage.DANMAKU },
                        onOpenCredentials = { page = SettingsPage.CREDENTIALS },
                        onOpenCache = { page = SettingsPage.CACHE },
                        onOpenThumbnailCache = { page = SettingsPage.THUMBNAIL_CACHE },
                    )

                    SettingsPage.APPEARANCE -> AppearanceSettingsSection(
                        themePrefs = state.themePrefs,
                        onModeChange = viewModel::setThemeMode,
                        onDynamicColorChange = viewModel::setDynamicColor,
                    )

                    SettingsPage.SUBTITLE -> SubtitleSettingsSection(
                        subtitlePrefs = state.subtitlePrefs,
                        onDefaultLanguageChange = viewModel::setDefaultLanguage,
                        onTextSizeChange = viewModel::setSubtitleTextSizeSp,
                        onOutlineChange = viewModel::setSubtitleOutlineEnabled,
                        onCommitStyle = viewModel::persistSubtitleStyle,
                        onReset = viewModel::resetSubtitleStyle,
                    )

                    SettingsPage.DANMAKU -> DanmakuSettingsSection(
                        prefs = state.danmakuPrefs,
                        onToggle = viewModel::setDanmakuEnabled,
                        onAlphaChange = viewModel::setAlphaPercent,
                        onTextScaleChange = viewModel::setTextScalePercent,
                        onScrollSecondsChange = viewModel::setScrollSeconds,
                        onStrokeWidthChange = viewModel::setStrokeWidthDp,
                        onDisplayAreaChange = viewModel::setDisplayAreaPercent,
                        onCommitStyle = viewModel::persistDanmakuStyle,
                        onApplyBlockRules = viewModel::applyBlockRules,
                        onReset = viewModel::resetDanmakuStyle,
                    )

                    SettingsPage.CREDENTIALS -> CredentialsSection(
                        state = state,
                        applyUrl = APPLY_URL,
                        onApply = { uriHandler.openUri(APPLY_URL) },
                        onAppIdChange = viewModel::onAppIdChange,
                        onAppSecretChange = viewModel::onAppSecretChange,
                        onToggleSecretVisible = viewModel::toggleSecretVisible,
                        onTestConnection = viewModel::testConnection,
                        onSave = viewModel::save,
                        onAskClear = viewModel::askClear,
                    )

                    SettingsPage.CACHE -> CacheSection(
                        stats = state.cacheStats,
                        clearing = state.clearingCache,
                        onRefresh = viewModel::refreshCacheStats,
                        onClear = viewModel::askClearCache,
                    )

                    SettingsPage.THUMBNAIL_CACHE -> ThumbnailCacheSection(
                        stats = state.thumbnailStats,
                        clearing = state.clearingThumbnailCache,
                        onRefresh = viewModel::refreshThumbnailStats,
                        onClear = viewModel::askClearThumbnailCache,
                    )
                }
            }
        }
    }

    if (state.confirmClear) {
        AlertDialog(
            onDismissRequest = viewModel::dismissClear,
            title = { Text(stringResource(R.string.settings_credentials_clear_title)) },
            text = { Text(stringResource(R.string.settings_credentials_clear_message)) },
            confirmButton = {
                TextButton(onClick = viewModel::clear) {
                    Text(stringResource(R.string.settings_confirm_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissClear) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (state.confirmClearCache) {
        AlertDialog(
            onDismissRequest = viewModel::dismissClearCache,
            title = { Text(stringResource(R.string.settings_danmaku_cache_clear_title)) },
            text = {
                Text(
                    pluralStringResource(
                        R.plurals.settings_danmaku_cache_clear_message,
                        state.cacheStats.episodes,
                        state.cacheStats.episodes,
                        formatBytes(state.cacheStats.bytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::clearCache) {
                    Text(stringResource(R.string.settings_danmaku_cache_clear_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissClearCache) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (state.confirmClearThumbnailCache) {
        AlertDialog(
            onDismissRequest = viewModel::dismissClearThumbnailCache,
            title = { Text(stringResource(R.string.settings_thumbnail_cache_clear_title)) },
            text = {
                Text(
                    pluralStringResource(
                        R.plurals.settings_thumbnail_cache_clear_message,
                        state.thumbnailStats.entries,
                        state.thumbnailStats.entries,
                        formatBytes(state.thumbnailStats.bytes),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::clearThumbnailCache) {
                    Text(stringResource(R.string.settings_confirm_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissClearThumbnailCache) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

// ── 一级：菜单列表 ────────────────────────────────────────────────

@Composable
private fun SettingsRoot(
    state: SettingsUiState,
    onOpenAppearance: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onOpenDanmaku: () -> Unit,
    onOpenCredentials: () -> Unit,
    onOpenCache: () -> Unit,
    onOpenThumbnailCache: () -> Unit,
) {
    SettingsGroup(title = stringResource(R.string.settings_group_playback_appearance)) {
        SettingsMenuItem(
            icon = Icons.Filled.Palette,
            title = stringResource(R.string.settings_appearance_title),
            subtitle = appearanceSummary(state.themePrefs),
            onClick = onOpenAppearance,
        )
        SettingsDivider()
        SettingsMenuItem(
            icon = Icons.Filled.Subtitles,
            title = stringResource(R.string.subtitle_title),
            subtitle = stringResource(
                R.string.settings_subtitle_default_language_summary,
                state.subtitlePrefs.defaultLanguage.displayName,
            ),
            onClick = onOpenSubtitle,
        )
        SettingsDivider()
        SettingsMenuItem(
            icon = Icons.AutoMirrored.Filled.Comment,
            title = stringResource(R.string.danmaku_title),
            subtitle = if (state.danmakuPrefs.enabled) {
                stringResource(
                    R.string.settings_danmaku_summary_on,
                    state.danmakuPrefs.alphaPercent,
                )
            } else {
                stringResource(R.string.settings_danmaku_summary_off)
            },
            onClick = onOpenDanmaku,
        )
    }
    SettingsGroup(title = stringResource(R.string.settings_group_credentials_cache)) {
        SettingsMenuItem(
            icon = Icons.Filled.Key,
            title = stringResource(R.string.settings_credentials_title),
            subtitle = if (state.configured) {
                stringResource(R.string.settings_credentials_configured)
            } else {
                stringResource(R.string.settings_credentials_not_configured)
            },
            onClick = onOpenCredentials,
        )
        SettingsDivider()
        SettingsMenuItem(
            icon = Icons.Filled.CloudDownload,
            title = stringResource(R.string.settings_danmaku_cache_title),
            subtitle = if (state.cacheStats.isEmpty) {
                stringResource(R.string.settings_cache_empty)
            } else {
                pluralStringResource(
                    R.plurals.settings_danmaku_cache_summary,
                    state.cacheStats.episodes,
                    state.cacheStats.episodes,
                    formatBytes(state.cacheStats.bytes),
                )
            },
            onClick = onOpenCache,
        )
        SettingsDivider()
        SettingsMenuItem(
            icon = Icons.Filled.Image,
            title = stringResource(R.string.settings_thumbnail_cache_title),
            subtitle = if (state.thumbnailStats.isEmpty) {
                stringResource(R.string.settings_cache_empty)
            } else {
                pluralStringResource(
                    R.plurals.settings_thumbnail_cache_summary,
                    state.thumbnailStats.entries,
                    state.thumbnailStats.entries,
                    formatBytes(state.thumbnailStats.bytes),
                )
            },
            onClick = onOpenThumbnailCache,
        )
    }
}

/** 一组菜单：M3 的分组标题（titleSmall + primary）+ 一张卡片容器。 */
@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp),
        )
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) { content() }
        }
    }
}

/** 组内的分隔线：内缩到图标之后（M3 inset divider），不给最后一项加。 */
@Composable
private fun SettingsDivider() {
    HorizontalDivider(modifier = Modifier.padding(start = 56.dp))
}

@Composable
private fun SettingsMenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        // 容器色让给外层的卡片，否则卡片里会再套一层 surface
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

// ── 二级：外观 ────────────────────────────────────────────────────

/** 一级菜单上的摘要：模式 + 动态取色状态。 */
@Composable
private fun appearanceSummary(prefs: ThemePreferences): String {
    val color = when {
        !supportsDynamicColor -> null
        prefs.dynamicColor -> stringResource(R.string.settings_appearance_dynamic_color)
        else -> stringResource(R.string.settings_appearance_fixed_color)
    }
    return listOfNotNull(prefs.mode.displayName, color).joinToString(" · ")
}

@Composable
private fun AppearanceSettingsSection(
    themePrefs: ThemePreferences,
    onModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.settings_appearance_theme_mode_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ThemeMode.entries.forEach { mode ->
                    RadioOptionRow(
                        title = mode.displayName,
                        subtitle = when (mode) {
                            ThemeMode.FOLLOW_SYSTEM ->
                                stringResource(R.string.settings_appearance_mode_follow_system_desc)
                            ThemeMode.LIGHT ->
                                stringResource(R.string.settings_appearance_mode_light_desc)
                            ThemeMode.DARK ->
                                stringResource(R.string.settings_appearance_mode_dark_desc)
                        },
                        selected = themePrefs.mode == mode,
                        onClick = { onModeChange(mode) },
                    )
                }
            }

            SectionDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.settings_appearance_dynamic_color),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = if (supportsDynamicColor) {
                            stringResource(R.string.settings_appearance_dynamic_color_desc_supported)
                        } else {
                            stringResource(R.string.settings_appearance_dynamic_color_desc_unsupported)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = themePrefs.dynamicColor && supportsDynamicColor,
                    onCheckedChange = onDynamicColorChange,
                    enabled = supportsDynamicColor,
                )
            }
        }
    }
}

// ── 二级：字幕 ────────────────────────────────────────────────────

@Composable
private fun SubtitleSettingsSection(
    subtitlePrefs: SubtitlePreferences,
    onDefaultLanguageChange: (SubtitleLanguage) -> Unit,
    onTextSizeChange: (Int) -> Unit,
    onOutlineChange: (Boolean) -> Unit,
    onCommitStyle: () -> Unit,
    onReset: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.settings_subtitle_default_language_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.settings_subtitle_default_language_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // 语言选项用一排单选式的文字按钮，项数少（5 个），比下拉菜单更直观
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SubtitleLanguage.entries.forEach { language ->
                    RadioOptionRow(
                        title = language.displayName,
                        subtitle = language.tag,
                        selected = subtitlePrefs.defaultLanguage == language,
                        onClick = { onDefaultLanguageChange(language) },
                    )
                }
            }

            SectionDivider()

            Text(
                stringResource(R.string.settings_subtitle_style_title),
                style = MaterialTheme.typography.titleMedium,
            )

            LabeledSlider(
                label = stringResource(R.string.common_text_size_label),
                valueText = SubtitlePreferenceCodec.describeTextSize(subtitlePrefs.textSizeSp),
                value = subtitlePrefs.textSizeSp.toFloat(),
                range = SubtitlePreferenceCodec.MIN_TEXT_SIZE_SP.toFloat()..
                    SubtitlePreferenceCodec.MAX_TEXT_SIZE_SP.toFloat(),
                onChange = { onTextSizeChange(it.roundToInt()) },
                onChangeFinished = onCommitStyle,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.subtitle_outline_label),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = if (subtitlePrefs.outlineEnabled) {
                            stringResource(R.string.subtitle_outline_on)
                        } else {
                            stringResource(R.string.subtitle_outline_off)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = subtitlePrefs.outlineEnabled,
                    onCheckedChange = {
                        onOutlineChange(it)
                        onCommitStyle()
                    },
                )
            }

            TextButton(onClick = onReset) { Text(stringResource(R.string.common_restore_defaults)) }
        }
    }
}

@Composable
private fun RadioOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ── 二级：弹幕（原播放页「弹幕设置」面板搬到这里）─────────────────

@Composable
private fun DanmakuSettingsSection(
    prefs: DanmakuPreferences,
    onToggle: (Boolean) -> Unit,
    onAlphaChange: (Int) -> Unit,
    onTextScaleChange: (Int) -> Unit,
    onScrollSecondsChange: (Float) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onDisplayAreaChange: (Int) -> Unit,
    onCommitStyle: () -> Unit,
    onApplyBlockRules: (String) -> Unit,
    onReset: () -> Unit,
) {
    // 屏蔽词是「编辑 → 应用」两段式（改完要重建时间轴，不能每敲一个字就跑一次）
    var rulesDraft by remember(prefs.blockRulesRaw) { mutableStateOf(prefs.blockRulesRaw) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.settings_danmaku_enabled_label),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = if (prefs.enabled) {
                            stringResource(R.string.settings_danmaku_state_on)
                        } else {
                            stringResource(R.string.settings_danmaku_state_off)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = prefs.enabled, onCheckedChange = onToggle)
            }

            SectionDivider()

            LabeledSlider(
                label = stringResource(R.string.danmaku_alpha_label),
                valueText = stringResource(
                    R.string.danmaku_percent_value,
                    prefs.alphaPercent,
                ),
                value = prefs.alphaPercent.toFloat(),
                range = DanmakuPreferenceCodec.MIN_ALPHA_PERCENT.toFloat()..
                    DanmakuPreferenceCodec.MAX_ALPHA_PERCENT.toFloat(),
                onChange = { onAlphaChange(it.toInt()) },
                onChangeFinished = onCommitStyle,
            )

            LabeledSlider(
                label = stringResource(R.string.common_text_size_label),
                valueText = stringResource(
                    R.string.danmaku_percent_value,
                    prefs.textScalePercent,
                ),
                value = prefs.textScalePercent.toFloat(),
                range = DanmakuPreferenceCodec.MIN_TEXT_SCALE_PERCENT.toFloat()..
                    DanmakuPreferenceCodec.MAX_TEXT_SCALE_PERCENT.toFloat(),
                onChange = { onTextScaleChange(it.toInt()) },
                onChangeFinished = onCommitStyle,
            )

            LabeledSlider(
                label = stringResource(R.string.danmaku_display_area_label),
                valueText = if (prefs.displayAreaPercent >=
                    DanmakuPreferenceCodec.MAX_DISPLAY_AREA_PERCENT
                ) {
                    stringResource(R.string.danmaku_display_area_full)
                } else {
                    stringResource(
                        R.string.danmaku_percent_value,
                        prefs.displayAreaPercent,
                    )
                },
                value = prefs.displayAreaPercent.toFloat(),
                range = DanmakuPreferenceCodec.MIN_DISPLAY_AREA_PERCENT.toFloat()..
                    DanmakuPreferenceCodec.MAX_DISPLAY_AREA_PERCENT.toFloat(),
                onChange = { onDisplayAreaChange(it.toInt()) },
                onChangeFinished = onCommitStyle,
            )
            Text(
                text = stringResource(R.string.settings_danmaku_display_area_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            LabeledSlider(
                label = stringResource(R.string.danmaku_scroll_seconds_label),
                valueText = "%.1fs".format(prefs.scrollSeconds),
                value = prefs.scrollSeconds,
                range = DanmakuPreferenceCodec.MIN_SCROLL_SECONDS..
                    DanmakuPreferenceCodec.MAX_SCROLL_SECONDS,
                onChange = onScrollSecondsChange,
                onChangeFinished = onCommitStyle,
            )

            LabeledSlider(
                label = stringResource(R.string.danmaku_stroke_width_label),
                valueText = if (prefs.strokeWidthDp <= 0f) {
                    stringResource(R.string.danmaku_stroke_solid)
                } else {
                    "%.1fdp".format(prefs.strokeWidthDp)
                },
                value = prefs.strokeWidthDp,
                range = DanmakuPreferenceCodec.MIN_STROKE_DP..
                    DanmakuPreferenceCodec.MAX_STROKE_DP,
                onChange = onStrokeWidthChange,
                onChangeFinished = onCommitStyle,
            )

            SectionDivider()

            OutlinedTextField(
                value = rulesDraft,
                onValueChange = { rulesDraft = it },
                label = { Text(stringResource(R.string.danmaku_block_rules_label)) },
                placeholder = {
                    Text(stringResource(R.string.danmaku_block_rules_placeholder))
                },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 88.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { onApplyBlockRules(rulesDraft) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.danmaku_block_rules_apply))
                }
                TextButton(onClick = onReset) { Text(stringResource(R.string.common_restore_defaults)) }
            }
            Text(
                text = stringResource(R.string.danmaku_block_rules_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ── 二级：凭据 ────────────────────────────────────────────────────

@Composable
private fun CredentialsSection(
    state: SettingsUiState,
    applyUrl: String,
    onApply: () -> Unit,
    onAppIdChange: (String) -> Unit,
    onAppSecretChange: (String) -> Unit,
    onToggleSecretVisible: () -> Unit,
    onTestConnection: () -> Unit,
    onSave: () -> Unit,
    onAskClear: () -> Unit,
) {
    StatusCard(configured = state.configured, applyUrl = applyUrl, onApply = onApply)

    OutlinedTextField(
        value = state.appId,
        onValueChange = onAppIdChange,
        label = { Text(stringResource(R.string.settings_credentials_app_id_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )

    OutlinedTextField(
        value = state.appSecret,
        onValueChange = onAppSecretChange,
        label = { Text(stringResource(R.string.settings_credentials_app_secret_label)) },
        singleLine = true,
        visualTransformation = if (state.secretVisible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = {
            IconButton(onClick = onToggleSecretVisible) {
                Icon(
                    imageVector = if (state.secretVisible) {
                        Icons.Filled.VisibilityOff
                    } else {
                        Icons.Filled.Visibility
                    },
                    contentDescription = if (state.secretVisible) {
                        stringResource(R.string.settings_cd_hide_secret)
                    } else {
                        stringResource(R.string.settings_cd_show_secret)
                    },
                )
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth(),
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(
            onClick = onTestConnection,
            enabled = !state.verifying && state.inputComplete,
            modifier = Modifier.weight(1f),
        ) {
            if (state.verifying) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Text(stringResource(R.string.settings_credentials_test_connection))
            }
        }

        Button(
            onClick = onSave,
            enabled = state.inputComplete,
            modifier = Modifier.weight(1f),
        ) {
            Text(stringResource(R.string.settings_credentials_save))
        }
    }

    VerifyResultText(state.verifyResult)

    // 破坏性动作：文字用 error 色，别让它和「保存」看起来是同一类按钮
    TextButton(
        onClick = onAskClear,
        enabled = state.configured,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Text(stringResource(R.string.settings_credentials_clear))
    }

    Text(
        text = stringResource(R.string.settings_credentials_privacy_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ── 二级：缓存 ────────────────────────────────────────────────────

@Composable
private fun CacheSection(
    stats: DanmakuCacheStats,
    clearing: Boolean,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
) {
    CacheCard(
        stats = stats,
        clearing = clearing,
        onClear = onClear,
    )
    OutlinedButton(onClick = onRefresh) {
        Text(stringResource(R.string.settings_cache_refresh_stats))
    }
}

// ── 二级：缩略图缓存 ──────────────────────────────────────────────

@Composable
private fun ThumbnailCacheSection(
    stats: ThumbnailCacheStats,
    clearing: Boolean,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.settings_thumbnail_cache_title),
                style = MaterialTheme.typography.titleMedium,
            )

            Text(
                text = if (stats.isEmpty) {
                    stringResource(R.string.settings_thumbnail_cache_empty_desc)
                } else {
                    pluralStringResource(
                        R.plurals.settings_thumbnail_cache_detail,
                        stats.entries,
                        stats.entries,
                        formatBytes(stats.bytes),
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
            )

            OutlinedButton(
                onClick = onClear,
                enabled = !stats.isEmpty && !clearing,
            ) {
                if (clearing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.settings_thumbnail_cache_clear))
                }
            }

            Text(
                text = stringResource(R.string.settings_thumbnail_cache_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    OutlinedButton(onClick = onRefresh) {
        Text(stringResource(R.string.settings_cache_refresh_stats))
    }
}

/**
 * 弹幕缓存区块。
 *
 * 为什么要给用户这个入口：弹弹play 官方对调用频率敏感（文档 §10），
 * 所以缓存是「必须做」的；但既然是缓存，就也得让用户看得见、清得掉。
 */
@Composable
private fun CacheCard(
    stats: DanmakuCacheStats,
    clearing: Boolean,
    onClear: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.settings_danmaku_cache_title),
                style = MaterialTheme.typography.titleMedium,
            )

            Text(
                text = if (stats.isEmpty) {
                    stringResource(R.string.settings_danmaku_cache_empty_desc)
                } else {
                    pluralStringResource(
                        R.plurals.settings_danmaku_cache_summary,
                        stats.episodes,
                        stats.episodes,
                        formatBytes(stats.bytes),
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
            )

            OutlinedButton(
                onClick = onClear,
                enabled = !stats.isEmpty && !clearing,
            ) {
                if (clearing) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.settings_danmaku_cache_clear))
                }
            }

            Text(
                text = stringResource(R.string.settings_danmaku_cache_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 字节数的可读展示。缓存量级在 KB ~ 几十 MB，MB 保留一位小数足够。 */
private fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 KB"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
}

@Composable
private fun StatusCard(configured: Boolean, applyUrl: String, onApply: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (configured) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.errorContainer
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (configured) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                    contentDescription = null,
                )
                Text(
                    text = if (configured) {
                        stringResource(R.string.settings_credentials_status_configured)
                    } else {
                        stringResource(R.string.settings_credentials_status_not_configured)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = if (configured) {
                    stringResource(R.string.settings_credentials_status_configured_desc)
                } else {
                    stringResource(R.string.settings_credentials_status_not_configured_desc)
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.settings_credentials_apply_entry_label),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = onApply) { Text(applyUrl) }
            }
        }
    }
}

@Composable
private fun VerifyResultText(result: VerifyResult?) {
    when (result) {
        null -> Unit
        is VerifyResult.Ok -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.settings_credentials_verify_success),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        is VerifyResult.Error -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
            Text(
                text = result.message.asString(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** 设置页里的分组分隔线。 */
@Composable
private fun SectionDivider() {
    HorizontalDivider()
}

/**
 * 带标题与数值的滑杆（设置页专用）。
 *
 * [onChangeFinished] 挂在 `onValueChangeFinished` 上（松手时才回调），
 * 用来把「拖动中的每帧改动」和「落库」分开。
 */
@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}
