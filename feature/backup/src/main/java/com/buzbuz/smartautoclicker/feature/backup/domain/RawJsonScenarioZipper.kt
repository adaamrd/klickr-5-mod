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
package com.buzbuz.smartautoclicker.feature.backup.domain

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Wraps a raw scenario `.json` payload into a Klick'r-compatible temporary `.zip` archive so it can reuse
 * the existing backup reader/preview/import pipeline without modifying the `.zip` format.
 */
object RawJsonScenarioZipper {

    const val DUMB_ENTRY_PATH = "dumb-1/1.json"
    const val SMART_ENTRY_PATH = "1/1.json"
    const val TEMP_DIR_NAME = "raw_json_import"
    const val STALE_MAX_AGE_MS = 3_600_000L

    /**
     * Validates [rawJson], determines the zip entry path (`"dumb-1/1.json"` if root has `"dumbScenario"`,
     * otherwise `"1/1.json"`), and writes a single-entry zip archive to [outputStream].
     *
     * Closes [outputStream] upon completion or error.
     *
     * @return [Result.success] with the chosen entry path, or [Result.failure] on invalid JSON or I/O error.
     */
    fun wrapToZipStream(rawJson: String, outputStream: OutputStream): Result<String> {
        val entryPath = detectEntryPath(rawJson)
            .getOrElse { error ->
                try {
                    outputStream.close()
                } catch (_: IOException) {
                    // Best-effort close on validation failure.
                }
                return Result.failure(error)
            }

        return try {
            ZipOutputStream(outputStream).use { zip ->
                val entry = ZipEntry(entryPath).apply {
                    time = System.currentTimeMillis()
                }
                zip.putNextEntry(entry)
                zip.write(rawJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            Result.success(entryPath)
        } catch (ex: IOException) {
            Result.failure(ex)
        }
    }

    /**
     * Validates [rawJson], removes stale files older than [STALE_MAX_AGE_MS] from `cacheDir/raw_json_import`,
     * and writes a temporary zip file named `raw_scenario_<timestamp>.zip`.
     */
    fun wrapToTempZipFile(
        rawJson: String,
        cacheDir: File,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<File> {
        // Validate before touching the filesystem.
        detectEntryPath(rawJson).getOrElse { return Result.failure(it) }

        val targetDir = File(cacheDir, TEMP_DIR_NAME)
        cleanupStaleFiles(targetDir, nowMs = nowMs)

        if (!targetDir.exists() && !targetDir.mkdirs()) {
            return Result.failure(IOException("Failed to create temp directory: ${targetDir.absolutePath}"))
        }

        val tempFile = allocateUniqueFile(targetDir, nowMs)
        val wrapResult = try {
            wrapToZipStream(rawJson, FileOutputStream(tempFile))
        } catch (ex: IOException) {
            tempFile.delete()
            return Result.failure(ex)
        }

        return if (wrapResult.isSuccess) {
            Result.success(tempFile)
        } else {
            tempFile.delete()
            Result.failure(wrapResult.exceptionOrNull() ?: IOException("Failed to write temporary zip file."))
        }
    }

    /** Removes files inside [dir] whose last modified timestamp is older than [maxAgeMs]. */
    fun cleanupStaleFiles(
        dir: File,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = STALE_MAX_AGE_MS,
    ) {
        if (!dir.isDirectory) return
        val cutoffMs = nowMs - maxAgeMs.coerceAtLeast(0L)
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() <= cutoffMs) {
                file.delete()
            }
        }
    }

    /**
     * Deletes the temporary zip file referenced by [uriString] only if it resides strictly inside
     * `cacheDir/raw_json_import`. Safe to call for arbitrary `content://` or unrelated `file://` URIs.
     */
    fun cleanupFile(uriString: String, cacheDir: File) {
        val parsedUri = try {
            URI(uriString)
        } catch (_: Exception) {
            return
        }
        if (!"file".equals(parsedUri.scheme, ignoreCase = true)) return

        try {
            val targetDir = File(cacheDir, TEMP_DIR_NAME).canonicalFile
            val candidate = File(parsedUri).canonicalFile
            if (candidate.parentFile == targetDir && candidate.isFile) {
                candidate.delete()
            }
        } catch (_: Exception) {
            // Best-effort cleanup only.
        }
    }

    /** Deletes all temporary zip files inside `cacheDir/raw_json_import`. */
    fun cleanupDir(cacheDir: File) {
        val targetDir = File(cacheDir, TEMP_DIR_NAME)
        if (!targetDir.isDirectory) return
        targetDir.listFiles()?.forEach { file ->
            if (file.isFile) {
                file.delete()
            }
        }
    }

    internal fun detectEntryPath(rawJson: String): Result<String> {
        if (rawJson.isBlank()) {
            return Result.failure(IllegalArgumentException("Scenario JSON is blank."))
        }
        val element = try {
            Json.parseToJsonElement(rawJson)
        } catch (ex: SerializationException) {
            return Result.failure(IllegalArgumentException("Malformed scenario JSON.", ex))
        } catch (ex: IllegalArgumentException) {
            return Result.failure(IllegalArgumentException("Malformed scenario JSON.", ex))
        }

        val root = element as? JsonObject
            ?: return Result.failure(IllegalArgumentException("Scenario JSON root must be an object."))

        val entryPath = if (root.containsKey(KEY_DUMB_SCENARIO)) DUMB_ENTRY_PATH else SMART_ENTRY_PATH
        return Result.success(entryPath)
    }

    private fun allocateUniqueFile(dir: File, nowMs: Long): File {
        var candidate = File(dir, "raw_scenario_${nowMs}.zip")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(dir, "raw_scenario_${nowMs}_$suffix.zip")
            suffix++
        }
        return candidate
    }

    private const val KEY_DUMB_SCENARIO = "dumbScenario"
}
