package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import org.junit.Assert.assertEquals
import org.junit.Test

class TagExplorerTest {

    private val now = 10_000_000L

    private fun library(): StudyLibrary {
        val deck = Deck(
            id = DeckId("math"), title = "Math", subject = "Math",
            tags = listOf("numbers"),
            questions = listOf(
                Question(
                    id = QuestionId("mc"), type = QuestionType.MULTIPLE_CHOICE,
                    question = "2+2?", answer = "4",
                    options = listOf("3", "4"), tags = listOf("motion"),
                ),
            ),
            suspended = setOf(QuestionId("eq2")),
            masteredIds = setOf(QuestionId("eq1")),
            srs = mapOf(
                QuestionId("eq1") to SrsCard(
                    ease = 2.2, reps = 3, lapses = 1, dueMs = 0L, streak = 0,
                ),
            ),
        )
        return StudyLibrary(
            decks = listOf(deck),
            progress = Progress(),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.COMPUTATION,
                        question = "Speed?", answer = "72 km/h",
                        tags = listOf("motion"),
                    ),
                    position = 1,
                ),
                // Exam-only tag: invisible under native-only counts.
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("eq2"),
                    question = ExamQuestion(
                        id = "eq2", type = ExamQuestionType.ESSAY,
                        question = "Discuss fractions.",
                        tags = listOf("essay-only"),
                    ),
                    position = 2,
                ),
                // Identity-only ref: counts under deck tags, as in stats.
                ExamGradeCardRef(DeckId("math"), QuestionId("eq3")),
                // Duplicate ref, native-id collision and orphan deck:
                // none may double-count.
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.COMPUTATION,
                        question = "Duplicate copy?",
                        tags = listOf("motion"),
                    ),
                    position = 3,
                ),
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("mc"),
                    question = ExamQuestion(
                        id = "mc", type = ExamQuestionType.COMPUTATION,
                        question = "Collision copy?",
                        tags = listOf("motion"),
                    ),
                ),
                ExamGradeCardRef(
                    DeckId("gone"), QuestionId("eq9"),
                    question = ExamQuestion(
                        id = "eq9", type = ExamQuestionType.ESSAY,
                        question = "Orphan?",
                        tags = listOf("motion", "orphan-only"),
                    ),
                ),
            ),
        )
    }

    @Test
    fun tagStats_spanNativeAndExamGradePool() {
        val tags = library().tagStats(now).associateBy { it.tag }

        // Deck tag covers native + exam-grade + identity-only, and
        // agrees with the hub/stats card count for the same library.
        val numbers = tags.getValue("numbers")
        assertEquals(4, numbers.cardCount)
        assertEquals(
            libraryStats(
                library().decks, Progress(), now,
                examGrade = library().examGrade,
            ).cardCount,
            numbers.cardCount,
        )
        assertEquals(1, numbers.deckCount)
        // mc + eq3 unseen-due, eq1 due; eq2 paused is not due.
        assertEquals(3, numbers.dueCount)
        assertEquals(1, numbers.weakCount)
        assertEquals(1, numbers.masteredCount)
        assertEquals(1, numbers.suspendedCount)

        // Shared tag counts both pools once each.
        assertEquals(2, tags.getValue("motion").cardCount)
        // Exam-only tag surfaces; orphan-only tag does not.
        assertEquals(1, tags.getValue("essay-only").cardCount)
        assertEquals(1, tags.getValue("essay-only").suspendedCount)
        assertEquals(null, tags["orphan-only"])
    }

    @Test
    fun tagStats_trimmedDuplicateTagsCountOncePerCard() {
        val deck = Deck(
            id = DeckId("d"), title = "D", subject = "S",
            tags = listOf(" bio "),
            questions = listOf(
                Question(
                    id = QuestionId("q"), type = QuestionType.TRUE_FALSE,
                    question = "Sky is blue", answer = "true",
                    tags = listOf("bio", " bio", ""),
                ),
            ),
        )
        val tags = StudyLibrary(listOf(deck), Progress()).tagStats(now)
        assertEquals(listOf("bio"), tags.map { it.tag })
        assertEquals(1, tags.single().cardCount)
    }
}
