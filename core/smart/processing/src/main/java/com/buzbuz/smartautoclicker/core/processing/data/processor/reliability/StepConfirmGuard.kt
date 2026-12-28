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

import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings
import kotlinx.coroutines.delay

/** Outcome of waiting for a trigger condition to disappear after executing an event step. */
internal enum class StepConfirmResult {
    DISABLED,
    CLEARED,
    TIMED_OUT,
    ABORTED,
}

/**
 * Bounded wait-until-gone guard preventing duplicate actions while a slow server or animation keeps
 * the trigger condition visible on screen.
 */
internal class StepConfirmGuard {

    suspend fun waitUntilCleared(
        settings: StepConfirmSettings,
        pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
        nowMs: () -> Long = System::currentTimeMillis,
        delayFn: suspend (Long) -> Unit = { delay(it) },
        shouldAbort: () -> Boolean,
        isConditionStillPresent: suspend () -> Boolean,
    ): StepConfirmResult {
        if (!settings.enabled || settings.maxWaitMs <= 0L) {
            return StepConfirmResult.DISABLED
        }

        if (shouldAbort()) return StepConfirmResult.ABORTED

        val startMs = nowMs()
        val safePollMs = pollIntervalMs.coerceAtLeast(1L)

        while (true) {
            if (shouldAbort()) return StepConfirmResult.ABORTED
            if (!isConditionStillPresent()) return StepConfirmResult.CLEARED
            if (shouldAbort()) return StepConfirmResult.ABORTED

            val elapsedMs = (nowMs() - startMs).coerceAtLeast(0L)
            val remainingMs = settings.maxWaitMs - elapsedMs
            if (remainingMs <= 0L) return StepConfirmResult.TIMED_OUT

            delayFn(minOf(safePollMs, remainingMs))
            if (shouldAbort()) return StepConfirmResult.ABORTED
        }
    }

    companion object {
        const val DEFAULT_POLL_INTERVAL_MS: Long = 75L
    }
}
