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
package com.buzbuz.smartautoclicker.feature.overlay.config.smart.ui.mainmenu

import android.content.Context
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.MotionEvent

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

import com.buzbuz.smartautoclicker.core.base.isStopScenarioKey
import com.buzbuz.smartautoclicker.core.common.designsystem.components.badges.ErrorBadge
import com.buzbuz.smartautoclicker.core.common.designsystem.components.overlay.OverlayMenuButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.overlay.OverlayMenuButtonColumn
import com.buzbuz.smartautoclicker.core.common.designsystem.components.overlay.OverlayMenuButtonRow
import com.buzbuz.smartautoclicker.core.common.designsystem.components.overlay.OverlayMenuSurface
import com.buzbuz.smartautoclicker.core.common.designsystem.preview.ComponentPreviews
import com.buzbuz.smartautoclicker.core.common.designsystem.theme.KlickrTheme
import com.buzbuz.smartautoclicker.core.common.navigation.navigator.getDebuggingNavigator
import com.buzbuz.smartautoclicker.core.common.navigation.navigator.getTutorialNavigator
import com.buzbuz.smartautoclicker.core.common.overlays.LocalOverlayMenuWindow
import com.buzbuz.smartautoclicker.core.common.overlays.OverlayMenuWindow
import com.buzbuz.smartautoclicker.core.common.overlays.composable.OverlayKeyEventHandler
import com.buzbuz.smartautoclicker.core.common.overlays.composable.OverlayMenuMoveButton
import com.buzbuz.smartautoclicker.core.common.overlays.composable.ScreenOverlay
import com.buzbuz.smartautoclicker.core.common.overlays.navigation.MenuDestination
import com.buzbuz.smartautoclicker.core.common.overlays.navigation.OverlayBackStack
import com.buzbuz.smartautoclicker.core.common.tutorial.domain.model.Tip
import com.buzbuz.smartautoclicker.core.common.tutorial.domain.model.monitoring.MonitoredOverlayType
import com.buzbuz.smartautoclicker.core.common.tutorial.domain.model.monitoring.MonitoredViewType
import com.buzbuz.smartautoclicker.core.common.tutorial.ui.TutorialMonitoredDestination
import com.buzbuz.smartautoclicker.core.common.tutorial.ui.tutorialMonitored
import com.buzbuz.smartautoclicker.core.ui.navigation.AlertDialogButton
import com.buzbuz.smartautoclicker.core.ui.navigation.AlertDialogDestination
import com.buzbuz.smartautoclicker.feature.overlay.config.smart.R
import com.buzbuz.smartautoclicker.feature.overlay.config.smart.ui.common.starters.pushAlphabetSheet
import com.buzbuz.smartautoclicker.feature.overlay.config.smart.ui.common.starters.pushRestartMediaProjection
import com.buzbuz.smartautoclicker.feature.overlay.config.smart.ui.condition.text.alphabet.AlphabetSheet
import com.buzbuz.smartautoclicker.feature.overlay.config.smart.ui.mainmenu.debugging.LiveDebuggingPanel
import com.buzbuz.smartautoclicker.feature.overlay.config.smart.ui.scenario.ScenarioDestination

import kotlinx.coroutines.launch

/**
 * The menu displayed once a smart scenario is started. It allows the user to start the detection on the scenario, as
 * well as editing it.
 *
 * The overlay windows are not restored after a process death, holding [onStopClicked] in the destination is safe.
 */
internal class MainMenuDestination(val onStopClicked: () -> Unit) : MenuDestination, TutorialMonitoredDestination {
    override val menuPositionKey: String = "SmartMainMenu"
    override val usesLegacyMenuPosition: Boolean = true
    override val monitoredOverlayType: MonitoredOverlayType = MonitoredOverlayType.MAIN_MENU
}

@Composable
internal fun MainMenuScreen(
    backStack: OverlayBackStack,
    onStopClicked: () -> Unit,
    viewModel: MainMenuModel = viewModel(),
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LifecycleStartEffect(viewModel) {
        // Loaded before the paywall is requested, to reduce the user waiting time
        viewModel.loadAdIfNeeded(context)
        onStopOrDispose { }
    }

    LaunchedEffect(viewModel, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                viewModel.nativeLibError.collect { haveError ->
                    if (haveError) backStack.pushStopScenarioAlert(R.string.error_dialog_message_error_native_lib, onStopClicked)
                }
            }
            launch {
                viewModel.screenCaptureError.collect { haveError ->
                    if (haveError) backStack.pushStopScenarioAlert(R.string.error_dialog_message_screen_capture_unsupported, onStopClicked)
                }
            }
        }
    }

    OverlayKeyEventHandler { event ->
        event.action == KeyEvent.ACTION_DOWN && event.isStopScenarioKey() && viewModel.stopDetection()
    }

    val currentState = uiState ?: MainMenuUiState(
        isDetecting = false,
        isPlayButtonEnabled = false,
        isProjectionErrorVisible = false,
        isDebugPanelVisible = false,
    )

    // Render live debugging on a non-touchable fullscreen layer so game taps always pass through (#944).
    ScreenOverlay(
        visible = currentState.isDebugPanelVisible,
        touchable = false,
    ) {
        if (currentState.isDebugPanelVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(
                        WindowInsets.statusBars
                            .union(WindowInsets.navigationBars)
                            .union(WindowInsets.displayCutout),
                    )
                    .padding(KlickrTheme.spacing.s),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(KlickrTheme.overlay.menuShape)
                        .background(KlickrTheme.overlay.menuBackground),
                ) {
                    LiveDebuggingPanel()
                }
            }
        }
    }

    MainMenu(
        uiState = currentState,
        onPlayPauseClicked = dropUnlessResumed { onPlayPauseClicked(context, backStack, viewModel) },
        onStopClicked = dropUnlessResumed { onStopClicked() },
        onConfigClicked = dropUnlessResumed { onConfigClicked(context, backStack, viewModel) },
        onQuickDiagnosticsClicked = dropUnlessResumed {
            context.getDebuggingNavigator().pushQuickDiagnosticsDialog(backStack)
        },
        onCollapseClicked = dropUnlessResumed { viewModel.toggleMenuCollapsed() },
        onExpandClicked = dropUnlessResumed { viewModel.expandMenu() },
    )
}

private fun onPlayPauseClicked(context: Context, backStack: OverlayBackStack, viewModel: MainMenuModel) {
    when {
        viewModel.shouldDownloadModels() ->
            backStack.pushAlphabetSheet(context, AlphabetSheet.REQUIRED)

        viewModel.shouldRestartMediaProjection() -> backStack.pushRestartMediaProjection(context)

        viewModel.shouldShowStopVolumeDownTutorialDialog() ->
            context.getTutorialNavigator().pushTip(backStack, Tip.STOP_WITH_VOLUME_DOWN) {
                viewModel.toggleDetection(context)
            }

        else -> viewModel.toggleDetection(context)
    }
}

private fun onConfigClicked(context: Context, backStack: OverlayBackStack, viewModel: MainMenuModel) {
    if (viewModel.shouldRestartMediaProjection()) {
        backStack.pushRestartMediaProjection(context)
        return
    }

    viewModel.startScenarioEdition { backStack.pushScenarioConfig(viewModel) }
}

private fun OverlayBackStack.pushScenarioConfig(viewModel: MainMenuModel) {
    push(
        ScenarioDestination(
            onConfigSaved = {
                viewModel.saveScenarioChanges { success -> if (!success) pushScenarioSaveErrorAlert(viewModel) }
            },
            onConfigDiscarded = viewModel::cancelScenarioChanges,
        )
    )
}

private fun OverlayBackStack.pushScenarioSaveErrorAlert(viewModel: MainMenuModel) {
    push(
        AlertDialogDestination(
            title = R.string.dialog_overlay_title_warning,
            message = R.string.error_dialog_message_scenario_saving,
            confirmButton = AlertDialogButton(R.string.generic_modify) { pushScenarioConfig(viewModel) },
            dismissButton = AlertDialogButton(android.R.string.cancel, viewModel::cancelScenarioChanges),
        )
    )
}

private fun OverlayBackStack.pushStopScenarioAlert(message: Int, onStopClicked: () -> Unit) {
    push(
        AlertDialogDestination(
            title = R.string.dialog_overlay_title_warning,
            message = message,
            confirmButton = AlertDialogButton(android.R.string.ok, onStopClicked),
            // The detection can't work, nothing else can be done
            onBack = onStopClicked,
        )
    )
}

@Composable
internal fun MainMenu(
    uiState: MainMenuUiState,
    onPlayPauseClicked: () -> Unit,
    onStopClicked: () -> Unit,
    onConfigClicked: () -> Unit,
    onQuickDiagnosticsClicked: () -> Unit,
    onCollapseClicked: () -> Unit,
    onExpandClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val overlayWindow = LocalOverlayMenuWindow.current

    // Lookahead aware: MenuWindowHost resizes smoothly between expanded pill and compact Mini-HUD.
    AnimatedContent(
        targetState = uiState.isMenuCollapsed,
        modifier = modifier,
        transitionSpec = {
            (fadeIn(tween(RESIZE_DURATION_MS)) + scaleIn(tween(RESIZE_DURATION_MS), initialScale = MINI_HUD_TRANSITION_SCALE))
                .togetherWith(fadeOut(tween(RESIZE_DURATION_MS)) + scaleOut(tween(RESIZE_DURATION_MS), targetScale = MINI_HUD_TRANSITION_SCALE))
                .using(SizeTransform(clip = false) { _, _ -> tween(RESIZE_DURATION_MS) })
        },
        label = "MainMenuCollapse",
    ) { isCollapsed ->
        if (isCollapsed) {
            MiniHud(
                uiState = uiState,
                onPlayPauseClicked = onPlayPauseClicked,
                onExpandClicked = onExpandClicked,
                isPositionLocked = overlayWindow.isPositionLocked,
                onMoveBy = { dx, dy -> overlayWindow.moveBy(dx, dy) },
            )
        } else {
            OverlayMenuSurface {
                MenuButtons(
                    uiState = uiState,
                    isLandscape = isLandscape,
                    onPlayPauseClicked = onPlayPauseClicked,
                    onStopClicked = onStopClicked,
                    onConfigClicked = onConfigClicked,
                    onQuickDiagnosticsClicked = onQuickDiagnosticsClicked,
                    onCollapseClicked = onCollapseClicked,
                )
            }
        }
    }
}

@Composable
private fun MenuButtons(
    uiState: MainMenuUiState,
    isLandscape: Boolean,
    onPlayPauseClicked: () -> Unit,
    onStopClicked: () -> Unit,
    onConfigClicked: () -> Unit,
    onQuickDiagnosticsClicked: () -> Unit,
    onCollapseClicked: () -> Unit,
) {
    if (isLandscape) {
        OverlayMenuButtonRow {
            PlayPauseButton(uiState = uiState, onPlayPauseClicked = onPlayPauseClicked)

            // Lookahead aware: the menu window is resized once, to the biggest size, instead of on each frame
            AnimatedVisibility(
                visible = !uiState.isDetecting,
                enter = expandHorizontally(tween(RESIZE_DURATION_MS)) + fadeIn(tween(RESIZE_DURATION_MS)),
                exit = shrinkHorizontally(tween(RESIZE_DURATION_MS)) + fadeOut(tween(RESIZE_DURATION_MS)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StopAndConfigButtons(onStopClicked = onStopClicked, onConfigClicked = onConfigClicked)
                }
            }

            QuickDiagnosticsAndCollapseButtons(
                isLandscape = true,
                onQuickDiagnosticsClicked = onQuickDiagnosticsClicked,
                onCollapseClicked = onCollapseClicked,
            )

            OverlayMenuMoveButton(
                icon = R.drawable.ds_ic_move,
                contentDescription = stringResource(R.string.content_desc_move_menu),
            )
        }
    } else {
        OverlayMenuButtonColumn {
            PlayPauseButton(uiState = uiState, onPlayPauseClicked = onPlayPauseClicked)

            // Lookahead aware: the menu window is resized once, to the biggest size, instead of on each frame
            AnimatedVisibility(
                visible = !uiState.isDetecting,
                enter = expandVertically(tween(RESIZE_DURATION_MS)) + fadeIn(tween(RESIZE_DURATION_MS)),
                exit = shrinkVertically(tween(RESIZE_DURATION_MS)) + fadeOut(tween(RESIZE_DURATION_MS)),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    StopAndConfigButtons(onStopClicked = onStopClicked, onConfigClicked = onConfigClicked)
                }
            }

            QuickDiagnosticsAndCollapseButtons(
                isLandscape = false,
                onQuickDiagnosticsClicked = onQuickDiagnosticsClicked,
                onCollapseClicked = onCollapseClicked,
            )

            OverlayMenuMoveButton(
                icon = R.drawable.ds_ic_move,
                contentDescription = stringResource(R.string.content_desc_move_menu),
            )
        }
    }
}

@OptIn(ExperimentalAnimationGraphicsApi::class)
@Composable
private fun PlayPauseButton(
    uiState: MainMenuUiState,
    onPlayPauseClicked: () -> Unit,
) {
    Box {
        OverlayMenuButton(
            painter = rememberAnimatedVectorPainter(
                animatedImageVector = AnimatedImageVector.animatedVectorResource(R.drawable.anim_play_pause),
                atEnd = uiState.isDetecting,
            ),
            contentDescription = stringResource(R.string.content_desc_play_pause_scenario),
            modifier = Modifier.tutorialMonitored(MonitoredViewType.MAIN_MENU_BUTTON_PLAY),
            onClick = onPlayPauseClicked,
            enabled = uiState.isPlayButtonEnabled,
        )

        if (uiState.isProjectionErrorVisible) {
            ErrorBadge(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(KlickrTheme.spacing.xs),
            )
        }
    }
}

@Composable
private fun StopAndConfigButtons(
    onStopClicked: () -> Unit,
    onConfigClicked: () -> Unit,
) {
    OverlayMenuButton(
        icon = R.drawable.ic_stop,
        contentDescription = stringResource(R.string.content_desc_stop_clicker),
        onClick = onStopClicked,
    )
    OverlayMenuButton(
        icon = R.drawable.ds_ic_settings_filled,
        contentDescription = stringResource(R.string.content_desc_open_event_list),
        modifier = Modifier.tutorialMonitored(MonitoredViewType.MAIN_MENU_BUTTON_CONFIG),
        onClick = onConfigClicked,
    )
}

@Composable
private fun QuickDiagnosticsAndCollapseButtons(
    isLandscape: Boolean,
    onQuickDiagnosticsClicked: () -> Unit,
    onCollapseClicked: () -> Unit,
) {
    OverlayMenuButton(
        icon = R.drawable.ds_ic_event_group,
        contentDescription = stringResource(R.string.content_desc_quick_diagnostics),
        onClick = onQuickDiagnosticsClicked,
    )
    OverlayMenuButton(
        icon = if (isLandscape) R.drawable.ds_ic_chevron_left else R.drawable.ds_ic_chevron_up,
        contentDescription = stringResource(R.string.content_desc_collapse_menu),
        onClick = onCollapseClicked,
    )
}

@OptIn(ExperimentalAnimationGraphicsApi::class)
@Composable
internal fun MiniHud(
    uiState: MainMenuUiState,
    onPlayPauseClicked: () -> Unit,
    onExpandClicked: () -> Unit,
    modifier: Modifier = Modifier,
    isPositionLocked: Boolean = false,
    onMoveBy: ((dx: Int, dy: Int) -> Unit)? = null,
) {
    val contentColor = KlickrTheme.overlay.menuContent
    val miniHudDescription = stringResource(R.string.content_desc_mini_hud)
    val toggleLabel = stringResource(R.string.content_desc_mini_hud_toggle)
    val expandLabel = stringResource(R.string.content_desc_expand_menu)
    val fpsText = stringResource(R.string.mini_hud_fps_format, uiState.currentFps)
    val hudAlpha = if (uiState.isDetecting) MINI_HUD_ACTIVE_ALPHA else MINI_HUD_IDLE_ALPHA
    val borderColor = when {
        uiState.isDetecting -> KlickrTheme.colors.gestureMove.copy(alpha = MINI_HUD_ACTIVE_BORDER_ALPHA)
        uiState.isMiniHudAlert -> KlickrTheme.colors.gestureRelease.copy(alpha = MINI_HUD_ACTIVE_BORDER_ALPHA)
        uiState.miniHudStatusBadge != null -> KlickrTheme.colors.gestureMove.copy(alpha = MINI_HUD_BORDER_ALPHA)
        else -> contentColor.copy(alpha = MINI_HUD_BORDER_ALPHA)
    }

    Row(
        modifier = modifier
            .graphicsLayer { alpha = hudAlpha }
            .clip(CircleShape)
            .background(KlickrTheme.overlay.scrim)
            .border(width = 1.dp, color = borderColor, shape = CircleShape)
            .heightIn(min = MINI_HUD_MIN_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Dedicated one-tap arrow button to expand the full menu bar from collapsed mode.
        Box(
            modifier = Modifier
                .size(MINI_HUD_ARROW_TOUCH_SIZE)
                .clip(CircleShape)
                .clickable(onClickLabel = expandLabel, onClick = onExpandClicked),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ds_ic_chevron_right),
                contentDescription = expandLabel,
                colorFilter = ColorFilter.tint(contentColor),
                modifier = Modifier.size(MINI_HUD_ARROW_ICON_SIZE),
            )
        }

        Box(
            modifier = Modifier
                .width(1.dp)
                .height(MINI_HUD_DIVIDER_HEIGHT)
                .background(contentColor.copy(alpha = MINI_HUD_DIVIDER_ALPHA)),
        )

        Row(
            modifier = Modifier
                .semantics(mergeDescendants = true) { contentDescription = miniHudDescription }
                .combinedClickable(
                    enabled = true,
                    onClickLabel = toggleLabel,
                    onClick = { if (uiState.isPlayButtonEnabled) onPlayPauseClicked() },
                    onLongClickLabel = expandLabel,
                    onLongClick = onExpandClicked,
                )
                .padding(
                    start = KlickrTheme.spacing.s,
                    end = if (onMoveBy != null && !isPositionLocked) KlickrTheme.spacing.xs else KlickrTheme.spacing.m,
                    top = KlickrTheme.spacing.xs,
                    bottom = KlickrTheme.spacing.xs,
                ),
            horizontalArrangement = Arrangement.spacedBy(MINI_HUD_ITEM_SPACING),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Image(
                    painter = rememberAnimatedVectorPainter(
                        animatedImageVector = AnimatedImageVector.animatedVectorResource(R.drawable.anim_play_pause),
                        atEnd = uiState.isDetecting,
                    ),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(
                        if (uiState.isDetecting) KlickrTheme.colors.gestureMove else contentColor,
                    ),
                    modifier = Modifier.size(MINI_HUD_PLAY_ICON_SIZE),
                )
                if (uiState.isProjectionErrorVisible) {
                    ErrorBadge(
                        modifier = Modifier.align(Alignment.TopEnd),
                    )
                }
            }

            MiniHudStatusDot(isDetecting = uiState.isDetecting)

            if (uiState.miniHudCounterText != null) {
                BasicText(
                    text = uiState.miniHudCounterText,
                    style = TextStyle(
                        color = contentColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = MINI_HUD_COUNTER_MAX_WIDTH),
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(MINI_HUD_DIVIDER_HEIGHT)
                        .background(contentColor.copy(alpha = MINI_HUD_DIVIDER_ALPHA)),
                )
            }

            val secondaryText = if (!uiState.isDetecting && uiState.miniHudStatusBadge != null) {
                uiState.miniHudStatusBadge
            } else {
                fpsText
            }
            val secondaryColor = when {
                !uiState.isDetecting && uiState.isMiniHudAlert -> KlickrTheme.colors.warning
                !uiState.isDetecting && uiState.miniHudStatusBadge != null -> KlickrTheme.colors.gestureMove
                else -> contentColor
            }
            BasicText(
                text = secondaryText,
                style = TextStyle(
                    color = secondaryColor,
                    fontSize = 11.sp,
                    fontWeight = if (!uiState.isDetecting && uiState.miniHudStatusBadge != null) FontWeight.Bold else FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }

        if (onMoveBy != null && !isPositionLocked) {
            MiniHudDragHandle(onMoveBy = onMoveBy)
        }
    }
}

@Composable
private fun MiniHudStatusDot(isDetecting: Boolean) {
    val dotColor = if (isDetecting) {
        KlickrTheme.colors.gestureMove
    } else {
        KlickrTheme.overlay.menuContent.copy(alpha = MINI_HUD_DOT_PAUSED_ALPHA)
    }

    if (isDetecting) {
        val pulse by rememberInfiniteTransition(label = "MiniHudPulse").animateFloat(
            initialValue = MINI_HUD_PULSE_MIN,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(MINI_HUD_PULSE_DURATION_MS, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "MiniHudPulseFactor",
        )
        Box(
            modifier = Modifier
                .size(MINI_HUD_DOT_SIZE)
                .graphicsLayer {
                    alpha = pulse
                    val scale = MINI_HUD_PULSE_SCALE_MIN + (1f - MINI_HUD_PULSE_SCALE_MIN) * pulse
                    scaleX = scale
                    scaleY = scale
                }
                .background(dotColor, CircleShape),
        )
    } else {
        Box(
            modifier = Modifier
                .size(MINI_HUD_DOT_SIZE)
                .background(dotColor, CircleShape),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun MiniHudDragHandle(onMoveBy: (dx: Int, dy: Int) -> Unit) {
    val lastRawPosition = remember { FloatArray(2) }
    val moveDescription = stringResource(R.string.content_desc_move_mini_hud)

    Image(
        painter = painterResource(R.drawable.ds_ic_drag_handle),
        contentDescription = moveDescription,
        colorFilter = ColorFilter.tint(KlickrTheme.overlay.menuContent),
        modifier = Modifier
            .padding(end = KlickrTheme.spacing.xs)
            .size(MINI_HUD_DRAG_TOUCH_SIZE)
            .pointerInteropFilter { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        lastRawPosition[0] = event.rawX
                        lastRawPosition[1] = event.rawY
                        true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - lastRawPosition[0]).toInt()
                        val dy = (event.rawY - lastRawPosition[1]).toInt()
                        if (dx != 0 || dy != 0) {
                            lastRawPosition[0] += dx
                            lastRawPosition[1] += dy
                            onMoveBy(dx, dy)
                        }
                        true
                    }

                    else -> false
                }
            }
            .padding(MINI_HUD_DRAG_ICON_PADDING),
    )
}

@ComponentPreviews
@Composable
private fun MainMenuPreview() {
    val previewWindow = object : OverlayMenuWindow {
        override fun moveBy(dx: Int, dy: Int) = Unit
        override val isPositionLocked: Boolean = false
    }

    KlickrTheme(dynamicColor = false) {
        CompositionLocalProvider(LocalOverlayMenuWindow provides previewWindow) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MainMenu(
                        uiState = MainMenuUiState(
                            isDetecting = false,
                            isPlayButtonEnabled = true,
                            isProjectionErrorVisible = true,
                            isDebugPanelVisible = false,
                        ),
                        onPlayPauseClicked = {},
                        onStopClicked = {},
                        onConfigClicked = {},
                        onQuickDiagnosticsClicked = {},
                        onCollapseClicked = {},
                        onExpandClicked = {},
                    )

                    MainMenu(
                        uiState = MainMenuUiState(
                            isDetecting = true,
                            isPlayButtonEnabled = true,
                            isProjectionErrorVisible = false,
                            isDebugPanelVisible = false,
                        ),
                        onPlayPauseClicked = {},
                        onStopClicked = {},
                        onConfigClicked = {},
                        onQuickDiagnosticsClicked = {},
                        onCollapseClicked = {},
                        onExpandClicked = {},
                    )
                }

                MainMenu(
                    uiState = MainMenuUiState(
                        isDetecting = false,
                        isPlayButtonEnabled = true,
                        isProjectionErrorVisible = false,
                        isDebugPanelVisible = false,
                        isMenuCollapsed = true,
                        miniHudCounterText = null,
                        currentFps = 0,
                    ),
                    onPlayPauseClicked = {},
                    onStopClicked = {},
                    onConfigClicked = {},
                    onQuickDiagnosticsClicked = {},
                    onCollapseClicked = {},
                    onExpandClicked = {},
                )

                MainMenu(
                    uiState = MainMenuUiState(
                        isDetecting = true,
                        isPlayButtonEnabled = true,
                        isProjectionErrorVisible = false,
                        isDebugPanelVisible = false,
                        isMenuCollapsed = true,
                        miniHudCounterText = "coins: 142",
                        currentFps = 15,
                    ),
                    onPlayPauseClicked = {},
                    onStopClicked = {},
                    onConfigClicked = {},
                    onQuickDiagnosticsClicked = {},
                    onCollapseClicked = {},
                    onExpandClicked = {},
                )
            }
        }
    }
}

/** Same as the default LayoutTransition duration, used by the View based menus. */
private const val RESIZE_DURATION_MS = 300
private const val MINI_HUD_IDLE_ALPHA = 0.78f
private const val MINI_HUD_ACTIVE_ALPHA = 0.85f
private const val MINI_HUD_BORDER_ALPHA = 0.45f
private const val MINI_HUD_ACTIVE_BORDER_ALPHA = 0.75f
private const val MINI_HUD_DIVIDER_ALPHA = 0.40f
private const val MINI_HUD_DOT_PAUSED_ALPHA = 0.75f
private const val MINI_HUD_PULSE_MIN = 0.6f
private const val MINI_HUD_PULSE_SCALE_MIN = 0.85f
private const val MINI_HUD_PULSE_DURATION_MS = 900
private const val MINI_HUD_TRANSITION_SCALE = 0.9f
private val MINI_HUD_MIN_HEIGHT = 34.dp
private val MINI_HUD_ITEM_SPACING = 6.dp
private val MINI_HUD_ARROW_TOUCH_SIZE = 28.dp
private val MINI_HUD_ARROW_ICON_SIZE = 18.dp
private val MINI_HUD_PLAY_ICON_SIZE = 16.dp
private val MINI_HUD_DOT_SIZE = 8.dp
private val MINI_HUD_DIVIDER_HEIGHT = 12.dp
private val MINI_HUD_COUNTER_MAX_WIDTH = 104.dp
private val MINI_HUD_DRAG_TOUCH_SIZE = 26.dp
private val MINI_HUD_DRAG_ICON_PADDING = 5.dp

