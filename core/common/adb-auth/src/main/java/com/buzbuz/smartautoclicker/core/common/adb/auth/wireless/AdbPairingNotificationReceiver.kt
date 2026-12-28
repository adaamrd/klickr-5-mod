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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

import androidx.core.app.RemoteInput

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter

import dagger.hilt.android.AndroidEntryPoint

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

import javax.inject.Inject

/**
 * Handles `RemoteInput` pairing-code replies and cancel actions from the Wireless Debugging
 * notification. Always executes network pairing on [Dispatchers.IO] behind [goAsync].
 */
@AndroidEntryPoint
class AdbPairingNotificationReceiver : BroadcastReceiver() {

    @Inject
    lateinit var wirelessGranter: WirelessAdbPrivilegeGranter

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val notificationHelper = AdbPairingNotificationHelper(context.applicationContext)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        handleIntentAsync(
            intent = intent,
            granter = wirelessGranter,
            notificationGateway = notificationHelper,
            pendingResult = pendingResult,
            scope = scope,
        )
    }

    internal companion object {
        private const val TAG = "AdbPairingReceiver"

        fun handleIntentAsync(
            intent: Intent,
            granter: WirelessAdbPrivilegeGranter,
            notificationGateway: WirelessNotificationGateway,
            pendingResult: PendingResult?,
            scope: CoroutineScope,
        ): Job = scope.launch {
            try {
                when (intent.action) {
                    AdbPairingNotificationHelper.ACTION_SUBMIT_PAIR_CODE -> {
                        val rawCode = RemoteInput.getResultsFromIntent(intent)
                            ?.getCharSequence(AdbPairingNotificationHelper.KEY_ADB_PAIR_CODE)
                            ?.toString()
                            .orEmpty()
                        val portExtra = intent.getIntExtra(
                            AdbPairingNotificationHelper.EXTRA_PAIRING_PORT,
                            -1,
                        )
                        val portOverride = portExtra.takeIf { it in 1..65535 }

                        val result = granter.pairAndGrant(rawCode, portOverride)
                        notificationGateway.showResult(result)
                    }

                    AdbPairingNotificationHelper.ACTION_CANCEL_PAIRING -> {
                        granter.stopPairingFlow()
                        notificationGateway.cancel()
                    }

                    else -> {
                        Log.w(TAG, "Ignoring unexpected action: ${intent.action}")
                    }
                }
            } catch (cancelEx: CancellationException) {
                throw cancelEx
            } catch (t: Throwable) {
                Log.e(TAG, "Unhandled error while processing ADB pairing notification action.", t)
                notificationGateway.showResult(
                    PrivilegeGrantResult.Failed(
                        message = t.message ?: "Wireless Debugging pairing failed unexpectedly.",
                    ),
                )
            } finally {
                try {
                    pendingResult?.finish()
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to finish PendingResult.", t)
                }
            }
        }
    }
}
