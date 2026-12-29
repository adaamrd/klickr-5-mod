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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

import com.buzbuz.smartautoclicker.core.common.designsystem.preview.ComponentPreviews
import com.buzbuz.smartautoclicker.core.common.designsystem.theme.KlickrTheme
import com.buzbuz.smartautoclicker.feature.launcher.R

import com.buzbuz.smartautoclicker.core.common.designsystem.R as DesignSystemR

/**
 * Material 3 dialog allowing the user to pick a Smart scenario and edit its comma-separated
 * persistent counter names stored in DataStore.
 */
@Composable
internal fun PersistentCountersDialog(
    state: PersistentCountersUiState,
    onScenarioSelected: (Long) -> Unit,
    onSave: (scenarioId: Long, rawNames: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedScenario = state.smartScenarios.firstOrNull { it.id == state.selectedScenarioId }
        ?: state.smartScenarios.firstOrNull()
    var scenarioMenuExpanded by rememberSaveable { mutableStateOf(false) }
    var rawNames by rememberSaveable(selectedScenario?.id, state.counterNames, state.isLoading) {
        mutableStateOf(state.counterNames.sorted().joinToString(", "))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.dialog_title_persistent_counters)) },
        text = {
            if (state.smartScenarios.isEmpty()) {
                Text(
                    text = stringResource(R.string.message_persistent_counters_no_scenarios),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                    Text(
                        text = stringResource(R.string.label_persistent_counters_scenario),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { scenarioMenuExpanded = true },
                            enabled = !state.isSaving,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = selectedScenario?.name.orEmpty(),
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    painter = painterResource(
                                        if (scenarioMenuExpanded) {
                                            DesignSystemR.drawable.ds_ic_chevron_up
                                        } else {
                                            DesignSystemR.drawable.ds_ic_chevron_down
                                        }
                                    ),
                                    contentDescription = null,
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = scenarioMenuExpanded,
                            onDismissRequest = { scenarioMenuExpanded = false },
                        ) {
                            state.smartScenarios.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = option.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    onClick = {
                                        scenarioMenuExpanded = false
                                        onScenarioSelected(option.id)
                                    },
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = rawNames,
                        onValueChange = { rawNames = it },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !state.isLoading && !state.isSaving,
                        label = { Text(text = stringResource(R.string.label_persistent_counters_names)) },
                        placeholder = { Text(text = stringResource(R.string.placeholder_persistent_counters_names)) },
                        supportingText = { Text(text = stringResource(R.string.helper_persistent_counters_names)) },
                        trailingIcon = if (state.isLoading) {
                            {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            if (selectedScenario != null) {
                TextButton(
                    onClick = { onSave(selectedScenario.id, rawNames) },
                    enabled = !state.isLoading && !state.isSaving,
                ) {
                    Text(text = stringResource(android.R.string.ok))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(
                        if (selectedScenario != null) android.R.string.cancel else android.R.string.ok
                    )
                )
            }
        },
    )
}

@ComponentPreviews
@Composable
private fun PersistentCountersDialogPreview() {
    KlickrTheme(dynamicColor = false) {
        PersistentCountersDialog(
            state = PersistentCountersUiState(
                smartScenarios = listOf(
                    ScenarioOption(id = 1L, name = "eFootball Auto-Match"),
                    ScenarioOption(id = 2L, name = "Daily Reward"),
                ),
                selectedScenarioId = 1L,
                counterNames = setOf("Coins", "Wins"),
            ),
            onScenarioSelected = {},
            onSave = { _, _ -> },
            onDismiss = {},
        )
    }
}
