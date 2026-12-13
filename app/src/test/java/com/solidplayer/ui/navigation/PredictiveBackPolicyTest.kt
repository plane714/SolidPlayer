package com.solidplayer.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictiveBackPolicyTest {

    @Test
    fun idleVisualStateHasNoTransformsScrimOrCornerClip() {
        val idle = TransitionVisualState()
        assertEquals(0f, idle.top.translationXFraction, 0f)
        assertEquals(0f, idle.bottom.translationXFraction, 0f)
        assertEquals(0f, idle.underlayScrimAlpha, 0f)
        assertFalse(idle.clipTopCorners)
    }

    @Test
    fun dragFollowsOppositeEnterDirectionWithQuarterParallaxAndHalfScrim() {
        val ltrStart = computePredictiveDragVisual(progress = 0f, directionSign = 1)
        assertEquals(0f, ltrStart.top.translationXFraction, 0f)
        assertEquals(-0.25f, ltrStart.bottom.translationXFraction, 1e-5f)
        assertEquals(0.5f, ltrStart.underlayScrimAlpha, 1e-5f)
        assertTrue(ltrStart.clipTopCorners)

        val ltrMid = computePredictiveDragVisual(progress = 0.4f, directionSign = 1)
        assertEquals(0.4f, ltrMid.top.translationXFraction, 1e-5f)
        assertEquals(-0.15f, ltrMid.bottom.translationXFraction, 1e-5f)
        assertEquals(0.3f, ltrMid.underlayScrimAlpha, 1e-5f)

        val ltrEnd = computePredictiveDragVisual(progress = 1f, directionSign = 1)
        assertEquals(1f, ltrEnd.top.translationXFraction, 0f)
        assertEquals(0f, ltrEnd.bottom.translationXFraction, 1e-5f)
        assertEquals(0f, ltrEnd.underlayScrimAlpha, 0f)

        val rtlMid = computePredictiveDragVisual(progress = 0.4f, directionSign = -1)
        assertEquals(-0.4f, rtlMid.top.translationXFraction, 1e-5f)
        assertEquals(0.15f, rtlMid.bottom.translationXFraction, 1e-5f)
        assertEquals(0.3f, rtlMid.underlayScrimAlpha, 1e-5f)
    }

    @Test
    fun commitContinuesSeamlesslyFromAnyDragProgressWithoutFrameJump() {
        val startProgresses = listOf(0.2f, 0.5f, 0.85f, 1.0f)
        startProgresses.forEach { start ->
            listOf(1, -1).forEach { directionSign ->
                val hold = computePredictiveDragVisual(
                    progress = start,
                    directionSign = directionSign,
                )
                val commitStart = computePredictiveCommitVisual(
                    startProgress = start,
                    directionSign = directionSign,
                    t = 0f,
                )
                assertEquals(hold, commitStart)

                val commitEnd = computePredictiveCommitVisual(
                    startProgress = start,
                    directionSign = directionSign,
                    t = 1f,
                )
                val expectedSign = if (directionSign > 0) 1f else -1f
                assertEquals(expectedSign, commitEnd.top.translationXFraction, 0f)
                assertEquals(0f, commitEnd.bottom.translationXFraction, 1e-5f)
                assertEquals(0f, commitEnd.underlayScrimAlpha, 0f)
                assertTrue(commitEnd.clipTopCorners)
            }
        }
    }

    @Test
    fun forwardAndTapPopHaveExpectedEndpointsAndRtlMirroring() {
        val fwdStart = computeForwardVisual(t = 0f, directionSign = 1)
        assertEquals(1f, fwdStart.top.translationXFraction, 0f)
        assertEquals(0f, fwdStart.bottom.translationXFraction, 1e-5f)
        assertEquals(0f, fwdStart.underlayScrimAlpha, 0f)
        assertTrue(fwdStart.clipTopCorners)

        val fwdEnd = computeForwardVisual(t = 1f, directionSign = 1)
        assertEquals(0f, fwdEnd.top.translationXFraction, 1e-5f)
        assertEquals(-0.3f, fwdEnd.bottom.translationXFraction, 1e-5f)
        assertEquals(0.5f, fwdEnd.underlayScrimAlpha, 1e-5f)

        val rtlFwdEnd = computeForwardVisual(t = 1f, directionSign = -1)
        assertEquals(0f, rtlFwdEnd.top.translationXFraction, 1e-5f)
        assertEquals(0.3f, rtlFwdEnd.bottom.translationXFraction, 1e-5f)

        val popStart = computeTapPopVisual(t = 0f, directionSign = 1)
        assertEquals(0f, popStart.top.translationXFraction, 0f)
        assertEquals(-0.3f, popStart.bottom.translationXFraction, 1e-5f)
        assertEquals(0.5f, popStart.underlayScrimAlpha, 1e-5f)
        assertTrue(popStart.clipTopCorners)

        val popEnd = computeTapPopVisual(t = 1f, directionSign = 1)
        assertEquals(1f, popEnd.top.translationXFraction, 1e-5f)
        assertEquals(0f, popEnd.bottom.translationXFraction, 1e-5f)
        assertEquals(0f, popEnd.underlayScrimAlpha, 0f)

        val rtlPopEnd = computeTapPopVisual(t = 1f, directionSign = -1)
        assertEquals(-1f, rtlPopEnd.top.translationXFraction, 1e-5f)
    }

    @Test
    fun pushAndPopEasingsRemainBoundedWithoutOvershoot() {
        for (step in 0..100) {
            val t = step / 100f
            val fwd = computeForwardVisual(t = t, directionSign = 1)
            assertTrue(fwd.top.translationXFraction in 0f..1f)
            assertTrue(fwd.bottom.translationXFraction in -0.3f..0f)
            assertTrue(fwd.underlayScrimAlpha in 0f..0.5f)

            val pop = computeTapPopVisual(t = t, directionSign = 1)
            assertTrue(pop.top.translationXFraction in 0f..1f)
            assertTrue(pop.bottom.translationXFraction in -0.3f..0f)
            assertTrue(pop.underlayScrimAlpha in 0f..0.5f)
        }
    }

    @Test
    fun remainingAndCancelDurationsScaleProportionallyAndClampToAtLeastOneMs() {
        assertEquals(360, computeRemainingPopDurationMs(0f))
        assertEquals(180, computeRemainingPopDurationMs(0.5f))
        assertEquals(1, computeRemainingPopDurationMs(1f))

        assertEquals(0, computeCancelPopDurationMs(0f))
        assertEquals(180, computeCancelPopDurationMs(0.1f))
        assertEquals(260, computeCancelPopDurationMs(0.5f))
        assertEquals(360, computeCancelPopDurationMs(1f))
    }

    @Test
    fun dragProgressTracksFingerWidthOneToOneWithSafeFallback() {
        val left = computePredictiveDragProgress(
            touchX = 270f,
            initialTouchX = 20f,
            fromLeft = true,
            containerWidthPx = 1000,
            systemProgress = 0.85f,
            hasTouchMoved = false,
        )
        assertEquals(0.25f, left, 1e-5f)

        val right = computePredictiveDragProgress(
            touchX = 720f,
            initialTouchX = 970f,
            fromLeft = false,
            containerWidthPx = 1000,
            systemProgress = 0.85f,
            hasTouchMoved = false,
        )
        assertEquals(0.25f, right, 1e-5f)

        val returnedToOrigin = computePredictiveDragProgress(
            touchX = 10f,
            initialTouchX = 20f,
            fromLeft = true,
            containerWidthPx = 1000,
            systemProgress = 0.4f,
            hasTouchMoved = true,
        )
        assertEquals(0f, returnedToOrigin, 0f)

        val syntheticFallback = computePredictiveDragProgress(
            touchX = 0f,
            initialTouchX = 0f,
            fromLeft = true,
            containerWidthPx = 1000,
            systemProgress = 0.5f,
            hasTouchMoved = false,
        )
        assertEquals(0.2f, syntheticFallback, 1e-5f)
    }
}
