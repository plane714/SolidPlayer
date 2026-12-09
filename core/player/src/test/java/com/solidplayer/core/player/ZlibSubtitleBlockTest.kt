package com.solidplayer.core.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

@OptIn(UnstableApi::class)
class ZlibSubtitleBlockTest {

    @Test
    fun `parseBlockHeader 正确解析单字节与双字节 VINT 轨道号和 lacing`() {
        // Track 3 = 0x83, timecode = 0x0000, flags = 0x00 (no lacing)
        val h1 = MatroskaZlibBlockDecoder.parseBlockHeader(byteArrayOf(0x83.toByte(), 0, 0, 0, 0x78), 5)
        assertNotNull(h1)
        assertEquals(3, h1!!.trackNumber)
        assertEquals(4, h1.headerLength)
        assertEquals(0, h1.lacing)

        // Track 128 = 0x40 0x80, timecode = 0x0010, flags = 0x02 (Xiph lacing = 1)
        val h2 = MatroskaZlibBlockDecoder.parseBlockHeader(byteArrayOf(0x40, 0x80.toByte(), 0, 16, 0x02), 5)
        assertNotNull(h2)
        assertEquals(128, h2!!.trackNumber)
        assertEquals(5, h2.headerLength)
        assertEquals(1, h2.lacing)

        assertNull(MatroskaZlibBlockDecoder.parseBlockHeader(byteArrayOf(0x83.toByte(), 0), 2))
    }

    @Test
    fun `inflateBlock 解压含零字节的 zlib ASS 负载并保留 Block 头部`() {
        val dialogue = "0,0,STAFF,,0,0,0,,{\\fad(200,200)\\bord1.5\\blur1}本字幕由悠哈璃羽字幕社制作"
        val compressed = zlibCompress(dialogue.toByteArray(Charsets.UTF_8))
        val header = byteArrayOf(0x83.toByte(), 0x00, 0x64, 0x00)
        val rawBlock = header + compressed

        val inflated = MatroskaZlibBlockDecoder.inflateBlock(rawBlock, header.size, rawBlock.size)
        assertNotNull(inflated)
        assertEquals(0x83.toByte(), inflated!![0])
        assertEquals(0x64.toByte(), inflated[2])
        assertEquals(dialogue, inflated.decodeToString(header.size, inflated.size))
    }

    @Test
    fun `inflateBlock 对非法数据安全返回 null 不抛异常`() {
        val raw = byteArrayOf(0x83.toByte(), 0, 0, 0, 0x11, 0x22, 0x33)
        assertNull(MatroskaZlibBlockDecoder.inflateBlock(raw, 4, raw.size))
    }

    @Test
    fun `ByteArrayExtractorInput 正确支持 readFully peekFully skipFully 与游标推进`() {
        val payload = byteArrayOf(10, 20, 30, 40, 50, 60)
        val input = ByteArrayExtractorInput(payload, basePosition = 100L)

        assertEquals(100L, input.position)
        assertEquals(106L, input.length)

        val peekBuf = ByteArray(2)
        input.peekFully(peekBuf, 0, 2)
        assertArrayEquals(byteArrayOf(10, 20), peekBuf)
        assertEquals(100L, input.position)
        assertEquals(102L, input.peekPosition)

        input.resetPeekPosition()
        assertEquals(100L, input.peekPosition)

        val readBuf = ByteArray(3)
        input.readFully(readBuf, 0, 3)
        assertArrayEquals(byteArrayOf(10, 20, 30), readBuf)
        assertEquals(103L, input.position)

        input.skipFully(2)
        assertEquals(105L, input.position)

        val tail = ByteArray(4)
        assertEquals(1, input.read(tail, 0, 4))
        assertEquals(60.toByte(), tail[0])
        assertEquals(C.RESULT_END_OF_INPUT, input.read(tail, 0, 4))
    }

    @Test
    fun `MatroskaZlibInflater 支持多块复用解压、错误恢复与 close 后安全返回 null`() {
        val inflater = MatroskaZlibInflater()
        val header = byteArrayOf(0x83.toByte(), 0x00, 0x64, 0x00)

        val line1 = "0,0,Default,,0,0,0,,第一条字幕"
        val block1 = header + zlibCompress(line1.toByteArray(Charsets.UTF_8))
        val out1 = inflater.inflateBlock(block1, header.size, block1.size)
        assertNotNull(out1)
        assertEquals(line1, out1!!.decodeToString(header.size, out1.size))

        // 遇到坏数据返回 null，但不破坏后续合法字幕块复用
        val badBlock = byteArrayOf(0x83.toByte(), 0, 0, 0, 0x11, 0x22, 0x33)
        assertNull(inflater.inflateBlock(badBlock, 4, badBlock.size))

        val line2 = "0,0,STAFF,,0,0,0,,{\\fad(100,100)}第二条字幕"
        val block2 = header + zlibCompress(line2.toByteArray(Charsets.UTF_8))
        val out2 = inflater.inflateBlock(block2, header.size, block2.size)
        assertNotNull(out2)
        assertEquals(line2, out2!!.decodeToString(header.size, out2.size))

        inflater.close()
        assertNull(inflater.inflateBlock(block2, header.size, block2.size))
    }

    private fun zlibCompress(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(256)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }
}
