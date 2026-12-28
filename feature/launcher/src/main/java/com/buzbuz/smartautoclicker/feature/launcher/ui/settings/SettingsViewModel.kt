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
package com.buzbuz.smartautoclicker.feature.launcher.ui.settings

import android.app.Activity
import android.content.Context
import android.os.Build

import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.buzbuz.smartautoclicker.core.base.workarounds.isImpactedByInputBlock
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnableResult
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnabler
import com.buzbuz.smartautoclicker.core.common.quality.domain.QualityRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.IRevenueRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProStatus
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.feature.launcher.R
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermissionsUseCase
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProCheckState
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProFieldUiState
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.isPurchaseMissing
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.toPurchaseInfoText

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val qualityRepository: QualityRepository,
    private val revenueRepository: IRevenueRepository,
    private val settingsRepository: SettingsRepository,
    private val servicePermissions: ServicePermissionsUseCase,
    private val autoAccessibilityEnabler: AutoAccessibilityEnabler,
    private val shizukuGranter: ShizukuPrivilegeGranter,
    private val wirelessGranter: WirelessAdbPrivilegeGranter,
    appVersionProvider: AppVersionProvider,
) : ViewModel() {

    private val appVersion: String = appVersionProvider.getAppVersion()
    private val packageName: String = context.packageName
    private val adbCommands: List<AdbGrantCommand> = buildAdbGrantCommands(packageName)

    private val missingPermissionsCount: MutableStateFlow<Int> =
        MutableStateFlow(countMissingPermissions())

    private val hasWriteSecureSettings: MutableStateFlow<Boolean> =
        MutableStateFlow(autoAccessibilityEnabler.hasWriteSecureSettingsPermission())

    private val autoAccessibilityActionState: MutableStateFlow<AutoAccessibilityActionState> =
        MutableStateFlow(AutoAccessibilityActionState())

    private val switches: Flow<List<SettingsUiState.Switch>> =
        combine(
            SettingsSwitch.entries
                .filter { switch -> switch.isAvailable() }
                .map { switch -> switch.checkedFlow().map { checked -> SettingsUiState.Switch(switch, checked) } }
        ) { switches -> switches.toList() }

    private val proCheck: MutableStateFlow<ProCheck> = MutableStateFlow(ProCheck(ProCheckState.IDLE))

    private val proField: Flow<ProFieldUiState?> =
        combine(revenueRepository.proStatus, proCheck) { status, check ->
            if (status == ProStatus.NotAvailable) null
            else ProFieldUiState(status = status, check = check.stateFor(status))
        }

    private val autoAccessibilityUiState: Flow<AutoAccessibilityUiState> =
        combine(
            settingsRepository.isAutoAccessibilityEnabledFlow,
            hasWriteSecureSettings,
            shizukuGranter.status,
            wirelessGranter.state,
            autoAccessibilityActionState,
        ) { isEnabled, writeSecureGranted, shizukuStatus, wirelessState, actionState ->
            AutoAccessibilityUiState(
                isEnabled = isEnabled,
                hasWriteSecureSettingsPermission = writeSecureGranted,
                packageName = packageName,
                adbCommands = adbCommands,
                shizukuStatus = shizukuStatus,
                isShizukuGranting = actionState.isShizukuGranting,
                wirelessState = wirelessState,
                feedback = actionState.feedback,
            )
        }

    init {
        viewModelScope.launch {
            revenueRepository.proStatus.collect { status -> proCheck.update { check -> check.resetFor(status) } }
        }
        viewModelScope.launch {
            wirelessGranter.state.collect { state ->
                if (state is WirelessPairingState.Succeeded) {
                    refreshPermissions()
                }
            }
        }
    }

    /** Null until the settings are loaded. */
    val uiState: StateFlow<SettingsUiState?> =
        combine(
            switches,
            revenueRepository.isPrivacySettingRequired,
            proField,
            missingPermissionsCount,
            autoAccessibilityUiState,
        ) { switchItems, isPrivacySettingRequired, pro, missingPermissions, autoAccessibility ->
            SettingsUiState(
                switches = switchItems,
                showPrivacySettings = isPrivacySettingRequired,
                pro = pro,
                missingPermissionsCount = missingPermissions,
                appVersion = appVersion,
                autoAccessibility = autoAccessibility,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    fun toggle(switch: SettingsSwitch) {
        when (switch) {
            SettingsSwitch.SCENARIO_FILTERS_UI -> settingsRepository.toggleFilterScenarioUi()
            SettingsSwitch.FORCE_ENTIRE_SCREEN -> settingsRepository.toggleForceEntireScreenCapture()
            SettingsSwitch.SHOW_ON_LOCK_SCREEN -> settingsRepository.toggleShowOnLockScreenFlow()
            SettingsSwitch.LEGACY_ACTION_UI -> settingsRepository.toggleLegacyActionUi()
            SettingsSwitch.LEGACY_NOTIFICATION_UI -> settingsRepository.toggleLegacyNotificationUi()
            SettingsSwitch.INPUT_BLOCK_WORKAROUND -> settingsRepository.toggleInputBlockWorkaround()
        }
    }

    fun onAutoAccessibilityToggle(enabled: Boolean) {
        settingsRepository.toggleAutoAccessibility()
        if (enabled) {
            reconnectAccessibilityNow()
        }
    }

    fun reconnectAccessibilityNow() {
        val result = autoAccessibilityEnabler.ensureEnabled()
        autoAccessibilityActionState.update { it.copy(feedback = result.toFeedback()) }
        refreshPermissions()
    }

    fun refreshShizukuStatus() {
        shizukuGranter.refreshStatus()
    }

    fun openShizuku() {
        if (!shizukuGranter.openShizuku()) {
            autoAccessibilityActionState.update {
                it.copy(
                    feedback = AutoAccessibilityFeedback(
                        message = "Could not open Shizuku. Make sure it is installed.",
                        tone = FeedbackTone.WARNING,
                    )
                )
            }
        }
    }

    fun grantViaShizuku() {
        val status = shizukuGranter.refreshStatus()
        when (status) {
            ShizukuStatus.NOT_INSTALLED -> {
                val opened = shizukuGranter.openShizuku()
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            message = if (opened) {
                                "Opening Shizuku..."
                            } else {
                                "Shizuku is not installed."
                            },
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }
                return
            }

            ShizukuStatus.NOT_RUNNING -> {
                val opened = shizukuGranter.openShizuku()
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            message = if (opened) {
                                "Open Shizuku and start the service first."
                            } else {
                                "Shizuku is installed but not running."
                            },
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }
                return
            }

            ShizukuStatus.PERMISSION_REQUIRED,
            ShizukuStatus.READY -> Unit
        }

        if (autoAccessibilityActionState.value.isShizukuGranting) return
        autoAccessibilityActionState.update { it.copy(isShizukuGranting = true) }

        viewModelScope.launch {
            try {
                val result = shizukuGranter.grantPrivileges()
                handlePrivilegeGrantResult(result, source = "Shizuku")
            } finally {
                autoAccessibilityActionState.update { it.copy(isShizukuGranting = false) }
                refreshPermissions()
            }
        }
    }

    fun startWirelessPairing() {
        wirelessGranter.startPairingFlow()
    }

    fun stopWirelessPairing() {
        wirelessGranter.stopPairingFlow()
    }

    fun pairAndGrantWireless(pairCode: String, pairingPortOverride: Int? = null) {
        val sanitizedCode = pairCode.filterNot(Char::isWhitespace)
        if (sanitizedCode.length != PAIRING_CODE_LENGTH || !sanitizedCode.all(Char::isDigit)) {
            autoAccessibilityActionState.update {
                it.copy(
                    feedback = AutoAccessibilityFeedback(
                        message = "Enter a valid 6-digit Wireless debugging pairing code.",
                        tone = FeedbackTone.WARNING,
                    )
                )
            }
            return
        }

        viewModelScope.launch {
            val result = wirelessGranter.pairAndGrant(sanitizedCode, pairingPortOverride)
            handlePrivilegeGrantResult(result, source = "Wireless ADB")
            refreshPermissions()
        }
    }

    fun grantWirelessAlreadyPaired() {
        viewModelScope.launch {
            val result = wirelessGranter.grantWithPairedConnection()
            handlePrivilegeGrantResult(result, source = "Wireless ADB")
            refreshPermissions()
        }
    }

    fun openWirelessDebuggingSettings() {
        if (!wirelessGranter.openWirelessDebuggingSettings()) {
            autoAccessibilityActionState.update {
                it.copy(
                    feedback = AutoAccessibilityFeedback(
                        message = "Could not open Wireless debugging settings.",
                        tone = FeedbackTone.WARNING,
                    )
                )
            }
        }
    }

    fun openNotificationSettings() {
        if (!wirelessGranter.openNotificationSettings()) {
            autoAccessibilityActionState.update {
                it.copy(
                    feedback = AutoAccessibilityFeedback(
                        message = "Could not open notification settings.",
                        tone = FeedbackTone.WARNING,
                    )
                )
            }
        }
    }

    fun resetWirelessPairing() {
        wirelessGranter.resetState()
        autoAccessibilityActionState.update { it.copy(feedback = null) }
    }

    /** The user may come back from the permissions screen or the settings of the device. */
    fun refreshPermissions() {
        missingPermissionsCount.value = countMissingPermissions()
        hasWriteSecureSettings.value = autoAccessibilityEnabler.hasWriteSecureSettingsPermission()
        shizukuGranter.refreshStatus()
    }

    fun showPrivacySettings(activity: Activity) {
        revenueRepository.startPrivacySettingUiFlow(activity)
    }

    fun checkPurchasesAgain() {
        if (proCheck.value.state == ProCheckState.CHECKING) return
        proCheck.value = ProCheck(ProCheckState.CHECKING)

        viewModelScope.launch {
            val isAnswered = revenueRepository.checkPurchasesAgain()
            val status = revenueRepository.proStatus.value
            proCheck.value = ProCheck(
                state = when {
                    !isAnswered -> ProCheckState.PLAY_UNREACHABLE
                    status.isPurchaseMissing() -> ProCheckState.STILL_NOT_FOUND
                    else -> ProCheckState.IDLE
                },
                status = status,
            )
        }
    }

    /** The purchase information to copy, null when the app flavour has no billing. */
    fun getPurchaseInfo(): String? =
        revenueRepository.getProDiagnostics()?.toPurchaseInfoText(appVersion)

    fun showTroubleshootingDialog(activity: ComponentActivity) {
        qualityRepository.startTroubleshootingUiFlow(activity)
    }

    private fun handlePrivilegeGrantResult(result: PrivilegeGrantResult, source: String) {
        when (result) {
            is PrivilegeGrantResult.Success -> {
                if (settingsRepository.isAutoAccessibilityEnabled()) {
                    val enableResult = autoAccessibilityEnabler.ensureEnabled()
                    autoAccessibilityActionState.update { it.copy(feedback = enableResult.toFeedback()) }
                } else {
                    autoAccessibilityActionState.update {
                        it.copy(
                            feedback = AutoAccessibilityFeedback(
                                message = "Permissions granted via $source.",
                                tone = FeedbackTone.SUCCESS,
                            )
                        )
                    }
                }
            }

            PrivilegeGrantResult.ShizukuNotInstalled ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            message = "Shizuku is not installed.",
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }

            PrivilegeGrantResult.ShizukuNotRunning ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            message = "Shizuku is installed but not running.",
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }

            PrivilegeGrantResult.ShizukuPermissionDenied ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            message = "Shizuku permission was denied.",
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }

            PrivilegeGrantResult.NotificationPermissionDenied ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            message = "Notification permission is required for the pairing prompt. Allow notifications or enter the 6-digit code in-app.",
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }

            is PrivilegeGrantResult.HyperOsSecurityBlocked ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            message = "Blocked by HyperOS security ($source).",
                            tone = FeedbackTone.ERROR,
                            hyperOsGuidance = result.guidance,
                        )
                    )
                }

            is PrivilegeGrantResult.Failed ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            message = "$source failed: ${result.message}",
                            tone = FeedbackTone.ERROR,
                        )
                    )
                }
        }
    }

    private fun AutoAccessibilityEnableResult.toFeedback(): AutoAccessibilityFeedback =
        when (this) {
            AutoAccessibilityEnableResult.Enabled ->
                AutoAccessibilityFeedback(
                    message = "Accessibility service enabled.",
                    tone = FeedbackTone.SUCCESS,
                )

            AutoAccessibilityEnableResult.AlreadyEnabled ->
                AutoAccessibilityFeedback(
                    message = "Accessibility service is already enabled.",
                    tone = FeedbackTone.INFO,
                )

            AutoAccessibilityEnableResult.PermissionMissing ->
                AutoAccessibilityFeedback(
                    message = "WRITE_SECURE_SETTINGS is not granted yet. Use Shizuku, Wireless Debugging, or aShell You / ADB below.",
                    tone = FeedbackTone.WARNING,
                )

            is AutoAccessibilityEnableResult.HyperOsSecurityBlocked ->
                AutoAccessibilityFeedback(
                    message = errorMessage?.let { "Blocked by HyperOS security: $it" }
                        ?: "Blocked by HyperOS security settings.",
                    tone = FeedbackTone.ERROR,
                    hyperOsGuidance = guidance,
                )

            is AutoAccessibilityEnableResult.Failed ->
                AutoAccessibilityFeedback(
                    message = "Failed to enable accessibility service: $message",
                    tone = FeedbackTone.ERROR,
                )
        }

    private fun countMissingPermissions(): Int =
        servicePermissions.getStates().count { !it.isGranted }

    private fun SettingsSwitch.isAvailable(): Boolean =
        when (this) {
            SettingsSwitch.FORCE_ENTIRE_SCREEN -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
            SettingsSwitch.INPUT_BLOCK_WORKAROUND -> isImpactedByInputBlock()
            else -> true
        }

    private fun SettingsSwitch.checkedFlow(): Flow<Boolean> =
        when (this) {
            SettingsSwitch.SCENARIO_FILTERS_UI -> settingsRepository.isFilterScenarioUiEnabledFlow
            SettingsSwitch.FORCE_ENTIRE_SCREEN -> settingsRepository.isEntireScreenCaptureForcedFlow
            SettingsSwitch.SHOW_ON_LOCK_SCREEN -> settingsRepository.showOnLockScreenFlow
            SettingsSwitch.LEGACY_ACTION_UI -> settingsRepository.isLegacyActionUiEnabledFlow
            SettingsSwitch.LEGACY_NOTIFICATION_UI -> settingsRepository.isLegacyNotificationUiEnabledFlow
            SettingsSwitch.INPUT_BLOCK_WORKAROUND -> settingsRepository.isInputBlockWorkaroundEnabledFlow
        }
}

internal fun buildAdbGrantCommands(packageName: String): List<AdbGrantCommand> =
    listOf(
        AdbGrantCommand(
            labelRes = R.string.label_adb_cmd_secure_settings,
            command = "pm grant $packageName android.permission.WRITE_SECURE_SETTINGS",
        ),
        AdbGrantCommand(
            labelRes = R.string.label_adb_cmd_restricted_settings,
            command = "appops set $packageName ACCESS_RESTRICTED_SETTINGS allow",
        ),
        AdbGrantCommand(
            labelRes = R.string.label_adb_cmd_background,
            command = "appops set $packageName RUN_ANY_IN_BACKGROUND allow",
        ),
    )

private data class AutoAccessibilityActionState(
    val isShizukuGranting: Boolean = false,
    val feedback: AutoAccessibilityFeedback? = null,
)

private const val PAIRING_CODE_LENGTH = 6

/**
 * The last "check again" request.
 * @param status the pro status when the result was received: the result doesn't apply to another status.
 */
private data class ProCheck(
    val state: ProCheckState,
    val status: ProStatus? = null,
) {
    private fun appliesTo(currentStatus: ProStatus): Boolean =
        state == ProCheckState.CHECKING || status == currentStatus

    fun stateFor(currentStatus: ProStatus): ProCheckState =
        if (appliesTo(currentStatus)) state else ProCheckState.IDLE

    fun resetFor(currentStatus: ProStatus): ProCheck =
        if (appliesTo(currentStatus)) this else ProCheck(ProCheckState.IDLE)
}
