package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.binderLabelColor
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.BinderLabelLogic
import io.github.frxdwashere.knowly.core.model.BinderLabel
import java.util.UUID

/**
 * Binder Labels manager (web `/labels`): colour-coded tabs stuck
 * on decks/courses/modules/papers. Pure over loaded data; the
 * shell owns persistence (`state:labels` blob, delete peels every
 * carrier in the repository). The shared chips/picker/filter live
 * in core:designsystem (BinderLabelUi) so every carrier surface
 * behaves the same. Colour is never the only signal — every chip
 * carries the label name as text.
 */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabelsScreen(
    labels: List<BinderLabel>,
    /** Stuck-on counts by label id (decks + courses + modules). */
    counts: Map<String, Int>,
    readOnly: Boolean,
    onBack: () -> Unit,
    onSaveLabels: (List<BinderLabel>) -> Unit,
    onDeleteLabel: (String) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    var draft by remember { mutableStateOf<BinderLabel?>(null) }
    var confirmDelete by remember { mutableStateOf<BinderLabel?>(null) }

    ScreenScaffold(
        title = stringResource(R.string.labels_title),
        eyebrow = stringResource(R.string.labels_eyebrow),
        description = stringResource(R.string.labels_desc),
        backLabel = stringResource(R.string.hub_back),
        onBack = onBack,
        headerActions = {
            if (!readOnly) {
                KnowlyPrimaryButton(
                    text = stringResource(R.string.labels_new),
                    onClick = {
                        draft = BinderLabel(id = "", name = "")
                    },
                    fillWidth = false,
                    modifier = Modifier.testTag("labels-new"),
                )
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            if (readOnly) {
                Text(
                    text = stringResource(R.string.hub_demo_readonly),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
                Spacer(Modifier.height(KnowlySpacing.Md))
            }
            if (labels.isEmpty()) {
                EmptyStateCard(
                    title = stringResource(R.string.labels_empty_title),
                    body = stringResource(R.string.labels_empty_body),
                    actionText = if (readOnly) {
                        null
                    } else {
                        stringResource(R.string.labels_create)
                    },
                    onAction = if (readOnly) {
                        null
                    } else {
                        { draft = BinderLabel(id = "", name = "") }
                    },
                    icon = KnowlyIcons.Tag,
                )
            } else {
                LazyColumn(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Md),
                    modifier = Modifier.fillMaxSize().testTag("labels-list"),
                ) {
                    items(labels, key = { it.id }) { label ->
                        val count = counts[label.id] ?: 0
                        KnowlyCard(
                            variant = KnowlyCardVariant.Flat,
                            modifier = Modifier.testTag("label-${label.id}"),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(
                                            RoundedCornerShape(
                                                KnowlyRadius.Md,
                                            ),
                                        )
                                        .background(
                                            binderLabelColor(label.color)
                                                .copy(alpha = 0.12f),
                                        )
                                        .clearAndSetSemantics { },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label.emoji
                                            ?.takeIf { it.isNotBlank() }
                                            ?: "🏷️",
                                        style = MaterialTheme
                                            .typography.titleMedium,
                                    )
                                }
                                Spacer(Modifier.width(KnowlySpacing.Md))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = label.name,
                                        style = MaterialTheme
                                            .typography.titleMedium,
                                        color = palette.foreground,
                                        modifier = Modifier.semantics {
                                            heading()
                                        },
                                    )
                                    Text(
                                        text = pluralStringResource(
                                            R.plurals.labels_stuck_on,
                                            count,
                                            count,
                                        ),
                                        style = MaterialTheme
                                            .typography.bodyMedium,
                                        color = palette.mutedForeground,
                                    )
                                }
                            }
                            if (!readOnly) {
                                Spacer(Modifier.height(KnowlySpacing.Sm))
                                FlowRow(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(
                                            KnowlySpacing.Xs,
                                        ),
                                    verticalArrangement =
                                        Arrangement.spacedBy(
                                            KnowlySpacing.Xs,
                                        ),
                                ) {
                                    KnowlyChip(
                                        text = stringResource(
                                            R.string.labels_edit_named,
                                            label.name,
                                        ),
                                        icon = KnowlyIcons.Pencil,
                                        onClick = { draft = label },
                                        modifier = Modifier.testTag(
                                            "labels-edit-${label.id}",
                                        ),
                                    )
                                    KnowlyChip(
                                        text = stringResource(
                                            R.string.labels_remove_named,
                                            label.name,
                                        ),
                                        icon = KnowlyIcons.Trash,
                                        onClick = {
                                            confirmDelete = label
                                        },
                                        modifier = Modifier.testTag(
                                            "labels-remove-${label.id}",
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    item(key = "labels-remove-note") {
                        Text(
                            text = stringResource(
                                R.string.labels_remove_note,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.mutedForeground,
                        )
                    }
                }
            }
        }
    }

    draft?.let { initial ->
        LabelEditorDialog(
            initial = initial,
            onDismiss = { draft = null },
            onSave = { saved ->
                val withId = if (saved.id.isEmpty()) {
                    saved.copy(id = UUID.randomUUID().toString())
                } else {
                    saved
                }
                onSaveLabels(BinderLabelLogic.upsert(labels, withId))
                draft = null
            },
        )
    }
    confirmDelete?.let { label ->
        KnowlyDialog(
            title = stringResource(R.string.labels_remove_title),
            confirmText = stringResource(R.string.labels_remove),
            dismissText = stringResource(R.string.labels_keep),
            destructive = true,
            onConfirm = {
                onDeleteLabel(label.id)
                confirmDelete = null
            },
            onDismiss = { confirmDelete = null },
        ) {
            Text(
                text = stringResource(
                    R.string.labels_remove_body, label.name,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.foreground,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelEditorDialog(
    initial: BinderLabel,
    onDismiss: () -> Unit,
    onSave: (BinderLabel) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var emoji by remember(initial.id) {
        mutableStateOf(initial.emoji.orEmpty())
    }
    var color by remember(initial.id) {
        mutableStateOf(BinderLabelLogic.normalizeColor(initial.color))
    }
    var error by remember { mutableStateOf<String?>(null) }
    val errName = stringResource(R.string.labels_err_name)

    KnowlyDialog(
        title = stringResource(
            if (initial.id.isEmpty()) R.string.labels_new
            else R.string.labels_edit,
        ),
        confirmText = stringResource(
            if (initial.id.isEmpty()) R.string.labels_create
            else R.string.labels_save_changes,
        ),
        dismissText = stringResource(R.string.hub_cancel),
        onConfirm = {
            if (name.isBlank()) {
                error = errName
            } else {
                onSave(
                    initial.copy(
                        name = name.trim(),
                        color = color,
                        emoji = emoji.trim().takeIf { it.isNotEmpty() },
                    ),
                )
            }
        },
        onDismiss = onDismiss,
    ) {
        Column(
            // Bounded like the timetable editor: the dialog measures
            // content with unbounded height.
            Modifier.heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            Text(
                text = stringResource(R.string.labels_editor_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.mutedForeground,
            )
            KnowlyTextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.labels_name),
                placeholder = stringResource(R.string.labels_name_hint),
                fieldTestTag = "labels-name-field",
            )
            KnowlyTextField(
                value = emoji,
                onValueChange = { next ->
                    // Web caps the icon at 2 chars; cap by code
                    // points so a surrogate-pair emoji never splits.
                    emoji = if (
                        next.codePointCount(0, next.length) <= 2
                    ) {
                        next
                    } else {
                        next.substring(
                            0,
                            next.offsetByCodePoints(0, 2),
                        )
                    }
                },
                label = stringResource(R.string.labels_icon),
                placeholder = "🏷️",
                fieldTestTag = "labels-emoji-field",
            )
            Text(
                text = stringResource(R.string.labels_colour),
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
            )
            FlowRow(
                horizontalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                BinderLabelLogic.COLORS.forEach { token ->
                    KnowlyChip(
                        text = stringResource(
                            when (token) {
                                "green" -> R.string.labels_colour_green
                                "amber" -> R.string.labels_colour_amber
                                "rose" -> R.string.labels_colour_rose
                                "violet" -> R.string.labels_colour_violet
                                "cyan" -> R.string.labels_colour_cyan
                                else -> R.string.labels_colour_blue
                            },
                        ),
                        swatchColor = binderLabelColor(token),
                        selected = color == token,
                        onClick = { color = token },
                        modifier = Modifier.testTag("labels-colour-$token"),
                    )
                }
            }
            Text(
                text = stringResource(R.string.labels_preview),
                style = MaterialTheme.typography.labelMedium,
                color = palette.mutedForeground,
            )
            KnowlyChip(
                text = listOf(emoji.trim(), name.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
                    .ifEmpty { stringResource(R.string.labels_preview) },
                swatchColor = binderLabelColor(color),
            )
        }
        // Outside the bounded scroll column, beside the actions —
        // the timetable editor's lesson (CI 51361037546).
        error?.let { message ->
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.destructive,
                modifier = Modifier
                    .testTag("labels-error")
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
