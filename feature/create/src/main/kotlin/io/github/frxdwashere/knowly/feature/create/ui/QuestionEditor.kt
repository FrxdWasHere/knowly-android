package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.feature.create.EXAM_GRADE_TYPE_WIRES
import io.github.frxdwashere.knowly.feature.create.ExamQuestionDraft
import io.github.frxdwashere.knowly.feature.create.PairDraft
import io.github.frxdwashere.knowly.feature.create.QuestionDraft
import io.github.frxdwashere.knowly.feature.create.R
import io.github.frxdwashere.knowly.feature.create.WHY_CORRECT_TYPES
import io.github.frxdwashere.knowly.feature.create.WhyWrongDraft

internal val QUESTION_TYPE_WIRES: List<String> = listOf(
    "multiple-choice", "multiple-select", "true-false", "fill-blank",
    "short-answer", "flashcard", "matching", "ordering", "word-bank",
)

@Composable
internal fun questionTypeLabel(wire: String): String = stringResource(
    when (wire) {
        "multiple-choice" -> R.string.cr_type_multiple_choice
        "multiple-select" -> R.string.cr_type_multiple_select
        "true-false" -> R.string.cr_type_true_false
        "fill-blank" -> R.string.cr_type_fill_blank
        "short-answer" -> R.string.cr_type_short_answer
        "flashcard" -> R.string.cr_type_flashcard
        "matching" -> R.string.cr_type_matching
        "ordering" -> R.string.cr_type_ordering
        "word-bank" -> R.string.cr_type_word_bank
        else -> R.string.cr_type_unknown
    },
)

@Composable
internal fun blockTypeLabel(wire: String): String = stringResource(
    when (wire) {
        "markdown" -> R.string.cr_block_markdown
        "callout" -> R.string.cr_block_callout
        "example" -> R.string.cr_block_example
        "image" -> R.string.cr_block_image
        "checkpoint" -> R.string.cr_block_checkpoint
        "divider" -> R.string.cr_block_divider
        "activity" -> R.string.cr_block_activity
        "timeline" -> R.string.cr_block_timeline
        "worked-problem" -> R.string.cr_block_worked_problem
        "comparison-table" -> R.string.cr_block_comparison_table
        "flowchart" -> R.string.cr_block_flowchart
        "chart" -> R.string.cr_block_chart
        "reading-passage" -> R.string.cr_block_reading_passage
        "vocabulary" -> R.string.cr_block_vocabulary
        "formula" -> R.string.cr_block_formula
        "mind-map" -> R.string.cr_block_mind_map
        "scenario" -> R.string.cr_block_scenario
        else -> R.string.cr_type_unknown
    },
)

/**
 * One question, all nine types. Structured fields are edited
 * directly (options + correct marking, items in correct order,
 * pairs, blanks + pool); the canonical answer string is derived on
 * save, never hand-edited for structured types.
 */
@Composable
internal fun QuestionEditor(
    draft: QuestionDraft,
    index: Int,
    total: Int,
    onChange: (QuestionDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
) {
    var showTutor by remember(draft.id) { mutableStateOf(false) }
    var showMeta by remember(draft.id) { mutableStateOf(false) }
    val label = stringResource(R.string.cr_question_number, index + 1)
    KnowlyCard {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
            RowControls(
                label = "$label · ${questionTypeLabel(draft.type)}",
                canMoveUp = index > 0,
                canMoveDown = index < total - 1,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onDelete = onDelete,
            )
            ChipRow(
                options = QUESTION_TYPE_WIRES.map { it to questionTypeLabel(it) },
                selected = draft.type,
                onSelect = { type -> onChange(draft.withType(type)) },
                label = stringResource(R.string.cr_question_type),
            )
            Field(
                value = draft.question,
                onValueChange = { onChange(draft.copy(question = it)) },
                label = stringResource(R.string.cr_question_prompt),
                supportingText = when (draft.type) {
                    "fill-blank", "word-bank" ->
                        stringResource(R.string.cr_question_prompt_blank_supporting)
                    "flashcard" ->
                        stringResource(R.string.cr_question_prompt_flashcard_supporting)
                    else -> null
                },
                singleLine = false,
                minLines = 2,
            )
            QuestionBody(draft, onChange)
            ChipRow(
                options = listOf(
                    "easy" to stringResource(R.string.cr_difficulty_easy),
                    "medium" to stringResource(R.string.cr_difficulty_medium),
                    "hard" to stringResource(R.string.cr_difficulty_hard),
                ),
                selected = draft.difficulty,
                onSelect = { onChange(draft.copy(difficulty = it)) },
                label = stringResource(R.string.cr_question_difficulty),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                KnowlyButton(
                    text = stringResource(
                        if (showTutor) R.string.cr_hide_tutor
                        else R.string.cr_show_tutor,
                    ),
                    onClick = { showTutor = !showTutor },
                    variant = KnowlyButtonVariant.Ghost,
                    size = KnowlyControlSize.Small,
                )
                KnowlyButton(
                    text = stringResource(
                        if (showMeta) R.string.cr_hide_details
                        else R.string.cr_show_details,
                    ),
                    onClick = { showMeta = !showMeta },
                    variant = KnowlyButtonVariant.Ghost,
                    size = KnowlyControlSize.Small,
                )
                KnowlyButton(
                    text = stringResource(R.string.cr_duplicate),
                    onClick = onDuplicate,
                    variant = KnowlyButtonVariant.Ghost,
                    size = KnowlyControlSize.Small,
                )
            }
            if (showTutor) TutorEditor(draft, onChange)
            if (showMeta) {
                Field(
                    value = draft.explanation,
                    onValueChange = { onChange(draft.copy(explanation = it)) },
                    label = stringResource(R.string.cr_explanation),
                    singleLine = false,
                )
                Field(
                    value = draft.hint,
                    onValueChange = { onChange(draft.copy(hint = it)) },
                    label = stringResource(R.string.cr_hint),
                )
                Field(
                    value = draft.concept,
                    onValueChange = { onChange(draft.copy(concept = it)) },
                    label = stringResource(R.string.cr_concept),
                )
                TagsField(
                    values = draft.tags,
                    onValuesChange = { onChange(draft.copy(tags = it)) },
                    label = stringResource(R.string.cr_tags),
                )
            }
        }
    }
}

/** Switching type keeps shared text and seeds sane structured fields. */
private fun QuestionDraft.withType(type: String): QuestionDraft = copy(
    type = type,
    options = when {
        type == "true-false" -> listOf("true", "false")
        options.size < 2 || options == listOf("true", "false") ->
            listOf("", "", "", "")
        else -> options
    },
    answer = when {
        type == "true-false" && answer.trim().lowercase() !in setOf("true", "false") ->
            "true"
        else -> answer
    },
    items = items.ifEmpty { listOf("", "") },
    pairs = pairs.ifEmpty { listOf(PairDraft(), PairDraft()) },
    blanks = blanks.ifEmpty { listOf("") },
    wordBank = wordBank.ifEmpty { listOf("", "", "") },
)

@Composable
private fun QuestionBody(
    draft: QuestionDraft,
    onChange: (QuestionDraft) -> Unit,
) {
    when (draft.type) {
        "multiple-choice" -> OptionsEditor(
            draft = draft,
            multiSelect = false,
            onChange = onChange,
        )
        "multiple-select" -> OptionsEditor(
            draft = draft,
            multiSelect = true,
            onChange = onChange,
        )
        "true-false" -> ChipRow(
            options = listOf(
                "true" to stringResource(R.string.cr_true),
                "false" to stringResource(R.string.cr_false),
            ),
            selected = draft.answer.trim().lowercase(),
            onSelect = { onChange(draft.copy(answer = it)) },
            label = stringResource(R.string.cr_correct_answer),
        )
        "fill-blank", "short-answer", "flashcard" -> Field(
            value = draft.answer,
            onValueChange = { onChange(draft.copy(answer = it)) },
            label = stringResource(
                if (draft.type == "flashcard") R.string.cr_flashcard_back
                else R.string.cr_correct_answer,
            ),
            singleLine = draft.type != "flashcard",
            minLines = if (draft.type == "flashcard") 2 else 1,
        )
        "ordering" -> StringListEditor(
            values = draft.items,
            onValuesChange = { onChange(draft.copy(items = it)) },
            itemLabel = { stringResource(R.string.cr_ordering_item, it + 1) },
            addText = stringResource(R.string.cr_add_item),
            supportingText = stringResource(R.string.cr_ordering_supporting),
            minItems = 2,
        )
        "matching" -> MatchingEditor(draft, onChange)
        "word-bank" -> {
            StringListEditor(
                values = draft.blanks,
                onValuesChange = { onChange(draft.copy(blanks = it)) },
                itemLabel = { stringResource(R.string.cr_wordbank_blank, it + 1) },
                addText = stringResource(R.string.cr_add_blank),
                supportingText = stringResource(R.string.cr_wordbank_blanks_supporting),
                minItems = 1,
            )
            StringListEditor(
                values = draft.wordBank,
                onValuesChange = { onChange(draft.copy(wordBank = it)) },
                itemLabel = { stringResource(R.string.cr_wordbank_entry, it + 1) },
                addText = stringResource(R.string.cr_add_word),
                supportingText = stringResource(R.string.cr_wordbank_pool_supporting),
                minItems = 1,
            )
        }
        else -> Text(
            text = stringResource(R.string.cr_unknown_question_type, draft.type),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
    }
}

@Composable
private fun OptionsEditor(
    draft: QuestionDraft,
    multiSelect: Boolean,
    onChange: (QuestionDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        Text(
            text = stringResource(
                if (multiSelect) R.string.cr_options_multi_supporting
                else R.string.cr_options_supporting,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        draft.options.forEachIndexed { index, option ->
            val isCorrect = if (multiSelect) {
                option.isNotBlank() && option in draft.correctOptions
            } else {
                option.isNotBlank() && option == draft.answer
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Field(
                        value = option,
                        onValueChange = { newValue ->
                            // Renaming an option renames its references:
                            // correct marking and whyWrong stay attached
                            // to the content, never to a position.
                            onChange(
                                draft.copy(
                                    options = draft.options.replaced(index, newValue),
                                    answer = if (!multiSelect && draft.answer == option) {
                                        newValue
                                    } else {
                                        draft.answer
                                    },
                                    correctOptions = draft.correctOptions.map {
                                        if (it == option) newValue else it
                                    },
                                    tutorWhyWrong = draft.tutorWhyWrong.map {
                                        if (it.option == option) {
                                            it.copy(option = newValue)
                                        } else {
                                            it
                                        }
                                    },
                                ),
                            )
                        },
                        label = stringResource(R.string.cr_option_number, index + 1),
                    )
                }
                KnowlyButton(
                    text = stringResource(
                        if (isCorrect) R.string.cr_marked_correct
                        else R.string.cr_mark_correct,
                    ),
                    onClick = {
                        if (multiSelect) {
                            val correct = if (option in draft.correctOptions) {
                                draft.correctOptions - option
                            } else {
                                draft.correctOptions + option
                            }
                            onChange(draft.copy(correctOptions = correct))
                        } else {
                            onChange(draft.copy(answer = option))
                        }
                    },
                    variant = if (isCorrect) {
                        KnowlyButtonVariant.Primary
                    } else {
                        KnowlyButtonVariant.Secondary
                    },
                    size = KnowlyControlSize.Small,
                    enabled = option.isNotBlank(),
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            AddButton(
                text = stringResource(R.string.cr_add_option),
                onClick = {
                    if (draft.options.size < 6 || !multiSelect) {
                        onChange(draft.copy(options = draft.options + ""))
                    }
                },
            )
            if (draft.options.size > 2) {
                KnowlyButton(
                    text = stringResource(R.string.cr_remove_last_option),
                    onClick = {
                        val removed = draft.options.last()
                        onChange(
                            draft.copy(
                                options = draft.options.dropLast(1),
                                answer = if (draft.answer == removed) "" else draft.answer,
                                correctOptions = draft.correctOptions - removed,
                                tutorWhyWrong = draft.tutorWhyWrong
                                    .filterNot { it.option == removed },
                            ),
                        )
                    },
                    variant = KnowlyButtonVariant.Ghost,
                    size = KnowlyControlSize.Small,
                )
            }
        }
    }
}

@Composable
private fun StringListEditor(
    values: List<String>,
    onValuesChange: (List<String>) -> Unit,
    itemLabel: @Composable (Int) -> String,
    addText: String,
    supportingText: String? = null,
    minItems: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
        values.forEachIndexed { index, value ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Field(
                        value = value,
                        onValueChange = {
                            onValuesChange(values.replaced(index, it))
                        },
                        label = itemLabel(index),
                    )
                }
                KnowlyButton(
                    text = stringResource(R.string.cr_remove),
                    onClick = {
                        onValuesChange(values.filterIndexed { i, _ -> i != index })
                    },
                    variant = KnowlyButtonVariant.Ghost,
                    size = KnowlyControlSize.Small,
                    enabled = values.size > minItems,
                )
            }
        }
        AddButton(text = addText, onClick = { onValuesChange(values + "") })
    }
}

@Composable
private fun MatchingEditor(
    draft: QuestionDraft,
    onChange: (QuestionDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        draft.pairs.forEachIndexed { index, pair ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Field(
                        value = pair.left,
                        onValueChange = {
                            onChange(
                                draft.copy(
                                    pairs = draft.pairs.replaced(
                                        index, pair.copy(left = it),
                                    ),
                                ),
                            )
                        },
                        label = stringResource(R.string.cr_pair_left, index + 1),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Field(
                        value = pair.right,
                        onValueChange = {
                            onChange(
                                draft.copy(
                                    pairs = draft.pairs.replaced(
                                        index, pair.copy(right = it),
                                    ),
                                ),
                            )
                        },
                        label = stringResource(R.string.cr_pair_right, index + 1),
                    )
                }
                KnowlyButton(
                    text = stringResource(R.string.cr_remove),
                    onClick = {
                        onChange(
                            draft.copy(
                                pairs = draft.pairs
                                    .filterIndexed { i, _ -> i != index },
                            ),
                        )
                    },
                    variant = KnowlyButtonVariant.Ghost,
                    size = KnowlyControlSize.Small,
                    enabled = draft.pairs.size > 2,
                )
            }
        }
        AddButton(
            text = stringResource(R.string.cr_add_pair),
            onClick = { onChange(draft.copy(pairs = draft.pairs + PairDraft())) },
        )
    }
}

@Composable
private fun TutorEditor(
    draft: QuestionDraft,
    onChange: (QuestionDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        Text(
            text = stringResource(R.string.cr_tutor_supporting),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        Field(
            value = draft.tutorSimple,
            onValueChange = { onChange(draft.copy(tutorSimple = it)) },
            label = stringResource(R.string.cr_tutor_simple),
            singleLine = false,
        )
        if (draft.type in WHY_CORRECT_TYPES) {
            Field(
                value = draft.tutorWhyCorrect,
                onValueChange = { onChange(draft.copy(tutorWhyCorrect = it)) },
                label = stringResource(R.string.cr_tutor_why_correct),
                singleLine = false,
            )
            // One whyWrong row per incorrect option, keyed by content.
            val incorrect = incorrectOptions(draft)
            incorrect.forEach { option ->
                val entry = draft.tutorWhyWrong.firstOrNull { it.option == option }
                Field(
                    value = entry?.why ?: "",
                    onValueChange = { why ->
                        val updated = draft.tutorWhyWrong
                            .filterNot { it.option == option } +
                            WhyWrongDraft(option, why)
                        onChange(draft.copy(tutorWhyWrong = updated))
                    },
                    label = stringResource(R.string.cr_tutor_why_wrong, option),
                    singleLine = false,
                )
            }
        }
        Field(
            value = draft.tutorMnemonic,
            onValueChange = { onChange(draft.copy(tutorMnemonic = it)) },
            label = stringResource(R.string.cr_tutor_mnemonic),
        )
        Field(
            value = draft.tutorExample,
            onValueChange = { onChange(draft.copy(tutorExample = it)) },
            label = stringResource(R.string.cr_tutor_example),
            singleLine = false,
        )
    }
}

private fun incorrectOptions(draft: QuestionDraft): List<String> = when (draft.type) {
    "multiple-choice" ->
        draft.options.filter { it.isNotBlank() && it != draft.answer }
    "multiple-select" ->
        draft.options.filter { it.isNotBlank() && it !in draft.correctOptions }
    "true-false" -> listOf(
        if (draft.answer.trim().lowercase() == "true") "false" else "true",
    )
    else -> emptyList()
}

/** A pool of questions with add/reorder/delete/duplicate. */
@Composable
internal fun QuestionPoolEditor(
    questions: List<QuestionDraft>,
    onChange: (List<QuestionDraft>) -> Unit,
    addText: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        questions.forEachIndexed { index, question ->
            key(question.id) {
            QuestionEditor(
                draft = question,
                index = index,
                total = questions.size,
                onChange = { onChange(questions.replaced(index, it)) },
                onMoveUp = { onChange(questions.moved(index, index - 1)) },
                onMoveDown = { onChange(questions.moved(index, index + 1)) },
                onDelete = {
                    onChange(questions.filterIndexed { i, _ -> i != index })
                },
                onDuplicate = {
                    val copy = question.copy(
                        id = io.github.frxdwashere.knowly.feature.create
                            .newLocalId("q"),
                    )
                    onChange(
                        questions.toMutableList()
                            .also { it.add(index + 1, copy) },
                    )
                },
            )
            }
        }
        AddButton(
            text = addText,
            onClick = { onChange(questions + QuestionDraft()) },
        )
    }
}


/**
 * Lazy variant of [QuestionPoolEditor] for top-level editor pages:
 * each question is its own LazyColumn item with a stable key, so a
 * 100+ question deck only composes the questions on screen. The
 * Column version above remains for pools nested inside a card
 * (course lessons/assessments).
 */
internal fun LazyListScope.questionPoolItems(
    questions: List<QuestionDraft>,
    onChange: (List<QuestionDraft>) -> Unit,
    addTextRes: Int,
) {
    items(
        count = questions.size,
        key = { index -> "question-${questions[index].id}" },
    ) { index ->
        val question = questions[index]
        QuestionEditor(
            draft = question,
            index = index,
            total = questions.size,
            onChange = { onChange(questions.replaced(index, it)) },
            onMoveUp = { onChange(questions.moved(index, index - 1)) },
            onMoveDown = { onChange(questions.moved(index, index + 1)) },
            onDelete = {
                onChange(questions.filterIndexed { i, _ -> i != index })
            },
            onDuplicate = {
                val copy = question.copy(
                    id = io.github.frxdwashere.knowly.feature.create
                        .newLocalId("q"),
                )
                onChange(
                    questions.toMutableList()
                        .also { it.add(index + 1, copy) },
                )
            },
        )
    }
    item(key = "add-question") {
        AddButton(
            text = stringResource(addTextRes),
            onClick = { onChange(questions + QuestionDraft()) },
        )
    }
}

/**
 * One preserved exam-grade question. Type + shared fields edit
 * natively; structured payloads (parts/grid/rubric/table/chart)
 * are preserved verbatim in the draft's raw JSON and never shown
 * as JSON. Options edit one-per-line when the type carries them.
 */
@Composable
internal fun ExamQuestionEditor(
    draft: ExamQuestionDraft,
    index: Int,
    total: Int,
    onChange: (ExamQuestionDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val typeLabel = ExamQuestionType.fromWireName(draft.type)?.label
        ?: draft.type
    KnowlyCard {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
            RowControls(
                label = stringResource(R.string.cr_question_number, index + 1) +
                    " · " + typeLabel,
                canMoveUp = index > 0,
                canMoveDown = index < total - 1,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onDelete = onDelete,
            )
            ChipRow(
                options = EXAM_GRADE_TYPE_WIRES.map { wire ->
                    wire to (ExamQuestionType.fromWireName(wire)?.label ?: wire)
                },
                selected = draft.type,
                onSelect = { onChange(draft.copy(type = it)) },
                label = stringResource(R.string.cr_question_type),
            )
            Field(
                value = draft.question,
                onValueChange = { onChange(draft.copy(question = it)) },
                label = stringResource(R.string.cr_question_prompt),
                singleLine = false,
                minLines = 2,
            )
            Field(
                value = draft.stimulus,
                onValueChange = { onChange(draft.copy(stimulus = it)) },
                label = stringResource(R.string.cr_exam_stimulus),
                singleLine = false,
            )
            Field(
                value = draft.answer,
                onValueChange = { onChange(draft.copy(answer = it)) },
                label = stringResource(R.string.cr_exam_answer),
                singleLine = false,
            )
            Field(
                value = draft.options.joinToString("\n"),
                onValueChange = { text ->
                    onChange(
                        draft.copy(
                            options = text.lines()
                                .map { it.trim() }
                                .filter { it.isNotEmpty() },
                        ),
                    )
                },
                label = stringResource(R.string.cr_exam_options),
                singleLine = false,
            )
            Field(
                value = draft.correctOptions.joinToString("\n"),
                onValueChange = { text ->
                    onChange(
                        draft.copy(
                            correctOptions = text.lines()
                                .map { it.trim() }
                                .filter { it.isNotEmpty() },
                        ),
                    )
                },
                label = stringResource(R.string.cr_exam_correct_options),
                singleLine = false,
            )
            ChipRow(
                options = listOf(
                    "easy" to stringResource(R.string.cr_difficulty_easy),
                    "medium" to stringResource(R.string.cr_difficulty_medium),
                    "hard" to stringResource(R.string.cr_difficulty_hard),
                ),
                selected = draft.difficulty,
                onSelect = { onChange(draft.copy(difficulty = it)) },
                label = stringResource(R.string.cr_question_difficulty),
            )
            Field(
                value = draft.explanation,
                onValueChange = { onChange(draft.copy(explanation = it)) },
                label = stringResource(R.string.cr_explanation),
                singleLine = false,
            )
            Field(
                value = draft.concept,
                onValueChange = { onChange(draft.copy(concept = it)) },
                label = stringResource(R.string.cr_concept),
            )
            Field(
                value = draft.hint,
                onValueChange = { onChange(draft.copy(hint = it)) },
                label = stringResource(R.string.cr_hint),
            )
        }
    }
}
