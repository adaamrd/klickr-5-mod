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

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AgentRunState
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiAgentDefaults
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.AiProviderType
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineRoutineStep
import com.buzbuz.smartautoclicker.core.common.aiagent.domain.OfflineUiRoutine
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.LoadableButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.TitleIconButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.cards.CardStyle
import com.buzbuz.smartautoclicker.core.common.designsystem.components.cards.ContentCard
import com.buzbuz.smartautoclicker.core.common.designsystem.components.dividers.HorizontalFieldDivider
import com.buzbuz.smartautoclicker.core.common.designsystem.components.fields.SwitchField
import com.buzbuz.smartautoclicker.core.common.designsystem.components.text.FieldDescription
import com.buzbuz.smartautoclicker.core.common.designsystem.preview.ComponentPreviews
import com.buzbuz.smartautoclicker.core.common.designsystem.theme.KlickrTheme
import com.buzbuz.smartautoclicker.feature.launcher.R

import com.buzbuz.smartautoclicker.core.common.designsystem.R as DesignSystemR

/**
 * Collapsible card (collapsed by default) configuring the BYOK AI Agent, offline UI-Tree routines,
 * and optional 127.0.0.1 loopback bridge.
 */
@Composable
internal fun AiAgentSettingsCard(
    state: AiAgentUiState,
    onLaunchOverlayClick: () -> Unit,
    onSelectProvider: (AiProviderType) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onModelNameChange: (String) -> Unit,
    onMaxStepsChange: (Int) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onTestConnectionClick: () -> Unit,
    onOpenRoutinesClick: () -> Unit,
    onBridgeEnabledChange: (Boolean) -> Unit,
    onBridgePortChange: (Int) -> Unit,
    onCopyBridgeTokenClick: () -> Unit,
    onRegenerateBridgeTokenClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    val baseUrlInteraction = remember { MutableInteractionSource() }
    val isBaseUrlFocused by baseUrlInteraction.collectIsFocusedAsState()
    var baseUrlDraft by rememberSaveable(state.providerType) { mutableStateOf(state.baseUrl) }
    LaunchedEffect(state.baseUrl, isBaseUrlFocused) {
        if (!isBaseUrlFocused && baseUrlDraft != state.baseUrl) {
            baseUrlDraft = state.baseUrl
        }
    }

    val modelInteraction = remember { MutableInteractionSource() }
    val isModelFocused by modelInteraction.collectIsFocusedAsState()
    var modelDraft by rememberSaveable(state.providerType) { mutableStateOf(state.modelName) }
    LaunchedEffect(state.modelName, isModelFocused) {
        if (!isModelFocused && modelDraft != state.modelName) {
            modelDraft = state.modelName
        }
    }

    val maxStepsInteraction = remember { MutableInteractionSource() }
    val isMaxStepsFocused by maxStepsInteraction.collectIsFocusedAsState()
    var maxStepsDraft by rememberSaveable { mutableStateOf(state.maxSteps.toString()) }
    LaunchedEffect(state.maxSteps, isMaxStepsFocused) {
        val text = state.maxSteps.toString()
        if (!isMaxStepsFocused && maxStepsDraft != text) {
            maxStepsDraft = text
        }
    }

    val portInteraction = remember { MutableInteractionSource() }
    val isPortFocused by portInteraction.collectIsFocusedAsState()
    var portDraft by rememberSaveable { mutableStateOf(state.bridgePort.toString()) }
    LaunchedEffect(state.bridgePort, isPortFocused) {
        val text = state.bridgePort.toString()
        if (!isPortFocused && portDraft != text) {
            portDraft = text
        }
    }

    // Keep raw API key drafts strictly in memory (never saved to savedInstanceState Bundle).
    var apiKeyDraft by remember { mutableStateOf("") }
    var showApiKeyDraft by remember { mutableStateOf(false) }

    val commitBaseUrl = {
        val trimmed = baseUrlDraft.trim()
        if (trimmed.isNotEmpty() && trimmed != state.baseUrl) {
            onBaseUrlChange(trimmed)
        }
    }
    val commitModelName = {
        val trimmed = modelDraft.trim()
        if (trimmed.isNotEmpty() && trimmed != state.modelName) {
            onModelNameChange(trimmed)
        }
    }
    val commitMaxSteps = {
        val parsed = maxStepsDraft.trim().toIntOrNull()
        if (parsed != null) {
            val clamped = parsed.coerceIn(AiAgentDefaults.MIN_MAX_STEPS, AiAgentDefaults.MAX_MAX_STEPS)
            maxStepsDraft = clamped.toString()
            if (clamped != state.maxSteps) onMaxStepsChange(clamped)
        }
    }
    val commitBridgePort = {
        val parsed = portDraft.trim().toIntOrNull()
        if (parsed != null) {
            val clamped = parsed.coerceIn(AiAgentDefaults.MIN_BRIDGE_PORT, AiAgentDefaults.MAX_BRIDGE_PORT)
            portDraft = clamped.toString()
            if (clamped != state.bridgePort) onBridgePortChange(clamped)
        }
    }

    val maxStepsParsed = maxStepsDraft.trim().toIntOrNull()
    val maxStepsIsError = maxStepsParsed == null ||
        maxStepsParsed !in AiAgentDefaults.MIN_MAX_STEPS..AiAgentDefaults.MAX_MAX_STEPS
    val portParsed = portDraft.trim().toIntOrNull()
    val portIsError = portParsed == null ||
        portParsed !in AiAgentDefaults.MIN_BRIDGE_PORT..AiAgentDefaults.MAX_BRIDGE_PORT

    ContentCard(
        modifier = modifier.fillMaxWidth(),
        title = stringResource(R.string.title_ai_agent_settings),
        titleAction = {
            TitleIconButton(
                icon = if (isExpanded) {
                    DesignSystemR.drawable.ds_ic_chevron_up
                } else {
                    DesignSystemR.drawable.ds_ic_chevron_down
                },
                contentDescription = stringResource(
                    if (isExpanded) {
                        R.string.content_desc_collapse_section
                    } else {
                        R.string.content_desc_expand_section
                    }
                ),
                onClick = { isExpanded = !isExpanded },
            )
        },
        style = CardStyle.Outlined,
        onClick = if (!isExpanded) {
            { isExpanded = true }
        } else {
            null
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(DesignSystemR.drawable.ds_ic_scenario_smart),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.desc_ai_agent_collapsed),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.m)) {
                    state.feedback?.let { feedback ->
                        FeedbackBannerCard(feedback = feedback)
                    }

                    HorizontalFieldDivider()

                    StatusBadgePill(
                        text = stringResource(
                            if (state.isServiceConnected) {
                                R.string.label_ai_agent_service_connected
                            } else {
                                R.string.label_ai_agent_service_disconnected
                            }
                        ),
                        isPositive = state.isServiceConnected,
                    )

                    val runStatusText = state.agentRunState.toDisplayText()
                    if (runStatusText != null) {
                        Text(
                            text = runStatusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    LoadableButton(
                        text = stringResource(R.string.button_ai_agent_launch_overlay),
                        onClick = onLaunchOverlayClick,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        text = stringResource(R.string.note_ai_agent_engine_limits),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    HorizontalFieldDivider()

                    Text(
                        text = stringResource(R.string.label_ai_agent_provider),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                        verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xs),
                    ) {
                        AiProviderType.entries.forEach { provider ->
                            FilterChip(
                                selected = state.providerType == provider,
                                onClick = {
                                    focusManager.clearFocus()
                                    onSelectProvider(provider)
                                },
                                label = { Text(text = stringResource(provider.labelRes())) },
                            )
                        }
                    }

                    LtrOutlinedTextField(
                        value = baseUrlDraft,
                        onValueChange = { baseUrlDraft = it },
                        label = stringResource(R.string.label_ai_agent_base_url),
                        helperText = stringResource(R.string.helper_ai_agent_base_url),
                        interactionSource = baseUrlInteraction,
                        onFocusLost = commitBaseUrl,
                        onDone = {
                            commitBaseUrl()
                            focusManager.clearFocus()
                        },
                        keyboardType = KeyboardType.Uri,
                    )

                    LtrOutlinedTextField(
                        value = modelDraft,
                        onValueChange = { modelDraft = it },
                        label = stringResource(R.string.label_ai_agent_model_name),
                        interactionSource = modelInteraction,
                        onFocusLost = commitModelName,
                        onDone = {
                            commitModelName()
                            focusManager.clearFocus()
                        },
                    )

                    LtrOutlinedTextField(
                        value = maxStepsDraft,
                        onValueChange = { maxStepsDraft = it },
                        label = stringResource(R.string.label_ai_agent_max_steps),
                        helperText = stringResource(
                            R.string.helper_range_int,
                            AiAgentDefaults.MIN_MAX_STEPS,
                            AiAgentDefaults.MAX_MAX_STEPS,
                        ),
                        errorText = stringResource(
                            R.string.error_range_int,
                            AiAgentDefaults.MIN_MAX_STEPS,
                            AiAgentDefaults.MAX_MAX_STEPS,
                        ),
                        isError = maxStepsIsError,
                        interactionSource = maxStepsInteraction,
                        onFocusLost = commitMaxSteps,
                        onDone = {
                            commitMaxSteps()
                            focusManager.clearFocus()
                        },
                        keyboardType = KeyboardType.Number,
                    )

                    HorizontalFieldDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.label_ai_agent_api_key),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        StatusBadgePill(
                            text = stringResource(
                                if (state.hasApiKey) {
                                    R.string.label_ai_agent_api_key_configured
                                } else {
                                    R.string.label_ai_agent_api_key_not_set
                                }
                            ),
                            isPositive = state.hasApiKey,
                        )
                    }

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = { apiKeyDraft = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(text = stringResource(R.string.label_ai_agent_api_key_new)) },
                            supportingText = {
                                Text(
                                    text = stringResource(
                                        if (state.providerType.requiresApiKey) {
                                            R.string.helper_ai_agent_api_key_encrypted
                                        } else {
                                            R.string.helper_ai_agent_api_key_optional
                                        }
                                    )
                                )
                            },
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
                            visualTransformation = if (showApiKeyDraft) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = if (apiKeyDraft.isNotEmpty()) {
                                {
                                    IconButton(onClick = { showApiKeyDraft = !showApiKeyDraft }) {
                                        Icon(
                                            painter = painterResource(
                                                if (showApiKeyDraft) {
                                                    DesignSystemR.drawable.ds_ic_visible_off
                                                } else {
                                                    DesignSystemR.drawable.ds_ic_visible_on
                                                }
                                            ),
                                            contentDescription = stringResource(
                                                if (showApiKeyDraft) {
                                                    R.string.content_desc_ai_agent_hide_key
                                                } else {
                                                    R.string.content_desc_ai_agent_show_key
                                                }
                                            ),
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    val draft = apiKeyDraft
                                    apiKeyDraft = ""
                                    showApiKeyDraft = false
                                    focusManager.clearFocus()
                                    onSaveApiKey(draft)
                                }
                            ),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val draft = apiKeyDraft
                                apiKeyDraft = ""
                                showApiKeyDraft = false
                                focusManager.clearFocus()
                                onSaveApiKey(draft)
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = stringResource(R.string.button_ai_agent_save_key))
                        }
                        OutlinedButton(
                            onClick = {
                                apiKeyDraft = ""
                                showApiKeyDraft = false
                                focusManager.clearFocus()
                                onClearApiKey()
                            },
                            enabled = state.hasApiKey,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = stringResource(R.string.button_ai_agent_clear_key))
                        }
                    }

                    LoadableButton(
                        text = stringResource(R.string.button_ai_agent_test_connection),
                        onClick = {
                            commitBaseUrl()
                            commitModelName()
                            commitMaxSteps()
                            focusManager.clearFocus()
                            onTestConnectionClick()
                        },
                        loading = state.isTestingConnection,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    HorizontalFieldDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xs)) {
                        Text(
                            text = stringResource(R.string.title_ai_agent_routines_section),
                            style = KlickrTheme.typography.fieldTitle,
                        )
                        Text(
                            text = stringResource(R.string.label_ai_agent_saved_routines_count, state.routines.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = onOpenRoutinesClick,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.button_ai_agent_manage_routines))
                        }
                    }

                    HorizontalFieldDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                        Text(
                            text = stringResource(R.string.title_ai_agent_bridge_section),
                            style = KlickrTheme.typography.fieldTitle,
                        )

                        SwitchField(
                            title = stringResource(R.string.field_ai_agent_bridge_enabled_title),
                            description = FieldDescription.Single(
                                stringResource(R.string.field_ai_agent_bridge_enabled_desc)
                            ),
                            checked = state.bridgeEnabled,
                            onCheckedChange = { enabled ->
                                commitBridgePort()
                                onBridgeEnabledChange(enabled)
                            },
                        )

                        Text(
                            text = stringResource(R.string.warning_ai_agent_bridge_loopback_only),
                            style = MaterialTheme.typography.bodySmall,
                            color = KlickrTheme.colors.warning,
                        )

                        val activePort = state.bridgeBoundPort ?: state.bridgePort
                        StatusBadgePill(
                            text = if (state.bridgeRunning) {
                                stringResource(R.string.label_ai_agent_bridge_status_running, activePort)
                            } else {
                                stringResource(R.string.label_ai_agent_bridge_status_stopped)
                            },
                            isPositive = state.bridgeRunning,
                        )

                        LtrOutlinedTextField(
                            value = portDraft,
                            onValueChange = { portDraft = it },
                            label = stringResource(R.string.label_ai_agent_bridge_port),
                            helperText = stringResource(
                                R.string.helper_range_int,
                                AiAgentDefaults.MIN_BRIDGE_PORT,
                                AiAgentDefaults.MAX_BRIDGE_PORT,
                            ),
                            errorText = stringResource(
                                R.string.error_range_int,
                                AiAgentDefaults.MIN_BRIDGE_PORT,
                                AiAgentDefaults.MAX_BRIDGE_PORT,
                            ),
                            isError = portIsError,
                            interactionSource = portInteraction,
                            onFocusLost = commitBridgePort,
                            onDone = {
                                commitBridgePort()
                                focusManager.clearFocus()
                            },
                            keyboardType = KeyboardType.Number,
                        )

                        Text(
                            text = stringResource(R.string.label_ai_agent_bridge_token),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = state.maskedBearerTokenPreview.ifEmpty {
                                        stringResource(R.string.label_ai_agent_token_not_set)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(KlickrTheme.spacing.s),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                        textDirection = TextDirection.Ltr,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                        ) {
                            OutlinedButton(
                                onClick = onCopyBridgeTokenClick,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(text = stringResource(R.string.button_ai_agent_copy_token))
                            }
                            OutlinedButton(
                                onClick = onRegenerateBridgeTokenClick,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(text = stringResource(R.string.button_ai_agent_regenerate_token))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Material 3 dialog for listing/running/deleting saved offline UI-Tree routines and importing raw JSON.
 * Rendered at the root of Settings outside verticalScroll to avoid nested scroll crashes.
 */
@Composable
internal fun OfflineUiRoutinesDialog(
    routines: List<OfflineUiRoutine>,
    onImportRoutineJson: (String) -> Boolean,
    onRunRoutine: (OfflineUiRoutine) -> Unit,
    onDeleteRoutine: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var rawJson by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.dialog_title_ai_agent_routines)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
            ) {
                if (routines.isEmpty()) {
                    Text(
                        text = stringResource(R.string.message_ai_agent_routines_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    routines.forEach { routine ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(KlickrTheme.spacing.s),
                                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xxs),
                                ) {
                                    Text(
                                        text = routine.name,
                                        style = KlickrTheme.typography.fieldTitle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.label_ai_agent_routine_steps_count,
                                            routine.steps.size,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(onClick = { onRunRoutine(routine) }) {
                                    Text(text = stringResource(R.string.button_ai_agent_run_routine))
                                }
                                IconButton(onClick = { onDeleteRoutine(routine.id) }) {
                                    Icon(
                                        painter = painterResource(DesignSystemR.drawable.ds_ic_delete),
                                        contentDescription = stringResource(R.string.content_desc_ai_agent_delete_routine),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalFieldDivider()

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = rawJson,
                        onValueChange = { rawJson = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(text = stringResource(R.string.label_ai_agent_routine_json)) },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.placeholder_ai_agent_routine_json),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                        },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            textDirection = TextDirection.Ltr,
                        ),
                        minLines = 3,
                        maxLines = 6,
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (onImportRoutineJson(rawJson)) {
                            rawJson = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.button_ai_agent_import_routine))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.button_ai_agent_close_dialog))
            }
        },
    )
}

@Composable
private fun LtrOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    interactionSource: MutableInteractionSource,
    onFocusLost: () -> Unit,
    onDone: () -> Unit,
    helperText: String? = null,
    errorText: String? = null,
    isError: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    var hadFocus by remember { mutableStateOf(false) }
    val supportingText = errorText?.takeIf { isError } ?: helperText

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focusState ->
                    if (hadFocus && !focusState.isFocused) {
                        onFocusLost()
                    }
                    hadFocus = focusState.isFocused
                },
            label = { Text(text = label) },
            supportingText = supportingText?.let { { Text(text = it) } },
            isError = isError,
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            interactionSource = interactionSource,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
        )
    }
}

@Composable
private fun StatusBadgePill(
    text: String,
    isPositive: Boolean,
) {
    val accentColor = if (isPositive) KlickrTheme.colors.success else KlickrTheme.colors.warning
    Surface(
        shape = MaterialTheme.shapes.small,
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(
                horizontal = KlickrTheme.spacing.s,
                vertical = KlickrTheme.spacing.xxs,
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@StringRes
private fun AiProviderType.labelRes(): Int = when (this) {
    AiProviderType.GEMINI -> R.string.ai_provider_gemini
    AiProviderType.OPENAI_COMPATIBLE -> R.string.ai_provider_openai_compatible
    AiProviderType.LOCAL_TERMUX -> R.string.ai_provider_local_termux
}

@Composable
private fun AgentRunState.toDisplayText(): String? = when (this) {
    AgentRunState.Idle -> null
    is AgentRunState.RunningRoutine -> stringResource(
        R.string.label_ai_agent_state_running_routine,
        routineName,
        stepIndex,
        totalSteps,
    )
    is AgentRunState.RunningAgent -> stringResource(
        R.string.label_ai_agent_state_running_agent,
        step,
        maxSteps,
        lastAction,
    )
    is AgentRunState.Completed -> stringResource(R.string.label_ai_agent_state_completed, message)
    is AgentRunState.Stopped -> stringResource(R.string.label_ai_agent_state_stopped, reason)
    is AgentRunState.Failed -> stringResource(R.string.label_ai_agent_state_failed, message)
}

@ComponentPreviews
@Composable
private fun AiAgentSettingsCardPreview() {
    KlickrTheme(dynamicColor = false) {
        AiAgentSettingsCard(
            state = AiAgentUiState(
                hasApiKey = true,
                hasBearerToken = true,
                maskedBearerTokenPreview = "••••••••ab12",
                isServiceConnected = true,
                routines = listOf(
                    OfflineUiRoutine(
                        id = "demo",
                        name = "Open Settings",
                        steps = listOf(OfflineRoutineStep.Back),
                    ),
                ),
            ),
            onLaunchOverlayClick = {},
            onSelectProvider = {},
            onBaseUrlChange = {},
            onModelNameChange = {},
            onMaxStepsChange = {},
            onSaveApiKey = {},
            onClearApiKey = {},
            onTestConnectionClick = {},
            onOpenRoutinesClick = {},
            onBridgeEnabledChange = {},
            onBridgePortChange = {},
            onCopyBridgeTokenClick = {},
            onRegenerateBridgeTokenClick = {},
        )
    }
}
