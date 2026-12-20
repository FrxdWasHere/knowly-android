package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard

internal fun mc(
    id: String,
    difficulty: Difficulty = Difficulty.MEDIUM,
    concept: String? = null,
    tags: List<String> = emptyList(),
    answer: String = "right-$id",
): Question = Question(
    id = QuestionId(id), type = QuestionType.MULTIPLE_CHOICE,
    question = "Question $id?", answer = answer, difficulty = difficulty,
    options = listOf(answer, "wrong-a-$id", "wrong-b-$id", "wrong-c-$id"),
    concept = concept, tags = tags,
)

internal fun srs(
    lapses: Int = 0, ease: Double = 2.5, reps: Int = 3,
    intervalDays: Double = 5.0, dueMs: Long = 0L, streak: Int = 2,
): SrsCard = SrsCard(
    ease = ease, intervalDays = intervalDays, dueMs = dueMs,
    reps = reps, lapses = lapses, lastReviewedMs = 1_000L, streak = streak,
)

internal fun deck(
    id: String = "deck-1",
    questions: List<Question>,
    srs: Map<String, SrsCard> = emptyMap(),
    suspended: Set<String> = emptySet(),
    mastered: Set<String> = emptySet(),
    bookmarks: Set<String> = emptySet(),
    subject: String = "Science",
    tags: List<String> = emptyList(),
): Deck = Deck(
    id = DeckId(id), title = "Deck $id", subject = subject, tags = tags,
    questions = questions,
    srs = srs.mapKeys { QuestionId(it.key) },
    suspended = suspended.map { QuestionId(it) }.toSet(),
    masteredIds = mastered.map { QuestionId(it) }.toSet(),
    bookmarks = bookmarks.map { QuestionId(it) }.toSet(),
)

internal fun progressWithConcepts(): Progress = Progress(
    xp = 500, lifetimeXp = 500, totalAnswered = 100, totalCorrect = 70,
    streak = 8, longestStreak = 12, bestCombo = 11, bestAccuracy = 95.0,
    perfectQuizzes = 1, quizzesCompleted = 12, nightOwl = true,
    conceptStats = mapOf(
        "Cells" to ConceptStat(correct = 2, total = 10),
        "Atoms" to ConceptStat(correct = 9, total = 10),
        "Tiny" to ConceptStat(correct = 0, total = 2),
    ),
)
