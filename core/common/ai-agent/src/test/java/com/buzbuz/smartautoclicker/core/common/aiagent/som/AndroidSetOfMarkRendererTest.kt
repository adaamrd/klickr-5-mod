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
import android.os.Build
import android.util.Base64

import androidx.test.ext.junit.runners.AndroidJUnit4

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.R])
class AndroidSetOfMarkRendererTest {

    @Test
    fun computeScaledDimensions_doesNotUpscaleSmallerImage() {
        assertEquals(640 to 360, computeScaledDimensions(640, 360, maxSidePx = 1080))
        assertEquals(1080 to 540, computeScaledDimensions(1080, 540, maxSidePx = 1080))
    }

    @Test
    fun computeScaledDimensions_preservesAspectRatioAndCapsMaxSide() {
        assertEquals(1080 to 486, computeScaledDimensions(2400, 1080, maxSidePx = 1080))
        assertEquals(486 to 1080, computeScaledDimensions(1080, 2400, maxSidePx = 1080))
        assertEquals(1080 to 1080, computeScaledDimensions(2000, 2000, maxSidePx = 1080))
    }

    @Test
    fun computeScaledDimensions_handlesZeroOrNegativeDimensions() {
        assertEquals(1 to 1, computeScaledDimensions(0, 100, maxSidePx = 1080))
        assertEquals(1 to 1, computeScaledDimensions(-5, -10, maxSidePx = 1080))
    }

    @Test
    fun render_producesNonEmptyJpegAndValidBase64WithoutRecyclingSource() {
        val source = Bitmap.createBitmap(2160, 1080, Bitmap.Config.ARGB_8888)
        val nodes = listOf(
            UiNodeElement(
                index = 1,
                text = "TopLeft",
                contentDesc = "",
                viewId = "com.app:id/tl",
                className = "android.widget.Button",
                clickable = true,
                editable = false,
                scrollable = false,
                left = 0,
                top = 0,
                right = 200,
                bottom = 120,
            ),
            UiNodeElement(
                index = 2,
                text = "BottomRight",
                contentDesc = "",
                viewId = "com.app:id/br",
                className = "android.widget.Button",
                clickable = true,
                editable = false,
                scrollable = false,
                left = 2000,
                top = 980,
                right = 2160,
                bottom = 1080,
            ),
        )
        val renderer = AndroidSetOfMarkRenderer()

        val rendered = renderer.render(source = source, nodes = nodes, maxSidePx = 1080, jpegQuality = 70)

        assertEquals(1080, rendered.width)
        assertEquals(540, rendered.height)
        assertEquals(2160, rendered.sourceWidth)
        assertEquals(1080, rendered.sourceHeight)
        assertTrue(rendered.jpegBytes.isNotEmpty())
        assertTrue(rendered.base64.isNotEmpty())
        assertFalse(rendered.base64.contains('\n'))
        assertArrayEquals(rendered.jpegBytes, Base64.decode(rendered.base64, Base64.NO_WRAP))
        assertFalse(source.isRecycled)
    }
}
