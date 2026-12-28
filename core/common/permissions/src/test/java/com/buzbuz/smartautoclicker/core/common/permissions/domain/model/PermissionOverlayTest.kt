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
package com.buzbuz.smartautoclicker.core.common.permissions.domain.model

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings

import androidx.activity.result.ActivityResultLauncher
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider

import io.mockk.mockk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class PermissionOverlayTest {

    private val baseContext: Context = ApplicationProvider.getApplicationContext()
    private val mockLauncher: ActivityResultLauncher<String> = mockk(relaxed = true)

    @Test
    fun `isGranted reflects Settings canDrawOverlays`() {
        val permission = PermissionOverlay()

        ShadowSettings.setCanDrawOverlays(false)
        assertFalse(permission.checkIfGranted(baseContext))

        ShadowSettings.setCanDrawOverlays(true)
        assertTrue(permission.checkIfGranted(baseContext))
    }

    @Test
    fun `request uses package-scoped overlay intent when handled`() {
        val startedIntents = mutableListOf<Intent>()
        val context = RecordingContext(baseContext) { startedIntents.add(it) }

        val result = PermissionOverlay().startRequestFlowIfNeeded(context, mockLauncher)

        assertTrue(result)
        assertEquals(1, startedIntents.size)
        val intent = startedIntents.single()
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, intent.action)
        assertEquals("package:${context.packageName}".toUri(), intent.data)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NO_HISTORY != 0)
    }

    @Test
    fun `request falls back to generic overlay intent on ActivityNotFoundException`() {
        val startedIntents = mutableListOf<Intent>()
        val context = RecordingContext(baseContext) { intent ->
            startedIntents.add(intent)
            if (startedIntents.size == 1) throw ActivityNotFoundException()
        }

        val result = PermissionOverlay().startRequestFlowIfNeeded(context, mockLauncher)

        assertTrue(result)
        assertEquals(2, startedIntents.size)
        val fallback = startedIntents[1]
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, fallback.action)
        assertNull(fallback.data)
        assertTrue(fallback.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(fallback.flags and Intent.FLAG_ACTIVITY_NO_HISTORY != 0)
    }

    @Test
    fun `request falls back to generic overlay intent on SecurityException`() {
        val startedIntents = mutableListOf<Intent>()
        val context = RecordingContext(baseContext) { intent ->
            startedIntents.add(intent)
            if (startedIntents.size == 1) throw SecurityException("denied")
        }

        val result = PermissionOverlay().startRequestFlowIfNeeded(context, mockLauncher)

        assertTrue(result)
        assertEquals(2, startedIntents.size)
        assertNull(startedIntents[1].data)
    }

    @Test
    fun `request returns false when both package-scoped and fallback intents fail`() {
        val context = RecordingContext(baseContext) { throw ActivityNotFoundException() }

        assertFalse(PermissionOverlay().startRequestFlowIfNeeded(context, mockLauncher))
    }

    private class RecordingContext(
        base: Context,
        private val onStartActivity: (Intent) -> Unit,
    ) : ContextWrapper(base) {
        override fun startActivity(intent: Intent) {
            onStartActivity(intent)
        }
    }
}
