package com.solidplayer.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class PredictiveBackPolicyTest {

    @Test
    fun dragAtMaxProgressStaysSolidFloatingCardAndKeepsUnderlayFullScreen() {
        val left = computePredictiveDragVisual(
            progress = 1f,
            fromLeft = true,
            verticalShiftPx = 12f,
            involvesPlayer = false,
        )
        assertEquals(1f, left.top.alpha, 0f)
        assertEquals(0.89f, left.top.scale, 1e-5f)
        assertEquals(0.80f, left.top.pivotX, 1e-5f)
        assertEquals(32f, left.top.cornerRadiusDp, 1e-5f)
        assertEquals(18f, left.top.shadowElevationDp, 1e-5f)
        assertEquals(0.35f, left.top.borderAlpha, 1e-5f)
        assertEquals(12f, left.top.translationYPx, 1e-5f)
        assertEquals(1f, left.bottom.scale, 0f)
        assertEquals(0.20f, left.underlayScrimAlpha, 1e-5f)

        val right = computePredictiveDragVisual(
            progress = 1f,
            fromLeft = false,
            verticalShiftPx = -8f,
            involvesPlayer = false,
        )
        assertEquals(1f, right.top.alpha, 0f)
        assertEquals(0.20f, right.top.pivotX, 1e-5f)
        assertEquals(-8f, right.top.translationYPx, 1e-5f)
    }

    @Test
    fun dragAtZeroProgressResetsAllCardDecorations() {
        val zero = computePredictiveDragVisual(
            progress = 0f,
            fromLeft = true,
            verticalShiftPx = 0f,
            involvesPlayer = false,
        )
        assertEquals(1f, zero.top.scale, 0f)
        assertEquals(0f, zero.top.cornerRadiusDp, 0f)
        assertEquals(0f, zero.top.shadowElevationDp, 0f)
        assertEquals(0f, zero.top.borderAlpha, 0f)
        assertEquals(1f, zero.top.alpha, 0f)
        assertEquals(0f, zero.underlayScrimAlpha, 0f)
    }

    @Test
    fun commitContinuesSeamlesslyFromAnyDragProgressWithoutFrameJump() {
        val startProgresses = listOf(0.2f, 0.5f, 0.85f, 1.0f)
        startProgresses.forEach { start ->
            val hold = computePredictiveDragVisual(
                progress = start,
                fromLeft = true,
                verticalShiftPx = 9f,
                involvesPlayer = false,
            )
            val commitStart = computePredictiveCommitVisual(
                startProgress = start,
                fromLeft = true,
                startVerticalShiftPx = 9f,
                t = 0f,
                involvesPlayer = false,
            )
            assertEquals(hold, commitStart)

            val commitEnd = computePredictiveCommitVisual(
                startProgress = start,
                fromLeft = true,
                startVerticalShiftPx = 9f,
                t = 1f,
                involvesPlayer = false,
            )
            assertEquals(0f, commitEnd.top.alpha, 0f)
            assertEquals(0f, commitEnd.underlayScrimAlpha, 0f)
            assertEquals(32f, commitEnd.top.cornerRadiusDp, 1e-5f)
            assertEquals(0.82f, commitEnd.top.scale, 1e-5f)
        }
    }

    @Test
    fun tapPopAndForwardTransitionsHaveExpectedEndpoints() {
        val popStart = computeTapPopVisual(t = 0f, directionSign = 1, involvesPlayer = false)
        assertEquals(1f, popStart.top.scale, 0f)
        assertEquals(1f, popStart.top.alpha, 0f)
        assertEquals(0f, popStart.top.cornerRadiusDp, 0f)

        val popEnd = computeTapPopVisual(t = 1f, directionSign = 1, involvesPlayer = false)
        assertEquals(0.86f, popEnd.top.scale, 1e-5f)
        assertEquals(0f, popEnd.top.alpha, 0f)
        assertEquals(32f, popEnd.top.cornerRadiusDp, 1e-5f)
        assertEquals(0f, popEnd.underlayScrimAlpha, 0f)

        val fwdStart = computeForwardVisual(t = 0f, directionSign = 1, involvesPlayer = false)
        assertEquals(0.96f, fwdStart.top.scale, 1e-5f)
        assertEquals(0f, fwdStart.top.alpha, 0f)
        assertEquals(20f, fwdStart.top.cornerRadiusDp, 1e-5f)

        val fwdEnd = computeForwardVisual(t = 1f, directionSign = 1, involvesPlayer = false)
        assertEquals(1f, fwdEnd.top.scale, 0f)
        assertEquals(1f, fwdEnd.top.alpha, 0f)
        assertEquals(0f, fwdEnd.top.cornerRadiusDp, 0f)
        assertEquals(0f, fwdEnd.top.translationXFraction, 0f)
    }

    @Test
    fun playerTransitionsStrictlyPreservePureTranslationInvariant() {
        val states = listOf(
            computePredictiveDragVisual(0.6f, fromLeft = true, verticalShiftPx = 20f, involvesPlayer = true),
            computePredictiveCommitVisual(0.6f, fromLeft = true, startVerticalShiftPx = 20f, t = 0.5f, involvesPlayer = true),
            computeTapPopVisual(t = 0.5f, directionSign = 1, involvesPlayer = true),
            computeForwardVisual(t = 0.5f, directionSign = 1, involvesPlayer = true),
        )
        states.forEach { state ->
            listOf(state.top, state.bottom).forEach { layer ->
                assertEquals(1f, layer.scale, 0f)
                assertEquals(1f, layer.alpha, 0f)
                assertEquals(0f, layer.cornerRadiusDp, 0f)
                assertEquals(0f, layer.shadowElevationDp, 0f)
                assertEquals(0f, layer.borderAlpha, 0f)
                assertEquals(0f, layer.translationYPx, 0f)
            }
            assertEquals(0f, state.underlayScrimAlpha, 0f)
        }
    }

    @Test
    fun verticalShiftIsDampedAndClamped() {
        assertEquals(4f, computeVerticalShiftPx(touchY = 150f, initialTouchY = 100f, maxShiftPx = 14f), 1e-5f)
        assertEquals(14f, computeVerticalShiftPx(touchY = 500f, initialTouchY = 100f, maxShiftPx = 14f), 1e-5f)
        assertEquals(-14f, computeVerticalShiftPx(touchY = 0f, initialTouchY = 500f, maxShiftPx = 14f), 1e-5f)
    }
}
