/*
 * Copyright (C) 2026 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package com.buzbuz.smartautoclicker.core.processing.tests

import com.buzbuz.smartautoclicker.core.processing.data.FRAME_GENERATION_UNSET
import com.buzbuz.smartautoclicker.core.processing.data.FrameDirtyTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure unit tests for [FrameDirtyTracker]. */
class FrameDirtyTrackerTests {

    @Test
    fun runsBeforeFirstEvaluationAndOnNewOrUnsetFrameGeneration() {
        val tracker = FrameDirtyTracker()

        assertTrue(
            tracker.shouldRunDetection(
                frameGenerationId = 0L,
                nowMs = 100L,
                timersOrCooldownsPending = false,
                stateChangedSinceLastPass = false,
                heldPointerActive = false,
                userTouchGraceActive = false,
            ),
        )

        tracker.markEvaluated(frameGenerationId = 1L, nowMs = 100L)
        assertEquals(1L, tracker.lastEvaluatedFrameGenerationId)
        assertEquals(100L, tracker.lastEvaluatedMs)

        // Same generation with no flags skips detection
        assertFalse(
            tracker.shouldRunDetection(
                frameGenerationId = 1L,
                nowMs = 166L,
                timersOrCooldownsPending = false,
                stateChangedSinceLastPass = false,
                heldPointerActive = false,
                userTouchGraceActive = false,
            ),
        )

        // New generation triggers detection
        assertTrue(
            tracker.shouldRunDetection(
                frameGenerationId = 2L,
                nowMs = 232L,
                timersOrCooldownsPending = false,
                stateChangedSinceLastPass = false,
                heldPointerActive = false,
                userTouchGraceActive = false,
            ),
        )

        // Unset generation never skips detection
        tracker.markEvaluated(frameGenerationId = FRAME_GENERATION_UNSET, nowMs = 300L)
        assertTrue(
            tracker.shouldRunDetection(
                frameGenerationId = FRAME_GENERATION_UNSET,
                nowMs = 366L,
                timersOrCooldownsPending = false,
                stateChangedSinceLastPass = false,
                heldPointerActive = false,
                userTouchGraceActive = false,
            ),
        )
    }

    @Test
    fun runsWhenAnyBypassFlagIsTrue() {
        val tracker = FrameDirtyTracker()
        tracker.markEvaluated(frameGenerationId = 5L, nowMs = 1_000L)

        assertTrue(tracker.shouldRunDetection(5L, 1_100L, timersOrCooldownsPending = true, false, false, false))
        assertTrue(tracker.shouldRunDetection(5L, 1_100L, false, stateChangedSinceLastPass = true, false, false))
        assertTrue(tracker.shouldRunDetection(5L, 1_100L, false, false, heldPointerActive = true, false))
        assertTrue(tracker.shouldRunDetection(5L, 1_100L, false, false, false, userTouchGraceActive = true))
        assertTrue(tracker.shouldRunDetection(5L, 1_100L, false, false, false, false, forceEvaluate = true))

        assertFalse(tracker.shouldRunDetection(5L, 1_100L, false, false, false, false))
    }

    @Test
    fun markStateDirtyForcesSingleEvaluationAndResetClearsState() {
        val tracker = FrameDirtyTracker()
        tracker.markEvaluated(frameGenerationId = 7L, nowMs = 500L)
        assertFalse(tracker.shouldRunDetection(7L, 550L, false, false, false, false))

        tracker.markStateDirty()
        assertTrue(tracker.shouldRunDetection(7L, 600L, false, false, false, false))

        tracker.markEvaluated(frameGenerationId = 7L, nowMs = 600L)
        assertFalse(tracker.shouldRunDetection(7L, 650L, false, false, false, false))

        tracker.reset()
        assertEquals(FRAME_GENERATION_UNSET, tracker.lastEvaluatedFrameGenerationId)
        assertEquals(0L, tracker.lastEvaluatedMs)
        assertTrue(tracker.shouldRunDetection(7L, 700L, false, false, false, false))
    }
}
