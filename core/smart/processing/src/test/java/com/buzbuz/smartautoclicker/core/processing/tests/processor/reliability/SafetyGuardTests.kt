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
import android.os.Build

import androidx.test.ext.junit.runners.AndroidJUnit4

import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.SafetyGuard
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.SafetyGuardTrip
import com.buzbuz.smartautoclicker.core.processing.data.processor.state.ICountersState
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Unit tests for [SafetyGuard]. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class SafetyGuardTests {

    private class FakeCountersState(initial: Map<String, Double>) : ICountersState {
        private val values = initial.toMutableMap()
        override fun getCounterValue(counterName: String): Double? = values[counterName]
        override fun setCounterValue(counterName: String, value: Double) {
            values[counterName] = value
        }
        override fun snapshot(): Map<String, Double> = values.toMap()
    }

    private val settings = SafetyGuardSettings(
        enabled = true,
        watchedCounterName = "pulls",
        maxCounterValue = 251.0,
        stopOnCap = true,
    )

    @Test
    fun disabledOrBlankCounterName_neverTripsAndResets() {
        val guard = SafetyGuard()
        val counters = FakeCountersState(mapOf("pulls" to 251.0))

        assertNotNull(guard.evaluate(settings, counters))
        assertTrue(guard.isTripped)

        assertNull(guard.evaluate(settings.copy(enabled = false), counters))
        assertFalse(guard.isTripped)

        assertNotNull(guard.evaluate(settings, counters))
        assertNull(guard.evaluate(settings.copy(watchedCounterName = "   "), counters))
        assertFalse(guard.isTripped)
    }

    @Test
    fun missingOrBelowCapCounter_doesNotTrip() {
        val guard = SafetyGuard()
        val counters = FakeCountersState(mapOf("pulls" to 250.9))

        assertNull(guard.evaluate(settings.copy(watchedCounterName = "unknown"), counters))
        assertNull(guard.evaluate(settings, counters))
        assertFalse(guard.isTripped)
    }

    @Test
    fun nanCounterValue_doesNotTrip() {
        val guard = SafetyGuard()
        val counters = FakeCountersState(mapOf("pulls" to Double.NaN))

        assertNull(guard.evaluate(settings, counters))
        assertFalse(guard.isTripped)
    }

    @Test
    fun reachingOrExceedingCap_tripsOnceUntilReset() {
        val guard = SafetyGuard()
        val counters = FakeCountersState(mapOf("pulls" to 251.0))

        val trip = guard.evaluate(settings, counters)
        assertEquals(
            SafetyGuardTrip(counterName = "pulls", currentValue = 251.0, maxValue = 251.0, stopOnCap = true),
            trip,
        )
        assertTrue(guard.isTripped)

        // Latched even when counter increases or drops back down
        counters.setCounterValue("pulls", 260.0)
        assertNull(guard.evaluate(settings, counters))
        counters.setCounterValue("pulls", 10.0)
        assertNull(guard.evaluate(settings, counters))
        assertTrue(guard.isTripped)

        guard.reset()
        assertFalse(guard.isTripped)
        counters.setCounterValue("pulls", 252.0)
        assertNotNull(guard.evaluate(settings, counters))
    }

    @Test
    fun buildAlertNotificationRequest_formatsWholeAndFractionalValues() {
        val stopRequest = SafetyGuard.buildAlertNotificationRequest(
            SafetyGuardTrip(counterName = "pulls", currentValue = 251.0, maxValue = 251.0, stopOnCap = true),
        )
        assertEquals(SafetyGuard.ALERT_ACTION_ID, stopRequest.actionId)
        assertEquals(SafetyGuard.ALERT_EVENT_ID, stopRequest.eventId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, stopRequest.importance)
        assertTrue(stopRequest.message.contains("251 / 251"))
        assertTrue(stopRequest.message.contains("stopped"))

        val warnRequest = SafetyGuard.buildAlertNotificationRequest(
            SafetyGuardTrip(counterName = "coins", currentValue = 12.5, maxValue = 10.0, stopOnCap = false),
        )
        assertTrue(warnRequest.message.contains("12.5 / 10"))
        assertTrue(warnRequest.message.contains("Limit reached"))
    }
}
