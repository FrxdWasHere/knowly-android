package io.github.frxdwashere.knowly.feature.notebooks

import io.github.frxdwashere.knowly.feature.notebooks.data.FileNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.InMemoryNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookLibrary
import io.github.frxdwashere.knowly.feature.notebooks.media.downsampleWaveform
import io.github.frxdwashere.knowly.feature.notebooks.media.formatRecordingTime
import io.github.frxdwashere.knowly.feature.notebooks.media.normalizeTranscript
import io.github.frxdwashere.knowly.feature.notebooks.media.pdfImportPlan
import io.github.frxdwashere.knowly.feature.notebooks.media.recordingHitCap
import io.github.frxdwashere.knowly.feature.notebooks.media.scaledDimensions
import io.github.frxdwashere.knowly.feature.notebooks.model.InkTool
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteTool
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
import io.github.frxdwashere.knowly.feature.notebooks.model.StrokeBuilder
import io.github.frxdwashere.knowly.feature.notebooks.model.textFromPage
import io.github.frxdwashere.knowly.feature.notebooks.ui.NotebookController
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotebookControllerTest {

    private fun controller(store: InMemoryNotebookStore): NotebookController =
        NotebookController(
            store = store,
            scope = CoroutineScope(Dispatchers.Unconfined),
            saveDebounceMs = 0,
        )

    @Test
    fun createWriteUndoRedoAndPersist() = runBlocking {
        val store = InMemoryNotebookStore()
        val library = NotebookLibrary(store)
        val notebook = library.create("Biology", "Science", PageTemplate.LINED)

        val controller = controller(store)
        assertTrue(controller.open(notebook.meta.id))
        assertEquals(1, controller.state.value.pageCount)

        val builder = StrokeBuilder(InkTool.PEN, "#1f2937", 3.0)
        builder.add(10.0, 10.0, 0.5)
        builder.add(80.0, 40.0, 0.9)
        controller.addStroke(builder)
        assertEquals(1, controller.state.value.currentPage!!.elements.size)
        assertTrue(controller.state.value.canUndo)

        controller.undo()
        assertEquals(0, controller.state.value.currentPage!!.elements.size)
        controller.redo()
        assertEquals(1, controller.state.value.currentPage!!.elements.size)

        controller.flush()
        val reloaded = store.load(notebook.meta.id)
        assertNotNull(reloaded)
        assertEquals(1, reloaded!!.pages[0].elements.size)
    }

    @Test
    fun pagesSectionsBookmarksAndTape() = runBlocking {
        val store = InMemoryNotebookStore()
        val library = NotebookLibrary(store)
        val notebook = library.create("History")
        val controller = controller(store)
        controller.open(notebook.meta.id)

        val page2 = controller.addPage(template = PageTemplate.GRID)
        assertNotNull(page2)
        assertEquals(2, controller.state.value.pageCount)
        assertEquals(1, controller.state.value.currentPageIndex)
        assertEquals(PageTemplate.GRID, controller.state.value.currentPage!!.template)

        val section = controller.addSection("Essays")
        assertNotNull(section)
        controller.moveCurrentPageToSection(section!!.id)
        assertEquals(section.id, controller.state.value.currentPage!!.sectionId)

        controller.toggleBookmarkCurrentPage()
        assertTrue(controller.currentPageBookmarked)
        controller.toggleBookmarkCurrentPage()
        assertFalse(controller.currentPageBookmarked)

        val tape = NoteElement.Tape(
            id = "tape1", x = 0.0, y = 0.0, width = 200.0, height = 40.0,
            label = "1898",
        )
        controller.addElement(tape)
        controller.toggleTape("tape1")
        val updated = controller.state.value.currentPage!!.element("tape1")
            as NoteElement.Tape
        assertTrue(updated.revealed)

        controller.deleteCurrentPage()
        assertEquals(1, controller.state.value.pageCount)
        // Last page is never deleted.
        controller.deleteCurrentPage()
        assertEquals(1, controller.state.value.pageCount)
    }

    @Test
    fun librarySearchFindsPageTextAndTranscripts() = runBlocking {
        val store = InMemoryNotebookStore()
        val library = NotebookLibrary(store)
        val notebook = library.create("Biology")
        val controller = controller(store)
        controller.open(notebook.meta.id)
        controller.addElement(
            NoteElement.AudioBox(
                id = "a1", x = 0.0, y = 0.0, width = 400.0, height = 100.0,
                src = "media:x", label = "Lecture",
                transcript = "Mitochondria produce ATP",
            ),
        )
        controller.flush()
        assertEquals(1, library.search("mitochondria").size)
        assertEquals(0, library.search("volcano").size)
        assertTrue(
            textFromPage(controller.state.value.currentPage!!)
                .contains("Mitochondria"),
        )
    }

    @Test
    fun fileStoreRoundTripsThroughRealFiles() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("knowly-notebooks-test").toFile()
        try {
            val store = FileNotebookStore(dir)
            val library = NotebookLibrary(store)
            val notebook = library.create("Chemistry", "Science")
            val mediaId = store.media.write(byteArrayOf(5, 6, 7), "image/png")
            val controller = NotebookController(
                store = store,
                scope = CoroutineScope(Dispatchers.Unconfined),
                saveDebounceMs = 0,
            )
            controller.open(notebook.meta.id)
            controller.addElement(
                NoteElement.ImageBox(
                    id = "img1", x = 0.0, y = 0.0, width = 200.0, height = 150.0,
                    src = "media:$mediaId", alt = "Flask",
                ),
            )
            controller.flush()

            // A fresh store over the same directory sees the notebook.
            val reopened = FileNotebookStore(dir)
            val metas = reopened.list()
            assertEquals(1, metas.size)
            assertEquals("Chemistry", metas[0].title)
            val loaded = reopened.load(notebook.meta.id)
            assertNotNull(loaded)
            assertEquals(1, loaded!!.pages[0].elements.size)
            assertEquals(
                listOf<Byte>(5, 6, 7),
                reopened.media.read(mediaId)!!.first.toList(),
            )
            // Stored JSON keeps the media reference, not inline base64.
            val storedFile = File(dir, "notebooks").listFiles()!!.single()
            assertTrue(storedFile.readText().contains("media:$mediaId"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun toolStateAndEraserThroughController() = runBlocking {
        val store = InMemoryNotebookStore()
        val library = NotebookLibrary(store)
        val notebook = library.create("Math")
        val controller = controller(store)
        controller.open(notebook.meta.id)
        controller.setTool(NoteTool.HIGHLIGHTER)
        assertEquals(InkTool.HIGHLIGHTER, controller.state.value.inkTool)
        controller.setColor("#bbf7d0")
        assertEquals("#bbf7d0", controller.state.value.activeColor)

        val builder = StrokeBuilder(InkTool.PEN, "#1f2937", 3.0)
        builder.add(0.0, 0.0)
        builder.add(100.0, 0.0)
        controller.addStroke(builder)
        controller.beginDrag()
        controller.eraseAt(50.0, 0.0, radius = 12.0, recordHistory = false)
        assertEquals(0, controller.state.value.currentPage!!.elements.size)
        controller.undo()
        assertEquals(1, controller.state.value.currentPage!!.elements.size)
    }

    @Test
    fun mediaHelpersMatchWebRules() {
        assertEquals(1600 to 900, scaledDimensions(3200, 1800))
        assertEquals(800 to 600, scaledDimensions(800, 600)) // never upscales
        assertEquals("0:07", formatRecordingTime(7_000))
        assertEquals("10:00", formatRecordingTime(600_000))
        assertTrue(recordingHitCap(600_000))
        assertFalse(recordingHitCap(599_999))
        val bars = downsampleWaveform((0..99).map { it / 100.0 }, bars = 10)
        assertEquals(10, bars.size)
        assertTrue(bars.last() > bars.first())
        assertEquals(null, normalizeTranscript("   "))
        assertEquals("hello", normalizeTranscript("  hello  "))
        val plan = pdfImportPlan(pageCount = 250, fileSizeBytes = 1024)
        assertEquals(100, plan.pagesToImport)
        assertTrue(plan.truncated)
    }
}
