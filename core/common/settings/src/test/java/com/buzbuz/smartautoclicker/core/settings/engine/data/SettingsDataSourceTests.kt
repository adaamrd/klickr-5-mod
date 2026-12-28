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
        every { mockDataSource.isAdaptiveFpsEnabled() } returns emptyFlow()
        every { mockDataSource.humanizerProfile() } returns emptyFlow()
        every { mockDataSource.touchGracePauseSettings() } returns emptyFlow()
        every { mockDataSource.freezeWatchdogSettings() } returns emptyFlow()
        every { mockDataSource.stepConfirmSettings() } returns emptyFlow()
        every { mockDataSource.safetyGuardSettings() } returns emptyFlow()
        return mockDataSource
    }
}
