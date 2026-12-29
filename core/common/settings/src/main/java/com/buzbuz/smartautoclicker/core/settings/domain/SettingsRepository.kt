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
package com.buzbuz.smartautoclicker.core.settings.domain

import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.ScenarioSortSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.ScenarioSortType
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings
import kotlinx.coroutines.flow.Flow

/** Keep track of the app user settings. */
interface SettingsRepository {

    /** Allows to display the action overlay as a list dialog. False by default. */
    val isLegacyActionUiEnabledFlow: Flow<Boolean>
    fun isLegacyActionUiEnabled(): Boolean
    fun toggleLegacyActionUi()

    /** Allows to display the buttons in the notification as text. False by default. */
    val isLegacyNotificationUiEnabledFlow: Flow<Boolean>
    fun isLegacyNotificationUiEnabled(): Boolean
    fun toggleLegacyNotificationUi()

    /** Allows to force the MediaProjection permission dialog to use "Entire Screen" option by default. False by default. */
    val isEntireScreenCaptureForcedFlow: Flow<Boolean>
    fun isEntireScreenCaptureForced(): Boolean
    fun toggleForceEntireScreenCapture()

    /** Allows to show/hide the filters in the scenario list screen. True by default.*/
    val isFilterScenarioUiEnabledFlow: Flow<Boolean>
    fun toggleFilterScenarioUi()

    /** Allows to inject an unblock gesture during the scenario as a workaround for some devices. */
    val isInputBlockWorkaroundEnabledFlow: Flow<Boolean>
    fun isInputBlockWorkaroundEnabled(): Boolean
    fun toggleInputBlockWorkaround()

    /** Allows to show the app overlays on the lockscreen. */
    val showOnLockScreenFlow: Flow<Boolean>
    fun showOnLockScreen(): Boolean
    fun toggleShowOnLockScreenFlow()

    /** Allows to automatically re-enable the accessibility service via WRITE_SECURE_SETTINGS. False by default. */
    val isAutoAccessibilityEnabledFlow: Flow<Boolean>
    fun isAutoAccessibilityEnabled(): Boolean
    suspend fun awaitAutoAccessibilityEnabled(): Boolean
    fun toggleAutoAccessibility()

    /** Allows silent Wireless ADB auto-grant fallback when Shizuku is unavailable. False by default. */
    val isAutoGrantWirelessBackupEnabledFlow: Flow<Boolean>
    fun isAutoGrantWirelessBackupEnabled(): Boolean
    suspend fun awaitAutoGrantWirelessBackupEnabled(): Boolean
    fun toggleAutoGrantWirelessBackup()

    /** Allows toggling play/pause using the hardware Volume Down button while running. False by default. */
    val isVolumeKeyToggleEnabledFlow: Flow<Boolean>
    fun isVolumeKeyToggleEnabled(): Boolean
    fun toggleVolumeKeyToggle()

    /** Allows adaptive frame rate throttling during detection. True by default. */
    val isAdaptiveFpsEnabledFlow: Flow<Boolean>
    fun isAdaptiveFpsEnabled(): Boolean
    fun toggleAdaptiveFps()

    /** Humanization profile applied to gestures and pauses. Disabled by default. */
    val humanizerProfileFlow: Flow<HumanizerProfile>
    fun getHumanizerProfile(): HumanizerProfile
    fun setHumanizerProfile(profile: HumanizerProfile)

    /** Settings for pausing automation after genuine user touches. Disabled by default. */
    val touchGracePauseSettingsFlow: Flow<TouchGracePauseSettings>
    fun getTouchGracePauseSettings(): TouchGracePauseSettings
    fun setTouchGracePauseSettings(settings: TouchGracePauseSettings)

    /** Settings for detecting frozen screen frames. Disabled by default. */
    val freezeWatchdogSettingsFlow: Flow<FreezeWatchdogSettings>
    fun getFreezeWatchdogSettings(): FreezeWatchdogSettings
    fun setFreezeWatchdogSettings(settings: FreezeWatchdogSettings)

    /** Settings for waiting until trigger conditions disappear before continuing. Disabled by default. */
    val stepConfirmSettingsFlow: Flow<StepConfirmSettings>
    fun getStepConfirmSettings(): StepConfirmSettings
    fun setStepConfirmSettings(settings: StepConfirmSettings)

    /** Settings for stopping automation when a watched counter reaches a limit. Disabled by default. */
    val safetyGuardSettingsFlow: Flow<SafetyGuardSettings>
    fun getSafetyGuardSettings(): SafetyGuardSettings
    fun setSafetyGuardSettings(settings: SafetyGuardSettings)

    /** Names of counters persisted across runs for the given [scenarioId]. */
    suspend fun getPersistentCounterNames(scenarioId: Long): Set<String>

    /** Replace the set of persistent counter names for the given [scenarioId]. */
    suspend fun setPersistentCounterNames(scenarioId: Long, names: Set<String>)

    /** Last saved checkpoint values for persistent counters of [scenarioId]. */
    suspend fun getCounterCheckpoints(scenarioId: Long): Map<String, Double>

    /** Persist checkpoint values for persistent counters of [scenarioId]. */
    suspend fun saveCounterCheckpoints(scenarioId: Long, values: Map<String, Double>)

    /** Remove all saved checkpoint values for [scenarioId]. */
    suspend fun clearCounterCheckpoints(scenarioId: Long)

    /** Whether the floating overlay menu is collapsed to the Mini-HUD pill. False by default. */
    val isMenuCollapsedFlow: Flow<Boolean>
    fun isMenuCollapsed(): Boolean
    fun toggleMenuCollapsed()
    fun setMenuCollapsed(collapsed: Boolean)

    /** Name of the counter pinned inside the Mini-HUD pill, or empty string if none. */
    val miniHudPinnedCounterNameFlow: Flow<String>
    fun getMiniHudPinnedCounterName(): String
    fun setMiniHudPinnedCounterName(name: String)

    /** Keys of pinned scenarios formatted as "smart/<dbId>" or "dumb/<dbId>". */
    val pinnedScenarioKeysFlow: Flow<Set<String>>
    fun toggleScenarioPinned(scenarioKey: String)

    /** Map of scenario keys ("smart/<dbId>" or "dumb/<dbId>") to normalized tag lists. */
    val scenarioTagsFlow: Flow<Map<String, List<String>>>
    fun setScenarioTags(scenarioKey: String, tags: List<String>)

    /** Epoch timestamp in ms of the last completed backup export. 0 if never. */
    val lastBackupTimestampMsFlow: Flow<Long>

    /** Size in bytes of the last completed backup export. 0 if never. */
    val lastBackupSizeBytesFlow: Flow<Long>

    /** Record metadata for a completed backup export. Negative values are clamped to 0. */
    fun recordBackupCompleted(timestampMs: Long, sizeBytes: Long)

    /** Export user settings as a portable JSON document (excludes secrets, checkpoints, and backup metadata). */
    suspend fun exportSettingsJson(): String

    /** Validate and atomically apply user settings from a JSON document produced by [exportSettingsJson]. */
    suspend fun importSettingsJson(rawJson: String): Result<Unit>

    /** Time when the user dismissed the reminder of the Pro purchase grace period, in epoch ms. 0 if never. */
    val proGraceReminderDismissedAtMs: Flow<Long>
    fun setProGraceReminderDismissedAt(timeMs: Long)

    val scenarioSortSettings: Flow<ScenarioSortSettings>
    fun setScenarioSortType(type: ScenarioSortType)
    fun setScenarioSortOrder(invertSortOrder: Boolean)
    fun setScenarioSortShowDumb(show: Boolean)
    fun setScenarioSortShowSmart(show: Boolean)
}