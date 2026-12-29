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

/** Maximum number of entries kept in the live diagnostic ring buffer. */
const val MAX_DIAGNOSTIC_LOG_ENTRIES = 30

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
