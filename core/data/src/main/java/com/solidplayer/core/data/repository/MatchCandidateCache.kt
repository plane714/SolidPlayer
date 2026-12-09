package com.solidplayer.core.data.repository

import com.solidplayer.core.data.network.dto.MatchResultV2
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 多候选识别结果的进程内 LRU 缓存。
 *
 * 播放页或单文件识别拿到多条候选时暂存于此；用户回到文件夹详情页或打开播放页侧边面板
 * 选择候选时直接消费，**无需再发一次完全相同的 `/api/v2/match` 请求**。
 * 绑定成功或文件被移除后清理对应缓存项。
 */
@Singleton
class MatchCandidateCache @Inject constructor() {

    private val byFileId = object : LinkedHashMap<Long, List<MatchResultV2>>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<MatchResultV2>>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun put(mediaFileId: Long, candidates: List<MatchResultV2>) {
        if (mediaFileId <= 0L) return
        if (candidates.isEmpty()) {
            byFileId.remove(mediaFileId)
        } else {
            byFileId[mediaFileId] = candidates.toList()
        }
    }

    @Synchronized
    fun get(mediaFileId: Long): List<MatchResultV2>? = byFileId[mediaFileId]

    @Synchronized
    fun remove(mediaFileId: Long) {
        byFileId.remove(mediaFileId)
    }

    @Synchronized
    fun clear() {
        byFileId.clear()
    }

    private companion object {
        const val MAX_ENTRIES = 64
    }
}
