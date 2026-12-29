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

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4

import com.buzbuz.smartautoclicker.core.base.workarounds.isImpactedByInputBlock
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings
import com.buzbuz.smartautoclicker.core.settings.engine.SettingsRepositoryImpl

import io.mockk.every
import io.mockk.mockk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class SettingsDataSourceTests {

    private lateinit var context: Context
    private lateinit var dataSource: SettingsDataSource

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dataSource = SettingsDataSource(context, Dispatchers.IO)
    }

    @After
    fun tearDown() {
        File(context.filesDir, "datastore").deleteRecursively()
    }

    @Test
    fun showOnLockScreen_defaultValue() = runTest {
        assertFalse(dataSource.showOnLockScreen().first())
    }

    @Test
    fun toggleShowOnLockScreen_notImpactedByInputBlock() = runTest {
        assertFalse(isImpactedByInputBlock())

        dataSource.toggleShowOnLockScreen()

        assertTrue(dataSource.showOnLockScreen().first())
    }

    @Test
    fun toggleShowOnLockScreen_twice() = runTest {
        dataSource.toggleShowOnLockScreen()
        dataSource.toggleShowOnLockScreen()

        assertFalse(dataSource.showOnLockScreen().first())
    }

    @Test
    fun autoAccessibility_defaultFalse() = runTest {
        assertFalse(dataSource.isAutoAccessibilityEnabled().first())
    }

    @Test
    fun toggleAutoAccessibility_twice() = runTest {
        dataSource.toggleAutoAccessibility()
        assertTrue(dataSource.isAutoAccessibilityEnabled().first())

        dataSource.toggleAutoAccessibility()
        assertFalse(dataSource.isAutoAccessibilityEnabled().first())
    }

    @Test
    fun autoGrantWirelessBackup_defaultFalseAndToggleTwice() = runTest {
        assertFalse(dataSource.isAutoGrantWirelessBackupEnabled().first())

        dataSource.toggleAutoGrantWirelessBackup()
        assertTrue(dataSource.isAutoGrantWirelessBackupEnabled().first())

        dataSource.toggleAutoGrantWirelessBackup()
        assertFalse(dataSource.isAutoGrantWirelessBackupEnabled().first())
    }

    @Test
    fun forceEntireScreen_defaultFalseOnApi29() = runTest {
        assertFalse(dataSource.isEntireScreenCaptureForced().first())
    }

    @Test
    fun toggleForceEntireScreen_onApi29() = runTest {
        dataSource.toggleForceEntireScreenCapture()

        assertTrue(dataSource.isEntireScreenCaptureForced().first())
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    fun forceEntireScreen_defaultTrueOnApi35() = runTest {
        assertTrue(dataSource.isEntireScreenCaptureForced().first())
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    fun toggleForceEntireScreen_fromDefaultTrueOnApi35() = runTest {
        dataSource.toggleForceEntireScreenCapture()

        assertFalse(dataSource.isEntireScreenCaptureForced().first())
    }

    @Test
    fun adaptiveFps_defaultTrueAndToggleTwice() = runTest {
        assertTrue(dataSource.isAdaptiveFpsEnabled().first())

        dataSource.toggleAdaptiveFps()
        assertFalse(dataSource.isAdaptiveFpsEnabled().first())

        dataSource.toggleAdaptiveFps()
        assertTrue(dataSource.isAdaptiveFpsEnabled().first())
    }

    @Test
    fun humanizerProfile_defaultAndRoundTrip() = runTest {
        assertEquals(HumanizerProfile(), dataSource.humanizerProfile().first())

        val updated = HumanizerProfile(
            enabled = true,
            positionOffsetPx = 24,
            durationJitterPercent = 30,
            pauseJitterPercent = 10,
            bezierEnabled = false,
            bezierCurvatureRatio = 0.12f,
        )
        dataSource.setHumanizerProfile(updated)

        assertEquals(updated, dataSource.humanizerProfile().first())
    }

    @Test
    fun touchGracePauseSettings_defaultAndRoundTrip() = runTest {
        assertEquals(TouchGracePauseSettings(), dataSource.touchGracePauseSettings().first())

        val updated = TouchGracePauseSettings(enabled = true, pauseDurationMs = 4_200L)
        dataSource.setTouchGracePauseSettings(updated)

        assertEquals(updated, dataSource.touchGracePauseSettings().first())
    }

    @Test
    fun freezeWatchdogSettings_defaultAndRoundTrip() = runTest {
        assertEquals(FreezeWatchdogSettings(), dataSource.freezeWatchdogSettings().first())

        val updated = FreezeWatchdogSettings(
            enabled = true,
            timeoutSeconds = 90,
            recoveryGroupId = 7L,
            pauseOnFreeze = false,
        )
        dataSource.setFreezeWatchdogSettings(updated)

        assertEquals(updated, dataSource.freezeWatchdogSettings().first())
    }

    @Test
    fun stepConfirmSettings_defaultAndRoundTrip() = runTest {
        assertEquals(StepConfirmSettings(), dataSource.stepConfirmSettings().first())

        val updated = StepConfirmSettings(enabled = true, maxWaitMs = 5_500L)
        dataSource.setStepConfirmSettings(updated)

        assertEquals(updated, dataSource.stepConfirmSettings().first())
    }

    @Test
    fun safetyGuardSettings_defaultAndRoundTrip() = runTest {
        assertEquals(SafetyGuardSettings(), dataSource.safetyGuardSettings().first())

        val updated = SafetyGuardSettings(
            enabled = true,
            watchedCounterName = "coins_spent",
            maxCounterValue = 1500.5,
            stopOnCap = false,
        )
        dataSource.setSafetyGuardSettings(updated)

        assertEquals(updated, dataSource.safetyGuardSettings().first())
    }

    @Test
    fun persistentCounterNames_roundTripAndEmptyClears() = runTest {
        assertTrue(dataSource.getPersistentCounterNames(scenarioId = 42L).isEmpty())

        val names = setOf("wins", "coin spent=total", "line\ntwo")
        dataSource.setPersistentCounterNames(scenarioId = 42L, names = names)
        assertEquals(names, dataSource.getPersistentCounterNames(scenarioId = 42L))
        assertTrue(dataSource.getPersistentCounterNames(scenarioId = 99L).isEmpty())

        dataSource.setPersistentCounterNames(scenarioId = 42L, names = emptySet())
        assertTrue(dataSource.getPersistentCounterNames(scenarioId = 42L).isEmpty())
    }

    @Test
    fun counterCheckpoints_roundTripSpecialCharsAndClear() = runTest {
        assertTrue(dataSource.getCounterCheckpoints(scenarioId = 12L).isEmpty())

        val values = linkedMapOf(
            "coin=spent" to 1250.5,
            "line1\nline2" to -3.25,
            "space + pct% ✓" to 0.0,
        )
        dataSource.saveCounterCheckpoints(scenarioId = 12L, values = values)
        assertEquals(values, dataSource.getCounterCheckpoints(scenarioId = 12L))
        assertTrue(dataSource.getCounterCheckpoints(scenarioId = 13L).isEmpty())

        // Saving an empty map removes stored checkpoints.
        dataSource.saveCounterCheckpoints(scenarioId = 12L, values = emptyMap())
        assertTrue(dataSource.getCounterCheckpoints(scenarioId = 12L).isEmpty())

        dataSource.saveCounterCheckpoints(scenarioId = 12L, values = mapOf("matches" to 9.0))
        dataSource.clearCounterCheckpoints(scenarioId = 12L)
        assertTrue(dataSource.getCounterCheckpoints(scenarioId = 12L).isEmpty())
    }

    @Test
    fun decodeCounterCheckpoints_skipsMalformedLines() {
        val raw = listOf(
            "",
            "valid=10.5",
            "missingSeparator",
            "=12.0",
            "badNumber=abc",
            "nanValue=NaN",
            "infValue=Infinity",
            "%ZZ=1.0",
            "extra=1=2",
            "key%3Dwith%0Aspecial=42.0",
        ).joinToString(separator = "\n")

        assertEquals(
            mapOf(
                "valid" to 10.5,
                "key=with\nspecial" to 42.0,
            ),
            SettingsDataSource.decodeCounterCheckpoints(raw),
        )
    }

    @Test
    fun menuCollapsed_defaultFalseToggleAndSet() = runTest {
        assertFalse(dataSource.isMenuCollapsed().first())

        dataSource.toggleMenuCollapsed()
        assertTrue(dataSource.isMenuCollapsed().first())

        dataSource.toggleMenuCollapsed()
        assertFalse(dataSource.isMenuCollapsed().first())

        dataSource.setMenuCollapsed(true)
        assertTrue(dataSource.isMenuCollapsed().first())

        dataSource.setMenuCollapsed(false)
        assertFalse(dataSource.isMenuCollapsed().first())
    }

    @Test
    fun miniHudPinnedCounter_defaultEmptyRoundTripAndClear() = runTest {
        assertEquals("", dataSource.miniHudPinnedCounterName().first())

        dataSource.setMiniHudPinnedCounterName("coins_spent")
        assertEquals("coins_spent", dataSource.miniHudPinnedCounterName().first())

        dataSource.setMiniHudPinnedCounterName("   ")
        assertEquals("", dataSource.miniHudPinnedCounterName().first())
    }

    @Test
    fun pinnedScenarioKeys_keyedSeparatelyAndToggleOff() = runTest {
        assertTrue(dataSource.pinnedScenarioKeys().first().isEmpty())

        dataSource.toggleScenarioPinned("smart/7")
        dataSource.toggleScenarioPinned("dumb/7")
        dataSource.toggleScenarioPinned("   ")
        assertEquals(setOf("smart/7", "dumb/7"), dataSource.pinnedScenarioKeys().first())

        dataSource.toggleScenarioPinned("smart/7")
        assertEquals(setOf("dumb/7"), dataSource.pinnedScenarioKeys().first())

        dataSource.toggleScenarioPinned("dumb/7")
        assertTrue(dataSource.pinnedScenarioKeys().first().isEmpty())
    }

    @Test
    fun scenarioTags_roundTripSpecialCharsNormalizeAndClear() = runTest {
        assertTrue(dataSource.scenarioTags().first().isEmpty())

        dataSource.setScenarioTags(
            scenarioKey = "smart/7",
            tags = listOf("  efootball  ", "", "   ", "coin=guard,v1", "efootball", "line1\nline2 + 100% ✓"),
        )
        dataSource.setScenarioTags(
            scenarioKey = "dumb/7",
            tags = listOf("daily"),
        )
        assertEquals(
            mapOf(
                "smart/7" to listOf("efootball", "coin=guard,v1", "line1\nline2 + 100% ✓"),
                "dumb/7" to listOf("daily"),
            ),
            dataSource.scenarioTags().first(),
        )

        // Blank/empty list removes only that key.
        dataSource.setScenarioTags(scenarioKey = "smart/7", tags = listOf(" ", ""))
        assertEquals(mapOf("dumb/7" to listOf("daily")), dataSource.scenarioTags().first())

        dataSource.setScenarioTags(scenarioKey = "dumb/7", tags = emptyList())
        assertTrue(dataSource.scenarioTags().first().isEmpty())
    }

    @Test
    fun decodeScenarioTags_skipsMalformedLines() {
        val raw = listOf(
            "",
            "missingSeparator",
            "=orphan",
            "smart%2F1=efootball,farm",
            "smart%2F2=",
            "badKey%ZZ=tag",
            "smart%2F3=bad%ZZ",
            "extra=a=b",
            "smart%2F4=a%2Cb%3Dc%0Ad,a%2Cb%3Dc%0Ad,%20",
            "%20=blankKey",
        ).joinToString(separator = "\n")

        assertEquals(
            mapOf(
                "smart/1" to listOf("efootball", "farm"),
                "smart/4" to listOf("a,b=c\nd"),
            ),
            SettingsDataSource.decodeScenarioTags(raw),
        )
    }

    @Test
    fun backupMetadata_defaultsZeroRoundTripAndClampsNegatives() = runTest {
        assertEquals(0L, dataSource.lastBackupTimestampMs().first())
        assertEquals(0L, dataSource.lastBackupSizeBytes().first())

        dataSource.recordBackupCompleted(timestampMs = 1_700_000_000_000L, sizeBytes = 42_000L)
        assertEquals(1_700_000_000_000L, dataSource.lastBackupTimestampMs().first())
        assertEquals(42_000L, dataSource.lastBackupSizeBytes().first())

        dataSource.recordBackupCompleted(timestampMs = -10L, sizeBytes = -5L)
        assertEquals(0L, dataSource.lastBackupTimestampMs().first())
        assertEquals(0L, dataSource.lastBackupSizeBytes().first())
    }

    @Test
    fun volumeKeyToggle_defaultFalseToggleAndSet() = runTest {
        assertFalse(dataSource.isVolumeKeyToggleEnabled().first())

        dataSource.toggleVolumeKeyToggle()
        assertTrue(dataSource.isVolumeKeyToggleEnabled().first())

        dataSource.toggleVolumeKeyToggle()
        assertFalse(dataSource.isVolumeKeyToggleEnabled().first())

        dataSource.setVolumeKeyToggleEnabled(true)
        assertTrue(dataSource.isVolumeKeyToggleEnabled().first())

        dataSource.setVolumeKeyToggleEnabled(false)
        assertFalse(dataSource.isVolumeKeyToggleEnabled().first())
    }

    @Test
    fun snapshot_roundTripPreservesExcludedMetadata() = runTest {
        dataSource.recordBackupCompleted(timestampMs = 999_000L, sizeBytes = 2048L)
        dataSource.setProGraceReminderDismissedAt(555_000L)
        dataSource.saveCounterCheckpoints(scenarioId = 1L, values = mapOf("coins" to 42.0))

        val custom = com.buzbuz.smartautoclicker.core.settings.domain.model.SettingsSnapshot(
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
                positionOffsetPx = 22,
                durationJitterPercent = 28,
                pauseJitterPercent = 35,
                bezierEnabled = true,
                bezierCurvatureRatio = 0.25f,
            ),
            touchGracePauseSettings = TouchGracePauseSettings(enabled = true, pauseDurationMs = 4_000L),
            freezeWatchdogSettings = FreezeWatchdogSettings(
                enabled = true,
                timeoutSeconds = 120,
                recoveryGroupId = 9L,
                pauseOnFreeze = false,
            ),
            stepConfirmSettings = StepConfirmSettings(enabled = true, maxWaitMs = 5_000L),
            safetyGuardSettings = SafetyGuardSettings(
                enabled = true,
                watchedCounterName = "coins",
                maxCounterValue = 250.0,
                stopOnCap = false,
            ),
            miniHudPinnedCounterName = "coins",
            pinnedScenarioKeys = setOf("smart/1", "dumb/2"),
            scenarioTags = mapOf("smart/1" to listOf("efootball", "farm")),
        )

        dataSource.applySnapshot(custom)
        assertEquals(custom, dataSource.readSnapshot())

        // Excluded keys must remain untouched by applySnapshot.
        assertEquals(999_000L, dataSource.lastBackupTimestampMs().first())
        assertEquals(2048L, dataSource.lastBackupSizeBytes().first())
        assertEquals(555_000L, dataSource.proGraceReminderDismissedAt().first())
        assertEquals(mapOf("coins" to 42.0), dataSource.getCounterCheckpoints(scenarioId = 1L))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])
    fun repositoryInitialForceEntireScreen_isTrueOnApi35() {
        val mockDataSource = createEmptyFlowMockDataSource()
        val mockSortDataSource: ScenarioSortSettingsDataSource = mockk()
        every { mockSortDataSource.getSortConfig() } returns emptyFlow()

        val repository = SettingsRepositoryImpl(
            ioDispatcher = UnconfinedTestDispatcher(),
            dataSource = mockDataSource,
            scenarioSortSettingsDatasource = mockSortDataSource,
        )

        assertTrue(repository.isEntireScreenCaptureForced())
        assertTrue(repository.isAdaptiveFpsEnabled())
    }

    private fun createEmptyFlowMockDataSource(): SettingsDataSource {
        val mockDataSource: SettingsDataSource = mockk(relaxed = true)
        every { mockDataSource.isLegacyActionUiEnabled() } returns emptyFlow()
        every { mockDataSource.isLegacyNotificationUiEnabled() } returns emptyFlow()
        every { mockDataSource.isEntireScreenCaptureForced() } returns emptyFlow()
        every { mockDataSource.isFilterScenarioUiEnabled() } returns emptyFlow()
        every { mockDataSource.isInputBlockWorkaroundEnabled() } returns emptyFlow()
        every { mockDataSource.showOnLockScreen() } returns emptyFlow()
        every { mockDataSource.isAutoAccessibilityEnabled() } returns emptyFlow()
        every { mockDataSource.isAutoGrantWirelessBackupEnabled() } returns emptyFlow()
        every { mockDataSource.isVolumeKeyToggleEnabled() } returns emptyFlow()
        every { mockDataSource.isAdaptiveFpsEnabled() } returns emptyFlow()
        every { mockDataSource.humanizerProfile() } returns emptyFlow()
        every { mockDataSource.touchGracePauseSettings() } returns emptyFlow()
        every { mockDataSource.freezeWatchdogSettings() } returns emptyFlow()
        every { mockDataSource.stepConfirmSettings() } returns emptyFlow()
        every { mockDataSource.safetyGuardSettings() } returns emptyFlow()
        every { mockDataSource.isMenuCollapsed() } returns emptyFlow()
        every { mockDataSource.miniHudPinnedCounterName() } returns emptyFlow()
        every { mockDataSource.pinnedScenarioKeys() } returns emptyFlow()
        every { mockDataSource.scenarioTags() } returns emptyFlow()
        every { mockDataSource.lastBackupTimestampMs() } returns emptyFlow()
        every { mockDataSource.lastBackupSizeBytes() } returns emptyFlow()
        return mockDataSource
    }
}
