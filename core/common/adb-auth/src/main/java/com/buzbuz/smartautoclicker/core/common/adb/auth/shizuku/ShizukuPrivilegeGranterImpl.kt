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
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers.IO
import com.buzbuz.smartautoclicker.core.base.extensions.safeStartActivity
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.GrantCommandType
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuPrivilegeGranter
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** Pure value specification mapped to [Shizuku.UserServiceArgs] inside [DefaultShizukuGateway]. */
internal data class UserServiceRequest(
    val componentName: ComponentName,
    val daemon: Boolean,
    val processNameSuffix: String,
    val tag: String,
    val version: Int,
    val debuggable: Boolean,
)

/** Listener callback for Shizuku runtime permission results. */
internal fun interface ShizukuPermissionResultListener {
    fun onResult(requestCode: Int, grantResult: Int)
}

/** Thin wrapper over static `rikka.shizuku.Shizuku` calls for Robolectric safety and testability. */
internal interface ShizukuGateway {
    fun registerBinderListeners(onReceived: () -> Unit, onDead: () -> Unit)
    fun pingBinder(): Boolean
    fun isPreV11(): Boolean
    fun checkSelfPermission(): Int
    fun shouldShowRequestPermissionRationale(): Boolean
    fun addRequestPermissionResultListener(listener: ShizukuPermissionResultListener)
    fun removeRequestPermissionResultListener(listener: ShizukuPermissionResultListener)
    fun requestPermission(requestCode: Int)
    fun bindUserService(request: UserServiceRequest, connection: ServiceConnection)
    fun unbindUserService(request: UserServiceRequest, connection: ServiceConnection, remove: Boolean)
}

@Singleton
internal class DefaultShizukuGateway @Inject constructor() : ShizukuGateway {

    private val permissionListeners =
        ConcurrentHashMap<ShizukuPermissionResultListener, Shizuku.OnRequestPermissionResultListener>()
    private val activeArgs =
        ConcurrentHashMap<ServiceConnection, Shizuku.UserServiceArgs>()

    @Volatile
    private var binderReceivedListener: Shizuku.OnBinderReceivedListener? = null

    @Volatile
    private var binderDeadListener: Shizuku.OnBinderDeadListener? = null

    override fun registerBinderListeners(onReceived: () -> Unit, onDead: () -> Unit) {
        try {
            binderReceivedListener?.let { Shizuku.removeBinderReceivedListener(it) }
            binderDeadListener?.let { Shizuku.removeBinderDeadListener(it) }

            val received = Shizuku.OnBinderReceivedListener { onReceived() }
            val dead = Shizuku.OnBinderDeadListener { onDead() }
            binderReceivedListener = received
            binderDeadListener = dead

            Shizuku.addBinderReceivedListenerSticky(received)
            Shizuku.addBinderDeadListener(dead)
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to register Shizuku binder listeners: ${t.message}")
        }
    }

    override fun pingBinder(): Boolean =
        try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }

    override fun isPreV11(): Boolean =
        try {
            Shizuku.isPreV11()
        } catch (_: Throwable) {
            true
        }

    override fun checkSelfPermission(): Int =
        try {
            Shizuku.checkSelfPermission()
        } catch (_: Throwable) {
            PackageManager.PERMISSION_DENIED
        }

    override fun shouldShowRequestPermissionRationale(): Boolean =
        try {
            Shizuku.shouldShowRequestPermissionRationale()
        } catch (_: Throwable) {
            false
        }

    override fun addRequestPermissionResultListener(listener: ShizukuPermissionResultListener) {
        val delegate = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            listener.onResult(requestCode, grantResult)
        }
        permissionListeners[listener] = delegate
        try {
            Shizuku.addRequestPermissionResultListener(delegate)
        } catch (t: Throwable) {
            permissionListeners.remove(listener)
            Log.w(TAG, "Unable to add Shizuku permission listener: ${t.message}")
        }
    }

    override fun removeRequestPermissionResultListener(listener: ShizukuPermissionResultListener) {
        val delegate = permissionListeners.remove(listener) ?: return
        try {
            Shizuku.removeRequestPermissionResultListener(delegate)
        } catch (_: Throwable) {
            // Binder may already be dead or absent in JVM tests.
        }
    }

    override fun requestPermission(requestCode: Int) {
        Shizuku.requestPermission(requestCode)
    }

    override fun bindUserService(request: UserServiceRequest, connection: ServiceConnection) {
        val args = request.toUserServiceArgs()
        activeArgs[connection] = args
        try {
            Shizuku.bindUserService(args, connection)
        } catch (t: Throwable) {
            activeArgs.remove(connection)
            throw t
        }
    }

    override fun unbindUserService(
        request: UserServiceRequest,
        connection: ServiceConnection,
        remove: Boolean,
    ) {
        val args = activeArgs.remove(connection) ?: request.toUserServiceArgs()
        try {
            Shizuku.unbindUserService(args, connection, remove)
        } catch (t: Throwable) {
            Log.w(TAG, "Ignoring Shizuku unbindUserService error: ${t.message}")
        }
    }

    private fun UserServiceRequest.toUserServiceArgs(): Shizuku.UserServiceArgs =
        Shizuku.UserServiceArgs(componentName)
            .daemon(daemon)
            .processNameSuffix(processNameSuffix)
            .tag(tag)
            .version(version)
            .debuggable(debuggable)
}

@Singleton
internal class ShizukuPrivilegeGranterImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
    private val gateway: ShizukuGateway,
) : ShizukuPrivilegeGranter {

    private val _status = MutableStateFlow(ShizukuStatus.NOT_INSTALLED)
    override val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val grantMutex = Mutex()
    private val requestCodeCounter = AtomicInteger(INITIAL_REQUEST_CODE)

    init {
        gateway.registerBinderListeners(
            onReceived = { refreshStatus() },
            onDead = { refreshStatus() },
        )
        refreshStatus()
    }

    override fun refreshStatus(): ShizukuStatus {
        val next = computeStatus()
        _status.value = next
        return next
    }

    override fun isAvailable(): Boolean {
        val current = refreshStatus()
        return current == ShizukuStatus.PERMISSION_REQUIRED || current == ShizukuStatus.READY
    }

    override fun hasPermission(): Boolean =
        refreshStatus() == ShizukuStatus.READY

    override suspend fun grantPrivileges(): PrivilegeGrantResult =
        executeWithReadyShizuku {
            executeGrantsViaUserService(
                coreCommands = ShizukuShellUserService.buildCoreGrantCommands(context.packageName),
                optionalCommands = ShizukuShellUserService.buildOptionalGrantCommands(context.packageName),
            )
        }

    override suspend fun grantSinglePrivilege(type: GrantCommandType): PrivilegeGrantResult =
        executeWithReadyShizuku {
            executeGrantsViaUserService(
                coreCommands = listOf(ShizukuShellUserService.buildGrantCommand(context.packageName, type)),
                optionalCommands = emptyList(),
            )
        }

    private suspend fun executeWithReadyShizuku(
        block: suspend () -> PrivilegeGrantResult,
    ): PrivilegeGrantResult = grantMutex.withLock {
        withContext(ioDispatcher) {
            when (refreshStatus()) {
                ShizukuStatus.NOT_INSTALLED -> return@withContext PrivilegeGrantResult.ShizukuNotInstalled
                ShizukuStatus.NOT_RUNNING -> return@withContext PrivilegeGrantResult.ShizukuNotRunning
                ShizukuStatus.PERMISSION_REQUIRED -> {
                    val granted = requestPermissionSuspending()
                    val postRequestStatus = refreshStatus()
                    if (!granted) {
                        return@withContext when (postRequestStatus) {
                            ShizukuStatus.NOT_INSTALLED -> PrivilegeGrantResult.ShizukuNotInstalled
                            ShizukuStatus.NOT_RUNNING -> PrivilegeGrantResult.ShizukuNotRunning
                            else -> PrivilegeGrantResult.ShizukuPermissionDenied
                        }
                    }
                    if (postRequestStatus != ShizukuStatus.READY) {
                        return@withContext when (postRequestStatus) {
                            ShizukuStatus.NOT_INSTALLED -> PrivilegeGrantResult.ShizukuNotInstalled
                            ShizukuStatus.NOT_RUNNING -> PrivilegeGrantResult.ShizukuNotRunning
                            else -> PrivilegeGrantResult.ShizukuPermissionDenied
                        }
                    }
                }
                ShizukuStatus.READY -> Unit
            }

            if (!gateway.pingBinder() || gateway.isPreV11()) {
                refreshStatus()
                return@withContext PrivilegeGrantResult.ShizukuNotRunning
            }

            block()
        }
    }

    override fun openShizuku(): Boolean {
        val intent = try {
            context.packageManager.getLaunchIntentForPackage(ShizukuShellUserService.SHIZUKU_PACKAGE_NAME)
        } catch (_: Throwable) {
            null
        } ?: return false

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return context.safeStartActivity(intent)
    }

    private fun computeStatus(): ShizukuStatus {
        val binderAlive = try {
            gateway.pingBinder()
        } catch (_: Throwable) {
            false
        }

        if (binderAlive) {
            val isLegacy = try {
                gateway.isPreV11()
            } catch (_: Throwable) {
                true
            }
            if (isLegacy) return ShizukuStatus.NOT_RUNNING

            val permission = try {
                gateway.checkSelfPermission()
            } catch (_: Throwable) {
                PackageManager.PERMISSION_DENIED
            }
            return if (permission == PackageManager.PERMISSION_GRANTED) {
                ShizukuStatus.READY
            } else {
                ShizukuStatus.PERMISSION_REQUIRED
            }
        }

        return if (isShizukuPackageInstalled()) {
            ShizukuStatus.NOT_RUNNING
        } else {
            ShizukuStatus.NOT_INSTALLED
        }
    }

    private fun isShizukuPackageInstalled(): Boolean =
        try {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(ShizukuShellUserService.SHIZUKU_PACKAGE_NAME, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Throwable) {
            false
        }

    private suspend fun requestPermissionSuspending(): Boolean {
        if (gateway.shouldShowRequestPermissionRationale()) {
            return false
        }

        val requestCode = requestCodeCounter.getAndIncrement()
        return withTimeoutOrNull(PERMISSION_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                lateinit var listener: ShizukuPermissionResultListener
                listener = ShizukuPermissionResultListener { code, grantResult ->
                    if (code == requestCode) {
                        gateway.removeRequestPermissionResultListener(listener)
                        if (continuation.isActive) {
                            continuation.resume(grantResult == PackageManager.PERMISSION_GRANTED)
                        }
                    }
                }
                gateway.addRequestPermissionResultListener(listener)
                continuation.invokeOnCancellation {
                    gateway.removeRequestPermissionResultListener(listener)
                }
                try {
                    gateway.requestPermission(requestCode)
                } catch (t: Throwable) {
                    Log.w(TAG, "Shizuku.requestPermission failed: ${t.message}")
                    gateway.removeRequestPermissionResultListener(listener)
                    if (continuation.isActive) {
                        continuation.resume(false)
                    }
                }
            }
        } ?: false
    }

    private suspend fun executeGrantsViaUserService(
        coreCommands: List<String>,
        optionalCommands: List<String>,
    ): PrivilegeGrantResult {
        val callResult = gateway.withBoundShellService(context, BIND_TIMEOUT_MS) { service ->
            val coreOutputs = coreCommands.map { command ->
                val bundle = service.runCommand(command)
                ShizukuShellUserService.commandOutputFromBundle(bundle)
            }
            val optionalOutputs = optionalCommands.map { command ->
                try {
                    val bundle = service.runCommand(command)
                    ShizukuShellUserService.commandOutputFromBundle(bundle)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (re: RemoteException) {
                    throw re
                } catch (t: Throwable) {
                    ShizukuShellUserService.CommandOutput(
                        exitCode = -1,
                        stdout = "",
                        stderr = t.message ?: t.javaClass.simpleName,
                    )
                }
            }
            ShizukuShellUserService.classifyBatchGrantResults(
                coreResults = coreOutputs,
                optionalResults = optionalOutputs,
            )
        }

        return when (callResult) {
            is ShizukuServiceCallResult.Completed -> callResult.value
            ShizukuServiceCallResult.BinderDead -> {
                refreshStatus()
                PrivilegeGrantResult.ShizukuNotRunning
            }
            is ShizukuServiceCallResult.Error -> when (callResult.throwable) {
                is SecurityException -> PrivilegeGrantResult.HyperOsSecurityBlocked(
                    guidance = ShizukuShellUserService.HYPER_OS_SECURITY_GUIDANCE,
                    stderr = callResult.message,
                )
                is RemoteException -> {
                    refreshStatus()
                    PrivilegeGrantResult.Failed(
                        message = callResult.message.ifBlank {
                            "RemoteException while executing Shizuku grant commands."
                        },
                        stderr = callResult.message,
                    )
                }
                else -> {
                    refreshStatus()
                    if (ShizukuShellUserService.isHyperOsSecurityBlocked("", callResult.message)) {
                        PrivilegeGrantResult.HyperOsSecurityBlocked(
                            guidance = ShizukuShellUserService.HYPER_OS_SECURITY_GUIDANCE,
                            stderr = callResult.message,
                        )
                    } else {
                        PrivilegeGrantResult.Failed(
                            message = callResult.message,
                            stderr = callResult.message,
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val INITIAL_REQUEST_CODE = 1001
        const val PERMISSION_TIMEOUT_MS = 30_000L
        const val BIND_TIMEOUT_MS = DEFAULT_SHIZUKU_BIND_TIMEOUT_MS
    }
}

internal sealed interface ShizukuServiceCallResult<out T> {
    data class Completed<T>(val value: T) : ShizukuServiceCallResult<T>
    data object BinderDead : ShizukuServiceCallResult<Nothing>
    data class Error(val message: String, val throwable: Throwable? = null) : ShizukuServiceCallResult<Nothing>
}

internal suspend fun <T> ShizukuGateway.withBoundShellService(
    context: Context,
    bindTimeoutMs: Long = DEFAULT_SHIZUKU_BIND_TIMEOUT_MS,
    block: (IShizukuShellService) -> T,
): ShizukuServiceCallResult<T> {
    val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    val request = UserServiceRequest(
        componentName = ComponentName(context.packageName, ShizukuShellUserService::class.java.name),
        daemon = false,
        processNameSuffix = ShizukuShellUserService.USER_SERVICE_PROCESS_SUFFIX,
        tag = ShizukuShellUserService.USER_SERVICE_TAG,
        version = ShizukuShellUserService.USER_SERVICE_VERSION,
        debuggable = isDebuggable,
    )

    var activeConnection: ServiceConnection? = null
    return try {
        val binder = withTimeoutOrNull(bindTimeoutMs) {
            suspendCancellableCoroutine<IBinder?> { continuation ->
                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                        if (continuation.isActive) {
                            continuation.resume(service)
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        if (continuation.isActive) {
                            continuation.resume(null)
                        }
                    }
                }
                activeConnection = connection
                try {
                    bindUserService(request, connection)
                } catch (t: Throwable) {
                    Log.w(TAG, "Shizuku.bindUserService failed: ${t.message}")
                    if (continuation.isActive) {
                        continuation.resume(null)
                    }
                }
            }
        }

        if (binder == null) {
            return if (!pingBinder()) {
                ShizukuServiceCallResult.BinderDead
            } else {
                ShizukuServiceCallResult.Error("Timed out or failed while binding Shizuku UserService.")
            }
        }

        val service = IShizukuShellService.Stub.asInterface(binder)
            ?: return ShizukuServiceCallResult.Error("Unable to acquire IShizukuShellService binder interface.")

        ShizukuServiceCallResult.Completed(block(service))
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        ShizukuServiceCallResult.Error(
            message = t.message ?: t.javaClass.simpleName,
            throwable = t,
        )
    } finally {
        activeConnection?.let { connection ->
            try {
                unbindUserService(request, connection, remove = true)
            } catch (t: Throwable) {
                Log.w(TAG, "Ignoring unbind error in finally: ${t.message}")
            }
        }
    }
}

internal const val DEFAULT_SHIZUKU_BIND_TIMEOUT_MS = 15_000L
private const val TAG = "ShizukuPrivilegeGranter"
