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
package com.buzbuz.smartautoclicker.core.common.aiagent.domain

import android.graphics.Bitmap

/** Default and clamp constants for Phase 7 AI agent configuration and bridge settings. */
object AiAgentDefaults {
    const val DEFAULT_MAX_STEPS = 15
    const val MIN_MAX_STEPS = 1
    const val MAX_MAX_STEPS = 50

    const val DEFAULT_BRIDGE_PORT = 18765
    const val MIN_BRIDGE_PORT = 1024
    const val MAX_BRIDGE_PORT = 65535

    const val MIN_SCREENSHOT_INTERVAL_MS = 1_000L
    const val DEFAULT_SCREENSHOT_CACHE_MAX_AGE_MS = 3_000L
    const val MAX_UI_TREE_NODES = 100
    const val DEFAULT_SOM_MAX_SIDE_PX = 1080
    const val DEFAULT_SOM_JPEG_QUALITY = 70
}

/** Supported BYOK AI providers for Snapshot-to-Scenario and Live Agent execution. */
enum class AiProviderType(
    val defaultBaseUrl: String,
    val defaultModelName: String,
    val requiresApiKey: Boolean,
) {
    GEMINI(
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModelName = "gemini-2.5-flash",
        requiresApiKey = true,
    ),
    OPENAI_COMPATIBLE(
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModelName = "gpt-4o-mini",
        requiresApiKey = true,
    ),
    LOCAL_TERMUX(
        defaultBaseUrl = "http://127.0.0.1:11434/v1",
        defaultModelName = "llama3.2-vision",
        requiresApiKey = false,
    ),
}

/** Non-secret persistent configuration stored in dedicated DataStore (`ai_agent_settings`). */
data class AiAgentConfig(
    val providerType: AiProviderType = AiProviderType.GEMINI,
    val baseUrl: String = AiProviderType.GEMINI.defaultBaseUrl,
    val modelName: String = AiProviderType.GEMINI.defaultModelName,
    val maxSteps: Int = AiAgentDefaults.DEFAULT_MAX_STEPS,
    val bridgeEnabled: Boolean = false,
    val bridgePort: Int = AiAgentDefaults.DEFAULT_BRIDGE_PORT,
    val routines: List<OfflineUiRoutine> = emptyList(),
)

/** Interactive or meaningful node captured from `AccessibilityService.rootInActiveWindow`. */
data class UiNodeElement(
    val index: Int,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2
}

/** Compact UI-Tree snapshot with structural hash for loop detection. */
data class UiTreeSnapshot(
    val packageName: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val nodes: List<UiNodeElement>,
    val structuralHash: String,
    val capturedAtElapsedMs: Long,
)

/** Set-of-Mark JPEG rendered from a screenshot copy and pruned UI-Tree nodes. */
class RenderedSomImage(
    val jpegBytes: ByteArray,
    val base64: String,
    val width: Int,
    val height: Int,
    val sourceWidth: Int,
    val sourceHeight: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RenderedSomImage) return false
        return width == other.width &&
            height == other.height &&
            sourceWidth == other.sourceWidth &&
            sourceHeight == other.sourceHeight &&
            base64 == other.base64 &&
            jpegBytes.contentEquals(other.jpegBytes)
    }

    override fun hashCode(): Int {
        var result = jpegBytes.contentHashCode()
        result = 31 * result + base64.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + sourceWidth
        result = 31 * result + sourceHeight
        return result
    }

    override fun toString(): String =
        "RenderedSomImage(width=$width, height=$height, source=${sourceWidth}x$sourceHeight, bytes=${jpegBytes.size})"
}

/** Result of a silent AccessibilityService screenshot request. */
sealed interface ScreenshotCaptureResult {
    class Success(
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
        val capturedAtElapsedMs: Long,
        val fromCache: Boolean = false,
    ) : ScreenshotCaptureResult

    data class UnsupportedApi(val apiLevel: Int) : ScreenshotCaptureResult
    data object ServiceUnavailable : ScreenshotCaptureResult
    data class RateLimited(val errorCode: Int) : ScreenshotCaptureResult
    data class Failed(val errorCode: Int, val message: String) : ScreenshotCaptureResult
}

/** Single step in a 100% offline UI-Tree routine (zero LLM, zero MediaProjection). */
sealed interface OfflineRoutineStep {
    data class TapText(val text: String, val exact: Boolean = false) : OfflineRoutineStep
    data class TapId(val viewId: String) : OfflineRoutineStep
    data class TapCoords(val x: Int, val y: Int, val durationMs: Long = 80L) : OfflineRoutineStep
    data class Swipe(
        val startX: Int,
        val startY: Int,
        val endX: Int,
        val endY: Int,
        val durationMs: Long = 300L,
    ) : OfflineRoutineStep
    data class TypeText(val text: String, val submit: Boolean = false) : OfflineRoutineStep
    data object Back : OfflineRoutineStep
    data object Home : OfflineRoutineStep
    data object Recents : OfflineRoutineStep
    data class WaitForText(val text: String, val timeoutMs: Long = 5_000L) : OfflineRoutineStep
    data class WaitMs(val durationMs: Long) : OfflineRoutineStep
    data class LaunchApp(val packageName: String) : OfflineRoutineStep
    data class AssertText(val text: String) : OfflineRoutineStep
}

/** Saved offline UI-Tree routine executed sequentially via AccessibilityService. */
data class OfflineUiRoutine(
    val id: String,
    val name: String,
    val steps: List<OfflineRoutineStep>,
)

/** Live execution state emitted by both OfflineUiRoutineEngine and LiveAiAgentController. */
sealed interface AgentRunState {
    data object Idle : AgentRunState
    data class RunningRoutine(
        val routineId: String,
        val routineName: String,
        val stepIndex: Int,
        val totalSteps: Int,
        val statusText: String,
    ) : AgentRunState
    data class RunningAgent(
        val goal: String,
        val step: Int,
        val maxSteps: Int,
        val lastAction: String,
    ) : AgentRunState
    data class Completed(val message: String) : AgentRunState
    data class Stopped(val reason: String) : AgentRunState
    data class Failed(val message: String) : AgentRunState
}

/** Strict allowlist of actions accepted from the live AI agent model. */
sealed interface AgentAction {
    data class TapMark(val index: Int, val reason: String = "") : AgentAction
    data class Tap(val x: Int, val y: Int, val reason: String = "") : AgentAction
    data class Swipe(
        val startX: Int,
        val startY: Int,
        val endX: Int,
        val endY: Int,
        val durationMs: Long = 300L,
        val reason: String = "",
    ) : AgentAction
    data class Type(val text: String, val submit: Boolean = false, val reason: String = "") : AgentAction
    data class Back(val reason: String = "") : AgentAction
    data class Home(val reason: String = "") : AgentAction
    data class Recents(val reason: String = "") : AgentAction
    data class Wait(val durationMs: Long = 500L, val reason: String = "") : AgentAction
    data class Done(val summary: String = "") : AgentAction
    data class Fail(val reason: String = "") : AgentAction
}

/** Output format requested from Snapshot-to-Scenario generation. */
enum class ScenarioTarget {
    OFFLINE_ROUTINE,
    KLICKR_SIMPLE,
    KLICKR_SMART,
}

/** Result returned by Snapshot-to-Scenario generation. */
data class ScenarioGenerationResult(
    val target: ScenarioTarget,
    val rawJson: String,
    val routine: OfflineUiRoutine? = null,
    val warning: String? = null,
)

/** Generic result wrapper for AI HTTP / generation operations. */
sealed interface AiClientResult<out T> {
    data class Success<out T>(val value: T) : AiClientResult<T>
    data class Error(val message: String, val httpCode: Int? = null) : AiClientResult<Nothing>
}

/** Allowlisted scenario control commands exposed through the bridge and ADB receiver. */
enum class BridgeCommand {
    PLAY,
    PAUSE,
    STOP,
}

/** Screen size in physical pixels. */
data class ScreenSize(val width: Int, val height: Int)

/** Minimal HTTP request model for the zero-dependency transport abstraction. */
data class AiHttpRequest(
    val url: String,
    val method: String = "POST",
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 25_000,
)

/** Minimal HTTP response model with capped body read. */
data class AiHttpResponse(
    val statusCode: Int,
    val body: String,
)
