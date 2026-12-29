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

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class ShizukuPrivilegeGranterImplTest {

    private lateinit var context: Context
    private lateinit var gateway: FakeShizukuGateway
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        gateway = FakeShizukuGateway()
    }

    @Test
    fun `grantPrivileges returns ShizukuNotInstalled when package missing and binder dead`() = runTest(testDispatcher) {
        val granter = createGranter()

        assertEquals(ShizukuStatus.NOT_INSTALLED, granter.status.value)
        assertFalse(granter.isAvailable())
        assertFalse(granter.hasPermission())

        val result = granter.grantPrivileges()
        assertEquals(PrivilegeGrantResult.ShizukuNotInstalled, result)
        assertEquals(0, gateway.bindCount)
    }

    @Test
    fun `grantPrivileges returns ShizukuNotRunning when package installed but binder dead`() = runTest(testDispatcher) {
        installShizukuPackage()
        val granter = createGranter()

        assertEquals(ShizukuStatus.NOT_RUNNING, granter.status.value)
        assertFalse(granter.isAvailable())

        val result = granter.grantPrivileges()
        assertEquals(PrivilegeGrantResult.ShizukuNotRunning, result)
        assertEquals(0, gateway.bindCount)
    }

    @Test
    fun `grantPrivileges returns ShizukuPermissionDenied when user denies permission prompt`() = runTest(testDispatcher) {
        installShizukuPackage()
        gateway.binderAlive = true
        gateway.permission = PackageManager.PERMISSION_DENIED
        gateway.requestPermissionOutcome = PackageManager.PERMISSION_DENIED

        val granter = createGranter()
        assertEquals(ShizukuStatus.PERMISSION_REQUIRED, granter.status.value)
        assertTrue(granter.isAvailable())
        assertFalse(granter.hasPermission())

        val result = granter.grantPrivileges()
        assertEquals(PrivilegeGrantResult.ShizukuPermissionDenied, result)
        assertEquals(1, gateway.requestPermissionCalls)
        assertEquals(0, gateway.permissionListeners.size)
        assertEquals(0, gateway.bindCount)
    }

    @Test
    fun `grantPrivileges requests permission, executes all 4 commands using packageName, and unbinds in finally`() =
        runTest(testDispatcher) {
            installShizukuPackage()
            gateway.binderAlive = true
            gateway.permission = PackageManager.PERMISSION_DENIED
            gateway.requestPermissionOutcome = PackageManager.PERMISSION_GRANTED
            val stub = FakeShellService { command ->
                bundleOf(exitCode = 0, stdout = "ok:$command", stderr = "")
            }
            gateway.onBind = { _, conn ->
                conn.onServiceConnected(
                    ComponentName(context.packageName, ShizukuShellUserService::class.java.name),
                    stub,
                )
            }

            val granter = createGranter()
            val result = granter.grantPrivileges()

            assertTrue(result is PrivilegeGrantResult.Success)
            assertEquals(ShizukuStatus.READY, granter.status.value)
            assertEquals(1, gateway.requestPermissionCalls)
            assertEquals(0, gateway.permissionListeners.size)
            assertEquals(1, gateway.bindCount)
            assertEquals(1, gateway.unbindCount)
            assertEquals(true, gateway.lastUnbindRemove)

            val request = gateway.lastBindRequest
            assertNotNull(request)
            assertEquals(context.packageName, request!!.componentName.packageName)
            assertEquals(ShizukuShellUserService::class.java.name, request.componentName.className)
            assertFalse(request.daemon)
            assertEquals(ShizukuShellUserService.USER_SERVICE_PROCESS_SUFFIX, request.processNameSuffix)
            assertEquals(ShizukuShellUserService.USER_SERVICE_TAG, request.tag)
            assertEquals(ShizukuShellUserService.USER_SERVICE_VERSION, request.version)

            assertEquals(
                listOf(
                    "pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS",
                    "appops set ${context.packageName} ACCESS_RESTRICTED_SETTINGS allow",
                    "appops set ${context.packageName} RUN_ANY_IN_BACKGROUND allow",
                    "appops set ${context.packageName} PROJECT_MEDIA allow",
                ),
                stub.executedCommands,
            )
        }

    @Test
    fun `grantPrivileges succeeds when PROJECT_MEDIA fails with SecurityException text`() =
        runTest(testDispatcher) {
            installShizukuPackage()
            gateway.binderAlive = true
            gateway.permission = PackageManager.PERMISSION_GRANTED
            val stub = FakeShellService { command ->
                if (command.contains("PROJECT_MEDIA")) {
                    bundleOf(
                        exitCode = 255,
                        stdout = "",
                        stderr = "java.lang.SecurityException: PROJECT_MEDIA not allowed",
                    )
                } else {
                    bundleOf(exitCode = 0, stdout = "ok", stderr = "")
                }
            }
            gateway.onBind = { _, conn ->
                conn.onServiceConnected(
                    ComponentName(context.packageName, ShizukuShellUserService::class.java.name),
                    stub,
                )
            }

            val result = createGranter().grantPrivileges()

            assertTrue(result is PrivilegeGrantResult.Success)
            assertEquals(0, (result as PrivilegeGrantResult.Success).exitCode)
            assertEquals(4, stub.executedCommands.size)
            assertEquals(1, gateway.unbindCount)
        }

    @Test
    fun `grantPrivileges returns HyperOsSecurityBlocked and unbinds when SecurityException occurs`() =
        runTest(testDispatcher) {
            installShizukuPackage()
            gateway.binderAlive = true
            gateway.permission = PackageManager.PERMISSION_GRANTED
            val stub = FakeShellService { command ->
                if (command.startsWith("pm grant")) {
                    bundleOf(
                        exitCode = 255,
                        stdout = "",
                        stderr = "java.lang.SecurityException: GRANT_RUNTIME_PERMISSIONS denied",
                    )
                } else {
                    bundleOf(exitCode = 0, stdout = "", stderr = "")
                }
            }
            gateway.onBind = { _, conn ->
                conn.onServiceConnected(
                    ComponentName(context.packageName, ShizukuShellUserService::class.java.name),
                    stub,
                )
            }

            val result = createGranter().grantPrivileges()

            assertTrue(result is PrivilegeGrantResult.HyperOsSecurityBlocked)
            val blocked = result as PrivilegeGrantResult.HyperOsSecurityBlocked
            assertTrue(blocked.guidance.contains("USB debugging (Security settings)"))
            assertEquals(1, gateway.unbindCount)
            assertEquals(4, stub.executedCommands.size)
        }

    @Test
    fun `grantPrivileges returns Failed and unbinds on generic non-zero command exit`() = runTest(testDispatcher) {
        installShizukuPackage()
        gateway.binderAlive = true
        gateway.permission = PackageManager.PERMISSION_GRANTED
        val stub = FakeShellService { command ->
            if (command.contains("RUN_ANY_IN_BACKGROUND")) {
                bundleOf(exitCode = 2, stdout = "", stderr = "appops error")
            } else {
                bundleOf(exitCode = 0, stdout = "", stderr = "")
            }
        }
        gateway.onBind = { _, conn ->
            conn.onServiceConnected(
                ComponentName(context.packageName, ShizukuShellUserService::class.java.name),
                stub,
            )
        }

        val result = createGranter().grantPrivileges()

        assertTrue(result is PrivilegeGrantResult.Failed)
        val failed = result as PrivilegeGrantResult.Failed
        assertEquals(2, failed.exitCode)
        assertTrue(failed.message.contains("appops error"))
        assertEquals(1, gateway.unbindCount)
    }

    @Test
    fun `grantPrivileges always unbinds when bindUserService throws`() = runTest(testDispatcher) {
        installShizukuPackage()
        gateway.binderAlive = true
        gateway.permission = PackageManager.PERMISSION_GRANTED
        gateway.onBind = { _, _ -> throw IllegalStateException("bind failed") }

        val result = createGranter().grantPrivileges()

        assertTrue(result is PrivilegeGrantResult.Failed)
        assertEquals(1, gateway.bindCount)
        assertEquals(1, gateway.unbindCount)
    }

    @Test
    fun `refreshStatus transitions across binder lifecycle callbacks`() {
        installShizukuPackage()
        val granter = createGranter()
        assertEquals(ShizukuStatus.NOT_RUNNING, granter.status.value)

        gateway.binderAlive = true
        gateway.permission = PackageManager.PERMISSION_DENIED
        gateway.onBinderReceived?.invoke()
        assertEquals(ShizukuStatus.PERMISSION_REQUIRED, granter.status.value)

        gateway.permission = PackageManager.PERMISSION_GRANTED
        assertEquals(ShizukuStatus.READY, granter.refreshStatus())
        assertEquals(ShizukuStatus.READY, granter.status.value)

        gateway.binderAlive = false
        gateway.onBinderDead?.invoke()
        assertEquals(ShizukuStatus.NOT_RUNNING, granter.status.value)
    }

    @Test
    fun `grantPrivileges returns ShizukuPermissionDenied immediately when rationale required`() =
        runTest(testDispatcher) {
            installShizukuPackage()
            gateway.binderAlive = true
            gateway.permission = PackageManager.PERMISSION_DENIED
            gateway.showRationale = true

            val result = createGranter().grantPrivileges()

            assertEquals(PrivilegeGrantResult.ShizukuPermissionDenied, result)
            assertEquals(0, gateway.requestPermissionCalls)
            assertEquals(0, gateway.bindCount)
        }

    @Test
    fun `grantPrivileges removes permission listener when result arrives asynchronously`() =
        runTest(testDispatcher) {
            installShizukuPackage()
            gateway.binderAlive = true
            gateway.permission = PackageManager.PERMISSION_DENIED
            gateway.dispatchPermissionSync = false
            var capturedRequestCode = -1
            gateway.onRequestPermission = { requestCode -> capturedRequestCode = requestCode }

            val granter = createGranter()
            val deferred = async { granter.grantPrivileges() }
            testDispatcher.scheduler.runCurrent()

            assertEquals(1, gateway.permissionListeners.size)
            gateway.permissionListeners.toList().forEach {
                it.onResult(capturedRequestCode, PackageManager.PERMISSION_DENIED)
            }
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(PrivilegeGrantResult.ShizukuPermissionDenied, deferred.await())
            assertEquals(0, gateway.permissionListeners.size)
        }

    @Test
    fun `openShizuku returns false when missing and launches activity with NEW_TASK when installed`() {
        val granter = createGranter()
        assertFalse(granter.openShizuku())

        installShizukuPackage()
        val launcherActivity = ComponentName(
            ShizukuShellUserService.SHIZUKU_PACKAGE_NAME,
            "moe.shizuku.manager.MainActivity",
        )
        shadowOf(context.packageManager).addActivityIfNotPresent(launcherActivity)
        shadowOf(context.packageManager).addIntentFilterForActivity(
            launcherActivity,
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
        )

        assertTrue(granter.openShizuku())
        val started = shadowOf(context as Application).nextStartedActivity
        assertNotNull(started)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(launcherActivity, started.component)
    }

    @Test
    fun `grantSinglePrivilege returns ShizukuNotInstalled when package missing and binder dead`() =
        runTest(testDispatcher) {
            val result = createGranter().grantSinglePrivilege(GrantCommandType.WRITE_SECURE_SETTINGS)

            assertEquals(PrivilegeGrantResult.ShizukuNotInstalled, result)
            assertEquals(0, gateway.bindCount)
        }

    @Test
    fun `grantSinglePrivilege returns ShizukuNotRunning when package installed but binder dead`() =
        runTest(testDispatcher) {
            installShizukuPackage()

            val result = createGranter().grantSinglePrivilege(GrantCommandType.ACCESS_RESTRICTED_SETTINGS)

            assertEquals(PrivilegeGrantResult.ShizukuNotRunning, result)
            assertEquals(0, gateway.bindCount)
        }

    @Test
    fun `grantSinglePrivilege returns ShizukuPermissionDenied when user denies permission prompt`() =
        runTest(testDispatcher) {
            installShizukuPackage()
            gateway.binderAlive = true
            gateway.permission = PackageManager.PERMISSION_DENIED
            gateway.requestPermissionOutcome = PackageManager.PERMISSION_DENIED

            val result = createGranter().grantSinglePrivilege(GrantCommandType.RUN_ANY_IN_BACKGROUND)

            assertEquals(PrivilegeGrantResult.ShizukuPermissionDenied, result)
            assertEquals(1, gateway.requestPermissionCalls)
            assertEquals(0, gateway.permissionListeners.size)
            assertEquals(0, gateway.bindCount)
        }

    @Test
    fun `grantSinglePrivilege executes only the requested allowlisted command and unbinds in finally`() =
        runTest(testDispatcher) {
            installShizukuPackage()
            gateway.binderAlive = true
            gateway.permission = PackageManager.PERMISSION_GRANTED
            val expectedCommands = mapOf(
                GrantCommandType.WRITE_SECURE_SETTINGS to
                    "pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS",
                GrantCommandType.ACCESS_RESTRICTED_SETTINGS to
                    "appops set ${context.packageName} ACCESS_RESTRICTED_SETTINGS allow",
                GrantCommandType.RUN_ANY_IN_BACKGROUND to
                    "appops set ${context.packageName} RUN_ANY_IN_BACKGROUND allow",
                GrantCommandType.PROJECT_MEDIA to
                    "appops set ${context.packageName} PROJECT_MEDIA allow",
            )
            val granter = createGranter()

            expectedCommands.entries.forEachIndexed { index, (type, expectedCommand) ->
                val stub = FakeShellService { command ->
                    bundleOf(exitCode = 0, stdout = "ok:$command", stderr = "")
                }
                gateway.onBind = { _, conn ->
                    conn.onServiceConnected(
                        ComponentName(context.packageName, ShizukuShellUserService::class.java.name),
                        stub,
                    )
                }

                val result = granter.grantSinglePrivilege(type)

                assertTrue("Expected Success for $type", result is PrivilegeGrantResult.Success)
                assertEquals(listOf(expectedCommand), stub.executedCommands)
                assertEquals(index + 1, gateway.bindCount)
                assertEquals(index + 1, gateway.unbindCount)
                assertEquals(true, gateway.lastUnbindRemove)
            }
        }

    @Test
    fun `grantSinglePrivilege for PROJECT_MEDIA reports exact failure`() =
        runTest(testDispatcher) {
            installShizukuPackage()
            gateway.binderAlive = true
            gateway.permission = PackageManager.PERMISSION_GRANTED
            val stub = FakeShellService {
                bundleOf(
                    exitCode = 2,
                    stdout = "",
                    stderr = "PROJECT_MEDIA restricted by OEM",
                )
            }
            gateway.onBind = { _, conn ->
                conn.onServiceConnected(
                    ComponentName(context.packageName, ShizukuShellUserService::class.java.name),
                    stub,
                )
            }

            val result = createGranter().grantSinglePrivilege(GrantCommandType.PROJECT_MEDIA)

            assertTrue(result is PrivilegeGrantResult.Failed)
            val failed = result as PrivilegeGrantResult.Failed
            assertEquals(2, failed.exitCode)
            assertTrue(failed.message.contains("PROJECT_MEDIA restricted by OEM"))
            assertEquals(1, gateway.unbindCount)
        }

    @Test
    fun `grantSinglePrivilege returns HyperOsSecurityBlocked and unbinds when SecurityException occurs`() =
        runTest(testDispatcher) {
            installShizukuPackage()
            gateway.binderAlive = true
            gateway.permission = PackageManager.PERMISSION_GRANTED
            val stub = FakeShellService {
                bundleOf(
                    exitCode = 255,
                    stdout = "",
                    stderr = "java.lang.SecurityException: GRANT_RUNTIME_PERMISSIONS denied",
                )
            }
            gateway.onBind = { _, conn ->
                conn.onServiceConnected(
                    ComponentName(context.packageName, ShizukuShellUserService::class.java.name),
                    stub,
                )
            }

            val result = createGranter().grantSinglePrivilege(GrantCommandType.ACCESS_RESTRICTED_SETTINGS)

            assertTrue(result is PrivilegeGrantResult.HyperOsSecurityBlocked)
            val blocked = result as PrivilegeGrantResult.HyperOsSecurityBlocked
            assertTrue(blocked.guidance.contains("USB debugging (Security settings)"))
            assertEquals(1, gateway.unbindCount)
            assertEquals(
                listOf("appops set ${context.packageName} ACCESS_RESTRICTED_SETTINGS allow"),
                stub.executedCommands,
            )
        }

    @Test
    fun `grantSinglePrivilege always unbinds when bindUserService throws`() = runTest(testDispatcher) {
        installShizukuPackage()
        gateway.binderAlive = true
        gateway.permission = PackageManager.PERMISSION_GRANTED
        gateway.onBind = { _, _ -> throw IllegalStateException("bind failed") }

        val result = createGranter().grantSinglePrivilege(GrantCommandType.WRITE_SECURE_SETTINGS)

        assertTrue(result is PrivilegeGrantResult.Failed)
        assertEquals(1, gateway.bindCount)
        assertEquals(1, gateway.unbindCount)
    }

    private fun createGranter(): ShizukuPrivilegeGranterImpl =
        ShizukuPrivilegeGranterImpl(
            context = context,
            ioDispatcher = testDispatcher,
            gateway = gateway,
        )

    private fun installShizukuPackage() {
        val packageInfo = PackageInfo().apply {
            packageName = ShizukuShellUserService.SHIZUKU_PACKAGE_NAME
        }
        shadowOf(context.packageManager).installPackage(packageInfo)
    }

    private fun bundleOf(exitCode: Int, stdout: String, stderr: String): Bundle =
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
        var showRationale: Boolean = false
        var requestPermissionOutcome: Int = PackageManager.PERMISSION_DENIED
        var dispatchPermissionSync: Boolean = true
        var requestPermissionCalls: Int = 0
        var bindCount: Int = 0
        var unbindCount: Int = 0
        var lastBindRequest: UserServiceRequest? = null
        var lastUnbindRemove: Boolean? = null

        var onBinderReceived: (() -> Unit)? = null
        var onBinderDead: (() -> Unit)? = null
        var onRequestPermission: ((Int) -> Unit)? = null
        var onBind: ((UserServiceRequest, ServiceConnection) -> Unit)? = null

        val permissionListeners = mutableListOf<ShizukuPermissionResultListener>()

        override fun registerBinderListeners(onReceived: () -> Unit, onDead: () -> Unit) {
            onBinderReceived = onReceived
            onBinderDead = onDead
        }

        override fun pingBinder(): Boolean = binderAlive

        override fun isPreV11(): Boolean = preV11

        override fun checkSelfPermission(): Int = permission

        override fun shouldShowRequestPermissionRationale(): Boolean = showRationale

        override fun addRequestPermissionResultListener(listener: ShizukuPermissionResultListener) {
            permissionListeners.add(listener)
        }

        override fun removeRequestPermissionResultListener(listener: ShizukuPermissionResultListener) {
            permissionListeners.remove(listener)
        }

        override fun requestPermission(requestCode: Int) {
            requestPermissionCalls++
            onRequestPermission?.invoke(requestCode)
            if (dispatchPermissionSync) {
                permission = requestPermissionOutcome
                permissionListeners.toList().forEach { listener ->
                    listener.onResult(requestCode, requestPermissionOutcome)
                }
            }
        }

        override fun bindUserService(request: UserServiceRequest, connection: ServiceConnection) {
            bindCount++
            lastBindRequest = request
            onBind?.invoke(request, connection)
        }

        override fun unbindUserService(
            request: UserServiceRequest,
            connection: ServiceConnection,
            remove: Boolean,
        ) {
            unbindCount++
            lastUnbindRemove = remove
        }
    }
}
