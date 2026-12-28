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

import android.content.Context
import android.os.Build
import android.util.Log

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.PrivilegeGrantResult

import dagger.hilt.android.qualifiers.ApplicationContext

import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream

import org.conscrypt.Conscrypt

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.security.PrivateKey
import java.security.Security
import java.security.cert.Certificate
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Concrete [AbsAdbConnectionManager] backed by [AdbKeyStore] and Conscrypt TLS provider.
 */
@Singleton
class KlickrAdbConnectionManager @Inject constructor(
    private val keyStore: AdbKeyStore,
) : AbsAdbConnectionManager() {

    init {
        ensureConscryptInstalled()
        setApi(Build.VERSION.SDK_INT)
    }

    override fun getPrivateKey(): PrivateKey =
        keyStore.getOrCreateKeyMaterial().privateKey

    override fun getCertificate(): Certificate =
        keyStore.getOrCreateKeyMaterial().certificate

    override fun getDeviceName(): String = DEVICE_NAME

    internal companion object {
        private const val TAG = "KlickrAdbConnManager"
        private const val DEVICE_NAME = "Klickr"
        private const val CONSCRYPT_PROVIDER_NAME = "Conscrypt"

        private val conscryptAttempted = AtomicBoolean(false)

        fun ensureConscryptInstalled() {
            if (conscryptAttempted.get()) return
            synchronized(conscryptAttempted) {
                if (conscryptAttempted.get()) return
                try {
                    if (Security.getProvider(CONSCRYPT_PROVIDER_NAME) == null) {
                        Security.insertProviderAt(Conscrypt.newProvider(), 1)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Unable to install Conscrypt provider (expected in JVM unit tests).", t)
                } finally {
                    conscryptAttempted.set(true)
                }
            }
        }
    }
}

/** [WirelessAdbGateway] implementation backed by `libadb-android`. */
@Singleton
class LibAdbWirelessGateway @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val connectionManager: KlickrAdbConnectionManager,
) : WirelessAdbGateway {

    override fun pair(host: String, port: Int, pairingCode: String): Boolean {
        KlickrAdbConnectionManager.ensureConscryptInstalled()
        return connectionManager.pair(host, port, pairingCode)
    }

    override fun connect(host: String?, port: Int?): Boolean {
        KlickrAdbConnectionManager.ensureConscryptInstalled()

        if (!host.isNullOrBlank() && port != null && port in 1..65535) {
            try {
                if (connectionManager.connect(host, port)) return true
            } catch (t: Throwable) {
                Log.w(TAG, "Direct connect to $host:$port failed; trying autoConnect.", t)
            }
        }

        return connectionManager.autoConnect(context, AUTO_CONNECT_TIMEOUT_MS)
    }

    override fun executeGrantCommands(packageName: String): PrivilegeGrantResult {
        if (!AdbGrantCommands.isValidPackageName(packageName)) {
            return PrivilegeGrantResult.Failed("Invalid package name: $packageName")
        }

        val expectedCount = AdbGrantCommands.buildCommands(packageName).size
        val script = AdbGrantCommands.buildShellScript(packageName)
        var stream: AdbStream? = null
        val outputBuilder = StringBuilder()

        return try {
            stream = connectionManager.openStream(SHELL_DESTINATION)
            val outputStream = stream.openOutputStream()
            outputStream.write(script.toByteArray(StandardCharsets.UTF_8))
            outputStream.flush()

            val reader = BufferedReader(
                InputStreamReader(stream.openInputStream(), StandardCharsets.UTF_8),
            )
            try {
                while (true) {
                    val line = reader.readLine() ?: break
                    outputBuilder.append(line).append('\n')
                }
            } catch (ioEx: IOException) {
                // adbd sends CLSE after `exit`, which may surface as IOException on some revisions.
                val parsedCount = AdbGrantCommands.countParsedExitMarkers(
                    outputBuilder.toString(),
                    expectedCount,
                )
                if (parsedCount < expectedCount) {
                    throw ioEx
                }
                Log.d(TAG, "ADB shell stream closed after all $parsedCount exit markers received.")
            }

            AdbGrantCommands.parseResult(outputBuilder.toString(), expectedCount)
        } catch (t: Throwable) {
            val partial = outputBuilder.toString().trim()
            if (AdbGrantCommands.isHyperOsSecurityBlock(partial) ||
                AdbGrantCommands.isHyperOsSecurityBlock(t.message.orEmpty())
            ) {
                PrivilegeGrantResult.HyperOsSecurityBlocked(
                    guidance = AdbGrantCommands.HYPER_OS_SECURITY_GUIDANCE,
                    stdout = partial,
                    stderr = t.message.orEmpty(),
                )
            } else {
                PrivilegeGrantResult.Failed(
                    message = t.message ?: "Failed to execute ADB grant commands.",
                    stdout = partial,
                    stderr = t.javaClass.simpleName,
                )
            }
        } finally {
            try {
                stream?.close()
            } catch (_: Throwable) {
                // Ignore close failures on already-terminated streams.
            }
        }
    }

    override fun disconnect() {
        try {
            if (connectionManager.isConnected) {
                connectionManager.disconnect()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Error while disconnecting ADB connection.", t)
        }
    }

    private companion object {
        const val TAG = "LibAdbWirelessGateway"
        const val SHELL_DESTINATION = "shell:"
        const val AUTO_CONNECT_TIMEOUT_MS = 10_000L
    }
}
