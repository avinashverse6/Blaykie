package org.blaykie.nativeapp

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal object Space {
    val small = 8.dp
    val medium = 16.dp
    val large = 24.dp
    val extraLarge = 32.dp
}
internal object Spacing {
    val xSmall = 4.dp
    val small = 8.dp
    val mediumSmall = 12.dp
    val medium = 16.dp
    val mediumLarge = 20.dp
    val large = 24.dp
    val extraLarge = 32.dp
    val xxLarge = 40.dp
}
internal val MinimumTouchTarget = 48.dp
internal object AppShapes {
    val small = visualShapes.small
    val medium = visualShapes.medium
    val large = visualShapes.large
}

@Composable
internal fun AppPrimaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.pressFeedback().heightIn(min = 48.dp), shape = CircleShape, content = content)
}

@Composable
internal fun AppSecondaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.pressFeedback().heightIn(min = 48.dp), shape = CircleShape, content = content)
}

@Composable
internal fun AppTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier.pressFeedback().heightIn(min = 48.dp), shape = CircleShape, content = content)
}

@Composable
internal fun AppCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = modifier, shape = AppShapes.medium, elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, cardBorder()),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), content = content)
}

@Composable
internal fun AppTextField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(value = value, onValueChange = onValueChange, label = { Text(label) },
        modifier = modifier.heightIn(min = 56.dp), shape = AppShapes.small, singleLine = true)
}

/**
 * Shared form-field chrome: surface container, 1dp outline border, primary focus ring,
 * onSurface text and onSurfaceVariant labels/placeholders. Disabled controls keep the
 * default greyed-out colors.
 */
@Composable
internal fun formFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedTextColor = MaterialTheme.colorScheme.onSurface,
    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
    focusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

/**
 * Zotero-like line field: one 1dp underline (2dp primary when focused, error colour and
 * message on error, greyed when disabled). No box and no fixed height — the field keeps a
 * 48dp minimum touch target and grows with the text size instead of clipping.
 *
 * Two layouts: [labelAbove] keeps the static label on top (long fields such as Title,
 * Abstract, Extra and Paste); the default is the Zotero row — grey label on the left about
 * 35% of the width, 14sp value on the right, hairline under the row.
 */
@Composable
internal fun LineTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    isError: Boolean = false,
    supportingText: String? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = true,
    minLines: Int = 1,
    labelAbove: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val lineColor by animateColorAsState(
        targetValue = when {
            !enabled -> colors.outline.copy(alpha = 0.38f)
            isError -> colors.error
            focused -> colors.primary
            else -> colors.outline
        },
        label = "LineFieldIndicator",
    )
    val lineThickness by animateDpAsState(if (focused) 2.dp else 1.dp, label = "LineFieldThickness")
    val labelColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        isError -> colors.error
        focused -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val valueColor = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
    val field: @Composable (Modifier) -> Unit = { fieldModifier ->
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier,
            enabled = enabled,
            readOnly = readOnly,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = valueColor),
            cursorBrush = SolidColor(if (isError) colors.error else colors.primary),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = interactionSource,
            singleLine = singleLine,
            minLines = minLines,
            decorationBox = { innerTextField ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { innerTextField() }
                    trailingIcon?.invoke()
                }
            },
        )
    }
    Column(modifier = modifier.heightIn(min = 48.dp)) {
        if (labelAbove) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = labelColor)
            field(Modifier.fillMaxWidth().padding(top = 8.dp))
            Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(lineThickness).background(lineColor))
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top) {
                Text(label, Modifier.fillMaxWidth(0.35f).padding(end = 8.dp, top = if (singleLine) 0.dp else 2.dp),
                    style = MaterialTheme.typography.bodyMedium, color = labelColor,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.weight(1f)) { field(Modifier.fillMaxWidth()) }
            }
            Box(Modifier.fillMaxWidth().height(lineThickness).background(lineColor))
        }
        if (supportingText != null) {
            Text(
                supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) colors.error else colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
internal fun selectedOptionModifier(selected: Boolean): Modifier = Modifier.background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, AppShapes.small)

/**
 * Search input as a light pill: rounded container with a search icon, no border, 14sp text,
 * and only heightIn(min = 44.dp) so the placeholder never clips at large text sizes.
 */
@Composable
internal fun SearchPillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    searchLabel: String = "Search",
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        shape = CircleShape,
        color = colors.surfaceVariant,
        modifier = modifier.fillMaxWidth().heightIn(min = 44.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (onSearch != null) {
                IconButton(onClick = onSearch, modifier = Modifier.size(44.dp)) {
                    Icon(painterResource(R.drawable.ic_search), searchLabel, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
            } else {
                Icon(painterResource(R.drawable.ic_search), null, Modifier.padding(start = 14.dp).size(20.dp),
                    tint = colors.onSurfaceVariant)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                    .then(if (onFocusChanged != null) Modifier.onFocusChanged { onFocusChanged(it.isFocused) } else Modifier),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                interactionSource = interactionSource,
                singleLine = true,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                decorationBox = { innerTextField ->
                    Box {
                        if (value.isEmpty()) {
                            Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        innerTextField()
                    }
                },
            )
            if (onClear != null && value.isNotEmpty()) {
                IconButton(onClick = onClear, modifier = Modifier.size(44.dp)) {
                    Icon(painterResource(R.drawable.ic_close), "Clear search", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun AppEmptyState(message: String, modifier: Modifier = Modifier) {
    Text(message, modifier = modifier.appearMotion(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun AppErrorState(message: String, modifier: Modifier = Modifier) {
    Text(message, modifier = modifier, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}
