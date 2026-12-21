package io.github.frxdwashere.knowly

import androidx.navigation3.runtime.NavKey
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

/**
 * QA control proof (CONTROL-QA-MATRIX §2, SH-01..SH-04): exhaustive
 * destination table for the shell decisions behind the sidebar.
 * Complements ShellLogicTest's spot checks with every key × decision.
 * The sidebar's rendering/tapping itself is still UI-untested.
 */
class ShellLogicQaTest {

    private val roots: List<NavKey> =
        listOf(HomeKey, ReviewKey, LibraryKey, ImportExportKey, MoreKey)
    private val pushed: List<NavKey> = listOf(
        DeckDetailKey("deck-1"),
        StudyKey("deck-1", "study"),
        StudyKey("mixed", "review"),
    )

    @Test fun sidebarVisibleExactlyOnTheFiveRoots() {
        roots.forEach { assertTrue("sidebar on $it", sidebarVisible(it)) }
        pushed.forEach { assertFalse("no sidebar on $it", sidebarVisible(it)) }
        assertFalse(sidebarVisible(null))
        // sidebarVisible is defined as isTabRoot; pin that they agree
        // for every destination so the two can never drift apart.
        (roots + pushed + listOf(null)).forEach {
            assertEquals("agree on $it", isTabRoot(it), sidebarVisible(it))
        }
    }

    @Test fun selectedTabForEveryDestination() {
        assertEquals(HomeKey, selectedTabFor(HomeKey))
        assertEquals(ReviewKey, selectedTabFor(ReviewKey))
        assertEquals(LibraryKey, selectedTabFor(LibraryKey))
        assertEquals(ImportExportKey, selectedTabFor(ImportExportKey))
        assertEquals(MoreKey, selectedTabFor(MoreKey))
        // Pushed screens highlight their owning tab.
        assertEquals(LibraryKey, selectedTabFor(DeckDetailKey("any")))
        assertEquals(ReviewKey, selectedTabFor(StudyKey("any", "study")))
        assertEquals(ReviewKey, selectedTabFor(StudyKey("mixed", "review")))
        assertEquals(ImportExportKey, selectedTabFor(ImportExportKey))
        // Unknown/empty stack falls back to Home, never crashes.
        assertEquals(HomeKey, selectedTabFor(null))
    }

    @Test fun selectedTabIsAlwaysARoot() {
        (roots + pushed + listOf(null)).forEach {
            assertTrue("selected tab for $it is a root", selectedTabFor(it) in roots)
        }
    }

    @Test fun tabTapNoOpOnlyForTheCurrentRoot() {
        for (current in roots) {
            for (tapped in roots) {
                assertEquals(
                    "current=$current tapped=$tapped",
                    current == tapped,
                    tabTapIsNoOp(current, tapped),
                )
            }
        }
        // From a pushed screen a tab tap is never a no-op (the sidebar is
        // hidden there, but the decision must stay safe if reached).
        for (current in pushed) {
            for (tapped in roots) {
                assertFalse(tabTapIsNoOp(current, tapped))
            }
        }
        assertFalse(tabTapIsNoOp(null, HomeKey))
    }

    @Test fun shouldPushGuardsOnlyExactDuplicates() {
        assertFalse(shouldPush(HomeKey, HomeKey))
        assertFalse(shouldPush(ImportExportKey, ImportExportKey))
        assertFalse(shouldPush(StudyKey("d", "review"), StudyKey("d", "review")))
        // Same deck in another mode, or another deck, is a real push.
        assertTrue(shouldPush(StudyKey("d", "study"), StudyKey("d", "review")))
        assertTrue(shouldPush(DeckDetailKey("a"), DeckDetailKey("b")))
        assertTrue(shouldPush(DeckDetailKey("a"), StudyKey("a", "study")))
        assertTrue(shouldPush(null, DeckDetailKey("a")))
    }
}
