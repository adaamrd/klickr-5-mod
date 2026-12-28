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
package com.buzbuz.smartautoclicker.core.settings.domain.model

/** Pause automation briefly after a genuine user touch on the screen. */
data class TouchGracePauseSettings(
    val enabled: Boolean = false,
    val pauseDurationMs: Long = 2_500L,
)

/** Detect stalled screen frames and trigger recovery or pause automation. */
data class FreezeWatchdogSettings(
    val enabled: Boolean = false,
    val timeoutSeconds: Int = 45,
    val recoveryGroupId: Long = -1L,
    val pauseOnFreeze: Boolean = true,
)

/** Wait for matched visual conditions to clear before continuing a step sequence. */
data class StepConfirmSettings(
    val enabled: Boolean = false,
    val maxWaitMs: Long = 3_000L,
)

/** Guard against runaway spending or loops by watching a counter cap. */
data class SafetyGuardSettings(
    val enabled: Boolean = false,
    val watchedCounterName: String = "",
    val maxCounterValue: Double = 0.0,
    val stopOnCap: Boolean = true,
)
