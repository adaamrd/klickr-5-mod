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

import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbAction
import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbScenario

import java.util.Locale

private const val MILLIS_PER_SECOND = 1_000L
private const val MILLIS_PER_MINUTE = 60_000L
private const val MILLIS_PER_HOUR = 3_600_000L

/**
 * Namespaced key separating smart and dumb scenarios that share the same Room database id.
 */
internal fun scenarioMetadataKey(isSmart: Boolean, databaseId: Long): String =
    if (isSmart) "smart/$databaseId" else "dumb/$databaseId"

/** Trim whitespace, drop blanks, and deduplicate while preserving first-seen order. */
internal fun normalizeScenarioTags(tags: List<String>): List<String> =
    tags.asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .toList()

/** Parse comma-separated tag input into a normalized tag list. */
internal fun parseScenarioTags(rawInput: String): List<String> =
    normalizeScenarioTags(rawInput.split(','))

/**
 * Compute estimated runtime for a [DumbScenario] in milliseconds, capped by [DumbScenario.maxDurationMin]
 * when duration is finite. Returns `null` when empty or unbounded in both repeat and duration.
 */
internal fun computeDumbScenarioDurationMs(scenario: DumbScenario): Long? {
    if (scenario.dumbActions.isEmpty()) return null

    var singleCycleMs: Long? = 0L
    for (action in scenario.dumbActions) {
        val current = singleCycleMs ?: break
        singleCycleMs = when (action) {
            is DumbAction.DumbClick -> {
                if (action.isRepeatInfinite) null
                else {
                    val stepMs = safeAdd(action.pressDurationMs.coerceAtLeast(0L), action.repeatDelayMs.coerceAtLeast(0L))
                    safeAdd(current, safeMultiply(stepMs, action.repeatCount.coerceAtLeast(0).toLong()))
                }
            }
            is DumbAction.DumbGesture -> {
                if (action.isRepeatInfinite) null
                else {
                    val stepMs = safeAdd(action.getDurationMs().coerceAtLeast(0L), action.repeatDelayMs.coerceAtLeast(0L))
                    safeAdd(current, safeMultiply(stepMs, action.repeatCount.coerceAtLeast(0).toLong()))
                }
            }
            is DumbAction.DumbPause -> {
                safeAdd(current, action.pauseDurationMs.coerceAtLeast(0L))
            }
        }
    }

    val computedTotalMs =
        if (singleCycleMs == null || scenario.isRepeatInfinite) null
        else safeMultiply(singleCycleMs, scenario.repeatCount.coerceAtLeast(0).toLong())

    val maxDurationMs =
        if (scenario.isDurationInfinite) null
        else safeMultiply(scenario.maxDurationMin.coerceAtLeast(0).toLong(), MILLIS_PER_MINUTE)

    return when {
        computedTotalMs != null && maxDurationMs != null -> minOf(computedTotalMs, maxDurationMs)
        computedTotalMs != null -> computedTotalMs
        maxDurationMs != null -> maxDurationMs
        else -> null
    }
}

/** Compact human-readable duration (e.g. `450ms`, `1.5s`, `12s`, `2m 30s`, `1h 5m`). */
internal fun formatScenarioDuration(durationMs: Long): String {
    val safeMs = durationMs.coerceAtLeast(0L)
    if (safeMs < MILLIS_PER_SECOND) return "${safeMs}ms"
    if (safeMs < MILLIS_PER_MINUTE) {
        return if (safeMs % MILLIS_PER_SECOND == 0L) {
            "${safeMs / MILLIS_PER_SECOND}s"
        } else {
            String.format(Locale.US, "%.1fs", safeMs / MILLIS_PER_SECOND.toDouble())
        }
    }
    if (safeMs < MILLIS_PER_HOUR) {
        val totalSeconds = safeMs / MILLIS_PER_SECOND
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return if (seconds == 0L) "${minutes}m" else "${minutes}m ${seconds}s"
    }
    val totalMinutes = safeMs / MILLIS_PER_MINUTE
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (minutes == 0L) "${hours}h" else "${hours}h ${minutes}m"
}

/** Prefix with `≤ ` when the estimate matches the finite max duration cap, or `~` otherwise. */
internal fun dumbDurationLabel(estimatedDurationMs: Long, maxDurationMin: Int?): String {
    val formatted = formatScenarioDuration(estimatedDurationMs)
    val isCappedAtMax = maxDurationMin != null &&
        estimatedDurationMs == safeMultiply(maxDurationMin.coerceAtLeast(0).toLong(), MILLIS_PER_MINUTE)
    return if (isCappedAtMax) "≤ $formatted" else "~$formatted"
}

private fun safeAdd(a: Long, b: Long): Long =
    if (a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b

private fun safeMultiply(a: Long, b: Long): Long =
    if (a == 0L || b == 0L) 0L
    else if (a > Long.MAX_VALUE / b) Long.MAX_VALUE
    else a * b
