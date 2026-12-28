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
package com.buzbuz.smartautoclicker.feature.overlay.config.smart.ui.common.position


import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.then
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.ActionIconButton
import com.buzbuz.smartautoclicker.core.common.designsystem.components.buttons.IconButtonStyle
import com.buzbuz.smartautoclicker.core.common.designsystem.components.fields.TextInputWithButtonField
import com.buzbuz.smartautoclicker.core.common.designsystem.components.fields.rememberSyncedTextFieldState
import com.buzbuz.smartautoclicker.core.common.designsystem.preview.ComponentPreviews
import com.buzbuz.smartautoclicker.core.common.designsystem.theme.KlickrTheme
import com.buzbuz.smartautoclicker.feature.overlay.config.smart.R

/**
 * A coordinate, with a button to use a counter value instead. The field loses the focus when the button is clicked,
 * as a focused field doesn't display the updates of [value].
 *
 * @param allowNegative true to accept a leading minus sign and show a `±` toggle button, for coordinates relative
 * to another position.
 */
@Composable
internal fun CoordinateField(
    value: String,
    label: String,
    onValueChanged: (String) -> Unit,
    onCounterClicked: () -> Unit,
    modifier: Modifier = Modifier,
    allowNegative: Boolean = false,
) {
    val focusManager = LocalFocusManager.current
    val interactionSource = remember { MutableInteractionSource() }
    val state = rememberSyncedTextFieldState(value, onValueChanged, interactionSource)
    val inputTransformation = remember(allowNegative) {
        val maxLength = if (allowNegative) COORDINATE_MAX_LENGTH + 1 else COORDINATE_MAX_LENGTH
        CoordinateInputTransformation(allowNegative).then(InputTransformation.maxLengthReject(maxLength))
    }
    val onCounterButtonClick = {
        focusManager.clearFocus()
        onCounterClicked()
    }

    if (!allowNegative) {
        TextInputWithButtonField(
            state = state,
            label = label,
            buttonIcon = R.drawable.ic_append_counter,
            onButtonClick = onCounterButtonClick,
            modifier = modifier,
            inputTransformation = inputTransformation,
            interactionSource = interactionSource,
        )
        return
    }

    val currentText = state.text.toString()
    val isCounterReference = currentText.isCounterReference()
    val isNegative = !isCounterReference && currentText.startsWith('-')
    val toggleSign = {
        val current = state.text.toString()
        if (!current.isCounterReference()) {
            val toggled = toggleCoordinateSign(current)
            if (toggled != current) state.setTextAndPlaceCursorAtEnd(toggled)
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        if (maxWidth < COMPACT_LAYOUT_BREAKPOINT) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.xs),
            ) {
                FieldActionSlot {
                    SignToggleButton(
                        isNegative = isNegative,
                        enabled = !isCounterReference,
                        onClick = toggleSign,
                        modifier = Modifier.size(
                            width = COMPACT_ICON_BUTTON_WIDTH,
                            height = KlickrTheme.dimensions.minTouchTarget,
                        ),
                    )
                }

                OutlinedTextField(
                    state = state,
                    modifier = Modifier.weight(1f),
                    label = { Text(text = label) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    inputTransformation = inputTransformation,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    interactionSource = interactionSource,
                )

                FieldActionSlot {
                    ActionIconButton(
                        icon = R.drawable.ic_append_counter,
                        contentDescription = null,
                        onClick = onCounterButtonClick,
                        modifier = Modifier.size(
                            width = COMPACT_ICON_BUTTON_WIDTH,
                            height = KlickrTheme.dimensions.minTouchTarget,
                        ),
                        style = IconButtonStyle.Outlined,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.s),
            ) {
                FieldActionSlot {
                    SignToggleButton(
                        isNegative = isNegative,
                        enabled = !isCounterReference,
                        onClick = toggleSign,
                    )
                }

                TextInputWithButtonField(
                    state = state,
                    label = label,
                    buttonIcon = R.drawable.ic_append_counter,
                    onButtonClick = onCounterButtonClick,
                    modifier = Modifier.weight(1f),
                    inputTransformation = inputTransformation,
                    interactionSource = interactionSource,
                )
            }
        }
    }
}

/** Centers an action button on the text box, ignoring the floating label space above it. */
@Composable
private fun FieldActionSlot(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .padding(top = KlickrTheme.spacing.s)
            .height(OutlinedTextFieldDefaults.MinHeight),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun SignToggleButton(
    isNegative: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val toggleContentDescription = stringResource(R.string.content_desc_toggle_coordinate_sign)
    val content: @Composable () -> Unit = {
        Text(
            text = "±",
            modifier = Modifier.clearAndSetSemantics {},
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
        )
    }
    val semanticsModifier = modifier.semantics { contentDescription = toggleContentDescription }

    if (isNegative) {
        FilledTonalIconButton(
            onClick = onClick,
            modifier = semanticsModifier,
            enabled = enabled,
            content = content,
        )
    } else {
        OutlinedIconButton(
            onClick = onClick,
            modifier = semanticsModifier,
            enabled = enabled,
            content = content,
        )
    }
}

/**
 * Toggles the leading minus sign of a coordinate string while leaving counter references
 * and non-numeric strings untouched.
 */
internal fun toggleCoordinateSign(raw: String): String {
    if (raw.isCounterReference()) return raw

    val isNegative = raw.startsWith('-')
    val digits = if (isNegative) raw.substring(1) else raw
    if (!digits.all(Char::isDigit)) return raw

    return if (isNegative) digits else "-$digits"
}

/** Returns true when this string is a `{counter}` reference rather than a numeric coordinate. */
internal fun String.isCounterReference(): Boolean =
    length > 2 && first() == '{' && last() == '}'

/**
 * Accepts only digits, preceded by a minus sign if [allowNegative]. A counter reference can't be edited, any input on
 * it replaces it with the typed digits, or clears it if the reference itself was modified.
 */
private class CoordinateInputTransformation(private val allowNegative: Boolean) : InputTransformation {

    override val keyboardOptions: KeyboardOptions =
        KeyboardOptions(keyboardType = KeyboardType.Number)

    override fun TextFieldBuffer.transformInput() {
        val original = originalText.toString()
        val text = asCharSequence().toString()

        val typed =
            if (!original.isCounterReference()) text
            else if (text.contains(original)) text.replaceFirst(original, "")
            else ""

        if (!typed.isValidCoordinate()) revertAllChanges()
        else if (typed != text) replace(0, length, typed)
    }

    private fun String.isValidCoordinate(): Boolean {
        val digits = if (allowNegative) removePrefix("-") else this
        return digits.all(Char::isDigit)
    }
}

/** Enough digits for any screen size, and keeps the value in an Int. */
private const val COORDINATE_MAX_LENGTH = 5
private val COMPACT_LAYOUT_BREAKPOINT = 240.dp
private val COMPACT_ICON_BUTTON_WIDTH = 40.dp

@ComponentPreviews
@Composable
private fun CoordinateFieldPreview() {
    KlickrTheme(dynamicColor = false) {
        Surface {
            Column(
                modifier = Modifier.padding(KlickrTheme.spacing.l),
                verticalArrangement = Arrangement.spacedBy(KlickrTheme.spacing.m),
            ) {
                CoordinateField(value = "540", label = "X", onValueChanged = {}, onCounterClicked = {})
                CoordinateField(
                    value = "-25",
                    label = "Y",
                    onValueChanged = {},
                    onCounterClicked = {},
                    allowNegative = true,
                )
                CoordinateField(
                    value = "-25",
                    label = "Y",
                    onValueChanged = {},
                    onCounterClicked = {},
                    modifier = Modifier.width(168.dp),
                    allowNegative = true,
                )
                CoordinateField(value = "{offset}", label = "X", onValueChanged = {}, onCounterClicked = {})
            }
        }
    }
}
