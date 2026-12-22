package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.data.library.db.ProfilePointerEntity
import io.github.frxdwashere.knowly.data.library.mapping.BlobPromotionRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Perf regressions: pointer version bumps must not resubscribe the
 * library content flows, and the legacy-promotion gate must only
 * skip generations already proven clean.
 */
class LibraryObservationTest {

    private fun pointer(
        generationId: String,
        libraryVersion: Long,
        previousGenerationId: String? = null,
        updatedAtMs: Long = libraryVersion,
    ): ProfilePointerEntity = ProfilePointerEntity(
        profileId = "local",
        activeGenerationId = generationId,
        previousGenerationId = previousGenerationId,
        updatedAtMs = updatedAtMs,
        libraryVersion = libraryVersion,
    )

    @Test
    fun versionBumpsDoNotReemitGeneration() = runBlocking {
        val generations = flowOf(
            null,
            pointer("gen-a", libraryVersion = 1),
            // Every mutating write bumps version/updated-at and may
            // change previous; none of that is observed state.
            pointer("gen-a", libraryVersion = 2),
            pointer(
                "gen-a",
                libraryVersion = 3,
                previousGenerationId = "gen-old",
                updatedAtMs = 99,
            ),
            pointer("gen-b", libraryVersion = 4),
            pointer("gen-b", libraryVersion = 5),
            null,
            null,
            // Reappearing generation is a real swap again.
            pointer("gen-b", libraryVersion = 6),
        ).distinctActiveGenerationIds().toList()

        assertEquals(
            listOf(null, "gen-a", "gen-b", null, "gen-b"),
            generations,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun flatMapLatestResubscribesOnlyOnGenerationSwap() = runBlocking {
        val subscriptions = mutableListOf<String?>()
        val emissions = flowOf(
            pointer("gen-a", libraryVersion = 1),
            pointer("gen-a", libraryVersion = 2),
            pointer("gen-a", libraryVersion = 3),
            pointer("gen-b", libraryVersion = 4),
            pointer("gen-b", libraryVersion = 5),
        ).distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                flowOf(generationId).onStart {
                    subscriptions += generationId
                }
            }
            .toList()

        assertEquals(listOf("gen-a", "gen-b"), subscriptions)
        assertEquals(listOf("gen-a", "gen-b"), emissions)
    }

    @Test
    fun promotionGateSkipsOnlyMarkedGenerations() {
        val gate = LegacyPromotionGate()
        assertFalse(gate.isChecked("gen-a"))
        gate.markChecked("gen-a")
        assertTrue(gate.isChecked("gen-a"))
        // A swap to a new generation must recheck: it may carry
        // legacy blobs the old generation did not.
        assertFalse(gate.isChecked("gen-b"))
    }

    @Test
    fun promotionGateIsBoundedAndRemarkingDoesNotEvict() {
        val gate = LegacyPromotionGate(maxEntries = 2)
        gate.markChecked("gen-a")
        gate.markChecked("gen-a")
        gate.markChecked("gen-b")
        assertTrue(gate.isChecked("gen-a"))
        assertTrue(gate.isChecked("gen-b"))
        // Overflow clears rather than growing without bound; the
        // evicted generations simply recheck via EXISTS.
        gate.markChecked("gen-c")
        assertFalse(gate.isChecked("gen-a"))
        assertFalse(gate.isChecked("gen-b"))
        assertTrue(gate.isChecked("gen-c"))
    }

    @Test
    fun targetedPromotionFetchCoversExactlyThePromotedKeys() {
        // promoteLegacyStructuredLocked fetches only these keys'
        // bodies; they must stay the five promoted state:* blobs
        // ImportApplier deletes/marks, never the whole blob table.
        assertEquals(
            setOf(
                "state:courses",
                "state:courseProgress",
                "state:modules",
                "state:moduleProgress",
                "state:cheatSheets",
            ),
            BlobPromotionRegistry.structuredFields
                .map { "state:$it" }.toSet(),
        )
    }
}
