package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Paper control colours: the segmented track must never be a static
 * surface-hover grey box in dark (surfaceHover is a state step
 * only), and the button spinner must tint from the button ink so
 * its arc stays visible on a primary fill.
 */
class PaperControlsTest {

    @Test fun segmentedTrackIsNeverTheDarkGreyBox() {
        val dark = KnowlyPalettes.Dark
        assertEquals(dark.surface2, knowlySegmentedTrack(dark))
        // Dark surface2 equals the background: hairline, not a box.
        assertEquals(dark.background, knowlySegmentedTrack(dark))
        assertNotEquals(dark.surfaceHover, knowlySegmentedTrack(dark))
        assertEquals(
            KnowlyPalettes.Light.surface2,
            knowlySegmentedTrack(KnowlyPalettes.Light),
        )
    }

    @Test fun segmentedSelectedCarriesTheStateFill() {
        val dark = KnowlyPalettes.Dark
        val light = KnowlyPalettes.Light
        assertEquals(
            dark.surfaceHover,
            knowlySegmentedSelectedFill(dark, coral = false),
        )
        assertEquals(
            light.surface,
            knowlySegmentedSelectedFill(light, coral = false),
        )
        assertEquals(
            dark.primary,
            knowlySegmentedSelectedFill(dark, coral = true),
        )
        assertEquals(
            light.primary,
            knowlySegmentedSelectedFill(light, coral = true),
        )
    }

    @Test fun spinnerDefaultsToPaperRingAndPrimaryArc() {
        val (ring, arc) = knowlySpinnerColors(KnowlyPalettes.Light, null)
        assertEquals(KnowlyPalettes.Light.surfaceHover, ring)
        assertEquals(KnowlyPalettes.Light.primary, arc)
    }

    @Test fun chipSelectedFillIsCoralWashNotDarkGreyBox() {
        val dark = KnowlyPalettes.Dark
        assertEquals(dark.primary.wash(dark.background, 0.10f), knowlyChipSelectedFill(dark))
        assertNotEquals(dark.surfaceHover, knowlyChipSelectedFill(dark))
        // Light wash is exactly the precomputed container.
        val light = KnowlyPalettes.Light
        assertEquals(light.primaryContainer, knowlyChipSelectedFill(light))
    }

    @Test fun iconTileContainerIsTintWashNotDarkGreyBox() {
        val dark = KnowlyPalettes.Dark
        assertEquals(
            dark.primary.wash(dark.background, 0.10f),
            knowlyIconTileContainer(dark, dark.primary),
        )
        assertNotEquals(dark.surfaceHover, knowlyIconTileContainer(dark, dark.primary))
        val light = KnowlyPalettes.Light
        assertEquals(light.primaryContainer, knowlyIconTileContainer(light, light.primary))
    }

    @Test fun bannerFillIsStatusWashNotDarkGreyBox() {
        val dark = KnowlyPalettes.Dark
        for (status in KnowlyStatus.entries) {
            val fill = knowlyBannerFill(dark, status)
            assertNotEquals("$status banner is a grey box", dark.surfaceHover, fill)
            if (status == KnowlyStatus.Neutral) {
                assertEquals(dark.background, fill)
            } else {
                val (accent, _) = dark.statusColors(status)
                assertEquals(accent.wash(dark.background, 0.10f), fill)
            }
        }
        // Light keeps the AA-tuned status containers.
        val light = KnowlyPalettes.Light
        for (status in KnowlyStatus.entries) {
            assertEquals(light.statusContainer(status).first, knowlyBannerFill(light, status))
        }
    }

    @Test fun spinnerTintedFromButtonInk() {
        val ink = Color.White
        val (ring, arc) = knowlySpinnerColors(KnowlyPalettes.Light, ink)
        assertEquals(ink, arc)
        assertEquals(ink.copy(alpha = 0.35f), ring)
    }
}
