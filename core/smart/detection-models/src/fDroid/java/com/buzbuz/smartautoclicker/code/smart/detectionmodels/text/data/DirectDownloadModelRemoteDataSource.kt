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

import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers.IO
import com.buzbuz.smartautoclicker.code.smart.detectionmodels.text.domain.OCRAlphabet

import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class DirectDownloadModelRemoteDataSource @Inject constructor(
    @ApplicationContext context: Context,
    @param:Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
): RecognitionModelsRemoteDataSource {

    private val _currentlyDownloading: MutableStateFlow<Map<OCRAlphabet, Int>> = MutableStateFlow(emptyMap())
    override val currentlyDownloading: StateFlow<Map<OCRAlphabet, Int>> = _currentlyDownloading

    private val recognitionModelsDataDir: File = context.recognitionModelsDataDir()


    override suspend fun downloadRecognitionModel(alphabet: OCRAlphabet, onSuccess: () -> Unit) {
        if (currentlyDownloading.value.contains(alphabet)) {
            Log.w(TAG, "Ignore download request for $alphabet model")
            return
        }
        _currentlyDownloading.update { old -> old + (alphabet to 0) }

        withContext(ioDispatcher) {
            val destDir = recognitionModelsDataDir.recognitionModelDataDir(alphabet)
            val zipFile = File(destDir, "${alphabet.toRecognitionModelDataDirName()}_model.zip")

            try {
                // Download
                destDir.mkdirs()
                val downloadSuccess = downloadFile(
                    url = alphabet.getRecognitionModelUrl(),
                    dest = zipFile,
                    onProgress = { progress ->
                        _currentlyDownloading.update { old -> old + (alphabet to (progress * 0.85).toInt()) }
                    }
                )
                if (!downloadSuccess) return@withContext

                // Extract
                val extractSuccess = unzip(
                    zipFile = zipFile,
                    destDir = destDir,
                    onProgress = { progress ->
                        _currentlyDownloading.update { old -> old + (alphabet to (85 + progress * 0.15).toInt()) }
                    }
                )
                if (!extractSuccess) return@withContext

                onSuccess()
                _currentlyDownloading.update { old -> old - alphabet }
            } catch (ex: Exception) {
                Log.e(TAG, "Can't download recognition model for alphabet $alphabet", ex)
            } finally {
                zipFile.delete()
            }
        }

        _currentlyDownloading.update { old -> old - alphabet }
    }

    internal fun downloadFile(url: String, dest: File, onProgress: (Int) -> Unit): Boolean {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
            }

            val responseCode = connection.responseCode
            if (responseCode != HttpURLConnection.HTTP_OK) {
                Log.e(TAG, "Unexpected HTTP response $responseCode while downloading models file")
                return false
            }

            val totalBytes = connection.contentLengthLong
            var bytesRead = 0L
            connection.inputStream.use { input ->
                dest.outputStream().use { output ->

                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var bytes = input.read(buffer)

                    while (bytes >= 0) {
                        output.write(buffer, 0, bytes)
                        bytesRead += bytes
                        if (totalBytes > 0) {
                            onProgress((bytesRead * 100 / totalBytes).toInt().coerceIn(0, 100))
                        }
                        bytes = input.read(buffer)
                    }
                }
            }

            return true
        } catch (ex: Exception) {
            Log.e(TAG, "Error while downloading models file", ex)
            return false
        } finally {
            connection?.disconnect()
        }
    }

    internal fun unzip(zipFile: File, destDir: File, onProgress: (Int) -> Unit): Boolean {
        val extractedFiles = mutableListOf<File>()
        try {
            val totalEntries = ZipFile(zipFile).use { it.size() }
            if (totalEntries <= 0) return false

            destDir.mkdirs()
            val destCanonical = destDir.canonicalFile
            var processed = 0

            ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val normalizedName = entry.name.replace('\\', '/')
                    if (isUnsafeZipEntryPath(normalizedName)) {
                        Log.e(TAG, "Blocked unsafe zip entry: ${entry.name}")
                        extractedFiles.forEach(File::delete)
                        return false
                    }

                    if (!entry.isDirectory) {
                        // Strip any leading directory from the zip entry — we only want the file name
                        val fileName = normalizedName.substringAfterLast('/')
                        if (fileName.isBlank() || fileName == "." || fileName == "..") {
                            Log.e(TAG, "Blocked invalid zip entry name: ${entry.name}")
                            extractedFiles.forEach(File::delete)
                            return false
                        }

                        val outFile = File(destCanonical, fileName)
                        if (outFile.canonicalFile.parentFile != destCanonical) {
                            Log.e(TAG, "Blocked zip-slip entry: ${entry.name}")
                            extractedFiles.forEach(File::delete)
                            return false
                        }

                        outFile.outputStream().use { zis.copyTo(it) }
                        extractedFiles += outFile
                    }

                    processed++
                    onProgress((processed * 100 / totalEntries).coerceIn(0, 100))

                    zis.closeEntry()
                    entry = zis.nextEntry
                }

                return true
            }
        } catch (ex: Exception) {
            extractedFiles.forEach(File::delete)
            Log.e(TAG, "Error while installing models file", ex)
            return false
        }
    }

    private fun isUnsafeZipEntryPath(normalizedName: String): Boolean =
        normalizedName.isBlank() ||
            normalizedName.contains('\u0000') ||
            normalizedName.startsWith('/') ||
            normalizedName.split('/').any { it == ".." }
}

private fun OCRAlphabet.getRecognitionModelUrl(): String =
    "${GITHUB_BASE_URL}${name.lowercase()}.zip"

private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 30_000
private const val GITHUB_BASE_URL = "https://github.com/Nain57/Smart-AutoClicker/releases/download/recognition-models-1.0.0/"
private const val TAG = "DirectDownloadModelRemoteDataSource"
