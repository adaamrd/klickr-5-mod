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
package com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku

import android.os.Build
import android.os.Bundle
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku.ShizukuShellUserService.CommandOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class ShizukuShellUserServiceTest {

    @Test
    fun `buildGrantCommand builds exact allowlisted command for each GrantCommandType`() {
        val pkg = "  com.buzbuz.smartautoclicker.debug  "

        assertEquals(
            "pm grant com.buzbuz.smartautoclicker.debug android.permission.WRITE_SECURE_SETTINGS",
            ShizukuShellUserService.buildGrantCommand(pkg, GrantCommandType.WRITE_SECURE_SETTINGS),
        )
        assertEquals(
            "appops set com.buzbuz.smartautoclicker.debug ACCESS_RESTRICTED_SETTINGS allow",
            ShizukuShellUserService.buildGrantCommand(pkg, GrantCommandType.ACCESS_RESTRICTED_SETTINGS),
        )
        assertEquals(
            "appops set com.buzbuz.smartautoclicker.debug RUN_ANY_IN_BACKGROUND allow",
            ShizukuShellUserService.buildGrantCommand(pkg, GrantCommandType.RUN_ANY_IN_BACKGROUND),
        )
        assertEquals(
            "appops set com.buzbuz.smartautoclicker.debug PROJECT_MEDIA allow",
            ShizukuShellUserService.buildGrantCommand(pkg, GrantCommandType.PROJECT_MEDIA),
        )
    }

    @Test
    fun `buildGrantCommand rejects unsafe package names for all GrantCommandType values`() {
        val unsafePackages = listOf(
            "",
            "   ",
            "com.example; rm -rf /",
            "com.example && id",
            "123.invalid",
            "com.example.",
        )

        for (type in GrantCommandType.entries) {
            for (unsafe in unsafePackages) {
                try {
                    ShizukuShellUserService.buildGrantCommand(unsafe, type)
                    fail("Expected IllegalArgumentException for type=$type package='$unsafe'")
                } catch (_: IllegalArgumentException) {
                    // Expected rejection.
                }
            }
        }
    }

    @Test
    fun `buildGrantCommands uses provided package name for all four commands`() {
        val pkg = "com.buzbuz.smartautoclicker.debug"

        val commands = ShizukuShellUserService.buildGrantCommands(pkg)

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
    fun `buildCoreGrantCommands and buildOptionalGrantCommands split core and PROJECT_MEDIA`() {
        val pkg = "com.buzbuz.smartautoclicker.debug"

        assertEquals(
            listOf(
                "pm grant com.buzbuz.smartautoclicker.debug android.permission.WRITE_SECURE_SETTINGS",
                "appops set com.buzbuz.smartautoclicker.debug ACCESS_RESTRICTED_SETTINGS allow",
                "appops set com.buzbuz.smartautoclicker.debug RUN_ANY_IN_BACKGROUND allow",
            ),
            ShizukuShellUserService.buildCoreGrantCommands(pkg),
        )
        assertEquals(
            listOf("appops set com.buzbuz.smartautoclicker.debug PROJECT_MEDIA allow"),
            ShizukuShellUserService.buildOptionalGrantCommands(pkg),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `buildGrantCommands rejects unsafe package names`() {
        ShizukuShellUserService.buildGrantCommands("com.example; rm -rf /")
    }

    @Test
    fun `commandOutputFromBundle handles null and populated bundles`() {
        val nullOutput = ShizukuShellUserService.commandOutputFromBundle(null)
        assertEquals(-1, nullOutput.exitCode)
        assertTrue(nullOutput.stderr.isNotBlank())

        val bundle = Bundle().apply {
            putInt(ShizukuShellUserService.KEY_EXIT_CODE, 0)
            putString(ShizukuShellUserService.KEY_STDOUT, "ok")
            putString(ShizukuShellUserService.KEY_STDERR, "")
        }
        assertEquals(CommandOutput(0, "ok", ""), ShizukuShellUserService.commandOutputFromBundle(bundle))
    }

    @Test
    fun `isHyperOsSecurityBlocked detects all expected denial markers case-insensitively`() {
        assertTrue(ShizukuShellUserService.isHyperOsSecurityBlocked("java.lang.SecurityException: denied", ""))
        assertTrue(ShizukuShellUserService.isHyperOsSecurityBlocked("", "requires GRANT_RUNTIME_PERMISSIONS"))
        assertTrue(ShizukuShellUserService.isHyperOsSecurityBlocked("", "Permission Denial: starting"))
        assertTrue(ShizukuShellUserService.isHyperOsSecurityBlocked("Operation not allowed", ""))
        assertFalse(ShizukuShellUserService.isHyperOsSecurityBlocked("Success", ""))
    }

    @Test
    fun `classifyCommandResults returns Success when all exit codes are zero`() {
        val result = ShizukuShellUserService.classifyCommandResults(
            listOf(
                CommandOutput(0, "granted", ""),
                CommandOutput(0, "", ""),
                CommandOutput(0, "done", ""),
            ),
        )

        assertTrue(result is PrivilegeGrantResult.Success)
        val success = result as PrivilegeGrantResult.Success
        assertEquals(0, success.exitCode)
        assertEquals("granted\ndone", success.stdout)
        assertEquals("", success.stderr)
    }

    @Test
    fun `classifyCommandResults returns HyperOsSecurityBlocked when stderr reports denial`() {
        val result = ShizukuShellUserService.classifyCommandResults(
            listOf(
                CommandOutput(
                    exitCode = 255,
                    stdout = "",
                    stderr = "SecurityException: grantRuntimePermission requires GRANT_RUNTIME_PERMISSIONS",
                ),
                CommandOutput(0, "", ""),
                CommandOutput(0, "", ""),
            ),
        )

        assertTrue(result is PrivilegeGrantResult.HyperOsSecurityBlocked)
        val blocked = result as PrivilegeGrantResult.HyperOsSecurityBlocked
        assertTrue(blocked.guidance.contains("USB debugging (Security settings)"))
        assertTrue(blocked.guidance.contains("reboot", ignoreCase = true))
        assertEquals(255, blocked.exitCode)
    }

    @Test
    fun `classifyCommandResults returns HyperOsSecurityBlocked even on exit zero with stderr SecurityException`() {
        val result = ShizukuShellUserService.classifyCommandResults(
            listOf(
                CommandOutput(0, "", "java.lang.SecurityException: blocked by OEM"),
            ),
        )

        assertTrue(result is PrivilegeGrantResult.HyperOsSecurityBlocked)
    }

    @Test
    fun `classifyCommandResults returns Failed on generic non-zero exit code`() {
        val result = ShizukuShellUserService.classifyCommandResults(
            listOf(
                CommandOutput(0, "", ""),
                CommandOutput(1, "", "Unknown operation: ACCESS_RESTRICTED_SETTINGS"),
                CommandOutput(0, "", ""),
            ),
        )

        assertTrue(result is PrivilegeGrantResult.Failed)
        val failed = result as PrivilegeGrantResult.Failed
        assertEquals(1, failed.exitCode)
        assertTrue(failed.message.contains("ACCESS_RESTRICTED_SETTINGS"))
    }

    @Test
    fun `classifyBatchGrantResults succeeds when core succeeds and optional PROJECT_MEDIA fails`() {
        val result = ShizukuShellUserService.classifyBatchGrantResults(
            coreResults = listOf(
                CommandOutput(0, "core1", ""),
                CommandOutput(0, "core2", ""),
                CommandOutput(0, "core3", ""),
            ),
            optionalResults = listOf(
                CommandOutput(255, "", "java.lang.SecurityException: PROJECT_MEDIA not allowed"),
            ),
        )

        assertTrue(result is PrivilegeGrantResult.Success)
        val success = result as PrivilegeGrantResult.Success
        assertEquals(0, success.exitCode)
        assertEquals("core1\ncore2\ncore3", success.stdout)
        assertTrue(success.stderr.contains("PROJECT_MEDIA not allowed"))
    }

    @Test
    fun `classifyBatchGrantResults preserves core Failed even when optional has SecurityException`() {
        val result = ShizukuShellUserService.classifyBatchGrantResults(
            coreResults = listOf(
                CommandOutput(0, "", ""),
                CommandOutput(1, "", "Unknown operation: ACCESS_RESTRICTED_SETTINGS"),
                CommandOutput(0, "", ""),
            ),
            optionalResults = listOf(
                CommandOutput(255, "", "java.lang.SecurityException: PROJECT_MEDIA not allowed"),
            ),
        )

        assertTrue(result is PrivilegeGrantResult.Failed)
        assertEquals(1, (result as PrivilegeGrantResult.Failed).exitCode)
    }

    @Test
    fun `executeShellCommand rejects blank command without spawning shell`() {
        val output = ShizukuShellUserService.executeShellCommand("   ")

        assertEquals(-1, output.exitCode)
        assertEquals("", output.stdout)
        assertTrue(output.stderr.isNotBlank())
    }

    @Test
    fun `parseAllowlistedCommand accepts all exact allowlisted forms`() {
        val pkg = "com.buzbuz.smartautoclicker"
        assertEquals(
            listOf("pm", "list", "users"),
            ShizukuShellUserService.parseAllowlistedCommand("pm list users"),
        )
        assertEquals(
            listOf("pm", "grant", pkg, "android.permission.WRITE_SECURE_SETTINGS"),
            ShizukuShellUserService.parseAllowlistedCommand("pm grant $pkg android.permission.WRITE_SECURE_SETTINGS"),
        )
        assertEquals(
            listOf("appops", "set", pkg, "ACCESS_RESTRICTED_SETTINGS", "allow"),
            ShizukuShellUserService.parseAllowlistedCommand("appops set $pkg ACCESS_RESTRICTED_SETTINGS allow"),
        )
        assertEquals(
            listOf("appops", "set", pkg, "RUN_ANY_IN_BACKGROUND", "allow"),
            ShizukuShellUserService.parseAllowlistedCommand("appops set $pkg RUN_ANY_IN_BACKGROUND allow"),
        )
        assertEquals(
            listOf("appops", "set", pkg, "PROJECT_MEDIA", "allow"),
            ShizukuShellUserService.parseAllowlistedCommand("appops set $pkg PROJECT_MEDIA allow"),
        )
        assertEquals(
            listOf("pm", "install-existing", "--user", "10", pkg),
            ShizukuShellUserService.parseAllowlistedCommand("pm install-existing --user 10 $pkg"),
        )
        assertEquals(
            listOf("pm", "grant", "--user", "10", pkg, "android.permission.WRITE_SECURE_SETTINGS"),
            ShizukuShellUserService.parseAllowlistedCommand("pm grant --user 10 $pkg android.permission.WRITE_SECURE_SETTINGS"),
        )
        assertEquals(
            listOf("appops", "set", "--user", "10", pkg, "ACCESS_RESTRICTED_SETTINGS", "allow"),
            ShizukuShellUserService.parseAllowlistedCommand("appops set --user 10 $pkg ACCESS_RESTRICTED_SETTINGS allow"),
        )
        assertEquals(
            listOf("appops", "set", "--user", "10", pkg, "RUN_ANY_IN_BACKGROUND", "allow"),
            ShizukuShellUserService.parseAllowlistedCommand("appops set --user 10 $pkg RUN_ANY_IN_BACKGROUND allow"),
        )
        assertEquals(
            listOf("appops", "set", "--user", "10", pkg, "PROJECT_MEDIA", "allow"),
            ShizukuShellUserService.parseAllowlistedCommand("appops set --user 10 $pkg PROJECT_MEDIA allow"),
        )
        assertEquals(
            listOf("mkdir", "-p", "/storage/emulated/10/Download/KlickrSync"),
            ShizukuShellUserService.parseAllowlistedCommand("mkdir -p /storage/emulated/10/Download/KlickrSync"),
        )
        assertEquals(
            listOf(
                "cp",
                "-f",
                "/storage/emulated/0/Download/KlickrSync/klickr_settings.json",
                "/storage/emulated/10/Download/KlickrSync/klickr_settings.json",
            ),
            ShizukuShellUserService.parseAllowlistedCommand(
                "cp -f /storage/emulated/0/Download/KlickrSync/klickr_settings.json /storage/emulated/10/Download/KlickrSync/klickr_settings.json",
            ),
        )
    }

    @Test
    fun `parseAllowlistedCommand and executeShellCommand reject arbitrary or malformed commands`() {
        val pkg = "com.buzbuz.smartautoclicker"
        val rejected = listOf(
            "sh -c id",
            "rm -rf /",
            "pm list users; id",
            "pm list users\nid",
            "pm  list users",
            " pm list users",
            "pm grant $pkg android.permission.READ_CONTACTS",
            "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS && id",
            "appops set $pkg SYSTEM_ALERT_WINDOW allow",
            "appops set $pkg PROJECT_MEDIA ignore",
            "pm install-existing --user 0 $pkg",
            "pm install-existing --user 010 $pkg",
            "pm install-existing --user 100000 $pkg",
            "pm install-existing --user 10 com.bad;id",
            "mkdir -p /storage/emulated/0/Download/KlickrSync",
            "mkdir -p /storage/emulated/10/Download/Other",
            "cp -f /storage/emulated/0/Download/KlickrSync/../x /storage/emulated/10/Download/KlickrSync/../x",
            "cp -f /storage/emulated/0/Download/KlickrSync/a.json /storage/emulated/10/Download/KlickrSync/b.json",
            "cp -f /storage/emulated/10/Download/KlickrSync/a.json /storage/emulated/10/Download/KlickrSync/a.json",
            "cp -f /storage/emulated/0/Download/KlickrSync/a.json /storage/emulated/0/Download/KlickrSync/a.json",
            "cp -f /storage/emulated/0/Download/KlickrSync/. /storage/emulated/10/Download/KlickrSync/.",
            "cp -f /storage/emulated/0/Download/KlickrSync/.. /storage/emulated/10/Download/KlickrSync/..",
        )

        for (command in rejected) {
            assertEquals("Expected null for '$command'", null, ShizukuShellUserService.parseAllowlistedCommand(command))
            val output = ShizukuShellUserService.executeShellCommand(command)
            assertEquals("Expected -1 for '$command'", -1, output.exitCode)
            assertEquals("Command rejected by allowlist.", output.stderr)
        }
    }
}
