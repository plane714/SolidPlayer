package com.solidplayer.core.data.db

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 校验首页「继续播放」FAB 所需的最近播放视频标题回退逻辑。
 */
class LastPlayedVideoTest {

    private fun sample(
        displayName: String = "video_01.mkv",
        animeTitle: String? = null,
        episodeTitle: String? = null,
    ) = LastPlayedVideo(
        file = MediaFileEntity(
            id = 1L,
            uri = "file:///storage/Anime/$displayName",
            displayName = displayName,
            folderPath = "/storage/Anime",
            folderName = "Anime",
        ),
        animeTitle = animeTitle,
        episodeTitle = episodeTitle,
    )

    @Test
    fun `同时存在作品名与剧集名时拼接为中点分隔标题`() {
        val video = sample(
            displayName = "[Sub] Frieren - 01.mkv",
            animeTitle = "葬送的芙莉莲",
            episodeTitle = "第 1 话 冒险的终点",
        )

        assertEquals("葬送的芙莉莲 · 第 1 话 冒险的终点", video.resumeDisplayTitle())
    }

    @Test
    fun `仅有作品名时直接返回作品名`() {
        val video = sample(
            displayName = "[Sub] Movie.mkv",
            animeTitle = "铃芽之旅",
            episodeTitle = "  ",
        )

        assertEquals("铃芽之旅", video.resumeDisplayTitle())
    }

    @Test
    fun `未匹配弹幕库时退回原始文件名`() {
        val video = sample(
            displayName = "JoJo_03.mkv",
            animeTitle = null,
            episodeTitle = "第 3 话",
        )

        assertEquals("JoJo_03.mkv", video.resumeDisplayTitle())
    }
}
