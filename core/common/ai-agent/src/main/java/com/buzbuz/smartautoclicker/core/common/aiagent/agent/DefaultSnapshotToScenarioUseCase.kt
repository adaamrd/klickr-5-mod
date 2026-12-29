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

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiClientResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderClient
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RenderedSomImage
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RoutineJsonCodec
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScenarioGenerationResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScenarioTarget
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.SnapshotToScenarioUseCase
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshot

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Captures the current screen UI-Tree and optional Set-of-Mark screenshot to build offline
 * clipboard prompts or generate validated routines/scenarios via the configured BYOK provider.
 */
@Singleton
class DefaultSnapshotToScenarioUseCase @Inject constructor(
    private val configStore: AgentConfigStore,
    private val secretVault: AgentSecretVault,
    private val serviceBridge: AgentServiceBridge,
    private val aiProviderClient: AiProviderClient,
    private val routineCodec: RoutineJsonCodec,
) : SnapshotToScenarioUseCase {

    override fun buildOfflineCopyPrompt(
        goal: String,
        snapshot: UiTreeSnapshot,
        screenWidth: Int,
        screenHeight: Int,
    ): String = buildString {
        appendLine("You are generating an automation plan for Klick'r on Android.")
        appendLine("Goal: ${goal.trim()}")
        appendLine("Screen: ${screenWidth}x${screenHeight}")
        if (snapshot.packageName.isNotBlank()) {
            appendLine("Active package: ${snapshot.packageName}")
        }
        appendLine()
        appendLine("Visible UI-Tree elements:")
        if (snapshot.nodes.isEmpty()) {
            appendLine("(No accessibility nodes exposed. Unity/Unreal games such as eFootball do not expose real AccessibilityNodeInfo trees and should use OpenCV/OCR scenarios instead of UI-Tree routines.)")
        } else {
            appendLine(formatUiNodesForPrompt(snapshot.nodes))
        }
        appendLine()
        appendLine("Return ONLY valid JSON matching the OfflineUiRoutine schema below (no markdown fences, no commentary):")
        appendLine(OFFLINE_ROUTINE_SCHEMA)
        appendLine()
        appendLine("Note: Standard Android apps/settings/browsers work best with OfflineUiRoutine. Unity/Unreal games (e.g., eFootball) stay on OpenCV/OCR scenarios.")
    }.trimEnd()

    override suspend fun captureAnnotatedSnapshot(): AiClientResult<Pair<UiTreeSnapshot, RenderedSomImage?>> {
        val controller = serviceBridge.getController()
        if (controller == null || !controller.isServiceConnected()) {
            return AiClientResult.Error("Accessibility service is not connected")
        }

        val uiTree = controller.captureUiTree()
        val screenshotResult = controller.captureScreenshot(forceRefresh = false)
        if (screenshotResult is ScreenshotCaptureResult.Success) {
            // Do not recycle screenshotResult.bitmap; SilentScreenshotCapture owns its cached copy.
            val som = try {
                controller.renderSom(screenshotResult.bitmap, uiTree.nodes)
            } catch (ex: CancellationException) {
                throw ex
            } catch (_: Throwable) {
                null
            }
            return AiClientResult.Success(uiTree to som)
        }

        if (uiTree.nodes.isNotEmpty()) {
            return AiClientResult.Success(uiTree to null)
        }

        return AiClientResult.Error(formatScreenshotError(screenshotResult))
    }

    override suspend fun generateFromCurrentScreen(
        goal: String,
        target: ScenarioTarget,
    ): AiClientResult<ScenarioGenerationResult> {
        val trimmedGoal = goal.trim()
        if (trimmedGoal.isEmpty()) {
            return AiClientResult.Error("Goal must not be blank")
        }

        val config = configStore.getConfig()
        val apiKey = secretVault.getApiKey()
        if (config.providerType.requiresApiKey && apiKey.isNullOrBlank()) {
            return AiClientResult.Error("API key is required for ${config.providerType.name}")
        }

        val snapshotResult = captureAnnotatedSnapshot()
        if (snapshotResult is AiClientResult.Error) {
            return snapshotResult
        }

        val (uiTree, som) = (snapshotResult as AiClientResult.Success).value
        val screenWidth = if (uiTree.screenWidth > 0) uiTree.screenWidth else som?.sourceWidth ?: 0
        val screenHeight = if (uiTree.screenHeight > 0) uiTree.screenHeight else som?.sourceHeight ?: 0

        val systemPrompt = buildSystemPromptForTarget(target)
        val userPrompt = buildUserPromptForTarget(
            goal = trimmedGoal,
            target = target,
            uiTree = uiTree,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            hasImage = som != null,
        )

        val response = aiProviderClient.complete(
            config = config,
            apiKey = apiKey,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = som?.base64,
        )
        if (response is AiClientResult.Error) {
            return response
        }

        val cleaned = stripMarkdownCodeFences((response as AiClientResult.Success).value)
        val baseWarning = buildSnapshotWarning(target, uiTree, som)

        return when (target) {
            ScenarioTarget.OFFLINE_ROUTINE -> {
                val decoded = routineCodec.decodeRoutine(cleaned)
                val routine = decoded.getOrElse { error ->
                    return AiClientResult.Error(
                        "Generated routine JSON is invalid: ${error.message ?: "parse error"}"
                    )
                }
                configStore.saveRoutine(routine)
                val canonicalJson = routineCodec.encodeRoutine(routine)
                AiClientResult.Success(
                    ScenarioGenerationResult(
                        target = target,
                        rawJson = canonicalJson,
                        routine = routine,
                        warning = baseWarning,
                    )
                )
            }
            ScenarioTarget.KLICKR_SIMPLE -> {
                val validationError = validateKlickrBackupJson(cleaned, requiredKey = "dumbScenario")
                if (validationError != null) {
                    return AiClientResult.Error(validationError)
                }
                AiClientResult.Success(
                    ScenarioGenerationResult(
                        target = target,
                        rawJson = cleaned,
                        routine = null,
                        warning = baseWarning,
                    )
                )
            }
            ScenarioTarget.KLICKR_SMART -> {
                val validationError = validateKlickrBackupJson(cleaned, requiredKey = "scenario")
                if (validationError != null) {
                    return AiClientResult.Error(validationError)
                }
                val smartWarning = listOfNotNull(
                    baseWarning,
                    "Smart scenarios require cropped OpenCV condition images in Klick'r.",
                ).joinToString(separator = " ")
                AiClientResult.Success(
                    ScenarioGenerationResult(
                        target = target,
                        rawJson = cleaned,
                        routine = null,
                        warning = smartWarning,
                    )
                )
            }
        }
    }

    private fun buildSystemPromptForTarget(target: ScenarioTarget): String = when (target) {
        ScenarioTarget.OFFLINE_ROUTINE ->
            "You output ONLY raw valid JSON for a Klick'r OfflineUiRoutine. No markdown fences, no prose."
        ScenarioTarget.KLICKR_SIMPLE ->
            "You output ONLY raw valid JSON matching Klick'r Simple scenario backup schema v3. No markdown fences, no prose."
        ScenarioTarget.KLICKR_SMART ->
            "You output ONLY raw valid JSON matching Klick'r Smart scenario backup schema v29. No markdown fences, no prose."
    }

    private fun buildUserPromptForTarget(
        goal: String,
        target: ScenarioTarget,
        uiTree: UiTreeSnapshot,
        screenWidth: Int,
        screenHeight: Int,
        hasImage: Boolean,
    ): String = buildString {
        appendLine("Goal: $goal")
        appendLine("Screen: ${screenWidth}x${screenHeight}")
        if (uiTree.packageName.isNotBlank()) {
            appendLine("Package: ${uiTree.packageName}")
        }
        if (hasImage) {
            appendLine("An annotated Set-of-Mark screenshot is attached; numbered boxes [index] match the UI-Tree list below.")
        }
        appendLine()
        appendLine("UI-Tree nodes:")
        if (uiTree.nodes.isEmpty()) {
            appendLine("(none exposed)")
        } else {
            appendLine(formatUiNodesForPrompt(uiTree.nodes))
        }
        appendLine()
        when (target) {
            ScenarioTarget.OFFLINE_ROUTINE -> {
                appendLine("Schema (OfflineUiRoutine):")
                appendLine(OFFLINE_ROUTINE_SCHEMA)
            }
            ScenarioTarget.KLICKR_SIMPLE -> {
                appendLine("Schema (Klick'r Simple scenario backup v3):")
                appendLine(KLICKR_SIMPLE_SCHEMA)
            }
            ScenarioTarget.KLICKR_SMART -> {
                appendLine("Schema (Klick'r Smart scenario backup v29):")
                appendLine(KLICKR_SMART_SCHEMA)
            }
        }
    }.trimEnd()

    private fun validateKlickrBackupJson(rawJson: String, requiredKey: String): String? {
        val root = try {
            Json.parseToJsonElement(rawJson) as? JsonObject
        } catch (_: Throwable) {
            null
        } ?: return "Generated scenario output is not a valid JSON object"

        val version = (root["version"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        if (version == null || version < 1) {
            return "Generated scenario JSON is missing a valid numeric 'version' field"
        }
        val screenWidth = (root["screenWidth"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        val screenHeight = (root["screenHeight"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        if (screenWidth == null || screenWidth <= 0 || screenHeight == null || screenHeight <= 0) {
            return "Generated scenario JSON is missing positive 'screenWidth'/'screenHeight' fields"
        }
        if (root[requiredKey] !is JsonObject) {
            return "Generated scenario JSON is missing '$requiredKey' object"
        }
        return null
    }

    private fun buildSnapshotWarning(
        target: ScenarioTarget,
        uiTree: UiTreeSnapshot,
        som: RenderedSomImage?,
    ): String? {
        val warnings = mutableListOf<String>()
        if (som == null) {
            warnings.add("Screenshot unavailable; generation used UI-Tree only.")
        }
        if (target == ScenarioTarget.OFFLINE_ROUTINE && uiTree.nodes.isEmpty()) {
            warnings.add("No UI-Tree nodes detected (Unity/Unreal games stay on OpenCV/OCR).")
        }
        return warnings.takeIf { it.isNotEmpty() }?.joinToString(separator = " ")
    }

    private fun formatScreenshotError(result: ScreenshotCaptureResult): String = when (result) {
        is ScreenshotCaptureResult.UnsupportedApi ->
            "Silent screenshot requires Android 11+ (API 30), current API is ${result.apiLevel}"
        ScreenshotCaptureResult.ServiceUnavailable ->
            "Accessibility service is unavailable for screenshot capture"
        is ScreenshotCaptureResult.RateLimited ->
            "Screenshot capture rate limited (code ${result.errorCode})"
        is ScreenshotCaptureResult.Failed ->
            "Screenshot capture failed (${result.errorCode}): ${result.message}"
        is ScreenshotCaptureResult.Success ->
            "Unable to annotate snapshot"
    }

    companion object {
        internal const val OFFLINE_ROUTINE_SCHEMA = """{
  "id": "routine_id",
  "name": "Short routine name",
  "steps": [
    { "type": "tapText", "text": "Settings", "exact": false },
    { "type": "tapId", "viewId": "com.example:id/button" },
    { "type": "tapCoords", "x": 540, "y": 960, "durationMs": 80 },
    { "type": "swipe", "startX": 540, "startY": 1600, "endX": 540, "endY": 600, "durationMs": 300 },
    { "type": "typeText", "text": "hello", "submit": false },
    { "type": "back" },
    { "type": "home" },
    { "type": "recents" },
    { "type": "waitForText", "text": "Done", "timeoutMs": 5000 },
    { "type": "waitMs", "durationMs": 500 },
    { "type": "launchApp", "packageName": "com.android.settings" },
    { "type": "assertText", "text": "Connected" }
  ]
}"""

        internal const val KLICKR_SIMPLE_SCHEMA = """{
  "version": 3,
  "screenWidth": 1080,
  "screenHeight": 2400,
  "dumbScenario": {
    "scenario": {
      "id": 1,
      "name": "Scenario name",
      "repeatCount": 1,
      "isRepeatInfinite": false,
      "maxDurationMin": 1,
      "isDurationInfinite": true,
      "randomize": true
    },
    "dumbActions": [
      {
        "action": {
          "id": 1,
          "dumbScenarioId": 1,
          "name": "Tap button",
          "priority": 0,
          "type": "CLICK",
          "x": 540,
          "y": 960,
          "pressDuration": 80,
          "repeatCount": 1,
          "isRepeatInfinite": false,
          "repeatDelay": 100
        },
        "gestureFingers": []
      }
    ]
  }
}"""

        internal const val KLICKR_SMART_SCHEMA = """{
  "version": 29,
  "screenWidth": 1080,
  "screenHeight": 2400,
  "scenario": {
    "name": "Scenario name",
    "detectionQuality": 1200,
    "events": []
  }
}"""
    }
}

/** Formats UI-Tree nodes compactly for offline clipboard prompts and live agent requests. */
internal fun formatUiNodesForPrompt(nodes: List<UiNodeElement>): String =
    nodes.joinToString(separator = "\n") { node ->
        val labelParts = buildList {
            if (node.text.isNotBlank()) add("\"${node.text.take(60)}\"")
            if (node.contentDesc.isNotBlank() && node.contentDesc != node.text) {
                add("desc=\"${node.contentDesc.take(60)}\"")
            }
            if (node.viewId.isNotBlank()) add("id=${node.viewId}")
        }
        val label = if (labelParts.isNotEmpty()) labelParts.joinToString(" ") else node.className.substringAfterLast('.')
        val flags = buildList {
            if (node.clickable) add("clickable")
            if (node.editable) add("editable")
            if (node.scrollable) add("scrollable")
        }
        val flagSuffix = if (flags.isNotEmpty()) " (${flags.joinToString(",")})" else ""
        "[${node.index}] $label$flagSuffix @ [${node.left},${node.top},${node.right},${node.bottom}]"
    }

/** Strips optional surrounding markdown triple-backtick fences from LLM JSON responses. */
internal fun stripMarkdownCodeFences(raw: String): String {
    val trimmed = raw.trim()
    val fenceRegex = Regex("^```(?:[a-zA-Z0-9_-]+)?\\s*\\r?\\n([\\s\\S]*?)\\r?\\n```$")
    fenceRegex.matchEntire(trimmed)?.let { match ->
        return match.groupValues[1].trim()
    }
    val embeddedFenceRegex = Regex("```(?:[a-zA-Z0-9_-]+)?\\s*\\r?\\n([\\s\\S]*?)\\r?\\n```")
    embeddedFenceRegex.find(trimmed)?.let { match ->
        return match.groupValues[1].trim()
    }
    return trimmed
}
