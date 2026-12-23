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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.domain.examDisplayAnswer
import io.github.frxdwashere.knowly.core.domain.gradeExamQuestionFraction
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.feature.studysystems.ExamSittingState
import kotlin.math.roundToInt

/** Labels for single-question exam-grade practice (checkpoint/deck). */
data class ExamPracticeStrings(
    val check: String = "Check answer",
    val correct: String = "Correct",
    val partly: String = "Partly correct — %d%% of the marks",
    val notYet: String = "Not yet",
    val answerKey: String = "Answer key",
    val selfMarkPrompt: String =
        "Compare with the mark scheme, then mark yourself honestly.",
    val gotIt: String = "Got it",
    val partlyGotIt: String = "Partly",
    val missedIt: String = "Missed it",
    val tryAgain: String = "Try again",
) {
    companion object {
        val English = ExamPracticeStrings()
        val Filipino = ExamPracticeStrings(
            check = "Suriin ang sagot",
            correct = "Tama",
            partly = "Bahagyang tama — %d%% ng marka",
            notYet = "Hindi pa",
            answerKey = "Susing sagot",
            selfMarkPrompt =
                "Ihambing sa mark scheme, tapos markahan ang sarili nang tapat.",
            gotIt = "Nakuha ko",
            partlyGotIt = "Bahagya",
            missedIt = "Hindi ko nakuha",
            tryAgain = "Subukan ulit",
        )
    }
}

/**
 * One exam-grade question, sat inline (reader checkpoint or deck
 * practice): the same 29-type input and grading as a Proper Exam
 * paper, with immediate feedback. Self-marked types reveal the
 * answer key / rubric and take an honest self-mark; they are never
 * auto-passed. [onAnswered] fires once per attempt with the earned
 * fraction (0–1); the caller records progress/stats.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExamQuestionPractice(
    question: ExamQuestion,
    seed: Int,
    onAnswered: (fraction: Double) -> Unit,
    modifier: Modifier = Modifier,
    strings: ExamPaperStrings = ExamPaperStrings.English,
    practiceStrings: ExamPracticeStrings = ExamPracticeStrings.English,
) {
    var attempt by remember(question.id) { mutableIntStateOf(0) }
    val state = remember(question, seed, attempt) {
        ExamSittingState(
            exam = Exam(
                id = "practice:${question.id}",
                title = question.question,
                sections = listOf(
                    ExamSection(
                        id = "practice",
                        title = "Practice",
                        questions = listOf(question),
                    ),
                ),
            ),
            seed = seed + attempt * 31_337,
            startedAt = 0L,
        )
    }
    var given by remember(question.id, attempt) { mutableStateOf("") }
    var fraction by remember(question.id, attempt) {
        mutableStateOf<Double?>(null)
    }
    var awaitingSelfMark by remember(question.id, attempt) {
        mutableStateOf(false)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Lg),
    ) {
        Text(question.question, style = MaterialTheme.typography.titleLarge)
        ExamQuestionInput(
            state = state,
            question = question,
            value = given,
            enabled = fraction == null && !awaitingSelfMark,
            revealed = fraction != null || awaitingSelfMark,
            strings = strings,
            onChange = { given = it },
        )
        when {
            awaitingSelfMark -> {
                Column(
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    Text(
                        practiceStrings.answerKey,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val key = examDisplayAnswer(question)
                    if (key.isNotBlank()) {
                        Text(key, style = MaterialTheme.typography.bodyMedium)
                    }
                    question.rubric.forEach { criterion ->
                        Text(
                            "• ${criterion.criterion} " +
                                "[${criterion.points}]",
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
                        horizontalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalArrangement =
                            Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        listOf(
                            practiceStrings.gotIt to 1.0,
                            practiceStrings.partlyGotIt to 0.5,
                            practiceStrings.missedIt to 0.0,
                        ).forEach { (label, mark) ->
                            KnowlySecondaryButton(
                                text = label,
                                onClick = {
                                    val earned = gradeExamQuestionFraction(
                                        question, given, mark,
                                    )
                                    awaitingSelfMark = false
                                    fraction = earned
                                    onAnswered(earned)
                                },
                            )
                        }
                    }
                }
            }
            fraction == null -> {
                KnowlyPrimaryButton(
                    text = practiceStrings.check,
                    enabled = given.isNotBlank(),
                    onClick = {
                        if (question.isSelfMarked) {
                            awaitingSelfMark = true
                        } else {
                            val earned =
                                gradeExamQuestionFraction(question, given)
                            fraction = earned
                            onAnswered(earned)
                        }
                    },
                )
            }
            else -> {
                val earned = fraction ?: 0.0
                Column(
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    Text(
                        when {
                            earned >= 0.999 -> practiceStrings.correct
                            earned > 0.0 -> practiceStrings.partly.format(
                                (earned * 100).roundToInt(),
                            )
                            else -> practiceStrings.notYet
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (earned < 0.999) {
                        val key = examDisplayAnswer(question)
                        if (key.isNotBlank()) {
                            Text(
                                "${practiceStrings.answerKey}: $key",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    question.explanation?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(KnowlySpacing.Md))
                    KnowlyButton(
                        text = practiceStrings.tryAgain,
                        variant = KnowlyButtonVariant.Ghost,
                        onClick = { attempt++ },
                    )
                }
            }
        }
    }
}
