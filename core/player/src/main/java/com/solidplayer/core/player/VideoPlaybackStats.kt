package com.solidplayer.core.player

import android.media.MediaCodecList
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.MimeTypes

/**
 * 当前视频轨解码与信号统计（用于播放页功耗状态观测与无感刷新率匹配）。
 */
data class VideoPlaybackStats(
    val decoderName: String? = null,
    val isHardwareAccelerated: Boolean? = null,
    val mimeType: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val frameRate: Float = 0f,
    val isHdr: Boolean = false,
    val hdrFormatLabel: String? = null,
) {
    val codecShortLabel: String?
        get() = VideoDecoderClassifier.shortCodecLabel(mimeType)

    val isSoftwareFallback: Boolean
        get() = decoderName != null && isHardwareAccelerated == false

    val hasVideoInfo: Boolean
        get() = decoderName != null || (width > 0 && height > 0)
}

/**
 * 纯 JVM 视频解码器与色彩格式分类器（无 Android 框架依赖，可直接单测）。
 */
object VideoDecoderClassifier {

    fun isLikelySoftwareDecoder(decoderName: String?): Boolean {
        val normalized = decoderName?.trim()?.lowercase() ?: return false
        if (normalized.isEmpty()) return false
        if (SOFTWARE_PREFIXES.any { normalized.startsWith(it) }) return true
        return SOFTWARE_TOKENS.any { normalized.contains(it) }
    }

    fun shortCodecLabel(mimeType: String?): String? = when (mimeType) {
        null -> null
        MimeTypes.VIDEO_H265 -> "HEVC"
        MimeTypes.VIDEO_H264 -> "H.264"
        MimeTypes.VIDEO_AV1 -> "AV1"
        MimeTypes.VIDEO_VP9 -> "VP9"
        MimeTypes.VIDEO_VP8 -> "VP8"
        MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
        MimeTypes.VIDEO_MP4V -> "MPEG-4"
        else -> mimeType.substringAfterLast('/').takeIf { it.isNotBlank() }?.uppercase()
    }

    fun hdrFormatLabel(mimeType: String?, colorTransfer: Int): String? = when {
        mimeType == MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
        colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
        colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
        else -> null
    }

    private val SOFTWARE_PREFIXES = arrayOf(
        "c2.android.",
        "omx.google.",
        "c2.google.",
        "ffmpeg",
        "avcodec",
    )

    private val SOFTWARE_TOKENS = arrayOf(
        ".sw.",
        ".software.",
        "swdec",
    )
}

internal fun resolveHardwareAccelerated(decoderName: String): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val queried = runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                .firstOrNull { it.name.equals(decoderName, ignoreCase = true) }
                ?.isHardwareAccelerated
        }.getOrNull()
        if (queried != null) return queried
    }
    return !VideoDecoderClassifier.isLikelySoftwareDecoder(decoderName)
}
