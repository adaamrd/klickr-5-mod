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
import com.buzbuz.smartautoclicker.core.domain.model.AND
import com.buzbuz.smartautoclicker.core.domain.model.EXACT
import com.buzbuz.smartautoclicker.core.domain.model.action.ChangeCounter
import com.buzbuz.smartautoclicker.core.domain.model.condition.ConditionLink
import com.buzbuz.smartautoclicker.core.domain.model.condition.ScreenCondition
import com.buzbuz.smartautoclicker.core.domain.model.counter.Counter
import com.buzbuz.smartautoclicker.core.domain.model.counter.CounterOperationValue
import com.buzbuz.smartautoclicker.core.domain.model.event.Event
import com.buzbuz.smartautoclicker.core.domain.model.event.EventExecutionFlow
import com.buzbuz.smartautoclicker.core.domain.model.event.EventGroup
import com.buzbuz.smartautoclicker.core.domain.model.scenario.Scenario
import com.buzbuz.smartautoclicker.core.processing.data.DetectorEngine
import com.buzbuz.smartautoclicker.core.processing.data.DetectorState
import com.buzbuz.smartautoclicker.core.processing.data.processor.ScenarioProcessor
import com.buzbuz.smartautoclicker.core.processing.data.processor.state.CountersState
import com.buzbuz.smartautoclicker.core.processing.data.processor.state.EventsState
import com.buzbuz.smartautoclicker.core.processing.data.scaling.ScalingManager
import com.buzbuz.smartautoclicker.core.processing.data.scaling.ScreenConditionScalingInfo
import com.buzbuz.smartautoclicker.core.processing.domain.SmartProcessingListener
import com.buzbuz.smartautoclicker.core.processing.domain.model.DiagnosticLogEntry
import com.buzbuz.smartautoclicker.core.processing.domain.model.DiagnosticRingBuffer
import com.buzbuz.smartautoclicker.core.processing.domain.model.LiveEventGroupState
import com.buzbuz.smartautoclicker.core.processing.domain.model.MAX_DIAGNOSTIC_LOG_ENTRIES
import com.buzbuz.smartautoclicker.core.processing.utils.TestThirdPartyRepository
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings

import io.mockk.MockKAnnotations
import io.mockk.clearAllMocks
import io.mockk.coEvery
import io.mockk.every
import io.mockk.impl.annotations.RelaxedMockK

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Tests for Wave 3B live diagnostics ring buffer, read-only state snapshots, and live event group toggling. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class LiveDiagnosticsTests {

    private companion object {
        private val TEST_DISPLAY_SIZE = Point(1080, 1920)
        private val TEST_SCALED_SIZE = Point(512, 960)
        private val TEST_SCENARIO = Scenario(
            id = Identifier(databaseId = 1L),
            name = "Live Diag Scenario",
            detectionQuality = 960,
            computeRate = 10.0, // 100 ms interval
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
        every { mockSettingsRepository.isAdaptiveFpsEnabled() } returns false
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
    fun ringBuffer_capsAt30NewestFirstAndClears() {
        assertEquals(30, MAX_DIAGNOSTIC_LOG_ENTRIES)
        val buffer = DiagnosticRingBuffer()

        var latestSnapshot: List<DiagnosticLogEntry> = emptyList()
        for (i in 1..35) {
            latestSnapshot = buffer.add(
                DiagnosticLogEntry(
                    timestampMs = i * 10L,
                    frameNumber = i.toLong(),
                    eventName = "Event $i",
                    fulfilled = i % 2 == 0,
                    durationMs = 2L,
                )
            )
        }

        assertEquals(30, latestSnapshot.size)
        assertEquals("Event 35", latestSnapshot.first().eventName)
        assertEquals("Event 6", latestSnapshot.last().eventName)

        // Prior snapshot must remain unchanged after clear.
        buffer.clear()
        assertTrue(buffer.snapshot().isEmpty())
        assertEquals(30, latestSnapshot.size)
    }

    @Test
    fun eventsState_snapshotsGroupsEnabledIdsAndChecksById() {
        val groupA = eventGroup(id = 10L, name = "Alpha", enabledOnStart = true, priority = 0, events = listOf(emptyEvent(1L, 10L, "A1")))
        val groupB = eventGroup(id = 20L, name = "Beta", enabledOnStart = false, priority = 1, events = listOf(emptyEvent(2L, 20L, "B1"), emptyEvent(3L, 20L, "B2")))
        val state = EventsState(listOf(groupB, groupA))

        assertEquals(
            listOf(
                LiveEventGroupState(id = 10L, name = "Alpha", eventCount = 1, isEnabled = true),
                LiveEventGroupState(id = 20L, name = "Beta", eventCount = 2, isEnabled = false),
            ),
            state.getEventGroupsSnapshot(),
        )
        assertEquals(setOf(10L), state.getEnabledGroupIds())
        assertTrue(state.isGroupEnabled(10L))
        assertFalse(state.isGroupEnabled(20L))
        assertFalse(state.isGroupEnabled(999L))
    }

    @Test
    fun countersState_snapshotReturnsImmutableCopy() {
        val counters = listOf(
            Counter("coins", 10.0, TEST_SCENARIO.id),
            Counter("wins", 0.0, TEST_SCENARIO.id),
        )
        val state = CountersState(
            counters = counters,
            listener = null,
            initialValues = mapOf("coins" to 25.0),
        )

        val before = state.snapshot()
        state.setCounterValue("wins", 3.0)
        val after = state.snapshot()

        assertEquals(mapOf("coins" to 25.0, "wins" to 0.0), before)
        assertEquals(mapOf("coins" to 25.0, "wins" to 3.0), after)
    }

    @Test
    fun scenarioProcessor_setEventGroupEnabledAndDiagnosticCallback() = runTest {
        val frame = solidBitmap(Color.BLUE)
        val condBitmapLow = solidBitmap(Color.RED)
        val condBitmapHigh = solidBitmap(Color.GREEN)
        val lowCond = imageCondition(id = 101L, eventId = 1L, name = "LowCond", path = "low.png", threshold = 15, priority = 0)
        val highCond = imageCondition(id = 102L, eventId = 1L, name = "HighCond", path = "high.png", threshold = 8, priority = 1)
        val event = Event(
            id = Identifier(databaseId = 1L),
            groupId = Identifier(databaseId = 10L),
            name = "Match Found",
            priority = 0,
            conditions = listOf(lowCond, highCond),
            actions = emptyList(),
            enabledOnStart = true,
            executionFlow = EventExecutionFlow.BREAK_FRAME,
            cooldownMs = 0L,
        )
        val group1 = eventGroup(id = 10L, name = "Main", enabledOnStart = true, priority = 0, events = listOf(event))
        val group2 = eventGroup(id = 20L, name = "Recovery", enabledOnStart = false, priority = 1, events = listOf(emptyEvent(2L, 20L, "R1")))

        every { mockScalingManager.getScreenConditionScalingInfo(lowCond) } returns
            ScreenConditionScalingInfo.Image(lowCond, TEST_AREA, TEST_AREA)
        every { mockScalingManager.getScreenConditionScalingInfo(highCond) } returns
            ScreenConditionScalingInfo.Image(highCond, TEST_AREA, TEST_AREA)
        every { mockImageDetector.detectImage(eq(condBitmapLow), any(), any(), any(), any()) } returns
            DetectionResult(isDetected = true, confidenceRate = 81.5)
        every { mockImageDetector.detectImage(eq(condBitmapHigh), any(), any(), any(), any()) } returns
            DetectionResult(isDetected = true, confidenceRate = 96.2)

        val entries = mutableListOf<DiagnosticLogEntry>()
        var wallMs = 1_000L
        var monoMs = 50L
        val processor = ScenarioProcessor(
            processingTag = "test.app",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(group1, group2),
            counters = emptyList(),
            androidExecutor = mockActionExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            currentTimeMs = { wallMs },
            bitmapSupplier = { path, _, _ ->
                monoMs += 7L
                if (path == "low.png") condBitmapLow else condBitmapHigh
            },
            onStopRequested = {},
            progressListener = null,
            nowMs = { monoMs },
            onDiagnosticEntry = { entries.add(it) },
        )

        assertTrue(processor.setEventGroupEnabled(20L, true))
        assertFalse(processor.setEventGroupEnabled(20L, true))
        assertFalse(processor.setEventGroupEnabled(999L, true))
        assertTrue(processor.isEventGroupEnabled(20L))

        processor.process(frame, frameGenerationId = 1L)

        assertEquals(1, entries.size)
        val entry = entries.single()
        assertEquals(1_000L, entry.timestampMs)
        assertEquals(1L, entry.frameNumber)
        assertEquals("Match Found", entry.eventName)
        assertTrue(entry.fulfilled)
        assertEquals(14L, entry.durationMs)
        assertEquals("HighCond", entry.topConditionName)
        assertEquals(96.2, entry.confidence, 0.001)
        assertEquals(8, entry.threshold)
    }

    @Test
    fun detectorEngine_seedsUpdatesAndClearsDiagnosticsWithoutLiveDebugging() = runTest {
        val frame = solidBitmap(Color.BLUE)
        val condBitmap = solidBitmap(Color.RED)
        val condition = imageCondition(id = 11L, eventId = 1L, name = "Tick", path = "tick.png", threshold = 10, priority = 0)
        val event = Event(
            id = Identifier(databaseId = 1L),
            groupId = Identifier(databaseId = 10L),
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
        val groups = listOf(
            eventGroup(id = 10L, name = "Main", enabledOnStart = true, priority = 0, events = listOf(event)),
            eventGroup(id = 20L, name = "PauseGroup", enabledOnStart = false, priority = 1, events = listOf(emptyEvent(2L, 20L, "Other"))),
        )

        coEvery { mockBitmapRepository.getImageConditionBitmap("tick.png", any(), any()) } returns condBitmap
        every { mockScalingManager.getScreenConditionScalingInfo(any()) } returns
            ScreenConditionScalingInfo.Image(condition, TEST_AREA, TEST_AREA)
        every { mockImageDetector.detectImage(eq(condBitmap), any(), any(), any(), any()) } returns
            DetectionResult(isDetected = true, confidenceRate = 92.0)

        var frameReads = 0
        coEvery { mockDisplayRecorder.acquireLatestBitmap() } answers {
            if (frameReads++ == 0) frame else null
        }
        every { mockDisplayRecorder.frameGenerationId } returns 1L

        val engine = startDetection(
            eventGroups = groups,
            counters = listOf(Counter("coins", 10.0, TEST_SCENARIO.id)),
        )
        try {
            assertEquals(
                listOf(
                    LiveEventGroupState(id = 10L, name = "Main", eventCount = 1, isEnabled = true),
                    LiveEventGroupState(id = 20L, name = "PauseGroup", eventCount = 1, isEnabled = false),
                ),
                engine.activeEventGroups.value,
            )
            assertEquals(mapOf("coins" to 15.0), engine.activeCounters.value)
            assertEquals(1, engine.diagnosticLog.value.size)
            assertEquals("Increment", engine.diagnosticLog.value.first().eventName)
            assertEquals("Tick", engine.diagnosticLog.value.first().topConditionName)

            engine.setEventGroupEnabled(20L, true)
            advanceTimeBy(1)
            assertTrue(engine.activeEventGroups.value.first { it.id == 20L }.isEnabled)

            engine.clearDiagnosticLog()
            assertTrue(engine.diagnosticLog.value.isEmpty())
            // Clearing log must not wipe active groups or counters.
            assertEquals(2, engine.activeEventGroups.value.size)
            assertEquals(mapOf("coins" to 15.0), engine.activeCounters.value)
        } finally {
            stopDetection(engine)
        }

        assertTrue(engine.activeEventGroups.value.isEmpty())
        assertTrue(engine.activeCounters.value.isEmpty())
        assertTrue(engine.diagnosticLog.value.isEmpty())
        assertEquals(0f, engine.currentFps.value, 0.001f)
    }

    @Test
    fun detectorEngine_updatesThrottledFpsAndResetsOnStop() = runTest {
        val frame = solidBitmap(Color.GRAY)
        val condBitmap = solidBitmap(Color.RED)
        val condition = imageCondition(id = 31L, eventId = 1L, name = "Idle", path = "idle.png", threshold = 10, priority = 0)
        val event = Event(
            id = Identifier(databaseId = 1L),
            groupId = Identifier(databaseId = 10L),
            name = "IdleEvent",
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
        every { mockImageDetector.detectImage(any(), any(), any(), any(), any()) } returns
            DetectionResult(isDetected = false)
        coEvery { mockDisplayRecorder.acquireLatestBitmap() } answers {
            fakeNanoTime += 100_000_000L // 100ms per frame -> 10 FPS
            frame
        }
        var generation = 1L
        every { mockDisplayRecorder.frameGenerationId } answers { generation++ }

        val engine = startDetection(
            eventGroups = listOf(eventGroup(id = 10L, name = "Main", enabledOnStart = true, priority = 0, events = listOf(event))),
            counters = emptyList(),
        )
        try {
            // Frame 1 establishes window start; advance 3 more frames (300ms elapsed >= 250ms window).
            advanceTimeBy(350)
            assertEquals(10f, engine.currentFps.value, 0.2f)
        } finally {
            stopDetection(engine)
        }

        assertEquals(0f, engine.currentFps.value, 0.001f)
    }

    // ---- helpers ----

    private fun solidBitmap(color: Int): Bitmap =
        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
            createdBitmaps.add(this)
        }

    private fun imageCondition(
        id: Long,
        eventId: Long,
        name: String,
        path: String,
        threshold: Int,
        priority: Int,
    ) = ScreenCondition.Image(
        id = Identifier(databaseId = id),
        eventId = Identifier(databaseId = eventId),
        name = name,
        threshold = threshold,
        shouldBeDetected = true,
        priority = priority,
        path = path,
        area = TEST_AREA,
        detectionType = EXACT,
        link = ConditionLink(operator = AND),
    )

    private fun emptyEvent(id: Long, groupId: Long, name: String) = Event(
        id = Identifier(databaseId = id),
        groupId = Identifier(databaseId = groupId),
        name = name,
        priority = 0,
        conditions = emptyList(),
        actions = emptyList(),
        enabledOnStart = true,
        executionFlow = EventExecutionFlow.BREAK_FRAME,
        cooldownMs = 0L,
    )

    private fun eventGroup(
        id: Long,
        name: String,
        enabledOnStart: Boolean,
        priority: Int,
        events: List<Event>,
    ) = EventGroup(
        id = Identifier(databaseId = id),
        scenarioId = TEST_SCENARIO.id,
        name = name,
        enabledOnStart = enabledOnStart,
        priority = priority,
        events = events,
    )

    private fun TestScope.startDetection(
        eventGroups: List<EventGroup>,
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
            eventGroups = eventGroups,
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
