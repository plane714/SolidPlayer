package com.solidplayer.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solidplayer.R
import com.solidplayer.core.data.preference.AutoIdentifyMode
import com.solidplayer.core.data.preference.DanmakuPreferenceCodec
import com.solidplayer.core.data.preference.DanmakuPreferences
import com.solidplayer.core.data.preference.SubtitleLanguage
import com.solidplayer.core.data.preference.SubtitlePreferenceCodec
import com.solidplayer.core.data.preference.SubtitlePreferences
import com.solidplayer.core.data.preference.ThemeMode
import com.solidplayer.core.data.preference.ThemePreferences
import com.solidplayer.core.data.repository.DanmakuCacheStats
import com.solidplayer.ui.common.ExpressiveGroupedCard
import com.solidplayer.ui.common.ExpressiveGroupedItem
import com.solidplayer.ui.common.ExpressiveGroupedSection
import com.solidplayer.ui.common.ExpressiveLabeledSlider
import com.solidplayer.ui.common.ThumbnailCacheStats
import com.solidplayer.ui.common.expressiveReadableWidth
import com.solidplayer.ui.theme.ExpressiveTheme
import com.solidplayer.ui.theme.supportsDynamicColor
import kotlin.math.roundToInt

private const val APPLY_URL = "https://www.dandanplay.com/open.html"

/**
 * 设置页内的「二级页面」。
 *
 * 一级页面是一张菜单列表（外观 / 字幕 / 弹幕 / 弹弹play 凭据 / 缓存），点进去才展开具体设置。
 * 用本地状态做二级页而不是引入导航路由：设置页内部层级很浅，一个 `when` 就够，
 * 还免去了「返回键」与导航栈同步的麻烦（见 [SettingsScreen] 里的 BackHandler）。
 */
private enum class SettingsPage { ROOT, APPEARANCE, SUBTITLE, DANMAKU, CREDENTIALS, CACHE, THUMBNAIL_CACHE }

/**
 * 软件设置页（Material 3 Expressive 分组列表 + 弹簧动效 + 宽屏响应式限宽）。
 *
 * 一级菜单按产品要求收敛为两类核心偏好：
 *   1. 外观 / 字幕 / 弹幕 —— 主题模式、默认字幕语言与样式、全部弹幕参数；
 *   2. 弹弹play 凭据 / 缓存 —— 配置与维护入口。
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
    val motion = ExpressiveTheme.motion

    var page by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }

    // 二级菜单（外观 / 字幕 / 弹幕 / 凭据 / 缓存）里，系统返回手势 / 返回键应先回到一级菜单，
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

    // 顶栏随内容滚动折叠；一级菜单与二级页共用一个顶栏，标题随页面切换按效果弹簧淡入淡出
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                title = {
                    AnimatedContent(
                        targetState = page,
                        transitionSpec = {
                            fadeIn(animationSpec = motion.defaultEffectsSpec()) togetherWith
                                fadeOut(animationSpec = motion.defaultEffectsSpec())
                        },
                        label = "SettingsTopBarTitle",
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
        // 二级页切换：M3E 弹簧驱动的 shared axis X —— 位移走 spatial 弹簧、淡入淡出走 effects 弹簧。
        // 每个页面各自持有滚动状态（rememberScrollState 跟着 targetState 走），
        // 否则从长页面滚到一半切到短页面时会停在半空。
        AnimatedContent(
            targetState = page,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            transitionSpec = {
                val sign = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(animationSpec = motion.defaultSpatialSpec()) { it / 4 * sign } +
                    fadeIn(animationSpec = motion.defaultEffectsSpec()))
                    .togetherWith(
                        slideOutHorizontally(animationSpec = motion.defaultSpatialSpec()) { -it / 4 * sign } +
                            fadeOut(animationSpec = motion.defaultEffectsSpec()),
                    )
                    .using(SizeTransform(clip = false))
            },
            label = "SettingsPageTransition",
        ) { target ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .expressiveReadableWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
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
                            onAssNativeStyleChange = viewModel::setAssNativeStyleEnabled,
                            onTextSizeChange = viewModel::setSubtitleTextSizeSp,
                            onOutlineChange = viewModel::setSubtitleOutlineEnabled,
                            onCommitStyle = viewModel::persistSubtitleStyle,
                            onReset = viewModel::resetSubtitleStyle,
                        )

                        SettingsPage.DANMAKU -> DanmakuSettingsSection(
                            prefs = state.danmakuPrefs,
                            onToggle = viewModel::setDanmakuEnabled,
                            onAutoIdentifyModeChange = viewModel::setAutoIdentifyMode,
                            onSkipNonAnimeChange = viewModel::setSkipNonAnimeAutoIdentify,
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
                            notFoundCount = state.notFoundCount,
                            clearingNotFound = state.clearingNotFound,
                            onRefresh = viewModel::refreshCacheStats,
                            onClear = viewModel::askClearCache,
                            onResetNotFound = viewModel::clearNotFoundNegativeCache,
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
    }

    if (state.confirmClear) {
        AlertDialog(
            onDismissRequest = viewModel::dismissClear,
            title = { Text(stringResource(R.string.settings_credentials_clear_title)) },
            text = { Text(stringResource(R.string.settings_credentials_clear_message)) },
            confirmButton = {
                TextButton(
                    onClick = viewModel::clear,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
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
                TextButton(
                    onClick = viewModel::clearCache,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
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
                TextButton(
                    onClick = viewModel::clearThumbnailCache,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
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

// ── 一级：M3E 分组菜单列表 ────────────────────────────────────────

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
    val trailingArrow: @Composable () -> Unit = {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    ExpressiveGroupedSection(title = stringResource(R.string.settings_group_playback_appearance)) {
        ExpressiveGroupedItem(
            index = 0,
            count = 3,
            leadingIcon = Icons.Filled.Palette,
            leadingContainerColor = MaterialTheme.colorScheme.primaryContainer,
            leadingIconTint = MaterialTheme.colorScheme.onPrimaryContainer,
            headline = stringResource(R.string.settings_appearance_title),
            supporting = appearanceSummary(state.themePrefs),
            trailingContent = trailingArrow,
            onClick = onOpenAppearance,
        )
        ExpressiveGroupedItem(
            index = 1,
            count = 3,
            leadingIcon = Icons.Filled.Subtitles,
            leadingContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            leadingIconTint = MaterialTheme.colorScheme.onSecondaryContainer,
            headline = stringResource(R.string.subtitle_title),
            supporting = stringResource(
                R.string.settings_subtitle_default_language_summary,
                state.subtitlePrefs.defaultLanguage.displayName,
            ),
            trailingContent = trailingArrow,
            onClick = onOpenSubtitle,
        )
        ExpressiveGroupedItem(
            index = 2,
            count = 3,
            leadingIcon = Icons.AutoMirrored.Filled.Comment,
            leadingContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
            leadingIconTint = MaterialTheme.colorScheme.onTertiaryContainer,
            headline = stringResource(R.string.danmaku_title),
            supporting = if (state.danmakuPrefs.enabled) {
                stringResource(
                    R.string.settings_danmaku_summary_on,
                    state.danmakuPrefs.alphaPercent,
                )
            } else {
                stringResource(R.string.settings_danmaku_summary_off)
            },
            trailingContent = trailingArrow,
            onClick = onOpenDanmaku,
        )
    }

    ExpressiveGroupedSection(title = stringResource(R.string.settings_group_credentials_cache)) {
        ExpressiveGroupedItem(
            index = 0,
            count = 3,
            leadingIcon = Icons.Filled.Key,
            leadingContainerColor = if (state.configured) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.errorContainer
            },
            leadingIconTint = if (state.configured) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onErrorContainer
            },
            headline = stringResource(R.string.settings_credentials_title),
            supporting = if (state.configured) {
                stringResource(R.string.settings_credentials_configured)
            } else {
                stringResource(R.string.settings_credentials_not_configured)
            },
            trailingContent = trailingArrow,
            onClick = onOpenCredentials,
        )
        ExpressiveGroupedItem(
            index = 1,
            count = 3,
            leadingIcon = Icons.Filled.CloudDownload,
            leadingContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            leadingIconTint = MaterialTheme.colorScheme.onSecondaryContainer,
            headline = stringResource(R.string.settings_danmaku_cache_title),
            supporting = if (state.cacheStats.isEmpty) {
                stringResource(R.string.settings_cache_empty)
            } else {
                pluralStringResource(
                    R.plurals.settings_danmaku_cache_summary,
                    state.cacheStats.episodes,
                    state.cacheStats.episodes,
                    formatBytes(state.cacheStats.bytes),
                )
            },
            trailingContent = trailingArrow,
            onClick = onOpenCache,
        )
        ExpressiveGroupedItem(
            index = 2,
            count = 3,
            leadingIcon = Icons.Filled.Image,
            leadingContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            leadingIconTint = MaterialTheme.colorScheme.onSecondaryContainer,
            headline = stringResource(R.string.settings_thumbnail_cache_title),
            supporting = if (state.thumbnailStats.isEmpty) {
                stringResource(R.string.settings_cache_empty)
            } else {
                pluralStringResource(
                    R.plurals.settings_thumbnail_cache_summary,
                    state.thumbnailStats.entries,
                    state.thumbnailStats.entries,
                    formatBytes(state.thumbnailStats.bytes),
                )
            },
            trailingContent = trailingArrow,
            onClick = onOpenThumbnailCache,
        )
    }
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
    val motion = ExpressiveTheme.motion

    ExpressiveGroupedSection {
        ExpressiveGroupedCard(index = 0, count = 2) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_appearance_theme_mode_title),
                    style = ExpressiveTheme.typography.titleMediumEmphasized,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = themePrefs.mode == mode,
                            onClick = { onModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ThemeMode.entries.size,
                            ),
                        ) {
                            Text(
                                text = mode.displayName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                AnimatedContent(
                    targetState = themePrefs.mode,
                    transitionSpec = {
                        fadeIn(animationSpec = motion.fastEffectsSpec()) togetherWith
                            fadeOut(animationSpec = motion.fastEffectsSpec())
                    },
                    label = "ThemeModeDescription",
                ) { mode ->
                    Text(
                        text = when (mode) {
                            ThemeMode.FOLLOW_SYSTEM ->
                                stringResource(R.string.settings_appearance_mode_follow_system_desc)
                            ThemeMode.LIGHT ->
                                stringResource(R.string.settings_appearance_mode_light_desc)
                            ThemeMode.DARK ->
                                stringResource(R.string.settings_appearance_mode_dark_desc)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        ExpressiveGroupedCard(
            index = 1,
            count = 2,
            onClick = if (supportsDynamicColor) {
                { onDynamicColorChange(!themePrefs.dynamicColor) }
            } else {
                null
            },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_appearance_dynamic_color),
                        style = ExpressiveTheme.typography.titleMediumEmphasized,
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
                Spacer(modifier = Modifier.width(12.dp))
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
    onAssNativeStyleChange: (Boolean) -> Unit,
    onTextSizeChange: (Int) -> Unit,
    onOutlineChange: (Boolean) -> Unit,
    onCommitStyle: () -> Unit,
    onReset: () -> Unit,
) {
    ExpressiveGroupedSection {
        ExpressiveGroupedCard(index = 0, count = 2) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_subtitle_default_language_title),
                    style = ExpressiveTheme.typography.titleMediumEmphasized,
                )
                Text(
                    text = stringResource(R.string.settings_subtitle_default_language_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // 语言选项共 5 项，采用带选中色调底板的单选行，层级清晰
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SubtitleLanguage.entries.forEach { language ->
                        RadioOptionRow(
                            title = language.displayName,
                            subtitle = language.tag,
                            selected = subtitlePrefs.defaultLanguage == language,
                            onClick = { onDefaultLanguageChange(language) },
                        )
                    }
                }
            }
        }

        ExpressiveGroupedCard(index = 1, count = 2) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_subtitle_style_title),
                    style = ExpressiveTheme.typography.titleMediumEmphasized,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.subtitle_ass_native_label),
                            style = ExpressiveTheme.typography.bodyLargeEmphasized,
                        )
                        Text(
                            text = if (subtitlePrefs.assNativeStyleEnabled) {
                                stringResource(R.string.subtitle_ass_native_on)
                            } else {
                                stringResource(R.string.subtitle_ass_native_off)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = subtitlePrefs.assNativeStyleEnabled,
                        onCheckedChange = onAssNativeStyleChange,
                    )
                }

                ExpressiveLabeledSlider(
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
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.subtitle_outline_label),
                            style = ExpressiveTheme.typography.bodyLargeEmphasized,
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
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = subtitlePrefs.outlineEnabled,
                        onCheckedChange = {
                            onOutlineChange(it)
                            onCommitStyle()
                        },
                    )
                }

                FilledTonalButton(onClick = onReset) {
                    Text(stringResource(R.string.common_restore_defaults))
                }
            }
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
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = if (selected) {
                        ExpressiveTheme.typography.bodyLargeEmphasized
                    } else {
                        MaterialTheme.typography.bodyLarge
                    },
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

// ── 二级：弹幕（原播放页「弹幕设置」面板搬到这里）─────────────────

@Composable
private fun DanmakuSettingsSection(
    prefs: DanmakuPreferences,
    onToggle: (Boolean) -> Unit,
    onAutoIdentifyModeChange: (AutoIdentifyMode) -> Unit,
    onSkipNonAnimeChange: (Boolean) -> Unit,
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

    ExpressiveGroupedSection {
        ExpressiveGroupedCard(
            index = 0,
            count = 4,
            onClick = { onToggle(!prefs.enabled) },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_danmaku_enabled_label),
                        style = ExpressiveTheme.typography.titleMediumEmphasized,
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
                Spacer(modifier = Modifier.width(12.dp))
                Switch(checked = prefs.enabled, onCheckedChange = onToggle)
            }
        }

        // ── 识别与请求节流策略 ──────────────────────────────────────
        ExpressiveGroupedCard(index = 1, count = 4) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_danmaku_identify_section_title),
                    style = ExpressiveTheme.typography.titleMediumEmphasized,
                )

                Text(
                    text = stringResource(R.string.settings_danmaku_identify_mode_title),
                    style = ExpressiveTheme.typography.bodyMediumEmphasized,
                )
                val modes = listOf(
                    AutoIdentifyMode.ON_PLAY to stringResource(R.string.settings_danmaku_identify_mode_on_play),
                    AutoIdentifyMode.MANUAL_ONLY to stringResource(R.string.settings_danmaku_identify_mode_manual),
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                            selected = prefs.autoIdentifyMode == mode,
                            onClick = { onAutoIdentifyModeChange(mode) },
                        ) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Text(
                    text = when (prefs.autoIdentifyMode) {
                        AutoIdentifyMode.ON_PLAY ->
                            stringResource(R.string.settings_danmaku_identify_mode_desc_on_play)
                        AutoIdentifyMode.MANUAL_ONLY ->
                            stringResource(R.string.settings_danmaku_identify_mode_desc_manual)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_danmaku_skip_non_anime_title),
                            style = ExpressiveTheme.typography.bodyMediumEmphasized,
                        )
                        Text(
                            text = stringResource(R.string.settings_danmaku_skip_non_anime_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = prefs.skipNonAnimeAutoIdentify,
                        onCheckedChange = onSkipNonAnimeChange,
                    )
                }
            }
        }

        ExpressiveGroupedCard(index = 2, count = 4) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ExpressiveLabeledSlider(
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

                ExpressiveLabeledSlider(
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

                ExpressiveLabeledSlider(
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

                ExpressiveLabeledSlider(
                    label = stringResource(R.string.danmaku_scroll_seconds_label),
                    valueText = "%.1fs".format(prefs.scrollSeconds),
                    value = prefs.scrollSeconds,
                    range = DanmakuPreferenceCodec.MIN_SCROLL_SECONDS..
                        DanmakuPreferenceCodec.MAX_SCROLL_SECONDS,
                    onChange = onScrollSecondsChange,
                    onChangeFinished = onCommitStyle,
                )

                ExpressiveLabeledSlider(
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
            }
        }

        ExpressiveGroupedCard(index = 3, count = 4) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                    FilledTonalButton(onClick = onReset) {
                        Text(stringResource(R.string.common_restore_defaults))
                    }
                }
                Text(
                    text = stringResource(R.string.danmaku_block_rules_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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

    ExpressiveGroupedSection {
        ExpressiveGroupedCard(index = 0, count = 1) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                    FilledTonalButton(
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
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(stringResource(R.string.settings_credentials_clear))
                }
            }
        }
    }

    Text(
        text = stringResource(R.string.settings_credentials_privacy_desc),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

// ── 二级：缓存 ────────────────────────────────────────────────────

@Composable
private fun CacheSection(
    stats: DanmakuCacheStats,
    clearing: Boolean,
    notFoundCount: Int,
    clearingNotFound: Boolean,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
    onResetNotFound: () -> Unit,
) {
    CacheStatsCard(
        title = stringResource(R.string.settings_danmaku_cache_title),
        summary = if (stats.isEmpty) {
            stringResource(R.string.settings_danmaku_cache_empty_desc)
        } else {
            pluralStringResource(
                R.plurals.settings_danmaku_cache_summary,
                stats.episodes,
                stats.episodes,
                formatBytes(stats.bytes),
            )
        },
        description = stringResource(R.string.settings_danmaku_cache_desc),
        clearLabel = stringResource(R.string.settings_danmaku_cache_clear),
        canClear = !stats.isEmpty && !clearing,
        clearing = clearing,
        onClear = onClear,
        onRefresh = onRefresh,
    )

    ExpressiveGroupedSection {
        ExpressiveGroupedCard(index = 0, count = 1) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_not_found_cache_title),
                    style = ExpressiveTheme.typography.titleMediumEmphasized,
                )
                Text(
                    text = if (notFoundCount <= 0) {
                        stringResource(R.string.settings_not_found_cache_empty)
                    } else {
                        pluralStringResource(
                            R.plurals.settings_not_found_cache_summary,
                            notFoundCount,
                            notFoundCount,
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(R.string.settings_not_found_cache_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = onResetNotFound,
                    enabled = notFoundCount > 0 && !clearingNotFound,
                ) {
                    if (clearingNotFound) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.settings_not_found_cache_reset))
                    }
                }
            }
        }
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
    CacheStatsCard(
        title = stringResource(R.string.settings_thumbnail_cache_title),
        summary = if (stats.isEmpty) {
            stringResource(R.string.settings_thumbnail_cache_empty_desc)
        } else {
            pluralStringResource(
                R.plurals.settings_thumbnail_cache_detail,
                stats.entries,
                stats.entries,
                formatBytes(stats.bytes),
            )
        },
        description = stringResource(R.string.settings_thumbnail_cache_desc),
        clearLabel = stringResource(R.string.settings_thumbnail_cache_clear),
        canClear = !stats.isEmpty && !clearing,
        clearing = clearing,
        onClear = onClear,
        onRefresh = onRefresh,
    )
}

/**
 * 统一的缓存统计与清理卡片（弹幕缓存与缩略图缓存共用，消除重复排版）。
 *
 * 为什么要给用户这个入口：弹弹play 官方对调用频率敏感（文档 §10），
 * 所以缓存是「必须做」的；但既然是缓存，就也得让用户看得见、清得掉。
 */
@Composable
private fun CacheStatsCard(
    title: String,
    summary: String,
    description: String,
    clearLabel: String,
    canClear: Boolean,
    clearing: Boolean,
    onClear: () -> Unit,
    onRefresh: () -> Unit,
) {
    ExpressiveGroupedSection {
        ExpressiveGroupedCard(index = 0, count = 1) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = title,
                    style = ExpressiveTheme.typography.titleMediumEmphasized,
                )

                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyLarge,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalButton(
                        onClick = onClear,
                        enabled = canClear,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (clearing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(clearLabel)
                        }
                    }

                    OutlinedButton(
                        onClick = onRefresh,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.settings_cache_refresh_stats))
                    }
                }

                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
    val containerColor = if (configured) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (configured) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    Surface(
        shape = ExpressiveTheme.shapes.largeIncreased,
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = ExpressiveTheme.shapes.full,
                    color = contentColor.copy(alpha = 0.12f),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (configured) {
                                Icons.Filled.CheckCircle
                            } else {
                                Icons.Filled.ErrorOutline
                            },
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Text(
                    text = if (configured) {
                        stringResource(R.string.settings_credentials_status_configured)
                    } else {
                        stringResource(R.string.settings_credentials_status_not_configured)
                    },
                    style = ExpressiveTheme.typography.titleMediumEmphasized,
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
                    text = stringResource(R.string.settings_credentials_apply_entry_label),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    onClick = onApply,
                    colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
                ) {
                    Text(applyUrl)
                }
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
                style = ExpressiveTheme.typography.bodyMediumEmphasized,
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
                style = ExpressiveTheme.typography.bodyMediumEmphasized,
            )
        }
    }
}
