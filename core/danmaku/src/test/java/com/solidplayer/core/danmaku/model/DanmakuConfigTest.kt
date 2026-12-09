package com.solidplayer.core.danmaku.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 默认弹幕样式配置与行高换算单测。
 */
class DanmakuConfigTest {

    @Test
    fun `默认配置符合 B 站风弹幕基准`() {
        val config = DanmakuConfig()
        assertEquals(0.8f, config.alpha, 1e-6f)
        assertEquals(0.6f, config.strokeWidthDp, 1e-6f)
        assertEquals(8f, config.scrollDurationSeconds, 1e-6f)
        assertEquals(1f, config.textScale, 1e-6f)
    }

    @Test
    fun `行间距按 25px 字号配 6px 等比缩放`() {
        val config = DanmakuConfig()
        assertEquals(6f, config.lineSpacingPx(25f), 1e-6f)
        assertEquals(12f, config.lineSpacingPx(50f), 1e-6f)
    }

    @Test
    fun `顶部安全边距与同轨水平间距按字号等比缩放`() {
        val config = DanmakuConfig()
        assertEquals(6f, config.topPaddingPx(25f), 1e-6f)
        assertEquals(12f, config.topPaddingPx(50f), 1e-6f)
        assertEquals(45f, config.horizontalGapPx(25f), 1e-6f)
        assertEquals(90f, config.horizontalGapPx(50f), 1e-6f)
    }

    @Test
    fun `轨道行高等于字形行高加行间距`() {
        val config = DanmakuConfig()
        // 传入实际 fontMetrics 行高时直接叠加等比行间距
        assertEquals(35.3f, config.trackHeightPx(textSizePx = 25f, lineHeightPx = 29.3f), 1e-4f)
        assertEquals(70.6f, config.trackHeightPx(textSizePx = 50f, lineHeightPx = 58.6f), 1e-4f)
        // 未传入 fontMetrics 行高时按典型中文字形高度（1.17x）+ 行间距（0.24x）估算
        assertEquals(35.25f, config.trackHeightPx(25f), 1e-4f)
    }
}
