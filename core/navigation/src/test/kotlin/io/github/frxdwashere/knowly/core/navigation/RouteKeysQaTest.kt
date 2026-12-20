package io.github.frxdwashere.knowly.core.navigation

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QA control proof (CONTROL-QA-MATRIX §2): the seven destinations are the
 * contract every shell/tab control navigates by. These tests pin key
 * identity (duplicate-push guard and tab no-op rely on equality) and the
 * saved-state serialization round-trip Navigation3 depends on after
 * process death. UI tapping itself remains untested (no Compose harness).
 */
class RouteKeysQaTest {

    @Test fun tabRootsAreFourDistinctSingletons() {
        val roots = listOf(HomeKey, ReviewKey, LibraryKey, MoreKey)
        assertEquals(4, roots.toSet().size)
        // Singleton identity: a restored/referenced root is the same object,
        // so `current == tapped` in the shell can never miss.
        assertTrue(HomeKey === HomeKey)
        assertTrue(ImportExportKey === ImportExportKey)
    }

    @Test fun pushedKeysAreDistinctFromRootsAndEachOther() {
        val all = listOf(
            HomeKey, ReviewKey, LibraryKey, MoreKey, ImportExportKey,
            DeckDetailKey("deck-1"), StudyKey("deck-1"),
        )
        assertEquals(all.size, all.toSet().size)
    }

    @Test fun studyKeyDefaultsToStudyMode() {
        assertEquals("study", StudyKey("deck-1").mode)
        assertEquals(StudyKey("deck-1", "study"), StudyKey("deck-1"))
    }

    @Test fun studyKeyIdentityIncludesDeckAndMode() {
        // Same deck, different mode must NOT collapse: Daily Review
        // (mixed/review) and deck study are different destinations, and
        // the shell duplicate-push guard compares whole keys.
        assertNotEquals(StudyKey("deck-1", "study"), StudyKey("deck-1", "review"))
        assertNotEquals(StudyKey("deck-1", "review"), StudyKey("deck-2", "review"))
        assertEquals(StudyKey("deck-1", "review"), StudyKey("deck-1", "review"))
    }

    @Test fun deckDetailKeyIdentityIncludesDeckId() {
        assertEquals(DeckDetailKey("a"), DeckDetailKey("a"))
        assertNotEquals(DeckDetailKey("a"), DeckDetailKey("b"))
    }

    @Test fun mixedDeckIdIsTheReservedDailyReviewId() {
        // Home HO-04 / Review RV-01 push StudyKey(MIXED_DECK_ID, "review").
        assertEquals("mixed", MIXED_DECK_ID)
        assertEquals(StudyKey(MIXED_DECK_ID, "review"), StudyKey("mixed", "review"))
    }

    @Test fun everyKeySurvivesSerializationRoundTrip() {
        // Process-death restore of the back stack serializes these keys;
        // a key that cannot round-trip loses the user's place.
        assertEquals(HomeKey, Json.decodeFromString(HomeKey.serializer(), Json.encodeToString(HomeKey.serializer(), HomeKey)))
        assertEquals(ReviewKey, Json.decodeFromString(ReviewKey.serializer(), Json.encodeToString(ReviewKey.serializer(), ReviewKey)))
        assertEquals(LibraryKey, Json.decodeFromString(LibraryKey.serializer(), Json.encodeToString(LibraryKey.serializer(), LibraryKey)))
        assertEquals(MoreKey, Json.decodeFromString(MoreKey.serializer(), Json.encodeToString(MoreKey.serializer(), MoreKey)))
        assertEquals(
            ImportExportKey,
            Json.decodeFromString(ImportExportKey.serializer(), Json.encodeToString(ImportExportKey.serializer(), ImportExportKey)),
        )
        val detail = DeckDetailKey("deck-üñïçødé/42")
        assertEquals(detail, Json.decodeFromString(DeckDetailKey.serializer(), Json.encodeToString(DeckDetailKey.serializer(), detail)))
        val study = StudyKey(MIXED_DECK_ID, "review")
        assertEquals(study, Json.decodeFromString(StudyKey.serializer(), Json.encodeToString(StudyKey.serializer(), study)))
    }

    @Test fun studyKeyDecodesWithoutModeAsStudy() {
        // Older saved state without the mode field must still restore.
        assertEquals(
            StudyKey("deck-1", "study"),
            Json.decodeFromString(StudyKey.serializer(), """{"deckId":"deck-1"}"""),
        )
    }
}
