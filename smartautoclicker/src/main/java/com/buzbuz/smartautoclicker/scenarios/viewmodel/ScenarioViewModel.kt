/*
 * Copyright (C) 2024 Kevin Buzeau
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
package com.buzbuz.smartautoclicker.scenarios.viewmodel

import android.app.Activity
import android.content.Intent
import android.os.SystemClock

import androidx.activity.ComponentActivity
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.buzbuz.smartautoclicker.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState
import com.buzbuz.smartautoclicker.core.common.quality.domain.QualityRepository
import com.buzbuz.smartautoclicker.core.domain.model.scenario.Scenario
import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbScenario
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnableResult
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnabler
import com.buzbuz.smartautoclicker.core.common.permissions.domain.usecase.RequestServicePermissionsUseCase
import com.buzbuz.smartautoclicker.core.common.revenue.domain.IRevenueRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.UserConsentState
import com.buzbuz.smartautoclicker.core.common.tutorial.domain.TutorialRepository
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** ViewModel for the ScenarioActivity, starting the scenarios selected by the user. */
@HiltViewModel
class ScenarioViewModel @Inject constructor(
    private val revenueRepository: IRevenueRepository,
    private val qualityRepository: QualityRepository,
    private val requestServicePermissions: RequestServicePermissionsUseCase,
    private val settingsRepository: SettingsRepository,
    private val serviceConnection: LocalAccessibilityServiceConnection,
    private val startScenario: StartScenarioUseCase,
    private val tutorialRepository: TutorialRepository,
    private val autoAccessibilityEnabler: AutoAccessibilityEnabler,
    private val shizukuGranter: ShizukuPrivilegeGranter,
    private val wirelessGranter: WirelessAdbPrivilegeGranter,
) : ViewModel() {

    @VisibleForTesting
    internal var monotonicClockMs: () -> Long = { SystemClock.elapsedRealtime() }

    private var autoReconnectJob: Job? = null
    private var lastShizukuAttemptTimestampMs: Long? = null
    private var lastWirelessAttemptTimestampMs: Long? = null

    val userConsentState: StateFlow<UserConsentState> = revenueRepository.userConsentState
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserConsentState.UNKNOWN)

    fun isEntireScreenCaptureForced(): Boolean =
        settingsRepository.isEntireScreenCaptureForced()

    fun requestUserConsentIfNeeded(activity: Activity) {
        revenueRepository.refreshPurchases()
        revenueRepository.startUserConsentRequestUiFlowIfNeeded(activity)
    }

    fun refreshPurchaseState() {
        revenueRepository.refreshPurchases()
    }

    fun autoReconnectAccessibilityIfNeeded() {
        if (autoReconnectJob?.isActive == true) return
        if (serviceConnection.isServiceStarted()) return

        autoReconnectJob = viewModelScope.launch {
            runAutoReconnectFlow()
        }
    }

    private suspend fun runAutoReconnectFlow() {
        if (!settingsRepository.awaitAutoAccessibilityEnabled()) return
        if (serviceConnection.isServiceStarted()) return

        val result = autoAccessibilityEnabler.ensureEnabled(forceCycle = true)
        if (result !is AutoAccessibilityEnableResult.PermissionMissing &&
            result !is AutoAccessibilityEnableResult.HyperOsSecurityBlocked
        ) {
            return
        }

        // Only attempt Shizuku silently when already READY with permission granted;
        // never trigger a Shizuku permission popup from onResume.
        val shizukuStatus = shizukuGranter.refreshStatus()
        if (shizukuStatus == ShizukuStatus.READY && shizukuGranter.hasPermission()) {
            val now = monotonicClockMs()
            if (isCooldownElapsed(lastShizukuAttemptTimestampMs, now)) {
                lastShizukuAttemptTimestampMs = now
                if (shizukuGranter.grantPrivileges() is PrivilegeGrantResult.Success &&
                    !serviceConnection.isServiceStarted()
                ) {
                    autoAccessibilityEnabler.ensureEnabled(forceCycle = true, cooldownMs = 0L)
                }
            }
            return
        }

        if (settingsRepository.awaitAutoGrantWirelessBackupEnabled() &&
            shizukuStatus != ShizukuStatus.READY &&
            wirelessGranter.state.value is WirelessPairingState.Idle
        ) {
            val now = monotonicClockMs()
            if (isCooldownElapsed(lastWirelessAttemptTimestampMs, now)) {
                lastWirelessAttemptTimestampMs = now
                if (wirelessGranter.grantWithPairedConnection() is PrivilegeGrantResult.Success &&
                    !serviceConnection.isServiceStarted()
                ) {
                    autoAccessibilityEnabler.ensureEnabled(forceCycle = true, cooldownMs = 0L)
                }
            }
        }
    }

    private fun isCooldownElapsed(lastAttemptMs: Long?, nowMs: Long): Boolean =
        lastAttemptMs == null || (nowMs - lastAttemptMs) >= AUTO_GRANT_COOLDOWN_MS

    fun startPermissionFlowIfNeeded(activity: ComponentActivity, onAllGranted: () -> Unit) {
        requestServicePermissions(
            activity = activity,
            isServiceRunning = { serviceConnection.isServiceStarted() },
            onAllGranted = onAllGranted,
        )
    }

    fun startTroubleshootingFlowIfNeeded(activity: ComponentActivity, onCompleted: () -> Unit) {
        qualityRepository.startTroubleshootingUiFlowIfNeeded(activity, onCompleted)
    }

    /** @return true if the scenario is started, false if the foreground service permission is not granted. */
    fun loadSmartScenario(resultCode: Int, data: Intent, scenario: Scenario): Boolean =
        startScenario.startSmartScenario(resultCode, data, scenario)

    /** @return true if the scenario is started, false if the foreground service permission is not granted. */
    fun loadDumbScenario(scenario: DumbScenario): Boolean =
        startScenario.startDumbScenario(scenario)

    /** Stop the overlay UI and release all associated resources. */
    /**
     * Stop the scenario running over the activity, if any.
     * A tutorial game runs its scenario over the activity too: it is stopped by the tutorial screens instead.
     */
    fun stopScenario() {
        if (tutorialRepository.isTutorialStarted()) return
        serviceConnection.getLocalService()?.stopScenario()
    }
}

private const val AUTO_GRANT_COOLDOWN_MS = 60_000L
