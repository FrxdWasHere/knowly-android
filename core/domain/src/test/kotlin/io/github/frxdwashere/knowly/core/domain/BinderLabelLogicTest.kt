package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.BinderLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BinderLabelLogicTest {
    @Test fun colorsMatchWebPickerOrder() {
        assertEquals(
            listOf("blue", "green", "amber", "rose", "violet", "cyan"),
            BinderLabelLogic.COLORS,
        )
        assertEquals("rose", BinderLabelLogic.normalizeColor("rose"))
        assertEquals("blue", BinderLabelLogic.normalizeColor("pink"))
        assertEquals("blue", BinderLabelLogic.normalizeColor(null))
        assertEquals("blue", BinderLabelLogic.normalizeColor(""))
    }

    @Test fun upsertReplacesInPlaceOrAppends() {
        val a = BinderLabel("a", "Term 1", "blue")
        val b = BinderLabel("b", "Hard", "rose")
        assertEquals(listOf(a, b), BinderLabelLogic.upsert(listOf(a), b))
        val renamed = a.copy(name = "Term One", color = "cyan")
        assertEquals(
            listOf(renamed, b),
            BinderLabelLogic.upsert(listOf(a, b), renamed),
        )
    }

    @Test fun toggleSticksAndPeelsKeepingOrder() {
        assertEquals(
            listOf("a", "b"),
            BinderLabelLogic.toggle(listOf("a"), "b"),
        )
        assertEquals(
            listOf("b"),
            BinderLabelLogic.toggle(listOf("a", "b"), "a"),
        )
    }

    @Test fun filterAllPassesEverything() {
        assertTrue(BinderLabelLogic.matchesFilter(emptyList(), "all"))
        assertTrue(BinderLabelLogic.matchesFilter(listOf("a"), "a"))
        assertFalse(BinderLabelLogic.matchesFilter(listOf("a"), "b"))
        assertFalse(BinderLabelLogic.matchesFilter(emptyList(), "a"))
    }

    @Test fun stuckCountSumsAcrossKinds() {
        assertEquals(
            3,
            BinderLabelLogic.stuckCount(
                "a",
                listOf(listOf("a"), listOf("b"), listOf("a", "b")),
                listOf(listOf("a")),
                emptyList(),
            ),
        )
        assertEquals(0, BinderLabelLogic.stuckCount("z", emptyList()))
    }
}
