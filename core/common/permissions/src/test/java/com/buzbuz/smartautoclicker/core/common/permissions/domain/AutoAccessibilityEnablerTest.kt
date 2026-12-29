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
package com.buzbuz.smartautoclicker.core.common.permissions.domain

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.ContentResolver
import android.os.Build
import android.provider.Settings

import androidx.test.core.app.ApplicationProvider

import com.buzbuz.smartautoclicker.core.base.data.AppComponentsProvider

import io.mockk.every
import io.mockk.mockk

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class AutoAccessibilityEnablerTest {

    private lateinit var application: Application
    private val mockAppComponentsProvider: AppComponentsProvider = mockk()
    private lateinit var enabler: AutoAccessibilityEnabler
    private var fakeNowMs: Long = 10_000L

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        fakeNowMs = 10_000L
        every { mockAppComponentsProvider.klickrServiceComponentName } returns KLICKR_COMPONENT
        enabler = AutoAccessibilityEnabler(application, mockAppComponentsProvider)
        enabler.monotonicClockMs = { fakeNowMs }
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent handles null string`() {
        assertEquals(
            FULL_KLICKR_NAME,
            appendAccessibilityServiceIfAbsent(null, KLICKR_COMPONENT),
        )
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent handles empty and blank strings`() {
        assertEquals(
            FULL_KLICKR_NAME,
            appendAccessibilityServiceIfAbsent("", KLICKR_COMPONENT),
        )
        assertEquals(
            FULL_KLICKR_NAME,
            appendAccessibilityServiceIfAbsent("   :  ", KLICKR_COMPONENT),
        )
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent preserves single other service`() {
        assertEquals(
            "$OTHER_SERVICE_A:$FULL_KLICKR_NAME",
            appendAccessibilityServiceIfAbsent(OTHER_SERVICE_A, KLICKR_COMPONENT),
        )
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent preserves multi-service list and trims blank segments`() {
        val raw = " $OTHER_SERVICE_A : : $OTHER_SERVICE_B "

        assertEquals(
            "$OTHER_SERVICE_A:$OTHER_SERVICE_B:$FULL_KLICKR_NAME",
            appendAccessibilityServiceIfAbsent(raw, KLICKR_COMPONENT),
        )
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent returns null when short name already present`() {
        val raw = "$OTHER_SERVICE_A:$SHORT_KLICKR_NAME:$OTHER_SERVICE_B"

        assertNull(appendAccessibilityServiceIfAbsent(raw, KLICKR_COMPONENT))
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent returns null when full name already present`() {
        val raw = "$OTHER_SERVICE_A:$FULL_KLICKR_NAME"

        assertNull(appendAccessibilityServiceIfAbsent(raw, KLICKR_COMPONENT))
    }

    @Test
    fun `appendAccessibilityServiceIfAbsent supports custom package suffix`() {
        val debugComponent = ComponentName(
            "com.buzbuz.smartautoclicker.debug",
            "com.buzbuz.smartautoclicker.SmartAutoClickerService",
        )

        assertEquals(
            "$OTHER_SERVICE_A:${debugComponent.flattenToString()}",
            appendAccessibilityServiceIfAbsent(OTHER_SERVICE_A, debugComponent),
        )
    }

    @Test
    fun `removeAccessibilityService handles null empty and blank strings`() {
        assertEquals("", removeAccessibilityService(null, KLICKR_COMPONENT))
        assertEquals("", removeAccessibilityService("", KLICKR_COMPONENT))
        assertEquals("", removeAccessibilityService("  :  ", KLICKR_COMPONENT))
    }

    @Test
    fun `removeAccessibilityService removes full and short names while preserving other services`() {
        val raw = " $OTHER_SERVICE_A : : $SHORT_KLICKR_NAME : $FULL_KLICKR_NAME : $OTHER_SERVICE_B "

        assertEquals(
            "$OTHER_SERVICE_A:$OTHER_SERVICE_B",
            removeAccessibilityService(raw, KLICKR_COMPONENT),
        )
        assertEquals("", removeAccessibilityService(FULL_KLICKR_NAME, KLICKR_COMPONENT))
        assertEquals("", removeAccessibilityService(SHORT_KLICKR_NAME, KLICKR_COMPONENT))
    }

    @Test
    fun `hasWriteSecureSettingsPermission reflects granted state`() {
        shadowOf(application).denyPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        assertFalse(enabler.hasWriteSecureSettingsPermission())

        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        assertTrue(enabler.hasWriteSecureSettingsPermission())
    }

    @Test
    fun `ensureEnabled returns PermissionMissing without touching settings when permission denied`() {
        shadowOf(application).denyPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess()

        val result = enabler.ensureEnabled(settings)

        assertEquals(AutoAccessibilityEnableResult.PermissionMissing, result)
        assertEquals(0, settings.stringWrites.size)
        assertEquals(0, settings.intWrites.size)
    }

    @Test
    fun `ensureEnabled appends service preserving others and sets ACCESSIBILITY_ENABLED to 1`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = "$OTHER_SERVICE_A:$OTHER_SERVICE_B",
            initialInt = 0,
        )

        val result = enabler.ensureEnabled(settings)

        assertEquals(AutoAccessibilityEnableResult.Enabled, result)
        assertEquals(
            mapOf(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES to "$OTHER_SERVICE_A:$OTHER_SERVICE_B:$FULL_KLICKR_NAME"),
            settings.stringWrites,
        )
        assertEquals(mapOf(Settings.Secure.ACCESSIBILITY_ENABLED to 1), settings.intWrites)
    }

    @Test
    fun `ensureEnabled returns AlreadyEnabled without writing when short name present and master enabled`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = "$OTHER_SERVICE_A:$SHORT_KLICKR_NAME",
            initialInt = 1,
        )

        val result = enabler.ensureEnabled(settings)

        assertEquals(AutoAccessibilityEnableResult.AlreadyEnabled, result)
        assertTrue(settings.stringWrites.isEmpty())
        assertTrue(settings.intWrites.isEmpty())
    }

    @Test
    fun `ensureEnabled only enables master flag when full name already present and master disabled`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = FULL_KLICKR_NAME,
            initialInt = 0,
        )

        val result = enabler.ensureEnabled(settings)

        assertEquals(AutoAccessibilityEnableResult.Enabled, result)
        assertTrue(settings.stringWrites.isEmpty())
        assertEquals(mapOf(Settings.Secure.ACCESSIBILITY_ENABLED to 1), settings.intWrites)
    }

    @Test
    fun `ensureEnabled returns HyperOsSecurityBlocked on SecurityException`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            throwOnPutString = SecurityException("WRITE_SECURE_SETTINGS denied by MIUI"),
        )

        val result = enabler.ensureEnabled(settings)

        assertTrue(result is AutoAccessibilityEnableResult.HyperOsSecurityBlocked)
        val blocked = result as AutoAccessibilityEnableResult.HyperOsSecurityBlocked
        assertTrue(blocked.guidance.contains("USB debugging (Security settings)"))
        assertTrue(blocked.guidance.contains("reboot", ignoreCase = true))
        assertEquals("WRITE_SECURE_SETTINGS denied by MIUI", blocked.errorMessage)
    }

    @Test
    fun `ensureEnabled returns Failed when putString returns false`() {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(putStringResult = false)

        val result = enabler.ensureEnabled(settings)

        assertTrue(result is AutoAccessibilityEnableResult.Failed)
    }

    @Test
    fun `suspending ensureEnabled returns PermissionMissing when permission denied`() = runTest {
        shadowOf(application).denyPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = "$OTHER_SERVICE_A:$FULL_KLICKR_NAME",
            initialInt = 1,
        )

        val result = enabler.ensureEnabled(settings, forceCycle = true)

        assertEquals(AutoAccessibilityEnableResult.PermissionMissing, result)
        assertTrue(settings.stringWriteHistory.isEmpty())
        assertTrue(settings.intWriteHistory.isEmpty())
    }

    @Test
    fun `suspending ensureEnabled appends without cycling when service absent`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = "",
            initialInt = 0,
        )

        val result = enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 500L)

        assertEquals(AutoAccessibilityEnableResult.Enabled, result)
        assertEquals(listOf(FULL_KLICKR_NAME), settings.stringWriteHistory)
        assertEquals(listOf(1), settings.intWriteHistory)
    }

    @Test
    fun `suspending ensureEnabled with forceCycle false does not cycle present service`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = "$OTHER_SERVICE_A:$SHORT_KLICKR_NAME",
            initialInt = 1,
        )

        val result = enabler.ensureEnabled(settings, forceCycle = false)

        assertEquals(AutoAccessibilityEnableResult.AlreadyEnabled, result)
        assertTrue(settings.stringWriteHistory.isEmpty())
    }

    @Test
    fun `suspending ensureEnabled with forceCycle true removes re-reads and restores preserving other services`() =
        runTest {
            shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
            val settings = FakeSecureSettingsAccess(
                initialString = "$OTHER_SERVICE_A:$SHORT_KLICKR_NAME",
                initialInt = 1,
            )

            val deferred = async {
                enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 500L, cooldownMs = 10_000L)
            }

            advanceTimeBy(100L)
            runCurrent()
            // Service is temporarily removed while preserving OTHER_SERVICE_A.
            assertEquals(OTHER_SERVICE_A, settings.currentString)
            // Simulate another service being enabled during the delay.
            settings.currentString = "$OTHER_SERVICE_A:$OTHER_SERVICE_B"

            advanceTimeBy(400L)
            val result = deferred.await()

            assertEquals(AutoAccessibilityEnableResult.Restarted, result)
            assertEquals(
                listOf(OTHER_SERVICE_A, "$OTHER_SERVICE_A:$OTHER_SERVICE_B:$FULL_KLICKR_NAME"),
                settings.stringWriteHistory,
            )
            assertEquals(listOf(1), settings.intWriteHistory)
        }

    @Test
    fun `suspending ensureEnabled cooldown skips cycle when master enabled but still restores master when off`() =
        runTest {
            shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
            val settings = FakeSecureSettingsAccess(
                initialString = "$OTHER_SERVICE_A:$FULL_KLICKR_NAME",
                initialInt = 1,
            )

            assertEquals(
                AutoAccessibilityEnableResult.Restarted,
                enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 10_000L),
            )
            settings.stringWriteHistory.clear()
            settings.intWriteHistory.clear()

            // Still inside cooldown and master ON -> AlreadyEnabled without cycling.
            fakeNowMs += 9_999L
            assertEquals(
                AutoAccessibilityEnableResult.AlreadyEnabled,
                enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 10_000L),
            )
            assertTrue(settings.stringWriteHistory.isEmpty())
            assertTrue(settings.intWriteHistory.isEmpty())

            // Still inside cooldown and master OFF -> enables master immediately without cycling.
            settings.currentInt = 0
            assertEquals(
                AutoAccessibilityEnableResult.Enabled,
                enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 10_000L),
            )
            assertTrue(settings.stringWriteHistory.isEmpty())
            assertEquals(listOf(1), settings.intWriteHistory)

            // Cooldown elapsed -> cycles again.
            fakeNowMs += 1L
            assertEquals(
                AutoAccessibilityEnableResult.Restarted,
                enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 10_000L),
            )
            assertEquals(2, settings.stringWriteHistory.size)
        }

    @Test
    fun `suspending ensureEnabled with cooldownMs zero always cycles`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = FULL_KLICKR_NAME,
            initialInt = 1,
        )

        assertEquals(
            AutoAccessibilityEnableResult.Restarted,
            enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 0L),
        )
        assertEquals(
            AutoAccessibilityEnableResult.Restarted,
            enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 0L),
        )
        assertEquals(4, settings.stringWriteHistory.size)
    }

    @Test
    fun `suspending ensureEnabled restores service via NonCancellable when cancelled during delay`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val settings = FakeSecureSettingsAccess(
            initialString = "$OTHER_SERVICE_A:$FULL_KLICKR_NAME",
            initialInt = 0,
        )

        val job = launch {
            enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 5_000L, cooldownMs = 10_000L)
        }

        advanceTimeBy(100L)
        runCurrent()
        assertEquals(OTHER_SERVICE_A, settings.currentString)

        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertEquals("$OTHER_SERVICE_A:$FULL_KLICKR_NAME", settings.currentString)
        assertEquals(1, settings.currentInt)
    }

    @Test
    fun `suspending ensureEnabled returns HyperOsSecurityBlocked when remove or restore throws SecurityException`() =
        runTest {
            shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
            val removeBlocked = FakeSecureSettingsAccess(
                initialString = FULL_KLICKR_NAME,
                initialInt = 1,
                throwOnPutStringAtCall = mapOf(1 to SecurityException("blocked remove")),
            )
            val removeResult = enabler.ensureEnabled(removeBlocked, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 0L)
            assertTrue(removeResult is AutoAccessibilityEnableResult.HyperOsSecurityBlocked)

            val restoreBlocked = FakeSecureSettingsAccess(
                initialString = FULL_KLICKR_NAME,
                initialInt = 1,
                throwOnPutStringAtCall = mapOf(2 to SecurityException("blocked restore")),
            )
            val restoreResult = enabler.ensureEnabled(restoreBlocked, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 0L)
            assertTrue(restoreResult is AutoAccessibilityEnableResult.HyperOsSecurityBlocked)
        }

    @Test
    fun `suspending ensureEnabled returns Failed when remove or restore putString returns false`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val removeFailed = FakeSecureSettingsAccess(
            initialString = FULL_KLICKR_NAME,
            initialInt = 1,
            putStringResults = mutableListOf(false),
        )
        assertTrue(
            enabler.ensureEnabled(removeFailed, forceCycle = true, cycleDelayMs = 500L, cooldownMs = 0L)
                is AutoAccessibilityEnableResult.Failed,
        )
        assertEquals(1, removeFailed.putStringCallCount)

        val restoreFailed = FakeSecureSettingsAccess(
            initialString = FULL_KLICKR_NAME,
            initialInt = 0,
            putStringResults = mutableListOf(true, false),
        )
        assertTrue(
            enabler.ensureEnabled(restoreFailed, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 0L)
                is AutoAccessibilityEnableResult.Failed,
        )
        assertEquals(1, restoreFailed.currentInt)
    }

    @Test
    fun `suspending ensureEnabled does not consume cooldown when removal write fails or throws SecurityException`() =
        runTest {
            shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
            val removeFalseThenOk = FakeSecureSettingsAccess(
                initialString = FULL_KLICKR_NAME,
                initialInt = 1,
                putStringResults = mutableListOf(false, true, true),
            )
            assertTrue(
                enabler.ensureEnabled(removeFalseThenOk, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 10_000L)
                    is AutoAccessibilityEnableResult.Failed,
            )
            // Immediate retry within 10s cooldown must still cycle.
            assertEquals(
                AutoAccessibilityEnableResult.Restarted,
                enabler.ensureEnabled(removeFalseThenOk, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 10_000L),
            )
            assertEquals(2, removeFalseThenOk.stringWriteHistory.size)

            val freshEnabler = AutoAccessibilityEnabler(application, mockAppComponentsProvider).apply {
                monotonicClockMs = { fakeNowMs }
            }
            val removeThrowsThenOk = FakeSecureSettingsAccess(
                initialString = FULL_KLICKR_NAME,
                initialInt = 1,
                throwOnPutStringAtCall = mapOf(1 to SecurityException("blocked remove")),
            )
            assertTrue(
                freshEnabler.ensureEnabled(removeThrowsThenOk, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 10_000L)
                    is AutoAccessibilityEnableResult.HyperOsSecurityBlocked,
            )
            // Immediate retry within 10s cooldown must still cycle.
            assertEquals(
                AutoAccessibilityEnableResult.Restarted,
                freshEnabler.ensureEnabled(removeThrowsThenOk, forceCycle = true, cycleDelayMs = 0L, cooldownMs = 10_000L),
            )
            assertEquals(2, removeThrowsThenOk.stringWriteHistory.size)
        }

    @Test
    fun `suspending ensureEnabled serializes concurrent cycle calls with mutex`() = runTest {
        shadowOf(application).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS)
        val enteredFirstWrite = CompletableDeferred<Unit>()
        val settings = FakeSecureSettingsAccess(
            initialString = "$OTHER_SERVICE_A:$FULL_KLICKR_NAME",
            initialInt = 1,
            onPutString = { enteredFirstWrite.complete(Unit) },
        )

        val first = async {
            enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 500L, cooldownMs = 10_000L)
        }
        enteredFirstWrite.await()
        val second = async {
            enabler.ensureEnabled(settings, forceCycle = true, cycleDelayMs = 500L, cooldownMs = 10_000L)
        }

        advanceTimeBy(500L)
        assertEquals(AutoAccessibilityEnableResult.Restarted, first.await())
        // Because mutex serialized second behind first, second sees cooldown active and does not cycle again.
        assertEquals(AutoAccessibilityEnableResult.AlreadyEnabled, second.await())
        assertEquals(2, settings.stringWriteHistory.size)
    }

    private class FakeSecureSettingsAccess(
        initialString: String? = null,
        initialInt: Int = 0,
        private val putStringResult: Boolean = true,
        private val putStringResults: MutableList<Boolean> = mutableListOf(),
        private val throwOnPutString: Throwable? = null,
        private val throwOnPutStringAtCall: Map<Int, Throwable> = emptyMap(),
        private val onPutString: (() -> Unit)? = null,
    ) : SecureSettingsAccess {
        var currentString: String? = initialString
        var currentInt: Int = initialInt
        var putStringCallCount: Int = 0
        val stringWrites = mutableMapOf<String, String>()
        val intWrites = mutableMapOf<String, Int>()
        val stringWriteHistory = mutableListOf<String>()
        val intWriteHistory = mutableListOf<Int>()

        override fun getString(resolver: ContentResolver, name: String): String? = currentString

        override fun putString(resolver: ContentResolver, name: String, value: String): Boolean {
            putStringCallCount++
            onPutString?.invoke()
            throwOnPutString?.let { throw it }
            throwOnPutStringAtCall[putStringCallCount]?.let { throw it }
            val result = if (putStringResults.isNotEmpty()) putStringResults.removeAt(0) else putStringResult
            if (!result) return false
            currentString = value
            stringWrites[name] = value
            stringWriteHistory.add(value)
            return true
        }

        override fun getInt(resolver: ContentResolver, name: String, defaultValue: Int): Int = currentInt

        override fun putInt(resolver: ContentResolver, name: String, value: Int): Boolean {
            currentInt = value
            intWrites[name] = value
            intWriteHistory.add(value)
            return true
        }
    }

    private companion object {
        val KLICKR_COMPONENT = ComponentName(
            "com.buzbuz.smartautoclicker",
            "com.buzbuz.smartautoclicker.SmartAutoClickerService",
        )
        val FULL_KLICKR_NAME: String = KLICKR_COMPONENT.flattenToString()
        val SHORT_KLICKR_NAME: String = KLICKR_COMPONENT.flattenToShortString()
        const val OTHER_SERVICE_A = "com.example.a/com.example.a.ServiceA"
        const val OTHER_SERVICE_B = "com.example.b/.ServiceB"
    }
}
