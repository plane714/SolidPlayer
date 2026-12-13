package com.solidplayer.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class PlayerScreenshotTest {

    @Test
    fun `shouldShowScreenshotControl 仅在横屏且控制栏未被遮挡时显示`() {
        assertTrue(
            shouldShowScreenshotControl(
                isLandscape = true,
                controlsVisible = true,
                showSettings = false,
                previewOpen = false,
            ),
        )
        assertFalse(
            shouldShowScreenshotControl(
                isLandscape = false,
                controlsVisible = true,
                showSettings = false,
                previewOpen = false,
            ),
        )
        assertFalse(
            shouldShowScreenshotControl(
                isLandscape = true,
                controlsVisible = false,
                showSettings = false,
                previewOpen = false,
            ),
        )
        assertFalse(
            shouldShowScreenshotControl(
                isLandscape = true,
                controlsVisible = true,
                showSettings = true,
                previewOpen = false,
            ),
        )
        assertFalse(
            shouldShowScreenshotControl(
                isLandscape = true,
                controlsVisible = true,
                showSettings = false,
                previewOpen = true,
            ),
        )
    }

    @Test
    fun `shouldAutoHideScreenshotThumbnail 仅在存在缩略图且未打开大图预览时开启 3 秒自动隐藏`() {
        assertEquals(3_000L, SCREENSHOT_THUMBNAIL_AUTO_HIDE_MS)
        assertTrue(
            shouldAutoHideScreenshotThumbnail(
                hasThumbnail = true,
                previewOpen = false,
            ),
        )
        assertFalse(
            shouldAutoHideScreenshotThumbnail(
                hasThumbnail = false,
                previewOpen = false,
            ),
        )
        assertFalse(
            shouldAutoHideScreenshotThumbnail(
                hasThumbnail = true,
                previewOpen = true,
            ),
        )
        assertFalse(
            shouldAutoHideScreenshotThumbnail(
                hasThumbnail = false,
                previewOpen = true,
            ),
        )
    }

    @Test
    fun `shouldClearScreenshotThumbnailOnPreviewDismiss 仅在返回对应截图预览时清除缩略图`() {
        assertTrue(
            shouldClearScreenshotThumbnailOnPreviewDismiss(
                latestKey = "content://media/external_primary/images/media/1",
                dismissedKey = "content://media/external_primary/images/media/1",
            ),
        )
        assertFalse(
            shouldClearScreenshotThumbnailOnPreviewDismiss(
                latestKey = "content://media/external_primary/images/media/2",
                dismissedKey = "content://media/external_primary/images/media/1",
            ),
        )
        assertFalse(
            shouldClearScreenshotThumbnailOnPreviewDismiss(
                latestKey = null,
                dismissedKey = "content://media/external_primary/images/media/1",
            ),
        )
        assertFalse(
            shouldClearScreenshotThumbnailOnPreviewDismiss(
                latestKey = "content://media/external_primary/images/media/1",
                dismissedKey = null,
            ),
        )
    }

    @Test
    fun `ScreenshotFileNaming 正确清理视频标题与非法文件名字符`() {
        assertEquals(
            "进击的巨人_07",
            ScreenshotFileNaming.sanitizeBaseName("进击的巨人 - 07.mkv".replace(" - ", "_")),
        )
        assertEquals(
            "Re.Zero_01",
            ScreenshotFileNaming.sanitizeBaseName("Re.Zero 01.mkv"),
        )
        assertEquals(
            "Dr._Stone",
            ScreenshotFileNaming.sanitizeBaseName("Dr. Stone"),
        )
        assertEquals(
            "a_b_c",
            ScreenshotFileNaming.sanitizeBaseName("a/b:c*?.mp4"),
        )
        assertEquals(
            "SolidPlayer",
            ScreenshotFileNaming.sanitizeBaseName("   ...///   "),
        )
        assertEquals(
            "SolidPlayer",
            ScreenshotFileNaming.sanitizeBaseName(null),
        )
    }

    @Test
    fun `ScreenshotFileNaming 超长标题截断不拆裂代理对`() {
        val prefix = "a".repeat(39)
        val emoji = "\uD83D\uDE00"
        val result = ScreenshotFileNaming.sanitizeBaseName("$prefix$emoji")
        assertEquals(prefix, result)
        assertFalse(Character.isHighSurrogate(result.last()))
    }

    @Test
    fun `ScreenshotFileNaming 生成带时间戳的 PNG 文件名`() {
        val name = ScreenshotFileNaming.buildFileName(
            videoTitle = "Frieren_01.mkv",
            timestampMs = 0L,
            timeZone = TimeZone.getTimeZone("UTC"),
        )
        assertEquals("Frieren_01_19700101_000000_000.png", name)
        assertEquals("Pictures/SolidPlayer", ScreenshotFileNaming.RELATIVE_PICTURES_PATH)
    }

    @Test
    fun `ScreenshotImageMath 正确计算缩略图等比尺寸与采样率`() {
        assertEquals(256 to 144, ScreenshotImageMath.computeThumbnailSize(1920, 1080, 256))
        assertEquals(144 to 256, ScreenshotImageMath.computeThumbnailSize(1080, 1920, 256))
        assertEquals(120 to 80, ScreenshotImageMath.computeThumbnailSize(120, 80, 256))
        assertEquals(1 to 1, ScreenshotImageMath.computeThumbnailSize(0, -10, 256))

        assertEquals(1, ScreenshotImageMath.computeInSampleSize(1920, 1080, 2560))
        assertEquals(2, ScreenshotImageMath.computeInSampleSize(5120, 2880, 2560))
        assertEquals(4, ScreenshotImageMath.computeInSampleSize(10240, 5760, 2560))
    }

    @Test
    fun `computeDanmakuCaptureOffset 将容器坐标系弹幕对齐到视频画框`() {
        assertEquals(-240f to 0f, ScreenshotImageMath.computeDanmakuCaptureOffset(240, 0))
        assertEquals(0f to -60f, ScreenshotImageMath.computeDanmakuCaptureOffset(0, 60))
    }
}
