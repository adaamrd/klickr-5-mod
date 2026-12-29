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
package com.buzbuz.smartautoclicker.feature.launcher.ui.settings

import android.app.Activity
import android.content.Context

import androidx.activity.ComponentActivity

import com.buzbuz.smartautoclicker.core.base.workarounds.isImpactedByInputBlock
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnableResult
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnabler
import com.buzbuz.smartautoclicker.core.common.permissions.domain.HYPEROS_SECURITY_GUIDANCE
import com.buzbuz.smartautoclicker.core.common.quality.domain.QualityRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.IRevenueRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProDiagnostics
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProPurchase
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProStatus
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings
import com.buzbuz.smartautoclicker.feature.launcher.R
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermission
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermissionState
import com.buzbuz.smartautoclicker.feature.launcher.domain.usecase.ServicePermissionsUseCase
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProCheckState
import com.buzbuz.smartautoclicker.feature.launcher.ui.settings.pro.ProFieldUiState

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private val filterScenarioUiFlow = MutableStateFlow(false)
    private val entireScreenCaptureForcedFlow = MutableStateFlow(false)
    private val showOnLockScreenFlow = MutableStateFlow(false)
    private val legacyActionUiFlow = MutableStateFlow(false)
    private val legacyNotificationUiFlow = MutableStateFlow(false)
    private val inputBlockWorkaroundFlow = MutableStateFlow(false)
    private val autoAccessibilityEnabledFlow = MutableStateFlow(false)
    private val autoGrantWirelessBackupEnabledFlow = MutableStateFlow(false)
    private val adaptiveFpsEnabledFlow = MutableStateFlow(true)
    private val humanizerProfileFlow = MutableStateFlow(HumanizerProfile())
    private val touchGracePauseSettingsFlow = MutableStateFlow(TouchGracePauseSettings())
    private val freezeWatchdogSettingsFlow = MutableStateFlow(FreezeWatchdogSettings())
    private val stepConfirmSettingsFlow = MutableStateFlow(StepConfirmSettings())
    private val safetyGuardSettingsFlow = MutableStateFlow(SafetyGuardSettings())
    private val miniHudPinnedCounterNameFlow = MutableStateFlow("")
    private val shizukuStatusFlow = MutableStateFlow(ShizukuStatus.NOT_INSTALLED)
    private val wirelessStateFlow = MutableStateFlow<WirelessPairingState>(WirelessPairingState.Idle)
    private val privacySettingRequiredFlow = MutableStateFlow(false)
    private val proStatusFlow = MutableStateFlow<ProStatus>(ProStatus.NotPurchased(PRICE))

    private val mockContext: Context = mockk(relaxed = true)
    private val mockQualityRepository: QualityRepository = mockk(relaxed = true)
    private val mockRevenueRepository: IRevenueRepository = mockk(relaxed = true)
    private val mockSettingsRepository: SettingsRepository = mockk(relaxed = true)
    private val mockServicePermissions: ServicePermissionsUseCase = mockk()
    private val mockAutoAccessibilityEnabler: AutoAccessibilityEnabler = mockk(relaxed = true)
    private val mockShizukuGranter: ShizukuPrivilegeGranter = mockk(relaxed = true)
    private val mockWirelessGranter: WirelessAdbPrivilegeGranter = mockk(relaxed = true)
    private val mockAppVersionProvider: AppVersionProvider = mockk()

    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(::isImpactedByInputBlock)
        every { isImpactedByInputBlock() } returns false

        every { mockContext.packageName } returns PACKAGE_NAME
        every { mockSettingsRepository.isFilterScenarioUiEnabledFlow } returns filterScenarioUiFlow
        every { mockSettingsRepository.isEntireScreenCaptureForcedFlow } returns entireScreenCaptureForcedFlow
        every { mockSettingsRepository.showOnLockScreenFlow } returns showOnLockScreenFlow
        every { mockSettingsRepository.isLegacyActionUiEnabledFlow } returns legacyActionUiFlow
        every { mockSettingsRepository.isLegacyNotificationUiEnabledFlow } returns legacyNotificationUiFlow
        every { mockSettingsRepository.isInputBlockWorkaroundEnabledFlow } returns inputBlockWorkaroundFlow
        every { mockSettingsRepository.isAutoAccessibilityEnabledFlow } returns autoAccessibilityEnabledFlow
        every { mockSettingsRepository.isAutoAccessibilityEnabled() } answers { autoAccessibilityEnabledFlow.value }
        coEvery { mockSettingsRepository.awaitAutoAccessibilityEnabled() } answers { autoAccessibilityEnabledFlow.value }
        every { mockSettingsRepository.isAutoGrantWirelessBackupEnabledFlow } returns autoGrantWirelessBackupEnabledFlow
        every { mockSettingsRepository.isAutoGrantWirelessBackupEnabled() } answers {
            autoGrantWirelessBackupEnabledFlow.value
        }
        every { mockSettingsRepository.isAdaptiveFpsEnabledFlow } returns adaptiveFpsEnabledFlow
        every { mockSettingsRepository.humanizerProfileFlow } returns humanizerProfileFlow
        every { mockSettingsRepository.touchGracePauseSettingsFlow } returns touchGracePauseSettingsFlow
        every { mockSettingsRepository.freezeWatchdogSettingsFlow } returns freezeWatchdogSettingsFlow
        every { mockSettingsRepository.stepConfirmSettingsFlow } returns stepConfirmSettingsFlow
        every { mockSettingsRepository.safetyGuardSettingsFlow } returns safetyGuardSettingsFlow
        every { mockSettingsRepository.miniHudPinnedCounterNameFlow } returns miniHudPinnedCounterNameFlow
        every { mockShizukuGranter.status } returns shizukuStatusFlow
        every { mockShizukuGranter.refreshStatus() } answers { shizukuStatusFlow.value }
        every { mockWirelessGranter.state } returns wirelessStateFlow
        every { mockAutoAccessibilityEnabler.hasWriteSecureSettingsPermission() } returns false
        every { mockAutoAccessibilityEnabler.ensureEnabled() } returns AutoAccessibilityEnableResult.PermissionMissing
        coEvery {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = any(),
                cycleDelayMs = any(),
                cooldownMs = any(),
            )
        } returns AutoAccessibilityEnableResult.PermissionMissing
        every { mockRevenueRepository.isPrivacySettingRequired } returns privacySettingRequiredFlow
        every { mockRevenueRepository.proStatus } returns proStatusFlow
        mockPermissionsStates(ServicePermission.entries.map { ServicePermissionState(it, isGranted = true) })
        every { mockAppVersionProvider.getAppVersion() } returns APP_VERSION

        viewModel = createViewModel()
    }

    @After
    fun tearDown() {
        unmockkStatic(::isImpactedByInputBlock)
        Dispatchers.resetMain()
    }

    @Test
    fun `uiState is null until collected`() {
        assertNull(viewModel.uiState.value)
    }

    @Test
    fun `switches available on all devices are displayed in order`() = runTest {
        collectUiState()

        assertEquals(
            listOf(
                SettingsSwitch.SCENARIO_FILTERS_UI,
                SettingsSwitch.SHOW_ON_LOCK_SCREEN,
                SettingsSwitch.LEGACY_ACTION_UI,
                SettingsSwitch.LEGACY_NOTIFICATION_UI,
            ),
            requireUiState().switches.map { it.type },
        )
    }

    @Test
    fun `force entire screen switch is hidden before Android 15`() = runTest {
        collectUiState()

        assertFalse(requireUiState().switches.any { it.type == SettingsSwitch.FORCE_ENTIRE_SCREEN })
    }

    @Test
    fun `input block workaround switch is displayed in the permissions section on impacted devices`() = runTest {
        every { isImpactedByInputBlock() } returns true
        viewModel = createViewModel()
        collectUiState()

        val switch = requireUiState().switches.first()
        assertEquals(SettingsSwitch.INPUT_BLOCK_WORKAROUND, switch.type)
        assertEquals(SettingsSection.PERMISSIONS, switch.type.section)
    }

    @Test
    fun `switches are checked according to the settings`() = runTest {
        every { isImpactedByInputBlock() } returns true
        viewModel = createViewModel()
        collectUiState()

        filterScenarioUiFlow.value = true
        legacyNotificationUiFlow.value = true
        inputBlockWorkaroundFlow.value = true

        assertEquals(
            mapOf(
                SettingsSwitch.SCENARIO_FILTERS_UI to true,
                SettingsSwitch.SHOW_ON_LOCK_SCREEN to false,
                SettingsSwitch.LEGACY_ACTION_UI to false,
                SettingsSwitch.LEGACY_NOTIFICATION_UI to true,
                SettingsSwitch.INPUT_BLOCK_WORKAROUND to true,
            ),
            requireUiState().switches.associate { it.type to it.checked },
        )
    }

    @Test
    fun `switch is updated when its setting changes`() = runTest {
        collectUiState()

        showOnLockScreenFlow.value = true

        assertTrue(requireUiState().switches.first { it.type == SettingsSwitch.SHOW_ON_LOCK_SCREEN }.checked)
    }

    @Test
    fun `privacy settings are displayed only when required`() = runTest {
        collectUiState()
        assertFalse(requireUiState().showPrivacySettings)

        privacySettingRequiredFlow.value = true
        assertTrue(requireUiState().showPrivacySettings)
    }

    @Test
    fun `pro field displays the pro status`() = runTest {
        collectUiState()

        assertEquals(
            ProFieldUiState(ProStatus.NotPurchased(PRICE), ProCheckState.IDLE),
            requireUiState().pro,
        )
    }

    @Test
    fun `pro field is updated when the pro status changes`() = runTest {
        collectUiState()

        proStatusFlow.value = ProStatus.Verified(PURCHASE)

        assertEquals(ProStatus.Verified(PURCHASE), requireUiState().pro?.status)
    }

    @Test
    fun `pro field is hidden when billing is not available`() = runTest {
        proStatusFlow.value = ProStatus.NotAvailable
        collectUiState()

        assertNull(requireUiState().pro)
    }

    @Test
    fun `pro check is in progress until Google Play answers`() = runTest {
        val answer = CompletableDeferred<Boolean>()
        coEvery { mockRevenueRepository.checkPurchasesAgain() } coAnswers { answer.await() }
        collectUiState()

        viewModel.checkPurchasesAgain()
        assertEquals(ProCheckState.CHECKING, requireUiState().pro?.check)

        proStatusFlow.value = ProStatus.Verified(PURCHASE)
        answer.complete(true)
        assertEquals(ProCheckState.IDLE, requireUiState().pro?.check)
    }

    @Test
    fun `pro check is not started twice`() = runTest {
        val answer = CompletableDeferred<Boolean>()
        coEvery { mockRevenueRepository.checkPurchasesAgain() } coAnswers { answer.await() }
        collectUiState()

        viewModel.checkPurchasesAgain()
        viewModel.checkPurchasesAgain()
        answer.complete(true)

        coVerify(exactly = 1) { mockRevenueRepository.checkPurchasesAgain() }
    }

    @Test
    fun `pro check reports Google Play as unreachable when it doesn't answer`() = runTest {
        coEvery { mockRevenueRepository.checkPurchasesAgain() } returns false
        proStatusFlow.value = GRACE_PERIOD
        collectUiState()

        viewModel.checkPurchasesAgain()

        assertEquals(ProCheckState.PLAY_UNREACHABLE, requireUiState().pro?.check)
    }

    @Test
    fun `pro check result is cleared when the pro status changes`() = runTest {
        coEvery { mockRevenueRepository.checkPurchasesAgain() } returns false
        proStatusFlow.value = GRACE_PERIOD
        collectUiState()
        viewModel.checkPurchasesAgain()

        proStatusFlow.value = ProStatus.Finalizing(PURCHASE, isAcknowledgeFailing = true)
        assertEquals(ProCheckState.IDLE, requireUiState().pro?.check)

        proStatusFlow.value = GRACE_PERIOD
        assertEquals(ProCheckState.IDLE, requireUiState().pro?.check)
    }

    @Test
    fun `pro check reports the purchase as still missing when Google Play doesn't find it`() = runTest {
        coEvery { mockRevenueRepository.checkPurchasesAgain() } returns true
        collectUiState()

        listOf(
            GRACE_PERIOD,
            ProStatus.Revoked(PURCHASE, revokedAtMs = 3_000L, price = PRICE, isInstalledFromPlay = true),
            ProStatus.OwnedNotDelivered(isInstalledFromPlay = false),
        ).forEach { status ->
            proStatusFlow.value = status
            viewModel.checkPurchasesAgain()

            assertEquals(ProCheckState.STILL_NOT_FOUND, requireUiState().pro?.check)
        }
    }

    @Test
    fun `purchase info contains the diagnostics and the app version`() {
        every { mockRevenueRepository.getProDiagnostics() } returns ProDiagnostics(
            status = "GRACE_PERIOD",
            orderId = "GPA.1234",
            purchaseTimeMs = 0L,
            lastVerifiedMs = 86_400_000L,
            missingSinceMs = null,
            revokedAtMs = null,
            lastBillingIssue = "CACHED_PURCHASE_MISSING/null",
            installerPackageName = "com.android.vending",
        )

        assertEquals(
            """
                Status: GRACE_PERIOD
                Order id: GPA.1234
                Purchase date: 1970-01-01 00:00 UTC
                Last verified: 1970-01-02 00:00 UTC
                Missing since: -
                Revoked at: -
                Last billing issue: CACHED_PURCHASE_MISSING/null
                Installer: com.android.vending
                App version: $APP_VERSION
            """.trimIndent(),
            viewModel.getPurchaseInfo(),
        )
    }

    @Test
    fun `purchase info is null when billing is not available`() {
        every { mockRevenueRepository.getProDiagnostics() } returns null

        assertNull(viewModel.getPurchaseInfo())
    }

    @Test
    fun `no permissions are missing when all are granted`() = runTest {
        collectUiState()

        assertEquals(0, requireUiState().missingPermissionsCount)
    }

    @Test
    fun `missing permissions are counted`() = runTest {
        mockPermissionsStates(
            listOf(
                ServicePermissionState(ServicePermission.OVERLAY, isGranted = false),
                ServicePermissionState(ServicePermission.ACCESSIBILITY_SERVICE, isGranted = false),
                ServicePermissionState(ServicePermission.NOTIFICATION, isGranted = true),
            )
        )
        viewModel = createViewModel()
        collectUiState()

        assertEquals(2, requireUiState().missingPermissionsCount)
    }

    @Test
    fun `refreshPermissions updates the missing permissions count`() = runTest {
        collectUiState()

        mockPermissionsStates(listOf(ServicePermissionState(ServicePermission.OVERLAY, isGranted = false)))
        viewModel.refreshPermissions()

        assertEquals(1, requireUiState().missingPermissionsCount)
    }

    @Test
    fun `toggle updates the matching setting`() {
        SettingsSwitch.entries.forEach(viewModel::toggle)

        verify(exactly = 1) { mockSettingsRepository.toggleFilterScenarioUi() }
        verify(exactly = 1) { mockSettingsRepository.toggleForceEntireScreenCapture() }
        verify(exactly = 1) { mockSettingsRepository.toggleShowOnLockScreenFlow() }
        verify(exactly = 1) { mockSettingsRepository.toggleLegacyActionUi() }
        verify(exactly = 1) { mockSettingsRepository.toggleLegacyNotificationUi() }
        verify(exactly = 1) { mockSettingsRepository.toggleInputBlockWorkaround() }
    }

    @Test
    fun `showPrivacySettings starts the privacy flow`() {
        val activity: Activity = mockk()

        viewModel.showPrivacySettings(activity)

        verify(exactly = 1) { mockRevenueRepository.startPrivacySettingUiFlow(activity) }
    }

    @Test
    fun `showTroubleshootingDialog starts the troubleshooting flow`() {
        val activity: ComponentActivity = mockk()

        viewModel.showTroubleshootingDialog(activity)

        verify(exactly = 1) { mockQualityRepository.startTroubleshootingUiFlow(activity, null) }
    }

    @Test
    fun `app version is provided`() = runTest {
        collectUiState()

        assertEquals(APP_VERSION, requireUiState().appVersion)
    }

    @Test
    fun `adb commands use runtime context packageName`() = runTest {
        collectUiState()

        val commands = requireUiState().autoAccessibility.adbCommands.map { it.command }
        assertEquals(
            listOf(
                "pm grant $PACKAGE_NAME android.permission.WRITE_SECURE_SETTINGS",
                "appops set $PACKAGE_NAME ACCESS_RESTRICTED_SETTINGS allow",
                "appops set $PACKAGE_NAME RUN_ANY_IN_BACKGROUND allow",
            ),
            commands,
        )
    }

    @Test
    fun `onAutoAccessibilityToggle true toggles setting and triggers reconnect`() = runTest {
        coEvery {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = any(),
                cycleDelayMs = any(),
                cooldownMs = any(),
            )
        } returns AutoAccessibilityEnableResult.Enabled
        collectUiState()

        viewModel.onAutoAccessibilityToggle(true)

        verify(exactly = 1) { mockSettingsRepository.toggleAutoAccessibility() }
        coVerify(exactly = 1) {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = false,
                cycleDelayMs = any(),
                cooldownMs = 0L,
            )
        }
        assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(R.string.feedback_accessibility_enabled, requireUiState().autoAccessibility.feedback?.messageRes)
    }

    @Test
    fun `onAutoAccessibilityToggle false toggles setting without triggering reconnect`() = runTest {
        collectUiState()

        viewModel.onAutoAccessibilityToggle(false)

        verify(exactly = 1) { mockSettingsRepository.toggleAutoAccessibility() }
        coVerify(exactly = 0) {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = any(),
                cycleDelayMs = any(),
                cooldownMs = any(),
            )
        }
    }

    @Test
    fun `onAutoGrantWirelessBackupToggle delegates to settingsRepository and updates state`() = runTest {
        collectUiState()
        assertFalse(requireUiState().autoAccessibility.isAutoGrantWirelessBackupEnabled)

        viewModel.onAutoGrantWirelessBackupToggle()
        verify(exactly = 1) { mockSettingsRepository.toggleAutoGrantWirelessBackup() }

        autoGrantWirelessBackupEnabledFlow.value = true
        assertTrue(requireUiState().autoAccessibility.isAutoGrantWirelessBackupEnabled)
    }

    @Test
    fun `reconnectAccessibilityNow force-cycles with zero cooldown when service stopped and polls for rebind`() =
        runTest {
            var serviceRunning = false
            every { mockServicePermissions.getStates() } answers {
                listOf(
                    ServicePermissionState(ServicePermission.OVERLAY, isGranted = true),
                    ServicePermissionState(ServicePermission.ACCESSIBILITY_SERVICE, isGranted = serviceRunning),
                    ServicePermissionState(ServicePermission.NOTIFICATION, isGranted = true),
                )
            }
            val gate = CompletableDeferred<AutoAccessibilityEnableResult>()
            coEvery {
                mockAutoAccessibilityEnabler.ensureEnabled(
                    forceCycle = true,
                    cycleDelayMs = any(),
                    cooldownMs = 0L,
                )
            } coAnswers { gate.await() }
            collectUiState()

            viewModel.reconnectAccessibilityNow()
            assertTrue(requireUiState().autoAccessibility.isReconnecting)

            gate.complete(AutoAccessibilityEnableResult.Restarted)
            serviceRunning = true
            testDispatcher.scheduler.advanceTimeBy(150L)
            testDispatcher.scheduler.runCurrent()

            coVerify(exactly = 1) {
                mockAutoAccessibilityEnabler.ensureEnabled(
                    forceCycle = true,
                    cycleDelayMs = any(),
                    cooldownMs = 0L,
                )
            }
            assertFalse(requireUiState().autoAccessibility.isReconnecting)
            assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
            assertEquals(R.string.feedback_accessibility_restarted, requireUiState().autoAccessibility.feedback?.messageRes)
            assertEquals(0, requireUiState().missingPermissionsCount)
        }

    @Test
    fun `reconnectAccessibilityNow warns instead of claiming already enabled when service stays stopped`() =
        runTest {
            mockPermissionsStates(
                listOf(
                    ServicePermissionState(ServicePermission.OVERLAY, isGranted = true),
                    ServicePermissionState(ServicePermission.ACCESSIBILITY_SERVICE, isGranted = false),
                    ServicePermissionState(ServicePermission.NOTIFICATION, isGranted = true),
                )
            )
            coEvery {
                mockAutoAccessibilityEnabler.ensureEnabled(
                    forceCycle = true,
                    cycleDelayMs = any(),
                    cooldownMs = 0L,
                )
            } returns AutoAccessibilityEnableResult.AlreadyEnabled
            collectUiState()

            viewModel.reconnectAccessibilityNow()
            testDispatcher.scheduler.advanceTimeBy(1_500L)
            testDispatcher.scheduler.runCurrent()

            val feedback = requireUiState().autoAccessibility.feedback
            assertEquals(FeedbackTone.WARNING, feedback?.tone)
            assertEquals(R.string.feedback_accessibility_enabled_stopped, feedback?.messageRes)
        }

    @Test
    fun `reconnectAccessibilityNow handles Restarted when service stays stopped`() = runTest {
        mockPermissionsStates(
            listOf(
                ServicePermissionState(ServicePermission.OVERLAY, isGranted = true),
                ServicePermissionState(ServicePermission.ACCESSIBILITY_SERVICE, isGranted = false),
                ServicePermissionState(ServicePermission.NOTIFICATION, isGranted = true),
            )
        )
        coEvery {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = true,
                cycleDelayMs = any(),
                cooldownMs = 0L,
            )
        } returns AutoAccessibilityEnableResult.Restarted
        collectUiState()

        viewModel.reconnectAccessibilityNow()
        testDispatcher.scheduler.advanceTimeBy(1_500L)
        testDispatcher.scheduler.runCurrent()

        val feedback = requireUiState().autoAccessibility.feedback
        assertEquals(FeedbackTone.WARNING, feedback?.tone)
        assertEquals(R.string.feedback_accessibility_restarted_stopped, feedback?.messageRes)
    }

    @Test
    fun `grantViaShizuku success force-cycles accessibility when service is stopped`() = runTest {
        autoAccessibilityEnabledFlow.value = true
        shizukuStatusFlow.value = ShizukuStatus.READY
        mockPermissionsStates(
            listOf(
                ServicePermissionState(ServicePermission.OVERLAY, isGranted = true),
                ServicePermissionState(ServicePermission.ACCESSIBILITY_SERVICE, isGranted = false),
                ServicePermissionState(ServicePermission.NOTIFICATION, isGranted = true),
            )
        )
        coEvery { mockShizukuGranter.grantPrivileges() } returns PrivilegeGrantResult.Success()
        coEvery {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = true,
                cycleDelayMs = any(),
                cooldownMs = 0L,
            )
        } returns AutoAccessibilityEnableResult.Restarted
        collectUiState()

        viewModel.grantViaShizuku()
        testDispatcher.scheduler.advanceTimeBy(1_500L)
        testDispatcher.scheduler.runCurrent()

        coVerify(exactly = 1) {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = true,
                cycleDelayMs = any(),
                cooldownMs = 0L,
            )
        }
        val feedback = requireUiState().autoAccessibility.feedback
        assertEquals(FeedbackTone.WARNING, feedback?.tone)
        assertEquals(R.string.feedback_accessibility_restarted_stopped, feedback?.messageRes)
    }

    @Test
    fun `reconnectAccessibilityNow surfaces HyperOS guidance when blocked`() = runTest {
        coEvery {
            mockAutoAccessibilityEnabler.ensureEnabled(
                forceCycle = any(),
                cycleDelayMs = any(),
                cooldownMs = any(),
            )
        } returns AutoAccessibilityEnableResult.HyperOsSecurityBlocked(
            guidance = HYPEROS_SECURITY_GUIDANCE,
            errorMessage = "denied",
        )
        collectUiState()

        viewModel.reconnectAccessibilityNow()

        val feedback = requireUiState().autoAccessibility.feedback
        assertEquals(FeedbackTone.ERROR, feedback?.tone)
        assertEquals(R.string.feedback_hyperos_blocked_detail, feedback?.messageRes)
        assertEquals(listOf(FeedbackArg.Text("denied")), feedback?.formatArgs)
        assertEquals(HYPEROS_SECURITY_GUIDANCE, feedback?.hyperOsGuidance)
    }

    @Test
    fun `refreshPermissions updates write secure settings and shizuku status`() = runTest {
        collectUiState()
        assertFalse(requireUiState().autoAccessibility.hasWriteSecureSettingsPermission)

        every { mockAutoAccessibilityEnabler.hasWriteSecureSettingsPermission() } returns true
        shizukuStatusFlow.value = ShizukuStatus.READY
        viewModel.refreshPermissions()

        assertTrue(requireUiState().autoAccessibility.hasWriteSecureSettingsPermission)
        assertEquals(ShizukuStatus.READY, requireUiState().autoAccessibility.shizukuStatus)
        verify(atLeast = 1) { mockShizukuGranter.refreshStatus() }
    }

    @Test
    fun `grantViaShizuku opens Shizuku when not installed`() = runTest {
        shizukuStatusFlow.value = ShizukuStatus.NOT_INSTALLED
        every { mockShizukuGranter.openShizuku() } returns true
        collectUiState()

        viewModel.grantViaShizuku()

        verify(exactly = 1) { mockShizukuGranter.openShizuku() }
        coVerify(exactly = 0) { mockShizukuGranter.grantPrivileges() }
    }

    @Test
    fun `grantViaShizuku grants and surfaces HyperOS guidance when blocked`() = runTest {
        shizukuStatusFlow.value = ShizukuStatus.READY
        coEvery { mockShizukuGranter.grantPrivileges() } returns
            PrivilegeGrantResult.HyperOsSecurityBlocked(guidance = HYPEROS_SECURITY_GUIDANCE)
        collectUiState()

        viewModel.grantViaShizuku()

        val feedback = requireUiState().autoAccessibility.feedback
        assertEquals(FeedbackTone.ERROR, feedback?.tone)
        assertEquals(R.string.feedback_hyperos_blocked_source, feedback?.messageRes)
        assertEquals(listOf(FeedbackArg.Res(R.string.feedback_source_shizuku)), feedback?.formatArgs)
        assertEquals(HYPEROS_SECURITY_GUIDANCE, feedback?.hyperOsGuidance)
        assertFalse(requireUiState().autoAccessibility.isShizukuGranting)
    }

    @Test
    fun `pairAndGrantWireless validates 6-digit code and strips whitespace`() = runTest {
        coEvery { mockWirelessGranter.pairAndGrant("123456", null) } returns PrivilegeGrantResult.Success()
        collectUiState()

        viewModel.pairAndGrantWireless("12ab")
        coVerify(exactly = 0) { mockWirelessGranter.pairAndGrant(any(), any()) }
        assertEquals(FeedbackTone.WARNING, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(R.string.feedback_wireless_invalid_code, requireUiState().autoAccessibility.feedback?.messageRes)

        viewModel.pairAndGrantWireless("123 456")
        coVerify(exactly = 1) { mockWirelessGranter.pairAndGrant("123456", null) }
        assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(R.string.feedback_permissions_granted, requireUiState().autoAccessibility.feedback?.messageRes)
        assertEquals(
            listOf(FeedbackArg.Res(R.string.feedback_source_wireless_adb)),
            requireUiState().autoAccessibility.feedback?.formatArgs,
        )
    }

    @Test
    fun `wireless succeeded state refreshes write secure settings permission`() = runTest {
        collectUiState()
        assertFalse(requireUiState().autoAccessibility.hasWriteSecureSettingsPermission)

        every { mockAutoAccessibilityEnabler.hasWriteSecureSettingsPermission() } returns true
        wirelessStateFlow.value = WirelessPairingState.Succeeded(PrivilegeGrantResult.Success())

        assertTrue(requireUiState().autoAccessibility.hasWriteSecureSettingsPermission)
    }

    @Test
    fun `wireless controls delegate to wireless granter`() {
        every { mockWirelessGranter.openWirelessDebuggingSettings() } returns true
        every { mockWirelessGranter.openNotificationSettings() } returns true
        coEvery { mockWirelessGranter.grantWithPairedConnection() } returns PrivilegeGrantResult.Success()

        viewModel.startWirelessPairing()
        viewModel.stopWirelessPairing()
        viewModel.openWirelessDebuggingSettings()
        viewModel.openNotificationSettings()
        viewModel.grantWirelessAlreadyPaired()
        viewModel.resetWirelessPairing()

        verify(exactly = 1) { mockWirelessGranter.startPairingFlow() }
        verify(exactly = 1) { mockWirelessGranter.stopPairingFlow() }
        verify(exactly = 1) { mockWirelessGranter.openWirelessDebuggingSettings() }
        verify(exactly = 1) { mockWirelessGranter.openNotificationSettings() }
        coVerify(exactly = 1) { mockWirelessGranter.grantWithPairedConnection() }
        verify(exactly = 1) { mockWirelessGranter.resetState() }
    }

    @Test
    fun `adb command status badges stay honest until verified grant succeeds`() = runTest {
        collectUiState()

        val initialByType = requireUiState().autoAccessibility.adbCommands.associateBy { it.type }
        assertEquals(false, initialByType[GrantCommandType.WRITE_SECURE_SETTINGS]?.isVerifiedGranted)
        assertNull(initialByType[GrantCommandType.ACCESS_RESTRICTED_SETTINGS]?.isVerifiedGranted)
        assertNull(initialByType[GrantCommandType.RUN_ANY_IN_BACKGROUND]?.isVerifiedGranted)

        every { mockAutoAccessibilityEnabler.hasWriteSecureSettingsPermission() } returns true
        viewModel.refreshPermissions()

        val afterSecureGranted = requireUiState().autoAccessibility.adbCommands.associateBy { it.type }
        assertEquals(true, afterSecureGranted[GrantCommandType.WRITE_SECURE_SETTINGS]?.isVerifiedGranted)
        assertNull(afterSecureGranted[GrantCommandType.ACCESS_RESTRICTED_SETTINGS]?.isVerifiedGranted)
        assertNull(afterSecureGranted[GrantCommandType.RUN_ANY_IN_BACKGROUND]?.isVerifiedGranted)

        shizukuStatusFlow.value = ShizukuStatus.READY
        coEvery {
            mockShizukuGranter.grantSinglePrivilege(GrantCommandType.ACCESS_RESTRICTED_SETTINGS)
        } returns PrivilegeGrantResult.Success()

        viewModel.onAdbGrantCommandClicked(GrantCommandType.ACCESS_RESTRICTED_SETTINGS) {}

        val afterSingleAppOp = requireUiState().autoAccessibility.adbCommands.associateBy { it.type }
        assertEquals(true, afterSingleAppOp[GrantCommandType.ACCESS_RESTRICTED_SETTINGS]?.isVerifiedGranted)
        assertNull(afterSingleAppOp[GrantCommandType.RUN_ANY_IN_BACKGROUND]?.isVerifiedGranted)

        coEvery { mockShizukuGranter.grantPrivileges() } returns PrivilegeGrantResult.Success()
        viewModel.grantViaShizuku()

        val afterFullGrant = requireUiState().autoAccessibility.adbCommands.associateBy { it.type }
        assertEquals(true, afterFullGrant[GrantCommandType.WRITE_SECURE_SETTINGS]?.isVerifiedGranted)
        assertEquals(true, afterFullGrant[GrantCommandType.ACCESS_RESTRICTED_SETTINGS]?.isVerifiedGranted)
        assertEquals(true, afterFullGrant[GrantCommandType.RUN_ANY_IN_BACKGROUND]?.isVerifiedGranted)
    }

    @Test
    fun `onAdbGrantCommandClicked runs single grant via Shizuku and force-cycles only for stopped WRITE_SECURE_SETTINGS`() =
        runTest {
            shizukuStatusFlow.value = ShizukuStatus.READY
            mockPermissionsStates(
                listOf(
                    ServicePermissionState(ServicePermission.OVERLAY, isGranted = true),
                    ServicePermissionState(ServicePermission.ACCESSIBILITY_SERVICE, isGranted = false),
                    ServicePermissionState(ServicePermission.NOTIFICATION, isGranted = true),
                )
            )
            coEvery {
                mockShizukuGranter.grantSinglePrivilege(GrantCommandType.RUN_ANY_IN_BACKGROUND)
            } returns PrivilegeGrantResult.Success()
            coEvery {
                mockShizukuGranter.grantSinglePrivilege(GrantCommandType.WRITE_SECURE_SETTINGS)
            } returns PrivilegeGrantResult.Success()
            coEvery {
                mockAutoAccessibilityEnabler.ensureEnabled(
                    forceCycle = true,
                    cycleDelayMs = any(),
                    cooldownMs = 0L,
                )
            } returns AutoAccessibilityEnableResult.Restarted
            collectUiState()

            viewModel.onAdbGrantCommandClicked(GrantCommandType.RUN_ANY_IN_BACKGROUND) {}
            coVerify(exactly = 1) {
                mockShizukuGranter.grantSinglePrivilege(GrantCommandType.RUN_ANY_IN_BACKGROUND)
            }
            coVerify(exactly = 0) {
                mockAutoAccessibilityEnabler.ensureEnabled(
                    forceCycle = any(),
                    cycleDelayMs = any(),
                    cooldownMs = any(),
                )
            }
            assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
            assertEquals(
                R.string.feedback_single_grant_succeeded,
                requireUiState().autoAccessibility.feedback?.messageRes,
            )

            // Auto-accessibility disabled -> WRITE_SECURE_SETTINGS succeeds without force-cycling.
            autoAccessibilityEnabledFlow.value = false
            viewModel.onAdbGrantCommandClicked(GrantCommandType.WRITE_SECURE_SETTINGS) {}
            coVerify(exactly = 1) {
                mockShizukuGranter.grantSinglePrivilege(GrantCommandType.WRITE_SECURE_SETTINGS)
            }
            coVerify(exactly = 0) {
                mockAutoAccessibilityEnabler.ensureEnabled(
                    forceCycle = any(),
                    cycleDelayMs = any(),
                    cooldownMs = any(),
                )
            }
            assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
            assertEquals(
                R.string.feedback_single_grant_succeeded,
                requireUiState().autoAccessibility.feedback?.messageRes,
            )

            // Auto-accessibility enabled -> WRITE_SECURE_SETTINGS force-cycles when service is stopped.
            autoAccessibilityEnabledFlow.value = true
            viewModel.onAdbGrantCommandClicked(GrantCommandType.WRITE_SECURE_SETTINGS) {}
            testDispatcher.scheduler.advanceTimeBy(1_500L)
            testDispatcher.scheduler.runCurrent()

            coVerify(exactly = 2) {
                mockShizukuGranter.grantSinglePrivilege(GrantCommandType.WRITE_SECURE_SETTINGS)
            }
            coVerify(exactly = 1) {
                mockAutoAccessibilityEnabler.ensureEnabled(
                    forceCycle = true,
                    cycleDelayMs = any(),
                    cooldownMs = 0L,
                )
            }
            assertEquals(FeedbackTone.WARNING, requireUiState().autoAccessibility.feedback?.tone)
            assertEquals(
                R.string.feedback_accessibility_restarted_stopped,
                requireUiState().autoAccessibility.feedback?.messageRes,
            )
            assertNull(requireUiState().autoAccessibility.grantingCommandType)
        }

    @Test
    fun `onAdbGrantCommandClicked copies command when Shizuku is not READY`() = runTest {
        shizukuStatusFlow.value = ShizukuStatus.NOT_RUNNING
        val copiedCommands = mutableListOf<String>()
        collectUiState()

        viewModel.onAdbGrantCommandClicked(GrantCommandType.ACCESS_RESTRICTED_SETTINGS) { command ->
            copiedCommands.add(command)
        }

        coVerify(exactly = 0) { mockShizukuGranter.grantSinglePrivilege(any()) }
        assertEquals(
            listOf("appops set $PACKAGE_NAME ACCESS_RESTRICTED_SETTINGS allow"),
            copiedCommands,
        )
        val feedback = requireUiState().autoAccessibility.feedback
        assertEquals(FeedbackTone.INFO, feedback?.tone)
        assertEquals(R.string.feedback_adb_command_copied_shell, feedback?.messageRes)
        assertEquals(
            listOf(FeedbackArg.Res(R.string.label_adb_cmd_restricted_settings)),
            feedback?.formatArgs,
        )
        val firstId = feedback?.id ?: 0L
        assertTrue(firstId > 0L)

        viewModel.onAdbGrantCommandClicked(GrantCommandType.ACCESS_RESTRICTED_SETTINGS) { command ->
            copiedCommands.add(command)
        }
        val secondFeedback = requireUiState().autoAccessibility.feedback
        assertEquals(R.string.feedback_adb_command_copied_shell, secondFeedback?.messageRes)
        assertTrue((secondFeedback?.id ?: 0L) > firstId)
    }

    @Test
    fun `engineReliability uiState reflects all 6 Wave 3A settings flows`() = runTest {
        val customHumanizer = HumanizerProfile(
            enabled = true,
            positionOffsetPx = 20,
            durationJitterPercent = 30,
            pauseJitterPercent = 40,
            bezierEnabled = false,
            bezierCurvatureRatio = 0.25f,
        )
        val customTouchGrace = TouchGracePauseSettings(enabled = true, pauseDurationMs = 4_000L)
        val customWatchdog = FreezeWatchdogSettings(
            enabled = true,
            timeoutSeconds = 120,
            recoveryGroupId = 77L,
            pauseOnFreeze = false,
        )
        val customStepConfirm = StepConfirmSettings(enabled = true, maxWaitMs = 5_000L)
        val customSafetyGuard = SafetyGuardSettings(
            enabled = true,
            watchedCounterName = "Coins",
            maxCounterValue = 2_500.5,
            stopOnCap = false,
        )

        collectUiState()
        adaptiveFpsEnabledFlow.value = false
        humanizerProfileFlow.value = customHumanizer
        touchGracePauseSettingsFlow.value = customTouchGrace
        freezeWatchdogSettingsFlow.value = customWatchdog
        stepConfirmSettingsFlow.value = customStepConfirm
        safetyGuardSettingsFlow.value = customSafetyGuard

        assertEquals(
            EngineReliabilityUiState(
                isAdaptiveFpsEnabled = false,
                humanizer = customHumanizer,
                touchGracePause = customTouchGrace,
                freezeWatchdog = customWatchdog,
                stepConfirm = customStepConfirm,
                safetyGuard = customSafetyGuard,
            ),
            requireUiState().engineReliability,
        )
    }

    @Test
    fun `toggleAdaptiveFps delegates to settingsRepository`() {
        viewModel.toggleAdaptiveFps()

        verify(exactly = 1) { mockSettingsRepository.toggleAdaptiveFps() }
    }

    @Test
    fun `humanizer updates clamp ranges ignore invalid inputs and preserve bezierCurvatureRatio`() {
        humanizerProfileFlow.value = HumanizerProfile(
            enabled = false,
            positionOffsetPx = 12,
            durationJitterPercent = 15,
            pauseJitterPercent = 20,
            bezierEnabled = true,
            bezierCurvatureRatio = 0.25f,
        )

        viewModel.setHumanizerPositionOffset("")
        viewModel.setHumanizerPositionOffset("abc")
        viewModel.setHumanizerPositionOffset(".")
        viewModel.setHumanizerDurationJitter("12.5")
        viewModel.setHumanizerPauseJitter("999999999999999999999999")
        verify(exactly = 0) { mockSettingsRepository.setHumanizerProfile(any()) }

        viewModel.setHumanizerEnabled(true)
        viewModel.setHumanizerPositionOffset("999")
        viewModel.setHumanizerDurationJitter("-10")
        viewModel.setHumanizerPauseJitter("150")
        viewModel.setHumanizerBezierEnabled(false)

        verify(exactly = 1) {
            mockSettingsRepository.setHumanizerProfile(
                HumanizerProfile(
                    enabled = true,
                    positionOffsetPx = 64,
                    durationJitterPercent = 0,
                    pauseJitterPercent = 100,
                    bezierEnabled = false,
                    bezierCurvatureRatio = 0.25f,
                )
            )
        }
    }

    @Test
    fun `touch grace pause toggles clamps duration and ignores invalid inputs`() {
        touchGracePauseSettingsFlow.value = TouchGracePauseSettings(enabled = false, pauseDurationMs = 2_500L)

        viewModel.setTouchGracePauseDurationMs("")
        viewModel.setTouchGracePauseDurationMs("abc")
        viewModel.setTouchGracePauseDurationMs(".")
        viewModel.setTouchGracePauseDurationMs("999999999999999999999999")
        verify(exactly = 0) { mockSettingsRepository.setTouchGracePauseSettings(any()) }

        viewModel.setTouchGracePauseEnabled(true)
        viewModel.setTouchGracePauseDurationMs("100")
        verify(exactly = 1) {
            mockSettingsRepository.setTouchGracePauseSettings(
                TouchGracePauseSettings(enabled = true, pauseDurationMs = 500L)
            )
        }

        viewModel.setTouchGracePauseDurationMs("50000")
        verify(exactly = 1) {
            mockSettingsRepository.setTouchGracePauseSettings(
                TouchGracePauseSettings(enabled = true, pauseDurationMs = 10_000L)
            )
        }
    }

    @Test
    fun `freeze watchdog updates clamp timeout ignore invalid inputs and preserve recoveryGroupId`() {
        freezeWatchdogSettingsFlow.value = FreezeWatchdogSettings(
            enabled = false,
            timeoutSeconds = 45,
            recoveryGroupId = 99L,
            pauseOnFreeze = true,
        )

        viewModel.setFreezeWatchdogTimeoutSeconds("")
        viewModel.setFreezeWatchdogTimeoutSeconds("abc")
        viewModel.setFreezeWatchdogTimeoutSeconds(".")
        viewModel.setFreezeWatchdogTimeoutSeconds("999999999999999999999999")
        verify(exactly = 0) { mockSettingsRepository.setFreezeWatchdogSettings(any()) }

        viewModel.setFreezeWatchdogEnabled(true)
        viewModel.setFreezeWatchdogTimeoutSeconds("1")
        viewModel.setFreezeWatchdogPauseOnFreeze(false)
        verify(exactly = 1) {
            mockSettingsRepository.setFreezeWatchdogSettings(
                FreezeWatchdogSettings(
                    enabled = true,
                    timeoutSeconds = 5,
                    recoveryGroupId = 99L,
                    pauseOnFreeze = false,
                )
            )
        }

        viewModel.setFreezeWatchdogTimeoutSeconds("900")
        verify(exactly = 1) {
            mockSettingsRepository.setFreezeWatchdogSettings(
                FreezeWatchdogSettings(
                    enabled = true,
                    timeoutSeconds = 600,
                    recoveryGroupId = 99L,
                    pauseOnFreeze = false,
                )
            )
        }
    }

    @Test
    fun `step confirm toggles clamps maxWaitMs and ignores invalid inputs`() {
        stepConfirmSettingsFlow.value = StepConfirmSettings(enabled = false, maxWaitMs = 3_000L)

        viewModel.setStepConfirmMaxWaitMs("")
        viewModel.setStepConfirmMaxWaitMs("abc")
        viewModel.setStepConfirmMaxWaitMs(".")
        viewModel.setStepConfirmMaxWaitMs("999999999999999999999999")
        verify(exactly = 0) { mockSettingsRepository.setStepConfirmSettings(any()) }

        viewModel.setStepConfirmEnabled(true)
        viewModel.setStepConfirmMaxWaitMs("50")
        verify(exactly = 1) {
            mockSettingsRepository.setStepConfirmSettings(
                StepConfirmSettings(enabled = true, maxWaitMs = 250L)
            )
        }

        viewModel.setStepConfirmMaxWaitMs("99999")
        verify(exactly = 1) {
            mockSettingsRepository.setStepConfirmSettings(
                StepConfirmSettings(enabled = true, maxWaitMs = 30_000L)
            )
        }
    }

    @Test
    fun `safety guard trims counter name clamps negative maxCounterValue and ignores invalid decimals`() {
        safetyGuardSettingsFlow.value = SafetyGuardSettings(
            enabled = false,
            watchedCounterName = "",
            maxCounterValue = 100.0,
            stopOnCap = true,
        )

        viewModel.setSafetyGuardMaxCounterValue("")
        viewModel.setSafetyGuardMaxCounterValue("abc")
        viewModel.setSafetyGuardMaxCounterValue(".")
        viewModel.setSafetyGuardMaxCounterValue("NaN")
        viewModel.setSafetyGuardMaxCounterValue("Infinity")
        viewModel.setSafetyGuardMaxCounterValue("-Infinity")
        viewModel.setSafetyGuardMaxCounterValue("1e309")
        verify(exactly = 0) { mockSettingsRepository.setSafetyGuardSettings(any()) }

        viewModel.setSafetyGuardEnabled(true)
        viewModel.setSafetyGuardWatchedCounterName("  Coins Spent  ")
        viewModel.setSafetyGuardMaxCounterValue("-50.5")
        viewModel.setSafetyGuardStopOnCap(false)
        verify(exactly = 1) {
            mockSettingsRepository.setSafetyGuardSettings(
                SafetyGuardSettings(
                    enabled = true,
                    watchedCounterName = "Coins Spent",
                    maxCounterValue = 0.0,
                    stopOnCap = false,
                )
            )
        }

        viewModel.setSafetyGuardMaxCounterValue("1234.5")
        verify(exactly = 1) {
            mockSettingsRepository.setSafetyGuardSettings(
                SafetyGuardSettings(
                    enabled = true,
                    watchedCounterName = "Coins Spent",
                    maxCounterValue = 1234.5,
                    stopOnCap = false,
                )
            )
        }

        val normalizedZeroSlot = mutableListOf<SafetyGuardSettings>()
        viewModel.setSafetyGuardMaxCounterValue("-0.0")
        verify(exactly = 2) {
            mockSettingsRepository.setSafetyGuardSettings(
                match {
                    val matches = it == SafetyGuardSettings(
                        enabled = true,
                        watchedCounterName = "Coins Spent",
                        maxCounterValue = 0.0,
                        stopOnCap = false,
                    )
                    if (matches) normalizedZeroSlot.add(it)
                    matches
                }
            )
        }
        assertEquals(0.0.toRawBits(), normalizedZeroSlot.last().maxCounterValue.toRawBits())
    }

    @Test
    fun `engineReliability uiState reflects miniHudPinnedCounterNameFlow`() = runTest {
        collectUiState()
        assertEquals("", requireUiState().engineReliability.miniHudPinnedCounterName)

        miniHudPinnedCounterNameFlow.value = "Coins"
        assertEquals("Coins", requireUiState().engineReliability.miniHudPinnedCounterName)

        miniHudPinnedCounterNameFlow.value = ""
        assertEquals("", requireUiState().engineReliability.miniHudPinnedCounterName)
    }

    @Test
    fun `setMiniHudPinnedCounterName trims whitespace before persisting`() {
        viewModel.setMiniHudPinnedCounterName("  Coins Earned  ")
        viewModel.setMiniHudPinnedCounterName("   ")

        verify(exactly = 1) { mockSettingsRepository.setMiniHudPinnedCounterName("Coins Earned") }
        verify(exactly = 1) { mockSettingsRepository.setMiniHudPinnedCounterName("") }
    }

    private fun createViewModel(): SettingsViewModel =
        SettingsViewModel(
            context = mockContext,
            qualityRepository = mockQualityRepository,
            revenueRepository = mockRevenueRepository,
            settingsRepository = mockSettingsRepository,
            servicePermissions = mockServicePermissions,
            autoAccessibilityEnabler = mockAutoAccessibilityEnabler,
            shizukuGranter = mockShizukuGranter,
            wirelessGranter = mockWirelessGranter,
            appVersionProvider = mockAppVersionProvider,
        )

    private fun mockPermissionsStates(states: List<ServicePermissionState>) {
        every { mockServicePermissions.getStates() } returns states
    }

    private fun TestScope.collectUiState() {
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
    }

    private fun requireUiState(): SettingsUiState =
        checkNotNull(viewModel.uiState.value)

    private companion object {
        const val PACKAGE_NAME = "com.buzbuz.smartautoclicker.debug"
        const val APP_VERSION = "1.2.3 - FDroid - $PACKAGE_NAME"
        const val PRICE = "4.99 €"
        val PURCHASE = ProPurchase(orderId = "GPA.1234", purchaseTimeMs = 1_000L)
        val GRACE_PERIOD = ProStatus.GracePeriod(
            purchase = PURCHASE,
            lastVerifiedMs = 1_000L,
            missingSinceMs = 2_000L,
            graceEndMs = 3_000L,
            isInstalledFromPlay = true,
        )
    }
}
