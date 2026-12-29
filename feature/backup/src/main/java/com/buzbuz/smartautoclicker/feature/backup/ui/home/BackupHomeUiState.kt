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

/**
 * Metadata summary displayed on [BackupHomeScreen].
 *
 * @param lastBackupTimestampMs epoch timestamp in ms of the last completed export, or 0 if never backed up.
 * @param lastBackupSizeBytes size in bytes of the last completed export, or 0 if never/unknown.
 * @param formattedLastBackupTime localized date/time text for the last export, or null if never backed up.
 * @param formattedLastBackupSize human-readable size text for the last export, or null if never/unknown.
 * @param estimatedExportSizeBytes estimated total export size in bytes for current scenarios, or null if loading/unavailable.
 * @param isEstimatingExportSize true while the export size estimate is still being computed.
 * @param formattedEstimatedExportSize human-readable estimated export size, or null while calculating or unavailable.
 */
data class BackupHomeUiState(
    val lastBackupTimestampMs: Long = 0L,
    val lastBackupSizeBytes: Long = 0L,
    val formattedLastBackupTime: String? = null,
    val formattedLastBackupSize: String? = null,
    val estimatedExportSizeBytes: Long? = null,
    val isEstimatingExportSize: Boolean = true,
    val formattedEstimatedExportSize: String? = null,
    val isJsonOperationInProgress: Boolean = false,
)
