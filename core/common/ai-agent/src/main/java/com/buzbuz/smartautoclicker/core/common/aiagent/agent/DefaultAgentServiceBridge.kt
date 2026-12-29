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

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentDeviceController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentServiceBridge

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/** Holds the active [AgentDeviceController] attached for the lifetime of `SmartAutoClickerService`. */
@Singleton
class DefaultAgentServiceBridge @Inject constructor() : AgentServiceBridge {

    private val controllerRef = AtomicReference<AgentDeviceController?>(null)
    private val _isAttached = MutableStateFlow(false)
    override val isAttached: StateFlow<Boolean> = _isAttached.asStateFlow()

    override fun attach(controller: AgentDeviceController) {
        controllerRef.set(controller)
        _isAttached.value = true
    }

    override fun detach() {
        controllerRef.set(null)
        _isAttached.value = false
    }

    override fun getController(): AgentDeviceController? = controllerRef.get()
}
