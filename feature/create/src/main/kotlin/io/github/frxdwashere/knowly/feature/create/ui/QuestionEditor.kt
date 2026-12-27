package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.model.ASSERTION_REASON_VERDICTS
import io.github.frxdwashere.knowly.core.model.QuestionSurface
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.feature.create.ChecklistDraft
import io.github.frxdwashere.knowly.feature.create.EXAM_GRADE_TYPE_WIRES
import io.github.frxdwashere.knowly.feature.create.ExamPartDraft
import io.github.frxdwashere.knowly.feature.create.ExamQuestionDraft
import io.github.frxdwashere.knowly.feature.create.ExamTableRowDraft
import io.github.frxdwashere.knowly.feature.create.PairDraft
import io.github.frxdwashere.knowly.feature.create.QuestionDraft
import io.github.frxdwashere.knowly.feature.create.R
import io.github.frxdwashere.knowly.feature.create.RubricDraft
import io.github.frxdwashere.knowly.feature.create.WHY_CORRECT_TYPES
import io.github.frxdwashere.knowly.feature.create.WhyWrongDraft
import io.github.frxdwashere.knowly.feature.create.newLocalId
import io.github.frxdwashere.knowly.feature.create.seededExamPayload

/**
 * Native pool-editor type wires (unification step 3, editor
 * surface): derived from the registry capability flags so the
 * editor can never drift from the types it supports, kept in
 * [QuestionType] declaration order — the order the editor has always shown.
 */
internal val QUESTION_TYPE_WIRES: List<String> =
    QuestionTypeRegistry
        .typesFor(QuestionSurface.NATIVE_POOL_EDITOR)
        .sortedBy { it.native!!.ordinal }
        .map { it.wireName }

/**
 * Registry label for an exam-grade wire, or null for a native or
 * unknown wire. The Forge preview breakdown spans the preserved
 * pool, so its labels must too: a native-only map collapsed every
 * exam-grade type to the generic "Question" line.
 */
internal fun examGradeTypeLabel(wire: String, filipino: Boolean): String? =
    QuestionTypeRegistry.fromWireName(wire)
        ?.takeIf { it.examGrade }
        ?.label(filipino)

@Composable
internal fun questionTypeLabel(wire: String): String {
    val language = LocalConfiguration.current.locales[0].language
    val filipino = language.startsWith("fil") || language.startsWith("tl")
    examGradeTypeLabel(wire, filipino)?.let { return it }
    return stringResource(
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
}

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
    stableDraft: StableQuestionDraft,
    index: Int,
    total: Int,
    onChange: (QuestionDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
) {
    // Unwrapped once; see StableDrafts for why the parameter is
    // wrapped (skippable rows while typing in a sibling).
    val draft = stableDraft.draft
    var showTutor by remember(draft.id) { mutableStateOf(false) }
    var showMeta by remember(draft.id) { mutableStateOf(false) }
    val label = stringResource(R.string.cr_question_number, index + 1)
    KnowlyCard(
        variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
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
            ButtonRow {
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
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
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
        ButtonRow {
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
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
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
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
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
    // Latest-pool holders for the stable row callbacks; see
    // StableDrafts. This Column still recomposes per keystroke
    // (its parameters are the pool itself), but each untouched
    // row below now skips.
    val questionsState = rememberUpdatedState(questions)
    val onChangeState = rememberUpdatedState(onChange)
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        questions.forEachIndexed { index, question ->
            key(question.id) {
            val callbacks = rememberPoolRowCallbacks(
                index = index,
                itemsState = questionsState,
                onChangeState = onChangeState,
                duplicate = ::duplicateQuestionAt,
            )
            QuestionEditor(
                stableDraft = StableQuestionDraft(question),
                index = index,
                total = questions.size,
                onChange = callbacks.onChange,
                onMoveUp = callbacks.onMoveUp,
                onMoveDown = callbacks.onMoveDown,
                onDelete = callbacks.onDelete,
                onDuplicate = callbacks.onDuplicate!!,
            )
            }
        }
        val onAdd = remember {
            { onChangeState.value(questionsState.value + QuestionDraft()) }
        }
        AddButton(text = addText, onClick = onAdd)
    }
}

/** Duplicate the question at [index] with a fresh id, in place. */
internal fun duplicateQuestionAt(
    questions: List<QuestionDraft>,
    index: Int,
): List<QuestionDraft> {
    val question = questions.getOrNull(index) ?: return questions
    val copy = question.copy(id = newLocalId("q"))
    return questions.toMutableList().also { it.add(index + 1, copy) }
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
        contentType = { "question-editor-row" },
    ) { index ->
        val question = questions[index]
        // Item content still runs per keystroke (it captures the
        // pool), but it only refreshes the latest-state holders;
        // the row itself skips unless its own draft changed.
        val questionsState = rememberUpdatedState(questions)
        val onChangeState = rememberUpdatedState(onChange)
        val callbacks = rememberPoolRowCallbacks(
            index = index,
            itemsState = questionsState,
            onChangeState = onChangeState,
            duplicate = ::duplicateQuestionAt,
        )
        QuestionEditor(
            stableDraft = StableQuestionDraft(question),
            index = index,
            total = questions.size,
            onChange = callbacks.onChange,
            onMoveUp = callbacks.onMoveUp,
            onMoveDown = callbacks.onMoveDown,
            onDelete = callbacks.onDelete,
            onDuplicate = callbacks.onDuplicate!!,
        )
    }
    item(key = "add-question", contentType = "add-question") {
        val questionsState = rememberUpdatedState(questions)
        val onChangeState = rememberUpdatedState(onChange)
        val onAdd = remember {
            { onChangeState.value(questionsState.value + QuestionDraft()) }
        }
        AddButton(text = stringResource(addTextRes), onClick = onAdd)
    }
}

/**
 * One exam-grade question — a checkpoint-pool item (20 types) or
 * an exam-paper item (all 29, via [typeWires]). Every structured
 * payload edits natively: marks, options/correct marking, items,
 * pairs, blanks/word bank, stimulus table/chart, numeric,
 * rubric, parts, assertion/reason + verdict, diagram, grid cells,
 * checklist and tier 2. Any edit marks the payload loaded, so
 * the typed fields overlay the stored JSON on save (unknown
 * future fields still survive verbatim; nothing shows as JSON).
 */
@Composable
internal fun ExamQuestionEditor(
    stableDraft: StableExamQuestionDraft,
    index: Int,
    total: Int,
    onChange: (ExamQuestionDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    typeWires: StableList<String> = StableList(EXAM_GRADE_TYPE_WIRES),
    onDuplicate: (() -> Unit)? = null,
    /** Exam-paper only: (section index, label) for every section
     * this question can move to — all sections except its own.
     * Empty with a non-null [onMoveToSection] means the paper has
     * a single section, so a hint is shown instead of chips.
     * Checkpoint-pool editors pass neither and show nothing. */
    sectionMoveTargets: StableList<Pair<Int, String>> =
        StableList(emptyList()),
    onMoveToSection: ((Int) -> Unit)? = null,
) {
    val draft = stableDraft.draft
    var showTutor by remember(draft.id) { mutableStateOf(false) }
    var showMeta by remember(draft.id) { mutableStateOf(false) }
    // Registry labels: EN matches the old ExamQuestionType.label,
    // FIL no longer leaks English; unknown wires echo themselves.
    val language = LocalConfiguration.current.locales[0].language
    val filipino = language.startsWith("fil") || language.startsWith("tl")
    val typeLabel = QuestionTypeRegistry.fromWireName(draft.type)
        ?.label(filipino) ?: draft.type
    // Every edit through this form authors the typed payload.
    fun emit(updated: ExamQuestionDraft) =
        onChange(updated.copy(payloadLoaded = true))
    KnowlyCard(
        variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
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
                options = typeWires.items.map { wire ->
                    wire to (QuestionTypeRegistry.fromWireName(wire)
                        ?.label(filipino) ?: wire)
                },
                selected = draft.type,
                onSelect = { emit(draft.seededExamPayload(it)) },
                label = stringResource(R.string.cr_question_type),
            )
            Field(
                value = draft.question,
                onValueChange = { emit(draft.copy(question = it)) },
                label = stringResource(R.string.cr_question_prompt),
                supportingText = when (draft.type) {
                    "fill-blank", "word-bank" ->
                        stringResource(
                            R.string.cr_question_prompt_blank_supporting,
                        )
                    else -> null
                },
                singleLine = false,
                minLines = 2,
            )
            ExamPayloadEditor(draft, ::emit)
            Field(
                value = draft.points,
                onValueChange = { emit(draft.copy(points = it)) },
                label = stringResource(R.string.cr_exam_marks),
                supportingText = stringResource(
                    R.string.cr_exam_marks_supporting,
                ),
            )
            ChipRow(
                options = listOf(
                    "easy" to stringResource(R.string.cr_difficulty_easy),
                    "medium" to stringResource(R.string.cr_difficulty_medium),
                    "hard" to stringResource(R.string.cr_difficulty_hard),
                ),
                selected = draft.difficulty,
                onSelect = { emit(draft.copy(difficulty = it)) },
                label = stringResource(R.string.cr_question_difficulty),
            )
            ButtonRow {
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
                if (onDuplicate != null) {
                    KnowlyButton(
                        text = stringResource(R.string.cr_duplicate),
                        onClick = onDuplicate,
                        variant = KnowlyButtonVariant.Ghost,
                        size = KnowlyControlSize.Small,
                    )
                }
            }
            if (onMoveToSection != null) {
                if (sectionMoveTargets.items.isEmpty()) {
                    Text(
                        text = stringResource(
                            R.string.cr_exam_move_to_section_single,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current
                            .mutedForeground,
                    )
                } else {
                    // No chip is ever "selected": tapping one moves
                    // the question to the end of that section (see
                    // moveExamQuestion); marks/payload are untouched.
                    ChipRow(
                        options = sectionMoveTargets.items.map {
                            (sectionIndex, label) ->
                            sectionIndex.toString() to label
                        },
                        selected = "",
                        onSelect = { value ->
                            value.toIntOrNull()
                                ?.let(onMoveToSection)
                        },
                        label = stringResource(
                            R.string.cr_exam_move_to_section,
                        ),
                    )
                    Text(
                        text = stringResource(
                            R.string
                                .cr_exam_move_to_section_supporting,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current
                            .mutedForeground,
                    )
                }
            }
            if (showMeta) {
                Field(
                    value = draft.explanation,
                    onValueChange = { emit(draft.copy(explanation = it)) },
                    label = stringResource(R.string.cr_explanation),
                    singleLine = false,
                )
                Field(
                    value = draft.incorrectExplanation,
                    onValueChange = {
                        emit(draft.copy(incorrectExplanation = it))
                    },
                    label = stringResource(
                        R.string.cr_exam_incorrect_explanation,
                    ),
                    singleLine = false,
                )
                Field(
                    value = draft.concept,
                    onValueChange = { emit(draft.copy(concept = it)) },
                    label = stringResource(R.string.cr_concept),
                )
                Field(
                    value = draft.hint,
                    onValueChange = { emit(draft.copy(hint = it)) },
                    label = stringResource(R.string.cr_hint),
                )
                TagsField(
                    values = draft.tags,
                    onValuesChange = { emit(draft.copy(tags = it)) },
                    label = stringResource(R.string.cr_tags),
                )
            }
            if (showTutor) {
                Field(
                    value = draft.tutorSimple,
                    onValueChange = { emit(draft.copy(tutorSimple = it)) },
                    label = stringResource(R.string.cr_tutor_simple),
                    singleLine = false,
                )
                Field(
                    value = draft.tutorWhyCorrect,
                    onValueChange = {
                        emit(draft.copy(tutorWhyCorrect = it))
                    },
                    label = stringResource(R.string.cr_tutor_why_correct),
                    singleLine = false,
                )
                draft.options.filter {
                    it.isNotBlank() && it.trim() != draft.answer.trim()
                }.forEach { option ->
                    val entry = draft.tutorWhyWrong
                        .firstOrNull { it.option == option.trim() }
                    Field(
                        value = entry?.why ?: "",
                        onValueChange = { why ->
                            val updated = draft.tutorWhyWrong.filterNot {
                                it.option == option.trim()
                            } + WhyWrongDraft(option.trim(), why)
                            emit(draft.copy(tutorWhyWrong = updated))
                        },
                        label = stringResource(
                            R.string.cr_tutor_why_wrong, option.trim(),
                        ),
                        singleLine = false,
                    )
                }
                Field(
                    value = draft.tutorMnemonic,
                    onValueChange = {
                        emit(draft.copy(tutorMnemonic = it))
                    },
                    label = stringResource(R.string.cr_tutor_mnemonic),
                )
                Field(
                    value = draft.tutorExample,
                    onValueChange = { emit(draft.copy(tutorExample = it)) },
                    label = stringResource(R.string.cr_tutor_example),
                    singleLine = false,
                )
            }
        }
    }
}

/** Type-specific payload form; shared fields live in the caller. */
@Composable
private fun ExamPayloadEditor(
    draft: ExamQuestionDraft,
    emit: (ExamQuestionDraft) -> Unit,
) {
    val stimulusRequired = draft.type in setOf(
        "passage-set", "case-set", "source-analysis",
    )
    if (draft.type !in setOf("flashcard")) {
        Field(
            value = draft.stimulus,
            onValueChange = { emit(draft.copy(stimulus = it)) },
            label = stringResource(
                if (stimulusRequired) {
                    R.string.cr_exam_stimulus_required
                } else {
                    R.string.cr_exam_stimulus
                },
            ),
            singleLine = false,
        )
    }
    when (draft.type) {
        "multiple-choice", "error-spotting", "odd-one-out",
        "confidence-mc", "table-interpretation", "chart-reading",
        "two-tier",
        -> {
            if (draft.type == "table-interpretation") {
                ExamTableEditor(draft, emit)
            }
            if (draft.type == "chart-reading") {
                ExamChartEditor(draft, emit)
            }
            ExamOptionsEditor(draft, emit, multiSelect = false)
            if (draft.type == "two-tier") {
                Field(
                    value = draft.tier2Question,
                    onValueChange = {
                        emit(draft.copy(tier2Question = it))
                    },
                    label = stringResource(R.string.cr_exam_tier2_question),
                    singleLine = false,
                )
                LinesField(
                    values = draft.tier2Options,
                    onValuesChange = {
                        emit(draft.copy(tier2Options = it))
                    },
                    label = stringResource(R.string.cr_exam_tier2_options),
                )
                val tier2Options = draft.tier2Options
                    .map { it.trim() }.filter { it.isNotEmpty() }
                if (tier2Options.isNotEmpty()) {
                    ChipRow(
                        options = tier2Options.map { it to it },
                        selected = draft.tier2Answer.trim(),
                        onSelect = {
                            emit(draft.copy(tier2Answer = it))
                        },
                        label = stringResource(
                            R.string.cr_exam_tier2_answer,
                        ),
                    )
                }
            }
        }
        "multiple-select" -> ExamOptionsEditor(draft, emit, multiSelect = true)
        "true-false" -> ChipRow(
            options = listOf(
                "true" to stringResource(R.string.cr_true),
                "false" to stringResource(R.string.cr_false),
            ),
            selected = draft.answer.trim().lowercase(),
            onSelect = { emit(draft.copy(answer = it)) },
            label = stringResource(R.string.cr_correct_answer),
        )
        "fill-blank", "short-answer", "flashcard",
        "sentence-correction", "short-response", "essay",
        -> {
            Field(
                value = draft.answer,
                onValueChange = { emit(draft.copy(answer = it)) },
                label = stringResource(
                    when (draft.type) {
                        "flashcard" -> R.string.cr_flashcard_back
                        "short-response", "essay" ->
                            R.string.cr_exam_model_answer
                        else -> R.string.cr_correct_answer
                    },
                ),
                singleLine = false,
                minLines = 2,
            )
            if (draft.type == "short-response" || draft.type == "essay") {
                ExamRubricEditor(draft, emit)
            }
        }
        "ordering", "ranking" -> LinesField(
            values = draft.items,
            onValuesChange = { emit(draft.copy(items = it)) },
            label = stringResource(R.string.cr_exam_items),
            supportingText = stringResource(
                R.string.cr_ordering_supporting,
            ),
        )
        "matching", "diagram-labelling" -> {
            if (draft.type == "diagram-labelling") {
                Field(
                    value = draft.diagram,
                    onValueChange = { emit(draft.copy(diagram = it)) },
                    label = stringResource(R.string.cr_exam_diagram),
                    singleLine = false,
                )
            }
            ExamPairsEditor(draft, emit)
        }
        "word-bank", "cloze-passage" -> {
            LinesField(
                values = draft.blanks,
                onValuesChange = { emit(draft.copy(blanks = it)) },
                label = stringResource(R.string.cr_exam_blanks),
                supportingText = stringResource(
                    R.string.cr_wordbank_blanks_supporting,
                ),
            )
            if (draft.type == "word-bank") {
                LinesField(
                    values = draft.wordBank,
                    onValuesChange = { emit(draft.copy(wordBank = it)) },
                    label = stringResource(R.string.cr_exam_word_bank),
                    supportingText = stringResource(
                        R.string.cr_wordbank_pool_supporting,
                    ),
                )
            }
        }
        "passage-set", "case-set", "source-analysis", "multi-part" ->
            ExamPartsEditor(draft, emit)
        "computation" -> {
            Field(
                value = draft.numericValue,
                onValueChange = { emit(draft.copy(numericValue = it)) },
                label = stringResource(R.string.cr_exam_numeric_value),
            )
            Field(
                value = draft.numericTolerance,
                onValueChange = {
                    emit(draft.copy(numericTolerance = it))
                },
                label = stringResource(
                    R.string.cr_exam_numeric_tolerance,
                ),
            )
            Field(
                value = draft.numericUnit,
                onValueChange = { emit(draft.copy(numericUnit = it)) },
                label = stringResource(R.string.cr_exam_numeric_unit),
            )
        }
        "assertion-reason" -> {
            Field(
                value = draft.assertion,
                onValueChange = { emit(draft.copy(assertion = it)) },
                label = stringResource(R.string.cr_exam_assertion),
                singleLine = false,
            )
            Field(
                value = draft.reason,
                onValueChange = { emit(draft.copy(reason = it)) },
                label = stringResource(R.string.cr_exam_reason),
                singleLine = false,
            )
            ChipRow(
                options = ASSERTION_REASON_VERDICTS.map { it to it },
                selected = draft.answer.trim(),
                onSelect = { emit(draft.copy(answer = it)) },
                label = stringResource(R.string.cr_exam_verdict),
            )
        }
        "grid-selection" -> ExamGridEditor(draft, emit)
        "practical-task" -> ExamChecklistEditor(draft, emit)
        else -> Text(
            text = stringResource(
                R.string.cr_unknown_question_type, draft.type,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
    }
}

@Composable
private fun ExamOptionsEditor(
    draft: ExamQuestionDraft,
    emit: (ExamQuestionDraft) -> Unit,
    multiSelect: Boolean,
) {
    LinesField(
        values = draft.options,
        onValuesChange = { emit(draft.copy(options = it)) },
        label = stringResource(R.string.cr_exam_options_lines),
    )
    val options = draft.options.map { it.trim() }
        .filter { it.isNotEmpty() }
    if (options.isEmpty()) return
    if (multiSelect) {
        MultiChipRow(
            options = options.map { it to it },
            selected = draft.correctOptions.map { it.trim() }.toSet(),
            onToggle = { option ->
                val correct = draft.correctOptions
                    .map { it.trim() }.filter { it.isNotEmpty() }
                emit(
                    draft.copy(
                        correctOptions = if (option in correct) {
                            correct - option
                        } else {
                            correct + option
                        },
                    ),
                )
            },
            label = stringResource(R.string.cr_exam_correct_options_label),
        )
    } else {
        ChipRow(
            options = options.map { it to it },
            selected = draft.answer.trim(),
            onSelect = { emit(draft.copy(answer = it)) },
            label = stringResource(R.string.cr_correct_answer),
        )
    }
}

@Composable
private fun ExamPairsEditor(
    draft: ExamQuestionDraft,
    emit: (ExamQuestionDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        draft.pairs.forEachIndexed { index, pair ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Field(
                        value = pair.left,
                        onValueChange = {
                            emit(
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
                            emit(
                                draft.copy(
                                    pairs = draft.pairs.replaced(
                                        index, pair.copy(right = it),
                                    ),
                                ),
                            )
                        },
                        label = stringResource(
                            R.string.cr_pair_right, index + 1,
                        ),
                    )
                }
                KnowlyButton(
                    text = stringResource(R.string.cr_remove),
                    onClick = {
                        emit(
                            draft.copy(
                                pairs = draft.pairs.filterIndexed { i, _ ->
                                    i != index
                                },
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
            onClick = { emit(draft.copy(pairs = draft.pairs + PairDraft())) },
        )
    }
}

@Composable
private fun ExamTableEditor(
    draft: ExamQuestionDraft,
    emit: (ExamQuestionDraft) -> Unit,
) {
    LinesField(
        values = draft.tableColumns,
        onValuesChange = { emit(draft.copy(tableColumns = it)) },
        label = stringResource(R.string.cr_exam_table_columns),
    )
    draft.tableRows.forEachIndexed { index, row ->
        LinesField(
            values = row.cells,
            onValuesChange = { cells ->
                emit(
                    draft.copy(
                        tableRows = draft.tableRows.replaced(
                            index, ExamTableRowDraft(cells),
                        ),
                    ),
                )
            },
            label = stringResource(R.string.cr_exam_table_row, index + 1),
        )
        KnowlyButton(
            text = stringResource(R.string.cr_remove),
            onClick = {
                emit(
                    draft.copy(
                        tableRows = draft.tableRows.filterIndexed { i, _ ->
                            i != index
                        },
                    ),
                )
            },
            variant = KnowlyButtonVariant.Ghost,
            size = KnowlyControlSize.Small,
            enabled = draft.tableRows.size > 1,
        )
    }
    AddButton(
        text = stringResource(R.string.cr_add_table_row),
        onClick = {
            emit(
                draft.copy(
                    tableRows = draft.tableRows + ExamTableRowDraft(
                        List(draft.tableColumns.size.coerceAtLeast(1)) { "" },
                    ),
                ),
            )
        },
    )
}

@Composable
private fun ExamChartEditor(
    draft: ExamQuestionDraft,
    emit: (ExamQuestionDraft) -> Unit,
) {
    ChipRow(
        options = listOf(
            "bar" to stringResource(R.string.cr_exam_chart_bar),
            "line" to stringResource(R.string.cr_exam_chart_line),
            "pie" to stringResource(R.string.cr_exam_chart_pie),
        ),
        selected = draft.chartType,
        onSelect = { emit(draft.copy(chartType = it)) },
        label = stringResource(R.string.cr_exam_chart_type),
    )
    LinesField(
        values = draft.chartLabels,
        onValuesChange = { emit(draft.copy(chartLabels = it)) },
        label = stringResource(R.string.cr_exam_chart_labels),
    )
    LinesField(
        values = draft.chartValues,
        onValuesChange = { emit(draft.copy(chartValues = it)) },
        label = stringResource(R.string.cr_exam_chart_values),
    )
    Field(
        value = draft.chartUnit,
        onValueChange = { emit(draft.copy(chartUnit = it)) },
        label = stringResource(R.string.cr_exam_chart_unit),
    )
}

@Composable
private fun ExamPartsEditor(
    draft: ExamQuestionDraft,
    emit: (ExamQuestionDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        draft.parts.forEachIndexed { index, part ->
            key(part.id) {
                Column(
                    verticalArrangement = Arrangement
                        .spacedBy(KnowlySpacing.Sm),
                ) {
                    RowControls(
                        label = stringResource(
                            R.string.cr_exam_part_number, index + 1,
                        ),
                        canMoveUp = index > 0,
                        canMoveDown = index < draft.parts.size - 1,
                        onMoveUp = {
                            emit(
                                draft.copy(
                                    parts = draft.parts
                                        .moved(index, index - 1),
                                ),
                            )
                        },
                        onMoveDown = {
                            emit(
                                draft.copy(
                                    parts = draft.parts
                                        .moved(index, index + 1),
                                ),
                            )
                        },
                        onDelete = {
                            emit(
                                draft.copy(
                                    parts = draft.parts.filterIndexed {
                                        i, _ -> i != index
                                    },
                                ),
                            )
                        },
                        deleteEnabled = draft.parts.size > 2,
                    )
                    fun update(updated: ExamPartDraft) = emit(
                        draft.copy(
                            parts = draft.parts.replaced(index, updated),
                        ),
                    )
                    Field(
                        value = part.label,
                        onValueChange = { update(part.copy(label = it)) },
                        label = stringResource(R.string.cr_exam_part_label),
                    )
                    Field(
                        value = part.question,
                        onValueChange = {
                            update(part.copy(question = it))
                        },
                        label = stringResource(
                            R.string.cr_exam_part_question,
                        ),
                        singleLine = false,
                    )
                    LinesField(
                        values = part.options,
                        onValuesChange = {
                            update(part.copy(options = it))
                        },
                        label = stringResource(
                            R.string.cr_exam_part_options,
                        ),
                    )
                    val partOptions = part.options.map { it.trim() }
                        .filter { it.isNotEmpty() }
                    if (partOptions.isNotEmpty()) {
                        ChipRow(
                            options = partOptions.map { it to it },
                            selected = part.answer.trim(),
                            onSelect = {
                                update(part.copy(answer = it))
                            },
                            label = stringResource(
                                R.string.cr_exam_part_answer,
                            ),
                        )
                    } else {
                        Field(
                            value = part.answer,
                            onValueChange = {
                                update(part.copy(answer = it))
                            },
                            label = stringResource(
                                R.string.cr_exam_part_answer,
                            ),
                            singleLine = false,
                        )
                    }
                    Field(
                        value = part.points,
                        onValueChange = {
                            update(part.copy(points = it))
                        },
                        label = stringResource(R.string.cr_exam_part_marks),
                    )
                }
            }
        }
        AddButton(
            text = stringResource(R.string.cr_add_part),
            onClick = {
                emit(
                    draft.copy(
                        parts = draft.parts + ExamPartDraft(
                            id = newLocalId("part"),
                            label = ('a' + draft.parts.size).toString(),
                        ),
                    ),
                )
            },
        )
    }
}

@Composable
private fun ExamRubricEditor(
    draft: ExamQuestionDraft,
    emit: (ExamQuestionDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        draft.rubric.forEachIndexed { index, entry ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Field(
                        value = entry.criterion,
                        onValueChange = {
                            emit(
                                draft.copy(
                                    rubric = draft.rubric.replaced(
                                        index, entry.copy(criterion = it),
                                    ),
                                ),
                            )
                        },
                        label = stringResource(
                            R.string.cr_exam_rubric_criterion, index + 1,
                        ),
                        singleLine = false,
                    )
                }
                Column(modifier = Modifier.weight(0.4f)) {
                    Field(
                        value = entry.points,
                        onValueChange = {
                            emit(
                                draft.copy(
                                    rubric = draft.rubric.replaced(
                                        index, entry.copy(points = it),
                                    ),
                                ),
                            )
                        },
                        label = stringResource(
                            R.string.cr_exam_rubric_points,
                        ),
                    )
                }
                KnowlyButton(
                    text = stringResource(R.string.cr_remove),
                    onClick = {
                        emit(
                            draft.copy(
                                rubric = draft.rubric.filterIndexed {
                                    i, _ -> i != index
                                },
                            ),
                        )
                    },
                    variant = KnowlyButtonVariant.Ghost,
                    size = KnowlyControlSize.Small,
                )
            }
        }
        AddButton(
            text = stringResource(R.string.cr_add_rubric),
            onClick = {
                emit(draft.copy(rubric = draft.rubric + RubricDraft()))
            },
        )
    }
}

@Composable
private fun ExamChecklistEditor(
    draft: ExamQuestionDraft,
    emit: (ExamQuestionDraft) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        draft.checklist.forEachIndexed { index, entry ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Field(
                        value = entry.step,
                        onValueChange = {
                            emit(
                                draft.copy(
                                    checklist = draft.checklist.replaced(
                                        index, entry.copy(step = it),
                                    ),
                                ),
                            )
                        },
                        label = stringResource(
                            R.string.cr_exam_checklist_step, index + 1,
                        ),
                        singleLine = false,
                    )
                }
                Column(modifier = Modifier.weight(0.4f)) {
                    Field(
                        value = entry.points,
                        onValueChange = {
                            emit(
                                draft.copy(
                                    checklist = draft.checklist.replaced(
                                        index, entry.copy(points = it),
                                    ),
                                ),
                            )
                        },
                        label = stringResource(
                            R.string.cr_exam_checklist_points,
                        ),
                    )
                }
                KnowlyButton(
                    text = stringResource(R.string.cr_remove),
                    onClick = {
                        emit(
                            draft.copy(
                                checklist = draft.checklist.filterIndexed {
                                    i, _ -> i != index
                                },
                            ),
                        )
                    },
                    variant = KnowlyButtonVariant.Ghost,
                    size = KnowlyControlSize.Small,
                    enabled = draft.checklist.size > 1,
                )
            }
        }
        AddButton(
            text = stringResource(R.string.cr_add_checklist_step),
            onClick = {
                emit(
                    draft.copy(
                        checklist = draft.checklist + ChecklistDraft(),
                    ),
                )
            },
        )
    }
}

@Composable
private fun ExamGridEditor(
    draft: ExamQuestionDraft,
    emit: (ExamQuestionDraft) -> Unit,
) {
    LinesField(
        values = draft.gridRows,
        onValuesChange = { emit(draft.copy(gridRows = it)) },
        label = stringResource(R.string.cr_exam_grid_rows),
    )
    LinesField(
        values = draft.gridColumns,
        onValuesChange = { emit(draft.copy(gridColumns = it)) },
        label = stringResource(R.string.cr_exam_grid_columns),
    )
    val rows = draft.gridRows.map { it.trim() }.filter { it.isNotEmpty() }
    val columns = draft.gridColumns.map { it.trim() }
        .filter { it.isNotEmpty() }
    val cells = rows.flatMap { row ->
        columns.map { column -> "$row × $column" }
    }
    if (cells.isNotEmpty()) {
        MultiChipRow(
            options = cells.map { it to it },
            selected = draft.gridCorrect.toSet(),
            onToggle = { cell ->
                emit(
                    draft.copy(
                        gridCorrect = if (cell in draft.gridCorrect) {
                            draft.gridCorrect - cell
                        } else {
                            draft.gridCorrect + cell
                        },
                    ),
                )
            },
            label = stringResource(R.string.cr_exam_grid_correct),
        )
    }
    // Renaming a row/column orphans its correct cells; surface
    // them for removal instead of leaving an unfixable error.
    draft.gridCorrect.filter { it !in cells }.forEach { stale ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            Text(
                text = stringResource(R.string.cr_exam_grid_stale, stale),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.weight(1f),
            )
            KnowlyButton(
                text = stringResource(R.string.cr_remove),
                onClick = {
                    emit(
                        draft.copy(
                            gridCorrect = draft.gridCorrect - stale,
                        ),
                    )
                },
                variant = KnowlyButtonVariant.Ghost,
                size = KnowlyControlSize.Small,
            )
        }
    }
}
