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
package com.buzbuz.smartautoclicker.core.processing.domain.model

import java.math.BigDecimal

/** Maximum number of entries kept in the live diagnostic ring buffer. */
const val MAX_DIAGNOSTIC_LOG_ENTRIES = 30

/** Reason why a smart scenario detection session stopped. */
enum class StopReason {
    /** All events became disabled (e.g. a counter stop event disabled the scenario). */
    COMPLETED,
    /** Internet connectivity was lost during an online session. */
    NETWORK_LOST,
    /** Freeze watchdog detected an unchanged screen for the configured timeout. */
    FREEZE_WATCHDOG,
    /** Safety guard tripped when a watched counter reached its cap. */
    SAFETY_GUARD,
    /** Screen capture (MediaProjection) was revoked by the system or another recorder. */
    PROJECTION_LOST,
    /** Stopped manually by the user (overlay button, notification, volume key, or bridge). */
    USER_STOPPED,
    /** Stopped due to an unexpected runtime error during startup or processing. */
    ERROR,
}

/**
 * Immutable summary of the most recently finished detection session, preserved after stop so the
 * user can immediately see exact counter values and why the run ended without losing track.
 */
data class LastRunSummary(
    val scenarioName: String,
    val stopReason: StopReason,
    val counters: Map<String, Double>,
    val durationMs: Long,
    val timestampMs: Long,
) {
    /** True when the run ended unexpectedly and requires user attention. */
    val isAlert: Boolean
        get() = stopReason == StopReason.NETWORK_LOST ||
            stopReason == StopReason.FREEZE_WATCHDOG ||
            stopReason == StopReason.SAFETY_GUARD ||
            stopReason == StopReason.PROJECTION_LOST ||
            stopReason == StopReason.ERROR
}

/** Formats a counter double cleanly without trailing `.0` decimals. */
fun formatSummaryCounterValue(value: Double): String {
    if (value == 0.0) return "0"
    if (!value.isFinite()) return value.toString()
    return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
}

/** Formats a run duration in milliseconds as compact `Xs`, `Xm Ys`, or `Xh Ym`. */
fun formatRunDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L)) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}

/** Read-only snapshot of an event group's runtime state during detection. */
data class LiveEventGroupState(
    val id: Long,
    val name: String,
    val eventCount: Int,
    val isEnabled: Boolean,
)

/** Primitive-only diagnostic log entry recorded on event evaluation (never retains Bitmap/Event references). */
data class DiagnosticLogEntry(
    val timestampMs: Long,
    val frameNumber: Long,
    val eventName: String,
    val fulfilled: Boolean,
    val durationMs: Long,
    val topConditionName: String = "",
    val confidence: Double = 0.0,
    val threshold: Int = 0,
    val note: String = "",
)

/** Thread-safe bounded ring buffer returning immutable newest-first snapshots of [DiagnosticLogEntry]. */
class DiagnosticRingBuffer(
    private val capacity: Int = MAX_DIAGNOSTIC_LOG_ENTRIES,
) {
    private val entries = ArrayDeque<DiagnosticLogEntry>(capacity)

    init {
        require(capacity > 0) { "DiagnosticRingBuffer capacity must be > 0, was $capacity" }
    }

    @Synchronized
    fun add(entry: DiagnosticLogEntry): List<DiagnosticLogEntry> {
        if (entries.size == capacity) {
            entries.removeFirst()
        }
        entries.addLast(entry)
        return snapshotLocked()
    }

    @Synchronized
    fun snapshot(): List<DiagnosticLogEntry> = snapshotLocked()

    @Synchronized
    fun clear() {
        entries.clear()
    }

    private fun snapshotLocked(): List<DiagnosticLogEntry> =
        entries.asReversed().toList()
}
