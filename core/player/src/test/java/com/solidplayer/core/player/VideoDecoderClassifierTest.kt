package com.solidplayer.core.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoDecoderClassifierTest {

    @Test
    fun `isLikelySoftwareDecoder 准确区分硬件解码器与软件解码器`() {
        assertFalse(VideoDecoderClassifier.isLikelySoftwareDecoder("c2.qti.hevc.decoder"))
        assertFalse(VideoDecoderClassifier.isLikelySoftwareDecoder("c2.mtk.hevc.decoder"))
        assertFalse(VideoDecoderClassifier.isLikelySoftwareDecoder("OMX.Exynos.hevc.dec"))
        assertFalse(VideoDecoderClassifier.isLikelySoftwareDecoder(null))
        assertFalse(VideoDecoderClassifier.isLikelySoftwareDecoder("   "))

        assertTrue(VideoDecoderClassifier.isLikelySoftwareDecoder("c2.android.hevc.decoder"))
        assertTrue(VideoDecoderClassifier.isLikelySoftwareDecoder("OMX.google.h264.decoder"))
        assertTrue(VideoDecoderClassifier.isLikelySoftwareDecoder("c2.google.av1.decoder"))
        assertTrue(VideoDecoderClassifier.isLikelySoftwareDecoder("ffmpeg.hevc.decoder"))
        assertTrue(VideoDecoderClassifier.isLikelySoftwareDecoder("c2.vendor.sw.decoder"))
    }

    @Test
    fun `shortCodecLabel 与 hdrFormatLabel 正确映射常见编码与 HDR 格式`() {
        assertEquals("HEVC", VideoDecoderClassifier.shortCodecLabel(MimeTypes.VIDEO_H265))
        assertEquals("H.264", VideoDecoderClassifier.shortCodecLabel(MimeTypes.VIDEO_H264))
        assertEquals("AV1", VideoDecoderClassifier.shortCodecLabel(MimeTypes.VIDEO_AV1))
        assertEquals("VP9", VideoDecoderClassifier.shortCodecLabel(MimeTypes.VIDEO_VP9))
        assertEquals("Dolby Vision", VideoDecoderClassifier.shortCodecLabel(MimeTypes.VIDEO_DOLBY_VISION))
        assertNull(VideoDecoderClassifier.shortCodecLabel(null))

        assertEquals(
            "HDR10",
            VideoDecoderClassifier.hdrFormatLabel(MimeTypes.VIDEO_H265, C.COLOR_TRANSFER_ST2084),
        )
        assertEquals(
            "HLG",
            VideoDecoderClassifier.hdrFormatLabel(MimeTypes.VIDEO_H265, C.COLOR_TRANSFER_HLG),
        )
        assertEquals(
            "Dolby Vision",
            VideoDecoderClassifier.hdrFormatLabel(
                MimeTypes.VIDEO_DOLBY_VISION,
                C.COLOR_TRANSFER_SDR,
            ),
        )
        assertNull(VideoDecoderClassifier.hdrFormatLabel(MimeTypes.VIDEO_H265, C.COLOR_TRANSFER_SDR))
        assertNull(VideoDecoderClassifier.hdrFormatLabel(MimeTypes.VIDEO_H264, Format.NO_VALUE))
    }

    @Test
    fun `本地缓冲迟滞阈值保持 min 小于 max`() {
        assertTrue(SolidPlayer.LOCAL_MIN_BUFFER_MS > 0)
        assertTrue(SolidPlayer.LOCAL_MIN_BUFFER_MS < SolidPlayer.LOCAL_MAX_BUFFER_MS)
        assertTrue(SolidPlayer.LOCAL_BUFFER_FOR_PLAYBACK_MS <= SolidPlayer.LOCAL_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
    }
}
