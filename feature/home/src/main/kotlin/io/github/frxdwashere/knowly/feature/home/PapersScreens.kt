package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.LabelChipsRow
import io.github.frxdwashere.knowly.core.designsystem.LabelFilterRow
import io.github.frxdwashere.knowly.core.designsystem.LabelPickerDialog
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.BinderLabelLogic
import io.github.frxdwashere.knowly.core.domain.PaperSittingInputError
import io.github.frxdwashere.knowly.core.domain.PaperSittingLogic
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.data.library.PaperSittingSummary
import io.github.frxdwashere.knowly.data.library.PaperSummary
import java.text.DateFormat
import java.util.Date
import kotlin.math.floor

/**
 * Past-paper shelf (web `/papers`): printed exam configurations
 * saved as papers, with their sittings. Android reads the shelf
 * from the opaque `state:papers` blob (a web backup's papers
 * show up here exactly), filters by binder label, sticks
 * labels through the shared picker, logs a sitting against
 * the answer key (web validation), shows sitting history,
 * and can remove a sitting or take a paper off the shelf.
 * Reprinting opens Print Studio on the paper's snapshot
 * (web Reprint); papers are saved natively from Print Studio,
 * on web, or restored from a backup.
 */
@Composable
fun PapersScreen(
    papers: List<PaperSummary>,
    binderLabels: List<BinderLabel>,
    readOnly: Boolean,
    onBack: () -> Unit,
    onSetPaperLabelIds: (paperId: String, labelIds: List<String>) -> Unit,
    onManageLabels: () -> Unit,
    onLogSitting: (
        paperId: String,
        score: Int,
        minutes: Int?,
        notes: String?,
    ) -> Unit = { _, _, _, _ -> },
    onRemoveSitting: (paperId: String, sittingId: String) -> Unit =
        { _, _ -> },
    onDeletePaper: (paperId: String) -> Unit = {},
    onReprint: (paperId: String) -> Unit = {},
) {
    val palette = LocalKnowlyPalette.current
    var labelFilter by remember { mutableStateOf("all") }
    LaunchedEffect(binderLabels) {
        if (labelFilter != "all" &&
            binderLabels.none { it.id == labelFilter }
        ) {
            labelFilter = "all"
        }
    }
    val filtered = remember(papers, labelFilter) {
        papers.filter {
            BinderLabelLogic.matchesFilter(it.labelIds, labelFilter)
        }
    }
    val average = remember(papers) {
        PaperSittingLogic.averagePercentage(
            papers.flatMap { paper ->
                paper.sittings.map { it.percentage }
            },
        )
    }
    var pickerPaperId by remember { mutableStateOf<String?>(null) }
    val pickerPaper = papers.firstOrNull { it.id == pickerPaperId }
    var sittingPaperId by remember { mutableStateOf<String?>(null) }
    val sittingPaper = papers.firstOrNull { it.id == sittingPaperId }
    var deletePaperId by remember { mutableStateOf<String?>(null) }
    val deletePaper = papers.firstOrNull { it.id == deletePaperId }

    ScreenScaffold(
        title = stringResource(R.string.papers_title),
        eyebrow = stringResource(R.string.papers_eyebrow),
        description = stringResource(R.string.papers_desc),
        backLabel = stringResource(R.string.hub_back),
        onBack = onBack,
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
            when {
                papers.isEmpty() -> EmptyStateCard(
                    title = stringResource(R.string.papers_empty_title),
                    body = stringResource(R.string.papers_empty_body),
                    icon = KnowlyIcons.Layers,
                )
                else -> LazyColumn(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Md),
                    modifier = Modifier.fillMaxSize()
                        .testTag("papers-list"),
                ) {
                    item(
                        key = "summary",
                        contentType = "summary",
                    ) {
                        val count = pluralStringResource(
                            R.plurals.papers_summary,
                            papers.size,
                            papers.size,
                        )
                        val tail = if (average != null) {
                            stringResource(
                                R.string.papers_average, average,
                            )
                        } else {
                            stringResource(
                                R.string.papers_no_sittings,
                            )
                        }
                        Text(
                            text = "$count · $tail",
                            style = MaterialTheme.typography
                                .bodyMedium,
                            color = palette.mutedForeground,
                            modifier = Modifier
                                .testTag("papers-summary"),
                        )
                    }
                    if (binderLabels.isNotEmpty()) {
                        item(
                            key = "label-filter",
                            contentType = "filter",
                        ) {
                            LabelFilterRow(
                                labels = binderLabels,
                                filter = labelFilter,
                                onFilter = { labelFilter = it },
                                testTagPrefix = "papers-labels-filter",
                            )
                        }
                    }
                    if (filtered.isEmpty()) {
                        item(
                            key = "filter-empty",
                            contentType = "empty",
                        ) {
                            EmptyStateCard(
                                title = stringResource(
                                    R.string.papers_filter_empty_title,
                                ),
                                body = stringResource(
                                    R.string.papers_filter_empty,
                                ),
                                actionText = stringResource(
                                    R.string.papers_clear_filter,
                                ),
                                onAction = { labelFilter = "all" },
                                icon = KnowlyIcons.Tag,
                            )
                        }
                    }
                    items(
                        filtered,
                        key = { it.id },
                        contentType = { "paper-row" },
                    ) { paper ->
                        PaperCard(
                            paper = paper,
                            binderLabels = binderLabels,
                            readOnly = readOnly,
                            onOpenPicker = {
                                pickerPaperId = paper.id
                            },
                            onLogSitting = {
                                sittingPaperId = paper.id
                            },
                            onRemoveSitting = { sittingId ->
                                onRemoveSitting(paper.id, sittingId)
                            },
                            onDelete = {
                                deletePaperId = paper.id
                            },
                            onReprint = { onReprint(paper.id) },
                        )
                    }
                }
            }
        }
    }

    if (pickerPaper != null && !readOnly) {
        LabelPickerDialog(
            labels = binderLabels,
            labelIds = pickerPaper.labelIds,
            description = stringResource(
                R.string.papers_picker_desc,
            ),
            onChange = { labelIds ->
                onSetPaperLabelIds(pickerPaper.id, labelIds)
            },
            onManage = {
                pickerPaperId = null
                onManageLabels()
            },
            onDismiss = { pickerPaperId = null },
        )
    }

    if (sittingPaper != null && !readOnly) {
        LogSittingDialog(
            paper = sittingPaper,
            onDismiss = { sittingPaperId = null },
            onSubmit = { score, minutes, notes ->
                onLogSitting(
                    sittingPaper.id, score, minutes, notes,
                )
                sittingPaperId = null
            },
        )
    }

    if (deletePaper != null && !readOnly) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.papers_remove_title),
            body = stringResource(
                R.string.papers_remove_body, deletePaper.title,
            ),
            confirmText = stringResource(R.string.papers_remove),
            dismissText = stringResource(R.string.papers_keep),
            destructive = true,
            confirmModifier = Modifier
                .testTag("paper-delete-confirm"),
            onConfirm = {
                onDeletePaper(deletePaper.id)
                deletePaperId = null
            },
            onDismiss = { deletePaperId = null },
        )
    }
}

/**
 * Web sitting dialog: score out of the paper's question
 * count, optional minutes and notes, live verdict badge, and
 * the exact `validateSittingInput` gate on submit — errors
 * show inline (never colour-only) and nothing saves.
 */
@Composable
private fun LogSittingDialog(
    paper: PaperSummary,
    onDismiss: () -> Unit,
    onSubmit: (score: Int, minutes: Int?, notes: String?) -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    var score by remember(paper.id) { mutableStateOf("") }
    var minutes by remember(paper.id) { mutableStateOf("") }
    var notes by remember(paper.id) { mutableStateOf("") }
    var attempted by remember(paper.id) { mutableStateOf(false) }
    val total = paper.questionCount
    val error = PaperSittingLogic.validate(score, minutes, total)
    val parsedScore = score.trim().toIntOrNull()
    KnowlyDialog(
        title = stringResource(R.string.papers_log_sitting),
        confirmText = stringResource(R.string.papers_save_sitting),
        dismissText = stringResource(R.string.papers_cancel),
        confirmModifier = Modifier.testTag("paper-sitting-save"),
        onConfirm = {
            attempted = true
            if (error == null && parsedScore != null) {
                onSubmit(
                    parsedScore,
                    minutes.trim().toIntOrNull(),
                    notes.trim().takeIf { it.isNotEmpty() },
                )
            }
        },
        onDismiss = onDismiss,
    ) {
        Text(
            text = stringResource(R.string.papers_log_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.mutedForeground,
        )
        Spacer(Modifier.height(KnowlySpacing.Md))
        KnowlyTextField(
            value = score,
            onValueChange = { score = it },
            label = stringResource(
                R.string.papers_score_label, total,
            ),
            placeholder = stringResource(
                R.string.papers_score_hint,
            ),
            errorText = if (
                attempted &&
                error == PaperSittingInputError.SCORE
            ) {
                stringResource(R.string.papers_err_score, total)
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
            ),
            fieldTestTag = "paper-sitting-score",
        )
        Spacer(Modifier.height(KnowlySpacing.Md))
        KnowlyTextField(
            value = minutes,
            onValueChange = { minutes = it },
            label = stringResource(R.string.papers_minutes_label),
            placeholder = stringResource(
                R.string.papers_minutes_hint,
            ),
            errorText = if (
                attempted &&
                error == PaperSittingInputError.MINUTES
            ) {
                stringResource(R.string.papers_err_minutes)
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
            ),
            fieldTestTag = "paper-sitting-minutes",
        )
        if (score.isNotBlank() && error == null &&
            parsedScore != null
        ) {
            val percentage = PaperSittingLogic.percentage(
                parsedScore, total,
            )
            Spacer(Modifier.height(KnowlySpacing.Md))
            Text(
                text = stringResource(
                    when {
                        percentage >= 70 ->
                            R.string.papers_verdict_strong
                        percentage >= 40 ->
                            R.string.papers_verdict_getting
                        else -> R.string.papers_verdict_work
                    },
                    percentage,
                ),
                style = MaterialTheme.typography.titleMedium,
                color = palette.foreground,
                modifier = Modifier.testTag("paper-sitting-verdict"),
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Md))
        KnowlyTextField(
            value = notes,
            onValueChange = { notes = it },
            label = stringResource(R.string.papers_notes_label),
            placeholder = stringResource(
                R.string.papers_notes_hint,
            ),
            singleLine = false,
            minLines = 2,
            maxLines = 4,
            fieldTestTag = "paper-sitting-notes",
        )
        // The dialog scrolls; repeat the error beside Save so
        // a refused submit never fails silently below the fold.
        if (attempted && error != null) {
            Spacer(Modifier.height(KnowlySpacing.Md))
            Text(
                text = if (
                    error == PaperSittingInputError.SCORE
                ) {
                    stringResource(R.string.papers_err_score, total)
                } else {
                    stringResource(R.string.papers_err_minutes)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.destructive,
                modifier = Modifier.testTag("paper-sitting-error"),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaperCard(
    paper: PaperSummary,
    binderLabels: List<BinderLabel>,
    readOnly: Boolean,
    onOpenPicker: () -> Unit,
    onLogSitting: () -> Unit,
    onRemoveSitting: (sittingId: String) -> Unit,
    onDelete: () -> Unit,
    onReprint: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    var showHistory by remember(paper.id) {
        mutableStateOf(false)
    }
    val meta = buildList {
        if (paper.createdAtMs > 0L) {
            add(
                DateFormat.getDateInstance(DateFormat.MEDIUM)
                    .format(Date(paper.createdAtMs)),
            )
        }
        add(
            pluralStringResource(
                R.plurals.papers_questions,
                paper.questionCount,
                paper.questionCount,
            ),
        )
        if (paper.subject.isNotBlank()) add(paper.subject)
        add(
            pluralStringResource(
                R.plurals.papers_sittings,
                paper.sittingCount,
                paper.sittingCount,
            ),
        )
        paper.sittings.firstOrNull()?.let { last ->
            add(
                stringResource(
                    R.string.papers_recent,
                    sittingScoreText(last),
                ),
            )
        }
        paper.bestPercentage?.let { best ->
            add(
                stringResource(
                    R.string.papers_best,
                    floor(best + 0.5).toInt(),
                ),
            )
        }
    }.joinToString(" · ")
    KnowlyCard(
        variant = KnowlyCardVariant.Flat,
        modifier = Modifier.testTag("paper-${paper.id}"),
    ) {
        Text(
            text = paper.title,
            style = MaterialTheme.typography.titleMedium,
            color = palette.foreground,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(KnowlySpacing.Xxs))
        Text(
            text = meta,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.mutedForeground,
        )
        if (paper.labelIds.isNotEmpty() && binderLabels.isNotEmpty()) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            LabelChipsRow(
                labels = binderLabels,
                labelIds = paper.labelIds,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Sm))
        FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Sm),
                verticalArrangement =
                    Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                KnowlyChip(
                    text = stringResource(R.string.papers_reprint),
                    icon = KnowlyIcons.Printer,
                    onClick = onReprint,
                    modifier = Modifier.testTag(
                        "paper-reprint-${paper.id}",
                    ),
                )
                if (!readOnly) {
                KnowlyChip(
                    text = stringResource(
                        R.string.papers_log_sitting,
                    ),
                    icon = KnowlyIcons.Pencil,
                    onClick = onLogSitting,
                    modifier = Modifier.testTag(
                        "paper-log-sitting-${paper.id}",
                    ),
                )
                KnowlyChip(
                    text = stringResource(
                        io.github.frxdwashere.knowly.core
                            .designsystem.R.string
                            .labels_picker_title,
                    ),
                    icon = KnowlyIcons.Tag,
                    onClick = onOpenPicker,
                    modifier = Modifier.testTag(
                        "paper-labels-picker-${paper.id}",
                    ),
                )
                KnowlyChip(
                    text = stringResource(R.string.papers_remove),
                    icon = KnowlyIcons.Trash,
                    onClick = onDelete,
                    modifier = Modifier.testTag(
                        "paper-delete-${paper.id}",
                    ),
                )
                }
            }
        if (paper.sittings.isNotEmpty()) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyButton(
                text = stringResource(
                    if (showHistory) {
                        R.string.papers_history_hide
                    } else {
                        R.string.papers_history_show
                    },
                ),
                onClick = { showHistory = !showHistory },
                variant = KnowlyButtonVariant.Link,
                modifier = Modifier.testTag(
                    "paper-history-${paper.id}",
                ),
            )
            if (showHistory) {
                paper.sittings.forEach { sitting ->
                    SittingRow(
                        sitting = sitting,
                        readOnly = readOnly,
                        onRemove = {
                            onRemoveSitting(sitting.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun sittingScoreText(sitting: PaperSittingSummary): String =
    stringResource(
        R.string.papers_sitting_score,
        sitting.score,
        sitting.total,
        floor(sitting.percentage + 0.5).toInt(),
    )

@Composable
private fun SittingRow(
    sitting: PaperSittingSummary,
    readOnly: Boolean,
    onRemove: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    val parts = buildList {
        if (sitting.takenAtMs > 0L) {
            add(
                DateFormat.getDateInstance(DateFormat.MEDIUM)
                    .format(Date(sitting.takenAtMs)),
            )
        }
        add(sittingScoreText(sitting))
        sitting.minutes?.let { minutes ->
            add(
                stringResource(
                    R.string.papers_sitting_minutes, minutes,
                ),
            )
        }
        sitting.notes?.let { add("“$it”") }
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            .testTag("paper-sitting-${sitting.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = parts.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = palette.mutedForeground,
            modifier = Modifier.weight(1f),
        )
        if (!readOnly) {
            Spacer(Modifier.width(KnowlySpacing.Sm))
            KnowlyChip(
                text = stringResource(
                    R.string.papers_remove_sitting,
                ),
                icon = KnowlyIcons.Trash,
                onClick = onRemove,
                modifier = Modifier.testTag(
                    "paper-sitting-remove-${sitting.id}",
                ),
            )
        }
    }
}
