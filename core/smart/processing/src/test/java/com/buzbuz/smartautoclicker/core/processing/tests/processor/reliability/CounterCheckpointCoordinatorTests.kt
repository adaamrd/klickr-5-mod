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
package com.buzbuz.smartautoclicker.core.processing.tests.processor.reliability

import com.buzbuz.smartautoclicker.core.domain.model.counter.Counter
import com.buzbuz.smartautoclicker.core.base.identifier.Identifier
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.CounterCheckpointCoordinator
import com.buzbuz.smartautoclicker.core.processing.data.processor.state.CountersState
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository

import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as mockWhen
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

/** Unit tests for [CounterCheckpointCoordinator] and [CountersState] persistence hooks. */
class CounterCheckpointCoordinatorTests {

    private companion object {
        const val SCENARIO_ID = 42L
    }

    private lateinit var mockSettingsRepository: SettingsRepository
    private lateinit var coordinator: CounterCheckpointCoordinator

    @Before
    fun setUp() {
        mockSettingsRepository = mock(SettingsRepository::class.java)
        coordinator = CounterCheckpointCoordinator(SCENARIO_ID, mockSettingsRepository)
    }

    @Test
    fun noPersistentNames_neverReadsOrWritesCheckpoints() = runTest {
        mockWhen(mockSettingsRepository.getPersistentCounterNames(SCENARIO_ID)).thenReturn(emptySet())

        val initial = coordinator.loadInitialValues()
        assertTrue(initial.isEmpty())

        coordinator.onCounterChanged("pulls", 10.0)
        coordinator.flushIfDirty()
        coordinator.forceSave()

        verify(mockSettingsRepository, never()).getCounterCheckpoints(any())
        verify(mockSettingsRepository, never()).saveCounterCheckpoints(any(), any())
    }

    @Test
    fun loadInitialValues_filtersToPersistentNamesAndClearsDirtyFlag() = runTest {
        mockWhen(mockSettingsRepository.getPersistentCounterNames(SCENARIO_ID))
            .thenReturn(setOf("pulls", "wins"))
        mockWhen(mockSettingsRepository.getCounterCheckpoints(SCENARIO_ID))
            .thenReturn(mapOf("pulls" to 142.0, "ephemeral" to 99.0))

        val initial = coordinator.loadInitialValues()
        assertEquals(mapOf("pulls" to 142.0), initial)

        // Setting identical loaded value or non-persistent counter keeps coordinator clean
        coordinator.onCounterChanged("pulls", 142.0)
        coordinator.onCounterChanged("ephemeral", 5.0)
        coordinator.flushIfDirty()

        verify(mockSettingsRepository, never()).saveCounterCheckpoints(any(), any())
    }

    @Test
    fun onCounterChanged_dirtyTracksAndFlushesOnlyOncePerChange() = runTest {
        mockWhen(mockSettingsRepository.getPersistentCounterNames(SCENARIO_ID))
            .thenReturn(setOf("pulls", "wins"))
        mockWhen(mockSettingsRepository.getCounterCheckpoints(SCENARIO_ID))
            .thenReturn(mapOf("pulls" to 142.0))

        coordinator.loadInitialValues()
        coordinator.onCounterChanged("pulls", 143.0)
        coordinator.onCounterChanged("wins", 7.0)

        coordinator.flushIfDirty()
        verify(mockSettingsRepository, times(1)).saveCounterCheckpoints(
            SCENARIO_ID,
            mapOf("pulls" to 143.0, "wins" to 7.0),
        )

        // Second flush without changes does not write again
        coordinator.flushIfDirty()
        verify(mockSettingsRepository, times(1)).saveCounterCheckpoints(any(), any())
    }

    @Test
    fun forceSave_savesLoadedOrUpdatedSnapshotWhenPersistentNamesExist() = runTest {
        mockWhen(mockSettingsRepository.getPersistentCounterNames(SCENARIO_ID))
            .thenReturn(setOf("pulls"))
        mockWhen(mockSettingsRepository.getCounterCheckpoints(SCENARIO_ID))
            .thenReturn(mapOf("pulls" to 142.0))

        coordinator.loadInitialValues()
        coordinator.forceSave()

        verify(mockSettingsRepository, times(1)).saveCounterCheckpoints(
            SCENARIO_ID,
            mapOf("pulls" to 142.0),
        )
    }

    @Test
    fun flushFailure_preservesDirtyFlagForRetry() = runTest {
        mockWhen(mockSettingsRepository.getPersistentCounterNames(SCENARIO_ID))
            .thenReturn(setOf("pulls"))
        mockWhen(mockSettingsRepository.getCounterCheckpoints(SCENARIO_ID))
            .thenReturn(emptyMap())
        var attempts = 0
        mockWhen(mockSettingsRepository.saveCounterCheckpoints(SCENARIO_ID, mapOf("pulls" to 5.0)))
            .thenAnswer {
                attempts++
                if (attempts == 1) throw RuntimeException("disk error")
                Unit
            }

        coordinator.loadInitialValues()
        coordinator.onCounterChanged("pulls", 5.0)

        val failed = runCatching { coordinator.flushIfDirty() }.isFailure
        assertTrue(failed)

        coordinator.flushIfDirty()
        verify(mockSettingsRepository, times(2)).saveCounterCheckpoints(SCENARIO_ID, mapOf("pulls" to 5.0))
    }

    @Test
    fun resetCheckpoints_clearsMemoryAndRepository() = runTest {
        mockWhen(mockSettingsRepository.getPersistentCounterNames(SCENARIO_ID))
            .thenReturn(setOf("pulls"))
        mockWhen(mockSettingsRepository.getCounterCheckpoints(SCENARIO_ID))
            .thenReturn(mapOf("pulls" to 142.0))

        coordinator.loadInitialValues()
        coordinator.onCounterChanged("pulls", 143.0)
        coordinator.resetCheckpoints()

        verify(mockSettingsRepository, times(1)).clearCounterCheckpoints(SCENARIO_ID)
        coordinator.flushIfDirty()
        coordinator.forceSave()
        verify(mockSettingsRepository, never()).saveCounterCheckpoints(any(), any())
    }

    @Test
    fun countersState_seedsInitialValuesAndInvokesCallbackOnlyOnSet() {
        val updates = mutableListOf<Pair<String, Double>>()
        val counters = listOf(
            Counter(counterName = "pulls", defaultValue = 0.0, scenarioId = Identifier(databaseId = SCENARIO_ID)),
            Counter(counterName = "other", defaultValue = 10.0, scenarioId = Identifier(databaseId = SCENARIO_ID)),
        )
        val state = CountersState(
            counters = counters,
            listener = null,
            initialValues = mapOf("pulls" to 142.0, "unknown" to 99.0),
            onCounterChanged = { name, value -> updates.add(name to value) },
        )

        assertEquals(142.0, state.getCounterValue("pulls"))
        assertEquals(10.0, state.getCounterValue("other"))
        assertEquals(null, state.getCounterValue("unknown"))
        assertTrue(updates.isEmpty())

        state.setCounterValue("pulls", 143.0)
        state.setCounterValue("unknown", 5.0)
        assertEquals(listOf("pulls" to 143.0), updates)
    }
}
