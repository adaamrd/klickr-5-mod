/*
 * Copyright (C) 2024 Kevin Buzeau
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
package com.buzbuz.smartautoclicker.core.processing.data

import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.media.Image
import android.media.projection.MediaProjectionManager
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting

import com.buzbuz.smartautoclicker.code.smart.detectionmodels.text.OCRModelsRepository
import com.buzbuz.smartautoclicker.code.smart.detectionmodels.text.domain.OCRAlphabet
import com.buzbuz.smartautoclicker.code.smart.detectionmodels.text.domain.OCRModel
import com.buzbuz.smartautoclicker.code.smart.detectionmodels.text.domain.OCRModelState
import com.buzbuz.smartautoclicker.core.base.data.AppComponentsProvider
import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers.IO
import com.buzbuz.smartautoclicker.core.bitmaps.BitmapRepository
import com.buzbuz.smartautoclicker.core.common.actions.AndroidActionExecutor
import com.buzbuz.smartautoclicker.core.common.actions.model.HumanizerConfig
import com.buzbuz.smartautoclicker.core.common.intents.thirdparty.ThirdPartyRepository
import com.buzbuz.smartautoclicker.core.display.recorder.DisplayRecorder
import com.buzbuz.smartautoclicker.core.detection.ImageDetector
import com.buzbuz.smartautoclicker.core.detection.NativeDetector
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfigManager
import com.buzbuz.smartautoclicker.core.domain.extensions.getAllOCRAlphabets
import com.buzbuz.smartautoclicker.core.domain.model.counter.Counter
import com.buzbuz.smartautoclicker.core.domain.model.condition.ScreenCondition
import com.buzbuz.smartautoclicker.core.domain.model.event.Event
import com.buzbuz.smartautoclicker.core.domain.model.event.EventGroup
import com.buzbuz.smartautoclicker.core.domain.model.scenario.Scenario
import com.buzbuz.smartautoclicker.core.processing.data.processor.ScenarioProcessor
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.AndroidNetworkDisconnectMonitor
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.CounterCheckpointCoordinator
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.SessionNetworkMonitor
import com.buzbuz.smartautoclicker.core.processing.data.scaling.ScalingManager
import com.buzbuz.smartautoclicker.core.processing.data.scaling.ScreenConditionScalingInfo
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.core.settings.domain.model.HumanizerProfile
import com.buzbuz.smartautoclicker.core.processing.domain.SmartProcessingListener
import com.buzbuz.smartautoclicker.core.processing.domain.model.DiagnosticLogEntry
import com.buzbuz.smartautoclicker.core.processing.domain.model.DiagnosticRingBuffer
import com.buzbuz.smartautoclicker.core.processing.domain.model.LastRunSummary
import com.buzbuz.smartautoclicker.core.processing.domain.model.LiveEventGroupState
import com.buzbuz.smartautoclicker.core.processing.domain.model.StopReason

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.yield

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.time.Duration.Companion.milliseconds

/**
 * Detects [Event] conditions on a display and execute its actions.
 *
 * In order to detect, you must start recording the screen to get images to detect on, this can be done by calling
 * [startScreenRecord]. Or, you can start the detection of a list of [Event] by using [startDetection].
 * The states of the recording and the detection are available in [state].
 * Once you no longer needs to capture or detect, call [stopDetection] or [stopScreenRecord] to release all processing resources.
 */
@Singleton
class DetectorEngine @Inject constructor(
    @param:Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
    private val displayConfigManager: DisplayConfigManager,
    private val bitmapRepository: BitmapRepository,
    private val scalingManager: ScalingManager,
    private val displayRecorder: DisplayRecorder,
    private val actionExecutor: AndroidActionExecutor,
    private val settingsRepository: SettingsRepository,
    private val appComponentsProvider: AppComponentsProvider,
    private val debuggingListener: SmartProcessingListener,
    private val ocrModelsRepository: OCRModelsRepository,
    private val thirdPartyRepository: ThirdPartyRepository,
) {

    /** Process the events conditions to detect them on the screen. */
    private var scenarioProcessor: ScenarioProcessor? = null
    /** Detect the condition images on the screen image. */
    private var imageDetector: ImageDetector? = null
    /** Coordinates loading and dirty-flushing persistent counter checkpoints for the active scenario. */
    private var checkpointCoordinator: CounterCheckpointCoordinator? = null
    /** Adaptive polling controller lowering frame rate while the screen stays unchanged. */
    private var adaptiveFpsController: AdaptiveFpsController = AdaptiveFpsController()
    /** Bounded ring buffer backing [diagnosticLog]. */
    private val diagnosticRingBuffer = DiagnosticRingBuffer()
    /** Window tracking for throttled [currentFps] emissions. */
    private var fpsWindowStartNs: Long = FPS_WINDOW_UNSET
    private var fpsFrameCount: Int = 0

    /** Monotonic nanosecond clock for frame-pacing calculations. */
    @VisibleForTesting internal var monotonicNanos: () -> Long = System::nanoTime
    /** Monotonic millisecond clock for adaptive FPS idle detection. */
    @VisibleForTesting internal var uptimeMillis: () -> Long = SystemClock::uptimeMillis
    /** Factory creating the per-session network disconnect monitor (overridable in unit tests). */
    @VisibleForTesting internal var networkMonitorFactory: (() -> Long) -> SessionNetworkMonitor =
        { clock -> AndroidNetworkDisconnectMonitor(clock) }
    /** Active session network monitor, started on [startDetection] and stopped on [stopDetection]. */
    private var activeNetworkMonitor: SessionNetworkMonitor? = null
    /** Name of the scenario currently being processed (for [lastRunSummary]). */
    private var currentScenarioName: String = ""
    /** Uptime timestamp when the active detection session began. */
    private var sessionStartUptimeMs: Long = 0L

    /** Coroutine scope for the image processing. */
    private var processingScope: CoroutineScope? = null
    /** Coroutine job for the image currently processed. */
    private var processingJob: Job? = null
    /** Coroutine job for the cleaning of the detection once stopped. */
    private var processingShutdownJob: Job? = null
    /** Coroutine job for the debounced orientation change handler. */
    private var orientationChangeJob: Job? = null

    /**
     * When true, [processScreenImages] will exit its loop after the current frame finishes rather
     * than being canceled mid-execution. Used by orientation-change handling so in-progress action
     * sequences are not interrupted.
     */
    @Volatile private var orientationChangeRequested: Boolean = false

    private val screenOrientationListener: (Context) -> Unit = { onScreenOrientationChanged() }

    /** Backing property for [state].*/
    private val _state = MutableStateFlow(DetectorState.CREATED)
    /** Current state of the detector. */
    internal val state: StateFlow<DetectorState> = _state

    private val _currentFps = MutableStateFlow(0f)
    internal val currentFps: StateFlow<Float> = _currentFps

    private val _activeEventGroups = MutableStateFlow<List<LiveEventGroupState>>(emptyList())
    internal val activeEventGroups: StateFlow<List<LiveEventGroupState>> = _activeEventGroups

    private val _activeCounters = MutableStateFlow<Map<String, Double>>(emptyMap())
    internal val activeCounters: StateFlow<Map<String, Double>> = _activeCounters

    private val _diagnosticLog = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    internal val diagnosticLog: StateFlow<List<DiagnosticLogEntry>> = _diagnosticLog

    private val _lastRunSummary = MutableStateFlow<LastRunSummary?>(null)
    internal val lastRunSummary: StateFlow<LastRunSummary?> = _lastRunSummary

    /** Scenario currently processed. Null if not detecting. */
    private var minProcessingDurationNs: Long = DEFAULT_MIN_PROCESSING_DURATION_NS

    /**
     * Start the screen detection.
     *
     * This requires the media projection permission code and its data intent, they both can be retrieved using the
     * results of the activity intent provided by [MediaProjectionManager.createScreenCaptureIntent] (this Intent shows
     * the dialog warning about screen recording privacy). Any attempt to call this method without the correct screen
     * capture intent result will lead to a crash.
     *
     * Once started, you can use [startDetection]. Once you are done, call [stopScreenRecord].
     *
     * @param resultCode the result code provided by the screen capture intent activity result callback
     * [android.app.Activity.onActivityResult]
     * @param data the data intent provided by the screen capture intent activity result callback
     * [android.app.Activity.onActivityResult]
     * @param onRecordingStopped called when the screen recording is no longer running and a new request for media
     * projection should be done.
     */
    internal fun startScreenRecord(
        resultCode: Int,
        data: Intent,
        onRecordingStopped: (() -> Unit)?,
    ) {
        if (_state.value != DetectorState.CREATED) {
            Log.w(TAG, "startScreenRecord: Screen record is already started")
            return
        }

        val displaySize = displayConfigManager.displayConfig.sizePx
        if (displaySize.x <= 0 || displaySize.y <= 0) {
            Log.w(TAG, "startScreenRecord: Invalid display size $displaySize")
            return
        }

        _state.value = DetectorState.TRANSITIONING

        Log.i(TAG, "startScreenRecord")

        processingScope = CoroutineScope(ioDispatcher.limitedParallelism(1))

        displayConfigManager.addOrientationListener(screenOrientationListener)

        processingScope?.launch {
            displayRecorder.apply {
                startProjection(resultCode, data) {
                    Log.w(TAG, "projection lost")
                    this@DetectorEngine.stopScreenRecord(StopReason.PROJECTION_LOST)
                    onRecordingStopped?.invoke()
                }
                startScreenRecord(displaySize)
            }

            _state.emit(
                if (!displayRecorder.validateScreenCapture()) DetectorState.ERROR_SCREEN_IMAGE_CAPTURE_FAILED
                else DetectorState.RECORDING
            )
        }
    }

    /**
     * Start the screen detection.
     *
     * After calling this method, all [Image] displayed on the screen will be checked for the provided clicks conditions
     * fulfillment. For each image, the first event in the list that is detected will be notified through the provided
     * callback.
     * [state] should be RECORDING to capture. Detection can be stopped with [stopDetection] or [stopScreenRecord].
     */
    internal fun startDetection(
        context: Context,
        scenario: Scenario,
        eventGroups: List<EventGroup>,
        counters: List<Counter>,
        liveDebugging: Boolean,
        generateReport: Boolean,
        imageDetectorFactory: () -> ImageDetector? = NativeDetector::newInstance,
    ) {
        if (_state.value != DetectorState.RECORDING) {
            Log.w(TAG, "startDetection: Screen record is not started.")
            return
        }

        val detector = imageDetectorFactory()
        if (detector == null) {
            Log.e(TAG, "startDetection: native library not found.")
            _state.value = DetectorState.ERROR_NATIVE_DETECTOR_LIB_NOT_FOUND
            return
        }

        _state.value = DetectorState.TRANSITIONING

        Log.i(TAG, "startDetection")

        processingScope?.launchProcessingJob {
            try {
                // Setup native detector
                imageDetector = detector
                detector.init()

                // Flat event list
                val allEvents = eventGroups.flatMap { it.events }

                // Setup text detection models if needed
                val requiredAlphabets = allEvents.getAllOCRAlphabets()
                if (requiredAlphabets.isNotEmpty()) {
                    if (!detector.loadOcrModels(requiredAlphabets)) {
                        detector.close()
                        imageDetector = null
                        _state.value = DetectorState.ERROR_OCR_MODEL_NOT_FOUND
                        return@launchProcessingJob
                    }
                }

                // Clear image cache and compute scaling info for detection
                bitmapRepository.clearCache()

                // Set the display projection to the scaled size
                val scaledScreenSize = scalingManager.startScaling(
                    quality = scenario.detectionQuality.toDouble(),
                    events = allEvents,
                    alignWidthToRowStride = true,
                )
                displayRecorder.resizeDisplay(displaySize = scaledScreenSize)
                bitmapRepository.resizeCacheForDetection(
                    requiredBytes = computeDetectionBitmapsBytes(scaledScreenSize, allEvents),
                )

                // Compute minimal processing duration
                val frameLimit = scenario.computeRate
                minProcessingDurationNs =
                    if (frameLimit <= 0.0) DEFAULT_MIN_PROCESSING_DURATION_NS
                    else (ONE_SECOND_IN_NANO / frameLimit).toLong()
                val activeIntervalMs = max(1L, minProcessingDurationNs / ONE_MILLISECOND_IN_NANO)
                adaptiveFpsController = AdaptiveFpsController(activeIntervalMs = activeIntervalMs)

                Log.i(TAG, "Process scenario at ${if (frameLimit == 0.0) "unlimited" else frameLimit} FPS " +
                        "(${minProcessingDurationNs}ns per loop)")

                val humanizerConfig = settingsRepository.getHumanizerProfile().toHumanizerConfig()
                val touchGracePauseSettings = settingsRepository.getTouchGracePauseSettings()
                val freezeWatchdogSettings = settingsRepository.getFreezeWatchdogSettings()
                val stepConfirmSettings = settingsRepository.getStepConfirmSettings()
                val safetyGuardSettings = settingsRepository.getSafetyGuardSettings()

                val coordinator = CounterCheckpointCoordinator(
                    scenarioId = scenario.id.databaseId,
                    settingsRepository = settingsRepository,
                )
                checkpointCoordinator = coordinator
                val counterInitialValues = coordinator.loadInitialValues()

                // Setup listeners if needed
                if (liveDebugging || generateReport) {
                    debuggingListener.onSessionStarted(
                        scenario = scenario,
                        counters = counters,
                        generateLiveEvents = liveDebugging,
                        generateReport = generateReport,
                    )
                }

                // Instantiate the processor and initialize its detection state.
                currentScenarioName = scenario.name
                sessionStartUptimeMs = uptimeMillis()
                resetDiagnosticState()
                scenarioProcessor = ScenarioProcessor(
                    processingTag = appComponentsProvider.originalAppId,
                    imageDetector = detector,
                    scalingManager = scalingManager,
                    randomize = scenario.randomize,
                    eventGroups = eventGroups,
                    counters = counters,
                    bitmapSupplier = bitmapRepository::getImageConditionBitmap,
                    androidExecutor = actionExecutor,
                    thirdPartyRepository = thirdPartyRepository,
                    unblockWorkaroundEnabled = settingsRepository.isInputBlockWorkaroundEnabled(),
                    onStopRequested = { stopDetection(StopReason.COMPLETED) },
                    progressListener = if (liveDebugging || generateReport) debuggingListener else null,
                    humanizerConfig = humanizerConfig,
                    touchGracePauseSettings = touchGracePauseSettings,
                    freezeWatchdogSettings = freezeWatchdogSettings,
                    stepConfirmSettings = stepConfirmSettings,
                    safetyGuardSettings = safetyGuardSettings,
                    counterInitialValues = counterInitialValues,
                    onCounterChanged = { name, value ->
                        coordinator.onCounterChanged(name, value)
                        updateActiveCounter(name, value)
                    },
                    onRequestPause = { stopDetection(StopReason.FREEZE_WATCHDOG) },
                    onRequestStop = { stopDetection(StopReason.SAFETY_GUARD) },
                    latestFrameProvider = { displayRecorder.acquireLatestBitmap() },
                    onDiagnosticEntry = ::appendDiagnosticEntry,
                )
                // Apply touch grace watcher state after ScenarioProcessor construction (ActionExecutor.init calls resetState).
                actionExecutor.setTouchGracePauseEnabled(touchGracePauseSettings.enabled)
                if (touchGracePauseSettings.enabled) {
                    actionExecutor.startUserTouchWatchingIfNeeded()
                }
                scenarioProcessor?.let { processor ->
                    _activeEventGroups.value = processor.getEventGroupsSnapshot()
                    _activeCounters.value = processor.getCounterValuesSnapshot()
                    processor.onScenarioStart(context)
                }

                activeNetworkMonitor?.stop()
                activeNetworkMonitor = networkMonitorFactory(uptimeMillis).also { monitor ->
                    monitor.start(context, sessionStartUptimeMs)
                }

                processScreenImages()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                Log.e(TAG, "Unexpected error in detection startup/loop, recovering to RECORDING", t)
                activeNetworkMonitor?.stop()
                activeNetworkMonitor = null
                publishLastRunSummary(StopReason.ERROR)
                runCatching { imageDetector?.close() }
                imageDetector = null
                scenarioProcessor = null
                actionExecutor.setTouchGracePauseEnabled(false)
                actionExecutor.stopUserTouchWatchingIfNotHeld()
                checkpointCoordinator = null
                adaptiveFpsController.reset()
                resetDiagnosticState()
                scalingManager.stopScaling()
                runCatching { displayRecorder.resizeDisplay(displayConfigManager.displayConfig.sizePx) }
                if (_state.value == DetectorState.TRANSITIONING || _state.value == DetectorState.DETECTING) {
                    _state.emit(DetectorState.RECORDING)
                }
            }
        }
    }

    /** Toggle an event group live on [processingScope] so [EventsState] remains single-threaded. */
    internal fun setEventGroupEnabled(groupId: Long, enabled: Boolean) {
        processingScope?.launch {
            val processor = scenarioProcessor ?: return@launch
            if (processor.setEventGroupEnabled(groupId, enabled)) {
                _activeEventGroups.value = processor.getEventGroupsSnapshot()
            }
        }
    }

    /** Clear all recorded entries in [diagnosticLog]. */
    internal fun clearDiagnosticLog() {
        diagnosticRingBuffer.clear()
        _diagnosticLog.value = emptyList()
    }

    /**
     * Called when the orientation of the screen changes.
     * As we now have different screen metrics, we need to stop and start the virtual display with the correct one.
     */
    private fun onScreenOrientationChanged() {
        if (_state.value != DetectorState.DETECTING && _state.value != DetectorState.RECORDING) return

        Log.d(TAG, "onOrientationChanged")

        orientationChangeJob?.cancel()
        orientationChangeJob = processingScope?.launch {
            delay(ORIENTATION_CHANGE_DEBOUNCE_MS.milliseconds)

            if (_state.value == DetectorState.DETECTING) {
                // Signal the loop to exit after the current frame so in-progress actions finish cleanly.
                orientationChangeRequested = true
                processingJob?.join()
                orientationChangeRequested = false
                debuggingListener.onEventsProcessingCancelled()
            }

            scenarioProcessor?.onScreenRotation()

            displayRecorder.resizeDisplay(
                displaySize = scalingManager.refreshScaling(),
            )

            if (_state.value == DetectorState.DETECTING) {
                adaptiveFpsController.reset()
                resetFpsWindow()
                processingScope?.launchProcessingJob {
                    processScreenImages()
                }
            }
        }
    }

    /**
     * Stop the screen detection started with [startDetection].
     *
     * After a call to this method, the events provided in the start method will no longer be checked on the current
     * image. Note that this will not stop the screen recording, you should still call [stopScreenRecord] to completely
     * release the [DetectorEngine] resources.
     */
    internal fun stopDetection(reason: StopReason = StopReason.USER_STOPPED) {
        if (_state.value != DetectorState.DETECTING) {
            Log.w(TAG, "stopDetection: detection is not started.")
            return
        }
        _state.value = DetectorState.TRANSITIONING

        processingShutdownJob = processingScope?.launch {
            Log.i(TAG, "stopDetection (reason=$reason)")

            activeNetworkMonitor?.stop()
            activeNetworkMonitor = null
            processingJob?.cancelAndJoin()
            processingJob = null
            publishLastRunSummary(reason)
            imageDetector?.close()
            imageDetector = null
            scenarioProcessor?.onScenarioEnd()
            scenarioProcessor = null
            debuggingListener.onSessionEnded()

            actionExecutor.setTouchGracePauseEnabled(false)
            actionExecutor.stopUserTouchWatchingIfNotHeld()
            flushCheckpointsSafely()
            checkpointCoordinator = null
            adaptiveFpsController.reset()
            resetDiagnosticState()

            scalingManager.stopScaling()
            displayRecorder.resizeDisplay(displayConfigManager.displayConfig.sizePx)

            // Bitmaps are cached at their scaled detection size, they are useless for the UI.
            bitmapRepository.clearCache()
            bitmapRepository.resetCacheSize()

            _state.emit(DetectorState.RECORDING)
            processingShutdownJob = null
            minProcessingDurationNs = DEFAULT_MIN_PROCESSING_DURATION_NS
        }
    }

    /**
     * Stop the screen recording and the detection, if any.
     *
     * First, calls [stopDetection] if the detection was active. Then, stop the screen recording and release any related
     * resources.
     */
    internal fun stopScreenRecord(reason: StopReason = StopReason.USER_STOPPED) {
        when (_state.value) {
            DetectorState.DETECTING -> {
                stopDetection(reason)
                stopRecording()
            }
            DetectorState.CREATED -> Unit
            else -> {
                // Recover cleanly from RECORDING, TRANSITIONING, or ERROR_* states so a lost
                // MediaProjection (e.g. when a system screen recorder starts) never deadlocks the engine.
                activeNetworkMonitor?.stop()
                activeNetworkMonitor = null
                processingJob?.cancel()
                processingJob = null
                stopRecording()
            }
        }
    }

    private fun stopRecording() {
        Log.i(TAG, "stopScreenRecord")
        _state.value = DetectorState.TRANSITIONING

        processingScope?.launch {
            processingShutdownJob?.join()

            displayConfigManager.removeOrientationListener(screenOrientationListener)
            displayRecorder.stopProjection()
            _state.emit(DetectorState.CREATED)

            processingScope?.cancel()
            processingScope = null
        }
    }

    /** Process the latest images provided by the [DisplayRecorder]. */
    private suspend fun processScreenImages() {
        _state.emit(DetectorState.DETECTING)

        var processingDurationNs: Long
        var consecutiveNullFrames = 0
        while (processingJob?.isActive == true && !orientationChangeRequested && _state.value == DetectorState.DETECTING) {
            if (activeNetworkMonitor?.shouldAutoStopForDisconnect(uptimeMillis()) == true) {
                Log.w(TAG, "Internet connection lost during online session; auto-stopping detection")
                stopDetection(StopReason.NETWORK_LOST)
                break
            }
            displayRecorder.acquireLatestBitmap()?.let { screenFrame ->
                consecutiveNullFrames = 0
                val frameGenerationId = displayRecorder.frameGenerationId
                val processor = scenarioProcessor
                val frameStartNs = monotonicNanos()
                processor?.process(screenFrame, frameGenerationId)
                val frameEndNs = monotonicNanos()
                processingDurationNs = (frameEndNs - frameStartNs).coerceAtLeast(0L)
                recordFrameForFps(frameEndNs)

                if (processor != null) {
                    refreshActiveEventGroupsIfChanged(processor)
                }

                val actionExecuted = processor?.lastPassExecutedAction == true
                if (actionExecuted) {
                    flushCheckpointsSafely()
                }

                val recommendedIntervalMs = adaptiveFpsController.onFrame(
                    frameGenerationId = frameGenerationId,
                    actionExecuted = actionExecuted,
                    nowMs = uptimeMillis(),
                    enabled = settingsRepository.isAdaptiveFpsEnabled(),
                )
                val targetDurationNs = max(
                    minProcessingDurationNs,
                    recommendedIntervalMs * ONE_MILLISECOND_IN_NANO,
                )

                // Avoid looping infinitely too quickly for nothing.
                if (processingDurationNs < targetDurationNs) {
                    delay(
                        duration = max(
                            a = 1L,
                            b = (targetDurationNs - processingDurationNs) / ONE_MILLISECOND_IN_NANO,
                        ).milliseconds,
                    )
                } else {
                    yield()
                }

            } ?: run {
                consecutiveNullFrames++
                if (consecutiveNullFrames == NULL_FRAME_REFRESH_THRESHOLD) {
                    consecutiveNullFrames = 0
                    displayRecorder.refreshCaptureSurface()
                }
                delay(NO_IMAGE_DELAY_MS.milliseconds)
            }
        }
    }

    private fun publishLastRunSummary(reason: StopReason) {
        val finalCounters = scenarioProcessor?.getCounterValuesSnapshot()
            ?.takeIf { it.isNotEmpty() }
            ?: _activeCounters.value
        val durationMs = if (sessionStartUptimeMs > 0L) {
            (uptimeMillis() - sessionStartUptimeMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val summary = LastRunSummary(
            scenarioName = currentScenarioName,
            stopReason = reason,
            counters = finalCounters,
            durationMs = durationMs,
            timestampMs = System.currentTimeMillis(),
        )
        _lastRunSummary.value = summary

        val shouldNotify = reason == StopReason.NETWORK_LOST ||
            reason == StopReason.PROJECTION_LOST ||
            reason == StopReason.COMPLETED ||
            reason == StopReason.ERROR ||
            (reason == StopReason.USER_STOPPED && finalCounters.isNotEmpty())
        if (shouldNotify) {
            runCatching {
                actionExecutor.postNotification(
                    AndroidNetworkDisconnectMonitor.buildRunSummaryNotificationRequest(summary),
                )
            }
        }
    }

    private fun appendDiagnosticEntry(entry: DiagnosticLogEntry) {
        _diagnosticLog.value = diagnosticRingBuffer.add(entry)
    }

    private fun updateActiveCounter(name: String, value: Double) {
        val current = _activeCounters.value
        if (current[name] != value) {
            _activeCounters.value = current + (name to value)
        }
    }

    private fun refreshActiveEventGroupsIfChanged(processor: ScenarioProcessor) {
        val current = _activeEventGroups.value
        for (i in current.indices) {
            val group = current[i]
            if (group.isEnabled != processor.isEventGroupEnabled(group.id)) {
                _activeEventGroups.value = processor.getEventGroupsSnapshot()
                return
            }
        }
    }

    private fun recordFrameForFps(nowNs: Long) {
        if (fpsWindowStartNs < 0L) {
            fpsWindowStartNs = nowNs
            fpsFrameCount = 0
            return
        }
        val elapsedNs = nowNs - fpsWindowStartNs
        if (elapsedNs < 0L) {
            fpsWindowStartNs = nowNs
            fpsFrameCount = 0
            return
        }
        fpsFrameCount++
        if (elapsedNs >= FPS_UPDATE_WINDOW_NS) {
            val fps = (fpsFrameCount.toFloat() * ONE_SECOND_IN_NANO.toFloat()) / elapsedNs.toFloat()
            val previous = _currentFps.value
            if (previous == 0f || abs(fps - previous) >= FPS_MIN_DELTA) {
                _currentFps.value = fps
            }
            fpsWindowStartNs = nowNs
            fpsFrameCount = 0
        }
    }

    private fun resetFpsWindow() {
        fpsWindowStartNs = FPS_WINDOW_UNSET
        fpsFrameCount = 0
    }

    private fun resetDiagnosticState() {
        resetFpsWindow()
        _currentFps.value = 0f
        _activeEventGroups.value = emptyList()
        _activeCounters.value = emptyMap()
        clearDiagnosticLog()
    }

    private suspend fun flushCheckpointsSafely() {
        try {
            checkpointCoordinator?.flushIfDirty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            Log.w(TAG, "Failed to flush counter checkpoints", error)
        }
    }

    /**
     * Creates a new job executing the provided job automatically once the job is effectively created.
     * This allows to check the job state correctly within the [block], even quickly after its start, as the [launch]
     * method with the [CoroutineStart.DEFAULT] starts the coroutine execution before returning the resulting [Job].
     *
     * The job will be affected to the [processingJob] variable.
     *
     * @param block the coroutine code which will be invoked in the context of the provided scope.
     */
    private fun CoroutineScope.launchProcessingJob(block: suspend CoroutineScope.() -> Unit) {
        processingJob = launch(
            start = CoroutineStart.LAZY,
            block = block,
        )
        processingJob?.start()
    }

    private suspend fun ImageDetector.loadOcrModels(required: Set<OCRAlphabet>): Boolean {
        val ocrDetectModelPath = ocrModelsRepository.getDetectionModel()?.getOCRModelPath()
        val ocrRecoModels = ocrModelsRepository.getTextConditionsRecognitionModels(required)
        if (ocrDetectModelPath.isNullOrEmpty() || ocrRecoModels.size != required.size) {
            Log.e(TAG, "Can't start detection, OCR models config is invalid. " +
                    "Detection:$ocrDetectModelPath; Recognition:$ocrRecoModels")
            return false
        }

        return loadTextDetectionModels(ocrDetectModelPath, ocrRecoModels)
    }

    /**
     * Size of the bitmaps accessed on each detection loop: all image conditions at their scaled size, and the screen
     * capture. The capture is counted twice, as a screen rotation creates a new one with swapped dimensions.
     */
    private fun computeDetectionBitmapsBytes(scaledScreenSize: Point, screenEvents: List<Event>): Long {
        val conditionsBytes = screenEvents
            .asSequence()
            .flatMap { event -> event.conditions }
            .filterIsInstance<ScreenCondition.Image>()
            .mapNotNull { condition ->
                val imageArea = (scalingManager.getScreenConditionScalingInfo(condition)
                        as? ScreenConditionScalingInfo.Image)?.imageArea ?: return@mapNotNull null
                Triple(condition.path, imageArea.width(), imageArea.height())
            }
            .distinct()
            .sumOf { (_, width, height) -> width.toArgbBytes(height) }

        return conditionsBytes + 2 * scaledScreenSize.x.toArgbBytes(scaledScreenSize.y)
    }
}

private fun Int.toArgbBytes(height: Int): Long =
    toLong() * height * ARGB_8888_BYTES_PER_PIXEL

private fun HumanizerProfile.toHumanizerConfig(): HumanizerConfig =
    HumanizerConfig(
        enabled = enabled,
        positionOffsetPx = positionOffsetPx,
        durationJitterPercent = durationJitterPercent,
        pauseJitterPercent = pauseJitterPercent,
        bezierEnabled = bezierEnabled,
        bezierCurvatureRatio = bezierCurvatureRatio,
    )

private fun OCRModel.getOCRModelPath(): String? =
    (state as? OCRModelState.Installed)?.path

private suspend fun OCRModelsRepository.getTextConditionsRecognitionModels(required: Set<OCRAlphabet>): Map<String, String> =
    buildMap {
        required.forEach { alphabet ->
            val modelPath = getRecognitionModelPath(alphabet) ?: return@forEach
            put(alphabet.name, modelPath)
        }
    }


/** The different states of the [DetectorEngine]. */
internal enum class DetectorState {
    /** The engine is created and ready to be used. */
    CREATED,
    /**
     * The engine is transitioning between two states.
     * During this state, all call to the engine will be ignored.
     */
    TRANSITIONING,
    /** The screen is being recorded. */
    RECORDING,
    /** The screen is being recorded and the detection is running. */
    DETECTING,
    /** The native lib can't be loaded and the detection can't be used. */
    ERROR_NATIVE_DETECTOR_LIB_NOT_FOUND,
    /** The text detection models required for this scenario are not found. */
    ERROR_OCR_MODEL_NOT_FOUND,
    /** The device's GPU driver can't expose screen capture buffers for CPU access. */
    ERROR_SCREEN_IMAGE_CAPTURE_FAILED,
}

/**
 * Waiting delay after getting a null image.
 * This is to avoid spamming when there is no image.
 */
private const val NO_IMAGE_DELAY_MS = 20L
/** Consecutive null frame polls (~1s at 20ms) before nudging the VirtualDisplay capture surface. */
private const val NULL_FRAME_REFRESH_THRESHOLD = 50
/** Debounce delay for orientation changes, to avoid restarting detection on every intermediate rotation event. */
private const val ORIENTATION_CHANGE_DEBOUNCE_MS = 100L

/** The value of 1 second in nanoseconds. */
private const val ONE_SECOND_IN_NANO = 1000000000L
/** The value of 1 milliseconds  in nanoseconds.*/
private const val ONE_MILLISECOND_IN_NANO = 1000000L
/** The default minimal processing duration in nanoseconds. */
private const val DEFAULT_MIN_PROCESSING_DURATION_NS = ONE_MILLISECOND_IN_NANO

private const val ARGB_8888_BYTES_PER_PIXEL = 4

private const val FPS_WINDOW_UNSET = -1L
private const val FPS_UPDATE_WINDOW_NS = 250L * ONE_MILLISECOND_IN_NANO
private const val FPS_MIN_DELTA = 0.2f

/** Tag for logs. */
private const val TAG = "DetectorEngine"