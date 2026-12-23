package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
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
        // Queue selection and path derivation agree card-for-card
        // with the native engines when the pool is native-only,
        // seeded shuffles included.
        for (order in CramOrder.entries) {
            assertEquals(
                cramQueue(lib.cards, order, count = 0, seed = 42)
                    .map { it.key },
                poolCramQueue(pool, order, count = 0, seed = 42)
                    .map { it.key },
            )
        }
        assertEquals(
            arenaQueue(lib.cards, now, count = 0, seed = 7).map { it.key },
            poolArenaQueue(pool, now, count = 0, seed = 7).map { it.key },
        )
        assertEquals(
            focusQueue(lib.cards, now, count = 0).map { it.key },
            poolFocusQueue(pool, now, count = 0).map { it.key },
        )
        assertEquals(
            deriveLearningPath("library", "Path", lib.cards, lib.progress),
            derivePoolLearningPath("library", "Path", pool, lib.progress),
        )
    }

    @Test
    fun cramQueue_spansPoolWeakestFirstSuspendedExcluded() {
        val weakest = poolCramQueue(
            entries(), CramOrder.WEAKEST, count = 0, seed = 1,
        )
        assertEquals(
            listOf("eq-leech", "native-leech", "eq-weak"),
            weakest.map { it.questionId.value },
        )
        // Random/unseen are seeded-deterministic, capped, and never
        // queue the suspended exam-grade card.
        val a = poolCramQueue(entries(), CramOrder.RANDOM, count = 2, seed = 42)
        val b = poolCramQueue(entries(), CramOrder.RANDOM, count = 2, seed = 42)
        assertEquals(a.map { it.key }, b.map { it.key })
        assertEquals(2, a.size)
        assertTrue(
            poolCramQueue(entries(), CramOrder.UNSEEN, count = 0, seed = 1)
                .none { it.suspended },
        )
    }

    @Test
    fun arenaAndFocusQueues_spanPoolDueWeakFirst() {
        val arena = poolArenaQueue(entries(), now, count = 0, seed = 7)
        assertEquals(
            setOf("eq-leech", "native-leech", "eq-weak"),
            arena.map { it.questionId.value }.toSet(),
        )
        assertEquals(
            arena.map { it.key },
            poolArenaQueue(entries(), now, count = 0, seed = 7)
                .map { it.key },
        )
        // Focus: oldest due first (eq-leech, 2 days overdue), then
        // the 1-day-overdue pair in pool order.
        val focus = poolFocusQueue(entries(), now, count = 0)
        assertEquals(
            listOf("eq-leech", "native-leech", "eq-weak"),
            focus.map { it.questionId.value },
        )
        assertTrue(focus.none { it.suspended })
    }

    @Test
    fun examGradeOnlyQueue_hasNoNativeSubsetToSit() {
        val lib = StudyLibrary(
            decks = listOf(deck(questions = emptyList())),
            progress = Progress(),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("deck-1"), QuestionId("eq-only"),
                    question = ExamQuestion(
                        id = "eq-only",
                        type = ExamQuestionType.COMPUTATION,
                        question = "2 + 2?", answer = "4",
                    ),
                    position = 0,
                ),
            ),
        )
        val pool = lib.questionBankEntries(includeSearchHaystack = false)
        val queue = poolCramQueue(pool, CramOrder.RANDOM, count = 20, seed = 1)
        assertEquals(listOf("eq-only"), queue.map { it.questionId.value })
        assertTrue(queue.mapNotNull { it.nativeCard }.isEmpty())
        assertTrue(
            poolFocusQueue(pool, now, count = 50)
                .mapNotNull { it.nativeCard }.isEmpty(),
        )
    }

    @Test
    fun examAssembly_spansPoolSuspendedExcludedNoBackfill() {
        val paper = poolAssembleExam(
            entries(), ExamBlueprint(count = 30, seed = 5),
        )
        // Native + exam-grade compete for slots; the suspended
        // exam-grade card stays out unless the blueprint opts in.
        assertEquals(
            setOf("native-leech", "eq-leech", "eq-weak"),
            paper.map { it.questionId.value }.toSet(),
        )
        assertEquals(paper.size, paper.map { it.key }.toSet().size)
        assertEquals(
            paper.map { it.key },
            poolAssembleExam(entries(), ExamBlueprint(count = 30, seed = 5))
                .map { it.key },
        )
        // The sitting subset is the native card only, exactly as
        // assembled — exam-grade slots are never backfilled past.
        assertEquals(
            listOf("native-leech"),
            paper.mapNotNull { it.nativeCard }
                .map { it.question.id.value },
        )
        val withSuspended = poolAssembleExam(
            entries(),
            ExamBlueprint(count = 30, seed = 5, includeSuspended = true),
        )
        assertEquals(
            setOf("native-leech", "eq-leech", "eq-weak", "eq-suspended"),
            withSuspended.map { it.questionId.value }.toSet(),
        )
    }

    @Test
    fun examAssembly_blueprintFiltersApplyToWholePool() {
        // Type filter names native types: matched by wire name, so
        // only the native multiple-choice card passes.
        assertEquals(
            listOf("native-leech"),
            poolAssembleExam(
                entries(),
                ExamBlueprint(
                    count = 30, seed = 5,
                    types = setOf(QuestionType.MULTIPLE_CHOICE),
                ),
            ).map { it.questionId.value },
        )
        assertTrue(
            poolAssembleExam(
                entries(),
                ExamBlueprint(
                    count = 30, seed = 5,
                    types = setOf(QuestionType.FLASHCARD),
                ),
            ).isEmpty(),
        )
        // Deck scope and a zero difficulty weight empty the paper:
        // every fixture question is medium.
        assertTrue(
            poolAssembleExam(
                entries(),
                ExamBlueprint(count = 30, seed = 5, deckIds = setOf("nope")),
            ).isEmpty(),
        )
        assertTrue(
            poolAssembleExam(
                entries(),
                ExamBlueprint(
                    count = 30, seed = 5,
                    difficultyWeights = mapOf(Difficulty.MEDIUM to 0.0),
                ),
            ).isEmpty(),
        )
        assertTrue(
            poolAssembleExam(entries(), ExamBlueprint(count = 0, seed = 5))
                .isEmpty(),
        )
        // Tag filter reaches exam-grade tags, case-insensitively.
        val tagged = StudyLibrary(
            decks = listOf(deck(questions = listOf(mc("n1")))),
            progress = Progress(),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("deck-1"), QuestionId("eq-tagged"),
                    question = ExamQuestion(
                        id = "eq-tagged", type = ExamQuestionType.ESSAY,
                        question = "Discuss motion.", tags = listOf("Motion"),
                    ),
                    position = 0,
                ),
            ),
        ).questionBankEntries(includeSearchHaystack = false)
        assertEquals(
            listOf("eq-tagged"),
            poolAssembleExam(
                tagged,
                ExamBlueprint(count = 30, seed = 5, tags = setOf("motion")),
            ).map { it.questionId.value },
        )
    }

    @Test
    fun examAssembly_nativeOnlyMatchesNativeEngine() {
        val many = (1..30).map { i ->
            mc("q$i", difficulty = Difficulty.entries[i % 3])
        }
        val lib = StudyLibrary(
            decks = listOf(deck(questions = many)),
            progress = Progress(),
        )
        val pool = lib.questionBankEntries(includeSearchHaystack = false)
        for (blueprint in listOf(
            ExamBlueprint(count = 12, seed = 99),
            ExamBlueprint(
                count = 10, seed = 1,
                difficultyWeights = mapOf(Difficulty.HARD to 0.0),
            ),
            ExamBlueprint(count = 30, seed = 7),
        )) {
            assertEquals(
                assembleExam(lib.cards, blueprint).map { it.key },
                poolAssembleExam(pool, blueprint).map { it.key },
            )
        }
        // Stratification holds over the pool paper too.
        val paper = poolAssembleExam(
            pool, ExamBlueprint(count = 12, seed = 99),
        )
        val byDifficulty = paper.groupingBy { it.difficulty }.eachCount()
        assertTrue(byDifficulty.values.all { it in 3..5 })
    }

    @Test
    fun learningPath_spansPoolExamOnlyConceptGetsStage() {
        val lib = StudyLibrary(
            decks = listOf(
                deck(
                    questions = listOf(mc("c1", concept = "Cells")),
                    srs = mapOf(
                        "c1" to srs(lapses = 2, ease = 2.0, streak = 0),
                        "eq-done" to srs(
                            intervalDays = 40.0, streak = 8,
                        ),
                        "eq-weak" to srs(lapses = 1, ease = 2.1, streak = 0),
                        "eq-paused" to srs(lapses = 5, ease = 1.6, streak = 0),
                    ),
                    suspended = setOf("eq-paused"),
                    mastered = setOf("eq-done"),
                ),
            ),
            progress = progressWithConcepts(),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("deck-1"), QuestionId("eq-done"),
                    question = ExamQuestion(
                        id = "eq-done", type = ExamQuestionType.ESSAY,
                        question = "Discuss atoms.", concept = "Atoms",
                    ),
                    position = 1,
                ),
                ExamGradeCardRef(
                    DeckId("deck-1"), QuestionId("eq-weak"),
                    question = ExamQuestion(
                        id = "eq-weak",
                        type = ExamQuestionType.COMPUTATION,
                        question = "Cell count?", answer = "4",
                        concept = "Cells",
                    ),
                    position = 2,
                ),
                ExamGradeCardRef(
                    DeckId("deck-1"), QuestionId("eq-paused"),
                    question = ExamQuestion(
                        id = "eq-paused", type = ExamQuestionType.ESSAY,
                        question = "Paused.", concept = "Cells",
                    ),
                    position = 3,
                ),
            ),
        )
        val pool = lib.questionBankEntries(includeSearchHaystack = false)
        val path = derivePoolLearningPath(
            "library", "Learning path", pool, lib.progress,
        )
        // Cells (20% measured) first: native c1 + exam eq-weak,
        // suspended eq-paused excluded. Atoms is exam-grade-only
        // and mastered, so its stage exists and is DONE.
        assertEquals(listOf("Cells", "Atoms"), path.nodes.map { it.title })
        val cells = path.nodes.first()
        assertEquals(2, cells.totalCards)
        assertEquals(2, cells.weakCards)
        assertEquals(0, cells.doneCards)
        assertEquals(PathNodeState.AVAILABLE, cells.state)
        val atoms = path.nodes.last()
        assertEquals(1, atoms.totalCards)
        assertEquals(1, atoms.doneCards)
        assertEquals(PathNodeState.DONE, atoms.state)
        // Next-node queue ranks the pool weakest first; the drill
        // subset is the native card only.
        val queue = path.nextPoolQueue(pool)
        assertEquals(
            listOf("c1", "eq-weak"),
            queue.map { it.questionId.value },
        )
        assertEquals(
            listOf("c1"),
            queue.mapNotNull { it.nativeCard }
                .map { it.question.id.value },
        )
        // Repair against the pool drops dangling exam-grade refs
        // and recomputes counts.
        val repaired = repairPoolLearningPath(
            path,
            pool.filter { it.questionId.value != "eq-weak" },
        )
        assertEquals(1, repaired.nodes.first().totalCards)
        assertEquals(1, repaired.nodes.first().weakCards)
    }
}
