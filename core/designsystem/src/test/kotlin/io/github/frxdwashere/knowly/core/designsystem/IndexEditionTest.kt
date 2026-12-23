package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Index Edition backport (web #117/#120): sparkline normalisation,
 * A/B/C/D answer keys, and the squared index radius. The visual
 * layer (graph paper, index-tab eyebrow, ink rule, ruled empty
 * state) is screenshot-verified; these pin the pure logic.
 */
class IndexEditionTest {

    @Test fun sparklineNormalisesAgainstOwnMinMax() {
        assertEquals(
            listOf(0f, 0.5f, 1f),
            knowlySparklineFractions(listOf(2f, 4f, 6f)),
        )
        assertEquals(
            listOf(1f, 0f),
            knowlySparklineFractions(listOf(10f, 0f)),
        )
    }

    @Test fun sparklineFlatAndDegenerateSeriesStayMidHeight() {
        assertEquals(listOf(0.5f, 0.5f, 0.5f), knowlySparklineFractions(listOf(3f, 3f, 3f)))
        assertEquals(listOf(0.5f), knowlySparklineFractions(listOf(7f)))
        assertEquals(emptyList<Float>(), knowlySparklineFractions(emptyList()))
    }

    @Test fun sparklineNonFiniteReadsAsMinimumNeverSpike() {
        val fractions = knowlySparklineFractions(listOf(0f, Float.NaN, 10f))
        assertEquals(0f, fractions[1])
        assertTrue(fractions.all { it in 0f..1f })
        assertEquals(
            listOf(0.5f, 0.5f),
            knowlySparklineFractions(listOf(Float.NaN, Float.POSITIVE_INFINITY)),
        )
    }

    @Test fun optionKeyLabelsAreLettersThenNumbers() {
        assertEquals("A", knowlyOptionKeyLabel(0))
        assertEquals("B", knowlyOptionKeyLabel(1))
        assertEquals("D", knowlyOptionKeyLabel(3))
        assertEquals("Z", knowlyOptionKeyLabel(25))
        assertEquals("27", knowlyOptionKeyLabel(26))
    }

    @Test fun indexRadiusIsSquaredOffBelowCardRadius() {
        assertEquals(6.dp, KnowlyRadius.Index)
        assertTrue(KnowlyRadius.Index < KnowlyRadius.Sm)
        assertTrue(KnowlyRadius.Index < KnowlyRadius.Card)
    }
}
