package io.github.frxdwashere.knowly

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlySegmented
import io.github.frxdwashere.knowly.core.designsystem.KnowlySwitch
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Canonical toggle/selectable semantics for the design-system
 * primitives. Regression guard for the KnowlyChip defect (CI
 * 51316378486..51326203213): `clickable` plus a separate
 * `semantics { toggleableState }` block left the merged
 * (TalkBack / ui-test) node's OnClick a silent no-op — only the
 * unmerged clickable node's action fired. KnowlySwitch carried
 * the same pattern, KnowlyOptionRow hand-rolled its state
 * semantics, and KnowlySegmented duplicated `selected` beside
 * `selectable`; all are canonical `toggleable`/`selectable` now.
 *
 * Every click here is the merged node's semantics OnClick — the
 * exact path that broke — never touch, never the unmerged tree.
 * The primitives live in :core:designsystem, which has no
 * androidTest source set, so they are driven from :app like
 * BottomBarTest.
 */
class ToggleSemanticsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun mergedClickOnText(text: String) {
        rule.onNodeWithText(text)
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    @Test
    fun switch_mergedOnClick_togglesAndAnnouncesState() {
        val changes = mutableListOf<Boolean>()
        rule.setContent {
            KnowlyTheme {
                var checked by remember { mutableStateOf(false) }
                KnowlySwitch(
                    checked = checked,
                    onCheckedChange = {
                        checked = it
                        changes += it
                    },
                    contentDescription = "Potato Mode",
                )
            }
        }
        rule.waitForIdle()
        val switch = rule.onNodeWithContentDescription("Potato Mode")
        switch.assertIsToggleable()
        switch.assertIsOff()
        switch.performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Potato Mode").assertIsOn()
        rule.onNodeWithContentDescription("Potato Mode")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Potato Mode").assertIsOff()
        assertEquals(listOf(true, false), changes)
    }

    @Test
    fun chip_mergedOnClick_togglesAndAnnouncesState() {
        var clicks = 0
        rule.setContent {
            KnowlyTheme {
                var selected by remember { mutableStateOf(false) }
                KnowlyChip(
                    text = "Mark favourite",
                    selected = selected,
                    onClick = {
                        selected = !selected
                        clicks++
                    },
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Mark favourite").assertIsToggleable()
        rule.onNodeWithText("Mark favourite").assertIsOff()
        mergedClickOnText("Mark favourite")
        rule.onNodeWithText("Mark favourite").assertIsOn()
        mergedClickOnText("Mark favourite")
        rule.onNodeWithText("Mark favourite").assertIsOff()
        assertEquals(2, clicks)
    }

    @Test
    fun optionRows_mergedOnClick_checkboxToggles_radioSelects() {
        val events = mutableListOf<String>()
        rule.setContent {
            KnowlyTheme {
                var checked by remember { mutableStateOf(false) }
                var radioSelected by remember { mutableStateOf(false) }
                Column {
                    KnowlyOptionRow(
                        text = "Checkbox option",
                        selected = checked,
                        onClick = {
                            checked = !checked
                            events += "checkbox"
                        },
                        checkbox = true,
                    )
                    KnowlyOptionRow(
                        text = "Radio option",
                        selected = radioSelected,
                        onClick = {
                            radioSelected = true
                            events += "radio"
                        },
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Checkbox option").assertIsToggleable()
        rule.onNodeWithText("Checkbox option").assertIsOff()
        rule.onNodeWithText("Radio option").assertIsNotSelected()
        mergedClickOnText("Checkbox option")
        rule.onNodeWithText("Checkbox option").assertIsOn()
        mergedClickOnText("Radio option")
        rule.onNodeWithText("Radio option").assertIsSelected()
        assertEquals(listOf("checkbox", "radio"), events)
    }

    @Test
    fun segmented_mergedOnClick_movesSelection() {
        val picks = mutableListOf<Int>()
        rule.setContent {
            KnowlyTheme {
                var selectedIndex by remember { mutableIntStateOf(0) }
                KnowlySegmented(
                    options = listOf("Day", "Week"),
                    selectedIndex = selectedIndex,
                    onSelect = {
                        selectedIndex = it
                        picks += it
                    },
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Day").assertIsSelected()
        rule.onNodeWithText("Week").assertIsNotSelected()
        mergedClickOnText("Week")
        rule.onNodeWithText("Week").assertIsSelected()
        rule.onNodeWithText("Day").assertIsNotSelected()
        assertEquals(listOf(1), picks)
    }
}
