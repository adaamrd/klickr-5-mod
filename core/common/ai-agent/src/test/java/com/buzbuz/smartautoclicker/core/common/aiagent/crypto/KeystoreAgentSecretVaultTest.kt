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
import android.os.Build

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

import java.util.UUID

@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.Q])
class KeystoreAgentSecretVaultTest {

    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        prefs = context.getSharedPreferences("test_secret_vault_${UUID.randomUUID()}", Context.MODE_PRIVATE)
    }

    @After
    fun tearDown() {
        prefs.edit().clear().commit()
    }

    @Test
    fun apiKey_encryptsRoundTripsAndTrimsWhitespace() {
        val vault = KeystoreAgentSecretVault(prefs, DeterministicTestCipherProvider())

        assertFalse(vault.hasApiKey())
        assertNull(vault.getApiKey())

        vault.setApiKey("  sk-test-secret-12345  ")

        assertTrue(vault.hasApiKey())
        assertEquals("sk-test-secret-12345", vault.getApiKey())
        val rawStored = prefs.getString(KeystoreAgentSecretVault.KEY_API_KEY, null)
        assertTrue(!rawStored.isNullOrBlank())
        assertFalse(rawStored!!.contains("sk-test-secret-12345"))
    }

    @Test
    fun apiKey_blankClearsExistingKey() {
        val vault = KeystoreAgentSecretVault(prefs, DeterministicTestCipherProvider())
        vault.setApiKey("AIzaTestKey")
        assertTrue(vault.hasApiKey())

        vault.setApiKey("   ")

        assertFalse(vault.hasApiKey())
        assertNull(vault.getApiKey())
    }

    @Test
    fun clearApiKey_removesStoredValue() {
        val vault = KeystoreAgentSecretVault(prefs, DeterministicTestCipherProvider())
        vault.setApiKey("AIzaTestKey")

        vault.clearApiKey()

        assertFalse(vault.hasApiKey())
        assertNull(vault.getApiKey())
    }

    @Test
    fun bearerToken_generates64LowercaseHexAndIsStableUntilRegenerated() {
        val vault = KeystoreAgentSecretVault(prefs, DeterministicTestCipherProvider())
        assertFalse(vault.hasBearerToken())
        assertEquals("", vault.getMaskedBearerTokenPreview())

        val first = vault.getOrCreateBearerToken()
        val again = vault.getOrCreateBearerToken()
        assertEquals(64, first.length)
        assertTrue(HEX_64_REGEX.matches(first))
        assertEquals(first, again)
        assertTrue(vault.hasBearerToken())

        val rawStored = prefs.getString(KeystoreAgentSecretVault.KEY_BEARER_TOKEN, null)
        assertFalse(rawStored!!.contains(first))

        val preview = vault.getMaskedBearerTokenPreview()
        assertEquals("${KeystoreAgentSecretVault.MASK_PREFIX}${first.takeLast(4)}", preview)
        assertFalse(preview.contains(first))

        val regenerated = vault.regenerateBearerToken()
        assertEquals(64, regenerated.length)
        assertTrue(HEX_64_REGEX.matches(regenerated))
        assertNotEquals(first, regenerated)
        assertEquals(regenerated, vault.getBearerToken())
    }

    @Test
    fun unavailableKeystore_failsClosedWithoutPlaintextFallback() {
        val vault = KeystoreAgentSecretVault(prefs, UnavailableCipherProvider())

        vault.setApiKey("sk-must-not-be-plaintext")
        val token = vault.getOrCreateBearerToken()

        assertTrue(prefs.all.isEmpty())
        assertFalse(vault.hasApiKey())
        assertNull(vault.getApiKey())
        assertEquals("", token)
        assertFalse(vault.hasBearerToken())
        assertNull(vault.getBearerToken())
        assertEquals("", vault.getMaskedBearerTokenPreview())
    }

    private class DeterministicTestCipherProvider : SecretCipherProvider {
        private val header = ByteArray(12) { idx -> (idx + 1).toByte() }
        private val xorKey = 0x5A

        override fun encrypt(plaintext: ByteArray): ByteArray {
            val out = ByteArray(header.size + plaintext.size)
            System.arraycopy(header, 0, out, 0, header.size)
            for (i in plaintext.indices) {
                out[header.size + i] = (plaintext[i].toInt() xor xorKey).toByte()
            }
            return out
        }

        override fun decrypt(ciphertextWithIv: ByteArray): ByteArray? {
            if (ciphertextWithIv.size <= header.size) return null
            val out = ByteArray(ciphertextWithIv.size - header.size)
            for (i in out.indices) {
                out[i] = (ciphertextWithIv[header.size + i].toInt() xor xorKey).toByte()
            }
            return out
        }
    }

    private class UnavailableCipherProvider : SecretCipherProvider {
        override fun encrypt(plaintext: ByteArray): ByteArray? = null
        override fun decrypt(ciphertextWithIv: ByteArray): ByteArray? = null
    }

    private companion object {
        val HEX_64_REGEX = Regex("^[0-9a-f]{64}$")
    }
}
