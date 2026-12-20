package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionType

/**
 * How one question is presented in a session. Presentation order is derived
 * from a seed and never written back: the authored order in storage
 * ([Question.options], [Question.items], [Question.pairs],
 * [Question.wordBank]) stays untouched.
 *
 * Only the field relevant to the question type is populated:
 * - multiple-choice / multiple-select: [options] shuffled (never the
 *   authored order verbatim when there is more than one option).
 * - true-false: [options] fixed True-then-False, whatever was authored.
 * - ordering: [items] deranged — no item sits in its correct position.
 * - matching: [matchingLefts] and [matchingRights] shuffled
 *   independently, with no correctly-paired row aligned.
 * - word-bank: [wordBankPool] shuffled (blanks + distractors), never the
 *   authored pool order verbatim.
 *
 * Callers must supply a fresh seed per session attempt (and per question,
 * e.g. via [SessionState.currentPresentation]); a fixed seed re-deals the
 * identical presentation forever.
 */
data class PresentedQuestion(
    val question: Question,
    val options: List<String> = emptyList(),
    val items: List<String> = emptyList(),
    val matchingLefts: List<String> = emptyList(),
    val matchingRights: List<String> = emptyList(),
    val wordBankPool: List<String> = emptyList(),
)

/**
 * The draggable word pool for a word-bank question: the blanks plus any
 * authored [Question.wordBank] entries that are not already blanks
 * (web `wordBankPool`, exact-match filter).
 */
fun wordBankPool(question: Question): List<String> {
    val extra = question.wordBank.filter { it !in question.blanks }
    return question.blanks + extra
}

private const val MAX_SHUFFLE_TRIES = 16

/**
 * Shuffle until [acceptable] holds (bounded tries), else use [fallback],
 * which callers choose so the guard holds by construction for distinct
 * values (a one-step rotation, or the matching cross-pairing).
 */
private fun <T> shuffledUntil(
    values: List<T>,
    random: Mulberry32,
    fallback: List<T>,
    acceptable: (List<T>) -> Boolean,
): List<T> {
    if (values.size < 2) return values
    repeat(MAX_SHUFFLE_TRIES) {
        val shuffled = values.seededShuffled(random)
        if (acceptable(shuffled)) return shuffled
    }
    return fallback
}

private fun <T> List<T>.rotated(): List<T> =
    if (size < 2) this else drop(1) + first()

/** Present [question] with presentation order shuffled by [seed] (mulberry32). */
fun present(question: Question, seed: Int): PresentedQuestion {
    val random = Mulberry32(seed)
    return when (question.type) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT ->
            PresentedQuestion(
                question,
                options = shuffledUntil(question.options, random, question.options.rotated()) {
                    it != question.options
                },
            )
        QuestionType.TRUE_FALSE ->
            // Fixed True-then-False; authored ["yes","no"]-style options
            // from a tolerant restore can never make the question
            // unpassable or flip the order.
            PresentedQuestion(question, options = listOf("true", "false"))
        QuestionType.ORDERING ->
            PresentedQuestion(
                question,
                items = shuffledUntil(question.items, random, question.items.rotated()) { shuffled ->
                    shuffled.indices.none { shuffled[it] == question.items[it] }
                },
            )
        QuestionType.MATCHING -> {
            val lefts = question.pairs.map { it.left }
            val rights = question.pairs.map { it.right }
            val correctRight = question.pairs.associate { it.left to it.right }
            val presentedLefts = shuffledUntil(lefts, random, lefts.rotated()) { it != lefts }
            // Rights shuffled independently of the lefts; fallback pairs
            // each left with the next left's right, so no row is aligned.
            val fallbackRights = presentedLefts.indices.map { i ->
                correctRight.getValue(presentedLefts[(i + 1) % presentedLefts.size])
            }
            val presentedRights = if (rights.size < 2) {
                rights
            } else {
                shuffledUntil(rights, random, fallbackRights) { shuffled ->
                    shuffled.indices.none { shuffled[it] == correctRight[presentedLefts[it]] }
                }
            }
            PresentedQuestion(
                question,
                matchingLefts = presentedLefts,
                matchingRights = presentedRights,
            )
        }
        QuestionType.WORD_BANK -> {
            val pool = wordBankPool(question)
            PresentedQuestion(
                question,
                wordBankPool = shuffledUntil(pool, random, pool.rotated()) { it != pool },
            )
        }
        QuestionType.FLASHCARD, QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER ->
            PresentedQuestion(question)
    }
}
