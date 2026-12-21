package io.github.frxdwashere.knowly.feature.home.library

import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.data.library.DeckSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySelectionTest {

    private fun summary(id: String, favorite: Boolean = false) = DeckSummary(
        id = DeckId(id),
        title = id,
        cardCount = 10,
        dueCount = 0,
        favorite = favorite,
    )

    @Test
    fun `toggle only works inside selection mode`() {
        val inactive = LibrarySelection()
        assertEquals(inactive, inactive.toggle("a"))

        val active = inactive.enter().toggle("a").toggle("b")
        assertTrue(active.isSelected("a"))
        assertTrue(active.isSelected("b"))
        assertEquals(2, active.count)

        val untoggled = active.toggle("a")
        assertFalse(untoggled.isSelected("a"))
        assertTrue(untoggled.isSelected("b"))
    }

    @Test
    fun `select all and clear stay in selection mode`() {
        val selected = LibrarySelection().enter().selectAll(listOf("a", "b", "b"))
        assertEquals(setOf("a", "b"), selected.selectedIds)
        assertTrue(selected.allSelected(listOf("a", "b")))
        assertFalse(selected.allSelected(listOf("a", "b", "c")))
        assertFalse(selected.allSelected(emptyList()))

        val cleared = selected.clear()
        assertTrue(cleared.active)
        assertFalse(cleared.hasSelection)
    }

    @Test
    fun `exit drops picks and prune drops vanished decks`() {
        val selected = LibrarySelection().enter().selectAll(listOf("a", "b", "c"))
        assertEquals(LibrarySelection(), selected.exit())

        val pruned = selected.prune(listOf("b", "c", "d"))
        assertTrue(pruned.active)
        assertEquals(setOf("b", "c"), pruned.selectedIds)

        // An emptied library exits the mode entirely.
        assertEquals(LibrarySelection(), selected.prune(emptyList()))
        // Pruning outside the mode is a no-op.
        assertEquals(LibrarySelection(), LibrarySelection().prune(listOf("a")))
    }

    @Test
    fun `bulk favourite favourites unless every pick already is one`() {
        assertTrue(bulkFavoriteTarget(listOf(summary("a"), summary("b", true))))
        assertTrue(bulkFavoriteTarget(listOf(summary("a"))))
        assertFalse(
            bulkFavoriteTarget(listOf(summary("a", true), summary("b", true))),
        )
    }

    @Test
    fun `tag normalisation trims collapses and refuses bad input`() {
        assertEquals("exam week", normalizeBulkTag("  exam \n\t week  "))
        assertEquals("Biology", normalizeBulkTag("Biology"))
        assertNull(normalizeBulkTag(""))
        assertNull(normalizeBulkTag("   "))
        assertNull(normalizeBulkTag("one, two"))
        assertNull(normalizeBulkTag("x".repeat(MAX_BULK_TAG_LENGTH + 1)))
        assertEquals(
            "x".repeat(MAX_BULK_TAG_LENGTH),
            normalizeBulkTag("x".repeat(MAX_BULK_TAG_LENGTH)),
        )
    }

    @Test
    fun `deckHasTag ignores case`() {
        assertTrue(deckHasTag(listOf("Biology", "exam"), "biology"))
        assertFalse(deckHasTag(listOf("Biology"), "chemistry"))
        assertFalse(deckHasTag(emptyList(), "biology"))
    }
}
