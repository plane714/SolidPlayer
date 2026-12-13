package com.solidplayer.ui.library

import com.solidplayer.core.data.db.LastPlayedVideo
import com.solidplayer.core.data.db.MediaFileEntity
import com.solidplayer.core.data.db.VideoFolderSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 校验媒体库首页右下角「继续播放」FAB 的显示条件与目标派生规则。
 */
class FolderListUiStateTest {

    private fun folder(path: String = "/storage/Anime") = FolderEntry(
        folder = VideoFolderSummary(
            folderPath = path,
            folderName = "Anime",
            videoCount = 8,
            newCount = 1,
        ),
        pinned = false,
    )

    private fun lastPlayed(id: Long = 42L) = LastPlayedVideo(
        file = MediaFileEntity(
            id = id,
            uri = "file:///storage/Anime/ep03.mkv",
            displayName = "ep03.mkv",
            folderPath = "/storage/Anime",
            folderName = "Anime",
            lastViewedAt = 1_700_000_000_000L,
        ),
    )

    @Test
    fun `存在最近播放记录且处于正常列表态时返回目标`() {
        val target = lastPlayed(id = 99L)
        val state = FolderListUiState(
            folders = listOf(folder()),
            lastPlayed = target,
            searchActive = false,
        )

        assertEquals(target, state.resumeTarget)
    }

    @Test
    fun `无最近播放记录时不显示继续播放目标`() {
        val state = FolderListUiState(
            folders = listOf(folder()),
            lastPlayed = null,
            searchActive = false,
        )

        assertNull(state.resumeTarget)
    }

    @Test
    fun `进入搜索模式时隐藏继续播放目标`() {
        val state = FolderListUiState(
            folders = listOf(folder()),
            lastPlayed = lastPlayed(),
            searchActive = true,
        )

        assertNull(state.resumeTarget)
    }

    @Test
    fun `目录列表为空时不显示继续播放目标`() {
        val state = FolderListUiState(
            folders = emptyList(),
            lastPlayed = lastPlayed(),
            searchActive = false,
        )

        assertNull(state.resumeTarget)
    }
}
