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
package com.buzbuz.smartautoclicker.feature.overlay.config.smart.ui.common.position

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateFieldTest {

    @Test
    fun `toggle empty string and lone minus sign`() {
        assertEquals("-", toggleCoordinateSign(""))
        assertEquals("", toggleCoordinateSign("-"))
    }

    @Test
    fun `toggle positive and negative coordinates`() {
        assertEquals("-42", toggleCoordinateSign("42"))
        assertEquals("42", toggleCoordinateSign("-42"))
        assertEquals("-0", toggleCoordinateSign("0"))
        assertEquals("0", toggleCoordinateSign("-0"))
        assertEquals("-12345", toggleCoordinateSign("12345"))
        assertEquals("12345", toggleCoordinateSign("-12345"))
    }

    @Test
    fun `toggling twice restores valid coordinates`() {
        val samples = listOf("", "-", "0", "-0", "7", "-7", "42", "-42", "12345", "-12345")
        samples.forEach { sample ->
            assertEquals(sample, toggleCoordinateSign(toggleCoordinateSign(sample)))
        }
    }

    @Test
    fun `counter references are left untouched`() {
        assertEquals("{offset}", toggleCoordinateSign("{offset}"))
        assertEquals("{a}", toggleCoordinateSign("{a}"))
    }

    @Test
    fun `non numeric values are left untouched`() {
        assertEquals("abc", toggleCoordinateSign("abc"))
        assertEquals("--5", toggleCoordinateSign("--5"))
        assertEquals("12a", toggleCoordinateSign("12a"))
        assertEquals("{}", toggleCoordinateSign("{}"))
    }

    @Test
    fun `isCounterReference matches braced non empty names only`() {
        assertTrue("{offset}".isCounterReference())
        assertTrue("{a}".isCounterReference())

        assertFalse("".isCounterReference())
        assertFalse("{}".isCounterReference())
        assertFalse("42".isCounterReference())
        assertFalse("-42".isCounterReference())
        assertFalse("{unclosed".isCounterReference())
        assertFalse("unopened}".isCounterReference())
    }
}
