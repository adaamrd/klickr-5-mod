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
package com.buzbuz.smartautoclicker.core.common.adb.auth.wireless

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Default [WirelessAdbPrivilegeGranter] orchestrating notification checks, mDNS discovery,
 * pairing code validation, TLS ADB pairing/connection, grant execution, and HyperOS guidance.
 */
@Singleton
class WirelessAdbPrivilegeGranterImpl private constructor(
    private val adbGateway: WirelessAdbGateway,
    private val nsdDiscovery: WirelessNsdDiscoveryGateway,
    private val notificationGateway: WirelessNotificationGateway,
    private val settingsGateway: WirelessSettingsGateway,
    private val ioDispatcher: CoroutineDispatcher,
) : WirelessAdbPrivilegeGranter {

    @Inject
    constructor(
        adbGateway: WirelessAdbGateway,
        nsdDiscovery: WirelessNsdDiscoveryGateway,
        notificationGateway: WirelessNotificationGateway,
        settingsGateway: WirelessSettingsGateway,
    ) : this(
        adbGateway = adbGateway,
        nsdDiscovery = nsdDiscovery,
        notificationGateway = notificationGateway,
        settingsGateway = settingsGateway,
        ioDispatcher = Dispatchers.IO,
    )

    internal constructor(
        adbGateway: WirelessAdbGateway,
        nsdDiscovery: WirelessNsdDiscoveryGateway,
        notificationGateway: WirelessNotificationGateway,
        settingsGateway: WirelessSettingsGateway,
        testIoDispatcher: CoroutineDispatcher,
        marker: Unit = Unit,
    ) : this(
        adbGateway = adbGateway,
        nsdDiscovery = nsdDiscovery,
        notificationGateway = notificationGateway,
        settingsGateway = settingsGateway,
        ioDispatcher = testIoDispatcher,
    )

    private val _state = MutableStateFlow<WirelessPairingState>(WirelessPairingState.Idle)
    override val state: StateFlow<WirelessPairingState> = _state.asStateFlow()

    private val operationMutex = Mutex()
    private val endpointLock = Any()

    private var discoveredPairingService: DiscoveredAdbService? = null
    private var discoveredConnectService: DiscoveredAdbService? = null

    override fun startPairingFlow() {
        if (!notificationGateway.canPostNotifications()) {
            nsdDiscovery.stop()
            _state.value = WirelessPairingState.NeedsNotificationPermission
            return
        }

        notificationGateway.ensureChannel()
        if (!notificationGateway.showDiscovering()) {
            nsdDiscovery.stop()
            _state.value = WirelessPairingState.NeedsNotificationPermission
            return
        }

        synchronized(endpointLock) {
            discoveredPairingService = null
        }
        _state.value = WirelessPairingState.Discovering

        nsdDiscovery.start(
            onPairingServiceFound = { service -> onPairingServiceDiscovered(service) },
            onConnectServiceFound = { service ->
                synchronized(endpointLock) {
                    discoveredConnectService = service
                }
            },
            onError = { message ->
                nsdDiscovery.stop()
                val failure = PrivilegeGrantResult.Failed(message = message)
                _state.value = WirelessPairingState.Failed(
                    result = failure,
                    message = message,
                )
            },
        )
    }

    override fun stopPairingFlow() {
        nsdDiscovery.stop()
        notificationGateway.cancel()
        synchronized(endpointLock) {
            discoveredPairingService = null
        }
        _state.value = WirelessPairingState.Idle
    }

    override suspend fun pairAndGrant(
        pairCode: String,
        pairingPortOverride: Int?,
    ): PrivilegeGrantResult = operationMutex.withLock {
        val normalizedCode = AdbGrantCommands.normalizePairCode(pairCode)
        if (normalizedCode == null) {
            val result = PrivilegeGrantResult.Failed(
                message = "Invalid pairing code. Enter the 6-digit code shown in Wireless Debugging.",
            )
            emitFailure(result)
            return@withLock result
        }

        val pairingEndpoint = synchronized(endpointLock) { discoveredPairingService }
        val host = pairingEndpoint?.host ?: LOOPBACK_HOST
        val port = pairingPortOverride?.takeIf { it in 1..65535 } ?: pairingEndpoint?.port
        if (port == null) {
            val result = PrivilegeGrantResult.Failed(
                message = "Pairing port not found yet. Keep the pairing dialog open and retry.",
            )
            emitFailure(result)
            return@withLock result
        }

        _state.value = WirelessPairingState.Pairing(host = host, port = port)

        val paired = try {
            withContext(ioDispatcher) {
                adbGateway.pair(host, port, normalizedCode)
            }
        } catch (cancelEx: CancellationException) {
            throw cancelEx
        } catch (t: Throwable) {
            val result = classifyThrowable(t, "Wireless Debugging pairing failed.")
            emitFailure(result)
            return@withLock result
        }

        if (!paired) {
            val result = PrivilegeGrantResult.Failed(
                message = "Wireless Debugging pairing failed. Verify the 6-digit code and port.",
            )
            emitFailure(result)
            return@withLock result
        }

        return@withLock connectAndGrantLocked()
    }

    override suspend fun grantWithPairedConnection(): PrivilegeGrantResult =
        operationMutex.withLock {
            connectAndGrantLocked()
        }

    override fun openWirelessDebuggingSettings(): Boolean =
        settingsGateway.openWirelessDebuggingSettings()

    override fun openNotificationSettings(): Boolean =
        settingsGateway.openNotificationSettings()

    override fun resetState() {
        _state.value = WirelessPairingState.Idle
    }

    private fun onPairingServiceDiscovered(service: DiscoveredAdbService) {
        val isDuplicate = synchronized(endpointLock) {
            val same = discoveredPairingService == service &&
                _state.value is WirelessPairingState.AwaitingPairCode
            discoveredPairingService = service
            same
        }
        if (isDuplicate) return

        val posted = notificationGateway.showPairCodePrompt(service.host, service.port)
        if (!posted) {
            nsdDiscovery.stop()
            _state.value = WirelessPairingState.NeedsNotificationPermission
            return
        }

        _state.value = WirelessPairingState.AwaitingPairCode(
            host = service.host,
            port = service.port,
        )
    }

    private suspend fun connectAndGrantLocked(): PrivilegeGrantResult {
        val connectEndpoint = synchronized(endpointLock) { discoveredConnectService }
        _state.value = WirelessPairingState.Connecting(
            host = connectEndpoint?.host,
            port = connectEndpoint?.port,
        )

        return try {
            val connected = withContext(ioDispatcher) {
                adbGateway.connect(connectEndpoint?.host, connectEndpoint?.port)
            }
            if (!connected) {
                val result = PrivilegeGrantResult.Failed(
                    message = "Unable to connect to Wireless Debugging. Ensure Wireless Debugging is enabled.",
                )
                emitFailure(result)
                return result
            }

            _state.value = WirelessPairingState.Granting
            val grantResult = withContext(ioDispatcher) {
                adbGateway.executeGrantCommands(settingsGateway.packageName)
            }

            when (grantResult) {
                is PrivilegeGrantResult.Success -> {
                    nsdDiscovery.stop()
                    notificationGateway.cancel()
                    synchronized(endpointLock) {
                        discoveredPairingService = null
                    }
                    _state.value = WirelessPairingState.Succeeded(grantResult)
                }

                is PrivilegeGrantResult.HyperOsSecurityBlocked,
                is PrivilegeGrantResult.Failed,
                PrivilegeGrantResult.NotificationPermissionDenied,
                PrivilegeGrantResult.ShizukuNotInstalled,
                PrivilegeGrantResult.ShizukuNotRunning,
                PrivilegeGrantResult.ShizukuPermissionDenied -> {
                    emitFailure(grantResult)
                }
            }

            grantResult
        } catch (cancelEx: CancellationException) {
            throw cancelEx
        } catch (t: Throwable) {
            val result = classifyThrowable(t, "Wireless Debugging connection failed.")
            emitFailure(result)
            result
        } finally {
            try {
                withContext(NonCancellable + ioDispatcher) {
                    adbGateway.disconnect()
                }
            } catch (_: Throwable) {
                // Ignore disconnect errors during cleanup.
            }
        }
    }

    private fun emitFailure(result: PrivilegeGrantResult) {
        val (message, guidance) = when (result) {
            is PrivilegeGrantResult.HyperOsSecurityBlocked -> result.guidance to result.guidance
            is PrivilegeGrantResult.Failed -> result.message to null
            PrivilegeGrantResult.NotificationPermissionDenied ->
                "Notification permission is required to display the pairing code prompt." to null
            PrivilegeGrantResult.ShizukuNotInstalled,
            PrivilegeGrantResult.ShizukuNotRunning,
            PrivilegeGrantResult.ShizukuPermissionDenied ->
                "Wireless Debugging privilege grant failed." to null
            is PrivilegeGrantResult.Success -> return
        }

        _state.value = WirelessPairingState.Failed(
            result = result,
            message = message,
            hyperOsGuidance = guidance,
        )
    }

    private fun classifyThrowable(throwable: Throwable, fallbackMessage: String): PrivilegeGrantResult {
        val message = throwable.message?.takeIf { it.isNotBlank() } ?: fallbackMessage
        return if (AdbGrantCommands.isHyperOsSecurityBlock(message)) {
            PrivilegeGrantResult.HyperOsSecurityBlocked(
                guidance = AdbGrantCommands.HYPER_OS_SECURITY_GUIDANCE,
                stderr = message,
            )
        } else {
            PrivilegeGrantResult.Failed(message = message)
        }
    }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
    }
}
