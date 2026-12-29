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

import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build

import androidx.test.ext.junit.runners.AndroidJUnit4

import com.buzbuz.smartautoclicker.code.smart.detectionmodels.text.domain.OCRAlphabet
import com.buzbuz.smartautoclicker.core.base.identifier.Identifier
import com.buzbuz.smartautoclicker.core.common.actions.AndroidActionExecutor
import com.buzbuz.smartautoclicker.core.common.actions.model.ActionNotificationRequest
import com.buzbuz.smartautoclicker.core.detection.DetectionResult
import com.buzbuz.smartautoclicker.core.detection.ImageDetector
import com.buzbuz.smartautoclicker.core.domain.model.AND
import com.buzbuz.smartautoclicker.core.domain.model.EXACT
import com.buzbuz.smartautoclicker.core.domain.model.action.ChangeCounter
import com.buzbuz.smartautoclicker.core.domain.model.action.Click
import com.buzbuz.smartautoclicker.core.domain.model.action.position.CoordinatesValue
import com.buzbuz.smartautoclicker.core.domain.model.action.position.Position
import com.buzbuz.smartautoclicker.core.domain.model.condition.ConditionLink
import com.buzbuz.smartautoclicker.core.domain.model.condition.ScreenCondition
import com.buzbuz.smartautoclicker.core.domain.model.condition.TriggerCondition
import com.buzbuz.smartautoclicker.core.domain.model.counter.ComparisonOperation
import com.buzbuz.smartautoclicker.core.domain.model.counter.Counter
import com.buzbuz.smartautoclicker.core.domain.model.counter.CounterOperationValue
import com.buzbuz.smartautoclicker.core.domain.model.event.Event
import com.buzbuz.smartautoclicker.core.domain.model.event.EventExecutionFlow
import com.buzbuz.smartautoclicker.core.domain.model.event.EventGroup
import com.buzbuz.smartautoclicker.core.processing.data.processor.DEFAULT_OCR_MIN_INTERVAL_MS
import com.buzbuz.smartautoclicker.core.processing.data.processor.ScenarioProcessor
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.FreezeWatchdog
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.SafetyGuard
import com.buzbuz.smartautoclicker.core.processing.data.scaling.ScalingManager
import com.buzbuz.smartautoclicker.core.processing.data.scaling.ScreenConditionScalingInfo
import com.buzbuz.smartautoclicker.core.processing.domain.SmartProcessingListener
import com.buzbuz.smartautoclicker.core.processing.utils.TestThirdPartyRepository
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import com.buzbuz.smartautoclicker.core.settings.domain.model.TouchGracePauseSettings

import io.mockk.MockKAnnotations
import io.mockk.clearAllMocks
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.RelaxedMockK
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Integration tests for S3.1–S3.3 reliability hooks wired into [ScenarioProcessor]. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class ScenarioProcessorReliabilityTests {

    private companion object {
        private val SCENARIO_ID = Identifier(databaseId = 1L)
        private val GROUP_1_ID = Identifier(databaseId = 1L)
        private val GROUP_2_ID = Identifier(databaseId = 2L)
        private val TEST_AREA = Rect(0, 0, 16, 16)
    }

    @RelaxedMockK private lateinit var mockScalingManager: ScalingManager
    @RelaxedMockK private lateinit var mockImageDetector: ImageDetector
    @RelaxedMockK private lateinit var mockAndroidExecutor: AndroidActionExecutor
    @RelaxedMockK private lateinit var mockProgressListener: SmartProcessingListener

    private val createdBitmaps = mutableListOf<Bitmap>()
    private val conditionBitmapsByPath = mutableMapOf<String, Bitmap>()
    private var fakeNowMs = 0L

    @Before
    fun setUp() {
        MockKAnnotations.init(this)
        Dispatchers.setMain(StandardTestDispatcher())
        fakeNowMs = 0L
        conditionBitmapsByPath.clear()

        every { mockScalingManager.scaleUpDetectionResult(any()) } answers { firstArg() }
        every { mockAndroidExecutor.getHeldPointer() } returns null
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        createdBitmaps.forEach { if (!it.isRecycled) it.recycle() }
        createdBitmaps.clear()
        conditionBitmapsByPath.clear()
        clearAllMocks()
    }

    @Test
    fun dirtyFrameSkip_sameGenerationSkipsDetectionButTicksFreezeWatchdogAndTriggersRecoveryAndPause() = runTest {
        val frame = solidBitmap(Color.BLUE)
        val mainCondition = createImageCondition(id = 11L, eventId = 1L, path = "main.png", detected = false)
        val recoveryCondition = createImageCondition(id = 21L, eventId = 2L, path = "recover.png", detected = true)
        val mainEvent = newEvent(id = 1L, groupId = GROUP_1_ID, conditions = listOf(mainCondition))
        val recoveryEvent = newEvent(id = 2L, groupId = GROUP_2_ID, conditions = listOf(recoveryCondition))

        var pauseRequests = 0
        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(
                EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", enabledOnStart = true, priority = 0, events = listOf(mainEvent)),
                EventGroup(GROUP_2_ID, SCENARIO_ID, "Recovery", enabledOnStart = false, priority = 1, events = listOf(recoveryEvent)),
            ),
            counters = emptyList(),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { path, _, _ -> conditionBitmapsByPath[path] },
            onStopRequested = {},
            progressListener = mockProgressListener,
            freezeWatchdogSettings = FreezeWatchdogSettings(
                enabled = true,
                timeoutSeconds = 5,
                recoveryGroupId = GROUP_2_ID.databaseId,
                pauseOnFreeze = true,
            ),
            onRequestPause = { pauseRequests++ },
            nowMs = { fakeNowMs },
        )

        // Pass 1: initializes dirty tracker and watchdog baseline.
        fakeNowMs = 1_000L
        processor.process(frame, frameGenerationId = 10L)
        assertFalse(processor.lastPassSkipped)
        verify(exactly = 1) { mockImageDetector.detectImage(any(), any(), any(), any(), any()) }

        // Pass 2: unchanged generation skips detection, watchdog still below timeout.
        fakeNowMs = 3_000L
        processor.process(frame, frameGenerationId = 10L)
        assertTrue(processor.lastPassSkipped)
        verify(exactly = 1) { mockImageDetector.detectImage(any(), any(), any(), any(), any()) }
        assertFalse(processor.processingState.isEventEnabled(recoveryEvent))
        assertEquals(0, pauseRequests)

        // Pass 3: unchanged generation still skips detection, BUT watchdog fires.
        val notificationSlot = slot<ActionNotificationRequest>()
        every { mockAndroidExecutor.postNotification(capture(notificationSlot)) } returns Unit
        fakeNowMs = 6_000L
        processor.process(frame, frameGenerationId = 10L)

        assertTrue(processor.lastPassSkipped)
        assertTrue(processor.processingState.isEventEnabled(recoveryEvent))
        assertEquals(1, pauseRequests)
        assertEquals(FreezeWatchdog.ALERT_ACTION_ID, notificationSlot.captured.actionId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, notificationSlot.captured.importance)
        verify(exactly = 1) { mockImageDetector.detectImage(any(), any(), any(), any(), any()) }
    }

    @Test
    fun dirtyFrameSkip_recoveryGroupWithoutPause_reEvaluatesImmediatelyOnSameFrame() = runTest {
        val frame = solidBitmap(Color.BLUE)
        val mainCondition = createImageCondition(id = 11L, eventId = 1L, path = "main.png", detected = false)
        val recoveryCondition = createImageCondition(id = 21L, eventId = 2L, path = "recover.png", detected = true)
        val mainEvent = newEvent(id = 1L, groupId = GROUP_1_ID, conditions = listOf(mainCondition))
        val recoveryEvent = newEvent(
            id = 2L,
            groupId = GROUP_2_ID,
            conditions = listOf(recoveryCondition),
            actions = listOf(newClickAction(eventId = 2L)),
        )

        var pauseRequests = 0
        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(
                EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", enabledOnStart = true, priority = 0, events = listOf(mainEvent)),
                EventGroup(GROUP_2_ID, SCENARIO_ID, "Recovery", enabledOnStart = false, priority = 1, events = listOf(recoveryEvent)),
            ),
            counters = emptyList(),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { path, _, _ -> conditionBitmapsByPath[path] },
            onStopRequested = {},
            progressListener = mockProgressListener,
            freezeWatchdogSettings = FreezeWatchdogSettings(
                enabled = true,
                timeoutSeconds = 5,
                recoveryGroupId = GROUP_2_ID.databaseId,
                pauseOnFreeze = false,
            ),
            onRequestPause = { pauseRequests++ },
            nowMs = { fakeNowMs },
        )

        fakeNowMs = 0L
        processor.process(frame, frameGenerationId = 1L)
        assertFalse(processor.lastPassExecutedAction)

        fakeNowMs = 5_000L
        processor.process(frame, frameGenerationId = 1L)

        assertFalse(processor.lastPassSkipped)
        assertTrue(processor.lastPassExecutedAction)
        assertEquals(0, pauseRequests)
        verify(exactly = 1) { mockAndroidExecutor.postNotification(any()) }
        coVerify(exactly = 1) { mockAndroidExecutor.dispatchBuiltGesture(any()) }
    }

    @Test
    fun dirtyFrameSkip_cooldownExpiryReEvaluatesOnSameGeneration() = runTest {
        val frame = solidBitmap(Color.GREEN)
        val condition = createImageCondition(id = 11L, eventId = 1L, path = "btn.png", detected = true)
        val event = newEvent(
            id = 1L,
            groupId = GROUP_1_ID,
            conditions = listOf(condition),
            actions = listOf(newClickAction(eventId = 1L)),
        )

        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", true, 0, listOf(event))),
            counters = emptyList(),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { path, _, _ -> conditionBitmapsByPath[path] },
            onStopRequested = {},
            progressListener = mockProgressListener,
            nowMs = { fakeNowMs },
        )

        processor.processingState.startCooldownIfNeeded(event, System.currentTimeMillis(), 60_000L)

        // Pass 1: cooldown running prevents execution; processor records pending cooldown.
        processor.process(frame, frameGenerationId = 5L)
        assertFalse(processor.lastPassExecutedAction)
        assertFalse(processor.lastPassSkipped)

        // Simulate cooldown expiration without changing frameGenerationId.
        processor.processingState.removeCooldown(event)

        // Pass 2: must NOT skip despite same generation ID.
        processor.process(frame, frameGenerationId = 5L)
        assertFalse(processor.lastPassSkipped)
        assertTrue(processor.lastPassExecutedAction)
        coVerify(exactly = 1) { mockAndroidExecutor.dispatchBuiltGesture(any()) }
    }

    @Test
    fun userTouchGracePause_skipsDetectionAndResetsFreezeWatchdog() = runTest {
        val frame = solidBitmap(Color.RED)
        val condition = createImageCondition(id = 11L, eventId = 1L, path = "btn.png", detected = true)
        val event = newEvent(
            id = 1L,
            groupId = GROUP_1_ID,
            conditions = listOf(condition),
            actions = listOf(newClickAction(eventId = 1L)),
        )

        var graceActive = false
        every { mockAndroidExecutor.isUserTouchGraceActive(2_500L) } answers { graceActive }

        var pauseRequests = 0
        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", true, 0, listOf(event))),
            counters = emptyList(),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { path, _, _ -> conditionBitmapsByPath[path] },
            onStopRequested = {},
            progressListener = mockProgressListener,
            touchGracePauseSettings = TouchGracePauseSettings(enabled = true, pauseDurationMs = 2_500L),
            freezeWatchdogSettings = FreezeWatchdogSettings(enabled = true, timeoutSeconds = 5, pauseOnFreeze = true),
            onRequestPause = { pauseRequests++ },
            nowMs = { fakeNowMs },
        )

        // Pass 1: initializes watchdog baseline at t = 0.
        fakeNowMs = 0L
        processor.process(frame, frameGenerationId = 1L)
        assertTrue(processor.lastPassExecutedAction)

        // Pass 2: user touch grace active at t = 4s skips detection and resets watchdog.
        graceActive = true
        fakeNowMs = 4_000L
        processor.process(frame, frameGenerationId = 1L)
        assertTrue(processor.lastPassSkipped)
        assertFalse(processor.lastPassExecutedAction)
        coVerify(exactly = 1) { mockAndroidExecutor.dispatchBuiltGesture(any()) }

        // Pass 3: grace ends at t = 6s (>5s since pass 1, but reset during grace so watchdog must NOT trip).
        graceActive = false
        fakeNowMs = 6_000L
        processor.process(frame, frameGenerationId = 2L)
        assertFalse(processor.lastPassSkipped)
        assertEquals(0, pauseRequests)
        verify(exactly = 0) { mockAndroidExecutor.postNotification(any()) }
    }

    @Test
    fun safetyGuard_tripsImmediatelyAfterChangeCounterAndAbortsRemainingActions() = runTest {
        val frame = solidBitmap(Color.CYAN)
        val condition = createImageCondition(id = 11L, eventId = 1L, path = "buy.png", detected = true)
        val event = newEvent(
            id = 1L,
            groupId = GROUP_1_ID,
            conditions = listOf(condition),
            actions = listOf(
                ChangeCounter(
                    id = Identifier(databaseId = 100L),
                    eventId = Identifier(databaseId = 1L),
                    priority = 0,
                    counterName = "coins",
                    operation = ChangeCounter.OperationType.ADD,
                    operationValue = CounterOperationValue.Number(1.0),
                ),
                newClickAction(eventId = 1L, actionId = 101L, priority = 1),
            ),
        )

        val changed = mutableListOf<Pair<String, Double>>()
        var stopRequests = 0
        val notificationSlot = slot<ActionNotificationRequest>()
        every { mockAndroidExecutor.postNotification(capture(notificationSlot)) } returns Unit

        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", true, 0, listOf(event))),
            counters = listOf(Counter("coins", 0.0, SCENARIO_ID)),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { path, _, _ -> conditionBitmapsByPath[path] },
            onStopRequested = {},
            progressListener = mockProgressListener,
            safetyGuardSettings = SafetyGuardSettings(
                enabled = true,
                watchedCounterName = "coins",
                maxCounterValue = 251.0,
                stopOnCap = true,
            ),
            counterInitialValues = mapOf("coins" to 250.0),
            onCounterChanged = { name, value -> changed.add(name to value) },
            onRequestStop = { stopRequests++ },
            nowMs = { fakeNowMs },
        )

        processor.process(frame, frameGenerationId = 1L)

        assertEquals(listOf("coins" to 251.0), changed)
        assertEquals(251.0, processor.processingState.getCounterValue("coins"))
        assertEquals(1, stopRequests)
        assertEquals(SafetyGuard.ALERT_ACTION_ID, notificationSlot.captured.actionId)
        assertTrue(processor.lastPassExecutedAction)
        coVerify(exactly = 0) { mockAndroidExecutor.dispatchBuiltGesture(any()) }
    }

    @Test
    fun safetyGuard_tripsOnFinalActionInEventAndStopsImmediately() = runTest {
        val frame = solidBitmap(Color.MAGENTA)
        val condition = createImageCondition(id = 11L, eventId = 1L, path = "buy.png", detected = true)
        val event = newEvent(
            id = 1L,
            groupId = GROUP_1_ID,
            conditions = listOf(condition),
            actions = listOf(
                ChangeCounter(
                    id = Identifier(databaseId = 100L),
                    eventId = Identifier(databaseId = 1L),
                    priority = 0,
                    counterName = "coins",
                    operation = ChangeCounter.OperationType.ADD,
                    operationValue = CounterOperationValue.Number(1.0),
                ),
            ),
        )

        var stopRequests = 0
        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", true, 0, listOf(event))),
            counters = listOf(Counter("coins", 0.0, SCENARIO_ID)),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { path, _, _ -> conditionBitmapsByPath[path] },
            onStopRequested = {},
            progressListener = mockProgressListener,
            safetyGuardSettings = SafetyGuardSettings(
                enabled = true,
                watchedCounterName = "coins",
                maxCounterValue = 251.0,
                stopOnCap = true,
            ),
            counterInitialValues = mapOf("coins" to 250.0),
            onRequestStop = { stopRequests++ },
            nowMs = { fakeNowMs },
        )

        processor.process(frame, frameGenerationId = 1L)
        assertEquals(1, stopRequests)
        assertTrue(processor.lastPassExecutedAction)
        verify(exactly = 1) { mockAndroidExecutor.postNotification(any()) }

        // Subsequent pass stays halted without duplicate notification or detection.
        processor.process(frame, frameGenerationId = 2L)
        assertTrue(processor.lastPassSkipped)
        verify(exactly = 1) { mockAndroidExecutor.postNotification(any()) }
        verify(exactly = 1) { mockImageDetector.detectImage(any(), any(), any(), any(), any()) }
    }

    @Test
    fun stepConfirmGuard_waitsOnFreshFramesAndSwapsDetectorBitmap() = runTest {
        val frame1 = solidBitmap(Color.BLACK)
        val frame2 = solidBitmap(Color.DKGRAY)
        val frame3 = solidBitmap(Color.WHITE)
        val condBitmap = solidBitmap(Color.RED)
        val condition = ScreenCondition.Image(
            id = Identifier(databaseId = 11L),
            eventId = Identifier(databaseId = 1L),
            name = "Confirm",
            threshold = 10,
            shouldBeDetected = true,
            priority = 0,
            path = "confirm.png",
            area = TEST_AREA,
            detectionType = EXACT,
        )
        val event = newEvent(
            id = 1L,
            groupId = GROUP_1_ID,
            conditions = listOf(condition),
            actions = listOf(newClickAction(eventId = 1L)),
        )

        every { mockScalingManager.getScreenConditionScalingInfo(any()) } returns
            ScreenConditionScalingInfo.Image(condition, TEST_AREA, TEST_AREA)
        every { mockImageDetector.detectImage(eq(condBitmap), any(), any(), any(), any()) } returnsMany listOf(
            DetectionResult(true), // initial match on frame1
            DetectionResult(true), // still present on frame2
            DetectionResult(false), // cleared on frame3
        )

        val freshFrames = ArrayDeque(listOf(frame2, frame3))
        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", true, 0, listOf(event))),
            counters = emptyList(),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { _, _, _ -> condBitmap },
            onStopRequested = {},
            progressListener = mockProgressListener,
            stepConfirmSettings = StepConfirmSettings(enabled = true, maxWaitMs = 500L),
            latestFrameProvider = { freshFrames.removeFirstOrNull() },
            nowMs = { fakeNowMs },
        )

        processor.process(frame1, frameGenerationId = 1L)

        assertTrue(processor.lastPassExecutedAction)
        verifyOrder {
            mockImageDetector.setScreenBitmap(frame1, "test")
            mockImageDetector.releaseScreenBitmap(frame1)
            mockImageDetector.setScreenBitmap(frame2, "test")
            mockImageDetector.releaseScreenBitmap(frame2)
            mockImageDetector.setScreenBitmap(frame3, "test")
            mockImageDetector.releaseScreenBitmap(frame3)
        }
    }

    @Test
    fun stepConfirmGuard_mixedParenthesizedTriggerAndScreenCondition_pollsOnlyScreenCondition() = runTest {
        val frame1 = solidBitmap(Color.BLACK)
        val frame2 = solidBitmap(Color.WHITE)
        val condBitmap = solidBitmap(Color.RED)
        val trigger = TriggerCondition.OnCounterCountReached(
            id = Identifier(databaseId = 10L),
            eventId = Identifier(databaseId = 1L),
            name = "Count >= 1",
            priority = 0,
            counterName = "ready",
            comparisonOperation = ComparisonOperation.GREATER_OR_EQUALS,
            counterValue = CounterOperationValue.Number(1.0),
            link = ConditionLink(operator = AND, openingParentheses = 1, closingParentheses = 0),
        )
        val imageCondition = ScreenCondition.Image(
            id = Identifier(databaseId = 11L),
            eventId = Identifier(databaseId = 1L),
            name = "Confirm",
            threshold = 10,
            shouldBeDetected = true,
            priority = 1,
            path = "confirm.png",
            area = TEST_AREA,
            detectionType = EXACT,
            link = ConditionLink(operator = AND, openingParentheses = 0, closingParentheses = 1),
        )
        val event = newEvent(
            id = 1L,
            groupId = GROUP_1_ID,
            conditions = listOf(trigger, imageCondition),
            actions = listOf(newClickAction(eventId = 1L)),
        )

        every { mockScalingManager.getScreenConditionScalingInfo(any()) } returns
            ScreenConditionScalingInfo.Image(imageCondition, TEST_AREA, TEST_AREA)
        every { mockImageDetector.detectImage(eq(condBitmap), any(), any(), any(), any()) } returnsMany listOf(
            DetectionResult(true),
            DetectionResult(false),
        )

        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", true, 0, listOf(event))),
            counters = listOf(Counter("ready", 1.0, SCENARIO_ID)),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { _, _, _ -> condBitmap },
            onStopRequested = {},
            progressListener = mockProgressListener,
            stepConfirmSettings = StepConfirmSettings(enabled = true, maxWaitMs = 500L),
            latestFrameProvider = { frame2 },
            nowMs = { fakeNowMs },
        )

        processor.process(frame1, frameGenerationId = 1L)

        verify(exactly = 2) { mockImageDetector.detectImage(eq(condBitmap), any(), any(), any(), any()) }
        verifyOrder {
            mockImageDetector.setScreenBitmap(frame1, "test")
            mockImageDetector.releaseScreenBitmap(frame1)
            mockImageDetector.setScreenBitmap(frame2, "test")
            mockImageDetector.releaseScreenBitmap(frame2)
        }
    }

    @Test
    fun resetReliabilityState_clearsSafetyGuardAndDirtyTracker() = runTest {
        val frame = solidBitmap(Color.GRAY)
        val condition = createImageCondition(id = 11L, eventId = 1L, path = "btn.png", detected = false)
        val event = newEvent(id = 1L, groupId = GROUP_1_ID, conditions = listOf(condition))

        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", true, 0, listOf(event))),
            counters = listOf(Counter("coins", 10.0, SCENARIO_ID)),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { path, _, _ -> conditionBitmapsByPath[path] },
            onStopRequested = {},
            progressListener = mockProgressListener,
            safetyGuardSettings = SafetyGuardSettings(
                enabled = true,
                watchedCounterName = "coins",
                maxCounterValue = 10.0,
                stopOnCap = true,
            ),
            nowMs = { fakeNowMs },
        )

        // Trips safety guard immediately.
        processor.process(frame, frameGenerationId = 1L)
        assertTrue(processor.lastPassSkipped)
        verify(exactly = 1) { mockAndroidExecutor.postNotification(any()) }

        // Lower counter, reset reliability state, and re-run same generation ID.
        processor.processingState.setCounterValue("coins", 0.0)
        processor.resetReliabilityState()
        processor.process(frame, frameGenerationId = 1L)
        assertFalse(processor.lastPassSkipped)
        verify(exactly = 1) { mockImageDetector.detectImage(any(), any(), any(), any(), any()) }

        // Same generation would normally skip, but reset clears evaluated generation tracking.
        processor.resetReliabilityState()
        processor.process(frame, frameGenerationId = 1L)
        assertFalse(processor.lastPassSkipped)
        verify(exactly = 2) { mockImageDetector.detectImage(any(), any(), any(), any(), any()) }
    }

    @Test
    fun ocrCache_stepConfirmGuard_clearsCacheAndNeverReadsStaleOcrHit() = runTest {
        val frame1 = solidBitmap(Color.BLACK)
        val frame2 = solidBitmap(Color.WHITE)
        val textCondition = ScreenCondition.Text(
            id = Identifier(databaseId = 31L),
            eventId = Identifier(databaseId = 1L),
            name = "Play",
            threshold = 10,
            shouldBeDetected = true,
            priority = 0,
            text = "PLAY",
            detectionArea = TEST_AREA,
            alphabet = OCRAlphabet.LATIN,
        )
        val event = newEvent(
            id = 1L,
            groupId = GROUP_1_ID,
            conditions = listOf(textCondition),
            actions = listOf(newClickAction(eventId = 1L)),
        )

        every { mockScalingManager.getScreenConditionScalingInfo(any()) } returns
            ScreenConditionScalingInfo.Text(textCondition, TEST_AREA)
        every { mockImageDetector.detectText(any(), any(), any(), any()) } returnsMany listOf(
            DetectionResult(isDetected = true, confidenceRate = 0.95),
            DetectionResult(isDetected = false, confidenceRate = 0.1),
        )

        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", true, 0, listOf(event))),
            counters = emptyList(),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { _, _, _ -> null },
            onStopRequested = {},
            progressListener = mockProgressListener,
            stepConfirmSettings = StepConfirmSettings(enabled = true, maxWaitMs = 500L),
            latestFrameProvider = { frame2 },
            nowMs = { fakeNowMs },
        )

        fakeNowMs = 1_000L
        processor.process(frame1, frameGenerationId = 1L)

        assertTrue(processor.lastPassExecutedAction)
        verify(exactly = 2) { mockImageDetector.detectText(any(), any(), any(), any()) }
    }

    @Test
    fun ocrCache_defaultProcessorThrottlesRepeatedOcrUntilExpiryOrReset() = runTest {
        val frame = solidBitmap(Color.BLUE)
        val textCondition = ScreenCondition.Text(
            id = Identifier(databaseId = 32L),
            eventId = Identifier(databaseId = 1L),
            name = "Start",
            threshold = 10,
            shouldBeDetected = true,
            priority = 0,
            text = "START",
            detectionArea = TEST_AREA,
            alphabet = OCRAlphabet.LATIN,
        )
        val event = newEvent(id = 1L, groupId = GROUP_1_ID, conditions = listOf(textCondition))

        every { mockScalingManager.getScreenConditionScalingInfo(any()) } returns
            ScreenConditionScalingInfo.Text(textCondition, TEST_AREA)
        every { mockImageDetector.detectText(any(), any(), any(), any()) } returns DetectionResult(isDetected = false)

        val processor = ScenarioProcessor(
            processingTag = "test",
            imageDetector = mockImageDetector,
            scalingManager = mockScalingManager,
            randomize = false,
            eventGroups = listOf(EventGroup(GROUP_1_ID, SCENARIO_ID, "Main", true, 0, listOf(event))),
            counters = emptyList(),
            androidExecutor = mockAndroidExecutor,
            thirdPartyRepository = TestThirdPartyRepository,
            bitmapSupplier = { _, _, _ -> null },
            onStopRequested = {},
            progressListener = mockProgressListener,
            nowMs = { fakeNowMs },
        )

        // Pass 1: initial evaluation runs OCR.
        fakeNowMs = 1_000L
        processor.process(frame, frameGenerationId = 1L)
        verify(exactly = 1) { mockImageDetector.detectText(any(), any(), any(), any()) }

        // Pass 2: new frame generation within 500ms reuses cached OCR result.
        fakeNowMs = 1_200L
        processor.process(frame, frameGenerationId = 2L)
        verify(exactly = 1) { mockImageDetector.detectText(any(), any(), any(), any()) }

        // Pass 3: interval expired -> recomputes OCR.
        fakeNowMs = 1_000L + DEFAULT_OCR_MIN_INTERVAL_MS
        processor.process(frame, frameGenerationId = 3L)
        verify(exactly = 2) { mockImageDetector.detectText(any(), any(), any(), any()) }

        // Pass 4: resetReliabilityState clears cache even within interval.
        processor.resetReliabilityState()
        fakeNowMs += 100L
        processor.process(frame, frameGenerationId = 4L)
        verify(exactly = 3) { mockImageDetector.detectText(any(), any(), any(), any()) }

        // Pass 5: onScreenRotation clears cache even within interval.
        processor.onScreenRotation()
        fakeNowMs += 100L
        processor.process(frame, frameGenerationId = 5L)
        verify(exactly = 4) { mockImageDetector.detectText(any(), any(), any(), any()) }
    }

    // ---- helpers ----

    private fun solidBitmap(color: Int): Bitmap =
        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
            createdBitmaps.add(this)
        }

    private fun createImageCondition(
        id: Long,
        eventId: Long,
        path: String,
        detected: Boolean,
    ): ScreenCondition.Image {
        val condition = ScreenCondition.Image(
            id = Identifier(databaseId = id),
            eventId = Identifier(databaseId = eventId),
            name = "Condition $id",
            threshold = 10,
            shouldBeDetected = true,
            priority = 0,
            path = path,
            area = TEST_AREA,
            detectionType = EXACT,
        )
        val condBitmap = solidBitmap(Color.YELLOW)
        conditionBitmapsByPath[path] = condBitmap
        every {
            mockScalingManager.getScreenConditionScalingInfo(match { (it as? ScreenCondition.Image)?.path == path })
        } returns ScreenConditionScalingInfo.Image(condition, TEST_AREA, TEST_AREA)
        every { mockImageDetector.detectImage(eq(condBitmap), any(), any(), any(), any()) } returns DetectionResult(detected)
        return condition
    }

    private fun newEvent(
        id: Long,
        groupId: Identifier,
        conditions: List<com.buzbuz.smartautoclicker.core.domain.model.condition.Condition>,
        actions: List<com.buzbuz.smartautoclicker.core.domain.model.action.Action> = emptyList(),
    ): Event = Event(
        id = Identifier(databaseId = id),
        groupId = groupId,
        name = "Event $id",
        priority = 0,
        conditions = conditions,
        actions = actions,
        enabledOnStart = true,
        executionFlow = EventExecutionFlow.BREAK_FRAME,
        cooldownMs = 0L,
    )

    private fun newClickAction(
        eventId: Long,
        actionId: Long = 50L,
        priority: Int = 0,
    ): Click = Click(
        id = Identifier(databaseId = actionId),
        eventId = Identifier(databaseId = eventId),
        priority = priority,
        pressDuration = 10L,
        position = Position.Coordinates(
            x = CoordinatesValue.Literal(5),
            y = CoordinatesValue.Literal(5),
        ),
    )
}
