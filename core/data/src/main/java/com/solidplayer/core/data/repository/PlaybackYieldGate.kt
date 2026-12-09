package com.solidplayer.core.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 播放与后台批量识别的轻量避让闸门。
 *
 * 前台播放视频期间，暂停后台批量识别的 16MB MD5 计算与批量网络请求，
 * 让 CPU/I/O 集中服务视频解码与硬解稳态；暂停或退出播放页后立即恢复，不丢进度。
 */
@Singleton
class PlaybackYieldGate @Inject constructor() {

    private val lock = Any()
    private val activeTokens = HashSet<Any>()
    private val _isYielding = MutableStateFlow(false)

    val isYielding: StateFlow<Boolean> = _isYielding.asStateFlow()

    fun setPlaybackActive(token: Any, active: Boolean) {
        synchronized(lock) {
            if (active) activeTokens.add(token) else activeTokens.remove(token)
            _isYielding.value = activeTokens.isNotEmpty()
        }
    }

    suspend fun awaitIfYielding() {
        if (!_isYielding.value) return
        _isYielding.first { !it }
    }
}
