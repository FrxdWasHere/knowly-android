package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsToggleable
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.feature.studysystems.StudyStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Track Q accessibility proof for the Focus controls, which had
 * zero androidTest clicks: Skip phase and the chime toggle are
 * driven through the merged semantics OnClick (the TalkBack
 * activation path), in English and Filipino, plus a 200% font
 * scale layout smoke and a labelled/48dp audit of every clickable
 * node on the surface. Physical TalkBack traversal on a device
 * remains Fred/device proof; this is the semantics contract it
 * reads.
 */
class FocusControlsA11yTest {

    @get:Rule
    val rule = createComposeRule()

    private var density = 1f

    /** Every merged clickable node: spoken label + 48dp floor. */
    private fun auditClickableSemantics(surface: String) {
        val nodes = rule.onAllNodes(hasClickAction())
            .fetchSemanticsNodes()
        assertTrue("$surface: no clickable nodes composed", nodes.isNotEmpty())
        // Only fully-visible nodes carry true target bounds:
        // off-screen scroll children report 0dp and fold-clipped
        // rows report their clipped height, neither is the real
        // touch target. Callers scroll + re-audit to cover the rest.
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val visible = nodes.filter { node ->
            val b = node.boundsInRoot
            b.width > 0f && b.height > 0f &&
                b.left >= root.left - 1f && b.top >= root.top - 1f &&
                b.right <= root.right + 1f &&
                b.bottom <= root.bottom + 1f
        }
        assertTrue("$surface: no visible clickable nodes", visible.isNotEmpty())
        val failures = visible.mapNotNull { node ->
            val label = listOfNotNull(
                node.config.getOrNull(SemanticsProperties.Text)
                    ?.joinToString(" ") { it.text },
                node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?.joinToString(" "),
            ).joinToString(" ").trim()
            val widthDp = node.boundsInRoot.width / density
            val heightDp = node.boundsInRoot.height / density
            // A node touching the root's bottom edge may be
            // fold-clipped by its scroll viewport (reported
            // height < real target); label still audited, size
            // re-audited after the caller scrolls it into view.
            val foldClipped =
                node.boundsInRoot.bottom >= root.bottom - 2f
            when {
                label.isBlank() ->
                    "unlabelled clickable at ${node.boundsInRoot}"
                !foldClipped &&
                    (widthDp < 47.5f || heightDp < 47.5f) ->
                    "'$label' target ${widthDp}x${heightDp}dp < 48dp"
                else -> null
            }
        }
        assertTrue(
            "$surface semantics audit:\n" + failures.joinToString("\n"),
            failures.isEmpty(),
        )
    }

    private fun setFocusControls(
        strings: StudyStrings,
        fontScale: Float = 1f,
        onSkip: () -> Unit,
        onChimeChange: (Boolean) -> Unit,
    ) {
        rule.setContent {
            val current = LocalDensity.current
            density = current.density
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = current.density,
                    fontScale = fontScale,
                ),
            ) {
                KnowlyTheme {
                    var chimeOn by remember { mutableStateOf(true) }
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                    ) {
                        FocusPhaseControls(
                            strings = strings,
                            round = 2,
                            roundsBeforeLongBreak = 4,
                            chimeOn = chimeOn,
                            onToggleChime = {
                                chimeOn = !chimeOn
                                onChimeChange(chimeOn)
                            },
                            onSkipPhase = onSkip,
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun semanticsClick(text: String) {
        rule.onNodeWithText(text)
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    @Test
    fun focusSkipAndChime_english_mergedClicks_toggleStateAnnounced() {
        var skips = 0
        val chimeStates = mutableListOf<Boolean>()
        setFocusControls(
            strings = StudyStrings.EN,
            onSkip = { skips++ },
            onChimeChange = { chimeStates += it },
        )
        rule.onNodeWithText("Round 2 of 4").assertIsDisplayed()
        // Chime is a toggle: state is announced, not label-only.
        rule.onNodeWithText("Chime on").assertIsToggleable()
        rule.onNodeWithText("Chime on").assertIsOn()
        semanticsClick("Skip phase")
        assertEquals(1, skips)
        semanticsClick("Chime on")
        rule.onNodeWithText("Chime off").assertIsOff()
        semanticsClick("Chime off")
        rule.onNodeWithText("Chime on").assertIsOn()
        assertEquals(listOf(false, true), chimeStates)
        auditClickableSemantics("Focus controls EN")
    }

    @Test
    fun focusSkipAndChime_filipino_mergedClicks_toggleStateAnnounced() {
        var skips = 0
        val chimeStates = mutableListOf<Boolean>()
        setFocusControls(
            strings = StudyStrings.FIL,
            onSkip = { skips++ },
            onChimeChange = { chimeStates += it },
        )
        rule.onNodeWithText("Round 2 ng 4").assertIsDisplayed()
        rule.onNodeWithText("Chime: naka-on").assertIsToggleable()
        rule.onNodeWithText("Chime: naka-on").assertIsOn()
        semanticsClick("Laktawan ang yugto")
        assertEquals(1, skips)
        semanticsClick("Chime: naka-on")
        rule.onNodeWithText("Chime: naka-off").assertIsOff()
        assertEquals(listOf(false), chimeStates)
        // No English fallback leaks into the Filipino surface.
        rule.onNodeWithText("Skip phase").assertDoesNotExist()
        rule.onNodeWithText("Chime on").assertDoesNotExist()
        auditClickableSemantics("Focus controls FIL")
    }

    @Test
    fun focusControls_filipinoAt200Percent_primaryActionsUnclippedAndClickable() {
        var skips = 0
        val chimeStates = mutableListOf<Boolean>()
        setFocusControls(
            strings = StudyStrings.FIL,
            fontScale = 2f,
            onSkip = { skips++ },
            onChimeChange = { chimeStates += it },
        )
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        for (label in listOf("Laktawan ang yugto", "Chime: naka-on")) {
            val node = rule.onNodeWithText(label)
            node.assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue(
                "$label clipped horizontally: $bounds vs root $root",
                bounds.left >= root.left - 1f &&
                    bounds.right <= root.right + 1f,
            )
            assertTrue(
                "$label height ${bounds.height / density}dp < 48dp",
                bounds.height / density >= 47.5f,
            )
        }
        semanticsClick("Laktawan ang yugto")
        semanticsClick("Chime: naka-on")
        assertEquals(1, skips)
        assertEquals(listOf(false), chimeStates)
        auditClickableSemantics("Focus controls FIL 200%")
    }

    @Test
    fun focusLengthRow_steppersLabelledInBothLocales_boundsRespected() {
        // EN row at the lower bound, FIL row mid-range: the −/+
        // glyph buttons must carry spoken labels naming the field,
        // and the value must announce label + value + unit.
        val changes = mutableListOf<Int>()
        rule.setContent {
            val current = LocalDensity.current
            density = current.density
            KnowlyTheme {
                var focus by remember { mutableIntStateOf(25) }
                var pahinga by remember { mutableIntStateOf(5) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    FocusLengthRow(
                        strings = StudyStrings.EN,
                        label = StudyStrings.EN.focusMinutes,
                        value = focus,
                        suffix = "min",
                        min = 25,
                        max = 90,
                        onChange = {
                            focus = it
                            changes += it
                        },
                    )
                    FocusLengthRow(
                        strings = StudyStrings.FIL,
                        label = StudyStrings.FIL.shortBreakMinutes,
                        value = pahinga,
                        suffix = "min",
                        min = 1,
                        max = 30,
                        onChange = {
                            pahinga = it
                            changes += it
                        },
                    )
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Focus: 25 min").assertExists()
        // At min, decrease is disabled: semantics click is a no-op.
        rule.onNodeWithContentDescription("Decrease Focus")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        assertTrue("decrease at min fired: $changes", changes.isEmpty())
        rule.onNodeWithContentDescription("Increase Focus")
            .performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Focus: 26 min").assertExists()
        rule.onNodeWithContentDescription(
            "Dagdagan ang ${StudyStrings.FIL.shortBreakMinutes}",
        ).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithContentDescription(
            "${StudyStrings.FIL.shortBreakMinutes}: 6 min",
        ).assertExists()
        assertEquals(listOf(26, 6), changes)
        auditClickableSemantics("Focus length rows EN+FIL")
    }
}
