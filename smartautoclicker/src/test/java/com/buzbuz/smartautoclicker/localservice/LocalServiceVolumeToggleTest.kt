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
package com.buzbuz.smartautoclicker.localservice

import android.app.Activity
import android.app.Application
import android.app.Notification
import android.content.Intent
import android.os.Build
import android.view.KeyEvent

import com.buzbuz.smartautoclicker.core.base.identifier.Identifier
import com.buzbuz.smartautoclicker.core.common.accessibility.domain.ScenarioStartOptions
import com.buzbuz.smartautoclicker.core.common.navigation.navigator.DumbConfigNavigator
import com.buzbuz.smartautoclicker.core.common.navigation.navigator.ScenarioPickerNavigator
import com.buzbuz.smartautoclicker.core.common.navigation.navigator.SmartConfigNavigator
import com.buzbuz.smartautoclicker.core.common.overlays.OverlayWindowsController
import com.buzbuz.smartautoclicker.core.common.overlays.navigation.OverlayBackStack
import com.buzbuz.smartautoclicker.core.common.revenue.domain.IRevenueRepository
import com.buzbuz.smartautoclicker.core.common.revenue.domain.model.UserBillingState
import com.buzbuz.smartautoclicker.core.common.tutorial.domain.TutorialRepository
import com.buzbuz.smartautoclicker.core.common.tutorial.domain.model.state.TutorialState
import com.buzbuz.smartautoclicker.core.domain.SmartRepository
import com.buzbuz.smartautoclicker.core.domain.model.scenario.Scenario
import com.buzbuz.smartautoclicker.core.dumb.domain.IDumbRepository
import com.buzbuz.smartautoclicker.core.dumb.domain.model.DumbScenario
import com.buzbuz.smartautoclicker.core.dumb.engine.DumbEngine
import com.buzbuz.smartautoclicker.core.processing.domain.SmartProcessingRepository
import com.buzbuz.smartautoclicker.core.processing.domain.model.DetectionState
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.core.smart.debugging.domain.DebuggingRepository
import com.buzbuz.smartautoclicker.feature.notifications.ServiceNotificationController
import com.buzbuz.smartautoclicker.localservice.projection.MediaProjectionConsentRequester

import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q], application = Application::class)
class LocalServiceVolumeToggleTest {

    private val isSuspendedFlow = MutableStateFlow(false)
    private val dumbIsRunningFlow = MutableStateFlow(false)
    private val dumbScenarioFlow = MutableStateFlow<DumbScenario?>(null)
    private val detectionStateFlow = MutableStateFlow(DetectionState.RECORDING)
    private val canStartDetectionFlow = MutableStateFlow(true)
    private val tutorialStateFlow = MutableStateFlow<TutorialState>(TutorialState.Stopped)
    private val userBillingStateFlow = MutableStateFlow(UserBillingState.EXEMPTED)

    private var volumeKeyToggleEnabled = true
    private var smartIsRunning = false

    private lateinit var application: Application
    private lateinit var overlayWindowsController: OverlayWindowsController
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var smartProcessingRepository: SmartProcessingRepository
    private lateinit var dumbEngine: DumbEngine
    private lateinit var localService: LocalService

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        application = RuntimeEnvironment.getApplication()

        mockkConstructor(ServiceNotificationController::class)
        val notification = mockk<Notification>(relaxed = true)
        every {
            anyConstructed<ServiceNotificationController>().createNotification(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns notification
        every {
            anyConstructed<ServiceNotificationController>().updateNotification(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } just Runs
        every {
            anyConstructed<ServiceNotificationController>().updateScenarioName(any(), any())
        } returns notification
        every {
            anyConstructed<ServiceNotificationController>().destroyNotification()
        } just Runs

        overlayWindowsController = mockk(relaxed = true) {
            every { isSuspended } returns isSuspendedFlow
            every { onKeyEvent(any()) } returns false
        }
        settingsRepository = mockk(relaxed = true) {
            every { isLegacyNotificationUiEnabled() } returns true
            every { isVolumeKeyToggleEnabled() } answers { volumeKeyToggleEnabled }
        }
        smartProcessingRepository = mockk(relaxed = true) {
            every { detectionState } returns detectionStateFlow
            every { canStartDetection } returns canStartDetectionFlow
            every { isRunning() } answers { smartIsRunning }
        }
        dumbEngine = mockk(relaxed = true) {
            every { isRunning } returns dumbIsRunningFlow
            every { dumbScenario } returns dumbScenarioFlow
        }
        val tutorialRepository: TutorialRepository = mockk(relaxed = true) {
            every { tutorialState } returns tutorialStateFlow
            every { isTutorialStarted() } returns false
        }
        val revenueRepository: IRevenueRepository = mockk(relaxed = true) {
            every { userBillingState } returns userBillingStateFlow
            every { consumeTrial() } returns null
        }
        val debuggingRepository: DebuggingRepository = mockk(relaxed = true) {
            coEvery { isDebugViewEnabled() } returns false
            coEvery { isDebugReportEnabled() } returns false
        }

        localService = LocalService(
            context = application,
            overlayWindowsController = overlayWindowsController,
            overlayBackStack = mockk<OverlayBackStack>(relaxed = true),
            smartConfigNavigator = mockk<SmartConfigNavigator>(relaxed = true),
            dumbConfigNavigator = mockk<DumbConfigNavigator>(relaxed = true),
            scenarioPickerNavigator = mockk<ScenarioPickerNavigator>(relaxed = true),
            settingsRepository = settingsRepository,
            smartProcessingRepository = smartProcessingRepository,
            dumbEngine = dumbEngine,
            smartRepository = mockk<SmartRepository>(relaxed = true),
            dumbRepository = mockk<IDumbRepository>(relaxed = true),
            mediaProjectionConsentRequester = mockk<MediaProjectionConsentRequester>(relaxed = true),
            tutorialRepository = tutorialRepository,
            revenueRepository = revenueRepository,
            debuggingRepository = debuggingRepository,
            onStart = { _, _ -> },
            onForegroundChanged = { _, _ -> },
            onCollapseNotificationShade = {},
            onStop = {},
        )
    }

    @After
    fun tearDown() {
        localService.release()
        unmockkConstructor(ServiceNotificationController::class)
        Dispatchers.resetMain()
    }

    @Test
    fun `volume down pauses running smart scenario and consumes event`() {
        startSmartScenario()
        smartIsRunning = true

        val consumed = localService.onKeyEvent(volumeDownEvent(KeyEvent.ACTION_DOWN))

        assertTrue(consumed)
        verify(exactly = 1) { smartProcessingRepository.stopDetection() }
        coVerify(exactly = 0) { smartProcessingRepository.startDetection(any(), any(), any(), any()) }
        verify(exactly = 0) { overlayWindowsController.onKeyEvent(any()) }
    }

    @Test
    fun `volume down plays paused smart scenario and consumes event`() {
        startSmartScenario()
        smartIsRunning = false

        val consumed = localService.onKeyEvent(volumeDownEvent(KeyEvent.ACTION_DOWN))

        assertTrue(consumed)
        coVerify(exactly = 1) {
            smartProcessingRepository.startDetection(
                context = application,
                liveDebugging = false,
                generateReport = false,
                autoStopDuration = null,
            )
        }
        verify(exactly = 0) { smartProcessingRepository.stopDetection() }
        verify(exactly = 0) { overlayWindowsController.onKeyEvent(any()) }
    }

    @Test
    fun `volume down pauses running dumb scenario and consumes event`() {
        startDumbScenario()
        dumbIsRunningFlow.value = true

        val consumed = localService.onKeyEvent(volumeDownEvent(KeyEvent.ACTION_DOWN))

        assertTrue(consumed)
        verify(exactly = 1) { dumbEngine.stopDumbScenario() }
        verify(exactly = 0) { dumbEngine.startDumbScenario() }
        verify(exactly = 0) { overlayWindowsController.onKeyEvent(any()) }
    }

    @Test
    fun `volume down plays paused dumb scenario and consumes event`() {
        startDumbScenario()
        dumbIsRunningFlow.value = false

        val consumed = localService.onKeyEvent(volumeDownEvent(KeyEvent.ACTION_DOWN))

        assertTrue(consumed)
        verify(exactly = 1) { dumbEngine.startDumbScenario() }
        verify(exactly = 0) { dumbEngine.stopDumbScenario() }
        verify(exactly = 0) { overlayWindowsController.onKeyEvent(any()) }
    }

    @Test
    fun `volume down repeat is consumed without toggling again`() {
        startDumbScenario()
        dumbIsRunningFlow.value = false

        assertTrue(localService.onKeyEvent(volumeDownEvent(KeyEvent.ACTION_DOWN, repeat = 0)))
        dumbIsRunningFlow.value = true
        assertTrue(localService.onKeyEvent(volumeDownEvent(KeyEvent.ACTION_DOWN, repeat = 1)))
        assertTrue(localService.onKeyEvent(volumeDownEvent(KeyEvent.ACTION_DOWN, repeat = 2)))

        verify(exactly = 1) { dumbEngine.startDumbScenario() }
        verify(exactly = 0) { dumbEngine.stopDumbScenario() }
        verify(exactly = 0) { overlayWindowsController.onKeyEvent(any()) }
    }

    @Test
    fun `matching action up is consumed and clears consumed state`() {
        startDumbScenario()
        val downEvent = volumeDownEvent(KeyEvent.ACTION_DOWN)
        val firstUp = volumeDownEvent(KeyEvent.ACTION_UP)
        val secondUp = volumeDownEvent(KeyEvent.ACTION_UP)
        every { overlayWindowsController.onKeyEvent(secondUp) } returns true

        assertTrue(localService.onKeyEvent(downEvent))
        assertTrue(localService.onKeyEvent(firstUp))
        verify(exactly = 0) { overlayWindowsController.onKeyEvent(firstUp) }

        assertTrue(localService.onKeyEvent(secondUp))
        verify(exactly = 1) { overlayWindowsController.onKeyEvent(secondUp) }
    }

    @Test
    fun `unmatched action up delegates to overlayWindowsController`() {
        startDumbScenario()
        val upEvent = volumeDownEvent(KeyEvent.ACTION_UP)
        every { overlayWindowsController.onKeyEvent(upEvent) } returns false

        val consumed = localService.onKeyEvent(upEvent)

        assertFalse(consumed)
        verify(exactly = 1) { overlayWindowsController.onKeyEvent(upEvent) }
    }

    @Test
    fun `disabled setting delegates to overlayWindowsController`() {
        startDumbScenario()
        volumeKeyToggleEnabled = false
        val downEvent = volumeDownEvent(KeyEvent.ACTION_DOWN)
        every { overlayWindowsController.onKeyEvent(downEvent) } returns false

        val consumed = localService.onKeyEvent(downEvent)

        assertFalse(consumed)
        verify(exactly = 1) { overlayWindowsController.onKeyEvent(downEvent) }
        verify(exactly = 0) { dumbEngine.startDumbScenario() }
        verify(exactly = 0) { dumbEngine.stopDumbScenario() }
    }

    @Test
    fun `not started delegates to overlayWindowsController`() {
        val downEvent = volumeDownEvent(KeyEvent.ACTION_DOWN)
        every { overlayWindowsController.onKeyEvent(downEvent) } returns false

        val consumed = localService.onKeyEvent(downEvent)

        assertFalse(consumed)
        verify(exactly = 1) { overlayWindowsController.onKeyEvent(downEvent) }
        verify(exactly = 0) { smartProcessingRepository.stopDetection() }
        verify(exactly = 0) { dumbEngine.startDumbScenario() }
    }

    @Test
    fun `stopScenario resets consumedVolumeDown`() {
        startDumbScenario()
        assertTrue(localService.onKeyEvent(volumeDownEvent(KeyEvent.ACTION_DOWN)))

        localService.stopScenario()

        val upEvent = volumeDownEvent(KeyEvent.ACTION_UP)
        every { overlayWindowsController.onKeyEvent(upEvent) } returns false
        assertFalse(localService.onKeyEvent(upEvent))
        verify(exactly = 1) { overlayWindowsController.onKeyEvent(upEvent) }
    }

    private fun startSmartScenario() {
        localService.startSmartScenario(
            resultCode = Activity.RESULT_OK,
            data = Intent(),
            scenario = SMART_SCENARIO,
            options = ScenarioStartOptions(),
        )
    }

    private fun startDumbScenario() {
        localService.startDumbScenario(
            dumbScenario = DUMB_SCENARIO,
            options = ScenarioStartOptions(),
        )
    }

    private fun volumeDownEvent(action: Int, repeat: Int = 0): KeyEvent =
        KeyEvent(0L, 100L, action, KeyEvent.KEYCODE_VOLUME_DOWN, repeat)
}

private val SMART_SCENARIO = Scenario(
    id = Identifier(databaseId = 1L),
    name = "Smart",
    detectionQuality = 1200,
)

private val DUMB_SCENARIO = DumbScenario(
    id = Identifier(databaseId = 2L),
    name = "Dumb",
    repeatCount = 1,
    isRepeatInfinite = false,
    maxDurationMin = 1,
    isDurationInfinite = true,
    randomize = false,
)
