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
package com.buzbuz.smartautoclicker.scenarios.viewmodel

import android.app.Activity
import android.content.Intent

import com.buzbuz.smartautoclicker.core.common.accessibility.domain.LocalAccessibilityService
import com.buzbuz.smartautoclicker.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnableResult
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnabler
import com.buzbuz.smartautoclicker.core.common.permissions.domain.HYPEROS_SECURITY_GUIDANCE
import com.buzbuz.smartautoclicker.core.common.permissions.domain.usecase.RequestServicePermissionsUseCase
import com.buzbuz.smartautoclicker.core.common.quality.domain.QualityRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.IRevenueRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.UserConsentState
import com.buzbuz.smartautoclicker.core.common.tutorial.domain.TutorialRepository
import com.buzbuz.smartautoclicker.core.domain.model.scenario.Scenario
import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbScenario
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScenarioViewModelTest {

    private val userConsentStateFlow = MutableStateFlow(UserConsentState.UNKNOWN)
    private val wirelessStateFlow = MutableStateFlow<WirelessPairingState>(WirelessPairingState.Idle)
    private var fakeNowMs: Long = 100_000L

    private val mockRevenueRepository: IRevenueRepository = mockk(relaxed = true)
    private val mockQualityRepository: QualityRepository = mockk(relaxed = true)
    private val mockRequestServicePermissions: RequestServicePermissionsUseCase = mockk(relaxed = true)
    private val mockSettingsRepository: SettingsRepository = mockk()
    private val mockLocalService: LocalAccessibilityService = mockk(relaxed = true)
    private val mockServiceConnection: LocalAccessibilityServiceConnection = mockk()
    private val mockStartScenario: StartScenarioUseCase = mockk()
    private val mockTutorialRepository: TutorialRepository = mockk()
    private val mockAutoAccessibilityEnabler: AutoAccessibilityEnabler = mockk(relaxed = true)
    private val mockShizukuGranter: ShizukuPrivilegeGranter = mockk()
    private val mockWirelessGranter: WirelessAdbPrivilegeGranter = mockk()

    private lateinit var viewModel: ScenarioViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        fakeNowMs = 100_000L
        wirelessStateFlow.value = WirelessPairingState.Idle

        every { mockRevenueRepository.userConsentState } returns userConsentStateFlow
        every { mockServiceConnection.getLocalService() } returns mockLocalService
        every { mockServiceConnection.isServiceStarted() } returns false
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns false
        coEvery { mockSettingsRepository.awaitAutoGrantWirelessBackupEnabled() } returns false
        every { mockTutorialRepository.isTutorialStarted() } returns false
        every { mockShizukuGranter.refreshStatus() } returns ShizukuStatus.NOT_RUNNING
        every { mockShizukuGranter.hasPermission() } returns false
        every { mockWirelessGranter.state } returns wirelessStateFlow
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns
            AutoAccessibilityEnableResult.AlreadyEnabled
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true, cooldownMs = 0L) } returns
            AutoAccessibilityEnableResult.AlreadyEnabled

        viewModel = ScenarioViewModel(
            revenueRepository = mockRevenueRepository,
            qualityRepository = mockQualityRepository,
            requestServicePermissions = mockRequestServicePermissions,
            settingsRepository = mockSettingsRepository,
            serviceConnection = mockServiceConnection,
            startScenario = mockStartScenario,
            tutorialRepository = mockTutorialRepository,
            autoAccessibilityEnabler = mockAutoAccessibilityEnabler,
            shizukuGranter = mockShizukuGranter,
            wirelessGranter = mockWirelessGranter,
        )
        viewModel.monotonicClockMs = { fakeNowMs }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `userConsentState follows the revenue repository`() {
        assertEquals(UserConsentState.UNKNOWN, viewModel.userConsentState.value)

        userConsentStateFlow.value = UserConsentState.CAN_REQUEST_ADS

        assertEquals(UserConsentState.CAN_REQUEST_ADS, viewModel.userConsentState.value)
    }

    @Test
    fun `isEntireScreenCaptureForced reads the settings`() {
        every { mockSettingsRepository.isEntireScreenCaptureForced() } returns true

        assertTrue(viewModel.isEntireScreenCaptureForced())
    }

    @Test
    fun `requestUserConsentIfNeeded refreshes the purchases and starts the consent flow`() {
        val activity: Activity = mockk()

        viewModel.requestUserConsentIfNeeded(activity)

        verify(exactly = 1) { mockRevenueRepository.refreshPurchases() }
        verify(exactly = 1) { mockRevenueRepository.startUserConsentRequestUiFlowIfNeeded(activity) }
    }

    @Test
    fun `refreshPurchaseState refreshes the purchases`() {
        viewModel.refreshPurchaseState()

        verify(exactly = 1) { mockRevenueRepository.refreshPurchases() }
    }

    @Test
    fun `loadDumbScenario starts the scenario with the use case`() {
        val scenario: DumbScenario = mockk()
        every { mockStartScenario.startDumbScenario(scenario) } returns true

        assertTrue(viewModel.loadDumbScenario(scenario))
    }

    @Test
    fun `loadSmartScenario reports the failure of the use case`() {
        val scenario: Scenario = mockk()
        val data: Intent = mockk()
        every { mockStartScenario.startSmartScenario(RESULT_CODE, data, scenario) } returns false

        assertFalse(viewModel.loadSmartScenario(RESULT_CODE, data, scenario))
    }

    @Test
    fun `stopScenario stops the scenario in the accessibility service`() {
        viewModel.stopScenario()

        verify(exactly = 1) { mockLocalService.stopScenario() }
    }

    @Test
    fun `stopScenario does nothing when the accessibility service is not running`() {
        every { mockServiceConnection.getLocalService() } returns null

        viewModel.stopScenario()

        verify(exactly = 0) { mockLocalService.stopScenario() }
    }

    @Test
    fun `stopScenario keeps the scenario of a running tutorial game`() {
        every { mockTutorialRepository.isTutorialStarted() } returns true

        viewModel.stopScenario()

        verify(exactly = 0) { mockLocalService.stopScenario() }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded force-cycles when toggle is on and service is stopped`() {
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        every { mockServiceConnection.isServiceStarted() } returns false
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns
            AutoAccessibilityEnableResult.Restarted

        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 1) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) }
        coVerify(exactly = 0) { mockShizukuGranter.grantPrivileges() }
        coVerify(exactly = 0) { mockWirelessGranter.grantWithPairedConnection() }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded skips when service is already started`() {
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        every { mockServiceConnection.isServiceStarted() } returns true

        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 0) {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = any(),
                cycleDelayMs = any(),
                cooldownMs = any(),
            )
        }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded skips when service starts while awaiting DataStore`() {
        val gate = CompletableDeferred<Boolean>()
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } coAnswers { gate.await() }
        every { mockServiceConnection.isServiceStarted() } returnsMany listOf(false, true)

        viewModel.autoReconnectAccessibilityIfNeeded()
        gate.complete(true)

        coVerify(exactly = 0) {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = any(),
                cycleDelayMs = any(),
                cooldownMs = any(),
            )
        }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded skips when toggle is disabled`() {
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns false
        every { mockServiceConnection.isServiceStarted() } returns false

        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 0) {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = any(),
                cycleDelayMs = any(),
                cooldownMs = any(),
            )
        }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded ignores overlapping calls while previous job is active`() {
        val gate = CompletableDeferred<AutoAccessibilityEnableResult>()
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        every { mockServiceConnection.isServiceStarted() } returns false
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } coAnswers { gate.await() }

        viewModel.autoReconnectAccessibilityIfNeeded()
        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 1) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) }

        gate.complete(AutoAccessibilityEnableResult.Restarted)
        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 2) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded silently grants via Shizuku when READY and retries once with zero cooldown`() {
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        coEvery { mockSettingsRepository.awaitAutoGrantWirelessBackupEnabled() } returns true
        every { mockShizukuGranter.refreshStatus() } returns ShizukuStatus.READY
        every { mockShizukuGranter.hasPermission() } returns true
        coEvery { mockShizukuGranter.grantPrivileges() } returns PrivilegeGrantResult.Success()
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns
            AutoAccessibilityEnableResult.PermissionMissing
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true, cooldownMs = 0L) } returns
            AutoAccessibilityEnableResult.Enabled

        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 1) { mockShizukuGranter.grantPrivileges() }
        coVerify(exactly = 1) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) }
        coVerify(exactly = 1) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true, cooldownMs = 0L) }
        coVerify(exactly = 0) { mockWirelessGranter.grantWithPairedConnection() }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded triggers Shizuku fallback on HyperOsSecurityBlocked`() {
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        every { mockShizukuGranter.refreshStatus() } returns ShizukuStatus.READY
        every { mockShizukuGranter.hasPermission() } returns true
        coEvery { mockShizukuGranter.grantPrivileges() } returns PrivilegeGrantResult.Failed("boom")
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns
            AutoAccessibilityEnableResult.HyperOsSecurityBlocked(HYPEROS_SECURITY_GUIDANCE)

        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 1) { mockShizukuGranter.grantPrivileges() }
        coVerify(exactly = 1) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded never triggers Shizuku when PERMISSION_REQUIRED`() {
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        every { mockShizukuGranter.refreshStatus() } returns ShizukuStatus.PERMISSION_REQUIRED
        every { mockShizukuGranter.hasPermission() } returns false
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns
            AutoAccessibilityEnableResult.PermissionMissing

        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 0) { mockShizukuGranter.grantPrivileges() }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded respects 60s Shizuku cooldown and does not fall through to wireless`() {
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        coEvery { mockSettingsRepository.awaitAutoGrantWirelessBackupEnabled() } returns true
        every { mockShizukuGranter.refreshStatus() } returns ShizukuStatus.READY
        every { mockShizukuGranter.hasPermission() } returns true
        coEvery { mockShizukuGranter.grantPrivileges() } returns PrivilegeGrantResult.Failed("temp")
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns
            AutoAccessibilityEnableResult.PermissionMissing

        viewModel.autoReconnectAccessibilityIfNeeded()
        fakeNowMs += 59_999L
        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 1) { mockShizukuGranter.grantPrivileges() }
        coVerify(exactly = 0) { mockWirelessGranter.grantWithPairedConnection() }

        fakeNowMs += 1L
        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 2) { mockShizukuGranter.grantPrivileges() }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded gates wireless backup on toggle Shizuku state and Idle`() {
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns
            AutoAccessibilityEnableResult.PermissionMissing

        // Toggle disabled -> skipped.
        coEvery { mockSettingsRepository.awaitAutoGrantWirelessBackupEnabled() } returns false
        every { mockShizukuGranter.refreshStatus() } returns ShizukuStatus.NOT_RUNNING
        viewModel.autoReconnectAccessibilityIfNeeded()
        coVerify(exactly = 0) { mockWirelessGranter.grantWithPairedConnection() }

        // Toggle enabled but state not Idle -> skipped.
        coEvery { mockSettingsRepository.awaitAutoGrantWirelessBackupEnabled() } returns true
        wirelessStateFlow.value = WirelessPairingState.Discovering
        viewModel.autoReconnectAccessibilityIfNeeded()
        coVerify(exactly = 0) { mockWirelessGranter.grantWithPairedConnection() }

        // Toggle enabled, Shizuku not READY, state Idle -> fires and retries ensureEnabled with zero cooldown.
        wirelessStateFlow.value = WirelessPairingState.Idle
        coEvery { mockWirelessGranter.grantWithPairedConnection() } returns PrivilegeGrantResult.Success()
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true, cooldownMs = 0L) } returns
            AutoAccessibilityEnableResult.Enabled
        viewModel.autoReconnectAccessibilityIfNeeded()

        coVerify(exactly = 1) { mockWirelessGranter.grantWithPairedConnection() }
        coVerify(exactly = 3) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) }
        coVerify(exactly = 1) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true, cooldownMs = 0L) }

        // Respects its own 60s cooldown.
        fakeNowMs += 59_999L
        viewModel.autoReconnectAccessibilityIfNeeded()
        coVerify(exactly = 1) { mockWirelessGranter.grantWithPairedConnection() }

        fakeNowMs += 1L
        viewModel.autoReconnectAccessibilityIfNeeded()
        coVerify(exactly = 2) { mockWirelessGranter.grantWithPairedConnection() }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded skips privilege fallbacks on non-permission outcomes`() {
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        coEvery { mockSettingsRepository.awaitAutoGrantWirelessBackupEnabled() } returns true
        every { mockShizukuGranter.refreshStatus() } returns ShizukuStatus.READY
        every { mockShizukuGranter.hasPermission() } returns true

        val outcomes = listOf(
            AutoAccessibilityEnableResult.Enabled,
            AutoAccessibilityEnableResult.AlreadyEnabled,
            AutoAccessibilityEnableResult.Restarted,
            AutoAccessibilityEnableResult.Failed("transient"),
        )
        outcomes.forEach { outcome ->
            coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns outcome
            viewModel.autoReconnectAccessibilityIfNeeded()
        }

        coVerify(exactly = 0) { mockShizukuGranter.grantPrivileges() }
        coVerify(exactly = 0) { mockWirelessGranter.grantWithPairedConnection() }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded skips post-Shizuku retry when service starts during grant`() {
        val gate = CompletableDeferred<PrivilegeGrantResult>()
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        every { mockServiceConnection.isServiceStarted() } returnsMany listOf(false, false, true)
        every { mockShizukuGranter.refreshStatus() } returns ShizukuStatus.READY
        every { mockShizukuGranter.hasPermission() } returns true
        coEvery { mockShizukuGranter.grantPrivileges() } coAnswers { gate.await() }
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns
            AutoAccessibilityEnableResult.PermissionMissing

        viewModel.autoReconnectAccessibilityIfNeeded()
        gate.complete(PrivilegeGrantResult.Success())

        coVerify(exactly = 1) { mockShizukuGranter.grantPrivileges() }
        coVerify(exactly = 1) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) }
        coVerify(exactly = 0) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true, cooldownMs = 0L) }
    }

    @Test
    fun `autoReconnectAccessibilityIfNeeded skips post-wireless retry when service starts during grant`() {
        val gate = CompletableDeferred<PrivilegeGrantResult>()
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } returns true
        coEvery { mockSettingsRepository.awaitAutoGrantWirelessBackupEnabled() } returns true
        every { mockServiceConnection.isServiceStarted() } returnsMany listOf(false, false, true)
        every { mockShizukuGranter.refreshStatus() } returns ShizukuStatus.NOT_RUNNING
        wirelessStateFlow.value = WirelessPairingState.Idle
        coEvery { mockWirelessGranter.grantWithPairedConnection() } coAnswers { gate.await() }
        coEvery { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) } returns
            AutoAccessibilityEnableResult.PermissionMissing

        viewModel.autoReconnectAccessibilityIfNeeded()
        gate.complete(PrivilegeGrantResult.Success())

        coVerify(exactly = 1) { mockWirelessGranter.grantWithPairedConnection() }
        coVerify(exactly = 1) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true) }
        coVerify(exactly = 0) { mockAutoAccessibilityEnabler.ensureEnabled(forceCycle = true, cooldownMs = 0L) }
    }
}

private const val RESULT_CODE = 42
