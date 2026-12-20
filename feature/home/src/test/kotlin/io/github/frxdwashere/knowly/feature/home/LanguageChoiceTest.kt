package io.github.frxdwashere.knowly.feature.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** Wave 4 H13: System language option resolution. */
class LanguageChoiceTest {

    @Test fun explicitChoicesWinOverSystem() {
        assertEquals("en", resolveLanguageTag("en", "fil-PH"))
        assertEquals("fil", resolveLanguageTag("fil", "en-US"))
    }

    @Test fun systemFilipinoResolvesToFilipino() {
        assertEquals("fil", resolveLanguageTag("system", "fil"))
        assertEquals("fil", resolveLanguageTag("system", "fil-PH"))
        assertEquals("fil", resolveLanguageTag("system", "tl-PH"))
    }

    @Test fun systemOtherAndUnknownFallBackToEnglish() {
        assertEquals("en", resolveLanguageTag("system", "en-US"))
        assertEquals("en", resolveLanguageTag("system", "es-ES"))
        assertEquals("en", resolveLanguageTag("system", null))
        assertEquals("en", resolveLanguageTag("garbage", null))
    }
}
