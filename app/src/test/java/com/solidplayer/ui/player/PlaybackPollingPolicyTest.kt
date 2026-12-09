package com.solidplayer.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPollingPolicyTest {

    @Test
    fun `仅控制栏可见且无设置面板遮挡且正在播放且未拖动时才允许轮询进度`() {
        assertTrue(
            shouldPollPlaybackProgress(
                controlsVisible = true,
                showSettings = false,
                playing = true,
                scrubbing = false,
            ),
        )
        assertFalse(
            shouldPollPlaybackProgress(
                controlsVisible = false,
                showSettings = false,
                playing = true,
                scrubbing = false,
            ),
        )
        assertFalse(
            shouldPollPlaybackProgress(
                controlsVisible = true,
                showSettings = true,
                playing = true,
                scrubbing = false,
            ),
        )
        assertFalse(
            shouldPollPlaybackProgress(
                controlsVisible = true,
                showSettings = false,
                playing = false,
                scrubbing = false,
            ),
        )
        assertFalse(
            shouldPollPlaybackProgress(
                controlsVisible = true,
                showSettings = false,
                playing = true,
                scrubbing = true,
            ),
        )
    }
}
