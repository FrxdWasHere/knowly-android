package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bound Edition token tests (UI parity audit §12.1): exact web values,
 * success/warning/block/deck tokens present, AA pairs, wash math,
 * Potato/reduced-motion policy, elevation ladder, icon set sanity.
 */
class TokensTest {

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
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    @Test fun lightPaletteMatchesWebExactly() {
        val p = KnowlyPalettes.Light
        assertEquals(Color(0xFFFCF9F3), p.background)
        assertEquals(Color(0xFF1B1610), p.foreground)
        assertEquals(Color(0xFFFFFFFF), p.surface)
        assertEquals(Color(0xFFF2EDE2), p.surface2)
        assertEquals(Color(0xFFDFD8CB), p.surfaceHover)
        assertEquals(Color(0xFFC1282E), p.primary)
        assertEquals(Color(0xFF94151D), p.primaryHover)
        assertEquals(Color(0xFFFE6F6B), p.primaryGlow)
        assertEquals(Color(0xFF8A4ADA), p.accent)
        assertEquals(Color(0xFFC0272D), p.destructive)
        assertEquals(Color(0xFF90121B), p.destructiveHover)
        assertEquals(Color(0xFF007750), p.success)
        assertEquals(Color(0xFF9A6500), p.warning)
        assertEquals(Color(0xFF5A5249), p.mutedForeground)
        assertEquals(Color(0xFFDDD9CF), p.border)
        assertEquals(Color(0xFF8D8579), p.input)
        assertEquals(p.primary, p.ring)
    }

    @Test fun darkPaletteMatchesWebExactly() {
        val p = KnowlyPalettes.Dark
        assertEquals(Color(0xFF151310), p.background)
        assertEquals(p.background, p.surface)
        assertEquals(p.background, p.surface2)
        assertEquals(Color(0xFF2D2A25), p.surfaceHover)
        assertEquals(Color(0xFFE7E4DE), p.foreground)
        assertEquals(Color(0xFFA8A49E), p.mutedForeground)
        assertEquals(Color(0xFFD8796F), p.primary)
        assertEquals(Color(0xFF161310), p.onPrimary)
        assertEquals(Color(0xFFE88F84), p.primaryHover)
        assertEquals(Color(0xFF9E80D1), p.accent)
        assertEquals(Color(0xFF161310), p.onAccent)
        assertEquals(Color(0xFFDF6862), p.destructive)
        assertEquals(Color(0xFF020201), p.onDestructive)
        assertEquals(Color(0xFF49B689), p.success)
        assertEquals(Color(0xFFE4B572), p.warning)
        assertEquals(Color(0xFF433F3A), p.border)
        assertEquals(Color(0xFF78746D), p.input)
    }

    @Test fun blockAndDeckColorsFixedAcrossModes() {
        val blocks = listOf(
            Color(0xFFFF6B6B), Color(0xFFFFE66D), Color(0xFFA855F7),
            Color(0xFF35D399), Color(0xFF60A5FA), Color(0xFFEC4899),
        )
        assertEquals(blocks, KnowlyPalettes.Light.blockColors)
        assertEquals(blocks, KnowlyPalettes.Dark.blockColors)
        // Black ink only on blocks, AA in both modes.
        blocks.forEach { block ->
            assertTrue(contrast(Color.Black, block) >= 4.5)
        }
        assertEquals(6, KnowlyPalettes.Light.deckColors.size)
        assertEquals(6, KnowlyPalettes.Dark.deckColors.size)
        assertEquals(Color(0xFFC1282E), KnowlyPalettes.Light.deckColors[0])
        assertEquals(Color(0xFF9A6500), KnowlyPalettes.Light.deckColors[5])
        assertEquals(Color(0xFFD8796F), KnowlyPalettes.Dark.deckColors[0])
        assertEquals(Color(0xFFE4B572), KnowlyPalettes.Dark.deckColors[5])
        // deckColor wraps and tolerates negatives.
        assertEquals(
            KnowlyPalettes.Light.deckColors[0],
            KnowlyPalettes.Light.deckColor(6),
        )
        assertEquals(
            KnowlyPalettes.Light.deckColors[5],
            KnowlyPalettes.Light.deckColor(-1),
        )
    }

    @Test fun statusPairsMeetWcagAa() {
        // Paper included: papers always render light, so its pairs are
        // user-facing in both modes (its input boundary previously
        // measured 2.54:1, under the 3:1 non-text floor).
        listOf(
            KnowlyPalettes.Light,
            KnowlyPalettes.Dark,
            KnowlyPalettes.Paper,
        ).forEach { p ->
            listOf(
                p.onPrimary to p.primary,
                p.onAccent to p.accent,
                p.onDestructive to p.destructive,
                p.onSuccess to p.success,
                p.onWarning to p.warning,
                p.success to p.background,
                p.warning to p.background,
                p.destructive to p.background,
                p.onPrimaryContainer to p.primaryContainer,
                p.onAccentContainer to p.accentContainer,
                p.onDestructiveContainer to p.destructiveContainer,
                p.onSuccessContainer to p.successContainer,
                p.onWarningContainer to p.warningContainer,
                p.foreground to p.background,
                p.mutedForeground to p.background,
                p.mutedForeground to p.surface2,
                p.mutedForeground to p.surfaceHover,
                p.primary to p.background,
                p.accent to p.background,
            ).forEach { (fg, bg) ->
                val ratio = contrast(fg, bg)
                assertTrue("contrast $ratio < 4.5 for $fg on $bg", ratio >= 4.5)
            }
            // Field boundary and focus ring are UI components: 3:1.
            assertTrue(contrast(p.input, p.surface) >= 3.0)
            assertTrue(contrast(p.ring, p.background) >= 3.0)
            assertTrue(contrast(p.ring, p.surface) >= 3.0)
        }
    }

    @Test fun containersAreWashesOrStateNotTonalBoxes() {
        val light = KnowlyPalettes.Light
        // 10% wash on white, precomputed.
        assertEquals(Color(0xFFF9EAEA), light.primary.wash(Color.White, 0.10f))
        assertEquals(light.primaryContainer, light.primary.wash(Color.White, 0.10f))
        val dark = KnowlyPalettes.Dark
        assertEquals(dark.surfaceHover, dark.primaryContainer)
        assertEquals(dark.surfaceHover, dark.accentContainer)
        assertEquals(dark.surfaceHover, dark.destructiveContainer)
        assertNotEquals(dark.background, dark.surfaceHover)
    }

    @Test fun paperPaletteIsAlwaysLightWithPaperStatus() {
        val paper = KnowlyPalettes.Paper
        assertEquals(Color(0xFFFFFFFF), paper.surface)
        assertEquals(Color(0xFF1F2937), paper.foreground)
        assertEquals(Color(0xFF5B6472), paper.mutedForeground)
        assertEquals(Color(0xFF9CA3AF), paper.border)
        assertEquals(Color(0xFF127A4A), paper.success)
        assertEquals(Color(0xFFA05E0A), paper.warning)
        assertEquals(Color(0xFFB3261E), paper.destructive)
        assertTrue(contrast(paper.foreground, paper.surface) >= 4.5)
    }

    @Test fun schemeRolesMapToTokensNoInventions() {
        val light = KnowlyLightColorScheme
        val dark = KnowlyDarkColorScheme
        assertEquals(KnowlyPalettes.Light.primary, light.primary)
        assertEquals(KnowlyPalettes.Light.accent, light.secondary)
        // Tertiary is foreground, not the retired teal.
        assertEquals(KnowlyPalettes.Light.foreground, light.tertiary)
        assertEquals(KnowlyPalettes.Dark.foreground, dark.tertiary)
        assertEquals(KnowlyPalettes.Light.destructive, light.error)
        assertEquals(KnowlyPalettes.Dark.destructive, dark.error)
        assertEquals(KnowlyPalettes.Dark.onDestructive, dark.onError)
        assertEquals(KnowlyPalettes.Light.input, light.outline)
        assertEquals(KnowlyPalettes.Light.border, light.outlineVariant)
        assertEquals(KnowlyPalettes.Dark.border, dark.outlineVariant)
        assertEquals(KnowlyPalettes.Light.surfaceHover, light.surfaceContainerHighest)
        assertEquals(KnowlyPalettes.Dark.surfaceHover, dark.surfaceContainerHighest)
        assertEquals(Color.Transparent, light.surfaceTint)
        assertEquals(Color.Transparent, dark.surfaceTint)
        // Scrim is translucent, never solid ink.
        assertTrue(light.scrim.alpha in 0.39f..0.41f)
        assertTrue(dark.scrim.alpha in 0.54f..0.56f)
    }

    @Test fun spacingShapeElevationTokens() {
        // Spacious redesign (Fred 2026-12-23): 20/24/32 gutters,
        // 20dp card padding, 32dp section gaps.
        assertEquals(20.dp, KnowlySpacing.GutterCompact)
        assertEquals(24.dp, KnowlySpacing.GutterMedium)
        assertEquals(32.dp, KnowlySpacing.GutterExpanded)
        assertEquals(20.dp, KnowlySpacing.gutterForWidth(390.dp))
        assertEquals(24.dp, KnowlySpacing.gutterForWidth(700.dp))
        assertEquals(32.dp, KnowlySpacing.gutterForWidth(1000.dp))
        assertEquals(20.dp, KnowlySpacing.CardPadding)
        assertEquals(24.dp, KnowlySpacing.CardPaddingRoomy)
        assertEquals(32.dp, KnowlySpacing.SectionGap)
        // Radius scale is monotonic (web #99 radius derivation).
        assertTrue(KnowlyRadius.Sm < KnowlyRadius.Md)
        assertTrue(KnowlyRadius.Md < KnowlyRadius.Lg)
        assertTrue(KnowlyRadius.Lg < KnowlyRadius.Card)
        assertTrue(KnowlyRadius.Card < KnowlyRadius.Xl)
        assertTrue(KnowlyRadius.Xl < KnowlyRadius.Sheet)
        assertEquals(18.dp, KnowlyRadius.Card)
        assertEquals(18.dp, KnowlyRadius.Dialog)
        assertEquals(28.dp, KnowlyRadius.Sheet)
        assertEquals(10.dp, KnowlyRadius.Field)
        assertEquals(14.dp, KnowlyRadius.IconTile)
        assertEquals(48.dp, KnowlyControlSize.Small.height)
        assertEquals(52.dp, KnowlyControlSize.Default.height)
        assertEquals(56.dp, KnowlyControlSize.Large.height)
    }

    @Test fun potatoAndReducedMotionPolicy() {
        val normal = KnowlyMotionPolicy()
        assertEquals(200, normal.duration(KnowlyMotion.STANDARD_MS))
        assertTrue(normal.spinnerAnimates)
        assertTrue(normal.skeletonAnimates)
        assertTrue(normal.dotGridVisible)
        assertEquals(0.98f, normal.pressScale)
        assertEquals(2.dp, normal.elevation(KnowlyElevation.Sheet, dark = false))
        // Dark sheet/lift flat, float/overlay retained.
        assertEquals(0.dp, normal.elevation(KnowlyElevation.Sheet, dark = true))
        assertEquals(12.dp, normal.elevation(KnowlyElevation.Float, dark = true))
        assertEquals(24.dp, normal.elevation(KnowlyElevation.Overlay, dark = true))

        val potato = KnowlyMotionPolicy(potato = true)
        assertEquals(0, potato.duration(KnowlyMotion.ENTRANCE_MS))
        assertTrue("spinner still spins in Potato", potato.spinnerAnimates)
        assertTrue(!potato.skeletonAnimates)
        assertTrue(!potato.dotGridVisible)
        assertEquals(1f, potato.pressScale)
        assertEquals(0.dp, potato.elevation(KnowlyElevation.Overlay, dark = false))

        val reduced = KnowlyMotionPolicy(reducedMotion = true)
        assertEquals(0, reduced.duration(KnowlyMotion.FAST_MS))
        assertTrue("reduced-motion stills the spinner", !reduced.spinnerAnimates)

        val both = KnowlyMotionPolicy(potato = true, reducedMotion = true)
        assertTrue(!both.spinnerAnimates)

        // Animation speed divides durations (web --speed).
        assertEquals(100, KnowlyMotionPolicy(speed = 2f).duration(200))
        assertEquals(400, KnowlyMotionPolicy(speed = 0.5f).duration(200))
    }

    @Test fun typographyHierarchy() {
        // Web 6.0 PageHeader: 28px phone, 32px from sm up (PR #99).
        assertEquals(32f, KnowlyTextStyles.PageTitle.fontSize.value)
        assertEquals(28f, KnowlyTextStyles.PageTitleCompact.fontSize.value)
        assertEquals(24f, KnowlyTextStyles.Description.lineHeight.value)
        assertEquals(22f, KnowlyTextStyles.SectionTitle.fontSize.value)
        assertEquals(18f, KnowlyTextStyles.CardTitle.fontSize.value)
        assertEquals(KnowlyFontFamilies.Display, KnowlyTextStyles.CardTitle.fontFamily)
        assertEquals(KnowlyFontFamilies.Mono, KnowlyTextStyles.Eyebrow.fontFamily)
        assertEquals(12f, KnowlyTextStyles.Eyebrow.fontSize.value)
        assertEquals(28f, KnowlyTextStyles.KpiValue.fontSize.value)
        assertEquals("tnum", KnowlyTextStyles.KpiValue.fontFeatureSettings)
        assertEquals("tnum", KnowlyTextStyles.MonoCount.fontFeatureSettings)
        assertEquals(15f, KnowlyTypography.bodyLarge.fontSize.value)
        assertEquals(25f, KnowlyTypography.bodyLarge.lineHeight.value)
    }

    @Test fun lucideIconsAreRealVectors() {
        val icons = listOf(
            KnowlyIcons.Home, KnowlyIcons.RotateCcw, KnowlyIcons.Library,
            KnowlyIcons.Ellipsis, KnowlyIcons.Check, KnowlyIcons.X,
            KnowlyIcons.ChevronRight, KnowlyIcons.Star, KnowlyIcons.Flame,
            KnowlyIcons.Zap, KnowlyIcons.Search, KnowlyIcons.Settings,
            KnowlyIcons.Trophy, KnowlyIcons.Brain, KnowlyIcons.CircleCheck,
            KnowlyIcons.CircleX, KnowlyIcons.TriangleAlert,
        )
        icons.forEach { icon ->
            assertEquals(24f, icon.viewportWidth)
            assertEquals(24f, icon.viewportHeight)
            assertTrue(icon.name.startsWith("lucide-"))
        }
    }
}
