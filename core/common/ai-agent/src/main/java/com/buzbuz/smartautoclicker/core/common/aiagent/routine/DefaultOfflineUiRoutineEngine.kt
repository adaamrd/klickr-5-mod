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
package com.buzbuz.smartautoclicker.core.common.aiagent.routine

import android.os.SystemClock

import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentDeviceController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineRoutineStep
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutineEngine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sequential executor for 100% offline UI-Tree routines backed by [AgentServiceBridge].
 * Supports instant cooperative cancellation via [stop].
 */
@Singleton
class DefaultOfflineUiRoutineEngine internal constructor(
    private val serviceBridge: AgentServiceBridge,
    private val ioDispatcher: CoroutineDispatcher,
    private val pollIntervalMs: Long,
    private val delayFn: suspend (Long) -> Unit,
    private val clockMs: () -> Long,
) : OfflineUiRoutineEngine {

    @Inject
    constructor(
        serviceBridge: AgentServiceBridge,
        @Dispatcher(HiltCoroutineDispatchers.IO) ioDispatcher: CoroutineDispatcher,
    ) : this(
        serviceBridge = serviceBridge,
        ioDispatcher = ioDispatcher,
        pollIntervalMs = DEFAULT_POLL_INTERVAL_MS,
        delayFn = { ms -> delay(ms) },
        clockMs = { SystemClock.elapsedRealtime() },
    )

    private val engineScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val runLock = Any()
    private var activeRun: ActiveRun? = null

    private val _state = MutableStateFlow<AgentRunState>(AgentRunState.Idle)
    override val state: StateFlow<AgentRunState> = _state.asStateFlow()

    override suspend fun runRoutine(routine: OfflineUiRoutine): AgentRunState {
        val run = launchRoutineInternal(routine)
        return try {
            run.result.await()
        } catch (ce: CancellationException) {
            cancelRunIfCurrent(run, "Cancelled")
            throw ce
        }
    }

    override fun startRoutine(routine: OfflineUiRoutine) {
        launchRoutineInternal(routine)
    }

    override fun stop(reason: String) {
        val previous = synchronized(runLock) {
            val current = activeRun
            activeRun = null
            current
        }
        previous?.stopReason?.compareAndSet(null, reason)
        previous?.job?.cancel()
        _state.value = AgentRunState.Stopped(reason)
    }

    private fun launchRoutineInternal(routine: OfflineUiRoutine): ActiveRun {
        val stopReason = AtomicReference<String?>(null)
        val resultDeferred = CompletableDeferred<AgentRunState>()
        lateinit var newRun: ActiveRun

        val previous = synchronized(runLock) {
            val old = activeRun
            old?.stopReason?.compareAndSet(null, "Superseded by new routine")
            val job = engineScope.launch(start = CoroutineStart.LAZY) {
                val finalState = try {
                    executeRoutine(routine, newRun)
                } catch (_: CancellationException) {
                    AgentRunState.Stopped(stopReason.get() ?: DEFAULT_STOP_REASON)
                } catch (ex: Exception) {
                    AgentRunState.Failed(ex.message ?: "Routine execution failed")
                }

                synchronized(runLock) {
                    if (activeRun === newRun) {
                        activeRun = null
                        _state.value = finalState
                    }
                }
                resultDeferred.complete(finalState)
            }
            newRun = ActiveRun(job = job, stopReason = stopReason, result = resultDeferred)
            activeRun = newRun
            old
        }
        previous?.job?.cancel()
        newRun.job.start()
        return newRun
    }

    private fun cancelRunIfCurrent(run: ActiveRun, reason: String) {
        val shouldCancel = synchronized(runLock) {
            if (activeRun === run) {
                activeRun = null
                true
            } else {
                false
            }
        }
        if (shouldCancel) {
            run.stopReason.compareAndSet(null, reason)
            run.job.cancel()
            _state.value = AgentRunState.Stopped(reason)
        }
    }

    private suspend fun executeRoutine(
        routine: OfflineUiRoutine,
        run: ActiveRun,
    ): AgentRunState {
        if (routine.steps.isEmpty()) {
            return AgentRunState.Failed("Routine '${routine.name}' has no steps")
        }

        val controller = serviceBridge.getController()
        if (controller == null || !controller.isServiceConnected()) {
            return AgentRunState.Failed("Accessibility service not connected")
        }

        val totalSteps = routine.steps.size
        for ((index, step) in routine.steps.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (!controller.isServiceConnected()) {
                return AgentRunState.Failed("Accessibility service disconnected")
            }

            updateStateIfCurrent(
                run = run,
                newState = AgentRunState.RunningRoutine(
                    routineId = routine.id,
                    routineName = routine.name,
                    stepIndex = index,
                    totalSteps = totalSteps,
                    statusText = describeStep(step),
                ),
            )

            val failureMessage = executeStep(controller, step)
            if (failureMessage != null) {
                return AgentRunState.Failed("Step ${index + 1}/$totalSteps failed: $failureMessage")
            }
        }

        return AgentRunState.Completed("Completed routine: ${routine.name}")
    }

    private fun updateStateIfCurrent(run: ActiveRun, newState: AgentRunState) {
        synchronized(runLock) {
            if (activeRun === run) {
                _state.value = newState
            }
        }
    }

    private suspend fun executeStep(
        controller: AgentDeviceController,
        step: OfflineRoutineStep,
    ): String? = when (step) {
        is OfflineRoutineStep.TapText -> {
            val target = controller.captureUiTree().nodes.firstOrNull { nodeMatchesText(it, step.text, step.exact) }
                ?: return "Text not found: ${step.text}"
            if (controller.tap(target.centerX, target.centerY)) null else "Failed to tap text: ${step.text}"
        }
        is OfflineRoutineStep.TapId -> {
            val target = controller.captureUiTree().nodes.firstOrNull { nodeMatchesViewId(it, step.viewId) }
                ?: return "View ID not found: ${step.viewId}"
            if (controller.tap(target.centerX, target.centerY)) null else "Failed to tap view ID: ${step.viewId}"
        }
        is OfflineRoutineStep.TapCoords -> {
            val duration = step.durationMs.coerceIn(
                DefaultRoutineJsonCodec.MIN_GESTURE_MS,
                DefaultRoutineJsonCodec.MAX_GESTURE_MS,
            )
            if (controller.tap(step.x, step.y, duration)) null else "Failed to tap (${step.x}, ${step.y})"
        }
        is OfflineRoutineStep.Swipe -> {
            val duration = step.durationMs.coerceIn(
                DefaultRoutineJsonCodec.MIN_GESTURE_MS,
                DefaultRoutineJsonCodec.MAX_GESTURE_MS,
            )
            val ok = controller.swipe(step.startX, step.startY, step.endX, step.endY, duration)
            if (ok) null else "Failed to swipe"
        }
        is OfflineRoutineStep.TypeText -> {
            if (controller.typeText(step.text, step.submit)) null else "Failed to type text"
        }
        is OfflineRoutineStep.Back -> {
            if (controller.performBack()) null else "Failed to perform Back"
        }
        is OfflineRoutineStep.Home -> {
            if (controller.performHome()) null else "Failed to perform Home"
        }
        is OfflineRoutineStep.Recents -> {
            if (controller.performRecents()) null else "Failed to open Recents"
        }
        is OfflineRoutineStep.WaitForText -> executeWaitForText(controller, step)
        is OfflineRoutineStep.WaitMs -> {
            val clamped = step.durationMs.coerceIn(
                DefaultRoutineJsonCodec.MIN_WAIT_MS,
                DefaultRoutineJsonCodec.MAX_WAIT_MS,
            )
            if (clamped > 0L) delayFn(clamped)
            null
        }
        is OfflineRoutineStep.LaunchApp -> {
            if (controller.launchApp(step.packageName)) null else "Failed to launch ${step.packageName}"
        }
        is OfflineRoutineStep.AssertText -> {
            val found = controller.captureUiTree().nodes.any { nodeMatchesText(it, step.text, exact = false) }
            if (found) null else "Assertion failed, text not found: ${step.text}"
        }
    }

    private suspend fun executeWaitForText(
        controller: AgentDeviceController,
        step: OfflineRoutineStep.WaitForText,
    ): String? {
        val timeoutMs = step.timeoutMs.coerceIn(
            DefaultRoutineJsonCodec.MIN_WAIT_FOR_TEXT_MS,
            DefaultRoutineJsonCodec.MAX_WAIT_MS,
        )
        val intervalMs = pollIntervalMs.coerceAtLeast(1L)
        val startMs = clockMs()

        while (true) {
            currentCoroutineContext().ensureActive()
            if (!controller.isServiceConnected()) {
                return "Accessibility service disconnected"
            }
            if (controller.captureUiTree().nodes.any { nodeMatchesText(it, step.text, exact = false) }) {
                return null
            }
            val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
            if (elapsedMs >= timeoutMs) {
                return "Timed out waiting for text: ${step.text}"
            }
            delayFn(minOf(intervalMs, timeoutMs - elapsedMs))
        }
    }

    private fun nodeMatchesText(node: UiNodeElement, query: String, exact: Boolean): Boolean {
        val target = query.trim()
        if (target.isEmpty()) return false
        return if (exact) {
            node.text.equals(target, ignoreCase = true) ||
                node.contentDesc.equals(target, ignoreCase = true)
        } else {
            node.text.contains(target, ignoreCase = true) ||
                node.contentDesc.contains(target, ignoreCase = true)
        }
    }

    private fun nodeMatchesViewId(node: UiNodeElement, viewId: String): Boolean {
        val target = viewId.trim()
        if (target.isEmpty()) return false
        return node.viewId.equals(target, ignoreCase = true) ||
            node.viewId.endsWith(":id/$target", ignoreCase = true)
    }

    private fun describeStep(step: OfflineRoutineStep): String = when (step) {
        is OfflineRoutineStep.TapText -> "Tapping '${step.text}'"
        is OfflineRoutineStep.TapId -> "Tapping ID '${step.viewId}'"
        is OfflineRoutineStep.TapCoords -> "Tapping (${step.x}, ${step.y})"
        is OfflineRoutineStep.Swipe -> "Swiping (${step.startX},${step.startY}) -> (${step.endX},${step.endY})"
        is OfflineRoutineStep.TypeText -> "Typing text"
        is OfflineRoutineStep.Back -> "Pressing Back"
        is OfflineRoutineStep.Home -> "Pressing Home"
        is OfflineRoutineStep.Recents -> "Opening Recents"
        is OfflineRoutineStep.WaitForText -> "Waiting for '${step.text}'"
        is OfflineRoutineStep.WaitMs -> "Waiting ${step.durationMs} ms"
        is OfflineRoutineStep.LaunchApp -> "Launching ${step.packageName}"
        is OfflineRoutineStep.AssertText -> "Checking '${step.text}'"
    }

    private class ActiveRun(
        val job: Job,
        val stopReason: AtomicReference<String?>,
        val result: CompletableDeferred<AgentRunState>,
    )

    internal companion object {
        const val DEFAULT_POLL_INTERVAL_MS = 250L
        const val DEFAULT_STOP_REASON = "Stopped by user"
    }
}
