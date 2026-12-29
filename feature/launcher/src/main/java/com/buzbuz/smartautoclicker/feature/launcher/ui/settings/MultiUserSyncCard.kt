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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.AndroidUserInfo
import com.buzbuz.smartautoclicker.core.common.adb.auth.domain.ShizukuStatus
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.OutlinedLoadableButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.TitleIconButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.cards.CardStyle
import com.buzbuz.smartautoclicker.core.common.designsystem.components.cards.ContentCard
import com.buzbuz.smartautoclicker.core.common.designsystem.components.dividers.HorizontalFieldDivider
import com.buzbuz.smartautoclicker.core.common.designsystem.preview.ComponentPreviews
import com.buzbuz.smartautoclicker.core.common.designsystem.theme.KlickrTheme
import com.buzbuz.smartautoclicker.feature.launcher.R

import com.buzbuz.smartautoclicker.core.common.designsystem.R as DesignSystemR

/**
 * Collapsible card for managing secondary Android spaces via Shizuku and always-accessible
 * `klickr_settings.json` import (including inside secondary spaces without Shizuku).
 */
@Composable
internal fun MultiUserSyncCard(
    state: MultiUserSyncUiState,
    shizukuStatus: ShizukuStatus,
    onRefreshUsersClick: () -> Unit,
    onInstallAndGrantClick: (Int) -> Unit,
    onSyncSettingsClick: (Int) -> Unit,
    onSyncScenariosClick: (Int) -> Unit,
    onImportSettingsClick: () -> Unit,
) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var hasAutoLoaded by rememberSaveable { mutableStateOf(false) }
    val isShizukuReady = shizukuStatus == ShizukuStatus.READY

    LaunchedEffect(isExpanded, isShizukuReady) {
        if (isExpanded && isShizukuReady && !hasAutoLoaded && !state.hasLoadedUsers && !state.isBusy) {
            hasAutoLoaded = true
            onRefreshUsersClick()
        }
    }

    ContentCard(
        modifier = Modifier.fillMaxWidth(),
        title = stringResource(R.string.title_multi_user_sync),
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
            if (!isExpanded) {
                Text(
                    text = stringResource(R.string.desc_multi_user_sync_collapsed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s)) {
                    if (!isShizukuReady) {
                        Text(
                            text = stringResource(R.string.desc_multi_user_sync_shizuku_required),
                            style = MaterialTheme.typography.bodySmall,
                            color = KlickrTheme.colors.warning,
                        )
                    }

                    OutlinedLoadableButton(
                        text = stringResource(R.string.button_multi_user_refresh),
                        onClick = {
                            hasAutoLoaded = true
                            onRefreshUsersClick()
                        },
                        enabled = isShizukuReady && !state.isBusy,
                        loading = state.isLoadingUsers,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (state.hasLoadedUsers && state.users.isEmpty()) {
                        Text(
                            text = stringResource(R.string.message_multi_user_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    state.users.forEach { user ->
                        SecondaryUserItem(
                            user = user,
                            isShizukuReady = isShizukuReady,
                            isBusy = state.isBusy,
                            activeAction = state.activeAction,
                            onInstallAndGrantClick = { onInstallAndGrantClick(user.id) },
                            onSyncSettingsClick = { onSyncSettingsClick(user.id) },
                            onSyncScenariosClick = { onSyncScenariosClick(user.id) },
                        )
                    }
                }
            }

            HorizontalFieldDivider()

            OutlinedLoadableButton(
                text = stringResource(R.string.button_multi_user_import_settings),
                onClick = onImportSettingsClick,
                enabled = !state.isBusy,
                loading = state.isImportingSettings,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = stringResource(R.string.helper_multi_user_import),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SecondaryUserItem(
    user: AndroidUserInfo,
    isShizukuReady: Boolean,
    isBusy: Boolean,
    activeAction: ActiveMultiUserAction?,
    onInstallAndGrantClick: () -> Unit,
    onSyncSettingsClick: () -> Unit,
    onSyncScenariosClick: () -> Unit,
) {
    val displayName = user.name.ifBlank { stringResource(R.string.label_multi_user_name_fallback, user.id) }
    val statusColor = if (user.isRunning) KlickrTheme.colors.success else KlickrTheme.colors.warning
    val statusText = stringResource(
        if (user.isRunning) {
            R.string.label_multi_user_status_running
        } else {
            R.string.label_multi_user_status_stopped
        }
    )
    val isInstalling = activeAction?.targetUserId == user.id &&
        activeAction.type == MultiUserActionType.INSTALL_AND_GRANT
    val isSyncingSettings = activeAction?.targetUserId == user.id &&
        activeAction.type == MultiUserActionType.SYNC_SETTINGS
    val isSyncingScenarios = activeAction?.targetUserId == user.id &&
        activeAction.type == MultiUserActionType.SYNC_SCENARIOS
    val canSyncFiles = user.isRunning && isShizukuReady && !isBusy

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(KlickrTheme.spacing.m),
            verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = displayName,
                    modifier = Modifier.weight(1f),
                    style = KlickrTheme.typography.fieldTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = "#${user.id}",
                        style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = statusColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
            ) {
                Text(
                    text = statusText,
                    modifier = Modifier.padding(
                        horizontal = KlickrTheme.spacing.s,
                        vertical = KlickrTheme.spacing.xxs,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            OutlinedLoadableButton(
                text = stringResource(R.string.button_multi_user_install_grant),
                onClick = onInstallAndGrantClick,
                enabled = isShizukuReady && !isBusy,
                loading = isInstalling,
                modifier = Modifier.fillMaxWidth(),
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
                verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xs),
            ) {
                OutlinedLoadableButton(
                    text = stringResource(R.string.button_multi_user_sync_settings),
                    onClick = onSyncSettingsClick,
                    enabled = canSyncFiles,
                    loading = isSyncingSettings,
                )
                OutlinedLoadableButton(
                    text = stringResource(R.string.button_multi_user_sync_scenarios),
                    onClick = onSyncScenariosClick,
                    enabled = canSyncFiles,
                    loading = isSyncingScenarios,
                )
            }
        }
    }
}

@ComponentPreviews
@Composable
private fun MultiUserSyncCardPreview() {
    KlickrTheme(dynamicColor = false) {
        MultiUserSyncCard(
            state = MultiUserSyncUiState(
                users = listOf(
                    AndroidUserInfo(id = 10, name = "security space", flagsHex = "413", isRunning = true),
                    AndroidUserInfo(id = 11, name = "Island", flagsHex = "10b0", isRunning = false),
                ),
                hasLoadedUsers = true,
            ),
            shizukuStatus = ShizukuStatus.READY,
            onRefreshUsersClick = {},
            onInstallAndGrantClick = {},
            onSyncSettingsClick = {},
            onSyncScenariosClick = {},
            onImportSettingsClick = {},
        )
    }
}
