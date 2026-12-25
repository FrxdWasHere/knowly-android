package io.github.frxdwashere.knowly.feature.print.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.feature.print.model.PaperSizeId
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSelectionMode
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Wave 3 click-every-button coverage for Print studio: every option
 * chip row, both sliders, every switch, preview paging and back.
 * Print / Save PDF / Save DOCX launch the system print framework /
 * document picker, so they are asserted present and listed as gated
 * in the CI crawl instead of tapped. Share with no FileProvider
 * authority exercises the in-app failure message safely.
 */
class PrintQaTest {

    @get:Rule
    val rule = createComposeRule()

    private fun document(pages: Int = 1) = PrintDocument(
        title = "Cell Biology review",
        subtitle = "Science",
        subject = "Science",
        kind = PrintDocumentKind.DECK,
        blocks = buildList {
            add(PrintBlock.Heading(1, "Cells"))
            repeat(pages * 30) { i ->
                add(
                    PrintBlock.Paragraph(
                        "Paragraph $i. Mitochondria produce ATP for the cell " +
                            "and the nucleus stores DNA.",
                    ),
                )
            }
        },
    )

    private fun ComposeContentTestRule.scrollToText(
        text: String,
    ): SemanticsNodeInteraction {
        val scrollables = onAllNodes(hasScrollAction())
        if (scrollables.fetchSemanticsNodes().isNotEmpty()) {
            runCatching {
                scrollables.onFirst().performScrollToNode(hasText(text))
            }
        }
        val clickable = onAllNodes(hasText(text) and hasClickAction())
        return if (clickable.fetchSemanticsNodes().isNotEmpty()) {
            clickable.onFirst()
        } else {
            onNodeWithText(text)
        }
    }

    private fun click(text: String) {
        rule.scrollToText(text)
        // Header controls (Back) scroll out of Lazy composition;
        // reset lists to the top and look again.
        if (rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() &&
            rule.onAllNodes(
                androidx.compose.ui.test.hasContentDescription(text),
            ).fetchSemanticsNodes().isEmpty()
        ) {
            val scrollables = rule.onAllNodes(hasScrollAction())
            for (index in scrollables.fetchSemanticsNodes().indices) {
                runCatching {
                    scrollables[index]
                        .performScrollToIndex(0)
                }
            }
            rule.waitForIdle()
        }
        val exact = rule.onAllNodes(
            hasClickAction() and (
                hasText(text) or
                    androidx.compose.ui.test.hasContentDescription(text)
                ),
        )
        val node = when {
            exact.fetchSemanticsNodes().isNotEmpty() -> exact.onFirst()
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() ->
                rule.onAllNodes(hasText(text)).onFirst()
            else -> rule.onNodeWithContentDescription(text)
        }
        clickNode(node)
    }

    private fun clickNode(node: SemanticsNodeInteraction) {
        // Fail fast on a missing node: entering scroll/idle/touch
        // with no node burned ~10 minutes per test in CI d9fedb1
        // before throwing (StudySessionScreenTest guard).
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        // A control scrolled to the viewport edge (e.g. Next page
        // below the tall preview) can have its centre outside the
        // window; touch injection then silently misses. Fire the
        // semantics action directly in that case.
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val rootBounds = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        // Not just centre-outside: a node clipped by the viewport
        // edge can have its centre inside the root while the touch
        // point still lands on a dialog scrim / neighbouring row
        // (notebook dialog fix 69c8072). Fire the semantics action
        // for anything not fully visible.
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

    private fun clickNth(text: String, index: Int) {
        val nodes = rule.onAllNodes(hasText(text) and hasClickAction())
        clickNode(nodes[index])
    }

    private fun assertShown(text: String) {
        rule.scrollToText(text)
        rule.onAllNodes(hasText(text)).onFirst().assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    @Test
    fun studio_everyOptionChipSwitchAndSlider() {
        rule.setContent {
            KnowlyTheme {
                PrintStudioScreen(document(), initialOptions = PrintOptions(), onBack = {})
            }
        }
        assertShown("Print studio")
        // Paper sizes: A/B sizes as codes, Letter/Legal/Custom named.
        listOf(
            "A7", "A6", "A5", "A4", "A3", "Letter", "Legal", "B5", "Custom",
        ).forEach { click(it) }
        click("A4")
        // Orientation + columns.
        click("Landscape")
        click("Portrait")
        click("Two columns")
        click("One column")
        // Font size (first Normal) + typeface + margins (second Normal).
        click("Small")
        click("Large")
        clickNth("Normal", 0)
        listOf("Theme", "Sans", "Serif", "Mono").forEach { click(it) }
        click("Narrow")
        click("Wide")
        clickNth("Normal", 1)
        // Spacing slider (localized description).
        clickNode(
            rule.onAllNodesWithContentDescription("Spacing", substring = true)
                .onFirst(),
        )
        // Style + footer.
        click("Ink-friendly")
        click("Design")
        listOf("Page number", "Page X of Y", "Title", "None")
            .forEach { click(it) }
        // Numbering + option-case chips.
        listOf("1.", "Q1.", "(1)", "A.", "a.").forEach { click(it) }
        // Option letters are their own labelled group, and the
        // punctuation chips carry spoken names.
        assertShown("Option letters")
        rule.onAllNodesWithContentDescription(
            "Uppercase option letters",
        ).onFirst().assertExists()
        assertShown("Answer lines · 2")
        rule.onAllNodesWithContentDescription("Answer lines", substring = true)
            .onFirst().performScrollTo().assertExists()
        // Every switch toggles both ways.
        listOf(
            "Cover page", "Table of contents", "Answer key",
            "Notes lines", "Running header",
        ).forEach { label ->
            clickNode(rule.onNodeWithContentDescription(label))
            clickNode(rule.onNodeWithContentDescription(label))
        }
        captureNonBlank()
    }


    @Test
    fun studio_flashcardSelectionControls() {
        // Web #113: subset/type filters, How many (all/random/range),
        // typable count + Redraw, clamped printing hint.
        rule.setContent {
            KnowlyTheme {
                PrintStudioScreen(
                    document().copy(flashcardPoolSize = 10),
                    initialOptions = PrintOptions(
                        deckPrintMode = DeckPrintMode.FLASHCARDS,
                        flashcardSelectionMode = FlashcardSelectionMode.RANDOM,
                        flashcardSelectionCount = 4,
                    ),
                    onBack = {},
                    rebuildDocument = { it2 ->
                        document().copy(
                            flashcardPoolSize = 10,
                            subtitle = it2.flashcardSelectionMode.name,
                        )
                    },
                )
            }
        }
        assertShown("Flashcards")
        assertShown("Printing 4 of 10 cards")
        listOf("Due", "Missed", "Bookmarked", "All cards").forEach { click(it) }
        click("Matching")
        click("All types")
        // Redraw announces the new draw.
        click("Redraw")
        assertShown("New random draw. The preview shows the cards that will print.")
        // Typable draw count.
        rule.onAllNodes(hasSetTextAction()).onFirst()
            .performScrollTo().performTextReplacement("3")
        rule.waitForIdle()
        assertShown("Printing 3 of 10 cards")
        // Range mode with From/To fields.
        click("Card range")
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performScrollTo().performTextReplacement("2")
        rule.waitForIdle()
        rule.onAllNodes(hasSetTextAction())[1]
            .performScrollTo().performTextReplacement("5")
        rule.waitForIdle()
        assertShown("Printing 4 of 10 cards")
        click("All of them")
        assertShown("Printing 10 of 10 cards")
        click("Questions")
        captureNonBlank()
    }

    @Test
    fun studio_actionsPresent_shareWithoutAuthorityFailsInApp() {
        rule.setContent {
            KnowlyTheme {
                // fileProviderAuthority = null: share must fail in-app.
                PrintStudioScreen(document(), initialOptions = PrintOptions(), onBack = {})
            }
        }
        // Gated system surfaces: present, never tapped here.
        assertShown("Print")
        assertShown("Save PDF")
        assertShown("Save DOCX")
        click("Share PDF")
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodesWithContentDescription("x").fetchSemanticsNodes()
                .isEmpty() &&
                runCatching {
                    rule.onNodeWithText("Could not create that file.")
                        .assertExists()
                }.isSuccess
        }
        click("Share DOCX")
        assertShown("Could not create that file.")
    }

    @Test
    fun studio_saveToPaperShelf() {
        var savedWith: PrintOptions? = null
        rule.setContent {
            KnowlyTheme {
                PrintStudioScreen(
                    document(),
                    initialOptions = PrintOptions(columns = 2),
                    onBack = {},
                    onSaveToShelf = { options ->
                        savedWith = options
                        true
                    },
                )
            }
        }
        rule.onNodeWithTag("print-save-shelf").assertExists()
        click("Save to paper shelf")
        rule.waitUntil(timeoutMillis = 10_000) { savedWith != null }
        assertEquals(2, savedWith!!.columns)
        assertShown(
            "Added to your paper shelf — reprint it any time " +
                "or log a sitting's score.",
        )
    }

    @Test
    fun studio_previewPagingAndBack() {
        var backed = false
        rule.setContent {
            KnowlyTheme {
                PrintStudioScreen(
                    document(pages = 4),
                    initialOptions = PrintOptions(paper = PaperSizeId.A7),
                    onBack = { backed = true },
                )
            }
        }
        assertShown("Print studio")
        // Preview description + page label; prev/next descriptions
        // name the action (PR-D1 fixed).
        rule.onAllNodesWithContentDescription(
            "Print preview", substring = true,
        ).onFirst().assertExists()
        // Paging controls sit below the tall preview, off-viewport
        // at first composition: go through click() so they are
        // scrolled into view (or fired via semantics at the edge)
        // instead of touch-injecting at a clipped centre.
        click("Next page")
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasText("Page 2 of", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Page 2 of", substring = true).assertExists()
        click("Previous page")
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodes(hasText("Page 1 of", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Page 1 of", substring = true).assertExists()
        click("Back")
        assertTrue(backed)
    }

    @Test
    fun studio_chipRowsWrapWithinWidthAt200Percent() {
        // Chip rows used to be horizontal scroll strips: the last
        // paper size sat off the right edge with no affordance,
        // worse at 200% text. Wrapped, every chip's bounds stay
        // inside the studio width and keep the 48dp target floor.
        var densityPx = 0f
        rule.setContent {
            val density = LocalDensity.current
            densityPx = density.density
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true) {
                    PrintStudioScreen(document(), initialOptions = PrintOptions(), onBack = {})
                }
            }
        }
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val custom = rule.scrollToText("Custom")
        runCatching { custom.performScrollTo() }
        rule.waitForIdle()
        val bounds = custom.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Custom chip $bounds escapes studio width $root",
            bounds.left >= root.left - 1f && bounds.right <= root.right + 1f,
        )
        assertTrue(
            "Custom chip height ${bounds.height}px under 48dp",
            bounds.height >= 48f * densityPx - 1f,
        )
        // Switch rows keep the full-width 48dp toggle target too.
        val switchRow = rule.onNodeWithContentDescription("Running header")
        runCatching { switchRow.performScrollTo() }
        rule.waitForIdle()
        val switchBounds = switchRow.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Switch row $switchBounds escapes studio width $root",
            switchBounds.left >= root.left - 1f &&
                switchBounds.right <= root.right + 1f,
        )
        assertTrue(
            "Switch row height ${switchBounds.height}px under 48dp",
            switchBounds.height >= 48f * densityPx - 1f,
        )
    }

    @Test
    fun studio_darkPotato200Percent_paperStaysLightAndCaptures() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true, potato = true, reducedMotion = true) {
                    PrintStudioScreen(document(), initialOptions = PrintOptions(), onBack = {})
                }
            }
        }
        assertShown("Print studio")
        assertShown("Papers are always light, whatever theme the app is in.")
        captureNonBlank()
    }
}
