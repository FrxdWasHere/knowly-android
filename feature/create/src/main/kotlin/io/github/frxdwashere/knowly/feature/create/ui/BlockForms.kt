package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.feature.create.BlockContentDraft
import io.github.frxdwashere.knowly.feature.create.ChartPointDraft
import io.github.frxdwashere.knowly.feature.create.ChoiceQuestionDraft
import io.github.frxdwashere.knowly.feature.create.FlowStepDraft
import io.github.frxdwashere.knowly.feature.create.FormulaVariableDraft
import io.github.frxdwashere.knowly.feature.create.MindMapBranchDraft
import io.github.frxdwashere.knowly.feature.create.R
import io.github.frxdwashere.knowly.feature.create.ScenarioChoiceDraft
import io.github.frxdwashere.knowly.feature.create.TableRowDraft
import io.github.frxdwashere.knowly.feature.create.TimelineEventDraft
import io.github.frxdwashere.knowly.feature.create.VocabEntryDraft
import io.github.frxdwashere.knowly.feature.create.WorkedStepDraft

/**
 * Bespoke native forms for the 10 structured block types (the 7 core
 * types edit in [BlockEditor] directly). Every field is a labelled
 * Bound Edition control; entry lists reorder/delete through
 * [RowControls] with spoken labels, enum fields are chip rows, and
 * no surface asks the author to write JSON. The validated template
 * only seeds a new block's form (see `defaultBlockContent`).
 */
@Composable
internal fun StructuredBlockForm(
    type: String,
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    when (type) {
        "timeline" -> TimelineForm(content, onChange)
        "worked-problem" -> WorkedProblemForm(content, onChange)
        "comparison-table" -> ComparisonTableForm(content, onChange)
        "flowchart" -> FlowchartForm(content, onChange)
        "chart" -> ChartForm(content, onChange)
        "reading-passage" -> ReadingPassageForm(content, onChange)
        "vocabulary" -> VocabularyForm(content, onChange)
        "formula" -> FormulaForm(content, onChange)
        "mind-map" -> MindMapForm(content, onChange)
        "scenario" -> ScenarioForm(content, onChange)
    }
}

/** Reorderable entry list with add button; delete stops at [minItems]. */
@Composable
private fun <T> EntryList(
    items: List<T>,
    addText: String,
    newItem: () -> T,
    onChange: (List<T>) -> Unit,
    minItems: Int = 0,
    label: @Composable (Int) -> String,
    entry: @Composable (Int, T, (T) -> Unit) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        items.forEachIndexed { index, item ->
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                RowControls(
                    label = label(index),
                    canMoveUp = index > 0,
                    canMoveDown = index < items.size - 1,
                    onMoveUp = { onChange(items.moved(index, index - 1)) },
                    onMoveDown = { onChange(items.moved(index, index + 1)) },
                    onDelete = {
                        onChange(items.filterIndexed { i, _ -> i != index })
                    },
                    deleteEnabled = items.size > minItems,
                )
                entry(index, item) { updated ->
                    onChange(items.replaced(index, updated))
                }
            }
        }
        AddButton(
            text = addText,
            onClick = { onChange(items + newItem()) },
        )
    }
}

@Composable
private fun FormHeading(text: String, supporting: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            color = LocalKnowlyPalette.current.foreground,
            modifier = Modifier.semantics { heading() },
        )
        if (supporting != null) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
    }
}

// ------------------------------------------------------------ timeline

@Composable
private fun TimelineForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    EntryList(
        items = content.timelineEvents,
        addText = stringResource(R.string.cr_add_event),
        newItem = { TimelineEventDraft() },
        onChange = { onChange(content.copy(timelineEvents = it)) },
        minItems = 2,
        label = { stringResource(R.string.cr_event_number, it + 1) },
    ) { _, event, update ->
        Field(
            value = event.date,
            onValueChange = { update(event.copy(date = it)) },
            label = stringResource(R.string.cr_event_date),
        )
        Field(
            value = event.label,
            onValueChange = { update(event.copy(label = it)) },
            label = stringResource(R.string.cr_event_label),
        )
        Field(
            value = event.detail,
            onValueChange = { update(event.copy(detail = it)) },
            label = stringResource(R.string.cr_event_detail),
            singleLine = false,
            minLines = 2,
        )
    }
}

// ------------------------------------------------------- worked problem

@Composable
private fun WorkedProblemForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    Field(
        value = content.problem,
        onValueChange = { onChange(content.copy(problem = it)) },
        label = stringResource(R.string.cr_problem),
        singleLine = false,
        minLines = 2,
    )
    Field(
        value = content.hint,
        onValueChange = { onChange(content.copy(hint = it)) },
        label = stringResource(R.string.cr_hint),
        singleLine = false,
    )
    EntryList(
        items = content.workedSteps,
        addText = stringResource(R.string.cr_add_step),
        newItem = { WorkedStepDraft() },
        onChange = { onChange(content.copy(workedSteps = it)) },
        minItems = 1,
        label = { stringResource(R.string.cr_step_number, it + 1) },
    ) { _, step, update ->
        Field(
            value = step.title,
            onValueChange = { update(step.copy(title = it)) },
            label = stringResource(R.string.cr_step_title_optional),
        )
        Field(
            value = step.body,
            onValueChange = { update(step.copy(body = it)) },
            label = stringResource(R.string.cr_step_body),
            singleLine = false,
            minLines = 2,
        )
    }
    Field(
        value = content.workedAnswer,
        onValueChange = { onChange(content.copy(workedAnswer = it)) },
        label = stringResource(R.string.cr_worked_answer),
        singleLine = false,
    )
}

// ----------------------------------------------------- comparison table

@Composable
private fun ComparisonTableForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    val columns = content.tableColumns
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        columns.forEachIndexed { index, column ->
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                RowControls(
                    label = stringResource(R.string.cr_column_number, index + 1),
                    canMoveUp = index > 0,
                    canMoveDown = index < columns.size - 1,
                    onMoveUp = {
                        onChange(content.withColumnsMoved(index, index - 1))
                    },
                    onMoveDown = {
                        onChange(content.withColumnsMoved(index, index + 1))
                    },
                    onDelete = { onChange(content.withColumnRemoved(index)) },
                    deleteEnabled = columns.size > 2,
                )
                Field(
                    value = column,
                    onValueChange = { text ->
                        onChange(
                            content.copy(
                                tableColumns = columns.replaced(index, text),
                            ),
                        )
                    },
                    label = stringResource(R.string.cr_column_number, index + 1),
                )
            }
        }
        if (columns.size < 5) {
            AddButton(
                text = stringResource(R.string.cr_add_column),
                onClick = { onChange(content.withColumnAdded()) },
            )
        }
    }
    EntryList(
        items = content.tableRows,
        addText = stringResource(R.string.cr_add_row),
        newItem = { TableRowDraft(cells = List(columns.size) { "" }) },
        onChange = { onChange(content.copy(tableRows = it)) },
        minItems = 1,
        label = { stringResource(R.string.cr_row_number, it + 1) },
    ) { _, row, update ->
        Field(
            value = row.label,
            onValueChange = { update(row.copy(label = it)) },
            label = stringResource(R.string.cr_row_label),
        )
        columns.forEachIndexed { columnIndex, heading ->
            Field(
                value = row.cells.getOrElse(columnIndex) { "" },
                onValueChange = { text ->
                    val cells = List(columns.size) { i ->
                        if (i == columnIndex) {
                            text
                        } else {
                            row.cells.getOrElse(i) { "" }
                        }
                    }
                    update(row.copy(cells = cells))
                },
                label = stringResource(
                    R.string.cr_cell_for_column,
                    heading.ifBlank {
                        stringResource(
                            R.string.cr_column_number, columnIndex + 1,
                        )
                    },
                ),
                singleLine = false,
            )
        }
    }
}

/** Column edits keep every row's cells aligned to the columns. */
private fun BlockContentDraft.withColumnAdded(): BlockContentDraft = copy(
    tableColumns = tableColumns + "",
    tableRows = tableRows.map { it.copy(cells = it.cells + "") },
)

private fun BlockContentDraft.withColumnRemoved(index: Int): BlockContentDraft =
    copy(
        tableColumns = tableColumns.filterIndexed { i, _ -> i != index },
        tableRows = tableRows.map { row ->
            row.copy(
                cells = List(tableColumns.size) { i ->
                    row.cells.getOrElse(i) { "" }
                }.filterIndexed { i, _ -> i != index },
            )
        },
    )

private fun BlockContentDraft.withColumnsMoved(
    from: Int,
    to: Int,
): BlockContentDraft = copy(
    tableColumns = tableColumns.moved(from, to),
    tableRows = tableRows.map { row ->
        row.copy(
            cells = List(tableColumns.size) { i ->
                row.cells.getOrElse(i) { "" }
            }.moved(from, to),
        )
    },
)

// ------------------------------------------------------------ flowchart

@Composable
private fun FlowchartForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    EntryList(
        items = content.flowSteps,
        addText = stringResource(R.string.cr_add_step),
        newItem = { FlowStepDraft() },
        onChange = { onChange(content.copy(flowSteps = it)) },
        minItems = 1,
        label = { stringResource(R.string.cr_step_number, it + 1) },
    ) { _, step, update ->
        Field(
            value = step.label,
            onValueChange = { update(step.copy(label = it)) },
            label = stringResource(R.string.cr_step_label),
        )
        ChipRow(
            options = listOf(
                "" to stringResource(R.string.cr_none),
                "start" to stringResource(R.string.cr_flow_start),
                "step" to stringResource(R.string.cr_flow_step),
                "decision" to stringResource(R.string.cr_flow_decision),
                "end" to stringResource(R.string.cr_flow_end),
            ),
            selected = step.kind,
            onSelect = { update(step.copy(kind = it)) },
            label = stringResource(R.string.cr_flow_kind),
        )
        Field(
            value = step.detail,
            onValueChange = { update(step.copy(detail = it)) },
            label = stringResource(R.string.cr_flow_detail),
            singleLine = false,
        )
        Field(
            value = step.branch,
            onValueChange = { update(step.copy(branch = it)) },
            label = stringResource(R.string.cr_flow_branch),
            supportingText = stringResource(R.string.cr_flow_branch_supporting),
            singleLine = false,
        )
    }
}

// ---------------------------------------------------------------- chart

@Composable
private fun ChartForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    ChipRow(
        options = listOf(
            "bar" to stringResource(R.string.cr_chart_bar),
            "line" to stringResource(R.string.cr_chart_line),
            "pie" to stringResource(R.string.cr_chart_pie),
        ),
        selected = content.chartType,
        onSelect = { onChange(content.copy(chartType = it)) },
        label = stringResource(R.string.cr_chart_type),
    )
    EntryList(
        items = content.chartPoints,
        addText = stringResource(R.string.cr_add_point),
        newItem = { ChartPointDraft() },
        onChange = { onChange(content.copy(chartPoints = it)) },
        minItems = 2,
        label = { stringResource(R.string.cr_chart_point_number, it + 1) },
    ) { _, point, update ->
        Field(
            value = point.label,
            onValueChange = { update(point.copy(label = it)) },
            label = stringResource(R.string.cr_label),
        )
        val valueInvalid = point.value.isNotBlank() &&
            point.value.trim().toDoubleOrNull()?.isFinite() != true
        Field(
            value = point.value,
            onValueChange = { update(point.copy(value = it)) },
            label = stringResource(R.string.cr_chart_value),
            supportingText = stringResource(R.string.cr_chart_value_supporting),
            errorText = if (valueInvalid) {
                stringResource(
                    R.string.cr_issue_content_value_invalid,
                    point.value.trim(),
                )
            } else {
                null
            },
        )
    }
    Field(
        value = content.chartUnit,
        onValueChange = { onChange(content.copy(chartUnit = it)) },
        label = stringResource(R.string.cr_chart_unit),
    )
    ChoiceQuestionsEditor(
        questions = content.chartQuestions,
        withLines = false,
        onChange = { onChange(content.copy(chartQuestions = it)) },
    )
}

// ------------------------------------------------------- reading passage

@Composable
private fun ReadingPassageForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    Field(
        value = content.passage,
        onValueChange = { onChange(content.copy(passage = it)) },
        label = stringResource(R.string.cr_passage),
        singleLine = false,
        minLines = 6,
    )
    val offsetInvalid = content.lineOffset.isNotBlank() &&
        (content.lineOffset.trim().toIntOrNull()?.let { it < 0 } ?: true)
    Field(
        value = content.lineOffset,
        onValueChange = { onChange(content.copy(lineOffset = it)) },
        label = stringResource(R.string.cr_line_offset),
        supportingText = stringResource(R.string.cr_line_offset_supporting),
        errorText = if (offsetInvalid) {
            stringResource(
                R.string.cr_issue_content_value_invalid,
                content.lineOffset.trim(),
            )
        } else {
            null
        },
    )
    ChoiceQuestionsEditor(
        questions = content.passageQuestions,
        withLines = true,
        onChange = { onChange(content.copy(passageQuestions = it)) },
    )
}

/** Inline choice questions for chart / reading-passage blocks. */
@Composable
private fun ChoiceQuestionsEditor(
    questions: List<ChoiceQuestionDraft>,
    withLines: Boolean,
    onChange: (List<ChoiceQuestionDraft>) -> Unit,
) {
    FormHeading(
        text = stringResource(R.string.cr_block_questions),
        supporting = stringResource(R.string.cr_block_questions_supporting),
    )
    EntryList(
        items = questions,
        addText = stringResource(R.string.cr_add_check_question),
        newItem = { ChoiceQuestionDraft() },
        onChange = onChange,
        label = { stringResource(R.string.cr_question_number, it + 1) },
    ) { _, question, update ->
        Field(
            value = question.question,
            onValueChange = { update(question.copy(question = it)) },
            label = stringResource(R.string.cr_question_prompt),
            singleLine = false,
            minLines = 2,
        )
        question.options.forEachIndexed { optionIndex, option ->
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                RowControls(
                    label = stringResource(
                        R.string.cr_option_number, optionIndex + 1,
                    ),
                    canMoveUp = optionIndex > 0,
                    canMoveDown = optionIndex < question.options.size - 1,
                    onMoveUp = {
                        update(
                            question.copy(
                                options = question.options
                                    .moved(optionIndex, optionIndex - 1),
                            ),
                        )
                    },
                    onMoveDown = {
                        update(
                            question.copy(
                                options = question.options
                                    .moved(optionIndex, optionIndex + 1),
                            ),
                        )
                    },
                    onDelete = {
                        val remaining = question.options
                            .filterIndexed { i, _ -> i != optionIndex }
                        update(
                            question.copy(
                                options = remaining,
                                answer = if (question.answer in remaining) {
                                    question.answer
                                } else {
                                    ""
                                },
                            ),
                        )
                    },
                    deleteEnabled = question.options.size > 2,
                )
                Field(
                    value = option,
                    onValueChange = { text ->
                        update(
                            question.copy(
                                options = question.options
                                    .replaced(optionIndex, text),
                                // Renaming the correct option keeps
                                // the answer pointing at it.
                                answer = if (question.answer == option) {
                                    text
                                } else {
                                    question.answer
                                },
                            ),
                        )
                    },
                    label = stringResource(
                        R.string.cr_option_number, optionIndex + 1,
                    ),
                )
            }
        }
        if (question.options.size < 6) {
            AddButton(
                text = stringResource(R.string.cr_add_option),
                onClick = {
                    update(question.copy(options = question.options + ""))
                },
            )
        }
        val answerOptions = question.options.filter { it.isNotBlank() }
        if (answerOptions.isNotEmpty()) {
            ChipRow(
                options = answerOptions.map { it to it },
                selected = question.answer,
                onSelect = { update(question.copy(answer = it)) },
                label = stringResource(R.string.cr_correct_answer),
            )
        }
        Field(
            value = question.explanation,
            onValueChange = { update(question.copy(explanation = it)) },
            label = stringResource(R.string.cr_explanation),
            singleLine = false,
        )
        if (withLines) {
            Field(
                value = question.lineStart,
                onValueChange = { update(question.copy(lineStart = it)) },
                label = stringResource(R.string.cr_line_start),
            )
            Field(
                value = question.lineEnd,
                onValueChange = { update(question.copy(lineEnd = it)) },
                label = stringResource(R.string.cr_line_end),
            )
        }
    }
}

// ------------------------------------------------------------ vocabulary

@Composable
private fun VocabularyForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    EntryList(
        items = content.vocabEntries,
        addText = stringResource(R.string.cr_add_entry),
        newItem = { VocabEntryDraft() },
        onChange = { onChange(content.copy(vocabEntries = it)) },
        minItems = 1,
        label = { stringResource(R.string.cr_entry_number, it + 1) },
    ) { _, entry, update ->
        Field(
            value = entry.word,
            onValueChange = { update(entry.copy(word = it)) },
            label = stringResource(R.string.cr_vocab_word),
        )
        Field(
            value = entry.pronunciation,
            onValueChange = { update(entry.copy(pronunciation = it)) },
            label = stringResource(R.string.cr_pronunciation),
        )
        Field(
            value = entry.definition,
            onValueChange = { update(entry.copy(definition = it)) },
            label = stringResource(R.string.cr_definition),
            singleLine = false,
            minLines = 2,
        )
        Field(
            value = entry.example,
            onValueChange = { update(entry.copy(example = it)) },
            label = stringResource(R.string.cr_vocab_example),
            singleLine = false,
        )
    }
}

// --------------------------------------------------------------- formula

@Composable
private fun FormulaForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    Field(
        value = content.latex,
        onValueChange = { onChange(content.copy(latex = it)) },
        label = stringResource(R.string.cr_formula_latex),
        supportingText = stringResource(R.string.cr_formula_latex_supporting),
        singleLine = false,
    )
    EntryList(
        items = content.formulaVariables,
        addText = stringResource(R.string.cr_add_variable),
        newItem = { FormulaVariableDraft() },
        onChange = { onChange(content.copy(formulaVariables = it)) },
        label = { stringResource(R.string.cr_variable_number, it + 1) },
    ) { _, variable, update ->
        Field(
            value = variable.symbol,
            onValueChange = { update(variable.copy(symbol = it)) },
            label = stringResource(R.string.cr_variable_symbol),
        )
        Field(
            value = variable.meaning,
            onValueChange = { update(variable.copy(meaning = it)) },
            label = stringResource(R.string.cr_variable_meaning),
        )
    }
    Field(
        value = content.formulaExample,
        onValueChange = { onChange(content.copy(formulaExample = it)) },
        label = stringResource(R.string.cr_formula_example),
        singleLine = false,
        minLines = 2,
    )
}

// -------------------------------------------------------------- mind map

@Composable
private fun MindMapForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    Field(
        value = content.mindMapCenter,
        onValueChange = { onChange(content.copy(mindMapCenter = it)) },
        label = stringResource(R.string.cr_center_topic),
    )
    EntryList(
        items = content.mindMapBranches,
        addText = stringResource(R.string.cr_add_branch),
        newItem = { MindMapBranchDraft() },
        onChange = { onChange(content.copy(mindMapBranches = it)) },
        minItems = 1,
        label = { stringResource(R.string.cr_branch_number, it + 1) },
    ) { _, branch, update ->
        Field(
            value = branch.label,
            onValueChange = { update(branch.copy(label = it)) },
            label = stringResource(R.string.cr_branch_label),
        )
        LinesField(
            values = branch.children,
            onValuesChange = { update(branch.copy(children = it)) },
            label = stringResource(R.string.cr_branch_children),
            supportingText = stringResource(R.string.cr_one_per_line),
        )
    }
}

// -------------------------------------------------------------- scenario

@Composable
private fun ScenarioForm(
    content: BlockContentDraft,
    onChange: (BlockContentDraft) -> Unit,
) {
    Field(
        value = content.scenarioSituation,
        onValueChange = { onChange(content.copy(scenarioSituation = it)) },
        label = stringResource(R.string.cr_situation),
        singleLine = false,
        minLines = 3,
    )
    EntryList(
        items = content.scenarioChoices,
        addText = stringResource(R.string.cr_add_choice),
        newItem = { ScenarioChoiceDraft() },
        onChange = { onChange(content.copy(scenarioChoices = it)) },
        minItems = 2,
        label = { stringResource(R.string.cr_choice_number, it + 1) },
    ) { _, choice, update ->
        Field(
            value = choice.label,
            onValueChange = { update(choice.copy(label = it)) },
            label = stringResource(R.string.cr_choice_label),
        )
        Field(
            value = choice.outcome,
            onValueChange = { update(choice.copy(outcome = it)) },
            label = stringResource(R.string.cr_choice_outcome),
            singleLine = false,
            minLines = 2,
        )
        ChipRow(
            options = listOf(
                "" to stringResource(R.string.cr_none),
                "best" to stringResource(R.string.cr_verdict_best),
                "okay" to stringResource(R.string.cr_verdict_okay),
                "poor" to stringResource(R.string.cr_verdict_poor),
            ),
            selected = choice.verdict,
            onSelect = { update(choice.copy(verdict = it)) },
            label = stringResource(R.string.cr_verdict),
        )
    }
}
