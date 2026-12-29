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
package com.buzbuz.smartautoclicker.core.common.aiagent.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.os.Build

import androidx.test.ext.junit.runners.AndroidJUnit4

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult

import io.mockk.mockk
import io.mockk.verify

import kotlinx.coroutines.test.runTest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.R])
class AndroidSilentScreenshotCaptureTest {

    private val mockService: AccessibilityService = mockk(relaxed = true)

    @Test
    fun capture_apiBelow30_returnsUnsupportedApi() = runTest {
        val capture = AndroidSilentScreenshotCapture(
            clockMs = { 1_000L },
            apiLevel = Build.VERSION_CODES.Q,
            delayFn = {},
            screenshotRequester = { RawScreenshotOutcome.BitmapReady(createBitmap()) },
        )

        val result = capture.capture(mockService)

        assertEquals(ScreenshotCaptureResult.UnsupportedApi(Build.VERSION_CODES.Q), result)
    }

    @Test
    fun capture_nullService_returnsServiceUnavailable() = runTest {
        val capture = AndroidSilentScreenshotCapture(
            clockMs = { 1_000L },
            apiLevel = Build.VERSION_CODES.R,
            delayFn = {},
            screenshotRequester = { RawScreenshotOutcome.BitmapReady(createBitmap()) },
        )

        val result = capture.capture(service = null)

        assertEquals(ScreenshotCaptureResult.ServiceUnavailable, result)
    }

    @Test
    fun capture_withinMinInterval_returnsCachedWithoutReRequesting() = runTest {
        var nowMs = 5_000L
        var requestCount = 0
        val delays = mutableListOf<Long>()
        val firstBitmap = createBitmap(width = 64, height = 32)
        val capture = AndroidSilentScreenshotCapture(
            clockMs = { nowMs },
            apiLevel = Build.VERSION_CODES.R,
            delayFn = { ms -> delays.add(ms) },
            screenshotRequester = {
                requestCount++
                RawScreenshotOutcome.BitmapReady(firstBitmap)
            },
        )

        val first = capture.capture(mockService) as ScreenshotCaptureResult.Success
        assertFalse(first.fromCache)
        assertEquals(1, requestCount)

        nowMs += 400L
        val second = capture.capture(mockService, forceRefresh = false) as ScreenshotCaptureResult.Success
        assertTrue(second.fromCache)
        assertEquals(64, second.width)
        assertEquals(32, second.height)
        assertEquals(1, requestCount)
        assertTrue(delays.isEmpty())
    }

    @Test
    fun capture_withinMinIntervalWithForceRefresh_delaysRemainderAndRefreshes() = runTest {
        var nowMs = 10_000L
        var requestCount = 0
        val delays = mutableListOf<Long>()
        val capture = AndroidSilentScreenshotCapture(
            clockMs = { nowMs },
            apiLevel = Build.VERSION_CODES.R,
            delayFn = { ms ->
                delays.add(ms)
                nowMs += ms
            },
            screenshotRequester = {
                requestCount++
                RawScreenshotOutcome.BitmapReady(createBitmap())
            },
        )

        val first = capture.capture(mockService) as ScreenshotCaptureResult.Success
        assertFalse(first.fromCache)

        nowMs += 300L
        val second = capture.capture(mockService, forceRefresh = true) as ScreenshotCaptureResult.Success
        assertFalse(second.fromCache)
        assertEquals(2, requestCount)
        assertEquals(listOf(700L), delays)
    }

    @Test
    fun capture_rateLimitedWithFreshCache_returnsCacheWithoutRetry() = runTest {
        var nowMs = 1_000L
        var requestCount = 0
        val delays = mutableListOf<Long>()
        val capture = AndroidSilentScreenshotCapture(
            clockMs = { nowMs },
            apiLevel = Build.VERSION_CODES.R,
            delayFn = { ms -> delays.add(ms) },
            screenshotRequester = {
                requestCount++
                if (requestCount == 1) {
                    RawScreenshotOutcome.BitmapReady(createBitmap())
                } else {
                    RawScreenshotOutcome.Error(
                        AndroidSilentScreenshotCapture.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT,
                    )
                }
            },
        )

        val first = capture.capture(mockService) as ScreenshotCaptureResult.Success
        assertFalse(first.fromCache)

        nowMs += 1_500L
        val second = capture.capture(mockService) as ScreenshotCaptureResult.Success
        assertTrue(second.fromCache)
        assertEquals(2, requestCount)
        assertTrue(delays.isEmpty())
    }

    @Test
    fun capture_rateLimitedWithoutFreshCache_retriesOnceAfterBackoffAndSucceeds() = runTest {
        var nowMs = 1_000L
        var requestCount = 0
        val delays = mutableListOf<Long>()
        val capture = AndroidSilentScreenshotCapture(
            clockMs = { nowMs },
            apiLevel = Build.VERSION_CODES.R,
            delayFn = { ms ->
                delays.add(ms)
                nowMs += ms
            },
            screenshotRequester = {
                requestCount++
                if (requestCount == 1) {
                    RawScreenshotOutcome.Error(
                        AndroidSilentScreenshotCapture.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT,
                    )
                } else {
                    RawScreenshotOutcome.BitmapReady(createBitmap(width = 80, height = 40))
                }
            },
        )

        val result = capture.capture(mockService) as ScreenshotCaptureResult.Success
        assertFalse(result.fromCache)
        assertEquals(80, result.width)
        assertEquals(2, requestCount)
        assertEquals(listOf(AndroidSilentScreenshotCapture.RETRY_BACKOFF_MS), delays)
    }

    @Test
    fun capture_rateLimitedTwice_returnsRateLimited() = runTest {
        var nowMs = 1_000L
        var requestCount = 0
        val delays = mutableListOf<Long>()
        val capture = AndroidSilentScreenshotCapture(
            clockMs = { nowMs },
            apiLevel = Build.VERSION_CODES.R,
            delayFn = { ms ->
                delays.add(ms)
                nowMs += ms
            },
            screenshotRequester = {
                requestCount++
                RawScreenshotOutcome.Error(
                    AndroidSilentScreenshotCapture.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT,
                )
            },
        )

        val result = capture.capture(mockService)

        assertEquals(
            ScreenshotCaptureResult.RateLimited(
                AndroidSilentScreenshotCapture.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT,
            ),
            result,
        )
        assertEquals(2, requestCount)
        assertEquals(listOf(AndroidSilentScreenshotCapture.RETRY_BACKOFF_MS), delays)
    }

    @Test
    fun capture_nonRateLimitError_returnsFailedWithoutRetry() = runTest {
        var requestCount = 0
        val capture = AndroidSilentScreenshotCapture(
            clockMs = { 1_000L },
            apiLevel = Build.VERSION_CODES.R,
            delayFn = {},
            screenshotRequester = {
                requestCount++
                RawScreenshotOutcome.Error(5)
            },
        )

        val result = capture.capture(mockService)

        assertTrue(result is ScreenshotCaptureResult.Failed)
        assertEquals(5, (result as ScreenshotCaptureResult.Failed).errorCode)
        assertEquals(1, requestCount)
    }

    @Test
    fun convertAndCloseHardwareBuffer_closesOnSuccessNullAndException() {
        val successBuffer: HardwareBuffer = mockk(relaxed = true)
        val expectedBitmap = createBitmap()
        val successResult = convertAndCloseHardwareBuffer(
            buffer = successBuffer,
            colorSpace = null,
            copyFn = { _, _ -> expectedBitmap },
        )
        assertEquals(expectedBitmap, successResult)
        verify(exactly = 1) { successBuffer.close() }

        val nullBuffer: HardwareBuffer = mockk(relaxed = true)
        val nullResult = convertAndCloseHardwareBuffer(
            buffer = nullBuffer,
            colorSpace = null,
            copyFn = { _, _ -> null },
        )
        assertNull(nullResult)
        verify(exactly = 1) { nullBuffer.close() }

        val throwingBuffer: HardwareBuffer = mockk(relaxed = true)
        var threw = false
        try {
            convertAndCloseHardwareBuffer(
                buffer = throwingBuffer,
                colorSpace = null,
                copyFn = { _, _ -> throw IllegalStateException("copy failure") },
            )
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        verify(exactly = 1) { throwingBuffer.close() }
    }

    @Test
    fun clearCache_removesCachedScreenshot() = runTest {
        val capture = AndroidSilentScreenshotCapture(
            clockMs = { 1_000L },
            apiLevel = Build.VERSION_CODES.R,
            delayFn = {},
            screenshotRequester = { RawScreenshotOutcome.BitmapReady(createBitmap()) },
        )

        capture.capture(mockService)
        assertTrue(capture.getCachedScreenshot() != null)

        capture.clearCache()
        assertNull(capture.getCachedScreenshot())
    }

    private fun createBitmap(width: Int = 16, height: Int = 16): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
}
