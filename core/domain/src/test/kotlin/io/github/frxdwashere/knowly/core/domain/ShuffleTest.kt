package io.github.frxdwashere.knowly.core.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ShuffleTest {
    @Test fun shuffleIsPermutationAndDeterministic() {
        val input = (1..20).toList()
        val a = input.seededShuffled(Mulberry32(42))
        val b = input.seededShuffled(Mulberry32(42))
        assertEquals(a, b)
        assertEquals(input.sorted(), a.sorted())
    }
}
