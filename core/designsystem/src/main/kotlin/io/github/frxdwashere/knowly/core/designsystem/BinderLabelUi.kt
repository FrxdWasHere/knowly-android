package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.domain.BinderLabelLogic
import io.github.frxdwashere.knowly.core.model.BinderLabel

/**
 * Shared binder-label UI (web `LabelChips` / `LabelPickerDialog` /
 * label filter row): one implementation for decks, courses, modules
 * and past papers, so every surface sticks, shows and filters
 * labels the same way. Colour is never the only signal — every chip
 * carries the label name as text.
 */

/** Web label dot colours (`LABEL_STYLES` in src/lib/labels.ts). */
fun binderLabelColor(color: String): Color = when (color) {
    "green" -> Color(0xFF10B981)
    "amber" -> Color(0xFFF59E0B)
    "rose" -> Color(0xFFF43F5E)
    "violet" -> Color(0xFF8B5CF6)
    "cyan" -> Color(0xFF06B6D4)
    else -> Color(0xFF3B82F6)
}

fun binderLabelDisplayText(label: BinderLabel): String =
    label.emoji?.takeIf { it.isNotBlank() }
        ?.let { "$it ${label.name}" } ?: label.name

/** Web `LabelChips`: unknown ids render nothing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabelChipsRow(
    labels: List<BinderLabel>,
    labelIds: List<String>,
    modifier: Modifier = Modifier,
) {
    val stuck = labelIds.mapNotNull {
        BinderLabelLogic.labelById(labels, it)
    }
    if (stuck.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        modifier = modifier,
    ) {
        stuck.forEach { label ->
            KnowlyChip(
                text = binderLabelDisplayText(label),
                swatchColor = binderLabelColor(label.color),
            )
        }
    }
}

/**
 * Web label filter: "All labels" plus one chip per label; [filter]
 * is "all" or a label id. Renders nothing when there are no labels
 * to filter by. Test tags: `<prefix>-row`, `<prefix>-all`,
 * `<prefix>-<labelId>`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabelFilterRow(
    labels: List<BinderLabel>,
    filter: String,
    onFilter: (String) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "labels-filter",
) {
    if (labels.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        modifier = modifier.testTag("$testTagPrefix-row"),
    ) {
        KnowlyChip(
            text = stringResource(R.string.labels_filter_all),
            icon = KnowlyIcons.Tag,
            selected = filter == "all",
            onClick = { onFilter("all") },
            modifier = Modifier.testTag("$testTagPrefix-all"),
        )
        labels.forEach { label ->
            KnowlyChip(
                text = binderLabelDisplayText(label),
                swatchColor = binderLabelColor(label.color),
                selected = filter == label.id,
                onClick = { onFilter(label.id) },
                modifier = Modifier.testTag("$testTagPrefix-${label.id}"),
            )
        }
    }
}

/**
 * Web `LabelPickerDialog`: tick labels on/off (applies at once),
 * jump to the manager to create new ones. Done/Cancel both close
 * (toggles already applied); Manage labels is the extra action,
 * so back/X never navigates anywhere. [description] names the
 * carrier ("…on this course…") in the caller's words.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabelPickerDialog(
    labels: List<BinderLabel>,
    labelIds: List<String>,
    description: String,
    onChange: (List<String>) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyDialog(
        title = stringResource(R.string.labels_picker_title),
        confirmText = stringResource(R.string.labels_done),
        dismissText = stringResource(R.string.labels_cancel),
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        extraText = stringResource(R.string.labels_manage),
        onExtra = onManage,
    ) {
        Column(
            Modifier.heightIn(max = 480.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.mutedForeground,
            )
            if (labels.isEmpty()) {
                Text(
                    text = stringResource(R.string.labels_picker_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = palette.mutedForeground,
                    modifier = Modifier.testTag("labels-picker-empty"),
                )
            } else {
                labels.forEach { label ->
                    val on = label.id in labelIds
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        KnowlyChip(
                            text = binderLabelDisplayText(label),
                            swatchColor = binderLabelColor(label.color),
                            selected = on,
                            onClick = {
                                onChange(
                                    BinderLabelLogic.toggle(
                                        labelIds, label.id,
                                    ),
                                )
                            },
                            modifier = Modifier.testTag(
                                "labels-pick-${label.id}",
                            ),
                        )
                        if (!on) {
                            Spacer(Modifier.width(KnowlySpacing.Sm))
                            Text(
                                text = stringResource(
                                    R.string.labels_tap_to_stick,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.mutedForeground,
                            )
                        }
                    }
                }
            }
        }
    }
}
