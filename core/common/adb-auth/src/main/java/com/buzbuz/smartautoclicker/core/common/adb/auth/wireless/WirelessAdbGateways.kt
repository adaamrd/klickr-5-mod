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
import android.content.Intent
import android.provider.Settings

import androidx.core.net.toUri

import com.buzbuz.smartautoclicker.core.base.extensions.safeStartActivity
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult

import dagger.hilt.android.qualifiers.ApplicationContext

import javax.inject.Inject
import javax.inject.Singleton

/** Resolved mDNS endpoint advertised by Android Wireless Debugging. */
data class DiscoveredAdbService(
    val host: String,
    val port: Int,
)

/** Abstraction over `libadb-android` pairing, connection, and grant command execution. */
interface WirelessAdbGateway {
    fun pair(host: String, port: Int, pairingCode: String): Boolean
    fun connect(host: String?, port: Int?): Boolean
    fun executeGrantCommands(packageName: String): PrivilegeGrantResult
    fun disconnect()
}

/** Abstraction over mDNS discovery of `_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp`. */
interface WirelessNsdDiscoveryGateway {
    fun start(
        onPairingServiceFound: (DiscoveredAdbService) -> Unit,
        onConnectServiceFound: (DiscoveredAdbService) -> Unit,
        onError: (String) -> Unit,
    )

    fun stop()
}

/** Abstraction over pairing notification channel, permission check, prompt, and result updates. */
interface WirelessNotificationGateway {
    fun canPostNotifications(): Boolean
    fun ensureChannel()
    fun showDiscovering(): Boolean
    fun showPairCodePrompt(host: String, port: Int): Boolean
    fun showResult(result: PrivilegeGrantResult): Boolean
    fun cancel()
}

/** Abstraction over package-aware Android settings intents. */
interface WirelessSettingsGateway {
    val packageName: String
    fun openWirelessDebuggingSettings(): Boolean
    fun openNotificationSettings(): Boolean
}

@Singleton
class AndroidWirelessSettingsGateway @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : WirelessSettingsGateway {

    override val packageName: String
        get() = context.packageName

    override fun openWirelessDebuggingSettings(): Boolean {
        val targetedIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(EXTRA_SETTINGS_FRAGMENT_ARGS_KEY, WIRELESS_DEBUGGING_FRAGMENT_KEY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context.safeStartActivity(targetedIntent)) return true

        val devOptionsIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context.safeStartActivity(devOptionsIntent)) return true

        val settingsFallback = Intent(Settings.ACTION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return context.safeStartActivity(settingsFallback)
    }

    override fun openNotificationSettings(): Boolean {
        val notificationSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (context.safeStartActivity(notificationSettings)) return true

        val appDetailsFallback = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            "package:${context.packageName}".toUri(),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return context.safeStartActivity(appDetailsFallback)
    }

    private companion object {
        const val EXTRA_SETTINGS_FRAGMENT_ARGS_KEY = ":settings:fragment_args_key"
        const val WIRELESS_DEBUGGING_FRAGMENT_KEY = "toggle_adb_wireless"
    }
}
