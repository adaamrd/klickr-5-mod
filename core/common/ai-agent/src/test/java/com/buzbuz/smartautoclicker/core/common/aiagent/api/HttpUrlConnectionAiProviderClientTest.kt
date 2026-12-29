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

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentConfig
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiClientResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiHttpRequest
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiHttpResponse
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiHttpTransport
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

import java.io.ByteArrayInputStream
import java.io.IOException

class HttpUrlConnectionAiProviderClientTest {

    @Test
    fun gemini_sendsApiKeyInHeaderNotQuery_andParsesCandidateText() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var capturedRequest: AiHttpRequest? = null
        val client = HttpUrlConnectionAiProviderClient(
            ioDispatcher = dispatcher,
            transport = AiHttpTransport { request ->
                capturedRequest = request
                AiHttpResponse(
                    statusCode = 200,
                    body = """{"candidates":[{"content":{"parts":[{"text":"{\"action\":\"done\"}"}]}}]}""",
                )
            },
        )

        val config = AiAgentConfig(
            providerType = AiProviderType.GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/",
            modelName = "gemini-2.5-flash",
        )
        val result = client.complete(
            config = config,
            apiKey = "AIzaTestSecretKey123",
            systemPrompt = "System rules",
            userPrompt = "Find OK button",
            imageBase64Jpeg = "QUJD",
        )

        assertTrue(result is AiClientResult.Success)
        assertEquals("""{"action":"done"}""", (result as AiClientResult.Success).value)

        val req = capturedRequest!!
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            req.url,
        )
        assertFalse(req.url.contains("key="))
        assertFalse(req.url.contains("AIzaTestSecretKey123"))
        assertEquals("AIzaTestSecretKey123", req.headers["x-goog-api-key"])
        assertEquals("application/json", req.headers["Content-Type"])
        assertEquals(15_000, req.connectTimeoutMs)
        assertEquals(25_000, req.readTimeoutMs)

        val json = Json.parseToJsonElement(req.body!!).jsonObject
        val systemText = json["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertEquals("System rules", systemText)
        val userParts = json["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals("Find OK button", userParts[0].jsonObject["text"]!!.jsonPrimitive.content)
        val inlineData = userParts[1].jsonObject["inlineData"]!!.jsonObject
        assertEquals("image/jpeg", inlineData["mimeType"]!!.jsonPrimitive.content)
        assertEquals("QUJD", inlineData["data"]!!.jsonPrimitive.content)
    }

    @Test
    fun openAiCompatible_sendsBearerToken_avoidsDuplicateV1_andParsesChoice() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val seenUrls = mutableListOf<String>()
        var lastRequest: AiHttpRequest? = null
        val client = HttpUrlConnectionAiProviderClient(
            ioDispatcher = dispatcher,
            transport = AiHttpTransport { request ->
                seenUrls.add(request.url)
                lastRequest = request
                AiHttpResponse(
                    statusCode = 200,
                    body = """{"choices":[{"message":{"content":"hello world"}}]}""",
                )
            },
        )

        val baseUrls = listOf(
            "https://api.openai.com/v1",
            "https://api.openai.com/v1/",
            "https://api.openai.com/v1/v1",
            "https://api.openai.com/v1/chat/completions",
        )
        baseUrls.forEach { baseUrl ->
            val result = client.complete(
                config = AiAgentConfig(
                    providerType = AiProviderType.OPENAI_COMPATIBLE,
                    baseUrl = baseUrl,
                    modelName = "gpt-4o-mini",
                ),
                apiKey = "sk-test-12345",
                systemPrompt = "sys",
                userPrompt = "usr",
                imageBase64Jpeg = "AQID",
            )
            assertEquals(AiClientResult.Success("hello world"), result)
        }

        assertTrue(seenUrls.all { it == "https://api.openai.com/v1/chat/completions" })
        val req = lastRequest!!
        assertEquals("Bearer sk-test-12345", req.headers["Authorization"])
        val bodyJson = Json.parseToJsonElement(req.body!!).jsonObject
        val userContent = bodyJson["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonArray
        assertEquals("data:image/jpeg;base64,AQID", userContent[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content)
    }

    @Test
    fun localTermux_targetsLoopbackChatCompletions_andOmitsAuthWhenUnset() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val requests = mutableListOf<AiHttpRequest>()
        val client = HttpUrlConnectionAiProviderClient(
            ioDispatcher = dispatcher,
            transport = AiHttpTransport { request ->
                requests.add(request)
                AiHttpResponse(
                    statusCode = 200,
                    body = """{"choices":[{"message":{"content":"OK"}}]}""",
                )
            },
        )

        val urls = listOf(
            "http://127.0.0.1:11434",
            "http://127.0.0.1:11434/v1",
            "http://127.0.0.1:11434/v1/chat/completions",
        )
        urls.forEach { baseUrl ->
            val result = client.complete(
                config = AiAgentConfig(
                    providerType = AiProviderType.LOCAL_TERMUX,
                    baseUrl = baseUrl,
                    modelName = "llama3.2-vision",
                ),
                apiKey = null,
                systemPrompt = "",
                userPrompt = "ping",
            )
            assertEquals(AiClientResult.Success("OK"), result)
        }

        assertTrue(requests.all { it.url == "http://127.0.0.1:11434/v1/chat/completions" })
        assertTrue(requests.all { !it.headers.containsKey("Authorization") })

        // Optional key is sent when explicitly supplied.
        client.complete(
            config = AiAgentConfig(providerType = AiProviderType.LOCAL_TERMUX),
            apiKey = "opt-local-key",
            systemPrompt = "",
            userPrompt = "ping",
        )
        assertEquals("Bearer opt-local-key", requests.last().headers["Authorization"])
    }

    @Test
    fun validateEndpointUrl_enforcesHttpsOutsideLoopback() {
        assertTrue(
            HttpUrlConnectionAiProviderClient.validateEndpointUrl(
                "http://127.0.0.1:11434/v1",
                AiProviderType.LOCAL_TERMUX,
            ).isSuccess
        )
        assertTrue(
            HttpUrlConnectionAiProviderClient.validateEndpointUrl(
                "http://localhost:8080/v1",
                AiProviderType.LOCAL_TERMUX,
            ).isSuccess
        )
        assertTrue(
            HttpUrlConnectionAiProviderClient.validateEndpointUrl(
                "https://api.openai.com/v1",
                AiProviderType.OPENAI_COMPATIBLE,
            ).isSuccess
        )

        val rejected = listOf(
            "",
            "   ",
            "http://example.com/v1",
            "http://127.0.0.1.evil.com/v1",
            "http://[::1]:11434/v1",
            "ftp://127.0.0.1:11434/v1",
            "http://user:pass@127.0.0.1:11434/v1",
            "https://generativelanguage.googleapis.com/v1beta?key=SECRET",
            "https://example.com/v1#frag",
        )
        rejected.forEach { badUrl ->
            assertTrue(
                "Expected rejection for: $badUrl",
                HttpUrlConnectionAiProviderClient.validateEndpointUrl(badUrl, AiProviderType.OPENAI_COMPATIBLE).isFailure,
            )
        }
    }

    @Test
    fun testConnection_returnsOkAndScrubsSecretFromErrorResponses() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val secret = "SUPER_SECRET_KEY_9876"

        val okClient = HttpUrlConnectionAiProviderClient(
            ioDispatcher = dispatcher,
            transport = AiHttpTransport {
                AiHttpResponse(
                    statusCode = 200,
                    body = """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}""",
                )
            },
        )
        val okResult = okClient.testConnection(
            AiAgentConfig(providerType = AiProviderType.GEMINI, modelName = "gemini-2.5-flash"),
            secret,
        )
        assertEquals(AiClientResult.Success("OK (gemini-2.5-flash)"), okResult)

        val errClient = HttpUrlConnectionAiProviderClient(
            ioDispatcher = dispatcher,
            transport = AiHttpTransport {
                AiHttpResponse(
                    statusCode = 403,
                    body = """{"error":{"message":"Invalid key $secret provided"}}""",
                )
            },
        )
        val errResult = errClient.testConnection(
            AiAgentConfig(providerType = AiProviderType.GEMINI, modelName = "gemini-2.5-flash"),
            secret,
        )
        assertTrue(errResult is AiClientResult.Error)
        val error = errResult as AiClientResult.Error
        assertEquals(403, error.httpCode)
        assertFalse(error.message.contains(secret))
        assertTrue(error.message.contains("[REDACTED]"))

        val throwClient = HttpUrlConnectionAiProviderClient(
            ioDispatcher = dispatcher,
            transport = AiHttpTransport {
                throw IOException("Failed connecting with header $secret")
            },
        )
        val throwResult = throwClient.testConnection(
            AiAgentConfig(providerType = AiProviderType.OPENAI_COMPATIBLE),
            secret,
        )
        assertTrue(throwResult is AiClientResult.Error)
        assertNull((throwResult as AiClientResult.Error).httpCode)
        assertFalse(throwResult.message.contains(secret))
        assertTrue(throwResult.message.contains("[REDACTED]"))
    }

    @Test
    fun readStreamCapped_enforcesMaxBytes() {
        val exact = ByteArray(10) { 'a'.code.toByte() }
        assertEquals(
            "aaaaaaaaaa",
            HttpUrlConnectionAiProviderClient.readStreamCapped(
                ByteArrayInputStream(exact),
                maxBytes = 10,
                failOnOverflow = true,
            ),
        )

        val oversized = ByteArray(11) { 'b'.code.toByte() }
        var threw = false
        try {
            HttpUrlConnectionAiProviderClient.readStreamCapped(
                ByteArrayInputStream(oversized),
                maxBytes = 10,
                failOnOverflow = true,
            )
        } catch (_: IOException) {
            threw = true
        }
        assertTrue(threw)

        val truncated = HttpUrlConnectionAiProviderClient.readStreamCapped(
            ByteArrayInputStream(oversized),
            maxBytes = 10,
            failOnOverflow = false,
        )
        assertEquals(10, truncated.length)
    }
}
