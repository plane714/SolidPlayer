package com.solidplayer.core.data.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SidecarSubtitleFinderTest {

    @Test
    fun `匹配同名与带语言后缀的 ASS 和 SRT 且 ASS 优先`() {
        val matched = SidecarSubtitleFinder.matchSubtitleFileNames(
            videoFileName = "[SubGroup] Anime - 01 [1080p].mkv",
            siblingFileNames = listOf(
                "[SubGroup] Anime - 01 [1080p].srt",
                "[SubGroup] Anime - 01 [1080p].chs.ass",
                "[SubGroup] Anime - 01 [1080p].ass",
                "[SubGroup] Anime - 01 [1080p].tc.ssa",
                "[SubGroup] Anime - 01 [1080p].idx", // 非直接可播文本字幕，应忽略
                "[SubGroup] Anime - 02 [1080p].ass", // 其他集数，不应匹配
                ".[SubGroup] Anime - 01 [1080p].ass", // 隐藏文件，应忽略
            ),
        )

        assertEquals(4, matched.size)
        // ASS/SSA 排前面，其中精确同名最先
        assertEquals("[SubGroup] Anime - 01 [1080p].ass", matched[0].fileName)
        assertNull(matched[0].languageHint)
        assertEquals("外挂 ASS", matched[0].label)

        assertEquals("[SubGroup] Anime - 01 [1080p].chs.ass", matched[1].fileName)
        assertEquals("chs", matched[1].languageHint)
        assertEquals("chs · 外挂 ASS", matched[1].label)

        assertEquals("[SubGroup] Anime - 01 [1080p].tc.ssa", matched[2].fileName)
        assertEquals("tc", matched[2].languageHint)

        assertEquals("[SubGroup] Anime - 01 [1080p].srt", matched[3].fileName)
        assertNull(matched[3].languageHint)
    }

    @Test
    fun `匹配不区分大小写且屏蔽其他前缀相似文件`() {
        val matched = SidecarSubtitleFinder.matchSubtitleFileNames(
            videoFileName = "Episode01.MP4",
            siblingFileNames = listOf(
                "episode01.SC.ASS",
                "Episode01_extra.ass",
                "Episode010.ass",
            ),
        )

        assertEquals(1, matched.size)
        assertEquals("episode01.SC.ASS", matched[0].fileName)
        assertEquals("ass", matched[0].extension)
        assertEquals("SC", matched[0].languageHint)
    }

    @Test
    fun `真实目录同时发现旁挂字幕与 Fonts 目录字体`() {
        val dir = File(
            System.getProperty("java.io.tmpdir") ?: ".",
            "sidecar-test-${System.nanoTime()}",
        )
        try {
            dir.mkdirs()
            val video = File(dir, "ep01.mkv").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            File(dir, "ep01.sc.ass").apply { writeText("[Script Info]") }
            File(dir, "ep01.empty.ass").apply { writeBytes(ByteArray(0)) } // 0 字节忽略
            val fontsDir = File(dir, "Fonts").apply { mkdirs() }
            File(fontsDir, "SourceHanSans.otf").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
            File(dir, "Extra.ttf").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }
            File(fontsDir, "readme.txt").apply { writeText("not a font") }

            val subs = SidecarSubtitleFinder.findSubtitles(video.absolutePath)
            assertEquals(1, subs.size)
            assertEquals("ep01.sc.ass", subs[0].fileName)
            assertEquals("sc", subs[0].languageHint)

            val fonts = SidecarSubtitleFinder.findFonts(video.absolutePath)
            assertEquals(2, fonts.size)
            assertEquals("SourceHanSans.otf", fonts[0].fileName)
            assertEquals("Extra.ttf", fonts[1].fileName)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `路径为空或不存在时安全返回空列表`() {
        assertTrue(SidecarSubtitleFinder.findSubtitles(null).isEmpty())
        assertTrue(SidecarSubtitleFinder.findSubtitles("").isEmpty())
        assertTrue(SidecarSubtitleFinder.findFonts("/non/existent/video.mkv").isEmpty())
    }
}
