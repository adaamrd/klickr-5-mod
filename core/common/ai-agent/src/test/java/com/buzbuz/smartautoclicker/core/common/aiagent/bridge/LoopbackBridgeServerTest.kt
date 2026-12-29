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
package com.buzbuz.smartautoclicker.core.common.aiagent.bridge

import android.graphics.Bitmap

import com.buzbuz.smartautoclicker.core.common.aiagent.agent.DefaultAgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentDeviceController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentConfig
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.BridgeCommand
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineRoutineStep
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutineEngine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RenderedSomImage
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RoutineJsonCodec
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenSize
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshot

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

class LoopbackBridgeServerTest {

    private var server: LoopbackBridgeServer? = null

    @After
    fun tearDown() {
        server?.stop()
        server = null
    }

    @Test
    fun start_rejectsPrivilegedPort_andEnforcesBearerAuthAndAllowlistedRoutes() {
        val token = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
        val vault = FakeSecretVault(token)
        val device = FakeDeviceController()
        val bridge = DefaultAgentServiceBridge().apply { attach(device) }
        val routineEngine = FakeRoutineEngine()
        val liveAgent = FakeLiveAgentController()
        val savedRoutine = OfflineUiRoutine("r1", "Sample", listOf(OfflineRoutineStep.Back))
        val srv = LoopbackBridgeServer(
            configStore = FakeConfigStore(AiAgentConfig(routines = listOf(savedRoutine))),
            secretVault = vault,
            serviceBridge = bridge,
            routineCodec = FakeRoutineCodec(),
            routineEngine = routineEngine,
            liveAgentController = liveAgent,
            ioDispatcher = Dispatchers.IO,
        )
        server = srv

        assertTrue(srv.start(80).isFailure)
        val port = srv.startForTest(0).getOrThrow()
        assertTrue(srv.isRunning.value)
        assertEquals(port, srv.boundPort.value)

        // 401 on missing or wrong token
        assertEquals(401, rawRequest(port, "GET", "/status", auth = null).statusCode)
        assertEquals(401, rawRequest(port, "GET", "/status", auth = "Bearer wrong").statusCode)

        // 401 when vault token is unset
        vault.token = null
        assertEquals(401, rawRequest(port, "GET", "/status", auth = "Bearer $token").statusCode)
        vault.token = token

        // 200 GET /status
        val statusRes = rawRequest(port, "GET", "/status", auth = "Bearer $token")
        assertEquals(200, statusRes.statusCode)
        val statusJson = Json.parseToJsonElement(statusRes.body).jsonObject
        assertTrue(statusJson["serviceConnected"]!!.jsonPrimitive.boolean)
        assertEquals(port, statusJson["bridgePort"]!!.jsonPrimitive.int)
        assertEquals("running", statusJson["scenario"]!!.jsonObject["state"]!!.jsonPrimitive.content)

        // 200 GET /ui-tree
        val treeRes = rawRequest(port, "GET", "/ui-tree", auth = "Bearer $token")
        assertEquals(200, treeRes.statusCode)
        val treeJson = Json.parseToJsonElement(treeRes.body).jsonObject
        assertEquals(1, treeJson["nodes"]!!.jsonArray.size)

        // 200 POST /action
        val actionRes = rawRequest(port, "POST", "/action", """{"action":"tap","x":50,"y":60}""", "Bearer $token")
        assertEquals(200, actionRes.statusCode)
        assertEquals(listOf(50 to 60), device.taps)

        // 200 POST /scenario/control
        val cmdRes = rawRequest(port, "POST", "/scenario/control", """{"cmd":"pause"}""", "Bearer $token")
        assertEquals(200, cmdRes.statusCode)
        assertEquals(listOf(BridgeCommand.PAUSE), device.commands)

        // 200 POST /agent/run and /agent/stop
        val runRes = rawRequest(port, "POST", "/agent/run", """{"goal":"Open app","maxSteps":5}""", "Bearer $token")
        assertEquals(200, runRes.statusCode)
        assertEquals("Open app" to 5, liveAgent.lastStart)

        val stopRes = rawRequest(port, "POST", "/agent/stop", "", "Bearer $token")
        assertEquals(200, stopRes.statusCode)
        assertEquals(1, liveAgent.stopCount)
        assertEquals(1, routineEngine.stopCount)

        // 200 POST /routine/run by routineId
        val routineRes = rawRequest(port, "POST", "/routine/run", """{"routineId":"r1"}""", "Bearer $token")
        assertEquals(200, routineRes.statusCode)
        assertEquals("r1", routineEngine.lastRoutineId)

        // 404 unknown route (/exec, /shell)
        assertEquals(404, rawRequest(port, "POST", "/exec", """{"cmd":"id"}""", "Bearer $token").statusCode)
        assertEquals(404, rawRequest(port, "GET", "/shell", auth = "Bearer $token").statusCode)

        // 405 wrong method
        assertEquals(405, rawRequest(port, "POST", "/status", "{}", "Bearer $token").statusCode)

        // 400 malformed JSON
        assertEquals(400, rawRequest(port, "POST", "/action", "{bad json", "Bearer $token").statusCode)

        // 413 oversized Content-Length
        val hugeRes = rawRequestWithContentLength(port, "POST", "/action", 2 * 1024 * 1024L, "Bearer $token")
        assertEquals(413, hugeRes.statusCode)

        // Clean stop releases port
        srv.stop()
        assertFalse(srv.isRunning.value)
        assertNull(srv.boundPort.value)

        var connectFailed = false
        val deadlineNanos = System.nanoTime() + 1_500_000_000L
        while (!connectFailed && System.nanoTime() < deadlineNanos) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), 300)
                }
            } catch (_: IOException) {
                connectFailed = true
            }
            if (!connectFailed) {
                Thread.sleep(25L)
            }
        }
        assertTrue("Expected port $port to be released after stop()", connectFailed)
    }

    private fun rawRequest(
        port: Int,
        method: String,
        path: String,
        body: String = "",
        auth: String? = null,
    ): RawResponse {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val req = buildString {
            append("$method $path HTTP/1.1\r\n")
            append("Host: 127.0.0.1:$port\r\n")
            if (auth != null) append("Authorization: $auth\r\n")
            if (bodyBytes.isNotEmpty() || method == "POST") {
                append("Content-Type: application/json\r\n")
                append("Content-Length: ${bodyBytes.size}\r\n")
            }
            append("\r\n")
        }.toByteArray(Charsets.ISO_8859_1)

        Socket().use { socket ->
            socket.soTimeout = 2_000
            socket.connect(InetSocketAddress("127.0.0.1", port), 1_000)
            val out = socket.getOutputStream()
            out.write(req)
            if (bodyBytes.isNotEmpty()) out.write(bodyBytes)
            out.flush()
            val responseText = socket.getInputStream().readBytes().toString(Charsets.UTF_8)
            val splitIdx = responseText.indexOf("\r\n\r\n")
            val headerLines = responseText.substring(0, splitIdx).split("\r\n")
            val statusCode = headerLines[0].split(" ")[1].toInt()
            val responseBody = responseText.substring(splitIdx + 4)
            return RawResponse(statusCode, responseBody)
        }
    }

    private fun rawRequestWithContentLength(
        port: Int,
        method: String,
        path: String,
        contentLength: Long,
        auth: String,
    ): RawResponse {
        val req = buildString {
            append("$method $path HTTP/1.1\r\n")
            append("Host: 127.0.0.1:$port\r\n")
            append("Authorization: $auth\r\n")
            append("Content-Length: $contentLength\r\n")
            append("\r\n")
        }.toByteArray(Charsets.ISO_8859_1)

        Socket().use { socket ->
            socket.soTimeout = 2_000
            socket.connect(InetSocketAddress("127.0.0.1", port), 1_000)
            val out = socket.getOutputStream()
            out.write(req)
            out.flush()
            val responseText = socket.getInputStream().readBytes().toString(Charsets.UTF_8)
            val splitIdx = responseText.indexOf("\r\n\r\n")
            val statusCode = responseText.substring(0, splitIdx).split("\r\n")[0].split(" ")[1].toInt()
            return RawResponse(statusCode, responseText.substring(splitIdx + 4))
        }
    }

    private class RawResponse(val statusCode: Int, val body: String)

    private class FakeSecretVault(var token: String?) : AgentSecretVault {
        override fun hasApiKey(): Boolean = false
        override fun getApiKey(): String? = null
        override fun setApiKey(apiKey: String) = Unit
        override fun clearApiKey() = Unit
        override fun hasBearerToken(): Boolean = !token.isNullOrBlank()
        override fun getBearerToken(): String? = token
        override fun getOrCreateBearerToken(): String = token.orEmpty()
        override fun regenerateBearerToken(): String = token.orEmpty()
        override fun getMaskedBearerTokenPreview(): String = ""
    }

    private class FakeConfigStore(initial: AiAgentConfig) : AgentConfigStore {
        private val flow = MutableStateFlow(initial)
        override val config: Flow<AiAgentConfig> = flow
        override suspend fun getConfig(): AiAgentConfig = flow.value
        override suspend fun updateProvider(providerType: AiProviderType, baseUrl: String?, modelName: String?) = Unit
        override suspend fun updateBaseUrl(baseUrl: String) = Unit
        override suspend fun updateModelName(modelName: String) = Unit
        override suspend fun updateMaxSteps(maxSteps: Int) = Unit
        override suspend fun updateBridgeEnabled(enabled: Boolean) = Unit
        override suspend fun updateBridgePort(port: Int) = Unit
        override suspend fun saveRoutine(routine: OfflineUiRoutine) = Unit
        override suspend fun deleteRoutine(routineId: String) = Unit
        override suspend fun replaceRoutines(routines: List<OfflineUiRoutine>) = Unit
    }

    private class FakeRoutineCodec : RoutineJsonCodec {
        override fun encodeRoutine(routine: OfflineUiRoutine): String = "{}"
        override fun encodeRoutines(routines: List<OfflineUiRoutine>): String = "[]"
        override fun decodeRoutine(json: String): Result<OfflineUiRoutine> =
            Result.failure(IllegalArgumentException("Unused"))
        override fun decodeRoutines(json: String): List<OfflineUiRoutine> = emptyList()
    }

    private class FakeRoutineEngine : OfflineUiRoutineEngine {
        private val _state = MutableStateFlow<AgentRunState>(AgentRunState.Idle)
        override val state: StateFlow<AgentRunState> = _state
        var lastRoutineId: String? = null
        var stopCount: Int = 0
        override suspend fun runRoutine(routine: OfflineUiRoutine): AgentRunState = AgentRunState.Completed("ok")
        override fun startRoutine(routine: OfflineUiRoutine) { lastRoutineId = routine.id }
        override fun stop(reason: String) { stopCount += 1 }
    }

    private class FakeLiveAgentController : LiveAiAgentController {
        private val _state = MutableStateFlow<AgentRunState>(AgentRunState.Idle)
        override val state: StateFlow<AgentRunState> = _state
        var lastStart: Pair<String, Int?>? = null
        var stopCount: Int = 0
        override fun start(goal: String, maxStepsOverride: Int?): Boolean {
            lastStart = goal to maxStepsOverride
            return true
        }
        override suspend fun run(goal: String, maxStepsOverride: Int?): AgentRunState = AgentRunState.Idle
        override fun stop(reason: String) { stopCount += 1 }
    }

    private class FakeDeviceController : AgentDeviceController {
        val taps = mutableListOf<Pair<Int, Int>>()
        val commands = mutableListOf<BridgeCommand>()
        override fun isServiceConnected(): Boolean = true
        override fun getScreenSize(): ScreenSize = ScreenSize(1080, 2400)
        override fun getOwnPackageName(): String = "com.buzbuz.smartautoclicker"
        override suspend fun captureScreenshot(forceRefresh: Boolean): ScreenshotCaptureResult =
            ScreenshotCaptureResult.ServiceUnavailable
        override fun captureUiTree(): UiTreeSnapshot = UiTreeSnapshot(
            packageName = "com.example.app",
            screenWidth = 1080,
            screenHeight = 2400,
            nodes = listOf(
                UiNodeElement(1, "Play", "", "id/play", "Button", true, false, false, 0, 0, 100, 100)
            ),
            structuralHash = "h1",
            capturedAtElapsedMs = 1L,
        )
        override fun renderSom(bitmap: Bitmap, nodes: List<UiNodeElement>): RenderedSomImage = error("Unused")
        override suspend fun tap(x: Int, y: Int, durationMs: Long): Boolean {
            taps.add(x to y)
            return true
        }
        override suspend fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): Boolean = true
        override fun typeText(text: String, submit: Boolean): Boolean = true
        override fun performBack(): Boolean = true
        override fun performHome(): Boolean = true
        override fun performRecents(): Boolean = true
        override fun launchApp(packageName: String): Boolean = true
        override fun controlScenario(command: BridgeCommand): Boolean {
            commands.add(command)
            return true
        }
        override fun getScenarioStatusJson(): String = """{"state":"running"}"""
    }
}
