package com.solidplayer.ui.library

import com.solidplayer.core.data.db.FolderVideoItem
import com.solidplayer.core.data.db.MediaFileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 校验首页本地文件搜索过滤与排序规则：
 * 1. 空白查询返回空列表；
 * 2. 支持忽略大小写与空格分隔的多关键词 AND 匹配；
 * 3. 文件名前缀命中 > 文件名全词命中 > 目录/作品/剧集名联合命中。
 */
class FolderSearchFilterTest {

    private fun video(
        id: Long,
        displayName: String,
        folderName: String = "Videos",
        animeTitle: String? = null,
        episodeTitle: String? = null,
    ) = FolderVideoItem(
        file = MediaFileEntity(
            id = id,
            uri = "file:///storage/$folderName/$displayName",
            displayName = displayName,
            folderPath = "/storage/$folderName",
            folderName = folderName,
        ),
        animeTitle = animeTitle,
        episodeTitle = episodeTitle,
    )

    @Test
    fun `空白查询返回空列表`() {
        val all = listOf(video(1, "Frieren - 01.mkv"))
        assertTrue(filterSearchVideos(all, "").isEmpty())
        assertTrue(filterSearchVideos(all, "   \t  ").isEmpty())
    }

    @Test
    fun `按相关度排序：文件名前缀优于包含，包含优于目录或作品名命中`() {
        val all = listOf(
            video(1, "ep01.mkv", folderName = "Frieren", animeTitle = "葬送的芙莉莲"),
            video(2, "[Sakurato] Frieren - 01.mkv", folderName = "Anime"),
            video(3, "frieren_02.mkv", folderName = "Anime"),
            video(4, "other.mp4", folderName = "Camera"),
        )

        val results = filterSearchVideos(all, "Frieren")
        assertEquals(listOf(3L, 2L, 1L), results.map { it.file.id })
    }

    @Test
    fun `支持空格分隔的多关键词跨字段联合匹配`() {
        val all = listOf(
            video(1, "[Sub] 07.mkv", folderName = "进击的巨人", animeTitle = "进击的巨人 最终季"),
            video(2, "[Sub] 08.mkv", folderName = "进击的巨人", animeTitle = "进击的巨人 最终季"),
            video(3, "旅行记录 07.mp4", folderName = "Camera"),
        )

        val results = filterSearchVideos(all, "进击 07")
        assertEquals(listOf(1L), results.map { it.file.id })
    }
}
