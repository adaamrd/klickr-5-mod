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
package com.buzbuz.smartautoclicker.feature.backup.navigation

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.util.Log
import android.widget.Toast

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute

import com.buzbuz.smartautoclicker.core.common.navigation.BackupRoute
import com.buzbuz.smartautoclicker.core.common.navigation.ScreenEntries
import com.buzbuz.smartautoclicker.feature.backup.R
import com.buzbuz.smartautoclicker.feature.backup.domain.RawJsonScenarioZipper
import com.buzbuz.smartautoclicker.feature.backup.ui.export.ExportScreen
import com.buzbuz.smartautoclicker.feature.backup.ui.home.BackupHomeEvent
import com.buzbuz.smartautoclicker.feature.backup.ui.home.BackupHomeScreen
import com.buzbuz.smartautoclicker.feature.backup.ui.home.BackupHomeViewModel
import com.buzbuz.smartautoclicker.feature.backup.ui.importing.ImportScreen
import com.buzbuz.smartautoclicker.feature.backup.ui.importing.rememberBackupFilePicker

import kotlinx.serialization.Serializable

import javax.inject.Inject

@Serializable
internal data object ExportRoute

/** @param fileUri the backup file chosen by the user, provided by the DocumentProvider. */
@Serializable
internal data class ImportRoute(val fileUri: String)

/** The backup screens (home, export, import), entered with [BackupRoute]. */
internal class BackupScreenEntries @Inject constructor() : ScreenEntries {

    override fun NavGraphBuilder.register(navController: NavController) {
        composable<BackupRoute> {
            val viewModel: BackupHomeViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val contentResolver = context.contentResolver
            val cacheDir = context.cacheDir
            val aiPromptClipLabel = stringResource(R.string.backup_ai_prompt_clip_label)

            val pickBackupFile = rememberBackupFilePicker { fileUri ->
                navController.navigate(ImportRoute(fileUri.toString()))
            }

            val exportSettingsLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument(JSON_EXPORT_MIME_TYPE),
            ) { uri ->
                uri?.let { targetUri ->
                    viewModel.exportSettings { contentResolver.openOutputStream(targetUri, "wt") }
                }
            }

            val importSettingsLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument(),
            ) { uri ->
                uri?.let { sourceUri ->
                    viewModel.importSettings { contentResolver.openInputStream(sourceUri) }
                }
            }

            val importRawJsonLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument(),
            ) { uri ->
                uri?.let { sourceUri ->
                    viewModel.prepareRawJsonImport(
                        openInputStream = { contentResolver.openInputStream(sourceUri) },
                        cacheDir = cacheDir,
                    )
                }
            }

            LaunchedEffect(viewModel, navController, context) {
                viewModel.events.collect { event ->
                    when (event) {
                        BackupHomeEvent.SettingsExported ->
                            Toast.makeText(context, R.string.backup_settings_export_success, Toast.LENGTH_SHORT).show()

                        BackupHomeEvent.SettingsExportFailed ->
                            Toast.makeText(context, R.string.backup_settings_export_failed, Toast.LENGTH_LONG).show()

                        BackupHomeEvent.SettingsImported ->
                            Toast.makeText(context, R.string.backup_settings_import_success, Toast.LENGTH_SHORT).show()

                        BackupHomeEvent.SettingsImportFailed ->
                            Toast.makeText(context, R.string.backup_settings_import_failed, Toast.LENGTH_LONG).show()

                        is BackupHomeEvent.OpenRawJsonImport ->
                            navController.navigate(ImportRoute(Uri.fromFile(event.tempZipFile).toString()))

                        BackupHomeEvent.RawJsonImportFailed ->
                            Toast.makeText(context, R.string.backup_raw_json_import_failed, Toast.LENGTH_LONG).show()
                    }
                }
            }

            BackupHomeScreen(
                onNavigateUp = dropUnlessResumed { navController.popBackStack<BackupRoute>(inclusive = true) },
                onExportClick = dropUnlessResumed { navController.navigate(ExportRoute) },
                onImportClick = dropUnlessResumed(block = pickBackupFile),
                onExportSettingsClick = dropUnlessResumed {
                    try {
                        exportSettingsLauncher.launch(SETTINGS_EXPORT_FILE_NAME)
                    } catch (_: ActivityNotFoundException) {
                        Log.e(TAG, "No application found to save a JSON file.")
                        Toast.makeText(context, R.string.backup_error_no_json_app, Toast.LENGTH_LONG).show()
                    }
                },
                onImportSettingsClick = dropUnlessResumed {
                    try {
                        importSettingsLauncher.launch(JSON_IMPORT_MIME_TYPES)
                    } catch (_: ActivityNotFoundException) {
                        Log.e(TAG, "No application found to open a JSON file.")
                        Toast.makeText(context, R.string.backup_error_no_json_app, Toast.LENGTH_LONG).show()
                    }
                },
                onCopyAiPromptClick = dropUnlessResumed {
                    val prompt = viewModel.buildAiScenarioPrompt()
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText(aiPromptClipLabel, prompt))
                        Toast.makeText(context, R.string.backup_ai_prompt_copied, Toast.LENGTH_SHORT).show()
                    }
                },
                onImportRawJsonClick = dropUnlessResumed {
                    try {
                        importRawJsonLauncher.launch(JSON_IMPORT_MIME_TYPES)
                    } catch (_: ActivityNotFoundException) {
                        Log.e(TAG, "No application found to open a JSON file.")
                        Toast.makeText(context, R.string.backup_error_no_json_app, Toast.LENGTH_LONG).show()
                    }
                },
                uiState = uiState,
            )
        }
        composable<ExportRoute> {
            ExportScreen(
                onClose = { navController.popBackStack<ExportRoute>(inclusive = true) },
            )
        }
        composable<ImportRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<ImportRoute>()
            val context = LocalContext.current
            ImportScreen(
                onNavigateUp = {
                    RawJsonScenarioZipper.cleanupFile(route.fileUri, context.cacheDir)
                    navController.popBackStack<ImportRoute>(inclusive = true)
                },
                onImportFinished = {
                    RawJsonScenarioZipper.cleanupFile(route.fileUri, context.cacheDir)
                    navController.popBackStack<BackupRoute>(inclusive = true)
                },
            )
        }
    }
}

private const val SETTINGS_EXPORT_FILE_NAME = "klickr_settings.json"
private const val JSON_EXPORT_MIME_TYPE = "application/json"
private val JSON_IMPORT_MIME_TYPES = arrayOf(
    "application/json",
    "text/plain",
    "application/octet-stream",
)
private const val TAG = "BackupScreenEntries"
