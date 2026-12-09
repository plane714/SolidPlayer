package com.solidplayer.ui.library

import com.solidplayer.core.data.db.FolderVideoItem
import com.solidplayer.core.data.db.MatchState
import com.solidplayer.core.data.db.MatchType
import com.solidplayer.core.data.db.MediaFileEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 校验文件夹详情页状态统计：已匹配、负缓存冷却、多候选、自动跳过与手动忽略
 * 均不得再被算进「待识别」数量，避免诱导用户重复触发 API 调用。
 */
class FolderDetailUiStateTest {

    private val now = System.currentTimeMillis()
    private val day = 24L * 60L * 60L * 1000L

    private fun item(
        id: Long,
        episodeId: Long? = null,
        matchType: String = MatchType.NONE,
        matchState: String = MatchState.PENDING,
        matchCheckedAt: Long = 0L,
    ) = FolderVideoItem(
        file = MediaFileEntity(
            id = id,
            uri = "file:///videos/$id.mp4",
            displayName = "video_$id.mp4",
            episodeId = episodeId,
            matchType = matchType,
            matchState = matchState,
            matchCheckedAt = matchCheckedAt,
        ),
    )

    @Test
    fun `matchedCount 与 pendingCount 严格区分待识别与已记忆状态`() {
        val state = FolderDetailUiState(
            videos = listOf(
                // 1. 已匹配（算 matched，不算 pending）
                item(1, episodeId = 1001L, matchType = MatchType.HASH, matchState = MatchState.MATCHED),
                // 2. 全新待识别（算 pending）
                item(2, matchState = MatchState.PENDING),
                // 3. 2 天前查过无匹配，仍在 7 天冷却内（不算 pending）
                item(3, matchState = MatchState.NOT_FOUND, matchCheckedAt = now - 2 * day),
                // 4. 10 天前查过无匹配，已过冷却期（算 pending）
                item(4, matchState = MatchState.NOT_FOUND, matchCheckedAt = now - 10 * day),
                // 5. 多候选待确认（不算 pending）
                item(5, matchState = MatchState.AMBIGUOUS, matchCheckedAt = now - 10 * day),
                // 6. 本地规则自动跳过（不算 pending）
                item(6, matchState = MatchState.SKIPPED_AUTO, matchCheckedAt = now - 10 * day),
                // 7. 用户手动忽略（不算 pending）
                item(7, matchState = MatchState.IGNORED),
                // 8. 手动绑定（算 matched，不算 pending）
                item(8, episodeId = 1008L, matchType = MatchType.MANUAL, matchState = MatchState.MATCHED),
            ),
        )

        assertEquals(2, state.matchedCount)
        assertEquals(2, state.pendingCount)
    }
}
