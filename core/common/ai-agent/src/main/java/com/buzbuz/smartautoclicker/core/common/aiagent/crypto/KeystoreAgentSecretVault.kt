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
package com.buzbuz.smartautoclicker.core.common.aiagent.crypto

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentSecretVault

import dagger.hilt.android.qualifiers.ApplicationContext

import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Injectable cipher backend enabling deterministic JVM tests without AndroidKeyStore hardware. */
internal interface SecretCipherProvider {
    /** Encrypts [plaintext] returning an opaque IV-prefixed payload, or null if keystore is unavailable. */
    fun encrypt(plaintext: ByteArray): ByteArray?

    /** Decrypts [ciphertextWithIv] returning plaintext bytes, or null if unavailable or invalid. */
    fun decrypt(ciphertextWithIv: ByteArray): ByteArray?
}

/**
 * Hardware-backed AndroidKeyStore AES-256-GCM implementation.
 * Fails closed (returns null) if AndroidKeyStore is unavailable instead of falling back to plaintext.
 */
internal class AndroidKeyStoreCipherProvider : SecretCipherProvider {

    private val keyLock = Any()

    override fun encrypt(plaintext: ByteArray): ByteArray? = try {
        val secretKey = getOrCreateKey() ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        if (iv == null || iv.size != GCM_IV_LENGTH_BYTES) return null
        val encrypted = cipher.doFinal(plaintext)
        ByteArray(iv.size + encrypted.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(encrypted, 0, this, iv.size, encrypted.size)
        }
    } catch (ex: Exception) {
        Log.w(TAG, "Secret encryption unavailable (${ex.javaClass.simpleName})")
        null
    }

    override fun decrypt(ciphertextWithIv: ByteArray): ByteArray? {
        if (ciphertextWithIv.size <= GCM_IV_LENGTH_BYTES) return null
        return try {
            val secretKey = getExistingKey() ?: return null
            val iv = ciphertextWithIv.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val payload = ciphertextWithIv.copyOfRange(GCM_IV_LENGTH_BYTES, ciphertextWithIv.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            cipher.doFinal(payload)
        } catch (ex: Exception) {
            Log.w(TAG, "Secret decryption unavailable (${ex.javaClass.simpleName})")
            null
        }
    }

    private fun getExistingKey(): SecretKey? = synchronized(keyLock) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) return null
        keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey? = synchronized(keyLock) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        keyGenerator.generateKey()
    }

    private companion object {
        const val TAG = "AiAgentKeystoreCipher"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "klickr_ai_agent_vault_aes256_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val AES_KEY_SIZE_BITS = 256
        const val GCM_IV_LENGTH_BYTES = 12
        const val GCM_TAG_LENGTH_BITS = 128
    }
}

/**
 * Encrypted secret vault storing API key and loopback Bearer token in private [SharedPreferences].
 * Never uses plaintext fallback and never logs raw secrets.
 */
@Singleton
class KeystoreAgentSecretVault internal constructor(
    private val prefs: SharedPreferences,
    private val cipherProvider: SecretCipherProvider,
    private val secureRandom: SecureRandom = SecureRandom(),
) : AgentSecretVault {

    private val vaultLock = Any()

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        prefs = context.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE),
        cipherProvider = AndroidKeyStoreCipherProvider(),
    )

    override fun hasApiKey(): Boolean = synchronized(vaultLock) {
        readSecretLocked(KEY_API_KEY) != null
    }

    override fun getApiKey(): String? = synchronized(vaultLock) {
        readSecretLocked(KEY_API_KEY)
    }

    override fun setApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        synchronized(vaultLock) {
            if (trimmed.isEmpty()) {
                prefs.edit().remove(KEY_API_KEY).apply()
                return
            }
            writeSecretLocked(KEY_API_KEY, trimmed)
        }
    }

    override fun clearApiKey() {
        synchronized(vaultLock) {
            prefs.edit().remove(KEY_API_KEY).apply()
        }
    }

    override fun hasBearerToken(): Boolean = synchronized(vaultLock) {
        readSecretLocked(KEY_BEARER_TOKEN) != null
    }

    override fun getBearerToken(): String? = synchronized(vaultLock) {
        readSecretLocked(KEY_BEARER_TOKEN)
    }

    override fun getOrCreateBearerToken(): String = synchronized(vaultLock) {
        readSecretLocked(KEY_BEARER_TOKEN) ?: generateAndPersistTokenLocked()
    }

    override fun regenerateBearerToken(): String = synchronized(vaultLock) {
        generateAndPersistTokenLocked()
    }

    override fun getMaskedBearerTokenPreview(): String {
        val token = getBearerToken() ?: return ""
        if (token.isEmpty()) return ""
        return if (token.length <= VISIBLE_SUFFIX_LENGTH) {
            MASK_PREFIX
        } else {
            MASK_PREFIX + token.takeLast(VISIBLE_SUFFIX_LENGTH)
        }
    }

    private fun generateAndPersistTokenLocked(): String {
        val candidate = generateRandomHexToken()
        return if (writeSecretLocked(KEY_BEARER_TOKEN, candidate)) {
            candidate
        } else {
            // Fail closed: never store plaintext or emit an unpersisted usable token.
            ""
        }
    }

    private fun writeSecretLocked(key: String, value: String): Boolean {
        val plaintext = value.toByteArray(Charsets.UTF_8)
        return try {
            val encrypted = cipherProvider.encrypt(plaintext) ?: return false
            val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
            prefs.edit().putString(key, encoded).apply()
            true
        } finally {
            plaintext.fill(0)
        }
    }

    private fun readSecretLocked(key: String): String? {
        val encoded = prefs.getString(key, null) ?: return null
        if (encoded.isBlank()) return null
        val decoded = try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return null
        }
        val plaintext = cipherProvider.decrypt(decoded) ?: return null
        return try {
            String(plaintext, Charsets.UTF_8).takeIf { it.isNotBlank() }
        } finally {
            plaintext.fill(0)
        }
    }

    private fun generateRandomHexToken(): String {
        val bytes = ByteArray(BEARER_TOKEN_BYTES)
        secureRandom.nextBytes(bytes)
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[v ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        bytes.fill(0)
        return String(chars)
    }

    internal companion object {
        const val PREFS_FILE_NAME = "ai_agent_secrets_v1"
        const val KEY_API_KEY = "api_key_enc"
        const val KEY_BEARER_TOKEN = "bearer_token_enc"
        const val BEARER_TOKEN_BYTES = 32
        const val MASK_PREFIX = "••••••••"
        const val VISIBLE_SUFFIX_LENGTH = 4

        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }
}
