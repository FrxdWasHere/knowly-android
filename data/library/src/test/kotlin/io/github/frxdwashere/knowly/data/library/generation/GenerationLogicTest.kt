package io.github.frxdwashere.knowly.data.library.generation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GenerationLogicTest {

    private fun generation(
        id: String,
        state: GenerationState,
        createdAtMs: Long = 0,
        pinned: Boolean = false,
    ): GenerationInfo = GenerationInfo(
        generationId = id,
        profileId = ProfileIds.LOCAL,
        state = state,
        source = GenerationSource.BACKUP_RESTORE,
        createdAtMs = createdAtMs,
        deckCount = 0,
        questionCount = 0,
        pinned = pinned,
    )

    @Test fun candidateWithMatchingCountsValidates() {
        val validation = GenerationLogic.validateCandidate(
            candidate = generation("gen-2", GenerationState.CANDIDATE),
            expectedDeckCount = 3,
            expectedQuestionCount = 60,
            actualDeckCount = 3,
            actualQuestionCount = 60,
            actualSearchDocumentCount = 63,
        )
        assertTrue(validation.isValid)
        assertEquals(emptyList<String>(), validation.problems)
    }

    @Test fun candidateCountMismatchFailsValidation() {
        val validation = GenerationLogic.validateCandidate(
            candidate = generation("gen-2", GenerationState.CANDIDATE),
            expectedDeckCount = 3,
            expectedQuestionCount = 60,
            actualDeckCount = 3,
            actualQuestionCount = 59,
            actualSearchDocumentCount = 62,
        )
        assertFalse(validation.isValid)
        assertEquals(1, validation.problems.size)
    }

    @Test fun nonCandidateCannotValidate() {
        val validation = GenerationLogic.validateCandidate(
            candidate = generation("gen-1", GenerationState.ACTIVE),
            expectedDeckCount = 0,
            expectedQuestionCount = 0,
            actualDeckCount = 0,
            actualQuestionCount = 0,
            actualSearchDocumentCount = 0,
        )
        assertFalse(validation.isValid)
    }

    @Test fun firstSwapHasNoPrevious() {
        val pointer = GenerationLogic.swapPointer(null, ProfileIds.LOCAL, "gen-1")
        assertEquals("gen-1", pointer.activeGenerationId)
        assertEquals(null, pointer.previousGenerationId)
    }

    @Test fun swapDemotesOldActiveToPrevious() {
        val current = GenerationPointer(ProfileIds.LOCAL, "gen-1", "gen-0")
        val pointer = GenerationLogic.swapPointer(current, ProfileIds.LOCAL, "gen-2")
        assertEquals("gen-2", pointer.activeGenerationId)
        assertEquals("gen-1", pointer.previousGenerationId)
    }

    @Test fun swappingInActiveGenerationIsRejected() {
        val current = GenerationPointer(ProfileIds.LOCAL, "gen-1", null)
        assertThrows(IllegalArgumentException::class.java) {
            GenerationLogic.swapPointer(current, ProfileIds.LOCAL, "gen-1")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GenerationLogic.swapPointer(current, ProfileIds.DEMO, "gen-2")
        }
    }

    @Test fun statesAfterSwapFollowPointer() {
        val pointer = GenerationPointer(ProfileIds.LOCAL, "gen-2", "gen-1")
        assertEquals(
            GenerationState.ACTIVE,
            GenerationLogic.stateAfterSwap(generation("gen-2", GenerationState.CANDIDATE), pointer),
        )
        assertEquals(
            GenerationState.PREVIOUS,
            GenerationLogic.stateAfterSwap(generation("gen-1", GenerationState.ACTIVE), pointer),
        )
        assertEquals(
            GenerationState.RETIRED,
            GenerationLogic.stateAfterSwap(generation("gen-0", GenerationState.PREVIOUS), pointer),
        )
    }

    @Test fun pruneNeverTouchesActivePreviousCandidateOrPinned() {
        val pointer = GenerationPointer(ProfileIds.LOCAL, "gen-active", "gen-prev")
        val generations = listOf(
            generation("gen-active", GenerationState.ACTIVE, createdAtMs = 500),
            generation("gen-prev", GenerationState.PREVIOUS, createdAtMs = 400),
            generation("gen-candidate", GenerationState.CANDIDATE, createdAtMs = 600),
            generation("gen-failed", GenerationState.FAILED, createdAtMs = 100),
            generation("gen-retired", GenerationState.RETIRED, createdAtMs = 200),
            generation("gen-pinned", GenerationState.RETIRED, createdAtMs = 50, pinned = true),
        )
        assertEquals(
            listOf("gen-failed", "gen-retired"),
            GenerationLogic.selectGenerationsToPrune(generations, pointer),
        )
    }

    @Test fun excessPreviousGenerationsPruneDownToCap() {
        val pointer = GenerationPointer(ProfileIds.LOCAL, "gen-active", "gen-prev-new")
        val generations = listOf(
            generation("gen-active", GenerationState.ACTIVE, createdAtMs = 400),
            generation("gen-prev-new", GenerationState.PREVIOUS, createdAtMs = 300),
            generation("gen-prev-mid", GenerationState.PREVIOUS, createdAtMs = 200),
            generation("gen-prev-old", GenerationState.PREVIOUS, createdAtMs = 100),
        )
        assertEquals(
            listOf("gen-prev-old", "gen-prev-mid"),
            GenerationLogic.selectGenerationsToPrune(
                generations,
                pointer,
                keepPrevious = 1,
                maxGenerations = 2,
            ),
        )
    }

    @Test fun demoIsolationGuard() {
        assertTrue(GenerationLogic.canAccessProfile(ProfileKind.DEMO, ProfileKind.DEMO))
        assertTrue(GenerationLogic.canAccessProfile(ProfileKind.LOCAL, ProfileKind.LOCAL))
        assertFalse(GenerationLogic.canAccessProfile(ProfileKind.DEMO, ProfileKind.LOCAL))
        assertFalse(GenerationLogic.canAccessProfile(ProfileKind.LOCAL, ProfileKind.DEMO))
        assertTrue(GenerationLogic.isDemoProfile(ProfileIds.DEMO, ProfileKind.DEMO))
        assertFalse(GenerationLogic.isDemoProfile(ProfileIds.LOCAL, ProfileKind.LOCAL))
    }
}
