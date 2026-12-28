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

import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings
import com.buzbuz.smartautoclicker.core.settings.engine.data.ScenarioSortSettingsDataSource
import com.buzbuz.smartautoclicker.core.settings.engine.data.SettingsDataSource

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsRepositoryImplTests {

    private val forceEntireScreenFlow = MutableStateFlow(false)
    private val showOnLockScreenFlow = MutableStateFlow(false)
    private val inputBlockWorkaroundFlow = MutableStateFlow(false)
    private val autoAccessibilityEnabledFlow = MutableStateFlow(false)
    private val adaptiveFpsEnabledFlow = MutableStateFlow(true)
    private val humanizerProfileFlow = MutableStateFlow(HumanizerProfile())
    private val touchGracePauseSettingsFlow = MutableStateFlow(TouchGracePauseSettings())
    private val freezeWatchdogSettingsFlow = MutableStateFlow(FreezeWatchdogSettings())
    private val stepConfirmSettingsFlow = MutableStateFlow(StepConfirmSettings())
    private val safetyGuardSettingsFlow = MutableStateFlow(SafetyGuardSettings())

    private val mockDataSource: SettingsDataSource = mockk(relaxed = true)
    private val mockSortDataSource: ScenarioSortSettingsDataSource = mockk()

    private lateinit var repository: SettingsRepositoryImpl

    @Before
    fun setUp() {
        every { mockDataSource.isLegacyActionUiEnabled() } returns MutableStateFlow(false)
        every { mockDataSource.isLegacyNotificationUiEnabled() } returns MutableStateFlow(false)
        every { mockDataSource.isEntireScreenCaptureForced() } returns forceEntireScreenFlow
        every { mockDataSource.isFilterScenarioUiEnabled() } returns MutableStateFlow(false)
        every { mockDataSource.isInputBlockWorkaroundEnabled() } returns inputBlockWorkaroundFlow
        every { mockDataSource.showOnLockScreen() } returns showOnLockScreenFlow
        every { mockDataSource.isAutoAccessibilityEnabled() } returns autoAccessibilityEnabledFlow
        every { mockDataSource.isAdaptiveFpsEnabled() } returns adaptiveFpsEnabledFlow
        every { mockDataSource.humanizerProfile() } returns humanizerProfileFlow
        every { mockDataSource.touchGracePauseSettings() } returns touchGracePauseSettingsFlow
        every { mockDataSource.freezeWatchdogSettings() } returns freezeWatchdogSettingsFlow
        every { mockDataSource.stepConfirmSettings() } returns stepConfirmSettingsFlow
        every { mockDataSource.safetyGuardSettings() } returns safetyGuardSettingsFlow
        every { mockSortDataSource.getSortConfig() } returns emptyFlow()

        repository = SettingsRepositoryImpl(
            ioDispatcher = UnconfinedTestDispatcher(),
            dataSource = mockDataSource,
            scenarioSortSettingsDatasource = mockSortDataSource,
        )
    }

    @Test
    fun `showOnLockScreen defaults to false`() {
        assertFalse(repository.showOnLockScreen())
    }

    @Test
    fun `showOnLockScreen reflects data source value`() {
        showOnLockScreenFlow.value = true

        assertTrue(repository.showOnLockScreen())
    }

    @Test
    fun `showOnLockScreenFlow reflects data source value`() = runTest {
        showOnLockScreenFlow.value = true

        assertTrue(repository.showOnLockScreenFlow.first())
    }

    @Test
    fun `showOnLockScreen is independent from input block workaround`() {
        inputBlockWorkaroundFlow.value = true

        assertFalse(repository.showOnLockScreen())
    }

    @Test
    fun `toggleShowOnLockScreenFlow toggles data source`() {
        repository.toggleShowOnLockScreenFlow()

        coVerify(exactly = 1) { mockDataSource.toggleShowOnLockScreen() }
        coVerify(exactly = 0) { mockDataSource.toggleInputBlockWorkaround() }
    }

    @Test
    fun `isEntireScreenCaptureForced reflects data source value`() {
        forceEntireScreenFlow.value = true

        assertTrue(repository.isEntireScreenCaptureForced())
    }

    @Test
    fun `isEntireScreenCaptureForcedFlow reflects data source value`() = runTest {
        forceEntireScreenFlow.value = true

        assertTrue(repository.isEntireScreenCaptureForcedFlow.first())
    }

    @Test
    fun `toggleForceEntireScreenCapture toggles data source`() {
        repository.toggleForceEntireScreenCapture()

        coVerify(exactly = 1) { mockDataSource.toggleForceEntireScreenCapture() }
    }

    @Test
    fun `isAutoAccessibilityEnabled defaults to false`() {
        assertFalse(repository.isAutoAccessibilityEnabled())
    }

    @Test
    fun `isAutoAccessibilityEnabled reflects data source value`() {
        autoAccessibilityEnabledFlow.value = true

        assertTrue(repository.isAutoAccessibilityEnabled())
    }

    @Test
    fun `isAutoAccessibilityEnabledFlow reflects data source value`() = runTest {
        autoAccessibilityEnabledFlow.value = true

        assertTrue(repository.isAutoAccessibilityEnabledFlow.first())
    }

    @Test
    fun `toggleAutoAccessibility toggles data source`() {
        repository.toggleAutoAccessibility()

        coVerify(exactly = 1) { mockDataSource.toggleAutoAccessibility() }
    }

    @Test
    fun `isAdaptiveFpsEnabled defaults to true and reflects updates`() = runTest {
        assertTrue(repository.isAdaptiveFpsEnabled())

        adaptiveFpsEnabledFlow.value = false
        assertFalse(repository.isAdaptiveFpsEnabled())
        assertFalse(repository.isAdaptiveFpsEnabledFlow.first())

        repository.toggleAdaptiveFps()
        coVerify(exactly = 1) { mockDataSource.toggleAdaptiveFps() }
    }

    @Test
    fun `humanizerProfile reflects updates and delegates setter`() = runTest {
        val profile = HumanizerProfile(enabled = true, positionOffsetPx = 20)
        humanizerProfileFlow.value = profile

        assertEquals(profile, repository.getHumanizerProfile())
        assertEquals(profile, repository.humanizerProfileFlow.first())

        repository.setHumanizerProfile(profile)
        coVerify(exactly = 1) { mockDataSource.setHumanizerProfile(profile) }
    }

    @Test
    fun `reliability settings reflect updates and delegate setters`() = runTest {
        val touchGrace = TouchGracePauseSettings(enabled = true, pauseDurationMs = 3_000L)
        val watchdog = FreezeWatchdogSettings(enabled = true, timeoutSeconds = 60, recoveryGroupId = 5L)
        val stepConfirm = StepConfirmSettings(enabled = true, maxWaitMs = 4_000L)
        val safetyGuard = SafetyGuardSettings(enabled = true, watchedCounterName = "coins", maxCounterValue = 500.0)

        touchGracePauseSettingsFlow.value = touchGrace
        freezeWatchdogSettingsFlow.value = watchdog
        stepConfirmSettingsFlow.value = stepConfirm
        safetyGuardSettingsFlow.value = safetyGuard

        assertEquals(touchGrace, repository.getTouchGracePauseSettings())
        assertEquals(touchGrace, repository.touchGracePauseSettingsFlow.first())
        assertEquals(watchdog, repository.getFreezeWatchdogSettings())
        assertEquals(watchdog, repository.freezeWatchdogSettingsFlow.first())
        assertEquals(stepConfirm, repository.getStepConfirmSettings())
        assertEquals(stepConfirm, repository.stepConfirmSettingsFlow.first())
        assertEquals(safetyGuard, repository.getSafetyGuardSettings())
        assertEquals(safetyGuard, repository.safetyGuardSettingsFlow.first())

        repository.setTouchGracePauseSettings(touchGrace)
        repository.setFreezeWatchdogSettings(watchdog)
        repository.setStepConfirmSettings(stepConfirm)
        repository.setSafetyGuardSettings(safetyGuard)

        coVerify(exactly = 1) { mockDataSource.setTouchGracePauseSettings(touchGrace) }
        coVerify(exactly = 1) { mockDataSource.setFreezeWatchdogSettings(watchdog) }
        coVerify(exactly = 1) { mockDataSource.setStepConfirmSettings(stepConfirm) }
        coVerify(exactly = 1) { mockDataSource.setSafetyGuardSettings(safetyGuard) }
    }

    @Test
    fun `persistent counter operations delegate to data source`() = runTest {
        val names = setOf("wins", "spent")
        val values = mapOf("wins" to 3.0, "spent" to 120.5)
        coEvery { mockDataSource.getPersistentCounterNames(7L) } returns names
        coEvery { mockDataSource.getCounterCheckpoints(7L) } returns values

        assertEquals(names, repository.getPersistentCounterNames(7L))
        repository.setPersistentCounterNames(7L, names)
        assertEquals(values, repository.getCounterCheckpoints(7L))
        repository.saveCounterCheckpoints(7L, values)
        repository.clearCounterCheckpoints(7L)

        coVerify(exactly = 1) { mockDataSource.setPersistentCounterNames(7L, names) }
        coVerify(exactly = 1) { mockDataSource.saveCounterCheckpoints(7L, values) }
        coVerify(exactly = 1) { mockDataSource.clearCounterCheckpoints(7L) }
    }
}
