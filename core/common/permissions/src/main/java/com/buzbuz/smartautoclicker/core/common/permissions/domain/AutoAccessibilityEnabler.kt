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
package com.buzbuz.smartautoclicker.core.common.permissions.domain

import android.Manifest
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat

import com.buzbuz.smartautoclicker.core.base.data.AppComponentsProvider

import dagger.hilt.android.qualifiers.ApplicationContext

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of attempting to auto-enable Klick'r's accessibility service via `WRITE_SECURE_SETTINGS`. */
sealed interface AutoAccessibilityEnableResult {

    data object Enabled : AutoAccessibilityEnableResult

    data object AlreadyEnabled : AutoAccessibilityEnableResult

    data object Restarted : AutoAccessibilityEnableResult

    data object PermissionMissing : AutoAccessibilityEnableResult

    data class HyperOsSecurityBlocked(
        val guidance: String,
        val errorMessage: String? = null,
    ) : AutoAccessibilityEnableResult

    data class Failed(
        val message: String,
    ) : AutoAccessibilityEnableResult
}

/**
 * Safely appends Klick'r's accessibility service into `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`
 * without removing or overwriting any other enabled accessibility service.
 */
@Singleton
class AutoAccessibilityEnabler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val appComponentsProvider: AppComponentsProvider,
) {

    @VisibleForTesting
    internal var monotonicClockMs: () -> Long = { SystemClock.elapsedRealtime() }

    private val cycleMutex = Mutex()

    @Volatile
    private var lastCycleTimestampMs: Long? = null

    fun hasWriteSecureSettingsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun ensureEnabled(): AutoAccessibilityEnableResult =
        ensureEnabled(AndroidSecureSettingsAccess)

    internal fun ensureEnabled(secureSettings: SecureSettingsAccess): AutoAccessibilityEnableResult {
        if (!hasWriteSecureSettingsPermission()) {
            return AutoAccessibilityEnableResult.PermissionMissing
        }

        val componentName = appComponentsProvider.klickrServiceComponentName
        val resolver = context.contentResolver

        return try {
            val currentEnabled = secureSettings.getString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            )
            val isAccessibilityMasterOn = secureSettings.getInt(
                resolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0,
            ) == 1
            enableWithoutCycle(
                secureSettings = secureSettings,
                resolver = resolver,
                componentName = componentName,
                currentEnabled = currentEnabled,
                isAccessibilityMasterOn = isAccessibilityMasterOn,
            )
        } catch (secEx: SecurityException) {
            Log.w(TAG, "WRITE_SECURE_SETTINGS blocked by system security policy", secEx)
            AutoAccessibilityEnableResult.HyperOsSecurityBlocked(
                guidance = HYPEROS_SECURITY_GUIDANCE,
                errorMessage = secEx.message,
            )
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to auto-enable accessibility service", ex)
            AutoAccessibilityEnableResult.Failed(ex.message ?: ex.javaClass.simpleName)
        }
    }

    suspend fun ensureEnabled(
        forceCycle: Boolean,
        cycleDelayMs: Long = DEFAULT_CYCLE_DELAY_MS,
        cooldownMs: Long = DEFAULT_CYCLE_COOLDOWN_MS,
    ): AutoAccessibilityEnableResult =
        ensureEnabled(
            secureSettings = AndroidSecureSettingsAccess,
            forceCycle = forceCycle,
            cycleDelayMs = cycleDelayMs,
            cooldownMs = cooldownMs,
        )

    internal suspend fun ensureEnabled(
        secureSettings: SecureSettingsAccess,
        forceCycle: Boolean,
        cycleDelayMs: Long = DEFAULT_CYCLE_DELAY_MS,
        cooldownMs: Long = DEFAULT_CYCLE_COOLDOWN_MS,
    ): AutoAccessibilityEnableResult = cycleMutex.withLock {
        if (!hasWriteSecureSettingsPermission()) {
            return@withLock AutoAccessibilityEnableResult.PermissionMissing
        }

        val componentName = appComponentsProvider.klickrServiceComponentName
        val resolver = context.contentResolver

        try {
            val currentEnabled = secureSettings.getString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            )
            val isAccessibilityMasterOn = secureSettings.getInt(
                resolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0,
            ) == 1

            val updatedValue = appendAccessibilityServiceIfAbsent(currentEnabled, componentName)
            if (updatedValue != null || !forceCycle) {
                return@withLock enableWithoutCycle(
                    secureSettings = secureSettings,
                    resolver = resolver,
                    componentName = componentName,
                    currentEnabled = currentEnabled,
                    isAccessibilityMasterOn = isAccessibilityMasterOn,
                    precomputedAppendValue = updatedValue,
                )
            }

            val now = monotonicClockMs()
            val lastCycle = lastCycleTimestampMs
            val inCooldown = cooldownMs > 0L && lastCycle != null && (now - lastCycle) < cooldownMs
            if (inCooldown) {
                return@withLock enableMasterOnlyIfDisabled(
                    secureSettings = secureSettings,
                    resolver = resolver,
                    isAccessibilityMasterOn = isAccessibilityMasterOn,
                )
            }

            val removedValue = removeAccessibilityService(currentEnabled, componentName)
            val wroteRemoved = secureSettings.putString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                removedValue,
            )
            if (!wroteRemoved) {
                return@withLock AutoAccessibilityEnableResult.Failed(
                    "Failed to remove service from ENABLED_ACCESSIBILITY_SERVICES.",
                )
            }
            lastCycleTimestampMs = now

            var restoreFailure: AutoAccessibilityEnableResult? = null
            try {
                delay(cycleDelayMs.coerceAtLeast(0L))
            } finally {
                withContext(NonCancellable) {
                    restoreFailure = restoreServiceAfterCycle(
                        secureSettings = secureSettings,
                        resolver = resolver,
                        componentName = componentName,
                    )
                }
            }

            restoreFailure ?: AutoAccessibilityEnableResult.Restarted
        } catch (cancelEx: CancellationException) {
            throw cancelEx
        } catch (secEx: SecurityException) {
            Log.w(TAG, "WRITE_SECURE_SETTINGS blocked by system security policy", secEx)
            AutoAccessibilityEnableResult.HyperOsSecurityBlocked(
                guidance = HYPEROS_SECURITY_GUIDANCE,
                errorMessage = secEx.message,
            )
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to auto-enable accessibility service", ex)
            AutoAccessibilityEnableResult.Failed(ex.message ?: ex.javaClass.simpleName)
        }
    }

    private fun enableWithoutCycle(
        secureSettings: SecureSettingsAccess,
        resolver: ContentResolver,
        componentName: ComponentName,
        currentEnabled: String?,
        isAccessibilityMasterOn: Boolean,
        precomputedAppendValue: String? = appendAccessibilityServiceIfAbsent(currentEnabled, componentName),
    ): AutoAccessibilityEnableResult {
        if (precomputedAppendValue == null) {
            return enableMasterOnlyIfDisabled(
                secureSettings = secureSettings,
                resolver = resolver,
                isAccessibilityMasterOn = isAccessibilityMasterOn,
            )
        }

        val wroteServices = secureSettings.putString(
            resolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            precomputedAppendValue,
        )
        if (!wroteServices) {
            return AutoAccessibilityEnableResult.Failed(
                "Failed to update ENABLED_ACCESSIBILITY_SERVICES.",
            )
        }

        if (!isAccessibilityMasterOn) {
            val wroteMaster = secureSettings.putInt(
                resolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                1,
            )
            if (!wroteMaster) {
                return AutoAccessibilityEnableResult.Failed(
                    "Failed to enable ACCESSIBILITY_ENABLED.",
                )
            }
        }

        return AutoAccessibilityEnableResult.Enabled
    }

    private fun enableMasterOnlyIfDisabled(
        secureSettings: SecureSettingsAccess,
        resolver: ContentResolver,
        isAccessibilityMasterOn: Boolean,
    ): AutoAccessibilityEnableResult {
        if (isAccessibilityMasterOn) {
            return AutoAccessibilityEnableResult.AlreadyEnabled
        }

        val wroteMaster = secureSettings.putInt(
            resolver,
            Settings.Secure.ACCESSIBILITY_ENABLED,
            1,
        )
        if (!wroteMaster) {
            return AutoAccessibilityEnableResult.Failed(
                "Failed to enable ACCESSIBILITY_ENABLED.",
            )
        }

        return AutoAccessibilityEnableResult.Enabled
    }

    private fun restoreServiceAfterCycle(
        secureSettings: SecureSettingsAccess,
        resolver: ContentResolver,
        componentName: ComponentName,
    ): AutoAccessibilityEnableResult? =
        try {
            var failure: AutoAccessibilityEnableResult? = null
            val latest = secureSettings.getString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            )
            val restored = appendAccessibilityServiceIfAbsent(latest, componentName)
            if (restored != null) {
                val wroteRestored = secureSettings.putString(
                    resolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    restored,
                )
                if (!wroteRestored) {
                    failure = AutoAccessibilityEnableResult.Failed(
                        "Failed to restore ENABLED_ACCESSIBILITY_SERVICES.",
                    )
                }
            }
            val wroteMaster = secureSettings.putInt(
                resolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                1,
            )
            if (!wroteMaster && failure == null) {
                failure = AutoAccessibilityEnableResult.Failed(
                    "Failed to enable ACCESSIBILITY_ENABLED.",
                )
            }
            failure
        } catch (cancelEx: CancellationException) {
            throw cancelEx
        } catch (secEx: SecurityException) {
            Log.w(TAG, "WRITE_SECURE_SETTINGS blocked while restoring accessibility service", secEx)
            AutoAccessibilityEnableResult.HyperOsSecurityBlocked(
                guidance = HYPEROS_SECURITY_GUIDANCE,
                errorMessage = secEx.message,
            )
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to restore accessibility service after cycle", ex)
            AutoAccessibilityEnableResult.Failed(ex.message ?: ex.javaClass.simpleName)
        }
}

/**
 * Pure append-only parser for `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`.
 *
 * Matches both [ComponentName.flattenToString] and [ComponentName.flattenToShortString].
 * Returns `null` if [componentName] is already present; otherwise returns the colon-separated string
 * preserving all existing non-blank services with [ComponentName.flattenToString] appended.
 */
fun appendAccessibilityServiceIfAbsent(
    currentEnabledServices: String?,
    componentName: ComponentName,
): String? {
    val fullName = componentName.flattenToString()
    val shortName = componentName.flattenToShortString()
    val existingServices = parseEnabledServices(currentEnabledServices)

    if (existingServices.any { entry -> entry == fullName || entry == shortName }) {
        return null
    }

    return (existingServices + fullName).joinToString(separator = ":")
}

/**
 * Pure removal helper for `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`.
 *
 * Matches both [ComponentName.flattenToString] and [ComponentName.flattenToShortString],
 * trims/drops blank tokens, and strictly preserves all other enabled services in order.
 */
fun removeAccessibilityService(
    currentEnabledServices: String?,
    componentName: ComponentName,
): String {
    val fullName = componentName.flattenToString()
    val shortName = componentName.flattenToShortString()
    return parseEnabledServices(currentEnabledServices)
        .filterNot { entry -> entry == fullName || entry == shortName }
        .joinToString(separator = ":")
}

private fun parseEnabledServices(raw: String?): List<String> =
    raw
        ?.split(':')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()

internal interface SecureSettingsAccess {
    fun getString(resolver: ContentResolver, name: String): String?
    fun putString(resolver: ContentResolver, name: String, value: String): Boolean
    fun getInt(resolver: ContentResolver, name: String, defaultValue: Int): Int
    fun putInt(resolver: ContentResolver, name: String, value: Int): Boolean
}

private object AndroidSecureSettingsAccess : SecureSettingsAccess {
    override fun getString(resolver: ContentResolver, name: String): String? =
        Settings.Secure.getString(resolver, name)

    override fun putString(resolver: ContentResolver, name: String, value: String): Boolean =
        Settings.Secure.putString(resolver, name, value)

    override fun getInt(resolver: ContentResolver, name: String, defaultValue: Int): Int =
        Settings.Secure.getInt(resolver, name, defaultValue)

    override fun putInt(resolver: ContentResolver, name: String, value: Int): Boolean =
        Settings.Secure.putInt(resolver, name, value)
}

const val HYPEROS_SECURITY_GUIDANCE =
    "On HyperOS/MIUI, open Developer options -> enable \"USB debugging (Security settings)\" and reboot the device before retrying."

private const val DEFAULT_CYCLE_DELAY_MS = 500L
private const val DEFAULT_CYCLE_COOLDOWN_MS = 10_000L
private const val TAG = "AutoAccessibilityEnabler"
