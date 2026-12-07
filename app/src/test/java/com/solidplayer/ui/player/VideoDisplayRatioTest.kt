package com.solidplayer.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首帧门控使用的显示比例：SAR、旋转与实际 Surface 尺寸必须采用同一套口径。 */
class VideoDisplayRatioTest {

    @Test
    fun `普通横屏视频使用编码宽高比`() {
        assertRatio(16f / 9f, displayAspectRatio(1920, 1080, 1f, 0))
    }

    @Test
    fun `变形片源必须乘像素宽高比`() {
        // 1440x1080 的存储比例是 4:3，SAR=4:3 后显示为 16:9。
        assertRatio(16f / 9f, displayAspectRatio(1440, 1080, 4f / 3f, 0))
    }

    @Test
    fun `旋转九十度后交换显示宽高`() {
        assertRatio(9f / 16f, displayAspectRatio(1920, 1080, 1f, 90))
        assertRatio(9f / 16f, displayAspectRatio(1920, 1080, 1f, 270))
    }

    @Test
    fun `旋转与 SAR 同时生效`() {
        assertRatio(9f / 16f, displayAspectRatio(1440, 1080, 4f / 3f, -90))
    }

    @Test
    fun `无效尺寸与像素比例不参与 Surface 布局`() {
        assertNull(displayAspectRatio(0, 1080, 1f, 0))
        assertNull(displayAspectRatio(1920, 0, 1f, 0))
        assertNull(displayAspectRatio(1920, 1080, 0f, 0))
        assertNull(displayAspectRatio(1920, 1080, Float.NaN, 0))
        assertNull(displayAspectRatio(1920, 1080, Float.POSITIVE_INFINITY, 0))
    }

    @Test
    fun `正确比例的 Surface 可以进入首帧门控`() {
        assertTrue(matchesDisplayAspectRatio(1280, 720, 16f / 9f))
        assertTrue(matchesDisplayAspectRatio(1280, 2276, 9f / 16f))
    }

    @Test
    fun `全屏但比例错误的 Surface 不能放行`() {
        assertFalse(matchesDisplayAspectRatio(1280, 2772, 16f / 9f))
        assertFalse(matchesDisplayAspectRatio(0, 0, 16f / 9f))
        assertFalse(matchesDisplayAspectRatio(1280, 720, Float.NaN))
    }

    private fun assertRatio(expected: Float, actual: Float?) {
        assertTrue(actual != null)
        assertEquals(expected, actual!!, 0.0001f)
    }
}
