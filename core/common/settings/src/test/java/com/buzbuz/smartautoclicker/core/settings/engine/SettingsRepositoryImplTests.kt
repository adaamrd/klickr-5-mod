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
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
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
    private val autoGrantWirelessBackupEnabledFlow = MutableStateFlow(false)
    private val volumeKeyToggleEnabledFlow = MutableStateFlow(false)
    private val adaptiveFpsEnabledFlow = MutableStateFlow(true)
    private val humanizerProfileFlow = MutableStateFlow(HumanizerProfile())
    private val touchGracePauseSettingsFlow = MutableStateFlow(TouchGracePauseSettings())
    private val freezeWatchdogSettingsFlow = MutableStateFlow(FreezeWatchdogSettings())
    private val stepConfirmSettingsFlow = MutableStateFlow(StepConfirmSettings())
    private val safetyGuardSettingsFlow = MutableStateFlow(SafetyGuardSettings())
    private val menuCollapsedFlow = MutableStateFlow(false)
    private val miniHudPinnedCounterNameFlow = MutableStateFlow("")
    private val pinnedScenarioKeysFlow = MutableStateFlow<Set<String>>(emptySet())
    private val scenarioTagsFlow = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    private val lastBackupTimestampMsFlow = MutableStateFlow(0L)
    private val lastBackupSizeBytesFlow = MutableStateFlow(0L)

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
        every { mockDataSource.isAutoGrantWirelessBackupEnabled() } returns autoGrantWirelessBackupEnabledFlow
        every { mockDataSource.isVolumeKeyToggleEnabled() } returns volumeKeyToggleEnabledFlow
        every { mockDataSource.isAdaptiveFpsEnabled() } returns adaptiveFpsEnabledFlow
        every { mockDataSource.humanizerProfile() } returns humanizerProfileFlow
        every { mockDataSource.touchGracePauseSettings() } returns touchGracePauseSettingsFlow
        every { mockDataSource.freezeWatchdogSettings() } returns freezeWatchdogSettingsFlow
        every { mockDataSource.stepConfirmSettings() } returns stepConfirmSettingsFlow
        every { mockDataSource.safetyGuardSettings() } returns safetyGuardSettingsFlow
        every { mockDataSource.isMenuCollapsed() } returns menuCollapsedFlow
        every { mockDataSource.miniHudPinnedCounterName() } returns miniHudPinnedCounterNameFlow
        every { mockDataSource.pinnedScenarioKeys() } returns pinnedScenarioKeysFlow
        every { mockDataSource.scenarioTags() } returns scenarioTagsFlow
        every { mockDataSource.lastBackupTimestampMs() } returns lastBackupTimestampMsFlow
        every { mockDataSource.lastBackupSizeBytes() } returns lastBackupSizeBytesFlow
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
    fun `isAutoGrantWirelessBackupEnabled defaults to false reflects updates and toggles`() = runTest {
        assertFalse(repository.isAutoGrantWirelessBackupEnabled())

        autoGrantWirelessBackupEnabledFlow.value = true
        assertTrue(repository.isAutoGrantWirelessBackupEnabled())
        assertTrue(repository.isAutoGrantWirelessBackupEnabledFlow.first())

        repository.toggleAutoGrantWirelessBackup()
        coVerify(exactly = 1) { mockDataSource.toggleAutoGrantWirelessBackup() }
    }

    @Test
    fun `awaitAutoAccessibilityEnabled waits for real dataSource emission instead of StateFlow default`() = runTest {
        val coldFlow = MutableSharedFlow<Boolean>(replay = 0)
        every { mockDataSource.isAutoAccessibilityEnabled() } returns coldFlow
        val coldRepository = SettingsRepositoryImpl(
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            dataSource = mockDataSource,
            scenarioSortSettingsDatasource = mockSortDataSource,
        )

        val deferred = async { coldRepository.awaitAutoAccessibilityEnabled() }
        testScheduler.runCurrent()
        assertFalse(deferred.isCompleted)
        assertFalse(coldRepository.isAutoAccessibilityEnabled())

        coldFlow.emit(true)
        assertTrue(deferred.await())
    }

    @Test
    fun `awaitAutoGrantWirelessBackupEnabled waits for real dataSource emission instead of StateFlow default`() =
        runTest {
            val coldFlow = MutableSharedFlow<Boolean>(replay = 0)
            every { mockDataSource.isAutoGrantWirelessBackupEnabled() } returns coldFlow
            val coldRepository = SettingsRepositoryImpl(
                ioDispatcher = UnconfinedTestDispatcher(testScheduler),
                dataSource = mockDataSource,
                scenarioSortSettingsDatasource = mockSortDataSource,
            )

            val deferred = async { coldRepository.awaitAutoGrantWirelessBackupEnabled() }
            testScheduler.runCurrent()
            assertFalse(deferred.isCompleted)
            assertFalse(coldRepository.isAutoGrantWirelessBackupEnabled())

            coldFlow.emit(true)
            assertTrue(deferred.await())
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

    @Test
    fun `mini hud settings reflect updates and delegate setters`() = runTest {
        assertFalse(repository.isMenuCollapsed())
        assertEquals("", repository.getMiniHudPinnedCounterName())

        menuCollapsedFlow.value = true
        miniHudPinnedCounterNameFlow.value = "wins"

        assertTrue(repository.isMenuCollapsed())
        assertTrue(repository.isMenuCollapsedFlow.first())
        assertEquals("wins", repository.getMiniHudPinnedCounterName())
        assertEquals("wins", repository.miniHudPinnedCounterNameFlow.first())

        repository.toggleMenuCollapsed()
        repository.setMenuCollapsed(false)
        repository.setMiniHudPinnedCounterName("coins")

        coVerify(exactly = 1) { mockDataSource.toggleMenuCollapsed() }
        coVerify(exactly = 1) { mockDataSource.setMenuCollapsed(false) }
        coVerify(exactly = 1) { mockDataSource.setMiniHudPinnedCounterName("coins") }
    }

    @Test
    fun `scenario pins tags and backup metadata reflect updates and delegate`() = runTest {
        val pins = setOf("smart/1", "dumb/1")
        val tags = mapOf("smart/1" to listOf("efootball", "auto"))

        pinnedScenarioKeysFlow.value = pins
        scenarioTagsFlow.value = tags
        lastBackupTimestampMsFlow.value = 123_456L
        lastBackupSizeBytesFlow.value = 8_192L

        assertEquals(pins, repository.pinnedScenarioKeysFlow.first())
        assertEquals(tags, repository.scenarioTagsFlow.first())
        assertEquals(123_456L, repository.lastBackupTimestampMsFlow.first())
        assertEquals(8_192L, repository.lastBackupSizeBytesFlow.first())

        repository.toggleScenarioPinned("smart/1")
        repository.setScenarioTags("smart/1", listOf("ranked"))
        repository.recordBackupCompleted(timestampMs = 999L, sizeBytes = 4_096L)

        coVerify(exactly = 1) { mockDataSource.toggleScenarioPinned("smart/1") }
        coVerify(exactly = 1) { mockDataSource.setScenarioTags("smart/1", listOf("ranked")) }
        coVerify(exactly = 1) { mockDataSource.recordBackupCompleted(999L, 4_096L) }
    }

    @Test
    fun `isVolumeKeyToggleEnabled defaults to false reflects updates and toggles`() = runTest {
        assertFalse(repository.isVolumeKeyToggleEnabled())

        volumeKeyToggleEnabledFlow.value = true
        assertTrue(repository.isVolumeKeyToggleEnabled())
        assertTrue(repository.isVolumeKeyToggleEnabledFlow.first())

        repository.toggleVolumeKeyToggle()
        coVerify(exactly = 1) { mockDataSource.toggleVolumeKeyToggle() }
    }

    @Test
    fun `exportSettingsJson encodes snapshot read from dataSource`() = runTest {
        val snapshot = com.buzbuz.smartautoclicker.core.settings.domain.model.SettingsSnapshot(
            isVolumeKeyToggleEnabled = true,
            miniHudPinnedCounterName = "wins",
        )
        coEvery { mockDataSource.readSnapshot() } returns snapshot

        val json = repository.exportSettingsJson()
        val decoded = com.buzbuz.smartautoclicker.core.settings.engine.data.SettingsSnapshotCodec
            .decode(json)
            .getOrThrow()

        assertEquals(snapshot, decoded)
        coVerify(exactly = 1) { mockDataSource.readSnapshot() }
    }

    @Test
    fun `importSettingsJson rejects invalid json without calling applySnapshot`() = runTest {
        val result = repository.importSettingsJson("""{"formatVersion": 99}""")

        assertTrue(result.isFailure)
        coVerify(exactly = 0) { mockDataSource.applySnapshot(any()) }
    }

    @Test
    fun `importSettingsJson decodes valid json and applies snapshot`() = runTest {
        val snapshot = com.buzbuz.smartautoclicker.core.settings.domain.model.SettingsSnapshot(
            isVolumeKeyToggleEnabled = true,
            isAdaptiveFpsEnabled = false,
            pinnedScenarioKeys = setOf("smart/5"),
        )
        val raw = com.buzbuz.smartautoclicker.core.settings.engine.data.SettingsSnapshotCodec.encode(snapshot)

        val result = repository.importSettingsJson(raw)

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { mockDataSource.applySnapshot(snapshot) }
    }
}
