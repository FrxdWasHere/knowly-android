package io.github.frxdwashere.knowly.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.knowlyOptionKeyLabel
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.domain.present
import io.github.frxdwashere.knowly.core.model.BlockChoiceQuestion
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionType

/**
 * Answer controls for all nine question types, shared by inline
 * checkpoints and assessments. Presentation order comes from domain
 * [present] (shuffled/deranged, authored order untouched); grading is
 * domain [grade] over structured fields. No drag-only interactions:
 * ordering uses move buttons, matching uses selectable chips, word-bank
 * uses tap-to-fill — all operable at 200% font scale and with TalkBack.
 */

/**
 * Prompt + answer controls for one presented question.
 *
 * [revealedCorrect] null while answering; after checking/submitting it
 * carries the outcome so correct/incorrect options are marked (never
 * colour-only: KnowlyOptionRow adds marker + semantics).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestionAnswerView(
    presented: PresentedQuestion,
    draft: AnswerDraft,
    onDraftChange: (AnswerDraft) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    revealedCorrect: Boolean? = null,
) {
    val question = presented.question
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        MarkdownText(
            markdown = question.question,
            style = MaterialTheme.typography.titleMedium,
        )
        question.concept?.takeIf { it.isNotBlank() }?.let { concept ->
            Text(
                text = stringResource(R.string.reader_concept, concept),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.mutedForeground,
            )
        }
        when (question.type) {
            QuestionType.MULTIPLE_CHOICE -> Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                presented.options.forEachIndexed { index, option ->
                    KnowlyOptionRow(
                        keyLabel = knowlyOptionKeyLabel(index),
                        text = option,
                        selected = draft.text == option,
                        enabled = enabled,
                        revealedState = revealedOptionState(
                            revealedCorrect,
                            isCorrectOption = option == question.answer,
                            isChosen = draft.text == option,
                        ),
                        onClick = { onDraftChange(draft.copy(text = option)) },
                    )
                }
            }
            QuestionType.TRUE_FALSE -> Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                // presented.options is fixed ["true", "false"]; labels
                // localise, submitted values stay wire values.
                presented.options.forEachIndexed { index, value ->
                    KnowlyOptionRow(
                        keyLabel = knowlyOptionKeyLabel(index),
                        text = stringResource(
                            if (value == "true") {
                                R.string.reader_true
                            } else {
                                R.string.reader_false
                            },
                        ),
                        selected = draft.text == value,
                        enabled = enabled,
                        revealedState = revealedOptionState(
                            revealedCorrect,
                            isCorrectOption =
                                value.equals(question.answer, ignoreCase = true),
                            isChosen = draft.text == value,
                        ),
                        onClick = { onDraftChange(draft.copy(text = value)) },
                    )
                }
            }
            QuestionType.MULTIPLE_SELECT -> Column(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                Text(
                    text = stringResource(R.string.reader_select_all),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
                presented.options.forEachIndexed { index, option ->
                    val chosen = option in draft.selected
                    KnowlyOptionRow(
                        keyLabel = knowlyOptionKeyLabel(index),
                        text = option,
                        selected = chosen,
                        checkbox = true,
                        enabled = enabled,
                        revealedState = revealedOptionState(
                            revealedCorrect,
                            isCorrectOption = option in question.correctOptions,
                            isChosen = chosen,
                        ),
                        onClick = {
                            onDraftChange(
                                draft.copy(
                                    selected = if (chosen) {
                                        draft.selected - option
                                    } else {
                                        draft.selected + option
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER ->
                KnowlyTextField(
                    value = draft.text,
                    onValueChange = { onDraftChange(draft.copy(text = it)) },
                    label = stringResource(R.string.reader_type_answer),
                    enabled = enabled,
                    singleLine = question.type == QuestionType.FILL_BLANK,
                    minLines = if (question.type == QuestionType.FILL_BLANK) {
                        1
                    } else {
                        2
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            QuestionType.FLASHCARD -> Column(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
            ) {
                if (!draft.revealed) {
                    KnowlySecondaryButton(
                        text = stringResource(R.string.reader_show_answer),
                        enabled = enabled,
                        onClick = {
                            onDraftChange(draft.copy(revealed = true))
                        },
                    )
                } else {
                    MarkdownText(markdown = question.answer)
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.reader_knew_it),
                            enabled = enabled,
                            fillWidth = false,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onDraftChange(draft.copy(selfGrade = true))
                            },
                        )
                        KnowlySecondaryButton(
                            text = stringResource(R.string.reader_still_learning),
                            enabled = enabled,
                            fillWidth = false,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onDraftChange(draft.copy(selfGrade = false))
                            },
                        )
                    }
                }
            }
            QuestionType.ORDERING -> Column(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                Text(
                    text = stringResource(R.string.reader_ordering_instructions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
                draft.sequence.forEachIndexed { index, item ->
                    val correctHere = revealedCorrect != null &&
                        question.items.getOrNull(index) == item
                    KnowlyCard(
                        variant = KnowlyCardVariant.Flat,
                        contentPadding = androidx.compose.foundation.layout
                            .PaddingValues(KnowlySpacing.Sm),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${index + 1}.",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.primary,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.width(KnowlySpacing.Xs))
                            Text(
                                text = item,
                                style = MaterialTheme.typography.bodyLarge,
                                color = when {
                                    revealedCorrect == null -> palette.foreground
                                    correctHere -> palette.success
                                    else -> palette.destructive
                                },
                                modifier = Modifier.weight(1f),
                            )
                            val moveUpDescription = stringResource(
                                R.string.reader_move_up, item,
                            )
                            KnowlyButton(
                                text = "↑",
                                variant = KnowlyButtonVariant.Ghost,
                                enabled = enabled && index > 0,
                                modifier = Modifier
                                    .heightIn(min = KnowlyMinTarget)
                                    .semantics {
                                        contentDescription =
                                            moveUpDescription
                                    },
                                onClick = {
                                    onDraftChange(
                                        draft.copy(
                                            sequence = draft.sequence
                                                .moved(index, -1),
                                        ),
                                    )
                                },
                            )
                            val moveDownDescription = stringResource(
                                R.string.reader_move_down, item,
                            )
                            KnowlyButton(
                                text = "↓",
                                variant = KnowlyButtonVariant.Ghost,
                                enabled = enabled &&
                                    index < draft.sequence.lastIndex,
                                modifier = Modifier
                                    .heightIn(min = KnowlyMinTarget)
                                    .semantics {
                                        contentDescription =
                                            moveDownDescription
                                    },
                                onClick = {
                                    onDraftChange(
                                        draft.copy(
                                            sequence = draft.sequence
                                                .moved(index, +1),
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }
            QuestionType.MATCHING -> Column(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
            ) {
                Text(
                    text = stringResource(R.string.reader_matching_instructions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
                presented.matchingLefts.forEach { left ->
                    val chosen = draft.pairs[left]
                    val correctRight = question.pairs
                        .firstOrNull { it.left == left }?.right
                    Column(
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Xs),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.reader_choose_match_for, left,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = when {
                                revealedCorrect == null -> palette.foreground
                                chosen == correctRight -> palette.success
                                else -> palette.destructive
                            },
                        )
                        FlowRow(
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Sm),
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Sm),
                        ) {
                            presented.matchingRights.forEach { right ->
                                KnowlyChip(
                                    text = right,
                                    selected = chosen == right,
                                    enabled = enabled,
                                    onClick = {
                                        onDraftChange(
                                            draft.copy(
                                                pairs = draft.pairs +
                                                    (left to right),
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
            QuestionType.WORD_BANK -> Column(
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
            ) {
                Text(
                    text = stringResource(R.string.reader_word_bank_instructions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    draft.sequence.forEachIndexed { index, word ->
                        val description = if (word.isBlank()) {
                            stringResource(R.string.reader_blank_empty, index + 1)
                        } else {
                            stringResource(
                                R.string.reader_blank_filled, index + 1, word,
                            )
                        }
                        KnowlyChip(
                            text = word.ifBlank {
                                stringResource(R.string.reader_blank_n, index + 1)
                            },
                            selected = word.isNotBlank(),
                            enabled = enabled && word.isNotBlank(),
                            modifier = Modifier.semantics {
                                contentDescription = description
                            },
                            onClick = {
                                onDraftChange(
                                    draft.copy(
                                        sequence = draft.sequence
                                            .mapIndexed { i, existing ->
                                                if (i == index) "" else existing
                                            },
                                    ),
                                )
                            },
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    val availability = remember(
                        presented.wordBankPool, draft.sequence,
                    ) {
                        wordBankAvailability(
                            presented.wordBankPool, draft.sequence,
                        )
                    }
                    presented.wordBankPool.forEachIndexed { slot, word ->
                        KnowlyChip(
                            text = word,
                            selected = false,
                            enabled = enabled && availability[slot],
                            onClick = {
                                val blank = draft.sequence
                                    .indexOfFirst { it.isBlank() }
                                if (blank >= 0) {
                                    onDraftChange(
                                        draft.copy(
                                            sequence = draft.sequence
                                                .mapIndexed { i, existing ->
                                                    if (i == blank) {
                                                        word
                                                    } else {
                                                        existing
                                                    }
                                                },
                                        ),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun revealedOptionState(
    revealedCorrect: Boolean?,
    isCorrectOption: Boolean,
    isChosen: Boolean,
): KnowlyOptionState = when {
    revealedCorrect == null -> KnowlyOptionState.Default
    isCorrectOption -> KnowlyOptionState.Correct
    isChosen -> KnowlyOptionState.Incorrect
    else -> KnowlyOptionState.Default
}

/**
 * Inline checkpoint: check immediately, show feedback + explanation,
 * record the answer through [onAnswered] exactly once per check.
 * Retrying re-presents (fresh shuffle) and records again — stats/SRS
 * accumulate per attempt, matching the repository contract.
 */
@Composable
fun CheckpointQuestionView(
    question: Question,
    seed: Int,
    onAnswered: (correct: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var attempt by remember(question.id) { mutableIntStateOf(0) }
    val presented = remember(question, seed, attempt) {
        present(question, seed + attempt * 31_337)
    }
    var draft by remember(question.id, attempt) {
        mutableStateOf(draftFor(presented))
    }
    var checkedCorrect by remember(question.id, attempt) {
        mutableStateOf<Boolean?>(null)
    }
    var hintShown by remember(question.id) { mutableStateOf(false) }
    val palette = LocalKnowlyPalette.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        QuestionAnswerView(
            presented = presented,
            draft = draft,
            onDraftChange = { draft = it },
            enabled = checkedCorrect == null,
            revealedCorrect = checkedCorrect,
        )
        val hint = question.hint?.takeIf { it.isNotBlank() }
        if (hint != null && checkedCorrect == null) {
            if (hintShown) {
                Text(
                    text = stringResource(R.string.reader_hint_label) +
                        ": " + hint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
            } else {
                KnowlyButton(
                    text = stringResource(R.string.reader_show_hint),
                    variant = KnowlyButtonVariant.Ghost,
                    onClick = { hintShown = true },
                )
            }
        }
        if (checkedCorrect == null) {
            KnowlyPrimaryButton(
                text = stringResource(R.string.reader_check_answer),
                enabled = draft.isReady(question),
                onClick = {
                    val submission = draft.submission(question)
                    if (submission != null) {
                        val correct = grade(question, submission).correct
                        checkedCorrect = correct
                        onAnswered(correct)
                    }
                },
            )
        } else {
            val correct = checkedCorrect == true
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon(
                        icon = if (correct) {
                            KnowlyIcons.CircleCheck
                        } else {
                            KnowlyIcons.CircleX
                        },
                        tint = if (correct) palette.success else palette.destructive,
                    )
                    Spacer(Modifier.width(KnowlySpacing.Xs))
                    Text(
                        text = stringResource(
                            if (correct) {
                                R.string.reader_correct
                            } else {
                                R.string.reader_incorrect
                            },
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (correct) {
                            palette.success
                        } else {
                            palette.destructive
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (!correct) {
                    Text(
                        text = stringResource(
                            R.string.reader_correct_answer,
                            correctAnswerText(
                                question,
                                stringResource(R.string.reader_true),
                                stringResource(R.string.reader_false),
                            ),
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                val explanation = question.explanation
                    ?.takeIf { it.isNotBlank() }
                    ?: question.tutor?.whyCorrect?.takeIf { it.isNotBlank() }
                    ?: question.incorrectExplanation
                        ?.takeIf { !correct && it.isNotBlank() }
                explanation?.let { MarkdownText(markdown = it) }
                question.tutor?.whyWrong
                    ?.firstOrNull { it.option == draft.text }
                    ?.takeIf { !correct }
                    ?.let { whyWrong ->
                        MarkdownText(markdown = whyWrong.why)
                    }
                question.tutor?.mnemonic?.takeIf { it.isNotBlank() }
                    ?.let { MarkdownText(markdown = it) }
                KnowlySecondaryButton(
                    text = stringResource(R.string.reader_try_again),
                    onClick = { attempt++ },
                )
            }
        }
    }
}

/** Inline choice question inside chart / reading-passage blocks. */
@Composable
fun BlockChoiceQuestionView(
    question: BlockChoiceQuestion,
    modifier: Modifier = Modifier,
) {
    var chosen by remember(question) { mutableStateOf<String?>(null) }
    var checked by remember(question) { mutableStateOf(false) }
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
    ) {
        val lineStart = question.lineStart
        if (lineStart != null) {
            Text(
                text = stringResource(
                    R.string.reader_passage_lines,
                    lineStart,
                    question.lineEnd ?: lineStart,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = palette.mutedForeground,
            )
        }
        MarkdownText(
            markdown = question.question,
            style = MaterialTheme.typography.titleSmall,
        )
        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            question.options.forEach { option ->
                KnowlyOptionRow(
                    text = option,
                    selected = chosen == option,
                    enabled = !checked,
                    revealedState = if (!checked) {
                        KnowlyOptionState.Default
                    } else if (option == question.answer) {
                        KnowlyOptionState.Correct
                    } else if (option == chosen) {
                        KnowlyOptionState.Incorrect
                    } else {
                        KnowlyOptionState.Default
                    },
                    onClick = { chosen = option },
                )
            }
        }
        if (!checked) {
            KnowlyPrimaryButton(
                text = stringResource(R.string.reader_check_answer),
                enabled = chosen != null,
                onClick = { checked = true },
            )
        } else {
            val correct = chosen == question.answer
            Column(
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                },
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                Text(
                    text = stringResource(
                        if (correct) {
                            R.string.reader_correct
                        } else {
                            R.string.reader_incorrect
                        },
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (correct) palette.success else palette.destructive,
                    fontWeight = FontWeight.Bold,
                )
                if (!correct) {
                    Text(
                        text = stringResource(
                            R.string.reader_correct_answer, question.answer,
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                question.explanation?.takeIf { it.isNotBlank() }
                    ?.let { MarkdownText(markdown = it) }
                KnowlySecondaryButton(
                    text = stringResource(R.string.reader_try_again),
                    onClick = {
                        checked = false
                        chosen = null
                    },
                )
            }
        }
    }
}
