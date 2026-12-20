package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Minimum interactive target everywhere (ruling: 48dp, superseding web 44px). */
val KnowlyMinTarget = 48.dp

/**
 * Bound Edition card: 18dp corners, calm sheet. Light theme keeps the 1dp
 * hairline; dark theme drops the border entirely (Wave 4 H8 dark border
 * rule) because the surface already equals the background — a hairline
 * would draw exactly the "box" the rule forbids. Keyboard/switch focus on
 * a clickable card is shown with a 2dp primary outline in both themes.
 */
@Composable
fun KnowlyCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
    content: @Composable () -> Unit,
) {
    val dark = LocalKnowlyDarkTheme.current
    var focused by remember { mutableStateOf(false) }
    var cardModifier = modifier.fillMaxWidth()
    if (onClick != null) {
        cardModifier = cardModifier
            .heightIn(min = KnowlyMinTarget)
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, onClick = onClick)
    }
    if (contentDescription != null) {
        cardModifier = cardModifier.semantics(mergeDescendants = true) {
            this.contentDescription = contentDescription
        }
    }
    val border = when {
        focused -> BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        dark -> null
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    Surface(
        modifier = cardModifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = border,
    ) {
        Column(modifier = Modifier.padding(20.dp)) { content() }
    }
}

/** Primary action: full pill, 52dp tall. One per screen where possible. */
@Composable
fun KnowlyPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        enabled = enabled,
        shape = RoundedCornerShape(percent = 50),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Secondary action: 12dp corners, outlined, at least 48dp tall. */
@Composable
fun KnowlySecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = KnowlyMinTarget),
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        border = BorderStroke(
            1.dp,
            if (enabled) {
                MaterialTheme.colorScheme.outline
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun KnowlySectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

/**
 * Progress with an explicit track colour. The dark scheme's container
 * roles all equal the background (no grey boxes), so the default M3 track
 * would be invisible in dark; the warm outline-variant track stays
 * visible without becoming a content box.
 */
@Composable
fun KnowlyProgressIndicator(
    progress: () -> Float,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val dark = LocalKnowlyDarkTheme.current
    LinearProgressIndicator(
        progress = progress,
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        color = MaterialTheme.colorScheme.primary,
        trackColor = if (dark) {
            MaterialTheme.colorScheme.outlineVariant
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
    )
}

/**
 * Confirmation dialog with Paper & Ink colours (never M3 grey/purple
 * defaults) and focus moved to the title when it opens, so TalkBack and
 * keyboard users start at the question being asked (Wave 4 H12).
 */
@Composable
fun KnowlyConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
) {
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { titleFocus.requestFocus() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .focusRequester(titleFocus)
                    .semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
            )
        },
        text = {
            Text(text = body, style = MaterialTheme.typography.bodyMedium)
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = confirmEnabled,
                modifier = Modifier.heightIn(min = KnowlyMinTarget),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(text = confirmText, style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = KnowlyMinTarget),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Text(text = dismissText, style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

/**
 * One merged, tappable deck row. [meta] is a phrase (e.g. "20 questions"),
 * never a bare number, so TalkBack announces it as a sentence fragment.
 * [actionLabel] names what tapping does ("Open deck", "Start review") so
 * the same row never silently changes meaning between screens (M15).
 */
@Composable
fun KnowlyDeckRow(
    title: String,
    subtitle: String,
    meta: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
) {
    val description = listOfNotNull(
        actionLabel?.takeIf { it.isNotBlank() },
        title,
        subtitle.takeIf { it.isNotBlank() },
        meta,
    ).joinToString(". ")
    KnowlyCard(
        modifier = modifier,
        onClick = onClick,
        contentDescription = description,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            // Decorative affordance only; the row itself carries the action.
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .scale(
                        scaleX = if (
                            LocalLayoutDirection.current == LayoutDirection.Rtl
                        ) {
                            -1f
                        } else {
                            1f
                        },
                        scaleY = 1f,
                    )
                    .clearAndSetSemantics { },
            )
        }
    }
}

/**
 * Selectable option row. Selection is never colour-only: a filled/empty
 * marker glyph, a heavier outline, semibold text, and the semantics state
 * all carry it. Checkbox rows expose `toggleableState` (announced as
 * checked/not checked, M15); radio rows expose `selected` inside a
 * `selectableGroup()` supplied by the caller. Focus gets a primary
 * outline so keyboard/switch users can see where they are.
 */
@Composable
fun KnowlyOptionRow(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    checkbox: Boolean = false,
    stateDescription: String? = null,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = KnowlyMinTarget)
            .onFocusChanged { focused = it.isFocused }
            .semantics(mergeDescendants = true) {
                if (checkbox) {
                    toggleableState = if (selected) {
                        ToggleableState.On
                    } else {
                        ToggleableState.Off
                    }
                } else {
                    this.selected = selected
                }
                role = if (checkbox) Role.Checkbox else Role.RadioButton
                if (stateDescription != null) {
                    this.stateDescription = stateDescription
                }
            }
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = if (enabled) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        border = BorderStroke(
            width = if (selected || focused) 2.dp else 1.dp,
            color = when {
                focused -> MaterialTheme.colorScheme.primary
                selected -> MaterialTheme.colorScheme.primary
                enabled -> MaterialTheme.colorScheme.outline
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when {
                    checkbox && selected -> "☑"
                    checkbox -> "☐"
                    selected -> "●"
                    else -> "○"
                },
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.clearAndSetSemantics { },
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

/** Non-interactive information row. Deliberately not a button. */
@Composable
fun KnowlyInfoRow(title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall)
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
