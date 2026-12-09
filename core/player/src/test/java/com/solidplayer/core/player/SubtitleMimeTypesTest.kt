package com.solidplayer.core.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleMimeTypesTest {

    @Test
    fun `常见字幕扩展名映射到正确的 Media3 MIME`() {
        assertEquals(MimeTypes.TEXT_SSA, SubtitleMimeTypes.fromExtension("ass"))
        assertEquals(MimeTypes.TEXT_SSA, SubtitleMimeTypes.fromExtension("ASS"))
        assertEquals(MimeTypes.TEXT_SSA, SubtitleMimeTypes.fromExtension("ssa"))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, SubtitleMimeTypes.fromExtension("srt"))
        assertEquals(MimeTypes.TEXT_VTT, SubtitleMimeTypes.fromExtension("vtt"))
        assertNull(SubtitleMimeTypes.fromExtension("idx"))
        assertNull(SubtitleMimeTypes.fromExtension("sub"))
        assertNull(SubtitleMimeTypes.fromExtension(""))
        assertNull(SubtitleMimeTypes.fromExtension(null))
    }

    @Test
    fun `识别 ASS 和 SSA 轨道格式`() {
        assertTrue(SubtitleMimeTypes.isAssFormat(MimeTypes.TEXT_SSA, null))
        assertTrue(SubtitleMimeTypes.isAssFormat(MimeTypes.APPLICATION_MEDIA3_CUES, MimeTypes.TEXT_SSA))
        assertFalse(SubtitleMimeTypes.isAssFormat(MimeTypes.APPLICATION_SUBRIP, null))
        assertFalse(SubtitleMimeTypes.isAssFormat(MimeTypes.TEXT_VTT, null))
        assertFalse(SubtitleMimeTypes.isAssFormat(null, null))
    }

    @Test
    fun `字幕轨道标签优先级为原名大于语言码大于兜底序号`() {
        assertEquals("简体中文 · 特效", SolidPlayer.subtitleTrackLabel("  简体中文 · 特效 ", "chi", 0))
        assertEquals("chi", SolidPlayer.subtitleTrackLabel("  ", "chi", 0))
        assertEquals("字幕 2", SolidPlayer.subtitleTrackLabel(null, "", 1))
    }

    @Test
    fun `isAssCapableContainerPath 仅对 MKV 和 WebM 系列容器返回 true`() {
        assertTrue(SubtitleMimeTypes.isAssCapableContainerPath("/movies/episode01.mkv"))
        assertTrue(SubtitleMimeTypes.isAssCapableContainerPath("episode01.MKV"))
        assertTrue(SubtitleMimeTypes.isAssCapableContainerPath("subtitles.mks"))
        assertTrue(SubtitleMimeTypes.isAssCapableContainerPath("clip.webm"))
        assertFalse(SubtitleMimeTypes.isAssCapableContainerPath("video.mp4"))
        assertFalse(SubtitleMimeTypes.isAssCapableContainerPath("video.mov"))
        assertFalse(SubtitleMimeTypes.isAssCapableContainerPath("stream.ts"))
        assertFalse(SubtitleMimeTypes.isAssCapableContainerPath(null))
    }
}
