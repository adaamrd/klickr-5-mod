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
package com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku

import android.os.Bundle
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService executed in a separate shell-privileged process.
 *
 * Instantiated reflectively by Shizuku via its no-arg constructor; do NOT declare this class as a
 * `<service>` in `AndroidManifest.xml`.
 */
class ShizukuShellUserService() : IShizukuShellService.Stub() {

    override fun runCommand(command: String?): Bundle {
        val output = executeShellCommand(command.orEmpty())
        return Bundle().apply {
            putInt(KEY_EXIT_CODE, output.exitCode)
            putString(KEY_STDOUT, output.stdout)
            putString(KEY_STDERR, output.stderr)
        }
    }

    override fun destroy() {
        exitProcess(0)
    }

    data class CommandOutput(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
    )

    companion object {
        const val KEY_EXIT_CODE: String = "exitCode"
        const val KEY_STDOUT: String = "stdout"
        const val KEY_STDERR: String = "stderr"

        const val SHIZUKU_PACKAGE_NAME: String = "moe.shizuku.privileged.api"
        const val USER_SERVICE_PROCESS_SUFFIX: String = "shizuku_grant"
        const val USER_SERVICE_TAG: String = "klickr_shizuku_grant"
        const val USER_SERVICE_VERSION: Int = 1

        const val HYPER_OS_SECURITY_GUIDANCE: String =
            "HyperOS blocked permission grant. Enable Developer options > USB debugging " +
                "(Security settings), reboot the device, and retry. If the block persists, " +
                "run the grant commands from ADB or aShell You."

        private const val MAX_OUTPUT_BYTES: Int = 64 * 1024
        private const val STREAM_JOIN_TIMEOUT_MS: Long = 2_000L
        private const val READ_BUFFER_SIZE: Int = 4 * 1024

        internal val SAFE_PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*$")
        internal val SYNC_FILE_NAME_REGEX = Regex("""^[A-Za-z0-9._-]{1,80}$""")

        private const val WRITE_SECURE_SETTINGS_PERMISSION = "android.permission.WRITE_SECURE_SETTINGS"
        private const val MIN_SOURCE_USER_ID = 0
        private const val MIN_SECONDARY_USER_ID = 1
        private const val MAX_USER_ID = 99_999

        private val ALLOWED_CHARS_REGEX = Regex("""^[A-Za-z0-9._/\- ]+$""")
        private val SYNC_DIR_REGEX = Regex("""^/storage/emulated/(\d{1,5})/Download/KlickrSync$""")
        private val SYNC_FILE_PATH_REGEX =
            Regex("""^/storage/emulated/(\d{1,5})/Download/KlickrSync/([A-Za-z0-9._-]{1,80})$""")

        private val ALLOWED_APPOPS = setOf(
            "ACCESS_RESTRICTED_SETTINGS",
            "RUN_ANY_IN_BACKGROUND",
            "PROJECT_MEDIA",
        )

        val CORE_GRANT_TYPES: List<GrantCommandType> = listOf(
            GrantCommandType.WRITE_SECURE_SETTINGS,
            GrantCommandType.ACCESS_RESTRICTED_SETTINGS,
            GrantCommandType.RUN_ANY_IN_BACKGROUND,
        )

        val OPTIONAL_GRANT_TYPES: List<GrantCommandType> = listOf(
            GrantCommandType.PROJECT_MEDIA,
        )

        private val HYPER_OS_BLOCK_MARKERS = listOf(
            "securityexception",
            "grant_runtime_permissions",
            "permission denial",
            "not allowed",
        )

        /** Trims and validates [packageName] against [SAFE_PACKAGE_NAME_REGEX]. */
        internal fun sanitizePackageName(packageName: String): String {
            val sanitized = packageName.trim()
            require(SAFE_PACKAGE_NAME_REGEX.matches(sanitized)) {
                "Invalid package name: $packageName"
            }
            return sanitized
        }

        /** Strictly validates a sync filename (no traversal, slashes, whitespace, or metacharacters). */
        internal fun isValidSyncFileName(fileName: String): Boolean {
            if (fileName == "." || fileName == ".." || fileName.contains("..")) return false
            return SYNC_FILE_NAME_REGEX.matches(fileName)
        }

        /**
         * Parses and strictly validates an allowlisted command into an argv token list for direct
         * `ProcessBuilder(argv)` execution (never `sh -c`). Returns `null` for any unrecognized or
         * unsafe command string.
         */
        internal fun parseAllowlistedCommand(command: String): List<String>? {
            if (command.isEmpty() || !ALLOWED_CHARS_REGEX.matches(command)) return null
            val tokens = command.split(' ')
            if (tokens.any { it.isEmpty() }) return null

            return when (tokens.size) {
                3 -> when {
                    tokens[0] == "pm" && tokens[1] == "list" && tokens[2] == "users" -> tokens
                    tokens[0] == "mkdir" && tokens[1] == "-p" -> {
                        val match = SYNC_DIR_REGEX.matchEntire(tokens[2]) ?: return null
                        parseUserId(match.groupValues[1], MIN_SECONDARY_USER_ID, MAX_USER_ID)
                            ?: return null
                        tokens
                    }
                    else -> null
                }

                4 -> when {
                    tokens[0] == "pm" &&
                        tokens[1] == "grant" &&
                        SAFE_PACKAGE_NAME_REGEX.matches(tokens[2]) &&
                        tokens[3] == WRITE_SECURE_SETTINGS_PERMISSION -> tokens

                    tokens[0] == "cp" && tokens[1] == "-f" -> {
                        val srcMatch = SYNC_FILE_PATH_REGEX.matchEntire(tokens[2]) ?: return null
                        val dstMatch = SYNC_FILE_PATH_REGEX.matchEntire(tokens[3]) ?: return null
                        val srcUser = parseUserId(srcMatch.groupValues[1], MIN_SOURCE_USER_ID, MAX_USER_ID)
                            ?: return null
                        val dstUser = parseUserId(dstMatch.groupValues[1], MIN_SECONDARY_USER_ID, MAX_USER_ID)
                            ?: return null
                        val srcFile = srcMatch.groupValues[2]
                        val dstFile = dstMatch.groupValues[2]
                        if (srcUser == dstUser) return null
                        if (!isValidSyncFileName(srcFile) || srcFile != dstFile) return null
                        tokens
                    }

                    else -> null
                }

                5 -> when {
                    tokens[0] == "pm" &&
                        tokens[1] == "install-existing" &&
                        tokens[2] == "--user" &&
                        parseUserId(tokens[3], MIN_SECONDARY_USER_ID, MAX_USER_ID) != null &&
                        SAFE_PACKAGE_NAME_REGEX.matches(tokens[4]) -> tokens

                    tokens[0] == "appops" &&
                        tokens[1] == "set" &&
                        SAFE_PACKAGE_NAME_REGEX.matches(tokens[2]) &&
                        tokens[3] in ALLOWED_APPOPS &&
                        tokens[4] == "allow" -> tokens

                    else -> null
                }

                6 -> if (tokens[0] == "pm" &&
                    tokens[1] == "grant" &&
                    tokens[2] == "--user" &&
                    parseUserId(tokens[3], MIN_SECONDARY_USER_ID, MAX_USER_ID) != null &&
                    SAFE_PACKAGE_NAME_REGEX.matches(tokens[4]) &&
                    tokens[5] == WRITE_SECURE_SETTINGS_PERMISSION
                ) {
                    tokens
                } else {
                    null
                }

                7 -> if (tokens[0] == "appops" &&
                    tokens[1] == "set" &&
                    tokens[2] == "--user" &&
                    parseUserId(tokens[3], MIN_SECONDARY_USER_ID, MAX_USER_ID) != null &&
                    SAFE_PACKAGE_NAME_REGEX.matches(tokens[4]) &&
                    tokens[5] in ALLOWED_APPOPS &&
                    tokens[6] == "allow"
                ) {
                    tokens
                } else {
                    null
                }

                else -> null
            }
        }

        private fun parseUserId(token: String, min: Int, max: Int): Int? {
            if (token.isEmpty() || !token.all { it in '0'..'9' }) return null
            if (token.length > 1 && token.startsWith('0')) return null
            val parsed = token.toIntOrNull() ?: return null
            return parsed.takeIf { it in min..max }
        }

        /** Builds a single allowlisted privileged grant command scoped to [packageName]. */
        fun buildGrantCommand(packageName: String, type: GrantCommandType): String {
            val sanitized = sanitizePackageName(packageName)
            return when (type) {
                GrantCommandType.WRITE_SECURE_SETTINGS ->
                    "pm grant $sanitized $WRITE_SECURE_SETTINGS_PERMISSION"
                GrantCommandType.ACCESS_RESTRICTED_SETTINGS ->
                    "appops set $sanitized ACCESS_RESTRICTED_SETTINGS allow"
                GrantCommandType.RUN_ANY_IN_BACKGROUND ->
                    "appops set $sanitized RUN_ANY_IN_BACKGROUND allow"
                GrantCommandType.PROJECT_MEDIA ->
                    "appops set $sanitized PROJECT_MEDIA allow"
            }
        }

        /** Builds all privileged grant commands (core + optional) scoped to [packageName]. */
        fun buildGrantCommands(packageName: String): List<String> =
            GrantCommandType.entries.map { buildGrantCommand(packageName, it) }

        /** Builds the 3 required core grant commands scoped to [packageName]. */
        fun buildCoreGrantCommands(packageName: String): List<String> =
            CORE_GRANT_TYPES.map { buildGrantCommand(packageName, it) }

        /** Builds optional best-effort grant commands (e.g. `PROJECT_MEDIA`) scoped to [packageName]. */
        fun buildOptionalGrantCommands(packageName: String): List<String> =
            OPTIONAL_GRANT_TYPES.map { buildGrantCommand(packageName, it) }

        /**
         * Executes an allowlisted [command] directly via tokenized `ProcessBuilder(argv)` without
         * invoking `sh -c`, draining stdout and stderr concurrently to avoid deadlock.
         */
        fun executeShellCommand(command: String): CommandOutput {
            if (command.isBlank()) {
                return CommandOutput(
                    exitCode = -1,
                    stdout = "",
                    stderr = "Command must not be blank.",
                )
            }

            val argv = parseAllowlistedCommand(command)
                ?: return CommandOutput(
                    exitCode = -1,
                    stdout = "",
                    stderr = "Command rejected by allowlist.",
                )

            var process: Process? = null
            return try {
                val started = ProcessBuilder(argv)
                    .redirectErrorStream(false)
                    .start()
                process = started

                var stdout = ""
                var stderr = ""

                val stdoutThread = Thread {
                    stdout = readAndDrainStream(started.inputStream)
                }.apply {
                    name = "shizuku-cmd-stdout"
                    isDaemon = true
                    start()
                }

                val stderrThread = Thread {
                    stderr = readAndDrainStream(started.errorStream)
                }.apply {
                    name = "shizuku-cmd-stderr"
                    isDaemon = true
                    start()
                }

                val exitCode = started.waitFor()
                stdoutThread.join(STREAM_JOIN_TIMEOUT_MS)
                stderrThread.join(STREAM_JOIN_TIMEOUT_MS)

                CommandOutput(exitCode = exitCode, stdout = stdout, stderr = stderr)
            } catch (ex: InterruptedException) {
                Thread.currentThread().interrupt()
                process?.destroy()
                CommandOutput(
                    exitCode = -1,
                    stdout = "",
                    stderr = ex.message ?: "Command interrupted.",
                )
            } catch (t: Throwable) {
                CommandOutput(
                    exitCode = -1,
                    stdout = "",
                    stderr = t.message ?: t.javaClass.simpleName,
                )
            }
        }

        /** Unpacks a [Bundle] returned by [IShizukuShellService.runCommand] into [CommandOutput]. */
        fun commandOutputFromBundle(bundle: Bundle?): CommandOutput {
            if (bundle == null) {
                return CommandOutput(
                    exitCode = -1,
                    stdout = "",
                    stderr = "Null response from Shizuku UserService.",
                )
            }
            return CommandOutput(
                exitCode = bundle.getInt(KEY_EXIT_CODE, -1),
                stdout = bundle.getString(KEY_STDOUT).orEmpty(),
                stderr = bundle.getString(KEY_STDERR).orEmpty(),
            )
        }

        /** Checks whether combined command output indicates a HyperOS/Android permission block. */
        fun isHyperOsSecurityBlocked(stdout: String, stderr: String): Boolean {
            val combined = "$stdout\n$stderr".lowercase()
            return HYPER_OS_BLOCK_MARKERS.any { marker -> combined.contains(marker) }
        }

        /** Classifies the sequential outputs of the privilege grant commands into a [PrivilegeGrantResult]. */
        fun classifyCommandResults(results: List<CommandOutput>): PrivilegeGrantResult {
            if (results.isEmpty()) {
                return PrivilegeGrantResult.Failed(message = "No privilege grant commands executed.")
            }

            val combinedStdout = results.joinNonBlank { it.stdout }
            val combinedStderr = results.joinNonBlank { it.stderr }

            val blockedResult = results.firstOrNull { output ->
                (output.exitCode != 0 && isHyperOsSecurityBlocked(output.stdout, output.stderr)) ||
                    (output.stderr.isNotBlank() && isHyperOsSecurityBlocked("", output.stderr))
            }
            if (blockedResult != null) {
                return PrivilegeGrantResult.HyperOsSecurityBlocked(
                    guidance = HYPER_OS_SECURITY_GUIDANCE,
                    stdout = combinedStdout,
                    stderr = combinedStderr,
                    exitCode = blockedResult.exitCode,
                )
            }

            val firstFailure = results.firstOrNull { it.exitCode != 0 }
            if (firstFailure != null) {
                val detail = combinedStderr.ifBlank { combinedStdout }.ifBlank {
                    "Command exited with code ${firstFailure.exitCode}."
                }
                return PrivilegeGrantResult.Failed(
                    message = detail,
                    stdout = combinedStdout,
                    stderr = combinedStderr,
                    exitCode = firstFailure.exitCode,
                )
            }

            return PrivilegeGrantResult.Success(
                stdout = combinedStdout,
                stderr = combinedStderr,
                exitCode = 0,
            )
        }

        /**
         * Classifies core privilege grant outputs together with optional best-effort outputs
         * (such as `PROJECT_MEDIA`). Optional failures—including `SecurityException` or
         * OEM restrictions—never fail the batch when all core grants succeed.
         */
        fun classifyBatchGrantResults(
            coreResults: List<CommandOutput>,
            optionalResults: List<CommandOutput>,
        ): PrivilegeGrantResult {
            val coreClassification = classifyCommandResults(coreResults)
            if (coreClassification !is PrivilegeGrantResult.Success) {
                return coreClassification
            }

            val allResults = coreResults + optionalResults
            return PrivilegeGrantResult.Success(
                stdout = allResults.joinNonBlank { it.stdout },
                stderr = allResults.joinNonBlank { it.stderr },
                exitCode = 0,
            )
        }

        private fun List<CommandOutput>.joinNonBlank(selector: (CommandOutput) -> String): String =
            map(selector).filter { it.isNotBlank() }.joinToString(separator = "\n")

        private fun readAndDrainStream(stream: InputStream): String {
            val buffer = ByteArray(READ_BUFFER_SIZE)
            val captured = ByteArrayOutputStream()
            try {
                stream.use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        val remaining = MAX_OUTPUT_BYTES - captured.size()
                        if (remaining > 0) {
                            captured.write(buffer, 0, minOf(read, remaining))
                        }
                    }
                }
            } catch (_: Throwable) {
                // Stream closed or terminated alongside process; return bytes captured so far.
            }
            return captured.toString(StandardCharsets.UTF_8.name())
        }
    }
}
