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
package com.buzbuz.smartautoclicker.core.common.adb.auth.wireless

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult

/** Builds, validates, and parses the Wireless Debugging shell grant commands. */
internal object AdbGrantCommands {

    const val HYPER_OS_SECURITY_GUIDANCE =
        "HyperOS blocked this permission grant. Open Developer options, enable " +
            "\"USB debugging (Security settings)\" (requires a signed-in Mi account on " +
            "Xiaomi/POCO/Redmi), reboot the device, then retry."

    private const val EXIT_MARKER_PREFIX = "__EXIT_"
    private const val EXIT_MARKER_MIDDLE = "__:"
    private const val PAIR_CODE_LENGTH = 6

    private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z0-9_.]+$")
    private val EXIT_MARKER_REGEX = Regex("^${EXIT_MARKER_PREFIX}(\\d+)${EXIT_MARKER_MIDDLE}(\\d+)$")

    private val HYPER_OS_ERROR_MARKERS = listOf(
        "securityexception",
        "grant_runtime_permissions",
        "permission denial",
        "operation not allowed",
        "not allowed",
        "is not changeable",
    )

    fun isValidPackageName(packageName: String): Boolean =
        PACKAGE_NAME_REGEX.matches(packageName)

    fun buildCommands(packageName: String): List<String> {
        require(isValidPackageName(packageName)) { "Invalid package name: $packageName" }
        return listOf(
            "pm grant $packageName android.permission.WRITE_SECURE_SETTINGS",
            "appops set $packageName ACCESS_RESTRICTED_SETTINGS allow",
            "appops set $packageName RUN_ANY_IN_BACKGROUND allow",
            "appops set $packageName PROJECT_MEDIA allow",
        )
    }

    /**
     * Produces a shell script sent over `openStream("shell:")` stdin so we avoid long destination
     * strings (which trigger a `BufferOverflowException` in `libadb-android:3.1.1`).
     */
    fun buildShellScript(packageName: String): String {
        val commands = buildCommands(packageName)
        return buildString {
            commands.forEachIndexed { index, command ->
                append(command)
                append(" 2>&1\n")
                append("echo \"")
                append(EXIT_MARKER_PREFIX)
                append(index)
                append(EXIT_MARKER_MIDDLE)
                append("\$?\"\n")
            }
            append("exit\n")
        }
    }

    fun countParsedExitMarkers(rawOutput: String, expectedCount: Int): Int {
        val seenIndices = mutableSetOf<Int>()
        rawOutput.lineSequence().forEach { line ->
            val match = EXIT_MARKER_REGEX.matchEntire(line.trim()) ?: return@forEach
            val index = match.groupValues[1].toIntOrNull() ?: return@forEach
            if (index in 0 until expectedCount) {
                seenIndices.add(index)
            }
        }
        return seenIndices.size
    }

    fun parseResult(rawOutput: String, expectedCommandCount: Int): PrivilegeGrantResult {
        val exitCodes = mutableMapOf<Int, Int>()
        val cleanedLines = mutableListOf<String>()

        rawOutput.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trimEnd('\r')
            val match = EXIT_MARKER_REGEX.matchEntire(trimmed.trim())
            if (match != null) {
                val index = match.groupValues[1].toIntOrNull()
                val code = match.groupValues[2].toIntOrNull()
                if (index != null && code != null && index in 0 until expectedCommandCount) {
                    exitCodes[index] = code
                }
            } else if (!trimmed.contains("echo \"${EXIT_MARKER_PREFIX}")) {
                cleanedLines.add(trimmed)
            }
        }

        val cleanedOutput = cleanedLines.joinToString("\n").trim()
        val firstNonZeroExit = (0 until expectedCommandCount)
            .mapNotNull { index -> exitCodes[index]?.takeIf { it != 0 } }
            .firstOrNull()

        if (isHyperOsSecurityBlock(cleanedOutput)) {
            return PrivilegeGrantResult.HyperOsSecurityBlocked(
                guidance = HYPER_OS_SECURITY_GUIDANCE,
                stdout = cleanedOutput,
                exitCode = firstNonZeroExit,
            )
        }

        if (exitCodes.size < expectedCommandCount) {
            return PrivilegeGrantResult.Failed(
                message = "ADB shell closed before all grant commands finished (${exitCodes.size}/$expectedCommandCount).",
                stdout = cleanedOutput,
                exitCode = firstNonZeroExit,
            )
        }

        if (firstNonZeroExit != null) {
            val detail = cleanedOutput.ifBlank { "Exit code $firstNonZeroExit" }
            return PrivilegeGrantResult.Failed(
                message = "Grant command failed ($detail).",
                stdout = cleanedOutput,
                exitCode = firstNonZeroExit,
            )
        }

        return PrivilegeGrantResult.Success(
            stdout = cleanedOutput,
            exitCode = 0,
        )
    }

    fun isHyperOsSecurityBlock(output: String): Boolean {
        if (output.isBlank()) return false
        val normalized = output.lowercase()
        return HYPER_OS_ERROR_MARKERS.any { marker -> normalized.contains(marker) }
    }

    fun normalizePairCode(rawCode: String): String? {
        val stripped = rawCode.filterNot { ch -> ch.isWhitespace() || ch == '-' }
        if (stripped.length != PAIR_CODE_LENGTH) return null
        if (!stripped.all { ch -> ch in '0'..'9' }) return null
        return stripped
    }
}
