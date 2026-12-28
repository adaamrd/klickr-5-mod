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
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle

import androidx.core.app.RemoteInput
import androidx.test.core.app.ApplicationProvider

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessAdbPrivilegeGranter

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class AdbPairingNotificationReceiverTest {

    private lateinit var context: Application
    private lateinit var notificationHelper: AdbPairingNotificationHelper

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationHelper = AdbPairingNotificationHelper(context)
    }

    @Test
    fun buildPairingPromptNotification_usesExplicitIntentAndFlagMutableRemoteInput() {
        val notification = notificationHelper.buildPairingPromptNotification("192.168.1.50", 40123)
        val channelManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = requireNotNull(
            channelManager.getNotificationChannel(AdbPairingNotificationHelper.CHANNEL_ID),
        )
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)

        val actions = requireNotNull(notification.actions)
        val replyAction = actions[0]
        val remoteInputs = requireNotNull(replyAction.remoteInputs)
        assertEquals(AdbPairingNotificationHelper.KEY_ADB_PAIR_CODE, remoteInputs[0].resultKey)

        val shadowPendingIntent = shadowOf(requireNotNull(replyAction.actionIntent))
        assertTrue(shadowPendingIntent.isBroadcastIntent)
        assertTrue((shadowPendingIntent.flags and PendingIntent.FLAG_MUTABLE) != 0)
        assertTrue((shadowPendingIntent.flags and PendingIntent.FLAG_UPDATE_CURRENT) != 0)

        val intent = shadowPendingIntent.savedIntent
        assertEquals(
            AdbPairingNotificationReceiver::class.java.name,
            intent.component?.className,
        )
        assertEquals(AdbPairingNotificationHelper.ACTION_SUBMIT_PAIR_CODE, intent.action)
        assertEquals("192.168.1.50", intent.getStringExtra(AdbPairingNotificationHelper.EXTRA_PAIRING_HOST))
        assertEquals(40123, intent.getIntExtra(AdbPairingNotificationHelper.EXTRA_PAIRING_PORT, -1))

        val cancelAction = actions[1]
        val cancelShadow = shadowOf(requireNotNull(cancelAction.actionIntent))
        assertTrue((cancelShadow.flags and PendingIntent.FLAG_IMMUTABLE) != 0)
        assertEquals(
            AdbPairingNotificationHelper.ACTION_CANCEL_PAIRING,
            cancelShadow.savedIntent.action,
        )
    }

    @Test
    fun canPostNotifications_deniedOnApi33Plus_returnsFalse() {
        shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertFalse(notificationHelper.canPostNotifications())
        assertFalse(notificationHelper.showPairCodePrompt("127.0.0.1", 40000))
    }

    @Test
    fun handleIntentAsync_submitPairCode_callsPairAndGrantShowsResultAndFinishesPendingResult() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = TestScope(dispatcher)
            val granter = mockk<WirelessAdbPrivilegeGranter>()
            val notifications = mockk<WirelessNotificationGateway>(relaxed = true)
            val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
            val success = PrivilegeGrantResult.Success(exitCode = 0)
            coEvery { granter.pairAndGrant("123456", 41234) } returns success

            val intent = Intent(context, AdbPairingNotificationReceiver::class.java).apply {
                action = AdbPairingNotificationHelper.ACTION_SUBMIT_PAIR_CODE
                putExtra(AdbPairingNotificationHelper.EXTRA_PAIRING_PORT, 41234)
            }
            val remoteInput = androidx.core.app.RemoteInput.Builder(
                AdbPairingNotificationHelper.KEY_ADB_PAIR_CODE,
            ).build()
            RemoteInput.addResultsToIntent(
                arrayOf(remoteInput),
                intent,
                Bundle().apply { putCharSequence(AdbPairingNotificationHelper.KEY_ADB_PAIR_CODE, "123456") },
            )

            AdbPairingNotificationReceiver.handleIntentAsync(
                intent = intent,
                granter = granter,
                notificationGateway = notifications,
                pendingResult = pendingResult,
                scope = scope,
            )
            scope.advanceUntilIdle()

            coVerify(exactly = 1) { granter.pairAndGrant("123456", 41234) }
            verify(exactly = 1) { notifications.showResult(success) }
            verify(exactly = 1) { pendingResult.finish() }
        }

    @Test
    fun handleIntentAsync_pairAndGrantThrows_stillFinishesPendingResultAndPostsFailure() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = TestScope(dispatcher)
            val granter = mockk<WirelessAdbPrivilegeGranter>()
            val notifications = mockk<WirelessNotificationGateway>(relaxed = true)
            val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
            coEvery { granter.pairAndGrant("123456", null) } throws RuntimeException("boom")

            val intent = Intent(context, AdbPairingNotificationReceiver::class.java).apply {
                action = AdbPairingNotificationHelper.ACTION_SUBMIT_PAIR_CODE
            }
            val remoteInput = androidx.core.app.RemoteInput.Builder(
                AdbPairingNotificationHelper.KEY_ADB_PAIR_CODE,
            ).build()
            RemoteInput.addResultsToIntent(
                arrayOf(remoteInput),
                intent,
                Bundle().apply { putCharSequence(AdbPairingNotificationHelper.KEY_ADB_PAIR_CODE, "123456") },
            )

            AdbPairingNotificationReceiver.handleIntentAsync(
                intent = intent,
                granter = granter,
                notificationGateway = notifications,
                pendingResult = pendingResult,
                scope = scope,
            )
            scope.advanceUntilIdle()

            verify(exactly = 1) {
                notifications.showResult(match { it is PrivilegeGrantResult.Failed && it.message == "boom" })
            }
            verify(exactly = 1) { pendingResult.finish() }
        }

    @Test
    fun handleIntentAsync_cancelAction_stopsFlowCancelsNotificationAndFinishes() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = TestScope(dispatcher)
            val granter = mockk<WirelessAdbPrivilegeGranter>(relaxed = true)
            val notifications = mockk<WirelessNotificationGateway>(relaxed = true)
            val pendingResult = mockk<BroadcastReceiver.PendingResult>(relaxed = true)
            every { granter.stopPairingFlow() } returns Unit

            val intent = Intent(context, AdbPairingNotificationReceiver::class.java).apply {
                action = AdbPairingNotificationHelper.ACTION_CANCEL_PAIRING
            }

            AdbPairingNotificationReceiver.handleIntentAsync(
                intent = intent,
                granter = granter,
                notificationGateway = notifications,
                pendingResult = pendingResult,
                scope = scope,
            )
            scope.advanceUntilIdle()

            verify(exactly = 1) { granter.stopPairingFlow() }
            verify(exactly = 1) { notifications.cancel() }
            verify(exactly = 1) { pendingResult.finish() }
        }
}
