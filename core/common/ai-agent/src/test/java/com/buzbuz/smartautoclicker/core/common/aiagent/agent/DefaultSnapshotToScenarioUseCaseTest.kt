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

import android.graphics.Bitmap

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentDeviceController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentConfig
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiClientResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderClient
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.BridgeCommand
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineRoutineStep
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RenderedSomImage
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RoutineJsonCodec
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScenarioTarget
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenSize
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshot

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultSnapshotToScenarioUseCaseTest {

    @Test
    fun buildOfflineCopyPrompt_includesScreenNodesAndGameNote() {
        val useCase = DefaultSnapshotToScenarioUseCase(
            configStore = FakeConfigStore(AiAgentConfig()),
            secretVault = FakeSecretVault("k"),
            serviceBridge = DefaultAgentServiceBridge(),
            aiProviderClient = FakeAiClient { AiClientResult.Success("{}") },
            routineCodec = FakeRoutineCodec(),
        )

        val prompt = useCase.buildOfflineCopyPrompt(
            goal = "Open Wi-Fi",
            snapshot = sampleTree(),
            screenWidth = 1080,
            screenHeight = 2400,
        )
        assertTrue(prompt.contains("Open Wi-Fi"))
        assertTrue(prompt.contains("1080x2400"))
        assertTrue(prompt.contains("[1] \"Network\""))
        assertTrue(prompt.contains("clickable"))
        assertTrue(prompt.contains("OfflineUiRoutine"))
        assertTrue(prompt.contains("eFootball"))
        assertTrue(prompt.contains("OpenCV/OCR"))
    }

    @Test
    fun generateFromCurrentScreen_offlineRoutine_stripsFencesDecodesAndSaves() = runTest {
        val configStore = FakeConfigStore(AiAgentConfig(providerType = AiProviderType.GEMINI))
        val bridge = DefaultAgentServiceBridge().apply { attach(FakeDeviceController(sampleTree())) }
        val useCase = DefaultSnapshotToScenarioUseCase(
            configStore = configStore,
            secretVault = FakeSecretVault("gemini-key"),
            serviceBridge = bridge,
            aiProviderClient = FakeAiClient {
                AiClientResult.Success(
                    """```json
{"id":"wifi_r1","name":"Open Wifi","steps":[{"type":"back"}]}
```"""
                )
            },
            routineCodec = FakeRoutineCodec(),
        )

        val result = useCase.generateFromCurrentScreen("Open wifi", ScenarioTarget.OFFLINE_ROUTINE)
        assertTrue(result is AiClientResult.Success)
        val gen = (result as AiClientResult.Success).value
        assertEquals(ScenarioTarget.OFFLINE_ROUTINE, gen.target)
        assertNotNull(gen.routine)
        assertEquals("wifi_r1", gen.routine!!.id)
        assertEquals(1, configStore.savedRoutines.size)
        assertEquals("""{"id":"wifi_r1","name":"Open Wifi"}""", gen.rawJson)
        assertNotNull(gen.warning) // screenshot unavailable -> UI-Tree only warning
    }

    @Test
    fun generateFromCurrentScreen_klickrSimpleAndSmart_validateTopLevelKeys() = runTest {
        val bridge = DefaultAgentServiceBridge().apply { attach(FakeDeviceController(sampleTree())) }
        val simpleClient = FakeAiClient {
            AiClientResult.Success("""{"version":3,"screenWidth":1080,"screenHeight":2400,"dumbScenario":{"scenario":{},"dumbActions":[]}}""")
        }
        val simpleUseCase = DefaultSnapshotToScenarioUseCase(
            configStore = FakeConfigStore(AiAgentConfig()),
            secretVault = FakeSecretVault("k"),
            serviceBridge = bridge,
            aiProviderClient = simpleClient,
            routineCodec = FakeRoutineCodec(),
        )
        val simpleOk = simpleUseCase.generateFromCurrentScreen("Auto tap", ScenarioTarget.KLICKR_SIMPLE)
        assertTrue(simpleOk is AiClientResult.Success)
        assertNull((simpleOk as AiClientResult.Success).value.routine)

        val badSimpleUseCase = DefaultSnapshotToScenarioUseCase(
            configStore = FakeConfigStore(AiAgentConfig()),
            secretVault = FakeSecretVault("k"),
            serviceBridge = bridge,
            aiProviderClient = FakeAiClient { AiClientResult.Success("""{"version":3,"screenWidth":1080,"screenHeight":2400}""") },
            routineCodec = FakeRoutineCodec(),
        )
        assertTrue(badSimpleUseCase.generateFromCurrentScreen("Auto tap", ScenarioTarget.KLICKR_SIMPLE) is AiClientResult.Error)

        val smartUseCase = DefaultSnapshotToScenarioUseCase(
            configStore = FakeConfigStore(AiAgentConfig()),
            secretVault = FakeSecretVault("k"),
            serviceBridge = bridge,
            aiProviderClient = FakeAiClient {
                AiClientResult.Success("""{"version":29,"screenWidth":1080,"screenHeight":2400,"scenario":{"name":"Test"}}""")
            },
            routineCodec = FakeRoutineCodec(),
        )
        val smartOk = smartUseCase.generateFromCurrentScreen("Detect play", ScenarioTarget.KLICKR_SMART)
        assertTrue(smartOk is AiClientResult.Success)
        assertTrue((smartOk as AiClientResult.Success).value.warning!!.contains("OpenCV"))
    }

    @Test
    fun generateFromCurrentScreen_missingApiKey_failsBeforeCapture() = runTest {
        val useCase = DefaultSnapshotToScenarioUseCase(
            configStore = FakeConfigStore(AiAgentConfig(providerType = AiProviderType.OPENAI_COMPATIBLE)),
            secretVault = FakeSecretVault(null),
            serviceBridge = DefaultAgentServiceBridge(),
            aiProviderClient = FakeAiClient { AiClientResult.Success("{}") },
            routineCodec = FakeRoutineCodec(),
        )

        val result = useCase.generateFromCurrentScreen("Anything", ScenarioTarget.OFFLINE_ROUTINE)
        assertTrue(result is AiClientResult.Error)
        assertTrue((result as AiClientResult.Error).message.contains("API key"))
    }

    @Test
    fun captureAnnotatedSnapshot_failsWhenNoScreenshotAndNoNodes() = runTest {
        val emptyTree = sampleTree().copy(nodes = emptyList())
        val bridge = DefaultAgentServiceBridge().apply { attach(FakeDeviceController(emptyTree)) }
        val useCase = DefaultSnapshotToScenarioUseCase(
            configStore = FakeConfigStore(AiAgentConfig()),
            secretVault = FakeSecretVault("k"),
            serviceBridge = bridge,
            aiProviderClient = FakeAiClient { AiClientResult.Success("{}") },
            routineCodec = FakeRoutineCodec(),
        )

        val result = useCase.captureAnnotatedSnapshot()
        assertTrue(result is AiClientResult.Error)
    }

    private fun sampleTree(): UiTreeSnapshot = UiTreeSnapshot(
        packageName = "com.android.settings",
        screenWidth = 1080,
        screenHeight = 2400,
        nodes = listOf(
            UiNodeElement(
                index = 1,
                text = "Network",
                contentDesc = "",
                viewId = "com.android.settings:id/title",
                className = "android.widget.TextView",
                clickable = true,
                editable = false,
                scrollable = false,
                left = 40,
                top = 200,
                right = 500,
                bottom = 300,
            )
        ),
        structuralHash = "abc",
        capturedAtElapsedMs = 1_000L,
    )

    private class FakeRoutineCodec : RoutineJsonCodec {
        override fun encodeRoutine(routine: OfflineUiRoutine): String =
            """{"id":"${routine.id}","name":"${routine.name}"}"""
        override fun encodeRoutines(routines: List<OfflineUiRoutine>): String = "[]"
        override fun decodeRoutine(json: String): Result<OfflineUiRoutine> =
            if (json.contains("wifi_r1")) {
                Result.success(OfflineUiRoutine("wifi_r1", "Open Wifi", listOf(OfflineRoutineStep.Back)))
            } else {
                Result.failure(IllegalArgumentException("bad routine"))
            }
        override fun decodeRoutines(json: String): List<OfflineUiRoutine> = emptyList()
    }

    private class FakeAiClient(
        private val block: suspend () -> AiClientResult<String>,
    ) : AiProviderClient {
        override suspend fun complete(
            config: AiAgentConfig,
            apiKey: String?,
            systemPrompt: String,
            userPrompt: String,
            imageBase64Jpeg: String?,
        ): AiClientResult<String> = block()

        override suspend fun testConnection(config: AiAgentConfig, apiKey: String?): AiClientResult<String> =
            AiClientResult.Success("OK")
    }

    private class FakeConfigStore(initial: AiAgentConfig) : AgentConfigStore {
        private val flow = MutableStateFlow(initial)
        val savedRoutines = mutableListOf<OfflineUiRoutine>()
        override val config: Flow<AiAgentConfig> = flow
        override suspend fun getConfig(): AiAgentConfig = flow.value
        override suspend fun updateProvider(providerType: AiProviderType, baseUrl: String?, modelName: String?) = Unit
        override suspend fun updateBaseUrl(baseUrl: String) = Unit
        override suspend fun updateModelName(modelName: String) = Unit
        override suspend fun updateMaxSteps(maxSteps: Int) = Unit
        override suspend fun updateBridgeEnabled(enabled: Boolean) = Unit
        override suspend fun updateBridgePort(port: Int) = Unit
        override suspend fun saveRoutine(routine: OfflineUiRoutine) { savedRoutines.add(routine) }
        override suspend fun deleteRoutine(routineId: String) = Unit
        override suspend fun replaceRoutines(routines: List<OfflineUiRoutine>) = Unit
    }

    private class FakeSecretVault(private val key: String?) : AgentSecretVault {
        override fun hasApiKey(): Boolean = !key.isNullOrBlank()
        override fun getApiKey(): String? = key
        override fun setApiKey(apiKey: String) = Unit
        override fun clearApiKey() = Unit
        override fun hasBearerToken(): Boolean = false
        override fun getBearerToken(): String? = null
        override fun getOrCreateBearerToken(): String = ""
        override fun regenerateBearerToken(): String = ""
        override fun getMaskedBearerTokenPreview(): String = ""
    }

    private class FakeDeviceController(private val tree: UiTreeSnapshot) : AgentDeviceController {
        override fun isServiceConnected(): Boolean = true
        override fun getScreenSize(): ScreenSize = ScreenSize(1080, 2400)
        override fun getOwnPackageName(): String = "com.buzbuz.smartautoclicker"
        override suspend fun captureScreenshot(forceRefresh: Boolean): ScreenshotCaptureResult =
            ScreenshotCaptureResult.RateLimited(3)
        override fun captureUiTree(): UiTreeSnapshot = tree
        override fun renderSom(bitmap: Bitmap, nodes: List<UiNodeElement>): RenderedSomImage =
            error("Unused")
        override suspend fun tap(x: Int, y: Int, durationMs: Long): Boolean = true
        override suspend fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): Boolean = true
        override fun typeText(text: String, submit: Boolean): Boolean = true
        override fun performBack(): Boolean = true
        override fun performHome(): Boolean = true
        override fun performRecents(): Boolean = true
        override fun launchApp(packageName: String): Boolean = true
        override fun controlScenario(command: BridgeCommand): Boolean = true
        override fun getScenarioStatusJson(): String = "{}"
    }
}
