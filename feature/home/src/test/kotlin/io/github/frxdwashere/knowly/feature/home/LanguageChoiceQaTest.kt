package io.github.frxdwashere.knowly.feature.home

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * QA control proof (CONTROL-QA-MATRIX §3.4, MO-01): boundary cases for
 * the language radio resolution behind More. Complements
 * LanguageChoiceTest; the radio rendering/re-localization is UI-untested.
 */
class LanguageChoiceQaTest {

    @Test fun storedChoiceIsCaseInsensitive() {
        assertEquals("fil", resolveLanguageTag("FIL", "en-US"))
        assertEquals("en", resolveLanguageTag("En", "fil-PH"))
        assertEquals("fil", resolveLanguageTag("SYSTEM", "fil-PH"))
    }

    @Test fun systemTagAcceptsUnderscoreAndLegacyTl() {
        assertEquals("fil", resolveLanguageTag("system", "fil_PH"))
        assertEquals("fil", resolveLanguageTag("system", "tl"))
        assertEquals("fil", resolveLanguageTag("system", "TL-PH"))
        assertEquals("fil", resolveLanguageTag("system", "Fil-PH"))
    }

    @Test fun unknownStoredValueFollowsSystemThenEnglish() {
        // A corrupted/legacy stored value behaves like "system" rather
        // than crashing or pinning the wrong language.
        assertEquals("fil", resolveLanguageTag("tl", "fil-PH"))
        assertEquals("en", resolveLanguageTag("tl", "en-US"))
        assertEquals("fil", resolveLanguageTag("", "fil"))
        assertEquals("en", resolveLanguageTag("", ""))
        assertEquals("en", resolveLanguageTag("system", ""))
    }

    @Test fun onlyShippedLanguagesEverResolve() {
        val stored = listOf("system", "en", "fil", "tl", "es", "", "garbage")
        val system = listOf(null, "", "en-US", "fil-PH", "tl-PH", "es-ES", "ar-EG", "he-IL")
        for (s in stored) {
            for (sys in system) {
                val resolved = resolveLanguageTag(s, sys)
                assertEquals(
                    "stored=$s system=$sys resolved to unshipped $resolved",
                    true,
                    resolved == LANGUAGE_ENGLISH || resolved == LANGUAGE_FILIPINO,
                )
            }
        }
    }
}
