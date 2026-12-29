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

import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.SettingsSnapshot
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Reflection-free JSON codec for [SettingsSnapshot].
 *
 * Uses [buildJsonObject] and [Json.parseToJsonElement] directly so R8 shrinking stays safe
 * without requiring the kotlinx.serialization compiler plugin.
 */
internal object SettingsSnapshotCodec {

    const val CURRENT_FORMAT_VERSION = 1

    private const val MIN_PERCENT_OR_OFFSET = 0
    private const val MAX_PERCENT_OR_OFFSET = 100
    private const val MIN_BEZIER_CURVATURE = 0f
    private const val MAX_BEZIER_CURVATURE = 0.5f
    private const val MIN_PAUSE_DURATION_MS = 100L
    private const val MAX_PAUSE_DURATION_MS = 60_000L
    private const val MIN_WATCHDOG_TIMEOUT_SEC = 5
    private const val MAX_WATCHDOG_TIMEOUT_SEC = 600
    private const val MIN_RECOVERY_GROUP_ID = -1L
    private const val MAX_RECOVERY_GROUP_ID = 999_999_999L
    private const val MIN_STEP_CONFIRM_WAIT_MS = 100L
    private const val MAX_STEP_CONFIRM_WAIT_MS = 60_000L
    private const val MIN_SAFETY_GUARD_VALUE = 0.0

    private val prettyJson = Json { prettyPrint = true }

    fun encode(snapshot: SettingsSnapshot): String {
        val defaultHumanizer = SettingsDataSource.defaultHumanizerProfile
        val defaultSafetyGuard = SettingsDataSource.defaultSafetyGuardSettings
        val safeCurvature = if (snapshot.humanizerProfile.bezierCurvatureRatio.isFinite()) {
            snapshot.humanizerProfile.bezierCurvatureRatio
        } else {
            defaultHumanizer.bezierCurvatureRatio
        }
        val safeMaxCounterValue = if (snapshot.safetyGuardSettings.maxCounterValue.isFinite()) {
            snapshot.safetyGuardSettings.maxCounterValue
        } else {
            defaultSafetyGuard.maxCounterValue
        }

        val jsonObject = buildJsonObject {
            put(KEY_FORMAT_VERSION, CURRENT_FORMAT_VERSION)
            put(KEY_LEGACY_ACTION_UI, snapshot.isLegacyActionUiEnabled)
            put(KEY_LEGACY_NOTIFICATION_UI, snapshot.isLegacyNotificationUiEnabled)
            put(KEY_ENTIRE_SCREEN_CAPTURE_FORCED, snapshot.isEntireScreenCaptureForced)
            put(KEY_FILTER_SCENARIO_UI, snapshot.isFilterScenarioUiEnabled)
            put(KEY_INPUT_BLOCK_WORKAROUND, snapshot.isInputBlockWorkaroundEnabled)
            put(KEY_SHOW_ON_LOCK_SCREEN, snapshot.showOnLockScreen)
            put(KEY_AUTO_ACCESSIBILITY, snapshot.isAutoAccessibilityEnabled)
            put(KEY_AUTO_GRANT_WIRELESS_BACKUP, snapshot.isAutoGrantWirelessBackupEnabled)
            put(KEY_VOLUME_KEY_TOGGLE, snapshot.isVolumeKeyToggleEnabled)
            put(KEY_ADAPTIVE_FPS, snapshot.isAdaptiveFpsEnabled)
            put(
                KEY_HUMANIZER_PROFILE,
                buildJsonObject {
                    put(KEY_ENABLED, snapshot.humanizerProfile.enabled)
                    put(KEY_POSITION_OFFSET_PX, snapshot.humanizerProfile.positionOffsetPx)
                    put(KEY_DURATION_JITTER_PERCENT, snapshot.humanizerProfile.durationJitterPercent)
                    put(KEY_PAUSE_JITTER_PERCENT, snapshot.humanizerProfile.pauseJitterPercent)
                    put(KEY_BEZIER_ENABLED, snapshot.humanizerProfile.bezierEnabled)
                    put(KEY_BEZIER_CURVATURE_RATIO, safeCurvature)
                },
            )
            put(
                KEY_TOUCH_GRACE_PAUSE,
                buildJsonObject {
                    put(KEY_ENABLED, snapshot.touchGracePauseSettings.enabled)
                    put(KEY_PAUSE_DURATION_MS, snapshot.touchGracePauseSettings.pauseDurationMs)
                },
            )
            put(
                KEY_FREEZE_WATCHDOG,
                buildJsonObject {
                    put(KEY_ENABLED, snapshot.freezeWatchdogSettings.enabled)
                    put(KEY_TIMEOUT_SECONDS, snapshot.freezeWatchdogSettings.timeoutSeconds)
                    put(KEY_RECOVERY_GROUP_ID, snapshot.freezeWatchdogSettings.recoveryGroupId)
                    put(KEY_PAUSE_ON_FREEZE, snapshot.freezeWatchdogSettings.pauseOnFreeze)
                },
            )
            put(
                KEY_STEP_CONFIRM,
                buildJsonObject {
                    put(KEY_ENABLED, snapshot.stepConfirmSettings.enabled)
                    put(KEY_MAX_WAIT_MS, snapshot.stepConfirmSettings.maxWaitMs)
                },
            )
            put(
                KEY_SAFETY_GUARD,
                buildJsonObject {
                    put(KEY_ENABLED, snapshot.safetyGuardSettings.enabled)
                    put(KEY_WATCHED_COUNTER_NAME, snapshot.safetyGuardSettings.watchedCounterName.trim())
                    put(KEY_MAX_COUNTER_VALUE, safeMaxCounterValue)
                    put(KEY_STOP_ON_CAP, snapshot.safetyGuardSettings.stopOnCap)
                },
            )
            put(KEY_MINI_HUD_PINNED_COUNTER_NAME, snapshot.miniHudPinnedCounterName.trim())
            put(
                KEY_PINNED_SCENARIO_KEYS,
                buildJsonArray {
                    snapshot.pinnedScenarioKeys
                        .asSequence()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .forEach { add(it) }
                },
            )
            put(
                KEY_SCENARIO_TAGS,
                buildJsonObject {
                    snapshot.scenarioTags.forEach { (rawKey, rawTags) ->
                        val key = rawKey.trim()
                        val normalized = SettingsDataSource.normalizeScenarioTags(rawTags)
                        if (key.isNotEmpty() && normalized.isNotEmpty()) {
                            put(
                                key,
                                buildJsonArray {
                                    normalized.forEach { add(it) }
                                },
                            )
                        }
                    }
                },
            )
        }

        return prettyJson.encodeToString(JsonObject.serializer(), jsonObject)
    }

    fun decode(
        rawJson: String,
        defaultForceEntireScreen: Boolean = false,
    ): Result<SettingsSnapshot> {
        if (rawJson.isBlank()) {
            return Result.failure(IllegalArgumentException("Settings JSON is blank."))
        }

        val rootElement = try {
            Json.parseToJsonElement(rawJson)
        } catch (ex: SerializationException) {
            return Result.failure(IllegalArgumentException("Malformed settings JSON.", ex))
        } catch (ex: IllegalArgumentException) {
            return Result.failure(IllegalArgumentException("Malformed settings JSON.", ex))
        }

        val root = rootElement as? JsonObject
            ?: return Result.failure(IllegalArgumentException("Settings JSON root must be an object."))

        val formatVersion = parseFormatVersion(root)
            .getOrElse { return Result.failure(it) }

        val defaultHumanizer = SettingsDataSource.defaultHumanizerProfile
        val defaultTouchGrace = SettingsDataSource.defaultTouchGracePauseSettings
        val defaultWatchdog = SettingsDataSource.defaultFreezeWatchdogSettings
        val defaultStepConfirm = SettingsDataSource.defaultStepConfirmSettings
        val defaultSafetyGuard = SettingsDataSource.defaultSafetyGuardSettings

        val humanizerObj = root[KEY_HUMANIZER_PROFILE] as? JsonObject
        val humanizerProfile = HumanizerProfile(
            enabled = humanizerObj?.booleanOrDefault(KEY_ENABLED, defaultHumanizer.enabled)
                ?: defaultHumanizer.enabled,
            positionOffsetPx = (humanizerObj?.intOrDefault(KEY_POSITION_OFFSET_PX, defaultHumanizer.positionOffsetPx)
                ?: defaultHumanizer.positionOffsetPx)
                .coerceIn(MIN_PERCENT_OR_OFFSET, MAX_PERCENT_OR_OFFSET),
            durationJitterPercent = (humanizerObj?.intOrDefault(
                KEY_DURATION_JITTER_PERCENT,
                defaultHumanizer.durationJitterPercent,
            ) ?: defaultHumanizer.durationJitterPercent)
                .coerceIn(MIN_PERCENT_OR_OFFSET, MAX_PERCENT_OR_OFFSET),
            pauseJitterPercent = (humanizerObj?.intOrDefault(
                KEY_PAUSE_JITTER_PERCENT,
                defaultHumanizer.pauseJitterPercent,
            ) ?: defaultHumanizer.pauseJitterPercent)
                .coerceIn(MIN_PERCENT_OR_OFFSET, MAX_PERCENT_OR_OFFSET),
            bezierEnabled = humanizerObj?.booleanOrDefault(KEY_BEZIER_ENABLED, defaultHumanizer.bezierEnabled)
                ?: defaultHumanizer.bezierEnabled,
            bezierCurvatureRatio = (humanizerObj?.floatOrDefault(
                KEY_BEZIER_CURVATURE_RATIO,
                defaultHumanizer.bezierCurvatureRatio,
            ) ?: defaultHumanizer.bezierCurvatureRatio)
                .coerceIn(MIN_BEZIER_CURVATURE, MAX_BEZIER_CURVATURE),
        )

        val touchGraceObj = root[KEY_TOUCH_GRACE_PAUSE] as? JsonObject
        val touchGracePauseSettings = TouchGracePauseSettings(
            enabled = touchGraceObj?.booleanOrDefault(KEY_ENABLED, defaultTouchGrace.enabled)
                ?: defaultTouchGrace.enabled,
            pauseDurationMs = (touchGraceObj?.longOrDefault(KEY_PAUSE_DURATION_MS, defaultTouchGrace.pauseDurationMs)
                ?: defaultTouchGrace.pauseDurationMs)
                .coerceIn(MIN_PAUSE_DURATION_MS, MAX_PAUSE_DURATION_MS),
        )

        val watchdogObj = root[KEY_FREEZE_WATCHDOG] as? JsonObject
        val freezeWatchdogSettings = FreezeWatchdogSettings(
            enabled = watchdogObj?.booleanOrDefault(KEY_ENABLED, defaultWatchdog.enabled)
                ?: defaultWatchdog.enabled,
            timeoutSeconds = (watchdogObj?.intOrDefault(KEY_TIMEOUT_SECONDS, defaultWatchdog.timeoutSeconds)
                ?: defaultWatchdog.timeoutSeconds)
                .coerceIn(MIN_WATCHDOG_TIMEOUT_SEC, MAX_WATCHDOG_TIMEOUT_SEC),
            recoveryGroupId = (watchdogObj?.longOrDefault(KEY_RECOVERY_GROUP_ID, defaultWatchdog.recoveryGroupId)
                ?: defaultWatchdog.recoveryGroupId)
                .coerceIn(MIN_RECOVERY_GROUP_ID, MAX_RECOVERY_GROUP_ID),
            pauseOnFreeze = watchdogObj?.booleanOrDefault(KEY_PAUSE_ON_FREEZE, defaultWatchdog.pauseOnFreeze)
                ?: defaultWatchdog.pauseOnFreeze,
        )

        val stepConfirmObj = root[KEY_STEP_CONFIRM] as? JsonObject
        val stepConfirmSettings = StepConfirmSettings(
            enabled = stepConfirmObj?.booleanOrDefault(KEY_ENABLED, defaultStepConfirm.enabled)
                ?: defaultStepConfirm.enabled,
            maxWaitMs = (stepConfirmObj?.longOrDefault(KEY_MAX_WAIT_MS, defaultStepConfirm.maxWaitMs)
                ?: defaultStepConfirm.maxWaitMs)
                .coerceIn(MIN_STEP_CONFIRM_WAIT_MS, MAX_STEP_CONFIRM_WAIT_MS),
        )

        val safetyGuardObj = root[KEY_SAFETY_GUARD] as? JsonObject
        val safetyGuardSettings = SafetyGuardSettings(
            enabled = safetyGuardObj?.booleanOrDefault(KEY_ENABLED, defaultSafetyGuard.enabled)
                ?: defaultSafetyGuard.enabled,
            watchedCounterName = (safetyGuardObj?.stringOrDefault(
                KEY_WATCHED_COUNTER_NAME,
                defaultSafetyGuard.watchedCounterName,
            ) ?: defaultSafetyGuard.watchedCounterName).trim(),
            maxCounterValue = (safetyGuardObj?.doubleOrDefault(
                KEY_MAX_COUNTER_VALUE,
                defaultSafetyGuard.maxCounterValue,
            ) ?: defaultSafetyGuard.maxCounterValue)
                .coerceAtLeast(MIN_SAFETY_GUARD_VALUE),
            stopOnCap = safetyGuardObj?.booleanOrDefault(KEY_STOP_ON_CAP, defaultSafetyGuard.stopOnCap)
                ?: defaultSafetyGuard.stopOnCap,
        )

        val pinnedKeys = (root[KEY_PINNED_SCENARIO_KEYS] as? JsonArray)
            ?.asSequence()
            ?.mapNotNull { element ->
                val primitive = element as? JsonPrimitive ?: return@mapNotNull null
                if (!primitive.isString) return@mapNotNull null
                primitive.content.trim().takeIf { it.isNotEmpty() }
            }
            ?.toSet()
            ?: emptySet()

        val scenarioTags = decodeScenarioTagsMap(root[KEY_SCENARIO_TAGS] as? JsonObject)

        return Result.success(
            SettingsSnapshot(
                formatVersion = formatVersion,
                isLegacyActionUiEnabled = root.booleanOrDefault(KEY_LEGACY_ACTION_UI, false),
                isLegacyNotificationUiEnabled = root.booleanOrDefault(KEY_LEGACY_NOTIFICATION_UI, false),
                isEntireScreenCaptureForced = root.booleanOrDefault(
                    KEY_ENTIRE_SCREEN_CAPTURE_FORCED,
                    defaultForceEntireScreen,
                ),
                isFilterScenarioUiEnabled = root.booleanOrDefault(KEY_FILTER_SCENARIO_UI, true),
                isInputBlockWorkaroundEnabled = root.booleanOrDefault(KEY_INPUT_BLOCK_WORKAROUND, false),
                showOnLockScreen = root.booleanOrDefault(KEY_SHOW_ON_LOCK_SCREEN, false),
                isAutoAccessibilityEnabled = root.booleanOrDefault(KEY_AUTO_ACCESSIBILITY, false),
                isAutoGrantWirelessBackupEnabled = root.booleanOrDefault(KEY_AUTO_GRANT_WIRELESS_BACKUP, false),
                isVolumeKeyToggleEnabled = root.booleanOrDefault(KEY_VOLUME_KEY_TOGGLE, false),
                isAdaptiveFpsEnabled = root.booleanOrDefault(KEY_ADAPTIVE_FPS, true),
                humanizerProfile = humanizerProfile,
                touchGracePauseSettings = touchGracePauseSettings,
                freezeWatchdogSettings = freezeWatchdogSettings,
                stepConfirmSettings = stepConfirmSettings,
                safetyGuardSettings = safetyGuardSettings,
                miniHudPinnedCounterName = root.stringOrDefault(KEY_MINI_HUD_PINNED_COUNTER_NAME, "").trim(),
                pinnedScenarioKeys = pinnedKeys,
                scenarioTags = scenarioTags,
            )
        )
    }

    private fun parseFormatVersion(root: JsonObject): Result<Int> {
        if (!root.containsKey(KEY_FORMAT_VERSION)) {
            return Result.success(CURRENT_FORMAT_VERSION)
        }
        val primitive = root[KEY_FORMAT_VERSION] as? JsonPrimitive
            ?: return Result.failure(IllegalArgumentException("Invalid formatVersion: expected integer."))
        if (primitive.isString) {
            return Result.failure(IllegalArgumentException("Invalid formatVersion: expected integer."))
        }
        val version = primitive.content.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid formatVersion: expected integer."))
        if (version != CURRENT_FORMAT_VERSION) {
            return Result.failure(IllegalArgumentException("Unsupported settings formatVersion: $version."))
        }
        return Result.success(version)
    }

    private fun decodeScenarioTagsMap(obj: JsonObject?): Map<String, List<String>> {
        if (obj == null) return emptyMap()
        val result = LinkedHashMap<String, List<String>>()
        obj.forEach { (rawKey, element) ->
            val key = rawKey.trim()
            if (key.isEmpty()) return@forEach
            val array = element as? JsonArray ?: return@forEach
            val rawTags = array.mapNotNull { item ->
                val primitive = item as? JsonPrimitive ?: return@mapNotNull null
                if (!primitive.isString) return@mapNotNull null
                primitive.content
            }
            val normalized = SettingsDataSource.normalizeScenarioTags(rawTags)
            if (normalized.isNotEmpty()) {
                result[key] = normalized
            }
        }
        return result
    }

    private fun JsonObject.booleanOrDefault(key: String, default: Boolean): Boolean {
        val primitive = this[key] as? JsonPrimitive ?: return default
        if (primitive.isString) return default
        return primitive.booleanOrNull ?: default
    }

    private fun JsonObject.intOrDefault(key: String, default: Int): Int {
        val primitive = this[key] as? JsonPrimitive ?: return default
        if (primitive.isString) return default
        return primitive.content.toIntOrNull() ?: default
    }

    private fun JsonObject.longOrDefault(key: String, default: Long): Long {
        val primitive = this[key] as? JsonPrimitive ?: return default
        if (primitive.isString) return default
        return primitive.content.toLongOrNull() ?: default
    }

    private fun JsonObject.floatOrDefault(key: String, default: Float): Float {
        val primitive = this[key] as? JsonPrimitive ?: return default
        if (primitive.isString) return default
        val parsed = primitive.content.toFloatOrNull() ?: return default
        return if (parsed.isFinite()) parsed else default
    }

    private fun JsonObject.doubleOrDefault(key: String, default: Double): Double {
        val primitive = this[key] as? JsonPrimitive ?: return default
        if (primitive.isString) return default
        val parsed = primitive.content.toDoubleOrNull() ?: return default
        return if (parsed.isFinite()) parsed else default
    }

    private fun JsonObject.stringOrDefault(key: String, default: String): String {
        val primitive = this[key] as? JsonPrimitive ?: return default
        return if (primitive.isString) primitive.content else default
    }

    private const val KEY_FORMAT_VERSION = "formatVersion"
    private const val KEY_LEGACY_ACTION_UI = "isLegacyActionUiEnabled"
    private const val KEY_LEGACY_NOTIFICATION_UI = "isLegacyNotificationUiEnabled"
    private const val KEY_ENTIRE_SCREEN_CAPTURE_FORCED = "isEntireScreenCaptureForced"
    private const val KEY_FILTER_SCENARIO_UI = "isFilterScenarioUiEnabled"
    private const val KEY_INPUT_BLOCK_WORKAROUND = "isInputBlockWorkaroundEnabled"
    private const val KEY_SHOW_ON_LOCK_SCREEN = "showOnLockScreen"
    private const val KEY_AUTO_ACCESSIBILITY = "isAutoAccessibilityEnabled"
    private const val KEY_AUTO_GRANT_WIRELESS_BACKUP = "isAutoGrantWirelessBackupEnabled"
    private const val KEY_VOLUME_KEY_TOGGLE = "isVolumeKeyToggleEnabled"
    private const val KEY_ADAPTIVE_FPS = "isAdaptiveFpsEnabled"
    private const val KEY_HUMANIZER_PROFILE = "humanizerProfile"
    private const val KEY_TOUCH_GRACE_PAUSE = "touchGracePauseSettings"
    private const val KEY_FREEZE_WATCHDOG = "freezeWatchdogSettings"
    private const val KEY_STEP_CONFIRM = "stepConfirmSettings"
    private const val KEY_SAFETY_GUARD = "safetyGuardSettings"
    private const val KEY_MINI_HUD_PINNED_COUNTER_NAME = "miniHudPinnedCounterName"
    private const val KEY_PINNED_SCENARIO_KEYS = "pinnedScenarioKeys"
    private const val KEY_SCENARIO_TAGS = "scenarioTags"

    private const val KEY_ENABLED = "enabled"
    private const val KEY_POSITION_OFFSET_PX = "positionOffsetPx"
    private const val KEY_DURATION_JITTER_PERCENT = "durationJitterPercent"
    private const val KEY_PAUSE_JITTER_PERCENT = "pauseJitterPercent"
    private const val KEY_BEZIER_ENABLED = "bezierEnabled"
    private const val KEY_BEZIER_CURVATURE_RATIO = "bezierCurvatureRatio"
    private const val KEY_PAUSE_DURATION_MS = "pauseDurationMs"
    private const val KEY_TIMEOUT_SECONDS = "timeoutSeconds"
    private const val KEY_RECOVERY_GROUP_ID = "recoveryGroupId"
    private const val KEY_PAUSE_ON_FREEZE = "pauseOnFreeze"
    private const val KEY_MAX_WAIT_MS = "maxWaitMs"
    private const val KEY_WATCHED_COUNTER_NAME = "watchedCounterName"
    private const val KEY_MAX_COUNTER_VALUE = "maxCounterValue"
    private const val KEY_STOP_ON_CAP = "stopOnCap"
}
