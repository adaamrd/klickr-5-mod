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
package com.buzbuz.smartautoclicker.core.common.permissions.domain.model

import android.content.ComponentName
import android.content.Context
import android.os.Build

import androidx.test.core.app.ApplicationProvider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class PermissionAccessibilityServiceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val componentName = ComponentName(
        "com.buzbuz.smartautoclicker",
        "com.buzbuz.smartautoclicker.SmartAutoClickerService",
    )

    @Test
    fun `toString includes short component name and optional flag without invoking isServiceRunning`() {
        var calls = 0
        val requiredPermission = PermissionAccessibilityService(
            componentName = componentName,
            isServiceRunning = {
                calls++
                true
            },
        )
        val optionalPermission = PermissionAccessibilityService(
            componentName = componentName,
            isServiceRunning = {
                calls++
                true
            },
            optional = true,
        )

        val expectedShort = componentName.flattenToShortString()
        assertEquals(
            "PermissionAccessibilityService(componentName=$expectedShort, optional=false)",
            requiredPermission.toString(),
        )
        assertEquals(
            "PermissionAccessibilityService(componentName=$expectedShort, optional=true)",
            optionalPermission.toString(),
        )
        assertEquals(0, calls)
    }

    @Test
    fun `checkIfGranted delegates to isServiceRunning`() {
        var isRunning = false
        val permission = PermissionAccessibilityService(
            componentName = componentName,
            isServiceRunning = { isRunning },
        )

        assertFalse(permission.checkIfGranted(context))

        isRunning = true
        assertTrue(permission.checkIfGranted(context))
    }

    @Test
    fun `structural equality is preserved`() {
        val isServiceRunning = { true }

        assertEquals(
            PermissionAccessibilityService(componentName, isServiceRunning),
            PermissionAccessibilityService(componentName, isServiceRunning, optional = false),
        )
    }
}
