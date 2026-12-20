package io.github.frxdwashere.knowly.core.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The whitespace regex must not use JVM-only inline flags: Android's
 * ICU regex rejects (?U) at class-init, which crashed Check on
 * API 26 for every question type graded through the interactive
 * normalizer. JS \s semantics (Unicode whitespace) are spelled out
 * as an explicit character class instead.
 */
class NormalizeTest {
    @Test fun unicodeWhitespaceCollapsesLikeJs() {
        // NBSP, ideographic space, narrow NBSP, BOM, line separator.
        assertEquals("a b", normalizeInteractiveText("a\u00A0\u3000b"))
        assertEquals("a b", normalizeAnswerText("a\u202F\uFEFFb"))
        assertEquals("a b", normalizeInteractiveText("  a\u2028 b  "))
        assertEquals("a b", normalizeInteractiveText("a\t\n  b"))
    }

    @Test fun punctuationRulesUnchanged() {
        assertEquals("pula", normalizeAnswerText("Pula."))
        assertEquals("pula.", normalizeInteractiveText("Pula."))
    }
}
