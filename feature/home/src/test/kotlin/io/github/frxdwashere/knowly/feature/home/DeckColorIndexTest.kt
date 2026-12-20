package io.github.frxdwashere.knowly.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deck identity colour slots: stable per deck, always in 0..5. */
class DeckColorIndexTest {

    @Test
    fun sameDeckKeepsSameColour() {
        assertEquals(deckColorIndexFor("bio"), deckColorIndexFor("bio"))
        assertEquals(deckColorIndexFor("deck-42"), deckColorIndexFor("deck-42"))
    }

    @Test
    fun colourSlotAlwaysInRange() {
        listOf("", "a", "bio", "deck-42", "Ωμέγα", "x".repeat(200)).forEach { id ->
            assertTrue(deckColorIndexFor(id) in 0..5)
        }
    }
}
