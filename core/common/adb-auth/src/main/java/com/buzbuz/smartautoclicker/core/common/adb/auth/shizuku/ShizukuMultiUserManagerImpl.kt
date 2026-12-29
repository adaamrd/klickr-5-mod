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

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.os.RemoteException
import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers.IO
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.AndroidUserInfo
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.MultiUserActionResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuMultiUserManager
import com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku.ShizukuShellUserService.CommandOutput
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Strictly allowlisted Shizuku multi-user helper for secondary spaces (Second Space, Work Profile,
 * Island, etc.). Does NOT auto-prompt Shizuku permission dialogs.
 */
@Singleton
internal class ShizukuMultiUserManagerImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
    private val gateway: ShizukuGateway,
) : ShizukuMultiUserManager {

    @Volatile
    private var currentUserIdProvider: () -> Int = { Process.myUserHandle().hashCode() }

    internal constructor(
        context: Context,
        ioDispatcher: CoroutineDispatcher,
        gateway: ShizukuGateway,
        currentUserIdProvider: () -> Int,
    ) : this(context, ioDispatcher, gateway) {
        this.currentUserIdProvider = currentUserIdProvider
    }

    private val actionMutex = Mutex()

    override suspend fun listSecondaryUsers(): MultiUserActionResult =
        actionMutex.withLock {
            withContext(ioDispatcher) {
                val currentUserId = currentUserIdProvider()
                if (currentUserId < 0) {
                    return@withContext MultiUserActionResult.Failed("Invalid current user ID: $currentUserId.")
                }
                if (!isShizukuReady()) {
                    return@withContext MultiUserActionResult.ShizukuNotReady
                }

                val callResult = gateway.withBoundShellService(context) { service ->
                    val output = service.runAllowlisted(CMD_LIST_USERS)
                    if (output.exitCode != 0) {
                        return@withBoundShellService MultiUserActionResult.Failed(
                            message = "Failed to list Android users.",
                            details = output.formatDetails(CMD_LIST_USERS),
                        )
                    }
                    MultiUserActionResult.UsersLoaded(parseUsers(output.stdout, currentUserId))
                }
                callResult.toActionResult()
            }
        }

    override suspend fun installAndGrantForUser(targetUserId: Int): MultiUserActionResult =
        actionMutex.withLock {
            withContext(ioDispatcher) {
                val currentUserId = currentUserIdProvider()
                if (currentUserId < 0) {
                    return@withContext MultiUserActionResult.Failed("Invalid current user ID: $currentUserId.")
                }
                if (!isValidTargetUserId(targetUserId, currentUserId)) {
                    return@withContext MultiUserActionResult.Failed(
                        message = "Invalid target user ID: $targetUserId.",
                    )
                }
                val sanitizedPackage = try {
                    ShizukuShellUserService.sanitizePackageName(context.packageName)
                } catch (ex: IllegalArgumentException) {
                    return@withContext MultiUserActionResult.Failed(
                        message = ex.message ?: "Invalid package name.",
                    )
                }
                if (!isShizukuReady()) {
                    return@withContext MultiUserActionResult.ShizukuNotReady
                }

                val coreCommands = buildInstallAndGrantCoreCommands(
                    packageName = sanitizedPackage,
                    targetUserId = targetUserId,
                    currentUserId = currentUserId,
                )
                val optionalCommands = buildInstallAndGrantOptionalCommands(
                    packageName = sanitizedPackage,
                    targetUserId = targetUserId,
                    currentUserId = currentUserId,
                )

                val callResult = gateway.withBoundShellService(context) { service ->
                    val usersOutput = service.runAllowlisted(CMD_LIST_USERS)
                    if (usersOutput.exitCode != 0) {
                        return@withBoundShellService MultiUserActionResult.Failed(
                            message = "Failed to query Android users before installing.",
                            details = usersOutput.formatDetails(CMD_LIST_USERS),
                        )
                    }

                    val targetUser = parseUsers(usersOutput.stdout, currentUserId)
                        .firstOrNull { it.id == targetUserId }
                        ?: return@withBoundShellService MultiUserActionResult.Failed(
                            message = "Target user $targetUserId was not found.",
                        )

                    for (command in coreCommands) {
                        val output = service.runAllowlisted(command)
                        if (output.exitCode != 0) {
                            val message = if (!targetUser.isRunning) {
                                "Failed to install/grant for user $targetUserId: target user is " +
                                    "stopped/locked (not running). Unlock that space once and retry."
                            } else {
                                "Failed to install/grant for user $targetUserId."
                            }
                            return@withBoundShellService MultiUserActionResult.Failed(
                                message = message,
                                details = output.formatDetails(command),
                            )
                        }
                    }

                    var optionalSkipped = false
                    for (command in optionalCommands) {
                        val output = try {
                            service.runAllowlisted(command)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (re: RemoteException) {
                            throw re
                        } catch (t: Throwable) {
                            CommandOutput(
                                exitCode = -1,
                                stdout = "",
                                stderr = t.message ?: t.javaClass.simpleName,
                            )
                        }
                        if (output.exitCode != 0) {
                            optionalSkipped = true
                        }
                    }

                    if (optionalSkipped) {
                        MultiUserActionResult.Success(
                            message = "Installed and granted core privileges for user $targetUserId " +
                                "(PROJECT_MEDIA skipped).",
                        )
                    } else {
                        MultiUserActionResult.Success(
                            message = "Installed and granted privileges for user $targetUserId.",
                        )
                    }
                }
                callResult.toActionResult()
            }
        }

    override suspend fun copySyncFileToUser(
        fileName: String,
        targetUserId: Int,
    ): MultiUserActionResult =
        actionMutex.withLock {
            withContext(ioDispatcher) {
                val currentUserId = currentUserIdProvider()
                if (currentUserId < 0) {
                    return@withContext MultiUserActionResult.Failed("Invalid current user ID: $currentUserId.")
                }
                if (!isValidTargetUserId(targetUserId, currentUserId)) {
                    return@withContext MultiUserActionResult.Failed(
                        message = "Invalid target user ID: $targetUserId.",
                    )
                }
                if (!isValidSyncFileName(fileName)) {
                    return@withContext MultiUserActionResult.Failed(
                        message = "Invalid sync file name: $fileName.",
                    )
                }
                if (!isShizukuReady()) {
                    return@withContext MultiUserActionResult.ShizukuNotReady
                }

                val mkdirCommand = buildSyncDirCommand(targetUserId, currentUserId)
                val copyCommand = buildCopySyncFileCommand(fileName, targetUserId, currentUserId)

                val callResult = gateway.withBoundShellService(context) { service ->
                    val usersOutput = service.runAllowlisted(CMD_LIST_USERS)
                    if (usersOutput.exitCode != 0) {
                        return@withBoundShellService MultiUserActionResult.Failed(
                            message = "Failed to query Android users before syncing.",
                            details = usersOutput.formatDetails(CMD_LIST_USERS),
                        )
                    }

                    val targetUser = parseUsers(usersOutput.stdout, currentUserId)
                        .firstOrNull { it.id == targetUserId }
                        ?: return@withBoundShellService MultiUserActionResult.Failed(
                            message = "Target user $targetUserId was not found.",
                        )

                    if (!targetUser.isRunning) {
                        val label = targetUser.name.ifBlank { "user $targetUserId" }
                        return@withBoundShellService MultiUserActionResult.Failed(
                            message = "Target space $targetUserId ($label) is stopped/locked " +
                                "(not running). Unlock it once before syncing.",
                        )
                    }

                    val mkdirOutput = service.runAllowlisted(mkdirCommand)
                    if (mkdirOutput.exitCode != 0) {
                        return@withBoundShellService MultiUserActionResult.Failed(
                            message = "Failed to prepare sync directory for user $targetUserId.",
                            details = mkdirOutput.formatDetails(mkdirCommand),
                        )
                    }

                    val copyOutput = service.runAllowlisted(copyCommand)
                    if (copyOutput.exitCode != 0) {
                        return@withBoundShellService MultiUserActionResult.Failed(
                            message = "Failed to copy $fileName to user $targetUserId.",
                            details = copyOutput.formatDetails(copyCommand),
                        )
                    }

                    MultiUserActionResult.Success(
                        message = "Copied $fileName to user $targetUserId.",
                    )
                }
                callResult.toActionResult()
            }
        }

    private fun isShizukuReady(): Boolean {
        val binderAlive = try {
            gateway.pingBinder()
        } catch (_: Throwable) {
            false
        }
        if (!binderAlive) return false

        val isLegacy = try {
            gateway.isPreV11()
        } catch (_: Throwable) {
            true
        }
        if (isLegacy) return false

        val permission = try {
            gateway.checkSelfPermission()
        } catch (_: Throwable) {
            PackageManager.PERMISSION_DENIED
        }
        return permission == PackageManager.PERMISSION_GRANTED
    }

    private fun IShizukuShellService.runAllowlisted(command: String): CommandOutput =
        ShizukuShellUserService.commandOutputFromBundle(runCommand(command))

    private fun CommandOutput.formatDetails(command: String): String {
        val body = stderr.ifBlank { stdout }.ifBlank { "exitCode=$exitCode" }
        return "$command -> $body"
    }

    private fun ShizukuServiceCallResult<MultiUserActionResult>.toActionResult(): MultiUserActionResult =
        when (this) {
            is ShizukuServiceCallResult.Completed -> value
            ShizukuServiceCallResult.BinderDead -> MultiUserActionResult.ShizukuNotReady
            is ShizukuServiceCallResult.Error -> MultiUserActionResult.Failed(message = message)
        }

    companion object {
        const val CMD_LIST_USERS: String = "pm list users"
        private const val MIN_SECONDARY_USER_ID: Int = 1
        private const val MAX_SECONDARY_USER_ID: Int = 99_999
        private const val SYNC_SUBDIR: String = "Download/KlickrSync"

        private val USER_INFO_REGEX =
            Regex("""UserInfo\{(\d+):([^:]*):([0-9a-fA-F]+)\}(?:\s+(running))?""")

        private val SYNC_FILE_NAME_REGEX =
            Regex("""^[A-Za-z0-9._-]{1,80}$""")

        /** Parses `pm list users` output into [AndroidUserInfo] entries excluding [currentUserId]. */
        fun parseUsers(pmListUsersOutput: String, currentUserId: Int): List<AndroidUserInfo> =
            USER_INFO_REGEX.findAll(pmListUsersOutput)
                .mapNotNull { match ->
                    val id = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                    if (id == currentUserId) return@mapNotNull null
                    AndroidUserInfo(
                        id = id,
                        name = match.groupValues[2].trim(),
                        flagsHex = match.groupValues[3],
                        isRunning = match.groupValues[4] == "running",
                    )
                }
                .toList()

        /** Validates that [targetUserId] is a secondary user ID distinct from [currentUserId]. */
        fun isValidTargetUserId(targetUserId: Int, currentUserId: Int): Boolean =
            targetUserId in MIN_SECONDARY_USER_ID..MAX_SECONDARY_USER_ID && targetUserId != currentUserId

        /** Strictly validates a sync filename (no traversal, slashes, whitespace, or shell metacharacters). */
        fun isValidSyncFileName(fileName: String): Boolean {
            if (fileName == "." || fileName == ".." || fileName.contains("..")) return false
            return SYNC_FILE_NAME_REGEX.matches(fileName)
        }

        /** Builds the 4 required allowlisted install + grant commands for [targetUserId]. */
        fun buildInstallAndGrantCoreCommands(
            packageName: String,
            targetUserId: Int,
            currentUserId: Int,
        ): List<String> {
            require(isValidTargetUserId(targetUserId, currentUserId)) {
                "Invalid target user ID: $targetUserId"
            }
            val pkg = ShizukuShellUserService.sanitizePackageName(packageName)
            return listOf(
                "pm install-existing --user $targetUserId $pkg",
                "pm grant --user $targetUserId $pkg android.permission.WRITE_SECURE_SETTINGS",
                "appops set --user $targetUserId $pkg ACCESS_RESTRICTED_SETTINGS allow",
                "appops set --user $targetUserId $pkg RUN_ANY_IN_BACKGROUND allow",
            )
        }

        /** Builds the optional best-effort `PROJECT_MEDIA` grant command for [targetUserId]. */
        fun buildInstallAndGrantOptionalCommands(
            packageName: String,
            targetUserId: Int,
            currentUserId: Int,
        ): List<String> {
            require(isValidTargetUserId(targetUserId, currentUserId)) {
                "Invalid target user ID: $targetUserId"
            }
            val pkg = ShizukuShellUserService.sanitizePackageName(packageName)
            return listOf(
                "appops set --user $targetUserId $pkg PROJECT_MEDIA allow",
            )
        }

        /** Builds the allowlisted `mkdir -p` command for the target user's shared sync directory. */
        fun buildSyncDirCommand(targetUserId: Int, currentUserId: Int): String {
            require(isValidTargetUserId(targetUserId, currentUserId)) {
                "Invalid target user ID: $targetUserId"
            }
            return "mkdir -p /storage/emulated/$targetUserId/$SYNC_SUBDIR"
        }

        /** Builds the allowlisted `cp -f` command copying [fileName] between shared sync directories. */
        fun buildCopySyncFileCommand(
            fileName: String,
            targetUserId: Int,
            currentUserId: Int,
        ): String {
            require(currentUserId >= 0) { "Invalid current user ID: $currentUserId" }
            require(isValidTargetUserId(targetUserId, currentUserId)) {
                "Invalid target user ID: $targetUserId"
            }
            require(isValidSyncFileName(fileName)) { "Invalid sync file name: $fileName" }
            return "cp -f /storage/emulated/$currentUserId/$SYNC_SUBDIR/$fileName " +
                "/storage/emulated/$targetUserId/$SYNC_SUBDIR/$fileName"
        }
    }
}
