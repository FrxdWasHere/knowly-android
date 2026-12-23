package io.github.frxdwashere.knowly

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.SemanticsNodeInteraction
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBottomBar
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBottomBarTags
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyNavItem
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Shell navigation coverage beyond BottomBarTest's component
 * checks: the five tab roots driven the way MainActivity's shell
 * drives them — the bottom bar visible on every root (Import
 * included, as its own item, never buried in More), hidden on
 * pushed destinations and on the login/onboarding entry pages,
 * destination highlight following navigation, and re-tapping the
 * current root staying a no-op.
 *
 * KnowlyShell itself is private and needs a loaded library, so
 * this harness mirrors its bottom-bar wiring (item list, the
 * navVisible gate: tab root + dashboard entry, goToTab's no-op)
 * with tagged placeholder destinations; the pure decisions
 * (bottomBarVisible / entryDestination / tabTapIsNoOp) stay
 * unit-tested in ShellLogicTest. Assertions go through
 * KnowlyBottomBarTags / destination tags, not label text, so
 * they hold in EN and FIL alike (one test runs the FIL set).
 */
class ShellNavigationTest {

    @get:Rule
    val rule = createComposeRule()

    /**
     * Guarded click: fail fast (5s) on a missing node instead of
     * burning minutes in scroll/touch, and fire the semantics
     * OnClick action (walking to parents for merged rows) when the
     * node is not fully visible, where touch injection can land on
     * a dialog scrim / neighbouring row without throwing (notebook
     * dialog fix 69c8072). Raw performClick outside this helper is
     * not used in androidTest.
     */
    private fun clickNode(node: SemanticsNodeInteraction) {
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val rootBounds = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        // Root bounds are not the viewport: a node clipped by its
        // scrollable ancestor (centre under a fixed page header /
        // bottom bar after scrolling) still sits inside the root,
        // so centre touch lands on the header and silently misses
        // (deck-detail favourite chip after the Index Edition
        // height shift). Centre outside any scrollable ancestor's
        // viewport -> semantics click instead.
        val clippedByScrollable = runCatching {
            val targetBounds = bounds ?: return@runCatching false
            val target = node.fetchSemanticsNode()
            val scrollables = rule
                .onAllNodes(androidx.compose.ui.test.hasScrollAction())
                .fetchSemanticsNodes()
                .associateBy { it.id }
            var ancestor = target.parent
            var clipped = false
            var hops = 0
            while (ancestor != null && !clipped && hops < 64) {
                hops++
                val viewport = scrollables[ancestor.id]?.boundsInRoot
                if (viewport != null) {
                    val centreX = (targetBounds.left + targetBounds.right) / 2f
                    val centreY = (targetBounds.top + targetBounds.bottom) / 2f
                    clipped = centreX < viewport.left - 1f ||
                        centreX > viewport.right + 1f ||
                        centreY < viewport.top - 1f ||
                        centreY > viewport.bottom + 1f
                }
                ancestor = ancestor.parent
            }
            clipped
        }.getOrDefault(false)
        val notFullyVisible = clippedByScrollable ||
            (bounds != null && rootBounds != null &&
            (bounds.left < rootBounds.left - 1f ||
                bounds.right > rootBounds.right + 1f ||
                bounds.top < rootBounds.top - 1f ||
                bounds.bottom > rootBounds.bottom + 1f))
        try {
            if (notFullyVisible) {
                throw AssertionError("not fully visible: $bounds")
            }
            node.performClick()
        } catch (e: AssertionError) {
            var current: SemanticsNodeInteraction? = node
            var fired = false
            // Cap the ancestor walk: onParent() never throws and
            // never returns null -- past the root it yields an empty
            // selector forever, so an uncapped walk spins infinitely
            // when no ancestor has OnClick (notebooks slider hang,
            // CI 51288345263). Stop at 32 hops or when the selector
            // no longer resolves to a node.
            var hops = 0
            while (current != null && !fired && hops < 32) {
                hops++
                if (runCatching { current!!.fetchSemanticsNode() }
                        .isFailure
                ) break
                fired = runCatching {
                    current!!.performSemanticsAction(
                        androidx.compose.ui.semantics.SemanticsActions.OnClick,
                    )
                }.isSuccess
                current = if (fired) {
                    null
                } else {
                    runCatching { current!!.onParent() }.getOrNull()
                }
            }
            if (!fired) throw e
        }
        rule.waitForIdle()
    }

    /** Label set mirroring the shipped tab/bottom-bar strings. */
    private data class Labels(
        val tabs: List<String>,
        val navigation: String,
    )

    private val english = Labels(
        tabs = listOf("Home", "Review", "Library", "Import", "More"),
        navigation = "Navigation",
    )

    private val filipino = Labels(
        tabs = listOf(
            "Panimula", "Balik-aral", "Aklatan", "Mag-import",
            "Higit pa",
        ),
        navigation = "Nabigasyon",
    )

    // Item order mirrors MainActivity's navItems; Import (index 3)
    // is its own root, between Library and More.
    private fun items(labels: Labels) = listOf(
        KnowlyNavItem(
            label = labels.tabs[0],
            icon = KnowlyIcons.Home,
        ),
        KnowlyNavItem(
            label = labels.tabs[1],
            icon = KnowlyIcons.RotateCcw,
        ),
        KnowlyNavItem(
            label = labels.tabs[2],
            icon = KnowlyIcons.Library,
        ),
        KnowlyNavItem(
            label = labels.tabs[3],
            icon = KnowlyIcons.Download,
        ),
        KnowlyNavItem(
            label = labels.tabs[4],
            icon = KnowlyIcons.Ellipsis,
        ),
    )

    /** Entry pages own the window; only DASHBOARD shows the bar. */
    private enum class Entry { LOGIN, ONBOARDING, DASHBOARD }

    /**
     * Shell state the test flips directly, the way navigation and
     * the entry flow flip it in the real shell: [current] is the
     * owning tab root, [pushed] a destination above that root.
     */
    private class ShellState(
        entry: Entry = Entry.DASHBOARD,
        current: Int = 0,
    ) {
        var entry by mutableStateOf(entry)
        var current by mutableIntStateOf(current)
        var pushed by mutableStateOf(false)
    }

    private var backDispatcher: OnBackPressedDispatcher? = null

    /**
     * The shell's bottom-bar wiring: destination above, bar below
     * it exactly when on a tab root of the dashboard (never on a
     * pushed destination, login, or onboarding). Tapping the
     * current root is a no-op; real navigations are appended to
     * [navigations]. System Back pops a pushed destination.
     */
    @Composable
    private fun ShellHarness(
        state: ShellState,
        labels: Labels,
        navigations: MutableList<Int>,
    ) {
        val owner = LocalOnBackPressedDispatcherOwner.current
        SideEffect { backDispatcher = owner?.onBackPressedDispatcher }
        fun goToTab(index: Int) {
            if (state.current == index) return
            state.current = index
            navigations += index
        }
        BackHandler(enabled = state.pushed) { state.pushed = false }
        val navVisible = state.entry == Entry.DASHBOARD &&
            !state.pushed
        Column(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag(
                        when {
                            state.entry != Entry.DASHBOARD ->
                                "shell_entry_${state.entry}"
                            state.pushed ->
                                "shell_pushed_${state.current}"
                            else ->
                                "shell_destination_${state.current}"
                        },
                    ),
            )
            if (navVisible) {
                KnowlyBottomBar(
                    items = items(labels),
                    selectedIndex = state.current,
                    onSelect = { goToTab(it) },
                    navigationLabel = labels.navigation,
                )
            }
        }
    }

    private fun setShell(
        state: ShellState = ShellState(),
        labels: Labels = english,
        navigations: MutableList<Int> = mutableListOf(),
    ): MutableList<Int> {
        rule.setContent {
            KnowlyTheme {
                ShellHarness(state, labels, navigations)
            }
        }
        rule.waitForIdle()
        return navigations
    }

    private fun clickTag(tag: String) {
        clickNode(
            rule.onAllNodes(
                hasClickAction() and
                    (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
            ).onFirst(),
        )
    }

    /** Destination [index] on screen, bar up, only it selected. */
    private fun assertAtDestination(index: Int) {
        rule.onNodeWithTag("shell_destination_$index").assertExists()
        rule.onNodeWithTag(KnowlyBottomBarTags.ROOT).assertExists()
        for (other in 0..4) {
            if (other == index) {
                rule.onNodeWithTag(KnowlyBottomBarTags.item(other))
                    .assertIsSelected()
            } else {
                rule.onNodeWithTag("shell_destination_$other")
                    .assertDoesNotExist()
                rule.onNodeWithTag(KnowlyBottomBarTags.item(other))
                    .assertIsNotSelected()
            }
        }
    }

    /** No bar at all: no root, no items to tap by accident. */
    private fun assertBarHidden() {
        rule.onNodeWithTag(KnowlyBottomBarTags.ROOT)
            .assertDoesNotExist()
        for (index in 0..4) {
            rule.onNodeWithTag(KnowlyBottomBarTags.item(index))
                .assertDoesNotExist()
        }
    }

    @Test
    fun barVisibleOnEveryRoot_tappingEachNavigates_importOwnItem() {
        val navigations = setShell()
        assertAtDestination(0)
        // Every root, Import (index 3) included, is one tap away
        // and keeps the bar up with itself selected.
        for (index in listOf(1, 2, 3, 4, 0)) {
            clickTag(KnowlyBottomBarTags.item(index))
            assertAtDestination(index)
        }
        assertEquals(listOf(1, 2, 3, 4, 0), navigations)
    }

    @Test
    fun navigateSeveralDestinationsAndBack_highlightFollows() {
        val navigations = setShell()
        assertAtDestination(0)
        // Out through Library and More to Review, then back the
        // way we came; highlight and destination move together.
        for (index in listOf(2, 4, 1, 4, 2, 0)) {
            clickTag(KnowlyBottomBarTags.item(index))
            assertAtDestination(index)
        }
        assertEquals(listOf(2, 4, 1, 4, 2, 0), navigations)
        // Re-tapping the current root is a no-op, not a reset.
        clickTag(KnowlyBottomBarTags.item(0))
        assertAtDestination(0)
        assertEquals(listOf(2, 4, 1, 4, 2, 0), navigations)
    }

    @Test
    fun pushedDestination_barHidden_systemBackRestoresBar() {
        val state = ShellState()
        val navigations = setShell(state)
        clickTag(KnowlyBottomBarTags.item(2))
        assertAtDestination(2)
        // A pushed screen (deck detail/study) owns the window: a
        // bar tap there could destroy a session, so there is none.
        rule.runOnIdle { state.pushed = true }
        rule.waitForIdle()
        rule.onNodeWithTag("shell_pushed_2").assertExists()
        assertBarHidden()
        // System Back pops to the root; the bar returns with the
        // owning tab still selected, no navigation recorded.
        assertNotNull(backDispatcher)
        rule.runOnIdle { backDispatcher?.onBackPressed() }
        rule.waitForIdle()
        assertAtDestination(2)
        assertEquals(listOf(2), navigations)
    }

    @Test
    fun login_barHidden_untilDashboardEntry() {
        // Login is first: the back stack sits on Home underneath
        // it, but the bar must not leak below the login page.
        val state = ShellState(entry = Entry.LOGIN)
        setShell(state)
        rule.onNodeWithTag("shell_entry_LOGIN").assertExists()
        assertBarHidden()
        rule.runOnIdle { state.entry = Entry.DASHBOARD }
        rule.waitForIdle()
        assertAtDestination(0)
        // Signing back out to login hides it again.
        rule.runOnIdle { state.entry = Entry.LOGIN }
        rule.waitForIdle()
        assertBarHidden()
    }

    @Test
    fun onboarding_barHidden_untilDashboardEntry() {
        val state = ShellState(entry = Entry.ONBOARDING)
        setShell(state)
        rule.onNodeWithTag("shell_entry_ONBOARDING").assertExists()
        assertBarHidden()
        rule.runOnIdle { state.entry = Entry.DASHBOARD }
        rule.waitForIdle()
        assertAtDestination(0)
        // Plan editing re-opens onboarding from the dashboard:
        // the bar hides again while it is up.
        rule.runOnIdle { state.entry = Entry.ONBOARDING }
        rule.waitForIdle()
        rule.onNodeWithTag("shell_entry_ONBOARDING").assertExists()
        assertBarHidden()
    }

    @Test
    fun importRoot_barVisible_pushedAboveItHidesBar() {
        val state = ShellState(current = 3)
        val navigations = setShell(state)
        // Import keeps the bar, with Import itself selected.
        assertAtDestination(3)
        // A destination pushed above Import hides the bar like
        // any other pushed screen; Back restores Import's root.
        rule.runOnIdle { state.pushed = true }
        rule.waitForIdle()
        rule.onNodeWithTag("shell_pushed_3").assertExists()
        assertBarHidden()
        rule.runOnIdle { state.pushed = false }
        rule.waitForIdle()
        assertAtDestination(3)
        // Leaving Import by bar tap is a plain navigation.
        clickTag(KnowlyBottomBarTags.item(4))
        assertAtDestination(4)
        assertEquals(listOf(4), navigations)
    }

    @Test
    fun filipinoLabels_tagAssertionsHold_importStillOwnItem() {
        // Same flow as the EN tests, asserted purely by tag:
        // nothing here depends on the label language, and the
        // Filipino labels are the visible item text.
        val navigations = setShell(labels = filipino)
        assertAtDestination(0)
        for (label in filipino.tabs) {
            rule.onNodeWithText(label, useUnmergedTree = true)
                .assertIsDisplayed()
        }
        clickTag(KnowlyBottomBarTags.item(3))
        assertEquals(listOf(3), navigations)
        assertAtDestination(3)
    }

    @Test
    fun labelsVisible_barBelowDestination_selectionKept() {
        setShell()
        clickTag(KnowlyBottomBarTags.item(4))
        assertAtDestination(4)
        // Every item label is visible text (unmerged tree), and
        // the bar sits below the destination, never over it.
        for (label in english.tabs) {
            rule.onNodeWithText(label, useUnmergedTree = true)
                .assertIsDisplayed()
        }
        val destination = rule.onNodeWithTag("shell_destination_4")
            .fetchSemanticsNode().boundsInRoot
        val bar = rule.onNodeWithTag(KnowlyBottomBarTags.ROOT)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "bar top ${bar.top} should follow destination " +
                "bottom ${destination.bottom}",
            bar.top >= destination.bottom - 2f,
        )
    }
}
