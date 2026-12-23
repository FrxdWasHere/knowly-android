package io.github.frxdwashere.knowly.core.designsystem

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sidebar sheet search/grouping and button hard-shadow rules:
 * filtering keeps original indices, groups keep first-seen order,
 * solid/sheet buttons carry the ink offset, Potato reduces it, and
 * reserved layout space never depends on state or theme.
 */
class SidebarButtonTest {

    private val items = listOf(
        KnowlyNavItem(
            "Home", KnowlyIcons.Home,
            group = "Study", keywords = "dashboard today",
        ),
        KnowlyNavItem(
            "Review", KnowlyIcons.RotateCcw,
            group = "Study", keywords = "due cards",
        ),
        KnowlyNavItem(
            "Library", KnowlyIcons.Library,
            group = "Study", keywords = "decks courses",
        ),
        KnowlyNavItem(
            "Import", KnowlyIcons.Download,
            group = "Manage", keywords = "upload json",
        ),
        KnowlyNavItem(
            "More", KnowlyIcons.Ellipsis,
            group = "Manage", keywords = "settings account",
        ),
    )

    @Test fun blankSearchShowsEverythingInOrder() {
        assertEquals(listOf(0, 1, 2, 3, 4), knowlyNavVisibleIndices(items, ""))
        assertEquals(
            listOf(0, 1, 2, 3, 4),
            knowlyNavVisibleIndices(items, "   "),
        )
    }

    @Test fun searchMatchesLabelGroupAndKeywordsCaseInsensitively() {
        assertEquals(listOf(3), knowlyNavVisibleIndices(items, "import"))
        assertEquals(listOf(3), knowlyNavVisibleIndices(items, "JSON"))
        assertEquals(listOf(2), knowlyNavVisibleIndices(items, "decks"))
        // Group name matches every member of the group.
        assertEquals(
            listOf(0, 1, 2),
            knowlyNavVisibleIndices(items, "study"),
        )
        assertEquals(listOf(3, 4), knowlyNavVisibleIndices(items, "manage"))
    }

    @Test fun searchRequiresEveryToken() {
        assertEquals(
            listOf(1),
            knowlyNavVisibleIndices(items, "study due"),
        )
        assertEquals(
            emptyList<Int>(),
            knowlyNavVisibleIndices(items, "study json"),
        )
        assertEquals(
            emptyList<Int>(),
            knowlyNavVisibleIndices(items, "nonexistent"),
        )
    }

    @Test fun groupsKeepFirstSeenOrderAndDropFilteredOut() {
        assertEquals(
            listOf("Study" to listOf(0, 1, 2), "Manage" to listOf(3, 4)),
            knowlyNavGroups(items, listOf(0, 1, 2, 3, 4)),
        )
        // Search hit in one group only: the other heading is gone.
        assertEquals(
            listOf("Manage" to listOf(3)),
            knowlyNavGroups(items, knowlyNavVisibleIndices(items, "json")),
        )
        assertEquals(
            emptyList<Pair<String?, List<Int>>>(),
            knowlyNavGroups(items, emptyList()),
        )
    }

    @Test fun ungroupedItemsBucketTogether() {
        val mixed = listOf(
            KnowlyNavItem("A", KnowlyIcons.Home),
            KnowlyNavItem("B", KnowlyIcons.Home, group = "G"),
            KnowlyNavItem("C", KnowlyIcons.Home),
        )
        assertEquals(
            listOf(null to listOf(0, 2), "G" to listOf(1)),
            knowlyNavGroups(mixed, listOf(0, 1, 2)),
        )
    }

    @Test fun sidebarWidthsAndMinTarget() {
        assertEquals(72.dp, KnowlySidebarWidths.Rail)
        assertEquals(248.dp, KnowlySidebarWidths.Expanded)
        assertTrue(KnowlyMinTarget >= 48.dp)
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
