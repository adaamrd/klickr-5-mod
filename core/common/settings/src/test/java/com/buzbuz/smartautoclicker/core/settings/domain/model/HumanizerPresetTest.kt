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

import org.junit.Assert.assertEquals
import org.junit.Test

class HumanizerPresetTest {

    @Test
    fun `applyTo sets expected values and preserves enabled and curvature`() {
        val base = HumanizerProfile(
            enabled = true,
            positionOffsetPx = 3,
            durationJitterPercent = 4,
            pauseJitterPercent = 5,
            bezierEnabled = false,
            bezierCurvatureRatio = 0.21f,
        )

        assertEquals(
            HumanizerProfile(
                enabled = true,
                positionOffsetPx = 6,
                durationJitterPercent = 8,
                pauseJitterPercent = 10,
                bezierEnabled = true,
                bezierCurvatureRatio = 0.21f,
            ),
            HumanizerPreset.SUBTLE.applyTo(base),
        )
        assertEquals(
            HumanizerProfile(
                enabled = true,
                positionOffsetPx = 12,
                durationJitterPercent = 15,
                pauseJitterPercent = 20,
                bezierEnabled = true,
                bezierCurvatureRatio = 0.21f,
            ),
            HumanizerPreset.BALANCED.applyTo(base),
        )
        assertEquals(
            HumanizerProfile(
                enabled = true,
                positionOffsetPx = 22,
                durationJitterPercent = 28,
                pauseJitterPercent = 35,
                bezierEnabled = true,
                bezierCurvatureRatio = 0.21f,
            ),
            HumanizerPreset.AGGRESSIVE.applyTo(base),
        )
        assertEquals(base, HumanizerPreset.CUSTOM.applyTo(base))
    }

    @Test
    fun `fromProfile resolves built-in presets and falls back to CUSTOM`() {
        val base = HumanizerProfile(enabled = false, bezierCurvatureRatio = 0.14f)

        assertEquals(HumanizerPreset.SUBTLE, HumanizerPreset.fromProfile(HumanizerPreset.SUBTLE.applyTo(base)))
        assertEquals(HumanizerPreset.BALANCED, HumanizerPreset.fromProfile(HumanizerPreset.BALANCED.applyTo(base)))
        assertEquals(HumanizerPreset.AGGRESSIVE, HumanizerPreset.fromProfile(HumanizerPreset.AGGRESSIVE.applyTo(base)))
        assertEquals(HumanizerPreset.BALANCED, HumanizerPreset.fromProfile(HumanizerProfile()))
        assertEquals(
            HumanizerPreset.CUSTOM,
            HumanizerPreset.fromProfile(HumanizerPreset.BALANCED.applyTo(base).copy(bezierEnabled = false)),
        )
        assertEquals(
            HumanizerPreset.CUSTOM,
            HumanizerPreset.fromProfile(HumanizerPreset.SUBTLE.applyTo(base).copy(positionOffsetPx = 7)),
        )
    }
}
