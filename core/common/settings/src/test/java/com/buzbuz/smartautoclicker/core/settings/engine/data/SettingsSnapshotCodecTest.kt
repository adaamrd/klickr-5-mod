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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSnapshotCodecTest {

    @Test
    fun `encode and decode round-trips all fields with formatVersion 1`() {
        val snapshot = SettingsSnapshot(
            formatVersion = SettingsSnapshotCodec.CURRENT_FORMAT_VERSION,
            isLegacyActionUiEnabled = true,
            isLegacyNotificationUiEnabled = true,
            isEntireScreenCaptureForced = true,
            isFilterScenarioUiEnabled = false,
            isInputBlockWorkaroundEnabled = true,
            showOnLockScreen = true,
            isAutoAccessibilityEnabled = true,
            isAutoGrantWirelessBackupEnabled = true,
            isVolumeKeyToggleEnabled = true,
            isAdaptiveFpsEnabled = false,
            humanizerProfile = HumanizerProfile(
                enabled = true,
                positionOffsetPx = 18,
                durationJitterPercent = 25,
                pauseJitterPercent = 30,
                bezierEnabled = false,
                bezierCurvatureRatio = 0.2f,
            ),
            touchGracePauseSettings = TouchGracePauseSettings(enabled = true, pauseDurationMs = 5_000L),
            freezeWatchdogSettings = FreezeWatchdogSettings(
                enabled = true,
                timeoutSeconds = 120,
                recoveryGroupId = 42L,
                pauseOnFreeze = false,
            ),
            stepConfirmSettings = StepConfirmSettings(enabled = true, maxWaitMs = 4_500L),
            safetyGuardSettings = SafetyGuardSettings(
                enabled = true,
                watchedCounterName = "coins_spent",
                maxCounterValue = 1_500.5,
                stopOnCap = false,
            ),
            miniHudPinnedCounterName = "coins_spent",
            pinnedScenarioKeys = setOf("smart/3", "dumb/8"),
            scenarioTags = mapOf(
                "smart/3" to listOf("efootball", "farm"),
                "dumb/8" to listOf("daily"),
            ),
        )

        val encoded = SettingsSnapshotCodec.encode(snapshot)
        val root = Json.parseToJsonElement(encoded).jsonObject
        assertEquals(1, root.getValue("formatVersion").jsonPrimitive.int)
        assertFalse(root.containsKey("proGraceReminderDismissedAt"))
        assertFalse(root.containsKey("lastBackupTimestampMs"))
        assertFalse(root.containsKey("lastBackupSizeBytes"))
        assertFalse(root.containsKey("counterCheckpoints"))

        val decoded = SettingsSnapshotCodec.decode(encoded).getOrThrow()
        assertEquals(snapshot, decoded)
    }

    @Test
    fun `decode ignores unknown keys and fills missing fields with defaults`() {
        val raw = """
            {
                "formatVersion": 1,
                "futureFlag": true,
                "nestedUnknown": { "a": 1 },
                "isVolumeKeyToggleEnabled": true,
                "miniHudPinnedCounterName": "  wins  ",
                "pinnedScenarioKeys": [" smart/1 ", "", "   ", "dumb/2"],
                "scenarioTags": {
                    " smart/1 ": ["  efootball ", "efootball", "", "auto"],
                    "   ": ["ignored"]
                }
            }
        """.trimIndent()

        val decoded = SettingsSnapshotCodec.decode(raw, defaultForceEntireScreen = true).getOrThrow()
        assertTrue(decoded.isVolumeKeyToggleEnabled)
        assertTrue(decoded.isEntireScreenCaptureForced)
        assertTrue(decoded.isFilterScenarioUiEnabled)
        assertTrue(decoded.isAdaptiveFpsEnabled)
        assertFalse(decoded.isLegacyActionUiEnabled)
        assertEquals("wins", decoded.miniHudPinnedCounterName)
        assertEquals(setOf("smart/1", "dumb/2"), decoded.pinnedScenarioKeys)
        assertEquals(mapOf("smart/1" to listOf("efootball", "auto")), decoded.scenarioTags)
    }

    @Test
    fun `decode rejects blank malformed non-object and invalid formatVersion inputs`() {
        val invalidInputs = listOf(
            "",
            "   \n  ",
            "{not valid json",
            "[1, 2, 3]",
            "\"hello\"",
            """{"formatVersion": 2}""",
            """{"formatVersion": 0}""",
            """{"formatVersion": "1"}""",
            """{"formatVersion": 1.5}""",
            """{"formatVersion": 1.0}""",
            """{"formatVersion": null}""",
            """{"formatVersion": true}""",
        )

        invalidInputs.forEach { input ->
            assertTrue("Expected failure for input: <$input>", SettingsSnapshotCodec.decode(input).isFailure)
        }
    }

    @Test
    fun `decode clamps out-of-range numeric fields and sanitizes non-finite overflow`() {
        val raw = """
            {
                "formatVersion": 1,
                "humanizerProfile": {
                    "enabled": true,
                    "positionOffsetPx": 500,
                    "durationJitterPercent": -10,
                    "pauseJitterPercent": 250,
                    "bezierEnabled": true,
                    "bezierCurvatureRatio": 2.5
                },
                "touchGracePauseSettings": {
                    "enabled": true,
                    "pauseDurationMs": 10
                },
                "freezeWatchdogSettings": {
                    "enabled": true,
                    "timeoutSeconds": 9999,
                    "recoveryGroupId": -50,
                    "pauseOnFreeze": true
                },
                "stepConfirmSettings": {
                    "enabled": true,
                    "maxWaitMs": 999999
                },
                "safetyGuardSettings": {
                    "enabled": true,
                    "watchedCounterName": "  coins  ",
                    "maxCounterValue": -42.0,
                    "stopOnCap": true
                }
            }
        """.trimIndent()

        val clamped = SettingsSnapshotCodec.decode(raw).getOrThrow()
        assertEquals(100, clamped.humanizerProfile.positionOffsetPx)
        assertEquals(0, clamped.humanizerProfile.durationJitterPercent)
        assertEquals(100, clamped.humanizerProfile.pauseJitterPercent)
        assertEquals(0.5f, clamped.humanizerProfile.bezierCurvatureRatio, 0f)
        assertEquals(100L, clamped.touchGracePauseSettings.pauseDurationMs)
        assertEquals(600, clamped.freezeWatchdogSettings.timeoutSeconds)
        assertEquals(-1L, clamped.freezeWatchdogSettings.recoveryGroupId)
        assertEquals(60_000L, clamped.stepConfirmSettings.maxWaitMs)
        assertEquals("coins", clamped.safetyGuardSettings.watchedCounterName)
        assertEquals(0.0, clamped.safetyGuardSettings.maxCounterValue, 0.0)

        val overflowRaw = """
            {
                "formatVersion": 1,
                "humanizerProfile": { "bezierCurvatureRatio": 1e39 },
                "safetyGuardSettings": { "maxCounterValue": 1e309 }
            }
        """.trimIndent()
        val overflowDecoded = SettingsSnapshotCodec.decode(overflowRaw).getOrThrow()
        assertEquals(
            SettingsDataSource.defaultHumanizerProfile.bezierCurvatureRatio,
            overflowDecoded.humanizerProfile.bezierCurvatureRatio,
            0f,
        )
        assertEquals(
            SettingsDataSource.defaultSafetyGuardSettings.maxCounterValue,
            overflowDecoded.safetyGuardSettings.maxCounterValue,
            0.0,
        )
    }

    @Test
    fun `encode sanitizes NaN and Infinity to defaults`() {
        val snapshot = SettingsSnapshot(
            humanizerProfile = HumanizerProfile(bezierCurvatureRatio = Float.NaN),
            safetyGuardSettings = SafetyGuardSettings(maxCounterValue = Double.POSITIVE_INFINITY),
        )

        val encoded = SettingsSnapshotCodec.encode(snapshot)
        val decoded = SettingsSnapshotCodec.decode(encoded).getOrThrow()
        assertEquals(
            SettingsDataSource.defaultHumanizerProfile.bezierCurvatureRatio,
            decoded.humanizerProfile.bezierCurvatureRatio,
            0f,
        )
        assertEquals(
            SettingsDataSource.defaultSafetyGuardSettings.maxCounterValue,
            decoded.safetyGuardSettings.maxCounterValue,
            0.0,
        )
    }
}
