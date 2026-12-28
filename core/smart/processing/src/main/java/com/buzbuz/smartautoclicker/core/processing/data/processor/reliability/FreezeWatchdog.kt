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
import android.graphics.Bitmap
import com.buzbuz.smartautoclicker.core.common.actions.model.ActionNotificationRequest
import com.buzbuz.smartautoclicker.core.settings.domain.model.FreezeWatchdogSettings

/**
 * Trigger emitted once per stalled screen episode when [FreezeWatchdog] detects unchanged pixels
 * for at least [FreezeWatchdogSettings.timeoutSeconds].
 */
internal data class WatchdogTrigger(
    val frozenDurationMs: Long,
    val recoveryGroupId: Long,
    val pauseOnFreeze: Boolean,
)

/**
 * Detects stalled screen frames using a zero-allocation 64-bit FNV-1a hash over a sampled 16×16
 * pixel grid. Fires once per freeze episode until the frame hash changes or [reset] is called.
 */
internal class FreezeWatchdog {

    private var lastHash: Long? = null
    private var lastChangeTimeMs: Long = 0L
    private var triggered: Boolean = false

    val isTriggered: Boolean
        get() = triggered

    fun evaluate(
        bitmap: Bitmap,
        nowMs: Long,
        settings: FreezeWatchdogSettings,
    ): WatchdogTrigger? {
        if (!settings.enabled || settings.timeoutSeconds <= 0) {
            reset()
            return null
        }

        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return null
        }

        val hash = computeGridHash(bitmap.width, bitmap.height) { x, y -> bitmap.getPixel(x, y) }
        return evaluateHash(hash, nowMs, settings)
    }

    fun evaluateHash(
        hash: Long,
        nowMs: Long,
        settings: FreezeWatchdogSettings,
    ): WatchdogTrigger? {
        if (!settings.enabled || settings.timeoutSeconds <= 0) {
            reset()
            return null
        }

        if (lastHash == null || lastHash != hash) {
            lastHash = hash
            lastChangeTimeMs = nowMs
            triggered = false
            return null
        }

        if (triggered) return null

        if (nowMs < lastChangeTimeMs) {
            lastChangeTimeMs = nowMs
            return null
        }

        val elapsedMs = nowMs - lastChangeTimeMs
        val timeoutMs = settings.timeoutSeconds.toLong() * 1_000L
        if (elapsedMs >= timeoutMs) {
            triggered = true
            return WatchdogTrigger(
                frozenDurationMs = elapsedMs,
                recoveryGroupId = settings.recoveryGroupId,
                pauseOnFreeze = settings.pauseOnFreeze,
            )
        }

        return null
    }

    fun reset() {
        lastHash = null
        lastChangeTimeMs = 0L
        triggered = false
    }

    companion object {
        internal const val GRID_SIZE: Int = 16
        internal const val ALERT_EVENT_ID: Long = -10_000L
        internal const val ALERT_ACTION_ID: Long = -10_001L

        // Standard 64-bit FNV-1a offset basis (0xcbf29ce484222325) in signed two's complement form.
        private const val FNV1A_64_OFFSET_BASIS: Long = -0x340d631b7bdddcdbL
        private const val FNV1A_64_PRIME: Long = 0x100000001b3L

        fun computeGridHash(
            width: Int,
            height: Int,
            pixelAt: (x: Int, y: Int) -> Int,
        ): Long {
            if (width <= 0 || height <= 0) return 0L

            var hash = FNV1A_64_OFFSET_BASIS
            for (gy in 0 until GRID_SIZE) {
                val y = ((gy.toLong() * (height - 1)) / (GRID_SIZE - 1)).toInt()
                for (gx in 0 until GRID_SIZE) {
                    val x = ((gx.toLong() * (width - 1)) / (GRID_SIZE - 1)).toInt()
                    val argb = pixelAt(x, y)
                    hash = hash xor ((argb and 0xFF).toLong())
                    hash *= FNV1A_64_PRIME
                    hash = hash xor (((argb ushr 8) and 0xFF).toLong())
                    hash *= FNV1A_64_PRIME
                    hash = hash xor (((argb ushr 16) and 0xFF).toLong())
                    hash *= FNV1A_64_PRIME
                    hash = hash xor (((argb ushr 24) and 0xFF).toLong())
                    hash *= FNV1A_64_PRIME
                }
            }
            return hash
        }

        fun buildAlertNotificationRequest(trigger: WatchdogTrigger): ActionNotificationRequest {
            val seconds = trigger.frozenDurationMs / 1_000L
            val actionNote = if (trigger.pauseOnFreeze) {
                "Automation paused."
            } else {
                "Recovery group triggered."
            }
            return ActionNotificationRequest(
                actionId = ALERT_ACTION_ID,
                eventId = ALERT_EVENT_ID,
                title = "Freeze watchdog triggered",
                message = "Screen unchanged for ${seconds}s. $actionNote",
                groupName = "Klick'r Reliability Alerts",
                importance = NotificationManager.IMPORTANCE_HIGH,
            )
        }
    }
}
