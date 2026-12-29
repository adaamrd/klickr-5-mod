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
package com.buzbuz.smartautoclicker.feature.backup.ui.home

import android.graphics.Point

import com.buzbuz.smartautoclicker.core.common.backup.BackupRepository
import com.buzbuz.smartautoclicker.core.common.backup.model.ScenarioKey
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfigManager
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.feature.backup.domain.AiScenarioPromptBuilder
import com.buzbuz.smartautoclicker.feature.backup.domain.ExportableScenario
import com.buzbuz.smartautoclicker.feature.backup.domain.ExportableScenarios
import com.buzbuz.smartautoclicker.feature.backup.domain.GetExportableScenariosUseCase
import com.buzbuz.smartautoclicker.feature.backup.domain.RawJsonScenarioZipper

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class BackupHomeViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()

    private val exportableFlow = MutableStateFlow(exportable())
    private val lastBackupTimestampFlow = MutableStateFlow(0L)
    private val lastBackupSizeFlow = MutableStateFlow(0L)

    private val mockGetExportableScenarios: GetExportableScenariosUseCase = mockk()
    private val mockBackupRepository: BackupRepository = mockk()
    private val mockSettingsRepository: SettingsRepository = mockk()
    private val mockDisplayConfigManager: DisplayConfigManager = mockk()
    private val screenSize: Point = mockk<Point>().apply {
        x = 1220
        y = 2712
    }

    private lateinit var viewModel: BackupHomeViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        every { mockGetExportableScenarios() } returns exportableFlow
        every { mockSettingsRepository.lastBackupTimestampMsFlow } returns lastBackupTimestampFlow
        every { mockSettingsRepository.lastBackupSizeBytesFlow } returns lastBackupSizeFlow
        every { mockDisplayConfigManager.displayConfig.sizePx } returns screenSize
        coEvery { mockBackupRepository.estimateExportSize(any(), any()) } returns 0L

        viewModel = BackupHomeViewModel(
            getExportableScenarios = mockGetExportableScenarios,
            backupRepository = mockBackupRepository,
            settingsRepository = mockSettingsRepository,
            displayConfigManager = mockDisplayConfigManager,
            ioDispatcher = testDispatcher,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `never backed up exposes null formatted timestamp and size`() = runTest {
        collectUiState()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(0L, state.lastBackupTimestampMs)
        assertEquals(0L, state.lastBackupSizeBytes)
        assertNull(state.formattedLastBackupTime)
        assertNull(state.formattedLastBackupSize)
    }

    @Test
    fun `previous backup exposes formatted timestamp and size`() = runTest {
        val timestampMs = 1_796_040_000_000L
        lastBackupTimestampFlow.value = timestampMs
        lastBackupSizeFlow.value = 14_000_000L

        collectUiState()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(timestampMs, state.lastBackupTimestampMs)
        assertEquals(14_000_000L, state.lastBackupSizeBytes)
        assertEquals(formatBackupTimestamp(timestampMs), state.formattedLastBackupTime)
        assertEquals(formatBackupSize(14_000_000L), state.formattedLastBackupSize)
    }

    @Test
    fun `previous backup with zero size omits formatted size`() = runTest {
        val timestampMs = 1_796_040_000_000L
        lastBackupTimestampFlow.value = timestampMs
        lastBackupSizeFlow.value = 0L

        collectUiState()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(formatBackupTimestamp(timestampMs), state.formattedLastBackupTime)
        assertNull(state.formattedLastBackupSize)
    }

    @Test
    fun `empty scenarios estimate zero bytes without calling repository`() = runTest {
        exportableFlow.value = exportable()

        collectUiState()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isEstimatingExportSize)
        assertEquals(0L, state.estimatedExportSizeBytes)
        assertEquals(formatBackupSize(0L), state.formattedEstimatedExportSize)
        coVerify(exactly = 0) { mockBackupRepository.estimateExportSize(any(), any()) }
    }

    @Test
    fun `estimated export size passes dumb and smart ids to repository`() = runTest {
        exportableFlow.value = exportable(SMART_1, DUMB_2)
        coEvery { mockBackupRepository.estimateExportSize(listOf(2L), listOf(1L)) } returns 2_500_000L

        collectUiState()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isEstimatingExportSize)
        assertEquals(2_500_000L, state.estimatedExportSizeBytes)
        assertEquals(formatBackupSize(2_500_000L), state.formattedEstimatedExportSize)
        coVerify(exactly = 1) { mockBackupRepository.estimateExportSize(listOf(2L), listOf(1L)) }
    }

    @Test
    fun `estimator error produces unavailable state without crashing`() = runTest {
        exportableFlow.value = exportable(SMART_1)
        coEvery { mockBackupRepository.estimateExportSize(any(), any()) } throws IOException("disk read error")

        collectUiState()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isEstimatingExportSize)
        assertNull(state.estimatedExportSizeBytes)
        assertNull(state.formattedEstimatedExportSize)
    }

    @Test
    fun `estimator recovers when scenarios change after failure`() = runTest {
        exportableFlow.value = exportable(SMART_1)
        coEvery { mockBackupRepository.estimateExportSize(emptyList(), listOf(1L)) } throws IOException("transient")
        coEvery { mockBackupRepository.estimateExportSize(listOf(2L), listOf(1L)) } returns 12_000L

        collectUiState()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.estimatedExportSizeBytes)

        exportableFlow.value = exportable(SMART_1, DUMB_2)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isEstimatingExportSize)
        assertEquals(12_000L, state.estimatedExportSizeBytes)
        assertEquals(formatBackupSize(12_000L), state.formattedEstimatedExportSize)
    }

    @Test
    fun `formatBackupSize formats SI units and clamps negatives`() {
        assertEquals("0 B", formatBackupSize(-5L, Locale.US))
        assertEquals("0 B", formatBackupSize(0L, Locale.US))
        assertEquals("512 B", formatBackupSize(512L, Locale.US))
        assertEquals("1.0 KB", formatBackupSize(1_000L, Locale.US))
        assertEquals("1.5 KB", formatBackupSize(1_500L, Locale.US))
        assertEquals("12 KB", formatBackupSize(12_345L, Locale.US))
        assertEquals("1.0 MB", formatBackupSize(999_500L, Locale.US))
        assertEquals("14 MB", formatBackupSize(14_000_000L, Locale.US))
        assertEquals("1.5 GB", formatBackupSize(1_500_000_000L, Locale.US))
    }

    @Test
    fun `formatBackupTimestamp formats deterministically for locale and timezone`() {
        val formatted = formatBackupTimestamp(
            timestampMs = 1_796_040_000_000L,
            locale = Locale.US,
            timeZone = TimeZone.getTimeZone("UTC"),
        ).replace('\u202f', ' ').replace('\u00a0', ' ')
        assertEquals("Nov 30, 2026, 12:00 PM", formatted)
    }

    @Test
    fun `buildAiScenarioPrompt uses current displayConfig resolution`() {
        val prompt = viewModel.buildAiScenarioPrompt()

        assertEquals(AiScenarioPromptBuilder.buildPrompt(1220, 2712), prompt)
    }

    @Test
    fun `exportSettings writes exported JSON and emits SettingsExported`() = runTest {
        val exportedJson = """{"formatVersion":1}"""
        coEvery { mockSettingsRepository.exportSettingsJson() } returns exportedJson
        val output = ByteArrayOutputStream()

        viewModel.exportSettings { output }
        advanceUntilIdle()

        assertEquals(exportedJson, output.toString(Charsets.UTF_8.name()))
        assertEquals(BackupHomeEvent.SettingsExported, viewModel.events.first())
    }

    @Test
    fun `exportSettings emits SettingsExportFailed when stream is null`() = runTest {
        coEvery { mockSettingsRepository.exportSettingsJson() } returns """{"formatVersion":1}"""

        viewModel.exportSettings { null }
        advanceUntilIdle()

        assertEquals(BackupHomeEvent.SettingsExportFailed, viewModel.events.first())
    }

    @Test
    fun `importSettings delegates valid payload and emits SettingsImported`() = runTest {
        val raw = """{"formatVersion":1,"isVolumeKeyToggleEnabled":true}"""
        coEvery { mockSettingsRepository.importSettingsJson(raw) } returns Result.success(Unit)

        viewModel.importSettings { ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)) }
        advanceUntilIdle()

        coVerify(exactly = 1) { mockSettingsRepository.importSettingsJson(raw) }
        assertEquals(BackupHomeEvent.SettingsImported, viewModel.events.first())
    }

    @Test
    fun `importSettings emits SettingsImportFailed when repository rejects JSON`() = runTest {
        val raw = """{"formatVersion":99}"""
        coEvery { mockSettingsRepository.importSettingsJson(raw) } returns Result.failure(IllegalArgumentException("bad"))

        viewModel.importSettings { ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)) }
        advanceUntilIdle()

        assertEquals(BackupHomeEvent.SettingsImportFailed, viewModel.events.first())
    }

    @Test
    fun `prepareRawJsonImport writes temp zip and emits OpenRawJsonImport`() = runTest {
        val cacheDir = tempFolder.newFolder("cache")
        val raw = """{"version":3,"dumbScenario":{}}"""

        viewModel.prepareRawJsonImport(
            openInputStream = { ByteArrayInputStream(raw.toByteArray(Charsets.UTF_8)) },
            cacheDir = cacheDir,
        )
        advanceUntilIdle()

        val event = viewModel.events.first()
        assertTrue(event is BackupHomeEvent.OpenRawJsonImport)
        val zipFile = (event as BackupHomeEvent.OpenRawJsonImport).tempZipFile
        assertTrue(zipFile.exists())
        assertEquals(RawJsonScenarioZipper.TEMP_DIR_NAME, zipFile.parentFile?.name)
    }

    @Test
    fun `prepareRawJsonImport emits RawJsonImportFailed for invalid JSON`() = runTest {
        val cacheDir = tempFolder.newFolder("cache_bad")

        viewModel.prepareRawJsonImport(
            openInputStream = { ByteArrayInputStream("{broken".toByteArray(Charsets.UTF_8)) },
            cacheDir = cacheDir,
        )
        advanceUntilIdle()

        assertEquals(BackupHomeEvent.RawJsonImportFailed, viewModel.events.first())
    }

    private fun TestScope.collectUiState() {
        backgroundScope.launch(testDispatcher) { viewModel.uiState.collect {} }
    }
}

private val SMART_1 = ExportableScenario.Smart(
    key = ScenarioKey(ScenarioKey.Type.SMART, 1L),
    name = "Smart 1",
    lastStartTimestamp = 0L,
    startCount = 0L,
    eventCount = 3,
    groupCount = 1,
)

private val DUMB_2 = ExportableScenario.Dumb(
    key = ScenarioKey(ScenarioKey.Type.DUMB, 2L),
    name = "Dumb 2",
    lastStartTimestamp = 0L,
    startCount = 0L,
    actionCount = 2,
    repeatCount = 1,
)

private fun exportable(vararg scenarios: ExportableScenario) =
    ExportableScenarios(sortSettings = null, scenarios = scenarios.toList(), exportableCount = scenarios.size)
