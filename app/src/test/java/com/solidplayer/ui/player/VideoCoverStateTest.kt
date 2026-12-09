package com.solidplayer.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首帧遮罩状态计算单测：覆盖加载中、首帧就绪、纯音频（有/无字幕轨）及错误态。 */
class VideoCoverStateTest {

    @Test
    fun `媒体 URI 尚未就绪时显示黑幕与加载转圈`() {
        val state = computeVideoCoverState(
            hasMediaUri = false,
            coverSurface = true,
            hasVideoSize = false,
            audioOnly = false,
            hasError = false,
        )
        assertTrue(state.showCover)
        assertTrue(state.showLoadingSpinner)
    }

    @Test
    fun `首帧未渲染时保持遮罩与转圈`() {
        val state = computeVideoCoverState(
            hasMediaUri = true,
            coverSurface = true,
            hasVideoSize = true,
            audioOnly = false,
            hasError = false,
        )
        assertTrue(state.showCover)
        assertTrue(state.showLoadingSpinner)
    }

    @Test
    fun `首帧已到但视频显示尺寸尚未就位时不提前揭开`() {
        val state = computeVideoCoverState(
            hasMediaUri = true,
            coverSurface = false,
            hasVideoSize = false,
            audioOnly = false,
            hasError = false,
        )
        assertTrue(state.showCover)
        assertTrue(state.showLoadingSpinner)
    }

    @Test
    fun `首帧与视频尺寸均就绪后撤去遮罩与转圈`() {
        val state = computeVideoCoverState(
            hasMediaUri = true,
            coverSurface = false,
            hasVideoSize = true,
            audioOnly = false,
            hasError = false,
        )
        assertFalse(state.showCover)
        assertFalse(state.showLoadingSpinner)
    }

    @Test
    fun `纯音频无字幕轨时保持黑底且不转圈`() {
        val state = computeVideoCoverState(
            hasMediaUri = true,
            coverSurface = true,
            hasVideoSize = false,
            audioOnly = true,
            hasError = false,
        )
        assertTrue(state.showCover)
        assertFalse(state.showLoadingSpinner)
    }

    @Test
    fun `纯音频带字幕轨时揭开遮罩以展示字幕且不转圈`() {
        val state = computeVideoCoverState(
            hasMediaUri = true,
            coverSurface = false,
            hasVideoSize = false,
            audioOnly = true,
            hasError = false,
        )
        assertFalse(state.showCover)
        assertFalse(state.showLoadingSpinner)
    }

    @Test
    fun `解码或播放出错时保持黑底并隐藏转圈`() {
        val state = computeVideoCoverState(
            hasMediaUri = true,
            coverSurface = false,
            hasVideoSize = true,
            audioOnly = false,
            hasError = true,
        )
        assertTrue(state.showCover)
        assertFalse(state.showLoadingSpinner)
    }
}
