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
package com.buzbuz.smartautoclicker.core.processing.data.processor.reliability

import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log

import com.buzbuz.smartautoclicker.core.common.actions.model.ActionNotificationRequest
import com.buzbuz.smartautoclicker.core.processing.domain.model.LastRunSummary
import com.buzbuz.smartautoclicker.core.processing.domain.model.StopReason
import com.buzbuz.smartautoclicker.core.processing.domain.model.formatRunDuration
import com.buzbuz.smartautoclicker.core.processing.domain.model.formatSummaryCounterValue

/**
 * Monitors internet connectivity during a detection session so online games (e.g. eFootball)
 * auto-stop cleanly when the network drops instead of getting stuck or losing track of counts.
 *
 * Offline-safe: if the device is already offline when [start] is called, monitoring stays inactive
 * so offline scenarios are never interrupted.
 */
internal interface SessionNetworkMonitor {
    /** Begins observing connectivity for a new session using [context] and [nowMs] uptime clock. */
    fun start(context: Context, nowMs: Long)

    /**
     * Evaluates whether a sustained disconnect has exceeded [graceMs].
     * Returns `true` at most once per session once the disconnect grace window elapses.
     */
    fun shouldAutoStopForDisconnect(nowMs: Long, graceMs: Long = DEFAULT_DISCONNECT_GRACE_MS): Boolean

    /** Stops observing connectivity and releases any registered system callbacks. */
    fun stop()

    companion object {
        /** Grace period before auto-stopping on disconnect to ignore momentary Wi-Fi/cell blips. */
        const val DEFAULT_DISCONNECT_GRACE_MS: Long = 5_000L
    }
}

/** Pure state machine tracking disconnect grace window, shared by production and unit tests. */
internal class NetworkDisconnectTracker {
    private var activeForOnlineSession: Boolean = false
    private var disconnectedSinceMs: Long? = null
    private var tripped: Boolean = false

    val isMonitoring: Boolean
        get() = activeForOnlineSession

    fun onSessionStarted(isOnlineAtStart: Boolean) {
        activeForOnlineSession = isOnlineAtStart
        disconnectedSinceMs = null
        tripped = false
    }

    fun onConnectivityChanged(isOnline: Boolean, nowMs: Long) {
        if (!activeForOnlineSession) return
        if (isOnline) {
            disconnectedSinceMs = null
        } else if (disconnectedSinceMs == null) {
            disconnectedSinceMs = nowMs
        }
    }

    fun evaluate(nowMs: Long, graceMs: Long = SessionNetworkMonitor.DEFAULT_DISCONNECT_GRACE_MS): Boolean {
        if (!activeForOnlineSession || tripped) return false
        val since = disconnectedSinceMs ?: return false
        if (nowMs < since) {
            disconnectedSinceMs = nowMs
            return false
        }
        if (nowMs - since >= graceMs.coerceAtLeast(0L)) {
            tripped = true
            return true
        }
        return false
    }

    fun reset() {
        activeForOnlineSession = false
        disconnectedSinceMs = null
        tripped = false
    }
}

/** Android [ConnectivityManager]-backed implementation of [SessionNetworkMonitor]. */
internal class AndroidNetworkDisconnectMonitor(
    private val uptimeMillis: () -> Long,
) : SessionNetworkMonitor {

    private val lock = Any()
    private val tracker = NetworkDisconnectTracker()

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun start(context: Context, nowMs: Long) {
        stop()

        val cm = runCatching {
            context.applicationContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        }.getOrNull() ?: return

        val onlineAtStart = runCatching { hasActiveInternet(cm) }.getOrDefault(false)
        synchronized(lock) {
            tracker.onSessionStarted(onlineAtStart)
        }
        if (!onlineAtStart) {
            Log.d(TAG, "Session started offline; network disconnect auto-stop disabled for this run")
            return
        }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                updateConnectivity(cm)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                updateConnectivity(cm)
            }

            override fun onLost(network: Network) {
                updateConnectivity(cm)
            }

            override fun onUnavailable() {
                synchronized(lock) {
                    tracker.onConnectivityChanged(isOnline = false, nowMs = uptimeMillis())
                }
            }
        }

        val registered = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(callback)
            } else {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(request, callback)
            }
            true
        }.getOrElse { ex ->
            Log.w(TAG, "Could not register network callback (missing permission or OEM limit)", ex)
            false
        }

        if (registered) {
            synchronized(lock) {
                connectivityManager = cm
                networkCallback = callback
            }
        } else {
            synchronized(lock) {
                tracker.reset()
            }
        }
    }

    override fun shouldAutoStopForDisconnect(nowMs: Long, graceMs: Long): Boolean {
        val cm = synchronized(lock) { connectivityManager }
        if (cm != null) {
            updateConnectivity(cm, nowMs)
        }
        return synchronized(lock) { tracker.evaluate(nowMs, graceMs) }
    }

    override fun stop() {
        val cm: ConnectivityManager?
        val cb: ConnectivityManager.NetworkCallback?
        synchronized(lock) {
            cm = connectivityManager
            cb = networkCallback
            connectivityManager = null
            networkCallback = null
            tracker.reset()
        }
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
    }

    private fun updateConnectivity(cm: ConnectivityManager, nowMs: Long = uptimeMillis()) {
        val isOnline = runCatching { hasActiveInternet(cm) }.getOrDefault(true)
        synchronized(lock) {
            tracker.onConnectivityChanged(isOnline = isOnline, nowMs = nowMs)
        }
    }

    private fun hasActiveInternet(cm: ConnectivityManager): Boolean {
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } else {
            true
        }
    }

    companion object {
        internal const val ALERT_EVENT_ID: Long = -10_000L
        internal const val SUMMARY_NOTIFICATION_ACTION_ID: Long = -10_003L

        fun buildRunSummaryNotificationRequest(summary: LastRunSummary): ActionNotificationRequest {
            val title = when (summary.stopReason) {
                StopReason.COMPLETED -> "Completed: ${summary.scenarioName}"
                StopReason.NETWORK_LOST -> "Stopped (Network lost): ${summary.scenarioName}"
                StopReason.FREEZE_WATCHDOG -> "Paused (Screen frozen): ${summary.scenarioName}"
                StopReason.SAFETY_GUARD -> "Stopped (Safety cap): ${summary.scenarioName}"
                StopReason.PROJECTION_LOST -> "Stopped (Capture lost): ${summary.scenarioName}"
                StopReason.ERROR -> "Stopped (Error): ${summary.scenarioName}"
                StopReason.USER_STOPPED -> "Stopped: ${summary.scenarioName}"
            }

            val countersText = if (summary.counters.isEmpty()) {
                "No counters"
            } else {
                summary.counters.entries.joinToString(separator = ", ") { (name, value) ->
                    "${name.trim()}: ${formatSummaryCounterValue(value)}"
                }
            }
            val durationText = formatRunDuration(summary.durationMs)
            val importance = if (summary.isAlert || summary.stopReason == StopReason.COMPLETED) {
                NotificationManager.IMPORTANCE_HIGH
            } else {
                NotificationManager.IMPORTANCE_DEFAULT
            }

            return ActionNotificationRequest(
                actionId = SUMMARY_NOTIFICATION_ACTION_ID,
                eventId = ALERT_EVENT_ID,
                title = title,
                message = "$countersText • $durationText",
                groupName = "Klick'r Run Summary",
                importance = importance,
            )
        }
    }
}

private const val TAG = "NetworkDisconnectMonitor"
