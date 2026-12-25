package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.DeckWireRoute
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionBankTest {

    private fun library(): StudyLibrary {
        val deck = Deck(
            id = DeckId("math"), title = "Math", subject = "Math",
            tags = listOf("numbers"),
            questions = listOf(
                Question(
                    id = QuestionId("mc"), type = QuestionType.MULTIPLE_CHOICE,
                    question = "2+2?", answer = "4",
                    options = listOf("3", "4"),
                ),
            ),
            bookmarks = setOf(QuestionId("eq1")),
            suspended = setOf(QuestionId("eq2")),
            masteredIds = setOf(QuestionId("eq1")),
            notes = mapOf(QuestionId("eq1") to "review units"),
            srs = mapOf(
                QuestionId("eq1") to SrsCard(
                    ease = 2.5, reps = 3, lapses = 0, dueMs = 0L, streak = 3,
                ),
            ),
        )
        val other = Deck(
            id = DeckId("sci"), title = "Science", subject = "Science",
            questions = listOf(
                Question(
                    id = QuestionId("tf"), type = QuestionType.TRUE_FALSE,
                    question = "Sky is blue", answer = "true",
                ),
            ),
        )
        return StudyLibrary(
            decks = listOf(deck, other),
            progress = Progress(),
            examGrade = listOf(
                // Out of authored order on purpose: position sorts.
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("eq2"),
                    question = ExamQuestion(
                        id = "eq2", type = ExamQuestionType.ESSAY,
                        question = "Discuss fractions.",
                    ),
                    position = 5,
                ),
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.COMPUTATION,
                        question = "Speed over 180 km in 2.5 h?",
                        answer = "72 km/h",
                        stimulus = "A jeepney travels the expressway.",
                        tags = listOf("motion"),
                    ),
                    position = 1,
                ),
                // Duplicate ref, native-id collision, identity-only
                // ref and unknown deck: none may double-list.
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.COMPUTATION,
                        question = "Duplicate copy?",
                    ),
                    position = 2,
                ),
                ExamGradeCardRef(
                    DeckId("math"), QuestionId("mc"),
                    question = ExamQuestion(
                        id = "mc", type = ExamQuestionType.COMPUTATION,
                        question = "Collision copy?",
                    ),
                ),
                ExamGradeCardRef(DeckId("math"), QuestionId("eq3")),
                ExamGradeCardRef(
                    DeckId("gone"), QuestionId("eq9"),
                    question = ExamQuestion(
                        id = "eq9", type = ExamQuestionType.ESSAY,
                        question = "Orphan?",
                    ),
                ),
            ),
        )
    }

    @Test
    fun entries_coverNativeAndExamGradeGroupedByDeck() {
        val entries = library().questionBankEntries()
        assertEquals(
            listOf("mc", "eq1", "eq2", "tf"),
            entries.map { it.questionId.value },
        )
        val eq1 = entries.single { it.questionId.value == "eq1" }
        assertTrue(eq1.examGrade)
        assertEquals("computation", eq1.wireType)
        // State joins by question id, exactly as native cards.
        assertTrue(eq1.bookmarked)
        assertTrue(eq1.mastered)
        assertEquals("review units", eq1.note)
        assertEquals(listOf("motion", "numbers"), eq1.tags)
        assertTrue(eq1.isDueAt(1_000L))
        val eq2 = entries.single { it.questionId.value == "eq2" }
        assertTrue(eq2.suspended)
        assertTrue(!eq2.isDueAt(1_000L))
    }

    @Test
    fun query_searchesExamPayloadAndFiltersByWireType() {
        val entries = library().questionBankEntries()
        // Stimulus, answer and note are all searchable.
        assertEquals(
            listOf("eq1"),
            queryQuestionBank(entries, text = "jeepney")
                .map { it.questionId.value },
        )
        assertEquals(
            listOf("eq1"),
            queryQuestionBank(entries, text = "72")
                .map { it.questionId.value },
        )
        assertEquals(
            listOf("eq1"),
            queryQuestionBank(entries, text = "review units")
                .map { it.questionId.value },
        )
        // Type filter spans the exam-grade types; native still works.
        assertEquals(
            listOf("eq2"),
            queryQuestionBank(entries, wireType = "essay")
                .map { it.questionId.value },
        )
        assertEquals(
            listOf("mc"),
            queryQuestionBank(entries, wireType = "multiple-choice")
                .map { it.questionId.value },
        )
        assertEquals(4, queryQuestionBank(entries).size)
        assertTrue(queryQuestionBank(entries, text = "zzz").isEmpty())
    }

    @Test
    fun typeFilters_nativeNinePlusPresentExamGradeOnly() {
        val filters = questionBankTypeFilters(library().questionBankEntries())
        assertEquals(11, filters.size)
        assertTrue("multiple-choice" in filters)
        assertTrue("computation" in filters)
        assertTrue("essay" in filters)
        assertTrue("passage-set" !in filters)
        // Registry order: native nine first, then exam-grade.
        assertEquals("computation", filters[9])
        assertEquals("essay", filters[10])
    }

    @Test
    fun entries_nativeOnlyLibraryUnchanged() {
        val lib = StudyLibrary(
            decks = listOf(
                Deck(
                    id = DeckId("d"), title = "D",
                    questions = listOf(
                        Question(
                            id = QuestionId("a"),
                            type = QuestionType.FLASHCARD,
                            question = "Front", answer = "Back",
                        ),
                    ),
                ),
            ),
            progress = Progress(),
        )
        val entries = lib.questionBankEntries()
        assertEquals(1, entries.size)
        assertTrue(!entries.single().examGrade)
        assertEquals(9, questionBankTypeFilters(entries).size)
    }

    @Test
    fun cardBrowser_flagsSpanNativeAndExamGrade() {
        val entries = library().questionBankEntries()
        fun ids(flag: CardFlag) = queryCardBrowser(
            entries, flag = flag, sort = CardSort.AUTHORED, nowMs = 1_000L,
        ).map { it.questionId.value }
        assertEquals(listOf("mc", "eq1", "eq2", "tf"), ids(CardFlag.ANY))
        // Exam-grade state joins by id: eq1 bookmarked/mastered/due,
        // eq2 paused (listed under Paused, excluded from New/Due).
        assertEquals(listOf("eq1"), ids(CardFlag.BOOKMARKED))
        assertEquals(listOf("eq1"), ids(CardFlag.MASTERED))
        assertEquals(listOf("eq2"), ids(CardFlag.SUSPENDED))
        // Unseen cards are due too (isDue(null) is true, as in
        // queryCards); only the paused eq2 is excluded.
        assertEquals(listOf("mc", "eq1", "tf"), ids(CardFlag.DUE))
        assertEquals(listOf("mc", "tf"), ids(CardFlag.NEW))
        assertTrue(ids(CardFlag.WEAK).isEmpty())
        assertTrue(ids(CardFlag.LEECH).isEmpty())
    }

    @Test
    fun cardBrowser_sortsUseExamGradeSrsAndDifficulty() {
        val deck = Deck(
            id = DeckId("d"), title = "D", subject = "S",
            questions = listOf(
                Question(
                    id = QuestionId("nat"), type = QuestionType.FLASHCARD,
                    question = "Front", answer = "Back",
                    difficulty = Difficulty.EASY,
                ),
            ),
            srs = mapOf(
                QuestionId("nat") to SrsCard(
                    ease = 2.5, reps = 2, lapses = 1, dueMs = 5_000L,
                    streak = 1, lastReviewedMs = 100L,
                ),
                QuestionId("eq") to SrsCard(
                    ease = 1.6, reps = 8, lapses = 6, dueMs = 2_000L,
                    streak = 0, lastReviewedMs = 900L,
                ),
            ),
        )
        val lib = StudyLibrary(
            decks = listOf(deck), progress = Progress(),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("d"), QuestionId("eq"),
                    question = ExamQuestion(
                        id = "eq", type = ExamQuestionType.ESSAY,
                        question = "Discuss.", difficulty = Difficulty.HARD,
                    ),
                    position = 1,
                ),
            ),
        )
        val entries = lib.questionBankEntries()
        fun ids(sort: CardSort) = queryCardBrowser(
            entries, sort = sort, nowMs = 10_000L,
        ).map { it.questionId.value }
        // The exam-grade card is weakest, most lapsed, due sooner,
        // hardest and most recently seen; authored keeps pool order.
        assertEquals(listOf("nat", "eq"), ids(CardSort.AUTHORED))
        assertEquals(listOf("eq", "nat"), ids(CardSort.WEAKEST))
        assertEquals(listOf("eq", "nat"), ids(CardSort.MOST_LAPSED))
        assertEquals(listOf("eq", "nat"), ids(CardSort.DUE_SOONEST))
        assertEquals(listOf("eq", "nat"), ids(CardSort.HARDEST))
        assertEquals(listOf("eq", "nat"), ids(CardSort.NEWEST_SEEN))
        assertEquals(
            listOf("nat", "eq"),
            queryCardBrowser(
                entries, flag = CardFlag.WEAK,
                sort = CardSort.AUTHORED, nowMs = 10_000L,
            ).map { it.questionId.value },
        )
        assertEquals(
            listOf("eq"),
            queryCardBrowser(
                entries, flag = CardFlag.LEECH, nowMs = 10_000L,
            ).map { it.questionId.value },
        )
    }

    @Test
    fun entries_deckQuestionAccessorSpansBothPools() {
        val entries = library().questionBankEntries()
        val native = entries.single { it.questionId.value == "mc" }
        assertEquals(
            DeckWireRoute.NATIVE, native.deckQuestion?.route,
        )
        assertEquals("multiple-choice", native.deckQuestion?.wireName)
        assertSame(
            native.nativeCard?.question, native.deckQuestion?.native,
        )
        assertNull(native.deckQuestion?.preserved)
        assertTrue(!native.examGrade)
        val exam = entries.single { it.questionId.value == "eq1" }
        assertEquals(
            DeckWireRoute.PRESERVED_EXAM_GRADE,
            exam.deckQuestion?.route,
        )
        assertEquals("computation", exam.deckQuestion?.wireName)
        // Identity pass-through: the preserved payload is the
        // same object, never a coerced copy.
        assertSame(exam.examQuestion, exam.deckQuestion?.preserved)
        assertNull(exam.deckQuestion?.native)
        assertTrue(exam.examGrade)
        // A bare row (neither pool half) has no accessor and is
        // not exam-grade.
        val bare = QuestionBankEntry(
            deckId = DeckId("d"), deckTitle = "D", subject = "S",
            questionId = QuestionId("q"), wireType = "essay",
            difficulty = Difficulty.MEDIUM, prompt = "P",
        )
        assertNull(bare.deckQuestion)
        assertTrue(!bare.examGrade)
    }

    @Test
    fun entries_nativeTypedPreservedRefDroppedNotCoerced() {
        // The preserved side-channel only carries exam-grade
        // types (import routes by wire name); a native-typed ref
        // is malformed pool content and drops, exactly as it
        // drops from deckQuestionPool — the native pool and the
        // valid preserved pool are unaffected.
        val lib = StudyLibrary(
            decks = listOf(
                Deck(
                    id = DeckId("d"), title = "D", subject = "S",
                    questions = listOf(
                        Question(
                            id = QuestionId("nat"),
                            type = QuestionType.FLASHCARD,
                            question = "Front", answer = "Back",
                        ),
                    ),
                ),
            ),
            progress = Progress(),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("d"), QuestionId("bad"),
                    question = ExamQuestion(
                        id = "bad",
                        type = ExamQuestionType.MULTIPLE_CHOICE,
                        question = "Native type in the side channel?",
                    ),
                    position = 1,
                ),
                ExamGradeCardRef(
                    DeckId("d"), QuestionId("eq"),
                    question = ExamQuestion(
                        id = "eq", type = ExamQuestionType.ESSAY,
                        question = "Discuss.",
                    ),
                    position = 2,
                ),
            ),
        )
        assertEquals(
            listOf("nat", "eq"),
            lib.questionBankEntries().map { it.questionId.value },
        )
    }

    @Test
    fun query_haystackFieldSetsUnchangedPerPool() {
        // Routing both halves through DeckQuestion must not
        // change search results: the native haystack keeps its
        // long-standing fields (option text unsearchable), the
        // preserved haystack keeps its structured payloads.
        val lib = StudyLibrary(
            decks = listOf(
                Deck(
                    id = DeckId("d"), title = "Deck", subject = "S",
                    tags = listOf("decktag"),
                    questions = listOf(
                        Question(
                            id = QuestionId("nat"),
                            type = QuestionType.MULTIPLE_CHOICE,
                            question = "Pick one", answer = "4",
                            options = listOf("zebrawood", "4"),
                            concept = "addition",
                            tags = listOf("qtag", "decktag"),
                        ),
                    ),
                    bookmarks = setOf(QuestionId("nat")),
                    notes = mapOf(QuestionId("nat") to "native note"),
                ),
            ),
            progress = Progress(),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("d"), QuestionId("eq"),
                    question = ExamQuestion(
                        id = "eq",
                        type = ExamQuestionType.COMPUTATION,
                        question = "Compute", answer = "4",
                        options = listOf("zebrawood"),
                    ),
                    position = 1,
                ),
            ),
        )
        val entries = lib.questionBankEntries()
        fun ids(text: String) = queryQuestionBank(entries, text = text)
            .map { it.questionId.value }
        // Option text: preserved payload searchable, native not.
        assertEquals(listOf("eq"), ids("zebrawood"))
        // Shared head fields stay searchable for the native half.
        assertEquals(listOf("nat"), ids("addition"))
        assertEquals(listOf("nat"), ids("native note"))
        // State/tag join derives identically for the native half:
        // question tags then deck tags, de-duplicated.
        val native = entries.single { it.questionId.value == "nat" }
        assertTrue(native.bookmarked)
        assertEquals("native note", native.note)
        assertEquals(listOf("qtag", "decktag"), native.tags)
    }
}
