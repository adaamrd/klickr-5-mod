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

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.AndroidUserInfo
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.MultiUserActionResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class ShizukuMultiUserManagerImplTest {

    private lateinit var context: Context
    private lateinit var gateway: FakeShizukuGateway
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        gateway = FakeShizukuGateway()
    }

    @Test
    fun `parseUsers parses spaces, trims names, detects running flag, and excludes current user`() {
        val output = """
            Users:
            	UserInfo{0:Owner:4c13} running
            	UserInfo{10:security space:413}
            	UserInfo{11: Island :10b0}
            	UserInfo{12:Work profile:1030} running
        """.trimIndent()

        val users = ShizukuMultiUserManagerImpl.parseUsers(output, currentUserId = 0)

        assertEquals(
            listOf(
                AndroidUserInfo(id = 10, name = "security space", flagsHex = "413", isRunning = false),
                AndroidUserInfo(id = 11, name = "Island", flagsHex = "10b0", isRunning = false),
                AndroidUserInfo(id = 12, name = "Work profile", flagsHex = "1030", isRunning = true),
            ),
            users,
        )
    }

    @Test
    fun `isValidTargetUserId rejects invalid IDs and currentUserId`() {
        assertFalse(ShizukuMultiUserManagerImpl.isValidTargetUserId(0, currentUserId = 0))
        assertFalse(ShizukuMultiUserManagerImpl.isValidTargetUserId(-1, currentUserId = 0))
        assertFalse(ShizukuMultiUserManagerImpl.isValidTargetUserId(100_000, currentUserId = 0))
        assertFalse(ShizukuMultiUserManagerImpl.isValidTargetUserId(10, currentUserId = 10))
        assertTrue(ShizukuMultiUserManagerImpl.isValidTargetUserId(10, currentUserId = 0))
        assertTrue(ShizukuMultiUserManagerImpl.isValidTargetUserId(99_999, currentUserId = 0))
    }

    @Test
    fun `isValidSyncFileName rejects traversal, slashes, spaces, metacharacters, empty, and overlong names`() {
        val invalid = listOf(
            "../x",
            "a/b",
            "..",
            ".",
            "a..b",
            "a;id",
            "a b",
            "a&&id",
            "",
            "a".repeat(81),
        )
        for (name in invalid) {
            assertFalse("Expected invalid fileName: '$name'", ShizukuMultiUserManagerImpl.isValidSyncFileName(name))
        }

        val valid = listOf(
            "sync_1.json",
            "backup-2026.12.29.json",
            "a".repeat(80),
        )
        for (name in valid) {
            assertTrue("Expected valid fileName: '$name'", ShizukuMultiUserManagerImpl.isValidSyncFileName(name))
        }
    }

    @Test
    fun `operations return ShizukuNotReady without prompting when Shizuku is not ready`() =
        runTest(testDispatcher) {
            val manager = createManager(currentUserId = 0)

            // Binder dead
            assertEquals(MultiUserActionResult.ShizukuNotReady, manager.listSecondaryUsers())
            assertEquals(MultiUserActionResult.ShizukuNotReady, manager.installAndGrantForUser(10))
            assertEquals(MultiUserActionResult.ShizukuNotReady, manager.copySyncFileToUser("sync.json", 10))

            // Binder alive, pre-v11
            gateway.binderAlive = true
            gateway.preV11 = true
            gateway.permission = PackageManager.PERMISSION_GRANTED
            assertEquals(MultiUserActionResult.ShizukuNotReady, manager.listSecondaryUsers())

            // Binder alive, modern, permission denied
            gateway.preV11 = false
            gateway.permission = PackageManager.PERMISSION_DENIED
            assertEquals(MultiUserActionResult.ShizukuNotReady, manager.listSecondaryUsers())
            assertEquals(MultiUserActionResult.ShizukuNotReady, manager.installAndGrantForUser(10))
            assertEquals(MultiUserActionResult.ShizukuNotReady, manager.copySyncFileToUser("sync.json", 10))

            assertEquals(0, gateway.requestPermissionCalls)
            assertEquals(0, gateway.bindCount)
        }

    @Test
    fun `listSecondaryUsers returns UsersLoaded excluding current user`() = runTest(testDispatcher) {
        makeShizukuReady()
        val stub = FakeShellService { command ->
            if (command == ShizukuMultiUserManagerImpl.CMD_LIST_USERS) {
                bundleOf(
                    exitCode = 0,
                    stdout = "UserInfo{0:Owner:4c13} running\nUserInfo{10:security space:413}\nUserInfo{11: Island :10b0} running",
                )
            } else {
                bundleOf(exitCode = 1, stderr = "unexpected")
            }
        }
        bindStub(stub)

        val result = createManager(currentUserId = 0).listSecondaryUsers()

        assertTrue(result is MultiUserActionResult.UsersLoaded)
        val users = (result as MultiUserActionResult.UsersLoaded).users
        assertEquals(2, users.size)
        assertEquals(10, users[0].id)
        assertEquals("security space", users[0].name)
        assertFalse(users[0].isRunning)
        assertEquals(11, users[1].id)
        assertEquals("Island", users[1].name)
        assertTrue(users[1].isRunning)
        assertEquals(1, gateway.unbindCount)
    }

    @Test
    fun `copySyncFileToUser rejects stopped user without running mkdir or cp`() = runTest(testDispatcher) {
        makeShizukuReady()
        val stub = FakeShellService {
            bundleOf(
                exitCode = 0,
                stdout = "UserInfo{0:Owner:4c13} running\nUserInfo{10:security space:413}",
            )
        }
        bindStub(stub)

        val result = createManager(currentUserId = 0).copySyncFileToUser("config.json", targetUserId = 10)

        assertTrue(result is MultiUserActionResult.Failed)
        val message = (result as MultiUserActionResult.Failed).message.lowercase()
        assertTrue(message.contains("stopped") || message.contains("locked"))
        assertTrue(message.contains("not running"))
        assertEquals(listOf(ShizukuMultiUserManagerImpl.CMD_LIST_USERS), stub.executedCommands)
        assertEquals(1, gateway.unbindCount)
    }

    @Test
    fun `copySyncFileToUser runs exact mkdir and cp commands for running user`() = runTest(testDispatcher) {
        makeShizukuReady()
        val stub = FakeShellService { command ->
            if (command == ShizukuMultiUserManagerImpl.CMD_LIST_USERS) {
                bundleOf(
                    exitCode = 0,
                    stdout = "UserInfo{0:Owner:4c13} running\nUserInfo{11: Island :10b0} running",
                )
            } else {
                bundleOf(exitCode = 0, stdout = "ok")
            }
        }
        bindStub(stub)

        val result = createManager(currentUserId = 0).copySyncFileToUser("config.json", targetUserId = 11)

        assertTrue(result is MultiUserActionResult.Success)
        assertEquals(
            listOf(
                "pm list users",
                "mkdir -p /storage/emulated/11/Download/KlickrSync",
                "cp -f /storage/emulated/0/Download/KlickrSync/config.json /storage/emulated/11/Download/KlickrSync/config.json",
            ),
            stub.executedCommands,
        )
        assertEquals(1, gateway.unbindCount)
    }

    @Test
    fun `copySyncFileToUser rejects unsafe fileName and invalid userId before binding`() = runTest(testDispatcher) {
        makeShizukuReady()
        val manager = createManager(currentUserId = 0)

        assertTrue(manager.copySyncFileToUser("../secret.json", 10) is MultiUserActionResult.Failed)
        assertTrue(manager.copySyncFileToUser("a;id", 10) is MultiUserActionResult.Failed)
        assertTrue(manager.copySyncFileToUser("ok.json", 0) is MultiUserActionResult.Failed)
        assertTrue(manager.copySyncFileToUser("ok.json", -1) is MultiUserActionResult.Failed)
        assertEquals(0, gateway.bindCount)
    }

    @Test
    fun `installAndGrantForUser mentions stopped or locked when core command fails on stopped user`() =
        runTest(testDispatcher) {
            makeShizukuReady()
            val stub = FakeShellService { command ->
                when (command) {
                    ShizukuMultiUserManagerImpl.CMD_LIST_USERS -> bundleOf(
                        exitCode = 0,
                        stdout = "UserInfo{0:Owner:4c13} running\nUserInfo{10:security space:413}",
                    )
                    else -> bundleOf(exitCode = 1, stderr = "user 10 is stopped")
                }
            }
            bindStub(stub)

            val result = createManager(currentUserId = 0).installAndGrantForUser(10)

            assertTrue(result is MultiUserActionResult.Failed)
            val failed = result as MultiUserActionResult.Failed
            assertTrue(failed.message.lowercase().contains("stopped"))
            assertTrue(failed.message.lowercase().contains("not running"))
            assertEquals(1, gateway.unbindCount)
        }

    @Test
    fun `installAndGrantForUser succeeds on running user and treats PROJECT_MEDIA failure as non-fatal`() =
        runTest(testDispatcher) {
            makeShizukuReady()
            val stub = FakeShellService { command ->
                when {
                    command == ShizukuMultiUserManagerImpl.CMD_LIST_USERS -> bundleOf(
                        exitCode = 0,
                        stdout = "UserInfo{0:Owner:4c13} running\nUserInfo{12:Work:1030} running",
                    )
                    command.contains("PROJECT_MEDIA") -> bundleOf(
                        exitCode = 255,
                        stderr = "java.lang.SecurityException: PROJECT_MEDIA denied",
                    )
                    else -> bundleOf(exitCode = 0, stdout = "ok")
                }
            }
            bindStub(stub)

            val result = createManager(currentUserId = 0).installAndGrantForUser(12)

            assertTrue(result is MultiUserActionResult.Success)
            val pkg = context.packageName
            assertEquals(
                listOf(
                    "pm list users",
                    "pm install-existing --user 12 $pkg",
                    "pm grant --user 12 $pkg android.permission.WRITE_SECURE_SETTINGS",
                    "appops set --user 12 $pkg ACCESS_RESTRICTED_SETTINGS allow",
                    "appops set --user 12 $pkg RUN_ANY_IN_BACKGROUND allow",
                    "appops set --user 12 $pkg PROJECT_MEDIA allow",
                ),
                stub.executedCommands,
            )
            assertEquals(1, gateway.unbindCount)
        }

    @Test
    fun `installAndGrantForUser fails when core command fails on running user`() = runTest(testDispatcher) {
        makeShizukuReady()
        val stub = FakeShellService { command ->
            when {
                command == ShizukuMultiUserManagerImpl.CMD_LIST_USERS -> bundleOf(
                    exitCode = 0,
                    stdout = "UserInfo{0:Owner:4c13} running\nUserInfo{12:Work:1030} running",
                )
                command.contains("ACCESS_RESTRICTED_SETTINGS") -> bundleOf(
                    exitCode = 1,
                    stderr = "appops denied",
                )
                else -> bundleOf(exitCode = 0, stdout = "ok")
            }
        }
        bindStub(stub)

        val result = createManager(currentUserId = 0).installAndGrantForUser(12)

        assertTrue(result is MultiUserActionResult.Failed)
        assertTrue((result as MultiUserActionResult.Failed).details.contains("appops denied"))
        assertEquals(1, gateway.unbindCount)
    }

    @Test
    fun `operations reject negative currentUserId before binding`() = runTest(testDispatcher) {
        makeShizukuReady()
        val manager = createManager(currentUserId = -1)

        assertTrue(manager.listSecondaryUsers() is MultiUserActionResult.Failed)
        assertTrue(manager.installAndGrantForUser(10) is MultiUserActionResult.Failed)
        assertTrue(manager.copySyncFileToUser("sync.json", 10) is MultiUserActionResult.Failed)
        assertEquals(0, gateway.bindCount)
    }

    private fun createManager(currentUserId: Int): ShizukuMultiUserManagerImpl =
        ShizukuMultiUserManagerImpl(
            context = context,
            ioDispatcher = testDispatcher,
            gateway = gateway,
            currentUserIdProvider = { currentUserId },
        )

    private fun makeShizukuReady() {
        gateway.binderAlive = true
        gateway.preV11 = false
        gateway.permission = PackageManager.PERMISSION_GRANTED
    }

    private fun bindStub(stub: FakeShellService) {
        gateway.onBind = { _, conn ->
            conn.onServiceConnected(
                ComponentName(context.packageName, ShizukuShellUserService::class.java.name),
                stub,
            )
        }
    }

    private fun bundleOf(exitCode: Int, stdout: String = "", stderr: String = ""): Bundle =
        Bundle().apply {
            putInt(ShizukuShellUserService.KEY_EXIT_CODE, exitCode)
            putString(ShizukuShellUserService.KEY_STDOUT, stdout)
            putString(ShizukuShellUserService.KEY_STDERR, stderr)
        }

    private class FakeShellService(
        private val handler: (String) -> Bundle,
    ) : IShizukuShellService.Stub() {
        val executedCommands = mutableListOf<String>()

        override fun runCommand(command: String?): Bundle {
            val safe = command.orEmpty()
            executedCommands.add(safe)
            return handler(safe)
        }

        override fun destroy() {
            // No-op in unit tests.
        }
    }

    private class FakeShizukuGateway : ShizukuGateway {
        var binderAlive: Boolean = false
        var preV11: Boolean = false
        var permission: Int = PackageManager.PERMISSION_DENIED
        var requestPermissionCalls: Int = 0
        var bindCount: Int = 0
        var unbindCount: Int = 0
        var onBind: ((UserServiceRequest, ServiceConnection) -> Unit)? = null

        override fun registerBinderListeners(onReceived: () -> Unit, onDead: () -> Unit) = Unit
        override fun pingBinder(): Boolean = binderAlive
        override fun isPreV11(): Boolean = preV11
        override fun checkSelfPermission(): Int = permission
        override fun shouldShowRequestPermissionRationale(): Boolean = false
        override fun addRequestPermissionResultListener(listener: ShizukuPermissionResultListener) = Unit
        override fun removeRequestPermissionResultListener(listener: ShizukuPermissionResultListener) = Unit
        override fun requestPermission(requestCode: Int) {
            requestPermissionCalls++
        }

        override fun bindUserService(request: UserServiceRequest, connection: ServiceConnection) {
            bindCount++
            onBind?.invoke(request, connection)
        }

        override fun unbindUserService(
            request: UserServiceRequest,
            connection: ServiceConnection,
            remove: Boolean,
        ) {
            unbindCount++
        }
    }
}
