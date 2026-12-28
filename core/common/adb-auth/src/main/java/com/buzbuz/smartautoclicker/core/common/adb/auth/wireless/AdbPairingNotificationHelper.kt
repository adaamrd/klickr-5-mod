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

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log

import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat

import com.buzbuz.smartautoclicker.core.common.adb.auth.R
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult

import dagger.hilt.android.qualifiers.ApplicationContext

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the dedicated Wireless Debugging pairing notification channel, Android 13–16
 * notification permission guards, explicit `FLAG_MUTABLE` [RemoteInput] action, and result updates.
 */
@Singleton
class AdbPairingNotificationHelper @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : WirelessNotificationGateway {

    private val notificationManager: NotificationManagerCompat =
        NotificationManagerCompat.from(context)

    override fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return try {
            notificationManager.areNotificationsEnabled()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to query notification enabled state.", t)
            false
        }
    }

    override fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.adb_pairing_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.adb_pairing_channel_description)
        }
        notificationManager.createNotificationChannel(channel)
    }

    override fun showDiscovering(): Boolean {
        val notification = buildDiscoveringNotification()
        return notifySafely(notification)
    }

    override fun showPairCodePrompt(host: String, port: Int): Boolean {
        val notification = buildPairingPromptNotification(host, port)
        return notifySafely(notification)
    }

    override fun showResult(result: PrivilegeGrantResult): Boolean {
        val notification = buildResultNotification(result)
        return notifySafely(notification)
    }

    override fun cancel() {
        try {
            notificationManager.cancel(NOTIFICATION_ID_PAIRING)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to cancel pairing notification.", t)
        }
    }

    internal fun buildDiscoveringNotification(): Notification {
        ensureChannel()
        val cancelPendingIntent = createCancelPendingIntent()
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(context.getString(R.string.adb_pairing_notification_title))
            .setContentText(context.getString(R.string.adb_pairing_discovering_text))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(context.getString(R.string.adb_pairing_discovering_text)),
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                0,
                context.getString(R.string.adb_pairing_action_cancel),
                cancelPendingIntent,
            )
            .build()
    }

    internal fun buildPairingPromptNotification(host: String, port: Int): Notification {
        ensureChannel()
        val body = context.getString(R.string.adb_pairing_prompt_text, host, port)
        val remoteInput = RemoteInput.Builder(KEY_ADB_PAIR_CODE)
            .setLabel(context.getString(R.string.adb_pairing_reply_hint))
            .build()

        val replyIntent = Intent(context, AdbPairingNotificationReceiver::class.java).apply {
            action = ACTION_SUBMIT_PAIR_CODE
            putExtra(EXTRA_PAIRING_HOST, host)
            putExtra(EXTRA_PAIRING_PORT, port)
        }
        val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_SUBMIT_CODE,
            replyIntent,
            replyFlags,
        )

        val replyAction = NotificationCompat.Action.Builder(
            0,
            context.getString(R.string.adb_pairing_action_reply),
            replyPendingIntent,
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .build()

        val cancelPendingIntent = createCancelPendingIntent()

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(context.getString(R.string.adb_pairing_notification_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setOngoing(true)
            .setAutoCancel(false)
            .addAction(replyAction)
            .addAction(
                0,
                context.getString(R.string.adb_pairing_action_cancel),
                cancelPendingIntent,
            )
            .build()
    }

    internal fun buildResultNotification(result: PrivilegeGrantResult): Notification {
        ensureChannel()
        val (title, body) = when (result) {
            is PrivilegeGrantResult.Success -> {
                context.getString(R.string.adb_pairing_result_success_title) to
                    context.getString(R.string.adb_pairing_result_success_text)
            }
            is PrivilegeGrantResult.HyperOsSecurityBlocked -> {
                context.getString(R.string.adb_pairing_result_hyperos_title) to result.guidance
            }
            PrivilegeGrantResult.NotificationPermissionDenied -> {
                context.getString(R.string.adb_pairing_result_failed_title) to
                    context.getString(R.string.adb_pairing_result_notification_denied_text)
            }
            is PrivilegeGrantResult.Failed -> {
                context.getString(R.string.adb_pairing_result_failed_title) to result.message
            }
            PrivilegeGrantResult.ShizukuNotInstalled,
            PrivilegeGrantResult.ShizukuNotRunning,
            PrivilegeGrantResult.ShizukuPermissionDenied -> {
                context.getString(R.string.adb_pairing_result_failed_title) to
                    "Wireless Debugging grant did not complete."
            }
        }

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
    }

    private fun createCancelPendingIntent(): PendingIntent {
        val cancelIntent = Intent(context, AdbPairingNotificationReceiver::class.java).apply {
            action = ACTION_CANCEL_PAIRING
        }
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_CANCEL,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    @SuppressLint("MissingPermission")
    private fun notifySafely(notification: Notification): Boolean {
        if (!canPostNotifications()) return false
        return try {
            notificationManager.notify(NOTIFICATION_ID_PAIRING, notification)
            true
        } catch (secEx: SecurityException) {
            Log.w(TAG, "POST_NOTIFICATIONS denied when posting pairing notification.", secEx)
            false
        } catch (t: Throwable) {
            Log.w(TAG, "Unexpected error posting pairing notification.", t)
            false
        }
    }

    companion object {
        private const val TAG = "AdbPairingNotif"
        const val CHANNEL_ID = "klickr_adb_pairing"
        const val NOTIFICATION_ID_PAIRING = 2001
        const val KEY_ADB_PAIR_CODE = "key_adb_pair_code"
        const val ACTION_SUBMIT_PAIR_CODE =
            "com.buzbuz.smartautoclicker.adb.action.SUBMIT_PAIR_CODE"
        const val ACTION_CANCEL_PAIRING =
            "com.buzbuz.smartautoclicker.adb.action.CANCEL_PAIRING"
        const val EXTRA_PAIRING_HOST = "extra_pairing_host"
        const val EXTRA_PAIRING_PORT = "extra_pairing_port"

        private const val REQUEST_CODE_SUBMIT_CODE = 20011
        private const val REQUEST_CODE_CANCEL = 20012
    }
}
