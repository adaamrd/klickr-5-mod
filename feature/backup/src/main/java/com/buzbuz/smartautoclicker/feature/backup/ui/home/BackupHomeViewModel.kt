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
package com.buzbuz.smartautoclicker.feature.backup.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.buzbuz.smartautoclicker.core.common.backup.BackupRepository
import com.buzbuz.smartautoclicker.core.common.backup.model.ScenarioKey
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.feature.backup.domain.GetExportableScenariosUseCase

import dagger.hilt.android.lifecycle.HiltViewModel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

import javax.inject.Inject

/** Supplies last-backup metadata and read-only total estimated export size for [BackupHomeScreen]. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BackupHomeViewModel @Inject constructor(
    getExportableScenarios: GetExportableScenariosUseCase,
    private val backupRepository: BackupRepository,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    private sealed interface ExportSizeEstimateState {
        data object Calculating : ExportSizeEstimateState
        data class Ready(val bytes: Long) : ExportSizeEstimateState
        data object Unavailable : ExportSizeEstimateState
    }

    private val exportSizeEstimate: StateFlow<ExportSizeEstimateState> = getExportableScenarios()
        .map { exportable -> exportable.scenarios.map { it.key } }
        .distinctUntilChanged()
        .mapLatest { keys ->
            if (keys.isEmpty()) {
                ExportSizeEstimateState.Ready(0L)
            } else {
                try {
                    val bytes = backupRepository.estimateExportSize(
                        dumbScenarioIds = keys.idsOf(ScenarioKey.Type.DUMB),
                        smartScenarioIds = keys.idsOf(ScenarioKey.Type.SMART),
                    ).coerceAtLeast(0L)
                    ExportSizeEstimateState.Ready(bytes)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    ExportSizeEstimateState.Unavailable
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ExportSizeEstimateState.Calculating,
        )

    val uiState: StateFlow<BackupHomeUiState> = combine(
        settingsRepository.lastBackupTimestampMsFlow,
        settingsRepository.lastBackupSizeBytesFlow,
        exportSizeEstimate,
    ) { timestampMs, sizeBytes, estimate ->
        val safeTimestampMs = timestampMs.coerceAtLeast(0L)
        val safeSizeBytes = sizeBytes.coerceAtLeast(0L)
        BackupHomeUiState(
            lastBackupTimestampMs = safeTimestampMs,
            lastBackupSizeBytes = safeSizeBytes,
            formattedLastBackupTime = if (safeTimestampMs > 0L) formatBackupTimestamp(safeTimestampMs) else null,
            formattedLastBackupSize =
                if (safeTimestampMs > 0L && safeSizeBytes > 0L) formatBackupSize(safeSizeBytes) else null,
            estimatedExportSizeBytes = (estimate as? ExportSizeEstimateState.Ready)?.bytes,
            isEstimatingExportSize = estimate is ExportSizeEstimateState.Calculating,
            formattedEstimatedExportSize =
                (estimate as? ExportSizeEstimateState.Ready)?.let { formatBackupSize(it.bytes) },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BackupHomeUiState(),
    )
}

private fun Collection<ScenarioKey>.idsOf(type: ScenarioKey.Type): List<Long> =
    filter { it.type == type }.map { it.id }

internal fun formatBackupSize(sizeBytes: Long, locale: Locale = Locale.getDefault()): String {
    val safeBytes = sizeBytes.coerceAtLeast(0L)
    if (safeBytes < 1_000L) return "$safeBytes B"

    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = safeBytes / 1_000.0
    var unitIndex = 0
    while (value >= 999.5 && unitIndex < units.lastIndex) {
        value /= 1_000.0
        unitIndex++
    }
    val pattern = if (value < 10.0) "%.1f %s" else "%.0f %s"
    return String.format(locale, pattern, value, units[unitIndex])
}

internal fun formatBackupTimestamp(
    timestampMs: Long,
    locale: Locale = Locale.getDefault(),
    timeZone: TimeZone = TimeZone.getDefault(),
): String {
    val formatter = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
    formatter.timeZone = timeZone
    return formatter.format(Date(timestampMs))
}
