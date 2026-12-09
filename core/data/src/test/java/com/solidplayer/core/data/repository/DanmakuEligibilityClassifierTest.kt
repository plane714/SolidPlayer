package com.solidplayer.core.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class DanmakuEligibilityClassifierTest {

    @Test
    fun `标准番剧文件放行自动识别`() {
        val result = DanmakuEligibilityClassifier.classify(
            displayName = "[Sakura][BDRip][1080p] 进击的巨人 - 07 [GB].mkv",
            folderPath = "/storage/emulated/0/Download/Anime",
            durationMs = 24 * 60 * 1000L,
        )
        assertEquals(DanmakuEligibilityClassifier.Result.Eligible, result)
    }

    @Test
    fun `Download 和 Movies 根目录不误杀`() {
        val download = DanmakuEligibilityClassifier.classify(
            displayName = "Frieren_01.mp4",
            folderPath = "/storage/emulated/0/Download",
            durationMs = 23 * 60 * 1000L,
        )
        val movies = DanmakuEligibilityClassifier.classify(
            displayName = "你的名字.mkv",
            folderPath = "/storage/emulated/0/Movies",
            durationMs = 106 * 60 * 1000L,
        )
        assertEquals(DanmakuEligibilityClassifier.Result.Eligible, download)
        assertEquals(DanmakuEligibilityClassifier.Result.Eligible, movies)
    }

    @Test
    fun `未知时长 0ms 不按短视频误杀`() {
        val result = DanmakuEligibilityClassifier.classify(
            displayName = "葬送的芙莉莲 第01话.mkv",
            folderPath = "/storage/emulated/0/Anime",
            durationMs = 0L,
        )
        assertEquals(DanmakuEligibilityClassifier.Result.Eligible, result)
    }

    @Test
    fun `不足 60 秒的短视频跳过自动识别`() {
        val result = DanmakuEligibilityClassifier.classify(
            displayName = "clip.mp4",
            folderPath = "/storage/emulated/0/Download",
            durationMs = 45_000L,
        )
        assertEquals(
            DanmakuEligibilityClassifier.Result.Skip(DanmakuEligibilityClassifier.SkipReason.TOO_SHORT),
            result,
        )
    }

    @Test
    fun `正好 60 秒不跳过`() {
        val result = DanmakuEligibilityClassifier.classify(
            displayName = "泡面番 第01话.mp4",
            folderPath = "/storage/emulated/0/Anime",
            durationMs = 60_000L,
        )
        assertEquals(DanmakuEligibilityClassifier.Result.Eligible, result)
    }

    @Test
    fun `相机录屏与社交目录跳过自动识别`() {
        val folders = listOf(
            "/storage/emulated/0/DCIM/Camera",
            "/storage/emulated/0/Pictures/Screenshots",
            "/storage/emulated/0/Movies/ScreenRecorder",
            "/storage/emulated/0/Pictures/WeiXin",
            "/storage/emulated/0/Android/data/com.tencent.mobileqq/Tencent/QQfile_recv",
        )
        for (folder in folders) {
            val result = DanmakuEligibilityClassifier.classify(
                displayName = "movie.mp4",
                folderPath = folder,
                durationMs = 5 * 60 * 1000L,
            )
            assertEquals(
                "folder=$folder",
                DanmakuEligibilityClassifier.Result.Skip(DanmakuEligibilityClassifier.SkipReason.PERSONAL_FOLDER),
                result,
            )
        }
    }

    @Test
    fun `相机拍摄与录屏文件名跳过自动识别`() {
        val names = listOf(
            "VID_20261208_183000.mp4",
            "PXL_20261208_100000123.mp4",
            "Screen_Recording_20261208.mp4",
            "wx_camera_1701234567890.mp4",
            "mmexport1701234567890.mp4",
            "1701234567890.mp4",
            "d41d8cd98f00b204e9800998ecf8427e.mp4",
        )
        for (name in names) {
            val result = DanmakuEligibilityClassifier.classify(
                displayName = name,
                folderPath = "/storage/emulated/0/Download",
                durationMs = 5 * 60 * 1000L,
            )
            assertEquals(
                "name=$name",
                DanmakuEligibilityClassifier.Result.Skip(DanmakuEligibilityClassifier.SkipReason.PERSONAL_FILENAME),
                result,
            )
        }
    }

    @Test
    fun `带明确季集标记的文件名不被拍摄前缀误杀`() {
        val result = DanmakuEligibilityClassifier.classify(
            displayName = "VID_20261208 S01E05.mkv",
            folderPath = "/storage/emulated/0/Download",
            durationMs = 24 * 60 * 1000L,
        )
        assertEquals(DanmakuEligibilityClassifier.Result.Eligible, result)
    }
}
