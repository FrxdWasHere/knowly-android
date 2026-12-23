package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whole-pool analytics: exam-grade deck questions rank beside native
 * cards on Leeches / Weak Spots / Repair, with the native engines'
 * semantics (suspended handling, ordering, reasons).
 */
class PoolEnginesTest {

    private val now = 10_000_000L

    private fun library(): StudyLibrary {
        val deck = Deck(
            id = DeckId("math"), title = "Math", subject = "Math",
            questions = listOf(mc("native-leech", concept = "Fractions")),
            bookmarks = setOf(QuestionId("eq-weak")),
            srs = mapOf(
                QuestionId("native-leech") to SrsCard(
                    ease = 1.8, reps = 6, lapses = 4,
                    dueMs = now - 86_400_000L, streak = 0,
                ),
                QuestionId("eq-leech") to SrsCard(
                    ease = 1.6, reps = 8, lapses = 7,
                    dueMs = now - 2 * 86_400_000L, streak = 0,
                ),
                QuestionId("eq-weak") to SrsCard(
                    ease = 2.1, reps = 3, lapses = 1,
                    dueMs = now - 86_400_000L, streak = 0,
                ),
                QuestionId("eq-suspended") to SrsCard(
                    ease = 1.5, reps = 9, lapses = 9,
                    dueMs = now - 86_400_000L, streak = 0,
                ),
            ),
            suspended = setOf(QuestionId("eq-suspended")),
        )
        return StudyLibrary(
            decks = listOf(deck),
            progress = Progress(
                conceptStats = mapOf(
                    "Fractions" to ConceptStat(correct = 2, total = 10),
                ),
            ),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("eq-leech"),
                    question = ExamQuestion(
                        id = "eq-leech", type = ExamQuestionType.ESSAY,
                        question = "Discuss fractions.",
                        concept = "Fractions",
                    ),
                    position = 1,
                ),
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("eq-weak"),
                    question = ExamQuestion(
                        id = "eq-weak",
                        type = ExamQuestionType.COMPUTATION,
                        question = "3/4 of 80?", answer = "60",
                        concept = "Fractions",
                    ),
                    position = 2,
                ),
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("eq-suspended"),
                    question = ExamQuestion(
                        id = "eq-suspended",
                        type = ExamQuestionType.ESSAY,
                        question = "Paused essay.",
                        concept = "Fractions",
                    ),
                    position = 3,
                ),
            ),
        )
    }

    private fun entries() =
        library().questionBankEntries(includeSearchHaystack = false)

    @Test
    fun leeches_spanPoolSuspendedIncludedWorstFirst() {
        val leeches = collectPoolLeeches(entries())
        assertEquals(
            listOf("eq-suspended", "eq-leech", "native-leech"),
            leeches.map { it.entry.questionId.value },
        )
        assertTrue(leeches[1].entry.examGrade)
        assertEquals(7, leeches[1].lapses)
    }

    @Test
    fun weakSpots_countExamGradeWeakAndLeechCards() {
        val spots = poolWeakSpots(library().progress, entries())
        val fractions = spots.single { it.concept == "Fractions" }
        // Native leech + exam leech + exam weak; suspended excluded.
        assertEquals(3, fractions.weakCards)
        assertEquals(2, fractions.leechCards)
        assertEquals(20.0, fractions.accuracyPercent, 0.001)
    }

    @Test
    fun repairQueue_spansPoolExcludesSuspendedWithReasons() {
        val queue = poolRepairQueue(entries(), library().progress, now)
        assertEquals(
            setOf("native-leech", "eq-leech", "eq-weak"),
            queue.map { it.entry.questionId.value }.toSet(),
        )
        val eqWeak = queue.single { it.entry.questionId.value == "eq-weak" }
        assertTrue(RepairReason.BOOKMARKED_WEAK in eqWeak.reasons)
        assertTrue(RepairReason.WEAK_CONCEPT in eqWeak.reasons)
        assertTrue(RepairReason.OVERDUE in eqWeak.reasons)
        // Worst priority first: the 7-lapse exam leech leads.
        assertEquals("eq-leech", queue.first().entry.questionId.value)
    }

    @Test
    fun entriesWithoutHaystack_stillCarryConceptAndState() {
        val eq = entries().single { it.questionId.value == "eq-weak" }
        assertEquals("Fractions", eq.concept)
        assertTrue(eq.bookmarked)
        assertTrue(eq.searchHaystack.isEmpty())
        // The bank path still builds haystacks by default.
        val bank = library().questionBankEntries()
            .single { it.questionId.value == "eq-weak" }
        assertTrue(bank.searchHaystack.isNotEmpty())
    }

    @Test
    fun nativeOnlyLibrary_matchesNativeEngines() {
        val lib = StudyLibrary(
            decks = listOf(
                deck(
                    questions = listOf(mc("a", concept = "Cells"), mc("b")),
                    srs = mapOf(
                        "a" to srs(lapses = 5, ease = 1.7, streak = 0),
                        "b" to srs(lapses = 0, ease = 2.5, streak = 3),
                    ),
                ),
            ),
            progress = progressWithConcepts(),
        )
        val pool = lib.questionBankEntries(includeSearchHaystack = false)
        assertEquals(
            collectLeeches(lib.cards).map { it.card.question.id.value },
            collectPoolLeeches(pool).map { it.entry.questionId.value },
        )
        assertEquals(
            weakSpots(lib.progress, lib.cards),
            poolWeakSpots(lib.progress, pool),
        )
        assertEquals(
            repairQueue(lib.cards, lib.progress, now)
                .map { it.card.question.id.value to it.reasons },
            poolRepairQueue(pool, lib.progress, now)
                .map { it.entry.questionId.value to it.reasons },
        )
    }
}
