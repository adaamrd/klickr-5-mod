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
package com.buzbuz.smartautoclicker.feature.launcher.ui.settings

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore

import androidx.annotation.RequiresApi

import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers

import dagger.hilt.android.qualifiers.ApplicationContext

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

import javax.inject.Inject

/** Prepared destination URI in the shared sync folder with cleanup callbacks. */
data class SyncDestination(
    val uri: Uri,
    val finalize: suspend () -> Unit,
    val discard: suspend () -> Unit,
)

/**
 * Writes/reads sync files under `Download/KlickrSync/` via [MediaStore.Downloads] (API 29+)
 * or `getExternalFilesDir("sync")` on older API levels so Shizuku (UID 2000) can copy them.
 */
class SyncFileWriter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:Dispatcher(HiltCoroutineDispatchers.IO) private val ioDispatcher: CoroutineDispatcher,
) {

    suspend fun writeTextFile(fileName: String, mimeType: String, content: String): Result<Unit> =
        withContext(ioDispatcher) {
            val destination = prepareDestinationInternal(fileName, mimeType).getOrElse { error ->
                return@withContext Result.failure(error)
            }
            try {
                val outputStream = context.contentResolver.openOutputStream(destination.uri, "wt")
                    ?: throw IOException("Unable to open output stream for $fileName.")
                outputStream.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
                destination.finalize()
                Result.success(Unit)
            } catch (ce: CancellationException) {
                withContext(NonCancellable) { destination.discard() }
                throw ce
            } catch (ex: Exception) {
                destination.discard()
                Result.failure(ex)
            }
        }

    suspend fun prepareDestination(fileName: String, mimeType: String): Result<SyncDestination> =
        withContext(ioDispatcher) {
            prepareDestinationInternal(fileName, mimeType)
        }

    suspend fun readUtf8FromUri(uri: Uri, maxBytes: Int = MAX_SETTINGS_JSON_BYTES): Result<String> =
        withContext(ioDispatcher) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure(IOException("Unable to open selected file."))
                val content = inputStream.use { stream -> readUtf8WithLimit(stream, maxBytes) }
                Result.success(content)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                Result.failure(ex)
            }
        }

    private fun prepareDestinationInternal(fileName: String, mimeType: String): Result<SyncDestination> =
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                prepareMediaStoreDestination(fileName, mimeType)
            } else {
                prepareLegacyDestination(fileName)
            }
        } catch (ex: Exception) {
            Result.failure(ex)
        }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun prepareMediaStoreDestination(fileName: String, mimeType: String): Result<SyncDestination> {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relativePathWithSlash = "${Environment.DIRECTORY_DOWNLOADS}/$SYNC_FOLDER_NAME/"
        val relativePathNoSlash = "${Environment.DIRECTORY_DOWNLOADS}/$SYNC_FOLDER_NAME"

        val existingUri = findExistingMediaStoreEntry(
            collection = collection,
            fileName = fileName,
            relativePathWithSlash = relativePathWithSlash,
            relativePathNoSlash = relativePathNoSlash,
        )

        val targetUri: Uri = if (existingUri != null) {
            val markPending = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            }
            val updated = try {
                resolver.update(existingUri, markPending, null, null)
            } catch (_: SecurityException) {
                0
            }
            if (updated > 0) {
                existingUri
            } else {
                // Attempt to remove stale app-owned entry before re-inserting; fail loudly if owned by another app.
                val deleted = try {
                    resolver.delete(existingUri, null, null)
                } catch (_: SecurityException) {
                    0
                }
                if (deleted <= 0) {
                    return Result.failure(
                        IOException("Existing $fileName in $relativePathWithSlash cannot be overwritten.")
                    )
                }
                insertPendingMediaStoreEntry(collection, fileName, mimeType, relativePathWithSlash)
            }
        } else {
            insertPendingMediaStoreEntry(collection, fileName, mimeType, relativePathWithSlash)
        }

        return Result.success(
            SyncDestination(
                uri = targetUri,
                finalize = {
                    withContext(ioDispatcher) {
                        val publish = ContentValues().apply {
                            put(MediaStore.MediaColumns.IS_PENDING, 0)
                        }
                        resolver.update(targetUri, publish, null, null)
                    }
                },
                discard = {
                    withContext(ioDispatcher) {
                        try {
                            resolver.delete(targetUri, null, null)
                        } catch (_: Exception) {
                            // Best-effort cleanup of failed sync artifact.
                        }
                    }
                },
            )
        )
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun findExistingMediaStoreEntry(
        collection: Uri,
        fileName: String,
        relativePathWithSlash: String,
        relativePathNoSlash: String,
    ): Uri? {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection =
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND " +
                "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
        val selectionArgs = arrayOf(fileName, relativePathWithSlash, relativePathNoSlash)
        context.contentResolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                return Uri.withAppendedPath(collection, id.toString())
            }
        }
        return null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun insertPendingMediaStoreEntry(
        collection: Uri,
        fileName: String,
        mimeType: String,
        relativePath: String,
    ): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return context.contentResolver.insert(collection, values)
            ?: throw IOException("Failed to create MediaStore entry for $fileName.")
    }

    private fun prepareLegacyDestination(fileName: String): Result<SyncDestination> {
        val dir = context.getExternalFilesDir(LEGACY_SYNC_DIR_NAME)
            ?: return Result.failure(IOException("External files directory is unavailable."))
        if (!dir.exists() && !dir.mkdirs()) {
            return Result.failure(IOException("Failed to create sync directory."))
        }
        val targetFile = File(dir, fileName)
        return Result.success(
            SyncDestination(
                uri = Uri.fromFile(targetFile),
                finalize = {},
                discard = {
                    withContext(ioDispatcher) {
                        if (targetFile.exists()) {
                            targetFile.delete()
                        }
                    }
                },
            )
        )
    }

    private fun readUtf8WithLimit(stream: InputStream, maxBytes: Int): String {
        val buffer = ByteArray(READ_BUFFER_SIZE)
        val output = ByteArrayOutputStream()
        var totalRead = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            totalRead += read
            if (totalRead > maxBytes) {
                throw IllegalArgumentException("File exceeds maximum size ($maxBytes bytes).")
            }
            output.write(buffer, 0, read)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val SYNC_SETTINGS_FILE_NAME = "klickr_settings.json"
        const val SYNC_SCENARIOS_FILE_NAME = "klickr_scenarios.zip"
        const val MIME_JSON = "application/json"
        const val MIME_ZIP = "application/zip"
        const val MAX_SETTINGS_JSON_BYTES = 1 * 1024 * 1024
        private const val SYNC_FOLDER_NAME = "KlickrSync"
        private const val LEGACY_SYNC_DIR_NAME = "sync"
        private const val READ_BUFFER_SIZE = 4 * 1024
    }
}
