package io.github.frxdwashere.knowly.data.library.importing

import io.github.frxdwashere.knowly.data.library.generation.GenerationInfo
import io.github.frxdwashere.knowly.data.library.generation.GenerationLogic
import io.github.frxdwashere.knowly.data.library.generation.GenerationPointer
import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.generation.GenerationState
import io.github.frxdwashere.knowly.data.library.generation.ProfileIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 4 slice A regression tests (C1/C2/H1/H2). Each test encodes a
 * Wave 3 data-loss defect: on the old code the behaviour asserted here
 * did not exist (slug-only identity, holder read outside the mutex and
 * removed only on success, duplicate child ids aborting restore,
 * uncalled pruning with no pinned column).
 */
class Wave4DataLossTest {

    // ------------------------------------------------------------ C1

    @Test fun reimportMergePreservesSrsBookmarksNotesAndDeckState() {
        val existingDeck = StagedDeck(
            deckId = "deck-x",
            title = "Math 10",
            favorite = true,
            createdAtMs = 1000L,
            lastStudiedAtMs = 5000L,
            sortIndex = 3,
        )
        val incomingDeck = StagedDeck(
            deckId = "deck-x",
            title = "Math 10",
            favorite = false,
            createdAtMs = 9000L,
            lastStudiedAtMs = null,
            sortIndex = 0,
        )
        val merged = mergeDeckPreservingState(existingDeck, incomingDeck)
        assertTrue(merged.favorite)
        assertEquals(1000L, merged.createdAtMs)
        assertEquals(5000L, merged.lastStudiedAtMs)
        assertEquals(3, merged.sortIndex)

        val existingCards = listOf(
            StagedSrsCard(
                deckId = "deck-x", questionId = "q1", ease = 2.3,
                intervalDays = 6.0, dueAtMs = 12345L, reps = 4, lapses = 1,
                lastReviewedAtMs = 4000L, streak = 2, bookmarked = true,
                mastered = true, note = "remember this",
            ),
            StagedSrsCard(
                deckId = "deck-x", questionId = "q-removed", reps = 2,
                bookmarked = true, note = "orphan note",
            ),
        )
        // Strict re-import carries no SRS at all.
        val mergedCards = mergeSrsCardsPreserving(existingCards, emptyList())
        assertEquals(existingCards, mergedCards)

        // Incoming card with less history does not overwrite schedule,
        // flags, or note.
        val weaker = listOf(
            StagedSrsCard(deckId = "deck-x", questionId = "q1", reps = 0),
        )
        val mergedWeaker = mergeSrsCardsPreserving(existingCards, weaker)
        val q1 = mergedWeaker.first { it.questionId == "q1" }
        assertEquals(4, q1.reps)
        assertEquals(12345L, q1.dueAtMs)
        assertTrue(q1.bookmarked)
        assertTrue(q1.mastered)
        assertEquals("remember this", q1.note)
        // Orphan card for the removed question is retained.
        assertTrue(mergedWeaker.any { it.questionId == "q-removed" })
    }

    @Test fun importImpactDisclosesReplacePreserveVsKeepBoth() {
        val existing = listOf(
            ExistingDeckState(
                deckId = "deck-math-aaa",
                title = "Math 10!",
                questionIds = setOf("q1", "q2"),
                cards = listOf(
                    StagedSrsCard(
                        deckId = "deck-math-aaa", questionId = "q1",
                        bookmarked = true, note = "n",
                    ),
                    StagedSrsCard(deckId = "deck-math-aaa", questionId = "gone"),
                ),
            ),
        )
        fun staged(deckId: String, title: String) = StagedImport(
            profileId = "local",
            decks = listOf(StagedDeck(deckId = deckId, title = title)),
            questions = listOf(
                StagedQuestion(
                    deckId = deckId, questionId = "q1", type = "flashcard",
                    payloadJson = "{}",
                ),
            ),
        )
        // Exact re-import: replace, preserving 1 card/bookmark/note,
        // retaining 1 orphan.
        val replace = computeImportImpact(
            staged("deck-math-aaa", "Math 10!"), existing, replacesLibrary = false,
        )
        assertEquals(
            DeckImportDisposition.REPLACE_PRESERVING_STUDY_STATE,
            replace.disposition,
        )
        assertEquals(listOf("deck-math-aaa"), replace.replacedDeckIds)
        assertEquals(1, replace.preservedCardCount)
        assertEquals(1, replace.preservedBookmarkCount)
        assertEquals(1, replace.preservedNoteCount)
        assertEquals(1, replace.retainedOrphanCardCount)

        // Same normalized title, different content/id: keep both.
        val keepBoth = computeImportImpact(
            staged("deck-math-bbb", "Math 10?"), existing, replacesLibrary = false,
        )
        assertEquals(DeckImportDisposition.KEEP_BOTH_SAME_TITLE, keepBoth.disposition)
        assertEquals(listOf("deck-math-aaa"), keepBoth.sameTitleDeckIds)
        assertTrue(keepBoth.replacedDeckIds.isEmpty())

        val fresh = computeImportImpact(
            staged("deck-geo-ccc", "Geography"), existing, replacesLibrary = false,
        )
        assertEquals(DeckImportDisposition.NEW_DECK, fresh.disposition)

        // Empty backup over a non-empty library is flagged (M7).
        val emptyRestore = computeImportImpact(
            StagedImport(profileId = "local"), existing, replacesLibrary = true,
        )
        assertTrue(emptyRestore.replacesNonEmptyLibraryWithEmpty)
    }

    // ------------------------------------------------------------ C2

    @Test fun confirmIsSingleUseAndBoundToPreviewedState() {
        val registry = StagedImportRegistry<String>()
        val binding = StagedImportRegistry.Binding("local", "gen-1", 7L)
        registry.stage("p1", "holder", binding)

        // Library moved on (study/import bumped the version): stale,
        // and the preview is consumed either way.
        assertEquals(
            StagedImportRegistry.ConsumeResult.Stale,
            registry.consume("p1", "local", "gen-1", 8L),
        )
        assertEquals(
            StagedImportRegistry.ConsumeResult.Missing,
            registry.consume("p1", "local", "gen-1", 7L),
        )

        // Generation swap also makes a preview stale.
        registry.stage("p2", "holder", binding)
        assertEquals(
            StagedImportRegistry.ConsumeResult.Stale,
            registry.consume("p2", "local", "gen-2", 7L),
        )

        // Exact state: ready once; double confirm finds it gone, so a
        // retry after an unknown outcome cannot double-apply.
        registry.stage("p3", "holder", binding)
        val first = registry.consume("p3", "local", "gen-1", 7L)
        assertTrue(first is StagedImportRegistry.ConsumeResult.Ready)
        assertEquals(
            "holder",
            (first as StagedImportRegistry.ConsumeResult.Ready).holder,
        )
        assertEquals(
            StagedImportRegistry.ConsumeResult.Missing,
            registry.consume("p3", "local", "gen-1", 7L),
        )

        // Bounded staging evicts oldest, not everything.
        val small = StagedImportRegistry<String>(maxStaged = 2)
        small.stage("a", "1", binding)
        small.stage("b", "2", binding)
        small.stage("c", "3", binding)
        assertEquals(2, small.size)
        assertEquals(null, small.bindingOf("a"))
        assertEquals(binding, small.bindingOf("c"))
    }

    // ------------------------------------------------------------ H1

    @Test fun duplicateChildIdsSuffixDeterministically() {
        // Authored duplicates + generated collision + authored suffix
        // that must not be stolen.
        val resolved = resolveChildIds(
            deckId = "deck-1",
            authoredIds = listOf("q1", "q1", null, "deck-1-q3", "q1-2", "q1"),
        )
        assertEquals(resolved.size, resolved.toSet().size)
        assertEquals("q1", resolved[0]) // first copy keeps study state
        assertEquals("deck-1-q3", resolved[3]) // authored id never stolen
        assertEquals("q1-2", resolved[4])
        assertNotEquals("deck-1-q3", resolved[2]) // generated was suffixed
        // Deterministic: same input, same output.
        assertEquals(
            resolved,
            resolveChildIds(
                "deck-1",
                listOf("q1", "q1", null, "deck-1-q3", "q1-2", "q1"),
            ),
        )
        // Missing ids generate in authored order when free.
        assertEquals(
            listOf("deck-1-q1", "deck-1-q2"),
            resolveChildIds("deck-1", listOf(null, "")),
        )
        // Flat dedupe for event ids.
        assertEquals(
            listOf("e1", "e1-2", "answer-event-3"),
            dedupeIds(listOf("e1", "e1", null), "answer-event"),
        )
    }

    @Test fun searchDocIdsAreColonCollisionProof() {
        assertNotEquals(
            questionSearchDocId("a:b", "c"),
            questionSearchDocId("a", "b:c"),
        )
        assertNotEquals(deckSearchDocId("a:b"), deckSearchDocId("a"))
        assertNotEquals(
            deckSearchDocId("question:1:a:1:b"),
            questionSearchDocId("a", "b"),
        )
        // Astral characters: code-point length, matching SQLite.
        assertEquals("deck:1:\uD83D\uDE00", deckSearchDocId("\uD83D\uDE00"))
    }

    // ------------------------------------------------------------ H2

    private fun generation(
        id: String,
        state: GenerationState,
        createdAtMs: Long,
        pinned: Boolean = false,
    ): GenerationInfo = GenerationInfo(
        generationId = id,
        profileId = ProfileIds.LOCAL,
        state = state,
        source = GenerationSource.BACKUP_RESTORE,
        createdAtMs = createdAtMs,
        deckCount = 1,
        questionCount = 10,
        pinned = pinned,
    )

    @Test fun swapPlanDemotesPreviousAndPrunesBoundedKeepingPinned() {
        val pointer = GenerationPointer(ProfileIds.LOCAL, "gen-active", "gen-prev")
        val generations = listOf(
            generation("gen-active", GenerationState.ACTIVE, 300),
            generation("gen-prev", GenerationState.PREVIOUS, 200),
            generation("gen-pinned", GenerationState.RETIRED, 100, pinned = true),
            generation("gen-candidate", GenerationState.CANDIDATE, 400),
        )
        val plan = GenerationLogic.planSwap(
            generations = generations,
            currentPointer = pointer,
            profileId = ProfileIds.LOCAL,
            candidateGenerationId = "gen-candidate",
        )
        assertEquals("gen-candidate", plan.pointer.activeGenerationId)
        // Pre-import generation is the recovery point.
        assertEquals("gen-active", plan.pointer.previousGenerationId)
        assertEquals(
            GenerationState.ACTIVE,
            plan.stateChanges["gen-candidate"],
        )
        assertEquals(
            GenerationState.PREVIOUS,
            plan.stateChanges["gen-active"],
        )
        // Old PREVIOUS demoted to RETIRED and pruned in the same plan;
        // the pinned restore point survives retention.
        assertEquals(
            GenerationState.RETIRED,
            plan.stateChanges["gen-prev"],
        )
        assertEquals(listOf("gen-prev"), plan.pruneGenerationIds)
        assertFalse("gen-pinned" in plan.pruneGenerationIds)
        assertFalse("gen-active" in plan.pruneGenerationIds)
    }

    @Test fun stagedValidationRejectsDuplicateHistoryAndBadRanges() {
        val staged = StagedImport(
            profileId = "local",
            decks = listOf(StagedDeck(deckId = "d1", title = "D")),
            questions = listOf(
                StagedQuestion(
                    deckId = "d1", questionId = "q1", type = "flashcard",
                    difficulty = "impossible", payloadJson = "{}",
                ),
            ),
            srsCards = listOf(
                StagedSrsCard(deckId = "d1", questionId = "q1", reps = -1),
            ),
            answerHistory = listOf(
                StagedAnswerHistory(eventId = "e1", deckId = "d1", questionId = "q1"),
                StagedAnswerHistory(eventId = "e1", deckId = "d1", questionId = "q1"),
            ),
        )
        val problems = validateStagedImport(staged)
        assertTrue(problems.any { it.contains("duplicate answer history") })
        assertTrue(problems.any { it.contains("out-of-range") })
        assertTrue(problems.any { it.contains("difficulty") })
    }
}
