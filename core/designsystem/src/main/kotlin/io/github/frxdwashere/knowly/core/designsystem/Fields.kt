package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ripple
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/**
 * Knowly text field (web anatomy, not M3 OutlinedTextField): static
 * label above (14 semibold), 10dp radius, 1dp input boundary on the
 * surface, focus = coral border + 4dp coral/15 halo, 16sp text,
 * supporting/error text below with a status icon. Error is never
 * colour-only: border, icon, and message all carry it.
 */
@Suppress("DEPRECATION") // value/onValueChange API matches feature call sites
@Composable
fun KnowlyTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    errorText: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    /**
     * Caps the field's height; longer text scrolls inside the field
     * instead of expanding it (and the page) without bound. Set equal
     * to [minLines] for a fixed-height box, e.g. a JSON paste field.
     */
    maxLines: Int = Int.MAX_VALUE,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    trailingContentDescription: String? = null,
    onTrailingClick: (() -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    /**
     * Test tag for the editable node itself. [modifier] lands on the
     * outer label/field/supporting column, which has no RequestFocus
     * or SetText action, so QA text input must target this instead.
     */
    fieldTestTag: String? = null,
) {
    val palette = LocalKnowlyPalette.current
    var focused by remember { mutableStateOf(false) }
    val isError = errorText != null
    val borderColor = when {
        isError -> palette.destructive
        focused -> palette.primary
        else -> palette.input
    }
    val halo = when {
        isError -> palette.destructive.copy(alpha = 0.15f)
        focused -> palette.primary.copy(alpha = 0.15f)
        else -> Color.Transparent
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = palette.foreground,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .knowlyDisabledAlpha(enabled)
                .drawBehind {
                    if (halo != Color.Transparent) {
                        drawRoundRect(
                            color = halo,
                            cornerRadius = CornerRadius(KnowlyRadius.Field.toPx() + 4.dp.toPx()),
                            style = Stroke(width = 8.dp.toPx()),
                        )
                    }
                }
                .clip(RoundedCornerShape(KnowlyRadius.Field))
                .background(palette.surface)
                .border(
                    KnowlyBorder.Hairline,
                    borderColor,
                    RoundedCornerShape(KnowlyRadius.Field),
                )
                .padding(
                    horizontal = KnowlySpacing.Md,
                    // A clickable trailing icon is a full 48dp target;
                    // in a single-line field the row's vertical padding
                    // shrinks around it so the field stays 52dp tall
                    // (and does not jump when the clear icon appears).
                    vertical = if (
                        singleLine &&
                        trailingIcon != null &&
                        onTrailingClick != null &&
                        trailingContentDescription != null
                    ) {
                        2.dp
                    } else {
                        14.dp
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                KnowlyIcon(
                    icon = leadingIcon,
                    size = KnowlyIconSize.Small,
                    tint = palette.mutedForeground,
                )
                Spacer(Modifier.width(KnowlySpacing.Xs))
            }
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty() && placeholder != null) {
                    Text(
                        text = placeholder,
                        style = KnowlyTextStyles.Stem,
                        color = palette.mutedForeground,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (fieldTestTag != null) {
                                Modifier.testTag(fieldTestTag)
                            } else {
                                Modifier
                            },
                        )
                        .onFocusChanged { focused = it.isFocused },
                    enabled = enabled,
                    readOnly = readOnly,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = if (singleLine) 1 else maxLines,
                    textStyle = KnowlyTextStyles.Stem.copy(color = palette.foreground),
                    cursorBrush = SolidColor(palette.primary),
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    visualTransformation = visualTransformation,
                )
            }
            if (trailingIcon != null) {
                Spacer(Modifier.width(KnowlySpacing.Xs))
                if (onTrailingClick != null && trailingContentDescription != null) {
                    Box(
                        modifier = Modifier
                            // 48dp minimum target (KnowlyMinTarget);
                            // the 16dp glyph alone was a 24dp target.
                            .size(KnowlyMinTarget)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(color = palette.primary),
                                enabled = enabled,
                                role = Role.Button,
                                onClick = onTrailingClick,
                            )
                            .semantics { contentDescription = trailingContentDescription },
                        contentAlignment = Alignment.Center,
                    ) {
                        KnowlyIcon(
                            icon = trailingIcon,
                            size = KnowlyIconSize.Small,
                            tint = palette.mutedForeground,
                        )
                    }
                } else {
                    KnowlyIcon(
                        icon = trailingIcon,
                        size = KnowlyIconSize.Small,
                        tint = palette.mutedForeground,
                    )
                }
            }
        }
        val message = errorText ?: supportingText
        if (message != null) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isError) {
                    KnowlyIcon(
                        icon = KnowlyIcons.CircleX,
                        size = KnowlyIconSize.Inline,
                        tint = palette.destructive,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = message,
                    style = KnowlyTextStyles.Meta,
                    color = if (isError) palette.destructive else palette.mutedForeground,
                )
            }
        }
    }
}

/** Search field: Knowly field with search icon and clear affordance. */
@Composable
fun KnowlySearchField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    clearContentDescription: String? = null,
    enabled: Boolean = true,
) {
    KnowlyTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        modifier = modifier,
        placeholder = placeholder,
        enabled = enabled,
        leadingIcon = KnowlyIcons.Search,
        trailingIcon = if (value.isNotEmpty()) KnowlyIcons.X else null,
        trailingContentDescription = clearContentDescription,
        onTrailingClick = if (value.isNotEmpty() && clearContentDescription != null) {
            { onValueChange("") }
        } else {
            null
        },
    )
}
