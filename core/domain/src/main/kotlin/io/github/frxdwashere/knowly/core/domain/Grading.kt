package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionType

/**
 * A learner's structured response. The UI builds these directly; the flat
 * wire answer string is never parsed back into a response or an expected
 * answer (separator collisions make that lossy).
 */
sealed interface AnswerSubmission {
    /** Typed/selected text: multiple-choice, true-false, fill-blank, short-answer. */
    data class Text(val value: String) : AnswerSubmission

    /** Selected options: multiple-select (order-insensitive). */
    data class Selection(val values: List<String>) : AnswerSubmission

    /** Ordered values: ordering (item order) and word-bank (blank order). */
    data class Sequence(val values: List<String>) : AnswerSubmission

    /** Chosen pairs: matching (pair order-insensitive). */
    data class Pairs(val values: List<MatchPair>) : AnswerSubmission

    /** Flashcard self-grade ("Got it / Missed it"). The only way a flashcard passes. */
    data class SelfGrade(val remembered: Boolean) : AnswerSubmission

    /** Explicit skip. Never correct, never graded for SRS. */
    data object Skipped : AnswerSubmission
}

/**
 * Binary grading outcome (web parity: there is no partial credit).
 * [scoreFraction] is therefore exactly 1.0 or 0.0; it is kept as its own
 * field so a future partial-credit ruling does not have to reshape callers.
 * [similarity] is set only for fill-blank / short-answer text grading.
 */
data class GradeResult(
    val correct: Boolean,
    val scoreFraction: Double = if (correct) 1.0 else 0.0,
    val similarity: Double? = null,
)

const val FILL_BLANK_SIMILARITY_THRESHOLD: Double = 0.8
const val SHORT_ANSWER_SIMILARITY_THRESHOLD: Double = 0.55

/**
 * Grade [submission] against [question]'s structured fields.
 *
 * Fail-closed throughout: a mismatched submission kind, an empty structured
 * answer field, duplicates where the web rejects them, or a typed answer to
 * a flashcard all grade incorrect. Flashcards pass only via
 * [AnswerSubmission.SelfGrade].
 */
fun grade(question: Question, submission: AnswerSubmission): GradeResult {
    if (submission is AnswerSubmission.Skipped) return GradeResult(correct = false)
    return when (question.type) {
        QuestionType.FLASHCARD -> GradeResult(
            correct = submission is AnswerSubmission.SelfGrade && submission.remembered,
        )
        QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> {
            val given = (submission as? AnswerSubmission.Text)?.value
                ?: return GradeResult(correct = false)
            val normalizedGiven = normalizeAnswerText(given)
            GradeResult(
                correct = normalizedGiven.isNotEmpty() &&
                    normalizedGiven == normalizeAnswerText(question.answer),
            )
        }
        QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER -> {
            val given = (submission as? AnswerSubmission.Text)?.value
                ?: return GradeResult(correct = false)
            val threshold = if (question.type == QuestionType.FILL_BLANK) {
                FILL_BLANK_SIMILARITY_THRESHOLD
            } else {
                SHORT_ANSWER_SIMILARITY_THRESHOLD
            }
            val similarity = tokenSimilarity(given, question.answer)
            val normalizedGiven = normalizeAnswerText(given)
            GradeResult(
                correct = normalizedGiven.isNotEmpty() &&
                    (normalizedGiven == normalizeAnswerText(question.answer) ||
                        similarity >= threshold),
                similarity = similarity,
            )
        }
        QuestionType.MULTIPLE_SELECT -> {
            val selected = (submission as? AnswerSubmission.Selection)?.values
                ?: return GradeResult(correct = false)
            GradeResult(correct = gradeMultipleSelect(question.correctOptions, selected))
        }
        QuestionType.ORDERING -> {
            val given = (submission as? AnswerSubmission.Sequence)?.values
                ?: return GradeResult(correct = false)
            GradeResult(correct = gradeSequence(question.items, given))
        }
        QuestionType.WORD_BANK -> {
            val given = (submission as? AnswerSubmission.Sequence)?.values
                ?: return GradeResult(correct = false)
            GradeResult(correct = gradeSequence(question.blanks, given))
        }
        QuestionType.MATCHING -> {
            val given = (submission as? AnswerSubmission.Pairs)?.values
                ?: return GradeResult(correct = false)
            GradeResult(correct = gradeMatching(question.pairs, given))
        }
    }
}

/** Convenience boolean form of [grade]. */
fun isCorrect(question: Question, submission: AnswerSubmission): Boolean =
    grade(question, submission).correct

private fun gradeMultipleSelect(correctOptions: List<String>, selected: List<String>): Boolean {
    if (correctOptions.isEmpty() || correctOptions.size != selected.size) return false
    val correct = correctOptions.map(::normalizeInteractiveText)
    val chosen = selected.map(::normalizeInteractiveText)
    // Duplicates on either side are rejected, as on the web.
    if (correct.toSet().size != correct.size) return false
    if (chosen.toSet().size != chosen.size) return false
    return correct.all { it in chosen.toSet() }
}

private fun gradeSequence(expected: List<String>, given: List<String>): Boolean {
    if (expected.isEmpty() || expected.size != given.size) return false
    return expected.indices.all { index ->
        normalizeInteractiveText(expected[index]) == normalizeInteractiveText(given[index])
    }
}

private fun gradeMatching(expected: List<MatchPair>, given: List<MatchPair>): Boolean {
    if (expected.isEmpty() || expected.size != given.size) return false
    val expectedMap = expected.associate {
        normalizeInteractiveText(it.left) to normalizeInteractiveText(it.right)
    }
    val givenMap = given.associate {
        normalizeInteractiveText(it.left) to normalizeInteractiveText(it.right)
    }
    // Duplicate left sides collapse in a map; a size change means duplicates.
    if (expectedMap.size != expected.size || givenMap.size != given.size) return false
    return expectedMap == givenMap
}
