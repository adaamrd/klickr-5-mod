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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.buzbuz.smartautoclicker.core.common.overlays.di.OverlayViewModel
import com.buzbuz.smartautoclicker.core.processing.domain.SmartProcessingRepository
import com.buzbuz.smartautoclicker.core.processing.domain.model.DetectionState
import com.buzbuz.smartautoclicker.core.processing.domain.model.MAX_DIAGNOSTIC_LOG_ENTRIES
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** ViewModel for [QuickDiagnosticsScreen] exposing live event group toggles and the 30-entry log. */
@OverlayViewModel
class QuickDiagnosticsViewModel @Inject constructor(
    private val smartProcessingRepository: SmartProcessingRepository,
) : ViewModel() {

    private val selectedTab = MutableStateFlow(QuickDiagnosticsTab.GROUPS)

    val uiState: StateFlow<QuickDiagnosticsUiState> = combine(
        smartProcessingRepository.detectionState,
        smartProcessingRepository.currentFps,
        smartProcessingRepository.activeEventGroups,
        smartProcessingRepository.diagnosticLog,
        selectedTab,
    ) { detectionState, currentFps, eventGroups, diagnosticEntries, tab ->
        QuickDiagnosticsUiState(
            isDetecting = detectionState == DetectionState.DETECTING,
            currentFps = currentFps,
            eventGroups = eventGroups,
            diagnosticEntries = diagnosticEntries.take(MAX_DIAGNOSTIC_LOG_ENTRIES),
            selectedTab = tab,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = QuickDiagnosticsUiState(),
    )

    fun setEventGroupEnabled(groupId: Long, enabled: Boolean) {
        smartProcessingRepository.setEventGroupEnabled(groupId, enabled)
    }

    fun clearLog() {
        smartProcessingRepository.clearDiagnosticLog()
    }

    fun selectTab(tab: QuickDiagnosticsTab) {
        selectedTab.value = tab
    }
}
