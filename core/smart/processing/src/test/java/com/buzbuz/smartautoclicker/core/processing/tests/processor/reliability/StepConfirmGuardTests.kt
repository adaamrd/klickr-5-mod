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

import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.StepConfirmGuard
import com.buzbuz.smartautoclicker.core.processing.data.processor.reliability.StepConfirmResult
import com.buzbuz.smartautoclicker.core.settings.domain.model.StepConfirmSettings

import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [StepConfirmGuard]. */
class StepConfirmGuardTests {

    private val guard = StepConfirmGuard()
    private val enabledSettings = StepConfirmSettings(enabled = true, maxWaitMs = 200L)

    @Test
    fun disabledOrZeroMaxWait_returnsDisabledWithoutCheckingCondition() = runTest {
        var checked = false

        val disabledResult = guard.waitUntilCleared(
            settings = StepConfirmSettings(enabled = false, maxWaitMs = 500L),
            nowMs = { 0L },
            delayFn = { error("delay must not be called") },
            shouldAbort = { false },
            isConditionStillPresent = { checked = true; true },
        )
        val zeroWaitResult = guard.waitUntilCleared(
            settings = StepConfirmSettings(enabled = true, maxWaitMs = 0L),
            nowMs = { 0L },
            delayFn = { error("delay must not be called") },
            shouldAbort = { false },
            isConditionStillPresent = { checked = true; true },
        )

        assertEquals(StepConfirmResult.DISABLED, disabledResult)
        assertEquals(StepConfirmResult.DISABLED, zeroWaitResult)
        assertEquals(false, checked)
    }

    @Test
    fun alreadyCleared_returnsClearedImmediatelyWithoutDelay() = runTest {
        var delayCalls = 0
        val result = guard.waitUntilCleared(
            settings = enabledSettings,
            nowMs = { 100L },
            delayFn = { delayCalls++ },
            shouldAbort = { false },
            isConditionStillPresent = { false },
        )

        assertEquals(StepConfirmResult.CLEARED, result)
        assertEquals(0, delayCalls)
    }

    @Test
    fun clearsAfterPolls_returnsClearedAndCapsFinalDelayToRemainingTime() = runTest {
        var now = 1_000L
        var checks = 0
        val delays = mutableListOf<Long>()

        val result = guard.waitUntilCleared(
            settings = StepConfirmSettings(enabled = true, maxWaitMs = 170L),
            pollIntervalMs = 75L,
            nowMs = { now },
            delayFn = { ms ->
                delays.add(ms)
                now += ms
            },
            shouldAbort = { false },
            isConditionStillPresent = {
                checks++
                checks < 3
            },
        )

        assertEquals(StepConfirmResult.CLEARED, result)
        assertEquals(listOf(75L, 75L), delays)
        assertEquals(3, checks)
    }

    @Test
    fun staysPresentUntilDeadline_returnsTimedOut() = runTest {
        var now = 0L
        val delays = mutableListOf<Long>()

        val result = guard.waitUntilCleared(
            settings = StepConfirmSettings(enabled = true, maxWaitMs = 180L),
            pollIntervalMs = 75L,
            nowMs = { now },
            delayFn = { ms ->
                delays.add(ms)
                now += ms
            },
            shouldAbort = { false },
            isConditionStillPresent = { true },
        )

        assertEquals(StepConfirmResult.TIMED_OUT, result)
        assertEquals(listOf(75L, 75L, 30L), delays)
        assertEquals(180L, now)
    }

    @Test
    fun abortBeforeCheck_returnsAbortedImmediately() = runTest {
        var checks = 0
        val result = guard.waitUntilCleared(
            settings = enabledSettings,
            nowMs = { 0L },
            delayFn = { error("delay must not be called") },
            shouldAbort = { true },
            isConditionStillPresent = { checks++; true },
        )

        assertEquals(StepConfirmResult.ABORTED, result)
        assertEquals(0, checks)
    }

    @Test
    fun abortDuringConditionCheck_returnsAbortedWithoutDelay() = runTest {
        var aborted = false
        var delayed = false

        val result = guard.waitUntilCleared(
            settings = enabledSettings,
            nowMs = { 0L },
            delayFn = { delayed = true },
            shouldAbort = { aborted },
            isConditionStillPresent = {
                aborted = true
                true
            },
        )

        assertEquals(StepConfirmResult.ABORTED, result)
        assertEquals(false, delayed)
    }

    @Test
    fun abortDuringDelay_returnsAbortedWithoutSecondCheck() = runTest {
        var aborted = false
        var checks = 0

        val result = guard.waitUntilCleared(
            settings = enabledSettings,
            pollIntervalMs = 50L,
            nowMs = { 0L },
            delayFn = { aborted = true },
            shouldAbort = { aborted },
            isConditionStillPresent = {
                checks++
                true
            },
        )

        assertEquals(StepConfirmResult.ABORTED, result)
        assertEquals(1, checks)
        assertTrue(aborted)
    }
}
