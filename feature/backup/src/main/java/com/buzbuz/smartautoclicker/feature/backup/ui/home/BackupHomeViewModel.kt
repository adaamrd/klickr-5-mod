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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.buzbuz.smartautoclicker.core.base.di.Dispatcher
import com.buzbuz.smartautoclicker.core.base.di.HiltCoroutineDispatchers
import com.buzbuz.smartautoclicker.core.common.backup.BackupRepository
import com.buzbuz.smartautoclicker.core.common.backup.model.ScenarioKey
import com.buzbuz.smartautoclicker.core.display.config.DisplayConfigManager
import com.buzbuz.smartautoclicker.core.settings.domain.SettingsRepository
import com.buzbuz.smartautoclicker.feature.backup.domain.AiScenarioPromptBuilder
import com.buzbuz.smartautoclicker.feature.backup.domain.GetExportableScenariosUseCase
import com.buzbuz.smartautoclicker.feature.backup.domain.RawJsonScenarioZipper

import dagger.hilt.android.lifecycle.HiltViewModel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

import javax.inject.Inject

/** One-shot outcomes emitted by [BackupHomeViewModel] for settings/raw JSON actions. */
sealed interface BackupHomeEvent {
    data object SettingsExported : BackupHomeEvent
    data object SettingsExportFailed : BackupHomeEvent
    data object SettingsImported : BackupHomeEvent
    data object SettingsImportFailed : BackupHomeEvent
    data class OpenRawJsonImport(val tempZipFile: File) : BackupHomeEvent
    data object RawJsonImportFailed : BackupHomeEvent
}

/** Supplies backup metadata, estimated export size, and JSON import/export operations for [BackupHomeScreen]. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BackupHomeViewModel @Inject constructor(
    getExportableScenarios: GetExportableScenariosUseCase,
    private val backupRepository: BackupRepository,
    private val settingsRepository: SettingsRepository,
    private val displayConfigManager: DisplayConfigManager,
    @Dispatcher(HiltCoroutineDispatchers.IO) private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    private sealed interface ExportSizeEstimateState {
        data object Calculating : ExportSizeEstimateState
        data class Ready(val bytes: Long) : ExportSizeEstimateState
        data object Unavailable : ExportSizeEstimateState
    }

    private val isJsonOperationInProgress = MutableStateFlow(false)
    private val _events = Channel<BackupHomeEvent>(Channel.BUFFERED)
    val events: Flow<BackupHomeEvent> = _events.receiveAsFlow()

    private val exportSizeEstimate: StateFlow<ExportSizeEstimateState> = getExportableScenarios()
        .map { exportable -> exportable.scenarios.map { it.key } }
        .distinctUntilChanged()
        .mapLatest { keys ->
            if (keys.isEmpty()) {
                ExportSizeEstimateState.Ready(0L)
            } else {
                try {
                    val bytes = backupRepository.estimateExportSize(
                        dumbScenarioIds = keys.idsOf(ScenarioKey.Type.DUMB),
                        smartScenarioIds = keys.idsOf(ScenarioKey.Type.SMART),
                    ).coerceAtLeast(0L)
                    ExportSizeEstimateState.Ready(bytes)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    ExportSizeEstimateState.Unavailable
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ExportSizeEstimateState.Calculating,
        )

    val uiState: StateFlow<BackupHomeUiState> = combine(
        settingsRepository.lastBackupTimestampMsFlow,
        settingsRepository.lastBackupSizeBytesFlow,
        exportSizeEstimate,
        isJsonOperationInProgress,
    ) { timestampMs, sizeBytes, estimate, jsonBusy ->
        val safeTimestampMs = timestampMs.coerceAtLeast(0L)
        val safeSizeBytes = sizeBytes.coerceAtLeast(0L)
        BackupHomeUiState(
            lastBackupTimestampMs = safeTimestampMs,
            lastBackupSizeBytes = safeSizeBytes,
            formattedLastBackupTime = if (safeTimestampMs > 0L) formatBackupTimestamp(safeTimestampMs) else null,
            formattedLastBackupSize =
                if (safeTimestampMs > 0L && safeSizeBytes > 0L) formatBackupSize(safeSizeBytes) else null,
            estimatedExportSizeBytes = (estimate as? ExportSizeEstimateState.Ready)?.bytes,
            isEstimatingExportSize = estimate is ExportSizeEstimateState.Calculating,
            formattedEstimatedExportSize =
                (estimate as? ExportSizeEstimateState.Ready)?.let { formatBackupSize(it.bytes) },
            isJsonOperationInProgress = jsonBusy,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BackupHomeUiState(),
    )

    fun buildAiScenarioPrompt(): String {
        val sizePx = displayConfigManager.displayConfig.sizePx
        return AiScenarioPromptBuilder.buildPrompt(sizePx.x, sizePx.y)
    }

    fun exportSettings(openOutputStream: () -> OutputStream?) {
        if (!isJsonOperationInProgress.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val json = settingsRepository.exportSettingsJson()
                withContext(ioDispatcher) {
                    val outputStream = openOutputStream()
                        ?: throw IOException("Unable to open settings export destination.")
                    outputStream.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    }
                }
                _events.send(BackupHomeEvent.SettingsExported)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.send(BackupHomeEvent.SettingsExportFailed)
            } finally {
                isJsonOperationInProgress.value = false
            }
        }
    }

    fun importSettings(openInputStream: () -> InputStream?) {
        if (!isJsonOperationInProgress.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val rawJson = withContext(ioDispatcher) {
                    val inputStream = openInputStream()
                        ?: throw IOException("Unable to open settings import source.")
                    inputStream.use { stream -> readUtf8WithLimit(stream, MAX_JSON_FILE_BYTES) }
                }
                val result = settingsRepository.importSettingsJson(rawJson)
                if (result.isSuccess) {
                    _events.send(BackupHomeEvent.SettingsImported)
                } else {
                    _events.send(BackupHomeEvent.SettingsImportFailed)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.send(BackupHomeEvent.SettingsImportFailed)
            } finally {
                isJsonOperationInProgress.value = false
            }
        }
    }

    fun prepareRawJsonImport(openInputStream: () -> InputStream?, cacheDir: File) {
        if (!isJsonOperationInProgress.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val tempZipResult = withContext(ioDispatcher) {
                    val inputStream = openInputStream()
                        ?: return@withContext Result.failure<File>(IOException("Unable to open scenario JSON source."))
                    val rawJson = inputStream.use { stream -> readUtf8WithLimit(stream, MAX_JSON_FILE_BYTES) }
                    RawJsonScenarioZipper.wrapToTempZipFile(rawJson, cacheDir)
                }
                tempZipResult.fold(
                    onSuccess = { zipFile -> _events.send(BackupHomeEvent.OpenRawJsonImport(zipFile)) },
                    onFailure = { _events.send(BackupHomeEvent.RawJsonImportFailed) },
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _events.send(BackupHomeEvent.RawJsonImportFailed)
            } finally {
                isJsonOperationInProgress.value = false
            }
        }
    }
}

private const val MAX_JSON_FILE_BYTES = 5 * 1024 * 1024
private const val READ_BUFFER_BYTES = 8 * 1024

private fun readUtf8WithLimit(inputStream: InputStream, maxBytes: Int): String {
    val buffer = ByteArray(READ_BUFFER_BYTES)
    val output = ByteArrayOutputStream()
    var totalRead = 0
    while (true) {
        val read = inputStream.read(buffer)
        if (read < 0) break
        totalRead += read
        if (totalRead > maxBytes) {
            throw IOException("JSON file exceeds maximum supported size of $maxBytes bytes.")
        }
        output.write(buffer, 0, read)
    }
    return output.toString(Charsets.UTF_8.name())
}

private fun Collection<ScenarioKey>.idsOf(type: ScenarioKey.Type): List<Long> =
    filter { it.type == type }.map { it.id }

internal fun formatBackupSize(sizeBytes: Long, locale: Locale = Locale.getDefault()): String {
    val safeBytes = sizeBytes.coerceAtLeast(0L)
    if (safeBytes < 1_000L) return "$safeBytes B"

    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = safeBytes / 1_000.0
    var unitIndex = 0
    while (value >= 999.5 && unitIndex < units.lastIndex) {
        value /= 1_000.0
        unitIndex++
    }
    val pattern = if (value < 10.0) "%.1f %s" else "%.0f %s"
    return String.format(locale, pattern, value, units[unitIndex])
}

internal fun formatBackupTimestamp(
    timestampMs: Long,
    locale: Locale = Locale.getDefault(),
    timeZone: TimeZone = TimeZone.getDefault(),
): String {
    val formatter = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
    formatter.timeZone = timeZone
    return formatter.format(Date(timestampMs))
}
