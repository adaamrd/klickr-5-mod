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
package com.buzbuz.smartautoclicker.feature.launcher.ui.settings.permissions

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider

import com.buzbuz.smartautoclicker.core.base.data.AppComponentsProvider
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermission
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermissionState
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermissionsUseCase

import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify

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
class PermissionsViewModelTest {

    private val mockServicePermissions: ServicePermissionsUseCase = mockk()
    private val mockAppComponentsProvider: AppComponentsProvider = mockk()
    private val mockPowerManager: PowerManager = mockk()
    private val mockAccessibilityManager: AccessibilityManager = mockk()

    private lateinit var context: Context
    private lateinit var serviceComponentName: ComponentName
    private lateinit var viewModel: PermissionsViewModel

    @Before
    fun setUp() {
        val baseContext: Context = ApplicationProvider.getApplicationContext()
        context = TestSystemServiceContext(
            base = baseContext,
            powerManager = mockPowerManager,
            accessibilityManager = mockAccessibilityManager,
        )
        serviceComponentName = ComponentName(
            context.packageName,
            "com.buzbuz.smartautoclicker.SmartAutoClickerService",
        )
        every { mockAppComponentsProvider.klickrServiceComponentName } returns serviceComponentName
        every { mockPowerManager.isIgnoringBatteryOptimizations(any()) } returns false
        every { mockAccessibilityManager.getEnabledAccessibilityServiceList(any()) } returns emptyList()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, null)

        every { mockServicePermissions.getStates() } returns allGranted
        viewModel = PermissionsViewModel(context, mockAppComponentsProvider, mockServicePermissions)
    }

    @Test
    fun `uiState contains the permissions states`() {
        assertEquals(allGranted, viewModel.uiState.value)
    }

    @Test
    fun `refresh reads the permissions states again`() {
        val states = listOf(ServicePermissionState(ServicePermission.OVERLAY, isGranted = false))
        every { mockServicePermissions.getStates() } returns states

        viewModel.refresh()

        assertEquals(states, viewModel.uiState.value)
    }

    @Test
    fun `requestPermission starts the request of the permission`() {
        val activity: ComponentActivity = mockk()
        justRun { mockServicePermissions.request(any(), any()) }

        viewModel.requestPermission(activity, ServicePermission.NOTIFICATION)

        verify(exactly = 1) { mockServicePermissions.request(activity, ServicePermission.NOTIFICATION) }
    }

    @Test
    fun `diagnosticsState detects accessibility killed by system with full component name`() {
        every { mockServicePermissions.getStates() } returns listOf(
            ServicePermissionState(ServicePermission.ACCESSIBILITY_SERVICE, isGranted = false),
        )
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            serviceComponentName.flattenToString(),
        )

        viewModel.refresh()

        assertTrue(viewModel.diagnosticsState.value.isAccessibilityKilledBySystem)
    }

    @Test
    fun `diagnosticsState detects accessibility killed by system with short component name`() {
        every { mockServicePermissions.getStates() } returns listOf(
            ServicePermissionState(ServicePermission.ACCESSIBILITY_SERVICE, isGranted = false),
        )
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "com.other/.Svc:${serviceComponentName.flattenToShortString()}",
        )

        viewModel.refresh()

        assertTrue(viewModel.diagnosticsState.value.isAccessibilityKilledBySystem)
    }

    @Test
    fun `diagnosticsState is not killed when accessibility is granted`() {
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            serviceComponentName.flattenToString(),
        )

        viewModel.refresh()

        assertFalse(viewModel.diagnosticsState.value.isAccessibilityKilledBySystem)
    }

    @Test
    fun `diagnosticsState is not killed when service is not enabled in system`() {
        every { mockServicePermissions.getStates() } returns listOf(
            ServicePermissionState(ServicePermission.ACCESSIBILITY_SERVICE, isGranted = false),
        )
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            null,
        )

        viewModel.refresh()

        assertFalse(viewModel.diagnosticsState.value.isAccessibilityKilledBySystem)
    }

    @Test
    fun `refresh updates battery optimization exemption status`() {
        every { mockPowerManager.isIgnoringBatteryOptimizations(context.packageName) } returns true

        viewModel.refresh()

        assertTrue(viewModel.diagnosticsState.value.isIgnoringBatteryOptimizations)
    }

    private val allGranted: List<ServicePermissionState> =
        ServicePermission.entries.map { ServicePermissionState(it, isGranted = true) }

    private class TestSystemServiceContext(
        base: Context,
        private val powerManager: PowerManager,
        private val accessibilityManager: AccessibilityManager,
    ) : ContextWrapper(base) {
        override fun getSystemService(name: String): Any? = when (name) {
            Context.POWER_SERVICE -> powerManager
            Context.ACCESSIBILITY_SERVICE -> accessibilityManager
            else -> super.getSystemService(name)
        }
    }
}
