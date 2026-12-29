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
package com.buzbuz.smartautoclicker.core.common.aiagent.som

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Base64

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RenderedSomImage
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.SetOfMarkRenderer
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement

import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Computes downscaled dimensions preserving aspect ratio so `max(w, h) <= maxSidePx`.
 * Never upscales images that are already within [maxSidePx].
 */
internal fun computeScaledDimensions(
    srcW: Int,
    srcH: Int,
    maxSidePx: Int,
): Pair<Int, Int> {
    if (srcW <= 0 || srcH <= 0) return 1 to 1
    val safeMax = maxSidePx.coerceAtLeast(1)
    val longest = maxOf(srcW, srcH)
    if (longest <= safeMax) return srcW to srcH

    val scale = safeMax.toDouble() / longest.toDouble()
    val targetW = (srcW * scale).roundToInt().coerceIn(1, safeMax)
    val targetH = (srcH * scale).roundToInt().coerceIn(1, safeMax)
    return targetW to targetH
}

/**
 * Renders high-contrast Set-of-Mark numbered bounding boxes (`[1]`, `[2]`, ...) onto a
 * scaled mutable copy of the source bitmap and encodes the result as JPEG + Base64 (`NO_WRAP`).
 * Never mutates or recycles the caller's source bitmap.
 */
@Singleton
class AndroidSetOfMarkRenderer @Inject constructor() : SetOfMarkRenderer {

    override fun render(
        source: Bitmap,
        nodes: List<UiNodeElement>,
        maxSidePx: Int,
        jpegQuality: Int,
    ): RenderedSomImage {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)
        val (targetW, targetH) = computeScaledDimensions(srcW, srcH, maxSidePx)
        val working = createMutableWorkingBitmap(source, targetW, targetH)

        try {
            val canvas = Canvas(working)
            drawMarks(canvas, nodes, srcW, srcH, targetW, targetH)

            val safeQuality = jpegQuality.coerceIn(1, 100)
            val outputStream = ByteArrayOutputStream()
            working.compress(Bitmap.CompressFormat.JPEG, safeQuality, outputStream)
            val jpegBytes = outputStream.toByteArray()
            val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)

            return RenderedSomImage(
                jpegBytes = jpegBytes,
                base64 = base64,
                width = targetW,
                height = targetH,
                sourceWidth = source.width,
                sourceHeight = source.height,
            )
        } finally {
            if (working !== source && !working.isRecycled) {
                working.recycle()
            }
        }
    }

    private fun createMutableWorkingBitmap(source: Bitmap, targetW: Int, targetH: Int): Bitmap {
        if (targetW == source.width && targetH == source.height) {
            return source.copy(Bitmap.Config.ARGB_8888, true)
                ?: Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        }

        val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
        if (scaled.config == Bitmap.Config.ARGB_8888 && scaled.isMutable && scaled !== source) {
            return scaled
        }

        val mutable = scaled.copy(Bitmap.Config.ARGB_8888, true)
            ?: Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        if (scaled !== source && scaled !== mutable && !scaled.isRecycled) {
            scaled.recycle()
        }
        return mutable
    }

    private fun drawMarks(
        canvas: Canvas,
        nodes: List<UiNodeElement>,
        srcW: Int,
        srcH: Int,
        canvasW: Int,
        canvasH: Int,
    ) {
        if (nodes.isEmpty()) return

        val scaleX = canvasW.toFloat() / srcW.toFloat()
        val scaleY = canvasH.toFloat() / srcH.toFloat()
        val minSide = min(canvasW, canvasH).toFloat()
        val strokeWidth = (minSide * 0.004f).coerceIn(2f, 5f)
        val textSize = (minSide * 0.024f).coerceIn(12f, 24f)
        val padH = textSize * 0.35f
        val padV = textSize * 0.2f
        val cornerRadius = textSize * 0.25f

        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
        }
        val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            this.strokeWidth = (strokeWidth * 0.5f).coerceAtLeast(1f)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val fontMetrics = textPaint.fontMetrics
        val textHeight = fontMetrics.descent - fontMetrics.ascent
        val pillHeight = textHeight + padV * 2f

        val maxW = canvasW.toFloat()
        val maxH = canvasH.toFloat()
        val boxRect = RectF()
        val badgeRect = RectF()

        for (node in nodes) {
            val left = (node.left * scaleX).coerceIn(0f, maxW)
            val top = (node.top * scaleY).coerceIn(0f, maxH)
            val right = (node.right * scaleX).coerceIn(0f, maxW)
            val bottom = (node.bottom * scaleY).coerceIn(0f, maxH)
            if (right <= left || bottom <= top) continue

            val color = MARK_COLORS[(node.index - 1).coerceAtLeast(0) % MARK_COLORS.size]
            boxPaint.color = color
            badgeFillPaint.color = color

            boxRect.set(left, top, right, bottom)
            canvas.drawRect(boxRect, boxPaint)

            val label = "[${node.index}]"
            val textWidth = textPaint.measureText(label)
            val pillWidth = (textWidth + padH * 2f).coerceAtMost(maxW)

            val badgeLeft = left.coerceIn(0f, (maxW - pillWidth).coerceAtLeast(0f))
            val preferredTop = if (top >= pillHeight) top - pillHeight else top
            val badgeTop = preferredTop.coerceIn(0f, (maxH - pillHeight).coerceAtLeast(0f))
            val badgeRight = (badgeLeft + pillWidth).coerceAtMost(maxW)
            val badgeBottom = (badgeTop + pillHeight).coerceAtMost(maxH)

            badgeRect.set(badgeLeft, badgeTop, badgeRight, badgeBottom)
            canvas.drawRoundRect(badgeRect, cornerRadius, cornerRadius, badgeFillPaint)
            canvas.drawRoundRect(badgeRect, cornerRadius, cornerRadius, badgeBorderPaint)

            val textX = badgeLeft + padH
            val textBaseline = badgeTop + padV - fontMetrics.ascent
            canvas.drawText(label, textX, textBaseline, textPaint)
        }
    }

    private companion object {
        val MARK_COLORS = intArrayOf(
            Color.rgb(229, 57, 53),   // Red
            Color.rgb(30, 136, 229),  // Blue
            Color.rgb(67, 160, 71),   // Green
            Color.rgb(245, 124, 0),   // Orange
            Color.rgb(142, 36, 170),  // Purple
            Color.rgb(0, 137, 123),   // Teal
            Color.rgb(216, 27, 96),   // Magenta
            Color.rgb(57, 73, 171),   // Indigo
        )
    }
}
