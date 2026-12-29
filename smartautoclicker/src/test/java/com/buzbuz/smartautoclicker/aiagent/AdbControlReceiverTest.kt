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
package com.buzbuz.smartautoclicker.aiagent

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentDeviceController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentConfig
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.BridgeCommand
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LoopbackBridgeController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineRoutineStep
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutineEngine

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class AdbControlReceiverTest {

    private lateinit var deviceController: AgentDeviceController
    private lateinit var serviceBridge: AgentServiceBridge
    private lateinit var liveAiAgentController: LiveAiAgentController
    private lateinit var offlineUiRoutineEngine: OfflineUiRoutineEngine
    private lateinit var configStore: AgentConfigStore
    private lateinit var loopbackBridgeController: LoopbackBridgeController

    private val sampleRoutine = OfflineUiRoutine(
        id = "open_settings",
        name = "Open Settings",
        steps = listOf(OfflineRoutineStep.LaunchApp("com.android.settings")),
    )

    @Before
    fun setUp() {
        deviceController = mockk(relaxed = true) {
            every { controlScenario(any()) } returns true
        }
        serviceBridge = mockk(relaxed = true) {
            every { getController() } returns deviceController
        }
        liveAiAgentController = mockk(relaxed = true) {
            every { start(any(), any()) } returns true
        }
        offlineUiRoutineEngine = mockk(relaxed = true)
        configStore = mockk(relaxed = true) {
            coEvery { getConfig() } returns AiAgentConfig(
                bridgePort = 19123,
                routines = listOf(sampleRoutine),
            )
        }
        loopbackBridgeController = mockk(relaxed = true) {
            every { start(any()) } answers { Result.success(firstArg<Int>()) }
        }
    }

    @Test
    fun `play dispatches BridgeCommand PLAY`() = runTest {
        val result = dispatch(cmd = "play")

        assertEquals(AdbDispatchResult.ACCEPTED, result)
        verify(exactly = 1) { deviceController.controlScenario(BridgeCommand.PLAY) }
    }

    @Test
    fun `pause trims case and dispatches BridgeCommand PAUSE`() = runTest {
        val result = dispatch(cmd = "  PAUSE  ")

        assertEquals(AdbDispatchResult.ACCEPTED, result)
        verify(exactly = 1) { deviceController.controlScenario(BridgeCommand.PAUSE) }
    }

    @Test
    fun `stop dispatches BridgeCommand STOP`() = runTest {
        val result = dispatch(cmd = "stop")

        assertEquals(AdbDispatchResult.ACCEPTED, result)
        verify(exactly = 1) { deviceController.controlScenario(BridgeCommand.STOP) }
    }

    @Test
    fun `play returns unavailable when controller missing`() = runTest {
        every { serviceBridge.getController() } returns null

        val result = dispatch(cmd = "play")

        assertEquals(AdbDispatchResult.REJECTED_UNAVAILABLE, result)
    }

    @Test
    fun `pause returns unavailable when controlScenario returns false`() = runTest {
        every { deviceController.controlScenario(BridgeCommand.PAUSE) } returns false

        val result = dispatch(cmd = "pause")

        assertEquals(AdbDispatchResult.REJECTED_UNAVAILABLE, result)
    }

    @Test
    fun `agent_stop stops both live agent and offline routine engine`() = runTest {
        val result = dispatch(cmd = "agent_stop")

        assertEquals(AdbDispatchResult.ACCEPTED, result)
        verify(exactly = 1) { liveAiAgentController.stop(any()) }
        verify(exactly = 1) { offlineUiRoutineEngine.stop(any()) }
    }

    @Test
    fun `agent_run starts live agent with trimmed goal and null maxSteps when omitted`() = runTest {
        val result = dispatch(cmd = "agent_run", goal = "  Open Wi-Fi  ", maxSteps = null)

        assertEquals(AdbDispatchResult.ACCEPTED, result)
        verify(exactly = 1) { liveAiAgentController.start("Open Wi-Fi", null) }
    }

    @Test
    fun `agent_run clamps max_steps into 1 to 50 range`() = runTest {
        assertEquals(AdbDispatchResult.ACCEPTED, dispatch(cmd = "agent_run", goal = "Low", maxSteps = 0))
        assertEquals(AdbDispatchResult.ACCEPTED, dispatch(cmd = "agent_run", goal = "High", maxSteps = 999))

        verify(exactly = 1) { liveAiAgentController.start("Low", AiAgentDefaults.MIN_MAX_STEPS) }
        verify(exactly = 1) { liveAiAgentController.start("High", AiAgentDefaults.MAX_MAX_STEPS) }
    }

    @Test
    fun `agent_run rejects blank or null goal`() = runTest {
        assertEquals(AdbDispatchResult.REJECTED_MISSING_EXTRA, dispatch(cmd = "agent_run", goal = null))
        assertEquals(AdbDispatchResult.REJECTED_MISSING_EXTRA, dispatch(cmd = "agent_run", goal = "   "))

        verify(exactly = 0) { liveAiAgentController.start(any(), any()) }
    }

    @Test
    fun `agent_run returns unavailable when controller refuses to start`() = runTest {
        every { liveAiAgentController.start(any(), any()) } returns false

        val result = dispatch(cmd = "agent_run", goal = "Click OK")

        assertEquals(AdbDispatchResult.REJECTED_UNAVAILABLE, result)
    }

    @Test
    fun `routine_run starts matching saved routine`() = runTest {
        val result = dispatch(cmd = "routine_run", routineId = "  open_settings  ")

        assertEquals(AdbDispatchResult.ACCEPTED, result)
        verify(exactly = 1) { offlineUiRoutineEngine.startRoutine(sampleRoutine) }
    }

    @Test
    fun `routine_run rejects blank or null routineId`() = runTest {
        assertEquals(AdbDispatchResult.REJECTED_MISSING_EXTRA, dispatch(cmd = "routine_run", routineId = null))
        assertEquals(AdbDispatchResult.REJECTED_MISSING_EXTRA, dispatch(cmd = "routine_run", routineId = "  "))

        verify(exactly = 0) { offlineUiRoutineEngine.startRoutine(any()) }
    }

    @Test
    fun `routine_run rejects unknown routineId`() = runTest {
        val result = dispatch(cmd = "routine_run", routineId = "missing_id")

        assertEquals(AdbDispatchResult.REJECTED_NOT_FOUND, result)
        verify(exactly = 0) { offlineUiRoutineEngine.startRoutine(any()) }
    }

    @Test
    fun `bridge_start uses explicit port when provided`() = runTest {
        val result = dispatch(cmd = "bridge_start", port = 18888)

        assertEquals(AdbDispatchResult.ACCEPTED, result)
        verify(exactly = 1) { loopbackBridgeController.start(18888) }
    }

    @Test
    fun `bridge_start uses configured port when omitted`() = runTest {
        val result = dispatch(cmd = "bridge_start", port = null)

        assertEquals(AdbDispatchResult.ACCEPTED, result)
        verify(exactly = 1) { loopbackBridgeController.start(19123) }
    }

    @Test
    fun `bridge_start returns unavailable when start fails`() = runTest {
        every { loopbackBridgeController.start(80) } returns Result.failure(IllegalArgumentException("bad port"))

        val result = dispatch(cmd = "bridge_start", port = 80)

        assertEquals(AdbDispatchResult.REJECTED_UNAVAILABLE, result)
    }

    @Test
    fun `bridge_stop stops loopback bridge`() = runTest {
        val result = dispatch(cmd = "bridge_stop")

        assertEquals(AdbDispatchResult.ACCEPTED, result)
        verify(exactly = 1) { loopbackBridgeController.stop() }
    }

    @Test
    fun `wrong action is rejected without touching controllers`() = runTest {
        assertEquals(AdbDispatchResult.REJECTED_ACTION, dispatch(action = "android.intent.action.VIEW", cmd = "play"))
        assertEquals(AdbDispatchResult.REJECTED_ACTION, dispatch(action = null, cmd = "play"))

        verify(exactly = 0) { deviceController.controlScenario(any()) }
        verify(exactly = 0) { liveAiAgentController.start(any(), any()) }
        verify(exactly = 0) { liveAiAgentController.stop(any()) }
        verify(exactly = 0) { offlineUiRoutineEngine.startRoutine(any()) }
        verify(exactly = 0) { loopbackBridgeController.start(any()) }
        verify(exactly = 0) { loopbackBridgeController.stop() }
    }

    @Test
    fun `unknown or blank command is rejected without touching controllers`() = runTest {
        assertEquals(AdbDispatchResult.REJECTED_COMMAND, dispatch(cmd = null))
        assertEquals(AdbDispatchResult.REJECTED_COMMAND, dispatch(cmd = "   "))
        assertEquals(AdbDispatchResult.REJECTED_COMMAND, dispatch(cmd = "shell"))
        assertEquals(AdbDispatchResult.REJECTED_COMMAND, dispatch(cmd = "exec"))

        verify(exactly = 0) { deviceController.controlScenario(any()) }
        verify(exactly = 0) { liveAiAgentController.start(any(), any()) }
        verify(exactly = 0) { liveAiAgentController.stop(any()) }
        verify(exactly = 0) { offlineUiRoutineEngine.startRoutine(any()) }
        verify(exactly = 0) { loopbackBridgeController.start(any()) }
        verify(exactly = 0) { loopbackBridgeController.stop() }
    }

    private suspend fun dispatch(
        action: String? = AdbControlReceiver.ACTION_AGENT_CONTROL,
        cmd: String? = null,
        goal: String? = null,
        maxSteps: Int? = null,
        routineId: String? = null,
        port: Int? = null,
    ): AdbDispatchResult = AdbControlReceiver.dispatchCommand(
        action = action,
        cmd = cmd,
        goal = goal,
        maxSteps = maxSteps,
        routineId = routineId,
        port = port,
        serviceBridge = serviceBridge,
        liveAiAgentController = liveAiAgentController,
        offlineUiRoutineEngine = offlineUiRoutineEngine,
        configStore = configStore,
        loopbackBridgeController = loopbackBridgeController,
    )
}
