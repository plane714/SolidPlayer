package com.solidplayer.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 弹幕渲染区域计算单测：横屏左右黑边放开全宽、竖屏上下黑边严格贴合画面。
 */
class DanmakuBoundsTest {

    @Test
    fun `横屏播 16 比 9 视频有左右黑边时横向放开至整屏宽度`() {
        val bounds = computeDanmakuBounds(
            containerWidth = 2400,
            containerHeight = 1080,
            surfaceLeft = 240,
            surfaceTop = 0,
            surfaceWidth = 1920,
            surfaceHeight = 1080,
        )
        assertEquals(DanmakuBounds(left = 0, top = 0, right = 2400, bottom = 1080), bounds)
    }

    @Test
    fun `竖屏播 16 比 9 视频有上下黑边时严格限制在视频画面内`() {
        val bounds = computeDanmakuBounds(
            containerWidth = 1080,
            containerHeight = 2400,
            surfaceLeft = 0,
            surfaceTop = 896,
            surfaceWidth = 1080,
            surfaceHeight = 608,
        )
        assertEquals(DanmakuBounds(left = 0, top = 896, right = 1080, bottom = 1504), bounds)
    }

    @Test
    fun `横屏播超宽视频有上下黑边时纵向仍限制在画面内`() {
        val bounds = computeDanmakuBounds(
            containerWidth = 2400,
            containerHeight = 1080,
            surfaceLeft = 0,
            surfaceTop = 26,
            surfaceWidth = 2400,
            surfaceHeight = 1028,
        )
        assertEquals(DanmakuBounds(left = 0, top = 26, right = 2400, bottom = 1054), bounds)
    }

    @Test
    fun `容器尚未布局完成时回退到视频画面矩形`() {
        val bounds = computeDanmakuBounds(
            containerWidth = 0,
            containerHeight = 0,
            surfaceLeft = 100,
            surfaceTop = 0,
            surfaceWidth = 800,
            surfaceHeight = 450,
        )
        assertEquals(DanmakuBounds(left = 100, top = 0, right = 900, bottom = 450), bounds)
    }
}
