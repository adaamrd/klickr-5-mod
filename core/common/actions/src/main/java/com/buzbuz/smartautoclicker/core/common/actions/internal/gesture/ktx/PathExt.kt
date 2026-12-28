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

import android.graphics.Path
import android.graphics.Point
import com.buzbuz.smartautoclicker.core.base.extensions.safeLineTo
import com.buzbuz.smartautoclicker.core.base.extensions.safeMoveTo
import com.buzbuz.smartautoclicker.core.common.actions.internal.utils.HUMANIZER_BEZIER_MAX_ARC_PX
import com.buzbuz.smartautoclicker.core.common.actions.internal.utils.HUMANIZER_BEZIER_MIN_SEGMENT_LENGTH_PX
import com.buzbuz.smartautoclicker.core.common.actions.model.HumanizerConfig
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

internal fun Path.moveTo(position: Point): Unit =
    safeMoveTo(position.x, position.y)

internal fun Path.lineTo(position: Point): Unit =
    safeLineTo(position.x, position.y)

internal fun Path.line(from: Point, to: Point) {
    moveTo(from)
    lineTo(to)
}

internal fun Path.safeQuadTo(controlX: Float, controlY: Float, endX: Int, endY: Int): Unit =
    quadTo(
        controlX.coerceAtLeast(0f),
        controlY.coerceAtLeast(0f),
        max(0, endX).toFloat(),
        max(0, endY).toFloat(),
    )

/**
 * Moves to [from] and draws either a straight line or a subtle quadratic Bezier curve to [to] without ever shifting
 * either endpoint.
 */
internal fun Path.curvedOrLine(
    from: Point,
    to: Point,
    humanizerConfig: HumanizerConfig,
    random: Random?,
) {
    moveTo(from)
    curvedOrLineTo(from, to, humanizerConfig, random)
}

/**
 * Draws a subtle quadratic Bezier curve from the current point [from] to [to] when humanizer curvature is enabled and
 * the segment is long enough, falling back to a straight line otherwise.
 */
internal fun Path.curvedOrLineTo(
    from: Point,
    to: Point,
    humanizerConfig: HumanizerConfig,
    random: Random?,
) {
    val ratio = humanizerConfig.bezierCurvatureRatio
    if (!humanizerConfig.enabled || !humanizerConfig.bezierEnabled || !ratio.isFinite() || ratio <= 0f) {
        lineTo(to)
        return
    }

    val dx = (to.x - from.x).toFloat()
    val dy = (to.y - from.y).toFloat()
    val length = hypot(dx, dy)
    if (length < HUMANIZER_BEZIER_MIN_SEGMENT_LENGTH_PX) {
        lineTo(to)
        return
    }

    val sign = if (random != null && random.nextBoolean()) -1f else 1f
    val arcMagnitude = min(length * ratio, HUMANIZER_BEZIER_MAX_ARC_PX)
    val midX = (from.x + to.x) * 0.5f
    val midY = (from.y + to.y) * 0.5f
    val controlX = midX + (-dy / length) * arcMagnitude * sign
    val controlY = midY + (dx / length) * arcMagnitude * sign

    safeQuadTo(controlX, controlY, to.x, to.y)
}

/**
 * A zero length path. The framework handles it as a touch that doesn't move: the pointer stays down at [position]
 * for the whole stroke duration, without emitting a single move event.
 */
internal fun Path.hold(position: Point): Unit =
    moveTo(position)