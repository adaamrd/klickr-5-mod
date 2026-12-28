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
package com.buzbuz.smartautoclicker.core.common.quality.domain

import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager

import com.buzbuz.smartautoclicker.core.base.extensions.safeStartActivity

import java.util.Locale

private val XIAOMI_MANUFACTURERS = setOf("xiaomi", "redmi", "poco")

internal const val MIUI_SECURITY_CENTER_PKG = "com.miui.securitycenter"
internal const val MIUI_AUTOSTART_ACTIVITY = "com.miui.permcenter.autostart.AutoStartManagementActivity"
internal const val MIUI_AUTOSTART_ACTION = "miui.intent.action.OP_AUTO_START"
internal const val MIUI_PERMISSIONS_EDITOR_ACTIVITY = "com.miui.permcenter.permissions.PermissionsEditorActivity"
internal const val MIUI_EXTRA_PACKAGE_NAME = "extra_pkgname"

private const val TAG = "DeviceReliability"

fun isXiaomiDevice(manufacturer: String? = Build.MANUFACTURER): Boolean =
    manufacturer?.lowercase(Locale.ROOT) in XIAOMI_MANUFACTURERS

/**
 * Checks whether [componentName] appears in a colon-separated `ENABLED_ACCESSIBILITY_SERVICES` string.
 * Matches both full (`pkg/pkg.Class`) and short (`pkg/.Class`) flattened forms exactly.
 */
fun isServiceEnabledInSettings(raw: String?, componentName: ComponentName): Boolean {
    if (raw.isNullOrBlank()) return false

    val fullName = componentName.flattenToString()
    val shortName = componentName.flattenToShortString()

    return raw.split(':')
        .asSequence()
        .map { it.trim() }
        .any { entry -> entry.isNotEmpty() && (entry == fullName || entry == shortName) }
}

/**
 * Checks whether the system considers [componentName] enabled via `Settings.Secure` or
 * [AccessibilityManager.getEnabledAccessibilityServiceList].
 */
fun isAccessibilityServiceEnabledInSystem(context: Context, componentName: ComponentName): Boolean {
    val rawEnabledServices = try {
        Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        )
    } catch (ex: Exception) {
        Log.w(TAG, "Unable to read ENABLED_ACCESSIBILITY_SERVICES", ex)
        null
    }

    if (isServiceEnabledInSettings(rawEnabledServices, componentName)) return true

    return try {
        val accessibilityManager = context.getSystemService(AccessibilityManager::class.java) ?: return false
        accessibilityManager
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { info ->
                val serviceInfo = info.resolveInfo?.serviceInfo ?: return@any false
                serviceInfo.packageName == componentName.packageName &&
                    serviceInfo.name == componentName.className
            }
    } catch (ex: Exception) {
        Log.w(TAG, "Unable to query enabled accessibility services", ex)
        false
    }
}

fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val powerManager = context.getSystemService(PowerManager::class.java) ?: return false
    return powerManager.isIgnoringBatteryOptimizations(context.packageName)
}

/** Opens the app details screen (where users can enable "Allow restricted settings"). */
@SuppressLint("UseKtx")
fun openAppDetailsSettings(context: Context): Boolean {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    return context.safeStartActivity(intent)
}

/**
 * Opens battery optimization controls for Klick'r.
 * Requests direct exemption when currently restricted, falling back to the optimization list and then App Info.
 */
@SuppressLint("BatteryLife", "UseKtx")
fun openIgnoreBatteryOptimizationsSettings(context: Context): Boolean {
    if (!isIgnoringBatteryOptimizations(context)) {
        val requestIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        if (context.safeStartActivity(requestIntent)) return true
    }

    val listIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (context.safeStartActivity(listIntent)) return true

    return openAppDetailsSettings(context)
}

/**
 * Opens HyperOS/MIUI Autostart settings with safe fallbacks down to App Info.
 */
fun openHyperOsAutostartSettings(context: Context): Boolean {
    val candidates = listOf(
        Intent()
            .setComponent(ComponentName(MIUI_SECURITY_CENTER_PKG, MIUI_AUTOSTART_ACTIVITY))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        Intent(MIUI_AUTOSTART_ACTION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        Intent()
            .setComponent(ComponentName(MIUI_SECURITY_CENTER_PKG, MIUI_PERMISSIONS_EDITOR_ACTIVITY))
            .putExtra(MIUI_EXTRA_PACKAGE_NAME, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    for (intent in candidates) {
        if (context.safeStartActivity(intent)) return true
    }

    return openAppDetailsSettings(context)
}
