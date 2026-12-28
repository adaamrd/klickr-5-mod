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
package com.buzbuz.smartautoclicker.core.common.quality.domain

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

import androidx.test.core.app.ApplicationProvider

import io.mockk.every
import io.mockk.mockk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class DeviceReliabilityAssistantTest {

    private val componentName = ComponentName(
        "com.buzbuz.smartautoclicker",
        "com.buzbuz.smartautoclicker.SmartAutoClickerService",
    )

    private lateinit var context: RecordingContext
    private lateinit var mockPowerManager: PowerManager
    private lateinit var mockAccessibilityManager: AccessibilityManager
    private val startedIntents = mutableListOf<Intent>()
    private var startActivityBehavior: (Intent) -> Unit = {}

    @Before
    fun setUp() {
        startedIntents.clear()
        startActivityBehavior = {}
        val baseContext: Context = ApplicationProvider.getApplicationContext()
        mockPowerManager = mockk {
            every { isIgnoringBatteryOptimizations(any()) } returns false
        }
        mockAccessibilityManager = mockk {
            every { getEnabledAccessibilityServiceList(any()) } returns emptyList()
        }
        context = RecordingContext(
            base = baseContext,
            powerManager = mockPowerManager,
            accessibilityManager = mockAccessibilityManager,
            onStartActivity = { intent ->
                startedIntents.add(intent)
                startActivityBehavior(intent)
            },
        )
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, null)
    }

    @Test
    fun `isServiceEnabledInSettings handles empty, single, multi, full, short, and mismatch`() {
        val full = componentName.flattenToString()
        val short = componentName.flattenToShortString()

        assertFalse(isServiceEnabledInSettings(null, componentName))
        assertFalse(isServiceEnabledInSettings("", componentName))
        assertFalse(isServiceEnabledInSettings("   ", componentName))
        assertTrue(isServiceEnabledInSettings(full, componentName))
        assertTrue(isServiceEnabledInSettings(short, componentName))
        assertTrue(isServiceEnabledInSettings("com.other/.Svc:$full:com.third/.Svc", componentName))
        assertTrue(isServiceEnabledInSettings("com.other/.Svc: $short :com.third/.Svc", componentName))
        assertFalse(isServiceEnabledInSettings("${short}Extra", componentName))
        assertFalse(isServiceEnabledInSettings("${full}2", componentName))
        assertFalse(isServiceEnabledInSettings("com.other/.SmartAutoClickerService", componentName))
        assertFalse(isServiceEnabledInSettings("com.buzbuz.smartautoclicker/.OtherService", componentName))
    }

    @Test
    fun `isXiaomiDevice matches xiaomi redmi and poco case-insensitively`() {
        assertTrue(isXiaomiDevice("Xiaomi"))
        assertTrue(isXiaomiDevice("xiaomi"))
        assertTrue(isXiaomiDevice("REDMI"))
        assertTrue(isXiaomiDevice("Poco"))
        assertFalse(isXiaomiDevice("Google"))
        assertFalse(isXiaomiDevice("samsung"))
        assertFalse(isXiaomiDevice(null))
    }

    @Test
    fun `isAccessibilityServiceEnabledInSystem checks Settings Secure then AccessibilityManager`() {
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            componentName.flattenToShortString(),
        )
        assertTrue(isAccessibilityServiceEnabledInSystem(context, componentName))

        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "com.other/.Svc",
        )
        assertFalse(isAccessibilityServiceEnabledInSystem(context, componentName))

        val serviceInfo = ServiceInfo().apply {
            packageName = componentName.packageName
            name = componentName.className
        }
        val resolveInfo = ResolveInfo().apply { this.serviceInfo = serviceInfo }
        val accessibilityServiceInfo = mockk<AccessibilityServiceInfo> {
            every { getResolveInfo() } returns resolveInfo
        }
        every {
            mockAccessibilityManager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        } returns listOf(accessibilityServiceInfo)

        assertTrue(isAccessibilityServiceEnabledInSystem(context, componentName))
    }

    @Test
    fun `openAppDetailsSettings launches package-scoped app details intent`() {
        assertTrue(openAppDetailsSettings(context))
        assertEquals(1, startedIntents.size)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, startedIntents[0].action)
        assertEquals(Uri.parse("package:${context.packageName}"), startedIntents[0].data)
        assertTrue(startedIntents[0].flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun `openIgnoreBatteryOptimizationsSettings falls back from request to list to app details`() {
        startActivityBehavior = {
            if (startedIntents.size <= 2) throw ActivityNotFoundException()
        }

        assertTrue(openIgnoreBatteryOptimizationsSettings(context))
        assertEquals(3, startedIntents.size)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, startedIntents[0].action)
        assertEquals(Uri.parse("package:${context.packageName}"), startedIntents[0].data)
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, startedIntents[1].action)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, startedIntents[2].action)
    }

    @Test
    fun `openIgnoreBatteryOptimizationsSettings skips request intent when already ignoring`() {
        every { mockPowerManager.isIgnoringBatteryOptimizations(context.packageName) } returns true

        assertTrue(openIgnoreBatteryOptimizationsSettings(context))
        assertEquals(1, startedIntents.size)
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, startedIntents[0].action)
    }

    @Test
    fun `openHyperOsAutostartSettings follows full fallback chain down to app details`() {
        startActivityBehavior = {
            if (startedIntents.size <= 3) throw ActivityNotFoundException()
        }

        assertTrue(openHyperOsAutostartSettings(context))
        assertEquals(4, startedIntents.size)
        assertEquals(
            ComponentName(MIUI_SECURITY_CENTER_PKG, MIUI_AUTOSTART_ACTIVITY),
            startedIntents[0].component,
        )
        assertEquals(MIUI_AUTOSTART_ACTION, startedIntents[1].action)
        assertEquals(
            ComponentName(MIUI_SECURITY_CENTER_PKG, MIUI_PERMISSIONS_EDITOR_ACTIVITY),
            startedIntents[2].component,
        )
        assertEquals(context.packageName, startedIntents[2].getStringExtra(MIUI_EXTRA_PACKAGE_NAME))
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, startedIntents[3].action)
    }

    private class RecordingContext(
        base: Context,
        private val powerManager: PowerManager,
        private val accessibilityManager: AccessibilityManager,
        private val onStartActivity: (Intent) -> Unit,
    ) : ContextWrapper(base) {
        override fun getSystemService(name: String): Any? = when (name) {
            Context.POWER_SERVICE -> powerManager
            Context.ACCESSIBILITY_SERVICE -> accessibilityManager
            else -> super.getSystemService(name)
        }

        override fun startActivity(intent: Intent) {
            onStartActivity(intent)
        }
    }
}
