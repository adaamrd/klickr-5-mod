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

import androidx.compose.runtime.Immutable
import com.buzbuz.smartautoclicker.core.processing.domain.model.DiagnosticLogEntry
import com.buzbuz.smartautoclicker.core.processing.domain.model.LastRunSummary
import com.buzbuz.smartautoclicker.core.processing.domain.model.LiveEventGroupState
import java.util.Locale

/** Tabs shown inside [QuickDiagnosticsDialog]. */
enum class QuickDiagnosticsTab {
    GROUPS,
    LOG,
}

/** UI state for the live Quick Diagnostics overlay dialog. */
@Immutable
data class QuickDiagnosticsUiState(
    val isDetecting: Boolean = false,
    val currentFps: Float = 0f,
    val eventGroups: List<LiveEventGroupState> = emptyList(),
    val diagnosticEntries: List<DiagnosticLogEntry> = emptyList(),
    val lastRunSummary: LastRunSummary? = null,
    val selectedTab: QuickDiagnosticsTab = QuickDiagnosticsTab.GROUPS,
) {
    val formattedFps: String
        get() = formatDiagnosticsFps(currentFps)
}

internal fun formatDiagnosticsFps(fps: Float): String {
    val safeFps = if (fps.isFinite() && fps > 0f) fps else 0f
    return String.format(Locale.US, "%.1f", safeFps)
}

/**
 * Formats a screen condition's confidence (`0.0..1.0` from native detection) and allowed difference
 * threshold (`0..100`, where minimum confidence is `100 - threshold`) as e.g. `92.4% / 85%`.
 */
internal fun formatConfidenceVsThreshold(confidence: Double, threshold: Int): String {
    val confidencePercent = (confidence.takeIf { it.isFinite() } ?: 0.0)
        .times(100.0)
        .coerceIn(0.0, 100.0)
    val requiredPercent = (100 - threshold).coerceIn(0, 100)
    return String.format(Locale.US, "%.1f%% / %d%%", confidencePercent, requiredPercent)
}

internal fun formatEntryDurationMs(durationMs: Long): String =
    "${durationMs.coerceAtLeast(0L)}ms"
