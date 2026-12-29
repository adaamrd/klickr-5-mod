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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

class RawJsonScenarioZipperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `wrapToZipStream writes dumb scenario under dumb-1 slash 1 json`() {
        val raw = """{"version":3,"screenWidth":1080,"screenHeight":2400,"dumbScenario":{"scenario":{"id":1}}}"""
        val out = ByteArrayOutputStream()

        val result = RawJsonScenarioZipper.wrapToZipStream(raw, out)

        assertEquals(Result.success(RawJsonScenarioZipper.DUMB_ENTRY_PATH), result)
        val entries = readZipEntries(out.toByteArray())
        assertEquals(mapOf(RawJsonScenarioZipper.DUMB_ENTRY_PATH to raw), entries)
    }

    @Test
    fun `wrapToZipStream writes smart scenario under 1 slash 1 json`() {
        val raw = """{"version":29,"screenWidth":1080,"screenHeight":2400,"scenario":{"scenario":{"id":1}}}"""
        val out = ByteArrayOutputStream()

        val result = RawJsonScenarioZipper.wrapToZipStream(raw, out)

        assertEquals(Result.success(RawJsonScenarioZipper.SMART_ENTRY_PATH), result)
        val entries = readZipEntries(out.toByteArray())
        assertEquals(mapOf(RawJsonScenarioZipper.SMART_ENTRY_PATH to raw), entries)
    }

    @Test
    fun `wrapToZipStream rejects blank invalid and non-object JSON`() {
        val invalidInputs = listOf(
            "",
            "   \n\t ",
            "{broken",
            "[1, 2, 3]",
            "\"plain string\"",
            "42",
        )

        invalidInputs.forEach { input ->
            val out = ByteArrayOutputStream()
            val result = RawJsonScenarioZipper.wrapToZipStream(input, out)
            assertTrue("Expected failure for <$input>", result.isFailure)
            assertEquals(0, out.size())
        }
    }

    @Test
    fun `wrapToTempZipFile creates zip cleans stale files and cleanupFile only deletes managed temp files`() {
        val cacheDir = tempFolder.newFolder("cache")
        val managedDir = File(cacheDir, RawJsonScenarioZipper.TEMP_DIR_NAME).apply { mkdirs() }
        val nowMs = 10_000_000L

        val staleFile = File(managedDir, "raw_scenario_old.zip").apply {
            writeText("stale")
            setLastModified(nowMs - RawJsonScenarioZipper.STALE_MAX_AGE_MS - 1_000L)
        }
        val freshFile = File(managedDir, "raw_scenario_fresh.zip").apply {
            writeText("fresh")
            setLastModified(nowMs - 60_000L)
        }
        val outsideFile = File(cacheDir, "unrelated.zip").apply {
            writeText("keep me")
        }

        val raw = """{"version":3,"dumbScenario":{}}"""
        val zipFile = RawJsonScenarioZipper.wrapToTempZipFile(raw, cacheDir, nowMs = nowMs).getOrThrow()

        assertTrue(zipFile.exists())
        assertEquals(managedDir.canonicalFile, zipFile.parentFile?.canonicalFile)
        assertFalse(staleFile.exists())
        assertTrue(freshFile.exists())
        assertEquals(mapOf(RawJsonScenarioZipper.DUMB_ENTRY_PATH to raw), readZipEntries(zipFile.readBytes()))

        // Unrelated file URI outside raw_json_import must NOT be deleted.
        RawJsonScenarioZipper.cleanupFile(outsideFile.toURI().toString(), cacheDir)
        assertTrue(outsideFile.exists())

        // Non-file URI must be ignored safely.
        RawJsonScenarioZipper.cleanupFile("content://com.example/doc/1", cacheDir)
        assertTrue(zipFile.exists())

        // Managed temp file URI must be deleted.
        RawJsonScenarioZipper.cleanupFile(zipFile.toURI().toString(), cacheDir)
        assertFalse(zipFile.exists())

        // cleanupDir clears remaining managed files.
        RawJsonScenarioZipper.cleanupDir(cacheDir)
        assertFalse(freshFile.exists())
        assertTrue(outsideFile.exists())
    }

    @Test
    fun `wrapToTempZipFile does not create temp dir on invalid JSON`() {
        val cacheDir = tempFolder.newFolder("empty_cache")
        val result = RawJsonScenarioZipper.wrapToTempZipFile("{bad", cacheDir)

        assertTrue(result.isFailure)
        assertFalse(File(cacheDir, RawJsonScenarioZipper.TEMP_DIR_NAME).exists())
    }

    private fun readZipEntries(bytes: ByteArray): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                result[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
            }
        }
        return result
    }
}
