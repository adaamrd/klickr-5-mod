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
import android.os.Build
import android.provider.Settings

import androidx.test.core.app.ApplicationProvider

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.WirelessPairingState

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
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
class WirelessAdbPrivilegeGranterImplTest {

    private lateinit var adbGateway: WirelessAdbGateway
    private lateinit var nsdDiscovery: FakeNsdDiscoveryGateway
    private lateinit var notificationGateway: WirelessNotificationGateway
    private lateinit var settingsGateway: WirelessSettingsGateway
    private val testDispatcher = StandardTestDispatcher()

    private lateinit var granter: WirelessAdbPrivilegeGranterImpl

    @Before
    fun setUp() {
        adbGateway = mockk(relaxed = true)
        nsdDiscovery = FakeNsdDiscoveryGateway()
        notificationGateway = mockk(relaxed = true)
        settingsGateway = mockk(relaxed = true)

        every { settingsGateway.packageName } returns TEST_PACKAGE
        every { notificationGateway.canPostNotifications() } returns true
        every { notificationGateway.showDiscovering() } returns true
        every { notificationGateway.showPairCodePrompt(any(), any()) } returns true

        granter = WirelessAdbPrivilegeGranterImpl(
            adbGateway = adbGateway,
            nsdDiscovery = nsdDiscovery,
            notificationGateway = notificationGateway,
            settingsGateway = settingsGateway,
            testIoDispatcher = testDispatcher,
        )
    }

    @Test
    fun startPairingFlow_missingNotificationPermission_emitsNeedsNotificationPermission() {
        every { notificationGateway.canPostNotifications() } returns false

        granter.startPairingFlow()

        assertEquals(WirelessPairingState.NeedsNotificationPermission, granter.state.value)
        assertEquals(0, nsdDiscovery.startCalls)
    }

    @Test
    fun startPairingFlow_notifySecurityException_emitsNeedsNotificationPermission() {
        every { notificationGateway.showDiscovering() } returns false

        granter.startPairingFlow()

        assertEquals(WirelessPairingState.NeedsNotificationPermission, granter.state.value)
        assertEquals(0, nsdDiscovery.startCalls)
        assertTrue(nsdDiscovery.stopCalls >= 1)
    }

    @Test
    fun startPairingFlow_nsdDiscoversPairingService_emitsAwaitingPairCode() {
        granter.startPairingFlow()
        assertEquals(WirelessPairingState.Discovering, granter.state.value)

        nsdDiscovery.emitPairing(DiscoveredAdbService("192.168.1.42", 41234))

        assertEquals(
            WirelessPairingState.AwaitingPairCode("192.168.1.42", 41234),
            granter.state.value,
        )
        verify(exactly = 1) {
            notificationGateway.showPairCodePrompt("192.168.1.42", 41234)
        }
    }

    @Test
    fun pairAndGrant_invalidPairCode_failsWithoutCallingPair() = runTest(testDispatcher) {
        val result = granter.pairAndGrant("12ab", 41234)

        assertTrue(result is PrivilegeGrantResult.Failed)
        assertTrue(granter.state.value is WirelessPairingState.Failed)
        verify(exactly = 0) { adbGateway.pair(any(), any(), any()) }
    }

    @Test
    fun pairAndGrant_pairingFailure_emitsFailedState() = runTest(testDispatcher) {
        granter.startPairingFlow()
        nsdDiscovery.emitPairing(DiscoveredAdbService("192.168.1.42", 41234))
        every { adbGateway.pair("192.168.1.42", 41234, "654321") } returns false

        val result = granter.pairAndGrant("654-321")

        assertTrue(result is PrivilegeGrantResult.Failed)
        assertTrue(granter.state.value is WirelessPairingState.Failed)
        verify(exactly = 0) { adbGateway.connect(any(), any()) }
    }

    @Test
    fun pairAndGrant_hyperOsSecurityBlock_surfacesGuidanceAndDisconnects() =
        runTest(testDispatcher) {
            val blocked = PrivilegeGrantResult.HyperOsSecurityBlocked(
                guidance = AdbGrantCommands.HYPER_OS_SECURITY_GUIDANCE,
                stdout = "java.lang.SecurityException: GRANT_RUNTIME_PERMISSIONS",
                exitCode = 255,
            )
            granter.startPairingFlow()
            nsdDiscovery.emitPairing(DiscoveredAdbService("192.168.1.42", 41234))
            nsdDiscovery.emitConnect(DiscoveredAdbService("192.168.1.42", 37890))
            every { adbGateway.pair("192.168.1.42", 41234, "123456") } returns true
            every { adbGateway.connect("192.168.1.42", 37890) } returns true
            every { adbGateway.executeGrantCommands(TEST_PACKAGE) } returns blocked

            val result = granter.pairAndGrant("123456")

            assertEquals(blocked, result)
            val state = granter.state.value as WirelessPairingState.Failed
            assertEquals(blocked, state.result)
            assertEquals(AdbGrantCommands.HYPER_OS_SECURITY_GUIDANCE, state.hyperOsGuidance)
            verify(exactly = 1) { adbGateway.disconnect() }
        }

    @Test
    fun pairAndGrant_happyPath_succeedsStopsDiscoveryAndCancelsPrompt() =
        runTest(testDispatcher) {
            val success = PrivilegeGrantResult.Success(stdout = "", exitCode = 0)
            granter.startPairingFlow()
            nsdDiscovery.emitPairing(DiscoveredAdbService("192.168.1.42", 41234))
            nsdDiscovery.emitConnect(DiscoveredAdbService("192.168.1.42", 37890))
            every { adbGateway.pair("192.168.1.42", 41234, "123456") } returns true
            every { adbGateway.connect("192.168.1.42", 37890) } returns true
            every { adbGateway.executeGrantCommands(TEST_PACKAGE) } returns success

            val result = granter.pairAndGrant("123 456")

            assertEquals(success, result)
            assertEquals(WirelessPairingState.Succeeded(success), granter.state.value)
            assertTrue(nsdDiscovery.stopCalls >= 1)
            verify(exactly = 1) { notificationGateway.cancel() }
            verify(exactly = 1) { adbGateway.disconnect() }
        }

    @Test
    fun grantWithPairedConnection_succeedsAndDisconnects() = runTest(testDispatcher) {
        val success = PrivilegeGrantResult.Success(exitCode = 0)
        every { adbGateway.connect(null, null) } returns true
        every { adbGateway.executeGrantCommands(TEST_PACKAGE) } returns success

        val result = granter.grantWithPairedConnection()

        assertEquals(success, result)
        assertEquals(WirelessPairingState.Succeeded(success), granter.state.value)
        verify(exactly = 1) { adbGateway.disconnect() }
    }

    @Test
    fun stopPairingFlow_stopsDiscoveryCancelsNotificationAndResetsToIdle() {
        granter.startPairingFlow()
        granter.stopPairingFlow()

        assertEquals(WirelessPairingState.Idle, granter.state.value)
        assertTrue(nsdDiscovery.stopCalls >= 1)
        verify(exactly = 1) { notificationGateway.cancel() }
    }

    @Test
    fun androidSettingsGateway_openNotificationSettings_usesContextPackageName() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gateway = AndroidWirelessSettingsGateway(context)

        val opened = gateway.openNotificationSettings()
        assertTrue(opened)

        val startedIntent: Intent = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, startedIntent.action)
        assertEquals(context.packageName, startedIntent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    private class FakeNsdDiscoveryGateway : WirelessNsdDiscoveryGateway {
        var startCalls = 0
        var stopCalls = 0
        private var onPairing: ((DiscoveredAdbService) -> Unit)? = null
        private var onConnect: ((DiscoveredAdbService) -> Unit)? = null
        private var onError: ((String) -> Unit)? = null

        override fun start(
            onPairingServiceFound: (DiscoveredAdbService) -> Unit,
            onConnectServiceFound: (DiscoveredAdbService) -> Unit,
            onError: (String) -> Unit,
        ) {
            startCalls++
            onPairing = onPairingServiceFound
            onConnect = onConnectServiceFound
            this.onError = onError
        }

        override fun stop() {
            stopCalls++
        }

        fun emitPairing(service: DiscoveredAdbService) {
            onPairing?.invoke(service)
        }

        fun emitConnect(service: DiscoveredAdbService) {
            onConnect?.invoke(service)
        }
    }

    private companion object {
        const val TEST_PACKAGE = "com.buzbuz.smartautoclicker.test"
    }
}
