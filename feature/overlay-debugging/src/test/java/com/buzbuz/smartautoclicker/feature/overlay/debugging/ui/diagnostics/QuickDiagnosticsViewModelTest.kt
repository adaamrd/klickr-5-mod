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
package com.buzbuz.smartautoclicker.feature.overlay.debugging.ui.diagnostics

import com.buzbuz.smartautoclicker.core.processing.domain.SmartProcessingRepository
import com.buzbuz.smartautoclicker.core.processing.domain.model.DetectionState
import com.buzbuz.smartautoclicker.core.processing.domain.model.DiagnosticLogEntry
import com.buzbuz.smartautoclicker.core.processing.domain.model.LastRunSummary
import com.buzbuz.smartautoclicker.core.processing.domain.model.LiveEventGroupState
import com.buzbuz.smartautoclicker.core.processing.domain.model.StopReason
import com.buzbuz.smartautoclicker.core.processing.domain.model.MAX_DIAGNOSTIC_LOG_ENTRIES
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickDiagnosticsViewModelTest {

    private val mockProcessingRepository: SmartProcessingRepository = mockk(relaxed = true)

    private val detectionState = MutableStateFlow(DetectionState.INACTIVE)
    private val currentFps = MutableStateFlow(0f)
    private val activeEventGroups = MutableStateFlow<List<LiveEventGroupState>>(emptyList())
    private val diagnosticLog = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    private val lastRunSummary = MutableStateFlow<LastRunSummary?>(null)

    private lateinit var viewModel: QuickDiagnosticsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())

        every { mockProcessingRepository.detectionState } returns detectionState
        every { mockProcessingRepository.currentFps } returns currentFps
        every { mockProcessingRepository.activeEventGroups } returns activeEventGroups
        every { mockProcessingRepository.diagnosticLog } returns diagnosticLog
        every { mockProcessingRepository.lastRunSummary } returns lastRunSummary

        viewModel = QuickDiagnosticsViewModel(mockProcessingRepository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state is empty and on groups tab`() = runTest {
        collectUiState()

        val state = viewModel.uiState.value
        assertFalse(state.isDetecting)
        assertEquals(0f, state.currentFps, 0.001f)
        assertEquals("0.0", state.formattedFps)
        assertTrue(state.eventGroups.isEmpty())
        assertTrue(state.diagnosticEntries.isEmpty())
        assertEquals(QuickDiagnosticsTab.GROUPS, state.selectedTab)
    }

    @Test
    fun `detection state maps only DETECTING to isDetecting`() = runTest {
        collectUiState()

        detectionState.value = DetectionState.RECORDING
        assertFalse(viewModel.uiState.value.isDetecting)

        detectionState.value = DetectionState.DETECTING
        assertTrue(viewModel.uiState.value.isDetecting)

        detectionState.value = DetectionState.INACTIVE
        assertFalse(viewModel.uiState.value.isDetecting)
    }

    @Test
    fun `active event groups propagate and toggle delegates to repository`() = runTest {
        collectUiState()

        val initialGroups = listOf(
            LiveEventGroupState(id = 10L, name = "Match Loop", eventCount = 4, isEnabled = true),
            LiveEventGroupState(id = 20L, name = "Popups", eventCount = 2, isEnabled = false),
        )
        activeEventGroups.value = initialGroups
        assertEquals(initialGroups, viewModel.uiState.value.eventGroups)

        viewModel.setEventGroupEnabled(groupId = 10L, enabled = false)
        viewModel.setEventGroupEnabled(groupId = 20L, enabled = true)

        verify(exactly = 1) { mockProcessingRepository.setEventGroupEnabled(10L, false) }
        verify(exactly = 1) { mockProcessingRepository.setEventGroupEnabled(20L, true) }

        val updatedGroups = listOf(
            LiveEventGroupState(id = 10L, name = "Match Loop", eventCount = 4, isEnabled = false),
            LiveEventGroupState(id = 20L, name = "Popups", eventCount = 2, isEnabled = true),
        )
        activeEventGroups.value = updatedGroups
        assertEquals(updatedGroups, viewModel.uiState.value.eventGroups)
    }

    @Test
    fun `diagnostic log entries propagate with fields intact and clear delegates`() = runTest {
        collectUiState()

        val matchEntry = DiagnosticLogEntry(
            timestampMs = 2_000L,
            frameNumber = 50L,
            eventName = "Click Continue",
            fulfilled = true,
            durationMs = 12L,
            topConditionName = "Continue button",
            confidence = 0.924,
            threshold = 15,
        )
        val missEntry = DiagnosticLogEntry(
            timestampMs = 1_900L,
            frameNumber = 49L,
            eventName = "Skip Replay",
            fulfilled = false,
            durationMs = 8L,
            topConditionName = "Skip icon",
            confidence = 0.712,
            threshold = 15,
            note = "Below threshold",
        )
        diagnosticLog.value = listOf(matchEntry, missEntry)

        val entries = viewModel.uiState.value.diagnosticEntries
        assertEquals(2, entries.size)
        assertEquals(matchEntry, entries[0])
        assertEquals(missEntry, entries[1])
        assertEquals("92.4% / 85%", formatConfidenceVsThreshold(entries[0].confidence, entries[0].threshold))
        assertEquals("12ms", formatEntryDurationMs(entries[0].durationMs))

        viewModel.clearLog()
        verify(exactly = 1) { mockProcessingRepository.clearDiagnosticLog() }

        diagnosticLog.value = emptyList()
        assertTrue(viewModel.uiState.value.diagnosticEntries.isEmpty())
    }

    @Test
    fun `diagnostic log is bounded to MAX_DIAGNOSTIC_LOG_ENTRIES`() = runTest {
        collectUiState()

        val oversized = (1..40).map { index ->
            DiagnosticLogEntry(
                timestampMs = index * 100L,
                frameNumber = index.toLong(),
                eventName = "Event $index",
                fulfilled = index % 2 == 0,
                durationMs = index.toLong(),
            )
        }
        diagnosticLog.value = oversized

        val entries = viewModel.uiState.value.diagnosticEntries
        assertEquals(MAX_DIAGNOSTIC_LOG_ENTRIES, entries.size)
        assertEquals("Event 1", entries.first().eventName)
        assertEquals("Event 30", entries.last().eventName)
    }

    @Test
    fun `tab switching and fps updates preserve state`() = runTest {
        collectUiState()

        currentFps.value = 24.56f
        detectionState.value = DetectionState.DETECTING
        activeEventGroups.value = listOf(
            LiveEventGroupState(id = 1L, name = "Core", eventCount = 3, isEnabled = true),
        )

        viewModel.selectTab(QuickDiagnosticsTab.LOG)
        val logTabState = viewModel.uiState.value
        assertEquals(QuickDiagnosticsTab.LOG, logTabState.selectedTab)
        assertEquals(24.56f, logTabState.currentFps, 0.001f)
        assertEquals("24.6", logTabState.formattedFps)
        assertTrue(logTabState.isDetecting)
        assertEquals(1, logTabState.eventGroups.size)

        viewModel.selectTab(QuickDiagnosticsTab.GROUPS)
        assertEquals(QuickDiagnosticsTab.GROUPS, viewModel.uiState.value.selectedTab)
    }

    @Test
    fun `formatters handle normal and edge values`() {
        assertEquals("0.0", formatDiagnosticsFps(0f))
        assertEquals("0.0", formatDiagnosticsFps(-5f))
        assertEquals("0.0", formatDiagnosticsFps(Float.NaN))
        assertEquals("0.0", formatDiagnosticsFps(Float.POSITIVE_INFINITY))
        assertEquals("18.5", formatDiagnosticsFps(18.5f))

        assertEquals("92.4% / 85%", formatConfidenceVsThreshold(confidence = 0.924, threshold = 15))
        assertEquals("0.0% / 100%", formatConfidenceVsThreshold(confidence = 0.0, threshold = 0))
        assertEquals("100.0% / 100%", formatConfidenceVsThreshold(confidence = 1.2, threshold = -10))
        assertEquals("0.0% / 0%", formatConfidenceVsThreshold(confidence = Double.NaN, threshold = 120))

        assertEquals("12ms", formatEntryDurationMs(12L))
        assertEquals("0ms", formatEntryDurationMs(-3L))
    }

    @Test
    fun `last run summary propagates to ui state`() = runTest {
        collectUiState()

        val summary = LastRunSummary(
            scenarioName = "1-Buy Loaisa",
            stopReason = StopReason.NETWORK_LOST,
            counters = mapOf("bought" to 85.0),
            durationMs = 90_000L,
            timestampMs = 5_000L,
        )
        lastRunSummary.value = summary

        assertEquals(summary, viewModel.uiState.value.lastRunSummary)
    }

    private fun TestScope.collectUiState() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
    }
}
