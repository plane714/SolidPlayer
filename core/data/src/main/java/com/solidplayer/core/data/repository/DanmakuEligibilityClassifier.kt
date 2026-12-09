package com.solidplayer.core.data.repository

import com.solidplayer.core.data.parser.FileNameParser

/**
 * 本地「是否值得自动识别弹幕」启发式预检（纯 Kotlin，可 JVM 单测）。
 *
 * **只作用于自动识别**（点开即识别 / 批量识别）：
 * - 命中的视频**照常被扫描进媒体库并支持本地播放**，绝不隐藏任何视频；
 * - 用户在媒体库或播放页手动点「识别 / 搜索」不受此预检限制。
 *
 * 设计原则：**宁可漏判（多放行一条），绝不误杀常见番剧**。
 * 因此：
 * - 通用下载目录（`Download` / `Downloads` / `Movies`）**绝不**按目录跳过；
 * - 文件名只要被 [FileNameParser] 识别出明确季集/话数信号（置信度 >= 0.6），就不按拍摄命名误杀；
 * - 时长未知（`durationMs <= 0`）不按短视频误杀。
 */
object DanmakuEligibilityClassifier {

    /** 不足 60 秒的视频默认视为短视频/片段，不自动请求弹幕库。 */
    const val MIN_DURATION_MS = 60_000L

    /** 明确季集/话数信号的置信度门槛（对应 S01E01 / 第07话 / [07] / C1 / `- 07`）。 */
    private const val STRONG_EPISODE_CONFIDENCE = 0.60f

    enum class SkipReason {
        /** 位于典型相机/录屏/社交软件目录 */
        PERSONAL_FOLDER,

        /** 典型相机拍摄/录屏/社交导出的文件名 */
        PERSONAL_FILENAME,

        /** 时长过短（< 60s） */
        TOO_SHORT,
    }

    sealed interface Result {
        data object Eligible : Result
        data class Skip(val reason: SkipReason) : Result
    }

    /** 单段路径名命中即判定为个人/非影视目录（小写比对）。 */
    private val PERSONAL_FOLDER_SEGMENTS: Set<String> = setOf(
        "camera",
        "screenshots",
        "screenshot",
        "screenrecorder",
        "screenrecords",
        "screen_recordings",
        "screenrecord",
        "screen_recorder",
        "screencap",
        "screencaptures",
        "recordings",
        "weixin",
        "wechat",
        "qq_images",
        "qqfile_recv",
        "douyin",
        "tiktok",
        "kuaishou",
        "capcut",
        "jianying",
        "whatsapp video",
        "telegram video",
        "statuses",
    )

    /** 典型拍摄/录屏/社交导出的文件名前缀或整串形态（已剥离扩展名，大小写不敏感）。 */
    private val PERSONAL_FILENAME_PATTERNS: List<Regex> = listOf(
        Regex("(?i)^VID[_-]?\\d{6,}"),
        Regex("(?i)^IMG[_-]?\\d{4,}"),
        Regex("(?i)^PXL[_-]?\\d{6,}"),
        Regex("(?i)^MVI[_-]?\\d{4,}"),
        Regex("(?i)^DSC[_-]?\\d{4,}"),
        Regex("(?i)^CIMG\\d{4,}"),
        Regex("(?i)^SVID[_-]?\\d{6,}"),
        Regex("(?i)^Screen[_\\s-]?Record"),
        Regex("(?i)^Screenshot[_\\s-]"),
        Regex("(?i)^Record[_\\s-]?\\d{6,}"),
        Regex("(?i)^wx_camera_"),
        Regex("(?i)^mmexport\\d{8,}"),
        Regex("(?i)^microMsg\\."),
        Regex("(?i)^QQVideo_"),
        // 纯 13 位及以上毫秒/微秒时间戳命名（如 1701234567890.mp4）
        Regex("^\\d{13,}(?:_\\d+)?$"),
        // 纯 32 位十六进制哈希随机文件名（社交/缓存常见）
        Regex("(?i)^[0-9a-f]{32}$"),
    )

    private val EXTENSION_REGEX = Regex("\\.[A-Za-z0-9]{1,5}$")

    fun classify(
        displayName: String,
        folderPath: String?,
        durationMs: Long,
    ): Result {
        // 1. 已知时长过短（时长未知 = 0 时不误杀）
        if (durationMs in 1L until MIN_DURATION_MS) {
            return Result.Skip(SkipReason.TOO_SHORT)
        }

        // 2. 所在目录命中典型个人/录屏/社交目录
        if (isPersonalFolder(folderPath)) {
            return Result.Skip(SkipReason.PERSONAL_FOLDER)
        }

        // 3. 文件名命中拍摄/录屏/社交命名，且没有明确番剧季集信号
        val baseName = EXTENSION_REGEX.replace(displayName.trim(), "")
        if (baseName.isNotEmpty() && PERSONAL_FILENAME_PATTERNS.any { it.containsMatchIn(baseName) }) {
            val parsed = FileNameParser.parse(displayName)
            if (parsed.confidence < STRONG_EPISODE_CONFIDENCE) {
                return Result.Skip(SkipReason.PERSONAL_FILENAME)
            }
        }

        return Result.Eligible
    }

    private fun isPersonalFolder(folderPath: String?): Boolean {
        val raw = folderPath?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val segments = raw.split('/', '\\')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        return segments.any { it in PERSONAL_FOLDER_SEGMENTS }
    }
}
