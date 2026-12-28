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

/** Sentinel value indicating that frame generation tracking is unavailable for a frame. */
internal const val FRAME_GENERATION_UNSET: Long = -1L

/**
 * Pure-Kotlin dirty-frame tracker used to skip redundant `ScreenCondition` matching when no fresh
 * frame has arrived and no time/state/pointer/grace condition requires re-evaluation.
 *
 * **Important:** Callers (such as `ScenarioProcessor`) must still tick `FreezeWatchdog` on every
 * frame pass even when [shouldRunDetection] returns `false`, because an unchanged frame is exactly
 * the condition the watchdog monitors.
 */
internal class FrameDirtyTracker {

    /** Generation ID passed to the most recent [markEvaluated] call. */
    var lastEvaluatedFrameGenerationId: Long = FRAME_GENERATION_UNSET
        private set

    /** Timestamp passed to the most recent [markEvaluated] call. */
    var lastEvaluatedMs: Long = 0L
        private set

    private var hasEvaluated: Boolean = false
    private var stateDirty: Boolean = false

    /**
     * Returns `false` to skip redundant `ScreenCondition` matching ONLY when [frameGenerationId]
     * is valid (`!= FRAME_GENERATION_UNSET`), matches [lastEvaluatedFrameGenerationId], no pending
     * timer/cooldown/state/held-pointer/grace-pause/force flag is set, and [markStateDirty] has not
     * been called since the last [markEvaluated].
     *
     * Note: [nowMs] is accepted for caller symmetry and deterministic timestamped checks.
     */
    fun shouldRunDetection(
        frameGenerationId: Long,
        nowMs: Long,
        timersOrCooldownsPending: Boolean,
        stateChangedSinceLastPass: Boolean,
        heldPointerActive: Boolean,
        userTouchGraceActive: Boolean,
        forceEvaluate: Boolean = false,
    ): Boolean {
        if (forceEvaluate ||
            timersOrCooldownsPending ||
            stateChangedSinceLastPass ||
            stateDirty ||
            heldPointerActive ||
            userTouchGraceActive ||
            frameGenerationId == FRAME_GENERATION_UNSET ||
            !hasEvaluated ||
            frameGenerationId != lastEvaluatedFrameGenerationId
        ) {
            return true
        }

        return false
    }

    /** Records that detection ran for [frameGenerationId] at [nowMs] and clears any dirty flag. */
    fun markEvaluated(frameGenerationId: Long, nowMs: Long) {
        lastEvaluatedFrameGenerationId = frameGenerationId
        lastEvaluatedMs = nowMs
        hasEvaluated = true
        stateDirty = false
    }

    /** Marks scenario state dirty so the next [shouldRunDetection] forces re-evaluation. */
    fun markStateDirty() {
        stateDirty = true
    }

    /** Clears all tracked generation and dirty state. */
    fun reset() {
        lastEvaluatedFrameGenerationId = FRAME_GENERATION_UNSET
        lastEvaluatedMs = 0L
        hasEvaluated = false
        stateDirty = false
    }
}
