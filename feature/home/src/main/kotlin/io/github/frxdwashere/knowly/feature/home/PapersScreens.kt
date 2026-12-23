package io.github.frxdwashere.knowly.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.LabelChipsRow
import io.github.frxdwashere.knowly.core.designsystem.LabelFilterRow
import io.github.frxdwashere.knowly.core.designsystem.LabelPickerDialog
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.BinderLabelLogic
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.data.library.PaperSummary
import java.text.DateFormat
import java.util.Date
import kotlin.math.floor

/**
 * Past-paper shelf (web `/papers`): printed exam configurations
 * saved as papers, with their sittings. Android reads the shelf
 * from the opaque `state:papers` blob (a web backup's papers show
 * up here exactly), filters by binder label, and sticks labels
 * through the shared picker. Reprinting a paper and recording a
 * sitting are not built yet — the shelf never fakes them; papers
 * are created on web / by backup import until Print Studio saves
 * them natively.
 */
@Composable
fun PapersScreen(
    papers: List<PaperSummary>,
    binderLabels: List<BinderLabel>,
    readOnly: Boolean,
    onBack: () -> Unit,
    onSetPaperLabelIds: (paperId: String, labelIds: List<String>) -> Unit,
    onManageLabels: () -> Unit,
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
    var pickerPaperId by remember { mutableStateOf<String?>(null) }
    val pickerPaper = papers.firstOrNull { it.id == pickerPaperId }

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
}

@Composable
private fun PaperCard(
    paper: PaperSummary,
    binderLabels: List<BinderLabel>,
    readOnly: Boolean,
    onOpenPicker: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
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
        add(
            pluralStringResource(
                R.plurals.papers_sittings,
                paper.sittingCount,
                paper.sittingCount,
            ),
        )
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
        if (!readOnly) {
            Spacer(Modifier.height(KnowlySpacing.Sm))
            KnowlyChip(
                text = stringResource(
                    io.github.frxdwashere.knowly.core.designsystem
                        .R.string.labels_picker_title,
                ),
                icon = KnowlyIcons.Tag,
                onClick = onOpenPicker,
                modifier = Modifier.testTag(
                    "paper-labels-picker-${paper.id}",
                ),
            )
        }
    }
}
