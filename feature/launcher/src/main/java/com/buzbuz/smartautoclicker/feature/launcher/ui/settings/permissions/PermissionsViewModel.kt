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

import android.content.Context

import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModel

import com.buzbuz.smartautoclicker.core.base.data.AppComponentsProvider
import com.buzbuz.smartautoclicker.core.common.quality.domain.isAccessibilityServiceEnabledInSystem
import com.buzbuz.smartautoclicker.core.common.quality.domain.isIgnoringBatteryOptimizations
import com.buzbuz.smartautoclicker.core.common.quality.domain.isXiaomiDevice
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermission
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermissionState
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermissionsUseCase

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

import javax.inject.Inject

data class PermissionsDiagnosticsState(
    val isAccessibilityKilledBySystem: Boolean = false,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val isXiaomiDevice: Boolean = false,
)

@HiltViewModel
class PermissionsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val appComponentsProvider: AppComponentsProvider,
    private val servicePermissions: ServicePermissionsUseCase,
) : ViewModel() {

    private val initialStates: List<ServicePermissionState> = servicePermissions.getStates()

    private val _uiState: MutableStateFlow<List<ServicePermissionState>> =
        MutableStateFlow(initialStates)
    val uiState: StateFlow<List<ServicePermissionState>> = _uiState.asStateFlow()

    private val _diagnosticsState: MutableStateFlow<PermissionsDiagnosticsState> =
        MutableStateFlow(readDiagnosticsState(initialStates))
    val diagnosticsState: StateFlow<PermissionsDiagnosticsState> = _diagnosticsState.asStateFlow()

    /** The user may come back from the settings of the device, with a permission granted or revoked. */
    fun refresh() {
        val states = servicePermissions.getStates()
        _uiState.value = states
        _diagnosticsState.value = readDiagnosticsState(states)
    }

    fun requestPermission(activity: ComponentActivity, permission: ServicePermission) {
        servicePermissions.request(activity, permission)
    }

    private fun readDiagnosticsState(permissionStates: List<ServicePermissionState>): PermissionsDiagnosticsState {
        val isAccessibilityGranted = permissionStates
            .firstOrNull { it.permission == ServicePermission.ACCESSIBILITY_SERVICE }
            ?.isGranted ?: false
        val isEnabledInSystem = isAccessibilityServiceEnabledInSystem(
            context = context,
            componentName = appComponentsProvider.klickrServiceComponentName,
        )

        return PermissionsDiagnosticsState(
            isAccessibilityKilledBySystem = !isAccessibilityGranted && isEnabledInSystem,
            isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations(context),
            isXiaomiDevice = isXiaomiDevice(),
        )
    }
}
