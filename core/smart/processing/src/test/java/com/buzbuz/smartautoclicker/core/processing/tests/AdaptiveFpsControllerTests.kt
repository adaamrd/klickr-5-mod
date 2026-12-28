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

import com.buzbuz.smartautoclicker.core.processing.data.AdaptiveFpsController
import com.buzbuz.smartautoclicker.core.processing.data.FRAME_GENERATION_UNSET
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure unit tests for [AdaptiveFpsController]. */
class AdaptiveFpsControllerTests {

    @Test
    fun staysActiveUntilIdleThresholdThenDropsToIdleInterval() {
        val controller = AdaptiveFpsController(
            activeIntervalMs = 66L,
            idleFps = 3,
            idleAfterMs = 2_000L,
        )

        assertEquals(333L, controller.idleIntervalMs)
        assertEquals(66L, controller.onFrame(frameGenerationId = 1L, actionExecuted = false, nowMs = 1_000L, enabled = true))
        assertFalse(controller.isIdle)

        assertEquals(66L, controller.onFrame(frameGenerationId = 1L, actionExecuted = false, nowMs = 2_999L, enabled = true))
        assertFalse(controller.isIdle)

        assertEquals(333L, controller.onFrame(frameGenerationId = 1L, actionExecuted = false, nowMs = 3_000L, enabled = true))
        assertTrue(controller.isIdle)
    }

    @Test
    fun snapsBackImmediatelyOnNewFrameOrActionExecuted() {
        val controller = AdaptiveFpsController(
            activeIntervalMs = 50L,
            idleFps = 3,
            idleAfterMs = 2_000L,
        )

        controller.onFrame(frameGenerationId = 10L, actionExecuted = false, nowMs = 0L, enabled = true)
        assertEquals(333L, controller.onFrame(frameGenerationId = 10L, actionExecuted = false, nowMs = 2_000L, enabled = true))
        assertTrue(controller.isIdle)

        // New frame generation snaps immediately back to active
        assertEquals(50L, controller.onFrame(frameGenerationId = 11L, actionExecuted = false, nowMs = 2_100L, enabled = true))
        assertFalse(controller.isIdle)
        assertEquals(11L, controller.lastFrameGenerationId)
        assertEquals(2_100L, controller.lastActivityMs)

        // Reach idle again, then action execution snaps immediately back to active even on same frame
        assertEquals(333L, controller.onFrame(frameGenerationId = 11L, actionExecuted = false, nowMs = 4_100L, enabled = true))
        assertTrue(controller.isIdle)
        assertEquals(50L, controller.onFrame(frameGenerationId = 11L, actionExecuted = true, nowMs = 4_200L, enabled = true))
        assertFalse(controller.isIdle)
        assertEquals(4_200L, controller.lastActivityMs)
    }

    @Test
    fun disabledOrUnsetGenerationNeverEntersIdleAndDoesNotJumpOnReenable() {
        val controller = AdaptiveFpsController(
            activeIntervalMs = 66L,
            idleFps = 3,
            idleAfterMs = 2_000L,
        )

        // Disabled stays active even after long unchanged period
        controller.onFrame(frameGenerationId = 5L, actionExecuted = false, nowMs = 0L, enabled = false)
        assertEquals(66L, controller.onFrame(frameGenerationId = 5L, actionExecuted = false, nowMs = 10_000L, enabled = false))
        assertFalse(controller.isIdle)

        // Re-enabling starts fresh idle countdown from 10_000L
        assertEquals(66L, controller.onFrame(frameGenerationId = 5L, actionExecuted = false, nowMs = 10_000L, enabled = true))
        assertFalse(controller.isIdle)
        assertEquals(66L, controller.onFrame(frameGenerationId = 5L, actionExecuted = false, nowMs = 11_999L, enabled = true))
        assertEquals(333L, controller.onFrame(frameGenerationId = 5L, actionExecuted = false, nowMs = 12_000L, enabled = true))
        assertTrue(controller.isIdle)

        // Disabling mid-idle immediately returns active interval
        assertEquals(66L, controller.onFrame(frameGenerationId = 5L, actionExecuted = false, nowMs = 12_500L, enabled = false))
        assertFalse(controller.isIdle)

        // Unset frame generation never idles
        controller.reset()
        controller.onFrame(frameGenerationId = FRAME_GENERATION_UNSET, actionExecuted = false, nowMs = 0L, enabled = true)
        assertEquals(66L, controller.onFrame(frameGenerationId = FRAME_GENERATION_UNSET, actionExecuted = false, nowMs = 5_000L, enabled = true))
        assertFalse(controller.isIdle)
    }

    @Test
    fun idleIntervalNeverSpeedsUpSlowerActiveInterval() {
        val controller = AdaptiveFpsController(
            activeIntervalMs = 500L,
            idleFps = 3,
            idleAfterMs = 2_000L,
        )

        controller.onFrame(frameGenerationId = 1L, actionExecuted = false, nowMs = 0L, enabled = true)
        assertEquals(500L, controller.onFrame(frameGenerationId = 1L, actionExecuted = false, nowMs = 2_000L, enabled = true))
        assertTrue(controller.isIdle)
    }

    @Test
    fun resetClearsTrackedStateAndHandlesBackwardsClockSafely() {
        val controller = AdaptiveFpsController(
            activeIntervalMs = 66L,
            idleFps = 3,
            idleAfterMs = 2_000L,
        )

        controller.onFrame(frameGenerationId = 3L, actionExecuted = false, nowMs = 5_000L, enabled = true)
        assertEquals(66L, controller.onFrame(frameGenerationId = 3L, actionExecuted = false, nowMs = 4_000L, enabled = true))
        assertFalse(controller.isIdle)
        assertEquals(4_000L, controller.lastActivityMs)

        assertEquals(333L, controller.onFrame(frameGenerationId = 3L, actionExecuted = false, nowMs = 6_000L, enabled = true))
        assertTrue(controller.isIdle)

        controller.reset()
        assertFalse(controller.isIdle)
        assertEquals(FRAME_GENERATION_UNSET, controller.lastFrameGenerationId)
        assertEquals(0L, controller.lastActivityMs)
        assertEquals(66L, controller.onFrame(frameGenerationId = 3L, actionExecuted = false, nowMs = 7_000L, enabled = true))
    }
}
