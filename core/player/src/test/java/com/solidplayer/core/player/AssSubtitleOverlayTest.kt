package com.solidplayer.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssSubtitleOverlayTest {

    @Test
    fun `assColorToAndroidArgb 正确转换 libass 反转 Alpha 的 RGBA 颜色`() {
        assertEquals(0xFFFFFFFF.toInt(), AssRenderMath.assColorToAndroidArgb(0xFFFFFF00.toInt()))
        assertEquals(0xFF000000.toInt(), AssRenderMath.assColorToAndroidArgb(0x00000000))
        assertEquals(0x00FFFFFF, AssRenderMath.assColorToAndroidArgb(0xFFFFFFFF.toInt()))
        assertEquals(0x7F123456, AssRenderMath.assColorToAndroidArgb(0x12345680))
        assertEquals(0xFFFF0000.toInt(), AssRenderMath.assColorToAndroidArgb(0xFF000000.toInt()))
    }

    @Test
    fun `computeDrawScale 正确处理 1比1 尺寸、旋屏过渡与 4K 降采样及非法尺寸`() {
        val identity = AssRenderMath.computeDrawScale(1920, 1080, 1920, 1080)
        assertEquals(1f, identity.scaleX, 0.0001f)
        assertEquals(1f, identity.scaleY, 0.0001f)
        assertTrue(identity.isIdentity)

        val portraitToLandscape = AssRenderMath.computeDrawScale(1920, 1080, 1080, 608)
        assertEquals(1920f / 1080f, portraitToLandscape.scaleX, 0.0001f)
        assertEquals(1080f / 608f, portraitToLandscape.scaleY, 0.0001f)
        assertFalse(portraitToLandscape.isIdentity)

        val downsampled4k = AssRenderMath.computeDrawScale(3840, 2160, 2560, 1440)
        assertEquals(1.5f, downsampled4k.scaleX, 0.0001f)
        assertEquals(1.5f, downsampled4k.scaleY, 0.0001f)
        assertFalse(downsampled4k.isIdentity)

        val zeroView = AssRenderMath.computeDrawScale(0, 1080, 1920, 1080)
        assertEquals(1f, zeroView.scaleX, 0.0001f)
        assertEquals(1f, zeroView.scaleY, 0.0001f)

        val negativeFrame = AssRenderMath.computeDrawScale(1920, 1080, -1, 0)
        assertEquals(1f, negativeFrame.scaleX, 0.0001f)
        assertEquals(1f, negativeFrame.scaleY, 0.0001f)
    }

    @Test
    fun `AssLatestRenderMailbox 空闲入队立即启动并在消费完后回落空闲态`() {
        val mailbox = AssLatestRenderMailbox()
        val req1 = AssRenderRequest(timeUs = 1_000_000L, renderWidth = 1080, renderHeight = 608)

        assertTrue(mailbox.enqueue(req1))
        assertEquals(req1, mailbox.pollNextOrFinish())
        assertNull(mailbox.pollNextOrFinish())

        val req2 = AssRenderRequest(timeUs = 2_000_000L, renderWidth = 1920, renderHeight = 1080)
        assertTrue(mailbox.enqueue(req2))
        assertEquals(req2, mailbox.pollNextOrFinish())
        assertNull(mailbox.pollNextOrFinish())
    }

    @Test
    fun `AssLatestRenderMailbox 在渲染忙时合并后续请求且保留最终横屏尺寸`() {
        val mailbox = AssLatestRenderMailbox()
        val portraitReq = AssRenderRequest(timeUs = 5_000_000L, renderWidth = 1080, renderHeight = 608)
        val midLayoutReq = AssRenderRequest(timeUs = 5_000_000L, renderWidth = 1600, renderHeight = 900)
        val finalLandscapeReq = AssRenderRequest(timeUs = 5_000_000L, renderWidth = 1920, renderHeight = 1080)

        assertTrue(mailbox.enqueue(portraitReq))
        assertEquals(portraitReq, mailbox.pollNextOrFinish())

        // 模拟工作线程仍在渲染 portraitReq 期间，连续发生多轮布局或 seek
        assertFalse(mailbox.enqueue(midLayoutReq))
        assertFalse(mailbox.enqueue(finalLandscapeReq))

        // 仅保留最终一次请求，绝不丢弃终态
        assertEquals(finalLandscapeReq, mailbox.pollNextOrFinish())
        assertNull(mailbox.pollNextOrFinish())
    }

    @Test
    fun `AssLatestRenderMailbox clearPending 与 close 正确清空并拒绝后续请求`() {
        val mailbox = AssLatestRenderMailbox()
        val first = AssRenderRequest(timeUs = 1_000_000L, renderWidth = 1080, renderHeight = 608)
        val queued = AssRenderRequest(timeUs = 2_000_000L, renderWidth = 1920, renderHeight = 1080)

        assertTrue(mailbox.enqueue(first))
        assertEquals(first, mailbox.pollNextOrFinish())
        assertFalse(mailbox.enqueue(queued))

        mailbox.clearPending()
        assertNull(mailbox.pollNextOrFinish())

        mailbox.close()
        assertFalse(mailbox.enqueue(first))
        assertNull(mailbox.pollNextOrFinish())
    }

    @Test
    fun `AssFrameSizeTracker 仅在渲染器实例或目标尺寸变化时要求更新`() {
        val tracker = AssFrameSizeTracker()
        val renderA = Any()
        val renderB = Any()

        assertTrue(tracker.needsUpdate(renderA, 1920, 1080))
        tracker.markUpdated(renderA, 1920, 1080)

        assertFalse(tracker.needsUpdate(renderA, 1920, 1080))
        assertTrue(tracker.needsUpdate(renderA, 1280, 720))
        assertTrue(tracker.needsUpdate(renderB, 1920, 1080))

        tracker.markUpdated(renderB, 1920, 1080)
        assertFalse(tracker.needsUpdate(renderB, 1920, 1080))

        tracker.reset()
        assertTrue(tracker.needsUpdate(renderB, 1920, 1080))
    }

    @Test
    fun `MAX_ASS_RENDER_PIXELS 默认控制在 1080p 上限以控制软光栅化功耗`() {
        assertEquals(1920 * 1080, SolidPlayer.MAX_ASS_RENDER_PIXELS)
    }
}
