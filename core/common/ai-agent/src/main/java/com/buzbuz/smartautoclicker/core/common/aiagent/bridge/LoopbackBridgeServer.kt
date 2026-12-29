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
import android.util.Base64

import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.BridgeCommand
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LoopbackBridgeController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutineEngine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RoutineJsonCodec
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Optional 127.0.0.1-only HTTP bridge backed by [ServerSocket].
 * Disabled by default; enforces constant-time Bearer token auth on every request,
 * bounded header/body reads, socket timeouts, and strictly allowlisted JSON routes.
 */
@Singleton
class LoopbackBridgeServer @Inject constructor(
    private val configStore: AgentConfigStore,
    private val secretVault: AgentSecretVault,
    private val serviceBridge: AgentServiceBridge,
    private val routineCodec: RoutineJsonCodec,
    private val routineEngine: OfflineUiRoutineEngine,
    private val liveAgentController: LiveAiAgentController,
    @Dispatcher(HiltCoroutineDispatchers.IO) private val ioDispatcher: CoroutineDispatcher,
) : LoopbackBridgeController {

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val clientPermits = Semaphore(MAX_CONCURRENT_CLIENTS)

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _isRunning = MutableStateFlow(false)
    override val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _boundPort = MutableStateFlow<Int?>(null)
    override val boundPort: StateFlow<Int?> = _boundPort.asStateFlow()

    override fun start(port: Int): Result<Int> {
        if (port !in AiAgentDefaults.MIN_BRIDGE_PORT..AiAgentDefaults.MAX_BRIDGE_PORT) {
            return Result.failure(
                IllegalArgumentException(
                    "Bridge port must be between ${AiAgentDefaults.MIN_BRIDGE_PORT} and ${AiAgentDefaults.MAX_BRIDGE_PORT}"
                )
            )
        }
        return startInternal(port)
    }

    internal fun startForTest(port: Int = 0): Result<Int> {
        if (port != 0 && port !in AiAgentDefaults.MIN_BRIDGE_PORT..AiAgentDefaults.MAX_BRIDGE_PORT) {
            return Result.failure(IllegalArgumentException("Invalid test port: $port"))
        }
        return startInternal(port)
    }

    override fun stop() {
        synchronized(lock) {
            stopLocked()
        }
    }

    private fun startInternal(port: Int): Result<Int> = synchronized(lock) {
        stopLocked()
        val socket = try {
            ServerSocket(port, BACKLOG, InetAddress.getByName(LOOPBACK_HOST))
        } catch (ex: Throwable) {
            return Result.failure(ex)
        }
        val actualPort = socket.localPort
        serverSocket = socket
        _boundPort.value = actualPort
        _isRunning.value = true
        acceptJob = scope.launch { acceptLoop(socket) }
        Result.success(actualPort)
    }

    private fun stopLocked() {
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: IOException) {
            // Best-effort close on stop.
        }
        serverSocket = null
        _isRunning.value = false
        _boundPort.value = null
    }

    private suspend fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed && currentCoroutineContext().isActive) {
            val client = try {
                socket.accept()
            } catch (_: IOException) {
                break
            }
            if (!clientPermits.tryAcquire()) {
                runCatching {
                    client.soTimeout = SOCKET_TIMEOUT_MS
                    writeJsonResponse(
                        client.getOutputStream(),
                        statusCode = 503,
                        jsonBody = errorJson("Server busy"),
                    )
                }
                closeQuietly(client)
                continue
            }
            scope.launch {
                try {
                    handleClient(client)
                } catch (ex: CancellationException) {
                    throw ex
                } catch (_: Throwable) {
                    // Drop malformed/aborted connections without crashing accept loop.
                } finally {
                    closeQuietly(client)
                    clientPermits.release()
                }
            }
        }
    }

    private suspend fun handleClient(socket: Socket) {
        socket.soTimeout = SOCKET_TIMEOUT_MS
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()

        val parsed = try {
            readHttpRequest(input)
        } catch (ex: HttpRequestException) {
            writeJsonResponse(output, ex.statusCode, errorJson(ex.message ?: "Bad request"))
            return
        } ?: return

        if (!isAuthorized(parsed.headers["authorization"])) {
            writeJsonResponse(output, 401, errorJson("Unauthorized"))
            return
        }

        val response = dispatchRequest(parsed)
        writeJsonResponse(output, response.statusCode, response.body)
    }

    private fun isAuthorized(authHeader: String?): Boolean {
        val expected = secretVault.getBearerToken()?.takeIf { it.isNotBlank() } ?: return false
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX, ignoreCase = true)) {
            return false
        }
        val actual = authHeader.substring(BEARER_PREFIX.length).trim()
        if (actual.isEmpty()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            actual.toByteArray(Charsets.UTF_8),
        )
    }

    private suspend fun dispatchRequest(request: ParsedHttpRequest): BridgeHttpResponse {
        val allowedMethod = ALLOWED_ROUTE_METHODS[request.path]
            ?: return BridgeHttpResponse(404, errorJson("Not found"))
        if (request.method != allowedMethod) {
            return BridgeHttpResponse(405, errorJson("Method not allowed"))
        }

        return try {
            when (request.path) {
                "/status" -> handleStatus()
                "/ui-tree" -> handleUiTree()
                "/screenshot" -> handleScreenshot(request.queryParams)
                "/action" -> handleAction(request.body)
                "/agent/run" -> handleAgentRun(request.body)
                "/agent/stop" -> handleAgentStop(request.body)
                "/routine/run" -> handleRoutineRun(request.body)
                "/scenario/control" -> handleScenarioControl(request.body)
                else -> BridgeHttpResponse(404, errorJson("Not found"))
            }
        } catch (ex: CancellationException) {
            throw ex
        } catch (_: Throwable) {
            BridgeHttpResponse(500, errorJson("Internal error"))
        }
    }

    private fun handleStatus(): BridgeHttpResponse {
        val controller = serviceBridge.getController()
        val scenarioElement: JsonElement = if (controller != null) {
            val rawStatus = controller.getScenarioStatusJson()
            try {
                Json.parseToJsonElement(rawStatus)
            } catch (_: Throwable) {
                JsonPrimitive(rawStatus)
            }
        } else {
            JsonNull
        }

        val body = buildJsonObject {
            put("serviceConnected", controller?.isServiceConnected() == true)
            val port = _boundPort.value
            if (port != null) put("bridgePort", port) else put("bridgePort", JsonNull)
            put("agentState", encodeAgentRunState(liveAgentController.state.value))
            put("scenario", scenarioElement)
        }.toString()
        return BridgeHttpResponse(200, body)
    }

    private fun handleUiTree(): BridgeHttpResponse {
        val controller = serviceBridge.getController()
        if (controller == null || !controller.isServiceConnected()) {
            return BridgeHttpResponse(503, errorJson("Accessibility service is not connected"))
        }
        val snapshot = controller.captureUiTree()
        val body = buildJsonObject {
            put("packageName", snapshot.packageName)
            put("screenWidth", snapshot.screenWidth)
            put("screenHeight", snapshot.screenHeight)
            put("structuralHash", snapshot.structuralHash)
            put(
                "nodes",
                buildJsonArray {
                    snapshot.nodes.forEach { node ->
                        add(
                            buildJsonObject {
                                put("index", node.index)
                                put("text", node.text)
                                put("contentDesc", node.contentDesc)
                                put("viewId", node.viewId)
                                put("className", node.className)
                                put("clickable", node.clickable)
                                put("editable", node.editable)
                                put("scrollable", node.scrollable)
                                put("left", node.left)
                                put("top", node.top)
                                put("right", node.right)
                                put("bottom", node.bottom)
                            }
                        )
                    }
                }
            )
        }.toString()
        return BridgeHttpResponse(200, body)
    }

    private suspend fun handleScreenshot(queryParams: Map<String, String>): BridgeHttpResponse {
        val controller = serviceBridge.getController()
        if (controller == null || !controller.isServiceConnected()) {
            return BridgeHttpResponse(503, errorJson("Accessibility service is not connected"))
        }
        val shot = controller.captureScreenshot(forceRefresh = false)
        if (shot !is ScreenshotCaptureResult.Success) {
            return when (shot) {
                is ScreenshotCaptureResult.RateLimited ->
                    BridgeHttpResponse(429, errorJson("Screenshot rate limited"))
                is ScreenshotCaptureResult.UnsupportedApi ->
                    BridgeHttpResponse(503, errorJson("Screenshot unsupported on API ${shot.apiLevel}"))
                ScreenshotCaptureResult.ServiceUnavailable ->
                    BridgeHttpResponse(503, errorJson("Accessibility service unavailable"))
                is ScreenshotCaptureResult.Failed ->
                    BridgeHttpResponse(503, errorJson("Screenshot failed (${shot.errorCode})"))
            }
        }

        if (queryParams["som"] == "1") {
            val uiTree = controller.captureUiTree()
            val som = controller.renderSom(shot.bitmap, uiTree.nodes)
            val body = buildJsonObject {
                put("mime", "image/jpeg")
                put("width", som.width)
                put("height", som.height)
                put("base64", som.base64)
            }.toString()
            return BridgeHttpResponse(200, body)
        }

        // Do not recycle shot.bitmap; SilentScreenshotCapture owns the cached bitmap.
        val jpegBytes = ByteArrayOutputStream().use { out ->
            shot.bitmap.compress(Bitmap.CompressFormat.JPEG, AiAgentDefaults.DEFAULT_SOM_JPEG_QUALITY, out)
            out.toByteArray()
        }
        val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val body = buildJsonObject {
            put("mime", "image/jpeg")
            put("width", shot.width)
            put("height", shot.height)
            put("base64", base64)
        }.toString()
        return BridgeHttpResponse(200, body)
    }

    private suspend fun handleAction(rawBody: String): BridgeHttpResponse {
        val obj = parseJsonObject(rawBody)
            ?: return BridgeHttpResponse(400, errorJson("Invalid JSON body"))
        val action = obj.strictString("action")?.trim()?.lowercase(Locale.ROOT)
            ?: return BridgeHttpResponse(400, errorJson("Missing string field 'action'"))

        val controller = serviceBridge.getController()
        if (controller == null || !controller.isServiceConnected()) {
            return BridgeHttpResponse(503, errorJson("Accessibility service is not connected"))
        }

        val ok = when (action) {
            "tap" -> {
                val x = obj.strictInt("x")
                    ?: return BridgeHttpResponse(400, errorJson("tap requires integer 'x'"))
                val y = obj.strictInt("y")
                    ?: return BridgeHttpResponse(400, errorJson("tap requires integer 'y'"))
                if (x < 0 || y < 0) {
                    return BridgeHttpResponse(400, errorJson("tap coordinates must be >= 0"))
                }
                val durationMs = if (obj.containsKey("durationMs")) {
                    obj.strictLong("durationMs")
                        ?: return BridgeHttpResponse(400, errorJson("tap 'durationMs' must be numeric"))
                } else {
                    DEFAULT_TAP_DURATION_MS
                }.coerceIn(MIN_GESTURE_DURATION_MS, MAX_GESTURE_DURATION_MS)
                controller.tap(x, y, durationMs)
            }
            "swipe" -> {
                val startX = obj.strictInt("startX")
                    ?: return BridgeHttpResponse(400, errorJson("swipe requires integer 'startX'"))
                val startY = obj.strictInt("startY")
                    ?: return BridgeHttpResponse(400, errorJson("swipe requires integer 'startY'"))
                val endX = obj.strictInt("endX")
                    ?: return BridgeHttpResponse(400, errorJson("swipe requires integer 'endX'"))
                val endY = obj.strictInt("endY")
                    ?: return BridgeHttpResponse(400, errorJson("swipe requires integer 'endY'"))
                if (startX < 0 || startY < 0 || endX < 0 || endY < 0) {
                    return BridgeHttpResponse(400, errorJson("swipe coordinates must be >= 0"))
                }
                val durationMs = if (obj.containsKey("durationMs")) {
                    obj.strictLong("durationMs")
                        ?: return BridgeHttpResponse(400, errorJson("swipe 'durationMs' must be numeric"))
                } else {
                    DEFAULT_SWIPE_DURATION_MS
                }.coerceIn(MIN_GESTURE_DURATION_MS, MAX_GESTURE_DURATION_MS)
                controller.swipe(startX, startY, endX, endY, durationMs)
            }
            "type" -> {
                val text = obj.strictString("text")
                    ?: return BridgeHttpResponse(400, errorJson("type requires string 'text'"))
                val submit = if (obj.containsKey("submit")) {
                    obj.strictBoolean("submit")
                        ?: return BridgeHttpResponse(400, errorJson("type 'submit' must be boolean"))
                } else {
                    false
                }
                controller.typeText(text, submit)
            }
            "back" -> controller.performBack()
            "home" -> controller.performHome()
            "recents" -> controller.performRecents()
            else -> return BridgeHttpResponse(400, errorJson("Unsupported action: $action"))
        }

        val body = buildJsonObject {
            put("ok", ok)
            put("action", action)
        }.toString()
        return BridgeHttpResponse(200, body)
    }

    private fun handleAgentRun(rawBody: String): BridgeHttpResponse {
        val obj = parseJsonObject(rawBody)
            ?: return BridgeHttpResponse(400, errorJson("Invalid JSON body"))
        val goal = obj.strictString("goal")?.trim()?.takeIf { it.isNotEmpty() }
            ?: return BridgeHttpResponse(400, errorJson("Missing non-blank string field 'goal'"))
        val maxSteps = if (obj.containsKey("maxSteps")) {
            obj.strictInt("maxSteps")
                ?: return BridgeHttpResponse(400, errorJson("'maxSteps' must be an integer"))
        } else {
            null
        }?.coerceIn(AiAgentDefaults.MIN_MAX_STEPS, AiAgentDefaults.MAX_MAX_STEPS)

        val started = liveAgentController.start(goal, maxSteps)
        val body = buildJsonObject {
            put("started", started)
        }.toString()
        return BridgeHttpResponse(200, body)
    }

    private fun handleAgentStop(rawBody: String): BridgeHttpResponse {
        val reason = if (rawBody.isBlank()) {
            DEFAULT_STOP_REASON
        } else {
            val obj = parseJsonObject(rawBody)
                ?: return BridgeHttpResponse(400, errorJson("Invalid JSON body"))
            obj.strictString("reason")?.takeIf { it.isNotBlank() } ?: DEFAULT_STOP_REASON
        }
        liveAgentController.stop(reason)
        routineEngine.stop(reason)
        return BridgeHttpResponse(200, buildJsonObject { put("stopped", true) }.toString())
    }

    private suspend fun handleRoutineRun(rawBody: String): BridgeHttpResponse {
        val obj = parseJsonObject(rawBody)
            ?: return BridgeHttpResponse(400, errorJson("Invalid JSON body"))

        val routineElement = obj["routine"]
        val routine = if (routineElement != null) {
            if (routineElement !is JsonObject) {
                return BridgeHttpResponse(400, errorJson("'routine' must be a JSON object"))
            }
            routineCodec.decodeRoutine(routineElement.toString()).getOrElse { error ->
                return BridgeHttpResponse(400, errorJson("Invalid routine: ${error.message ?: "parse error"}"))
            }
        } else {
            val routineId = obj.strictString("routineId")?.trim()?.takeIf { it.isNotEmpty() }
                ?: return BridgeHttpResponse(400, errorJson("Provide either 'routine' or 'routineId'"))
            configStore.getConfig().routines.firstOrNull { it.id == routineId }
                ?: return BridgeHttpResponse(404, errorJson("Routine not found: $routineId"))
        }

        routineEngine.startRoutine(routine)
        val body = buildJsonObject {
            put("started", true)
            put("routineId", routine.id)
            put("routineName", routine.name)
        }.toString()
        return BridgeHttpResponse(200, body)
    }

    private fun handleScenarioControl(rawBody: String): BridgeHttpResponse {
        val obj = parseJsonObject(rawBody)
            ?: return BridgeHttpResponse(400, errorJson("Invalid JSON body"))
        val rawCmd = obj.strictString("cmd")?.trim()?.lowercase(Locale.ROOT)
            ?: return BridgeHttpResponse(400, errorJson("Missing string field 'cmd'"))
        val command = when (rawCmd) {
            "play" -> BridgeCommand.PLAY
            "pause" -> BridgeCommand.PAUSE
            "stop" -> BridgeCommand.STOP
            else -> return BridgeHttpResponse(400, errorJson("Unsupported cmd: $rawCmd"))
        }

        val controller = serviceBridge.getController()
        if (controller == null || !controller.isServiceConnected()) {
            return BridgeHttpResponse(503, errorJson("Accessibility service is not connected"))
        }

        val ok = controller.controlScenario(command)
        val body = buildJsonObject {
            put("ok", ok)
            put("cmd", rawCmd)
        }.toString()
        return BridgeHttpResponse(200, body)
    }

    private fun encodeAgentRunState(state: AgentRunState): JsonObject = when (state) {
        AgentRunState.Idle -> buildJsonObject { put("type", "idle") }
        is AgentRunState.RunningRoutine -> buildJsonObject {
            put("type", "runningRoutine")
            put("routineId", state.routineId)
            put("routineName", state.routineName)
            put("stepIndex", state.stepIndex)
            put("totalSteps", state.totalSteps)
            put("statusText", state.statusText)
        }
        is AgentRunState.RunningAgent -> buildJsonObject {
            put("type", "runningAgent")
            put("goal", state.goal)
            put("step", state.step)
            put("maxSteps", state.maxSteps)
            put("lastAction", state.lastAction)
        }
        is AgentRunState.Completed -> buildJsonObject {
            put("type", "completed")
            put("message", state.message)
        }
        is AgentRunState.Stopped -> buildJsonObject {
            put("type", "stopped")
            put("reason", state.reason)
        }
        is AgentRunState.Failed -> buildJsonObject {
            put("type", "failed")
            put("message", state.message)
        }
    }

    private fun readHttpRequest(input: InputStream): ParsedHttpRequest? {
        val headerBytes = readHeaderBlock(input) ?: return null
        val headerText = headerBytes.toString(Charsets.ISO_8859_1)
        val lines = headerText.split("\r\n", "\n")
        val requestLine = lines.firstOrNull()?.trim().orEmpty()
        if (requestLine.isEmpty()) throw HttpRequestException(400, "Empty request line")

        val parts = requestLine.split(Regex("\\s+"))
        if (parts.size != 3) throw HttpRequestException(400, "Malformed request line")
        val method = parts[0].uppercase(Locale.ROOT)
        val rawTarget = parts[1]
        if (!rawTarget.startsWith("/") || rawTarget.contains('#')) {
            throw HttpRequestException(400, "Invalid request target")
        }

        val queryIdx = rawTarget.indexOf('?')
        val path = if (queryIdx >= 0) rawTarget.substring(0, queryIdx) else rawTarget
        val queryString = if (queryIdx >= 0) rawTarget.substring(queryIdx + 1) else ""
        val queryParams = parseQueryParams(queryString)

        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isEmpty()) continue
            val colon = line.indexOf(':')
            if (colon <= 0) throw HttpRequestException(400, "Malformed header")
            val name = line.substring(0, colon).trim().lowercase(Locale.ROOT)
            val value = line.substring(colon + 1).trim()
            headers[name] = value
        }

        if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
            throw HttpRequestException(400, "Chunked transfer encoding is not supported")
        }

        val contentLength = headers["content-length"]?.let { raw ->
            raw.toLongOrNull() ?: throw HttpRequestException(400, "Invalid Content-Length")
        } ?: 0L

        if (contentLength < 0L) throw HttpRequestException(400, "Negative Content-Length")
        if (contentLength > MAX_BODY_BYTES) {
            throw HttpRequestException(413, "Request body exceeds $MAX_BODY_BYTES bytes")
        }

        val bodyBytes = if (contentLength > 0L) {
            readExactBytes(input, contentLength.toInt())
        } else {
            ByteArray(0)
        }

        return ParsedHttpRequest(
            method = method,
            path = path,
            queryParams = queryParams,
            headers = headers,
            body = bodyBytes.toString(Charsets.UTF_8),
        )
    }

    private fun readHeaderBlock(input: InputStream): ByteArray? {
        val buffer = ByteArrayOutputStream()
        var matched = 0
        var lastWasLf = false
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (buffer.size() == 0) null else throw HttpRequestException(400, "Incomplete headers")
            }
            buffer.write(b)
            if (buffer.size() > MAX_HEADER_BYTES) {
                throw HttpRequestException(400, "Request headers exceed $MAX_HEADER_BYTES bytes")
            }
            if (b == '\r'.code) {
                matched = if (matched == 0 || matched == 2) matched + 1 else 1
                lastWasLf = false
            } else if (b == '\n'.code) {
                if (matched == 1) {
                    matched = 2
                } else if (matched == 3 || lastWasLf) {
                    return buffer.toByteArray()
                }
                lastWasLf = true
            } else {
                matched = 0
                lastWasLf = false
            }
        }
    }

    private fun readExactBytes(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(out, offset, length - offset)
            if (read == -1) {
                throw HttpRequestException(400, "Truncated request body")
            }
            offset += read
        }
        return out
    }

    private fun parseQueryParams(queryString: String): Map<String, String> {
        if (queryString.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        queryString.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) pair.substring(0, eq) else pair
            val value = if (eq >= 0) pair.substring(eq + 1) else ""
            try {
                val decodedKey = URLDecoder.decode(key, Charsets.UTF_8.name())
                val decodedValue = URLDecoder.decode(value, Charsets.UTF_8.name())
                map[decodedKey] = decodedValue
            } catch (_: IllegalArgumentException) {
                throw HttpRequestException(400, "Invalid query string encoding")
            }
        }
        return map
    }

    private fun parseJsonObject(raw: String): JsonObject? {
        if (raw.isBlank()) return null
        return try {
            Json.parseToJsonElement(raw) as? JsonObject
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeJsonResponse(output: OutputStream, statusCode: Int, jsonBody: String) {
        val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
        val reason = statusReason(statusCode)
        val header = buildString {
            append("HTTP/1.1 ").append(statusCode).append(' ').append(reason).append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }.toByteArray(Charsets.ISO_8859_1)
        output.write(header)
        output.write(bodyBytes)
        output.flush()
    }

    private fun statusReason(statusCode: Int): String = when (statusCode) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        413 -> "Payload Too Large"
        429 -> "Too Many Requests"
        503 -> "Service Unavailable"
        else -> "Internal Server Error"
    }

    private fun errorJson(message: String): String =
        buildJsonObject { put("error", message) }.toString()

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (_: IOException) {
            // Ignored.
        }
    }

    private class HttpRequestException(val statusCode: Int, message: String) : IOException(message)

    private class ParsedHttpRequest(
        val method: String,
        val path: String,
        val queryParams: Map<String, String>,
        val headers: Map<String, String>,
        val body: String,
    )

    private class BridgeHttpResponse(
        val statusCode: Int,
        val body: String,
    )

    companion object {
        private const val LOOPBACK_HOST = "127.0.0.1"
        private const val BACKLOG = 8
        private const val MAX_CONCURRENT_CLIENTS = 8
        private const val SOCKET_TIMEOUT_MS = 5_000
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_BODY_BYTES = 1024 * 1024
        private const val BEARER_PREFIX = "Bearer "
        private const val DEFAULT_TAP_DURATION_MS = 80L
        private const val DEFAULT_SWIPE_DURATION_MS = 300L
        private const val MIN_GESTURE_DURATION_MS = 1L
        private const val MAX_GESTURE_DURATION_MS = 5_000L
        private const val DEFAULT_STOP_REASON = "Stopped via bridge"

        private val ALLOWED_ROUTE_METHODS = mapOf(
            "/status" to "GET",
            "/ui-tree" to "GET",
            "/screenshot" to "GET",
            "/action" to "POST",
            "/agent/run" to "POST",
            "/agent/stop" to "POST",
            "/routine/run" to "POST",
            "/scenario/control" to "POST",
        )
    }
}

private fun JsonObject.strictString(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.strictInt(key: String): Int? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull

private fun JsonObject.strictLong(key: String): Long? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

private fun JsonObject.strictBoolean(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
