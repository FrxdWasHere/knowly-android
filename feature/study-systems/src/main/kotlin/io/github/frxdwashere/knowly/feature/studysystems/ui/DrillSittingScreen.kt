package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyKpi
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyProgressIndicator
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.domain.examDisplayAnswer
import io.github.frxdwashere.knowly.core.domain.present
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.feature.studysystems.DrillAttempt
import io.github.frxdwashere.knowly.feature.studysystems.DrillPhase
import io.github.frxdwashere.knowly.feature.studysystems.DrillSittingState
import io.github.frxdwashere.knowly.feature.studysystems.DrillSubmission
import io.github.frxdwashere.knowly.feature.studysystems.ExamSittingState
import io.github.frxdwashere.knowly.feature.studysystems.QuestionBankEntry
import io.github.frxdwashere.knowly.feature.studysystems.StudyStrings
import kotlin.math.roundToInt

/**
 * Heterogeneous drill UI: native nine-type and exam-grade
 * twenty-type questions in one queue, one in focus, immediate
 * feedback, pinned Check/Skip/Next bar — the native sitting's
 * spacious layout over [DrillSittingState]. Native input is the
 * nine-type [QuestionInput] over core `present()`; exam-grade
 * input is the 29-type [ExamQuestionInput] over a single-question
 * [ExamSittingState] presentation (seeded shuffles, never authored
 * order). Self-marked items reveal the answer key / rubric and
 * take an honest mark; they are never auto-passed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DrillSittingScreen(
    state: DrillSittingState,
    strings: StudyStrings,
    onAnswer: (DrillSubmission) -> Unit,
    onSkip: () -> Unit,
    onSelfMark: (Double) -> Unit,
    onNext: () -> Unit,
    onFinishEarly: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    examStrings: ExamPaperStrings = ExamPaperStrings.English,
    practiceStrings: ExamPracticeStrings = ExamPracticeStrings.English,
) {
    val entry = state.current
    var nativePending by remember(state.sessionId, state.index, entry?.key) {
        mutableStateOf<DrillSubmission?>(null)
    }
    var examGiven by remember(state.sessionId, state.index, entry?.key) {
        mutableStateOf(state.pendingGiven.orEmpty())
    }
    val pending: DrillSubmission? = when {
        entry == null -> null
        entry.examGrade ->
            if (examGiven.isBlank()) null else DrillSubmission.Exam(examGiven)
        else -> nativePending
    }
    val reviewByKey = remember(state.queue) {
        state.queue.associateBy { it.key }
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(
                start = KnowlySpacing.GutterCompact,
                end = KnowlySpacing.GutterCompact,
                top = KnowlySpacing.Lg,
                bottom = KnowlySpacing.Xxxl,
            ),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
        ) {
            item(contentType = "header") {
                KnowlyEyebrow(strings.hubEyebrow)
                Spacer(Modifier.height(KnowlySpacing.Xs))
                Text(
                    strings.repairQueue,
                    style = KnowlyTextStyles.SectionTitle,
                    modifier = Modifier.semantics { heading() },
                )
                if (state.total > 0 && !state.isComplete) {
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    Text(
                        strings.questionOf.format(
                            minOf(state.index + 1, state.total), state.total,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    KnowlyProgressIndicator(
                        progress = {
                            if (state.total == 0) 0f
                            else state.index.toFloat() / state.total
                        },
                    )
                }
            }

            when {
                state.isComplete -> {
                    item(contentType = "result") {
                        KnowlyCard(
                            contentPadding =
                                PaddingValues(KnowlySpacing.CardPaddingRoomy),
                        ) {
                            Text(
                                strings.results,
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() },
                            )
                            Spacer(Modifier.height(KnowlySpacing.Lg))
                            FlowRow(
                                horizontalArrangement =
                                    Arrangement.spacedBy(KnowlySpacing.Xl),
                                verticalArrangement =
                                    Arrangement.spacedBy(KnowlySpacing.Md),
                            ) {
                                KnowlyKpi(
                                    "${state.correctCount}/${state.total}",
                                    strings.correct,
                                )
                                KnowlyKpi(
                                    "${"%.0f".format(state.accuracyPercent)}%",
                                    strings.accuracy,
                                )
                                KnowlyKpi(
                                    state.xpEarned.toString(),
                                    strings.xpEarned,
                                )
                            }
                            Spacer(Modifier.height(KnowlySpacing.Lg))
                            KnowlyPrimaryButton(
                                text = strings.next, onClick = onDone,
                            )
                        }
                        if (state.attempts.isNotEmpty()) {
                            Spacer(Modifier.height(KnowlySpacing.Lg))
                            Text(
                                strings.reviewAnswers,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() },
                            )
                        }
                    }
                    items(
                        state.attempts, key = { it.eventId },
                        contentType = { "drill-review-row" },
                    ) { attempt ->
                        val reviewed = reviewByKey[attempt.entryKey]
                        if (reviewed != null) {
                            DrillReviewRow(
                                reviewed, attempt, strings, practiceStrings,
                            )
                        }
                    }
                }
                entry == null -> item(contentType = "empty") {
                    KnowlyEmptyState(
                        title = strings.noCards,
                        body = strings.noCardsBody,
                    )
                }
                else -> {
                    item(contentType = "question-card") {
                        KnowlyCard(
                            contentPadding =
                                PaddingValues(KnowlySpacing.CardPaddingRoomy),
                        ) {
                            KnowlyEyebrow(
                                "${entry.deckTitle} · " +
                                    strings.typeLabel(entry.wireType) +
                                    " · " +
                                    strings.difficultyLabel(
                                        entry.difficulty.wireName,
                                    ),
                            )
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            Text(
                                entry.prompt,
                                style = KnowlyTextStyles.SectionTitle,
                            )
                            val hint = entry.nativeCard?.question?.hint
                                ?: entry.examQuestion?.hint
                            hint?.takeIf { it.isNotBlank() }?.let { text ->
                                var hintShown by remember(entry.key) {
                                    mutableStateOf(false)
                                }
                                Spacer(Modifier.height(KnowlySpacing.Md))
                                if (hintShown) {
                                    Text(
                                        strings.hintLabel.format(text),
                                        style = MaterialTheme.typography
                                            .bodyMedium,
                                        modifier = Modifier.semantics {
                                            liveRegion = LiveRegionMode.Polite
                                        },
                                    )
                                } else {
                                    KnowlyButton(
                                        text = strings.showHint,
                                        variant = KnowlyButtonVariant.Ghost,
                                        onClick = { hintShown = true },
                                    )
                                }
                            }
                            Spacer(Modifier.height(KnowlySpacing.SectionGap))
                            DrillEntryInput(
                                state = state, entry = entry,
                                strings = strings,
                                examStrings = examStrings,
                                examGiven = examGiven,
                                onNativeChange = { nativePending = it },
                                onExamChange = { examGiven = it },
                            )
                        }
                    }
                    when (state.phase) {
                        DrillPhase.SELF_MARK -> item(
                            contentType = "self-mark",
                        ) {
                            DrillSelfMarkCard(
                                entry, practiceStrings, onSelfMark,
                            )
                        }
                        DrillPhase.FEEDBACK -> item(
                            contentType = "feedback",
                        ) {
                            DrillFeedbackCard(
                                entry, state.lastAttempt, strings,
                                practiceStrings,
                            )
                        }
                        else -> item(contentType = "controls") {
                            KnowlyButton(
                                text = strings.finishEarly,
                                variant = KnowlyButtonVariant.Outline,
                                onClick = onFinishEarly,
                            )
                        }
                    }
                }
            }
        }

        if (!state.isComplete && entry != null &&
            state.phase != DrillPhase.SELF_MARK
        ) {
            val palette = LocalKnowlyPalette.current
            Column(
                modifier = Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .background(palette.background)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(palette.border),
                )
                Column(
                    modifier = Modifier.padding(
                        start = KnowlySpacing.GutterCompact,
                        end = KnowlySpacing.GutterCompact,
                        top = KnowlySpacing.Sm,
                        bottom = KnowlySpacing.Md,
                    ),
                ) {
                    when {
                        state.phase == DrillPhase.FEEDBACK ->
                            KnowlyPrimaryButton(
                                text = strings.next, onClick = onNext,
                            )
                        LocalDensity.current.fontScale > 1.3f -> Column(
                            verticalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                        ) {
                            KnowlyPrimaryButton(
                                text = strings.check,
                                enabled = pending != null,
                                onClick = { pending?.let(onAnswer) },
                            )
                            KnowlyButton(
                                text = strings.skipped,
                                variant = KnowlyButtonVariant.Ghost,
                                fillWidth = true,
                                onClick = onSkip,
                            )
                        }
                        else -> Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            KnowlyButton(
                                text = strings.skipped,
                                variant = KnowlyButtonVariant.Ghost,
                                onClick = onSkip,
                            )
                            KnowlyPrimaryButton(
                                text = strings.check,
                                enabled = pending != null,
                                onClick = { pending?.let(onAnswer) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrillEntryInput(
    state: DrillSittingState,
    entry: QuestionBankEntry,
    strings: StudyStrings,
    examStrings: ExamPaperStrings,
    examGiven: String,
    onNativeChange: (DrillSubmission?) -> Unit,
    onExamChange: (String) -> Unit,
) {
    val enabled = state.phase == DrillPhase.ANSWERING
    val card = entry.nativeCard
    val question = entry.examQuestion
    when {
        card != null -> {
            val presented = remember(
                state.sessionId, state.index, entry.key, card.question,
                state.seed,
            ) {
                val mixed = state.seed xor
                    ((state.index + 1) * -1640531527) xor entry.key.hashCode()
                present(card.question, mixed)
            }
            QuestionInput(
                presented = presented, strings = strings,
                enabled = enabled,
                revealedCorrect = if (state.phase == DrillPhase.FEEDBACK) {
                    state.lastAttempt?.correct
                } else {
                    null
                },
                onChange = { submission ->
                    onNativeChange(
                        submission?.let { DrillSubmission.Native(it) },
                    )
                },
            )
        }
        question != null -> {
            // Single-question paper presentation: seeded shuffles
            // for options/items/matching exactly as deck practice.
            val paper = remember(
                state.sessionId, state.index, entry.key, question, state.seed,
            ) {
                ExamSittingState(
                    exam = Exam(
                        id = "drill:${state.sessionId}:${entry.key}",
                        title = question.question,
                        sections = listOf(
                            ExamSection(
                                id = "drill", title = "Drill",
                                questions = listOf(question),
                            ),
                        ),
                    ),
                    seed = state.seed xor entry.key.hashCode() xor
                        ((state.index + 1) * 31_337),
                    startedAt = 0L,
                )
            }
            ExamQuestionInput(
                state = paper, question = question, value = examGiven,
                enabled = enabled,
                revealed = state.phase != DrillPhase.ANSWERING,
                strings = examStrings,
                onChange = onExamChange,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrillSelfMarkCard(
    entry: QuestionBankEntry,
    practiceStrings: ExamPracticeStrings,
    onSelfMark: (Double) -> Unit,
) {
    val question = entry.examQuestion ?: return
    KnowlyCard(
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
        Column(
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
            },
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
        ) {
            Text(
                practiceStrings.answerKey,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            val key = examDisplayAnswer(question)
            if (key.isNotBlank()) {
                Text(key, style = MaterialTheme.typography.bodyMedium)
            }
            question.rubric.forEach { criterion ->
                Text(
                    "• ${criterion.criterion} [${criterion.points}]",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            question.explanation?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                practiceStrings.selfMarkPrompt,
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            ) {
                listOf(
                    practiceStrings.gotIt to 1.0,
                    practiceStrings.partlyGotIt to 0.5,
                    practiceStrings.missedIt to 0.0,
                ).forEach { (label, mark) ->
                    KnowlySecondaryButton(
                        text = label, onClick = { onSelfMark(mark) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DrillFeedbackCard(
    entry: QuestionBankEntry,
    attempt: DrillAttempt?,
    strings: StudyStrings,
    practiceStrings: ExamPracticeStrings,
) {
    val feedback = when {
        attempt == null -> ""
        attempt.skipped -> strings.skipped
        attempt.fraction >= 0.999 -> strings.correct
        attempt.fraction > 0.0 -> practiceStrings.partly.format(
            (attempt.fraction * 100).roundToInt(),
        )
        else -> strings.incorrect
    }
    val explanation = entry.nativeCard?.question?.explanation
        ?: entry.examQuestion?.explanation
    val answerKey = entry.nativeCard?.question?.canonicalAnswer()
        ?: entry.examQuestion?.let { examDisplayAnswer(it) }
    KnowlyCard(
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
        Text(
            feedback, style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                heading()
            },
        )
        explanation?.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(KnowlySpacing.Md))
            Text(it, style = MaterialTheme.typography.bodyLarge)
        }
        if (attempt?.correct != true && !answerKey.isNullOrBlank()) {
            Spacer(Modifier.height(KnowlySpacing.Md))
            Text(
                "${practiceStrings.answerKey}: $answerKey",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun DrillReviewRow(
    entry: QuestionBankEntry,
    attempt: DrillAttempt,
    strings: StudyStrings,
    practiceStrings: ExamPracticeStrings,
) {
    val answerKey = entry.nativeCard?.question?.canonicalAnswer()
        ?: entry.examQuestion?.let { examDisplayAnswer(it) }
    KnowlyCard(
        variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
        KnowlyEyebrow(
            when {
                attempt.skipped -> strings.skipped
                attempt.fraction >= 0.999 -> strings.correct
                attempt.fraction > 0.0 -> practiceStrings.partly.format(
                    (attempt.fraction * 100).roundToInt(),
                )
                else -> strings.incorrect
            },
        )
        Text(entry.prompt, style = MaterialTheme.typography.bodyLarge)
        if (!answerKey.isNullOrBlank()) {
            Text(answerKey, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
