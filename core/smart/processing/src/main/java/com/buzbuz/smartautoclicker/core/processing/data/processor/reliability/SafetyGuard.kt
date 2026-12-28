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
package com.buzbuz.smartautoclicker.core.processing.data.processor.reliability

import android.app.NotificationManager
import com.buzbuz.smartautoclicker.core.common.actions.model.ActionNotificationRequest
import com.buzbuz.smartautoclicker.core.processing.data.processor.state.ICountersState
import com.buzbuz.smartautoclicker.core.settings.domain.model.SafetyGuardSettings
import kotlin.math.floor

/** Trip payload emitted once when a watched counter reaches or exceeds its configured cap. */
internal data class SafetyGuardTrip(
    val counterName: String,
    val currentValue: Double,
    val maxValue: Double,
    val stopOnCap: Boolean,
)

/**
 * Guards against runaway spending or loop counts by checking a watched counter against its cap.
 * Latches once tripped until [reset] is called or the guard is disabled.
 */
internal class SafetyGuard {

    private var tripped: Boolean = false

    val isTripped: Boolean
        get() = tripped

    fun evaluate(
        settings: SafetyGuardSettings,
        countersState: ICountersState,
    ): SafetyGuardTrip? {
        if (!settings.enabled || settings.watchedCounterName.isBlank()) {
            reset()
            return null
        }

        if (tripped) return null

        val currentValue = countersState.getCounterValue(settings.watchedCounterName) ?: return null
        if (currentValue >= settings.maxCounterValue) {
            tripped = true
            return SafetyGuardTrip(
                counterName = settings.watchedCounterName,
                currentValue = currentValue,
                maxValue = settings.maxCounterValue,
                stopOnCap = settings.stopOnCap,
            )
        }

        return null
    }

    fun reset() {
        tripped = false
    }

    companion object {
        internal const val ALERT_EVENT_ID: Long = -10_000L
        internal const val ALERT_ACTION_ID: Long = -10_002L

        fun buildAlertNotificationRequest(trip: SafetyGuardTrip): ActionNotificationRequest {
            val actionNote = if (trip.stopOnCap) {
                "Automation stopped."
            } else {
                "Limit reached."
            }
            return ActionNotificationRequest(
                actionId = ALERT_ACTION_ID,
                eventId = ALERT_EVENT_ID,
                title = "Safety guard triggered",
                message = "Counter '${trip.counterName}' reached ${formatValue(trip.currentValue)} / " +
                    "${formatValue(trip.maxValue)}. $actionNote",
                groupName = "Klick'r Reliability Alerts",
                importance = NotificationManager.IMPORTANCE_HIGH,
            )
        }

        private fun formatValue(value: Double): String =
            if (value.isFinite() && value == floor(value)) value.toLong().toString()
            else value.toString()
    }
}
