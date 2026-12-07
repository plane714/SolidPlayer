package com.solidplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.solidplayer.core.data.preference.ThemePreferenceStore
import com.solidplayer.ui.navigation.SolidPlayerNavHost
import com.solidplayer.ui.theme.SolidPlayerTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var themePreferenceStore: ThemePreferenceStore

    override fun onCreate(savedInstanceState: Bundle?) {
        // 全 App 统一 edge-to-edge。
        //
        // Android 15+（targetSdk ≥ 35）本来就会强制，这行主要是让旧版本表现一致：
        // 它负责状态栏/导航栏透明化、按当次配置给图标一个正确的初始明暗，
        // 并在 API 21~27 的导航栏上补一层系统标准的半透明 scrim。
        //
        // 必须在 setContent 之前调用；此后 MainActivity 不再干预 decorFitsSystemWindows
        // （播放页只在进出沉浸式时临时改它，且退出时不再还原，见 PlayerScreen）。
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            // 初始值取内存快照（进程里已读过就是真值），之后的改动由 Flow 推过来。
            // 这样旋转 / 切系统深浅色导致 Activity 重建时，第一帧就是对的配色。
            val theme by themePreferenceStore.preferences
                .collectAsStateWithLifecycle(initialValue = themePreferenceStore.current())
            SolidPlayerTheme(
                themeMode = theme.mode,
                dynamicColor = theme.dynamicColor,
            ) {
                SolidPlayerNavHost()
            }
        }
    }
}
