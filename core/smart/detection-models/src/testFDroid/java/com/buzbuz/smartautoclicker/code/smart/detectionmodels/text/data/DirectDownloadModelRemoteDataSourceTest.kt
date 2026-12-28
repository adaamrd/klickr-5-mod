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
package com.buzbuz.smartautoclicker.code.smart.detectionmodels.text.data

import android.content.Context
import android.util.Log

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll

import kotlinx.coroutines.test.StandardTestDispatcher

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class DirectDownloadModelRemoteDataSourceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dataSource: DirectDownloadModelRemoteDataSource

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        every { Log.e(any(), any(), any<Throwable>()) } returns 0

        val mockContext = mockk<Context> {
            every { filesDir } returns tempFolder.root
        }
        dataSource = DirectDownloadModelRemoteDataSource(mockContext, StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `downloadFile saves body and reports progress on HTTP 200`() {
        val payload = "model-payload-bytes".toByteArray()
        val dest = File(tempFolder.root, "model.zip")
        val progressUpdates = mutableListOf<Int>()

        withLocalHttpServer(
            responses = listOf(HttpResponse(code = 200, reason = "OK", body = payload)),
        ) { baseUrl ->
            val success = dataSource.downloadFile("$baseUrl/latin.zip", dest) { progressUpdates += it }

            assertTrue(success)
            assertArrayEquals(payload, dest.readBytes())
            assertEquals(100, progressUpdates.last())
        }
    }

    @Test
    fun `downloadFile returns false without creating file on HTTP non-200`() {
        val dest = File(tempFolder.root, "missing.zip")
        val progressUpdates = mutableListOf<Int>()

        withLocalHttpServer(
            responses = listOf(HttpResponse(code = 404, reason = "Not Found", body = "nope".toByteArray())),
        ) { baseUrl ->
            val success = dataSource.downloadFile("$baseUrl/missing.zip", dest) { progressUpdates += it }

            assertFalse(success)
            assertFalse(dest.exists())
            assertTrue(progressUpdates.isEmpty())
        }
    }

    @Test
    fun `downloadFile follows HTTP redirect to 200 response`() {
        val payload = "redirected-model".toByteArray()
        val dest = File(tempFolder.root, "redirected.zip")

        withLocalHttpServer(
            responses = listOf(
                HttpResponse(
                    code = 302,
                    reason = "Found",
                    locationPath = "/target.zip",
                ),
                HttpResponse(code = 200, reason = "OK", body = payload),
            ),
        ) { baseUrl ->
            val success = dataSource.downloadFile("$baseUrl/start.zip", dest) {}

            assertTrue(success)
            assertArrayEquals(payload, dest.readBytes())
        }
    }

    @Test
    fun `unzip extracts flat model files and strips leading directories`() {
        val zipFile = createZip(
            "valid.zip",
            listOf(
                "latin/" to null,
                "latin/$OCR_RECOGNITION_MODEL_FILE" to "bin-data".toByteArray(),
                "latin/$OCR_RECOGNITION_MODEL_PARAMS_FILE" to "param-data".toByteArray(),
                OCR_RECOGNITION_MODEL_DICTIONARY_FILE to "dict-data".toByteArray(),
            ),
        )
        val destDir = File(tempFolder.root, "out_valid")
        val progressUpdates = mutableListOf<Int>()

        val success = dataSource.unzip(zipFile, destDir) { progressUpdates += it }

        assertTrue(success)
        assertEquals("bin-data", File(destDir, OCR_RECOGNITION_MODEL_FILE).readText())
        assertEquals("param-data", File(destDir, OCR_RECOGNITION_MODEL_PARAMS_FILE).readText())
        assertEquals("dict-data", File(destDir, OCR_RECOGNITION_MODEL_DICTIONARY_FILE).readText())
        assertEquals(100, progressUpdates.last())
    }

    @Test
    fun `unzip returns false for empty zip without dividing by zero`() {
        val zipFile = File(tempFolder.root, "empty.zip").apply {
            writeBytes(EMPTY_ZIP_BYTES)
        }
        val destDir = File(tempFolder.root, "out_empty")
        val progressUpdates = mutableListOf<Int>()

        val success = dataSource.unzip(zipFile, destDir) { progressUpdates += it }

        assertFalse(success)
        assertTrue(progressUpdates.isEmpty())
    }

    @Test
    fun `unzip rejects zip slip traversal entries and cleans up earlier files`() {
        val zipFile = createZip(
            "zip_slip.zip",
            listOf(
                OCR_RECOGNITION_MODEL_FILE to "ok".toByteArray(),
                "../../evil.txt" to "bad".toByteArray(),
            ),
        )
        val destDir = File(tempFolder.root, "nested/out_slip")

        val success = dataSource.unzip(zipFile, destDir) {}

        assertFalse(success)
        assertFalse(File(destDir, OCR_RECOGNITION_MODEL_FILE).exists())
        assertFalse(File(tempFolder.root, "evil.txt").exists())
    }

    @Test
    fun `unzip rejects backslash traversal and dot entries`() {
        val backslashZip = createZip(
            "backslash_slip.zip",
            listOf("dir\\..\\evil.txt" to "bad".toByteArray()),
        )
        val dotZip = createZip(
            "dot_entry.zip",
            listOf("sub/." to "bad".toByteArray()),
        )
        val blankZip = createZip(
            "blank_entry.zip",
            listOf(" " to "bad".toByteArray()),
        )
        val destDir = File(tempFolder.root, "out_invalid_names")

        assertFalse(dataSource.unzip(backslashZip, destDir) {})
        assertFalse(dataSource.unzip(dotZip, destDir) {})
        assertFalse(dataSource.unzip(blankZip, destDir) {})
        assertFalse(File(destDir, "evil.txt").exists())
    }

    @Test
    fun `unzip rejects absolute path entry`() {
        val zipFile = createZip(
            "absolute_entry.zip",
            listOf("/etc/evil.txt" to "bad".toByteArray()),
        )
        val destDir = File(tempFolder.root, "out_absolute")

        assertFalse(dataSource.unzip(zipFile, destDir) {})
        assertFalse(File(destDir, "evil.txt").exists())
    }

    @Test
    fun `unzip returns false for corrupt zip file`() {
        val corruptZip = File(tempFolder.root, "corrupt.zip").apply {
            writeText("not a valid zip archive")
        }
        val destDir = File(tempFolder.root, "out_corrupt")

        assertFalse(dataSource.unzip(corruptZip, destDir) {})
    }

    private fun createZip(name: String, entries: List<Pair<String, ByteArray?>>): File {
        val file = File(tempFolder.root, name)
        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (entryName, content) ->
                zos.putNextEntry(ZipEntry(entryName))
                if (content != null) zos.write(content)
                zos.closeEntry()
            }
        }
        return file
    }

    private data class HttpResponse(
        val code: Int,
        val reason: String,
        val body: ByteArray = ByteArray(0),
        val locationPath: String? = null,
    )

    private fun withLocalHttpServer(responses: List<HttpResponse>, block: (baseUrl: String) -> Unit) {
        ServerSocket(0, 4, InetAddress.getLoopbackAddress()).use { serverSocket ->
            serverSocket.soTimeout = 5_000
            val baseUrl = "http://127.0.0.1:${serverSocket.localPort}"
            val serverThread = thread(isDaemon = true) {
                responses.forEach { response ->
                    val client = try {
                        serverSocket.accept()
                    } catch (_: Exception) {
                        return@thread
                    }
                    client.use { socket ->
                        socket.soTimeout = 5_000
                        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val out = socket.getOutputStream()
                        val headerBuilder = StringBuilder()
                            .append("HTTP/1.1 ${response.code} ${response.reason}\r\n")
                            .append("Content-Length: ${response.body.size}\r\n")
                            .append("Connection: close\r\n")
                        if (response.locationPath != null) {
                            headerBuilder.append("Location: $baseUrl${response.locationPath}\r\n")
                        }
                        headerBuilder.append("\r\n")
                        out.write(headerBuilder.toString().toByteArray(Charsets.US_ASCII))
                        if (response.body.isNotEmpty()) out.write(response.body)
                        out.flush()
                    }
                }
            }

            try {
                block(baseUrl)
            } finally {
                serverSocket.close()
                serverThread.join(5_000)
            }
        }
    }

    private companion object {
        // Canonical 22-byte End of Central Directory record for an empty ZIP archive.
        val EMPTY_ZIP_BYTES = byteArrayOf(
            0x50, 0x4B, 0x05, 0x06,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00,
            0x00, 0x00,
        )
    }
}
