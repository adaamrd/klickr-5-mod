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
package com.buzbuz.smartautoclicker.core.common.adb.auth.domain

/** State machine for built-in Android Wireless Debugging pairing, connection, and privilege grant. */
sealed interface WirelessPairingState {

    data object Idle : WirelessPairingState

    data object NeedsNotificationPermission : WirelessPairingState

    data object Discovering : WirelessPairingState

    data class AwaitingPairCode(
        val host: String,
        val port: Int,
    ) : WirelessPairingState

    data class Pairing(
        val host: String,
        val port: Int,
    ) : WirelessPairingState

    data class Connecting(
        val host: String? = null,
        val port: Int? = null,
    ) : WirelessPairingState

    data object Granting : WirelessPairingState

    data class Succeeded(
        val result: PrivilegeGrantResult.Success,
    ) : WirelessPairingState

    data class Failed(
        val result: PrivilegeGrantResult,
        val message: String,
        val hyperOsGuidance: String? = null,
    ) : WirelessPairingState
}
