package io.github.frxdwashere.knowly.feature.notebooks.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.feature.notebooks.data.InMemoryNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookLibrary
import io.github.frxdwashere.knowly.feature.notebooks.model.EraserMode
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteTool
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
import io.github.frxdwashere.knowly.feature.notebooks.model.ShapeKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Wave 3 click-every-button coverage for notebooks. System-picker and
 * microphone controls (Import bundle, Add image, Import PDF pages,
 * Record voice note) are asserted present but never launched here:
 * they leave the app / need a permission grant, so the CI crawl lists
 * them as gated instead of tapping into another app.
 */
class NotebooksQaTest {

    @get:Rule
    val rule = createComposeRule()

    // -- robust semantics helpers --------------------------------------
    // Root cause of the Wave 3 dialog failures: the old helper scrolled
    // every scrollable searching for the target even when it was already
    // composed (e.g. inside a dialog, which is not in the underlying
    // Lazy list). That scrolled the list to its end, de-composing the
    // header/actions the next step needed, and clicks then landed on
    // scrim/keyboard coordinates or on a same-labelled node behind the
    // dialog. Rules now: never scroll when the target exists; prefer a
    // text-clickable node over a content-description one (dialog close
    // icons share the dismiss label); wait for async composition
    // (store/dialog) before asserting; fall back to the semantics
    // OnClick action (node, then parents) when touch injection cannot
    // reach the node.

    private fun targetExists(text: String, substring: Boolean = false): Boolean =
        rule.onAllNodes(hasText(text, substring = substring))
            .fetchSemanticsNodes().isNotEmpty() ||
            rule.onAllNodes(
                androidx.compose.ui.test.hasContentDescription(
                    text, substring = substring,
                ),
            ).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeContentTestRule.scrollToText(
        text: String,
        substring: Boolean = false,
    ): SemanticsNodeInteraction {
        if (!targetExists(text, substring)) {
            val matcher = hasText(text, substring = substring) or
                androidx.compose.ui.test.hasContentDescription(
                    text, substring = substring,
                )
            var index = 0
            while (index <
                onAllNodes(hasScrollAction()).fetchSemanticsNodes().size
            ) {
                // Skip small scrollables (text fields); only page-sized
                // containers can bring a Lazy item into composition.
                val node = onAllNodes(hasScrollAction())
                    .fetchSemanticsNodes()[index]
                if (node.boundsInRoot.height > 300f) {
                    runCatching {
                        onAllNodes(hasScrollAction())[index]
                            .performScrollToNode(matcher)
                    }
                    waitForIdle()
                    if (targetExists(text, substring)) break
                }
                index++
            }
        }
        if (!targetExists(text, substring)) {
            // Header controls (Back) scroll out of Lazy composition;
            // reset page-sized lists to the top and look again.
            var index = 0
            while (index <
                rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().size
            ) {
                val node = rule.onAllNodes(hasScrollAction())
                    .fetchSemanticsNodes()[index]
                if (node.boundsInRoot.height > 300f) {
                    runCatching {
                        rule.onAllNodes(hasScrollAction())[index]
                            .performScrollToIndex(0)
                    }
                }
                index++
            }
            rule.waitForIdle()
        }
        val textClickable = onAllNodes(hasText(text, substring = substring) and hasClickAction())
        if (textClickable.fetchSemanticsNodes().isNotEmpty()) {
            return textClickable.onFirst()
        }
        val descClickable = onAllNodes(
            androidx.compose.ui.test.hasContentDescription(
                text, substring = substring,
            ) and hasClickAction(),
        )
        if (descClickable.fetchSemanticsNodes().isNotEmpty()) {
            return descClickable.onFirst()
        }
        val anyText = onAllNodes(hasText(text, substring = substring))
        return if (anyText.fetchSemanticsNodes().isNotEmpty()) {
            anyText.onFirst()
        } else {
            onNodeWithContentDescription(text, substring = substring)
        }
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
        // A row scrolled to the viewport edge can have its centre
        // outside the window; touch injection then lands on whatever
        // is under that point (or nothing) without throwing. Fire
        // the semantics action directly in that case.
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val rootBounds = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        // Not just centre-outside: a node clipped by the viewport
        // edge (dialog sheet scrolled to its end, chip half under
        // the sheet edge) can have its centre inside the root while
        // the touch point still lands on the dialog scrim, which
        // dismisses the dialog and makes the next target vanish
        // (49ba0f0 CI: Cancel gone after template/colour clicks).
        // Fire the semantics action for anything not fully visible.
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

    private fun click(text: String) {
        var node = rule.scrollToText(text)
        if (!targetExists(text)) {
            // Async composition (dialog/store) may lag the click that
            // triggered it; wait, then search once more.
            runCatching {
                rule.waitUntil(timeoutMillis = 5_000) { targetExists(text) }
            }
            node = rule.scrollToText(text)
        }
        clickNode(node)
    }

    /**
     * Fire a chip's semantics OnClick directly, with no scroll and
     * no touch injection. The editor tool/options rows are
     * horizontalScroll strips: routing every chip through
     * clickNode meant an animated performScrollTo + touch per
     * chip, and the editor test burned its whole 120s budget
     * before finishing (CI 51295532186: timeout inside
     * slider.performScrollTo's fetch/waitForIdle, after ~25
     * scroll+touch clicks). The chips are all composed (Row, not
     * Lazy), so their OnClick is reachable in place; the touch
     * path stays covered by the library/header tests and the CI
     * crawl. State assertions at the call site prove each click
     * actually landed.
     */
    private fun clickSemantics(text: String) {
        val clickable = rule.onAllNodes(hasText(text) and hasClickAction())
        rule.waitUntil(timeoutMillis = 5_000) {
            clickable.fetchSemanticsNodes().isNotEmpty()
        }
        clickable.onFirst().performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.OnClick,
        )
        rule.waitForIdle()
    }

    private fun assertShown(text: String, substring: Boolean = false) {
        rule.scrollToText(text, substring)
        if (!targetExists(text, substring)) {
            runCatching {
                rule.waitUntil(timeoutMillis = 5_000) {
                    targetExists(text, substring)
                }
            }
            rule.scrollToText(text, substring)
        }
        rule.onAllNodes(hasText(text, substring = substring))
            .onFirst().assertExists()
    }

    private fun clickDesc(desc: String) {
        runCatching {
            rule.waitUntil(timeoutMillis = 5_000) { targetExists(desc) }
        }
        clickNode(rule.scrollToText(desc))
    }


    private fun waitShown(text: String) {
        // Scroll-search first (sibling of ReaderQaTest fix, CI
        // 51273882536): a Lazy item below the fold is not
        // composed, so waiting without scrolling can time out
        // on loaded content. Then wait for async composition.
        if (!targetExists(text)) {
            rule.scrollToText(text)
        }
        if (!targetExists(text)) {
            runCatching {
                rule.waitUntil(timeoutMillis = 15_000) {
                    targetExists(text)
                }
            }
        }
        assertShown(text)
    }

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    private fun seededLibrary(): Pair<InMemoryNotebookStore, NotebookLibrary> {
        val store = InMemoryNotebookStore()
        val library = NotebookLibrary(store)
        runBlocking {
            library.create("Biology notes", "Science", PageTemplate.LINED, "#35D399")
            library.refresh()
        }
        return store to library
    }

    // -- library --------------------------------------------------------

    @Test(timeout = 120_000)
    fun library_empty_searchAndCreateDialogCancel() {
        val library = NotebookLibrary(InMemoryNotebookStore())
        rule.setContent {
            KnowlyTheme {
                NotebookLibraryScreen(library, onOpenNotebook = {})
            }
        }
        assertShown("Notebooks")
        assertShown("No notebooks yet")
        assertShown("Import bundle") // gated: system picker, not tapped
        // Search form -> no-results state.
        rule.onNode(hasSetTextAction()).performTextInput("zzz")
        rule.waitForIdle()
        assertShown("No notebooks match your search.")
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.waitForIdle()
        // Create dialog: every template chip + a colour, then Cancel.
        click("New notebook")
        assertShown("Notebook title")
        listOf(
            "Blank", "Lined", "Grid", "Dotted", "Cornell", "Checklist",
            "Graph", "Music",
        ).forEach { click(it) }
        assertTrue(
            rule.onAllNodesWithContentDescription("Colour", substring = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
        // Through clickNode, not raw performClick: the swatch row
        // sits at the dialog sheet's scroll edge and a raw touch
        // can land on the scrim and dismiss the dialog.
        clickNode(
            rule.onAllNodesWithContentDescription("Colour", substring = true)
                .onFirst(),
        )
        click("Cancel")
        assertShown("No notebooks yet")
    }

    @Test(timeout = 120_000)
    fun library_createDialogForm_createsAndOpens() {
        val library = NotebookLibrary(InMemoryNotebookStore())
        var opened = ""
        rule.setContent {
            KnowlyTheme {
                NotebookLibraryScreen(library, onOpenNotebook = { opened = it })
            }
        }
        click("New notebook")
        assertShown("Notebook title")
        // Fields are search (behind dialog), title, subject.
        val fields = rule.onAllNodes(hasSetTextAction())
        val last = fields.fetchSemanticsNodes().lastIndex
        fields[last - 1].performTextInput("Chemistry")
        fields[last].performTextInput("Science")
        rule.waitForIdle()
        click("Grid")
        // Confirm shares the "New notebook" label with the opener
        // behind the dialog; the dialog confirm is the last
        // clickable and touch would hit the scrim, so fire its
        // semantics OnClick.
        val confirms = rule.onAllNodes(
            hasText("New notebook") and hasClickAction(),
        )
        confirms[confirms.fetchSemanticsNodes().lastIndex]
            .performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        rule.waitForIdle()
        rule.waitUntil(timeoutMillis = 10_000) { opened.isNotEmpty() }
        waitShown("Chemistry")
    }

    @Test(timeout = 120_000)
    fun library_rowActions_favouriteRenameDuplicateExportDelete() {
        val (_, library) = seededLibrary()
        var opened = ""
        var exportedJson = ""
        var exportedZip = ""
        rule.setContent {
            KnowlyTheme {
                NotebookLibraryScreen(
                    library,
                    onOpenNotebook = { opened = it },
                    onExportJson = { id, _ -> exportedJson = id },
                    onExportZip = { id, _ -> exportedZip = id },
                )
            }
        }
        waitShown("Biology notes")
        clickDesc("Favourite")
        waitShown("Biology notes")
        // Rename dialog: cancel first, then save.
        click("Rename")
        assertShown("Notebook title")
        click("Cancel")
        click("Rename")
        assertShown("Notebook title")
        // Search field behind the dialog is also editable; select
        // the rename field by its current title text. Replace in
        // one action: clearing first removes the very text the
        // selector matches, so a follow-up input on the same
        // interaction can no longer resolve the node.
        rule.onNode(
            hasSetTextAction() and hasText("Biology notes"),
        ).performTextReplacement("Bio renamed")
        rule.waitForIdle()
        click("Save")
        waitShown("Bio renamed")
        click("Duplicate")
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodesWithText("Bio renamed", substring = true)
                .fetchSemanticsNodes().size >= 2
        }
        click("Export JSON bundle")
        assertTrue(exportedJson.isNotEmpty())
        click("Export ZIP bundle")
        assertTrue(exportedZip.isNotEmpty())
        // Delete dialog: cancel keeps, confirm removes one copy.
        click("Delete")
        assertShown("Delete notebook?")
        click("Cancel")
        click("Delete")
        assertShown("Delete notebook?")
        // Confirm is the last Delete clickable (row Delete is behind
        // the dialog); fire semantics OnClick, then prove one copy
        // is gone.
        val deletes = rule.onAllNodes(hasText("Delete") and hasClickAction())
        deletes[deletes.fetchSemanticsNodes().lastIndex]
            .performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodesWithText("Bio renamed", substring = true)
                .fetchSemanticsNodes().size == 1
        }
        // Row itself opens the notebook. Fire the card's semantics
        // OnClick (contentDescription = title): touch on the title
        // text can land on the wrapped action FlowRow below it.
        rule.onNodeWithContentDescription("Bio renamed")
            .performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        rule.waitUntil(timeoutMillis = 5_000) { opened.isNotEmpty() }
    }

    @Test(timeout = 120_000)
    fun library_darkPotato200Percent_composesAndCaptures() {
        val (_, library) = seededLibrary()
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true, potato = true, reducedMotion = true) {
                    NotebookLibraryScreen(library, onOpenNotebook = {})
                }
            }
        }
        waitShown("Biology notes")
        captureNonBlank()
    }

    // -- editor ---------------------------------------------------------

    private fun seededController(): NotebookController {
        val (store, library) = seededLibrary()
        val id = runBlocking { store.list().single().id }
        val controller = NotebookController(store, saveDebounceMs = 0L)
        runBlocking { controller.open(id) }
        controller.addElement(
            NoteElement.TextBox(
                id = "el-1", x = 80.0, y = 80.0, width = 320.0, height = 90.0,
                text = "Mitochondria",
            ),
        )
        return controller
    }

    @Test(timeout = 120_000)
    fun editor_everyToolColourEraserAndShape() {
        val controller = seededController()
        rule.setContent {
            KnowlyTheme {
                NotebookEditorScreen(controller, onBack = {})
            }
        }
        assertShown("Biology notes")
        listOf(
            "Pen" to NoteTool.PEN, "Pencil" to NoteTool.PENCIL,
            "Highlighter" to NoteTool.HIGHLIGHTER,
            "Eraser" to NoteTool.ERASER, "Select" to NoteTool.SELECT,
            "Move" to NoteTool.MOVE, "Text box" to NoteTool.TEXT,
            "Sticky note" to NoteTool.STICKY,
            "Study tape" to NoteTool.TAPE, "Shape" to NoteTool.SHAPE,
            "Pan and zoom" to NoteTool.PAN,
        ).forEach { (label, tool) ->
            clickSemantics(label)
            assertEquals(label, tool, controller.state.value.tool)
        }
        // Eraser modes appear with the eraser tool.
        clickSemantics("Eraser")
        clickSemantics("Whole stroke")
        assertEquals(EraserMode.STROKE, controller.state.value.eraserMode)
        clickSemantics("Point eraser")
        assertEquals(EraserMode.POINT, controller.state.value.eraserMode)
        // Shape kinds appear with the shape tool.
        clickSemantics("Shape")
        listOf(
            "Rectangle" to ShapeKind.RECT, "Ellipse" to ShapeKind.ELLIPSE,
            "Line" to ShapeKind.LINE, "Arrow" to ShapeKind.ARROW,
        ).forEach { (label, kind) ->
            clickSemantics(label)
            assertEquals(label, kind, controller.state.value.shapeKind)
        }
        // Pen colours: second swatch, so the colour actually
        // changes (the first is the already-selected default).
        clickSemantics("Pen")
        val before = controller.state.value.penColor
        val swatches = rule.onAllNodesWithContentDescription(
            "Colour", substring = true,
        )
        assertTrue(swatches.fetchSemanticsNodes().size >= 2)
        swatches[1].performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.OnClick,
        )
        rule.waitForIdle()
        assertTrue(
            "pen colour changed from $before",
            controller.state.value.penColor != before,
        )
        // Media chips only compose when the host passes importers /
        // recorder (the app route does; this harness passes null), so
        // they are gated here and listed, not tapped, in the CI crawl.
        assertTrue(
            rule.onAllNodesWithText("Add image").fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test(timeout = 120_000)
    fun editor_strokeWidthSlider_setProgress() {
        // Split from the tool sweep: the slider step used to run
        // last, after ~25 scroll+touch clicks in the horizontal
        // tool/options strips, and timed out inside
        // performScrollTo (CI 51295532186). Fresh composition,
        // default Pen tool, slider already composed in the options
        // Row -- no scroll needed to reach its semantics action.
        // Slider has SetProgress, not OnClick, and no clickable
        // ancestor, so clickNode/touch routing is wrong for it;
        // select the SetProgress node itself (the labelled node
        // and the progress node merge in KnowlySlider, but match
        // the action so this cannot silently pick a label-only
        // node) and drive it directly.
        val controller = seededController()
        rule.setContent {
            KnowlyTheme {
                NotebookEditorScreen(controller, onBack = {})
            }
        }
        assertShown("Biology notes")
        rule.onNodeWithContentDescription("Stroke width 3").assertExists()
        // No hasSetProgressAction matcher in ui-test; match the
        // semantics property key directly.
        val slider = rule.onNode(
            androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(
                androidx.compose.ui.semantics.SemanticsActions.SetProgress,
            ),
        )
        val setViaSemantics = runCatching {
            slider.performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.SetProgress,
            ) { it(8f) }
        }.isSuccess
        assertTrue("stroke-width SetProgress fired", setViaSemantics)
        rule.waitUntil(timeoutMillis = 5_000) {
            controller.state.value.strokeWidth == 8.0
        }
    }

    @Test(timeout = 120_000)
    fun editor_headerPagesTemplatesSectionsAndBack() {
        val controller = seededController()
        var backed = false
        var exportedJson = false
        var exportedZip = false
        rule.setContent {
            KnowlyTheme {
                NotebookEditorScreen(
                    controller,
                    onBack = { backed = true },
                    onExportJson = { exportedJson = true },
                    onExportZip = { exportedZip = true },
                )
            }
        }
        clickDesc("Undo")
        clickDesc("Redo")
        clickDesc("Bookmark page")
        // Bookmark state is in the label, not tint alone.
        rule.onNodeWithContentDescription(
            "Remove bookmark from page",
        ).assertExists()
        clickDesc("Remove bookmark from page")
        clickDesc("Export bundle")
        assertTrue(exportedJson)
        click("Export ZIP bundle")
        assertTrue(exportedZip)
        // Page controls: add, next, previous, fit, delete.
        click("Add page")
        // New page becomes current; prev/next descriptions name
        // the action (NB-D1 fixed).
        clickDesc("Previous page")
        clickDesc("Next page")
        click("Fit page")
        // Template chips.
        listOf("Blank", "Grid", "Cornell").forEach { click(it) }
        // Sections bar + add-section form.
        click("Sections")
        val field = rule.onNode(hasSetTextAction())
        field.performTextInput("Chapter 1")
        click("Add section")
        waitShown("Chapter 1")
        click("Delete page")
        clickDesc("Back to notebooks")
        assertTrue(backed)
    }

    @Test(timeout = 120_000)
    fun editor_selectedElement_editDuplicateDeleteDialog() {
        val controller = seededController()
        rule.setContent {
            KnowlyTheme {
                NotebookEditorScreen(controller, onBack = {})
            }
        }
        // addElement selected the text box; the selection bar is up.
        assertShown("Selected element: Mitochondria")
        click("Duplicate element")
        click("Edit element")
        assertShown("Text")
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextClearance()
        fields[0].performTextInput("Edited note")
        click("Cancel")
        click("Edit element")
        click("Save")
        rule.waitForIdle()
        click("Delete element")
        rule.waitForIdle()
        assertEquals(
            true,
            controller.state.value.notebook != null,
        )
    }

    @Test(timeout = 120_000)
    fun editor_canvasDescription_namesPageElements() {
        val controller = seededController()
        rule.setContent {
            KnowlyTheme {
                NotebookEditorScreen(controller, onBack = {})
            }
        }
        // The seeded text box is part of the canvas announcement,
        // not invisible canvas paint.
        rule.onAllNodesWithContentDescription(
            "Mitochondria", substring = true,
        ).onFirst().assertExists()
        // Colour swatches are named, never raw hex.
        rule.onAllNodesWithContentDescription(
            "Colour Ink",
        ).onFirst().assertExists()
    }

    /**
     * Separate single-variant captures for the pending baseline
     * frames notebooks-dark / notebooks-potato / notebooks-200pct
     * (PENDING_VARIANT_FRAMES in scripts/qa/
     * check_variant_coverage.py); see ReaderQaTest for why the
     * combined captures are not per-variant proof and why
     * Filipino (string resources) comes from the crawl's
     * language switch, not a fixture locale swap.
     */
    @Test(timeout = 120_000)
    fun library_separateDarkPotato200Percent_capturesEach() {
        var variant by mutableStateOf("dark")
        val (_, library) = seededLibrary()
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density.density,
                    fontScale = if (variant == "200pct") 2f else 1f,
                ),
            ) {
                KnowlyTheme(
                    darkTheme = variant == "dark",
                    potato = variant == "potato",
                    reducedMotion = true,
                ) {
                    NotebookLibraryScreen(library, onOpenNotebook = {})
                }
            }
        }
        waitShown("Biology notes")
        val darkColors = captureVariantColors()
        rule.runOnIdle { variant = "potato" }
        waitShown("Biology notes")
        val potatoColors = captureVariantColors()
        assertTrue(
            "dark and Potato captures are identical",
            darkColors != potatoColors,
        )
        rule.runOnIdle { variant = "200pct" }
        waitShown("Biology notes")
        captureVariantColors()
    }

    @Test(timeout = 120_000)
    fun editor_darkPotato200Percent_composesAndCaptures() {
        val controller = seededController()
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true, potato = true, reducedMotion = true) {
                    NotebookEditorScreen(controller, onBack = {})
                }
            }
        }
        assertShown("Biology notes")
        captureNonBlank()
    }

    /**
     * Sampled colours of the current capture: proves the frame is
     * not blank (>= 4 distinct colours, as in
     * OnboardingScreensTest) and lets a variant test prove dark
     * and Potato actually rendered differently instead of
     * trusting the theme flags it passed in.
     */
    @OptIn(ExperimentalTestApi::class)
    private fun captureVariantColors(): Set<Int> {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val colors = mutableSetOf<Int>()
        val stepX = maxOf(1, bitmap.width / 64)
        val stepY = maxOf(1, bitmap.height / 64)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                colors += bitmap.getPixel(x, y)
                x += stepX
            }
            y += stepY
        }
        assertTrue(
            "variant capture looks blank: only ${colors.size} " +
                "distinct sampled colour(s)",
            colors.size >= 4,
        )
        return colors
    }
}
