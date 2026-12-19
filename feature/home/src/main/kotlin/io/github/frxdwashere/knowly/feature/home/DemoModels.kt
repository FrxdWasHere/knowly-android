package io.github.frxdwashere.knowly.feature.home

import io.github.frxdwashere.knowly.core.domain.Mulberry32
import io.github.frxdwashere.knowly.core.domain.seededShuffled
import io.github.frxdwashere.knowly.core.model.QuestionType

/**
 * UI models for the bundled demo profile. Demo data is clearly labelled in
 * the UI, lives only in memory, and has no export/sync code path.
 */
data class DemoQuestion(
    val id: String,
    val type: QuestionType?,
    val typeWireName: String,
    val prompt: String,
    val answer: String,
    val options: List<String> = emptyList(),
    val correctOptions: List<String> = emptyList(),
    val concept: String = "",
    val difficulty: String = "",
    val whyCorrect: String? = null,
    /** Extra answer detail for generic types (pairs, items, word bank…). */
    val details: List<String> = emptyList(),
)

data class DemoDeck(
    val id: String,
    val title: String,
    val subject: String,
    val description: String,
    val questions: List<DemoQuestion>,
) {
    val questionCount: Int get() = questions.size
}

/**
 * Options in presentation order. Seeded (mulberry32) so a session is
 * reproducible and stable across recomposition; authored order in the demo
 * asset is never mutated. True/false keeps its authored true-then-false
 * order, matching the stored values.
 */
fun presentedOptions(question: DemoQuestion, seed: Int): List<String> {
    if (question.type == QuestionType.TRUE_FALSE) return question.options
    if (question.options.size < 2) return question.options
    return question.options.seededShuffled(Mulberry32(seed + question.id.hashCode()))
}

/** Case-insensitive search over deck fields and card text/concepts. */
fun filterDecks(decks: List<DemoDeck>, query: String): List<DemoDeck> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return decks
    return decks.filter { deck ->
        deck.title.lowercase().contains(needle) ||
            deck.subject.lowercase().contains(needle) ||
            deck.description.lowercase().contains(needle) ||
            deck.questions.any { q ->
                q.prompt.lowercase().contains(needle) ||
                    q.concept.lowercase().contains(needle)
            }
    }
}

/**
 * Pure study-session state for the demo. Immutable; every transition
 * returns a new state so Compose can hold it in a single `remember`.
 *
 * Grading: multiple-choice / true-false grade on tap; multiple-select
 * grades on an explicit check; every other type reveals its answer and is
 * self-graded, so no question type can crash or dead-end the session.
 */
data class DemoSessionState(
    val questions: List<DemoQuestion>,
    val seed: Int = 42,
    val index: Int = 0,
    val answered: Int = 0,
    val correct: Int = 0,
    val selected: Set<String> = emptySet(),
    val revealed: Boolean = false,
    val lastCorrect: Boolean? = null,
    val finished: Boolean = questions.isEmpty(),
) {
    val total: Int get() = questions.size
    val current: DemoQuestion? get() = questions.getOrNull(index)
    val graded: Boolean get() = lastCorrect != null

    /** 0f..1f share of questions already graded. */
    val progress: Float
        get() = if (total == 0) 1f else answered.toFloat() / total.toFloat()

    /** Tap an option. Single-answer types grade immediately. */
    fun choose(option: String): DemoSessionState {
        val question = current ?: return this
        if (graded) return this
        return when (question.type) {
            QuestionType.MULTIPLE_SELECT -> copy(
                selected = if (option in selected) selected - option else selected + option,
            )
            QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> grade(
                chosen = setOf(option),
                isCorrect = option == question.answer,
            )
            else -> this
        }
    }

    /** Explicit check for multiple-select. No-op until something is chosen. */
    fun checkMultipleSelect(): DemoSessionState {
        val question = current ?: return this
        if (graded || question.type != QuestionType.MULTIPLE_SELECT || selected.isEmpty()) {
            return this
        }
        return grade(chosen = selected, isCorrect = selected == question.correctOptions.toSet())
    }

    /** Reveal the answer for flashcard / generic types (not yet graded). */
    fun reveal(): DemoSessionState = if (current == null || graded) this else copy(revealed = true)

    /** Self-grade after revealing. */
    fun selfGrade(knewIt: Boolean): DemoSessionState {
        if (current == null || graded || !revealed) return this
        return grade(chosen = selected, isCorrect = knewIt)
    }

    /** Advance. Only possible after the current question is graded. */
    fun next(): DemoSessionState {
        if (!graded) return this
        return if (index >= total - 1) {
            copy(finished = true)
        } else {
            copy(
                index = index + 1,
                selected = emptySet(),
                revealed = false,
                lastCorrect = null,
            )
        }
    }

    private fun grade(chosen: Set<String>, isCorrect: Boolean): DemoSessionState = copy(
        selected = chosen,
        revealed = true,
        lastCorrect = isCorrect,
        answered = answered + 1,
        correct = correct + if (isCorrect) 1 else 0,
    )

    companion object {
        /**
         * Start a session. [shuffleQuestions] uses the seeded shuffle for a
         * mixed Daily Review; a single deck keeps its authored order.
         */
        fun start(
            questions: List<DemoQuestion>,
            seed: Int = 42,
            shuffleQuestions: Boolean = false,
        ): DemoSessionState {
            val ordered = if (shuffleQuestions) {
                questions.seededShuffled(Mulberry32(seed))
            } else {
                questions
            }
            return DemoSessionState(questions = ordered, seed = seed)
        }
    }
}
