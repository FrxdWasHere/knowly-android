package io.github.frxdwashere.knowly

import io.github.frxdwashere.knowly.core.navigation.DeckDetailKey
import io.github.frxdwashere.knowly.core.navigation.HomeKey
import io.github.frxdwashere.knowly.core.navigation.ImportExportKey
import io.github.frxdwashere.knowly.core.navigation.LibraryKey
import io.github.frxdwashere.knowly.core.navigation.MoreKey
import io.github.frxdwashere.knowly.core.navigation.ReviewKey
import io.github.frxdwashere.knowly.core.navigation.StudyKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wave 4 H10/H13/M14 shell navigation regressions. */
class ShellLogicTest {

    @Test fun bottomBarOnlyOnTabRoots() {
        assertTrue(bottomBarVisible(HomeKey))
        assertTrue(bottomBarVisible(ReviewKey))
        assertTrue(bottomBarVisible(LibraryKey))
        assertTrue(bottomBarVisible(MoreKey))
        // A tab tap here could destroy a session/staged import (M14).
        assertFalse(bottomBarVisible(StudyKey("deck", "study")))
        assertFalse(bottomBarVisible(DeckDetailKey("deck")))
        assertFalse(bottomBarVisible(ImportExportKey))
        assertFalse(bottomBarVisible(null))
    }

    @Test fun selectedTabFollowsPushedDestination() {
        assertEquals(LibraryKey, selectedTabFor(DeckDetailKey("deck")))
        assertEquals(ReviewKey, selectedTabFor(StudyKey("mixed", "review")))
        assertEquals(MoreKey, selectedTabFor(ImportExportKey))
        assertEquals(HomeKey, selectedTabFor(HomeKey))
        assertEquals(HomeKey, selectedTabFor(null))
    }

    @Test fun retappingCurrentTabIsNoOp() {
        assertTrue(tabTapIsNoOp(HomeKey, HomeKey))
        assertFalse(tabTapIsNoOp(HomeKey, LibraryKey))
        assertFalse(tabTapIsNoOp(StudyKey("deck"), ReviewKey))
    }

    @Test fun duplicatePushesGuarded() {
        assertFalse(shouldPush(DeckDetailKey("a"), DeckDetailKey("a")))
        assertTrue(shouldPush(DeckDetailKey("a"), DeckDetailKey("b")))
        assertTrue(shouldPush(null, HomeKey))
    }
}
