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

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentAction
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentDeviceController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentConfig
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiClientResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderClient
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.BridgeCommand
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RenderedSomImage
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenSize
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshot

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultLiveAiAgentControllerTest {

    @Test
    fun run_stopsAtMaxStepsCap() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val bridge = DefaultAgentServiceBridge()
        var stepCounter = 0
        val device = FakeDeviceController(
            treeProvider = {
                stepCounter += 1
                sampleTree(hash = "hash_$stepCounter")
            }
        )
        bridge.attach(device)

        val ai = FakeAiProviderClient {
            AiClientResult.Success("""{"action":"tapMark","index":1}""")
        }
        val controller = DefaultLiveAiAgentController(
            configStore = FakeConfigStore(AiAgentConfig(maxSteps = 3)),
            secretVault = FakeSecretVault("key-123"),
            serviceBridge = bridge,
            aiProviderClient = ai,
            ioDispatcher = dispatcher,
            settleDelayMs = 0L,
            delayFn = {},
        )

        val result = controller.run("Keep tapping")
        assertTrue(result is AgentRunState.Stopped)
        assertTrue((result as AgentRunState.Stopped).reason.contains("3"))
        assertEquals(3, ai.calls)
        assertEquals(3, device.taps.size)
        assertEquals(150 to 250, device.taps.first())
    }

    @Test
    fun run_duplicateActionLoopBreaker_stopsOnThirdIdenticalAction_andResetsOnHashChange() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val bridge = DefaultAgentServiceBridge()
        val hashes = ArrayDeque(listOf("h1", "h1", "h2", "h2", "h2"))
        val device = FakeDeviceController(
            treeProvider = { sampleTree(hash = hashes.removeFirstOrNull() ?: "h2") }
        )
        bridge.attach(device)

        val ai = FakeAiProviderClient {
            AiClientResult.Success("""{"action":"tap","x":100,"y":200}""")
        }
        val controller = DefaultLiveAiAgentController(
            configStore = FakeConfigStore(AiAgentConfig(maxSteps = 10)),
            secretVault = FakeSecretVault("key-123"),
            serviceBridge = bridge,
            aiProviderClient = ai,
            ioDispatcher = dispatcher,
            settleDelayMs = 0L,
            delayFn = {},
        )

        val result = controller.run("Tap until stuck")
        assertTrue(result is AgentRunState.Stopped)
        assertTrue((result as AgentRunState.Stopped).reason.startsWith("Loop detected"))
        // Steps 1-2 on h1 execute, step 3 on h2 resets to 1, step 4 on h2 is 2, step 5 on h2 triggers stop (3).
        assertEquals(5, ai.calls)
        assertEquals(4, device.taps.size)
    }

    @Test
    fun parseAgentAction_rejectsUnknownAndMalformed_andClampsDurations() {
        assertTrue(DefaultLiveAiAgentController.parseAgentAction("""{"action":"shell","cmd":"id"}""").isFailure)
        assertTrue(DefaultLiveAiAgentController.parseAgentAction("not json").isFailure)
        assertTrue(DefaultLiveAiAgentController.parseAgentAction("""{"action":"tap","x":-1,"y":10}""").isFailure)
        assertTrue(DefaultLiveAiAgentController.parseAgentAction("""{"action":"tap","x":"10","y":20}""").isFailure)
        assertTrue(DefaultLiveAiAgentController.parseAgentAction("""{"action":"tapMark","index":0}""").isFailure)
        assertTrue(DefaultLiveAiAgentController.parseAgentAction("""{"action":"type","submit":true}""").isFailure)

        val wait = DefaultLiveAiAgentController.parseAgentAction("""```json
{"action":"wait","durationMs":99999}
```""").getOrThrow()
        assertEquals(AgentAction.Wait(durationMs = 10_000L), wait)

        val swipe = DefaultLiveAiAgentController.parseAgentAction(
            """{"action":"swipe","startX":1,"startY":2,"endX":3,"endY":4,"durationMs":50000}"""
        ).getOrThrow()
        assertEquals(
            AgentAction.Swipe(1, 2, 3, 4, durationMs = 5_000L),
            swipe,
        )
    }

    @Test
    fun run_tapMarkOutOfRange_failsCleanly() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val bridge = DefaultAgentServiceBridge().apply {
            attach(FakeDeviceController(treeProvider = { sampleTree(hash = "h1") }))
        }
        val controller = DefaultLiveAiAgentController(
            configStore = FakeConfigStore(AiAgentConfig(maxSteps = 5)),
            secretVault = FakeSecretVault("key-123"),
            serviceBridge = bridge,
            aiProviderClient = FakeAiProviderClient { AiClientResult.Success("""{"action":"tapMark","index":99}""") },
            ioDispatcher = dispatcher,
            settleDelayMs = 0L,
            delayFn = {},
        )

        val result = controller.run("Tap missing mark")
        assertTrue(result is AgentRunState.Failed)
        assertTrue((result as AgentRunState.Failed).message.contains("99"))
    }

    @Test
    fun stop_cancelsActiveRunCooperatively() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val bridge = DefaultAgentServiceBridge().apply {
            attach(FakeDeviceController(treeProvider = { sampleTree(hash = "h1") }))
        }
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<AiClientResult<String>>()
        val controller = DefaultLiveAiAgentController(
            configStore = FakeConfigStore(AiAgentConfig(maxSteps = 5)),
            secretVault = FakeSecretVault("key-123"),
            serviceBridge = bridge,
            aiProviderClient = FakeAiProviderClient {
                started.complete(Unit)
                gate.await()
            },
            ioDispatcher = dispatcher,
            settleDelayMs = 0L,
            delayFn = {},
        )

        val deferredResult = async { controller.run("Long task") }
        started.await()
        controller.stop("Emergency stop")

        val result = deferredResult.await()
        assertEquals(AgentRunState.Stopped("Emergency stop"), result)
        assertEquals(AgentRunState.Stopped("Emergency stop"), controller.state.value)
    }

    private fun sampleTree(hash: String): UiTreeSnapshot = UiTreeSnapshot(
        packageName = "com.android.settings",
        screenWidth = 1080,
        screenHeight = 2400,
        nodes = listOf(
            UiNodeElement(
                index = 1,
                text = "OK",
                contentDesc = "",
                viewId = "com.android.settings:id/ok",
                className = "android.widget.Button",
                clickable = true,
                editable = false,
                scrollable = false,
                left = 100,
                top = 200,
                right = 200,
                bottom = 300,
            )
        ),
        structuralHash = hash,
        capturedAtElapsedMs = 1_000L,
    )

    private class FakeAiProviderClient(
        private val onComplete: suspend () -> AiClientResult<String>,
    ) : AiProviderClient {
        var calls: Int = 0
        override suspend fun complete(
            config: AiAgentConfig,
            apiKey: String?,
            systemPrompt: String,
            userPrompt: String,
            imageBase64Jpeg: String?,
        ): AiClientResult<String> {
            calls += 1
            return onComplete()
        }

        override suspend fun testConnection(config: AiAgentConfig, apiKey: String?): AiClientResult<String> =
            AiClientResult.Success("OK")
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

    private class FakeSecretVault(private var key: String?) : AgentSecretVault {
        override fun hasApiKey(): Boolean = !key.isNullOrBlank()
        override fun getApiKey(): String? = key
        override fun setApiKey(apiKey: String) { key = apiKey }
        override fun clearApiKey() { key = null }
        override fun hasBearerToken(): Boolean = false
        override fun getBearerToken(): String? = null
        override fun getOrCreateBearerToken(): String = ""
        override fun regenerateBearerToken(): String = ""
        override fun getMaskedBearerTokenPreview(): String = ""
    }

    private class FakeDeviceController(
        private val treeProvider: () -> UiTreeSnapshot,
    ) : AgentDeviceController {
        val taps = mutableListOf<Pair<Int, Int>>()
        override fun isServiceConnected(): Boolean = true
        override fun getScreenSize(): ScreenSize = ScreenSize(1080, 2400)
        override fun getOwnPackageName(): String = "com.buzbuz.smartautoclicker"
        override suspend fun captureScreenshot(forceRefresh: Boolean): ScreenshotCaptureResult =
            ScreenshotCaptureResult.ServiceUnavailable
        override fun captureUiTree(): UiTreeSnapshot = treeProvider()
        override fun renderSom(bitmap: Bitmap, nodes: List<UiNodeElement>): RenderedSomImage =
            error("Not used in test")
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
        override fun controlScenario(command: BridgeCommand): Boolean = true
        override fun getScenarioStatusJson(): String = "{}"
    }
}
