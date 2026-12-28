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
package com.buzbuz.smartautoclicker.core.common.actions.model

/**
 * Action-layer configuration controlling gesture and pause humanization.
 *
 * Uses [LEGACY] by default to preserve upstream randomization behavior until enabled.
 */
data class HumanizerConfig(
    val enabled: Boolean = false,
    val positionOffsetPx: Int = 12,
    val durationJitterPercent: Int = 15,
    val pauseJitterPercent: Int = 20,
    val bezierEnabled: Boolean = true,
    val bezierCurvatureRatio: Float = 0.08f,
) {
    companion object {
        val LEGACY = HumanizerConfig(enabled = false)
    }
}
