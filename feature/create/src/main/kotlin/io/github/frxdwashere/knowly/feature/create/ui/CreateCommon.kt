package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconTile
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlySwitch
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.feature.create.DraftIssue
import io.github.frxdwashere.knowly.feature.create.DraftIssueCode
import io.github.frxdwashere.knowly.feature.create.IssueLocator
import io.github.frxdwashere.knowly.feature.create.IssueSeverity
import io.github.frxdwashere.knowly.feature.create.LocatorKind
import io.github.frxdwashere.knowly.feature.create.R

/**
 * Bound Edition page scaffold shared by every Create surface
 * (spacious redesign, Fred 2026-12-23): an adaptive gutter and a
 * centred form column capped at [CREATE_COLUMN_MAX], so editors
 * stay one calm measure on tablets/foldables instead of stretching
 * fields edge to edge. Sections breathe at [KnowlySpacing.Xl].
 */
internal val CREATE_COLUMN_MAX = 720.dp

@Composable
internal fun CreatePage(
    title: String,
    description: String? = null,
    eyebrow: String? = null,
    onBack: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gutter = KnowlySpacing.gutterForWidth(maxWidth)
        val columnWidth = minOf(maxWidth, CREATE_COLUMN_MAX + gutter * 2)
        val sidePadding = (maxWidth - columnWidth) / 2 + gutter
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = sidePadding),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xl),
        ) {
            item(key = "header", contentType = "header") {
                Spacer(Modifier.height(KnowlySpacing.Xl))
                if (onBack != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        KnowlyIconButton(
                            icon = KnowlyIcons.ChevronLeft,
                            contentDescription = stringResource(R.string.cr_back),
                            onClick = onBack,
                        )
                    }
                    Spacer(Modifier.height(KnowlySpacing.Md))
                }
                KnowlyPageHeader(
                    title = title,
                    eyebrow = eyebrow,
                    description = description,
                )
            }
            content()
            item(key = "footer", contentType = "footer") {
                Spacer(Modifier.height(KnowlySpacing.Xxxl))
            }
        }
    }
}

/**
 * One form section. Standalone sections are de-carded — a section
 * header and fields directly on the paper, fields already carry
 * their own borders — so the only cards left are the repeated
 * units (questions, blocks, modules) that need delineating.
 * [KnowlyCardVariant.Flat] keeps the card for a repeated list row
 * (course-module editor).
 */
@Composable
internal fun SectionCard(
    title: String,
    variant: KnowlyCardVariant = KnowlyCardVariant.Sheet,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        KnowlySectionHeader(text = title)
        if (variant == KnowlyCardVariant.Flat) {
            KnowlyCard(
                variant = variant,
                contentPadding = PaddingValues(
                    KnowlySpacing.CardPaddingRoomy,
                ),
            ) {
                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Lg),
                ) {
                    content()
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
            ) {
                content()
            }
        }
    }
}

/**
 * Two fields side by side when there is room, stacked full width on
 * narrow columns / large font — half-width fields at 200% text
 * crushed labels and values (Subject + Grade, Emoji + Minutes…).
 */
@Composable
internal fun AdaptiveFieldRow(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        if (maxWidth < 440.dp || fontScale >= 1.3f) {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg)) {
                first()
                second()
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                Box(modifier = Modifier.weight(1f)) { first() }
                Box(modifier = Modifier.weight(1f)) { second() }
            }
        }
    }
}

/**
 * Airy single-choice type grid (Forge artifact kind): large
 * selectable tiles with icon + label, two across on phones, one
 * across at large font / narrow width. Radio semantics, selected
 * state is border + wash + check, never colour alone.
 */
@Composable
internal fun TypeChoiceGrid(
    options: List<Triple<String, String, ImageVector>>,
    selected: String,
    onSelect: (String) -> Unit,
    label: String? = null,
) {
    val palette = LocalKnowlyPalette.current
    val fontScale = LocalDensity.current.fontScale
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = palette.foreground,
                modifier = Modifier.semantics { heading() },
            )
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val columns = if (maxWidth < 340.dp || fontScale >= 1.4f) 1 else 2
            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                options.chunked(columns).forEach { rowOptions ->
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        rowOptions.forEach { (value, text, icon) ->
                            val isSelected = value == selected
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement =
                                    Arrangement.spacedBy(KnowlySpacing.Sm),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 64.dp)
                                    .clip(
                                        RoundedCornerShape(KnowlyRadius.Card),
                                    )
                                    .background(
                                        if (isSelected) {
                                            palette.containerFill(
                                                palette.primary,
                                                palette.primaryContainer,
                                            )
                                        } else {
                                            palette.surface
                                        },
                                    )
                                    .border(
                                        if (isSelected) {
                                            KnowlyBorder.Focus
                                        } else {
                                            KnowlyBorder.Hairline
                                        },
                                        if (isSelected) {
                                            palette.primary
                                        } else {
                                            palette.border
                                        },
                                        RoundedCornerShape(KnowlyRadius.Card),
                                    )
                                    .selectable(
                                        selected = isSelected,
                                        interactionSource = remember {
                                            MutableInteractionSource()
                                        },
                                        indication = ripple(
                                            color = palette.primary,
                                        ),
                                        role = Role.RadioButton,
                                        onClick = { onSelect(value) },
                                    )
                                    .padding(KnowlySpacing.Md),
                            ) {
                                KnowlyIconTile(icon = icon, size = 40.dp)
                                Text(
                                    text = text,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.foreground,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isSelected) {
                                    KnowlyIcon(
                                        icon = KnowlyIcons.Check,
                                        tint = palette.primary,
                                    )
                                }
                            }
                        }
                        repeat(columns - rowOptions.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    errorText: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    /** Height cap; longer text scrolls inside the field. */
    maxLines: Int = Int.MAX_VALUE,
    enabled: Boolean = true,
    /** Tag for the editable node; see KnowlyTextField.fieldTestTag. */
    fieldTestTag: String? = null,
) {
    KnowlyTextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        modifier = modifier,
        placeholder = placeholder,
        supportingText = supportingText,
        errorText = errorText,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        enabled = enabled,
        fieldTestTag = fieldTestTag,
    )
}

/** One-per-line list editor (objectives, highlights, linked ids). */
@Composable
internal fun LinesField(
    values: List<String>,
    onValuesChange: (List<String>) -> Unit,
    label: String,
    supportingText: String? = null,
) {
    Field(
        // Parent editors recompose on every keystroke anywhere in
        // the draft; don't re-join an unchanged list each time.
        value = remember(values) { values.joinToString("\n") },
        onValueChange = { text ->
            onValuesChange(
                if (text.isEmpty()) emptyList() else text.split("\n"),
            )
        },
        label = label,
        supportingText = supportingText,
        singleLine = false,
        minLines = 2,
    )
}

/** Comma-separated list editor (tags). */
@Composable
internal fun TagsField(
    values: List<String>,
    onValuesChange: (List<String>) -> Unit,
    label: String,
) {
    Field(
        value = remember(values) { values.joinToString(", ") },
        onValueChange = { text ->
            onValuesChange(
                text.split(",").map { it.trim() }.filter { it.isNotEmpty() },
            )
        },
        label = label,
        supportingText = stringResource(R.string.cr_tags_supporting),
    )
}

@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    supportingText: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = KnowlyMinTarget)
            .padding(vertical = KnowlySpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = LocalKnowlyPalette.current.foreground,
            )
            if (supportingText != null) {
                Text(
                    text = supportingText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
        }
        KnowlySwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            contentDescription = label,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChipRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    label: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = LocalKnowlyPalette.current.foreground,
                modifier = Modifier.semantics { heading() },
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            options.forEach { (value, text) ->
                KnowlyChip(
                    text = text,
                    selected = value == selected,
                    onClick = { onSelect(value) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MultiChipRow(
    options: List<Pair<String, String>>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    label: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = LocalKnowlyPalette.current.foreground,
                modifier = Modifier.semantics { heading() },
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            options.forEach { (value, text) ->
                KnowlyChip(
                    text = text,
                    selected = value in selected,
                    onClick = { onToggle(value) },
                )
            }
        }
    }
}

/**
 * Action buttons that wrap instead of squeezing. A plain Row measures
 * unweighted buttons against the remaining width, so at 200% text (or
 * long Filipino labels) the last button in a three-button row was
 * crushed to its minimum width with its label wrapped/clipped, while
 * the first buttons kept full width. FlowRow gives every button its
 * intrinsic width and wraps the overflow to the next line, matching
 * ChipRow; buttons keep the 48dp Small floor.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ButtonRow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        content()
    }
}

/** Up / down / delete controls for a reorderable editor row. */
@Composable
internal fun RowControls(
    label: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    deleteEnabled: Boolean = true,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = LocalKnowlyPalette.current.foreground,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        KnowlyIconButton(
            icon = KnowlyIcons.ChevronLeft,
            contentDescription = stringResource(R.string.cr_move_up, label),
            onClick = onMoveUp,
            enabled = canMoveUp,
        )
        KnowlyIconButton(
            icon = KnowlyIcons.ChevronRight,
            contentDescription = stringResource(R.string.cr_move_down, label),
            onClick = onMoveDown,
            enabled = canMoveDown,
        )
        KnowlyIconButton(
            icon = KnowlyIcons.Trash,
            contentDescription = stringResource(R.string.cr_delete_item, label),
            onClick = onDelete,
            enabled = deleteEnabled,
        )
    }
}

@Composable
internal fun AddButton(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector = KnowlyIcons.Plus,
) {
    KnowlyButton(
        text = text,
        onClick = onClick,
        variant = KnowlyButtonVariant.Secondary,
        size = KnowlyControlSize.Small,
        leadingIcon = icon,
    )
}

@Composable
internal fun StatusMessage(
    title: String,
    body: String? = null,
    status: KnowlyStatus = KnowlyStatus.Info,
) {
    KnowlyBanner(
        title = title,
        body = body,
        status = status,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Validation issues, errors first; never colour-only (icon + text). */
@Composable
internal fun IssueList(issues: List<DraftIssue>) {
    if (issues.isEmpty()) return
    val errors = issues.filter { it.severity == IssueSeverity.ERROR }
    val warnings = issues.filter { it.severity == IssueSeverity.WARNING }
    // stringResource is @Composable; resolve lines before joinToString.
    val errorLines = errors.map { issueLine(it) }
    val warningLines = warnings.map { issueLine(it) }
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        if (errors.isNotEmpty()) {
            KnowlyBanner(
                title = stringResource(R.string.cr_issues_errors, errors.size),
                body = errorLines.joinToString("\n"),
                status = KnowlyStatus.Destructive,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        if (warnings.isNotEmpty()) {
            KnowlyBanner(
                title = stringResource(R.string.cr_issues_warnings, warnings.size),
                body = warningLines.joinToString("\n"),
                status = KnowlyStatus.Warning,
            )
        }
    }
}

@Composable
internal fun issueLine(issue: DraftIssue): String {
    val message = issueMessage(issue)
    return "${locatorText(issue.path)}: $message"
}
/**
 * Localised rendering of a structured validation locator. A
 * parent locator prefixes its child ("Module 2 Lesson 1
 * Checkpoint 3"), except the kinds whose template already takes
 * the parent text as an argument (minimum / range / line value).
 */
@Composable
internal fun locatorText(locator: IssueLocator): String {
    val number = locator.number ?: 0
    val number2 = locator.number2 ?: 0
    val number3 = locator.number3 ?: 0
    val raw = locator.raw ?: ""
    val parentText = locator.parent?.let { locatorText(it) } ?: ""
    val own = when (locator.kind) {
        LocatorKind.TITLE ->
            stringResource(R.string.cr_loc_title)
        LocatorKind.QUESTIONS ->
            stringResource(R.string.cr_loc_questions)
        LocatorKind.QUESTION ->
            stringResource(R.string.cr_loc_question, number)
        LocatorKind.EXAM_QUESTION ->
            stringResource(R.string.cr_loc_exam_question, number)
        LocatorKind.CHECKPOINT ->
            stringResource(R.string.cr_loc_checkpoint, number)
        LocatorKind.EXAM_CHECKPOINT ->
            stringResource(R.string.cr_loc_exam_checkpoint, number)
        LocatorKind.BLOCK ->
            stringResource(R.string.cr_loc_block, number)
        LocatorKind.BLOCKS ->
            stringResource(R.string.cr_loc_blocks)
        LocatorKind.DIFFICULTY ->
            stringResource(R.string.cr_loc_difficulty)
        LocatorKind.ESTIMATED_MINUTES ->
            stringResource(R.string.cr_loc_estimated_minutes)
        LocatorKind.MODULES ->
            stringResource(R.string.cr_loc_modules)
        LocatorKind.MODULE ->
            stringResource(R.string.cr_loc_module, number)
        LocatorKind.LESSON ->
            stringResource(R.string.cr_loc_lesson, number)
        LocatorKind.QUIZ ->
            stringResource(R.string.cr_loc_quiz)
        LocatorKind.FINAL_EXAM ->
            stringResource(R.string.cr_loc_final_exam)
        LocatorKind.SECTIONS ->
            stringResource(R.string.cr_loc_sections)
        LocatorKind.SECTION ->
            stringResource(R.string.cr_loc_section, number)
        LocatorKind.PASSING_SCORE ->
            stringResource(R.string.cr_loc_passing_score)
        LocatorKind.TIME_LIMIT ->
            stringResource(R.string.cr_loc_time_limit)
        LocatorKind.THEME ->
            stringResource(R.string.cr_loc_theme)
        LocatorKind.EVENTS ->
            stringResource(R.string.cr_loc_events)
        LocatorKind.EVENT_DATE ->
            stringResource(R.string.cr_loc_event_date, number)
        LocatorKind.EVENT_LABEL ->
            stringResource(R.string.cr_loc_event_label, number)
        LocatorKind.PROBLEM ->
            stringResource(R.string.cr_loc_problem)
        LocatorKind.STEPS ->
            stringResource(R.string.cr_loc_steps)
        LocatorKind.STEP ->
            stringResource(R.string.cr_loc_step, number)
        LocatorKind.COLUMNS_RANGE ->
            stringResource(
                R.string.cr_loc_columns_range, number, number2, number3,
            )
        LocatorKind.COLUMN ->
            stringResource(R.string.cr_loc_column, number)
        LocatorKind.ROWS ->
            stringResource(R.string.cr_loc_rows)
        LocatorKind.ROW_LABEL ->
            stringResource(R.string.cr_loc_row_label, number)
        LocatorKind.ROW_CELLS ->
            stringResource(R.string.cr_loc_row_cells, number)
        LocatorKind.STEP_LABEL ->
            stringResource(R.string.cr_loc_step_label, number)
        LocatorKind.PASSAGE ->
            stringResource(R.string.cr_loc_passage)
        LocatorKind.ENTRIES ->
            stringResource(R.string.cr_loc_entries)
        LocatorKind.ENTRY_WORD ->
            stringResource(R.string.cr_loc_entry_word, number)
        LocatorKind.ENTRY_DEFINITION ->
            stringResource(R.string.cr_loc_entry_definition, number)
        LocatorKind.FORMULA ->
            stringResource(R.string.cr_loc_formula)
        LocatorKind.VARIABLE_SYMBOL ->
            stringResource(R.string.cr_loc_variable_symbol, number)
        LocatorKind.VARIABLE_MEANING ->
            stringResource(R.string.cr_loc_variable_meaning, number)
        LocatorKind.CENTER_TOPIC ->
            stringResource(R.string.cr_loc_center_topic)
        LocatorKind.BRANCHES ->
            stringResource(R.string.cr_loc_branches)
        LocatorKind.BRANCH_LABEL ->
            stringResource(R.string.cr_loc_branch_label, number)
        LocatorKind.BRANCH_DETAIL ->
            stringResource(R.string.cr_loc_branch_detail, number, number2)
        LocatorKind.SITUATION ->
            stringResource(R.string.cr_loc_situation)
        LocatorKind.CHOICES ->
            stringResource(R.string.cr_loc_choices)
        LocatorKind.CHOICE_LABEL ->
            stringResource(R.string.cr_loc_choice_label, number)
        LocatorKind.CHOICE_OUTCOME ->
            stringResource(R.string.cr_loc_choice_outcome, number)
        LocatorKind.CHART_POINTS ->
            stringResource(R.string.cr_loc_chart_points)
        LocatorKind.POINT_LABEL ->
            stringResource(R.string.cr_loc_point_label, number)
        LocatorKind.POINT_VALUE ->
            stringResource(R.string.cr_loc_point_value, number, raw)
        LocatorKind.PIE_TOTAL ->
            stringResource(R.string.cr_loc_pie_total)
        LocatorKind.OPTIONS_RANGE ->
            stringResource(
                R.string.cr_loc_options_range, number, number2, number3,
            )
        LocatorKind.OPTION ->
            stringResource(R.string.cr_loc_option, number)
        LocatorKind.ANSWER ->
            stringResource(R.string.cr_loc_answer)
        LocatorKind.LINE_START ->
            stringResource(R.string.cr_loc_line_start)
        LocatorKind.LINE_END ->
            stringResource(R.string.cr_loc_line_end)
        LocatorKind.LINES_RANGE ->
            stringResource(R.string.cr_loc_lines_range, number, number2)
        LocatorKind.LINE_OF ->
            stringResource(R.string.cr_loc_line_of, number, number2)
        LocatorKind.LINE_VALUE ->
            stringResource(R.string.cr_loc_line_value, parentText, raw)
        LocatorKind.MARKS ->
            stringResource(R.string.cr_loc_marks)
        LocatorKind.DIFFICULTY_VALUE ->
            stringResource(R.string.cr_loc_difficulty_value, raw)
        LocatorKind.OPTIONS ->
            stringResource(R.string.cr_loc_options)
        LocatorKind.PARTS ->
            stringResource(R.string.cr_loc_parts)
        LocatorKind.STIMULUS ->
            stringResource(R.string.cr_loc_stimulus)
        LocatorKind.PART_LABEL ->
            stringResource(R.string.cr_loc_part_label, raw)
        LocatorKind.PART_QUESTION ->
            stringResource(R.string.cr_loc_part_question, raw)
        LocatorKind.PART_ANSWER ->
            stringResource(R.string.cr_loc_part_answer, raw)
        LocatorKind.PART_OPTIONS ->
            stringResource(R.string.cr_loc_part_options, raw)
        LocatorKind.PART_MARKS ->
            stringResource(R.string.cr_loc_part_marks, raw)
        LocatorKind.PAIRS ->
            stringResource(R.string.cr_loc_pairs)
        LocatorKind.PAIR ->
            stringResource(R.string.cr_loc_pair, number)
        LocatorKind.PAIR_LEFT ->
            stringResource(R.string.cr_loc_pair_left, number)
        LocatorKind.PAIR_RIGHT ->
            stringResource(R.string.cr_loc_pair_right, number)
        LocatorKind.ITEMS ->
            stringResource(R.string.cr_loc_items)
        LocatorKind.ITEM ->
            stringResource(R.string.cr_loc_item, number)
        LocatorKind.PLACEHOLDER_COUNTS ->
            stringResource(R.string.cr_loc_placeholder_counts, number, number2)
        LocatorKind.BLANK ->
            stringResource(R.string.cr_loc_blank, number)
        LocatorKind.TABLE_COLUMNS ->
            stringResource(R.string.cr_loc_table_columns)
        LocatorKind.TABLE_COLUMN ->
            stringResource(R.string.cr_loc_table_column, number)
        LocatorKind.TABLE_ROWS ->
            stringResource(R.string.cr_loc_table_rows)
        LocatorKind.TABLE_ROW_CELLS ->
            stringResource(
                R.string.cr_loc_table_row_cells, number, number2, number3,
            )
        LocatorKind.CHART_TYPE_VALUE ->
            stringResource(R.string.cr_loc_chart_type_value, raw)
        LocatorKind.CHART_LABELS ->
            stringResource(R.string.cr_loc_chart_labels)
        LocatorKind.CHART_LABELS_VALUES ->
            stringResource(R.string.cr_loc_chart_labels_values, number, number2)
        LocatorKind.CHART_VALUE ->
            stringResource(R.string.cr_loc_chart_value, number)
        LocatorKind.NUMERIC_VALUE ->
            stringResource(R.string.cr_loc_numeric_value)
        LocatorKind.TOLERANCE ->
            stringResource(R.string.cr_loc_tolerance)
        LocatorKind.ASSERTION ->
            stringResource(R.string.cr_loc_assertion)
        LocatorKind.REASON ->
            stringResource(R.string.cr_loc_reason)
        LocatorKind.VERDICT ->
            stringResource(R.string.cr_loc_verdict)
        LocatorKind.TIER2_QUESTION ->
            stringResource(R.string.cr_loc_tier2_question)
        LocatorKind.TIER2_OPTIONS ->
            stringResource(R.string.cr_loc_tier2_options)
        LocatorKind.TIER2_ANSWER ->
            stringResource(R.string.cr_loc_tier2_answer)
        LocatorKind.GRID_ROWS ->
            stringResource(R.string.cr_loc_grid_rows)
        LocatorKind.GRID_COLUMNS ->
            stringResource(R.string.cr_loc_grid_columns)
        LocatorKind.GRID_ROW ->
            stringResource(R.string.cr_loc_grid_row, number)
        LocatorKind.GRID_COLUMN ->
            stringResource(R.string.cr_loc_grid_column, number)
        LocatorKind.GRID_CELLS ->
            stringResource(R.string.cr_loc_grid_cells)
        LocatorKind.RUBRIC ->
            stringResource(R.string.cr_loc_rubric)
        LocatorKind.RUBRIC_CRITERION ->
            stringResource(R.string.cr_loc_rubric_criterion, number)
        LocatorKind.RUBRIC_MARKS ->
            stringResource(R.string.cr_loc_rubric_marks, number)
        LocatorKind.CHECKLIST ->
            stringResource(R.string.cr_loc_checklist)
        LocatorKind.CHECKLIST_STEP ->
            stringResource(R.string.cr_loc_checklist_step, number)
        LocatorKind.CHECKLIST_MARKS ->
            stringResource(R.string.cr_loc_checklist_marks, number)
        LocatorKind.MINIMUM ->
            stringResource(R.string.cr_loc_minimum, parentText, number)
        LocatorKind.RANGE_0_1000 ->
            stringResource(R.string.cr_loc_range_0_1000, parentText)
        LocatorKind.COUNT_MAX ->
            stringResource(R.string.cr_loc_count_max, number, number2)
        LocatorKind.MINUTES ->
            stringResource(R.string.cr_loc_minutes)
    }
    val parentInTemplate = locator.kind == LocatorKind.MINIMUM ||
        locator.kind == LocatorKind.RANGE_0_1000 ||
        locator.kind == LocatorKind.LINE_VALUE
    return if (parentText.isEmpty() || parentInTemplate) {
        own
    } else {
        "$parentText $own"
    }
}


@Composable
internal fun issueMessage(issue: DraftIssue): String {
    val detail = issue.detailLocator?.let { locatorText(it) }
        ?: issue.detail ?: ""
    return when (issue.code) {
        DraftIssueCode.TITLE_BLANK -> stringResource(R.string.cr_issue_title_blank)
        DraftIssueCode.NO_QUESTIONS -> stringResource(R.string.cr_issue_no_questions)
        DraftIssueCode.QUESTION_BLANK -> stringResource(R.string.cr_issue_question_blank)
        DraftIssueCode.DUPLICATE_QUESTION ->
            stringResource(R.string.cr_issue_duplicate_question, detail)
        DraftIssueCode.DUPLICATE_QUESTION_ID ->
            stringResource(
                R.string.cr_issue_duplicate_question_id, detail,
            )
        DraftIssueCode.ANSWER_BLANK -> stringResource(R.string.cr_issue_answer_blank)
        DraftIssueCode.OPTIONS_TOO_FEW ->
            stringResource(R.string.cr_issue_options_too_few, detail)
        DraftIssueCode.OPTION_BLANK -> stringResource(R.string.cr_issue_option_blank)
        DraftIssueCode.OPTION_DUPLICATE ->
            stringResource(R.string.cr_issue_option_duplicate, detail)
        DraftIssueCode.ANSWER_NOT_IN_OPTIONS ->
            stringResource(R.string.cr_issue_answer_not_in_options, detail)
        DraftIssueCode.CORRECT_TOO_FEW -> stringResource(R.string.cr_issue_correct_too_few)
        DraftIssueCode.CORRECT_NOT_IN_OPTIONS ->
            stringResource(R.string.cr_issue_correct_not_in_options, detail)
        DraftIssueCode.CORRECT_ALL_OPTIONS ->
            stringResource(R.string.cr_issue_correct_all_options)
        DraftIssueCode.TF_ANSWER_INVALID -> stringResource(R.string.cr_issue_tf_answer)
        DraftIssueCode.FILL_NO_PLACEHOLDER ->
            stringResource(R.string.cr_issue_fill_no_placeholder)
        DraftIssueCode.ITEMS_TOO_FEW -> stringResource(R.string.cr_issue_items_too_few)
        DraftIssueCode.ITEM_BLANK -> stringResource(R.string.cr_issue_item_blank)
        DraftIssueCode.ITEM_DUPLICATE ->
            stringResource(R.string.cr_issue_item_duplicate, detail)
        DraftIssueCode.PAIRS_TOO_FEW -> stringResource(R.string.cr_issue_pairs_too_few)
        DraftIssueCode.PAIR_BLANK -> stringResource(R.string.cr_issue_pair_blank)
        DraftIssueCode.PAIR_DUPLICATE ->
            stringResource(R.string.cr_issue_pair_duplicate, detail)
        DraftIssueCode.BLANKS_EMPTY -> stringResource(R.string.cr_issue_blanks_empty)
        DraftIssueCode.BLANK_BLANK -> stringResource(R.string.cr_issue_blank_blank)
        DraftIssueCode.PLACEHOLDER_MISMATCH ->
            stringResource(R.string.cr_issue_placeholder_mismatch, detail)
        DraftIssueCode.BLANK_NOT_IN_POOL ->
            stringResource(R.string.cr_issue_blank_not_in_pool, detail)
        DraftIssueCode.WORDBANK_DISTRACTORS ->
            stringResource(R.string.cr_issue_wordbank_distractors)
        DraftIssueCode.WORDBANK_DUPLICATE ->
            stringResource(R.string.cr_issue_wordbank_duplicate, detail)
        DraftIssueCode.WHY_CORRECT_MISSING ->
            stringResource(R.string.cr_issue_why_correct_missing)
        DraftIssueCode.WHY_WRONG_MISSING ->
            stringResource(R.string.cr_issue_why_wrong_missing, detail)
        DraftIssueCode.WHY_CORRECT_FORBIDDEN ->
            stringResource(R.string.cr_issue_why_correct_forbidden)
        DraftIssueCode.BLOCK_MARKDOWN_BLANK ->
            stringResource(R.string.cr_issue_block_markdown_blank)
        DraftIssueCode.HIGHLIGHT_NOT_SUBSTRING ->
            stringResource(R.string.cr_issue_highlight_not_substring, detail)
        DraftIssueCode.HIGHLIGHT_MARKUP ->
            stringResource(R.string.cr_issue_highlight_markup, detail)
        DraftIssueCode.HIGHLIGHT_DUPLICATE ->
            stringResource(R.string.cr_issue_highlight_duplicate, detail)
        DraftIssueCode.CHECKPOINT_UNRESOLVED ->
            stringResource(R.string.cr_issue_checkpoint_unresolved)
        DraftIssueCode.IMAGE_URL_INVALID ->
            stringResource(R.string.cr_issue_image_url)
        DraftIssueCode.IMAGE_ALT_BLANK -> stringResource(R.string.cr_issue_image_alt)
        DraftIssueCode.ACTIVITY_NO_TARGET ->
            stringResource(R.string.cr_issue_activity_no_target)
        DraftIssueCode.CONTENT_JSON_INVALID ->
            stringResource(R.string.cr_issue_content_json)
        DraftIssueCode.CONTENT_MISSING ->
            stringResource(R.string.cr_issue_content_missing)
        DraftIssueCode.CONTENT_FIELD_BLANK ->
            stringResource(R.string.cr_issue_content_field_blank, detail)
        DraftIssueCode.CONTENT_TOO_FEW ->
            stringResource(R.string.cr_issue_content_too_few, detail)
        DraftIssueCode.CONTENT_TOO_MANY ->
            stringResource(R.string.cr_issue_content_too_many, detail)
        DraftIssueCode.CONTENT_DUPLICATE ->
            stringResource(R.string.cr_issue_content_duplicate, detail)
        DraftIssueCode.CONTENT_VALUE_INVALID ->
            stringResource(R.string.cr_issue_content_value_invalid, detail)
        DraftIssueCode.CONTENT_ANSWER_NOT_IN_OPTIONS ->
            stringResource(
                R.string.cr_issue_content_answer_not_in_options, detail,
            )
        DraftIssueCode.CONTENT_NO_BEST ->
            stringResource(R.string.cr_issue_content_no_best)
        DraftIssueCode.CONTENT_BRANCH_MISSING ->
            stringResource(R.string.cr_issue_content_branch_missing, detail)
        DraftIssueCode.CONTENT_FORMULA_DELIMITERS ->
            stringResource(R.string.cr_issue_content_formula_delimiters)
        DraftIssueCode.CONTENT_DUPLICATE_WORD ->
            stringResource(R.string.cr_issue_content_duplicate_word, detail)
        DraftIssueCode.UNKNOWN_BLOCK_TYPE ->
            stringResource(R.string.cr_issue_unknown_block_type, detail)
        DraftIssueCode.NO_BLOCKS -> stringResource(R.string.cr_issue_no_blocks)
        DraftIssueCode.NO_MODULES -> stringResource(R.string.cr_issue_no_modules)
        DraftIssueCode.NO_LESSONS -> stringResource(R.string.cr_issue_no_lessons)
        DraftIssueCode.LESSON_TITLE_BLANK ->
            stringResource(R.string.cr_issue_lesson_title_blank)
        DraftIssueCode.MODULE_TITLE_BLANK ->
            stringResource(R.string.cr_issue_module_title_blank)
        DraftIssueCode.NO_SECTIONS -> stringResource(R.string.cr_issue_no_sections)
        DraftIssueCode.TOO_MANY_SECTIONS ->
            stringResource(R.string.cr_issue_too_many_sections, detail)
        DraftIssueCode.SECTION_TITLE_BLANK ->
            stringResource(R.string.cr_issue_section_title_blank)
        DraftIssueCode.SECTION_NO_POINTS ->
            stringResource(R.string.cr_issue_section_no_points)
        DraftIssueCode.TOO_MANY_POINTS ->
            stringResource(R.string.cr_issue_too_many_points, detail)
        DraftIssueCode.POINT_BLANK -> stringResource(R.string.cr_issue_point_blank)
        DraftIssueCode.ESTIMATED_MINUTES_INVALID ->
            stringResource(R.string.cr_issue_estimated_minutes)
        DraftIssueCode.PASSING_SCORE_INVALID ->
            stringResource(R.string.cr_issue_passing_score)
        DraftIssueCode.DIFFICULTY_INVALID ->
            stringResource(R.string.cr_issue_difficulty)
    }
}

/** Move an element in an immutable list; returns the list unchanged
 * when the move is out of range. */
internal fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    val copy = toMutableList()
    val item = copy.removeAt(from)
    copy.add(to, item)
    return copy
}

internal fun <T> List<T>.replaced(index: Int, value: T): List<T> =
    mapIndexed { i, item -> if (i == index) value else item }
