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
package com.buzbuz.smartautoclicker.aiagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Handler
import android.os.Looper

import com.buzbuz.smartautoclicker.SmartAutoClickerService
import com.buzbuz.smartautoclicker.core.base.extensions.safeStartActivity
import com.buzbuz.smartautoclicker.core.common.accessibility.domain.LocalAccessibilityServiceConnection
import com.buzbuz.smartautoclicker.core.common.actions.AndroidActionExecutor
import com.buzbuz.smartautoclicker.core.common.actions.GESTURE_DURATION_MAX_VALUE
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentDeviceController
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.BridgeCommand
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.RenderedSomImage
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenSize
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.ScreenshotCaptureResult
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.SetOfMarkRenderer
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.SilentScreenshotCapture
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiNodeElement
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshot
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.UiTreeSnapshotter
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfigManager
import com.buzbuz.smartautoclicker.localservice.LocalService

import kotlinx.coroutines.suspendCancellableCoroutine

import org.json.JSONObject

import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

import kotlin.coroutines.resume

/**
 * Live [AgentDeviceController] implementation backed by an active [SmartAutoClickerService].
 * Holds the service via [WeakReference] to avoid leaking the AccessibilityService instance.
 */
class ServiceAgentDeviceController(
    service: SmartAutoClickerService,
    private val silentScreenshotCapture: SilentScreenshotCapture,
    private val uiTreeSnapshotter: UiTreeSnapshotter,
    private val setOfMarkRenderer: SetOfMarkRenderer,
    private val actionExecutor: AndroidActionExecutor,
    private val displayConfigManager: DisplayConfigManager,
    private val localServiceConnection: LocalAccessibilityServiceConnection,
) : AgentDeviceController {

    private val serviceRef = WeakReference(service)
    private val ownPackageName: String = service.applicationContext.packageName
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun isServiceConnected(): Boolean = serviceRef.get() != null

    override fun getScreenSize(): ScreenSize {
        val point = try {
            displayConfigManager.displayConfig.sizePx
        } catch (_: Throwable) {
            null
        }
        if (point != null && point.x > 0 && point.y > 0) {
            return ScreenSize(point.x, point.y)
        }
        val metrics = serviceRef.get()?.resources?.displayMetrics
        val width = metrics?.widthPixels ?: 0
        val height = metrics?.heightPixels ?: 0
        return ScreenSize(width.coerceAtLeast(1), height.coerceAtLeast(1))
    }

    override fun getOwnPackageName(): String = ownPackageName

    override suspend fun captureScreenshot(forceRefresh: Boolean): ScreenshotCaptureResult =
        silentScreenshotCapture.capture(serviceRef.get(), forceRefresh)

    override fun captureUiTree(): UiTreeSnapshot {
        val size = getScreenSize()
        return uiTreeSnapshotter.capture(
            service = serviceRef.get(),
            ownPackageName = ownPackageName,
            screenWidth = size.width,
            screenHeight = size.height,
        )
    }

    override fun renderSom(bitmap: Bitmap, nodes: List<UiNodeElement>): RenderedSomImage =
        setOfMarkRenderer.render(bitmap, nodes)

    override suspend fun tap(x: Int, y: Int, durationMs: Long): Boolean {
        val service = serviceRef.get() ?: return false
        val size = getScreenSize()
        val safeX = clampCoord(x, size.width)
        val safeY = clampCoord(y, size.height)
        val safeDuration = durationMs.coerceIn(1L, GESTURE_DURATION_MAX_VALUE)
        val path = Path().apply {
            moveTo(safeX, safeY)
        }
        val gesture = try {
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, safeDuration))
                .build()
        } catch (_: Throwable) {
            return false
        }
        return dispatchGestureSuspend(service, gesture)
    }

    override suspend fun swipe(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long,
    ): Boolean {
        val service = serviceRef.get() ?: return false
        val size = getScreenSize()
        val safeStartX = clampCoord(startX, size.width)
        val safeStartY = clampCoord(startY, size.height)
        val safeEndX = clampCoord(endX, size.width)
        val safeEndY = clampCoord(endY, size.height)
        val safeDuration = durationMs.coerceIn(1L, GESTURE_DURATION_MAX_VALUE)
        val path = Path().apply {
            moveTo(safeStartX, safeStartY)
            lineTo(safeEndX, safeEndY)
        }
        val gesture = try {
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0L, safeDuration))
                .build()
        } catch (_: Throwable) {
            return false
        }
        return dispatchGestureSuspend(service, gesture)
    }

    override fun typeText(text: String, submit: Boolean): Boolean {
        if (serviceRef.get() == null) return false
        return try {
            actionExecutor.writeTextOnFocusedItem(text, submit)
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun performBack(): Boolean =
        performGlobalActionCompat(AccessibilityService.GLOBAL_ACTION_BACK)

    override fun performHome(): Boolean =
        performGlobalActionCompat(AccessibilityService.GLOBAL_ACTION_HOME)

    override fun performRecents(): Boolean =
        performGlobalActionCompat(AccessibilityService.GLOBAL_ACTION_RECENTS)

    override fun launchApp(packageName: String): Boolean {
        val service = serviceRef.get() ?: return false
        val trimmed = packageName.trim()
        if (trimmed.isEmpty()) return false
        val launchIntent = try {
            service.packageManager.getLaunchIntentForPackage(trimmed)
        } catch (_: Throwable) {
            null
        } ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return service.safeStartActivity(launchIntent)
    }

    override fun controlScenario(command: BridgeCommand): Boolean {
        val localService = localServiceConnection.getLocalService() as? LocalService ?: return false
        if (!localService.isStarted) return false
        when (command) {
            BridgeCommand.PLAY -> localService.playFromBridge()
            BridgeCommand.PAUSE -> localService.pauseFromBridge()
            BridgeCommand.STOP -> runOnMain { localService.stopScenario() }
        }
        return true
    }

    override fun getScenarioStatusJson(): String {
        val localService = localServiceConnection.getLocalService() as? LocalService
            ?: return JSONObject()
                .put("serviceStarted", false)
                .put("isSmartLoaded", false)
                .put("isRunning", false)
                .toString()
        return localService.getBridgeStatusJson()
    }

    private fun performGlobalActionCompat(action: Int): Boolean {
        if (serviceRef.get() == null) return false
        return try {
            actionExecutor.performGlobalAction(action)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun dispatchGestureSuspend(
        service: SmartAutoClickerService,
        gesture: GestureDescription,
    ): Boolean = suspendCancellableCoroutine { continuation ->
        val completed = AtomicBoolean(false)
        val finish: (Boolean) -> Unit = { result ->
            if (completed.compareAndSet(false, true) && continuation.isActive) {
                continuation.resume(result)
            }
        }
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                finish(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                finish(false)
            }
        }
        val accepted = try {
            service.dispatchGesture(gesture, callback, mainHandler)
        } catch (_: Throwable) {
            false
        }
        if (!accepted) {
            finish(false)
        }
        continuation.invokeOnCancellation {
            completed.set(true)
        }
    }

    private fun clampCoord(value: Int, size: Int): Float {
        val maxCoord = (size - 1).coerceAtLeast(0)
        return value.coerceIn(0, maxCoord).toFloat()
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }
}
