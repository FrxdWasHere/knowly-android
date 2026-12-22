package io.github.frxdwashere.knowly

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyNavItem
import io.github.frxdwashere.knowly.core.designsystem.KnowlySidebar
import io.github.frxdwashere.knowly.core.designsystem.KnowlySidebarTags
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

/**
 * Shell navigation coverage beyond SidebarTest's component checks:
 * the five tab roots driven the way MainActivity's shell drives
 * them — width-default form (rail below 840dp, expanded sheet at
 * or above it), the user toggle overriding that default, the
 * below-breakpoint expansion floating as an overlay sheet over a
 * scrim (select / toggle / scrim tap / system Back all return to
 * the rail), destination highlight following navigation, and
 * Import as its own Manage-group item, never buried in More.
 *
 * KnowlyShell itself is private and needs a loaded library, so
 * this harness mirrors its sidebar wiring (item list, groups and
 * search keywords, override state, overlay scrim, BackHandler)
 * with a tagged placeholder destination; the pure decisions stay
 * unit-tested in ShellLogicTest. Assertions go through
 * KnowlySidebarTags / destination tags, not label text, so they
 * hold in EN and FIL alike (one test runs the FIL label set).
 * The real scrim is deliberately semantics-free
 * (clearAndSetSemantics, no tag), so the scrim test taps by
 * coordinates just past the sheet's edge, like a finger would.
 */
class ShellNavigationTest {

    @get:Rule
    val rule = createComposeRule()

    /** Label set mirroring the shipped tab/sidebar strings. */
    private data class Labels(
        val tabs: List<String>,
        val studyGroup: String,
        val manageGroup: String,
        val expand: String,
        val collapse: String,
        val navigation: String,
        val search: String,
        val clearSearch: String,
        val noResults: String,
    )

    private val english = Labels(
        tabs = listOf("Home", "Review", "Library", "Import", "More"),
        studyGroup = "Study",
        manageGroup = "Manage",
        expand = "Expand sidebar",
        collapse = "Collapse sidebar",
        navigation = "Navigation",
        search = "Search destinations",
        clearSearch = "Clear search",
        noResults = "No destinations match your search.",
    )

    private val filipino = Labels(
        tabs = listOf(
            "Panimula", "Balik-aral", "Aklatan", "Mag-import", "Higit pa",
        ),
        studyGroup = "Pag-aaral",
        manageGroup = "Pamamahala",
        expand = "Palawakin ang sidebar",
        collapse = "Paliitin ang sidebar",
        navigation = "Nabigasyon",
        search = "Maghanap ng destinasyon",
        clearSearch = "I-clear ang paghahanap",
        noResults = "Walang destinasyong tumutugma sa iyong paghahanap.",
    )

    // Item order/groups/keywords mirror MainActivity's navItems;
    // Import (index 3) heads the Manage group as its own root.
    private fun items(labels: Labels) = listOf(
        KnowlyNavItem(
            label = labels.tabs[0],
            icon = KnowlyIcons.Home,
            group = labels.studyGroup,
            keywords = "dashboard start today",
        ),
        KnowlyNavItem(
            label = labels.tabs[1],
            icon = KnowlyIcons.RotateCcw,
            group = labels.studyGroup,
            keywords = "due cards srs study",
        ),
        KnowlyNavItem(
            label = labels.tabs[2],
            icon = KnowlyIcons.Library,
            group = labels.studyGroup,
            keywords = "decks courses notebooks exams",
        ),
        KnowlyNavItem(
            label = labels.tabs[3],
            icon = KnowlyIcons.Download,
            group = labels.manageGroup,
            keywords = "upload json file export",
        ),
        KnowlyNavItem(
            label = labels.tabs[4],
            icon = KnowlyIcons.Ellipsis,
            group = labels.manageGroup,
            keywords = "settings account profile social",
        ),
    )

    private var backDispatcher: OnBackPressedDispatcher? = null

    /**
     * The shell's sidebar wiring at a fixed window [widthDp]:
     * override -1 follows the width, 0 forces the rail, 1 forces
     * expanded; expanded below 840dp overlays content with the
     * scrim, and selecting there collapses before navigating.
     * Tapping the current root is a no-op. Real navigations are
     * appended to [navigations].
     */
    @Composable
    private fun ShellHarness(
        widthDp: Int,
        labels: Labels,
        navigations: MutableList<Int>,
    ) {
        val owner = LocalOnBackPressedDispatcherOwner.current
        SideEffect { backDispatcher = owner?.onBackPressedDispatcher }
        var current by remember { mutableIntStateOf(0) }
        var override by remember { mutableIntStateOf(-1) }
        val expanded = override == 1 ||
            (override == -1 && widthDp >= 840)
        val overlay = expanded && widthDp < 840
        fun goToTab(index: Int) {
            if (current == index) return
            current = index
            navigations += index
        }
        // Back closes an overlay sidebar before it navigates.
        BackHandler(enabled = overlay) { override = 0 }
        Box(
            modifier = Modifier.width(widthDp.dp).fillMaxHeight(),
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (!overlay) {
                    KnowlySidebar(
                        items = items(labels),
                        selectedIndex = current,
                        onSelect = { goToTab(it) },
                        expanded = expanded,
                        onToggleExpanded = {
                            override = if (expanded) 0 else 1
                        },
                        brandLabel = "Knowly",
                        expandLabel = labels.expand,
                        collapseLabel = labels.collapse,
                        navigationLabel = labels.navigation,
                        searchLabel = labels.search,
                        clearSearchLabel = labels.clearSearch,
                        noResultsLabel = labels.noResults,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("shell_destination_$current"),
                )
            }
            if (overlay) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.40f))
                        .clickable(
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                            indication = null,
                            onClick = { override = 0 },
                        )
                        .clearAndSetSemantics {},
                )
                KnowlySidebar(
                    items = items(labels),
                    selectedIndex = current,
                    onSelect = {
                        override = 0
                        goToTab(it)
                    },
                    expanded = true,
                    onToggleExpanded = { override = 0 },
                    brandLabel = "Knowly",
                    expandLabel = labels.expand,
                    collapseLabel = labels.collapse,
                    navigationLabel = labels.navigation,
                    searchLabel = labels.search,
                    clearSearchLabel = labels.clearSearch,
                    noResultsLabel = labels.noResults,
                    overlay = true,
                    modifier = Modifier.align(Alignment.CenterStart),
                )
            }
        }
    }

    private fun setShell(
        widthDp: Int,
        labels: Labels = english,
        navigations: MutableList<Int> = mutableListOf(),
    ): MutableList<Int> {
        rule.setContent {
            KnowlyTheme {
                ShellHarness(widthDp, labels, navigations)
            }
        }
        rule.waitForIdle()
        return navigations
    }

    private fun clickTag(tag: String) {
        rule.onAllNodes(
            hasClickAction() and
                (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        ).onFirst().performClick()
        rule.waitForIdle()
    }

    /** Destination [index] on screen, highlighted, and only it. */
    private fun assertAtDestination(index: Int) {
        rule.onNodeWithTag("shell_destination_$index").assertExists()
        for (other in 0..4) {
            if (other == index) {
                rule.onNodeWithTag(KnowlySidebarTags.item(other))
                    .assertIsSelected()
            } else {
                rule.onNodeWithTag("shell_destination_$other")
                    .assertDoesNotExist()
                rule.onNodeWithTag(KnowlySidebarTags.item(other))
                    .assertIsNotSelected()
            }
        }
    }

    private fun assertSheetExpanded() {
        rule.onNodeWithTag(KnowlySidebarTags.SEARCH).assertExists()
        // Study group heads at item 0, Manage at Import (item 3).
        rule.onNodeWithTag(KnowlySidebarTags.group(0)).assertExists()
        rule.onNodeWithTag(KnowlySidebarTags.group(3)).assertExists()
    }

    private fun assertRail() {
        rule.onNodeWithTag(KnowlySidebarTags.SEARCH)
            .assertDoesNotExist()
        rule.onNodeWithTag(KnowlySidebarTags.group(0))
            .assertDoesNotExist()
        rule.onNodeWithTag(KnowlySidebarTags.group(3))
            .assertDoesNotExist()
        rule.onNodeWithTag(KnowlySidebarTags.TOGGLE).assertExists()
    }

    @Test
    fun wideWindow_defaultsToExpandedSheet_importOwnManageItem() {
        val navigations = setShell(widthDp = 900)
        // No toggle touched: the wide default is the sheet, with
        // search and both group headings, every destination shown.
        assertSheetExpanded()
        assertAtDestination(0)
        // Import is its own item heading Manage, not inside More:
        // tapping it navigates there and the inline sheet stays up.
        clickTag(KnowlySidebarTags.item(3))
        assertEquals(listOf(3), navigations)
        assertAtDestination(3)
        assertSheetExpanded()
    }

    @Test
    fun rail_navigateSeveralDestinationsAndBack_highlightFollows() {
        val navigations = setShell(widthDp = 400)
        assertRail()
        assertAtDestination(0)
        // Out through Library and More to Review, then back the
        // way we came; the highlight and destination move together
        // and the rail never expands on its own.
        for (index in listOf(2, 4, 1, 4, 2, 0)) {
            clickTag(KnowlySidebarTags.item(index))
            assertAtDestination(index)
            assertRail()
        }
        assertEquals(listOf(2, 4, 1, 4, 2, 0), navigations)
        // Re-tapping the current root is a no-op, not a reset.
        clickTag(KnowlySidebarTags.item(0))
        assertAtDestination(0)
        assertEquals(listOf(2, 4, 1, 4, 2, 0), navigations)
    }

    @Test
    fun expandRail_overlaySheet_searchFindsImport_selectCollapses() {
        val navigations = setShell(widthDp = 400)
        assertRail()
        clickTag(KnowlySidebarTags.TOGGLE)
        // Below the breakpoint the expansion is an overlay sheet.
        assertSheetExpanded()
        assertAtDestination(0)
        // Search matches keywords too: "upload" finds only Import,
        // keeping its real index (and Manage heading) while the
        // Study destinations filter out.
        rule.onNodeWithTag(KnowlySidebarTags.SEARCH).performClick()
        rule.onNodeWithTag(KnowlySidebarTags.SEARCH)
            .performTextInput("upload")
        rule.waitForIdle()
        rule.onNodeWithTag(KnowlySidebarTags.item(3)).assertExists()
        rule.onNodeWithTag(KnowlySidebarTags.group(3)).assertExists()
        rule.onNodeWithTag(KnowlySidebarTags.group(0))
            .assertDoesNotExist()
        for (other in listOf(0, 1, 2, 4)) {
            rule.onNodeWithTag(KnowlySidebarTags.item(other))
                .assertDoesNotExist()
        }
        rule.onNodeWithTag(KnowlySidebarTags.NO_RESULTS)
            .assertDoesNotExist()
        // Selecting from the overlay navigates and returns to rail.
        clickTag(KnowlySidebarTags.item(3))
        assertEquals(listOf(3), navigations)
        assertRail()
        assertAtDestination(3)
    }

    @Test
    fun expandedSheet_searchNoResults_clearRestoresDestinations() {
        val navigations = setShell(widthDp = 900)
        clickTag(KnowlySidebarTags.item(2))
        assertAtDestination(2)
        rule.onNodeWithTag(KnowlySidebarTags.SEARCH).performClick()
        rule.onNodeWithTag(KnowlySidebarTags.SEARCH)
            .performTextInput("zzzz")
        rule.waitForIdle()
        rule.onNodeWithTag(KnowlySidebarTags.NO_RESULTS).assertExists()
        for (index in 0..4) {
            rule.onNodeWithTag(KnowlySidebarTags.item(index))
                .assertDoesNotExist()
        }
        // Clearing brings every destination back, selection intact.
        clickTag(KnowlySidebarTags.SEARCH_CLEAR)
        rule.onNodeWithTag(KnowlySidebarTags.NO_RESULTS)
            .assertDoesNotExist()
        assertSheetExpanded()
        assertAtDestination(2)
        assertEquals(listOf(2), navigations)
    }

    @Test
    fun scrimTap_collapsesOverlay_withoutNavigating() {
        val navigations = setShell(widthDp = 400)
        clickTag(KnowlySidebarTags.item(2))
        assertAtDestination(2)
        clickTag(KnowlySidebarTags.TOGGLE)
        assertSheetExpanded()
        // Tap the scrim just past the sheet's end edge (the scrim
        // has no semantics node to click by tag, by design).
        val sheet = rule.onNodeWithTag(KnowlySidebarTags.ROOT)
            .fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput {
            click(
                Offset(
                    x = sheet.right + 48f,
                    y = (sheet.top + sheet.bottom) / 2f,
                ),
            )
        }
        rule.waitForIdle()
        assertRail()
        assertAtDestination(2)
        assertEquals(listOf(2), navigations)
    }

    @Test
    fun systemBack_collapsesOverlayBeforeNavigating_repeatable() {
        val navigations = setShell(widthDp = 400)
        assertNotNull(backDispatcher)
        clickTag(KnowlySidebarTags.TOGGLE)
        assertSheetExpanded()
        // Back dismisses the overlay; the destination stays put.
        rule.runOnIdle { backDispatcher?.onBackPressed() }
        rule.waitForIdle()
        assertRail()
        assertAtDestination(0)
        assertEquals(emptyList<Int>(), navigations)
        // And again: expanding after a Back-dismiss still overlays,
        // and selecting from it still navigates + collapses.
        clickTag(KnowlySidebarTags.TOGGLE)
        assertSheetExpanded()
        clickTag(KnowlySidebarTags.item(1))
        assertRail()
        assertAtDestination(1)
        assertEquals(listOf(1), navigations)
    }

    @Test
    fun wideWindow_toggleCollapsesToRailAndReexpands_selectionKept() {
        setShell(widthDp = 900)
        assertSheetExpanded()
        clickTag(KnowlySidebarTags.item(4))
        assertAtDestination(4)
        // The user's toggle beats the wide default both ways, and
        // collapsing never loses the current destination.
        clickTag(KnowlySidebarTags.TOGGLE)
        assertRail()
        assertAtDestination(4)
        clickTag(KnowlySidebarTags.TOGGLE)
        assertSheetExpanded()
        assertAtDestination(4)
    }

    @Test
    fun filipinoLabels_tagAssertionsHold_importStillOwnItem() {
        // Same flow as the EN sheet test, asserted purely by tag:
        // nothing here depends on the label language.
        val navigations = setShell(widthDp = 400, labels = filipino)
        assertRail()
        assertAtDestination(0)
        clickTag(KnowlySidebarTags.TOGGLE)
        assertSheetExpanded()
        clickTag(KnowlySidebarTags.item(3))
        assertEquals(listOf(3), navigations)
        assertRail()
        assertAtDestination(3)
    }
}
