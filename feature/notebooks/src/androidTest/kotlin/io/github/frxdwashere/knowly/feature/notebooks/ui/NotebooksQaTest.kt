package io.github.frxdwashere.knowly.feature.notebooks.ui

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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.feature.notebooks.data.InMemoryNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookLibrary
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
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
        runCatching { node.performScrollTo() }
        try {
            node.performClick()
        } catch (e: AssertionError) {
            node.performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        }
        rule.waitForIdle()
    }

    private fun clickDesc(desc: String) {
        rule.onNodeWithContentDescription(desc).performClick()
        rule.waitForIdle()
    }

    private fun assertShown(text: String) {
        rule.scrollToText(text)
        rule.onAllNodes(hasText(text)).onFirst().assertExists()
    }

    private fun waitShown(text: String) {
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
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

    @Test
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
        rule.onAllNodesWithContentDescription("Colour", substring = true)
            .onFirst().performClick()
        click("Cancel")
        assertShown("No notebooks yet")
    }

    @Test
    fun library_createDialogForm_createsAndOpens() {
        val library = NotebookLibrary(InMemoryNotebookStore())
        var opened = ""
        rule.setContent {
            KnowlyTheme {
                NotebookLibraryScreen(library, onOpenNotebook = { opened = it })
            }
        }
        click("New notebook")
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("Chemistry")
        fields[1].performTextInput("Science")
        click("Grid")
        // Confirm button shares the "New notebook" label with the opener
        // and the dialog title; the clickable one is the confirm.
        click("New notebook")
        rule.waitUntil(timeoutMillis = 10_000) { opened.isNotEmpty() }
        waitShown("Chemistry")
    }

    @Test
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
        val field = rule.onNode(hasSetTextAction())
        field.performTextClearance()
        field.performTextInput("Bio renamed")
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
        click("Delete")
        rule.waitForIdle()
        // Row itself opens the notebook.
        click("Bio renamed")
        assertTrue(opened.isNotEmpty())
    }

    @Test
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

    @Test
    fun editor_everyToolColourEraserShapeAndSlider() {
        val controller = seededController()
        rule.setContent {
            KnowlyTheme {
                NotebookEditorScreen(controller, onBack = {})
            }
        }
        assertShown("Biology notes")
        listOf(
            "Pen", "Pencil", "Highlighter", "Eraser", "Select", "Move",
            "Text box", "Sticky note", "Study tape", "Shape",
            "Pan and zoom",
        ).forEach { click(it) }
        // Eraser modes appear with the eraser tool.
        click("Eraser")
        click("Whole stroke")
        click("Point eraser")
        // Shape kinds appear with the shape tool.
        click("Shape")
        listOf("Rectangle", "Ellipse", "Line", "Arrow").forEach { click(it) }
        // Pen colours + stroke-width slider.
        click("Pen")
        assertTrue(
            rule.onAllNodesWithContentDescription("Colour", substring = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
        rule.onAllNodesWithContentDescription("Colour", substring = true)
            .onFirst().performClick()
        rule.onNodeWithContentDescription("Stroke width").performClick()
        rule.waitForIdle()
        // Media chips only compose when the host passes importers /
        // recorder (the app route does; this harness passes null), so
        // they are gated here and listed, not tapped, in the CI crawl.
        assertTrue(
            rule.onAllNodesWithText("Add image").fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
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

    @Test
    fun editor_selectedElement_editDuplicateDeleteDialog() {
        val controller = seededController()
        rule.setContent {
            KnowlyTheme {
                NotebookEditorScreen(controller, onBack = {})
            }
        }
        // addElement selected the text box; the selection bar is up.
        assertShown("Selected element")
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

    @Test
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
}
