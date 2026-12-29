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
import android.net.Uri
import android.os.Build

import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.buzbuz.smartautoclicker.core.base.workarounds.isImpactedByInputBlock
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.MultiUserActionResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuMultiUserManager
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentOverlayLauncher
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiClientResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderClient
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LoopbackBridgeController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutineEngine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RoutineJsonCodec
import com.buzbuz.smartautoclicker.core.common.backup.BackupRepository
import com.buzbuz.smartautoclicker.core.common.backup.model.ExportProgress
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnableResult
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnabler
import com.buzbuz.smartautoclicker.core.common.quality.domain.QualityRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.IRevenueRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProStatus
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfigManager
import com.buzbuz.smartautoclicker.core.domain.SmartRepository
import com.buzbuz.smartautoclicker.core.dumb.domain.IDumbRepository
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerPreset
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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import java.util.concurrent.atomic.AtomicLong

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
    private val shizukuMultiUserManager: ShizukuMultiUserManager,
    private val backupRepository: BackupRepository,
    private val smartRepository: SmartRepository,
    private val dumbRepository: IDumbRepository,
    private val displayConfigManager: DisplayConfigManager,
    private val syncFileWriter: SyncFileWriter,
    private val agentConfigStore: AgentConfigStore,
    private val agentSecretVault: AgentSecretVault,
    private val aiProviderClient: AiProviderClient,
    private val routineJsonCodec: RoutineJsonCodec,
    private val agentServiceBridge: AgentServiceBridge,
    private val offlineUiRoutineEngine: OfflineUiRoutineEngine,
    private val liveAiAgentController: LiveAiAgentController,
    private val loopbackBridgeController: LoopbackBridgeController,
    private val agentOverlayLauncher: AgentOverlayLauncher,
) : ViewModel() {

    private val appVersion: String = appVersionProvider.getAppVersion()
    private val packageName: String = context.packageName
    private val adbCommands: List<AdbGrantCommand> = buildAdbGrantCommands(packageName)
    private val feedbackIdGenerator = AtomicLong(0L)

    private val missingPermissionsCount: MutableStateFlow<Int> =
        MutableStateFlow(countMissingPermissions())

    private val hasWriteSecureSettings: MutableStateFlow<Boolean> =
        MutableStateFlow(autoAccessibilityEnabler.hasWriteSecureSettingsPermission())

    private val sessionVerifiedGrants: MutableStateFlow<Set<GrantCommandType>> =
        MutableStateFlow(emptySet())

    private val autoAccessibilityActionState: MutableStateFlow<AutoAccessibilityActionState> =
        MutableStateFlow(AutoAccessibilityActionState())

    private val multiUserState: MutableStateFlow<MultiUserSyncUiState> =
        MutableStateFlow(MultiUserSyncUiState())

    private val latestSmartScenarios: MutableStateFlow<List<ScenarioOption>> =
        MutableStateFlow(emptyList())

    private val persistentCountersActionState: MutableStateFlow<PersistentCountersActionState> =
        MutableStateFlow(PersistentCountersActionState())

    private val aiAgentVaultState: MutableStateFlow<AiAgentVaultState> =
        MutableStateFlow(readAiAgentVaultState())

    private val aiAgentActionState: MutableStateFlow<AiAgentActionState> =
        MutableStateFlow(AiAgentActionState(isOverlayShowing = agentOverlayLauncher.isOverlayShowing()))

    private var reconnectJob: Job? = null
    private var loadPersistentCountersJob: Job? = null
    private var lastAiConfigUpdateJob: Job? = null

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
                            GrantCommandType.RUN_ANY_IN_BACKGROUND,
                            GrantCommandType.PROJECT_MEDIA -> {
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
                settingsRepository.isVolumeKeyToggleEnabledFlow,
                settingsRepository.humanizerProfileFlow,
                settingsRepository.touchGracePauseSettingsFlow,
            ) { adaptiveFpsEnabled, volumeKeyToggleEnabled, humanizer, touchGracePause ->
                EngineGroupA(adaptiveFpsEnabled, volumeKeyToggleEnabled, humanizer, touchGracePause)
            },
            combine(
                settingsRepository.freezeWatchdogSettingsFlow,
                settingsRepository.stepConfirmSettingsFlow,
                settingsRepository.safetyGuardSettingsFlow,
            ) { freezeWatchdog, stepConfirm, safetyGuard ->
                Triple(freezeWatchdog, stepConfirm, safetyGuard)
            },
            settingsRepository.miniHudPinnedCounterNameFlow,
        ) { groupA, (freezeWatchdog, stepConfirm, safetyGuard), miniHudPinnedCounterName ->
            EngineReliabilityUiState(
                isAdaptiveFpsEnabled = groupA.isAdaptiveFpsEnabled,
                isVolumeKeyToggleEnabled = groupA.isVolumeKeyToggleEnabled,
                humanizer = groupA.humanizer,
                touchGracePause = groupA.touchGracePause,
                freezeWatchdog = freezeWatchdog,
                stepConfirm = stepConfirm,
                safetyGuard = safetyGuard,
                miniHudPinnedCounterName = miniHudPinnedCounterName,
            )
        }

    private val persistentCountersUiState: Flow<PersistentCountersUiState> =
        combine(latestSmartScenarios, persistentCountersActionState) { scenarios, actionState ->
            PersistentCountersUiState(
                smartScenarios = scenarios,
                selectedScenarioId = actionState.selectedScenarioId,
                counterNames = actionState.counterNames,
                isLoading = actionState.isLoading,
                isSaving = actionState.isSaving,
            )
        }

    private val aiAgentUiState: Flow<AiAgentUiState> =
        combine(
            agentConfigStore.config,
            aiAgentVaultState,
            aiAgentActionState,
            combine(
                loopbackBridgeController.isRunning,
                loopbackBridgeController.boundPort,
            ) { isRunning, boundPort ->
                isRunning to boundPort
            },
            combine(
                agentServiceBridge.isAttached,
                liveAiAgentController.state,
                offlineUiRoutineEngine.state,
            ) { isAttached, liveState, routineState ->
                Triple(isAttached, liveState, routineState)
            },
        ) { config, vaultState, actionState, (bridgeRunning, bridgeBoundPort), (isAttached, liveState, routineState) ->
            AiAgentUiState(
                providerType = config.providerType,
                baseUrl = config.baseUrl,
                modelName = config.modelName,
                maxSteps = config.maxSteps,
                hasApiKey = vaultState.hasApiKey,
                isTestingConnection = actionState.isTestingConnection,
                bridgeEnabled = config.bridgeEnabled,
                bridgePort = config.bridgePort,
                bridgeRunning = bridgeRunning,
                bridgeBoundPort = bridgeBoundPort,
                hasBearerToken = vaultState.hasBearerToken,
                maskedBearerTokenPreview = vaultState.maskedBearerTokenPreview,
                routines = config.routines,
                isServiceConnected = isAttached,
                isOverlayShowing = actionState.isOverlayShowing,
                agentRunState = selectActiveRunState(liveState, routineState),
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
        viewModelScope.launch {
            smartRepository.scenarios.collect { scenarios ->
                latestSmartScenarios.value = scenarios.map { scenario ->
                    ScenarioOption(id = scenario.id.databaseId, name = scenario.name)
                }
            }
        }
    }

    /** Null until the settings are loaded. */
    val uiState: StateFlow<SettingsUiState?> =
        combine(
            combine(switches, revenueRepository.isPrivacySettingRequired, proField) { switchItems, privacyRequired, pro ->
                Triple(switchItems, privacyRequired, pro)
            },
            missingPermissionsCount,
            combine(autoAccessibilityUiState, engineReliabilityUiState) { autoAccessibility, engineReliability ->
                autoAccessibility to engineReliability
            },
            combine(multiUserState, persistentCountersUiState) { multiUser, persistentCounters ->
                multiUser to persistentCounters
            },
            aiAgentUiState,
        ) { (switchItems, isPrivacySettingRequired, pro), missingPermissions, (autoAccessibility, engineReliability), (multiUser, persistentCounters), aiAgent ->
            SettingsUiState(
                switches = switchItems,
                showPrivacySettings = isPrivacySettingRequired,
                pro = pro,
                missingPermissionsCount = missingPermissions,
                appVersion = appVersion,
                autoAccessibility = autoAccessibility,
                engineReliability = engineReliability,
                multiUser = multiUser,
                persistentCounters = persistentCounters,
                aiAgent = aiAgent,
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

    fun toggleVolumeKeyToggle() {
        settingsRepository.toggleVolumeKeyToggle()
    }

    fun setHumanizerEnabled(enabled: Boolean) {
        updateHumanizerProfile { it.copy(enabled = enabled) }
    }

    fun setHumanizerPreset(preset: HumanizerPreset) {
        if (preset == HumanizerPreset.CUSTOM) return
        updateHumanizerProfile { preset.applyTo(it) }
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

    fun setFreezeWatchdogRecoveryGroupId(raw: String) {
        val value = parseClampedLong(
            raw = raw,
            min = FREEZE_WATCHDOG_RECOVERY_GROUP_UI_MIN,
            max = FREEZE_WATCHDOG_RECOVERY_GROUP_MAX,
        ) ?: return
        val storedId = if (value <= 0L) FREEZE_WATCHDOG_NO_RECOVERY_GROUP_ID else value
        updateFreezeWatchdogSettings { it.copy(recoveryGroupId = storedId) }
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

    fun openPersistentCountersDialog() {
        val scenarios = latestSmartScenarios.value
        val currentSelection = persistentCountersActionState.value.selectedScenarioId
        val targetScenarioId = scenarios.firstOrNull { it.id == currentSelection }?.id
            ?: scenarios.firstOrNull()?.id
        if (targetScenarioId == null) {
            persistentCountersActionState.update {
                it.copy(selectedScenarioId = null, counterNames = emptySet(), isLoading = false)
            }
            return
        }
        selectPersistentCounterScenario(targetScenarioId)
    }

    fun selectPersistentCounterScenario(scenarioId: Long) {
        loadPersistentCountersJob?.cancel()
        persistentCountersActionState.update {
            it.copy(selectedScenarioId = scenarioId, isLoading = true)
        }
        loadPersistentCountersJob = viewModelScope.launch {
            val names = settingsRepository.getPersistentCounterNames(scenarioId)
            persistentCountersActionState.update { state ->
                if (state.selectedScenarioId == scenarioId) {
                    state.copy(counterNames = names, isLoading = false)
                } else {
                    state
                }
            }
        }
    }

    fun savePersistentCounterNames(scenarioId: Long, rawNames: String) {
        if (persistentCountersActionState.value.isSaving) return
        val parsedNames = parsePersistentCounterNames(rawNames)
        persistentCountersActionState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                settingsRepository.setPersistentCounterNames(scenarioId, parsedNames)
                persistentCountersActionState.update { state ->
                    if (state.selectedScenarioId == scenarioId) {
                        state.copy(counterNames = parsedNames)
                    } else {
                        state
                    }
                }
                val scenarioName = latestSmartScenarios.value
                    .firstOrNull { it.id == scenarioId }
                    ?.name
                    ?: "#$scenarioId"
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_persistent_counters_saved,
                        formatArgs = listOf(FeedbackArg.Text(scenarioName)),
                        tone = FeedbackTone.SUCCESS,
                    )
                )
            } finally {
                persistentCountersActionState.update { it.copy(isSaving = false) }
            }
        }
    }

    fun setMiniHudPinnedCounterName(counterName: String) {
        settingsRepository.setMiniHudPinnedCounterName(counterName.trim())
    }

    fun refreshSecondaryUsers() {
        if (!ensureShizukuReadyForMultiUser()) return
        if (multiUserState.value.isBusy) return

        multiUserState.update { it.copy(isLoadingUsers = true) }
        viewModelScope.launch {
            try {
                when (val result = shizukuMultiUserManager.listSecondaryUsers()) {
                    is MultiUserActionResult.UsersLoaded -> {
                        multiUserState.update {
                            it.copy(users = result.users, hasLoadedUsers = true)
                        }
                        setFeedback(
                            AutoAccessibilityFeedback(
                                messageRes = R.string.feedback_multi_user_users_loaded,
                                formatArgs = listOf(FeedbackArg.Number(result.users.size)),
                                tone = FeedbackTone.INFO,
                            )
                        )
                    }

                    MultiUserActionResult.ShizukuNotReady -> setMultiUserShizukuNotReadyFeedback()

                    is MultiUserActionResult.Failed -> setMultiUserFailedFeedback(result.message)

                    is MultiUserActionResult.Success -> Unit
                }
            } finally {
                multiUserState.update { it.copy(isLoadingUsers = false) }
            }
        }
    }

    fun installAndGrantForUser(targetUserId: Int) {
        if (!ensureShizukuReadyForMultiUser()) return
        if (multiUserState.value.isBusy) return

        multiUserState.update {
            it.copy(activeAction = ActiveMultiUserAction(targetUserId, MultiUserActionType.INSTALL_AND_GRANT))
        }
        viewModelScope.launch {
            try {
                when (val result = shizukuMultiUserManager.installAndGrantForUser(targetUserId)) {
                    is MultiUserActionResult.Success -> {
                        setFeedback(
                            if (result.message.isNotBlank()) {
                                AutoAccessibilityFeedback(
                                    messageRes = R.string.feedback_multi_user_action_succeeded,
                                    formatArgs = listOf(FeedbackArg.Text(result.message)),
                                    tone = FeedbackTone.SUCCESS,
                                )
                            } else {
                                AutoAccessibilityFeedback(
                                    messageRes = R.string.feedback_multi_user_install_succeeded,
                                    formatArgs = listOf(FeedbackArg.Number(targetUserId)),
                                    tone = FeedbackTone.SUCCESS,
                                )
                            }
                        )
                    }

                    MultiUserActionResult.ShizukuNotReady -> setMultiUserShizukuNotReadyFeedback()

                    is MultiUserActionResult.Failed -> setMultiUserFailedFeedback(result.message)

                    is MultiUserActionResult.UsersLoaded -> Unit
                }
            } finally {
                multiUserState.update { it.copy(activeAction = null) }
            }
        }
    }

    fun syncSettingsToUser(targetUserId: Int) {
        if (!ensureShizukuReadyForMultiUser()) return
        if (isTargetUserKnownStopped(targetUserId)) return
        if (multiUserState.value.isBusy) return

        multiUserState.update {
            it.copy(activeAction = ActiveMultiUserAction(targetUserId, MultiUserActionType.SYNC_SETTINGS))
        }
        viewModelScope.launch {
            try {
                val json = settingsRepository.exportSettingsJson()
                val writeResult = syncFileWriter.writeTextFile(
                    fileName = SyncFileWriter.SYNC_SETTINGS_FILE_NAME,
                    mimeType = SyncFileWriter.MIME_JSON,
                    content = json,
                )
                if (writeResult.isFailure) {
                    setFeedback(
                        AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_multi_user_sync_file_failed,
                            formatArgs = listOf(FeedbackArg.Text(SyncFileWriter.SYNC_SETTINGS_FILE_NAME)),
                            tone = FeedbackTone.ERROR,
                        )
                    )
                    return@launch
                }

                val copyResult = shizukuMultiUserManager.copySyncFileToUser(
                    fileName = SyncFileWriter.SYNC_SETTINGS_FILE_NAME,
                    targetUserId = targetUserId,
                )
                handleMultiUserCopyResult(
                    result = copyResult,
                    successFeedback = AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_multi_user_settings_synced,
                        formatArgs = listOf(
                            FeedbackArg.Text(SyncFileWriter.SYNC_SETTINGS_FILE_NAME),
                            FeedbackArg.Number(targetUserId),
                        ),
                        tone = FeedbackTone.SUCCESS,
                    ),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                setMultiUserFailedFeedback(ex.message ?: ex.javaClass.simpleName)
            } finally {
                multiUserState.update { it.copy(activeAction = null) }
            }
        }
    }

    fun syncScenariosToUser(targetUserId: Int) {
        if (!ensureShizukuReadyForMultiUser()) return
        if (isTargetUserKnownStopped(targetUserId)) return
        if (multiUserState.value.isBusy) return

        multiUserState.update {
            it.copy(activeAction = ActiveMultiUserAction(targetUserId, MultiUserActionType.SYNC_SCENARIOS))
        }
        viewModelScope.launch {
            var destination: SyncDestination? = null
            try {
                val smartIds = smartRepository.scenarios.first().map { it.id.databaseId }
                val dumbIds = dumbRepository.dumbScenarios.first().map { it.id.databaseId }
                if (smartIds.isEmpty() && dumbIds.isEmpty()) {
                    setFeedback(
                        AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_multi_user_no_scenarios,
                            tone = FeedbackTone.WARNING,
                        )
                    )
                    return@launch
                }

                destination = syncFileWriter.prepareDestination(
                    fileName = SyncFileWriter.SYNC_SCENARIOS_FILE_NAME,
                    mimeType = SyncFileWriter.MIME_ZIP,
                ).getOrElse {
                    setFeedback(
                        AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_multi_user_sync_file_failed,
                            formatArgs = listOf(FeedbackArg.Text(SyncFileWriter.SYNC_SCENARIOS_FILE_NAME)),
                            tone = FeedbackTone.ERROR,
                        )
                    )
                    return@launch
                }

                val terminalProgress = backupRepository.exportScenarios(
                    zipFileUri = destination.uri,
                    dumbScenarioIds = dumbIds,
                    smartScenarioIds = smartIds,
                    screenSize = displayConfigManager.displayConfig.sizePx,
                ).firstOrNull { progress ->
                    progress is ExportProgress.Done || progress is ExportProgress.Error
                }

                if (terminalProgress !is ExportProgress.Done) {
                    destination.discard()
                    destination = null
                    val failureDetail = (terminalProgress as? ExportProgress.Error)?.cause?.name
                        ?: SyncFileWriter.SYNC_SCENARIOS_FILE_NAME
                    setFeedback(
                        AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_multi_user_sync_file_failed,
                            formatArgs = listOf(FeedbackArg.Text(failureDetail)),
                            tone = FeedbackTone.ERROR,
                        )
                    )
                    return@launch
                }

                destination.finalize()
                destination = null

                val copyResult = shizukuMultiUserManager.copySyncFileToUser(
                    fileName = SyncFileWriter.SYNC_SCENARIOS_FILE_NAME,
                    targetUserId = targetUserId,
                )
                handleMultiUserCopyResult(
                    result = copyResult,
                    successFeedback = AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_multi_user_scenarios_synced,
                        formatArgs = listOf(
                            FeedbackArg.Number(terminalProgress.scenarioCount),
                            FeedbackArg.Number(targetUserId),
                        ),
                        tone = FeedbackTone.SUCCESS,
                    ),
                )
            } catch (ce: CancellationException) {
                withContext(NonCancellable) { destination?.discard() }
                throw ce
            } catch (ex: Exception) {
                destination?.discard()
                setMultiUserFailedFeedback(ex.message ?: ex.javaClass.simpleName)
            } finally {
                multiUserState.update { it.copy(activeAction = null) }
            }
        }
    }

    fun importSettingsJsonFromUri(uri: Uri) {
        if (multiUserState.value.isBusy) return
        multiUserState.update { it.copy(isImportingSettings = true) }
        viewModelScope.launch {
            try {
                val rawJson = syncFileWriter.readUtf8FromUri(uri).getOrElse { error ->
                    setFeedback(
                        AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_multi_user_settings_import_failed,
                            formatArgs = listOf(FeedbackArg.Text(error.message ?: error.javaClass.simpleName)),
                            tone = FeedbackTone.ERROR,
                        )
                    )
                    return@launch
                }
                val result = settingsRepository.importSettingsJson(rawJson)
                if (result.isSuccess) {
                    setFeedback(
                        AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_multi_user_settings_imported,
                            tone = FeedbackTone.SUCCESS,
                        )
                    )
                } else {
                    val error = result.exceptionOrNull()
                    setFeedback(
                        AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_multi_user_settings_import_failed,
                            formatArgs = listOf(FeedbackArg.Text(error?.message ?: "Invalid JSON")),
                            tone = FeedbackTone.ERROR,
                        )
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_multi_user_settings_import_failed,
                        formatArgs = listOf(FeedbackArg.Text(ex.message ?: ex.javaClass.simpleName)),
                        tone = FeedbackTone.ERROR,
                    )
                )
            } finally {
                multiUserState.update { it.copy(isImportingSettings = false) }
            }
        }
    }

    fun onSettingsImportPickerUnavailable() {
        setFeedback(
            AutoAccessibilityFeedback(
                messageRes = R.string.feedback_multi_user_picker_unavailable,
                tone = FeedbackTone.WARNING,
            )
        )
    }

    fun launchAiAgentOverlay() {
        if (!agentServiceBridge.isAttached.value) {
            aiAgentActionState.update { it.copy(isOverlayShowing = false) }
            setAiAgentFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_ai_agent_service_not_connected,
                    tone = FeedbackTone.WARNING,
                )
            )
            return
        }
        val shown = agentOverlayLauncher.showOverlay()
        aiAgentActionState.update { it.copy(isOverlayShowing = shown) }
        setAiAgentFeedback(
            AutoAccessibilityFeedback(
                messageRes = if (shown) {
                    R.string.feedback_ai_agent_overlay_launched
                } else {
                    R.string.feedback_ai_agent_overlay_failed
                },
                tone = if (shown) FeedbackTone.SUCCESS else FeedbackTone.WARNING,
            )
        )
    }

    fun selectAiProvider(providerType: AiProviderType) {
        enqueueAiConfigUpdate {
            agentConfigStore.updateProvider(
                providerType = providerType,
                baseUrl = providerType.defaultBaseUrl,
                modelName = providerType.defaultModelName,
            )
        }
    }

    fun updateAiBaseUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        enqueueAiConfigUpdate {
            agentConfigStore.updateBaseUrl(trimmed)
        }
    }

    fun updateAiModelName(model: String) {
        val trimmed = model.trim()
        if (trimmed.isEmpty()) return
        enqueueAiConfigUpdate {
            agentConfigStore.updateModelName(trimmed)
        }
    }

    fun updateAiMaxSteps(maxSteps: Int) {
        val clamped = maxSteps.coerceIn(AiAgentDefaults.MIN_MAX_STEPS, AiAgentDefaults.MAX_MAX_STEPS)
        enqueueAiConfigUpdate {
            agentConfigStore.updateMaxSteps(clamped)
        }
    }

    fun saveAiApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            setAiAgentFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_ai_agent_api_key_empty,
                    tone = FeedbackTone.WARNING,
                )
            )
            return
        }
        agentSecretVault.setApiKey(trimmed)
        refreshAiAgentVaultState()
        setAiAgentFeedback(
            AutoAccessibilityFeedback(
                messageRes = R.string.feedback_ai_agent_api_key_saved,
                tone = FeedbackTone.SUCCESS,
            )
        )
    }

    fun clearAiApiKey() {
        agentSecretVault.clearApiKey()
        refreshAiAgentVaultState()
        setAiAgentFeedback(
            AutoAccessibilityFeedback(
                messageRes = R.string.feedback_ai_agent_api_key_cleared,
                tone = FeedbackTone.INFO,
            )
        )
    }

    fun testAiConnection() {
        if (aiAgentActionState.value.isTestingConnection) return
        aiAgentActionState.update { it.copy(isTestingConnection = true) }
        viewModelScope.launch {
            var apiKey: String? = null
            var bearerToken: String? = null
            try {
                lastAiConfigUpdateJob?.join()
                val config = agentConfigStore.getConfig()
                apiKey = agentSecretVault.getApiKey()
                bearerToken = agentSecretVault.getBearerToken()
                if (config.providerType.requiresApiKey && apiKey.isNullOrBlank()) {
                    setAiAgentFeedback(
                        AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_ai_agent_api_key_required,
                            tone = FeedbackTone.WARNING,
                        )
                    )
                    return@launch
                }
                when (val result = aiProviderClient.testConnection(config, apiKey)) {
                    is AiClientResult.Success -> {
                        val safeMessage = sanitizeSecretText(result.value, apiKey, bearerToken)
                        setAiAgentFeedback(
                            AutoAccessibilityFeedback(
                                messageRes = R.string.feedback_ai_agent_test_succeeded,
                                formatArgs = listOf(FeedbackArg.Text(safeMessage)),
                                tone = FeedbackTone.SUCCESS,
                            )
                        )
                    }

                    is AiClientResult.Error -> {
                        val safeMessage = sanitizeSecretText(result.message, apiKey, bearerToken)
                        setAiAgentFeedback(
                            AutoAccessibilityFeedback(
                                messageRes = R.string.feedback_ai_agent_test_failed,
                                formatArgs = listOf(FeedbackArg.Text(safeMessage)),
                                tone = FeedbackTone.ERROR,
                            )
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                val safeMessage = sanitizeSecretText(
                    ex.message ?: ex.javaClass.simpleName,
                    apiKey ?: agentSecretVault.getApiKey(),
                    bearerToken ?: agentSecretVault.getBearerToken(),
                )
                setAiAgentFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_ai_agent_test_failed,
                        formatArgs = listOf(FeedbackArg.Text(safeMessage)),
                        tone = FeedbackTone.ERROR,
                    )
                )
            } finally {
                aiAgentActionState.update { it.copy(isTestingConnection = false) }
            }
        }
    }

    fun setAiBridgeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            lastAiConfigUpdateJob?.join()
            agentConfigStore.updateBridgeEnabled(enabled)
            if (enabled) {
                agentSecretVault.getOrCreateBearerToken()
                refreshAiAgentVaultState()
                val port = agentConfigStore.getConfig().bridgePort
                    .coerceIn(AiAgentDefaults.MIN_BRIDGE_PORT, AiAgentDefaults.MAX_BRIDGE_PORT)
                loopbackBridgeController.start(port).fold(
                    onSuccess = { boundPort ->
                        setAiAgentFeedback(
                            AutoAccessibilityFeedback(
                                messageRes = R.string.feedback_ai_agent_bridge_started,
                                formatArgs = listOf(FeedbackArg.Number(boundPort)),
                                tone = FeedbackTone.SUCCESS,
                            )
                        )
                    },
                    onFailure = { error ->
                        agentConfigStore.updateBridgeEnabled(false)
                        val safeMessage = sanitizeSecretText(
                            error.message ?: error.javaClass.simpleName,
                            agentSecretVault.getApiKey(),
                            agentSecretVault.getBearerToken(),
                        )
                        setAiAgentFeedback(
                            AutoAccessibilityFeedback(
                                messageRes = R.string.feedback_ai_agent_bridge_start_failed,
                                formatArgs = listOf(FeedbackArg.Text(safeMessage)),
                                tone = FeedbackTone.ERROR,
                            )
                        )
                    },
                )
            } else {
                loopbackBridgeController.stop()
                setAiAgentFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_ai_agent_bridge_stopped,
                        tone = FeedbackTone.INFO,
                    )
                )
            }
        }
    }

    fun updateAiBridgePort(port: Int) {
        val clamped = port.coerceIn(AiAgentDefaults.MIN_BRIDGE_PORT, AiAgentDefaults.MAX_BRIDGE_PORT)
        enqueueAiConfigUpdate {
            agentConfigStore.updateBridgePort(clamped)
            if (loopbackBridgeController.isRunning.value) {
                loopbackBridgeController.stop()
                loopbackBridgeController.start(clamped).fold(
                    onSuccess = { boundPort ->
                        setAiAgentFeedback(
                            AutoAccessibilityFeedback(
                                messageRes = R.string.feedback_ai_agent_bridge_restarted,
                                formatArgs = listOf(FeedbackArg.Number(boundPort)),
                                tone = FeedbackTone.INFO,
                            )
                        )
                    },
                    onFailure = { error ->
                        agentConfigStore.updateBridgeEnabled(false)
                        val safeMessage = sanitizeSecretText(
                            error.message ?: error.javaClass.simpleName,
                            agentSecretVault.getApiKey(),
                            agentSecretVault.getBearerToken(),
                        )
                        setAiAgentFeedback(
                            AutoAccessibilityFeedback(
                                messageRes = R.string.feedback_ai_agent_bridge_start_failed,
                                formatArgs = listOf(FeedbackArg.Text(safeMessage)),
                                tone = FeedbackTone.ERROR,
                            )
                        )
                    },
                )
            }
        }
    }

    /** Returns the raw Bearer token strictly on explicit user Copy button tap; never store in UI state. */
    fun getBridgeBearerTokenForClipboard(): String {
        val token = agentSecretVault.getOrCreateBearerToken()
        refreshAiAgentVaultState()
        return token
    }

    fun onBridgeBearerTokenCopied() {
        setAiAgentFeedback(
            AutoAccessibilityFeedback(
                messageRes = R.string.feedback_ai_agent_token_copied,
                tone = FeedbackTone.INFO,
            )
        )
    }

    fun regenerateBridgeBearerToken() {
        agentSecretVault.regenerateBearerToken()
        refreshAiAgentVaultState()
        setAiAgentFeedback(
            AutoAccessibilityFeedback(
                messageRes = R.string.feedback_ai_agent_token_regenerated,
                tone = FeedbackTone.INFO,
            )
        )
    }

    fun importOfflineRoutineJson(rawJson: String): Boolean {
        if (rawJson.isBlank()) {
            setAiAgentFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_ai_agent_routine_json_empty,
                    tone = FeedbackTone.WARNING,
                )
            )
            return false
        }
        return routineJsonCodec.decodeRoutine(rawJson).fold(
            onSuccess = { routine ->
                enqueueAiConfigUpdate {
                    agentConfigStore.saveRoutine(routine)
                }
                setAiAgentFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_ai_agent_routine_imported,
                        formatArgs = listOf(FeedbackArg.Text(routine.name)),
                        tone = FeedbackTone.SUCCESS,
                    )
                )
                true
            },
            onFailure = { error ->
                setAiAgentFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_ai_agent_routine_import_failed,
                        formatArgs = listOf(FeedbackArg.Text(error.message ?: error.javaClass.simpleName)),
                        tone = FeedbackTone.ERROR,
                    )
                )
                false
            },
        )
    }

    fun runOfflineRoutine(routine: OfflineUiRoutine) {
        if (!agentServiceBridge.isAttached.value) {
            setAiAgentFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_ai_agent_service_not_connected,
                    tone = FeedbackTone.WARNING,
                )
            )
            return
        }
        offlineUiRoutineEngine.startRoutine(routine)
        setAiAgentFeedback(
            AutoAccessibilityFeedback(
                messageRes = R.string.feedback_ai_agent_routine_started,
                formatArgs = listOf(FeedbackArg.Text(routine.name)),
                tone = FeedbackTone.INFO,
            )
        )
    }

    fun deleteOfflineRoutine(routineId: String) {
        enqueueAiConfigUpdate {
            agentConfigStore.deleteRoutine(routineId)
        }
        setAiAgentFeedback(
            AutoAccessibilityFeedback(
                messageRes = R.string.feedback_ai_agent_routine_deleted,
                tone = FeedbackTone.INFO,
            )
        )
    }

    private fun enqueueAiConfigUpdate(block: suspend () -> Unit) {
        val previous = lastAiConfigUpdateJob
        lastAiConfigUpdateJob = viewModelScope.launch {
            previous?.join()
            block()
        }
    }

    private fun readAiAgentVaultState(): AiAgentVaultState =
        AiAgentVaultState(
            hasApiKey = agentSecretVault.hasApiKey(),
            hasBearerToken = agentSecretVault.hasBearerToken(),
            maskedBearerTokenPreview = agentSecretVault.getMaskedBearerTokenPreview(),
        )

    private fun refreshAiAgentVaultState() {
        aiAgentVaultState.value = readAiAgentVaultState()
    }

    private fun setAiAgentFeedback(feedback: AutoAccessibilityFeedback?) {
        val next = feedback?.copy(id = feedbackIdGenerator.incrementAndGet())
        aiAgentActionState.update { it.copy(feedback = next) }
    }

    private fun ensureShizukuReadyForMultiUser(): Boolean {
        if (shizukuGranter.refreshStatus() != ShizukuStatus.READY) {
            setMultiUserShizukuNotReadyFeedback()
            return false
        }
        return true
    }

    private fun isTargetUserKnownStopped(targetUserId: Int): Boolean {
        val target = multiUserState.value.users.firstOrNull { it.id == targetUserId }
        if (target != null && !target.isRunning) {
            setFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_multi_user_user_stopped,
                    formatArgs = listOf(FeedbackArg.Number(targetUserId)),
                    tone = FeedbackTone.WARNING,
                )
            )
            return true
        }
        return false
    }

    private fun handleMultiUserCopyResult(
        result: MultiUserActionResult,
        successFeedback: AutoAccessibilityFeedback,
    ) {
        when (result) {
            is MultiUserActionResult.Success -> setFeedback(successFeedback)
            MultiUserActionResult.ShizukuNotReady -> setMultiUserShizukuNotReadyFeedback()
            is MultiUserActionResult.Failed -> setMultiUserFailedFeedback(result.message)
            is MultiUserActionResult.UsersLoaded -> Unit
        }
    }

    private fun setMultiUserShizukuNotReadyFeedback() {
        setFeedback(
            AutoAccessibilityFeedback(
                messageRes = R.string.feedback_multi_user_shizuku_not_ready,
                tone = FeedbackTone.WARNING,
            )
        )
    }

    private fun setMultiUserFailedFeedback(message: String) {
        setFeedback(
            AutoAccessibilityFeedback(
                messageRes = R.string.feedback_multi_user_action_failed,
                formatArgs = listOf(FeedbackArg.Text(message)),
                tone = FeedbackTone.ERROR,
            )
        )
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
                setFeedback(result.toFeedback(isServiceRunning = isAccessibilityServiceRunning()))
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
            setFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_shizuku_open_failed,
                    tone = FeedbackTone.WARNING,
                )
            )
        }
    }

    fun grantViaShizuku() {
        val status = shizukuGranter.refreshStatus()
        when (status) {
            ShizukuStatus.NOT_INSTALLED -> {
                val opened = shizukuGranter.openShizuku()
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = if (opened) {
                            R.string.feedback_shizuku_opening
                        } else {
                            R.string.feedback_shizuku_not_installed
                        },
                        tone = FeedbackTone.WARNING,
                    )
                )
                return
            }

            ShizukuStatus.NOT_RUNNING -> {
                val opened = shizukuGranter.openShizuku()
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = if (opened) {
                            R.string.feedback_shizuku_not_running_opened
                        } else {
                            R.string.feedback_shizuku_not_running
                        },
                        tone = FeedbackTone.WARNING,
                    )
                )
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
                handlePrivilegeGrantResult(
                    result = result,
                    source = FeedbackArg.Res(R.string.feedback_source_shizuku),
                    grantedTypes = SHIZUKU_CORE_GRANT_TYPES,
                )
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
            setFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_adb_command_copied_shell,
                    formatArgs = listOf(FeedbackArg.Res(command.labelRes)),
                    tone = FeedbackTone.INFO,
                )
            )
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
                        settingsRepository.awaitAutoAccessibilityEnabled()
                    ) {
                        val enableResult = reconnectAndPollAccessibility(
                            forceCycle = true,
                            cooldownMs = 0L,
                        )
                        setFeedback(
                            enableResult.toFeedback(
                                isServiceRunning = isAccessibilityServiceRunning(),
                            )
                        )
                    } else {
                        setFeedback(
                            AutoAccessibilityFeedback(
                                messageRes = R.string.feedback_single_grant_succeeded,
                                formatArgs = listOf(FeedbackArg.Res(command.labelRes)),
                                tone = FeedbackTone.SUCCESS,
                            )
                        )
                    }
                } else {
                    handlePrivilegeGrantResult(
                        result = result,
                        source = FeedbackArg.Res(R.string.feedback_source_shizuku),
                        grantedTypes = listOf(type),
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
            setFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_wireless_invalid_code,
                    tone = FeedbackTone.WARNING,
                )
            )
            return
        }

        viewModelScope.launch {
            val result = wirelessGranter.pairAndGrant(sanitizedCode, pairingPortOverride)
            handlePrivilegeGrantResult(
                result = result,
                source = FeedbackArg.Res(R.string.feedback_source_wireless_adb),
                grantedTypes = GrantCommandType.entries,
            )
            refreshPermissions()
        }
    }

    fun grantWirelessAlreadyPaired() {
        viewModelScope.launch {
            val result = wirelessGranter.grantWithPairedConnection()
            handlePrivilegeGrantResult(
                result = result,
                source = FeedbackArg.Res(R.string.feedback_source_wireless_adb),
                grantedTypes = GrantCommandType.entries,
            )
            refreshPermissions()
        }
    }

    fun openWirelessDebuggingSettings() {
        if (!wirelessGranter.openWirelessDebuggingSettings()) {
            setFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_wireless_open_settings_failed,
                    tone = FeedbackTone.WARNING,
                )
            )
        }
    }

    fun openNotificationSettings() {
        if (!wirelessGranter.openNotificationSettings()) {
            setFeedback(
                AutoAccessibilityFeedback(
                    messageRes = R.string.feedback_notification_open_settings_failed,
                    tone = FeedbackTone.WARNING,
                )
            )
        }
    }

    fun resetWirelessPairing() {
        wirelessGranter.resetState()
        setFeedback(null)
    }

    /** The user may come back from the permissions screen or the settings of the device. */
    fun refreshPermissions() {
        missingPermissionsCount.value = countMissingPermissions()
        hasWriteSecureSettings.value = autoAccessibilityEnabler.hasWriteSecureSettingsPermission()
        shizukuGranter.refreshStatus()
        refreshAiAgentVaultState()
        aiAgentActionState.update { it.copy(isOverlayShowing = agentOverlayLauncher.isOverlayShowing()) }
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
        grantedTypes: Collection<GrantCommandType>,
        cooldownMs: Long = 0L,
    ) {
        when (result) {
            is PrivilegeGrantResult.Success -> {
                sessionVerifiedGrants.update { it + grantedTypes }
                if (settingsRepository.awaitAutoAccessibilityEnabled()) {
                    val enableResult = reconnectAndPollAccessibility(
                        forceCycle = !isAccessibilityServiceRunning(),
                        cooldownMs = cooldownMs,
                    )
                    setFeedback(enableResult.toFeedback(isServiceRunning = isAccessibilityServiceRunning()))
                } else {
                    setFeedback(
                        AutoAccessibilityFeedback(
                            messageRes = R.string.feedback_permissions_granted,
                            formatArgs = listOf(source),
                            tone = FeedbackTone.SUCCESS,
                        )
                    )
                }
            }

            PrivilegeGrantResult.ShizukuNotInstalled ->
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_shizuku_not_installed,
                        tone = FeedbackTone.WARNING,
                    )
                )

            PrivilegeGrantResult.ShizukuNotRunning ->
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_shizuku_not_running,
                        tone = FeedbackTone.WARNING,
                    )
                )

            PrivilegeGrantResult.ShizukuPermissionDenied ->
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_shizuku_permission_denied,
                        tone = FeedbackTone.WARNING,
                    )
                )

            PrivilegeGrantResult.NotificationPermissionDenied ->
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_wireless_notification_permission_denied,
                        tone = FeedbackTone.WARNING,
                    )
                )

            is PrivilegeGrantResult.HyperOsSecurityBlocked ->
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_hyperos_blocked_source,
                        formatArgs = listOf(source),
                        tone = FeedbackTone.ERROR,
                        hyperOsGuidance = result.guidance,
                    )
                )

            is PrivilegeGrantResult.Failed ->
                setFeedback(
                    AutoAccessibilityFeedback(
                        messageRes = R.string.feedback_source_failed,
                        formatArgs = listOf(source, FeedbackArg.Text(result.message)),
                        tone = FeedbackTone.ERROR,
                    )
                )
        }
    }

    private fun setFeedback(feedback: AutoAccessibilityFeedback?) {
        val next = feedback?.copy(id = feedbackIdGenerator.incrementAndGet())
        autoAccessibilityActionState.update { it.copy(feedback = next) }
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
        AdbGrantCommand(
            type = GrantCommandType.PROJECT_MEDIA,
            labelRes = R.string.label_adb_cmd_project_media,
            command = "appops set $packageName PROJECT_MEDIA allow",
        ),
    )

internal fun parsePersistentCounterNames(raw: String): Set<String> =
    raw.split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toCollection(linkedSetOf())

private data class AutoAccessibilityActionState(
    val isShizukuGranting: Boolean = false,
    val isReconnecting: Boolean = false,
    val grantingCommandType: GrantCommandType? = null,
    val feedback: AutoAccessibilityFeedback? = null,
)

private data class EngineGroupA(
    val isAdaptiveFpsEnabled: Boolean,
    val isVolumeKeyToggleEnabled: Boolean,
    val humanizer: HumanizerProfile,
    val touchGracePause: TouchGracePauseSettings,
)

private data class PersistentCountersActionState(
    val selectedScenarioId: Long? = null,
    val counterNames: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
)

private data class AiAgentVaultState(
    val hasApiKey: Boolean = false,
    val hasBearerToken: Boolean = false,
    val maskedBearerTokenPreview: String = "",
)

private data class AiAgentActionState(
    val isTestingConnection: Boolean = false,
    val isOverlayShowing: Boolean = false,
    val feedback: AutoAccessibilityFeedback? = null,
)

private fun selectActiveRunState(
    liveState: AgentRunState,
    routineState: AgentRunState,
): AgentRunState =
    when {
        liveState is AgentRunState.RunningAgent -> liveState
        routineState is AgentRunState.RunningRoutine -> routineState
        liveState !is AgentRunState.Idle -> liveState
        else -> routineState
    }

internal fun sanitizeSecretText(message: String, vararg secrets: String?): String {
    var sanitized = message
    for (raw in secrets) {
        val secret = raw?.trim().orEmpty()
        if (secret.length >= MIN_SCRUB_SECRET_LENGTH) {
            sanitized = sanitized.replace(secret, REDACTED_SECRET_PLACEHOLDER)
        }
    }
    return sanitized
}

private const val MIN_SCRUB_SECRET_LENGTH = 4
private const val REDACTED_SECRET_PLACEHOLDER = "[REDACTED]"

private val SHIZUKU_CORE_GRANT_TYPES: List<GrantCommandType> = listOf(
    GrantCommandType.WRITE_SECURE_SETTINGS,
    GrantCommandType.ACCESS_RESTRICTED_SETTINGS,
    GrantCommandType.RUN_ANY_IN_BACKGROUND,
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
internal const val FREEZE_WATCHDOG_RECOVERY_GROUP_UI_MIN = 0L
internal const val FREEZE_WATCHDOG_RECOVERY_GROUP_MAX = 999_999_999L
internal const val FREEZE_WATCHDOG_NO_RECOVERY_GROUP_ID = -1L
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
