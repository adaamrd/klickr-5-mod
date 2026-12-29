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
package com.buzbuz.smartautoclicker.core.common.aiagent.api

import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentConfig
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiClientResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiHttpRequest
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiHttpResponse
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiHttpTransport
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderClient
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Zero-dependency BYOK AI HTTP client backed by [HttpURLConnection] / `HttpsURLConnection`.
 * Enforces HTTPS for all external hosts, allows HTTP strictly on `127.0.0.1` / `localhost`,
 * caps response bodies at 2 MB, and never echoes API keys in URLs or error messages.
 */
@Singleton
class HttpUrlConnectionAiProviderClient internal constructor(
    private val ioDispatcher: CoroutineDispatcher,
    private val transport: AiHttpTransport,
) : AiProviderClient {

    @Inject
    constructor(
        @Dispatcher(HiltCoroutineDispatchers.IO) ioDispatcher: CoroutineDispatcher,
    ) : this(
        ioDispatcher = ioDispatcher,
        transport = createDefaultTransport(),
    )

    override suspend fun complete(
        config: AiAgentConfig,
        apiKey: String?,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
    ): AiClientResult<String> = withContext(ioDispatcher) {
        val trimmedKey = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        if (config.providerType.requiresApiKey && trimmedKey == null) {
            return@withContext AiClientResult.Error("API key is required for ${config.providerType.name}")
        }

        val rawBaseUrl = config.baseUrl.trim().ifBlank { config.providerType.defaultBaseUrl }
        val baseUrl = validateEndpointUrl(rawBaseUrl, config.providerType)
            .getOrElse { error ->
                return@withContext AiClientResult.Error(
                    scrubSecret(error.message ?: "Invalid endpoint URL", trimmedKey)
                )
            }

        val modelName = config.modelName.trim().ifBlank { config.providerType.defaultModelName }
        val request = try {
            buildRequest(
                providerType = config.providerType,
                normalizedBaseUrl = baseUrl,
                modelName = modelName,
                apiKey = trimmedKey,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                imageBase64Jpeg = imageBase64Jpeg,
            )
        } catch (ex: IllegalArgumentException) {
            return@withContext AiClientResult.Error(
                scrubSecret(ex.message ?: "Invalid request configuration", trimmedKey)
            )
        }

        val response = try {
            transport.execute(request)
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Throwable) {
            return@withContext AiClientResult.Error(
                scrubSecret(ex.message ?: "Network request failed", trimmedKey)
            )
        }

        if (response.statusCode !in 200..299) {
            val detail = extractErrorMessage(response.body)
                .ifBlank { "HTTP ${response.statusCode}" }
                .take(MAX_ERROR_DETAIL_CHARS)
            return@withContext AiClientResult.Error(
                message = scrubSecret("Provider error (${response.statusCode}): $detail", trimmedKey),
                httpCode = response.statusCode,
            )
        }

        val parsedText = try {
            parseProviderResponse(config.providerType, response.body)
        } catch (ex: Throwable) {
            return@withContext AiClientResult.Error(
                message = scrubSecret(ex.message ?: "Failed to parse provider response", trimmedKey),
                httpCode = response.statusCode,
            )
        }

        if (parsedText.isNullOrBlank()) {
            return@withContext AiClientResult.Error(
                message = "Provider returned an empty response",
                httpCode = response.statusCode,
            )
        }

        AiClientResult.Success(parsedText)
    }

    override suspend fun testConnection(
        config: AiAgentConfig,
        apiKey: String?,
    ): AiClientResult<String> {
        val modelName = config.modelName.trim().ifBlank { config.providerType.defaultModelName }
        return when (
            val result = complete(
                config = config,
                apiKey = apiKey,
                systemPrompt = "Respond briefly.",
                userPrompt = "Reply with OK.",
                imageBase64Jpeg = null,
            )
        ) {
            is AiClientResult.Success -> AiClientResult.Success("OK ($modelName)")
            is AiClientResult.Error -> result
        }
    }

    private fun buildRequest(
        providerType: AiProviderType,
        normalizedBaseUrl: String,
        modelName: String,
        apiKey: String?,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
    ): AiHttpRequest = when (providerType) {
        AiProviderType.GEMINI -> buildGeminiRequest(
            normalizedBaseUrl = normalizedBaseUrl,
            modelName = modelName,
            apiKey = apiKey,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = imageBase64Jpeg,
        )
        AiProviderType.OPENAI_COMPATIBLE,
        AiProviderType.LOCAL_TERMUX,
        -> buildOpenAiCompatibleRequest(
            providerType = providerType,
            normalizedBaseUrl = normalizedBaseUrl,
            modelName = modelName,
            apiKey = apiKey,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            imageBase64Jpeg = imageBase64Jpeg,
        )
    }

    private fun buildGeminiRequest(
        normalizedBaseUrl: String,
        modelName: String,
        apiKey: String?,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
    ): AiHttpRequest {
        val cleanModel = modelName.removePrefix("models/").trim()
        require(cleanModel.isNotEmpty() && !cleanModel.contains('/') && !cleanModel.contains("..")) {
            "Invalid Gemini model name"
        }
        val encodedModel = URLEncoder.encode(cleanModel, Charsets.UTF_8.name())
        val endpoint = "$normalizedBaseUrl/models/$encodedModel:generateContent"

        val body = buildJsonObject {
            if (systemPrompt.isNotBlank()) {
                put(
                    "systemInstruction",
                    buildJsonObject {
                        put(
                            "parts",
                            buildJsonArray {
                                add(buildJsonObject { put("text", systemPrompt) })
                            }
                        )
                    }
                )
            }
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", userPrompt) })
                                    if (!imageBase64Jpeg.isNullOrBlank()) {
                                        add(
                                            buildJsonObject {
                                                put(
                                                    "inlineData",
                                                    buildJsonObject {
                                                        put("mimeType", "image/jpeg")
                                                        put("data", imageBase64Jpeg)
                                                    }
                                                )
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    )
                }
            )
        }.toString()

        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json"
        if (!apiKey.isNullOrEmpty()) {
            headers["x-goog-api-key"] = apiKey
        }

        return AiHttpRequest(
            url = endpoint,
            method = "POST",
            headers = headers,
            body = body,
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
        )
    }

    private fun buildOpenAiCompatibleRequest(
        providerType: AiProviderType,
        normalizedBaseUrl: String,
        modelName: String,
        apiKey: String?,
        systemPrompt: String,
        userPrompt: String,
        imageBase64Jpeg: String?,
    ): AiHttpRequest {
        val endpoint = buildOpenAiChatCompletionsUrl(normalizedBaseUrl, providerType)

        val body = buildJsonObject {
            put("model", modelName)
            put(
                "messages",
                buildJsonArray {
                    if (systemPrompt.isNotBlank()) {
                        add(
                            buildJsonObject {
                                put("role", "system")
                                put("content", systemPrompt)
                            }
                        )
                    }
                    add(
                        buildJsonObject {
                            put("role", "user")
                            if (imageBase64Jpeg.isNullOrBlank()) {
                                put("content", userPrompt)
                            } else {
                                put(
                                    "content",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("type", "text")
                                                put("text", userPrompt)
                                            }
                                        )
                                        add(
                                            buildJsonObject {
                                                put("type", "image_url")
                                                put(
                                                    "image_url",
                                                    buildJsonObject {
                                                        put("url", "data:image/jpeg;base64,$imageBase64Jpeg")
                                                    }
                                                )
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    )
                }
            )
        }.toString()

        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/json"
        if (!apiKey.isNullOrEmpty()) {
            headers["Authorization"] = "Bearer $apiKey"
        }

        return AiHttpRequest(
            url = endpoint,
            method = "POST",
            headers = headers,
            body = body,
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
        )
    }

    private fun parseProviderResponse(providerType: AiProviderType, rawBody: String): String? {
        val root = Json.parseToJsonElement(rawBody).jsonObject
        return when (providerType) {
            AiProviderType.GEMINI -> {
                val parts = root["candidates"]
                    ?.jsonArray
                    ?.firstOrNull()
                    ?.jsonObject
                    ?.get("content")
                    ?.jsonObject
                    ?.get("parts")
                    ?.jsonArray
                    ?: return null
                parts.mapNotNull { part ->
                    (part as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                }.joinToString(separator = "").takeIf { it.isNotBlank() }
            }
            AiProviderType.OPENAI_COMPATIBLE,
            AiProviderType.LOCAL_TERMUX,
            -> {
                val content = root["choices"]
                    ?.jsonArray
                    ?.firstOrNull()
                    ?.jsonObject
                    ?.get("message")
                    ?.jsonObject
                    ?.get("content")
                    ?: return null
                when (content) {
                    is JsonPrimitive -> content.contentOrNull
                    is JsonArray -> content.mapNotNull { item ->
                        (item as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
                    }.joinToString(separator = "").takeIf { it.isNotBlank() }
                    else -> null
                }
            }
        }
    }

    private fun extractErrorMessage(rawBody: String): String {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return ""
        return try {
            val root = Json.parseToJsonElement(trimmed).jsonObject
            val errorElement = root["error"]
            when (errorElement) {
                is JsonObject -> errorElement["message"]?.jsonPrimitive?.contentOrNull ?: trimmed
                is JsonPrimitive -> errorElement.contentOrNull ?: trimmed
                else -> root["message"]?.jsonPrimitive?.contentOrNull ?: trimmed
            }
        } catch (_: Throwable) {
            trimmed
        }
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 25_000
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
        private const val MAX_ERROR_DETAIL_CHARS = 240
        private const val READ_BUFFER_BYTES = 8 * 1024
        private val DUPLICATE_V1_SUFFIX = Regex("(/v1)+$")

        /**
         * Validates and normalizes an AI endpoint base URL.
         * Allows `http://` strictly for `127.0.0.1` and `localhost`; requires `https://` for all external hosts.
         */
        fun validateEndpointUrl(url: String, providerType: AiProviderType): Result<String> {
            val trimmed = url.trim()
            if (trimmed.isEmpty()) {
                return Result.failure(IllegalArgumentException("Endpoint URL must not be blank"))
            }

            val uri = try {
                URI(trimmed)
            } catch (ex: Throwable) {
                return Result.failure(IllegalArgumentException("Invalid endpoint URL syntax"))
            }

            val scheme = uri.scheme?.lowercase(Locale.ROOT)
                ?: return Result.failure(IllegalArgumentException("Endpoint URL must include https:// or http://"))
            if (scheme != "https" && scheme != "http") {
                return Result.failure(IllegalArgumentException("Unsupported URL scheme: $scheme"))
            }

            if (!uri.rawUserInfo.isNullOrEmpty() || uri.userInfo != null || uri.rawAuthority?.contains('@') == true) {
                return Result.failure(IllegalArgumentException("Endpoint URL must not contain userinfo"))
            }
            if (uri.rawQuery != null || uri.rawFragment != null) {
                return Result.failure(IllegalArgumentException("Endpoint base URL must not contain query parameters or fragments"))
            }

            val host = uri.host?.lowercase(Locale.ROOT)
            if (host.isNullOrBlank()) {
                return Result.failure(IllegalArgumentException("Endpoint URL has an invalid host"))
            }
            if (uri.port != -1 && uri.port !in 1..65535) {
                return Result.failure(IllegalArgumentException("Endpoint URL port is out of range"))
            }

            val isLoopback = host == "127.0.0.1" || host == "localhost"
            if (scheme == "http" && !isLoopback) {
                return Result.failure(
                    IllegalArgumentException("HTTPS is required for non-loopback endpoints (${providerType.name})")
                )
            }

            return Result.success(trimmed.trimEnd('/'))
        }

        internal fun buildOpenAiChatCompletionsUrl(
            normalizedBaseUrl: String,
            providerType: AiProviderType,
        ): String {
            val trimmed = normalizedBaseUrl.trimEnd('/')
            if (trimmed.endsWith("/chat/completions")) {
                return trimmed.replace(Regex("(/v1)+/chat/completions$"), "/v1/chat/completions")
            }
            val collapsedV1 = DUPLICATE_V1_SUFFIX.replace(trimmed, "/v1")
            if (collapsedV1.endsWith("/v1")) {
                return "$collapsedV1/chat/completions"
            }
            if (providerType == AiProviderType.LOCAL_TERMUX) {
                val rawPath = try {
                    URI(collapsedV1).rawPath.orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                if (rawPath.isEmpty() || rawPath == "/") {
                    return "$collapsedV1/v1/chat/completions"
                }
            }
            return "$collapsedV1/chat/completions"
        }

        internal fun scrubSecret(message: String, apiKey: String?): String {
            if (apiKey.isNullOrEmpty()) return message
            val trimmed = apiKey.trim()
            if (trimmed.isEmpty()) return message
            return message
                .replace(apiKey, "[REDACTED]")
                .replace(trimmed, "[REDACTED]")
        }

        private fun createDefaultTransport(): AiHttpTransport = AiHttpTransport { request ->
            val connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = request.connectTimeoutMs
                readTimeout = request.readTimeoutMs
                requestMethod = request.method
                useCaches = false
                instanceFollowRedirects = false
                request.headers.forEach { (key, value) -> setRequestProperty(key, value) }
            }
            try {
                if (request.body != null) {
                    connection.doOutput = true
                    connection.outputStream.use { output ->
                        output.write(request.body.toByteArray(Charsets.UTF_8))
                        output.flush()
                    }
                }
                val statusCode = connection.responseCode
                val isSuccess = statusCode in 200..299
                val stream: InputStream? = if (isSuccess) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
                val body = stream?.use { input ->
                    readStreamCapped(
                        input = input,
                        maxBytes = MAX_RESPONSE_BYTES,
                        failOnOverflow = isSuccess,
                    )
                }.orEmpty()
                AiHttpResponse(statusCode = statusCode, body = body)
            } finally {
                connection.disconnect()
            }
        }

        internal fun readStreamCapped(
            input: InputStream,
            maxBytes: Int,
            failOnOverflow: Boolean,
        ): String {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(READ_BUFFER_BYTES)
            var total = 0
            while (true) {
                val remaining = maxBytes - total
                if (remaining <= 0) {
                    if (failOnOverflow && input.read() != -1) {
                        throw IOException("Response body exceeds $maxBytes bytes limit")
                    }
                    break
                }
                val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                if (read == -1) break
                output.write(buffer, 0, read)
                total += read
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }
}
