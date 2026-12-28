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
package com.buzbuz.smartautoclicker.feature.launcher.domain.usecase

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.os.Build

import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider

import com.buzbuz.smartautoclicker.core.base.data.AppComponentsProvider
import com.buzbuz.smartautoclicker.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import com.buzbuz.smartautoclicker.core.common.permissions.domain.PermissionsController
import com.buzbuz.smartautoclicker.core.common.permissions.domain.model.Permission
import com.buzbuz.smartautoclicker.core.common.permissions.domain.model.PermissionAccessibilityService
import com.buzbuz.smartautoclicker.core.common.permissions.domain.model.PermissionOverlay
import com.buzbuz.smartautoclicker.core.common.permissions.domain.model.PermissionPostNotification

import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.slot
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
@Config(sdk = [Build.VERSION_CODES.Q], application = Application::class)
class ServicePermissionsUseCaseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val serviceComponentName = ComponentName(
        "com.buzbuz.smartautoclicker",
        "com.buzbuz.smartautoclicker.SmartAutoClickerService",
    )

    private val mockAppComponentsProvider: AppComponentsProvider = mockk {
        every { klickrServiceComponentName } returns serviceComponentName
    }
    private val mockServiceConnection: LocalAccessibilityServiceConnection = mockk {
        every { isServiceStarted() } returns false
    }
    private val mockPermissionsController: PermissionsController = mockk()
    private val mockActivity: ComponentActivity = mockk()
    private val requestedPermission = slot<Permission>()

    private lateinit var useCase: ServicePermissionsUseCase

    @Before
    fun setUp() {
        justRun { mockPermissionsController.startPermissionUiFlow(any(), capture(requestedPermission)) }
        useCase = ServicePermissionsUseCase(
            context = context,
            appComponentsProvider = mockAppComponentsProvider,
            serviceConnection = mockServiceConnection,
            permissionsController = mockPermissionsController,
        )
    }

    @Test
    fun `getStates returns all permissions and delegates accessibility status to serviceConnection`() {
        val initialStates = useCase.getStates()

        assertEquals(ServicePermission.entries, initialStates.map { it.permission })
        assertFalse(initialStates.first { it.permission == ServicePermission.ACCESSIBILITY_SERVICE }.isGranted)
        assertTrue(initialStates.first { it.permission == ServicePermission.NOTIFICATION }.isGranted)

        every { mockServiceConnection.isServiceStarted() } returns true
        val updatedStates = useCase.getStates()

        assertTrue(updatedStates.first { it.permission == ServicePermission.ACCESSIBILITY_SERVICE }.isGranted)
        verify(exactly = 2) { mockServiceConnection.isServiceStarted() }
    }

    @Test
    fun `request accessibility service delegates isServiceRunning via lambda without invoking on toString`() {
        useCase.request(mockActivity, ServicePermission.ACCESSIBILITY_SERVICE)

        val permission = requestedPermission.captured
        assertTrue(permission is PermissionAccessibilityService)
        verify(exactly = 0) { mockServiceConnection.isServiceStarted() }

        assertEquals(
            "PermissionAccessibilityService(componentName=${serviceComponentName.flattenToShortString()}, optional=false)",
            permission.toString(),
        )
        verify(exactly = 0) { mockServiceConnection.isServiceStarted() }

        assertFalse(permission.checkIfGranted(context))
        every { mockServiceConnection.isServiceStarted() } returns true
        assertTrue(permission.checkIfGranted(context))
        verify(exactly = 2) { mockServiceConnection.isServiceStarted() }
    }

    @Test
    fun `request overlay and notification forward the expected permission models`() {
        useCase.request(mockActivity, ServicePermission.OVERLAY)
        assertEquals(PermissionOverlay(), requestedPermission.captured)

        useCase.request(mockActivity, ServicePermission.NOTIFICATION)
        assertEquals(PermissionPostNotification(optional = true), requestedPermission.captured)
    }
}
