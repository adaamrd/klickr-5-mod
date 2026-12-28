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
package com.buzbuz.smartautoclicker.core.processing.tests.processor.reliability

import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build

import androidx.test.ext.junit.runners.AndroidJUnit4

import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.FreezeWatchdog
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.WatchdogTrigger
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Unit tests for [FreezeWatchdog]. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class FreezeWatchdogTests {

    private val enabledSettings = FreezeWatchdogSettings(
        enabled = true,
        timeoutSeconds = 30,
        recoveryGroupId = 99L,
        pauseOnFreeze = true,
    )

    @Test
    fun disabledSettings_neverTriggersAndResetsState() {
        val watchdog = FreezeWatchdog()
        assertNull(watchdog.evaluateHash(42L, 0L, enabledSettings))
        assertNotNull(watchdog.evaluateHash(42L, 30_000L, enabledSettings))
        assertTrue(watchdog.isTriggered)

        val disabled = enabledSettings.copy(enabled = false)
        assertNull(watchdog.evaluateHash(42L, 31_000L, disabled))
        assertFalse(watchdog.isTriggered)

        assertNull(watchdog.evaluateHash(42L, 32_000L, enabledSettings))
        assertNull(watchdog.evaluateHash(42L, 61_999L, enabledSettings))
        assertNotNull(watchdog.evaluateHash(42L, 62_000L, enabledSettings))
    }

    @Test
    fun nonPositiveTimeout_neverTriggers() {
        val watchdog = FreezeWatchdog()
        val zeroTimeout = enabledSettings.copy(timeoutSeconds = 0)
        val negativeTimeout = enabledSettings.copy(timeoutSeconds = -10)

        assertNull(watchdog.evaluateHash(7L, 0L, zeroTimeout))
        assertNull(watchdog.evaluateHash(7L, 120_000L, zeroTimeout))
        assertNull(watchdog.evaluateHash(7L, 0L, negativeTimeout))
        assertNull(watchdog.evaluateHash(7L, 120_000L, negativeTimeout))
    }

    @Test
    fun identicalHash_firesOncePerFreezeEpisodeUntilHashChanges() {
        val watchdog = FreezeWatchdog()

        assertNull(watchdog.evaluateHash(123L, 1_000L, enabledSettings))
        assertNull(watchdog.evaluateHash(123L, 30_999L, enabledSettings))

        val trigger = watchdog.evaluateHash(123L, 31_000L, enabledSettings)
        assertEquals(WatchdogTrigger(frozenDurationMs = 30_000L, recoveryGroupId = 99L, pauseOnFreeze = true), trigger)
        assertTrue(watchdog.isTriggered)

        // Latched: subsequent identical frames do not re-fire
        assertNull(watchdog.evaluateHash(123L, 45_000L, enabledSettings))
        assertNull(watchdog.evaluateHash(123L, 90_000L, enabledSettings))

        // Hash changes: unlatches and restarts timer
        assertNull(watchdog.evaluateHash(124L, 91_000L, enabledSettings))
        assertFalse(watchdog.isTriggered)
        assertNull(watchdog.evaluateHash(124L, 120_999L, enabledSettings))

        val secondTrigger = watchdog.evaluateHash(124L, 121_000L, enabledSettings)
        assertEquals(WatchdogTrigger(frozenDurationMs = 30_000L, recoveryGroupId = 99L, pauseOnFreeze = true), secondTrigger)
    }

    @Test
    fun zeroHash_isTrackedCorrectly() {
        val watchdog = FreezeWatchdog()

        assertNull(watchdog.evaluateHash(0L, 0L, enabledSettings))
        val trigger = watchdog.evaluateHash(0L, 30_000L, enabledSettings)
        assertNotNull(trigger)
        assertEquals(30_000L, trigger?.frozenDurationMs)
    }

    @Test
    fun clockJumpBackward_resetsTimerWithoutTriggering() {
        val watchdog = FreezeWatchdog()

        assertNull(watchdog.evaluateHash(55L, 50_000L, enabledSettings))
        assertNull(watchdog.evaluateHash(55L, 10_000L, enabledSettings))
        assertNull(watchdog.evaluateHash(55L, 39_999L, enabledSettings))
        assertNotNull(watchdog.evaluateHash(55L, 40_000L, enabledSettings))
    }

    @Test
    fun reset_clearsLatchedStateAndTimer() {
        val watchdog = FreezeWatchdog()

        assertNull(watchdog.evaluateHash(99L, 0L, enabledSettings))
        assertNotNull(watchdog.evaluateHash(99L, 30_000L, enabledSettings))
        assertTrue(watchdog.isTriggered)

        watchdog.reset()
        assertFalse(watchdog.isTriggered)
        assertNull(watchdog.evaluateHash(99L, 31_000L, enabledSettings))
        assertNull(watchdog.evaluateHash(99L, 60_999L, enabledSettings))
        assertNotNull(watchdog.evaluateHash(99L, 61_000L, enabledSettings))
    }

    @Test
    fun computeGridHash_samplesBoundsSafelyAndDetectsPixelChanges() {
        val sampledCoords = mutableListOf<Pair<Int, Int>>()
        val hashA = FreezeWatchdog.computeGridHash(width = 1080, height = 2400) { x, y ->
            sampledCoords.add(x to y)
            Color.BLACK
        }
        assertEquals(FreezeWatchdog.GRID_SIZE * FreezeWatchdog.GRID_SIZE, sampledCoords.size)
        assertTrue(sampledCoords.all { (x, y) -> x in 0 until 1080 && y in 0 until 2400 })
        assertTrue(sampledCoords.contains(0 to 0))
        assertTrue(sampledCoords.contains(1079 to 2399))

        val hashB = FreezeWatchdog.computeGridHash(width = 1080, height = 2400) { x, y ->
            if (x == 1079 && y == 2399) Color.WHITE else Color.BLACK
        }
        assertNotEquals(hashA, hashB)
        assertEquals(0L, FreezeWatchdog.computeGridHash(0, 100) { _, _ -> 0 })
        assertEquals(0L, FreezeWatchdog.computeGridHash(100, 0) { _, _ -> 0 })
    }

    @Test
    fun computeGridHash_singlePixelBitmap_doesNotCrash() {
        val hash = FreezeWatchdog.computeGridHash(width = 1, height = 1) { x, y ->
            assertEquals(0, x)
            assertEquals(0, y)
            Color.RED
        }
        assertNotEquals(0L, hash)
    }

    @Test
    fun evaluateBitmap_detectsFreezeAndIgnoresRecycledBitmap() {
        val watchdog = FreezeWatchdog()
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.BLUE)
            assertNull(watchdog.evaluate(bitmap, 0L, enabledSettings))
            val trigger = watchdog.evaluate(bitmap, 30_000L, enabledSettings)
            assertNotNull(trigger)

            bitmap.setPixel(0, 0, Color.GREEN)
            assertNull(watchdog.evaluate(bitmap, 31_000L, enabledSettings))
            assertFalse(watchdog.isTriggered)
        } finally {
            bitmap.recycle()
        }

        assertNull(watchdog.evaluate(bitmap, 100_000L, enabledSettings))
    }

    @Test
    fun buildAlertNotificationRequest_usesHighImportanceAndReservedIds() {
        val pauseRequest = FreezeWatchdog.buildAlertNotificationRequest(
            WatchdogTrigger(frozenDurationMs = 45_000L, recoveryGroupId = -1L, pauseOnFreeze = true),
        )
        assertEquals(FreezeWatchdog.ALERT_ACTION_ID, pauseRequest.actionId)
        assertEquals(FreezeWatchdog.ALERT_EVENT_ID, pauseRequest.eventId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, pauseRequest.importance)
        assertTrue(pauseRequest.message.contains("45s"))
        assertTrue(pauseRequest.message.contains("paused"))

        val recoveryRequest = FreezeWatchdog.buildAlertNotificationRequest(
            WatchdogTrigger(frozenDurationMs = 30_000L, recoveryGroupId = 7L, pauseOnFreeze = false),
        )
        assertTrue(recoveryRequest.message.contains("Recovery"))
    }
}
