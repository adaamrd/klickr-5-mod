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

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Stores non-secret AI agent settings and saved offline UI routines in DataStore. */
interface AgentConfigStore {
    val config: Flow<AiAgentConfig>
    suspend fun getConfig(): AiAgentConfig
    suspend fun updateProvider(
        providerType: AiProviderType,
        baseUrl: String? = null,
        modelName: String? = null,
    )
    suspend fun updateBaseUrl(baseUrl: String)
    suspend fun updateModelName(modelName: String)
    suspend fun updateMaxSteps(maxSteps: Int)
    suspend fun updateBridgeEnabled(enabled: Boolean)
    suspend fun updateBridgePort(port: Int)
    suspend fun saveRoutine(routine: OfflineUiRoutine)
    suspend fun deleteRoutine(routineId: String)
    suspend fun replaceRoutines(routines: List<OfflineUiRoutine>)
}

/**
 * Hardware-backed keystore vault for secrets (API key and loopback Bearer token).
 * Implementations must NEVER log or expose secret values in SettingsSnapshot, dumpsys, or feedback.
 */
interface AgentSecretVault {
    fun hasApiKey(): Boolean
    fun getApiKey(): String?
    fun setApiKey(apiKey: String)
    fun clearApiKey()

    fun hasBearerToken(): Boolean
    fun getBearerToken(): String?
    fun getOrCreateBearerToken(): String
    fun regenerateBearerToken(): String

    /** Returns a masked preview (never the raw secret), or empty string when unset. */
    fun getMaskedBearerTokenPreview(): String
}

/** Silent screenshot capture backed by AccessibilityService.takeScreenshot() on API 30+. */
interface SilentScreenshotCapture {
    suspend fun capture(
        service: AccessibilityService?,
        forceRefresh: Boolean = false,
    ): ScreenshotCaptureResult

    fun getCachedScreenshot(
        maxAgeMs: Long = AiAgentDefaults.DEFAULT_SCREENSHOT_CACHE_MAX_AGE_MS,
    ): ScreenshotCaptureResult.Success?

    fun clearCache()
}

/** Extracts pruned interactive nodes and a structural hash from the active window UI tree. */
interface UiTreeSnapshotter {
    fun capture(
        service: AccessibilityService?,
        ownPackageName: String,
        screenWidth: Int,
        screenHeight: Int,
    ): UiTreeSnapshot
}

/** Scales screenshots and draws high-contrast Set-of-Mark numbered bounding boxes. */
interface SetOfMarkRenderer {
    fun render(
        source: Bitmap,
        nodes: List<UiNodeElement>,
        maxSidePx: Int = AiAgentDefaults.DEFAULT_SOM_MAX_SIDE_PX,
        jpegQuality: Int = AiAgentDefaults.DEFAULT_SOM_JPEG_QUALITY,
    ): RenderedSomImage
}

/** Reflection-free JSON serializer/parser for offline UI routines. */
interface RoutineJsonCodec {
    fun encodeRoutine(routine: OfflineUiRoutine): String
    fun encodeRoutines(routines: List<OfflineUiRoutine>): String
    fun decodeRoutine(json: String): Result<OfflineUiRoutine>
    fun decodeRoutines(json: String): List<OfflineUiRoutine>
}

/** Abstraction over live device actions backed by SmartAutoClickerService. */
interface AgentDeviceController {
    fun isServiceConnected(): Boolean
    fun getScreenSize(): ScreenSize
    fun getOwnPackageName(): String
    suspend fun captureScreenshot(forceRefresh: Boolean = false): ScreenshotCaptureResult
    fun captureUiTree(): UiTreeSnapshot
    fun renderSom(bitmap: Bitmap, nodes: List<UiNodeElement>): RenderedSomImage
    suspend fun tap(x: Int, y: Int, durationMs: Long = 80L): Boolean
    suspend fun swipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long = 300L,
    ): Boolean
    fun typeText(text: String, submit: Boolean = false): Boolean
    fun performBack(): Boolean
    fun performHome(): Boolean
    fun performRecents(): Boolean
    fun launchApp(packageName: String): Boolean
    fun controlScenario(command: BridgeCommand): Boolean
    fun getScenarioStatusJson(): String
}

/** Holds the active [AgentDeviceController] attached during AccessibilityService lifetime. */
interface AgentServiceBridge {
    val isAttached: StateFlow<Boolean>
    fun attach(controller: AgentDeviceController)
    fun detach()
    fun getController(): AgentDeviceController?
}

/** Executes saved offline UI-Tree routines sequentially with cooperative cancellation. */
interface OfflineUiRoutineEngine {
    val state: StateFlow<AgentRunState>
    suspend fun runRoutine(routine: OfflineUiRoutine): AgentRunState
    fun startRoutine(routine: OfflineUiRoutine)
    fun stop(reason: String = "Stopped by user")
}

/** Injectable HTTP transport so provider client tests run strictly offline without network IO. */
fun interface AiHttpTransport {
    suspend fun execute(request: AiHttpRequest): AiHttpResponse
}

/** Zero-dependency BYOK HTTP client for Gemini, OpenAI-compatible, and local Termux endpoints. */
interface AiProviderClient {
    suspend fun complete(
        config: AiAgentConfig,
        apiKey: String?,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String? = null,
    ): AiClientResult<String>

    suspend fun testConnection(
        config: AiAgentConfig,
        apiKey: String?,
    ): AiClientResult<String>
}

/** Captures screen/UI-Tree/SoM and generates offline copy prompts or AI routines/scenarios. */
interface SnapshotToScenarioUseCase {
    fun buildOfflineCopyPrompt(
        goal: String,
        snapshot: UiTreeSnapshot,
        screenWidth: Int,
        screenHeight: Int,
    ): String

    suspend fun captureAnnotatedSnapshot(): AiClientResult<Pair<UiTreeSnapshot, RenderedSomImage?>>

    suspend fun generateFromCurrentScreen(
        goal: String,
        target: ScenarioTarget = ScenarioTarget.OFFLINE_ROUTINE,
    ): AiClientResult<ScenarioGenerationResult>
}

/** Autonomous observe-decide-act loop with strict action allowlist, maxSteps cap, and loop breaker. */
interface LiveAiAgentController {
    val state: StateFlow<AgentRunState>
    fun start(goal: String, maxStepsOverride: Int? = null): Boolean
    suspend fun run(goal: String, maxStepsOverride: Int? = null): AgentRunState
    fun stop(reason: String = "Stopped by user")
}

/** Optional 127.0.0.1-only HTTP bridge requiring constant-time Bearer token authentication. */
interface LoopbackBridgeController {
    val isRunning: StateFlow<Boolean>
    val boundPort: StateFlow<Int?>
    fun start(port: Int): Result<Int>
    fun stop()
}

/** Launches or dismisses the floating AI Agent overlay from Launcher/Settings without circular deps. */
interface AgentOverlayLauncher {
    fun isOverlayShowing(): Boolean
    fun showOverlay(): Boolean
    fun hideOverlay()
}
