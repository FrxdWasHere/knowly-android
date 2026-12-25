package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.model.PrintDocPalettes
import io.github.frxdwashere.knowly.feature.print.model.PrintDocThemes
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Printed text contrast: ink, muted (captions, footers, card
 * numbers at 8pt) and accent (headings, cover subject) must
 * clear WCAG 4.5:1 on the theme's own light paper, and palette
 * accents on their soft wash and on white. Workbook amber was
 * 3.13:1 and sunset orange 3.35:1 before the darkening pass.
 */
class PrintContrastTest {

    private fun luminance(hex: String): Double {
        val v = hex.removePrefix("#").toLong(16)
        fun channel(shift: Int): Double {
            val c = ((v shr shift) and 0xFF) / 255.0
            return if (c <= 0.04045) {
                c / 12.92
            } else {
                ((c + 0.055) / 1.055).pow(2.4)
            }
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) +
            0.0722 * channel(0)
    }

    private fun contrast(a: String, b: String): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun `every theme text colour clears 4_5 to 1 on its paper`() {
        for (theme in PrintDocThemes.all) {
            for ((name, hex) in listOf(
                "ink" to theme.inkHex,
                "muted" to theme.mutedHex,
                "accent" to theme.accentHex,
            )) {
                val ratio = contrast(hex, theme.paperHex)
                assertTrue(
                    "${theme.id} $name $hex on ${theme.paperHex} = $ratio",
                    ratio >= 4.5,
                )
            }
        }
    }

    @Test
    fun `every palette accent clears 4_5 to 1 on soft wash and white`() {
        for (palette in PrintDocPalettes.all) {
            for (bg in listOf(palette.softHex, "#ffffff")) {
                val ratio = contrast(palette.accentHex, bg)
                assertTrue(
                    "${palette.id} ${palette.accentHex} on $bg = $ratio",
                    ratio >= 4.5,
                )
            }
        }
    }
}
