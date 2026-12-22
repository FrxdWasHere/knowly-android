package io.github.frxdwashere.knowly

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyNavItem
import io.github.frxdwashere.knowly.core.designsystem.KnowlySidebar
import io.github.frxdwashere.knowly.core.designsystem.KnowlySidebarTags
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Sidebar coverage: the shell's only navigation chrome (five tab
 * roots, Import included, expand/collapse toggle) had no
 * instrumentation test at all — the component lives in
 * :core:designsystem, which has no androidTest source set, so it is
 * driven here from :app, whose shell owns the item list and toggle
 * state. The item list mirrors MainActivity's navItems (labels are
 * the shipped tab strings; the badge description is a fixture).
 * Shell-side routing decisions stay unit-tested in ShellLogicTest.
 */
class SidebarTest {

    @get:Rule
    val rule = createComposeRule()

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
        rule.onAllNodes(
            hasClickAction() and
                (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
        ).onFirst().performClick()
        rule.waitForIdle()
    }

    private fun setSidebar(
        initiallyExpanded: Boolean,
        initiallySelected: Int,
        overlay: Boolean = false,
        onSelect: (Int) -> Unit,
        onToggle: () -> Unit = {},
    ) {
        rule.setContent {
            KnowlyTheme {
                var expanded by remember {
                    mutableStateOf(initiallyExpanded)
                }
                var selected by remember {
                    mutableIntStateOf(initiallySelected)
                }
                KnowlySidebar(
                    items = items,
                    selectedIndex = selected,
                    onSelect = {
                        selected = it
                        onSelect(it)
                    },
                    expanded = expanded,
                    onToggleExpanded = {
                        expanded = !expanded
                        onToggle()
                    },
                    brandLabel = "Knowly",
                    expandLabel = "Expand sidebar",
                    collapseLabel = "Collapse sidebar",
                    overlay = overlay,
                )
            }
        }
    }

    @Test
    fun rail_everyItemSelectsIncludingImport_selectedMoves() {
        val selected = mutableListOf<Int>()
        setSidebar(
            initiallyExpanded = false,
            initiallySelected = 0,
            onSelect = { selected += it },
        )
        rule.onNodeWithTag(KnowlySidebarTags.ROOT).assertExists()
        // Rail labels live in content descriptions, badge included.
        rule.onNodeWithContentDescription("Review. 3 due").assertExists()
        rule.onNodeWithTag(KnowlySidebarTags.item(0)).assertIsSelected()
        rule.onNodeWithTag(KnowlySidebarTags.item(3))
            .assertIsNotSelected()
        // Every destination, Import (index 3) included, fires once
        // and takes the selected state.
        for (index in items.indices) {
            clickTag(KnowlySidebarTags.item(index))
            rule.onNodeWithTag(KnowlySidebarTags.item(index))
                .assertIsSelected()
        }
        assertEquals(items.indices.toList(), selected)
        rule.onNodeWithTag(KnowlySidebarTags.item(0))
            .assertIsNotSelected()
    }

    @Test
    fun toggle_expandsAndCollapses_labelAndWidthFollow() {
        var toggles = 0
        setSidebar(
            initiallyExpanded = false,
            initiallySelected = 0,
            onSelect = {},
            onToggle = { toggles++ },
        )
        rule.onNodeWithContentDescription("Expand sidebar")
            .assertExists()
        val railWidth = rule.onNodeWithTag(KnowlySidebarTags.ROOT)
            .fetchSemanticsNode().boundsInRoot.width
        clickTag(KnowlySidebarTags.TOGGLE)
        assertEquals(1, toggles)
        rule.onNodeWithContentDescription("Collapse sidebar")
            .assertExists()
        rule.onNodeWithContentDescription("Expand sidebar")
            .assertDoesNotExist()
        val expandedWidth = rule.onNodeWithTag(KnowlySidebarTags.ROOT)
            .fetchSemanticsNode().boundsInRoot.width
        assertTrue(
            "expanded $expandedWidth should exceed rail $railWidth",
            expandedWidth > railWidth,
        )
        clickTag(KnowlySidebarTags.TOGGLE)
        assertEquals(2, toggles)
        rule.onNodeWithContentDescription("Expand sidebar")
            .assertExists()
    }

    @Test
    fun expandedOverlay_importPreselected_stillSelectsAndCollapses() {
        val selected = mutableListOf<Int>()
        setSidebar(
            initiallyExpanded = true,
            initiallySelected = 3,
            overlay = true,
            onSelect = { selected += it },
        )
        // Import is a root of its own: preselected, labelled sheet.
        rule.onNodeWithTag(KnowlySidebarTags.item(3)).assertIsSelected()
        rule.onNodeWithContentDescription("Import").assertExists()
        clickTag(KnowlySidebarTags.item(1))
        assertEquals(listOf(1), selected)
        rule.onNodeWithTag(KnowlySidebarTags.item(1)).assertIsSelected()
        rule.onNodeWithTag(KnowlySidebarTags.item(3))
            .assertIsNotSelected()
        clickTag(KnowlySidebarTags.TOGGLE)
        rule.onNodeWithContentDescription("Expand sidebar")
            .assertExists()
    }
}
