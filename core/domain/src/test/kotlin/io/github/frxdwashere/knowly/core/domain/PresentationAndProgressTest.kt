package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PresentationAndProgressTest {
    private fun question(type: QuestionType) = Question(
        id = QuestionId("q1"),
        type = type,
        question = "Synthetic",
        answer = "a",
        options = listOf("a", "b", "c", "d"),
        correctOptions = listOf("a", "b"),
        items = listOf("first", "second", "third"),
        pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen"), MatchPair("Na", "Sodium")),
        blanks = listOf("Maynila", "Pilipinas"),
        wordBank = listOf("Maynila", "Pilipinas", "Cebu", "Davao"),
    )

    @Test fun presentationShufflesArePermutationsAndAuthoredOrderUntouched() {
        val mc = question(QuestionType.MULTIPLE_CHOICE)
        val presented = present(mc, seed = 42)
        assertEquals(mc.options.sorted(), presented.options.sorted())
        assertEquals(listOf("a", "b", "c", "d"), mc.options)
        // Deterministic per seed.
        assertEquals(presented.options, present(mc, seed = 42).options)

        val ordering = question(QuestionType.ORDERING)
        assertEquals(
            ordering.items.sorted(),
            present(ordering, seed = 7).items.sorted(),
        )
        assertEquals(listOf("first", "second", "third"), ordering.items)

        val matching = question(QuestionType.MATCHING)
        val presentedMatching = present(matching, seed = 7)
        // Both sides shuffled independently (P0-05), each a permutation,
        // and no row is already correctly paired.
        assertEquals(listOf("H", "Na", "O"), presentedMatching.matchingLefts.sorted())
        assertEquals(
            listOf("Hydrogen", "Oxygen", "Sodium").sorted(),
            presentedMatching.matchingRights.sorted(),
        )
        val correctRight = matching.pairs.associate { it.left to it.right }
        presentedMatching.matchingLefts.forEachIndexed { i, left ->
            assertTrue(presentedMatching.matchingRights[i] != correctRight[left])
        }

        val wordBank = question(QuestionType.WORD_BANK)
        assertEquals(
            listOf("Cebu", "Davao", "Maynila", "Pilipinas"),
            present(wordBank, seed = 7).wordBankPool.sorted(),
        )
        // Pool = blanks + distractors not already blanks.
        assertEquals(
            listOf("Maynila", "Pilipinas", "Cebu", "Davao"),
            wordBankPool(wordBank),
        )
    }

    @Test fun trueFalsePresentationKeepsAuthoredOrder() {
        val tf = question(QuestionType.TRUE_FALSE).copy(options = listOf("true", "false"))
        assertEquals(listOf("true", "false"), present(tf, seed = 123).options)
    }

    @Test fun shuffleIsPermutationAcrossSeeds() {
        val input = (1..9).map { "item-$it" }
        for (seed in listOf(0, 1, 42, 20261219, -1, Int.MAX_VALUE)) {
            assertEquals(input.sorted(), input.seededShuffled(seed).sorted())
        }
        assertEquals(emptyList<String>(), emptyList<String>().seededShuffled(42))
        assertEquals(listOf("only"), listOf("only").seededShuffled(42))
    }

    @Test fun srsStageAndDue() {
        val now = 1_000_000L
        assertEquals(
            io.github.frxdwashere.knowly.core.model.SrsStage.NEW,
            cardStage(null),
        )
        assertTrue(isDue(null, now))
        val newCard = newSrsCard(now)
        assertEquals(2.5, newCard.ease, 1e-9)
        assertEquals(0.0, newCard.intervalDays, 1e-9)
        assertEquals(now, newCard.dueMs)
        assertEquals(0, newCard.reps)
        assertEquals(0L, newCard.lastReviewedMs)
        assertTrue(isDue(newCard, now))
        assertFalse(isDue(newCard.copy(dueMs = now + 1), now))
        assertEquals(
            io.github.frxdwashere.knowly.core.model.SrsStage.LEARNING,
            cardStage(newCard.copy(reps = 1, intervalDays = 0.0)),
        )
        assertEquals(
            io.github.frxdwashere.knowly.core.model.SrsStage.YOUNG,
            cardStage(newCard.copy(reps = 2, intervalDays = 20.0)),
        )
        assertEquals(
            io.github.frxdwashere.knowly.core.model.SrsStage.MATURE,
            cardStage(newCard.copy(reps = 3, intervalDays = 21.0)),
        )
    }

    @Test fun progressApplySessionFoldsTotalsStreakAndFlags() {
        val before = Progress(
            xp = 90,
            lifetimeXp = 90,
            streak = 3,
            longestStreak = 5,
            lastStudyDay = "2026-12-18",
            studyDays = mapOf("2026-12-18" to 10),
        )
        val after = before.applySession(
            totals = SessionTotals(
                answered = 4,
                correct = 3,
                skipped = 1,
                xpEarned = 40,
                durationMs = 60_000L,
                bestCombo = 3,
                accuracyPercent = 75.0,
                isQuiz = true,
            ),
            today = "2026-12-19",
            yesterday = "2026-12-18",
            hourOfDay = 5,
        )
        assertEquals(130L, after.xp)
        assertEquals(130L, after.lifetimeXp)
        assertEquals(4, after.streak)
        assertEquals(5, after.longestStreak)
        assertEquals("2026-12-19", after.lastStudyDay)
        assertEquals(4, after.studyDays["2026-12-19"])
        assertEquals(10, after.studyDays["2026-12-18"])
        assertTrue(after.earlyBird)
        assertFalse(after.nightOwl)
        assertEquals(1, after.quizzesCompleted)
        assertEquals(0, after.perfectQuizzes)
        assertEquals(75.0, after.bestAccuracy, 1e-9)
        // Level boundary crossed: 130 XP is level 2.
        assertEquals(2, levelFromXp(after.xp).level)
    }

    @Test fun progressXpOnlyGrantsXpWithoutStreakOrTotals() {
        val before = Progress(xp = 10, lifetimeXp = 10, streak = 2, lastStudyDay = "2026-12-18")
        val after = before.applySession(
            totals = SessionTotals(answered = 5, correct = 5, skipped = 0, xpEarned = 50),
            today = "2026-12-19",
            yesterday = "2026-12-18",
            hourOfDay = 2,
            xpOnly = true,
        )
        assertEquals(60L, after.xp)
        assertEquals(2, after.streak)
        assertEquals("2026-12-18", after.lastStudyDay)
        assertEquals(0, after.totalAnswered)
        assertFalse(after.nightOwl)
    }

    @Test fun mismatchedSubmissionFailsClosed() {
        val mc = question(QuestionType.MULTIPLE_CHOICE)
        assertFalse(grade(mc, AnswerSubmission.Selection(listOf("a"))).correct)
        assertFalse(grade(mc, AnswerSubmission.Skipped).correct)
        val ordering = question(QuestionType.ORDERING)
        assertFalse(grade(ordering, AnswerSubmission.Text("first | second | third")).correct)
        assertTrue(
            grade(
                ordering,
                AnswerSubmission.Sequence(listOf("first", "second", "third")),
            ).correct,
        )
    }
}
