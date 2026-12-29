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
package com.buzbuz.smartautoclicker.feature.launcher.ui.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.designsystem.components.appbar.AppTopBar
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.IconTextButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.IconTextButtonStyle
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.LoadableButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.OutlinedLoadableButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.TitleIconButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.cards.CardStyle
import com.buzbuz.smartautoclicker.core.common.designsystem.components.cards.ContentCard
import com.buzbuz.smartautoclicker.core.common.designsystem.components.dividers.HorizontalFieldDivider
import com.buzbuz.smartautoclicker.core.common.designsystem.components.fields.DataDisplayField
import com.buzbuz.smartautoclicker.core.common.designsystem.components.fields.RadioButtonField
import com.buzbuz.smartautoclicker.core.common.designsystem.components.fields.SelectorField
import com.buzbuz.smartautoclicker.core.common.designsystem.components.fields.SwitchField
import com.buzbuz.smartautoclicker.core.common.designsystem.components.fields.TextInputField
import com.buzbuz.smartautoclicker.core.common.designsystem.components.fields.rememberSyncedTextFieldState
import com.buzbuz.smartautoclicker.core.common.designsystem.components.lists.SectionHeader
import com.buzbuz.smartautoclicker.core.common.designsystem.components.text.FieldDescription
import com.buzbuz.smartautoclicker.core.common.designsystem.preview.ScreenPreviews
import com.buzbuz.smartautoclicker.core.common.designsystem.theme.KlickrTheme
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProPurchase
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProStatus
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerPreset
import com.buzbuz.smartautoclicker.feature.launcher.R
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProCheckState
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProFieldUiState
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProSettingsField

import java.math.BigDecimal
import java.util.Locale

import com.buzbuz.smartautoclicker.core.common.designsystem.R as DesignSystemR

/** Displays the application settings. */
@Composable
fun SettingsScreen(
    onNavigateUp: () -> Unit,
    onPermissionsClick: () -> Unit,
    scrollToPro: Boolean = false,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activity = LocalActivity.current as? ComponentActivity
    val context = LocalContext.current
    val bridgeTokenClipLabel = stringResource(R.string.label_ai_agent_bridge_token)

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) viewModel.startWirelessPairing()
        else viewModel.openNotificationSettings()
    }

    val importSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let(viewModel::importSettingsJsonFromUri)
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshPermissions() }

    Settings(
        uiState = uiState,
        onNavigateUp = dropUnlessResumed(block = onNavigateUp),
        onSwitchClick = viewModel::toggle,
        onPermissionsClick = dropUnlessResumed(block = onPermissionsClick),
        onAutoAccessibilityToggle = viewModel::onAutoAccessibilityToggle,
        onAutoGrantWirelessBackupToggle = viewModel::onAutoGrantWirelessBackupToggle,
        onReconnectNowClick = viewModel::reconnectAccessibilityNow,
        onCopyCommandClick = { label, command -> context.copyCommandToClipboard(label, command) },
        onAdbGrantCommandClick = { type ->
            val label = uiState?.autoAccessibility?.adbCommands
                ?.firstOrNull { it.type == type }
                ?.labelRes
                ?.let(context::getString)
                ?: type.name
            viewModel.onAdbGrantCommandClicked(type) { command ->
                context.copyCommandToClipboard(label, command)
            }
        },
        onShizukuGrantClick = viewModel::grantViaShizuku,
        onOpenShizukuClick = viewModel::openShizuku,
        onRefreshShizukuClick = viewModel::refreshShizukuStatus,
        onStartWirelessPairing = viewModel::startWirelessPairing,
        onStopWirelessPairing = viewModel::stopWirelessPairing,
        onPairAndGrantWireless = { pairCode -> viewModel.pairAndGrantWireless(pairCode) },
        onGrantWirelessAlreadyPaired = viewModel::grantWirelessAlreadyPaired,
        onOpenWirelessDebuggingSettings = viewModel::openWirelessDebuggingSettings,
        onRequestNotificationPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.openNotificationSettings()
            }
        },
        onOpenNotificationSettings = viewModel::openNotificationSettings,
        onResetWirelessPairing = viewModel::resetWirelessPairing,
        onRefreshSecondaryUsers = viewModel::refreshSecondaryUsers,
        onInstallAndGrantForUser = viewModel::installAndGrantForUser,
        onSyncSettingsToUser = viewModel::syncSettingsToUser,
        onSyncScenariosToUser = viewModel::syncScenariosToUser,
        onImportSettingsClick = {
            try {
                importSettingsLauncher.launch(SETTINGS_IMPORT_MIME_TYPES)
            } catch (_: ActivityNotFoundException) {
                viewModel.onSettingsImportPickerUnavailable()
            }
        },
        onAdaptiveFpsToggle = viewModel::toggleAdaptiveFps,
        onVolumeKeyToggle = viewModel::toggleVolumeKeyToggle,
        onHumanizerEnabledChange = viewModel::setHumanizerEnabled,
        onHumanizerPresetSelected = viewModel::setHumanizerPreset,
        onHumanizerPositionOffsetChange = viewModel::setHumanizerPositionOffset,
        onHumanizerDurationJitterChange = viewModel::setHumanizerDurationJitter,
        onHumanizerPauseJitterChange = viewModel::setHumanizerPauseJitter,
        onHumanizerBezierEnabledChange = viewModel::setHumanizerBezierEnabled,
        onTouchGracePauseEnabledChange = viewModel::setTouchGracePauseEnabled,
        onTouchGracePauseDurationChange = viewModel::setTouchGracePauseDurationMs,
        onFreezeWatchdogEnabledChange = viewModel::setFreezeWatchdogEnabled,
        onFreezeWatchdogTimeoutChange = viewModel::setFreezeWatchdogTimeoutSeconds,
        onFreezeWatchdogRecoveryGroupIdChange = viewModel::setFreezeWatchdogRecoveryGroupId,
        onFreezeWatchdogPauseOnFreezeChange = viewModel::setFreezeWatchdogPauseOnFreeze,
        onStepConfirmEnabledChange = viewModel::setStepConfirmEnabled,
        onStepConfirmMaxWaitChange = viewModel::setStepConfirmMaxWaitMs,
        onSafetyGuardEnabledChange = viewModel::setSafetyGuardEnabled,
        onSafetyGuardCounterNameChange = viewModel::setSafetyGuardWatchedCounterName,
        onSafetyGuardMaxValueChange = viewModel::setSafetyGuardMaxCounterValue,
        onSafetyGuardStopOnCapChange = viewModel::setSafetyGuardStopOnCap,
        onOpenPersistentCounters = viewModel::openPersistentCountersDialog,
        onSelectPersistentCounterScenario = viewModel::selectPersistentCounterScenario,
        onSavePersistentCounters = viewModel::savePersistentCounterNames,
        onMiniHudPinnedCounterNameChanged = viewModel::setMiniHudPinnedCounterName,
        onAiLaunchOverlayClick = viewModel::launchAiAgentOverlay,
        onAiSelectProvider = viewModel::selectAiProvider,
        onAiBaseUrlChange = viewModel::updateAiBaseUrl,
        onAiModelNameChange = viewModel::updateAiModelName,
        onAiMaxStepsChange = viewModel::updateAiMaxSteps,
        onAiSaveApiKey = viewModel::saveAiApiKey,
        onAiClearApiKey = viewModel::clearAiApiKey,
        onAiTestConnectionClick = viewModel::testAiConnection,
        onAiImportRoutineJson = viewModel::importOfflineRoutineJson,
        onAiRunRoutine = viewModel::runOfflineRoutine,
        onAiDeleteRoutine = viewModel::deleteOfflineRoutine,
        onAiBridgeEnabledChange = viewModel::setAiBridgeEnabled,
        onAiBridgePortChange = viewModel::updateAiBridgePort,
        onAiCopyBridgeTokenClick = {
            val token = viewModel.getBridgeBearerTokenForClipboard()
            if (token.isNotEmpty()) {
                context.copySensitiveTextToClipboard(
                    label = bridgeTokenClipLabel,
                    secret = token,
                )
                viewModel.onBridgeBearerTokenCopied()
            }
        },
        onAiRegenerateBridgeTokenClick = viewModel::regenerateBridgeBearerToken,
        onPrivacySettingsClick = dropUnlessResumed { activity?.let(viewModel::showPrivacySettings) },
        onTroubleshootingClick = dropUnlessResumed { activity?.let(viewModel::showTroubleshootingDialog) },
        onProCheckAgain = viewModel::checkPurchasesAgain,
        getProPurchaseInfo = viewModel::getPurchaseInfo,
        scrollToPro = scrollToPro,
    )
}

/**
 * @param uiState the state of the settings, null while they are loading.
 * @param scrollToPro true to scroll to the Pro field once it is displayed, the first time only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Settings(
    uiState: SettingsUiState?,
    onNavigateUp: () -> Unit,
    onSwitchClick: (SettingsSwitch) -> Unit,
    onPermissionsClick: () -> Unit,
    onPrivacySettingsClick: () -> Unit,
    onTroubleshootingClick: () -> Unit,
    onProCheckAgain: () -> Unit,
    getProPurchaseInfo: () -> String?,
    modifier: Modifier = Modifier,
    scrollToPro: Boolean = false,
    onAutoAccessibilityToggle: (Boolean) -> Unit = {},
    onAutoGrantWirelessBackupToggle: () -> Unit = {},
    onReconnectNowClick: () -> Unit = {},
    onCopyCommandClick: (label: String, command: String) -> Unit = { _, _ -> },
    onAdbGrantCommandClick: (GrantCommandType) -> Unit = {},
    onShizukuGrantClick: () -> Unit = {},
    onOpenShizukuClick: () -> Unit = {},
    onRefreshShizukuClick: () -> Unit = {},
    onStartWirelessPairing: () -> Unit = {},
    onStopWirelessPairing: () -> Unit = {},
    onPairAndGrantWireless: (String) -> Unit = {},
    onGrantWirelessAlreadyPaired: () -> Unit = {},
    onOpenWirelessDebuggingSettings: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    onOpenNotificationSettings: () -> Unit = {},
    onResetWirelessPairing: () -> Unit = {},
    onRefreshSecondaryUsers: () -> Unit = {},
    onInstallAndGrantForUser: (Int) -> Unit = {},
    onSyncSettingsToUser: (Int) -> Unit = {},
    onSyncScenariosToUser: (Int) -> Unit = {},
    onImportSettingsClick: () -> Unit = {},
    onAdaptiveFpsToggle: () -> Unit = {},
    onVolumeKeyToggle: () -> Unit = {},
    onHumanizerEnabledChange: (Boolean) -> Unit = {},
    onHumanizerPresetSelected: (HumanizerPreset) -> Unit = {},
    onHumanizerPositionOffsetChange: (String) -> Unit = {},
    onHumanizerDurationJitterChange: (String) -> Unit = {},
    onHumanizerPauseJitterChange: (String) -> Unit = {},
    onHumanizerBezierEnabledChange: (Boolean) -> Unit = {},
    onTouchGracePauseEnabledChange: (Boolean) -> Unit = {},
    onTouchGracePauseDurationChange: (String) -> Unit = {},
    onFreezeWatchdogEnabledChange: (Boolean) -> Unit = {},
    onFreezeWatchdogTimeoutChange: (String) -> Unit = {},
    onFreezeWatchdogRecoveryGroupIdChange: (String) -> Unit = {},
    onFreezeWatchdogPauseOnFreezeChange: (Boolean) -> Unit = {},
    onStepConfirmEnabledChange: (Boolean) -> Unit = {},
    onStepConfirmMaxWaitChange: (String) -> Unit = {},
    onSafetyGuardEnabledChange: (Boolean) -> Unit = {},
    onSafetyGuardCounterNameChange: (String) -> Unit = {},
    onSafetyGuardMaxValueChange: (String) -> Unit = {},
    onSafetyGuardStopOnCapChange: (Boolean) -> Unit = {},
    onOpenPersistentCounters: () -> Unit = {},
    onSelectPersistentCounterScenario: (Long) -> Unit = {},
    onSavePersistentCounters: (scenarioId: Long, rawNames: String) -> Unit = { _, _ -> },
    onMiniHudPinnedCounterNameChanged: (String) -> Unit = {},
    onAiLaunchOverlayClick: () -> Unit = {},
    onAiSelectProvider: (AiProviderType) -> Unit = {},
    onAiBaseUrlChange: (String) -> Unit = {},
    onAiModelNameChange: (String) -> Unit = {},
    onAiMaxStepsChange: (Int) -> Unit = {},
    onAiSaveApiKey: (String) -> Unit = {},
    onAiClearApiKey: () -> Unit = {},
    onAiTestConnectionClick: () -> Unit = {},
    onAiImportRoutineJson: (String) -> Boolean = { false },
    onAiRunRoutine: (OfflineUiRoutine) -> Unit = {},
    onAiDeleteRoutine: (String) -> Unit = {},
    onAiBridgeEnabledChange: (Boolean) -> Unit = {},
    onAiBridgePortChange: (Int) -> Unit = {},
    onAiCopyBridgeTokenClick: () -> Unit = {},
    onAiRegenerateBridgeTokenClick: () -> Unit = {},
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val proFieldRequester = remember { BringIntoViewRequester() }
    var isScrolledToPro by rememberSaveable { mutableStateOf(false) }
    var lastShownFeedbackId by rememberSaveable { mutableStateOf<Long?>(null) }
    var lastShownAiFeedbackId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showPersistentCountersDialog by rememberSaveable { mutableStateOf(false) }
    var showOfflineRoutinesDialog by rememberSaveable { mutableStateOf(false) }

    val latestFeedback = uiState?.autoAccessibility?.feedback
    LaunchedEffect(latestFeedback) {
        val feedback = latestFeedback ?: return@LaunchedEffect
        if (feedback.id != 0L && lastShownFeedbackId == feedback.id) return@LaunchedEffect
        lastShownFeedbackId = feedback.id
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(
            message = feedback.resolveMessage(context),
            withDismissAction = true,
            duration = SnackbarDuration.Short,
        )
    }

    val latestAiFeedback = uiState?.aiAgent?.feedback
    LaunchedEffect(latestAiFeedback) {
        val feedback = latestAiFeedback ?: return@LaunchedEffect
        if (feedback.id != 0L && lastShownAiFeedbackId == feedback.id) return@LaunchedEffect
        lastShownAiFeedbackId = feedback.id
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(
            message = feedback.resolveMessage(context),
            withDismissAction = true,
            duration = SnackbarDuration.Short,
        )
    }

    val isProShown = uiState?.pro != null
    LaunchedEffect(isProShown) {
        if (!scrollToPro || !isProShown || isScrolledToPro) return@LaunchedEffect
        withFrameNanos {} // The field must be laid out to be brought into view
        proFieldRequester.bringIntoView()
        isScrolledToPro = true
    }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.activity_settings_title),
                onNavigateUp = onNavigateUp,
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { contentPadding ->
        if (uiState == null) return@Scaffold

        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(contentPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = KlickrTheme.spacing.l, vertical = KlickrTheme.spacing.m),
            ) {
                SectionHeader(
                    title = stringResource(R.string.list_header_settings_permissions),
                    icon = R.drawable.ic_settings_section_permissions,
                )
                SelectorField(
                    title = stringResource(R.string.field_permissions_state_title),
                    description = FieldDescription.Single(
                        if (uiState.missingPermissionsCount == 0) {
                            stringResource(R.string.field_permissions_state_all_granted)
                        } else {
                            pluralStringResource(
                                R.plurals.field_permissions_state_missing,
                                uiState.missingPermissionsCount,
                                uiState.missingPermissionsCount,
                            )
                        }
                    ),
                    isError = uiState.missingPermissionsCount != 0,
                    onClick = onPermissionsClick,
                )
                SettingsSwitches(
                    switches = uiState.switches.filter { it.type.section == SettingsSection.PERMISSIONS },
                    onSwitchClick = onSwitchClick,
                    showFirstDivider = true,
                )

                AutoAccessibilitySection(
                    state = uiState.autoAccessibility,
                    multiUserState = uiState.multiUser,
                    onToggle = onAutoAccessibilityToggle,
                    onAutoGrantWirelessBackupToggle = onAutoGrantWirelessBackupToggle,
                    onReconnectNowClick = onReconnectNowClick,
                    onCopyCommandClick = onCopyCommandClick,
                    onAdbGrantCommandClick = onAdbGrantCommandClick,
                    onShizukuGrantClick = onShizukuGrantClick,
                    onOpenShizukuClick = onOpenShizukuClick,
                    onRefreshShizukuClick = onRefreshShizukuClick,
                    onStartWirelessPairing = onStartWirelessPairing,
                    onStopWirelessPairing = onStopWirelessPairing,
                    onPairAndGrantWireless = onPairAndGrantWireless,
                    onGrantWirelessAlreadyPaired = onGrantWirelessAlreadyPaired,
                    onOpenWirelessDebuggingSettings = onOpenWirelessDebuggingSettings,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onOpenNotificationSettings = onOpenNotificationSettings,
                    onResetWirelessPairing = onResetWirelessPairing,
                    onRefreshSecondaryUsers = onRefreshSecondaryUsers,
                    onInstallAndGrantForUser = onInstallAndGrantForUser,
                    onSyncSettingsToUser = onSyncSettingsToUser,
                    onSyncScenariosToUser = onSyncScenariosToUser,
                    onImportSettingsClick = onImportSettingsClick,
                )

                // Scenario filters switch is available on all devices, the section is never empty
                SectionHeader(
                    title = stringResource(R.string.list_header_settings_ui),
                    icon = R.drawable.ic_settings_section_ui,
                )
                SettingsSwitches(
                    switches = uiState.switches.filter { it.type.section == SettingsSection.UI },
                    onSwitchClick = onSwitchClick,
                )
                HorizontalFieldDivider()
                LanguageSelectorField()

                EngineReliabilitySection(
                    state = uiState.engineReliability,
                    onAdaptiveFpsToggle = onAdaptiveFpsToggle,
                    onVolumeKeyToggle = onVolumeKeyToggle,
                    onHumanizerEnabledChange = onHumanizerEnabledChange,
                    onHumanizerPresetSelected = onHumanizerPresetSelected,
                    onHumanizerPositionOffsetChange = onHumanizerPositionOffsetChange,
                    onHumanizerDurationJitterChange = onHumanizerDurationJitterChange,
                    onHumanizerPauseJitterChange = onHumanizerPauseJitterChange,
                    onHumanizerBezierEnabledChange = onHumanizerBezierEnabledChange,
                    onTouchGracePauseEnabledChange = onTouchGracePauseEnabledChange,
                    onTouchGracePauseDurationChange = onTouchGracePauseDurationChange,
                    onFreezeWatchdogEnabledChange = onFreezeWatchdogEnabledChange,
                    onFreezeWatchdogTimeoutChange = onFreezeWatchdogTimeoutChange,
                    onFreezeWatchdogRecoveryGroupIdChange = onFreezeWatchdogRecoveryGroupIdChange,
                    onFreezeWatchdogPauseOnFreezeChange = onFreezeWatchdogPauseOnFreezeChange,
                    onStepConfirmEnabledChange = onStepConfirmEnabledChange,
                    onStepConfirmMaxWaitChange = onStepConfirmMaxWaitChange,
                    onSafetyGuardEnabledChange = onSafetyGuardEnabledChange,
                    onSafetyGuardCounterNameChange = onSafetyGuardCounterNameChange,
                    onSafetyGuardMaxValueChange = onSafetyGuardMaxValueChange,
                    onSafetyGuardStopOnCapChange = onSafetyGuardStopOnCapChange,
                    onManagePersistentCountersClick = {
                        onOpenPersistentCounters()
                        showPersistentCountersDialog = true
                    },
                    onMiniHudPinnedCounterNameChanged = onMiniHudPinnedCounterNameChanged,
                )

                AiAgentSettingsCard(
                    state = uiState.aiAgent,
                    onLaunchOverlayClick = onAiLaunchOverlayClick,
                    onSelectProvider = onAiSelectProvider,
                    onBaseUrlChange = onAiBaseUrlChange,
                    onModelNameChange = onAiModelNameChange,
                    onMaxStepsChange = onAiMaxStepsChange,
                    onSaveApiKey = onAiSaveApiKey,
                    onClearApiKey = onAiClearApiKey,
                    onTestConnectionClick = onAiTestConnectionClick,
                    onOpenRoutinesClick = { showOfflineRoutinesDialog = true },
                    onBridgeEnabledChange = onAiBridgeEnabledChange,
                    onBridgePortChange = onAiBridgePortChange,
                    onCopyBridgeTokenClick = onAiCopyBridgeTokenClick,
                    onRegenerateBridgeTokenClick = onAiRegenerateBridgeTokenClick,
                    modifier = Modifier.padding(top = KlickrTheme.spacing.m),
                )

                SectionHeader(
                    title = stringResource(R.string.list_header_settings_app),
                    icon = R.drawable.ic_settings_section_app,
                )
                SelectorField(
                    title = stringResource(R.string.field_troubleshooting),
                    onClick = onTroubleshootingClick,
                )
                if (uiState.showPrivacySettings) {
                    HorizontalFieldDivider()
                    SelectorField(title = stringResource(R.string.field_privacy), onClick = onPrivacySettingsClick)
                }
                HorizontalFieldDivider()
                AppVersionField(
                    title = stringResource(R.string.field_app_version),
                    version = uiState.appVersion,
                )
                if (uiState.pro != null) {
                    HorizontalFieldDivider()
                    ProSettingsField(
                        state = uiState.pro,
                        onCheckAgain = onProCheckAgain,
                        getPurchaseInfo = getProPurchaseInfo,
                        modifier = Modifier.bringIntoViewRequester(proFieldRequester),
                    )
                }
            }
        }
    }

    if (showPersistentCountersDialog && uiState != null) {
        PersistentCountersDialog(
            state = uiState.persistentCounters,
            onScenarioSelected = onSelectPersistentCounterScenario,
            onSave = { scenarioId, rawNames ->
                onSavePersistentCounters(scenarioId, rawNames)
                showPersistentCountersDialog = false
            },
            onDismiss = { showPersistentCountersDialog = false },
        )
    }

    if (showOfflineRoutinesDialog && uiState != null) {
        OfflineUiRoutinesDialog(
            routines = uiState.aiAgent.routines,
            onImportRoutineJson = onAiImportRoutineJson,
            onRunRoutine = { routine ->
                onAiRunRoutine(routine)
                showOfflineRoutinesDialog = false
            },
            onDeleteRoutine = onAiDeleteRoutine,
            onDismiss = { showOfflineRoutinesDialog = false },
        )
    }
}

@Composable
private fun AppVersionField(
    title: String,
    version: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = KlickrTheme.dimensions.fieldMinHeight),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(vertical = KlickrTheme.spacing.xxs),
            style = KlickrTheme.typography.fieldTitle,
            color = MaterialTheme.colorScheme.onSurface,
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = version,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = KlickrTheme.spacing.xxs),
                style = KlickrTheme.typography.fieldDescription.copy(textDirection = TextDirection.Ltr),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AutoAccessibilitySection(
    state: AutoAccessibilityUiState,
    multiUserState: MultiUserSyncUiState,
    onToggle: (Boolean) -> Unit,
    onAutoGrantWirelessBackupToggle: () -> Unit,
    onReconnectNowClick: () -> Unit,
    onCopyCommandClick: (label: String, command: String) -> Unit,
    onAdbGrantCommandClick: (GrantCommandType) -> Unit,
    onShizukuGrantClick: () -> Unit,
    onOpenShizukuClick: () -> Unit,
    onRefreshShizukuClick: () -> Unit,
    onStartWirelessPairing: () -> Unit,
    onStopWirelessPairing: () -> Unit,
    onPairAndGrantWireless: (String) -> Unit,
    onGrantWirelessAlreadyPaired: () -> Unit,
    onOpenWirelessDebuggingSettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onResetWirelessPairing: () -> Unit,
    onRefreshSecondaryUsers: () -> Unit,
    onInstallAndGrantForUser: (Int) -> Unit,
    onSyncSettingsToUser: (Int) -> Unit,
    onSyncScenariosToUser: (Int) -> Unit,
    onImportSettingsClick: () -> Unit,
) {
    val wirelessHyperOsGuidance = (state.wirelessState as? WirelessPairingState.Failed)?.hyperOsGuidance
    val activeHyperOsGuidance = state.feedback?.hyperOsGuidance ?: wirelessHyperOsGuidance

    SectionHeader(
        title = stringResource(R.string.list_header_settings_auto_accessibility),
        icon = R.drawable.ic_settings_section_permissions,
    )

    Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.m)) {
        DataDisplayField(
            title = stringResource(R.string.field_write_secure_settings_title),
            description = FieldDescription.Single(
                stringResource(
                    if (state.hasWriteSecureSettingsPermission) {
                        R.string.field_write_secure_settings_granted
                    } else {
                        R.string.field_write_secure_settings_not_granted
                    }
                )
            ),
            icon = {
                Icon(
                    painter = painterResource(
                        if (state.hasWriteSecureSettingsPermission) {
                            DesignSystemR.drawable.ds_ic_confirm
                        } else {
                            DesignSystemR.drawable.ds_ic_cancel
                        }
                    ),
                    contentDescription = null,
                    tint = if (state.hasWriteSecureSettingsPermission) {
                        KlickrTheme.colors.success
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            },
        )

        HorizontalFieldDivider()

        SwitchField(
            title = stringResource(R.string.field_auto_accessibility_title),
            description = FieldDescription.Single(stringResource(R.string.field_auto_accessibility_desc)),
            checked = state.isEnabled,
            onCheckedChange = onToggle,
        )

        HorizontalFieldDivider()

        SwitchField(
            title = stringResource(R.string.field_auto_grant_wireless_backup_title),
            description = FieldDescription.Single(stringResource(R.string.field_auto_grant_wireless_backup_desc)),
            checked = state.isAutoGrantWirelessBackupEnabled,
            onCheckedChange = { onAutoGrantWirelessBackupToggle() },
        )

        OutlinedLoadableButton(
            text = stringResource(R.string.button_auto_accessibility_reconnect),
            onClick = onReconnectNowClick,
            loading = state.isReconnecting,
            modifier = Modifier.fillMaxWidth(),
        )

        state.feedback?.let { feedback ->
            FeedbackBannerCard(feedback = feedback)
        }

        if (activeHyperOsGuidance != null) {
            HyperOsGuidanceCard(guidance = activeHyperOsGuidance)
        }

        ShizukuGrantCard(
            status = state.shizukuStatus,
            isGranting = state.isShizukuGranting,
            isBusy = state.isShizukuGranting || state.grantingCommandType != null,
            onGrantClick = onShizukuGrantClick,
            onOpenShizukuClick = onOpenShizukuClick,
            onRefreshClick = onRefreshShizukuClick,
        )

        WirelessAdbCard(
            wirelessState = state.wirelessState,
            defaultCollapsed = state.shizukuStatus == ShizukuStatus.READY ||
                state.hasWriteSecureSettingsPermission,
            onStartPairing = onStartWirelessPairing,
            onStopPairing = onStopWirelessPairing,
            onPairAndGrant = onPairAndGrantWireless,
            onGrantAlreadyPaired = onGrantWirelessAlreadyPaired,
            onOpenWirelessSettings = onOpenWirelessDebuggingSettings,
            onRequestNotificationPermission = onRequestNotificationPermission,
            onOpenNotificationSettings = onOpenNotificationSettings,
            onReset = onResetWirelessPairing,
        )

        AdbCommandsCard(
            commands = state.adbCommands,
            combinedCommands = state.combinedAdbCommands,
            isShizukuReady = state.shizukuStatus == ShizukuStatus.READY,
            isAnyGranting = state.isShizukuGranting || state.grantingCommandType != null,
            grantingCommandType = state.grantingCommandType,
            onGrantCommandClick = onAdbGrantCommandClick,
            onCopyCommandClick = onCopyCommandClick,
        )

        MultiUserSyncCard(
            state = multiUserState,
            shizukuStatus = state.shizukuStatus,
            onRefreshUsersClick = onRefreshSecondaryUsers,
            onInstallAndGrantClick = onInstallAndGrantForUser,
            onSyncSettingsClick = onSyncSettingsToUser,
            onSyncScenariosClick = onSyncScenariosToUser,
            onImportSettingsClick = onImportSettingsClick,
        )
    }
}

@Composable
private fun EngineReliabilitySection(
    state: EngineReliabilityUiState,
    onAdaptiveFpsToggle: () -> Unit,
    onVolumeKeyToggle: () -> Unit,
    onHumanizerEnabledChange: (Boolean) -> Unit,
    onHumanizerPresetSelected: (HumanizerPreset) -> Unit,
    onHumanizerPositionOffsetChange: (String) -> Unit,
    onHumanizerDurationJitterChange: (String) -> Unit,
    onHumanizerPauseJitterChange: (String) -> Unit,
    onHumanizerBezierEnabledChange: (Boolean) -> Unit,
    onTouchGracePauseEnabledChange: (Boolean) -> Unit,
    onTouchGracePauseDurationChange: (String) -> Unit,
    onFreezeWatchdogEnabledChange: (Boolean) -> Unit,
    onFreezeWatchdogTimeoutChange: (String) -> Unit,
    onFreezeWatchdogRecoveryGroupIdChange: (String) -> Unit,
    onFreezeWatchdogPauseOnFreezeChange: (Boolean) -> Unit,
    onStepConfirmEnabledChange: (Boolean) -> Unit,
    onStepConfirmMaxWaitChange: (String) -> Unit,
    onSafetyGuardEnabledChange: (Boolean) -> Unit,
    onSafetyGuardCounterNameChange: (String) -> Unit,
    onSafetyGuardMaxValueChange: (String) -> Unit,
    onSafetyGuardStopOnCapChange: (Boolean) -> Unit,
    onManagePersistentCountersClick: () -> Unit,
    onMiniHudPinnedCounterNameChanged: (String) -> Unit,
) {
    SectionHeader(
        title = stringResource(R.string.list_header_settings_engine_reliability),
        icon = DesignSystemR.drawable.ds_ic_settings,
    )

    Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.m)) {
        Text(
            text = stringResource(R.string.desc_settings_engine_reliability),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SwitchField(
            title = stringResource(R.string.field_adaptive_fps_title),
            description = FieldDescription.Single(stringResource(R.string.field_adaptive_fps_desc)),
            checked = state.isAdaptiveFpsEnabled,
            onCheckedChange = { onAdaptiveFpsToggle() },
        )

        HorizontalFieldDivider()

        SwitchField(
            title = stringResource(R.string.field_volume_key_toggle_title),
            description = FieldDescription.Single(stringResource(R.string.field_volume_key_toggle_desc)),
            checked = state.isVolumeKeyToggleEnabled,
            onCheckedChange = { onVolumeKeyToggle() },
        )

        ContentCard(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(R.string.title_humanizer_settings),
            style = CardStyle.Outlined,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                SwitchField(
                    title = stringResource(R.string.field_humanizer_enabled_title),
                    checked = state.humanizer.enabled,
                    onCheckedChange = onHumanizerEnabledChange,
                )
                AnimatedVisibility(visible = state.humanizer.enabled) {
                    val activePreset = HumanizerPreset.fromProfile(state.humanizer)
                    Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                        Text(
                            text = stringResource(R.string.field_humanizer_randomize_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalFieldDivider()
                        Text(
                            text = stringResource(R.string.label_humanizer_presets),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                            verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xs),
                        ) {
                            HumanizerPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = activePreset == preset,
                                    onClick = { onHumanizerPresetSelected(preset) },
                                    label = { Text(text = stringResource(preset.labelRes())) },
                                )
                            }
                        }
                        EngineIntField(
                            value = state.humanizer.positionOffsetPx,
                            min = HUMANIZER_POS_OFFSET_MIN,
                            max = HUMANIZER_POS_OFFSET_MAX,
                            label = stringResource(R.string.label_humanizer_position_offset),
                            onValueChange = onHumanizerPositionOffsetChange,
                        )
                        EngineIntField(
                            value = state.humanizer.durationJitterPercent,
                            min = HUMANIZER_DURATION_JITTER_MIN,
                            max = HUMANIZER_DURATION_JITTER_MAX,
                            label = stringResource(R.string.label_humanizer_duration_jitter),
                            onValueChange = onHumanizerDurationJitterChange,
                        )
                        EngineIntField(
                            value = state.humanizer.pauseJitterPercent,
                            min = HUMANIZER_PAUSE_JITTER_MIN,
                            max = HUMANIZER_PAUSE_JITTER_MAX,
                            label = stringResource(R.string.label_humanizer_pause_jitter),
                            onValueChange = onHumanizerPauseJitterChange,
                        )
                        HorizontalFieldDivider()
                        SwitchField(
                            title = stringResource(R.string.field_humanizer_bezier_title),
                            description = FieldDescription.Single(stringResource(R.string.field_humanizer_bezier_desc)),
                            checked = state.humanizer.bezierEnabled,
                            onCheckedChange = onHumanizerBezierEnabledChange,
                        )
                    }
                }
            }
        }

        ContentCard(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(R.string.title_touch_grace_pause_settings),
            style = CardStyle.Outlined,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                SwitchField(
                    title = stringResource(R.string.field_touch_grace_pause_enabled_title),
                    description = FieldDescription.Single(
                        stringResource(R.string.field_touch_grace_pause_enabled_desc)
                    ),
                    checked = state.touchGracePause.enabled,
                    onCheckedChange = onTouchGracePauseEnabledChange,
                )
                AnimatedVisibility(visible = state.touchGracePause.enabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                        HorizontalFieldDivider()
                        EngineLongField(
                            value = state.touchGracePause.pauseDurationMs,
                            min = TOUCH_GRACE_PAUSE_MIN_MS,
                            max = TOUCH_GRACE_PAUSE_MAX_MS,
                            label = stringResource(R.string.label_touch_grace_pause_duration),
                            onValueChange = onTouchGracePauseDurationChange,
                        )
                    }
                }
            }
        }

        ContentCard(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(R.string.title_freeze_watchdog_settings),
            style = CardStyle.Outlined,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                SwitchField(
                    title = stringResource(R.string.field_freeze_watchdog_enabled_title),
                    description = FieldDescription.Single(
                        stringResource(R.string.field_freeze_watchdog_enabled_desc)
                    ),
                    checked = state.freezeWatchdog.enabled,
                    onCheckedChange = onFreezeWatchdogEnabledChange,
                )
                AnimatedVisibility(visible = state.freezeWatchdog.enabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                        HorizontalFieldDivider()
                        EngineIntField(
                            value = state.freezeWatchdog.timeoutSeconds,
                            min = FREEZE_WATCHDOG_TIMEOUT_MIN_SEC,
                            max = FREEZE_WATCHDOG_TIMEOUT_MAX_SEC,
                            label = stringResource(R.string.label_freeze_watchdog_timeout),
                            onValueChange = onFreezeWatchdogTimeoutChange,
                        )
                        EngineLongField(
                            value = state.freezeWatchdog.recoveryGroupId.coerceAtLeast(0L),
                            min = FREEZE_WATCHDOG_RECOVERY_GROUP_UI_MIN,
                            max = FREEZE_WATCHDOG_RECOVERY_GROUP_MAX,
                            label = stringResource(R.string.label_freeze_watchdog_recovery_group_id),
                            helperText = stringResource(R.string.helper_freeze_watchdog_recovery_group_id),
                            maxLength = MAX_RECOVERY_GROUP_ID_LENGTH,
                            onValueChange = onFreezeWatchdogRecoveryGroupIdChange,
                        )
                        HorizontalFieldDivider()
                        SwitchField(
                            title = stringResource(R.string.field_freeze_watchdog_pause_on_freeze_title),
                            description = FieldDescription.Single(
                                stringResource(R.string.field_freeze_watchdog_pause_on_freeze_desc)
                            ),
                            checked = state.freezeWatchdog.pauseOnFreeze,
                            onCheckedChange = onFreezeWatchdogPauseOnFreezeChange,
                        )
                    }
                }
            }
        }

        ContentCard(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(R.string.title_step_confirm_settings),
            style = CardStyle.Outlined,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                SwitchField(
                    title = stringResource(R.string.field_step_confirm_enabled_title),
                    description = FieldDescription.Single(
                        stringResource(R.string.field_step_confirm_enabled_desc)
                    ),
                    checked = state.stepConfirm.enabled,
                    onCheckedChange = onStepConfirmEnabledChange,
                )
                AnimatedVisibility(visible = state.stepConfirm.enabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                        HorizontalFieldDivider()
                        EngineLongField(
                            value = state.stepConfirm.maxWaitMs,
                            min = STEP_CONFIRM_MAX_WAIT_MIN_MS,
                            max = STEP_CONFIRM_MAX_WAIT_MAX_MS,
                            label = stringResource(R.string.label_step_confirm_max_wait),
                            onValueChange = onStepConfirmMaxWaitChange,
                        )
                    }
                }
            }
        }

        ContentCard(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(R.string.title_safety_guard_settings),
            style = CardStyle.Outlined,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                SwitchField(
                    title = stringResource(R.string.field_safety_guard_enabled_title),
                    description = FieldDescription.Single(
                        stringResource(R.string.field_safety_guard_enabled_desc)
                    ),
                    checked = state.safetyGuard.enabled,
                    onCheckedChange = onSafetyGuardEnabledChange,
                )
                AnimatedVisibility(visible = state.safetyGuard.enabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                        HorizontalFieldDivider()
                        TextInputField(
                            value = state.safetyGuard.watchedCounterName,
                            onValueChange = onSafetyGuardCounterNameChange,
                            label = stringResource(R.string.label_safety_guard_counter_name),
                            helperText = stringResource(R.string.helper_safety_guard_counter_name),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        )
                        EngineDecimalField(
                            value = state.safetyGuard.maxCounterValue,
                            label = stringResource(R.string.label_safety_guard_max_value),
                            onValueChange = onSafetyGuardMaxValueChange,
                        )
                        HorizontalFieldDivider()
                        SwitchField(
                            title = stringResource(R.string.field_safety_guard_stop_on_cap_title),
                            description = FieldDescription.Single(
                                stringResource(R.string.field_safety_guard_stop_on_cap_desc)
                            ),
                            checked = state.safetyGuard.stopOnCap,
                            onCheckedChange = onSafetyGuardStopOnCapChange,
                        )
                    }
                }
                HorizontalFieldDivider()
                OutlinedLoadableButton(
                    text = stringResource(R.string.button_manage_persistent_counters),
                    onClick = onManagePersistentCountersClick,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        ContentCard(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(R.string.title_mini_hud_settings),
            style = CardStyle.Outlined,
        ) {
            TextInputField(
                value = state.miniHudPinnedCounterName,
                onValueChange = onMiniHudPinnedCounterNameChanged,
                label = stringResource(R.string.label_mini_hud_pinned_counter),
                helperText = stringResource(R.string.helper_mini_hud_pinned_counter),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
        }
    }
}

@StringRes
private fun HumanizerPreset.labelRes(): Int = when (this) {
    HumanizerPreset.SUBTLE -> R.string.humanizer_preset_subtle
    HumanizerPreset.BALANCED -> R.string.humanizer_preset_balanced
    HumanizerPreset.AGGRESSIVE -> R.string.humanizer_preset_aggressive
    HumanizerPreset.CUSTOM -> R.string.humanizer_preset_custom
}

@Composable
private fun EngineIntField(
    value: Int,
    min: Int,
    max: Int,
    label: String,
    onValueChange: (String) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val state = rememberSyncedTextFieldState(value.toString(), onValueChange, interactionSource)
    val parsed = state.text.toString().trim().toIntOrNull()
    val isError = parsed == null || parsed !in min..max

    TextInputField(
        state = state,
        label = label,
        isError = isError,
        errorText = stringResource(R.string.error_range_int, min, max),
        helperText = stringResource(R.string.helper_range_int, min, max),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Done,
        ),
        inputTransformation = InputTransformation.maxLengthReject(MAX_INT_INPUT_LENGTH),
        interactionSource = interactionSource,
    )
}

@Composable
private fun EngineLongField(
    value: Long,
    min: Long,
    max: Long,
    label: String,
    onValueChange: (String) -> Unit,
    helperText: String? = null,
    maxLength: Int = MAX_INT_INPUT_LENGTH,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val state = rememberSyncedTextFieldState(value.toString(), onValueChange, interactionSource)
    val parsed = state.text.toString().trim().toLongOrNull()
    val isError = parsed == null || parsed !in min..max

    TextInputField(
        state = state,
        label = label,
        isError = isError,
        errorText = stringResource(R.string.error_range_long, min, max),
        helperText = helperText ?: stringResource(R.string.helper_range_long, min, max),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Done,
        ),
        inputTransformation = InputTransformation.maxLengthReject(maxLength),
        interactionSource = interactionSource,
    )
}

@Composable
private fun EngineDecimalField(
    value: Double,
    label: String,
    onValueChange: (String) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val formattedValue = remember(value) { formatCounterValue(value) }
    val state = rememberSyncedTextFieldState(formattedValue, onValueChange, interactionSource)
    val parsed = state.text.toString().trim().toDoubleOrNull()
    val isError = parsed == null || !parsed.isFinite() || parsed < 0.0

    TextInputField(
        state = state,
        label = label,
        isError = isError,
        errorText = stringResource(R.string.error_non_negative_decimal),
        helperText = stringResource(R.string.helper_safety_guard_max_value),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = ImeAction.Done,
        ),
        inputTransformation = InputTransformation.maxLengthReject(MAX_DECIMAL_INPUT_LENGTH),
        interactionSource = interactionSource,
    )
}

private fun formatCounterValue(value: Double): String {
    if (!value.isFinite() || value == 0.0) return "0"
    return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
}

private const val MAX_INT_INPUT_LENGTH = 6
private const val MAX_RECOVERY_GROUP_ID_LENGTH = 9
private const val MAX_DECIMAL_INPUT_LENGTH = 18

private fun AutoAccessibilityFeedback.resolveMessage(context: Context): String {
    if (formatArgs.isEmpty()) return context.getString(messageRes)
    val resolvedArgs = formatArgs.map<FeedbackArg, Any> { arg ->
        when (arg) {
            is FeedbackArg.Text -> arg.value
            is FeedbackArg.Number -> arg.value
            is FeedbackArg.Res -> context.getString(arg.resId)
        }
    }.toTypedArray()
    return context.getString(messageRes, *resolvedArgs)
}

@Composable
internal fun FeedbackBannerCard(feedback: AutoAccessibilityFeedback) {
    val (containerColor, contentColor, border) = when (feedback.tone) {
        FeedbackTone.SUCCESS -> Triple(
            KlickrTheme.colors.success.copy(alpha = 0.14f),
            MaterialTheme.colorScheme.onSurface,
            BorderStroke(1.dp, KlickrTheme.colors.success.copy(alpha = 0.4f)),
        )
        FeedbackTone.INFO -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            null,
        )
        FeedbackTone.WARNING -> Triple(
            KlickrTheme.colors.warningContainer,
            KlickrTheme.colors.warning,
            BorderStroke(1.dp, KlickrTheme.colors.warning.copy(alpha = 0.4f)),
        )
        FeedbackTone.ERROR -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            null,
        )
    }
    val resolvedArgs = feedback.formatArgs.map<FeedbackArg, Any> { arg ->
        when (arg) {
            is FeedbackArg.Text -> arg.value
            is FeedbackArg.Number -> arg.value
            is FeedbackArg.Res -> stringResource(arg.resId)
        }
    }.toTypedArray()
    val message = if (resolvedArgs.isEmpty()) {
        stringResource(feedback.messageRes)
    } else {
        stringResource(feedback.messageRes, *resolvedArgs)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        border = border,
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
    ) {
        Text(
            text = message,
            modifier = Modifier
                .fillMaxWidth()
                .padding(KlickrTheme.spacing.m),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun HyperOsGuidanceCard(guidance: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = KlickrTheme.colors.warningContainer,
            contentColor = KlickrTheme.colors.warning,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(KlickrTheme.spacing.l),
            verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xs),
        ) {
            Text(
                text = stringResource(R.string.title_hyperos_security_guidance),
                style = KlickrTheme.typography.fieldTitle,
            )
            Text(
                text = guidance,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ShizukuGrantCard(
    status: ShizukuStatus,
    isGranting: Boolean,
    isBusy: Boolean,
    onGrantClick: () -> Unit,
    onOpenShizukuClick: () -> Unit,
    onRefreshClick: () -> Unit,
) {
    val statusTextRes = when (status) {
        ShizukuStatus.NOT_INSTALLED -> R.string.shizuku_status_not_installed
        ShizukuStatus.NOT_RUNNING -> R.string.shizuku_status_not_running
        ShizukuStatus.PERMISSION_REQUIRED -> R.string.shizuku_status_permission_required
        ShizukuStatus.READY -> R.string.shizuku_status_ready
    }
    val canGrant = status == ShizukuStatus.READY || status == ShizukuStatus.PERMISSION_REQUIRED

    ContentCard(
        modifier = Modifier.fillMaxWidth(),
        title = stringResource(R.string.title_shizuku_grant),
        style = CardStyle.Outlined,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
            DataDisplayField(
                title = stringResource(statusTextRes),
                icon = {
                    Icon(
                        painter = painterResource(
                            if (status == ShizukuStatus.READY) {
                                DesignSystemR.drawable.ds_ic_confirm
                            } else {
                                DesignSystemR.drawable.ds_ic_settings
                            }
                        ),
                        contentDescription = null,
                        tint = if (status == ShizukuStatus.READY) {
                            KlickrTheme.colors.success
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
            ) {
                if (canGrant) {
                    LoadableButton(
                        text = stringResource(R.string.button_shizuku_grant),
                        onClick = onGrantClick,
                        enabled = !isBusy,
                        loading = isGranting,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    LoadableButton(
                        text = stringResource(R.string.button_shizuku_open),
                        onClick = onOpenShizukuClick,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedLoadableButton(
                    text = stringResource(R.string.button_shizuku_refresh),
                    onClick = onRefreshClick,
                    enabled = !isBusy,
                )
            }
        }
    }
}

@Composable
private fun WirelessAdbCard(
    wirelessState: WirelessPairingState,
    defaultCollapsed: Boolean,
    onStartPairing: () -> Unit,
    onStopPairing: () -> Unit,
    onPairAndGrant: (String) -> Unit,
    onGrantAlreadyPaired: () -> Unit,
    onOpenWirelessSettings: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onReset: () -> Unit,
) {
    var pairCode by rememberSaveable { mutableStateOf("") }
    var manualExpandedOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }

    val isForceExpanded = wirelessState !is WirelessPairingState.Idle
    val isExpanded = isForceExpanded || (manualExpandedOverride ?: !defaultCollapsed)

    LaunchedEffect(wirelessState) {
        if (wirelessState is WirelessPairingState.Succeeded) {
            pairCode = ""
        }
    }

    val isActiveDiscovery = wirelessState is WirelessPairingState.Discovering ||
        wirelessState is WirelessPairingState.AwaitingPairCode
    val isPairing = wirelessState is WirelessPairingState.Pairing
    val isConnectingOrGranting = wirelessState is WirelessPairingState.Connecting ||
        wirelessState is WirelessPairingState.Granting
    val isBusy = isPairing || isConnectingOrGranting

    ContentCard(
        modifier = Modifier.fillMaxWidth(),
        title = stringResource(R.string.title_wireless_adb_grant),
        titleAction = if (isForceExpanded) {
            null
        } else {
            {
                TitleIconButton(
                    icon = if (isExpanded) {
                        DesignSystemR.drawable.ds_ic_chevron_up
                    } else {
                        DesignSystemR.drawable.ds_ic_chevron_down
                    },
                    contentDescription = stringResource(
                        if (isExpanded) {
                            R.string.content_desc_collapse_section
                        } else {
                            R.string.content_desc_expand_section
                        }
                    ),
                    onClick = { manualExpandedOverride = !isExpanded },
                )
            }
        },
        style = CardStyle.Outlined,
        onClick = if (!isExpanded) {
            { manualExpandedOverride = true }
        } else {
            null
        },
    ) {
        if (!isExpanded) {
            Text(
                text = stringResource(
                    if (defaultCollapsed) {
                        R.string.desc_wireless_adb_collapsed
                    } else {
                        R.string.desc_wireless_adb_grant
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@ContentCard
        }

        Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
            Text(
                text = stringResource(R.string.desc_wireless_adb_grant),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                text = wirelessState.toStatusText(),
                style = MaterialTheme.typography.bodyMedium,
                color = when (wirelessState) {
                    is WirelessPairingState.Succeeded -> KlickrTheme.colors.success
                    is WirelessPairingState.Failed -> MaterialTheme.colorScheme.error
                    WirelessPairingState.NeedsNotificationPermission -> KlickrTheme.colors.warning
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )

            if (wirelessState is WirelessPairingState.NeedsNotificationPermission) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LoadableButton(
                        text = stringResource(R.string.button_wireless_request_notifications),
                        onClick = onRequestNotificationPermission,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedLoadableButton(
                        text = stringResource(R.string.button_wireless_open_notification_settings),
                        onClick = onOpenNotificationSettings,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isActiveDiscovery || isBusy) {
                    OutlinedLoadableButton(
                        text = stringResource(R.string.button_wireless_stop),
                        onClick = onStopPairing,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    LoadableButton(
                        text = stringResource(R.string.button_wireless_start),
                        onClick = onStartPairing,
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedLoadableButton(
                    text = stringResource(R.string.button_wireless_open_settings),
                    onClick = onOpenWirelessSettings,
                    modifier = Modifier.weight(1f),
                )
            }

            TextInputField(
                value = pairCode,
                onValueChange = { pairCode = it },
                label = stringResource(R.string.label_wireless_pair_code),
                helperText = stringResource(R.string.helper_wireless_pair_code),
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                inputTransformation = InputTransformation.maxLengthReject(PAIRING_CODE_MAX_LENGTH),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LoadableButton(
                    text = stringResource(R.string.button_wireless_pair_and_grant),
                    onClick = { onPairAndGrant(pairCode) },
                    enabled = pairCode.trim().length == PAIRING_CODE_MAX_LENGTH && !isConnectingOrGranting,
                    loading = isPairing,
                    modifier = Modifier.weight(1f),
                )
                OutlinedLoadableButton(
                    text = stringResource(R.string.button_wireless_grant_paired),
                    onClick = onGrantAlreadyPaired,
                    enabled = !isPairing,
                    loading = isConnectingOrGranting,
                    modifier = Modifier.weight(1f),
                )
            }

            if (wirelessState !is WirelessPairingState.Idle) {
                OutlinedLoadableButton(
                    text = stringResource(R.string.button_wireless_reset),
                    onClick = onReset,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun AdbCommandsCard(
    commands: List<AdbGrantCommand>,
    combinedCommands: String,
    isShizukuReady: Boolean,
    isAnyGranting: Boolean,
    grantingCommandType: GrantCommandType?,
    onGrantCommandClick: (GrantCommandType) -> Unit,
    onCopyCommandClick: (label: String, command: String) -> Unit,
) {
    val copyAllLabel = stringResource(R.string.button_adb_copy_all)
    var showRawCommands by rememberSaveable { mutableStateOf(false) }

    ContentCard(
        modifier = Modifier.fillMaxWidth(),
        title = stringResource(R.string.title_adb_ashell_commands),
        style = CardStyle.Outlined,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
            Text(
                text = stringResource(R.string.desc_adb_ashell_commands),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            commands.forEach { item ->
                val isItemGranting = grantingCommandType == item.type
                val badgeText = when (item.isVerifiedGranted) {
                    true -> stringResource(R.string.adb_status_granted)
                    false -> stringResource(R.string.adb_status_not_granted)
                    null -> stringResource(
                        if (isShizukuReady) R.string.adb_status_tap_to_grant else R.string.adb_status_copy_cmd
                    )
                }
                val badgeColor = when (item.isVerifiedGranted) {
                    true -> KlickrTheme.colors.success
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                }

                OutlinedButton(
                    onClick = { onGrantCommandClick(item.type) },
                    enabled = !isAnyGranting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isItemGranting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                                strokeWidth = 2.dp,
                            )
                        }
                        Text(
                            text = stringResource(item.labelRes),
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (commands.isNotEmpty()) {
                HorizontalFieldDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showRawCommands = !showRawCommands }
                        .padding(vertical = KlickrTheme.spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.label_adb_show_raw_commands),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        painter = painterResource(
                            if (showRawCommands) {
                                DesignSystemR.drawable.ds_ic_chevron_up
                            } else {
                                DesignSystemR.drawable.ds_ic_chevron_down
                            }
                        ),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }

                if (showRawCommands) {
                    commands.forEachIndexed { index, item ->
                        if (index != 0) HorizontalFieldDivider()
                        val label = stringResource(item.labelRes)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xxs),
                            ) {
                                Text(
                                    text = label,
                                    style = KlickrTheme.typography.fieldTitle,
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = item.command,
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            IconButton(onClick = { onCopyCommandClick(label, item.command) }) {
                                Icon(
                                    painter = painterResource(DesignSystemR.drawable.ds_ic_copy_small),
                                    contentDescription = stringResource(R.string.content_desc_copy_adb_command),
                                )
                            }
                        }
                    }

                    IconTextButton(
                        icon = DesignSystemR.drawable.ds_ic_copy,
                        text = copyAllLabel,
                        onClick = { onCopyCommandClick(copyAllLabel, combinedCommands) },
                        style = IconTextButtonStyle.FilledTonal,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Text(
                text = stringResource(R.string.message_hyperos_security_guidance),
                style = MaterialTheme.typography.bodySmall,
                color = KlickrTheme.colors.warning,
            )
        }
    }
}

@Composable
private fun WirelessPairingState.toStatusText(): String =
    when (this) {
        WirelessPairingState.Idle -> stringResource(R.string.wireless_state_idle)
        WirelessPairingState.NeedsNotificationPermission -> stringResource(R.string.wireless_state_needs_notifications)
        WirelessPairingState.Discovering -> stringResource(R.string.wireless_state_discovering)
        is WirelessPairingState.AwaitingPairCode -> stringResource(R.string.wireless_state_awaiting_code, host, port)
        is WirelessPairingState.Pairing -> stringResource(R.string.wireless_state_pairing, host, port)
        is WirelessPairingState.Connecting -> {
            val endpointHost = host
            val endpointPort = port
            if (endpointHost != null && endpointPort != null) {
                stringResource(R.string.wireless_state_connecting_endpoint, endpointHost, endpointPort)
            } else {
                stringResource(R.string.wireless_state_connecting)
            }
        }
        WirelessPairingState.Granting -> stringResource(R.string.wireless_state_granting)
        is WirelessPairingState.Succeeded -> stringResource(R.string.wireless_state_succeeded)
        is WirelessPairingState.Failed -> message
    }

private fun Context.copyCommandToClipboard(label: String, command: String) {
    getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText(label, command))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(this, R.string.toast_adb_command_copied, Toast.LENGTH_SHORT).show()
    }
}

private fun Context.copySensitiveTextToClipboard(label: String, secret: String) {
    val clip = ClipData.newPlainText(label, secret)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

@Composable
private fun SettingsSwitches(
    switches: List<SettingsUiState.Switch>,
    onSwitchClick: (SettingsSwitch) -> Unit,
    showFirstDivider: Boolean = false,
) {
    switches.forEachIndexed { index, switch ->
        if (index != 0 || showFirstDivider) HorizontalFieldDivider()
        SwitchField(
            title = stringResource(switch.type.title),
            description = FieldDescription.Single(stringResource(switch.type.description)),
            checked = switch.checked,
            onCheckedChange = { onSwitchClick(switch.type) },
        )
    }
}

private enum class AppLanguageOption(
    val tag: String?,
    @param:StringRes val labelRes: Int,
) {
    SYSTEM(tag = null, labelRes = R.string.field_language_option_system),
    ARABIC(tag = LANGUAGE_TAG_AR, labelRes = R.string.field_language_option_arabic),
    ENGLISH(tag = LANGUAGE_TAG_EN, labelRes = R.string.field_language_option_english),
}

@Composable
private fun LanguageSelectorField() {
    var showLanguageDialog by rememberSaveable { mutableStateOf(false) }
    val appLocales = AppCompatDelegate.getApplicationLocales()
    val selectedOption = remember(appLocales) {
        if (appLocales.isEmpty) {
            AppLanguageOption.SYSTEM
        } else {
            when (appLocales.get(0)?.language?.lowercase(Locale.ROOT)) {
                LANGUAGE_TAG_AR -> AppLanguageOption.ARABIC
                LANGUAGE_TAG_EN -> AppLanguageOption.ENGLISH
                else -> AppLanguageOption.SYSTEM
            }
        }
    }

    SelectorField(
        title = stringResource(R.string.field_language_title),
        description = FieldDescription.Single(stringResource(selectedOption.labelRes)),
        onClick = { showLanguageDialog = true },
    )

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(text = stringResource(R.string.field_language_title)) },
            text = {
                Column(modifier = Modifier.selectableGroup()) {
                    AppLanguageOption.entries.forEach { option ->
                        RadioButtonField(
                            title = stringResource(option.labelRes),
                            selected = option == selectedOption,
                            onClick = {
                                showLanguageDialog = false
                                val shouldApply = option != selectedOption ||
                                    (option == AppLanguageOption.SYSTEM && !appLocales.isEmpty)
                                if (shouldApply) {
                                    val targetLocales = if (option.tag == null) {
                                        LocaleListCompat.getEmptyLocaleList()
                                    } else {
                                        LocaleListCompat.forLanguageTags(option.tag)
                                    }
                                    AppCompatDelegate.setApplicationLocales(targetLocales)
                                }
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(text = stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

private val ContentMaxWidth = 800.dp
private const val PAIRING_CODE_MAX_LENGTH = 6
private const val LANGUAGE_TAG_AR = "ar"
private const val LANGUAGE_TAG_EN = "en"
private val SETTINGS_IMPORT_MIME_TYPES = arrayOf(
    "application/json",
    "text/plain",
    "application/octet-stream",
)

@ScreenPreviews
@Composable
private fun SettingsPreview() {
    KlickrTheme(dynamicColor = false) {
        Settings(
            uiState = SettingsUiState(
                switches = SettingsSwitch.entries.mapIndexed { index, type ->
                    SettingsUiState.Switch(type = type, checked = index % 2 == 0)
                },
                showPrivacySettings = true,
                pro = ProFieldUiState(
                    status = ProStatus.Verified(ProPurchase(orderId = "GPA.1234", purchaseTimeMs = 1_760_000_000_000)),
                    check = ProCheckState.IDLE,
                ),
                missingPermissionsCount = 1,
                appVersion = "4.1.2 - PlayStore - com.buzbuz.smartautoclicker",
                autoAccessibility = AutoAccessibilityUiState(
                    isEnabled = true,
                    hasWriteSecureSettingsPermission = false,
                    packageName = "com.buzbuz.smartautoclicker",
                    adbCommands = buildAdbGrantCommands("com.buzbuz.smartautoclicker"),
                    shizukuStatus = ShizukuStatus.READY,
                    wirelessState = WirelessPairingState.Failed(
                        result = PrivilegeGrantResult.Failed("Sample error"),
                        message = "Pairing failed",
                        hyperOsGuidance = "Enable USB debugging (Security settings) and reboot.",
                    ),
                ),
            ),
            onNavigateUp = {},
            onSwitchClick = {},
            onPermissionsClick = {},
            onPrivacySettingsClick = {},
            onTroubleshootingClick = {},
            onProCheckAgain = {},
            getProPurchaseInfo = { null },
        )
    }
}
