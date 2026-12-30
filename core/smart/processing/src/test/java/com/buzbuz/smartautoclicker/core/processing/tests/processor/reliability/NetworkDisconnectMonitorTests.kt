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
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.AndroidNetworkDisconnectMonitor
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.NetworkDisconnectTracker
import com.buzbuz.smartautoclicker.core.processing.domain.model.LastRunSummary
import com.buzbuz.smartautoclicker.core.processing.domain.model.StopReason
import com.buzbuz.smartautoclicker.core.processing.domain.model.formatRunDuration
import com.buzbuz.smartautoclicker.core.processing.domain.model.formatSummaryCounterValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [NetworkDisconnectTracker] and run-summary formatting/notifications. */
class NetworkDisconnectMonitorTests {

    @Test
    fun offlineAtStart_neverAutoStops() {
        val tracker = NetworkDisconnectTracker()
        tracker.onSessionStarted(isOnlineAtStart = false)
        assertFalse(tracker.isMonitoring)

        tracker.onConnectivityChanged(isOnline = false, nowMs = 1_000L)
        assertFalse(tracker.evaluate(nowMs = 60_000L, graceMs = 5_000L))
    }

    @Test
    fun onlineAtStart_momentaryBlipRecoversWithoutStopping() {
        val tracker = NetworkDisconnectTracker()
        tracker.onSessionStarted(isOnlineAtStart = true)
        assertTrue(tracker.isMonitoring)

        tracker.onConnectivityChanged(isOnline = false, nowMs = 10_000L)
        assertFalse(tracker.evaluate(nowMs = 14_999L, graceMs = 5_000L))

        // Reconnect before grace window elapses
        tracker.onConnectivityChanged(isOnline = true, nowMs = 14_999L)
        assertFalse(tracker.evaluate(nowMs = 25_000L, graceMs = 5_000L))
    }

    @Test
    fun onlineAtStart_sustainedDisconnectTripsOnceAfterGraceWindow() {
        val tracker = NetworkDisconnectTracker()
        tracker.onSessionStarted(isOnlineAtStart = true)

        tracker.onConnectivityChanged(isOnline = false, nowMs = 10_000L)
        assertFalse(tracker.evaluate(nowMs = 14_999L, graceMs = 5_000L))
        assertTrue(tracker.evaluate(nowMs = 15_000L, graceMs = 5_000L))
        // Latches so it only fires once per session
        assertFalse(tracker.evaluate(nowMs = 20_000L, graceMs = 5_000L))
    }

    @Test
    fun runSummaryNotification_formatsCountersAndReasonCleanly() {
        val summary = LastRunSummary(
            scenarioName = "2-Skill Loaisa",
            stopReason = StopReason.NETWORK_LOST,
            counters = linkedMapOf("skilled" to 85.0),
            durationMs = 185_000L,
            timestampMs = 1_000L,
        )
        assertTrue(summary.isAlert)
        assertEquals("85", formatSummaryCounterValue(85.0))
        assertEquals("3m 5s", formatRunDuration(185_000L))

        val notification = AndroidNetworkDisconnectMonitor.buildRunSummaryNotificationRequest(summary)
        assertEquals("Stopped (Network lost): 2-Skill Loaisa", notification.title)
        assertEquals("skilled: 85 • 3m 5s", notification.message)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, notification.importance)
    }

    @Test
    fun runSummaryNotification_completedIsNotAlert() {
        val summary = LastRunSummary(
            scenarioName = "1-Buy Loaisa",
            stopReason = StopReason.COMPLETED,
            counters = linkedMapOf("bought" to 169.0),
            durationMs = 3_665_000L,
            timestampMs = 2_000L,
        )
        assertFalse(summary.isAlert)
        assertEquals("1h 1m", formatRunDuration(3_665_000L))

        val notification = AndroidNetworkDisconnectMonitor.buildRunSummaryNotificationRequest(summary)
        assertEquals("Completed: 1-Buy Loaisa", notification.title)
        assertEquals("bought: 169 • 1h 1m", notification.message)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, notification.importance)
    }
}
