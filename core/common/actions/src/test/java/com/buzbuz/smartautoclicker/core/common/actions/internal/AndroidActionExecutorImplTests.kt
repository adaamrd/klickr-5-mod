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
package com.buzbuz.smartautoclicker.core.common.actions.internal

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build

import com.buzbuz.smartautoclicker.core.common.actions.internal.gesture.GestureExecutor
import com.buzbuz.smartautoclicker.core.common.actions.internal.notification.NotificationRequestExecutor
import com.buzbuz.smartautoclicker.core.common.actions.internal.text.TextExecutor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as mockWhen
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class AndroidActionExecutorImplTests {

    private val intent = Intent(Intent.ACTION_BOOT_COMPLETED)

    private lateinit var service: AccessibilityService
    private lateinit var gestureExecutor: GestureExecutor
    private lateinit var executor: AndroidActionExecutorImpl

    @Before
    fun setUp() {
        service = mock(AccessibilityService::class.java)
        gestureExecutor = mock(GestureExecutor::class.java)
        executor = AndroidActionExecutorImpl(
            gestureExecutor = gestureExecutor,
            notificationRequestExecutor = mock(NotificationRequestExecutor::class.java),
            textExecutor = mock(TextExecutor::class.java),
        )
        executor.init(service)
    }

    @Test
    fun sendBroadcast_sent() {
        executor.sendBroadcast(intent)

        verify(service).sendBroadcast(intent)
    }

    @Test
    fun sendBroadcast_protectedAction_doesNotThrow() {
        doThrow(SecurityException("Permission Denial")).`when`(service).sendBroadcast(intent)

        executor.sendBroadcast(intent)

        verify(service).sendBroadcast(intent)
    }

    @Test
    fun touchGracePauseMethods_delegateToGestureExecutor() {
        mockWhen(gestureExecutor.isUserTouchGraceActive(2_500L)).thenReturn(true)

        executor.setTouchGracePauseEnabled(true)
        assertTrue(executor.isUserTouchGraceActive(2_500L))
        executor.startUserTouchWatchingIfNeeded()
        executor.stopUserTouchWatchingIfNotHeld()

        verify(gestureExecutor).setTouchGracePauseEnabled(true)
        verify(gestureExecutor).isUserTouchGraceActive(2_500L)
        verify(gestureExecutor).startUserTouchWatchingIfNeeded(service)
        verify(gestureExecutor).stopUserTouchWatchingIfNotHeld()
    }

    @Test
    fun startUserTouchWatchingIfNeeded_afterClear_isNoOp() {
        executor.clear()

        executor.startUserTouchWatchingIfNeeded()

        verify(gestureExecutor, never()).startUserTouchWatchingIfNeeded(service)
        mockWhen(gestureExecutor.isUserTouchGraceActive(2_500L)).thenReturn(false)
        assertFalse(executor.isUserTouchGraceActive(2_500L))
    }
}
