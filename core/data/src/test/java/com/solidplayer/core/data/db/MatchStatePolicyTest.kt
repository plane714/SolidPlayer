package com.solidplayer.core.data.db

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchStatePolicyTest {

    private val day = 24L * 60L * 60L * 1000L

    private fun file(
        episodeId: Long? = null,
        matchType: String = MatchType.NONE,
        matchState: String = MatchState.PENDING,
        matchCheckedAt: Long = 0L,
    ) = MediaFileEntity(
        id = 1L,
        uri = "file:///tmp/video.mp4",
        displayName = "video.mp4",
        episodeId = episodeId,
        matchType = matchType,
        matchState = matchState,
        matchCheckedAt = matchCheckedAt,
    )

    @Test
    fun `pending 需要自动识别，matched 与 manual 不需要`() {
        val now = 100 * day
        assertTrue(file(matchState = MatchState.PENDING).needsAutoIdentify(now))
        assertFalse(file(episodeId = 123L, matchState = MatchState.MATCHED).needsAutoIdentify(now))
        assertFalse(file(matchType = MatchType.MANUAL, matchState = MatchState.PENDING).needsAutoIdentify(now))
    }

    @Test
    fun `ambiguous skipped_auto ignored 均不再自动识别`() {
        val now = 100 * day
        assertFalse(file(matchState = MatchState.AMBIGUOUS, matchCheckedAt = now - 10 * day).needsAutoIdentify(now))
        assertFalse(file(matchState = MatchState.SKIPPED_AUTO, matchCheckedAt = now - 10 * day).needsAutoIdentify(now))
        assertFalse(file(matchState = MatchState.IGNORED, matchCheckedAt = 0L).needsAutoIdentify(now))
    }

    @Test
    fun `not_found 在 7 天冷却期内跳过，超期后恢复待识别`() {
        val checkedAt = 50 * day
        val cooling = file(matchState = MatchState.NOT_FOUND, matchCheckedAt = checkedAt)

        // 3 天后：仍在冷却期
        val after3d = checkedAt + 3 * day
        assertTrue(cooling.isNotFoundCoolingDown(after3d))
        assertFalse(cooling.needsAutoIdentify(after3d))

        // 7 天后：冷却结束，重新允许自动尝试
        val after7d = checkedAt + 7 * day
        assertFalse(cooling.isNotFoundCoolingDown(after7d))
        assertTrue(cooling.needsAutoIdentify(after7d))
    }
}
