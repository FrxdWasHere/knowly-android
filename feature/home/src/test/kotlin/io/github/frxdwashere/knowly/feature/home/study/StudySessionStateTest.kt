package io.github.frxdwashere.knowly.feature.home.study

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionPhase
import io.github.frxdwashere.knowly.core.domain.SessionState
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsGrade
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StudySessionStateTest {

    private fun question(id: String, type: QuestionType = QuestionType.MULTIPLE_CHOICE) =
        Question(id = QuestionId(id), type = type, question = "Q $id", answer = "A")

    // -- Draft transitions ---------------------------------------------------

    @Test fun toggleMultiSelectedAddsAndRemovesPreservingOrder() {
        var selected = toggleMultiSelected(emptyList(), "B")
        selected = toggleMultiSelected(selected, "A")
        assertEquals(listOf("B", "A"), selected)
        assertEquals(listOf("A"), toggleMultiSelected(selected, "B"))
    }

    @Test fun moveOrderingItemMovesAndClampsAtEnds() {
        val items = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), moveOrderingItem(items, 0, 1))
        assertEquals(listOf("a", "c", "b"), moveOrderingItem(items, 2, -1))
        assertEquals(items, moveOrderingItem(items, 0, -1))
        assertEquals(items, moveOrderingItem(items, 2, 1))
        assertEquals(items, moveOrderingItem(items, 9, -1))
    }

    @Test fun matchingPairsLeftFirstAndReplacesConflicts() {
        var draft = StudyDraft()
        // Right-first is a no-op: a left item must be selected first.
        assertEquals(draft, matchingPairWithRight(draft, "1"))
        draft = matchingSelectLeft(draft, "x")
        draft = matchingPairWithRight(draft, "1")
        assertEquals(listOf(MatchPair("x", "1")), draft.matchPairs)
        assertNull(draft.matchSelectedLeft)
        // Re-pairing the same left replaces its old pair.
        draft = matchingPairWithRight(matchingSelectLeft(draft, "x"), "2")
        assertEquals(listOf(MatchPair("x", "2")), draft.matchPairs)
        // Pairing another left to a used right steals the right.
        draft = matchingPairWithRight(matchingSelectLeft(draft, "y"), "2")
        assertEquals(listOf(MatchPair("y", "2")), draft.matchPairs)
        // Selecting the same left twice deselects it.
        assertNull(matchingSelectLeft(matchingSelectLeft(draft, "z"), "z").matchSelectedLeft)
    }

    @Test fun matchingClearPairAndClearAll() {
        var draft = StudyDraft(
            matchSelectedLeft = "x",
            matchPairs = listOf(MatchPair("x", "1"), MatchPair("y", "2")),
        )
        draft = matchingClearPair(draft, "x")
        assertEquals(listOf(MatchPair("y", "2")), draft.matchPairs)
        assertNull(draft.matchSelectedLeft)
        assertEquals(StudyDraft(), matchingClearAll(draft))
    }

    @Test fun wordBankFillNextRemoveAndAvailabilityWithDuplicates() {
        var filled: List<String?> = listOf(null, null, null)
        filled = wordBankFillNext(filled, "the")
        filled = wordBankFillNext(filled, "cat")
        assertEquals(listOf("the", "cat", null), filled)
        filled = wordBankRemoveAt(filled, 0)
        assertEquals(listOf(null, "cat", null), filled)
        // Fills the first empty blank, not the last.
        assertEquals(listOf("dog", "cat", null), wordBankFillNext(filled, "dog"))
        // Full / out-of-range are no-ops.
        val full = listOf("a", "b")
        assertEquals(full, wordBankFillNext(full, "c"))
        assertEquals(full, wordBankRemoveAt(full, 5))
        // Duplicate pool words stay available until every copy is placed.
        assertEquals(
            listOf("the", "sat"),
            wordBankAvailable(listOf("the", "the", "cat", "sat"), listOf("the", "cat", null)),
        )
    }

    @Test fun draftForSeedsOrderingAndBlanksFromPresentation() {
        val q = question("q1", QuestionType.WORD_BANK).copy(blanks = listOf("a", "b"))
        val draft = draftFor(
            PresentedQuestion(q, items = listOf("i2", "i1"), wordBankPool = listOf("b", "a")),
        )
        assertEquals(listOf("i2", "i1"), draft.ordering)
        assertEquals(listOf(null, null), draft.wordFilled)
    }

    @Test fun eventIdIsStableAndDayKeysRollBack() {
        assertEquals(
            "session-1:3:q|9",
            studyEventId("session-1", 3, QuestionId("q|9")),
        )
        assertEquals(
            "2026-12-19" to "2026-12-18",
            studyDayKeys(LocalDate.of(2026, 12, 19)),
        )
        assertEquals(
            "2026-01-01" to "2025-12-31",
            studyDayKeys(LocalDate.of(2026, 1, 1)),
        )
    }

    // -- Saveable codec ------------------------------------------------------

    private fun snapshot(): StudyUiSnapshot {
        val questions = listOf(
            question("q|1;,%~\n"),
            question("q2", QuestionType.MATCHING),
            question("q3", QuestionType.WORD_BANK),
        )
        val session = SessionState(
            mode = SessionMode.REVIEW,
            questions = questions,
            index = 1,
            phase = SessionPhase.PRESENTING,
            answers = listOf(
                CommittedAnswer(
                    eventId = "s:0:q|1;,%~\n",
                    questionId = questions[0].id,
                    type = QuestionType.MULTIPLE_CHOICE,
                    difficulty = Difficulty.HARD,
                    concept = "Waves | optics; 100%",
                    correct = true,
                    skipped = false,
                    xpEarned = 17,
                    srsGrade = SrsGrade.GOOD,
                    comboAfter = 1,
                    timeMs = 4_200L,
                    hintUsed = true,
                ),
            ),
            combo = 1,
            bestCombo = 3,
            xpEarned = 17,
            seed = 42,
            srsCards = mapOf(
                questions[0].id to SrsCard(
                    ease = 2.6,
                    intervalDays = 6.0,
                    dueMs = 1_700_000_000_000L,
                    reps = 2,
                    lapses = 1,
                    lastReviewedMs = 1_699_000_000_000L,
                    streak = 2,
                ),
            ),
            startedAtMs = 1_699_999_000_000L,
        )
        return StudyUiSnapshot(
            sessionId = "study-1|2;3",
            session = session,
            draft = StudyDraft(
                selected = "B|C",
                multiSelected = listOf("A", "C;D"),
                text = "typed, answer ~100%\nsecond line",
                hintShown = true,
                revealed = true,
                ordering = listOf("second", "first"),
                matchSelectedLeft = "left|1",
                matchPairs = listOf(MatchPair("l,1", "r;1"), MatchPair("l2", "r~2")),
                wordFilled = listOf("the", null, "cat"),
                pending = AnswerSubmission.Pairs(listOf(MatchPair("l,1", "r;1"))),
            ),
            streak = 5,
            finishSent = false,
            questionStartedAtMs = 123L,
        )
    }

    @Test fun snapshotRoundTripsExactlyExceptQuestionTimer() {
        val original = snapshot()
        val decoded = decodeStudySnapshot(
            encoded = encodeStudySnapshot(original),
            mode = SessionMode.REVIEW,
            questions = original.session.questions,
            seed = 42,
            nowMs = 999L,
        )
        // Timer restarts at restore; everything else is exact.
        assertEquals(original.copy(questionStartedAtMs = 999L), decoded)
    }

    @Test fun snapshotRoundTripsEveryPendingSubmissionKind() {
        val pendings: List<AnswerSubmission?> = listOf(
            null,
            AnswerSubmission.Text("a|b;c,d~e%f\ng"),
            AnswerSubmission.Selection(listOf("A", "B|C")),
            AnswerSubmission.Sequence(listOf("x", "y;z")),
            AnswerSubmission.Pairs(listOf(MatchPair("l|1", "r,1"))),
            AnswerSubmission.SelfGrade(remembered = true),
            AnswerSubmission.SelfGrade(remembered = false),
            AnswerSubmission.Skipped,
        )
        for (pending in pendings) {
            val original = snapshot().let {
                it.copy(draft = it.draft.copy(pending = pending))
            }
            val decoded = decodeStudySnapshot(
                encodeStudySnapshot(original),
                SessionMode.REVIEW,
                original.session.questions,
                seed = 42,
                nowMs = 0L,
            )
            assertEquals(pending, decoded?.draft?.pending)
        }
    }

    @Test fun decodeRejectsMismatchAndCorruption() {
        val original = snapshot()
        val encoded = encodeStudySnapshot(original)
        val questions = original.session.questions
        assertNull(decodeStudySnapshot(null, SessionMode.REVIEW, questions, 42, 0L))
        assertNull(decodeStudySnapshot("", SessionMode.REVIEW, questions, 42, 0L))
        assertNull(decodeStudySnapshot("garbage", SessionMode.REVIEW, questions, 42, 0L))
        // Different mode, seed, or question set: start fresh, never half-restore.
        assertNull(decodeStudySnapshot(encoded, SessionMode.STUDY, questions, 42, 0L))
        assertNull(decodeStudySnapshot(encoded, SessionMode.REVIEW, questions, 7, 0L))
        assertNull(
            decodeStudySnapshot(
                encoded,
                SessionMode.REVIEW,
                questions.reversed(),
                42,
                0L,
            ),
        )
        assertNull(
            decodeStudySnapshot(encoded, SessionMode.REVIEW, questions.drop(1), 42, 0L),
        )
    }

    @Test fun completedSnapshotKeepsFinishSentAndSummaryFields() {
        val original = snapshot().let {
            it.copy(
                session = it.session.copy(
                    index = it.session.questions.size,
                    phase = SessionPhase.COMPLETE,
                    completedAtMs = 1_700_000_100_000L,
                ),
                finishSent = true,
            )
        }
        val decoded = decodeStudySnapshot(
            encodeStudySnapshot(original),
            SessionMode.REVIEW,
            original.session.questions,
            seed = 42,
            nowMs = 5L,
        )
        assertEquals(original.copy(questionStartedAtMs = 5L), decoded)
    }
}
