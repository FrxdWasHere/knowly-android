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
 * - multiple-choice / multiple-select: [options] shuffled.
 * - true-false: [options] in authored order (True before False).
 * - ordering: [items] shuffled (the learner re-orders them).
 * - matching: [matchingLefts] in authored order, [matchingRights] shuffled.
 * - word-bank: [wordBankPool] shuffled (blanks + distractors).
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

/** Present [question] with presentation order shuffled by [seed] (mulberry32). */
fun present(question: Question, seed: Int): PresentedQuestion {
    val random = Mulberry32(seed)
    return when (question.type) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT ->
            PresentedQuestion(question, options = question.options.seededShuffled(random))
        QuestionType.TRUE_FALSE ->
            PresentedQuestion(
                question,
                options = question.options.ifEmpty { listOf("true", "false") },
            )
        QuestionType.ORDERING ->
            PresentedQuestion(question, items = question.items.seededShuffled(random))
        QuestionType.MATCHING -> PresentedQuestion(
            question,
            matchingLefts = question.pairs.map { it.left },
            matchingRights = question.pairs.map { it.right }.seededShuffled(random),
        )
        QuestionType.WORD_BANK ->
            PresentedQuestion(question, wordBankPool = wordBankPool(question).seededShuffled(random))
        QuestionType.FLASHCARD, QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER ->
            PresentedQuestion(question)
    }
}
