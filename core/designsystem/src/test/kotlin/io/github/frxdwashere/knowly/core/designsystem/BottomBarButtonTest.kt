package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bottom-bar tags/geometry and button hard-shadow rules: stable QA
 * tags per item index, bar height clears the 48dp minimum target,
 * solid/sheet buttons carry the ink offset, Potato reduces it, and
 * reserved layout space never depends on state or theme.
 */
class BottomBarButtonTest {

    @Test fun bottomBarTagsAreStablePerIndex() {
        assertEquals("knowly_bottom_bar", KnowlyBottomBarTags.ROOT)
        assertEquals("bottom_bar_item_0", KnowlyBottomBarTags.item(0))
        assertEquals("bottom_bar_item_3", KnowlyBottomBarTags.item(3))
    }

    @Test fun bottomBarHeightClearsMinTarget() {
        assertTrue(KnowlyBottomBarHeight >= 48.dp)
        assertTrue(KnowlyMinTarget >= 48.dp)
    }

    @Test fun navItemDefaultsHaveNoBadge() {
        val item = KnowlyNavItem("Import", KnowlyIcons.Download)
        assertEquals(0, item.badgeCount)
        assertEquals(null, item.badgeContentDescription)
    }

    @Test fun solidButtonsCarryFullInkOffset() {
        for (variant in listOf(
            KnowlyButtonVariant.Primary,
            KnowlyButtonVariant.Destructive,
        )) {
            val shadow = knowlyButtonShadow(variant, isDark = false, potato = false)
            assertEquals(3.dp, shadow.rest)
            assertEquals(1.dp, shadow.pressed)
            assertEquals(2.dp, shadow.travel)
        }
    }

    @Test fun sheetButtonsCarryQuieterOffsetQuietButtonsNone() {
        for (variant in listOf(
            KnowlyButtonVariant.Outline,
            KnowlyButtonVariant.Secondary,
        )) {
            val shadow = knowlyButtonShadow(variant, isDark = false, potato = false)
            assertEquals(2.dp, shadow.rest)
            assertEquals(1.dp, shadow.pressed)
            assertEquals(1.dp, shadow.travel)
        }
        for (variant in listOf(
            KnowlyButtonVariant.Ghost,
            KnowlyButtonVariant.Link,
        )) {
            val shadow = knowlyButtonShadow(variant, isDark = false, potato = false)
            assertEquals(0.dp, shadow.rest)
            assertEquals(0.dp, shadow.travel)
        }
    }

    @Test fun potatoReducesOffsetInsteadOfRemovingIt() {
        for (variant in KnowlyButtonVariant.entries) {
            val full = knowlyButtonShadow(variant, isDark = false, potato = false)
            val potato = knowlyButtonShadow(variant, isDark = false, potato = true)
            if (full.rest > 0.dp) {
                assertEquals("$variant potato rest", 1.dp, potato.rest)
                assertEquals("$variant potato pressed", 0.dp, potato.pressed)
                assertTrue(potato.rest < full.rest)
            } else {
                assertEquals(0.dp, potato.rest)
            }
        }
    }

    @Test fun darkModeDrawsNoInkOffset() {
        for (variant in KnowlyButtonVariant.entries) {
            val shadow = knowlyButtonShadow(variant, isDark = true, potato = false)
            assertEquals("$variant dark rest", 0.dp, shadow.rest)
            assertEquals("$variant dark travel", 0.dp, shadow.travel)
        }
    }

    @Test fun reservedSpaceDependsOnVariantOnly() {
        // Geometry is stable across disable/load/Potato/theme flips:
        // reserve is the light-mode rest offset for shadowed variants.
        for (variant in KnowlyButtonVariant.entries) {
            assertEquals(
                "$variant reserve",
                knowlyButtonShadow(variant, isDark = false, potato = false).rest,
                knowlyButtonShadowReserve(variant),
            )
        }
    }

    @Test fun buttonRippleIsCoralOnQuietVariantsInkOnSolid() {
        for (palette in listOf(KnowlyPalettes.Light, KnowlyPalettes.Dark)) {
            // Quiet/sheet variants ripple coral, never the stock M3
            // content-colour ink-grey.
            for (variant in listOf(
                KnowlyButtonVariant.Outline,
                KnowlyButtonVariant.Secondary,
                KnowlyButtonVariant.Ghost,
                KnowlyButtonVariant.Link,
            )) {
                assertEquals(palette.primary, knowlyButtonRipple(palette, variant))
                assertNotEquals(palette.foreground, knowlyButtonRipple(palette, variant))
            }
            assertEquals(
                palette.onPrimary,
                knowlyButtonRipple(palette, KnowlyButtonVariant.Primary),
            )
            assertEquals(
                palette.onDestructive,
                knowlyButtonRipple(palette, KnowlyButtonVariant.Destructive),
            )
        }
    }

    @Test fun buttonHoverDeepensSolidAndStepsQuiet() {
        val light = KnowlyPalettes.Light
        assertEquals(
            light.primaryHover,
            knowlyButtonHoverContainer(light, KnowlyButtonVariant.Primary),
        )
        assertEquals(
            light.destructiveHover,
            knowlyButtonHoverContainer(light, KnowlyButtonVariant.Destructive),
        )
        assertEquals(
            light.surfaceHover,
            knowlyButtonHoverContainer(light, KnowlyButtonVariant.Outline),
        )
        assertEquals(
            androidx.compose.ui.graphics.Color.Transparent,
            knowlyButtonHoverContainer(light, KnowlyButtonVariant.Link),
        )
    }
}
