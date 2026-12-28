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
package com.buzbuz.smartautoclicker.core.common.actions.internal.gesture.ktx

import android.graphics.Point
import com.buzbuz.smartautoclicker.core.base.extensions.nextIntInOffset
import com.buzbuz.smartautoclicker.core.base.extensions.nextLongInOffset
import com.buzbuz.smartautoclicker.core.base.extensions.safeMoveTo
import com.buzbuz.smartautoclicker.core.common.actions.internal.utils.HUMANIZER_GAUSSIAN_SIGMA_DIVISOR
import com.buzbuz.smartautoclicker.core.common.actions.internal.utils.HUMANIZER_MAX_JITTER_PERCENT
import com.buzbuz.smartautoclicker.core.common.actions.internal.utils.HUMANIZER_MAX_POSITION_OFFSET_PX
import com.buzbuz.smartautoclicker.core.common.actions.internal.utils.RANDOMIZATION_DURATION_MAX_OFFSET_MS
import com.buzbuz.smartautoclicker.core.common.actions.internal.utils.RANDOMIZATION_POSITION_MAX_OFFSET_PX
import com.buzbuz.smartautoclicker.core.common.actions.model.HumanizerConfig
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Randomization must be applied once, when a position is resolved, and never again when the paths are built: a
 * continued stroke is rejected by the system unless its first point is exactly the last point of the stroke it
 * continues. Clamping is applied here for the same reason, [safeMoveTo] would otherwise silently move the point.
 */
internal fun Random?.randomizedPosition(
    position: Point,
    humanizerConfig: HumanizerConfig = HumanizerConfig.LEGACY,
): Point {
    if (this == null) return Point(max(0, position.x), max(0, position.y))
    if (!humanizerConfig.enabled) {
        return Point(
            max(0, nextIntInOffset(position.x, RANDOMIZATION_POSITION_MAX_OFFSET_PX)),
            max(0, nextIntInOffset(position.y, RANDOMIZATION_POSITION_MAX_OFFSET_PX)),
        )
    }

    val maxOffset = humanizerConfig.positionOffsetPx.coerceIn(0, HUMANIZER_MAX_POSITION_OFFSET_PX)
    val offsetX = nextGaussianOffset(maxOffset.toDouble()).roundToInt().coerceIn(-maxOffset, maxOffset)
    val offsetY = nextGaussianOffset(maxOffset.toDouble()).roundToInt().coerceIn(-maxOffset, maxOffset)
    return Point(
        max(0, position.x + offsetX),
        max(0, position.y + offsetY),
    )
}

/** Same as [randomizedPosition], durations are randomized once when the gesture timeline is resolved. */
internal fun Random?.randomizedDurationMs(
    durationMs: Long,
    humanizerConfig: HumanizerConfig = HumanizerConfig.LEGACY,
): Long {
    if (this == null) return durationMs.coerceAtLeast(MINIMUM_MOTION_DURATION_MS)
    if (!humanizerConfig.enabled) {
        return nextLongInOffset(durationMs, RANDOMIZATION_DURATION_MAX_OFFSET_MS)
            .coerceAtLeast(MINIMUM_MOTION_DURATION_MS)
    }

    return randomizedDurationByPercent(
        durationMs = durationMs,
        jitterPercent = humanizerConfig.durationJitterPercent,
        minDurationMs = MINIMUM_MOTION_DURATION_MS,
    )
}

/**
 * Applies Gaussian jitter bounded strictly within `±(durationMs * clampedPct / 100.0)` and clamped at [minDurationMs].
 */
internal fun Random.randomizedDurationByPercent(
    durationMs: Long,
    jitterPercent: Int,
    minDurationMs: Long,
): Long {
    if (durationMs <= 0L) return durationMs.coerceAtLeast(minDurationMs)

    val clampedPct = jitterPercent.coerceIn(0, HUMANIZER_MAX_JITTER_PERCENT)
    if (clampedPct == 0) return durationMs.coerceAtLeast(minDurationMs)

    val maxDelta = durationMs.toDouble() * clampedPct / 100.0
    val maxDeltaLong = floor(maxDelta).toLong()
    val delta = nextGaussianOffset(maxDelta).roundToLong().coerceIn(-maxDeltaLong, maxDeltaLong)
    return (durationMs + delta).coerceAtLeast(minDurationMs)
}

/** Box-Muller standard normal sample, avoiding `ln(0.0)` without risking an infinite loop on stubbed RNGs. */
internal fun Random.nextGaussian(): Double {
    val u1 = nextDouble().coerceAtLeast(MIN_BOX_MULLER_U1)
    val u2 = nextDouble()
    return sqrt(-2.0 * ln(u1)) * cos(2.0 * PI * u2)
}

private fun Random.nextGaussianOffset(maxOffset: Double): Double {
    if (maxOffset <= 0.0) return 0.0
    val sigma = maxOffset / HUMANIZER_GAUSSIAN_SIGMA_DIVISOR
    return (nextGaussian() * sigma).coerceIn(-maxOffset, maxOffset)
}

/** A motion can't be shorter than that, a stroke duration must be strictly positive. */
private const val MINIMUM_MOTION_DURATION_MS = 1L
private const val MIN_BOX_MULLER_U1 = 1e-12