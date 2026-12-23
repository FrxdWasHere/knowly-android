package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlySwitch
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.feature.create.DraftIssue
import io.github.frxdwashere.knowly.feature.create.DraftIssueCode
import io.github.frxdwashere.knowly.feature.create.IssueSeverity
import io.github.frxdwashere.knowly.feature.create.R

/** Bound Edition page scaffold shared by every Create surface. */
@Composable
internal fun CreatePage(
    title: String,
    description: String? = null,
    eyebrow: String? = null,
    onBack: (() -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = KnowlySpacing.GutterCompact),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        item(key = "header", contentType = "header") {
            Spacer(Modifier.height(KnowlySpacing.Lg))
            if (onBack != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KnowlyIconButton(
                        icon = KnowlyIcons.ChevronLeft,
                        contentDescription = stringResource(R.string.cr_back),
                        onClick = onBack,
                    )
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
            }
            KnowlyPageHeader(
                title = title,
                eyebrow = eyebrow,
                description = description,
            )
        }
        content()
        item(key = "footer", contentType = "footer") { Spacer(Modifier.height(KnowlySpacing.Xxl)) }
    }
}

@Composable
internal fun SectionCard(
    title: String,
    // Sheet for standalone editor sections; Flat when the section
    // itself is a repeated list row (course-module editor).
    variant: KnowlyCardVariant = KnowlyCardVariant.Sheet,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        KnowlySectionHeader(text = title)
        KnowlyCard(variant = variant) {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                content()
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
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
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
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = LocalKnowlyPalette.current.foreground,
                modifier = Modifier.semantics { heading() },
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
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
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = LocalKnowlyPalette.current.foreground,
                modifier = Modifier.semantics { heading() },
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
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
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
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
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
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
    return "${issue.path}: $message"
}

@Composable
internal fun issueMessage(issue: DraftIssue): String {
    val detail = issue.detail ?: ""
    return when (issue.code) {
        DraftIssueCode.TITLE_BLANK -> stringResource(R.string.cr_issue_title_blank)
        DraftIssueCode.NO_QUESTIONS -> stringResource(R.string.cr_issue_no_questions)
        DraftIssueCode.QUESTION_BLANK -> stringResource(R.string.cr_issue_question_blank)
        DraftIssueCode.DUPLICATE_QUESTION ->
            stringResource(R.string.cr_issue_duplicate_question, detail)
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
