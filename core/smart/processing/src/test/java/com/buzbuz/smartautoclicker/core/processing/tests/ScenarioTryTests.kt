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

import com.buzbuz.smartautoclicker.core.base.identifier.Identifier
import com.buzbuz.smartautoclicker.core.domain.model.action.Action
import com.buzbuz.smartautoclicker.core.domain.model.action.Click
import com.buzbuz.smartautoclicker.core.domain.model.action.Pause
import com.buzbuz.smartautoclicker.core.domain.model.action.ToggleEvent
import com.buzbuz.smartautoclicker.core.domain.model.action.position.CoordinatesValue
import com.buzbuz.smartautoclicker.core.domain.model.action.position.Position
import com.buzbuz.smartautoclicker.core.domain.model.event.Event
import com.buzbuz.smartautoclicker.core.domain.model.event.EventExecutionFlow
import com.buzbuz.smartautoclicker.core.domain.model.scenario.Scenario
import com.buzbuz.smartautoclicker.core.processing.domain.trying.ImageEventTry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScenarioTryTests {

    private val scenario = Scenario(
        id = Identifier(databaseId = 10L),
        name = "Test Scenario",
        detectionQuality = 600,
    )

    private val clickAction = Click(
        id = Identifier(databaseId = 1L),
        eventId = Identifier(databaseId = 2L),
        priority = 0,
        pressDuration = 50L,
        position = Position.Coordinates(
            x = CoordinatesValue.Literal(10),
            y = CoordinatesValue.Literal(20),
        ),
    )

    private val pauseAction = Pause(
        id = Identifier(databaseId = 2L),
        eventId = Identifier(databaseId = 2L),
        name = "Pause",
        pauseDuration = 100L,
        priority = 1,
    )

    private val toggleEventAction = ToggleEvent(
        id = Identifier(databaseId = 3L),
        eventId = Identifier(databaseId = 2L),
        name = "Toggle",
        priority = 2,
        toggleAll = true,
        toggleAllType = ToggleEvent.ToggleType.DISABLE,
    )

    private fun testEvent(
        actions: List<Action> = listOf(clickAction, pauseAction, toggleEventAction),
        cooldownMs: Long = 0L,
    ) = Event(
        id = Identifier(databaseId = 2L),
        groupId = Identifier(databaseId = 99L),
        name = "Tried Event",
        priority = 0,
        actions = actions,
        conditions = emptyList(),
        enabledOnStart = false,
        executionFlow = EventExecutionFlow.BREAK_FRAME,
        cooldownMs = cooldownMs,
    )

    @Test
    fun `image event try defaults to dry run with empty actions`() {
        val tried = ImageEventTry(scenario = scenario, counters = emptyList(), event = testEvent(cooldownMs = 0L))
        val resultEvent = tried.eventGroups.single().events.single()

        assertTrue(resultEvent.enabledOnStart)
        assertEquals(Identifier(databaseId = 1L), resultEvent.groupId)
        assertTrue(resultEvent.actions.isEmpty())
        assertEquals(0L, resultEvent.cooldownMs)
    }

    @Test
    fun `image event try with dry run false keeps tryable actions and enforces minimum cooldown`() {
        val tried = ImageEventTry(
            scenario = scenario,
            counters = emptyList(),
            event = testEvent(cooldownMs = 100L),
            dryRun = false,
        )
        val resultEvent = tried.eventGroups.single().events.single()

        assertTrue(resultEvent.enabledOnStart)
        assertEquals(Identifier(databaseId = 1L), resultEvent.groupId)
        assertEquals(listOf<Action>(clickAction, pauseAction), resultEvent.actions)
        assertEquals(500L, resultEvent.cooldownMs)
    }

    @Test
    fun `image event try with dry run false preserves cooldown above minimum`() {
        val tried = ImageEventTry(
            scenario = scenario,
            counters = emptyList(),
            event = testEvent(cooldownMs = 1_200L),
            dryRun = false,
        )
        val resultEvent = tried.eventGroups.single().events.single()

        assertEquals(1_200L, resultEvent.cooldownMs)
        assertEquals(listOf<Action>(clickAction, pauseAction), resultEvent.actions)
    }
}
