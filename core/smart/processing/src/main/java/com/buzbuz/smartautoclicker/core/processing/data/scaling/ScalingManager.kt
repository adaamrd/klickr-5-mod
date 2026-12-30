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
package com.buzbuz.smartautoclicker.core.processing.data.scaling

import android.graphics.Point
import android.graphics.Rect
import android.util.Log

import com.buzbuz.smartautoclicker.core.base.extensions.ensureMinSize
import com.buzbuz.smartautoclicker.core.base.identifier.Identifier
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfigManager
import com.buzbuz.smartautoclicker.core.domain.model.EXACT
import com.buzbuz.smartautoclicker.core.domain.model.IN_AREA
import com.buzbuz.smartautoclicker.core.domain.model.WHOLE_SCREEN
import com.buzbuz.smartautoclicker.core.domain.model.condition.ScreenCondition
import com.buzbuz.smartautoclicker.core.domain.model.event.Event

import javax.inject.Inject
import kotlin.math.max
import kotlin.math.roundToInt


class ScalingManager @Inject constructor(
    private val displayConfigManager: DisplayConfigManager,
) {

    private val conditionScalingInfo: MutableMap<Identifier, ScreenConditionScalingInfo> = mutableMapOf()

    private var detectionQuality: Double = QUALITY_MAX
    private var alignWidthToRowStride: Boolean = false
    private var scalingRatio: Double = 1.0
    private var scalingRatioX: Double = 1.0
    private var scalingRatioY: Double = 1.0


    internal fun startScaling(
        quality: Double,
        events: List<Event>,
        alignWidthToRowStride: Boolean = false,
    ): Point {
        detectionQuality = quality
        this.alignWidthToRowStride = alignWidthToRowStride

        val scaledScreenSize = refreshScalingMetrics()
        refreshScalingData(scaledScreenSize, events.toConditionsList())

        return scaledScreenSize
    }

    internal fun refreshScaling(): Point {
        val scaledScreenSize = refreshScalingMetrics()
        refreshScalingData(scaledScreenSize, conditionScalingInfo.values.map { it.screenCondition })

        return scaledScreenSize
    }

    internal fun stopScaling() {
        detectionQuality = QUALITY_MAX
        alignWidthToRowStride = false

        val scaledScreenSize = refreshScalingMetrics()
        refreshScalingData(scaledScreenSize, emptyList())
    }

    internal fun getScreenConditionScalingInfo(imageCondition: ScreenCondition): ScreenConditionScalingInfo? =
        conditionScalingInfo[imageCondition.id]

    internal fun scaleUpDetectionResult(result: Point): Point =
        result.scaleUp()


    private fun refreshScalingMetrics(): Point {
        val displaySize: Point = displayConfigManager.displayConfig.sizePx
        val biggestScreenSideSize: Int = max(displaySize.x, displaySize.y)

        val baseRatio =
            if (biggestScreenSideSize <= detectionQuality) 1.0
            else detectionQuality / biggestScreenSideSize

        val rawScaledSize = displaySize.scale(baseRatio)
        val scaledScreenSize =
            if (alignWidthToRowStride) {
                val alignedWidth = alignWidth(rawScaledSize.x, displaySize.x)
                if (alignedWidth == rawScaledSize.x) {
                    rawScaledSize
                } else if (displaySize.x > 0 && displaySize.y > 0) {
                    // Preserve the display aspect ratio so Android VirtualDisplay never
                    // letterboxes the capture with top/bottom black bars that shift Y coordinates.
                    val alignedRatio = alignedWidth.toDouble() / displaySize.x
                    val alignedHeight = (displaySize.y * alignedRatio)
                        .roundToInt()
                        .coerceIn(1, displaySize.y)
                    Point(alignedWidth, alignedHeight)
                } else {
                    Point(alignedWidth, rawScaledSize.y)
                }
            } else {
                rawScaledSize
            }

        scalingRatio = baseRatio
        scalingRatioX =
            if (alignWidthToRowStride && displaySize.x > 0 && scaledScreenSize.x != rawScaledSize.x) {
                scaledScreenSize.x.toDouble() / displaySize.x
            } else {
                baseRatio
            }
        scalingRatioY =
            if (alignWidthToRowStride && displaySize.y > 0 && scaledScreenSize.y != rawScaledSize.y) {
                scaledScreenSize.y.toDouble() / displaySize.y
            } else {
                baseRatio
            }

        Log.i(
            TAG,
            "Scaling metrics refreshed: ratio=$scalingRatio, ratioX=$scalingRatioX, ratioY=$scalingRatioY, " +
                "alignWidth=$alignWidthToRowStride, screenSize=$displaySize, scaledScreenSize=$scaledScreenSize",
        )

        return scaledScreenSize
    }

    private fun alignWidth(width: Int, maxWidth: Int): Int {
        val clampedMax = maxWidth.coerceAtLeast(1)
        val clamped = width.coerceIn(1, clampedMax)
        val aligned = when {
            clamped >= ALIGN_64_THRESHOLD -> clamped and (ALIGN_64_STEP - 1).inv()
            clamped >= ALIGN_16_STEP -> clamped and (ALIGN_16_STEP - 1).inv()
            else -> clamped
        }
        return aligned.coerceIn(1, clampedMax)
    }

    private fun refreshScalingData(scaledScreenSize: Point, screenConditions: List<ScreenCondition>) {
        conditionScalingInfo.clear()

        screenConditions.forEach { screenCondition ->
            conditionScalingInfo[screenCondition.id] = when (screenCondition) {
                is ScreenCondition.Color -> screenCondition.toColorScalingInfo(scaledScreenSize)
                is ScreenCondition.Image -> screenCondition.toImageScalingInfo(scaledScreenSize)
                is ScreenCondition.Number -> screenCondition.toNumberScalingInfo(scaledScreenSize)
                is ScreenCondition.Text -> screenCondition.toTextScalingInfo(scaledScreenSize)
            }
        }

        Log.i(TAG, "Scaling data refresh for ${screenConditions.size} conditions")
    }

    private fun ScreenCondition.Image.toImageScalingInfo(scaledScreenSize: Point): ScreenConditionScalingInfo.Image {
        val scaledImageArea = area.scaleDown()
        val bounds = scaledScreenSize.toArea()

        return ScreenConditionScalingInfo.Image(
            screenCondition = this,
            imageArea = scaledImageArea,
            detectionArea = when (detectionType) {
                EXACT -> scaledImageArea.grow(bounds)
                WHOLE_SCREEN -> bounds
                IN_AREA -> detectionArea?.scaleDown()?.grow(bounds)
                    ?: throw IllegalArgumentException("Invalid IN_AREA condition, no area defined")
                else -> throw IllegalArgumentException("Unexpected detection type")
            },
        )
    }

    private fun ScreenCondition.Color.toColorScalingInfo(scaledScreenSize: Point): ScreenConditionScalingInfo.Color =
        ScreenConditionScalingInfo.Color(
            screenCondition = this,
            detectionArea = detectionArea
                .scaleDown()
                .coerceIn(bounds = scaledScreenSize.toArea())
                .ensureMinSize()
        )

    private fun ScreenCondition.Text.toTextScalingInfo(scaledScreenSize: Point): ScreenConditionScalingInfo.Text =
        ScreenConditionScalingInfo.Text(
            screenCondition = this,
            detectionArea = detectionArea
                .scaleDown()
                .coerceIn(bounds = scaledScreenSize.toArea())
                .ensureMinSize()
        )

    private fun ScreenCondition.Number.toNumberScalingInfo(scaledScreenSize: Point): ScreenConditionScalingInfo.Number =
        ScreenConditionScalingInfo.Number(
            screenCondition = this,
            detectionArea = detectionArea
                .scaleDown()
                .coerceIn(bounds = scaledScreenSize.toArea())
                .ensureMinSize()
        )

    private fun List<Event>.toConditionsList(): List<ScreenCondition> =
        fold(listOf()) { acc, event -> acc + event.conditions.filterIsInstance<ScreenCondition>() }

    private fun Point.scaleDown(): Point = scale(scalingRatioX, scalingRatioY)
    private fun Point.scaleUp(): Point =
        if (scalingRatioX == 1.0 && scalingRatioY == 1.0) this
        else Point(
            if (scalingRatioX > 0.0) (x / scalingRatioX).roundToInt() else x,
            if (scalingRatioY > 0.0) (y / scalingRatioY).roundToInt() else y,
        )
    private fun Rect.scaleDown(): Rect = scale(scalingRatioX, scalingRatioY)
}

private const val ALIGN_64_THRESHOLD = 128
private const val ALIGN_64_STEP = 64
private const val ALIGN_16_STEP = 16
private const val QUALITY_MAX = 10000.0
private const val TAG = "ScalingManager"