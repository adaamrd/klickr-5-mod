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
package com.buzbuz.smartautoclicker.core.processing.data

/**
 * Pure-Kotlin adaptive polling controller that lowers capture/processing rate when the screen
 * stays unchanged and no actions execute, then snaps immediately back to the active interval.
 */
internal class AdaptiveFpsController(
    activeIntervalMs: Long = DEFAULT_ACTIVE_INTERVAL_MS,
    idleFps: Int = DEFAULT_IDLE_FPS,
    idleAfterMs: Long = DEFAULT_IDLE_AFTER_MS,
) {

    /** Active polling interval derived from scenario compute rate (or [DEFAULT_ACTIVE_INTERVAL_MS]). */
    val activeIntervalMs: Long = activeIntervalMs.coerceAtLeast(0L)

    /** Target idle polling interval computed from `idleFps` (default 333ms at 3 FPS). */
    val idleIntervalMs: Long = 1_000L / idleFps.coerceAtLeast(1)

    /** Quiet duration required before stepping down from active polling to idle polling. */
    val idleAfterMs: Long = idleAfterMs.coerceAtLeast(0L)

    /** Timestamp of the most recent frame change, action execution, or reset/disabled pass. */
    var lastActivityMs: Long = 0L
        private set

    /** Most recently observed frame generation ID. */
    var lastFrameGenerationId: Long = FRAME_GENERATION_UNSET
        private set

    /** True while the controller is throttled to the idle polling interval. */
    var isIdle: Boolean = false
        private set

    private var hasActivity: Boolean = false

    /**
     * Records one polling iteration and returns the recommended delay before the next iteration.
     *
     * Drops to `maxOf(activeIntervalMs, idleIntervalMs)` only when [enabled] is true and a valid
     * [frameGenerationId] has remained unchanged with `actionExecuted == false` for at least
     * [idleAfterMs]. Snaps immediately back to [activeIntervalMs] on any new frame generation,
     * executed action, unset generation ID, or when disabled.
     */
    fun onFrame(
        frameGenerationId: Long,
        actionExecuted: Boolean,
        nowMs: Long,
        enabled: Boolean,
    ): Long {
        if (!enabled ||
            actionExecuted ||
            !hasActivity ||
            frameGenerationId == FRAME_GENERATION_UNSET ||
            frameGenerationId != lastFrameGenerationId
        ) {
            lastFrameGenerationId = frameGenerationId
            lastActivityMs = nowMs
            hasActivity = true
            isIdle = false
            return activeIntervalMs
        }

        if (nowMs < lastActivityMs) {
            lastActivityMs = nowMs
            isIdle = false
            return activeIntervalMs
        }

        return if (nowMs - lastActivityMs >= idleAfterMs) {
            isIdle = true
            maxOf(activeIntervalMs, idleIntervalMs)
        } else {
            isIdle = false
            activeIntervalMs
        }
    }

    /** Clears all tracked frame/activity state. */
    fun reset() {
        lastFrameGenerationId = FRAME_GENERATION_UNSET
        lastActivityMs = 0L
        hasActivity = false
        isIdle = false
    }

    companion object {
        const val DEFAULT_ACTIVE_INTERVAL_MS = 66L
        const val DEFAULT_IDLE_FPS = 3
        const val DEFAULT_IDLE_AFTER_MS = 2_000L
    }
}
