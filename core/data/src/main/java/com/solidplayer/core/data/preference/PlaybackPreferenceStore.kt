package com.solidplayer.core.data.preference

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 播放省电偏好（全局，落 DataStore）。
 */
data class PlaybackPreferences(
    /**
     * 是否抑制 HDR 视频触发的屏幕峰值亮度增亮（Windows colorMode 默认 + Android 15 HDR headroom 限幅）。
     */
    val hdrBoostDisabled: Boolean = DEFAULT_HDR_BOOST_DISABLED,
) {
    companion object {
        const val DEFAULT_HDR_BOOST_DISABLED = false
    }
}

/**
 * 播放省电偏好存储（与凭据、字幕/弹幕偏好共用同一个 DataStore 文件，零 Migration）。
 */
@Singleton
class PlaybackPreferenceStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {

    val preferences: Flow<PlaybackPreferences> = dataStore.data
        .map { prefs ->
            PlaybackPreferences(
                hdrBoostDisabled = prefs[KEY_HDR_BOOST_DISABLED]
                    ?: PlaybackPreferences.DEFAULT_HDR_BOOST_DISABLED,
            )
        }
        .distinctUntilChanged()

    suspend fun setHdrBoostDisabled(disabled: Boolean) {
        dataStore.edit { prefs -> prefs[KEY_HDR_BOOST_DISABLED] = disabled }
    }

    suspend fun reset() {
        dataStore.edit { prefs ->
            prefs.remove(KEY_HDR_BOOST_DISABLED)
        }
    }

    private companion object {
        val KEY_HDR_BOOST_DISABLED = booleanPreferencesKey("playback_hdr_boost_disabled")
    }
}
