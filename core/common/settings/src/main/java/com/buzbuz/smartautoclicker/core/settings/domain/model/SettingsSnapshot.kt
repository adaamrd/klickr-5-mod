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
package com.buzbuz.smartautoclicker.core.settings.domain.model

/**
 * Portable snapshot of user-configurable app settings for JSON export and import.
 *
 * Intentionally excludes secrets/tokens, reminder timestamps, backup metadata, and counter checkpoints.
 */
data class SettingsSnapshot(
    val formatVersion: Int = 1,
    val isLegacyActionUiEnabled: Boolean = false,
    val isLegacyNotificationUiEnabled: Boolean = false,
    val isEntireScreenCaptureForced: Boolean = false,
    val isFilterScenarioUiEnabled: Boolean = true,
    val isInputBlockWorkaroundEnabled: Boolean = false,
    val showOnLockScreen: Boolean = false,
    val isAutoAccessibilityEnabled: Boolean = false,
    val isAutoGrantWirelessBackupEnabled: Boolean = false,
    val isVolumeKeyToggleEnabled: Boolean = false,
    val isAdaptiveFpsEnabled: Boolean = true,
    val humanizerProfile: HumanizerProfile = HumanizerProfile(),
    val touchGracePauseSettings: TouchGracePauseSettings = TouchGracePauseSettings(),
    val freezeWatchdogSettings: FreezeWatchdogSettings = FreezeWatchdogSettings(),
    val stepConfirmSettings: StepConfirmSettings = StepConfirmSettings(),
    val safetyGuardSettings: SafetyGuardSettings = SafetyGuardSettings(),
    val miniHudPinnedCounterName: String = "",
    val pinnedScenarioKeys: Set<String> = emptySet(),
    val scenarioTags: Map<String, List<String>> = emptyMap(),
)
