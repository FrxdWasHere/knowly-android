package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.GenericFontFamily
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 4 H8 regression tests. These assert the actual schemes (not a token
 * against itself): every dark surface role equals the background, no M3
 * baseline grey/purple survives in either scheme, text pairs meet WCAG AA,
 * and typography/shapes are wired to Knowly tokens.
 */
class ThemeTest {

    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val c = value.toDouble()
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test fun darkEverySurfaceRoleEqualsBackground() {
        val scheme = KnowlyDarkColorScheme
        val background = scheme.background
        assertEquals(KnowlyColors.NightBackground, background)
        listOf(
            scheme.surface,
            scheme.surfaceVariant,
            scheme.surfaceBright,
            scheme.surfaceDim,
            scheme.surfaceContainerLowest,
            scheme.surfaceContainerLow,
            scheme.surfaceContainer,
            scheme.surfaceContainerHigh,
        ).forEach { role -> assertEquals(background, role) }
        // The one documented state exception: surface-hover, for
        // pressed/selected fills only, never a static box.
        assertEquals(KnowlyPalettes.Dark.surfaceHover, scheme.surfaceContainerHighest)
        assertEquals(Color.Transparent, scheme.surfaceTint)
    }

    @Test fun noMaterialBaselineGreyOrPurpleSurvives() {
        // M3 baseline values that leaked in Wave 3 (dark secondaryContainer
        // #4A4458, lavender-grey light containers, baseline error/outline).
        val baseline = setOf(
            Color(0xFF4A4458), Color(0xFFE6E0E9), Color(0xFFF3EDF7),
            Color(0xFFECE6F0), Color(0xFFE8DEF8), Color(0xFF6750A4),
            Color(0xFF625B71), Color(0xFF7D5260), Color(0xFFB3261E),
            Color(0xFF79747E), Color(0xFFCAC4D0), Color(0xFF938F99),
            Color(0xFF49454F), Color(0xFF322F35), Color(0xFF1D1B20),
            Color(0xFF141218), Color(0xFFFEF7FF), Color(0xFFF5EFF7),
        )
        fun roles(scheme: androidx.compose.material3.ColorScheme) = listOf(
            scheme.primary, scheme.onPrimary, scheme.primaryContainer,
            scheme.onPrimaryContainer, scheme.inversePrimary,
            scheme.secondary, scheme.onSecondary, scheme.secondaryContainer,
            scheme.onSecondaryContainer, scheme.tertiary, scheme.onTertiary,
            scheme.tertiaryContainer, scheme.onTertiaryContainer,
            scheme.background, scheme.onBackground, scheme.surface,
            scheme.onSurface, scheme.surfaceVariant, scheme.onSurfaceVariant,
            scheme.inverseSurface, scheme.inverseOnSurface, scheme.error,
            scheme.onError, scheme.errorContainer, scheme.onErrorContainer,
            scheme.outline, scheme.outlineVariant, scheme.scrim,
            scheme.surfaceBright, scheme.surfaceDim,
            scheme.surfaceContainerLowest, scheme.surfaceContainerLow,
            scheme.surfaceContainer, scheme.surfaceContainerHigh,
            scheme.surfaceContainerHighest, scheme.primaryFixed,
            scheme.primaryFixedDim, scheme.onPrimaryFixed,
            scheme.onPrimaryFixedVariant, scheme.secondaryFixed,
            scheme.secondaryFixedDim, scheme.onSecondaryFixed,
            scheme.onSecondaryFixedVariant, scheme.tertiaryFixed,
            scheme.tertiaryFixedDim, scheme.onTertiaryFixed,
            scheme.onTertiaryFixedVariant,
        )
        (roles(KnowlyLightColorScheme) + roles(KnowlyDarkColorScheme)).forEach { role ->
            assertTrue("baseline colour leaked: $role", role !in baseline)
        }
    }

    @Test fun lightContainersAreWarmPaperNotLavenderGrey() {
        val scheme = KnowlyLightColorScheme
        // Ladder collapsed to web steps: Low = surface (white sheet),
        // Container = background, High = surface-2, Highest = hover.
        assertEquals(scheme.surface, scheme.surfaceContainerLow)
        assertEquals(scheme.background, scheme.surfaceContainer)
        listOf(
            scheme.surfaceVariant, scheme.surfaceDim,
            scheme.surfaceContainer, scheme.surfaceContainerHigh,
            scheme.surfaceContainerHighest,
        ).forEach { role ->
            // Warm paper: red channel dominates blue (lavender-grey reverses it).
            assertTrue("not warm: $role", role.red > role.blue)
        }
        assertEquals(KnowlyColors.PaperBackground, scheme.background)
        assertEquals(KnowlyColors.PaperSurface, scheme.surface)
    }

    @Test fun textPairsMeetWcagAa() {
        val light = KnowlyLightColorScheme
        val dark = KnowlyDarkColorScheme
        val pairs = listOf(
            light.onBackground to light.background,
            light.onSurface to light.surface,
            light.onSurfaceVariant to light.background,
            light.onSurfaceVariant to light.surfaceVariant,
            light.onPrimary to light.primary,
            light.onPrimaryContainer to light.primaryContainer,
            light.onSecondaryContainer to light.secondaryContainer,
            light.onTertiaryContainer to light.tertiaryContainer,
            light.onErrorContainer to light.errorContainer,
            light.primary to light.background,
            light.secondary to light.surface,
            dark.onBackground to dark.background,
            dark.onSurface to dark.surface,
            dark.onSurfaceVariant to dark.background,
            dark.onPrimary to dark.primary,
            dark.onPrimaryContainer to dark.primaryContainer,
            dark.onSecondaryContainer to dark.secondaryContainer,
            dark.onTertiaryContainer to dark.tertiaryContainer,
            dark.onErrorContainer to dark.errorContainer,
            dark.primary to dark.background,
            dark.secondary to dark.background,
            dark.error to dark.background,
            KnowlyColors.PaperSheetForeground to KnowlyColors.PaperSheet,
        )
        pairs.forEach { (foreground, background) ->
            val ratio = contrast(foreground, background)
            assertTrue("contrast $ratio < 4.5 for $foreground on $background", ratio >= 4.5)
        }
    }

    @Test fun selectedPillAndProgressTrackAreVisibleInDark() {
        // State fills (primaryContainer = surface-hover) and the
        // progress track (outlineVariant) must differ from the dark
        // background; the nav active pill itself is solid primary.
        assertNotEquals(KnowlyDarkColorScheme.background, KnowlyDarkColorScheme.primaryContainer)
        assertNotEquals(KnowlyDarkColorScheme.background, KnowlyDarkColorScheme.outlineVariant)
        assertTrue(
            contrast(KnowlyDarkColorScheme.outlineVariant, KnowlyDarkColorScheme.background) > 1.5,
        )
    }

    @Test fun typographyUsesNamedKnowlyFamilies() {
        val display = KnowlyTypography.headlineMedium.fontFamily
        val body = KnowlyTypography.bodyLarge.fontFamily
        // Bundled OFL families (res/font), not generic platform fallbacks.
        assertEquals(KnowlyFontFamilies.Display, display)
        assertEquals(KnowlyFontFamilies.Body, body)
        assertTrue(display !is GenericFontFamily)
        assertTrue(body !is GenericFontFamily)
        assertEquals(KnowlyFontFamilies.Mono, KnowlyMonoTextStyle.fontFamily)
        // Every style in the scale carries a Knowly family, none is default.
        listOf(
            KnowlyTypography.displayLarge, KnowlyTypography.displayMedium,
            KnowlyTypography.displaySmall, KnowlyTypography.headlineLarge,
            KnowlyTypography.headlineMedium, KnowlyTypography.headlineSmall,
            KnowlyTypography.titleLarge, KnowlyTypography.titleMedium,
            KnowlyTypography.titleSmall, KnowlyTypography.bodyLarge,
            KnowlyTypography.bodyMedium, KnowlyTypography.bodySmall,
            KnowlyTypography.labelLarge, KnowlyTypography.labelMedium,
            KnowlyTypography.labelSmall,
        ).forEach { style ->
            assertTrue(
                style.fontFamily == KnowlyFontFamilies.Display ||
                    style.fontFamily == KnowlyFontFamilies.Body,
            )
        }
    }

    @Test fun selectionChromeUsesPaletteTokenNotMaterialDefault() {
        // Web ::selection is primary at 35% (the selection token);
        // M3's stock default is primary at 40% with no token behind
        // it. Handles are the mode's coral in every palette, paper
        // included, so a sheet in dark chrome selects light.
        listOf(
            KnowlyPalettes.Light,
            KnowlyPalettes.Dark,
            KnowlyPalettes.Paper,
        ).forEach { palette ->
            val colors = knowlyTextSelectionColors(palette)
            assertEquals(palette.primary, colors.handleColor)
            assertEquals(palette.selection, colors.backgroundColor)
            assertEquals(0.35f, colors.backgroundColor.alpha, 0.001f)
            assertNotEquals(
                palette.primary.copy(alpha = 0.4f),
                colors.backgroundColor,
            )
        }
        assertEquals(
            Color(0xFFC1282E),
            knowlyTextSelectionColors(KnowlyPalettes.Paper).handleColor,
        )
    }

    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    @Test fun overscrollGlowIsCoralAndPotatoDropsIt() {
        // Platform default glow is black: a grey smear on paper,
        // invisible in dark. Coral in both modes (paper = light
        // coral); Potato removes the effect, not just the tint.
        assertEquals(
            KnowlyPalettes.Light.primary,
            knowlyOverscrollConfiguration(KnowlyPalettes.Light, false)
                ?.glowColor,
        )
        assertEquals(
            KnowlyPalettes.Dark.primary,
            knowlyOverscrollConfiguration(KnowlyPalettes.Dark, false)
                ?.glowColor,
        )
        assertEquals(
            Color(0xFFC1282E),
            knowlyOverscrollConfiguration(KnowlyPalettes.Paper, false)
                ?.glowColor,
        )
        assertNull(
            knowlyOverscrollConfiguration(KnowlyPalettes.Light, true),
        )
        assertNull(
            knowlyOverscrollConfiguration(KnowlyPalettes.Dark, true),
        )
    }

    @Test fun shapesKeepBoundEditionCardRadius() {
        // 18dp card radius is a ruling; medium shape carries it.
        assertEquals(RoundedCornerShape(18.dp), KnowlyShapes.medium)
    }
}
