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
package com.buzbuz.smartautoclicker.feature.launcher.ui.scenarios.list.model

import android.app.Application
import android.graphics.Point
import android.os.Build

import com.buzbuz.smartautoclicker.core.base.identifier.Identifier
import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbAction
import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbGestureFinger
import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbGestureFingerMotion
import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbScenario

import io.mockk.mockk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q], application = Application::class)
class ScenarioMetadataTest {

    @Test
    fun `scenarioMetadataKey isolates smart and dumb ids`() {
        assertEquals("smart/1", scenarioMetadataKey(isSmart = true, databaseId = 1))
        assertEquals("dumb/1", scenarioMetadataKey(isSmart = false, databaseId = 1))
    }

    @Test
    fun `parseScenarioTags trims deduplicates and drops blank entries`() {
        assertEquals(
            listOf("eFootball", "Daily", "Farm"),
            parseScenarioTags("  eFootball , , Daily , eFootball ,  Farm  ,   "),
        )
        assertEquals(emptyList<String>(), parseScenarioTags(" , ,  "))
    }

    @Test
    fun `computeDumbScenarioDurationMs returns null when actions are empty`() {
        val scenario = dumbScenario(actions = emptyList(), repeatCount = 5, isRepeatInfinite = false)

        assertNull(computeDumbScenarioDurationMs(scenario))
    }

    @Test
    fun `computeDumbScenarioDurationMs sums clicks gestures pauses and repeats`() {
        val click = DumbAction.DumbClick(
            id = Identifier(databaseId = 1),
            scenarioId = Identifier(databaseId = 10),
            name = "Click",
            repeatCount = 2,
            isRepeatInfinite = false,
            repeatDelayMs = 400L,
            position = mockk<Point>(),
            pressDurationMs = 100L,
        ) // 2 * (100 + 400) = 1000ms
        val gesture = DumbAction.DumbGesture(
            id = Identifier(databaseId = 2),
            scenarioId = Identifier(databaseId = 10),
            name = "Swipe",
            repeatCount = 1,
            isRepeatInfinite = false,
            repeatDelayMs = 200L,
            fingers = listOf(
                DumbGestureFinger(
                    id = Identifier(databaseId = 1),
                    startTimeMs = 100L,
                    motions = listOf(
                        DumbGestureFingerMotion.Press(Identifier(databaseId = 1), mockk<Point>()),
                        DumbGestureFingerMotion.Move(Identifier(databaseId = 2), mockk<Point>(), durationMs = 300L),
                        DumbGestureFingerMotion.Release(Identifier(databaseId = 3)),
                    ),
                )
            ),
        ) // 1 * ((100 + 300) + 200) = 600ms
        val pause = DumbAction.DumbPause(
            id = Identifier(databaseId = 3),
            scenarioId = Identifier(databaseId = 10),
            name = "Pause",
            pauseDurationMs = 400L,
        ) // 400ms
        // Single cycle = 2000ms; repeatCount 3 = 6000ms
        val scenario = dumbScenario(
            actions = listOf(click, gesture, pause),
            repeatCount = 3,
            isRepeatInfinite = false,
        )

        assertEquals(6_000L, computeDumbScenarioDurationMs(scenario))
    }

    @Test
    fun `computeDumbScenarioDurationMs caps by maxDurationMin when finite`() {
        val pause = DumbAction.DumbPause(
            id = Identifier(databaseId = 1),
            scenarioId = Identifier(databaseId = 10),
            name = "Long pause",
            pauseDurationMs = 120_000L,
        )
        val capped = dumbScenario(
            actions = listOf(pause),
            repeatCount = 10,
            isRepeatInfinite = false,
            maxDurationMin = 5,
            isDurationInfinite = false,
        )
        val infiniteRepeatCapped = dumbScenario(
            actions = listOf(pause),
            repeatCount = 1,
            isRepeatInfinite = true,
            maxDurationMin = 8,
            isDurationInfinite = false,
        )
        val unbounded = dumbScenario(
            actions = listOf(pause),
            repeatCount = 1,
            isRepeatInfinite = true,
            maxDurationMin = 8,
            isDurationInfinite = true,
        )

        assertEquals(300_000L, computeDumbScenarioDurationMs(capped))
        assertEquals(480_000L, computeDumbScenarioDurationMs(infiniteRepeatCapped))
        assertNull(computeDumbScenarioDurationMs(unbounded))
    }

    @Test
    fun `computeDumbScenarioDurationMs handles infinite action repeat`() {
        val infiniteClick = DumbAction.DumbClick(
            id = Identifier(databaseId = 1),
            scenarioId = Identifier(databaseId = 10),
            name = "Click",
            repeatCount = 1,
            isRepeatInfinite = true,
            repeatDelayMs = 100L,
            position = mockk<Point>(),
            pressDurationMs = 50L,
        )
        val unbounded = dumbScenario(actions = listOf(infiniteClick), repeatCount = 1, isRepeatInfinite = false)
        val capped = dumbScenario(
            actions = listOf(infiniteClick),
            repeatCount = 1,
            isRepeatInfinite = false,
            maxDurationMin = 3,
            isDurationInfinite = false,
        )

        assertNull(computeDumbScenarioDurationMs(unbounded))
        assertEquals(180_000L, computeDumbScenarioDurationMs(capped))
    }

    @Test
    fun `computeDumbScenarioDurationMs avoids overflow`() {
        val hugePause = DumbAction.DumbPause(
            id = Identifier(databaseId = 1),
            scenarioId = Identifier(databaseId = 10),
            name = "Huge",
            pauseDurationMs = Long.MAX_VALUE / 2,
        )
        val scenario = dumbScenario(
            actions = listOf(hugePause),
            repeatCount = 10,
            isRepeatInfinite = false,
        )

        assertEquals(Long.MAX_VALUE, computeDumbScenarioDurationMs(scenario))
    }

    @Test
    fun `formatScenarioDuration and dumbDurationLabel format units cleanly`() {
        assertEquals("450ms", formatScenarioDuration(450L))
        assertEquals("1.5s", formatScenarioDuration(1_500L))
        assertEquals("12s", formatScenarioDuration(12_000L))
        assertEquals("2m", formatScenarioDuration(120_000L))
        assertEquals("2m 30s", formatScenarioDuration(150_000L))
        assertEquals("1h", formatScenarioDuration(3_600_000L))
        assertEquals("1h 5m", formatScenarioDuration(3_900_000L))
        assertEquals("~12s", dumbDurationLabel(12_000L, maxDurationMin = 5))
        assertEquals("≤ 5m", dumbDurationLabel(300_000L, maxDurationMin = 5))
    }

    private fun dumbScenario(
        actions: List<DumbAction>,
        repeatCount: Int,
        isRepeatInfinite: Boolean,
        maxDurationMin: Int = 10,
        isDurationInfinite: Boolean = true,
    ): DumbScenario =
        DumbScenario(
            id = Identifier(databaseId = 10),
            name = "Test",
            dumbActions = actions,
            repeatCount = repeatCount,
            isRepeatInfinite = isRepeatInfinite,
            maxDurationMin = maxDurationMin,
            isDurationInfinite = isDurationInfinite,
            randomize = false,
        )
}
