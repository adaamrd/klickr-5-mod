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
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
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
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings
import com.buzbuz.smartautoclicker.feature.launcher.R
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermission
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermissionsUseCase
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProCheckState
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProFieldUiState
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.isPurchaseMissing
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.toPurchaseInfoText

import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    private val sessionVerifiedGrants: MutableStateFlow<Set<GrantCommandType>> =
        MutableStateFlow(emptySet())

    private val autoAccessibilityActionState: MutableStateFlow<AutoAccessibilityActionState> =
        MutableStateFlow(AutoAccessibilityActionState())

    private var reconnectJob: Job? = null

    private val latestHumanizerProfile: MutableStateFlow<HumanizerProfile> =
        MutableStateFlow(HumanizerProfile())
    private val latestTouchGracePauseSettings: MutableStateFlow<TouchGracePauseSettings> =
        MutableStateFlow(TouchGracePauseSettings())
    private val latestFreezeWatchdogSettings: MutableStateFlow<FreezeWatchdogSettings> =
        MutableStateFlow(FreezeWatchdogSettings())
    private val latestStepConfirmSettings: MutableStateFlow<StepConfirmSettings> =
        MutableStateFlow(StepConfirmSettings())
    private val latestSafetyGuardSettings: MutableStateFlow<SafetyGuardSettings> =
        MutableStateFlow(SafetyGuardSettings())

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
            combine(
                settingsRepository.isAutoAccessibilityEnabledFlow,
                settingsRepository.isAutoGrantWirelessBackupEnabledFlow,
            ) { isEnabled, wirelessBackupEnabled ->
                isEnabled to wirelessBackupEnabled
            },
            combine(hasWriteSecureSettings, sessionVerifiedGrants) { writeSecureGranted, verifiedGrants ->
                writeSecureGranted to verifiedGrants
            },
            shizukuGranter.status,
            wirelessGranter.state,
            autoAccessibilityActionState,
        ) { (isEnabled, wirelessBackupEnabled), (writeSecureGranted, verifiedGrants), shizukuStatus, wirelessState, actionState ->
            AutoAccessibilityUiState(
                isEnabled = isEnabled,
                isAutoGrantWirelessBackupEnabled = wirelessBackupEnabled,
                hasWriteSecureSettingsPermission = writeSecureGranted,
                packageName = packageName,
                adbCommands = adbCommands.map { command ->
                    command.copy(
                        isVerifiedGranted = when (command.type) {
                            GrantCommandType.WRITE_SECURE_SETTINGS -> writeSecureGranted
                            GrantCommandType.ACCESS_RESTRICTED_SETTINGS,
                            GrantCommandType.RUN_ANY_IN_BACKGROUND -> {
                                if (command.type in verifiedGrants) true else null
                            }
                        }
                    )
                },
                shizukuStatus = shizukuStatus,
                isShizukuGranting = actionState.isShizukuGranting,
                isReconnecting = actionState.isReconnecting,
                grantingCommandType = actionState.grantingCommandType,
                wirelessState = wirelessState,
                feedback = actionState.feedback,
            )
        }

    private val engineReliabilityUiState: Flow<EngineReliabilityUiState> =
        combine(
            combine(
                settingsRepository.isAdaptiveFpsEnabledFlow,
                settingsRepository.humanizerProfileFlow,
                settingsRepository.touchGracePauseSettingsFlow,
            ) { adaptiveFpsEnabled, humanizer, touchGracePause ->
                Triple(adaptiveFpsEnabled, humanizer, touchGracePause)
            },
            combine(
                settingsRepository.freezeWatchdogSettingsFlow,
                settingsRepository.stepConfirmSettingsFlow,
                settingsRepository.safetyGuardSettingsFlow,
            ) { freezeWatchdog, stepConfirm, safetyGuard ->
                Triple(freezeWatchdog, stepConfirm, safetyGuard)
            },
            settingsRepository.miniHudPinnedCounterNameFlow,
        ) { (adaptiveFpsEnabled, humanizer, touchGracePause), (freezeWatchdog, stepConfirm, safetyGuard), miniHudPinnedCounterName ->
            EngineReliabilityUiState(
                isAdaptiveFpsEnabled = adaptiveFpsEnabled,
                humanizer = humanizer,
                touchGracePause = touchGracePause,
                freezeWatchdog = freezeWatchdog,
                stepConfirm = stepConfirm,
                safetyGuard = safetyGuard,
                miniHudPinnedCounterName = miniHudPinnedCounterName,
            )
        }

    init {
        viewModelScope.launch {
            revenueRepository.proStatus.collect { status -> proCheck.update { check -> check.resetFor(status) } }
        }
        viewModelScope.launch {
            wirelessGranter.state.collect { state ->
                if (state is WirelessPairingState.Succeeded) {
                    sessionVerifiedGrants.update { it + GrantCommandType.entries }
                    refreshPermissions()
                }
            }
        }
        viewModelScope.launch {
            settingsRepository.humanizerProfileFlow.collect { latestHumanizerProfile.value = it }
        }
        viewModelScope.launch {
            settingsRepository.touchGracePauseSettingsFlow.collect { latestTouchGracePauseSettings.value = it }
        }
        viewModelScope.launch {
            settingsRepository.freezeWatchdogSettingsFlow.collect { latestFreezeWatchdogSettings.value = it }
        }
        viewModelScope.launch {
            settingsRepository.stepConfirmSettingsFlow.collect { latestStepConfirmSettings.value = it }
        }
        viewModelScope.launch {
            settingsRepository.safetyGuardSettingsFlow.collect { latestSafetyGuardSettings.value = it }
        }
    }

    /** Null until the settings are loaded. */
    val uiState: StateFlow<SettingsUiState?> =
        combine(
            switches,
            revenueRepository.isPrivacySettingRequired,
            proField,
            missingPermissionsCount,
            combine(autoAccessibilityUiState, engineReliabilityUiState) { autoAccessibility, engineReliability ->
                autoAccessibility to engineReliability
            },
        ) { switchItems, isPrivacySettingRequired, pro, missingPermissions, (autoAccessibility, engineReliability) ->
            SettingsUiState(
                switches = switchItems,
                showPrivacySettings = isPrivacySettingRequired,
                pro = pro,
                missingPermissionsCount = missingPermissions,
                appVersion = appVersion,
                autoAccessibility = autoAccessibility,
                engineReliability = engineReliability,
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

    fun onAutoGrantWirelessBackupToggle() {
        settingsRepository.toggleAutoGrantWirelessBackup()
    }

    fun toggleAdaptiveFps() {
        settingsRepository.toggleAdaptiveFps()
    }

    fun setHumanizerEnabled(enabled: Boolean) {
        updateHumanizerProfile { it.copy(enabled = enabled) }
    }

    fun setHumanizerPositionOffset(raw: String) {
        val value = parseClampedInt(raw, HUMANIZER_POS_OFFSET_MIN, HUMANIZER_POS_OFFSET_MAX) ?: return
        updateHumanizerProfile { it.copy(positionOffsetPx = value) }
    }

    fun setHumanizerDurationJitter(raw: String) {
        val value = parseClampedInt(raw, HUMANIZER_DURATION_JITTER_MIN, HUMANIZER_DURATION_JITTER_MAX) ?: return
        updateHumanizerProfile { it.copy(durationJitterPercent = value) }
    }

    fun setHumanizerPauseJitter(raw: String) {
        val value = parseClampedInt(raw, HUMANIZER_PAUSE_JITTER_MIN, HUMANIZER_PAUSE_JITTER_MAX) ?: return
        updateHumanizerProfile { it.copy(pauseJitterPercent = value) }
    }

    fun setHumanizerBezierEnabled(enabled: Boolean) {
        updateHumanizerProfile { it.copy(bezierEnabled = enabled) }
    }

    fun setTouchGracePauseEnabled(enabled: Boolean) {
        updateTouchGracePauseSettings { it.copy(enabled = enabled) }
    }

    fun setTouchGracePauseDurationMs(raw: String) {
        val value = parseClampedLong(raw, TOUCH_GRACE_PAUSE_MIN_MS, TOUCH_GRACE_PAUSE_MAX_MS) ?: return
        updateTouchGracePauseSettings { it.copy(pauseDurationMs = value) }
    }

    fun setFreezeWatchdogEnabled(enabled: Boolean) {
        updateFreezeWatchdogSettings { it.copy(enabled = enabled) }
    }

    fun setFreezeWatchdogTimeoutSeconds(raw: String) {
        val value = parseClampedInt(raw, FREEZE_WATCHDOG_TIMEOUT_MIN_SEC, FREEZE_WATCHDOG_TIMEOUT_MAX_SEC) ?: return
        updateFreezeWatchdogSettings { it.copy(timeoutSeconds = value) }
    }

    fun setFreezeWatchdogPauseOnFreeze(pauseOnFreeze: Boolean) {
        updateFreezeWatchdogSettings { it.copy(pauseOnFreeze = pauseOnFreeze) }
    }

    fun setStepConfirmEnabled(enabled: Boolean) {
        updateStepConfirmSettings { it.copy(enabled = enabled) }
    }

    fun setStepConfirmMaxWaitMs(raw: String) {
        val value = parseClampedLong(raw, STEP_CONFIRM_MAX_WAIT_MIN_MS, STEP_CONFIRM_MAX_WAIT_MAX_MS) ?: return
        updateStepConfirmSettings { it.copy(maxWaitMs = value) }
    }

    fun setSafetyGuardEnabled(enabled: Boolean) {
        updateSafetyGuardSettings { it.copy(enabled = enabled) }
    }

    fun setSafetyGuardWatchedCounterName(raw: String) {
        updateSafetyGuardSettings { it.copy(watchedCounterName = raw.trim()) }
    }

    fun setSafetyGuardMaxCounterValue(raw: String) {
        val value = parseNonNegativeFiniteDouble(raw) ?: return
        updateSafetyGuardSettings { it.copy(maxCounterValue = value) }
    }

    fun setSafetyGuardStopOnCap(stopOnCap: Boolean) {
        updateSafetyGuardSettings { it.copy(stopOnCap = stopOnCap) }
    }

    fun setMiniHudPinnedCounterName(counterName: String) {
        settingsRepository.setMiniHudPinnedCounterName(counterName.trim())
    }

    private fun updateHumanizerProfile(transform: (HumanizerProfile) -> HumanizerProfile) {
        val updated = transform(latestHumanizerProfile.value)
        latestHumanizerProfile.value = updated
        settingsRepository.setHumanizerProfile(updated)
    }

    private fun updateTouchGracePauseSettings(transform: (TouchGracePauseSettings) -> TouchGracePauseSettings) {
        val updated = transform(latestTouchGracePauseSettings.value)
        latestTouchGracePauseSettings.value = updated
        settingsRepository.setTouchGracePauseSettings(updated)
    }

    private fun updateFreezeWatchdogSettings(transform: (FreezeWatchdogSettings) -> FreezeWatchdogSettings) {
        val updated = transform(latestFreezeWatchdogSettings.value)
        latestFreezeWatchdogSettings.value = updated
        settingsRepository.setFreezeWatchdogSettings(updated)
    }

    private fun updateStepConfirmSettings(transform: (StepConfirmSettings) -> StepConfirmSettings) {
        val updated = transform(latestStepConfirmSettings.value)
        latestStepConfirmSettings.value = updated
        settingsRepository.setStepConfirmSettings(updated)
    }

    private fun updateSafetyGuardSettings(transform: (SafetyGuardSettings) -> SafetyGuardSettings) {
        val updated = transform(latestSafetyGuardSettings.value)
        latestSafetyGuardSettings.value = updated
        settingsRepository.setSafetyGuardSettings(updated)
    }

    fun reconnectAccessibilityNow() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = viewModelScope.launch {
            autoAccessibilityActionState.update { it.copy(isReconnecting = true) }
            try {
                val result = reconnectAndPollAccessibility(
                    forceCycle = !isAccessibilityServiceRunning(),
                    cooldownMs = 0L,
                )
                autoAccessibilityActionState.update {
                    it.copy(feedback = result.toFeedback(isServiceRunning = isAccessibilityServiceRunning()))
                }
            } finally {
                autoAccessibilityActionState.update { it.copy(isReconnecting = false) }
            }
        }
    }

    fun refreshShizukuStatus() {
        shizukuGranter.refreshStatus()
    }

    fun openShizuku() {
        if (!shizukuGranter.openShizuku()) {
            autoAccessibilityActionState.update {
                it.copy(
                    feedback = AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_shizuku_open_failed,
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
                            messageRes = if (opened) {
                                R.string.feedback_shizuku_opening
                            } else {
                                R.string.feedback_shizuku_not_installed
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
                            messageRes = if (opened) {
                                R.string.feedback_shizuku_not_running_opened
                            } else {
                                R.string.feedback_shizuku_not_running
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

        if (autoAccessibilityActionState.value.isShizukuGranting ||
            autoAccessibilityActionState.value.grantingCommandType != null
        ) {
            return
        }
        autoAccessibilityActionState.update { it.copy(isShizukuGranting = true) }

        viewModelScope.launch {
            try {
                val result = shizukuGranter.grantPrivileges()
                handlePrivilegeGrantResult(result, source = FeedbackArg.Res(R.string.feedback_source_shizuku))
            } finally {
                autoAccessibilityActionState.update { it.copy(isShizukuGranting = false) }
                refreshPermissions()
            }
        }
    }

    fun onAdbGrantCommandClicked(type: GrantCommandType, copyToClipboard: (String) -> Unit) {
        val command = adbCommands.firstOrNull { it.type == type } ?: return
        if (shizukuGranter.refreshStatus() != ShizukuStatus.READY) {
            copyToClipboard(command.command)
            autoAccessibilityActionState.update {
                it.copy(
                    feedback = AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_adb_command_copied_shell,
                        formatArgs = listOf(FeedbackArg.Res(command.labelRes)),
                        tone = FeedbackTone.INFO,
                    )
                )
            }
            return
        }

        if (autoAccessibilityActionState.value.isShizukuGranting ||
            autoAccessibilityActionState.value.grantingCommandType != null
        ) {
            return
        }

        autoAccessibilityActionState.update { it.copy(grantingCommandType = type) }
        viewModelScope.launch {
            try {
                val result = shizukuGranter.grantSinglePrivilege(type)
                if (result is PrivilegeGrantResult.Success) {
                    sessionVerifiedGrants.update { it + type }
                    refreshPermissions()
                    if (type == GrantCommandType.WRITE_SECURE_SETTINGS &&
                        !isAccessibilityServiceRunning() &&
                        settingsRepository.isAutoAccessibilityEnabled()
                    ) {
                        val enableResult = reconnectAndPollAccessibility(
                            forceCycle = true,
                            cooldownMs = 0L,
                        )
                        autoAccessibilityActionState.update {
                            it.copy(
                                feedback = enableResult.toFeedback(
                                    isServiceRunning = isAccessibilityServiceRunning(),
                                )
                            )
                        }
                    } else {
                        autoAccessibilityActionState.update {
                            it.copy(
                                feedback = AutoAccessibilityFeedback(
                                    messageRes = R.string.feedback_single_grant_succeeded,
                                    formatArgs = listOf(FeedbackArg.Res(command.labelRes)),
                                    tone = FeedbackTone.SUCCESS,
                                )
                            )
                        }
                    }
                } else {
                    handlePrivilegeGrantResult(
                        result = result,
                        source = FeedbackArg.Res(R.string.feedback_source_shizuku),
                    )
                }
            } finally {
                autoAccessibilityActionState.update { it.copy(grantingCommandType = null) }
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
                        messageRes = R.string.feedback_wireless_invalid_code,
                        tone = FeedbackTone.WARNING,
                    )
                )
            }
            return
        }

        viewModelScope.launch {
            val result = wirelessGranter.pairAndGrant(sanitizedCode, pairingPortOverride)
            handlePrivilegeGrantResult(result, source = FeedbackArg.Res(R.string.feedback_source_wireless_adb))
            refreshPermissions()
        }
    }

    fun grantWirelessAlreadyPaired() {
        viewModelScope.launch {
            val result = wirelessGranter.grantWithPairedConnection()
            handlePrivilegeGrantResult(result, source = FeedbackArg.Res(R.string.feedback_source_wireless_adb))
            refreshPermissions()
        }
    }

    fun openWirelessDebuggingSettings() {
        if (!wirelessGranter.openWirelessDebuggingSettings()) {
            autoAccessibilityActionState.update {
                it.copy(
                    feedback = AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_wireless_open_settings_failed,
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
                        messageRes = R.string.feedback_notification_open_settings_failed,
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

    private suspend fun handlePrivilegeGrantResult(
        result: PrivilegeGrantResult,
        source: FeedbackArg,
        cooldownMs: Long = 0L,
    ) {
        when (result) {
            is PrivilegeGrantResult.Success -> {
                sessionVerifiedGrants.update { it + GrantCommandType.entries }
                if (settingsRepository.isAutoAccessibilityEnabled()) {
                    val enableResult = reconnectAndPollAccessibility(
                        forceCycle = !isAccessibilityServiceRunning(),
                        cooldownMs = cooldownMs,
                    )
                    autoAccessibilityActionState.update {
                        it.copy(feedback = enableResult.toFeedback(isServiceRunning = isAccessibilityServiceRunning()))
                    }
                } else {
                    autoAccessibilityActionState.update {
                        it.copy(
                            feedback = AutoAccessibilityFeedback(
                                messageRes = R.string.feedback_permissions_granted,
                                formatArgs = listOf(source),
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
                            messageRes = R.string.feedback_shizuku_not_installed,
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }

            PrivilegeGrantResult.ShizukuNotRunning ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_shizuku_not_running,
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }

            PrivilegeGrantResult.ShizukuPermissionDenied ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_shizuku_permission_denied,
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }

            PrivilegeGrantResult.NotificationPermissionDenied ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_wireless_notification_permission_denied,
                            tone = FeedbackTone.WARNING,
                        )
                    )
                }

            is PrivilegeGrantResult.HyperOsSecurityBlocked ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_hyperos_blocked_source,
                            formatArgs = listOf(source),
                            tone = FeedbackTone.ERROR,
                            hyperOsGuidance = result.guidance,
                        )
                    )
                }

            is PrivilegeGrantResult.Failed ->
                autoAccessibilityActionState.update {
                    it.copy(
                        feedback = AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_source_failed,
                            formatArgs = listOf(source, FeedbackArg.Text(result.message)),
                            tone = FeedbackTone.ERROR,
                        )
                    )
                }
        }
    }

    private suspend fun reconnectAndPollAccessibility(
        forceCycle: Boolean,
        cooldownMs: Long,
    ): AutoAccessibilityEnableResult {
        val result = autoAccessibilityEnabler.ensureEnabled(
            forceCycle = forceCycle,
            cooldownMs = cooldownMs,
        )
        val shouldPoll = (result == AutoAccessibilityEnableResult.Enabled ||
            result == AutoAccessibilityEnableResult.Restarted ||
            result == AutoAccessibilityEnableResult.AlreadyEnabled) &&
            !isAccessibilityServiceRunning()
        if (shouldPoll) {
            var elapsedMs = 0L
            while (elapsedMs < RECONNECT_POLL_TIMEOUT_MS && !isAccessibilityServiceRunning()) {
                delay(RECONNECT_POLL_INTERVAL_MS)
                elapsedMs += RECONNECT_POLL_INTERVAL_MS
            }
        }
        refreshPermissions()
        return result
    }

    private fun isAccessibilityServiceRunning(): Boolean =
        servicePermissions.getStates().any {
            it.permission == ServicePermission.ACCESSIBILITY_SERVICE && it.isGranted
        }

    private fun AutoAccessibilityEnableResult.toFeedback(isServiceRunning: Boolean): AutoAccessibilityFeedback =
        when (this) {
            AutoAccessibilityEnableResult.Enabled ->
                if (isServiceRunning) {
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_accessibility_enabled,
                        tone = FeedbackTone.SUCCESS,
                    )
                } else {
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_accessibility_enabled_stopped,
                        tone = FeedbackTone.WARNING,
                    )
                }

            AutoAccessibilityEnableResult.Restarted ->
                if (isServiceRunning) {
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_accessibility_restarted,
                        tone = FeedbackTone.SUCCESS,
                    )
                } else {
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_accessibility_restarted_stopped,
                        tone = FeedbackTone.WARNING,
                    )
                }

            AutoAccessibilityEnableResult.AlreadyEnabled ->
                if (isServiceRunning) {
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_accessibility_already_enabled,
                        tone = FeedbackTone.INFO,
                    )
                } else {
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_accessibility_enabled_stopped,
                        tone = FeedbackTone.WARNING,
                    )
                }

            AutoAccessibilityEnableResult.PermissionMissing ->
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_write_secure_settings_missing,
                    tone = FeedbackTone.WARNING,
                )

            is AutoAccessibilityEnableResult.HyperOsSecurityBlocked ->
                AutoAccessibilityFeedback(
                    messageRes = if (errorMessage != null) {
                        R.string.feedback_hyperos_blocked_detail
                    } else {
                        R.string.feedback_hyperos_blocked
                    },
                    formatArgs = errorMessage?.let { listOf(FeedbackArg.Text(it)) }.orEmpty(),
                    tone = FeedbackTone.ERROR,
                    hyperOsGuidance = guidance,
                )

            is AutoAccessibilityEnableResult.Failed ->
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_accessibility_enable_failed,
                    formatArgs = listOf(FeedbackArg.Text(message)),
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
            type = GrantCommandType.WRITE_SECURE_SETTINGS,
            labelRes = R.string.label_adb_cmd_secure_settings,
            command = "pm grant $packageName android.permission.WRITE_SECURE_SETTINGS",
        ),
        AdbGrantCommand(
            type = GrantCommandType.ACCESS_RESTRICTED_SETTINGS,
            labelRes = R.string.label_adb_cmd_restricted_settings,
            command = "appops set $packageName ACCESS_RESTRICTED_SETTINGS allow",
        ),
        AdbGrantCommand(
            type = GrantCommandType.RUN_ANY_IN_BACKGROUND,
            labelRes = R.string.label_adb_cmd_background,
            command = "appops set $packageName RUN_ANY_IN_BACKGROUND allow",
        ),
    )

private data class AutoAccessibilityActionState(
    val isShizukuGranting: Boolean = false,
    val isReconnecting: Boolean = false,
    val grantingCommandType: GrantCommandType? = null,
    val feedback: AutoAccessibilityFeedback? = null,
)

private const val PAIRING_CODE_LENGTH = 6
private const val RECONNECT_POLL_TIMEOUT_MS = 1_500L
private const val RECONNECT_POLL_INTERVAL_MS = 150L

internal const val HUMANIZER_POS_OFFSET_MIN = 0
internal const val HUMANIZER_POS_OFFSET_MAX = 64
internal const val HUMANIZER_DURATION_JITTER_MIN = 0
internal const val HUMANIZER_DURATION_JITTER_MAX = 100
internal const val HUMANIZER_PAUSE_JITTER_MIN = 0
internal const val HUMANIZER_PAUSE_JITTER_MAX = 100
internal const val TOUCH_GRACE_PAUSE_MIN_MS = 500L
internal const val TOUCH_GRACE_PAUSE_MAX_MS = 10_000L
internal const val FREEZE_WATCHDOG_TIMEOUT_MIN_SEC = 5
internal const val FREEZE_WATCHDOG_TIMEOUT_MAX_SEC = 600
internal const val STEP_CONFIRM_MAX_WAIT_MIN_MS = 250L
internal const val STEP_CONFIRM_MAX_WAIT_MAX_MS = 30_000L

private fun parseClampedInt(raw: String, min: Int, max: Int): Int? =
    raw.trim().toIntOrNull()?.coerceIn(min, max)

private fun parseClampedLong(raw: String, min: Long, max: Long): Long? =
    raw.trim().toLongOrNull()?.coerceIn(min, max)

private fun parseNonNegativeFiniteDouble(raw: String): Double? {
    val parsed = raw.trim().toDoubleOrNull() ?: return null
    if (!parsed.isFinite()) return null
    return if (parsed <= 0.0) 0.0 else parsed
}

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
