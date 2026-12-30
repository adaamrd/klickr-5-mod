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
package com.buzbuz.smartautoclicker.feature.overlay.config.smart.ui.mainmenu

import android.content.Context
import android.os.Build

import com.buzbuz.smartautoclicker.core.common.navigation.navigator.RevenueNavigator
import com.buzbuz.smartautoclicker.core.common.navigation.navigator.getRevenueNavigator
import com.buzbuz.smartautoclicker.core.common.revenue.domain.IRevenueRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.UserBillingState
import com.buzbuz.smartautoclicker.core.common.tutorial.domain.TutorialRepository
import com.buzbuz.smartautoclicker.core.processing.domain.SmartProcessingRepository
import com.buzbuz.smartautoclicker.core.processing.domain.model.DetectionState
import com.buzbuz.smartautoclicker.core.processing.domain.model.LastRunSummary
import com.buzbuz.smartautoclicker.core.processing.domain.model.StopReason
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.core.smart.debugging.domain.DebuggingRepository
import com.buzbuz.smartautoclicker.feature.overlay.config.smart.domain.EditionRepository
import com.buzbuz.smartautoclicker.feature.overlay.config.smart.navigation.SmartConfigNavigatorImpl

import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import kotlin.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class MainMenuModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private val userBillingState = MutableStateFlow(UserBillingState.AD_REQUESTED)
    private val paywallFinished = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val isLiveDebugging = MutableStateFlow(false)
    private val isMenuCollapsed = MutableStateFlow(false)
    private val miniHudPinnedCounterName = MutableStateFlow("")
    private val currentFps = MutableStateFlow(0f)
    private val activeCounters = MutableStateFlow<Map<String, Double>>(emptyMap())
    private val lastRunSummary = MutableStateFlow<LastRunSummary?>(null)

    private val mockContext: Context = mockk()
    private val mockRevenueNavigator: RevenueNavigator = mockk(relaxed = true)
    private val mockRevenueRepository: IRevenueRepository = mockk(relaxed = true) {
        every { userBillingState } returns this@MainMenuModelTest.userBillingState
        every { paywallFinished } returns this@MainMenuModelTest.paywallFinished
    }
    private val mockSmartProcessingRepository: SmartProcessingRepository = mockk(relaxed = true) {
        every { scenarioId } returns MutableStateFlow(null)
        every { detectionState } returns flowOf(DetectionState.RECORDING)
        every { canStartDetection } returns flowOf(true)
        every { currentFps } returns this@MainMenuModelTest.currentFps
        every { activeCounters } returns this@MainMenuModelTest.activeCounters
        every { lastRunSummary } returns this@MainMenuModelTest.lastRunSummary
    }
    private val mockEditionRepository: EditionRepository = mockk(relaxed = true) {
        every { isEditionSynchronized } returns flowOf(true)
    }
    private val mockTutorialRepository: TutorialRepository = mockk(relaxed = true) {
        every { shouldShowTip(any()) } returns flowOf(false)
        every { isTutorialStarted() } returns false
    }
    private val mockDebuggingRepository: DebuggingRepository = mockk(relaxed = true) {
        every { isLiveDebugging } returns this@MainMenuModelTest.isLiveDebugging
    }
    private val mockSettingsRepository: SettingsRepository = mockk(relaxed = true) {
        every { isMenuCollapsedFlow } returns this@MainMenuModelTest.isMenuCollapsed
        every { miniHudPinnedCounterNameFlow } returns this@MainMenuModelTest.miniHudPinnedCounterName
    }
    private val mockSmartConfigNavigator: SmartConfigNavigatorImpl = mockk {
        every { overMainMenuClosed } returns MutableSharedFlow()
    }

    private lateinit var viewModel: MainMenuModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Context::getRevenueNavigator)
        every { any<Context>().getRevenueNavigator() } returns mockRevenueNavigator

        viewModel = MainMenuModel(
            mockSmartProcessingRepository,
            mockEditionRepository,
            mockTutorialRepository,
            NoTrialRevenueRepository(mockRevenueRepository),
            mockk(relaxed = true),
            mockDebuggingRepository,
            mockSettingsRepository,
            mockk(relaxed = true),
            mockSmartConfigNavigator,
        )
    }

    @After
    fun tearDown() {
        unmockkStatic(Context::getRevenueNavigator)
        Dispatchers.resetMain()
    }

    @Test
    fun toggleDetection_showsPaywallWithoutWaitingForGooglePlay_whenAdRequested() {
        viewModel.toggleDetection(mockContext)

        coVerify(exactly = 0) { mockRevenueRepository.refreshUnsettledPurchases() }
        verify(exactly = 1) { mockRevenueNavigator.startPaywallActivity(mockContext) }
        coVerify(exactly = 0) { mockSmartProcessingRepository.startDetection(mockContext, false, false, null) }
    }

    @Test
    fun toggleDetection_startsDetection_whenPaywallFinishesPurchased() {
        viewModel.toggleDetection(mockContext)
        userBillingState.value = UserBillingState.PURCHASED
        paywallFinished.tryEmit(Unit)

        coVerify(exactly = 1) { mockSmartProcessingRepository.startDetection(mockContext, false, false, null) }
    }

    @Test
    fun toggleDetection_doesNotStartDetection_whenPaywallFinishesStillAdRequested() {
        viewModel.toggleDetection(mockContext)
        paywallFinished.tryEmit(Unit)

        coVerify(exactly = 0) { mockSmartProcessingRepository.startDetection(mockContext, false, false, null) }
    }

    @Test
    fun toggleDetection_startsDetectionWithoutPaywall_whenAlreadyPurchased() {
        userBillingState.value = UserBillingState.PURCHASED

        viewModel.toggleDetection(mockContext)

        verify(exactly = 0) { mockRevenueNavigator.startPaywallActivity(any()) }
        coVerify(exactly = 1) { mockSmartProcessingRepository.startDetection(mockContext, false, false, null) }
    }

    @Test
    fun toggleMenuCollapsed_delegatesToSettingsRepository() {
        viewModel.toggleMenuCollapsed()

        verify(exactly = 1) { mockSettingsRepository.toggleMenuCollapsed() }
    }

    @Test
    fun expandMenu_setsMenuCollapsedFalse() {
        viewModel.expandMenu()

        verify(exactly = 1) { mockSettingsRepository.setMenuCollapsed(false) }
    }

    @Test
    fun uiState_reflectsMenuCollapsedAndDebugPanelVisible() {
        val initial = viewModel.uiState.value
        assertNotNull(initial)
        assertFalse(initial!!.isMenuCollapsed)
        assertFalse(initial.isDebugPanelVisible)

        isMenuCollapsed.value = true
        isLiveDebugging.value = true

        val updated = viewModel.uiState.value
        assertNotNull(updated)
        assertTrue(updated!!.isMenuCollapsed)
        assertTrue(updated.isDebugPanelVisible)
    }

    @Test
    fun uiState_miniHudCounterText_usesExplicitPinnedCounterName() {
        activeCounters.value = linkedMapOf("matches" to 5.0, "coins" to 142.0)
        miniHudPinnedCounterName.value = "  coins  "

        assertEquals("coins: 142", viewModel.uiState.value?.miniHudCounterText)
    }

    @Test
    fun uiState_miniHudCounterText_omitsWhenExplicitPinnedCounterMissing() {
        activeCounters.value = linkedMapOf("matches" to 5.0)
        miniHudPinnedCounterName.value = "coins"

        assertNull(viewModel.uiState.value?.miniHudCounterText)
    }

    @Test
    fun uiState_miniHudCounterText_fallsBackToFirstEntryWhenPinBlank() {
        activeCounters.value = linkedMapOf("matches" to 5.0, "coins" to 142.0)
        miniHudPinnedCounterName.value = "   "

        assertEquals("matches: 5", viewModel.uiState.value?.miniHudCounterText)
    }

    @Test
    fun uiState_miniHudCounterText_isNullWhenCountersEmpty() {
        activeCounters.value = emptyMap()
        miniHudPinnedCounterName.value = ""

        assertNull(viewModel.uiState.value?.miniHudCounterText)
    }

    @Test
    fun formatMiniHudCounterText_trimsDecimalZerosAndHandlesZero() {
        assertEquals("score: 12.5", formatMiniHudCounterText(mapOf("score" to 12.50), "score"))
        assertEquals("zero: 0", formatMiniHudCounterText(mapOf("zero" to -0.0), "zero"))
        assertEquals("big: 100000", formatMiniHudCounterText(mapOf("big" to 100000.0), "big"))
    }

    @Test
    fun uiState_currentFps_roundsAndClampsInvalidValues() {
        currentFps.value = 14.6f
        assertEquals(15, viewModel.uiState.value?.currentFps)

        currentFps.value = 14.4f
        assertEquals(14, viewModel.uiState.value?.currentFps)

        currentFps.value = -3.2f
        assertEquals(0, viewModel.uiState.value?.currentFps)

        currentFps.value = Float.NaN
        assertEquals(0, viewModel.uiState.value?.currentFps)

        currentFps.value = Float.POSITIVE_INFINITY
        assertEquals(0, viewModel.uiState.value?.currentFps)
    }

    @Test
    fun uiState_miniHud_showsLastRunSummaryCounterAndBadgeWhenStopped() {
        activeCounters.value = emptyMap()
        lastRunSummary.value = LastRunSummary(
            scenarioName = "2-Skill Loaisa",
            stopReason = StopReason.NETWORK_LOST,
            counters = linkedMapOf("skilled" to 85.0),
            durationMs = 45_000L,
            timestampMs = 1_000L,
        )

        val state = viewModel.uiState.value
        assertEquals("skilled: 85", state?.miniHudCounterText)
        assertEquals("! Net", state?.miniHudStatusBadge)
        assertTrue(state?.isMiniHudAlert == true)

        lastRunSummary.value = lastRunSummary.value!!.copy(stopReason = StopReason.COMPLETED)
        assertEquals("✓", viewModel.uiState.value?.miniHudStatusBadge)
        assertFalse(viewModel.uiState.value?.isMiniHudAlert == true)
    }

    /** MockK can't stub [IRevenueRepository.consumeTrial] because it returns a value class. */
    private class NoTrialRevenueRepository(revenueRepository: IRevenueRepository) : IRevenueRepository by revenueRepository {
        override fun consumeTrial(): Duration? = null
    }
}
