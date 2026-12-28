/*
 * Copyright (C) 2025 Kevin Buzeau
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
import com.buzbuz.smartautoclicker.core.common.actions.internal.gesture.ktx.randomizedDurationByPercent
import com.buzbuz.smartautoclicker.core.common.actions.internal.utils.RANDOMIZATION_DURATION_MAX_OFFSET_MS
import com.buzbuz.smartautoclicker.core.common.actions.model.HumanizerConfig

import kotlin.random.Random

/**
 * @param random the source for the randomization of the duration, or null for the exact value.
 * @param humanizerConfig optional humanization parameters applied when enabled; defaults to [HumanizerConfig.LEGACY].
 * @return this pause duration, randomized when [random] is provided.
 */
fun Long.getPauseDurationMs(
    random: Random?,
    humanizerConfig: HumanizerConfig = HumanizerConfig.LEGACY,
): Long {
    if (random == null) return this
    if (!humanizerConfig.enabled) {
        return random.nextLongInOffset(this, RANDOMIZATION_DURATION_MAX_OFFSET_MS)
    }

    return random.randomizedDurationByPercent(
        durationMs = this,
        jitterPercent = humanizerConfig.pauseJitterPercent,
        minDurationMs = 0L,
    )
}