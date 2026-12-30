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
package com.buzbuz.smartautoclicker.feature.overlay.debugging.ui.diagnostics

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.SegmentedButtonItem
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.SegmentedButtons
import com.buzbuz.smartautoclicker.core.common.designsystem.components.dialogs.DialogScaffold
import com.buzbuz.smartautoclicker.core.common.designsystem.components.lists.EmptyListContent
import com.buzbuz.smartautoclicker.core.common.designsystem.preview.ScreenPreviews
import com.buzbuz.smartautoclicker.core.common.designsystem.theme.KlickrTheme
import com.buzbuz.smartautoclicker.core.common.overlays.navigation.DialogDestination
import com.buzbuz.smartautoclicker.core.common.overlays.navigation.OverlayBackStack
import com.buzbuz.smartautoclicker.core.processing.domain.model.DiagnosticLogEntry
import com.buzbuz.smartautoclicker.core.processing.domain.model.LastRunSummary
import com.buzbuz.smartautoclicker.core.processing.domain.model.LiveEventGroupState
import com.buzbuz.smartautoclicker.core.processing.domain.model.MAX_DIAGNOSTIC_LOG_ENTRIES
import com.buzbuz.smartautoclicker.core.processing.domain.model.StopReason
import com.buzbuz.smartautoclicker.core.processing.domain.model.formatRunDuration
import com.buzbuz.smartautoclicker.core.processing.domain.model.formatSummaryCounterValue
import com.buzbuz.smartautoclicker.feature.overlay.debugging.R

/** Overlay dialog hosting the live Event Group Switcher and 30-entry diagnostic ring-buffer log. */
internal data object QuickDiagnosticsDialogDestination : DialogDestination

@Composable
internal fun QuickDiagnosticsScreen(
    backStack: OverlayBackStack,
    viewModel: QuickDiagnosticsViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val close: () -> Unit = {
        backStack.popUpTo(inclusive = true) { it === QuickDiagnosticsDialogDestination }
    }

    BackHandler(onBack = close)

    QuickDiagnosticsDialog(
        uiState = uiState,
        onTabSelected = viewModel::selectTab,
        onGroupEnabledChanged = viewModel::setEventGroupEnabled,
        onClearLogClicked = viewModel::clearLog,
        onDismissClicked = dropUnlessResumed(block = close),
    )
}

@Composable
internal fun QuickDiagnosticsDialog(
    uiState: QuickDiagnosticsUiState,
    onTabSelected: (QuickDiagnosticsTab) -> Unit,
    onGroupEnabledChanged: (groupId: Long, enabled: Boolean) -> Unit,
    onClearLogClicked: () -> Unit,
    onDismissClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val minHeight = if (isLandscape) MinDialogHeightLandscape else MinDialogHeightPortrait
    val maxContentHeight = if (isLandscape) MaxListHeightLandscape else MaxListHeightPortrait

    DialogScaffold(
        title = stringResource(R.string.dialog_overlay_title_quick_diagnostics),
        onDismissClick = onDismissClicked,
        modifier = modifier,
        minHeight = minHeight,
        actions = {
            LiveFpsChip(
                formattedFps = uiState.formattedFps,
                isDetecting = uiState.isDetecting,
            )
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            uiState.lastRunSummary?.let { summary ->
                LastRunSummaryBanner(
                    summary = summary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = KlickrTheme.spacing.l, vertical = KlickrTheme.spacing.xs),
                )
            }

            QuickDiagnosticsTabBar(
                selectedTab = uiState.selectedTab,
                groupCount = uiState.eventGroups.size,
                logCount = uiState.diagnosticEntries.size,
                onTabSelected = onTabSelected,
                onClearLogClicked = onClearLogClicked,
            )

            HorizontalDivider()

            val listModifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxContentHeight)

            when (uiState.selectedTab) {
                QuickDiagnosticsTab.GROUPS -> QuickEventGroupsTab(
                    groups = uiState.eventGroups,
                    onGroupEnabledChanged = onGroupEnabledChanged,
                    modifier = listModifier,
                )

                QuickDiagnosticsTab.LOG -> QuickDiagnosticLogTab(
                    entries = uiState.diagnosticEntries,
                    modifier = listModifier,
                )
            }
        }
    }
}

@Composable
private fun LastRunSummaryBanner(
    summary: LastRunSummary,
    modifier: Modifier = Modifier,
) {
    val containerColor = when {
        summary.isAlert -> MaterialTheme.colorScheme.errorContainer
        summary.stopReason == StopReason.COMPLETED -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        summary.isAlert -> MaterialTheme.colorScheme.onErrorContainer
        summary.stopReason == StopReason.COMPLETED -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val reasonText = when (summary.stopReason) {
        StopReason.COMPLETED -> stringResource(R.string.quick_diagnostics_stop_reason_completed)
        StopReason.NETWORK_LOST -> stringResource(R.string.quick_diagnostics_stop_reason_network_lost)
        StopReason.FREEZE_WATCHDOG -> stringResource(R.string.quick_diagnostics_stop_reason_freeze)
        StopReason.SAFETY_GUARD -> stringResource(R.string.quick_diagnostics_stop_reason_safety_cap)
        StopReason.PROJECTION_LOST -> stringResource(R.string.quick_diagnostics_stop_reason_projection_lost)
        StopReason.USER_STOPPED -> stringResource(R.string.quick_diagnostics_stop_reason_user_stopped)
        StopReason.ERROR -> stringResource(R.string.quick_diagnostics_stop_reason_error)
    }
    val countersText = if (summary.counters.isEmpty()) {
        stringResource(R.string.quick_diagnostics_last_run_no_counters)
    } else {
        summary.counters.entries.joinToString(separator = " • ") { (name, value) ->
            "${name.trim()}: ${formatSummaryCounterValue(value)}"
        }
    }
    val durationText = formatRunDuration(summary.durationMs)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = KlickrTheme.spacing.m, vertical = KlickrTheme.spacing.s),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.quick_diagnostics_last_run_header, reasonText),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(KlickrTheme.spacing.s))
                Text(
                    text = durationText,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
            Text(
                text = countersText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LiveFpsChip(
    formattedFps: String,
    isDetecting: Boolean,
    modifier: Modifier = Modifier,
) {
    val dotColor = if (isDetecting) KlickrTheme.colors.success else MaterialTheme.colorScheme.outline
    val containerColor = if (isDetecting) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (isDetecting) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val chipText = stringResource(R.string.quick_diagnostics_fps_chip, formattedFps)
    val chipContentDescription = stringResource(R.string.content_desc_quick_diagnostics_live_fps, formattedFps)

    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = chipContentDescription
        },
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = KlickrTheme.spacing.m, vertical = KlickrTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xs),
        ) {
            Box(
                modifier = Modifier
                    .size(LiveDotSize)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = chipText,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun QuickDiagnosticsTabBar(
    selectedTab: QuickDiagnosticsTab,
    groupCount: Int,
    logCount: Int,
    onTabSelected: (QuickDiagnosticsTab) -> Unit,
    onClearLogClicked: () -> Unit,
) {
    val groupsLabel = stringResource(R.string.quick_diagnostics_tab_groups, groupCount)
    val logLabel = stringResource(R.string.quick_diagnostics_tab_log, logCount, MAX_DIAGNOSTIC_LOG_ENTRIES)
    val tabItems = remember(groupsLabel, logLabel) {
        listOf(
            SegmentedButtonItem(text = groupsLabel),
            SegmentedButtonItem(text = logLabel),
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KlickrTheme.spacing.l, vertical = KlickrTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
    ) {
        SegmentedButtons(
            items = tabItems,
            selectedIndex = selectedTab.ordinal,
            onSelectionChange = { index ->
                index?.let { onTabSelected(QuickDiagnosticsTab.entries[it]) }
            },
            selectionRequired = true,
        )

        Spacer(modifier = Modifier.weight(1f))

        if (selectedTab == QuickDiagnosticsTab.LOG) {
            val clearDescription = stringResource(R.string.content_desc_quick_diagnostics_clear_log)
            TextButton(
                onClick = onClearLogClicked,
                enabled = logCount > 0,
                contentPadding = PaddingValues(horizontal = KlickrTheme.spacing.s, vertical = KlickrTheme.spacing.xs),
                modifier = Modifier.semantics { contentDescription = clearDescription },
            ) {
                Icon(
                    painter = painterResource(R.drawable.ds_ic_delete),
                    contentDescription = null,
                    modifier = Modifier.size(ClearIconSize),
                )
                Spacer(modifier = Modifier.width(KlickrTheme.spacing.xs))
                Text(
                    text = stringResource(R.string.quick_diagnostics_clear_log),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun QuickEventGroupsTab(
    groups: List<LiveEventGroupState>,
    onGroupEnabledChanged: (groupId: Long, enabled: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (groups.isEmpty()) {
        EmptyListContent(
            title = stringResource(R.string.quick_diagnostics_groups_empty_title),
            description = stringResource(R.string.quick_diagnostics_groups_empty_desc),
            modifier = modifier,
        )
        return
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(vertical = KlickrTheme.spacing.xs),
    ) {
        items(items = groups, key = { group -> group.id }) { group ->
            EventGroupToggleRow(
                group = group,
                onCheckedChange = { checked -> onGroupEnabledChanged(group.id, checked) },
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = KlickrTheme.spacing.l))
        }
    }
}

@Composable
private fun EventGroupToggleRow(
    group: LiveEventGroupState,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = group.isEnabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .heightIn(min = KlickrTheme.dimensions.itemHeight)
            .padding(horizontal = KlickrTheme.spacing.l, vertical = KlickrTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.m),
    ) {
        Icon(
            painter = painterResource(R.drawable.ds_ic_event_group),
            contentDescription = null,
            tint = if (group.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(GroupIconSize),
        )

        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
        ) {
            Text(
                text = group.name,
                modifier = Modifier.weight(1f, fill = false),
                style = KlickrTheme.typography.listItemTitle,
                color = if (group.isEnabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Surface(
                shape = RoundedCornerShape(BadgeCornerRadius),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Text(
                    text = pluralStringResource(
                        R.plurals.item_event_group_events_count,
                        group.eventCount,
                        group.eventCount,
                    ),
                    modifier = Modifier.padding(horizontal = KlickrTheme.spacing.s, vertical = KlickrTheme.spacing.xxs),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Row owns the toggleable semantics so tapping anywhere on the row toggles cleanly.
        Switch(
            checked = group.isEnabled,
            onCheckedChange = null,
        )
    }
}

@Composable
private fun QuickDiagnosticLogTab(
    entries: List<DiagnosticLogEntry>,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) {
        EmptyListContent(
            title = stringResource(R.string.quick_diagnostics_log_empty_title),
            description = stringResource(R.string.quick_diagnostics_log_empty_desc),
            modifier = modifier,
        )
        return
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            horizontal = KlickrTheme.spacing.l,
            vertical = KlickrTheme.spacing.s,
        ),
        verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xs),
    ) {
        itemsIndexed(
            items = entries,
            key = { index, entry -> "${entry.frameNumber}_${entry.timestampMs}_${entry.eventName}_$index" },
        ) { _, entry ->
            DiagnosticLogRow(entry = entry)
        }
    }
}

@Composable
private fun DiagnosticLogRow(
    entry: DiagnosticLogEntry,
) {
    val statusColor = if (entry.fulfilled) KlickrTheme.colors.success else MaterialTheme.colorScheme.error
    val statusContainer = if (entry.fulfilled) {
        KlickrTheme.colors.success.copy(alpha = StatusPillContainerAlpha)
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val statusIcon = if (entry.fulfilled) R.drawable.ic_debug_confirm else R.drawable.ic_debug_cancel
    val statusText = stringResource(
        if (entry.fulfilled) R.string.quick_diagnostics_status_match else R.string.quick_diagnostics_status_miss,
    )
    val hasConditionName = entry.topConditionName.isNotBlank()
    val hasConfidenceMetrics = hasConditionName || entry.confidence > 0.0 || entry.threshold > 0
    val confidenceText = remember(entry.confidence, entry.threshold) {
        formatConfidenceVsThreshold(entry.confidence, entry.threshold)
    }
    val durationText = remember(entry.durationMs) {
        formatEntryDurationMs(entry.durationMs)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LogCardCornerRadius),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KlickrTheme.spacing.m, vertical = KlickrTheme.spacing.s),
            verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
            ) {
                Surface(
                    shape = RoundedCornerShape(BadgeCornerRadius),
                    color = statusContainer,
                    contentColor = statusColor,
                ) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = KlickrTheme.spacing.s,
                            vertical = KlickrTheme.spacing.xxs,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xxs),
                    ) {
                        Icon(
                            painter = painterResource(statusIcon),
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(StatusIconSize),
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }

                Text(
                    text = entry.eventName,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = stringResource(R.string.quick_diagnostics_entry_frame, entry.frameNumber),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
            ) {
                if (hasConditionName) {
                    Text(
                        text = entry.topConditionName,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                if (hasConfidenceMetrics) {
                    Text(
                        text = confidenceText,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                        maxLines = 1,
                    )
                }

                Text(
                    text = durationText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            if (entry.note.isNotBlank()) {
                Text(
                    text = entry.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val MinDialogHeightLandscape = 220.dp
private val MinDialogHeightPortrait = 320.dp
private val MaxListHeightLandscape = 220.dp
private val MaxListHeightPortrait = 360.dp
private val LiveDotSize = 8.dp
private val ClearIconSize = 18.dp
private val GroupIconSize = 20.dp
private val StatusIconSize = 14.dp
private val BadgeCornerRadius = 6.dp
private val LogCardCornerRadius = 10.dp
private const val StatusPillContainerAlpha = 0.14f

@ScreenPreviews
@Composable
private fun QuickDiagnosticsGroupsPreview() {
    KlickrTheme(dynamicColor = false) {
        QuickDiagnosticsDialog(
            uiState = QuickDiagnosticsUiState(
                isDetecting = true,
                currentFps = 24.5f,
                eventGroups = listOf(
                    LiveEventGroupState(id = 1L, name = "Match Loop", eventCount = 4, isEnabled = true),
                    LiveEventGroupState(id = 2L, name = "Popup Dismissal", eventCount = 1, isEnabled = false),
                ),
                diagnosticEntries = listOf(
                    DiagnosticLogEntry(
                        timestampMs = 1_000L,
                        frameNumber = 42L,
                        eventName = "Click Continue",
                        fulfilled = true,
                        durationMs = 12L,
                        topConditionName = "Continue button",
                        confidence = 0.924,
                        threshold = 15,
                    ),
                ),
                selectedTab = QuickDiagnosticsTab.GROUPS,
            ),
            onTabSelected = {},
            onGroupEnabledChanged = { _, _ -> },
            onClearLogClicked = {},
            onDismissClicked = {},
        )
    }
}

@ScreenPreviews
@Composable
private fun QuickDiagnosticsLogPreview() {
    KlickrTheme(dynamicColor = false) {
        QuickDiagnosticsDialog(
            uiState = QuickDiagnosticsUiState(
                isDetecting = true,
                currentFps = 18.0f,
                diagnosticEntries = listOf(
                    DiagnosticLogEntry(
                        timestampMs = 2_000L,
                        frameNumber = 88L,
                        eventName = "Start Match",
                        fulfilled = true,
                        durationMs = 9L,
                        topConditionName = "Kickoff icon",
                        confidence = 0.953,
                        threshold = 15,
                    ),
                    DiagnosticLogEntry(
                        timestampMs = 1_900L,
                        frameNumber = 87L,
                        eventName = "Skip Replay",
                        fulfilled = false,
                        durationMs = 14L,
                        topConditionName = "Skip label",
                        confidence = 0.712,
                        threshold = 15,
                    ),
                ),
                selectedTab = QuickDiagnosticsTab.LOG,
            ),
            onTabSelected = {},
            onGroupEnabledChanged = { _, _ -> },
            onClearLogClicked = {},
            onDismissClicked = {},
        )
    }
}
