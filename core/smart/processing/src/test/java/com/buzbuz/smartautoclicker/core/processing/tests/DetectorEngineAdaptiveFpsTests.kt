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
package com.buzbuz.smartautoclicker.core.processing.tests

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.os.Build

import androidx.test.ext.junit.runners.AndroidJUnit4

import com.buzbuz.smartautoclicker.code.smart.detectionmodels.text.OCRModelsRepository
import com.buzbuz.smartautoclicker.core.base.data.AppComponentsProvider
import com.buzbuz.smartautoclicker.core.base.identifier.Identifier
import com.buzbuz.smartautoclicker.core.bitmaps.BitmapRepository
import com.buzbuz.smartautoclicker.core.common.actions.AndroidActionExecutor
import com.buzbuz.smartautoclicker.core.detection.DetectionResult
import com.buzbuz.smartautoclicker.core.detection.ImageDetector
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfig
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfigManager
import com.buzbuz.smartautoclicker.core.display.recorder.DisplayRecorder
import com.buzbuz.smartautoclicker.core.domain.model.EXACT
import com.buzbuz.smartautoclicker.core.domain.model.action.ChangeCounter
import com.buzbuz.smartautoclicker.core.domain.model.condition.ScreenCondition
import com.buzbuz.smartautoclicker.core.domain.model.counter.Counter
import com.buzbuz.smartautoclicker.core.domain.model.counter.CounterOperationValue
import com.buzbuz.smartautoclicker.core.domain.model.event.Event
import com.buzbuz.smartautoclicker.core.domain.model.event.EventExecutionFlow
import com.buzbuz.smartautoclicker.core.domain.model.scenario.Scenario
import com.buzbuz.smartautoclicker.core.processing.data.DetectorEngine
import com.buzbuz.smartautoclicker.core.processing.data.DetectorState
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.SessionNetworkMonitor
import com.buzbuz.smartautoclicker.core.processing.domain.model.StopReason
import com.buzbuz.smartautoclicker.core.processing.data.scaling.ScalingManager
import com.buzbuz.smartautoclicker.core.processing.data.scaling.ScreenConditionScalingInfo
import com.buzbuz.smartautoclicker.core.processing.domain.SmartProcessingListener
import com.buzbuz.smartautoclicker.core.processing.utils.TestThirdPartyRepository
import com.buzbuz.smartautoclicker.core.processing.utils.toTestEventGroups
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings

import io.mockk.MockKAnnotations
import io.mockk.clearAllMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.verify
import io.mockk.verifyOrder

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Tests [DetectorEngine] S3.1–S3.3 wiring: stride alignment, touch grace lifecycle, checkpoints, and adaptive FPS. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class DetectorEngineAdaptiveFpsTests {

    private companion object {
        private val TEST_DISPLAY_SIZE = Point(1080, 1920)
        private val TEST_SCALED_SIZE = Point(512, 960)
        private val TEST_SCENARIO = Scenario(
            id = Identifier(databaseId = 1L),
            name = "Test Scenario",
            detectionQuality = 960,
            computeRate = 10.0, // 100 ms active interval
        )
        private val TEST_AREA = Rect(0, 0, 16, 16)
    }

    @RelaxedMockK private lateinit var mockDisplayConfigManager: DisplayConfigManager
    @RelaxedMockK private lateinit var mockBitmapRepository: BitmapRepository
    @RelaxedMockK private lateinit var mockScalingManager: ScalingManager
    @RelaxedMockK private lateinit var mockDisplayRecorder: DisplayRecorder
    @RelaxedMockK private lateinit var mockActionExecutor: AndroidActionExecutor
    @RelaxedMockK private lateinit var mockSettingsRepository: SettingsRepository
    @RelaxedMockK private lateinit var mockAppComponentsProvider: AppComponentsProvider
    @RelaxedMockK private lateinit var mockDebuggingListener: SmartProcessingListener
    @RelaxedMockK private lateinit var mockOcrModelsRepository: OCRModelsRepository
    @RelaxedMockK private lateinit var mockImageDetector: ImageDetector
    @RelaxedMockK private lateinit var mockContext: Context
    @RelaxedMockK private lateinit var mockIntent: Intent

    private val createdBitmaps = mutableListOf<Bitmap>()
    private var fakeNanoTime = 0L
    private var fakeUptimeMs = 0L

    @Before
    fun setUp() {
        MockKAnnotations.init(this)
        fakeNanoTime = 0L
        fakeUptimeMs = 0L

        every { mockDisplayConfigManager.displayConfig } returns DisplayConfig(
            sizePx = TEST_DISPLAY_SIZE,
            orientation = Configuration.ORIENTATION_PORTRAIT,
            safeInsetTopPx = 0,
            roundedCorners = emptyMap(),
        )
        every { mockScalingManager.startScaling(any(), any(), any()) } returns TEST_SCALED_SIZE
        every { mockScalingManager.getScreenConditionScalingInfo(any()) } returns null
        coEvery { mockDisplayRecorder.validateScreenCapture() } returns true
        coEvery { mockDisplayRecorder.acquireLatestBitmap() } returns null
        every { mockDisplayRecorder.frameGenerationId } returns 0L
        every { mockSettingsRepository.isInputBlockWorkaroundEnabled() } returns false
        every { mockSettingsRepository.isAdaptiveFpsEnabled() } returns true
        every { mockSettingsRepository.getHumanizerProfile() } returns HumanizerProfile()
        every { mockSettingsRepository.getTouchGracePauseSettings() } returns TouchGracePauseSettings()
        every { mockSettingsRepository.getFreezeWatchdogSettings() } returns FreezeWatchdogSettings()
        every { mockSettingsRepository.getStepConfirmSettings() } returns StepConfirmSettings()
        every { mockSettingsRepository.getSafetyGuardSettings() } returns SafetyGuardSettings()
        coEvery { mockSettingsRepository.getPersistentCounterNames(any()) } returns emptySet()
        every { mockAppComponentsProvider.originalAppId } returns "test.app"
    }

    @After
    fun tearDown() {
        createdBitmaps.forEach { if (!it.isRecycled) it.recycle() }
        createdBitmaps.clear()
        clearAllMocks()
    }

    @Test
    fun startDetection_passesAlignWidthToRowStrideTrue() = runTest {
        val engine = startDetection(events = emptyList(), counters = emptyList())
        try {
            verify(exactly = 1) {
                mockScalingManager.startScaling(
                    quality = TEST_SCENARIO.detectionQuality.toDouble(),
                    events = emptyList(),
                    alignWidthToRowStride = true,
                )
            }
        } finally {
            stopDetection(engine)
        }
    }

    @Test
    fun startDetection_touchGracePauseEnabled_startsAfterResetAndCleansUpOnStop() = runTest {
        every { mockSettingsRepository.getTouchGracePauseSettings() } returns
            TouchGracePauseSettings(enabled = true, pauseDurationMs = 2_000L)

        val engine = startDetection(events = emptyList(), counters = emptyList())
        try {
            verifyOrder {
                mockActionExecutor.resetState()
                mockActionExecutor.setTouchGracePauseEnabled(true)
                mockActionExecutor.startUserTouchWatchingIfNeeded()
            }
        } finally {
            stopDetection(engine)
        }

        verify(exactly = 1) { mockActionExecutor.setTouchGracePauseEnabled(false) }
        verify(exactly = 1) { mockActionExecutor.stopUserTouchWatchingIfNotHeld() }
    }

    @Test
    fun startDetection_persistentCounters_loadsAndFlushesOnlyAfterAction() = runTest {
        val frame = solidBitmap(Color.BLUE)
        val condBitmap = solidBitmap(Color.RED)
        val condition = ScreenCondition.Image(
            id = Identifier(databaseId = 11L),
            eventId = Identifier(databaseId = 1L),
            name = "Tick",
            threshold = 10,
            shouldBeDetected = true,
            priority = 0,
            path = "tick.png",
            area = TEST_AREA,
            detectionType = EXACT,
        )
        val event = Event(
            id = Identifier(databaseId = 1L),
            groupId = TEST_SCENARIO.id,
            name = "Increment",
            priority = 0,
            conditions = listOf(condition),
            actions = listOf(
                ChangeCounter(
                    id = Identifier(databaseId = 20L),
                    eventId = Identifier(databaseId = 1L),
                    priority = 0,
                    counterName = "coins",
                    operation = ChangeCounter.OperationType.ADD,
                    operationValue = CounterOperationValue.Number(5.0),
                ),
            ),
            enabledOnStart = true,
            executionFlow = EventExecutionFlow.BREAK_FRAME,
            cooldownMs = 0L,
        )

        coEvery { mockSettingsRepository.getPersistentCounterNames(1L) } returns setOf("coins")
        coEvery { mockSettingsRepository.getCounterCheckpoints(1L) } returns mapOf("coins" to 10.0)
        coEvery { mockBitmapRepository.getImageConditionBitmap("tick.png", any(), any()) } returns condBitmap
        every { mockScalingManager.getScreenConditionScalingInfo(any()) } returns
            ScreenConditionScalingInfo.Image(condition, TEST_AREA, TEST_AREA)
        every { mockImageDetector.detectImage(eq(condBitmap), any(), any(), any(), any()) } returnsMany listOf(
            DetectionResult(true),
            DetectionResult(false),
        )
        coEvery { mockDisplayRecorder.acquireLatestBitmap() } returns frame
        every { mockDisplayRecorder.frameGenerationId } returns 1L

        val engine = startDetection(
            events = listOf(event),
            counters = listOf(Counter("coins", 0.0, TEST_SCENARIO.id)),
        )
        try {
            // First pass executes ChangeCounter (10 + 5 = 15) and flushes checkpoint once.
            coVerify(exactly = 1) { mockSettingsRepository.saveCounterCheckpoints(1L, mapOf("coins" to 15.0)) }

            // Next pass runs (because action marked dirty), sees false, does not write again.
            advanceTimeBy(150)
        } finally {
            stopDetection(engine)
        }

        coVerify(exactly = 1) { mockSettingsRepository.saveCounterCheckpoints(1L, any()) }
    }

    @Test
    fun adaptiveFps_throttlesIdleFramesAndSnapsBackOnNewGeneration() = runTest {
        val frame = solidBitmap(Color.GREEN)
        val condBitmap = solidBitmap(Color.RED)
        val condition = ScreenCondition.Image(
            id = Identifier(databaseId = 31L),
            eventId = Identifier(databaseId = 3L),
            name = "IdleWatch",
            threshold = 10,
            shouldBeDetected = true,
            priority = 0,
            path = "idle.png",
            area = TEST_AREA,
            detectionType = EXACT,
        )
        val event = Event(
            id = Identifier(databaseId = 3L),
            groupId = TEST_SCENARIO.id,
            name = "Watch",
            priority = 0,
            conditions = listOf(condition),
            actions = emptyList(),
            enabledOnStart = true,
            executionFlow = EventExecutionFlow.BREAK_FRAME,
            cooldownMs = 0L,
        )
        coEvery { mockBitmapRepository.getImageConditionBitmap("idle.png", any(), any()) } returns condBitmap
        every { mockScalingManager.getScreenConditionScalingInfo(any()) } returns
            ScreenConditionScalingInfo.Image(condition, TEST_AREA, TEST_AREA)
        every { mockImageDetector.detectImage(eq(condBitmap), any(), any(), any(), any()) } returns DetectionResult(false)

        var acquisitions = 0
        var generationId = 7L

        coEvery { mockDisplayRecorder.acquireLatestBitmap() } coAnswers {
            acquisitions++
            frame
        }
        every { mockDisplayRecorder.frameGenerationId } answers { generationId }

        val engine = startDetection(events = listOf(event), counters = emptyList())
        try {
            // First iteration runs at t=0 and schedules active 100ms delay.
            assertEquals(1, acquisitions)

            // Advance fake uptime past the 2s idle threshold while keeping generation unchanged.
            fakeUptimeMs = 2_100L
            advanceTimeBy(100)
            // Loop runs second iteration, enters idle (333ms delay).
            assertEquals(2, acquisitions)

            // While idle (333ms interval), advancing 200ms must keep the loop sleeping.
            advanceTimeBy(200)
            assertEquals(2, acquisitions)

            // Advance past the remaining 133ms idle delay; bump generationId so it snaps back to 100ms.
            generationId = 8L
            advanceTimeBy(133)
            assertEquals(3, acquisitions)

            // Still sleeping at +99ms of the active 100ms interval.
            advanceTimeBy(99)
            assertEquals(3, acquisitions)

            // Fires at exactly +100ms (active interval restored).
            advanceTimeBy(1)
            assertEquals(4, acquisitions)
        } finally {
            stopDetection(engine)
        }
    }

    @Test
    fun processScreenImages_consecutiveNullFrames_refreshesCaptureSurface() = runTest {
        coEvery { mockDisplayRecorder.acquireLatestBitmap() } returns null

        val engine = startDetection(events = emptyList(), counters = emptyList())
        try {
            // 50 consecutive null frames at 20ms each = 1000ms triggers one refreshCaptureSurface()
            advanceTimeBy(1_050L)
            coVerify(atLeast = 1) { mockDisplayRecorder.refreshCaptureSurface() }
        } finally {
            stopDetection(engine)
        }
    }

    @Test
    fun startDetection_unexpectedStartupError_recoversToRecording() = runTest {
        every { mockImageDetector.init() } throws IllegalStateException("Simulated native init failure")

        val engine = DetectorEngine(
            ioDispatcher = StandardTestDispatcher(testScheduler),
            displayConfigManager = mockDisplayConfigManager,
            bitmapRepository = mockBitmapRepository,
            scalingManager = mockScalingManager,
            displayRecorder = mockDisplayRecorder,
            actionExecutor = mockActionExecutor,
            settingsRepository = mockSettingsRepository,
            appComponentsProvider = mockAppComponentsProvider,
            debuggingListener = mockDebuggingListener,
            ocrModelsRepository = mockOcrModelsRepository,
            thirdPartyRepository = TestThirdPartyRepository,
        )

        engine.startScreenRecord(0, mockIntent, null)
        advanceTimeBy(1)
        assertEquals(DetectorState.RECORDING, engine.state.value)

        engine.startDetection(
            context = mockContext,
            scenario = TEST_SCENARIO,
            eventGroups = emptyList(),
            counters = emptyList(),
            liveDebugging = false,
            generateReport = false,
            imageDetectorFactory = { mockImageDetector },
        )
        advanceTimeBy(1)

        assertEquals(DetectorState.RECORDING, engine.state.value)
        engine.stopScreenRecord()
        advanceTimeBy(1)
        assertEquals(DetectorState.CREATED, engine.state.value)
    }

    @Test
    fun stopScreenRecord_fromErrorState_resetsToCreated() = runTest {
        coEvery { mockDisplayRecorder.validateScreenCapture() } returns false

        val engine = DetectorEngine(
            ioDispatcher = StandardTestDispatcher(testScheduler),
            displayConfigManager = mockDisplayConfigManager,
            bitmapRepository = mockBitmapRepository,
            scalingManager = mockScalingManager,
            displayRecorder = mockDisplayRecorder,
            actionExecutor = mockActionExecutor,
            settingsRepository = mockSettingsRepository,
            appComponentsProvider = mockAppComponentsProvider,
            debuggingListener = mockDebuggingListener,
            ocrModelsRepository = mockOcrModelsRepository,
            thirdPartyRepository = TestThirdPartyRepository,
        )

        engine.startScreenRecord(0, mockIntent, null)
        advanceTimeBy(1)
        assertEquals(DetectorState.ERROR_SCREEN_IMAGE_CAPTURE_FAILED, engine.state.value)

        engine.stopScreenRecord()
        advanceTimeBy(1)
        assertEquals(DetectorState.CREATED, engine.state.value)
    }

    @Test
    fun processScreenImages_networkDisconnect_autoStopsAndPublishesLastRunSummary() = runTest {
        var shouldDisconnect = false
        val fakeMonitor = object : SessionNetworkMonitor {
            override fun start(context: Context, nowMs: Long) = Unit
            override fun shouldAutoStopForDisconnect(nowMs: Long, graceMs: Long): Boolean = shouldDisconnect
            override fun stop() = Unit
        }

        val engine = DetectorEngine(
            ioDispatcher = StandardTestDispatcher(testScheduler),
            displayConfigManager = mockDisplayConfigManager,
            bitmapRepository = mockBitmapRepository,
            scalingManager = mockScalingManager,
            displayRecorder = mockDisplayRecorder,
            actionExecutor = mockActionExecutor,
            settingsRepository = mockSettingsRepository,
            appComponentsProvider = mockAppComponentsProvider,
            debuggingListener = mockDebuggingListener,
            ocrModelsRepository = mockOcrModelsRepository,
            thirdPartyRepository = TestThirdPartyRepository,
        ).apply {
            monotonicNanos = { fakeNanoTime }
            uptimeMillis = { fakeUptimeMs }
            networkMonitorFactory = { fakeMonitor }
        }

        coEvery { mockDisplayRecorder.acquireLatestBitmap() } returns null
        engine.startScreenRecord(0, mockIntent, null)
        advanceTimeBy(1)

        engine.startDetection(
            context = mockContext,
            scenario = TEST_SCENARIO,
            eventGroups = emptyList(),
            counters = listOf(Counter(counterName = "skilled", defaultValue = 42.0, scenarioId = TEST_SCENARIO.id)),
            liveDebugging = false,
            generateReport = false,
            imageDetectorFactory = { mockImageDetector },
        )
        advanceTimeBy(1)
        assertEquals(DetectorState.DETECTING, engine.state.value)

        shouldDisconnect = true
        fakeUptimeMs = 15_000L
        advanceTimeBy(40)

        assertEquals(DetectorState.RECORDING, engine.state.value)
        val summary = engine.lastRunSummary.value
        assertEquals(StopReason.NETWORK_LOST, summary?.stopReason)
        assertEquals(42.0, summary?.counters?.get("skilled") ?: -1.0, 0.001)
        assertEquals(TEST_SCENARIO.name, summary?.scenarioName)
    }

    // ---- helpers ----

    private fun solidBitmap(color: Int): Bitmap =
        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
            createdBitmaps.add(this)
        }

    private fun TestScope.startDetection(
        events: List<Event>,
        counters: List<Counter>,
    ): DetectorEngine {
        val engine = DetectorEngine(
            ioDispatcher = StandardTestDispatcher(testScheduler),
            displayConfigManager = mockDisplayConfigManager,
            bitmapRepository = mockBitmapRepository,
            scalingManager = mockScalingManager,
            displayRecorder = mockDisplayRecorder,
            actionExecutor = mockActionExecutor,
            settingsRepository = mockSettingsRepository,
            appComponentsProvider = mockAppComponentsProvider,
            debuggingListener = mockDebuggingListener,
            ocrModelsRepository = mockOcrModelsRepository,
            thirdPartyRepository = TestThirdPartyRepository,
        ).apply {
            monotonicNanos = { fakeNanoTime }
            uptimeMillis = { fakeUptimeMs }
        }

        engine.startScreenRecord(0, mockIntent, null)
        advanceTimeBy(1)

        engine.startDetection(
            context = mockContext,
            scenario = TEST_SCENARIO,
            eventGroups = events.toTestEventGroups(),
            counters = counters,
            liveDebugging = false,
            generateReport = false,
            imageDetectorFactory = { mockImageDetector },
        )
        advanceTimeBy(1)

        check(engine.state.value == DetectorState.DETECTING) {
            "Expected DETECTING after startDetection, got ${engine.state.value}"
        }
        return engine
    }

    private fun TestScope.stopDetection(engine: DetectorEngine) {
        if (engine.state.value == DetectorState.DETECTING) {
            engine.stopDetection()
            advanceTimeBy(1)
        }
    }
}
