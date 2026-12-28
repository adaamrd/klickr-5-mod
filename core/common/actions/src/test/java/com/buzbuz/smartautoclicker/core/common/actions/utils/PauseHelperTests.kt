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
package com.buzbuz.smartautoclicker.core.common.actions.utils

import com.buzbuz.smartautoclicker.core.base.extensions.nextLongInOffset
import com.buzbuz.smartautoclicker.core.common.actions.internal.utils.RANDOMIZATION_DURATION_MAX_OFFSET_MS
import com.buzbuz.smartautoclicker.core.common.actions.model.HumanizerConfig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

import kotlin.random.Random

class PauseHelperTests {

    @Test
    fun nullRandom_returnsExactDuration() {
        val enabled = HumanizerConfig(enabled = true, pauseJitterPercent = 25)

        assertEquals(500L, 500L.getPauseDurationMs(random = null, humanizerConfig = HumanizerConfig.LEGACY))
        assertEquals(500L, 500L.getPauseDurationMs(random = null, humanizerConfig = enabled))
        assertEquals(0L, 0L.getPauseDurationMs(random = null, humanizerConfig = enabled))
    }

    @Test
    fun legacyMode_matchesExactLegacyUniformOffset() {
        val expected = Random(42).nextLongInOffset(500L, RANDOMIZATION_DURATION_MAX_OFFSET_MS)

        assertEquals(expected, 500L.getPauseDurationMs(Random(42)))
        assertEquals(expected, 500L.getPauseDurationMs(Random(42), HumanizerConfig.LEGACY))
    }

    @Test
    fun humanizerEnabled_zeroDuration_staysZero() {
        val config = HumanizerConfig(enabled = true, pauseJitterPercent = 20)

        repeat(20) { seed ->
            assertEquals(0L, 0L.getPauseDurationMs(Random(seed), config))
        }
    }

    @Test
    fun humanizerEnabled_jitterStaysWithinPercentBounds() {
        val config = HumanizerConfig(enabled = true, pauseJitterPercent = 20)
        val samples = (0 until 100).map { seed -> 1_000L.getPauseDurationMs(Random(seed), config) }

        assertTrue("Expected samples within 800..1200", samples.all { it in 800L..1_200L })
        assertTrue("Expected varied humanized pause samples", samples.distinct().size > 1)
    }

    @Test
    fun humanizerEnabled_fractionalMaxDelta_neverExceedsStrictBound() {
        // 10 * 15% = 1.5 -> strict integer bounds are 9..11
        val config = HumanizerConfig(enabled = true, pauseJitterPercent = 15)

        repeat(200) { seed ->
            val value = 10L.getPauseDurationMs(Random(seed), config)
            assertTrue("Expected $value in 9..11", value in 9L..11L)
        }
    }

    @Test
    fun humanizerEnabled_outOfRangePercent_clampsTo0And100() {
        val negativeConfig = HumanizerConfig(enabled = true, pauseJitterPercent = -10)
        assertEquals(500L, 500L.getPauseDurationMs(Random(7), negativeConfig))

        val highConfig = HumanizerConfig(enabled = true, pauseJitterPercent = 150)
        repeat(50) { seed ->
            val value = 500L.getPauseDurationMs(Random(seed), highConfig)
            assertTrue("Expected $value in 0..1000", value in 0L..1_000L)
        }
    }
}
