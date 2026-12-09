package com.solidplayer.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.extractor.AssMatroskaExtractor
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.util.zip.Inflater

/** 外挂字幕源描述（纯数据，不耦合 `:core:data`）。 */
data class ExternalSubtitleSource(
    val uri: Uri,
    val mimeType: String,
    val language: String? = null,
    val label: String? = null,
)

/** 外置字体源描述（如视频同目录 `Fonts/` 下的 `.ttf`/`.otf`）。 */
data class ExternalFontSource(
    val name: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ExternalFontSource) return false
        return name == other.name && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * name.hashCode() + bytes.contentHashCode()
}

/** 字幕扩展名到 Media3 MIME 类型的映射（纯函数，可直接 JVM 单测）。 */
object SubtitleMimeTypes {

    fun fromExtension(extension: String?): String? = when (extension?.trim()?.lowercase()) {
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "srt" -> MimeTypes.APPLICATION_SUBRIP
        "vtt" -> MimeTypes.TEXT_VTT
        else -> null
    }

    fun isAssFormat(sampleMimeType: String?, codecs: String?): Boolean =
        sampleMimeType == MimeTypes.TEXT_SSA || codecs == MimeTypes.TEXT_SSA

    /** 是否为可能内嵌 ASS/SSA 字幕及字体附件的容器格式（MKV / WebM 系列）。 */
    fun isAssCapableContainerPath(path: String?): Boolean {
        val ext = path?.substringAfterLast('.', "")?.trim()?.lowercase().orEmpty()
        return ext in ASS_CAPABLE_CONTAINER_EXTENSIONS
    }

    private val ASS_CAPABLE_CONTAINER_EXTENSIONS = setOf("mkv", "mka", "mks", "webm")
}

/**
 * 可在「libass 原生特效模式」与「Media3 纯文本模式」之间切换的 [SubtitleParser.Factory]。
 *
 * - [nativeAssEnabled] 为 `true` 时，ASS / SSA 轨委托给 [AssSubtitleParserFactory]（由 libass 完整渲染样式、动效与内嵌字体）；
 * - [nativeAssEnabled] 为 `false` 时，所有字幕轨统一走 [DefaultSubtitleParserFactory]，交由 `SubtitleView` 套用用户字号与描边。
 */
@OptIn(UnstableApi::class)
internal class SwitchableAssSubtitleParserFactory(
    assHandler: AssHandler,
    @Volatile var nativeAssEnabled: Boolean = true,
) : SubtitleParser.Factory {

    private val assFactory = AssSubtitleParserFactory(assHandler)
    private val defaultFactory = DefaultSubtitleParserFactory()

    override fun supportsFormat(format: Format): Boolean =
        if (nativeAssEnabled) assFactory.supportsFormat(format) else defaultFactory.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int =
        if (nativeAssEnabled) {
            assFactory.getCueReplacementBehavior(format)
        } else {
            defaultFactory.getCueReplacementBehavior(format)
        }

    override fun create(format: Format): SubtitleParser =
        if (nativeAssEnabled && SubtitleMimeTypes.isAssFormat(format.sampleMimeType, format.codecs)) {
            assFactory.create(format)
        } else {
            defaultFactory.create(format)
        }
}

/**
 * Matroska Block 头部解析与 zlib 负载解压工具（纯 JVM，可直接单测）。
 *
 * 背景：`mkvmerge`（MKVToolNix）在封装番剧 MKV 时，默认对 `S_TEXT/ASS` / `S_TEXT/SSA` /
 * `S_TEXT/UTF8` 字幕轨启用 zlib 压缩（`ContentCompAlgo = 0`；因 0 是规范默认值，通常只写一个空的
 * `ContentCompression (0x5034)` 元素）。Media3 `MatroskaExtractor` 仅支持 Header Stripping
 * (`ContentCompAlgo = 3`)，遇到 zlib 字幕要么报错、要么直接把 `78 DA ...` 压缩二进制当成明文
 * ASS 送给下游解析器且遇到 `0x00` 字节截断，导致字幕完全不显示。
 */
internal object MatroskaZlibBlockDecoder {

    /** 单条解压后字幕块的安全上限（2 MB），防止畸形压缩炸弹撑爆内存。 */
    private const val MAX_INFLATED_BYTES = 2 * 1024 * 1024

    data class BlockHeader(
        val trackNumber: Int,
        val headerLength: Int,
        val lacing: Int,
    )

    /**
     * 解析 Matroska Block / SimpleBlock 头部：`TrackNumber (VINT)` + `Timecode (2B)` + `Flags (1B)`。
     * 返回 null 表示数据不足或 VINT 非法。
     */
    fun parseBlockHeader(data: ByteArray, length: Int): BlockHeader? {
        if (length < 4) return null
        val first = data[0].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var vintLen = 1
        while (vintLen <= 4 && (first and mask) == 0) {
            mask = mask ushr 1
            vintLen++
        }
        if (vintLen > 4 || length < vintLen + 3) return null
        var trackNumber = first and (mask - 1)
        for (i in 1 until vintLen) {
            trackNumber = (trackNumber shl 8) or (data[i].toInt() and 0xFF)
        }
        val flags = data[vintLen + 2].toInt() and 0xFF
        val lacing = (flags ushr 1) and 0x03
        return BlockHeader(
            trackNumber = trackNumber,
            headerLength = vintLen + 3,
            lacing = lacing,
        )
    }

    /**
     * 对 Matroska Block 的 payload 部分执行 zlib 解压并拼回完整的未压缩 Block 字节数组。
     * 解压失败（例如实际上并非合法 zlib 流）时返回 null，调用方可安全退回原数据。
     */
    fun inflateBlock(rawBlock: ByteArray, headerLength: Int, contentSize: Int): ByteArray? {
        val payloadLen = contentSize - headerLength
        if (payloadLen <= 0) return null
        val inflated = inflateZlib(rawBlock, headerLength, payloadLen) ?: return null
        val result = ByteArray(headerLength + inflated.size)
        System.arraycopy(rawBlock, 0, result, 0, headerLength)
        System.arraycopy(inflated, 0, result, headerLength, inflated.size)
        return result
    }

    fun inflateZlib(data: ByteArray, offset: Int, length: Int): ByteArray? {
        if (length <= 0 || offset < 0 || offset + length > data.size) return null
        val inflater = Inflater()
        return try {
            inflater.setInput(data, offset, length)
            val out = ByteArrayOutputStream((length * 2).coerceAtLeast(64))
            val buffer = ByteArray(1024)
            var total = 0
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count > 0) {
                    total += count
                    if (total > MAX_INFLATED_BYTES) return null
                    out.write(buffer, 0, count)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
            if (total == 0) null else out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }
}

/**
 * 可复用的 Matroska zlib 解压器：单轨/单 Extractor 生命周期内复用同一个原生 [Inflater]
 * 与临时缓冲，避免每条字幕 Block 都反复申请和释放原生 `z_stream` 内存。
 */
internal class MatroskaZlibInflater : AutoCloseable {

    private val inflater = Inflater()
    private val scratchBuffer = ByteArray(SCRATCH_BUFFER_BYTES)
    private var out = ByteArrayOutputStream(INITIAL_OUT_BYTES)
    private var closed = false

    fun inflateBlock(rawBlock: ByteArray, headerLength: Int, contentSize: Int): ByteArray? {
        val payloadLen = contentSize - headerLength
        if (payloadLen <= 0) return null
        val inflated = inflateZlib(rawBlock, headerLength, payloadLen) ?: return null
        val result = ByteArray(headerLength + inflated.size)
        System.arraycopy(rawBlock, 0, result, 0, headerLength)
        System.arraycopy(inflated, 0, result, headerLength, inflated.size)
        return result
    }

    fun inflateZlib(data: ByteArray, offset: Int, length: Int): ByteArray? {
        if (closed || length <= 0 || offset < 0 || offset + length > data.size) return null
        inflater.reset()
        out.reset()
        return try {
            inflater.setInput(data, offset, length)
            var total = 0
            while (!inflater.finished()) {
                val count = inflater.inflate(scratchBuffer)
                if (count > 0) {
                    total += count
                    if (total > MAX_INFLATED_BYTES) return null
                    out.write(scratchBuffer, 0, count)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
            if (total == 0) null else out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.reset()
            if (out.size() > MAX_RETAINED_OUT_BYTES) {
                out = ByteArrayOutputStream(INITIAL_OUT_BYTES)
            } else {
                out.reset()
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        inflater.end()
    }

    private companion object {
        const val MAX_INFLATED_BYTES = 2 * 1024 * 1024
        const val SCRATCH_BUFFER_BYTES = 4096
        const val INITIAL_OUT_BYTES = 1024
        const val MAX_RETAINED_OUT_BYTES = 64 * 1024
    }
}

/**
 * 内存字节数组包装的 [ExtractorInput]，供 [SafeAssMatroskaExtractor] 把解压后的
 * Matroska Block 透明交还 `MatroskaExtractor.binaryElement`。
 */
@OptIn(UnstableApi::class)
internal class ByteArrayExtractorInput(
    private val data: ByteArray,
    private val basePosition: Long,
) : ExtractorInput {

    private var position: Int = 0
    private var peekPosition: Int = 0

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val remaining = data.size - position
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val bytesToRead = minOf(remaining, length)
        System.arraycopy(data, position, buffer, offset, bytesToRead)
        position += bytesToRead
        peekPosition = position
        return bytesToRead
    }

    override fun readFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
        if (data.size - position < length) {
            if (allowEndOfInput) return false
            throw EOFException()
        }
        System.arraycopy(data, position, target, offset, length)
        position += length
        peekPosition = position
        return true
    }

    override fun readFully(target: ByteArray, offset: Int, length: Int) {
        readFully(target, offset, length, allowEndOfInput = false)
    }

    override fun skip(length: Int): Int {
        val remaining = data.size - position
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val bytesToSkip = minOf(remaining, length)
        position += bytesToSkip
        peekPosition = position
        return bytesToSkip
    }

    override fun skipFully(length: Int, allowEndOfInput: Boolean): Boolean {
        if (data.size - position < length) {
            if (allowEndOfInput) return false
            throw EOFException()
        }
        position += length
        peekPosition = position
        return true
    }

    override fun skipFully(length: Int) {
        skipFully(length, allowEndOfInput = false)
    }

    override fun peek(target: ByteArray, offset: Int, length: Int): Int {
        val remaining = data.size - peekPosition
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        val bytesToPeek = minOf(remaining, length)
        System.arraycopy(data, peekPosition, target, offset, bytesToPeek)
        peekPosition += bytesToPeek
        return bytesToPeek
    }

    override fun peekFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
        if (data.size - peekPosition < length) {
            if (allowEndOfInput) return false
            throw EOFException()
        }
        System.arraycopy(data, peekPosition, target, offset, length)
        peekPosition += length
        return true
    }

    override fun peekFully(target: ByteArray, offset: Int, length: Int) {
        peekFully(target, offset, length, allowEndOfInput = false)
    }

    override fun advancePeekPosition(length: Int, allowEndOfInput: Boolean): Boolean {
        if (data.size - peekPosition < length) {
            if (allowEndOfInput) return false
            throw EOFException()
        }
        peekPosition += length
        return true
    }

    override fun advancePeekPosition(length: Int) {
        advancePeekPosition(length, allowEndOfInput = false)
    }

    override fun resetPeekPosition() {
        peekPosition = position
    }

    override fun getPeekPosition(): Long = basePosition + peekPosition

    override fun getPosition(): Long = basePosition + position

    override fun getLength(): Long = basePosition + data.size

    override fun <E : Throwable> setRetryPosition(position: Long, e: E) {
        throw e
    }
}

/**
 * 在 [AssMatroskaExtractor] 基础上增加两项关键增强：
 *
 * 1. **透明支持 MKV zlib 压缩字幕轨（`ContentCompAlgo = 0`）**：
 *    `mkvmerge` 封装的番剧 MKV 默认对 ASS/SSA/SRT 字幕启用 zlib 压缩，Media3 原生不支持。
 *    这里在 `TrackEntry` 阶段识别 zlib 压缩文本轨，在 `binaryElement(ID_BLOCK / ID_SIMPLE_BLOCK)`
 *    进入父类之前完成解压，使下游 `libass` 原生模式与 Media3 纯文本模式均可无缝解码，
 *    且避免父类扫描 `0x00` 截断压缩二进制流。
 * 2. **畸形 MKV 附件容错**：
 *    父类在 `endMasterElement(ID_ATTACHED_FILE)` 中对文件名/MIME/数据调用 `requireNotNull`，
 *    遇到缺字段的异常附件会抛 `IllegalArgumentException`；这里安全跳过非法附件，不阻断正片播放。
 */
@OptIn(UnstableApi::class)
internal class SafeAssMatroskaExtractor(
    subtitleParserFactory: SubtitleParser.Factory,
    assHandler: AssHandler,
    flags: Int = 0,
) : AssMatroskaExtractor(subtitleParserFactory, assHandler, flags) {

    /** 使用 zlib 压缩（ContentCompAlgo = 0）的文本字幕轨道号集合。 */
    private val zlibCompressedTrackNumbers = HashSet<Int>()

    /** 使用 zlib 压缩 CodecPrivate（ContentEncodingScope 含 bit 1）时暂存的待解压状态。 */
    private var currentTrackNumber: Int = -1
    private var currentTrackCodecId: String? = null
    private var currentTrackHasCompression: Boolean = false
    private var currentTrackCompAlgo: Int = COMP_ALGO_ZLIB
    private var currentTrackEncodingScope: Int = ENCODING_SCOPE_FRAMES

    /** 复用原生 zlib 解压器，在 [release] 时统一释放。 */
    private var zlibInflater: MatroskaZlibInflater? = null

    private val blockHeaderPeekBuf = ByteArray(BLOCK_HEADER_PEEK_BYTES)

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        when (id) {
            ID_EBML -> {
                zlibCompressedTrackNumbers.clear()
                resetCurrentTrackState()
            }

            ID_TRACK_ENTRY -> resetCurrentTrackState()

            ID_CONTENT_COMPRESSION -> {
                // Matroska 规范：ContentCompAlgo 缺省值就是 0（zlib），所以空元素即表示 zlib 压缩。
                currentTrackHasCompression = true
                currentTrackCompAlgo = COMP_ALGO_ZLIB
            }
        }
        super.startMasterElement(id, contentPosition, contentSize)
    }

    override fun integerElement(id: Int, value: Long) {
        when (id) {
            ID_TRACK_NUMBER -> {
                currentTrackNumber = value.toInt()
                super.integerElement(id, value)
            }

            ID_CONTENT_COMPRESSION_ALGORITHM -> {
                currentTrackCompAlgo = value.toInt()
                if (value == COMP_ALGO_ZLIB.toLong()) {
                    // 父类遇到 ContentCompAlgo != 3 会直接抛 ParserException；这里由本类自行解压。
                    return
                }
                super.integerElement(id, value)
            }

            ID_CONTENT_ENCODING_SCOPE -> {
                currentTrackEncodingScope = value.toInt()
                if (value == ENCODING_SCOPE_FRAMES_AND_PRIVATE.toLong()) {
                    // 允许同时压缩帧数据与 CodecPrivate（默认 scope=1 照常交给父类）。
                    return
                }
                super.integerElement(id, value)
            }

            else -> super.integerElement(id, value)
        }
    }

    override fun stringElement(id: Int, value: String) {
        if (id == ID_CODEC_ID) {
            currentTrackCodecId = value
        }
        super.stringElement(id, value)
    }

    override fun endMasterElement(id: Int) {
        when (id) {
            ID_ATTACHED_FILE -> runCatching { super.endMasterElement(id) }
            ID_TRACK_ENTRY -> {
                if (currentTrackHasCompression &&
                    currentTrackCompAlgo == COMP_ALGO_ZLIB &&
                    currentTrackNumber >= 0 &&
                    currentTrackCodecId in ZLIB_SUPPORTED_TEXT_CODECS &&
                    (currentTrackEncodingScope and ENCODING_SCOPE_FRAMES) != 0
                ) {
                    zlibCompressedTrackNumbers.add(currentTrackNumber)
                }
                resetCurrentTrackState()
                super.endMasterElement(id)
            }

            else -> super.endMasterElement(id)
        }
    }

    override fun binaryElement(id: Int, contentSize: Int, input: ExtractorInput) {
        if ((id == ID_BLOCK || id == ID_SIMPLE_BLOCK) &&
            zlibCompressedTrackNumbers.isNotEmpty() &&
            contentSize > 4
        ) {
            val peekLen = minOf(contentSize, BLOCK_HEADER_PEEK_BYTES)
            val peeked = input.peekFully(blockHeaderPeekBuf, 0, peekLen, true)
            input.resetPeekPosition()
            if (peeked) {
                val header = MatroskaZlibBlockDecoder.parseBlockHeader(blockHeaderPeekBuf, peekLen)
                if (header != null &&
                    header.lacing == LACING_NONE &&
                    header.trackNumber in zlibCompressedTrackNumbers &&
                    contentSize > header.headerLength
                ) {
                    val basePos = input.position
                    val rawBlock = ByteArray(contentSize)
                    input.readFully(rawBlock, 0, contentSize)
                    val inflater = zlibInflater ?: MatroskaZlibInflater().also { zlibInflater = it }
                    val inflatedBlock = inflater.inflateBlock(
                        rawBlock = rawBlock,
                        headerLength = header.headerLength,
                        contentSize = contentSize,
                    ) ?: rawBlock
                    super.binaryElement(
                        id,
                        inflatedBlock.size,
                        ByteArrayExtractorInput(inflatedBlock, basePos),
                    )
                    return
                }
            }
        }
        super.binaryElement(id, contentSize, input)
    }

    internal fun closeZlibInflater() {
        zlibInflater?.close()
        zlibInflater = null
    }

    private fun resetCurrentTrackState() {
        currentTrackNumber = -1
        currentTrackCodecId = null
        currentTrackHasCompression = false
        currentTrackCompAlgo = COMP_ALGO_ZLIB
        currentTrackEncodingScope = ENCODING_SCOPE_FRAMES
    }

    private companion object {
        const val ID_TRACK_ENTRY = 0xAE
        const val ID_TRACK_NUMBER = 0xD7
        const val ID_CODEC_ID = 0x86
        const val ID_CONTENT_ENCODING_SCOPE = 0x5032
        const val ID_CONTENT_COMPRESSION = 0x5034
        const val ID_CONTENT_COMPRESSION_ALGORITHM = 0x4254
        const val ID_BLOCK = 0xA1
        const val ID_SIMPLE_BLOCK = 0xA3

        const val COMP_ALGO_ZLIB = 0
        const val ENCODING_SCOPE_FRAMES = 1
        const val ENCODING_SCOPE_FRAMES_AND_PRIVATE = 3
        const val LACING_NONE = 0
        const val BLOCK_HEADER_PEEK_BYTES = 8

        val ZLIB_SUPPORTED_TEXT_CODECS = setOf(
            "S_TEXT/ASS",
            "S_TEXT/SSA",
            "S_TEXT/UTF8",
            "S_TEXT/WEBVTT",
        )
    }
}

@OptIn(UnstableApi::class)
private class ReleasingAssMatroskaExtractor(
    private val delegate: SafeAssMatroskaExtractor,
) : Extractor by delegate {

    override fun release() {
        delegate.closeZlibInflater()
        delegate.release()
    }

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation
}

@OptIn(UnstableApi::class)
internal fun ExtractorsFactory.withSafeAssMkvSupport(
    subtitleParserFactory: SubtitleParser.Factory,
    assHandler: AssHandler,
): ExtractorsFactory = ExtractorsFactory {
    val extractors = createExtractors()
    extractors.forEachIndexed { index, extractor ->
        if (extractor is MatroskaExtractor) {
            extractors[index] = ReleasingAssMatroskaExtractor(
                SafeAssMatroskaExtractor(subtitleParserFactory, assHandler),
            )
        }
    }
    extractors
}
