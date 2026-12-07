package com.solidplayer.core.data.preference

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.solidplayer.core.data.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 外观模式。
 *
 * [tag] 是落库用的稳定标识，[displayName] 是设置页上给用户看的字。
 */
enum class ThemeMode(val tag: String, val displayName: String) {
    /** 默认：跟随系统深浅色 */
    FOLLOW_SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色"),
    ;

    companion object {
        val DEFAULT: ThemeMode = FOLLOW_SYSTEM

        /** 按落库的 tag 还原；未知 tag 回落到默认值（老数据 / 脏数据都安全）。 */
        fun fromTag(tag: String?): ThemeMode =
            entries.firstOrNull { it.tag.equals(tag?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/**
 * 外观偏好（全局，落 DataStore）。
 *
 * 两项互相独立：模式管「亮还是暗」，动态取色管「色板从哪来」。
 */
data class ThemePreferences(
    val mode: ThemeMode = ThemeMode.DEFAULT,
    /**
     * 是否用系统壁纸色板（Material You，仅 Android 12+ 有效）。
     *
     * 默认开：动态取色是 Material 3 在 Android 12+ 的标准行为，
     * 关掉它就退回 [com.solidplayer.ui.theme.LightColors] / `DarkColors` 那套静态色板。
     */
    val dynamicColor: Boolean = DEFAULT_DYNAMIC_COLOR,
) {
    companion object {
        const val DEFAULT_DYNAMIC_COLOR = true
    }
}

/**
 * 外观偏好存储。
 *
 * 与凭据、弹幕/字幕样式**共用同一个 DataStore 文件**，只是 key 不同。
 *
 * ### 为什么多一份 `@Volatile` 内存缓存
 * 主题要在 `setContent` 的**第一帧**就生效，而 DataStore 是挂起 API：
 * 用「后台收集 Flow → 写 volatile 字段」的模式（同 [com.solidplayer.core.data.credential.DandanplayCredentialStore]），
 * Activity 重建（旋转、切深浅色）时能同步拿到上一次的值，不会先按默认配色画一帧再跳。
 *
 * 冷启动那一帧仍然可能早于首次读盘 —— 那时用的是默认值（跟随系统 + 动态取色）。
 * 读盘只需几毫秒到几十毫秒，且系统给的预览窗口本来也只认 XML 主题，所以不再为它引入同步存储。
 */
@Singleton
class ThemePreferenceStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    @ApplicationScope private val appScope: CoroutineScope,
) {

    @Volatile
    private var cached: ThemePreferences = ThemePreferences()

    /** 同步快照：给「第一帧就要用对配色」的地方（MainActivity）。 */
    fun current(): ThemePreferences = cached

    /** 供 UI 观察；冷流，每次订阅都从存储读真值。 */
    val preferences: Flow<ThemePreferences> = dataStore.data
        .map { it.toThemePreferences() }
        .distinctUntilChanged()

    init {
        appScope.launch {
            preferences.collect { cached = it }
        }
    }

    suspend fun setMode(mode: ThemeMode) {
        dataStore.edit { prefs -> prefs[KEY_MODE] = mode.tag }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_DYNAMIC_COLOR] = enabled }
    }

    private fun Preferences.toThemePreferences() = ThemePreferences(
        mode = ThemeMode.fromTag(this[KEY_MODE]),
        dynamicColor = this[KEY_DYNAMIC_COLOR] ?: ThemePreferences.DEFAULT_DYNAMIC_COLOR,
    )

    private companion object {
        /** 老版本没有这两个 key → 读出来就是默认值，无需 Migration。 */
        val KEY_MODE = stringPreferencesKey("theme_mode")
        val KEY_DYNAMIC_COLOR = booleanPreferencesKey("theme_dynamic_color")
    }
}
