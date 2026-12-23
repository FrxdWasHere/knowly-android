package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.knowlyOptionKeyLabel
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionState
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.feature.studysystems.StudyStrings

/**
 * Input for all nine question types over a shuffled
 * [PresentedQuestion]. Reports the current structured submission
 * (null while incomplete) through [onChange]; the parent decides
 * whether that is an exam draft or a Check commit. Reveal state
 * ([revealedCorrect]) colours options after immediate feedback.
 * All targets are design-system rows/chips (48dp), selections carry
 * checkbox/radio semantics from the design system.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuestionInput(
    presented: PresentedQuestion,
    strings: StudyStrings,
    enabled: Boolean,
    onChange: (AnswerSubmission?) -> Unit,
    modifier: Modifier = Modifier,
    revealedCorrect: Boolean? = null,
) {
    val question = presented.question
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        when (question.type) {
            QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> {
                var selected by remember(presented) { mutableStateOf<String?>(null) }
                presented.options.forEachIndexed { index, option ->
                    KnowlyOptionRow(
                        keyLabel = knowlyOptionKeyLabel(index),
                        // True/false wire values render localized;
                        // the submitted value stays the wire value.
                        text = if (question.type == QuestionType.TRUE_FALSE) {
                            when (option.lowercase()) {
                                "true" -> strings.trueLabel
                                "false" -> strings.falseLabel
                                else -> option
                            }
                        } else {
                            option
                        },
                        selected = selected == option,
                        enabled = enabled,
                        revealedState = when {
                            revealedCorrect == null -> KnowlyOptionState.Default
                            option == question.answer -> KnowlyOptionState.Correct
                            selected == option -> KnowlyOptionState.Incorrect
                            else -> KnowlyOptionState.Default
                        },
                        onClick = {
                            selected = option
                            onChange(AnswerSubmission.Text(option))
                        },
                    )
                }
            }
            QuestionType.MULTIPLE_SELECT -> {
                var selected by remember(presented) { mutableStateOf<Set<String>>(emptySet()) }
                Text(strings.selectAllThatApply, style = MaterialTheme.typography.bodyMedium)
                presented.options.forEachIndexed { index, option ->
                    KnowlyOptionRow(
                        keyLabel = knowlyOptionKeyLabel(index),
                        // True/false wire values render localized;
                        // the submitted value stays the wire value.
                        text = if (question.type == QuestionType.TRUE_FALSE) {
                            when (option.lowercase()) {
                                "true" -> strings.trueLabel
                                "false" -> strings.falseLabel
                                else -> option
                            }
                        } else {
                            option
                        }, selected = option in selected,
                        enabled = enabled, checkbox = true,
                        onClick = {
                            selected = if (option in selected) selected - option else selected + option
                            onChange(
                                if (selected.isEmpty()) null
                                else AnswerSubmission.Selection(selected.toList()),
                            )
                        },
                    )
                }
            }
            QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER -> {
                var text by remember(presented) { mutableStateOf("") }
                KnowlyTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        onChange(if (it.isBlank()) null else AnswerSubmission.Text(it))
                    },
                    label = strings.typeAnswer, enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            QuestionType.FLASHCARD -> {
                var revealed by remember(presented) { mutableStateOf(false) }
                if (!revealed) {
                    KnowlyButton(
                        text = strings.reveal, enabled = enabled, fillWidth = true,
                        onClick = { revealed = true },
                    )
                } else {
                    Text(
                        text = question.answer,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        KnowlyChip(
                            text = strings.gotIt, enabled = enabled,
                            onClick = { onChange(AnswerSubmission.SelfGrade(true)) },
                        )
                        KnowlyChip(
                            text = strings.missedIt, enabled = enabled,
                            onClick = { onChange(AnswerSubmission.SelfGrade(false)) },
                        )
                    }
                }
            }
            QuestionType.ORDERING -> {
                var sequence by remember(presented) { mutableStateOf<List<String>>(emptyList()) }
                Text(strings.tapInOrder, style = MaterialTheme.typography.bodyMedium)
                presented.items.forEach { item ->
                    val position = sequence.indexOf(item)
                    KnowlyOptionRow(
                        text = if (position >= 0) "${position + 1}. $item" else item,
                        selected = position >= 0, enabled = enabled,
                        onClick = {
                            sequence = if (position >= 0) sequence - item else sequence + item
                            onChange(
                                if (sequence.size == presented.items.size)
                                    AnswerSubmission.Sequence(sequence) else null,
                            )
                        },
                    )
                }
            }
            QuestionType.MATCHING -> {
                var pairs by remember(presented) { mutableStateOf<List<MatchPair>>(emptyList()) }
                var pendingLeft by remember(presented) { mutableStateOf<String?>(null) }
                Text(strings.matchPairs, style = MaterialTheme.typography.bodyMedium)
                presented.matchingLefts.forEach { left ->
                    val matched = pairs.firstOrNull { it.left == left }
                    KnowlyOptionRow(
                        text = if (matched != null) "$left → ${matched.right}" else left,
                        selected = pendingLeft == left || matched != null,
                        enabled = enabled,
                        onClick = {
                            if (matched != null) {
                                pairs = pairs - matched
                                onChange(null)
                            } else pendingLeft = left
                        },
                    )
                }
                Spacer(Modifier.height(KnowlySpacing.Xs))
                FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                    presented.matchingRights
                        .filter { right -> pairs.none { it.right == right } }
                        .forEach { right ->
                            KnowlyChip(
                                text = right, enabled = enabled && pendingLeft != null,
                                onClick = {
                                    val left = pendingLeft ?: return@KnowlyChip
                                    pairs = pairs + MatchPair(left, right)
                                    pendingLeft = null
                                    onChange(
                                        if (pairs.size == presented.matchingLefts.size)
                                            AnswerSubmission.Pairs(pairs) else null,
                                    )
                                },
                            )
                        }
                }
            }
            QuestionType.WORD_BANK -> {
                var sequence by remember(presented) { mutableStateOf<List<String>>(emptyList()) }
                Text(strings.fillBlanks, style = MaterialTheme.typography.bodyMedium)
                if (sequence.isNotEmpty()) {
                    Text(
                        text = sequence.joinToString(" · "),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                    presented.wordBankPool.forEach { word ->
                        val used = sequence.count { it == word }
                        val available = presented.wordBankPool.count { it == word }
                        KnowlyChip(
                            text = word, selected = used > 0,
                            enabled = enabled && used < available &&
                                sequence.size < question.blanks.size,
                            onClick = {
                                sequence = sequence + word
                                onChange(
                                    if (sequence.size == question.blanks.size)
                                        AnswerSubmission.Sequence(sequence) else null,
                                )
                            },
                        )
                    }
                }
                if (sequence.isNotEmpty()) {
                    KnowlyButton(
                        text = strings.undo, variant = KnowlyButtonVariant.Ghost,
                        enabled = enabled,
                        onClick = {
                            sequence = sequence.dropLast(1)
                            onChange(null)
                        },
                    )
                }
            }
        }
    }
}
