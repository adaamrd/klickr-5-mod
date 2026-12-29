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
package com.buzbuz.smartautoclicker.core.settings.engine

import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.ScenarioSortSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.ScenarioSortType
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings
import com.buzbuz.smartautoclicker.core.settings.engine.data.ScenarioSortSettingsDataSource
import com.buzbuz.smartautoclicker.core.settings.engine.data.SettingsDataSource
import com.buzbuz.smartautoclicker.core.settings.engine.data.SettingsSnapshotCodec

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

import javax.inject.Inject
import javax.inject.Singleton

// TODO: Cleanup those state flows, this should be done by the caller
@Singleton
internal class SettingsRepositoryImpl @Inject constructor(
    @Dispatcher(HiltCoroutineDispatchers.IO) ioDispatcher: CoroutineDispatcher,
    private val dataSource: SettingsDataSource,
    private val scenarioSortSettingsDatasource: ScenarioSortSettingsDataSource,
) : SettingsRepository {

    private val coroutineScope: CoroutineScope = CoroutineScope(ioDispatcher + SupervisorJob())

    private val _isLegacyActionUiEnabledFlow: StateFlow<Boolean> = dataSource.isLegacyActionUiEnabled()
        .stateIn(coroutineScope, SharingStarted.Eagerly, false)
    override val isLegacyActionUiEnabledFlow: Flow<Boolean> = _isLegacyActionUiEnabledFlow

    private val _isLegacyNotificationUiEnabledFlow: StateFlow<Boolean> = dataSource.isLegacyNotificationUiEnabled()
        .stateIn(coroutineScope, SharingStarted.Eagerly, false)
    override val isLegacyNotificationUiEnabledFlow: Flow<Boolean> = _isLegacyNotificationUiEnabledFlow

    private val _isEntireScreenCaptureForcedFlow: StateFlow<Boolean> = dataSource.isEntireScreenCaptureForced()
        .stateIn(coroutineScope, SharingStarted.Eagerly, SettingsDataSource.defaultForceEntireScreen)
    override val isEntireScreenCaptureForcedFlow: Flow<Boolean> = _isEntireScreenCaptureForcedFlow

    private val _isFilterScenarioUiEnabled: StateFlow<Boolean> = dataSource.isFilterScenarioUiEnabled()
        .stateIn(coroutineScope, SharingStarted.Eagerly, false)
    override val isFilterScenarioUiEnabledFlow: Flow<Boolean> = _isFilterScenarioUiEnabled

    private val _isInputBlockWorkaroundEnabledFlow: StateFlow<Boolean> = dataSource.isInputBlockWorkaroundEnabled()
        .stateIn(coroutineScope, SharingStarted.Eagerly, false)
    override val isInputBlockWorkaroundEnabledFlow: Flow<Boolean> = _isInputBlockWorkaroundEnabledFlow

    private val _showOnLockScreenFlow: StateFlow<Boolean> = dataSource.showOnLockScreen()
        .stateIn(coroutineScope, SharingStarted.Eagerly, false)
    override val showOnLockScreenFlow: Flow<Boolean> = _showOnLockScreenFlow

    private val _isAutoAccessibilityEnabledFlow: StateFlow<Boolean> = dataSource.isAutoAccessibilityEnabled()
        .stateIn(coroutineScope, SharingStarted.Eagerly, false)
    override val isAutoAccessibilityEnabledFlow: Flow<Boolean> = _isAutoAccessibilityEnabledFlow

    private val _isAutoGrantWirelessBackupEnabledFlow: StateFlow<Boolean> =
        dataSource.isAutoGrantWirelessBackupEnabled()
            .stateIn(coroutineScope, SharingStarted.Eagerly, false)
    override val isAutoGrantWirelessBackupEnabledFlow: Flow<Boolean> = _isAutoGrantWirelessBackupEnabledFlow

    private val _isVolumeKeyToggleEnabledFlow: StateFlow<Boolean> =
        dataSource.isVolumeKeyToggleEnabled()
            .stateIn(coroutineScope, SharingStarted.Eagerly, false)
    override val isVolumeKeyToggleEnabledFlow: Flow<Boolean> = _isVolumeKeyToggleEnabledFlow

    private val _isAdaptiveFpsEnabledFlow: StateFlow<Boolean> = dataSource.isAdaptiveFpsEnabled()
        .stateIn(coroutineScope, SharingStarted.Eagerly, true)
    override val isAdaptiveFpsEnabledFlow: Flow<Boolean> = _isAdaptiveFpsEnabledFlow

    private val _humanizerProfileFlow: StateFlow<HumanizerProfile> = dataSource.humanizerProfile()
        .stateIn(coroutineScope, SharingStarted.Eagerly, SettingsDataSource.defaultHumanizerProfile)
    override val humanizerProfileFlow: Flow<HumanizerProfile> = _humanizerProfileFlow

    private val _touchGracePauseSettingsFlow: StateFlow<TouchGracePauseSettings> = dataSource.touchGracePauseSettings()
        .stateIn(coroutineScope, SharingStarted.Eagerly, SettingsDataSource.defaultTouchGracePauseSettings)
    override val touchGracePauseSettingsFlow: Flow<TouchGracePauseSettings> = _touchGracePauseSettingsFlow

    private val _freezeWatchdogSettingsFlow: StateFlow<FreezeWatchdogSettings> = dataSource.freezeWatchdogSettings()
        .stateIn(coroutineScope, SharingStarted.Eagerly, SettingsDataSource.defaultFreezeWatchdogSettings)
    override val freezeWatchdogSettingsFlow: Flow<FreezeWatchdogSettings> = _freezeWatchdogSettingsFlow

    private val _stepConfirmSettingsFlow: StateFlow<StepConfirmSettings> = dataSource.stepConfirmSettings()
        .stateIn(coroutineScope, SharingStarted.Eagerly, SettingsDataSource.defaultStepConfirmSettings)
    override val stepConfirmSettingsFlow: Flow<StepConfirmSettings> = _stepConfirmSettingsFlow

    private val _safetyGuardSettingsFlow: StateFlow<SafetyGuardSettings> = dataSource.safetyGuardSettings()
        .stateIn(coroutineScope, SharingStarted.Eagerly, SettingsDataSource.defaultSafetyGuardSettings)
    override val safetyGuardSettingsFlow: Flow<SafetyGuardSettings> = _safetyGuardSettingsFlow

    private val _isMenuCollapsedFlow: StateFlow<Boolean> = dataSource.isMenuCollapsed()
        .stateIn(coroutineScope, SharingStarted.Eagerly, false)
    override val isMenuCollapsedFlow: Flow<Boolean> = _isMenuCollapsedFlow

    private val _miniHudPinnedCounterNameFlow: StateFlow<String> = dataSource.miniHudPinnedCounterName()
        .stateIn(coroutineScope, SharingStarted.Eagerly, "")
    override val miniHudPinnedCounterNameFlow: Flow<String> = _miniHudPinnedCounterNameFlow

    private val _pinnedScenarioKeysFlow: StateFlow<Set<String>> = dataSource.pinnedScenarioKeys()
        .stateIn(coroutineScope, SharingStarted.Eagerly, emptySet())
    override val pinnedScenarioKeysFlow: Flow<Set<String>> = _pinnedScenarioKeysFlow

    private val _scenarioTagsFlow: StateFlow<Map<String, List<String>>> = dataSource.scenarioTags()
        .stateIn(coroutineScope, SharingStarted.Eagerly, emptyMap())
    override val scenarioTagsFlow: Flow<Map<String, List<String>>> = _scenarioTagsFlow

    private val _lastBackupTimestampMsFlow: StateFlow<Long> = dataSource.lastBackupTimestampMs()
        .stateIn(coroutineScope, SharingStarted.Eagerly, 0L)
    override val lastBackupTimestampMsFlow: Flow<Long> = _lastBackupTimestampMsFlow

    private val _lastBackupSizeBytesFlow: StateFlow<Long> = dataSource.lastBackupSizeBytes()
        .stateIn(coroutineScope, SharingStarted.Eagerly, 0L)
    override val lastBackupSizeBytesFlow: Flow<Long> = _lastBackupSizeBytesFlow

    override val proGraceReminderDismissedAtMs: Flow<Long> = dataSource.proGraceReminderDismissedAt()

    override val scenarioSortSettings: Flow<ScenarioSortSettings> = scenarioSortSettingsDatasource.getSortConfig()

    override fun toggleFilterScenarioUi() {
        coroutineScope.launch {
            dataSource.toggleFilterScenarioUi()
        }
    }

    override fun isLegacyActionUiEnabled(): Boolean =
        _isLegacyActionUiEnabledFlow.value

    override fun toggleLegacyActionUi() {
        coroutineScope.launch {
            dataSource.toggleLegacyActionUi()
        }
    }


    override fun isLegacyNotificationUiEnabled(): Boolean =
        _isLegacyNotificationUiEnabledFlow.value

    override fun toggleLegacyNotificationUi() {
        coroutineScope.launch {
            dataSource.toggleLegacyNotificationUi()
        }
    }


    override fun isEntireScreenCaptureForced(): Boolean =
        _isEntireScreenCaptureForcedFlow.value

    override fun toggleForceEntireScreenCapture() {
        coroutineScope.launch {
            dataSource.toggleForceEntireScreenCapture()
        }
    }


    override fun isInputBlockWorkaroundEnabled(): Boolean =
        _isInputBlockWorkaroundEnabledFlow.value

    override fun toggleInputBlockWorkaround() {
        coroutineScope.launch {
            dataSource.toggleInputBlockWorkaround()
        }
    }


    override fun showOnLockScreen(): Boolean =
        _showOnLockScreenFlow.value

    override fun toggleShowOnLockScreenFlow() {
        coroutineScope.launch {
            dataSource.toggleShowOnLockScreen()
        }
    }


    override fun isAutoAccessibilityEnabled(): Boolean =
        _isAutoAccessibilityEnabledFlow.value

    override suspend fun awaitAutoAccessibilityEnabled(): Boolean =
        dataSource.isAutoAccessibilityEnabled().first()

    override fun toggleAutoAccessibility() {
        coroutineScope.launch {
            dataSource.toggleAutoAccessibility()
        }
    }


    override fun isAutoGrantWirelessBackupEnabled(): Boolean =
        _isAutoGrantWirelessBackupEnabledFlow.value

    override suspend fun awaitAutoGrantWirelessBackupEnabled(): Boolean =
        dataSource.isAutoGrantWirelessBackupEnabled().first()

    override fun toggleAutoGrantWirelessBackup() {
        coroutineScope.launch {
            dataSource.toggleAutoGrantWirelessBackup()
        }
    }


    override fun isVolumeKeyToggleEnabled(): Boolean =
        _isVolumeKeyToggleEnabledFlow.value

    override fun toggleVolumeKeyToggle() {
        coroutineScope.launch {
            dataSource.toggleVolumeKeyToggle()
        }
    }


    override fun isAdaptiveFpsEnabled(): Boolean =
        _isAdaptiveFpsEnabledFlow.value

    override fun toggleAdaptiveFps() {
        coroutineScope.launch {
            dataSource.toggleAdaptiveFps()
        }
    }


    override fun getHumanizerProfile(): HumanizerProfile =
        _humanizerProfileFlow.value

    override fun setHumanizerProfile(profile: HumanizerProfile) {
        coroutineScope.launch {
            dataSource.setHumanizerProfile(profile)
        }
    }


    override fun getTouchGracePauseSettings(): TouchGracePauseSettings =
        _touchGracePauseSettingsFlow.value

    override fun setTouchGracePauseSettings(settings: TouchGracePauseSettings) {
        coroutineScope.launch {
            dataSource.setTouchGracePauseSettings(settings)
        }
    }


    override fun getFreezeWatchdogSettings(): FreezeWatchdogSettings =
        _freezeWatchdogSettingsFlow.value

    override fun setFreezeWatchdogSettings(settings: FreezeWatchdogSettings) {
        coroutineScope.launch {
            dataSource.setFreezeWatchdogSettings(settings)
        }
    }


    override fun getStepConfirmSettings(): StepConfirmSettings =
        _stepConfirmSettingsFlow.value

    override fun setStepConfirmSettings(settings: StepConfirmSettings) {
        coroutineScope.launch {
            dataSource.setStepConfirmSettings(settings)
        }
    }


    override fun getSafetyGuardSettings(): SafetyGuardSettings =
        _safetyGuardSettingsFlow.value

    override fun setSafetyGuardSettings(settings: SafetyGuardSettings) {
        coroutineScope.launch {
            dataSource.setSafetyGuardSettings(settings)
        }
    }


    override suspend fun getPersistentCounterNames(scenarioId: Long): Set<String> =
        dataSource.getPersistentCounterNames(scenarioId)

    override suspend fun setPersistentCounterNames(scenarioId: Long, names: Set<String>) {
        dataSource.setPersistentCounterNames(scenarioId, names)
    }

    override suspend fun getCounterCheckpoints(scenarioId: Long): Map<String, Double> =
        dataSource.getCounterCheckpoints(scenarioId)

    override suspend fun saveCounterCheckpoints(scenarioId: Long, values: Map<String, Double>) {
        dataSource.saveCounterCheckpoints(scenarioId, values)
    }

    override suspend fun clearCounterCheckpoints(scenarioId: Long) {
        dataSource.clearCounterCheckpoints(scenarioId)
    }


    override fun isMenuCollapsed(): Boolean =
        _isMenuCollapsedFlow.value

    override fun toggleMenuCollapsed() {
        coroutineScope.launch {
            dataSource.toggleMenuCollapsed()
        }
    }

    override fun setMenuCollapsed(collapsed: Boolean) {
        coroutineScope.launch {
            dataSource.setMenuCollapsed(collapsed)
        }
    }

    override fun getMiniHudPinnedCounterName(): String =
        _miniHudPinnedCounterNameFlow.value

    override fun setMiniHudPinnedCounterName(name: String) {
        coroutineScope.launch {
            dataSource.setMiniHudPinnedCounterName(name)
        }
    }

    override fun toggleScenarioPinned(scenarioKey: String) {
        coroutineScope.launch {
            dataSource.toggleScenarioPinned(scenarioKey)
        }
    }

    override fun setScenarioTags(scenarioKey: String, tags: List<String>) {
        coroutineScope.launch {
            dataSource.setScenarioTags(scenarioKey, tags)
        }
    }

    override fun recordBackupCompleted(timestampMs: Long, sizeBytes: Long) {
        coroutineScope.launch {
            dataSource.recordBackupCompleted(timestampMs, sizeBytes)
        }
    }

    override suspend fun exportSettingsJson(): String =
        SettingsSnapshotCodec.encode(dataSource.readSnapshot())

    override suspend fun importSettingsJson(rawJson: String): Result<Unit> {
        val snapshot = SettingsSnapshotCodec.decode(
            rawJson = rawJson,
            defaultForceEntireScreen = SettingsDataSource.defaultForceEntireScreen,
        ).getOrElse { return Result.failure(it) }
        dataSource.applySnapshot(snapshot)
        return Result.success(Unit)
    }


    override fun setProGraceReminderDismissedAt(timeMs: Long) {
        coroutineScope.launch { dataSource.setProGraceReminderDismissedAt(timeMs) }
    }

    override fun setScenarioSortType(type: ScenarioSortType) {
        coroutineScope.launch { scenarioSortSettingsDatasource.setSortType(type) }
    }

    override fun setScenarioSortOrder(invertSortOrder: Boolean) {
        coroutineScope.launch { scenarioSortSettingsDatasource.setSortOrder(invertSortOrder) }
    }

    override fun setScenarioSortShowDumb(show: Boolean) {
        coroutineScope.launch { scenarioSortSettingsDatasource.setShowDumb(show) }
    }

    override fun setScenarioSortShowSmart(show: Boolean) {
        coroutineScope.launch { scenarioSortSettingsDatasource.setShowSmart(show) }
    }
}