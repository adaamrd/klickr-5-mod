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
package com.buzbuz.smartautoclicker.core.common.permissions.domain

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.ContentResolver
import android.os.Build
import android.provider.Settings

import androidx.test.core.app.ApplicationProvider

import com.buzbuz.smartautoclicker.core.base.data.AppComponentsProvider

import io.mockk.every
import io.mockk.mockk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class AutoAccessibilityEnablerTest {

    private lateinit var application: Application
    private val mockAppComponentsProvider: AppComponentsProvider = mockk()
    private lateinit var enabler: AutoAccessibilityEnabler

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        every { mockAppComponentsProvider.klickrServiceComponentName } returns KLICKR_COMPONENT
        enabler = AutoAccessibilityEnabler(application, mockAppComponentsProvider)
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent handles null string`() {
        assertEquals(
            FULL_KLICKR_NAME,
            appendAccessibilityServiceIfAbsent(null, KLICKR_COMPONENT),
        )
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent handles empty and blank strings`() {
        assertEquals(
            FULL_KLICKR_NAME,
            appendAccessibilityServiceIfAbsent("", KLICKR_COMPONENT),
        )
        assertEquals(
            FULL_KLICKR_NAME,
            appendAccessibilityServiceIfAbsent("   :  ", KLICKR_COMPONENT),
        )
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent preserves single other service`() {
        assertEquals(
            "$OTHER_SERVICE_A:$FULL_KLICKR_NAME",
            appendAccessibilityServiceIfAbsent(OTHER_SERVICE_A, KLICKR_COMPONENT),
        )
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent preserves multi-service list and trims blank segments`() {
        val raw = " $OTHER_SERVICE_A : : $OTHER_SERVICE_B "

        assertEquals(
            "$OTHER_SERVICE_A:$OTHER_SERVICE_B:$FULL_KLICKR_NAME",
            appendAccessibilityServiceIfAbsent(raw, KLICKR_COMPONENT),
        )
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent returns null when short name already present`() {
        val raw = "$OTHER_SERVICE_A:$SHORT_KLICKR_NAME:$OTHER_SERVICE_B"

        assertNull(appendAccessibilityServiceIfAbsent(raw, KLICKR_COMPONENT))
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent returns null when full name already present`() {
        val raw = "$OTHER_SERVICE_A:$FULL_KLICKR_NAME"

        assertNull(appendAccessibilityServiceIfAbsent(raw, KLICKR_COMPONENT))
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent supports custom package suffix`() {
        val debugComponent = ComponentName(
            "com.buzbuz.smartautoclicker.debug",
            "com.buzbuz.smartautoclicker.SmartAutoClickerService",
        )

        assertEquals(
            "$OTHER_SERVICE_A:${debugComponent.flattenToString()}",
            appendAccessibilityServiceIfAbsent(OTHER_SERVICE_A, debugComponent),
        )
    }

    @Test
    fun `hasWriteSecureSettingsPermission reflects granted state`() {
        shadowOf(application).denyPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        assertFalse(enabler.hasWriteSecureSettingsPermission())

        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        assertTrue(enabler.hasWriteSecureSettingsPermission())
    }

    @Test
    fun `ensureEnabled returns PermissionMissing without touching settings when permission denied`() {
        shadowOf(application).denyPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess()

        val result = enabler.ensureEnabled(settings)

        assertEquals(AutoAccessibilityEnableResult.PermissionMissing, result)
        assertEquals(0, settings.stringWrites.size)
        assertEquals(0, settings.intWrites.size)
    }

    @Test
    fun `ensureEnabled appends service preserving others and sets ACCESSIBILITY_ENABLED to 1`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = "$OTHER_SERVICE_A:$OTHER_SERVICE_B",
            initialInt = 0,
        )

        val result = enabler.ensureEnabled(settings)

        assertEquals(AutoAccessibilityEnableResult.Enabled, result)
        assertEquals(
            mapOf(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES to "$OTHER_SERVICE_A:$OTHER_SERVICE_B:$FULL_KLICKR_NAME"),
            settings.stringWrites,
        )
        assertEquals(mapOf(Settings.Secure.ACCESSIBILITY_ENABLED to 1), settings.intWrites)
    }

    @Test
    fun `ensureEnabled returns AlreadyEnabled without writing when short name present and master enabled`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = "$OTHER_SERVICE_A:$SHORT_KLICKR_NAME",
            initialInt = 1,
        )

        val result = enabler.ensureEnabled(settings)

        assertEquals(AutoAccessibilityEnableResult.AlreadyEnabled, result)
        assertTrue(settings.stringWrites.isEmpty())
        assertTrue(settings.intWrites.isEmpty())
    }

    @Test
    fun `ensureEnabled only enables master flag when full name already present and master disabled`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = FULL_KLICKR_NAME,
            initialInt = 0,
        )

        val result = enabler.ensureEnabled(settings)

        assertEquals(AutoAccessibilityEnableResult.Enabled, result)
        assertTrue(settings.stringWrites.isEmpty())
        assertEquals(mapOf(Settings.Secure.ACCESSIBILITY_ENABLED to 1), settings.intWrites)
    }

    @Test
    fun `ensureEnabled returns HyperOsSecurityBlocked on SecurityException`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            throwOnPutString = SecurityException("WRITE_SECURE_SETTINGS denied by MIUI"),
        )

        val result = enabler.ensureEnabled(settings)

        assertTrue(result is AutoAccessibilityEnableResult.HyperOsSecurityBlocked)
        val blocked = result as AutoAccessibilityEnableResult.HyperOsSecurityBlocked
        assertTrue(blocked.guidance.contains("USB debugging (Security settings)"))
        assertTrue(blocked.guidance.contains("reboot", ignoreCase = true))
        assertEquals("WRITE_SECURE_SETTINGS denied by MIUI", blocked.errorMessage)
    }

    @Test
    fun `ensureEnabled returns Failed when putString returns false`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(putStringResult = false)

        val result = enabler.ensureEnabled(settings)

        assertTrue(result is AutoAccessibilityEnableResult.Failed)
    }

    private class FakeSecureSettingsAccess(
        private var initialString: String? = null,
        private var initialInt: Int = 0,
        private val putStringResult: Boolean = true,
        private val throwOnPutString: Throwable? = null,
    ) : SecureSettingsAccess {
        val stringWrites = mutableMapOf<String, String>()
        val intWrites = mutableMapOf<String, Int>()

        override fun getString(resolver: ContentResolver, name: String): String? = initialString

        override fun putString(resolver: ContentResolver, name: String, value: String): Boolean {
            throwOnPutString?.let { throw it }
            if (!putStringResult) return false
            initialString = value
            stringWrites[name] = value
            return true
        }

        override fun getInt(resolver: ContentResolver, name: String, defaultValue: Int): Int = initialInt

        override fun putInt(resolver: ContentResolver, name: String, value: Int): Boolean {
            initialInt = value
            intWrites[name] = value
            return true
        }
    }

    private companion object {
        val KLICKR_COMPONENT = ComponentName(
            "com.buzbuz.smartautoclicker",
            "com.buzbuz.smartautoclicker.SmartAutoClickerService",
        )
        val FULL_KLICKR_NAME: String = KLICKR_COMPONENT.flattenToString()
        val SHORT_KLICKR_NAME: String = KLICKR_COMPONENT.flattenToShortString()
        const val OTHER_SERVICE_A = "com.example.a/com.example.a.ServiceA"
        const val OTHER_SERVICE_B = "com.example.b/.ServiceB"
    }
}
