package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.core.model.Deck
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PathAchievementsRepositoryTest {
    private val now = 10_000_000L

    @Test fun learningPathWeakestConceptFirstWithLocking() {
        val d = deck(
            questions = listOf(
                mc("c1", concept = "Cells"), mc("c2", concept = "Cells"),
                mc("a1", concept = "Atoms"),
            ),
            srs = mapOf(
                "c1" to srs(lapses = 2, ease = 2.0, streak = 0),
                "a1" to srs(intervalDays = 40.0, streak = 8),
            ),
        )
        val path = deriveLearningPath(d, progressWithConcepts())
        assertEquals("Cells", path.nodes.first().title) // 20% accuracy first
        assertEquals(PathNodeState.AVAILABLE, path.nodes.first().state)
        assertEquals("Cells", path.nextNode?.title)
        val queue = path.nextQueue(d.toStudyCards())
        assertEquals("c1", queue.first().question.id.value) // weakest first
    }

    @Test fun repairPathDropsDanglingAndDuplicates() {
        val d = deck(questions = listOf(mc("c1", concept = "Cells"), mc("a1", concept = "Atoms")))
        val path = deriveLearningPath(d, progressWithConcepts())
        val broken = path.copy(nodes = path.nodes + path.nodes.first())
        val repaired = repairLearningPath(broken, d.toStudyCards().drop(1))
        val allKeys = repaired.nodes.flatMap { it.cardKeys }
        assertEquals(allKeys.size, allKeys.toSet().size)
        assertTrue(repaired.nodes.none { it.title == "Cells" })
    }

    @Test fun achievementsEvaluateAndNewlyUnlockedIdempotent() {
        val decks = listOf(deck(questions = listOf(mc("a")), mastered = setOf("a")))
        val progress = progressWithConcepts()
        val states = evaluateAchievements(progress, decks).associateBy { it.id }
        assertTrue(states.getValue("first-deck").unlocked)
        assertTrue(states.getValue("hundred").unlocked)
        assertTrue(states.getValue("streak-7").unlocked)
        assertTrue(states.getValue("deck-master").unlocked)
        assertTrue(states.getValue("combo-10").unlocked)
        val fresh = newlyUnlocked(progress, decks)
        val recorded = progress.copy(unlockedAchievements = fresh)
        assertTrue(newlyUnlocked(recorded, decks).isEmpty())
    }

    @Test fun achievementFilterPartitionsUnlockedAndLocked() {
        // Web #121: All / Unlocked / Locked, disjoint and complete.
        val states = listOf(
            AchievementState("a", 1, 1, unlocked = true),
            AchievementState("b", 0, 1, unlocked = false),
            AchievementState("c", 5, 5, unlocked = true),
        )
        assertEquals(states, filterAchievements(states, AchievementFilter.ALL))
        assertEquals(
            listOf("a", "c"),
            filterAchievements(states, AchievementFilter.UNLOCKED).map { it.id },
        )
        assertEquals(
            listOf("b"),
            filterAchievements(states, AchievementFilter.LOCKED).map { it.id },
        )
        assertTrue(
            filterAchievements(emptyList(), AchievementFilter.UNLOCKED).isEmpty(),
        )
    }

    @Test fun statsFromRealProgressAndCards() {
        val d = deck(
            questions = listOf(mc("a"), mc("b")),
            srs = mapOf("a" to srs(lapses = 4, dueMs = now - 1_000, streak = 0)),
        )
        val stats = libraryStats(listOf(d), progressWithConcepts(), now)
        assertEquals(2, stats.cardCount)
        assertEquals(1, stats.leechCount)
        assertEquals(1, stats.newCount)
        assertEquals(70.0, stats.accuracyPercent, 0.001)
        assertEquals(7, stats.forecast7Days.size)
        assertTrue(stats.forecast7Days[0] >= 1)
        assertTrue(stats.level >= 2)
    }

    @Test fun forecastSpreadsCappedNewCardsPerDay() {
        // #109: 500 new at 20/day must not show "480 tomorrow".
        val d = deck(questions = (1..500).map { mc("n$it") })
        val stats = libraryStats(
            listOf(d), Progress(), now, dailyNewCardCap = 20,
            zoneId = java.time.ZoneId.of("UTC"),
        )
        assertEquals(listOf(20, 20, 20, 20, 20, 20, 20), stats.forecast7Days)
        val none = libraryStats(
            listOf(d), Progress(), now, dailyNewCardCap = 0,
            zoneId = java.time.ZoneId.of("UTC"),
        )
        assertEquals(List(7) { 0 }, none.forecast7Days)
    }

    @Test fun statsIncludePreservedExamGradePool() {
        // Native a (due, weak) + b (new); preserved eq1 mastered/
        // bookmarked with a future SRS row, eq2 suspended. State
        // joins by question id from the deck's sets/SRS map.
        val d = deck(
            questions = listOf(mc("a"), mc("b")),
            srs = mapOf(
                "a" to srs(lapses = 4, dueMs = now - 1_000, streak = 0),
                "eq1" to srs(dueMs = now + 100_000),
            ),
            mastered = setOf("eq1"),
            bookmarks = setOf("eq1"),
            suspended = setOf("eq2"),
        )
        val deckId = d.id
        val stats = libraryStats(
            listOf(d), progressWithConcepts(), now,
            examGrade = listOf(
                ExamGradeCardRef(deckId, QuestionId("eq1")),
                ExamGradeCardRef(deckId, QuestionId("eq2")),
                // Duplicate, native-id collision, and unknown-deck
                // refs must not inflate the counts.
                ExamGradeCardRef(deckId, QuestionId("eq1")),
                ExamGradeCardRef(deckId, QuestionId("a")),
                ExamGradeCardRef(
                    io.github.frxdwashere.knowly.core.model.DeckId("gone"),
                    QuestionId("eq9"),
                ),
            ),
        )
        assertEquals(4, stats.cardCount)
        assertEquals(2, stats.dueCount) // a + new b; eq1 future, eq2 suspended
        assertEquals(1, stats.newCount) // b only; eq2 new but suspended
        assertEquals(1, stats.masteredCount)
        assertEquals(1, stats.bookmarkedCount)
        assertEquals(1, stats.suspendedCount)
        assertEquals(4, stats.stageCounts.values.sum())
        val subject = stats.subjects.single()
        assertEquals(4, subject.cards)
        assertEquals(2, subject.due)
        assertEquals(1, subject.mastered)
    }

    @Test fun deckMasterGateIncludesExamGradePool() {
        val mixed = deck(
            id = "mixed", questions = listOf(mc("a")), mastered = setOf("a"),
        )
        val mixedRefs = listOf(
            ExamGradeCardRef(mixed.id, QuestionId("eq1")),
        )
        // Native all mastered but exam-grade not: gate stays shut.
        val blocked = evaluateAchievements(Progress(), listOf(mixed), mixedRefs)
            .associateBy { it.id }
        assertEquals(0L, blocked.getValue("deck-master").current)
        assertTrue(!blocked.getValue("deck-master").unlocked)

        val full = deck(
            id = "mixed", questions = listOf(mc("a")),
            mastered = setOf("a", "eq1"),
        )
        val unlocked = evaluateAchievements(Progress(), listOf(full), mixedRefs)
            .associateBy { it.id }
        assertTrue(unlocked.getValue("deck-master").unlocked)

        // A deck of only exam-grade questions can master.
        val examOnly = deck(
            id = "exam-only", questions = emptyList(),
            mastered = setOf("eq1"),
        )
        val examOnlyStates = evaluateAchievements(
            Progress(), listOf(examOnly),
            listOf(ExamGradeCardRef(examOnly.id, QuestionId("eq1"))),
        ).associateBy { it.id }
        assertTrue(examOnlyStates.getValue("deck-master").unlocked)
    }

    @Test fun stringsCoverBothLanguages() {
        assertEquals(StudyStrings.EN, StudyStrings.forTag("en"))
        assertEquals(StudyStrings.FIL, StudyStrings.forTag("fil"))
        assertEquals(StudyStrings.FIL, StudyStrings.forTag("tl-PH"))
        assertEquals(StudyStrings.EN, StudyStrings.forTag("system"))
        assertTrue(ACHIEVEMENTS.all {
            it.id in StudyStrings.EN.achievementTitles &&
                it.id in StudyStrings.FIL.achievementTitles
        })
    }

    /** Minimal fake of the existing data contract; records commits. */
    private class FakeKnowlyRepository(
        private val decks: List<Deck>,
        private val progress: Progress,
    ) : KnowlyRepository {
        val committedEventIds = mutableListOf<String>()
        var finishCalls = 0
        override fun observeLibrary(profile: AppProfile): Flow<LibraryState> = flowOf(
            LibraryState(
                profile = profile, isDemo = false,
                decks = decks.map {
                    DeckSummary(it.id, it.title, it.questions.size, 0)
                },
                progress = progress,
            ),
        )
        override suspend fun ensureProfile(profile: AppProfile, demoSeedJson: String?) = Unit
        override suspend fun deck(profile: AppProfile, deckId: String): Deck? =
            decks.firstOrNull { it.id.value == deckId }
        override fun observeDeck(profile: AppProfile, deckId: String): Flow<Deck?> =
            flowOf(decks.firstOrNull { it.id.value == deckId })
        override suspend fun reviewQueue(profile: AppProfile, nowMs: Long, newCap: Int) =
            emptyList<ReviewItem>()
        override suspend fun search(profile: AppProfile, query: String) =
            emptyList<SearchResult>()
        override suspend fun previewImport(profile: AppProfile, fileName: String, text: String) =
            throw UnsupportedOperationException()
        override suspend fun confirmImport(previewId: String) =
            throw UnsupportedOperationException()
        override suspend fun cancelImport(previewId: String) = Unit
        override suspend fun exportBackup(profile: AppProfile): ExportPayload? = null
        override suspend fun exportDeck(profile: AppProfile, deckId: String): ExportPayload? = null
        override suspend fun commitAnswer(
            profile: AppProfile, deckId: String, answer: CommittedAnswer,
            updatedSrs: SrsCard?, nowMs: Long, todayKey: String, yesterdayKey: String,
        ): Progress {
            // Mirrors the real contract: replaying an eventId is a no-op.
            if (answer.eventId !in committedEventIds) committedEventIds += answer.eventId
            return progress
        }
        override suspend fun finishSession(
            profile: AppProfile, sessionId: String, mode: SessionMode,
            deckId: String?, summary: SessionSummary,
            startedAtMs: Long, endedAtMs: Long,
        ) { finishCalls++ }
        override suspend fun setBookmarked(
            profile: AppProfile, deckId: String, questionId: QuestionId, bookmarked: Boolean,
        ) = Unit
        override suspend fun setSuspended(
            profile: AppProfile, deckId: String, questionId: QuestionId, suspended: Boolean,
        ) = Unit
    }

    @Test fun controllerCommitsOnceAndRestoresSnapshot() = runBlocking {
        val d = deck(questions = listOf(mc("a"), mc("b")))
        val fake = FakeKnowlyRepository(listOf(d), progressWithConcepts())
        val store = InMemoryStudySystemsStore()
        val controller = StudySystemsController(
            KnowlyStudySystemsRepository(fake, store), AppProfile.LOCAL,
        )
        controller.load()
        var state = controller.startExam(
            ExamBlueprint(count = 2, seed = 3), nowMs = 0, sessionId = "exam-x",
        )
        assertEquals(SittingMode.EXAM, state.mode)
        // Snapshot persisted mid-sitting; a fresh controller restores it.
        controller.draftDrill(
            DrillSubmission.Native(AnswerSubmission.Text("right-a")),
        )
        val controller2 = StudySystemsController(
            KnowlyStudySystemsRepository(fake, store), AppProfile.LOCAL,
        )
        controller2.restoreSitting()
        val restored = controller2.drill.value
        assertEquals("exam-x", restored?.sessionId)
        assertEquals(1, restored?.drafts?.size)
        state = controller.submitDrillExam(60_000)!!
        assertTrue(state.isComplete)
        controller.commitCompletedDrill("2026-12-20", "2026-12-19", 61_000)
        // Second commit in-process is guarded; event ids are unique.
        controller.commitCompletedDrill("2026-12-20", "2026-12-19", 62_000)
        assertEquals(1, fake.finishCalls)
        assertEquals(fake.committedEventIds.size, fake.committedEventIds.toSet().size)
        assertEquals(1, store.examAttempts(AppProfile.LOCAL).size)
        assertEquals(null, store.loadSnapshot(AppProfile.LOCAL))
        // Achievement unlocks recorded once.
        val unlocks = store.achievementUnlocks(AppProfile.LOCAL)
        assertTrue(unlocks.isNotEmpty())
    }
}
