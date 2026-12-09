package com.solidplayer.ui.navigation

import androidx.compose.animation.EnterExitState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictiveBackPolicyTest {

    @Test
    fun exitStartOnlyTriggersDuringPredictiveSeekOnActiveEntry() {
        assertTrue(
            isPredictiveBackExitStart(
                currentState = EnterExitState.Visible,
                targetState = EnterExitState.PostExit,
                activeEntryId = "entry-detail",
                entryId = "entry-detail",
            ),
        )

        // Idle state
        assertFalse(
            isPredictiveBackExitStart(
                currentState = EnterExitState.Visible,
                targetState = EnterExitState.Visible,
                activeEntryId = "entry-detail",
                entryId = "entry-detail",
            ),
        )

        // Normal forward navigation or button back: activeEntryId already switched away
        assertFalse(
            isPredictiveBackExitStart(
                currentState = EnterExitState.Visible,
                targetState = EnterExitState.PostExit,
                activeEntryId = "entry-other",
                entryId = "entry-detail",
            ),
        )
        assertFalse(
            isPredictiveBackExitStart(
                currentState = EnterExitState.Visible,
                targetState = EnterExitState.PostExit,
                activeEntryId = null,
                entryId = "entry-detail",
            ),
        )
    }

    @Test
    fun revealStartTriggersForUnderlayExceptWhenReturningFromPlayer() {
        assertTrue(
            isPredictiveBackRevealStart(
                currentState = EnterExitState.PreEnter,
                targetState = EnterExitState.Visible,
                activeEntryId = "entry-folder",
                activeRoute = Routes.FOLDER,
                entryId = "entry-library",
            ),
        )

        // Returning from player must stay pure translation without dark scrim
        assertFalse(
            isPredictiveBackRevealStart(
                currentState = EnterExitState.PreEnter,
                targetState = EnterExitState.Visible,
                activeEntryId = "entry-player",
                activeRoute = Routes.PLAYER,
                entryId = "entry-folder",
            ),
        )

        // Normal forward enter or button back: activeEntryId == entryId
        assertFalse(
            isPredictiveBackRevealStart(
                currentState = EnterExitState.PreEnter,
                targetState = EnterExitState.Visible,
                activeEntryId = "entry-library",
                activeRoute = Routes.LIBRARY,
                entryId = "entry-library",
            ),
        )

        assertFalse(
            isPredictiveBackRevealStart(
                currentState = EnterExitState.PreEnter,
                targetState = EnterExitState.Visible,
                activeEntryId = null,
                activeRoute = Routes.FOLDER,
                entryId = "entry-library",
            ),
        )
    }

    @Test
    fun resolvePredictiveFlagLatchesAcrossCommitAndClearsOnSettle() {
        // Start seeking
        assertTrue(resolvePredictiveFlag(isSeeking = true, isSettled = false, latched = false))
        // After commit (popBackStack updates activeEntryId so isSeeking becomes false),
        // keep true while exit/enter transition is still running
        assertTrue(resolvePredictiveFlag(isSeeking = false, isSettled = false, latched = true))
        // Once settled (canceled back to Visible or completed), clear latch
        assertFalse(resolvePredictiveFlag(isSeeking = false, isSettled = true, latched = true))
        assertFalse(resolvePredictiveFlag(isSeeking = false, isSettled = true, latched = false))
    }
}
