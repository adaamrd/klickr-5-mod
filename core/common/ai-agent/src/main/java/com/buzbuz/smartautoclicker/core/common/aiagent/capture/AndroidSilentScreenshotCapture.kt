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
import android.graphics.ColorSpace
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.SystemClock
import android.view.Display

import androidx.annotation.RequiresApi

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.SilentScreenshotCapture

import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** Raw outcome from a single platform `takeScreenshot` attempt. */
internal sealed interface RawScreenshotOutcome {
    class BitmapReady(val bitmap: Bitmap?) : RawScreenshotOutcome
    data class Error(val errorCode: Int) : RawScreenshotOutcome
}

/** Injectable platform hook allowing deterministic unit tests of rate limiting and retry logic. */
internal fun interface PlatformScreenshotRequester {
    suspend fun request(service: AccessibilityService): RawScreenshotOutcome
}

/**
 * Copies a [HardwareBuffer]-backed screenshot into a software `ARGB_8888` [Bitmap] and
 * unconditionally closes [buffer] in `finally` to prevent native graphic memory leaks.
 */
@RequiresApi(Build.VERSION_CODES.R)
internal fun convertAndCloseHardwareBuffer(
    buffer: HardwareBuffer,
    colorSpace: ColorSpace?,
    copyFn: (HardwareBuffer, ColorSpace?) -> Bitmap? = { hwBuffer, cs ->
        val hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, cs)
        try {
            hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
        } finally {
            hwBitmap?.recycle()
        }
    },
): Bitmap? = try {
    copyFn(buffer, colorSpace)
} finally {
    buffer.close()
}

/**
 * Silent screenshot capture backed by `AccessibilityService.takeScreenshot()` on Android 11+ (API 30+).
 * Enforces the monotonic 1,000 ms floor, caches recent software bitmaps, and retries once on
 * `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT`.
 */
@Singleton
class AndroidSilentScreenshotCapture internal constructor(
    private val clockMs: () -> Long,
    private val apiLevel: Int,
    private val delayFn: suspend (Long) -> Unit,
    private val screenshotRequester: PlatformScreenshotRequester,
) : SilentScreenshotCapture {

    @Inject
    constructor() : this(
        clockMs = { SystemClock.elapsedRealtime() },
        apiLevel = Build.VERSION.SDK_INT,
        delayFn = { ms -> delay(ms) },
        screenshotRequester = PlatformScreenshotRequester { service ->
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                RawScreenshotOutcome.Error(ERROR_UNKNOWN)
            } else {
                Api30ScreenshotCaller.request(service, defaultExecutor)
            }
        },
    )

    private val captureMutex = Mutex()
    private val cacheLock = Any()

    private var cachedEntry: CachedScreenshot? = null
    private var lastRequestElapsedMs: Long = -1L

    override suspend fun capture(
        service: AccessibilityService?,
        forceRefresh: Boolean,
    ): ScreenshotCaptureResult {
        if (apiLevel < Build.VERSION_CODES.R) {
            return ScreenshotCaptureResult.UnsupportedApi(apiLevel)
        }
        if (service == null) {
            return ScreenshotCaptureResult.ServiceUnavailable
        }

        return captureMutex.withLock {
            val now = clockMs()
            val recentCache = getCachedScreenshot(AiAgentDefaults.DEFAULT_SCREENSHOT_CACHE_MAX_AGE_MS)
            val elapsedSinceLast = if (lastRequestElapsedMs < 0L || now < lastRequestElapsedMs) {
                Long.MAX_VALUE
            } else {
                now - lastRequestElapsedMs
            }

            if (elapsedSinceLast < AiAgentDefaults.MIN_SCREENSHOT_INTERVAL_MS) {
                if (!forceRefresh && recentCache != null) {
                    return@withLock recentCache
                }
                val waitMs = AiAgentDefaults.MIN_SCREENSHOT_INTERVAL_MS - elapsedSinceLast
                if (waitMs > 0L) {
                    delayFn(waitMs)
                }
            }

            lastRequestElapsedMs = clockMs()
            when (val firstOutcome = screenshotRequester.request(service)) {
                is RawScreenshotOutcome.BitmapReady -> handleBitmapOutcome(firstOutcome)
                is RawScreenshotOutcome.Error -> handleErrorOutcome(service, firstOutcome.errorCode)
            }
        }
    }

    override fun getCachedScreenshot(maxAgeMs: Long): ScreenshotCaptureResult.Success? {
        if (maxAgeMs < 0L) return null
        return synchronized(cacheLock) {
            val entry = cachedEntry ?: return@synchronized null
            if (entry.bitmap.isRecycled) {
                cachedEntry = null
                return@synchronized null
            }
            val ageMs = clockMs() - entry.capturedAtElapsedMs
            if (ageMs < 0L || ageMs > maxAgeMs) return@synchronized null
            ScreenshotCaptureResult.Success(
                bitmap = entry.bitmap,
                width = entry.width,
                height = entry.height,
                capturedAtElapsedMs = entry.capturedAtElapsedMs,
                fromCache = true,
            )
        }
    }

    override fun clearCache() {
        synchronized(cacheLock) {
            // Do not force-recycle in case a caller is currently encoding a previously returned bitmap.
            cachedEntry = null
        }
    }

    private fun handleBitmapOutcome(outcome: RawScreenshotOutcome.BitmapReady): ScreenshotCaptureResult {
        val bitmap = outcome.bitmap
            ?: return ScreenshotCaptureResult.Failed(ERROR_UNKNOWN, "Failed to copy screenshot hardware buffer")
        val capturedAt = clockMs()
        synchronized(cacheLock) {
            cachedEntry = CachedScreenshot(
                bitmap = bitmap,
                width = bitmap.width,
                height = bitmap.height,
                capturedAtElapsedMs = capturedAt,
            )
        }
        return ScreenshotCaptureResult.Success(
            bitmap = bitmap,
            width = bitmap.width,
            height = bitmap.height,
            capturedAtElapsedMs = capturedAt,
            fromCache = false,
        )
    }

    private suspend fun handleErrorOutcome(
        service: AccessibilityService,
        errorCode: Int,
    ): ScreenshotCaptureResult {
        if (errorCode != ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
            return ScreenshotCaptureResult.Failed(
                errorCode = errorCode,
                message = "takeScreenshot failed with error $errorCode",
            )
        }

        getCachedScreenshot(AiAgentDefaults.DEFAULT_SCREENSHOT_CACHE_MAX_AGE_MS)?.let { return it }

        delayFn(RETRY_BACKOFF_MS)
        lastRequestElapsedMs = clockMs()
        return when (val retryOutcome = screenshotRequester.request(service)) {
            is RawScreenshotOutcome.BitmapReady -> handleBitmapOutcome(retryOutcome)
            is RawScreenshotOutcome.Error -> {
                if (retryOutcome.errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                    ScreenshotCaptureResult.RateLimited(retryOutcome.errorCode)
                } else {
                    ScreenshotCaptureResult.Failed(
                        errorCode = retryOutcome.errorCode,
                        message = "takeScreenshot failed with error ${retryOutcome.errorCode}",
                    )
                }
            }
        }
    }

    private class CachedScreenshot(
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
        val capturedAtElapsedMs: Long,
    )

    @RequiresApi(Build.VERSION_CODES.R)
    private object Api30ScreenshotCaller {
        suspend fun request(
            service: AccessibilityService,
            executor: Executor,
        ): RawScreenshotOutcome = suspendCancellableCoroutine { continuation ->
            val completed = AtomicBoolean(false)

            val callback = object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    if (!completed.compareAndSet(false, true) || !continuation.isActive) {
                        // Coroutine cancelled before callback arrived; close buffer to prevent leak.
                        screenshot.hardwareBuffer.close()
                        return
                    }
                    val bitmap = try {
                        convertAndCloseHardwareBuffer(
                            buffer = screenshot.hardwareBuffer,
                            colorSpace = screenshot.colorSpace,
                        )
                    } catch (_: Exception) {
                        null
                    }
                    if (continuation.isActive) {
                        continuation.resume(RawScreenshotOutcome.BitmapReady(bitmap))
                    }
                }

                override fun onFailure(errorCode: Int) {
                    if (completed.compareAndSet(false, true) && continuation.isActive) {
                        continuation.resume(RawScreenshotOutcome.Error(errorCode))
                    }
                }
            }

            try {
                service.takeScreenshot(Display.DEFAULT_DISPLAY, executor, callback)
            } catch (_: Exception) {
                if (completed.compareAndSet(false, true) && continuation.isActive) {
                    continuation.resume(RawScreenshotOutcome.Error(ERROR_UNKNOWN))
                }
            }
        }
    }

    internal companion object {
        const val ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT = 3
        const val ERROR_UNKNOWN = -1
        const val RETRY_BACKOFF_MS = 1_050L

        private val defaultExecutor: Executor by lazy {
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "ai-agent-screenshot").apply { isDaemon = true }
            }
        }
    }
}
