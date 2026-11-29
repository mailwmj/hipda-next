package net.jejer.hipda.ui.designsystem

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun HiFilledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: (@Composable () -> Unit)? = null,
    errorText: String? = null,
    inModal: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    fieldModifier: Modifier = Modifier,
) {
    val field: @Composable (Modifier) -> Unit = { inputModifier ->
        TextField(
            value, onValueChange, inputModifier.hiFilledFieldSemantics(label, errorText), enabled = enabled,
            readOnly = readOnly, placeholder = placeholder, leadingIcon = leadingIcon,
            trailingIcon = trailingIcon, isError = errorText != null, supportingText = errorText?.let { { HiFilledFieldError(it) } },
            visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
            shape = HiShapeTokens.Medium, colors = filledFieldColors(inModal),
        )
    }
    if (label == null) {
        field(modifier.then(fieldModifier))
    } else {
        Column(modifier) {
            Text(
                label, Modifier.padding(start = 4.dp, bottom = 4.dp).clearAndSetSemantics {},
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            field(Modifier.fillMaxWidth().then(fieldModifier))
        }
    }
}

@Composable
internal fun HiFilledTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: (@Composable () -> Unit)? = null,
    maxLines: Int = Int.MAX_VALUE,
    interactionSource: MutableInteractionSource? = null,
) {
    TextField(
        value, onValueChange, modifier.defaultMinSize(minHeight = 48.dp), placeholder = placeholder,
        maxLines = maxLines, interactionSource = interactionSource, shape = HiShapeTokens.Medium,
        colors = filledFieldColors(inModal = false),
    )
}

@Composable
internal fun HiFilledTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    textStyle: TextStyle,
    placeholder: @Composable () -> Unit,
    errorText: String?,
    inModal: Boolean,
    keyboardOptions: KeyboardOptions,
    lineLimits: TextFieldLineLimits,
    interactionSource: MutableInteractionSource,
) {
    TextField(
        state = state, modifier = modifier.hiFilledFieldSemantics(null, errorText), textStyle = textStyle,
        placeholder = placeholder, isError = errorText != null, supportingText = errorText?.let { { HiFilledFieldError(it) } },
        keyboardOptions = keyboardOptions, lineLimits = lineLimits, interactionSource = interactionSource,
        shape = HiShapeTokens.Medium, colors = filledFieldColors(inModal),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    )
}

private fun Modifier.hiFilledFieldSemantics(label: String?, errorText: String?): Modifier =
    defaultMinSize(minHeight = 48.dp).semantics {
        if (label != null) text = AnnotatedString(label)
        if (errorText != null) error(errorText)
    }

@Composable
internal fun HiFilledFieldError(message: String, modifier: Modifier = Modifier) {
    Text(
        message, modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
    )
}

internal fun ColorScheme.hiFilledFieldColor(inModal: Boolean, isError: Boolean = false): Color = when {
    isError -> errorContainer.copy(alpha = 0.35f)
    inModal -> surfaceContainerHigh
    else -> surfaceContainerLow
}

@Composable
private fun filledFieldColors(inModal: Boolean): TextFieldColors {
    val cs = MaterialTheme.colorScheme
    val container = cs.hiFilledFieldColor(inModal)
    return TextFieldDefaults.colors(
        focusedContainerColor = container,
        unfocusedContainerColor = container,
        disabledContainerColor = container,
        errorContainerColor = cs.hiFilledFieldColor(inModal, isError = true),
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
        errorIndicatorColor = Color.Transparent,
    )
}
