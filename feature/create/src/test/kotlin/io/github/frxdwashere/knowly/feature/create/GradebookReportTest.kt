package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.model.ConceptStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Web `/gradebook` + `/report` semantics (gradebook.ts / report.tsx). */
class GradebookReportTest {

    private fun session(
        id: String,
        deckId: String? = "d1",
        endedAtMs: Long = 1_000L,
        total: Int = 10,
        answered: Int = 10,
        correct: Int = 8,
        xp: Int = 50,
        durationMs: Long = 600_000L,
        percentage: Double? = null,
        passingScore: Int? = null,
    ) = SessionGrade(
        sessionId = id,
        deckId = deckId,
        mode = "quiz",
        startedAtMs = endedAtMs - durationMs,
        endedAtMs = endedAtMs,
        total = total,
        answered = answered,
        correct = correct,
        xpEarned = xp,
        durationMs = durationMs,
        percentage = percentage,
        passingScore = passingScore,
    )

    private val decks = listOf(
        DeckGradeInput("d1", "Bio", "Science", 20),
        DeckGradeInput("d2", "Algebra", "Math", 20),
    )

    @Test fun emptyHistoryIsHonestNoAttempts() {
        val data = buildGradebook(decks, emptyList(), emptyList(), emptyMap())
        assertEquals(0, data.attempts)
        assertNull(data.average)
        assertEquals(listOf(DragLine.NoAttempts), data.dragSummary)
        assertTrue(data.decks.all { it.attempts == 0 && it.average == null })
    }

    @Test fun deckAverageIsQuestionWeightedAndSkipsExcluded() {
        // 2-question 100% + 30-question 50% (10 skipped of 40 asked):
        // weighted over answered = 17/32 = 53.1, not mean-of-percents.
        val data = buildGradebook(
            decks, emptyList(),
            listOf(
                session("s1", total = 2, answered = 2, correct = 2),
                session(
                    "s2", endedAtMs = 2_000L,
                    total = 40, answered = 30, correct = 15,
                ),
            ),
            emptyMap(),
        )
        val row = data.decks.first { it.deckId == "d1" }
        assertEquals(2, row.attempts)
        assertEquals(53.1, row.average!!, 0.001)
        assertEquals(100.0, row.best!!, 0.001)
        assertEquals(37.5, row.lastPercentage!!, 0.001) // skips count as blanks
        assertEquals(70, row.passingScore)
    }

    @Test fun trendIsRecentThreeMinusEarlier() {
        val sessions = (1..5).map { i ->
            session(
                "s$i", endedAtMs = i * 1_000L,
                correct = if (i <= 2) 10 else 5,
            )
        }
        val row = buildGradebook(decks, emptyList(), sessions, emptyMap())
            .decks.first { it.deckId == "d1" }
        assertEquals(-50.0, row.trend!!, 0.001)
    }

    @Test fun trendNullWithoutEarlierAttempts() {
        val row = buildGradebook(
            decks, emptyList(), listOf(session("s1")), emptyMap(),
        ).decks.first { it.deckId == "d1" }
        assertNull(row.trend)
    }

    @Test fun storedPercentageAndPassingScoreWin() {
        val row = buildGradebook(
            decks, emptyList(),
            listOf(session("s1", percentage = 42.5, passingScore = 80)),
            emptyMap(),
        ).decks.first { it.deckId == "d1" }
        assertEquals(42.5, row.best!!, 0.001)
        assertEquals(42.5, row.lastPercentage!!, 0.001)
        assertEquals(80, row.passingScore)
    }

    @Test fun courseAndSubjectRollupsCombine() {
        val course = CourseGradeInput(
            courseId = "c1", title = "Chem", subject = "Science",
            lessonsCompleted = 3, lessonsTotal = 5,
            assessments = listOf(
                AssessmentGradeInput(
                    "a1", "Quiz 1",
                    listOf(
                        AssessmentAttemptGrade(1_000L, 8.0, 10.0, 80.0),
                        AssessmentAttemptGrade(2_000L, 9.0, 10.0, 90.0),
                    ),
                ),
            ),
        )
        val data = buildGradebook(
            decks, listOf(course), listOf(session("s1")), emptyMap(),
        )
        val courseRow = data.courses.single()
        assertEquals(2, courseRow.attempts)
        assertEquals(85.0, courseRow.average!!, 0.001)
        assertEquals(90.0, courseRow.best!!, 0.001)
        // Science: deck 8/10 + course 17/20 = 25/30, 3 attempts.
        val science = data.subjects.first { it.subject == "Science" }
        assertEquals(3, science.attempts)
        assertEquals(83.3, science.average!!, 0.001)
        assertEquals(3, data.attempts)
    }

    @Test fun weakestConceptsNeedThreeAttemptsSortedCapped() {
        val stats = mapOf(
            "noise" to ConceptStat(correct = 0, total = 1),
            "cells" to ConceptStat(correct = 1, total = 4),
            "atoms" to ConceptStat(correct = 3, total = 4),
        )
        val data = buildGradebook(decks, emptyList(), emptyList(), stats)
        assertEquals(listOf("cells", "atoms"), data.weakestConcepts.map { it.concept })
        assertEquals(25.0, data.weakestConcepts.first().accuracy, 0.001)
    }

    @Test fun dragSummaryNamesLowestBelowPassSlippingWeakest() {
        val sessions = (1..5).map { i ->
            session(
                "s$i", endedAtMs = i * 1_000L,
                correct = if (i <= 2) 10 else 2,
            )
        }
        val data = buildGradebook(
            decks, emptyList(), sessions,
            mapOf("cells" to ConceptStat(correct = 1, total = 4)),
        )
        assertTrue(data.dragSummary.first() is DragLine.LowestSubject)
        assertTrue(data.dragSummary.any { it is DragLine.BelowPass })
        assertTrue(data.dragSummary.any { it is DragLine.Slipping })
        assertTrue(data.dragSummary.size <= GRADEBOOK_DRAG_SUMMARY_LIMIT)
    }

    @Test fun reportTotalsRangeAndPerDeck() {
        val day = 86_400_000L
        val sessions = listOf(
            session("s1", endedAtMs = 10 * day, answered = 10, correct = 8, xp = 50),
            session(
                "s2", deckId = "d2", endedAtMs = 11 * day,
                answered = 5, correct = 5, xp = 30, durationMs = 300_000L,
            ),
            session("old", endedAtMs = 1 * day, answered = 99, correct = 99),
        )
        val report = buildProgressReport(
            sessions = sessions,
            fromMs = 10 * day,
            toMs = 11 * day + day - 1,
            deckTitles = mapOf("d1" to "Bio", "d2" to "Algebra"),
            dayStartMs = { it - it % day },
        )
        assertEquals(2, report.sessions)
        assertEquals(15, report.answered)
        assertEquals(13, report.correct)
        assertEquals(87, report.accuracyPercent)
        assertEquals(80, report.xpEarned)
        assertEquals(15L, report.minutes)
        assertEquals(2, report.studyDays)
        assertEquals(2, report.rangeDays)
        assertEquals(listOf("Bio", "Algebra"), report.perDeck.map { it.title })
        assertEquals(80, report.perDeck.first().accuracyPercent)
    }

    @Test fun reportEmptyRange() {
        val report = buildProgressReport(
            sessions = listOf(session("s1", endedAtMs = 1_000L)),
            fromMs = 10_000L, toMs = 20_000L,
            deckTitles = emptyMap(),
            dayStartMs = { it },
        )
        assertEquals(0, report.sessions)
        assertEquals(0, report.accuracyPercent)
        assertTrue(report.perDeck.isEmpty())
    }
}
