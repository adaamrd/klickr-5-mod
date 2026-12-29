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
import android.graphics.Point
import android.net.Uri

import androidx.activity.ComponentActivity

import com.buzbuz.smartautoclicker.core.base.identifier.Identifier
import com.buzbuz.smartautoclicker.core.base.workarounds.isImpactedByInputBlock
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.AndroidUserInfo
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.MultiUserActionResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuMultiUserManager
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentOverlayLauncher
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentConfig
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiClientResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderClient
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LoopbackBridgeController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineRoutineStep
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutineEngine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RoutineJsonCodec
import com.buzbuz.smartautoclicker.core.common.backup.BackupRepository
import com.buzbuz.smartautoclicker.core.common.backup.model.BackupError
import com.buzbuz.smartautoclicker.core.common.backup.model.BackupFileInfo
import com.buzbuz.smartautoclicker.core.common.backup.model.ExportProgress
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnableResult
import com.buzbuz.smartautoclicker.core.common.permissions.domain.AutoAccessibilityEnabler
import com.buzbuz.smartautoclicker.core.common.permissions.domain.HYPEROS_SECURITY_GUIDANCE
import com.buzbuz.smartautoclicker.core.common.quality.domain.QualityRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.IRevenueRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProDiagnostics
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProPurchase
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.ProStatus
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfig
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfigManager
import com.buzbuz.smartautoclicker.core.domain.SmartRepository
import com.buzbuz.smartautoclicker.core.domain.model.scenario.Scenario
import com.buzbuz.smartautoclicker.core.dumb.domain.IDumbRepository
import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbScenario
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerPreset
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
import kotlinx.coroutines.flow.flowOf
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
    private val volumeKeyToggleEnabledFlow = MutableStateFlow(false)
    private val humanizerProfileFlow = MutableStateFlow(HumanizerProfile())
    private val touchGracePauseSettingsFlow = MutableStateFlow(TouchGracePauseSettings())
    private val freezeWatchdogSettingsFlow = MutableStateFlow(FreezeWatchdogSettings())
    private val stepConfirmSettingsFlow = MutableStateFlow(StepConfirmSettings())
    private val safetyGuardSettingsFlow = MutableStateFlow(SafetyGuardSettings())
    private val miniHudPinnedCounterNameFlow = MutableStateFlow("")
    private val smartScenariosFlow = MutableStateFlow<List<Scenario>>(emptyList())
    private val dumbScenariosFlow = MutableStateFlow<List<DumbScenario>>(emptyList())
    private val shizukuStatusFlow = MutableStateFlow(ShizukuStatus.NOT_INSTALLED)
    private val wirelessStateFlow = MutableStateFlow<WirelessPairingState>(WirelessPairingState.Idle)
    private val privacySettingRequiredFlow = MutableStateFlow(false)
    private val proStatusFlow = MutableStateFlow<ProStatus>(ProStatus.NotPurchased(PRICE))
    private val aiAgentConfigFlow = MutableStateFlow(AiAgentConfig())
    private val aiServiceAttachedFlow = MutableStateFlow(false)
    private val aiLiveRunStateFlow = MutableStateFlow<AgentRunState>(AgentRunState.Idle)
    private val aiRoutineRunStateFlow = MutableStateFlow<AgentRunState>(AgentRunState.Idle)
    private val aiBridgeRunningFlow = MutableStateFlow(false)
    private val aiBridgeBoundPortFlow = MutableStateFlow<Int?>(null)

    private var fakeApiKey: String? = null
    private var fakeBearerToken: String? = null
    private var fakeTokenCounter = 0

    private val mockContext: Context = mockk(relaxed = true)
    private val mockQualityRepository: QualityRepository = mockk(relaxed = true)
    private val mockRevenueRepository: IRevenueRepository = mockk(relaxed = true)
    private val mockSettingsRepository: SettingsRepository = mockk(relaxed = true)
    private val mockServicePermissions: ServicePermissionsUseCase = mockk()
    private val mockAutoAccessibilityEnabler: AutoAccessibilityEnabler = mockk(relaxed = true)
    private val mockShizukuGranter: ShizukuPrivilegeGranter = mockk(relaxed = true)
    private val mockWirelessGranter: WirelessAdbPrivilegeGranter = mockk(relaxed = true)
    private val mockAppVersionProvider: AppVersionProvider = mockk()
    private val mockShizukuMultiUserManager: ShizukuMultiUserManager = mockk(relaxed = true)
    private val mockBackupRepository: BackupRepository = mockk(relaxed = true)
    private val mockSmartRepository: SmartRepository = mockk(relaxed = true)
    private val mockDumbRepository: IDumbRepository = mockk(relaxed = true)
    private val mockDisplayConfigManager: DisplayConfigManager = mockk(relaxed = true)
    private val mockSyncFileWriter: SyncFileWriter = mockk(relaxed = true)
    private val mockAgentConfigStore: AgentConfigStore = mockk(relaxed = true)
    private val mockAgentSecretVault: AgentSecretVault = mockk(relaxed = true)
    private val mockAiProviderClient: AiProviderClient = mockk(relaxed = true)
    private val mockRoutineJsonCodec: RoutineJsonCodec = mockk(relaxed = true)
    private val mockAgentServiceBridge: AgentServiceBridge = mockk(relaxed = true)
    private val mockOfflineUiRoutineEngine: OfflineUiRoutineEngine = mockk(relaxed = true)
    private val mockLiveAiAgentController: LiveAiAgentController = mockk(relaxed = true)
    private val mockLoopbackBridgeController: LoopbackBridgeController = mockk(relaxed = true)
    private val mockAgentOverlayLauncher: AgentOverlayLauncher = mockk(relaxed = true)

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
        every { mockSettingsRepository.isVolumeKeyToggleEnabledFlow } returns volumeKeyToggleEnabledFlow
        every { mockSettingsRepository.isVolumeKeyToggleEnabled() } answers { volumeKeyToggleEnabledFlow.value }
        every { mockSettingsRepository.humanizerProfileFlow } returns humanizerProfileFlow
        every { mockSettingsRepository.touchGracePauseSettingsFlow } returns touchGracePauseSettingsFlow
        every { mockSettingsRepository.freezeWatchdogSettingsFlow } returns freezeWatchdogSettingsFlow
        every { mockSettingsRepository.stepConfirmSettingsFlow } returns stepConfirmSettingsFlow
        every { mockSettingsRepository.safetyGuardSettingsFlow } returns safetyGuardSettingsFlow
        every { mockSettingsRepository.miniHudPinnedCounterNameFlow } returns miniHudPinnedCounterNameFlow
        coEvery { mockSettingsRepository.getPersistentCounterNames(any()) } returns emptySet()
        coEvery { mockSettingsRepository.exportSettingsJson() } returns "{\"formatVersion\":1}"
        coEvery { mockSettingsRepository.importSettingsJson(any()) } returns Result.success(Unit)
        every { mockSmartRepository.scenarios } returns smartScenariosFlow
        every { mockDumbRepository.dumbScenarios } returns dumbScenariosFlow
        every { mockDisplayConfigManager.displayConfig } returns DisplayConfig(
            sizePx = mockk<Point>(relaxed = true),
            orientation = 0,
            safeInsetTopPx = 0,
            roundedCorners = emptyMap(),
        )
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

        fakeApiKey = null
        fakeBearerToken = null
        fakeTokenCounter = 0
        every { mockAgentConfigStore.config } returns aiAgentConfigFlow
        coEvery { mockAgentConfigStore.getConfig() } answers { aiAgentConfigFlow.value }
        coEvery { mockAgentConfigStore.updateProvider(any(), any(), any()) } answers {
            val type = firstArg<AiProviderType>()
            val baseUrl = secondArg<String?>() ?: type.defaultBaseUrl
            val modelName = thirdArg<String?>() ?: type.defaultModelName
            aiAgentConfigFlow.value = aiAgentConfigFlow.value.copy(
                providerType = type,
                baseUrl = baseUrl,
                modelName = modelName,
            )
        }
        coEvery { mockAgentConfigStore.updateBaseUrl(any()) } answers {
            aiAgentConfigFlow.value = aiAgentConfigFlow.value.copy(baseUrl = firstArg())
        }
        coEvery { mockAgentConfigStore.updateModelName(any()) } answers {
            aiAgentConfigFlow.value = aiAgentConfigFlow.value.copy(modelName = firstArg())
        }
        coEvery { mockAgentConfigStore.updateMaxSteps(any()) } answers {
            aiAgentConfigFlow.value = aiAgentConfigFlow.value.copy(maxSteps = firstArg())
        }
        coEvery { mockAgentConfigStore.updateBridgeEnabled(any()) } answers {
            aiAgentConfigFlow.value = aiAgentConfigFlow.value.copy(bridgeEnabled = firstArg())
        }
        coEvery { mockAgentConfigStore.updateBridgePort(any()) } answers {
            aiAgentConfigFlow.value = aiAgentConfigFlow.value.copy(bridgePort = firstArg())
        }
        coEvery { mockAgentConfigStore.saveRoutine(any()) } answers {
            val incoming = firstArg<OfflineUiRoutine>()
            val filtered = aiAgentConfigFlow.value.routines.filterNot { it.id == incoming.id }
            aiAgentConfigFlow.value = aiAgentConfigFlow.value.copy(routines = filtered + incoming)
        }
        coEvery { mockAgentConfigStore.deleteRoutine(any()) } answers {
            val id = firstArg<String>()
            aiAgentConfigFlow.value = aiAgentConfigFlow.value.copy(
                routines = aiAgentConfigFlow.value.routines.filterNot { it.id == id }
            )
        }
        every { mockAgentSecretVault.hasApiKey() } answers { !fakeApiKey.isNullOrBlank() }
        every { mockAgentSecretVault.getApiKey() } answers { fakeApiKey }
        every { mockAgentSecretVault.setApiKey(any()) } answers { fakeApiKey = firstArg<String>().trim() }
        every { mockAgentSecretVault.clearApiKey() } answers { fakeApiKey = null }
        every { mockAgentSecretVault.hasBearerToken() } answers { !fakeBearerToken.isNullOrBlank() }
        every { mockAgentSecretVault.getBearerToken() } answers { fakeBearerToken }
        every { mockAgentSecretVault.getOrCreateBearerToken() } answers {
            fakeBearerToken ?: nextFakeBearerToken().also { fakeBearerToken = it }
        }
        every { mockAgentSecretVault.regenerateBearerToken() } answers {
            nextFakeBearerToken().also { fakeBearerToken = it }
        }
        every { mockAgentSecretVault.getMaskedBearerTokenPreview() } answers {
            fakeBearerToken?.let { "••••••••${it.takeLast(4)}" }.orEmpty()
        }
        every { mockAgentServiceBridge.isAttached } returns aiServiceAttachedFlow
        every { mockLiveAiAgentController.state } returns aiLiveRunStateFlow
        every { mockOfflineUiRoutineEngine.state } returns aiRoutineRunStateFlow
        every { mockLoopbackBridgeController.isRunning } returns aiBridgeRunningFlow
        every { mockLoopbackBridgeController.boundPort } returns aiBridgeBoundPortFlow
        every { mockLoopbackBridgeController.start(any()) } answers {
            val port = firstArg<Int>()
            aiBridgeRunningFlow.value = true
            aiBridgeBoundPortFlow.value = port
            Result.success(port)
        }
        every { mockLoopbackBridgeController.stop() } answers {
            aiBridgeRunningFlow.value = false
            aiBridgeBoundPortFlow.value = null
        }
        every { mockAgentOverlayLauncher.isOverlayShowing() } returns false
        every { mockAgentOverlayLauncher.showOverlay() } returns true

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
                "appops set $PACKAGE_NAME PROJECT_MEDIA allow",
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
        assertNull(initialByType[GrantCommandType.PROJECT_MEDIA]?.isVerifiedGranted)

        every { mockAutoAccessibilityEnabler.hasWriteSecureSettingsPermission() } returns true
        viewModel.refreshPermissions()

        val afterSecureGranted = requireUiState().autoAccessibility.adbCommands.associateBy { it.type }
        assertEquals(true, afterSecureGranted[GrantCommandType.WRITE_SECURE_SETTINGS]?.isVerifiedGranted)
        assertNull(afterSecureGranted[GrantCommandType.ACCESS_RESTRICTED_SETTINGS]?.isVerifiedGranted)
        assertNull(afterSecureGranted[GrantCommandType.RUN_ANY_IN_BACKGROUND]?.isVerifiedGranted)
        assertNull(afterSecureGranted[GrantCommandType.PROJECT_MEDIA]?.isVerifiedGranted)

        shizukuStatusFlow.value = ShizukuStatus.READY
        coEvery {
            mockShizukuGranter.grantSinglePrivilege(GrantCommandType.ACCESS_RESTRICTED_SETTINGS)
        } returns PrivilegeGrantResult.Success()

        viewModel.onAdbGrantCommandClicked(GrantCommandType.ACCESS_RESTRICTED_SETTINGS) {}

        val afterSingleAppOp = requireUiState().autoAccessibility.adbCommands.associateBy { it.type }
        assertEquals(true, afterSingleAppOp[GrantCommandType.ACCESS_RESTRICTED_SETTINGS]?.isVerifiedGranted)
        assertNull(afterSingleAppOp[GrantCommandType.RUN_ANY_IN_BACKGROUND]?.isVerifiedGranted)
        assertNull(afterSingleAppOp[GrantCommandType.PROJECT_MEDIA]?.isVerifiedGranted)

        // Shizuku batch grant treats PROJECT_MEDIA as optional/best-effort -> stays unverified!
        coEvery { mockShizukuGranter.grantPrivileges() } returns PrivilegeGrantResult.Success()
        viewModel.grantViaShizuku()

        val afterShizukuBatchGrant = requireUiState().autoAccessibility.adbCommands.associateBy { it.type }
        assertEquals(true, afterShizukuBatchGrant[GrantCommandType.WRITE_SECURE_SETTINGS]?.isVerifiedGranted)
        assertEquals(true, afterShizukuBatchGrant[GrantCommandType.ACCESS_RESTRICTED_SETTINGS]?.isVerifiedGranted)
        assertEquals(true, afterShizukuBatchGrant[GrantCommandType.RUN_ANY_IN_BACKGROUND]?.isVerifiedGranted)
        assertNull(afterShizukuBatchGrant[GrantCommandType.PROJECT_MEDIA]?.isVerifiedGranted)

        // Single grant for PROJECT_MEDIA verifies PROJECT_MEDIA honestly.
        coEvery {
            mockShizukuGranter.grantSinglePrivilege(GrantCommandType.PROJECT_MEDIA)
        } returns PrivilegeGrantResult.Success()
        viewModel.onAdbGrantCommandClicked(GrantCommandType.PROJECT_MEDIA) {}

        val afterSingleProjectMedia = requireUiState().autoAccessibility.adbCommands.associateBy { it.type }
        assertEquals(true, afterSingleProjectMedia[GrantCommandType.PROJECT_MEDIA]?.isVerifiedGranted)
    }

    @Test
    fun `wireless ADB grant verifies all four commands including PROJECT_MEDIA`() = runTest {
        coEvery { mockWirelessGranter.grantWithPairedConnection() } returns PrivilegeGrantResult.Success()
        collectUiState()

        viewModel.grantWirelessAlreadyPaired()

        val byType = requireUiState().autoAccessibility.adbCommands.associateBy { it.type }
        assertEquals(true, byType[GrantCommandType.ACCESS_RESTRICTED_SETTINGS]?.isVerifiedGranted)
        assertEquals(true, byType[GrantCommandType.RUN_ANY_IN_BACKGROUND]?.isVerifiedGranted)
        assertEquals(true, byType[GrantCommandType.PROJECT_MEDIA]?.isVerifiedGranted)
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

    @Test
    fun `toggleVolumeKeyToggle delegates and uiState reflects isVolumeKeyToggleEnabledFlow`() = runTest {
        collectUiState()
        assertFalse(requireUiState().engineReliability.isVolumeKeyToggleEnabled)

        viewModel.toggleVolumeKeyToggle()
        verify(exactly = 1) { mockSettingsRepository.toggleVolumeKeyToggle() }

        volumeKeyToggleEnabledFlow.value = true
        assertTrue(requireUiState().engineReliability.isVolumeKeyToggleEnabled)
    }

    @Test
    fun `setHumanizerPreset applies built-in presets and ignores CUSTOM`() {
        val base = HumanizerProfile(enabled = true, bezierCurvatureRatio = 0.25f)
        humanizerProfileFlow.value = base

        viewModel.setHumanizerPreset(HumanizerPreset.CUSTOM)
        verify(exactly = 0) { mockSettingsRepository.setHumanizerProfile(any()) }

        viewModel.setHumanizerPreset(HumanizerPreset.SUBTLE)
        verify(exactly = 1) { mockSettingsRepository.setHumanizerProfile(HumanizerPreset.SUBTLE.applyTo(base)) }

        viewModel.setHumanizerPreset(HumanizerPreset.BALANCED)
        verify(exactly = 1) { mockSettingsRepository.setHumanizerProfile(HumanizerPreset.BALANCED.applyTo(base)) }

        viewModel.setHumanizerPreset(HumanizerPreset.AGGRESSIVE)
        verify(exactly = 1) { mockSettingsRepository.setHumanizerProfile(HumanizerPreset.AGGRESSIVE.applyTo(base)) }
    }

    @Test
    fun `setFreezeWatchdogRecoveryGroupId maps 0 to -1L sentinel clamps max and ignores invalid inputs`() {
        freezeWatchdogSettingsFlow.value = FreezeWatchdogSettings(enabled = true, timeoutSeconds = 45, recoveryGroupId = 12L)

        viewModel.setFreezeWatchdogRecoveryGroupId("")
        viewModel.setFreezeWatchdogRecoveryGroupId("abc")
        verify(exactly = 0) { mockSettingsRepository.setFreezeWatchdogSettings(any()) }

        viewModel.setFreezeWatchdogRecoveryGroupId("0")
        verify(exactly = 1) {
            mockSettingsRepository.setFreezeWatchdogSettings(
                FreezeWatchdogSettings(enabled = true, timeoutSeconds = 45, recoveryGroupId = -1L)
            )
        }

        viewModel.setFreezeWatchdogRecoveryGroupId("77")
        verify(exactly = 1) {
            mockSettingsRepository.setFreezeWatchdogSettings(
                FreezeWatchdogSettings(enabled = true, timeoutSeconds = 45, recoveryGroupId = 77L)
            )
        }

        viewModel.setFreezeWatchdogRecoveryGroupId("99999999999")
        verify(exactly = 1) {
            mockSettingsRepository.setFreezeWatchdogSettings(
                FreezeWatchdogSettings(
                    enabled = true,
                    timeoutSeconds = 45,
                    recoveryGroupId = FREEZE_WATCHDOG_RECOVERY_GROUP_MAX,
                )
            )
        }
    }

    @Test
    fun `persistent counters load per scenario and save trimmed deduplicated names`() = runTest {
        smartScenariosFlow.value = listOf(
            Scenario(id = Identifier(databaseId = 1L), name = "Match", detectionQuality = 1000),
            Scenario(id = Identifier(databaseId = 2L), name = "Daily", detectionQuality = 1000),
        )
        coEvery { mockSettingsRepository.getPersistentCounterNames(1L) } returns setOf("Coins")
        coEvery { mockSettingsRepository.getPersistentCounterNames(2L) } returns setOf("Wins", "Streak")
        collectUiState()

        viewModel.openPersistentCountersDialog()
        assertEquals(1L, requireUiState().persistentCounters.selectedScenarioId)
        assertEquals(setOf("Coins"), requireUiState().persistentCounters.counterNames)

        viewModel.selectPersistentCounterScenario(2L)
        assertEquals(2L, requireUiState().persistentCounters.selectedScenarioId)
        assertEquals(setOf("Wins", "Streak"), requireUiState().persistentCounters.counterNames)

        viewModel.savePersistentCounterNames(2L, "  Coins , Wins , , Coins , Draws  ")
        coVerify(exactly = 1) {
            mockSettingsRepository.setPersistentCounterNames(2L, setOf("Coins", "Wins", "Draws"))
        }
        assertEquals(setOf("Coins", "Wins", "Draws"), requireUiState().persistentCounters.counterNames)
        assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_persistent_counters_saved,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )
    }

    @Test
    fun `refreshSecondaryUsers handles ready users ShizukuNotReady and failure`() = runTest {
        val loadedUsers = listOf(
            AndroidUserInfo(id = 10, name = "security space", flagsHex = "413", isRunning = true),
            AndroidUserInfo(id = 11, name = "Island", flagsHex = "10b0", isRunning = false),
        )
        collectUiState()

        // Not ready upfront
        shizukuStatusFlow.value = ShizukuStatus.NOT_RUNNING
        viewModel.refreshSecondaryUsers()
        coVerify(exactly = 0) { mockShizukuMultiUserManager.listSecondaryUsers() }
        assertEquals(
            R.string.feedback_multi_user_shizuku_not_ready,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )

        // Ready -> UsersLoaded
        shizukuStatusFlow.value = ShizukuStatus.READY
        coEvery { mockShizukuMultiUserManager.listSecondaryUsers() } returns
            MultiUserActionResult.UsersLoaded(loadedUsers)
        viewModel.refreshSecondaryUsers()
        assertEquals(loadedUsers, requireUiState().multiUser.users)
        assertTrue(requireUiState().multiUser.hasLoadedUsers)
        assertEquals(FeedbackTone.INFO, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(listOf(FeedbackArg.Number(2)), requireUiState().autoAccessibility.feedback?.formatArgs)

        // Ready -> ShizukuNotReady from manager
        coEvery { mockShizukuMultiUserManager.listSecondaryUsers() } returns MultiUserActionResult.ShizukuNotReady
        viewModel.refreshSecondaryUsers()
        assertEquals(FeedbackTone.WARNING, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_multi_user_shizuku_not_ready,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )

        // Ready -> Failed
        coEvery { mockShizukuMultiUserManager.listSecondaryUsers() } returns MultiUserActionResult.Failed("Boom")
        viewModel.refreshSecondaryUsers()
        assertEquals(FeedbackTone.ERROR, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_multi_user_action_failed,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )
    }

    @Test
    fun `installAndGrantForUser surfaces success ShizukuNotReady and failure`() = runTest {
        shizukuStatusFlow.value = ShizukuStatus.READY
        collectUiState()

        coEvery { mockShizukuMultiUserManager.installAndGrantForUser(10) } returns
            MultiUserActionResult.Success("Installed (PROJECT_MEDIA skipped).")
        viewModel.installAndGrantForUser(10)
        assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            listOf(FeedbackArg.Text("Installed (PROJECT_MEDIA skipped).")),
            requireUiState().autoAccessibility.feedback?.formatArgs,
        )

        coEvery { mockShizukuMultiUserManager.installAndGrantForUser(10) } returns
            MultiUserActionResult.Failed("Denied")
        viewModel.installAndGrantForUser(10)
        assertEquals(FeedbackTone.ERROR, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_multi_user_action_failed,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )
    }

    @Test
    fun `syncSettingsToUser guards stopped users writes JSON and copies to running user`() = runTest {
        shizukuStatusFlow.value = ShizukuStatus.READY
        coEvery { mockShizukuMultiUserManager.listSecondaryUsers() } returns MultiUserActionResult.UsersLoaded(
            listOf(
                AndroidUserInfo(id = 10, name = "security space", flagsHex = "413", isRunning = true),
                AndroidUserInfo(id = 11, name = "Island", flagsHex = "10b0", isRunning = false),
            )
        )
        coEvery {
            mockSyncFileWriter.writeTextFile(
                SyncFileWriter.SYNC_SETTINGS_FILE_NAME,
                SyncFileWriter.MIME_JSON,
                "{\"formatVersion\":1}",
            )
        } returns Result.success(Unit)
        coEvery {
            mockShizukuMultiUserManager.copySyncFileToUser(SyncFileWriter.SYNC_SETTINGS_FILE_NAME, 10)
        } returns MultiUserActionResult.Success()
        collectUiState()
        viewModel.refreshSecondaryUsers()

        // Stopped user -> rejected early
        viewModel.syncSettingsToUser(11)
        coVerify(exactly = 0) { mockSyncFileWriter.writeTextFile(any(), any(), any()) }
        coVerify(exactly = 0) { mockShizukuMultiUserManager.copySyncFileToUser(any(), 11) }
        assertEquals(FeedbackTone.WARNING, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_multi_user_user_stopped,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )

        // Running user -> exports, writes, and copies
        viewModel.syncSettingsToUser(10)
        coVerify(exactly = 1) {
            mockSyncFileWriter.writeTextFile(
                SyncFileWriter.SYNC_SETTINGS_FILE_NAME,
                SyncFileWriter.MIME_JSON,
                "{\"formatVersion\":1}",
            )
        }
        coVerify(exactly = 1) {
            mockShizukuMultiUserManager.copySyncFileToUser(SyncFileWriter.SYNC_SETTINGS_FILE_NAME, 10)
        }
        assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_multi_user_settings_synced,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )
    }

    @Test
    fun `syncScenariosToUser handles empty scenarios success export error and stopped guard`() = runTest {
        shizukuStatusFlow.value = ShizukuStatus.READY
        coEvery { mockShizukuMultiUserManager.listSecondaryUsers() } returns MultiUserActionResult.UsersLoaded(
            listOf(
                AndroidUserInfo(id = 10, name = "security space", flagsHex = "413", isRunning = true),
                AndroidUserInfo(id = 11, name = "Island", flagsHex = "10b0", isRunning = false),
            )
        )
        collectUiState()
        viewModel.refreshSecondaryUsers()

        // Stopped user guard
        viewModel.syncScenariosToUser(11)
        assertEquals(
            R.string.feedback_multi_user_user_stopped,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )

        // Empty scenarios guard
        smartScenariosFlow.value = emptyList()
        dumbScenariosFlow.value = emptyList()
        viewModel.syncScenariosToUser(10)
        coVerify(exactly = 0) { mockBackupRepository.exportScenarios(any(), any(), any(), any()) }
        assertEquals(FeedbackTone.WARNING, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_multi_user_no_scenarios,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )

        // Export error discards destination and does not copy
        var discarded = false
        var finalized = false
        val fakeUri = mockk<Uri>(relaxed = true)
        val destination = SyncDestination(
            uri = fakeUri,
            finalize = { finalized = true },
            discard = { discarded = true },
        )
        smartScenariosFlow.value = listOf(
            Scenario(id = Identifier(databaseId = 7L), name = "Farm", detectionQuality = 1000)
        )
        dumbScenariosFlow.value = listOf(
            DumbScenario(
                id = Identifier(databaseId = 9L),
                name = "Tap",
                repeatCount = 1,
                isRepeatInfinite = false,
                maxDurationMin = 5,
                isDurationInfinite = false,
                randomize = false,
            )
        )
        coEvery {
            mockSyncFileWriter.prepareDestination(SyncFileWriter.SYNC_SCENARIOS_FILE_NAME, SyncFileWriter.MIME_ZIP)
        } returns Result.success(destination)
        every {
            mockBackupRepository.exportScenarios(fakeUri, listOf(9L), listOf(7L), any())
        } returns flowOf(ExportProgress.Error(BackupError.WRITE_FAILED))

        viewModel.syncScenariosToUser(10)
        assertTrue(discarded)
        assertFalse(finalized)
        coVerify(exactly = 0) { mockShizukuMultiUserManager.copySyncFileToUser(any(), any()) }
        assertEquals(FeedbackTone.ERROR, requireUiState().autoAccessibility.feedback?.tone)

        // Export success finalizes and copies
        discarded = false
        finalized = false
        every {
            mockBackupRepository.exportScenarios(fakeUri, listOf(9L), listOf(7L), any())
        } returns flowOf(
            ExportProgress.Done(
                file = BackupFileInfo(
                    uri = fakeUri,
                    name = "klickr_scenarios.zip",
                    sizeBytes = 123L,
                    createdAtMs = null,
                    location = "Download/KlickrSync",
                ),
                scenarioCount = 2,
            )
        )
        coEvery {
            mockShizukuMultiUserManager.copySyncFileToUser(SyncFileWriter.SYNC_SCENARIOS_FILE_NAME, 10)
        } returns MultiUserActionResult.Success()

        viewModel.syncScenariosToUser(10)
        assertTrue(finalized)
        assertFalse(discarded)
        coVerify(exactly = 1) {
            mockShizukuMultiUserManager.copySyncFileToUser(SyncFileWriter.SYNC_SCENARIOS_FILE_NAME, 10)
        }
        assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_multi_user_scenarios_synced,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )
        assertEquals(
            listOf(FeedbackArg.Number(2), FeedbackArg.Number(10)),
            requireUiState().autoAccessibility.feedback?.formatArgs,
        )
    }

    @Test
    fun `importSettingsJsonFromUri handles success and repository error`() = runTest {
        val fakeUri = mockk<Uri>(relaxed = true)
        collectUiState()

        coEvery { mockSyncFileWriter.readUtf8FromUri(fakeUri) } returns Result.success("{\"formatVersion\":1}")
        coEvery { mockSettingsRepository.importSettingsJson("{\"formatVersion\":1}") } returns Result.success(Unit)
        viewModel.importSettingsJsonFromUri(fakeUri)
        assertEquals(FeedbackTone.SUCCESS, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_multi_user_settings_imported,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )

        coEvery { mockSettingsRepository.importSettingsJson(any()) } returns
            Result.failure(IllegalArgumentException("Unsupported format"))
        viewModel.importSettingsJsonFromUri(fakeUri)
        assertEquals(FeedbackTone.ERROR, requireUiState().autoAccessibility.feedback?.tone)
        assertEquals(
            R.string.feedback_multi_user_settings_import_failed,
            requireUiState().autoAccessibility.feedback?.messageRes,
        )
    }

    @Test
    fun `selectAiProvider updates provider with default baseUrl and modelName`() = runTest {
        collectUiState()

        viewModel.selectAiProvider(AiProviderType.OPENAI_COMPATIBLE)
        assertEquals(AiProviderType.OPENAI_COMPATIBLE, requireUiState().aiAgent.providerType)
        assertEquals(AiProviderType.OPENAI_COMPATIBLE.defaultBaseUrl, requireUiState().aiAgent.baseUrl)
        assertEquals(AiProviderType.OPENAI_COMPATIBLE.defaultModelName, requireUiState().aiAgent.modelName)

        viewModel.selectAiProvider(AiProviderType.LOCAL_TERMUX)
        assertEquals(AiProviderType.LOCAL_TERMUX, requireUiState().aiAgent.providerType)
        assertEquals(AiProviderType.LOCAL_TERMUX.defaultBaseUrl, requireUiState().aiAgent.baseUrl)
        assertEquals(AiProviderType.LOCAL_TERMUX.defaultModelName, requireUiState().aiAgent.modelName)
    }

    @Test
    fun `updateAiMaxSteps clamps to 1 through 50`() = runTest {
        collectUiState()

        viewModel.updateAiMaxSteps(0)
        assertEquals(1, requireUiState().aiAgent.maxSteps)

        viewModel.updateAiMaxSteps(-10)
        assertEquals(1, requireUiState().aiAgent.maxSteps)

        viewModel.updateAiMaxSteps(250)
        assertEquals(50, requireUiState().aiAgent.maxSteps)

        viewModel.updateAiMaxSteps(22)
        assertEquals(22, requireUiState().aiAgent.maxSteps)
    }

    @Test
    fun `saveAiApiKey and clearAiApiKey never expose raw key in uiState or feedback`() = runTest {
        val rawKey = "AIzaSy-TopSecretApiKey-987654321"
        collectUiState()
        assertFalse(requireUiState().aiAgent.hasApiKey)

        // Blank input warns and does not store or clear
        viewModel.saveAiApiKey("   ")
        assertFalse(requireUiState().aiAgent.hasApiKey)
        assertEquals(R.string.feedback_ai_agent_api_key_empty, requireUiState().aiAgent.feedback?.messageRes)
        assertEquals(FeedbackTone.WARNING, requireUiState().aiAgent.feedback?.tone)

        // Save trims key, flips hasApiKey, and leaks zero key characters in state or feedback
        viewModel.saveAiApiKey("  $rawKey  ")
        val afterSave = requireUiState().aiAgent
        assertTrue(afterSave.hasApiKey)
        assertEquals(rawKey, fakeApiKey)
        assertEquals(R.string.feedback_ai_agent_api_key_saved, afterSave.feedback?.messageRes)
        assertEquals(FeedbackTone.SUCCESS, afterSave.feedback?.tone)
        assertFalse(afterSave.toString().contains(rawKey))
        assertFalse(afterSave.feedback.toString().contains(rawKey))

        // Blank input after save must not wipe existing key
        viewModel.saveAiApiKey("")
        assertTrue(requireUiState().aiAgent.hasApiKey)

        // Clear removes key and flips hasApiKey back to false
        viewModel.clearAiApiKey()
        val afterClear = requireUiState().aiAgent
        assertFalse(afterClear.hasApiKey)
        assertNull(fakeApiKey)
        assertEquals(R.string.feedback_ai_agent_api_key_cleared, afterClear.feedback?.messageRes)
        assertEquals(FeedbackTone.INFO, afterClear.feedback?.tone)
    }

    @Test
    fun `testAiConnection scrubs echoed API key and bearer token from feedback`() = runTest {
        val rawKey = "sk-SuperSecretKey-ABCD1234"
        val rawToken = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        fakeBearerToken = rawToken
        collectUiState()

        // Missing API key on Gemini warns without calling client
        viewModel.testAiConnection()
        coVerify(exactly = 0) { mockAiProviderClient.testConnection(any(), any()) }
        assertEquals(R.string.feedback_ai_agent_api_key_required, requireUiState().aiAgent.feedback?.messageRes)

        // Echoed secret inside Error message is scrubbed
        viewModel.saveAiApiKey(rawKey)
        coEvery { mockAiProviderClient.testConnection(any(), rawKey) } returns
            AiClientResult.Error("HTTP 401 rejected key $rawKey with token $rawToken")
        viewModel.testAiConnection()
        val errFeedback = requireUiState().aiAgent.feedback
        assertEquals(FeedbackTone.ERROR, errFeedback?.tone)
        assertEquals(R.string.feedback_ai_agent_test_failed, errFeedback?.messageRes)
        assertFalse(errFeedback.toString().contains(rawKey))
        assertFalse(errFeedback.toString().contains(rawToken))
        assertEquals(
            listOf(FeedbackArg.Text("HTTP 401 rejected key [REDACTED] with token [REDACTED]")),
            errFeedback?.formatArgs,
        )
        assertFalse(requireUiState().aiAgent.isTestingConnection)

        // Echoed secret inside Success message is scrubbed too
        coEvery { mockAiProviderClient.testConnection(any(), rawKey) } returns
            AiClientResult.Success("OK key=$rawKey")
        viewModel.testAiConnection()
        val okFeedback = requireUiState().aiAgent.feedback
        assertEquals(FeedbackTone.SUCCESS, okFeedback?.tone)
        assertFalse(okFeedback.toString().contains(rawKey))
        assertEquals(listOf(FeedbackArg.Text("OK key=[REDACTED]")), okFeedback?.formatArgs)

        // LOCAL_TERMUX allows testing without API key
        viewModel.clearAiApiKey()
        viewModel.selectAiProvider(AiProviderType.LOCAL_TERMUX)
        coEvery { mockAiProviderClient.testConnection(any(), null) } returns AiClientResult.Success("OK (local)")
        viewModel.testAiConnection()
        assertEquals(FeedbackTone.SUCCESS, requireUiState().aiAgent.feedback?.tone)
        assertEquals(listOf(FeedbackArg.Text("OK (local)")), requireUiState().aiAgent.feedback?.formatArgs)
    }

    @Test
    fun `setAiBridgeEnabled ON creates token starts bridge and OFF stops bridge`() = runTest {
        collectUiState()
        assertFalse(requireUiState().aiAgent.bridgeEnabled)
        assertFalse(requireUiState().aiAgent.bridgeRunning)
        assertFalse(requireUiState().aiAgent.hasBearerToken)

        viewModel.setAiBridgeEnabled(true)
        val afterOn = requireUiState().aiAgent
        val createdToken = checkNotNull(fakeBearerToken)
        assertTrue(afterOn.bridgeEnabled)
        assertTrue(afterOn.bridgeRunning)
        assertEquals(18765, afterOn.bridgeBoundPort)
        assertTrue(afterOn.hasBearerToken)
        assertEquals("••••••••${createdToken.takeLast(4)}", afterOn.maskedBearerTokenPreview)
        assertFalse(afterOn.toString().contains(createdToken))
        assertFalse(afterOn.feedback.toString().contains(createdToken))
        verify(exactly = 1) { mockLoopbackBridgeController.start(18765) }

        viewModel.setAiBridgeEnabled(false)
        val afterOff = requireUiState().aiAgent
        assertFalse(afterOff.bridgeEnabled)
        assertFalse(afterOff.bridgeRunning)
        assertNull(afterOff.bridgeBoundPort)
        verify(exactly = 1) { mockLoopbackBridgeController.stop() }
    }

    @Test
    fun `setAiBridgeEnabled rolls back flag when bridge fails to bind`() = runTest {
        every { mockLoopbackBridgeController.start(any()) } returns
            Result.failure(IllegalStateException("Port busy"))
        collectUiState()

        viewModel.setAiBridgeEnabled(true)
        val state = requireUiState().aiAgent
        assertFalse(state.bridgeEnabled)
        assertFalse(state.bridgeRunning)
        assertEquals(FeedbackTone.ERROR, state.feedback?.tone)
        assertEquals(R.string.feedback_ai_agent_bridge_start_failed, state.feedback?.messageRes)
    }

    @Test
    fun `updateAiBridgePort clamps to 1024 through 65535 and restarts running bridge`() = runTest {
        collectUiState()

        viewModel.updateAiBridgePort(80)
        assertEquals(1024, requireUiState().aiAgent.bridgePort)
        verify(exactly = 0) { mockLoopbackBridgeController.stop() }

        viewModel.updateAiBridgePort(99_999)
        assertEquals(65535, requireUiState().aiAgent.bridgePort)

        viewModel.setAiBridgeEnabled(true)
        verify(exactly = 1) { mockLoopbackBridgeController.start(65535) }

        viewModel.updateAiBridgePort(19_001)
        assertEquals(19_001, requireUiState().aiAgent.bridgePort)
        assertEquals(19_001, requireUiState().aiAgent.bridgeBoundPort)
        verify(exactly = 1) { mockLoopbackBridgeController.stop() }
        verify(exactly = 1) { mockLoopbackBridgeController.start(19_001) }
        assertEquals(R.string.feedback_ai_agent_bridge_restarted, requireUiState().aiAgent.feedback?.messageRes)
    }

    @Test
    fun `regenerateBridgeBearerToken and clipboard copy never expose raw token in uiState or feedback`() = runTest {
        collectUiState()

        val firstToken = viewModel.getBridgeBearerTokenForClipboard()
        viewModel.onBridgeBearerTokenCopied()
        val afterCopy = requireUiState().aiAgent
        assertTrue(afterCopy.hasBearerToken)
        assertEquals("••••••••${firstToken.takeLast(4)}", afterCopy.maskedBearerTokenPreview)
        assertFalse(afterCopy.toString().contains(firstToken))
        assertFalse(afterCopy.feedback.toString().contains(firstToken))
        assertEquals(R.string.feedback_ai_agent_token_copied, afterCopy.feedback?.messageRes)

        viewModel.regenerateBridgeBearerToken()
        val secondToken = checkNotNull(fakeBearerToken)
        assertTrue(firstToken != secondToken)
        val afterRegen = requireUiState().aiAgent
        assertEquals("••••••••${secondToken.takeLast(4)}", afterRegen.maskedBearerTokenPreview)
        assertFalse(afterRegen.toString().contains(secondToken))
        assertFalse(afterRegen.feedback.toString().contains(secondToken))
        assertEquals(R.string.feedback_ai_agent_token_regenerated, afterRegen.feedback?.messageRes)
    }

    @Test
    fun `launchAiAgentOverlay warns when service disconnected and shows when connected`() = runTest {
        collectUiState()

        aiServiceAttachedFlow.value = false
        viewModel.launchAiAgentOverlay()
        verify(exactly = 0) { mockAgentOverlayLauncher.showOverlay() }
        assertEquals(FeedbackTone.WARNING, requireUiState().aiAgent.feedback?.tone)
        assertEquals(R.string.feedback_ai_agent_service_not_connected, requireUiState().aiAgent.feedback?.messageRes)

        aiServiceAttachedFlow.value = true
        viewModel.launchAiAgentOverlay()
        verify(exactly = 1) { mockAgentOverlayLauncher.showOverlay() }
        assertTrue(requireUiState().aiAgent.isOverlayShowing)
        assertEquals(FeedbackTone.SUCCESS, requireUiState().aiAgent.feedback?.tone)
        assertEquals(R.string.feedback_ai_agent_overlay_launched, requireUiState().aiAgent.feedback?.messageRes)
    }

    @Test
    fun `importOfflineRoutineJson runOfflineRoutine and deleteOfflineRoutine manage routines cleanly`() = runTest {
        val sampleRoutine = OfflineUiRoutine(
            id = "open-wifi",
            name = "Open Wi-Fi",
            steps = listOf(OfflineRoutineStep.Back),
        )
        every { mockRoutineJsonCodec.decodeRoutine("bad") } returns
            Result.failure(IllegalArgumentException("Malformed JSON"))
        every { mockRoutineJsonCodec.decodeRoutine("valid") } returns Result.success(sampleRoutine)
        collectUiState()

        assertFalse(viewModel.importOfflineRoutineJson("   "))
        assertEquals(R.string.feedback_ai_agent_routine_json_empty, requireUiState().aiAgent.feedback?.messageRes)

        assertFalse(viewModel.importOfflineRoutineJson("bad"))
        assertEquals(FeedbackTone.ERROR, requireUiState().aiAgent.feedback?.tone)
        assertTrue(requireUiState().aiAgent.routines.isEmpty())

        assertTrue(viewModel.importOfflineRoutineJson("valid"))
        assertEquals(listOf(sampleRoutine), requireUiState().aiAgent.routines)
        assertEquals(FeedbackTone.SUCCESS, requireUiState().aiAgent.feedback?.tone)

        // Disconnected service blocks routine launch
        aiServiceAttachedFlow.value = false
        viewModel.runOfflineRoutine(sampleRoutine)
        verify(exactly = 0) { mockOfflineUiRoutineEngine.startRoutine(any()) }
        assertEquals(R.string.feedback_ai_agent_service_not_connected, requireUiState().aiAgent.feedback?.messageRes)

        // Connected service starts routine
        aiServiceAttachedFlow.value = true
        viewModel.runOfflineRoutine(sampleRoutine)
        verify(exactly = 1) { mockOfflineUiRoutineEngine.startRoutine(sampleRoutine) }

        // Delete removes routine
        viewModel.deleteOfflineRoutine("open-wifi")
        assertTrue(requireUiState().aiAgent.routines.isEmpty())
        assertEquals(R.string.feedback_ai_agent_routine_deleted, requireUiState().aiAgent.feedback?.messageRes)
    }

    @Test
    fun `refreshPermissions updates AI agent vault flags and overlay state`() = runTest {
        collectUiState()
        assertFalse(requireUiState().aiAgent.hasApiKey)
        assertFalse(requireUiState().aiAgent.isOverlayShowing)

        fakeApiKey = "external-key-1234"
        fakeBearerToken = nextFakeBearerToken()
        every { mockAgentOverlayLauncher.isOverlayShowing() } returns true
        viewModel.refreshPermissions()

        val state = requireUiState().aiAgent
        assertTrue(state.hasApiKey)
        assertTrue(state.hasBearerToken)
        assertTrue(state.isOverlayShowing)
        assertEquals("••••••••${fakeBearerToken?.takeLast(4)}", state.maskedBearerTokenPreview)
    }

    private fun nextFakeBearerToken(): String {
        fakeTokenCounter += 1
        val suffix = fakeTokenCounter.toString(16).padStart(4, '0')
        return "a".repeat(60) + suffix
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
            shizukuMultiUserManager = mockShizukuMultiUserManager,
            backupRepository = mockBackupRepository,
            smartRepository = mockSmartRepository,
            dumbRepository = mockDumbRepository,
            displayConfigManager = mockDisplayConfigManager,
            syncFileWriter = mockSyncFileWriter,
            agentConfigStore = mockAgentConfigStore,
            agentSecretVault = mockAgentSecretVault,
            aiProviderClient = mockAiProviderClient,
            routineJsonCodec = mockRoutineJsonCodec,
            agentServiceBridge = mockAgentServiceBridge,
            offlineUiRoutineEngine = mockOfflineUiRoutineEngine,
            liveAiAgentController = mockLiveAiAgentController,
            loopbackBridgeController = mockLoopbackBridgeController,
            agentOverlayLauncher = mockAgentOverlayLauncher,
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
