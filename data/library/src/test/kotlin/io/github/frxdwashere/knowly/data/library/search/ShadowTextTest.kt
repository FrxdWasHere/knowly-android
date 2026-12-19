package io.github.frxdwashere.knowly.data.library.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShadowTextTest {

    @Test fun filipinoDiacriticsFoldToPlainLetters() {
        assertEquals("panuelo", ShadowText.normalize("pañuelo"))
        assertEquals("jose rizal", ShadowText.normalize("José Rizal"))
        assertEquals(
            ShadowText.normalize("panuelo"),
            ShadowText.normalize("pañuelo"),
        )
    }

    @Test fun accentedVowelsAndEnyeFold() {
        assertEquals("aeiou nandu", ShadowText.normalize("ÁÉÍÓÚ Ñandú"))
        assertEquals("ang alamat ng pina", ShadowText.normalize("Ang Alamat ng Piña"))
    }

    @Test fun punctuationFoldsAndApostrophesVanish() {
        assertEquals("multiple choice", ShadowText.normalize("multiple-choice"))
        assertEquals("dont", ShadowText.normalize("don't"))
        assertEquals("hello world", ShadowText.normalize("  Hello,   world!  "))
    }

    @Test fun subscriptFormulaNormalizesToPlainFormula() {
        assertEquals("h2so4", ShadowText.normalize("H₂SO₄"))
        assertEquals(
            ShadowText.normalize("H2SO4"),
            ShadowText.normalize("H₂SO₄"),
        )
        assertEquals("c6h12o6", ShadowText.normalize("C₆H₁₂O₆"))
    }

    @Test fun formulaShadowAddsSubTokens() {
        val shadow = ShadowText.shadowTokens("H2SO4 sulfuric acid")
        assertTrue(shadow.containsAll(listOf("h2so4", "h2", "so4", "sulfuric", "acid")))
    }

    @Test fun latexFractionExpands() {
        assertEquals(
            listOf("frac", "fraction", "a", "b"),
            ShadowText.tokens("\\frac{a}{b}"),
        )
        assertEquals(
            listOf("sqrt", "square", "root", "x"),
            ShadowText.tokens("\\sqrt{x}"),
        )
    }

    @Test fun powersExpandToSquaredAndCubed() {
        assertEquals("x2 squared", ShadowText.normalize("x^2"))
        assertEquals("x2 squared", ShadowText.normalize("x²"))
        assertEquals("x3 cubed", ShadowText.normalize("x^3"))
        assertTrue(ShadowText.shadowTokens("x2").containsAll(listOf("x2", "x", "2")))
    }

    @Test fun greekLettersAndSymbolsSpellOut() {
        assertEquals("alpha particle", ShadowText.normalize("α-particle"))
        assertEquals("pi", ShadowText.normalize("π"))
        assertEquals("30 degrees", ShadowText.normalize("30°"))
    }

    @Test fun normalizeIsIdempotent() {
        val once = ShadowText.normalize("José: H₂SO₄, \\frac{1}{2} pañuelo!")
        assertEquals(once, ShadowText.normalize(once))
    }

    @Test fun blankAndPunctuationOnlyAreEmpty() {
        assertEquals(emptyList<String>(), ShadowText.tokens(""))
        assertEquals(emptyList<String>(), ShadowText.tokens("   "))
        assertEquals(emptyList<String>(), ShadowText.tokens("\"* : ;"))
        assertEquals("", ShadowText.normalize("!!!"))
    }

    @Test fun numberUnitTokenSplitsInShadow() {
        val shadow = ShadowText.shadowTokens("10kg")
        assertTrue(shadow.containsAll(listOf("10kg", "10", "kg")))
        assertEquals("3 14", ShadowText.normalize("3.14"))
    }

    @Test fun shadowFieldDedupesAndSkipsNulls() {
        assertEquals(
            "jose rizal bayani",
            ShadowText.shadowField("José Rizal", null, "rizal bayani", ""),
        )
    }
}
