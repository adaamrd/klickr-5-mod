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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentConfigStore
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.BridgeCommand
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LiveAiAgentController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.LoopbackBridgeController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutineEngine

import dagger.hilt.android.AndroidEntryPoint

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

import java.util.Locale

import javax.inject.Inject

/** Result of evaluating an incoming ADB broadcast command against the strict allowlist. */
internal enum class AdbDispatchResult {
    ACCEPTED,
    REJECTED_ACTION,
    REJECTED_COMMAND,
    REJECTED_MISSING_EXTRA,
    REJECTED_NOT_FOUND,
    REJECTED_UNAVAILABLE,
}

/**
 * `android.permission.DUMP`-protected broadcast receiver allowing strictly allowlisted ADB commands
 * to control Klick'r scenarios, AI agent runs, offline routines, and the optional loopback bridge.
 */
@AndroidEntryPoint
class AdbControlReceiver : BroadcastReceiver() {

    @Inject lateinit var agentServiceBridge: AgentServiceBridge
    @Inject lateinit var liveAiAgentController: LiveAiAgentController
    @Inject lateinit var offlineUiRoutineEngine: OfflineUiRoutineEngine
    @Inject lateinit var agentConfigStore: AgentConfigStore
    @Inject lateinit var loopbackBridgeController: LoopbackBridgeController

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_AGENT_CONTROL) return

        val action = intent.action
        val cmd = intent.getStringExtra(EXTRA_CMD)
        val goal = intent.getStringExtra(EXTRA_GOAL)
        val maxSteps = if (intent.hasExtra(EXTRA_MAX_STEPS)) intent.getIntExtra(EXTRA_MAX_STEPS, -1) else null
        val routineId = intent.getStringExtra(EXTRA_ROUTINE_ID)
        val port = if (intent.hasExtra(EXTRA_PORT)) intent.getIntExtra(EXTRA_PORT, -1) else null

        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                dispatchCommand(
                    action = action,
                    cmd = cmd,
                    goal = goal,
                    maxSteps = maxSteps,
                    routineId = routineId,
                    port = port,
                    serviceBridge = agentServiceBridge,
                    liveAiAgentController = liveAiAgentController,
                    offlineUiRoutineEngine = offlineUiRoutineEngine,
                    configStore = agentConfigStore,
                    loopbackBridgeController = loopbackBridgeController,
                )
            } catch (cancelEx: CancellationException) {
                throw cancelEx
            } catch (_: Throwable) {
                // Reject silently without leaking extras or crashing the receiver process.
            } finally {
                try {
                    pendingResult?.finish()
                } catch (_: Throwable) {
                    // Ignore already-finished pending results.
                }
            }
        }
    }

    internal companion object {
        const val ACTION_AGENT_CONTROL = "com.buzbuz.smartautoclicker.ACTION_AGENT_CONTROL"
        const val EXTRA_CMD = "cmd"
        const val EXTRA_GOAL = "goal"
        const val EXTRA_MAX_STEPS = "max_steps"
        const val EXTRA_ROUTINE_ID = "routine_id"
        const val EXTRA_PORT = "port"

        suspend fun dispatchCommand(
            action: String?,
            cmd: String?,
            goal: String?,
            maxSteps: Int?,
            routineId: String?,
            port: Int?,
            serviceBridge: AgentServiceBridge,
            liveAiAgentController: LiveAiAgentController,
            offlineUiRoutineEngine: OfflineUiRoutineEngine,
            configStore: AgentConfigStore,
            loopbackBridgeController: LoopbackBridgeController,
        ): AdbDispatchResult {
            if (action != ACTION_AGENT_CONTROL) return AdbDispatchResult.REJECTED_ACTION
            val normalizedCmd = cmd?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return when (normalizedCmd) {
                "play" -> dispatchScenarioCommand(serviceBridge, BridgeCommand.PLAY)
                "pause" -> dispatchScenarioCommand(serviceBridge, BridgeCommand.PAUSE)
                "stop" -> dispatchScenarioCommand(serviceBridge, BridgeCommand.STOP)
                "agent_stop" -> {
                    liveAiAgentController.stop("Stopped via ADB")
                    offlineUiRoutineEngine.stop("Stopped via ADB")
                    AdbDispatchResult.ACCEPTED
                }
                "agent_run" -> {
                    val trimmedGoal = goal?.trim().orEmpty()
                    if (trimmedGoal.isEmpty()) return AdbDispatchResult.REJECTED_MISSING_EXTRA
                    val clampedMaxSteps = maxSteps?.coerceIn(
                        AiAgentDefaults.MIN_MAX_STEPS,
                        AiAgentDefaults.MAX_MAX_STEPS,
                    )
                    if (liveAiAgentController.start(trimmedGoal, clampedMaxSteps)) {
                        AdbDispatchResult.ACCEPTED
                    } else {
                        AdbDispatchResult.REJECTED_UNAVAILABLE
                    }
                }
                "routine_run" -> {
                    val trimmedId = routineId?.trim().orEmpty()
                    if (trimmedId.isEmpty()) return AdbDispatchResult.REJECTED_MISSING_EXTRA
                    val routine = configStore.getConfig().routines.firstOrNull { it.id == trimmedId }
                        ?: return AdbDispatchResult.REJECTED_NOT_FOUND
                    offlineUiRoutineEngine.startRoutine(routine)
                    AdbDispatchResult.ACCEPTED
                }
                "bridge_start" -> {
                    val targetPort = port ?: configStore.getConfig().bridgePort
                    if (loopbackBridgeController.start(targetPort).isSuccess) {
                        AdbDispatchResult.ACCEPTED
                    } else {
                        AdbDispatchResult.REJECTED_UNAVAILABLE
                    }
                }
                "bridge_stop" -> {
                    loopbackBridgeController.stop()
                    AdbDispatchResult.ACCEPTED
                }
                else -> AdbDispatchResult.REJECTED_COMMAND
            }
        }

        private fun dispatchScenarioCommand(
            serviceBridge: AgentServiceBridge,
            command: BridgeCommand,
        ): AdbDispatchResult {
            val controller = serviceBridge.getController() ?: return AdbDispatchResult.REJECTED_UNAVAILABLE
            return if (controller.controlScenario(command)) {
                AdbDispatchResult.ACCEPTED
            } else {
                AdbDispatchResult.REJECTED_UNAVAILABLE
            }
        }
    }
}
