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

import android.os.Build

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import java.io.File
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class AdbKeyStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun getOrCreateKeyMaterial_generatesValidRsa2048AndReloadsIdentically() {
        val dir = tempFolder.newFolder("adb_auth")
        val firstStore = AdbKeyStore(dir)

        val generated = firstStore.getOrCreateKeyMaterial()
        val privateKey = generated.privateKey as RSAPrivateKey
        val publicKey = generated.certificate.publicKey as RSAPublicKey

        assertEquals(2048, privateKey.modulus.bitLength())
        assertEquals(privateKey.modulus, publicKey.modulus)
        assertTrue(generated.certificate.subjectX500Principal.name.contains("CN=Klick'r"))
        generated.certificate.checkValidity()
        generated.certificate.verify(publicKey)

        // New store instance reading persisted files must reload identical keypair & certificate.
        val secondStore = AdbKeyStore(dir)
        val reloaded = secondStore.getOrCreateKeyMaterial()

        assertArrayEquals(generated.privateKey.encoded, reloaded.privateKey.encoded)
        assertArrayEquals(generated.certificate.encoded, reloaded.certificate.encoded)
    }

    @Test
    fun getOrCreateKeyMaterial_regeneratesWhenCorrupted() {
        val dir = tempFolder.newFolder("adb_auth_corrupt")
        val firstStore = AdbKeyStore(dir)
        val original = firstStore.getOrCreateKeyMaterial()

        File(dir, "adb_private.pk8").writeBytes(byteArrayOf(1, 2, 3, 4))
        File(dir, "adb_cert.der").writeBytes(byteArrayOf(5, 6, 7, 8))

        val recoveredStore = AdbKeyStore(dir)
        val recovered = recoveredStore.getOrCreateKeyMaterial()

        recovered.certificate.checkValidity()
        assertNotEquals(
            original.certificate.encoded.toList(),
            recovered.certificate.encoded.toList(),
        )
    }
}
