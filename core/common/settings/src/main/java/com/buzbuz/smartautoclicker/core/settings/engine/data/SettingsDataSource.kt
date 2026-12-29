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
package com.buzbuz.smartautoclicker.core.settings.engine.data

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey

import com.buzbuz.smartautoclicker.core.base.PreferencesDataStore
import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers.IO
import com.buzbuz.smartautoclicker.core.base.workarounds.isImpactedByInputBlock
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.SettingsSnapshot
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings

import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

import java.net.URLDecoder
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton


@Singleton
internal class SettingsDataSource @Inject constructor(
    @ApplicationContext context: Context,
    @Dispatcher(IO) ioDispatcher: CoroutineDispatcher,
) {

    internal companion object {
        const val PREFERENCES_FILE_NAME = "settings"

        val KEY_IS_FILTER_SCENARIO_UI_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("isFilterScenarioUiEnabled")
        val KEY_IS_LEGACY_ACTION_UI: Preferences.Key<Boolean> =
            booleanPreferencesKey("isLegacyActionUiEnabled")
        val KEY_IS_LEGACY_NOTIFICATION_UI: Preferences.Key<Boolean> =
            booleanPreferencesKey("isLegacyNotificationUiEnabled")
        val KEY_FORCE_ENTIRE_SCREEN: Preferences.Key<Boolean> =
            booleanPreferencesKey("forceEntireScreen")
        val KEY_INPUT_BLOCK_WORKAROUND: Preferences.Key<Boolean> =
            booleanPreferencesKey("inputBlockWorkaround")

        val KEY_SHOW_ON_LOCKSCREEN: Preferences.Key<Boolean> =
            booleanPreferencesKey("showOnLockScreen")

        val KEY_IS_AUTO_ACCESSIBILITY_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("isAutoAccessibilityEnabled")

        val KEY_IS_AUTO_GRANT_WIRELESS_BACKUP_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("isAutoGrantWirelessBackupEnabled")

        val KEY_IS_VOLUME_KEY_TOGGLE_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("isVolumeKeyToggleEnabled")

        val KEY_ADAPTIVE_FPS_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("adaptiveFpsEnabled")

        val KEY_HUMANIZER_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("humanizerEnabled")
        val KEY_HUMANIZER_POS_OFFSET_PX: Preferences.Key<Int> =
            intPreferencesKey("humanizerPosOffsetPx")
        val KEY_HUMANIZER_DURATION_JITTER_PCT: Preferences.Key<Int> =
            intPreferencesKey("humanizerDurationJitterPct")
        val KEY_HUMANIZER_PAUSE_JITTER_PCT: Preferences.Key<Int> =
            intPreferencesKey("humanizerPauseJitterPct")
        val KEY_HUMANIZER_BEZIER_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("humanizerBezierEnabled")
        val KEY_HUMANIZER_BEZIER_CURVATURE: Preferences.Key<Float> =
            floatPreferencesKey("humanizerBezierCurvature")

        val KEY_TOUCH_GRACE_PAUSE_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("touchGracePauseEnabled")
        val KEY_TOUCH_GRACE_PAUSE_DURATION_MS: Preferences.Key<Long> =
            longPreferencesKey("touchGracePauseDurationMs")

        val KEY_WATCHDOG_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("watchdogEnabled")
        val KEY_WATCHDOG_TIMEOUT_SEC: Preferences.Key<Int> =
            intPreferencesKey("watchdogTimeoutSec")
        val KEY_WATCHDOG_RECOVERY_GROUP_ID: Preferences.Key<Long> =
            longPreferencesKey("watchdogRecoveryGroupId")
        val KEY_WATCHDOG_PAUSE_ON_FREEZE: Preferences.Key<Boolean> =
            booleanPreferencesKey("watchdogPauseOnFreeze")

        val KEY_STEP_CONFIRM_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("stepConfirmEnabled")
        val KEY_STEP_CONFIRM_MAX_WAIT_MS: Preferences.Key<Long> =
            longPreferencesKey("stepConfirmMaxWaitMs")

        val KEY_SAFETY_GUARD_ENABLED: Preferences.Key<Boolean> =
            booleanPreferencesKey("safetyGuardEnabled")
        val KEY_SAFETY_GUARD_COUNTER_NAME: Preferences.Key<String> =
            stringPreferencesKey("safetyGuardCounterName")
        val KEY_SAFETY_GUARD_MAX_VALUE: Preferences.Key<Double> =
            doublePreferencesKey("safetyGuardMaxValue")
        val KEY_SAFETY_GUARD_STOP_ON_CAP: Preferences.Key<Boolean> =
            booleanPreferencesKey("safetyGuardStopOnCap")

        val KEY_MENU_COLLAPSED: Preferences.Key<Boolean> =
            booleanPreferencesKey("menuCollapsed")
        val KEY_MINI_HUD_PINNED_COUNTER: Preferences.Key<String> =
            stringPreferencesKey("miniHudPinnedCounter")
        val KEY_PINNED_SCENARIO_KEYS: Preferences.Key<Set<String>> =
            stringSetPreferencesKey("pinnedScenarioKeys")
        val KEY_SCENARIO_TAGS: Preferences.Key<String> =
            stringPreferencesKey("scenarioTags")
        val KEY_LAST_BACKUP_TIMESTAMP_MS: Preferences.Key<Long> =
            longPreferencesKey("lastBackupTimestampMs")
        val KEY_LAST_BACKUP_SIZE_BYTES: Preferences.Key<Long> =
            longPreferencesKey("lastBackupSizeBytes")

        val KEY_PRO_GRACE_REMINDER_DISMISSED_AT: Preferences.Key<Long> =
            longPreferencesKey("proGraceReminderDismissedAt")

        internal val defaultForceEntireScreen: Boolean
            get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

        internal val defaultHumanizerProfile = HumanizerProfile()
        internal val defaultTouchGracePauseSettings = TouchGracePauseSettings()
        internal val defaultFreezeWatchdogSettings = FreezeWatchdogSettings()
        internal val defaultStepConfirmSettings = StepConfirmSettings()
        internal val defaultSafetyGuardSettings = SafetyGuardSettings()

        internal fun persistentCounterNamesKey(scenarioId: Long): Preferences.Key<Set<String>> =
            stringSetPreferencesKey("persistentCounters_$scenarioId")

        internal fun counterCheckpointsKey(scenarioId: Long): Preferences.Key<String> =
            stringPreferencesKey("counterCheckpoints_$scenarioId")

        internal fun encodeCounterCheckpoints(values: Map<String, Double>): String =
            values.entries.joinToString(separator = "\n") { (name, value) ->
                val encodedKey = URLEncoder.encode(name, Charsets.UTF_8.name())
                val encodedValue = URLEncoder.encode(value.toString(), Charsets.UTF_8.name())
                "$encodedKey=$encodedValue"
            }

        internal fun decodeCounterCheckpoints(encoded: String): Map<String, Double> {
            if (encoded.isBlank()) return emptyMap()
            val decoded = LinkedHashMap<String, Double>()
            for (rawLine in encoded.split('\n')) {
                val line = rawLine.trimEnd('\r')
                if (line.isBlank()) continue
                val separatorIndex = line.indexOf('=')
                if (separatorIndex <= 0) continue
                val encodedKey = line.substring(0, separatorIndex)
                val encodedValue = line.substring(separatorIndex + 1)
                try {
                    val key = URLDecoder.decode(encodedKey, Charsets.UTF_8.name())
                    val valueStr = URLDecoder.decode(encodedValue, Charsets.UTF_8.name())
                    val value = valueStr.toDoubleOrNull() ?: continue
                    if (!value.isFinite()) continue
                    decoded[key] = value
                } catch (_: IllegalArgumentException) {
                    continue
                }
            }
            return decoded
        }

        internal fun normalizeScenarioTags(tags: List<String>): List<String> =
            tags.asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .toList()

        internal fun encodeScenarioTags(tagsByScenarioKey: Map<String, List<String>>): String =
            tagsByScenarioKey.entries
                .mapNotNull { (scenarioKey, tags) ->
                    if (scenarioKey.isBlank()) return@mapNotNull null
                    val normalized = normalizeScenarioTags(tags)
                    if (normalized.isEmpty()) return@mapNotNull null
                    val encodedKey = URLEncoder.encode(scenarioKey, Charsets.UTF_8.name())
                    val encodedTags = normalized.joinToString(separator = ",") { tag ->
                        URLEncoder.encode(tag, Charsets.UTF_8.name())
                    }
                    "$encodedKey=$encodedTags"
                }
                .joinToString(separator = "\n")

        internal fun decodeScenarioTags(encoded: String): Map<String, List<String>> {
            if (encoded.isBlank()) return emptyMap()
            val decoded = LinkedHashMap<String, List<String>>()
            for (rawLine in encoded.split('\n')) {
                val line = rawLine.trimEnd('\r')
                if (line.isBlank()) continue
                val separatorIndex = line.indexOf('=')
                if (separatorIndex <= 0) continue
                val encodedKey = line.substring(0, separatorIndex)
                val encodedTags = line.substring(separatorIndex + 1)
                if (encodedTags.isBlank() || encodedTags.contains('=')) continue
                try {
                    val key = URLDecoder.decode(encodedKey, Charsets.UTF_8.name())
                    if (key.isBlank()) continue
                    val tags = encodedTags.split(',')
                        .mapNotNull { rawTag ->
                            if (rawTag.isBlank()) null
                            else URLDecoder.decode(rawTag, Charsets.UTF_8.name())
                        }
                    val normalized = normalizeScenarioTags(tags)
                    if (normalized.isNotEmpty()) {
                        decoded[key] = normalized
                    }
                } catch (_: IllegalArgumentException) {
                    continue
                }
            }
            return decoded
        }
    }

    private val dataStore: PreferencesDataStore =
        PreferencesDataStore(
            context = context,
            dispatcher = ioDispatcher,
            fileName = PREFERENCES_FILE_NAME,
            migrations = listOf(LegacySettingsMigration(context, ioDispatcher))
        )

    internal fun isFilterScenarioUiEnabled(): Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KEY_IS_FILTER_SCENARIO_UI_ENABLED] ?: true }

    internal suspend fun toggleFilterScenarioUi() =
        dataStore.edit { preferences ->
            preferences[KEY_IS_FILTER_SCENARIO_UI_ENABLED] = !(preferences[KEY_IS_FILTER_SCENARIO_UI_ENABLED] ?: true)
        }

    internal fun isLegacyActionUiEnabled(): Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KEY_IS_LEGACY_ACTION_UI] ?: false }

    internal suspend fun toggleLegacyActionUi() =
        dataStore.edit { preferences ->
            preferences[KEY_IS_LEGACY_ACTION_UI] = !(preferences[KEY_IS_LEGACY_ACTION_UI] ?: false)
        }

    internal fun isLegacyNotificationUiEnabled(): Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KEY_IS_LEGACY_NOTIFICATION_UI] ?: false }

    internal suspend fun toggleLegacyNotificationUi() =
        dataStore.edit { preferences ->
            preferences[KEY_IS_LEGACY_NOTIFICATION_UI] = !(preferences[KEY_IS_LEGACY_NOTIFICATION_UI] ?: false)
        }

    internal fun isEntireScreenCaptureForced(): Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KEY_FORCE_ENTIRE_SCREEN] ?: defaultForceEntireScreen }

    internal suspend fun toggleForceEntireScreenCapture() =
        dataStore.edit { preferences ->
            preferences[KEY_FORCE_ENTIRE_SCREEN] =
                !(preferences[KEY_FORCE_ENTIRE_SCREEN] ?: defaultForceEntireScreen)
        }

    internal fun isInputBlockWorkaroundEnabled(): Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KEY_INPUT_BLOCK_WORKAROUND] ?: false }

    internal suspend fun toggleInputBlockWorkaround() {
        if (!isImpactedByInputBlock()) return
        dataStore.edit { preferences ->
            preferences[KEY_INPUT_BLOCK_WORKAROUND] = !(preferences[KEY_INPUT_BLOCK_WORKAROUND] ?: false)
        }
    }

    internal fun showOnLockScreen(): Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KEY_SHOW_ON_LOCKSCREEN] ?: false }

    internal fun proGraceReminderDismissedAt(): Flow<Long> =
        dataStore.data.map { preferences -> preferences[KEY_PRO_GRACE_REMINDER_DISMISSED_AT] ?: 0L }

    internal suspend fun setProGraceReminderDismissedAt(timeMs: Long) {
        dataStore.edit { preferences -> preferences[KEY_PRO_GRACE_REMINDER_DISMISSED_AT] = timeMs }
    }

    internal suspend fun toggleShowOnLockScreen() {
        dataStore.edit { preferences ->
            preferences[KEY_SHOW_ON_LOCKSCREEN] = !(preferences[KEY_SHOW_ON_LOCKSCREEN] ?: false)
        }
    }

    internal fun isAutoAccessibilityEnabled(): Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KEY_IS_AUTO_ACCESSIBILITY_ENABLED] ?: false }

    internal suspend fun toggleAutoAccessibility() {
        dataStore.edit { preferences ->
            preferences[KEY_IS_AUTO_ACCESSIBILITY_ENABLED] =
                !(preferences[KEY_IS_AUTO_ACCESSIBILITY_ENABLED] ?: false)
        }
    }

    internal fun isAutoGrantWirelessBackupEnabled(): Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[KEY_IS_AUTO_GRANT_WIRELESS_BACKUP_ENABLED] ?: false
        }

    internal suspend fun toggleAutoGrantWirelessBackup() {
        dataStore.edit { preferences ->
            preferences[KEY_IS_AUTO_GRANT_WIRELESS_BACKUP_ENABLED] =
                !(preferences[KEY_IS_AUTO_GRANT_WIRELESS_BACKUP_ENABLED] ?: false)
        }
    }

    internal fun isVolumeKeyToggleEnabled(): Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[KEY_IS_VOLUME_KEY_TOGGLE_ENABLED] ?: false
        }

    internal suspend fun toggleVolumeKeyToggle() {
        dataStore.edit { preferences ->
            preferences[KEY_IS_VOLUME_KEY_TOGGLE_ENABLED] =
                !(preferences[KEY_IS_VOLUME_KEY_TOGGLE_ENABLED] ?: false)
        }
    }

    internal suspend fun setVolumeKeyToggleEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[KEY_IS_VOLUME_KEY_TOGGLE_ENABLED] = enabled
        }
    }

    internal fun isAdaptiveFpsEnabled(): Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KEY_ADAPTIVE_FPS_ENABLED] ?: true }

    internal suspend fun toggleAdaptiveFps() {
        dataStore.edit { preferences ->
            preferences[KEY_ADAPTIVE_FPS_ENABLED] = !(preferences[KEY_ADAPTIVE_FPS_ENABLED] ?: true)
        }
    }

    internal fun humanizerProfile(): Flow<HumanizerProfile> =
        dataStore.data.map { preferences ->
            HumanizerProfile(
                enabled = preferences[KEY_HUMANIZER_ENABLED] ?: defaultHumanizerProfile.enabled,
                positionOffsetPx = preferences[KEY_HUMANIZER_POS_OFFSET_PX]
                    ?: defaultHumanizerProfile.positionOffsetPx,
                durationJitterPercent = preferences[KEY_HUMANIZER_DURATION_JITTER_PCT]
                    ?: defaultHumanizerProfile.durationJitterPercent,
                pauseJitterPercent = preferences[KEY_HUMANIZER_PAUSE_JITTER_PCT]
                    ?: defaultHumanizerProfile.pauseJitterPercent,
                bezierEnabled = preferences[KEY_HUMANIZER_BEZIER_ENABLED]
                    ?: defaultHumanizerProfile.bezierEnabled,
                bezierCurvatureRatio = preferences[KEY_HUMANIZER_BEZIER_CURVATURE]
                    ?: defaultHumanizerProfile.bezierCurvatureRatio,
            )
        }

    internal suspend fun setHumanizerProfile(profile: HumanizerProfile) {
        dataStore.edit { preferences ->
            preferences[KEY_HUMANIZER_ENABLED] = profile.enabled
            preferences[KEY_HUMANIZER_POS_OFFSET_PX] = profile.positionOffsetPx
            preferences[KEY_HUMANIZER_DURATION_JITTER_PCT] = profile.durationJitterPercent
            preferences[KEY_HUMANIZER_PAUSE_JITTER_PCT] = profile.pauseJitterPercent
            preferences[KEY_HUMANIZER_BEZIER_ENABLED] = profile.bezierEnabled
            preferences[KEY_HUMANIZER_BEZIER_CURVATURE] = profile.bezierCurvatureRatio
        }
    }

    internal fun touchGracePauseSettings(): Flow<TouchGracePauseSettings> =
        dataStore.data.map { preferences ->
            TouchGracePauseSettings(
                enabled = preferences[KEY_TOUCH_GRACE_PAUSE_ENABLED] ?: defaultTouchGracePauseSettings.enabled,
                pauseDurationMs = preferences[KEY_TOUCH_GRACE_PAUSE_DURATION_MS]
                    ?: defaultTouchGracePauseSettings.pauseDurationMs,
            )
        }

    internal suspend fun setTouchGracePauseSettings(settings: TouchGracePauseSettings) {
        dataStore.edit { preferences ->
            preferences[KEY_TOUCH_GRACE_PAUSE_ENABLED] = settings.enabled
            preferences[KEY_TOUCH_GRACE_PAUSE_DURATION_MS] = settings.pauseDurationMs
        }
    }

    internal fun freezeWatchdogSettings(): Flow<FreezeWatchdogSettings> =
        dataStore.data.map { preferences ->
            FreezeWatchdogSettings(
                enabled = preferences[KEY_WATCHDOG_ENABLED] ?: defaultFreezeWatchdogSettings.enabled,
                timeoutSeconds = preferences[KEY_WATCHDOG_TIMEOUT_SEC] ?: defaultFreezeWatchdogSettings.timeoutSeconds,
                recoveryGroupId = preferences[KEY_WATCHDOG_RECOVERY_GROUP_ID]
                    ?: defaultFreezeWatchdogSettings.recoveryGroupId,
                pauseOnFreeze = preferences[KEY_WATCHDOG_PAUSE_ON_FREEZE] ?: defaultFreezeWatchdogSettings.pauseOnFreeze,
            )
        }

    internal suspend fun setFreezeWatchdogSettings(settings: FreezeWatchdogSettings) {
        dataStore.edit { preferences ->
            preferences[KEY_WATCHDOG_ENABLED] = settings.enabled
            preferences[KEY_WATCHDOG_TIMEOUT_SEC] = settings.timeoutSeconds
            preferences[KEY_WATCHDOG_RECOVERY_GROUP_ID] = settings.recoveryGroupId
            preferences[KEY_WATCHDOG_PAUSE_ON_FREEZE] = settings.pauseOnFreeze
        }
    }

    internal fun stepConfirmSettings(): Flow<StepConfirmSettings> =
        dataStore.data.map { preferences ->
            StepConfirmSettings(
                enabled = preferences[KEY_STEP_CONFIRM_ENABLED] ?: defaultStepConfirmSettings.enabled,
                maxWaitMs = preferences[KEY_STEP_CONFIRM_MAX_WAIT_MS] ?: defaultStepConfirmSettings.maxWaitMs,
            )
        }

    internal suspend fun setStepConfirmSettings(settings: StepConfirmSettings) {
        dataStore.edit { preferences ->
            preferences[KEY_STEP_CONFIRM_ENABLED] = settings.enabled
            preferences[KEY_STEP_CONFIRM_MAX_WAIT_MS] = settings.maxWaitMs
        }
    }

    internal fun safetyGuardSettings(): Flow<SafetyGuardSettings> =
        dataStore.data.map { preferences ->
            SafetyGuardSettings(
                enabled = preferences[KEY_SAFETY_GUARD_ENABLED] ?: defaultSafetyGuardSettings.enabled,
                watchedCounterName = preferences[KEY_SAFETY_GUARD_COUNTER_NAME]
                    ?: defaultSafetyGuardSettings.watchedCounterName,
                maxCounterValue = preferences[KEY_SAFETY_GUARD_MAX_VALUE]
                    ?: defaultSafetyGuardSettings.maxCounterValue,
                stopOnCap = preferences[KEY_SAFETY_GUARD_STOP_ON_CAP] ?: defaultSafetyGuardSettings.stopOnCap,
            )
        }

    internal suspend fun setSafetyGuardSettings(settings: SafetyGuardSettings) {
        dataStore.edit { preferences ->
            preferences[KEY_SAFETY_GUARD_ENABLED] = settings.enabled
            preferences[KEY_SAFETY_GUARD_COUNTER_NAME] = settings.watchedCounterName
            preferences[KEY_SAFETY_GUARD_MAX_VALUE] = settings.maxCounterValue
            preferences[KEY_SAFETY_GUARD_STOP_ON_CAP] = settings.stopOnCap
        }
    }

    internal suspend fun getPersistentCounterNames(scenarioId: Long): Set<String> =
        dataStore.data.first()[persistentCounterNamesKey(scenarioId)]?.toSet() ?: emptySet()

    internal suspend fun setPersistentCounterNames(scenarioId: Long, names: Set<String>) {
        val key = persistentCounterNamesKey(scenarioId)
        dataStore.edit { preferences ->
            if (names.isEmpty()) preferences.remove(key)
            else preferences[key] = names.toSet()
        }
    }

    internal suspend fun getCounterCheckpoints(scenarioId: Long): Map<String, Double> {
        val encoded = dataStore.data.first()[counterCheckpointsKey(scenarioId)] ?: return emptyMap()
        return decodeCounterCheckpoints(encoded)
    }

    internal suspend fun saveCounterCheckpoints(scenarioId: Long, values: Map<String, Double>) {
        val key = counterCheckpointsKey(scenarioId)
        dataStore.edit { preferences ->
            if (values.isEmpty()) preferences.remove(key)
            else preferences[key] = encodeCounterCheckpoints(values)
        }
    }

    internal suspend fun clearCounterCheckpoints(scenarioId: Long) {
        val key = counterCheckpointsKey(scenarioId)
        dataStore.edit { preferences ->
            preferences.remove(key)
        }
    }

    internal fun isMenuCollapsed(): Flow<Boolean> =
        dataStore.data.map { preferences -> preferences[KEY_MENU_COLLAPSED] ?: false }

    internal suspend fun toggleMenuCollapsed() {
        dataStore.edit { preferences ->
            preferences[KEY_MENU_COLLAPSED] = !(preferences[KEY_MENU_COLLAPSED] ?: false)
        }
    }

    internal suspend fun setMenuCollapsed(collapsed: Boolean) {
        dataStore.edit { preferences ->
            preferences[KEY_MENU_COLLAPSED] = collapsed
        }
    }

    internal fun miniHudPinnedCounterName(): Flow<String> =
        dataStore.data.map { preferences -> preferences[KEY_MINI_HUD_PINNED_COUNTER] ?: "" }

    internal suspend fun setMiniHudPinnedCounterName(name: String) {
        dataStore.edit { preferences ->
            if (name.isBlank()) preferences.remove(KEY_MINI_HUD_PINNED_COUNTER)
            else preferences[KEY_MINI_HUD_PINNED_COUNTER] = name
        }
    }

    internal fun pinnedScenarioKeys(): Flow<Set<String>> =
        dataStore.data.map { preferences -> preferences[KEY_PINNED_SCENARIO_KEYS]?.toSet() ?: emptySet() }

    internal suspend fun toggleScenarioPinned(scenarioKey: String) {
        if (scenarioKey.isBlank()) return
        dataStore.edit { preferences ->
            val current = preferences[KEY_PINNED_SCENARIO_KEYS]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(scenarioKey)) {
                current.remove(scenarioKey)
            }
            if (current.isEmpty()) preferences.remove(KEY_PINNED_SCENARIO_KEYS)
            else preferences[KEY_PINNED_SCENARIO_KEYS] = current
        }
    }

    internal fun scenarioTags(): Flow<Map<String, List<String>>> =
        dataStore.data.map { preferences ->
            val encoded = preferences[KEY_SCENARIO_TAGS] ?: return@map emptyMap()
            decodeScenarioTags(encoded)
        }

    internal suspend fun setScenarioTags(scenarioKey: String, tags: List<String>) {
        if (scenarioKey.isBlank()) return
        val normalized = normalizeScenarioTags(tags)
        dataStore.edit { preferences ->
            val current = preferences[KEY_SCENARIO_TAGS]?.let(::decodeScenarioTags)?.toMutableMap()
                ?: LinkedHashMap()
            if (normalized.isEmpty()) current.remove(scenarioKey)
            else current[scenarioKey] = normalized
            if (current.isEmpty()) preferences.remove(KEY_SCENARIO_TAGS)
            else preferences[KEY_SCENARIO_TAGS] = encodeScenarioTags(current)
        }
    }

    internal fun lastBackupTimestampMs(): Flow<Long> =
        dataStore.data.map { preferences -> preferences[KEY_LAST_BACKUP_TIMESTAMP_MS] ?: 0L }

    internal fun lastBackupSizeBytes(): Flow<Long> =
        dataStore.data.map { preferences -> preferences[KEY_LAST_BACKUP_SIZE_BYTES] ?: 0L }

    internal suspend fun recordBackupCompleted(timestampMs: Long, sizeBytes: Long) {
        dataStore.edit { preferences ->
            preferences[KEY_LAST_BACKUP_TIMESTAMP_MS] = timestampMs.coerceAtLeast(0L)
            preferences[KEY_LAST_BACKUP_SIZE_BYTES] = sizeBytes.coerceAtLeast(0L)
        }
    }

    internal suspend fun readSnapshot(): SettingsSnapshot {
        val preferences = dataStore.data.first()
        val encodedTags = preferences[KEY_SCENARIO_TAGS] ?: ""
        return SettingsSnapshot(
            formatVersion = SettingsSnapshotCodec.CURRENT_FORMAT_VERSION,
            isLegacyActionUiEnabled = preferences[KEY_IS_LEGACY_ACTION_UI] ?: false,
            isLegacyNotificationUiEnabled = preferences[KEY_IS_LEGACY_NOTIFICATION_UI] ?: false,
            isEntireScreenCaptureForced = preferences[KEY_FORCE_ENTIRE_SCREEN] ?: defaultForceEntireScreen,
            isFilterScenarioUiEnabled = preferences[KEY_IS_FILTER_SCENARIO_UI_ENABLED] ?: true,
            isInputBlockWorkaroundEnabled = preferences[KEY_INPUT_BLOCK_WORKAROUND] ?: false,
            showOnLockScreen = preferences[KEY_SHOW_ON_LOCKSCREEN] ?: false,
            isAutoAccessibilityEnabled = preferences[KEY_IS_AUTO_ACCESSIBILITY_ENABLED] ?: false,
            isAutoGrantWirelessBackupEnabled = preferences[KEY_IS_AUTO_GRANT_WIRELESS_BACKUP_ENABLED] ?: false,
            isVolumeKeyToggleEnabled = preferences[KEY_IS_VOLUME_KEY_TOGGLE_ENABLED] ?: false,
            isAdaptiveFpsEnabled = preferences[KEY_ADAPTIVE_FPS_ENABLED] ?: true,
            humanizerProfile = HumanizerProfile(
                enabled = preferences[KEY_HUMANIZER_ENABLED] ?: defaultHumanizerProfile.enabled,
                positionOffsetPx = preferences[KEY_HUMANIZER_POS_OFFSET_PX]
                    ?: defaultHumanizerProfile.positionOffsetPx,
                durationJitterPercent = preferences[KEY_HUMANIZER_DURATION_JITTER_PCT]
                    ?: defaultHumanizerProfile.durationJitterPercent,
                pauseJitterPercent = preferences[KEY_HUMANIZER_PAUSE_JITTER_PCT]
                    ?: defaultHumanizerProfile.pauseJitterPercent,
                bezierEnabled = preferences[KEY_HUMANIZER_BEZIER_ENABLED]
                    ?: defaultHumanizerProfile.bezierEnabled,
                bezierCurvatureRatio = preferences[KEY_HUMANIZER_BEZIER_CURVATURE]
                    ?: defaultHumanizerProfile.bezierCurvatureRatio,
            ),
            touchGracePauseSettings = TouchGracePauseSettings(
                enabled = preferences[KEY_TOUCH_GRACE_PAUSE_ENABLED] ?: defaultTouchGracePauseSettings.enabled,
                pauseDurationMs = preferences[KEY_TOUCH_GRACE_PAUSE_DURATION_MS]
                    ?: defaultTouchGracePauseSettings.pauseDurationMs,
            ),
            freezeWatchdogSettings = FreezeWatchdogSettings(
                enabled = preferences[KEY_WATCHDOG_ENABLED] ?: defaultFreezeWatchdogSettings.enabled,
                timeoutSeconds = preferences[KEY_WATCHDOG_TIMEOUT_SEC] ?: defaultFreezeWatchdogSettings.timeoutSeconds,
                recoveryGroupId = preferences[KEY_WATCHDOG_RECOVERY_GROUP_ID]
                    ?: defaultFreezeWatchdogSettings.recoveryGroupId,
                pauseOnFreeze = preferences[KEY_WATCHDOG_PAUSE_ON_FREEZE]
                    ?: defaultFreezeWatchdogSettings.pauseOnFreeze,
            ),
            stepConfirmSettings = StepConfirmSettings(
                enabled = preferences[KEY_STEP_CONFIRM_ENABLED] ?: defaultStepConfirmSettings.enabled,
                maxWaitMs = preferences[KEY_STEP_CONFIRM_MAX_WAIT_MS] ?: defaultStepConfirmSettings.maxWaitMs,
            ),
            safetyGuardSettings = SafetyGuardSettings(
                enabled = preferences[KEY_SAFETY_GUARD_ENABLED] ?: defaultSafetyGuardSettings.enabled,
                watchedCounterName = preferences[KEY_SAFETY_GUARD_COUNTER_NAME]
                    ?: defaultSafetyGuardSettings.watchedCounterName,
                maxCounterValue = preferences[KEY_SAFETY_GUARD_MAX_VALUE]
                    ?: defaultSafetyGuardSettings.maxCounterValue,
                stopOnCap = preferences[KEY_SAFETY_GUARD_STOP_ON_CAP] ?: defaultSafetyGuardSettings.stopOnCap,
            ),
            miniHudPinnedCounterName = preferences[KEY_MINI_HUD_PINNED_COUNTER] ?: "",
            pinnedScenarioKeys = preferences[KEY_PINNED_SCENARIO_KEYS]?.toSet() ?: emptySet(),
            scenarioTags = decodeScenarioTags(encodedTags),
        )
    }

    internal suspend fun applySnapshot(snapshot: SettingsSnapshot) {
        val trimmedPinnedCounter = snapshot.miniHudPinnedCounterName.trim()
        val normalizedPinnedKeys = snapshot.pinnedScenarioKeys
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val normalizedTags = LinkedHashMap<String, List<String>>()
        snapshot.scenarioTags.forEach { (rawKey, rawTags) ->
            val key = rawKey.trim()
            val tags = normalizeScenarioTags(rawTags)
            if (key.isNotEmpty() && tags.isNotEmpty()) {
                normalizedTags[key] = tags
            }
        }

        dataStore.edit { preferences ->
            preferences[KEY_IS_LEGACY_ACTION_UI] = snapshot.isLegacyActionUiEnabled
            preferences[KEY_IS_LEGACY_NOTIFICATION_UI] = snapshot.isLegacyNotificationUiEnabled
            preferences[KEY_FORCE_ENTIRE_SCREEN] = snapshot.isEntireScreenCaptureForced
            preferences[KEY_IS_FILTER_SCENARIO_UI_ENABLED] = snapshot.isFilterScenarioUiEnabled
            preferences[KEY_INPUT_BLOCK_WORKAROUND] = snapshot.isInputBlockWorkaroundEnabled
            preferences[KEY_SHOW_ON_LOCKSCREEN] = snapshot.showOnLockScreen
            preferences[KEY_IS_AUTO_ACCESSIBILITY_ENABLED] = snapshot.isAutoAccessibilityEnabled
            preferences[KEY_IS_AUTO_GRANT_WIRELESS_BACKUP_ENABLED] = snapshot.isAutoGrantWirelessBackupEnabled
            preferences[KEY_IS_VOLUME_KEY_TOGGLE_ENABLED] = snapshot.isVolumeKeyToggleEnabled
            preferences[KEY_ADAPTIVE_FPS_ENABLED] = snapshot.isAdaptiveFpsEnabled

            preferences[KEY_HUMANIZER_ENABLED] = snapshot.humanizerProfile.enabled
            preferences[KEY_HUMANIZER_POS_OFFSET_PX] = snapshot.humanizerProfile.positionOffsetPx
            preferences[KEY_HUMANIZER_DURATION_JITTER_PCT] = snapshot.humanizerProfile.durationJitterPercent
            preferences[KEY_HUMANIZER_PAUSE_JITTER_PCT] = snapshot.humanizerProfile.pauseJitterPercent
            preferences[KEY_HUMANIZER_BEZIER_ENABLED] = snapshot.humanizerProfile.bezierEnabled
            preferences[KEY_HUMANIZER_BEZIER_CURVATURE] = snapshot.humanizerProfile.bezierCurvatureRatio

            preferences[KEY_TOUCH_GRACE_PAUSE_ENABLED] = snapshot.touchGracePauseSettings.enabled
            preferences[KEY_TOUCH_GRACE_PAUSE_DURATION_MS] = snapshot.touchGracePauseSettings.pauseDurationMs

            preferences[KEY_WATCHDOG_ENABLED] = snapshot.freezeWatchdogSettings.enabled
            preferences[KEY_WATCHDOG_TIMEOUT_SEC] = snapshot.freezeWatchdogSettings.timeoutSeconds
            preferences[KEY_WATCHDOG_RECOVERY_GROUP_ID] = snapshot.freezeWatchdogSettings.recoveryGroupId
            preferences[KEY_WATCHDOG_PAUSE_ON_FREEZE] = snapshot.freezeWatchdogSettings.pauseOnFreeze

            preferences[KEY_STEP_CONFIRM_ENABLED] = snapshot.stepConfirmSettings.enabled
            preferences[KEY_STEP_CONFIRM_MAX_WAIT_MS] = snapshot.stepConfirmSettings.maxWaitMs

            preferences[KEY_SAFETY_GUARD_ENABLED] = snapshot.safetyGuardSettings.enabled
            preferences[KEY_SAFETY_GUARD_COUNTER_NAME] = snapshot.safetyGuardSettings.watchedCounterName.trim()
            preferences[KEY_SAFETY_GUARD_MAX_VALUE] = snapshot.safetyGuardSettings.maxCounterValue
            preferences[KEY_SAFETY_GUARD_STOP_ON_CAP] = snapshot.safetyGuardSettings.stopOnCap

            if (trimmedPinnedCounter.isEmpty()) preferences.remove(KEY_MINI_HUD_PINNED_COUNTER)
            else preferences[KEY_MINI_HUD_PINNED_COUNTER] = trimmedPinnedCounter

            if (normalizedPinnedKeys.isEmpty()) preferences.remove(KEY_PINNED_SCENARIO_KEYS)
            else preferences[KEY_PINNED_SCENARIO_KEYS] = normalizedPinnedKeys

            if (normalizedTags.isEmpty()) preferences.remove(KEY_SCENARIO_TAGS)
            else preferences[KEY_SCENARIO_TAGS] = encodeScenarioTags(normalizedTags)
        }
    }
}