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
import android.util.Log

import dagger.hilt.android.qualifiers.ApplicationContext

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** RSA-2048 private key paired with its self-signed X.509 certificate for ADB TLS/auth. */
class AdbKeyMaterial(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
)

/**
 * Persists Klick'r's RSA-2048 keypair and self-signed X.509 certificate under
 * `context.noBackupFilesDir/adb_auth/` so the private key is excluded from cloud backups.
 */
@Singleton
class AdbKeyStore internal constructor(
    private val storageDir: File,
) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        storageDir = File(context.noBackupFilesDir, KEY_DIR_NAME),
    )

    private val privateKeyFile: File
        get() = File(storageDir, PRIVATE_KEY_FILE_NAME)

    private val certificateFile: File
        get() = File(storageDir, CERTIFICATE_FILE_NAME)

    @Volatile
    private var cached: AdbKeyMaterial? = null

    @Synchronized
    fun getOrCreateKeyMaterial(): AdbKeyMaterial {
        cached?.let { return it }

        val loaded = tryLoadExisting()
        if (loaded != null) {
            cached = loaded
            return loaded
        }

        clearFiles()
        val generated = generateAndPersist()
        cached = generated
        return generated
    }

    private fun tryLoadExisting(): AdbKeyMaterial? {
        if (!privateKeyFile.isFile || !certificateFile.isFile) return null
        if (privateKeyFile.length() == 0L || certificateFile.length() == 0L) return null

        return try {
            val privateBytes = privateKeyFile.readBytes()
            val certBytes = certificateFile.readBytes()

            val keyFactory = KeyFactory.getInstance(KEY_ALGORITHM)
            val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(privateBytes))

            val certFactory = CertificateFactory.getInstance(CERT_TYPE_X509)
            val certificate = ByteArrayInputStream(certBytes).use { input ->
                certFactory.generateCertificate(input) as X509Certificate
            }

            if (!isValidKeyMaterial(privateKey, certificate)) {
                Log.w(TAG, "Stored ADB key material failed validation; regenerating.")
                null
            } else {
                AdbKeyMaterial(privateKey, certificate)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load stored ADB key material; regenerating.", t)
            null
        }
    }

    private fun isValidKeyMaterial(privateKey: PrivateKey, certificate: X509Certificate): Boolean {
        if (privateKey !is RSAPrivateKey) return false
        val publicKey = certificate.publicKey as? RSAPublicKey ?: return false
        if (privateKey.modulus.bitLength() < KEY_SIZE_BITS) return false
        if (privateKey.modulus != publicKey.modulus) return false

        return try {
            certificate.checkValidity()
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun generateAndPersist(): AdbKeyMaterial {
        val secureRandom = SecureRandom()
        val keyPairGenerator = KeyPairGenerator.getInstance(KEY_ALGORITHM)
        keyPairGenerator.initialize(KEY_SIZE_BITS, secureRandom)
        val keyPair: KeyPair = keyPairGenerator.generateKeyPair()

        val certificate = createSelfSignedCertificate(keyPair, secureRandom)
        persistAtomically(keyPair.private, certificate)

        return AdbKeyMaterial(
            privateKey = keyPair.private,
            certificate = certificate,
        )
    }

    private fun createSelfSignedCertificate(
        keyPair: KeyPair,
        secureRandom: SecureRandom,
    ): X509Certificate {
        val nowMs = System.currentTimeMillis()
        val notBefore = Date(nowMs - CLOCK_SKEW_BUFFER_MS)
        val notAfter = Date(nowMs + CERT_VALIDITY_MS)
        val subject = X500Name(CERTIFICATE_SUBJECT_DN)
        val serialNumber = generatePositiveSerial(secureRandom)

        val certificateBuilder = JcaX509v3CertificateBuilder(
            subject,
            serialNumber,
            notBefore,
            notAfter,
            subject,
            keyPair.public,
        )
        val contentSigner = JcaContentSignerBuilder(SIGNATURE_ALGORITHM).build(keyPair.private)
        val holder = certificateBuilder.build(contentSigner)

        return JcaX509CertificateConverter().getCertificate(holder)
    }

    private fun generatePositiveSerial(secureRandom: SecureRandom): BigInteger {
        val candidate = BigInteger(SERIAL_BIT_LENGTH, secureRandom).abs()
        return if (candidate == BigInteger.ZERO) BigInteger.ONE else candidate
    }

    private fun persistAtomically(privateKey: PrivateKey, certificate: X509Certificate) {
        if (!storageDir.exists()) {
            storageDir.mkdirs()
        }
        writeBytesAtomically(privateKeyFile, privateKey.encoded)
        writeBytesAtomically(certificateFile, certificate.encoded)
    }

    private fun writeBytesAtomically(target: File, bytes: ByteArray) {
        val tempFile = File(target.parentFile, "${target.name}.tmp")
        tempFile.writeBytes(bytes)
        if (!tempFile.renameTo(target)) {
            target.writeBytes(bytes)
            tempFile.delete()
        }
    }

    private fun clearFiles() {
        try {
            if (privateKeyFile.exists()) privateKeyFile.delete()
            if (certificateFile.exists()) certificateFile.delete()
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to clear corrupted ADB key files.", t)
        }
    }

    private companion object {
        const val TAG = "AdbKeyStore"
        const val KEY_DIR_NAME = "adb_auth"
        const val PRIVATE_KEY_FILE_NAME = "adb_private.pk8"
        const val CERTIFICATE_FILE_NAME = "adb_cert.der"
        const val KEY_ALGORITHM = "RSA"
        const val CERT_TYPE_X509 = "X.509"
        const val SIGNATURE_ALGORITHM = "SHA256withRSA"
        const val CERTIFICATE_SUBJECT_DN = "CN=Klick'r"
        const val KEY_SIZE_BITS = 2048
        const val SERIAL_BIT_LENGTH = 64
        val CLOCK_SKEW_BUFFER_MS: Long = TimeUnit.DAYS.toMillis(1)
        val CERT_VALIDITY_MS: Long = TimeUnit.DAYS.toMillis(365L * 10L)
    }
}
