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
package com.buzbuz.smartautoclicker.core.common.aiagent.routine

import android.graphics.Bitmap

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentDeviceController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.BridgeCommand
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineRoutineStep
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RenderedSomImage
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenSize
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshot

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultOfflineUiRoutineEngineTest {

    @Test
    fun runRoutine_executesAll12StepsInOrderAndCompletes() = runTest {
        val controller = FakeDeviceController(
            nodesProvider = {
                listOf(
                    UiNodeElement(
                        index = 1,
                        text = "Play Now",
                        contentDesc = "",
                        viewId = "com.example.game:id/play_btn",
                        className = "android.widget.Button",
                        clickable = true,
                        editable = false,
                        scrollable = false,
                        left = 100,
                        top = 200,
                        right = 300,
                        bottom = 260,
                    ),
                    UiNodeElement(
                        index = 2,
                        text = "",
                        contentDesc = "Confirm Action",
                        viewId = "com.example.game:id/confirm",
                        className = "android.widget.ImageButton",
                        clickable = true,
                        editable = false,
                        scrollable = false,
                        left = 400,
                        top = 500,
                        right = 500,
                        bottom = 600,
                    ),
                )
            },
        )
        val bridge = FakeServiceBridge(controller)
        val delays = mutableListOf<Long>()
        val engine = DefaultOfflineUiRoutineEngine(
            serviceBridge = bridge,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            pollIntervalMs = 100L,
            delayFn = { ms -> delays.add(ms) },
            clockMs = { 0L },
        )
        val routine = OfflineUiRoutine(
            id = "full",
            name = "Full Flow",
            steps = listOf(
                OfflineRoutineStep.LaunchApp("com.example.game"),
                OfflineRoutineStep.WaitForText("play", timeoutMs = 1_000L),
                OfflineRoutineStep.TapText("Confirm Action", exact = true),
                OfflineRoutineStep.TapId("play_btn"),
                OfflineRoutineStep.TapCoords(10, 20, durationMs = 90L),
                OfflineRoutineStep.Swipe(1, 2, 3, 4, durationMs = 250L),
                OfflineRoutineStep.TypeText("hello", submit = true),
                OfflineRoutineStep.WaitMs(500L),
                OfflineRoutineStep.AssertText("Play"),
                OfflineRoutineStep.Back,
                OfflineRoutineStep.Home,
                OfflineRoutineStep.Recents,
            ),
        )

        val result = engine.runRoutine(routine)

        assertTrue(result is AgentRunState.Completed)
        assertEquals(result, engine.state.value)
        assertEquals(
            listOf(
                "launch:com.example.game",
                "tap:450,550,80",
                "tap:200,230,80",
                "tap:10,20,90",
                "swipe:1,2,3,4,250",
                "type:hello,true",
                "back",
                "home",
                "recents",
            ),
            controller.actions,
        )
        assertEquals(listOf(500L), delays)
    }

    @Test
    fun runRoutine_missingElementAndWaitTimeout_returnFailed() = runTest {
        var nowMs = 0L
        val controller = FakeDeviceController(nodesProvider = { emptyList() })
        val engine = DefaultOfflineUiRoutineEngine(
            serviceBridge = FakeServiceBridge(controller),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            pollIntervalMs = 250L,
            delayFn = { ms -> nowMs += ms },
            clockMs = { nowMs },
        )

        val missingTap = engine.runRoutine(
            OfflineUiRoutine("m1", "Missing Tap", listOf(OfflineRoutineStep.TapText("Ghost"))),
        )
        assertTrue(missingTap is AgentRunState.Failed)

        val timeoutWait = engine.runRoutine(
            OfflineUiRoutine("m2", "Timeout", listOf(OfflineRoutineStep.WaitForText("Never", timeoutMs = 500L))),
        )
        assertTrue(timeoutWait is AgentRunState.Failed)
        assertEquals(500L, nowMs)
    }

    @Test
    fun runRoutine_disconnectedService_returnsFailed() = runTest {
        val engineNull = DefaultOfflineUiRoutineEngine(
            serviceBridge = FakeServiceBridge(null),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            pollIntervalMs = 100L,
            delayFn = {},
            clockMs = { 0L },
        )
        val resultNull = engineNull.runRoutine(
            OfflineUiRoutine("d1", "No Service", listOf(OfflineRoutineStep.Back)),
        )
        assertTrue(resultNull is AgentRunState.Failed)

        val disconnected = FakeDeviceController(connected = false, nodesProvider = { emptyList() })
        val engineDisconnected = DefaultOfflineUiRoutineEngine(
            serviceBridge = FakeServiceBridge(disconnected),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            pollIntervalMs = 100L,
            delayFn = {},
            clockMs = { 0L },
        )
        val resultDisconnected = engineDisconnected.runRoutine(
            OfflineUiRoutine("d2", "Disconnected", listOf(OfflineRoutineStep.Home)),
        )
        assertTrue(resultDisconnected is AgentRunState.Failed)
    }

    @Test
    fun stop_cancelsRunningRoutineCooperatively() = runTest {
        val gateEntered = CompletableDeferred<Unit>()
        val neverCompletes = CompletableDeferred<Unit>()
        val controller = FakeDeviceController(nodesProvider = { emptyList() })
        val engine = DefaultOfflineUiRoutineEngine(
            serviceBridge = FakeServiceBridge(controller),
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            pollIntervalMs = 100L,
            delayFn = {
                gateEntered.complete(Unit)
                neverCompletes.await()
            },
            clockMs = { 0L },
        )

        engine.startRoutine(
            OfflineUiRoutine("c1", "Long Wait", listOf(OfflineRoutineStep.WaitMs(10_000L))),
        )
        gateEntered.await()
        assertTrue(engine.state.value is AgentRunState.RunningRoutine)

        engine.stop("User pressed stop")

        assertEquals(AgentRunState.Stopped("User pressed stop"), engine.state.value)
    }

    private class FakeServiceBridge(
        private var controller: AgentDeviceController?,
    ) : AgentServiceBridge {
        private val attached = MutableStateFlow(controller != null)
        override val isAttached: StateFlow<Boolean> = attached
        override fun attach(controller: AgentDeviceController) {
            this.controller = controller
            attached.value = true
        }
        override fun detach() {
            this.controller = null
            attached.value = false
        }
        override fun getController(): AgentDeviceController? = controller
    }

    private class FakeDeviceController(
        private val connected: Boolean = true,
        private val nodesProvider: () -> List<UiNodeElement>,
    ) : AgentDeviceController {
        val actions = mutableListOf<String>()

        override fun isServiceConnected(): Boolean = connected
        override fun getScreenSize(): ScreenSize = ScreenSize(1080, 2400)
        override fun getOwnPackageName(): String = "com.buzbuz.smartautoclicker"
        override suspend fun captureScreenshot(forceRefresh: Boolean): ScreenshotCaptureResult =
            ScreenshotCaptureResult.ServiceUnavailable
        override fun captureUiTree(): UiTreeSnapshot = UiTreeSnapshot(
            packageName = "com.example.game",
            screenWidth = 1080,
            screenHeight = 2400,
            nodes = nodesProvider(),
            structuralHash = "0123456789abcdef",
            capturedAtElapsedMs = 0L,
        )
        override fun renderSom(bitmap: Bitmap, nodes: List<UiNodeElement>): RenderedSomImage =
            throw UnsupportedOperationException()
        override suspend fun tap(x: Int, y: Int, durationMs: Long): Boolean {
            actions.add("tap:$x,$y,$durationMs")
            return true
        }
        override suspend fun swipe(
            startX: Int,
            startY: Int,
            endX: Int,
            endY: Int,
            durationMs: Long,
        ): Boolean {
            actions.add("swipe:$startX,$startY,$endX,$endY,$durationMs")
            return true
        }
        override fun typeText(text: String, submit: Boolean): Boolean {
            actions.add("type:$text,$submit")
            return true
        }
        override fun performBack(): Boolean {
            actions.add("back")
            return true
        }
        override fun performHome(): Boolean {
            actions.add("home")
            return true
        }
        override fun performRecents(): Boolean {
            actions.add("recents")
            return true
        }
        override fun launchApp(packageName: String): Boolean {
            actions.add("launch:$packageName")
            return true
        }
        override fun controlScenario(command: BridgeCommand): Boolean = true
        override fun getScenarioStatusJson(): String = "{}"
    }
}
