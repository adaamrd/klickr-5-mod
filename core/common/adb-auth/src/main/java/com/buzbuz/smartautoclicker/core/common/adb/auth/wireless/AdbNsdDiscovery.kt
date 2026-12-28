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

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log

import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

import dagger.hilt.android.qualifiers.ApplicationContext

import java.net.Inet4Address
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Discovers `_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp` via [NsdManager].
 * Manages a non-reference-counted [WifiManager.MulticastLock] safely and handles API 34+
 * [NsdManager.ServiceInfoCallback] vs serialized legacy `resolveService` fallback.
 */
@Singleton
class AdbNsdDiscovery @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : WirelessNsdDiscoveryGateway {

    private val lock = Any()
    private val nsdManager: NsdManager? = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var multicastLock: WifiManager.MulticastLock? = null
    private val activeDiscoveryListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val api34CallbackStore: Api34CallbackStore? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Api34CallbackStore(context, lock)
        } else {
            null
        }
    private val pendingResolveQueue = ArrayDeque<Pair<NsdServiceInfo, (DiscoveredAdbService) -> Unit>>()
    private var isResolvingLegacy = false
    private var isRunning = false

    override fun start(
        onPairingServiceFound: (DiscoveredAdbService) -> Unit,
        onConnectServiceFound: (DiscoveredAdbService) -> Unit,
        onError: (String) -> Unit,
    ) {
        stop()

        val manager = nsdManager
        if (manager == null) {
            onError("Network service discovery (NsdManager) is unavailable on this device.")
            return
        }

        synchronized(lock) {
            isRunning = true
            acquireMulticastLock()
            startDiscoveryForType(
                manager = manager,
                serviceType = SERVICE_TYPE_PAIRING,
                onResolved = onPairingServiceFound,
                onError = onError,
            )
            startDiscoveryForType(
                manager = manager,
                serviceType = SERVICE_TYPE_CONNECT,
                onResolved = onConnectServiceFound,
                onError = onError,
            )
        }
    }

    override fun stop() {
        val manager = nsdManager
        val listenersToStop: List<NsdManager.DiscoveryListener>

        synchronized(lock) {
            isRunning = false
            listenersToStop = activeDiscoveryListeners.toList()
            activeDiscoveryListeners.clear()
            pendingResolveQueue.clear()
            isResolvingLegacy = false
            releaseMulticastLock()
        }

        if (manager == null) return

        listenersToStop.forEach { listener ->
            try {
                manager.stopServiceDiscovery(listener)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to stop NSD discovery listener.", t)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            api34CallbackStore?.unregisterAll(manager)
        }
    }

    private fun startDiscoveryForType(
        manager: NsdManager,
        serviceType: String,
        onResolved: (DiscoveredAdbService) -> Unit,
        onError: (String) -> Unit,
    ) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                Log.d(TAG, "NSD discovery started for $regType")
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                synchronized(lock) {
                    if (!isRunning) return
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    api34CallbackStore?.register(
                        manager = manager,
                        serviceInfo = serviceInfo,
                        isRunningCheck = { synchronized(lock) { isRunning } },
                        extractEndpoint = { updated -> extractEndpointApi34(updated) },
                        onResolved = onResolved,
                    )
                } else {
                    enqueueLegacyResolve(manager, serviceInfo, onResolved)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    serviceInfo.serviceName?.let { name ->
                        api34CallbackStore?.unregister(manager, name)
                    }
                }
            }

            override fun onDiscoveryStopped(regType: String) {
                Log.d(TAG, "NSD discovery stopped for $regType")
            }

            override fun onStartDiscoveryFailed(regType: String, errorCode: Int) {
                Log.w(TAG, "NSD discovery start failed for $regType (error=$errorCode)")
                if (regType.contains(SERVICE_TYPE_PAIRING)) {
                    onError("Unable to start Wireless Debugging discovery (error $errorCode).")
                }
            }

            override fun onStopDiscoveryFailed(regType: String, errorCode: Int) {
                Log.w(TAG, "NSD discovery stop failed for $regType (error=$errorCode)")
            }
        }

        try {
            manager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
            activeDiscoveryListeners.add(listener)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to invoke discoverServices for $serviceType.", t)
            if (serviceType == SERVICE_TYPE_PAIRING) {
                onError(t.message ?: "Unable to discover Wireless Debugging pairing service.")
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun extractEndpointApi34(serviceInfo: NsdServiceInfo): DiscoveredAdbService? {
        val port = serviceInfo.port
        if (port !in 1..65535) return null
        val address = selectPreferredAddress(serviceInfo.hostAddresses) ?: return null
        val host = sanitizeHostAddress(address) ?: return null
        return DiscoveredAdbService(host = host, port = port)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private class Api34CallbackStore(
        private val context: Context,
        private val lock: Any,
    ) {
        private val callbacks = mutableMapOf<String, NsdManager.ServiceInfoCallback>()

        fun register(
            manager: NsdManager,
            serviceInfo: NsdServiceInfo,
            isRunningCheck: () -> Boolean,
            extractEndpoint: (NsdServiceInfo) -> DiscoveredAdbService?,
            onResolved: (DiscoveredAdbService) -> Unit,
        ) {
            val serviceName = serviceInfo.serviceName ?: return
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    Log.w(TAG, "ServiceInfoCallback registration failed for $serviceName (error=$errorCode)")
                    synchronized(lock) { callbacks.remove(serviceName) }
                }

                override fun onServiceUpdated(updatedInfo: NsdServiceInfo) {
                    val resolved = extractEndpoint(updatedInfo) ?: return
                    onResolved(resolved)
                }

                override fun onServiceLost() {
                    synchronized(lock) { callbacks.remove(serviceName) }
                }

                override fun onServiceInfoCallbackUnregistered() {
                    synchronized(lock) { callbacks.remove(serviceName) }
                }
            }

            val previous = synchronized(lock) {
                if (!isRunningCheck()) return
                callbacks.put(serviceName, callback)
            }
            if (previous != null) {
                unregisterSafe(manager, previous)
            }

            try {
                manager.registerServiceInfoCallback(
                    serviceInfo,
                    ContextCompat.getMainExecutor(context),
                    callback,
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to register ServiceInfoCallback for $serviceName.", t)
                synchronized(lock) {
                    if (callbacks[serviceName] === callback) {
                        callbacks.remove(serviceName)
                    }
                }
            }
        }

        fun unregister(manager: NsdManager, serviceName: String) {
            val callback = synchronized(lock) { callbacks.remove(serviceName) } ?: return
            unregisterSafe(manager, callback)
        }

        fun unregisterAll(manager: NsdManager) {
            val snapshot = synchronized(lock) {
                val list = callbacks.values.toList()
                callbacks.clear()
                list
            }
            snapshot.forEach { callback -> unregisterSafe(manager, callback) }
        }

        private fun unregisterSafe(
            manager: NsdManager,
            callback: NsdManager.ServiceInfoCallback,
        ) {
            try {
                manager.unregisterServiceInfoCallback(callback)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to unregister ServiceInfoCallback.", t)
            }
        }
    }

    private fun enqueueLegacyResolve(
        manager: NsdManager,
        serviceInfo: NsdServiceInfo,
        onResolved: (DiscoveredAdbService) -> Unit,
    ) {
        synchronized(lock) {
            if (!isRunning) return
            pendingResolveQueue.addLast(serviceInfo to onResolved)
            if (isResolvingLegacy) return
            isResolvingLegacy = true
        }
        resolveNextLegacy(manager)
    }

    @Suppress("DEPRECATION")
    private fun resolveNextLegacy(manager: NsdManager) {
        val next = synchronized(lock) {
            if (!isRunning || pendingResolveQueue.isEmpty()) {
                isResolvingLegacy = false
                return
            }
            pendingResolveQueue.removeFirst()
        }

        val (serviceInfo, onResolved) = next
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(failedInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "Legacy resolve failed for ${failedInfo.serviceName} (error=$errorCode)")
                resolveNextLegacy(manager)
            }

            override fun onServiceResolved(resolvedInfo: NsdServiceInfo) {
                val port = resolvedInfo.port
                val host = resolvedInfo.host?.let { sanitizeHostAddress(it) }
                if (port in 1..65535 && host != null) {
                    onResolved(DiscoveredAdbService(host = host, port = port))
                }
                resolveNextLegacy(manager)
            }
        }

        try {
            manager.resolveService(serviceInfo, listener)
        } catch (t: Throwable) {
            Log.w(TAG, "Legacy resolveService threw for ${serviceInfo.serviceName}.", t)
            resolveNextLegacy(manager)
        }
    }

    private fun selectPreferredAddress(addresses: List<InetAddress>): InetAddress? =
        addresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?: addresses.firstOrNull { it is Inet4Address }
            ?: addresses.firstOrNull { !it.isLinkLocalAddress }
            ?: addresses.firstOrNull()

    private fun sanitizeHostAddress(address: InetAddress): String? =
        address.hostAddress?.substringBefore('%')?.takeIf { it.isNotBlank() }

    private fun acquireMulticastLock() {
        try {
            val lockInstance = multicastLock ?: wifiManager
                ?.createMulticastLock(MULTICAST_LOCK_TAG)
                ?.apply { setReferenceCounted(false) }
                ?.also { multicastLock = it }
            if (lockInstance != null && !lockInstance.isHeld) {
                lockInstance.acquire()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to acquire WifiManager MulticastLock.", t)
        }
    }

    private fun releaseMulticastLock() {
        try {
            val lockInstance = multicastLock
            if (lockInstance != null && lockInstance.isHeld) {
                lockInstance.release()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to release WifiManager MulticastLock.", t)
        }
    }

    private companion object {
        const val TAG = "AdbNsdDiscovery"
        const val MULTICAST_LOCK_TAG = "klickr_adb_nsd"
        const val SERVICE_TYPE_PAIRING = "_adb-tls-pairing._tcp"
        const val SERVICE_TYPE_CONNECT = "_adb-tls-connect._tcp"
    }
}
