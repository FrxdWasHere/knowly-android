package io.github.frxdwashere.knowly.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Mirrors web `papers-sitting.test.ts` (bug #34: fractional
 * scores and negative minutes slipped through) and
 * `papers.test.ts` average rounding.
 */
class PaperSittingsTest {

    private val total = 20

    @Test
    fun acceptsWholeScoreInRange() {
        assertNull(PaperSittingLogic.validate("14", "", total))
        assertNull(PaperSittingLogic.validate("0", "", total))
        assertNull(PaperSittingLogic.validate("20", "", total))
        assertNull(PaperSittingLogic.validate("14", "45", total))
        assertNull(PaperSittingLogic.validate("14", "0", total))
    }

    @Test
    fun rejectsBadScore() {
        for (score in listOf("", "7.5", "21", "-1", "abc")) {
            assertEquals(
                score,
                PaperSittingInputError.SCORE,
                PaperSittingLogic.validate(score, "", total),
            )
        }
    }

    @Test
    fun rejectsBadMinutes() {
        for (minutes in listOf("abc", "-5", "45.5")) {
            assertEquals(
                minutes,
                PaperSittingInputError.MINUTES,
                PaperSittingLogic.validate("14", minutes, total),
            )
        }
    }

    @Test
    fun percentageRoundsHalfUp() {
        assertEquals(70, PaperSittingLogic.percentage(14, 20))
        assertEquals(63, PaperSittingLogic.percentage(5, 8))
        assertEquals(0, PaperSittingLogic.percentage(0, 0))
        assertEquals(100, PaperSittingLogic.percentage(99, 20))
    }

    @Test
    fun averageAcrossPapers() {
        assertEquals(
            73,
            PaperSittingLogic.averagePercentage(
                listOf(60.0, 80.0, 80.0),
            ),
        )
        assertNull(PaperSittingLogic.averagePercentage(emptyList()))
        assertNull(
            PaperSittingLogic.averagePercentage(
                listOf(Double.NaN),
            ),
        )
    }
}
