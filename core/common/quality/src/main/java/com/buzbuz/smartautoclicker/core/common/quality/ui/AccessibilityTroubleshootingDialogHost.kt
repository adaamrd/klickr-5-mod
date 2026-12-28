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
package com.buzbuz.smartautoclicker.core.common.quality.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed

import com.buzbuz.smartautoclicker.core.base.extensions.safeStartWebBrowserActivity
import com.buzbuz.smartautoclicker.core.common.designsystem.components.dialogs.AlertDialogWindow
import com.buzbuz.smartautoclicker.core.common.designsystem.preview.ComponentPreviews
import com.buzbuz.smartautoclicker.core.common.designsystem.theme.KlickrTheme
import com.buzbuz.smartautoclicker.core.common.quality.R
import com.buzbuz.smartautoclicker.core.common.quality.domain.isXiaomiDevice
import com.buzbuz.smartautoclicker.core.common.quality.domain.openAppDetailsSettings
import com.buzbuz.smartautoclicker.core.common.quality.domain.openHyperOsAutostartSettings
import com.buzbuz.smartautoclicker.core.common.quality.domain.openIgnoreBatteryOptimizationsSettings

/**
 * Displays the dialog of the troubleshooting flow started with the QualityRepository.
 * Must be in the content of all activities starting such a flow.
 */
@Composable
fun AccessibilityTroubleshootingDialogHost() {
    AccessibilityTroubleshootingDialogs(viewModel = hiltViewModel())
}

@Composable
private fun AccessibilityTroubleshootingDialogs(viewModel: AccessibilityTroubleshootingViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    when (uiState) {
        AccessibilityTroubleshootingUiState.Hidden -> Unit

        AccessibilityTroubleshootingUiState.Visible -> AlertDialogWindow(onDismissRequest = viewModel::onDialogClosed) {
            AccessibilityTroubleshootingDialog(
                showHyperOsAutostart = isXiaomiDevice(),
                onOpenAppDetailsClicked = dropUnlessResumed { openAppDetailsSettings(context) },
                onOpenBatterySettingsClicked = dropUnlessResumed { openIgnoreBatteryOptimizationsSettings(context) },
                onOpenHyperOsAutostartClicked = dropUnlessResumed { openHyperOsAutostartSettings(context) },
                onOpenWebsiteClicked = dropUnlessResumed { context.safeStartWebBrowserActivity(DONT_KILL_MY_APP_URL) },
                onUnderstoodClicked = dropUnlessResumed(block = viewModel::onDialogClosed),
            )
        }
    }
}

@Composable
private fun AccessibilityTroubleshootingDialog(
    showHyperOsAutostart: Boolean,
    onOpenAppDetailsClicked: () -> Unit,
    onOpenBatterySettingsClicked: () -> Unit,
    onOpenHyperOsAutostartClicked: () -> Unit,
    onOpenWebsiteClicked: () -> Unit,
    onUnderstoodClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = stringResource(R.string.dialog_title_permission_issue),
            modifier = Modifier
                .fillMaxWidth()
                .padding(KlickrTheme.spacing.l),
            style = KlickrTheme.typography.topBarTitle,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        HorizontalDivider()

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = stringResource(R.string.message_accessibility_issues),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = KlickrTheme.spacing.l,
                        top = KlickrTheme.spacing.m + KlickrTheme.spacing.s,
                        end = KlickrTheme.spacing.l,
                        bottom = KlickrTheme.spacing.m,
                    ),
                style = KlickrTheme.typography.listItemDescription.copy(lineBreak = LineBreak.Paragraph),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KlickrTheme.spacing.xl, vertical = KlickrTheme.spacing.s),
                verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
            ) {
                FilledTonalButton(
                    onClick = onOpenAppDetailsClicked,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.button_open_app_details), textAlign = TextAlign.Center)
                }

                FilledTonalButton(
                    onClick = onOpenBatterySettingsClicked,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.button_open_battery_settings), textAlign = TextAlign.Center)
                }

                if (showHyperOsAutostart) {
                    FilledTonalButton(
                        onClick = onOpenHyperOsAutostartClicked,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.button_open_hyperos_autostart),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            Button(
                onClick = onOpenWebsiteClicked,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = KlickrTheme.spacing.xxl,
                        top = KlickrTheme.spacing.m,
                        end = KlickrTheme.spacing.xxl,
                        bottom = KlickrTheme.spacing.s,
                    ),
            ) {
                Text(text = stringResource(R.string.button_open_dont_kill_my_app))
            }

            OutlinedButton(
                onClick = onUnderstoodClicked,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                border = BorderStroke(OUTLINED_BUTTON_BORDER_WIDTH, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = KlickrTheme.spacing.xxl,
                        end = KlickrTheme.spacing.xxl,
                        bottom = KlickrTheme.spacing.m,
                    ),
            ) {
                Text(text = stringResource(R.string.button_understood))
            }
        }
    }
}

@ComponentPreviews
@Composable
private fun AccessibilityTroubleshootingDialogPreview() {
    KlickrTheme(dynamicColor = false) {
        Surface {
            AccessibilityTroubleshootingDialog(
                showHyperOsAutostart = true,
                onOpenAppDetailsClicked = {},
                onOpenBatterySettingsClicked = {},
                onOpenHyperOsAutostartClicked = {},
                onOpenWebsiteClicked = {},
                onUnderstoodClicked = {},
            )
        }
    }
}

private val OUTLINED_BUTTON_BORDER_WIDTH = 1.dp
private const val DONT_KILL_MY_APP_URL = "https://dontkillmyapp.com?app=Klick%27r"
