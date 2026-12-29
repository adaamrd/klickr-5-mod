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

import androidx.annotation.StringRes

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.AndroidUserInfo
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings
import com.buzbuz.smartautoclicker.feature.launcher.R
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProFieldUiState

/** State of the [SettingsScreen]. */
data class SettingsUiState(
    /** The switches available on this device, in display order. */
    val switches: List<Switch>,
    val showPrivacySettings: Boolean,
    /** Null when the app flavour has no billing. */
    val pro: ProFieldUiState?,
    /** The number of permissions not granted yet. */
    val missingPermissionsCount: Int,
    /** Formatted as "versionName - distribution - packageName". */
    val appVersion: String,
    /** State of the Auto-Enable Accessibility & Advanced Binding section. */
    val autoAccessibility: AutoAccessibilityUiState = AutoAccessibilityUiState(),
    /** State of the Engine & Reliability section. */
    val engineReliability: EngineReliabilityUiState = EngineReliabilityUiState(),
    /** State of the Multi-User Shizuku Sync card. */
    val multiUser: MultiUserSyncUiState = MultiUserSyncUiState(),
    /** State of the Persistent Counters editor dialog. */
    val persistentCounters: PersistentCountersUiState = PersistentCountersUiState(),
    /** Non-secret state of the AI Agent & Loopback Bridge card. */
    val aiAgent: AiAgentUiState = AiAgentUiState(),
) {

    data class Switch(
        val type: SettingsSwitch,
        val checked: Boolean,
    )
}

data class AutoAccessibilityUiState(
    val isEnabled: Boolean = false,
    val isAutoGrantWirelessBackupEnabled: Boolean = false,
    val hasWriteSecureSettingsPermission: Boolean = false,
    val packageName: String = "",
    val adbCommands: List<AdbGrantCommand> = emptyList(),
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_INSTALLED,
    val isShizukuGranting: Boolean = false,
    val isReconnecting: Boolean = false,
    val grantingCommandType: GrantCommandType? = null,
    val wirelessState: WirelessPairingState = WirelessPairingState.Idle,
    val feedback: AutoAccessibilityFeedback? = null,
) {
    val combinedAdbCommands: String
        get() = adbCommands.joinToString(separator = "\n") { it.command }
}

/** State of the Engine & Reliability settings section. */
data class EngineReliabilityUiState(
    val isAdaptiveFpsEnabled: Boolean = true,
    val isVolumeKeyToggleEnabled: Boolean = false,
    val humanizer: HumanizerProfile = HumanizerProfile(),
    val touchGracePause: TouchGracePauseSettings = TouchGracePauseSettings(),
    val freezeWatchdog: FreezeWatchdogSettings = FreezeWatchdogSettings(),
    val stepConfirm: StepConfirmSettings = StepConfirmSettings(),
    val safetyGuard: SafetyGuardSettings = SafetyGuardSettings(),
    val miniHudPinnedCounterName: String = "",
)

/** Minimal smart scenario entry displayed in the Persistent Counters dialog. */
data class ScenarioOption(
    val id: Long,
    val name: String,
)

/** State of the Persistent Counters editor dialog. */
data class PersistentCountersUiState(
    val smartScenarios: List<ScenarioOption> = emptyList(),
    val selectedScenarioId: Long? = null,
    val counterNames: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
)

enum class MultiUserActionType {
    INSTALL_AND_GRANT,
    SYNC_SETTINGS,
    SYNC_SCENARIOS,
}

data class ActiveMultiUserAction(
    val targetUserId: Int,
    val type: MultiUserActionType,
)

/** State of the Multi-User Shizuku Sync card. */
data class MultiUserSyncUiState(
    val users: List<AndroidUserInfo> = emptyList(),
    val hasLoadedUsers: Boolean = false,
    val isLoadingUsers: Boolean = false,
    val activeAction: ActiveMultiUserAction? = null,
    val isImportingSettings: Boolean = false,
) {
    val isBusy: Boolean
        get() = isLoadingUsers || activeAction != null || isImportingSettings
}

/** Non-secret state of the AI Agent & Loopback Bridge settings card. */
data class AiAgentUiState(
    val providerType: AiProviderType = AiProviderType.GEMINI,
    val baseUrl: String = AiProviderType.GEMINI.defaultBaseUrl,
    val modelName: String = AiProviderType.GEMINI.defaultModelName,
    val maxSteps: Int = AiAgentDefaults.DEFAULT_MAX_STEPS,
    val hasApiKey: Boolean = false,
    val isTestingConnection: Boolean = false,
    val bridgeEnabled: Boolean = false,
    val bridgePort: Int = AiAgentDefaults.DEFAULT_BRIDGE_PORT,
    val bridgeRunning: Boolean = false,
    val bridgeBoundPort: Int? = null,
    val hasBearerToken: Boolean = false,
    val maskedBearerTokenPreview: String = "",
    val routines: List<OfflineUiRoutine> = emptyList(),
    val isServiceConnected: Boolean = false,
    val isOverlayShowing: Boolean = false,
    val agentRunState: AgentRunState = AgentRunState.Idle,
    val feedback: AutoAccessibilityFeedback? = null,
)

data class AdbGrantCommand(
    val type: GrantCommandType,
    @param:StringRes val labelRes: Int,
    val command: String,
    val isVerifiedGranted: Boolean? = null,
)

sealed interface FeedbackArg {
    data class Text(val value: String) : FeedbackArg
    data class Number(val value: Int) : FeedbackArg
    data class Res(@param:StringRes val resId: Int) : FeedbackArg
}

data class AutoAccessibilityFeedback(
    @param:StringRes val messageRes: Int,
    val formatArgs: List<FeedbackArg> = emptyList(),
    val tone: FeedbackTone,
    val hyperOsGuidance: String? = null,
    val id: Long = 0L,
)

enum class FeedbackTone {
    SUCCESS,
    INFO,
    WARNING,
    ERROR,
}

enum class SettingsSection {
    PERMISSIONS,
    UI,
}

/** Declared in display order within their [section]. */
enum class SettingsSwitch(
    val section: SettingsSection,
    @param:StringRes val title: Int,
    @param:StringRes val description: Int,
) {
    FORCE_ENTIRE_SCREEN(
        SettingsSection.PERMISSIONS,
        R.string.field_force_entire_screen_title,
        R.string.field_force_entire_screen_desc,
    ),
    INPUT_BLOCK_WORKAROUND(
        SettingsSection.PERMISSIONS,
        R.string.field_input_block_workaround_title,
        R.string.field_input_block_workaround_desc,
    ),
    SCENARIO_FILTERS_UI(
        SettingsSection.UI,
        R.string.field_show_scenario_filters_ui_title,
        R.string.field_show_scenario_filters_ui_desc,
    ),
    SHOW_ON_LOCK_SCREEN(
        SettingsSection.UI,
        R.string.field_show_on_lock_screen_title,
        R.string.field_show_on_lock_screen_desc,
    ),
    LEGACY_ACTION_UI(
        SettingsSection.UI,
        R.string.field_legacy_action_ui_title,
        R.string.field_legacy_action_ui_desc,
    ),
    LEGACY_NOTIFICATION_UI(
        SettingsSection.UI,
        R.string.field_legacy_notification_ui_title,
        R.string.field_legacy_notification_ui_desc,
    ),
}
