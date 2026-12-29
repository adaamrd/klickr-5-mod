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
package com.buzbuz.smartautoclicker.core.common.aiagent.agent

import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentAction
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentDeviceController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiClientResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderClient
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshot

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Autonomous observe-decide-act agent controller with strict action allowlisting,
 * clamped `maxSteps` cap, duplicate-action loop breaker, and cooperative emergency stop.
 */
@Singleton
class DefaultLiveAiAgentController internal constructor(
    private val configStore: AgentConfigStore,
    private val secretVault: AgentSecretVault,
    private val serviceBridge: AgentServiceBridge,
    private val aiProviderClient: AiProviderClient,
    private val ioDispatcher: CoroutineDispatcher,
    private val settleDelayMs: Long,
    private val delayFn: suspend (Long) -> Unit,
) : LiveAiAgentController {

    @Inject
    constructor(
        configStore: AgentConfigStore,
        secretVault: AgentSecretVault,
        serviceBridge: AgentServiceBridge,
        aiProviderClient: AiProviderClient,
        @Dispatcher(HiltCoroutineDispatchers.IO) ioDispatcher: CoroutineDispatcher,
    ) : this(
        configStore = configStore,
        secretVault = secretVault,
        serviceBridge = serviceBridge,
        aiProviderClient = aiProviderClient,
        ioDispatcher = ioDispatcher,
        settleDelayMs = DEFAULT_SETTLE_DELAY_MS,
        delayFn = { ms -> delay(ms) },
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val activeJob = AtomicReference<Job?>(null)
    private val activeRunId = AtomicLong(0L)
    private val lastStopReason = AtomicReference("Stopped by user")

    private val _state = MutableStateFlow<AgentRunState>(AgentRunState.Idle)
    override val state: StateFlow<AgentRunState> = _state.asStateFlow()

    override fun start(goal: String, maxStepsOverride: Int?): Boolean {
        val trimmedGoal = goal.trim()
        if (trimmedGoal.isEmpty()) {
            _state.value = AgentRunState.Failed("Goal must not be blank")
            return false
        }

        val runId = activeRunId.incrementAndGet()
        activeJob.getAndSet(null)?.cancel()

        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                runInternal(runId, trimmedGoal, maxStepsOverride)
            } catch (_: CancellationException) {
                // State transition is handled by stop() or superseded start().
            } finally {
                if (activeRunId.get() == runId) {
                    activeJob.set(null)
                }
            }
        }
        activeJob.set(job)
        job.start()
        return true
    }

    override suspend fun run(goal: String, maxStepsOverride: Int?): AgentRunState = withContext(ioDispatcher) {
        val trimmedGoal = goal.trim()
        if (trimmedGoal.isEmpty()) {
            val failed = AgentRunState.Failed("Goal must not be blank")
            _state.value = failed
            return@withContext failed
        }

        val runId = activeRunId.incrementAndGet()
        activeJob.getAndSet(null)?.cancel()

        coroutineScope {
            val deferred = async(start = CoroutineStart.LAZY) {
                runInternal(runId, trimmedGoal, maxStepsOverride)
            }
            activeJob.set(deferred)
            deferred.start()
            try {
                deferred.await()
            } catch (ex: CancellationException) {
                if (!currentCoroutineContext().isActive) {
                    if (activeRunId.get() == runId) {
                        _state.value = AgentRunState.Stopped(lastStopReason.get())
                    }
                    throw ex
                }
                AgentRunState.Stopped(lastStopReason.get())
            } finally {
                if (activeRunId.get() == runId) {
                    activeJob.set(null)
                }
            }
        }
    }

    override fun stop(reason: String) {
        lastStopReason.set(reason)
        activeRunId.incrementAndGet()
        activeJob.getAndSet(null)?.cancel()
        _state.value = AgentRunState.Stopped(reason)
    }

    private suspend fun runInternal(
        runId: Long,
        goal: String,
        maxStepsOverride: Int?,
    ): AgentRunState {
        val config = configStore.getConfig()
        val apiKey = secretVault.getApiKey()
        if (config.providerType.requiresApiKey && apiKey.isNullOrBlank()) {
            return emitIfCurrent(runId, AgentRunState.Failed("API key is required for ${config.providerType.name}"))
        }

        val maxSteps = (maxStepsOverride ?: config.maxSteps)
            .coerceIn(AiAgentDefaults.MIN_MAX_STEPS, AiAgentDefaults.MAX_MAX_STEPS)

        var lastActionLabel = "Starting"
        var lastNormalizedAction: String? = null
        var lastStructuralHash: String? = null
        var repeatedActionCount = 0

        for (step in 1..maxSteps) {
            currentCoroutineContext().ensureActive()

            val controller = serviceBridge.getController()
            if (controller == null || !controller.isServiceConnected()) {
                return emitIfCurrent(runId, AgentRunState.Failed("Accessibility service is not connected"))
            }

            val uiTree = controller.captureUiTree()
            val screenshot = controller.captureScreenshot(forceRefresh = false)
            val som = if (screenshot is ScreenshotCaptureResult.Success) {
                // Do not recycle screenshot.bitmap; SilentScreenshotCapture owns its cached copy.
                try {
                    controller.renderSom(screenshot.bitmap, uiTree.nodes)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (_: Throwable) {
                    null
                }
            } else {
                null
            }

            emitIfCurrent(
                runId,
                AgentRunState.RunningAgent(
                    goal = goal,
                    step = step,
                    maxSteps = maxSteps,
                    lastAction = lastActionLabel,
                )
            )

            val prompt = buildStepPrompt(
                goal = goal,
                step = step,
                maxSteps = maxSteps,
                lastAction = lastActionLabel,
                uiTree = uiTree,
                hasImage = som != null,
            )

            val response = aiProviderClient.complete(
                config = config,
                apiKey = apiKey,
                systemPrompt = SYSTEM_PROMPT,
                userPrompt = prompt,
                imageBase64Jpeg = som?.base64,
            )
            currentCoroutineContext().ensureActive()

            if (response is AiClientResult.Error) {
                return emitIfCurrent(runId, AgentRunState.Failed(response.message))
            }

            val rawText = (response as AiClientResult.Success).value
            val action = parseAgentAction(rawText).getOrElse { error ->
                return emitIfCurrent(
                    runId,
                    AgentRunState.Failed("Invalid agent action: ${error.message ?: "parse error"}")
                )
            }

            if (action is AgentAction.Done) {
                return emitIfCurrent(
                    runId,
                    AgentRunState.Completed(action.summary.ifBlank { "Goal completed" })
                )
            }
            if (action is AgentAction.Fail) {
                return emitIfCurrent(
                    runId,
                    AgentRunState.Failed(action.reason.ifBlank { "Agent reported failure" })
                )
            }

            val normalizedKey = normalizeActionKey(action)
            if (normalizedKey == lastNormalizedAction && uiTree.structuralHash == lastStructuralHash) {
                repeatedActionCount += 1
            } else {
                lastNormalizedAction = normalizedKey
                lastStructuralHash = uiTree.structuralHash
                repeatedActionCount = 1
            }
            if (repeatedActionCount >= MAX_DUPLICATE_ACTIONS) {
                return emitIfCurrent(
                    runId,
                    AgentRunState.Stopped("Loop detected: repeated action on unchanged screen")
                )
            }

            val executionError = executeAction(controller, uiTree, action)
            if (executionError != null) {
                return emitIfCurrent(runId, AgentRunState.Failed(executionError))
            }

            lastActionLabel = describeAction(action)
            emitIfCurrent(
                runId,
                AgentRunState.RunningAgent(
                    goal = goal,
                    step = step,
                    maxSteps = maxSteps,
                    lastAction = lastActionLabel,
                )
            )

            if (step < maxSteps && action !is AgentAction.Wait && settleDelayMs > 0L) {
                delayFn(settleDelayMs)
            }
        }

        return emitIfCurrent(runId, AgentRunState.Stopped("Reached max steps limit ($maxSteps)"))
    }

    private suspend fun executeAction(
        controller: AgentDeviceController,
        uiTree: UiTreeSnapshot,
        action: AgentAction,
    ): String? {
        val screenSize = controller.getScreenSize()
        val width = if (screenSize.width > 0) screenSize.width else uiTree.screenWidth
        val height = if (screenSize.height > 0) screenSize.height else uiTree.screenHeight

        return when (action) {
            is AgentAction.TapMark -> {
                val target = uiTree.nodes.firstOrNull { it.index == action.index }
                    ?: return "Mark index [${action.index}] is not present in current snapshot"
                if (controller.tap(target.centerX, target.centerY)) null else "Failed to tap mark [${action.index}]"
            }
            is AgentAction.Tap -> {
                if (!isPointInBounds(action.x, action.y, width, height)) {
                    return "Tap coordinates (${action.x}, ${action.y}) out of screen bounds"
                }
                if (controller.tap(action.x, action.y)) null else "Failed to tap (${action.x}, ${action.y})"
            }
            is AgentAction.Swipe -> {
                if (!isPointInBounds(action.startX, action.startY, width, height) ||
                    !isPointInBounds(action.endX, action.endY, width, height)
                ) {
                    return "Swipe coordinates out of screen bounds"
                }
                val duration = action.durationMs.coerceIn(MIN_SWIPE_DURATION_MS, MAX_SWIPE_DURATION_MS)
                val ok = controller.swipe(action.startX, action.startY, action.endX, action.endY, duration)
                if (ok) null else "Failed to swipe"
            }
            is AgentAction.Type -> {
                if (controller.typeText(action.text, action.submit)) null else "Failed to type text"
            }
            is AgentAction.Back -> {
                if (controller.performBack()) null else "Failed to perform back action"
            }
            is AgentAction.Home -> {
                if (controller.performHome()) null else "Failed to perform home action"
            }
            is AgentAction.Recents -> {
                if (controller.performRecents()) null else "Failed to perform recents action"
            }
            is AgentAction.Wait -> {
                delayFn(action.durationMs.coerceIn(MIN_WAIT_DURATION_MS, MAX_WAIT_DURATION_MS))
                null
            }
            is AgentAction.Done,
            is AgentAction.Fail,
            -> null
        }
    }

    private fun isPointInBounds(x: Int, y: Int, width: Int, height: Int): Boolean {
        if (x < 0 || y < 0) return false
        if (width > 0 && x >= width) return false
        if (height > 0 && y >= height) return false
        return true
    }

    private fun emitIfCurrent(runId: Long, nextState: AgentRunState): AgentRunState {
        if (activeRunId.get() == runId) {
            _state.value = nextState
        }
        return nextState
    }

    private fun buildStepPrompt(
        goal: String,
        step: Int,
        maxSteps: Int,
        lastAction: String,
        uiTree: UiTreeSnapshot,
        hasImage: Boolean,
    ): String = buildString {
        appendLine("Goal: $goal")
        appendLine("Step: $step/$maxSteps")
        appendLine("Previous action: $lastAction")
        appendLine("Screen: ${uiTree.screenWidth}x${uiTree.screenHeight}")
        if (uiTree.packageName.isNotBlank()) {
            appendLine("Package: ${uiTree.packageName}")
        }
        if (hasImage) {
            appendLine("Annotated Set-of-Mark screenshot attached; boxes [index] match nodes below.")
        }
        appendLine("Nodes:")
        if (uiTree.nodes.isEmpty()) {
            appendLine("(none)")
        } else {
            appendLine(formatUiNodesForPrompt(uiTree.nodes))
        }
        appendLine()
        appendLine("Return ONLY one JSON action from: tapMark, tap, swipe, type, back, home, recents, wait, done, fail.")
    }.trimEnd()

    private fun normalizeActionKey(action: AgentAction): String = when (action) {
        is AgentAction.TapMark -> "tapMark:${action.index}"
        is AgentAction.Tap -> "tap:${action.x},${action.y}"
        is AgentAction.Swipe -> "swipe:${action.startX},${action.startY},${action.endX},${action.endY}"
        is AgentAction.Type -> "type:${action.text}:${action.submit}"
        is AgentAction.Back -> "back"
        is AgentAction.Home -> "home"
        is AgentAction.Recents -> "recents"
        is AgentAction.Wait -> "wait:${action.durationMs}"
        is AgentAction.Done -> "done"
        is AgentAction.Fail -> "fail"
    }

    private fun describeAction(action: AgentAction): String = when (action) {
        is AgentAction.TapMark -> "tapMark [${action.index}]"
        is AgentAction.Tap -> "tap (${action.x}, ${action.y})"
        is AgentAction.Swipe -> "swipe (${action.startX},${action.startY})->(${action.endX},${action.endY})"
        is AgentAction.Type -> "type (${action.text.length} chars)"
        is AgentAction.Back -> "back"
        is AgentAction.Home -> "home"
        is AgentAction.Recents -> "recents"
        is AgentAction.Wait -> "wait ${action.durationMs}ms"
        is AgentAction.Done -> "done"
        is AgentAction.Fail -> "fail"
    }

    companion object {
        const val DEFAULT_SETTLE_DELAY_MS = 600L
        const val MAX_DUPLICATE_ACTIONS = 3
        private const val MIN_WAIT_DURATION_MS = 0L
        private const val MAX_WAIT_DURATION_MS = 10_000L
        private const val MIN_SWIPE_DURATION_MS = 1L
        private const val MAX_SWIPE_DURATION_MS = 5_000L
        private const val DEFAULT_SWIPE_DURATION_MS = 300L
        private const val DEFAULT_WAIT_DURATION_MS = 500L

        private const val SYSTEM_PROMPT =
            "You control an Android device one step at a time. Respond ONLY with a single raw JSON object " +
                "containing \"action\" (one of: tapMark, tap, swipe, type, back, home, recents, wait, done, fail) " +
                "and its required fields. No markdown fences or extra text."

        /** Strictly parses and allowlist-validates a single model JSON action response. */
        internal fun parseAgentAction(rawResponse: String): Result<AgentAction> {
            val cleaned = stripMarkdownCodeFences(rawResponse)
            val obj = try {
                Json.parseToJsonElement(cleaned) as? JsonObject
            } catch (_: Throwable) {
                return Result.failure(IllegalArgumentException("Response is not valid JSON"))
            } ?: return Result.failure(IllegalArgumentException("Response JSON must be an object"))

            val actionName = obj.strictString("action")?.trim()
                ?: return Result.failure(IllegalArgumentException("Missing string field 'action'"))
            val reason = obj.optionalString("reason").orEmpty()

            return when (actionName) {
                "tapMark" -> {
                    val index = obj.strictInt("index")
                        ?: return Result.failure(IllegalArgumentException("tapMark requires integer 'index'"))
                    if (index < 1) {
                        return Result.failure(IllegalArgumentException("tapMark 'index' must be >= 1"))
                    }
                    Result.success(AgentAction.TapMark(index = index, reason = reason))
                }
                "tap" -> {
                    val x = obj.strictInt("x")
                        ?: return Result.failure(IllegalArgumentException("tap requires integer 'x'"))
                    val y = obj.strictInt("y")
                        ?: return Result.failure(IllegalArgumentException("tap requires integer 'y'"))
                    if (x < 0 || y < 0) {
                        return Result.failure(IllegalArgumentException("tap coordinates must be >= 0"))
                    }
                    Result.success(AgentAction.Tap(x = x, y = y, reason = reason))
                }
                "swipe" -> {
                    val startX = obj.strictInt("startX")
                        ?: return Result.failure(IllegalArgumentException("swipe requires integer 'startX'"))
                    val startY = obj.strictInt("startY")
                        ?: return Result.failure(IllegalArgumentException("swipe requires integer 'startY'"))
                    val endX = obj.strictInt("endX")
                        ?: return Result.failure(IllegalArgumentException("swipe requires integer 'endX'"))
                    val endY = obj.strictInt("endY")
                        ?: return Result.failure(IllegalArgumentException("swipe requires integer 'endY'"))
                    if (startX < 0 || startY < 0 || endX < 0 || endY < 0) {
                        return Result.failure(IllegalArgumentException("swipe coordinates must be >= 0"))
                    }
                    val durationMs = if (obj.containsKey("durationMs")) {
                        obj.strictLong("durationMs")
                            ?: return Result.failure(IllegalArgumentException("swipe 'durationMs' must be numeric"))
                    } else {
                        DEFAULT_SWIPE_DURATION_MS
                    }.coerceIn(MIN_SWIPE_DURATION_MS, MAX_SWIPE_DURATION_MS)
                    Result.success(
                        AgentAction.Swipe(
                            startX = startX,
                            startY = startY,
                            endX = endX,
                            endY = endY,
                            durationMs = durationMs,
                            reason = reason,
                        )
                    )
                }
                "type" -> {
                    val text = obj.strictString("text")
                        ?: return Result.failure(IllegalArgumentException("type requires string 'text'"))
                    val submit = if (obj.containsKey("submit")) {
                        obj.strictBoolean("submit")
                            ?: return Result.failure(IllegalArgumentException("type 'submit' must be boolean"))
                    } else {
                        false
                    }
                    Result.success(AgentAction.Type(text = text, submit = submit, reason = reason))
                }
                "back" -> Result.success(AgentAction.Back(reason = reason))
                "home" -> Result.success(AgentAction.Home(reason = reason))
                "recents" -> Result.success(AgentAction.Recents(reason = reason))
                "wait" -> {
                    val durationMs = if (obj.containsKey("durationMs")) {
                        obj.strictLong("durationMs")
                            ?: return Result.failure(IllegalArgumentException("wait 'durationMs' must be numeric"))
                    } else {
                        DEFAULT_WAIT_DURATION_MS
                    }.coerceIn(MIN_WAIT_DURATION_MS, MAX_WAIT_DURATION_MS)
                    Result.success(AgentAction.Wait(durationMs = durationMs, reason = reason))
                }
                "done" -> {
                    val summary = obj.optionalString("summary") ?: reason
                    Result.success(AgentAction.Done(summary = summary))
                }
                "fail" -> Result.success(AgentAction.Fail(reason = reason))
                else -> Result.failure(IllegalArgumentException("Unsupported action: $actionName"))
            }
        }
    }
}

private fun JsonObject.strictString(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.optionalString(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.strictInt(key: String): Int? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

private fun JsonObject.strictLong(key: String): Long? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

private fun JsonObject.strictBoolean(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
