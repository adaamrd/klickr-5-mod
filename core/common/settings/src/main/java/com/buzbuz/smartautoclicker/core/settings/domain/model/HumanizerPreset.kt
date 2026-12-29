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

/** Preset configurations for [HumanizerProfile]. */
enum class HumanizerPreset {
    SUBTLE,
    BALANCED,
    AGGRESSIVE,
    CUSTOM;

    /** Returns a copy of [base] updated with this preset's tuning values (unchanged for [CUSTOM]). */
    fun applyTo(base: HumanizerProfile): HumanizerProfile = when (this) {
        SUBTLE -> base.copy(
            positionOffsetPx = SUBTLE_OFFSET_PX,
            durationJitterPercent = SUBTLE_DURATION_JITTER_PCT,
            pauseJitterPercent = SUBTLE_PAUSE_JITTER_PCT,
            bezierEnabled = true,
        )

        BALANCED -> base.copy(
            positionOffsetPx = BALANCED_OFFSET_PX,
            durationJitterPercent = BALANCED_DURATION_JITTER_PCT,
            pauseJitterPercent = BALANCED_PAUSE_JITTER_PCT,
            bezierEnabled = true,
        )

        AGGRESSIVE -> base.copy(
            positionOffsetPx = AGGRESSIVE_OFFSET_PX,
            durationJitterPercent = AGGRESSIVE_DURATION_JITTER_PCT,
            pauseJitterPercent = AGGRESSIVE_PAUSE_JITTER_PCT,
            bezierEnabled = true,
        )

        CUSTOM -> base
    }

    companion object {
        private const val SUBTLE_OFFSET_PX = 6
        private const val SUBTLE_DURATION_JITTER_PCT = 8
        private const val SUBTLE_PAUSE_JITTER_PCT = 10

        private const val BALANCED_OFFSET_PX = 12
        private const val BALANCED_DURATION_JITTER_PCT = 15
        private const val BALANCED_PAUSE_JITTER_PCT = 20

        private const val AGGRESSIVE_OFFSET_PX = 22
        private const val AGGRESSIVE_DURATION_JITTER_PCT = 28
        private const val AGGRESSIVE_PAUSE_JITTER_PCT = 35

        /** Resolves the matching preset for [profile], or [CUSTOM] if values diverge from built-in presets. */
        fun fromProfile(profile: HumanizerProfile): HumanizerPreset {
            if (!profile.bezierEnabled) return CUSTOM
            return when {
                profile.positionOffsetPx == SUBTLE_OFFSET_PX &&
                    profile.durationJitterPercent == SUBTLE_DURATION_JITTER_PCT &&
                    profile.pauseJitterPercent == SUBTLE_PAUSE_JITTER_PCT -> SUBTLE

                profile.positionOffsetPx == BALANCED_OFFSET_PX &&
                    profile.durationJitterPercent == BALANCED_DURATION_JITTER_PCT &&
                    profile.pauseJitterPercent == BALANCED_PAUSE_JITTER_PCT -> BALANCED

                profile.positionOffsetPx == AGGRESSIVE_OFFSET_PX &&
                    profile.durationJitterPercent == AGGRESSIVE_DURATION_JITTER_PCT &&
                    profile.pauseJitterPercent == AGGRESSIVE_PAUSE_JITTER_PCT -> AGGRESSIVE

                else -> CUSTOM
            }
        }
    }
}
