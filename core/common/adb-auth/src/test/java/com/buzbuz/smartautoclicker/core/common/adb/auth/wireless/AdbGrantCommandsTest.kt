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
package com.buzbuz.smartautoclicker.core.common.adb.auth.wireless

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbGrantCommandsTest {

    @Test
    fun buildCommands_usesExactPackageNameForAllFourGrants() {
        val commands = AdbGrantCommands.buildCommands("com.buzbuz.smartautoclicker.debug")

        assertEquals(
            listOf(
                "pm grant com.buzbuz.smartautoclicker.debug android.permission.WRITE_SECURE_SETTINGS",
                "appops set com.buzbuz.smartautoclicker.debug ACCESS_RESTRICTED_SETTINGS allow",
                "appops set com.buzbuz.smartautoclicker.debug RUN_ANY_IN_BACKGROUND allow",
                "appops set com.buzbuz.smartautoclicker.debug PROJECT_MEDIA allow",
            ),
            commands,
        )
    }

    @Test
    fun buildShellScript_includesAllFourExitMarkers() {
        val script = AdbGrantCommands.buildShellScript("com.buzbuz.smartautoclicker.debug")
        assertTrue(script.contains("PROJECT_MEDIA allow"))
        assertTrue(script.contains("__EXIT_3__"))
    }

    @Test
    fun parseResult_ignoresEchoedMarkersAndReturnsSuccessWhenAllZero() {
        val raw = buildString {
            appendLine("echo \"__EXIT_0__:\$?\"")
            appendLine("__EXIT_0__:0\r")
            appendLine("echo \"__EXIT_1__:\$?\"")
            appendLine("__EXIT_1__:0")
            appendLine("echo \"__EXIT_2__:\$?\"")
            appendLine("__EXIT_2__:0")
        }

        val result = AdbGrantCommands.parseResult(raw, expectedCommandCount = 3)
        assertTrue(result is PrivilegeGrantResult.Success)
        assertEquals(0, (result as PrivilegeGrantResult.Success).exitCode)
    }

    @Test
    fun parseResult_detectsHyperOsSecurityException() {
        val raw = buildString {
            appendLine("Security exception: grantRuntimePermission: Neither user 2000 nor current process has android.permission.GRANT_RUNTIME_PERMISSIONS.")
            appendLine("java.lang.SecurityException: grantRuntimePermission")
            appendLine("__EXIT_0__:255")
            appendLine("__EXIT_1__:0")
            appendLine("__EXIT_2__:0")
        }

        val result = AdbGrantCommands.parseResult(raw, expectedCommandCount = 3)
        assertTrue(result is PrivilegeGrantResult.HyperOsSecurityBlocked)
        val blocked = result as PrivilegeGrantResult.HyperOsSecurityBlocked
        assertTrue(blocked.guidance.contains("USB debugging (Security settings)"))
        assertEquals(255, blocked.exitCode)
    }

    @Test
    fun parseResult_failsWhenExitMarkersIncomplete() {
        val raw = "__EXIT_0__:0\n__EXIT_1__:0\n"
        val result = AdbGrantCommands.parseResult(raw, expectedCommandCount = 3)
        assertTrue(result is PrivilegeGrantResult.Failed)
    }

    @Test
    fun normalizePairCode_stripsWhitespaceAndDashesAndRejectsInvalid() {
        assertEquals("123456", AdbGrantCommands.normalizePairCode(" 123-456 "))
        assertEquals("009911", AdbGrantCommands.normalizePairCode("009 911"))
        assertNull(AdbGrantCommands.normalizePairCode("12345"))
        assertNull(AdbGrantCommands.normalizePairCode("12345a"))
        assertNull(AdbGrantCommands.normalizePairCode(""))
    }
}
