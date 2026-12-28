package io.github.frxdwashere.knowly

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.SemanticsNodeInteraction
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBottomBar
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBottomBarTags
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyNavItem
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Bottom-bar coverage: the shell's only navigation chrome (five
 * tab roots, Import included, every item labelled) lives in
 * :core:designsystem, which has no androidTest source set, so it
 * is driven here from :app, whose shell owns the item list and
 * the selected index. The item list mirrors MainActivity's
 * navItems (labels are the shipped tab strings; the badge
 * description is a fixture). Shell-side visibility/routing
 * decisions stay unit-tested in ShellLogicTest and are driven
 * through a shell harness in ShellNavigationTest.
 */
class BottomBarTest {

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

    private val items = listOf(
        KnowlyNavItem(label = "Home", icon = KnowlyIcons.Home),
        KnowlyNavItem(
            label = "Review",
            icon = KnowlyIcons.RotateCcw,
            badgeCount = 3,
            badgeContentDescription = "3 due",
        ),
        KnowlyNavItem(label = "Library", icon = KnowlyIcons.Library),
        KnowlyNavItem(label = "Import", icon = KnowlyIcons.Download),
        KnowlyNavItem(label = "More", icon = KnowlyIcons.Ellipsis),
    )

    private fun clickTag(tag: String) {
        clickNode(
            rule.onAllNodes(
                hasClickAction() and
                    (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
            ).onFirst(),
        )
    }

    private fun setBottomBar(
        initiallySelected: Int,
        onSelect: (Int) -> Unit,
    ) {
        rule.setContent {
            KnowlyTheme {
                var selected by remember {
                    mutableIntStateOf(initiallySelected)
                }
                // The shell's shape: destination fills the window,
                // the bar sits below it on the bottom edge.
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f))
                    KnowlyBottomBar(
                        items = items,
                        selectedIndex = selected,
                        onSelect = {
                            selected = it
                            onSelect(it)
                        },
                        navigationLabel = "Navigation",
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun everyItemSelectsIncludingImport_selectedMoves() {
        val selected = mutableListOf<Int>()
        setBottomBar(
            initiallySelected = 0,
            onSelect = { selected += it },
        )
        rule.onNodeWithTag(KnowlyBottomBarTags.ROOT).assertExists()
        // Merged semantics carry label + badge description.
        rule.onNodeWithContentDescription("Review. 3 due")
            .assertExists()
        rule.onNodeWithTag(KnowlyBottomBarTags.item(0))
            .assertIsSelected()
        rule.onNodeWithTag(KnowlyBottomBarTags.item(3))
            .assertIsNotSelected()
        // Every destination, Import (index 3) included, fires once
        // and takes the selected state; only it is selected.
        for (index in items.indices) {
            clickTag(KnowlyBottomBarTags.item(index))
            rule.onNodeWithTag(KnowlyBottomBarTags.item(index))
                .assertIsSelected()
            for (other in items.indices) {
                if (other != index) {
                    rule.onNodeWithTag(
                        KnowlyBottomBarTags.item(other),
                    ).assertIsNotSelected()
                }
            }
        }
        assertEquals(items.indices.toList(), selected)
    }

    @Test
    fun importPreselected_tabRoleAndPaneLabel_stillSelects() {
        val selected = mutableListOf<Int>()
        setBottomBar(
            initiallySelected = 3,
            onSelect = { selected += it },
        )
        // Import is a root of its own: preselected, not More.
        rule.onNodeWithTag(KnowlyBottomBarTags.item(3))
            .assertIsSelected()
        rule.onNodeWithTag(KnowlyBottomBarTags.item(4))
            .assertIsNotSelected()
        rule.onNodeWithContentDescription("Import").assertExists()
        // Items announce as tabs; the bar is a named pane.
        for (index in items.indices) {
            val role = rule.onNodeWithTag(
                KnowlyBottomBarTags.item(index),
            ).fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.Role)
            assertEquals("role of item $index", Role.Tab, role)
        }
        val paneTitle = rule.onNodeWithTag(KnowlyBottomBarTags.ROOT)
            .fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.PaneTitle)
        assertEquals("Navigation", paneTitle)
        clickTag(KnowlyBottomBarTags.item(1))
        assertEquals(listOf(1), selected)
        rule.onNodeWithTag(KnowlyBottomBarTags.item(1))
            .assertIsSelected()
        rule.onNodeWithTag(KnowlyBottomBarTags.item(3))
            .assertIsNotSelected()
    }

    @Test
    fun labelsVisible_itemsOrderedEqualWidth_barOnBottomEdge() {
        setBottomBar(initiallySelected = 0, onSelect = {})
        // Every label is real visible text, not icon-only chrome
        // (unmerged tree: the merged node carries the description).
        for (item in items) {
            rule.onNodeWithText(item.label, useUnmergedTree = true)
                .assertIsDisplayed()
        }
        val bounds = items.indices.map { index ->
            rule.onNodeWithTag(KnowlyBottomBarTags.item(index))
                .fetchSemanticsNode().boundsInRoot
        }
        // Home/Review/Library/Import/More, left to right, equal
        // widths: five items share the bar, none is squeezed out.
        for (index in 1 until bounds.size) {
            assertTrue(
                "item $index starts right of item ${index - 1}",
                bounds[index].left > bounds[index - 1].left,
            )
        }
        val widths = bounds.map { it.width }
        assertTrue(
            "item widths $widths should be equal",
            widths.max() - widths.min() <= 2f,
        )
        // The bar hugs the bottom edge of the window.
        val bar = rule.onNodeWithTag(KnowlyBottomBarTags.ROOT)
            .fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "bar bottom ${bar.bottom} vs window ${root.bottom}",
            root.bottom - bar.bottom <= 2f,
        )
        assertTrue(
            "bar should be wider than tall: $bar",
            bar.width > bar.height,
        )
    }

    /**
     * 200% font scale: labels must scale with the system setting
     * (the old 1.3x cap silently defeated it on the only
     * navigation chrome), wrap instead of vanishing, keep every
     * item at least 48dp tall, stay on the bottom edge, and still
     * select. The bar growing taller is the correct outcome.
     */
    @Test
    fun at200PercentFontScale_labelsShown_items48dp_stillSelects() {
        val selected = mutableListOf<Int>()
        var density = 1f
        rule.setContent {
            KnowlyTheme {
                val current = LocalDensity.current
                density = current.density
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = current.density,
                        fontScale = 2f,
                    ),
                ) {
                    var selectedIndex by remember {
                        mutableIntStateOf(0)
                    }
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(1f))
                        KnowlyBottomBar(
                            items = items,
                            selectedIndex = selectedIndex,
                            onSelect = {
                                selectedIndex = it
                                selected += it
                            },
                            navigationLabel = "Navigation",
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        for (item in items) {
            rule.onNodeWithText(item.label, useUnmergedTree = true)
                .assertIsDisplayed()
        }
        for (index in items.indices) {
            val bounds = rule.onNodeWithTag(
                KnowlyBottomBarTags.item(index),
            ).fetchSemanticsNode().boundsInRoot
            assertTrue(
                "item $index height ${bounds.height / density}dp < 48dp",
                bounds.height / density >= 48f,
            )
        }
        val bar = rule.onNodeWithTag(KnowlyBottomBarTags.ROOT)
            .fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "bar bottom ${bar.bottom} vs window ${root.bottom}",
            root.bottom - bar.bottom <= 2f,
        )
        clickTag(KnowlyBottomBarTags.item(2))
        assertEquals(listOf(2), selected)
        rule.onNodeWithTag(KnowlyBottomBarTags.item(2))
            .assertIsSelected()
    }

    /**
     * Track Q: Filipino bottom bar at 200% text. Labels are the
     * shipped values-fil tab strings the shell passes in
     * (tab_home/tab_review/tab_library/tab_import/tab_more,
     * bottom_navigation); every item must stay labelled on the
     * merged tree, keep a 48dp target on both axes, sit inside
     * the window, and still select. Physical TalkBack traversal
     * stays Fred/device proof.
     */
    @Test
    fun filipinoAt200Percent_semanticsAudit_itemsLabelled48dp_stillSelects() {
        val filItems = listOf(
            KnowlyNavItem(label = "Panimula", icon = KnowlyIcons.Home),
            KnowlyNavItem(
                label = "Balik-aral",
                icon = KnowlyIcons.RotateCcw,
                badgeCount = 3,
                badgeContentDescription = "3 card ang due",
            ),
            KnowlyNavItem(label = "Aklatan", icon = KnowlyIcons.Library),
            KnowlyNavItem(label = "Mag-import", icon = KnowlyIcons.Download),
            KnowlyNavItem(label = "Higit pa", icon = KnowlyIcons.Ellipsis),
        )
        val selected = mutableListOf<Int>()
        var density = 1f
        rule.setContent {
            KnowlyTheme {
                val current = LocalDensity.current
                density = current.density
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = current.density,
                        fontScale = 2f,
                    ),
                ) {
                    var selectedIndex by remember {
                        mutableIntStateOf(0)
                    }
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(1f))
                        KnowlyBottomBar(
                            items = filItems,
                            selectedIndex = selectedIndex,
                            onSelect = {
                                selectedIndex = it
                                selected += it
                            },
                            navigationLabel = "Nabigasyon",
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        val paneTitle = rule.onNodeWithTag(KnowlyBottomBarTags.ROOT)
            .fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.PaneTitle)
        assertEquals("Nabigasyon", paneTitle)
        rule.onNodeWithContentDescription("Balik-aral. 3 card ang due")
            .assertExists()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val nodes = rule.onAllNodes(hasClickAction())
            .fetchSemanticsNodes()
        assertEquals(filItems.size, nodes.size)
        val failures = nodes.mapNotNull { node ->
            val label = listOfNotNull(
                node.config.getOrNull(SemanticsProperties.Text)
                    ?.joinToString(" ") { it.text },
                node.config
                    .getOrNull(SemanticsProperties.ContentDescription)
                    ?.joinToString(" "),
            ).joinToString(" ").trim()
            val widthDp = node.boundsInRoot.width / density
            val heightDp = node.boundsInRoot.height / density
            when {
                label.isBlank() ->
                    "unlabelled tab at ${node.boundsInRoot}"
                widthDp < 47.5f || heightDp < 47.5f ->
                    "'$label' target ${widthDp}x${heightDp}dp < 48dp"
                node.boundsInRoot.left < root.left - 1f ||
                    node.boundsInRoot.right > root.right + 1f ->
                    "'$label' clipped: ${node.boundsInRoot} vs $root"
                else -> null
            }
        }
        assertTrue(
            "Bottom bar FIL 200% audit:\n" + failures.joinToString("\n"),
            failures.isEmpty(),
        )
        clickTag(KnowlyBottomBarTags.item(4))
        assertEquals(listOf(4), selected)
        rule.onNodeWithTag(KnowlyBottomBarTags.item(4))
            .assertIsSelected()
    }
}
