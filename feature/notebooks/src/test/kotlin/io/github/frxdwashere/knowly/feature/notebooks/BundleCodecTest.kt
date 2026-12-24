package io.github.frxdwashere.knowly.feature.notebooks

import io.github.frxdwashere.knowly.feature.notebooks.data.BundleException
import io.github.frxdwashere.knowly.feature.notebooks.data.InMemoryBundleMediaStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookBundleCodec
import io.github.frxdwashere.knowly.feature.notebooks.data.readBytesCapped
import io.github.frxdwashere.knowly.feature.notebooks.model.InkPoint
import io.github.frxdwashere.knowly.feature.notebooks.model.InkTool
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePage
import io.github.frxdwashere.knowly.feature.notebooks.model.Notebook
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookMeta
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookSection
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
import io.github.frxdwashere.knowly.feature.notebooks.model.ShapeKind
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BundleCodecTest {

    private fun sampleNotebook(mediaId: String? = null): Notebook {
        val section = NotebookSection("sc1", "Notes", "#6d8cff", 1000L)
        val page = NotePage(
            id = "pg1",
            notebookId = "nb1",
            template = PageTemplate.CORNELL,
            width = 794.0,
            height = 1123.0,
            sectionId = "sc1",
            elements = listOf(
                NoteElement.Stroke(
                    id = "el1",
                    tool = InkTool.PEN,
                    points = listOf(
                        InkPoint(10.0, 20.0, 0.25),
                        InkPoint(30.0, 40.0, 0.75),
                    ),
                    color = "#2563eb",
                    width = 3.5,
                    opacity = 0.9,
                ),
                NoteElement.TextBox(
                    id = "el2", x = 50.0, y = 60.0, width = 300.0, height = 80.0,
                    text = "Photosynthesis \"notes\" & <tags>",
                    fontSize = 22.0, bold = true,
                ),
                NoteElement.Sticky(
                    id = "el3", x = 400.0, y = 60.0, width = 180.0, height = 180.0,
                    text = "Exam Friday", color = "#fde68a",
                ),
                NoteElement.Tape(
                    id = "el4", x = 50.0, y = 200.0, width = 200.0, height = 40.0,
                    label = "mitochondria",
                ),
                NoteElement.Shape(
                    id = "el5", shape = ShapeKind.ELLIPSE,
                    x = 300.0, y = 200.0, width = 160.0, height = 90.0,
                    stroke = "#dc2626", fill = "#fecdd3", strokeWidth = 2.0,
                ),
                NoteElement.ImageBox(
                    id = "el6", x = 50.0, y = 320.0, width = 320.0, height = 240.0,
                    src = if (mediaId != null) "media:$mediaId"
                    else "data:image/png;base64,iVBORw0KGgo=",
                    alt = "Leaf diagram",
                ),
                NoteElement.AudioBox(
                    id = "el7", x = 50.0, y = 600.0, width = 460.0, height = 110.0,
                    src = "data:audio/mp4;base64,AAAA",
                    label = "Lecture",
                    durationMs = 61_000L,
                    waveform = listOf(0.1, 0.5, 0.9),
                    transcript = "Plants convert light into energy.",
                ),
            ),
            createdAtMs = 1000L,
            updatedAtMs = 2000L,
        )
        val meta = NotebookMeta(
            id = "nb1",
            title = "Biology",
            subject = "Science",
            color = "#35c2a1",
            tags = listOf("exam"),
            favorite = true,
            createdAtMs = 1000L,
            updatedAtMs = 2000L,
            lastOpenedAtMs = 2000L,
            pageIds = listOf("pg1"),
            bookmarkedPageIds = listOf("pg1"),
            defaultTemplate = PageTemplate.CORNELL,
            sections = listOf(section),
        )
        return Notebook(meta, listOf(page))
    }

    @Test
    fun jsonRoundTripPreservesEveryElementKind() {
        val original = sampleNotebook()
        val json = NotebookBundleCodec.exportJson(original, exportedAtMs = 3000L)
        assertTrue(json.contains("\"format\":\"knowly-notebook\""))
        assertTrue(json.contains("\"version\":1"))
        // Stroke points are flat [x,y,pressure] triples (web shape).
        assertTrue(json.contains("[10.0,20.0,0.25,30.0,40.0,0.75]"))

        val result = NotebookBundleCodec.importJson(json)
        assertEquals(0, result.droppedElements)
        assertEquals(original.meta.title, result.notebook.meta.title)
        assertEquals(original.meta.sections, result.notebook.meta.sections)
        assertEquals(
            original.pages[0].elements,
            result.notebook.pages[0].elements,
        )
        assertEquals(PageTemplate.CORNELL, result.notebook.pages[0].template)
    }

    @Test
    fun exportInlinesMediaAndImportExtractsIt() {
        val media = InMemoryBundleMediaStore()
        val mediaId = media.write(byteArrayOf(1, 2, 3, 4), "image/png")
        val notebook = sampleNotebook(mediaId = mediaId)

        val json = NotebookBundleCodec.exportJson(notebook, media)
        assertTrue(json.contains("data:image/png;base64,AQIDBA=="))

        val target = InMemoryBundleMediaStore()
        val result = NotebookBundleCodec.importJson(json, target)
        val image = result.notebook.pages[0].elements
            .filterIsInstance<NoteElement.ImageBox>().single()
        assertTrue(image.src.startsWith("media:"))
        assertTrue(result.extractedMedia >= 1)
        val extractedId = NotebookBundleCodec.mediaIdOf(image.src)!!
        assertEquals(listOf<Byte>(1, 2, 3, 4), target.read(extractedId)!!.first.toList())
        assertEquals("image/png", target.read(extractedId)!!.second)
    }

    @Test
    fun zipBundleStoresMediaAsRealFilesAndRoundTrips() {
        val media = InMemoryBundleMediaStore()
        val mediaId = media.write(byteArrayOf(9, 8, 7), "image/jpeg")
        val notebook = sampleNotebook(mediaId = mediaId)

        val zip = NotebookBundleCodec.exportZip(notebook, media)
        val entryNames = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(zip)).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                entryNames += entry.name
                entry = input.nextEntry
            }
        }
        assertTrue(entryNames.contains("notebook.json"))
        assertTrue(entryNames.any { it.startsWith("media/") && it.endsWith(".jpg") })

        val target = InMemoryBundleMediaStore()
        val result = NotebookBundleCodec.importZip(zip, target)
        assertEquals("Biology", result.notebook.meta.title)
        assertEquals(7, result.notebook.pages[0].elements.size)
        val image = result.notebook.pages[0].elements
            .filterIsInstance<NoteElement.ImageBox>().single()
        val extractedId = NotebookBundleCodec.mediaIdOf(image.src)!!
        assertEquals(listOf<Byte>(9, 8, 7), target.read(extractedId)!!.first.toList())
    }

    @Test
    fun importRejectsForeignAndFutureBundles() {
        try {
            NotebookBundleCodec.importJson("""{"format":"other","version":1}""")
            fail("expected BundleException")
        } catch (_: BundleException) {
            // expected
        }
        try {
            NotebookBundleCodec.importJson(
                """{"format":"knowly-notebook","version":99,"notebook":{},"pages":[]}""",
            )
            fail("expected BundleException")
        } catch (_: BundleException) {
            // expected
        }
        try {
            NotebookBundleCodec.importJson("not json")
            fail("expected BundleException")
        } catch (_: BundleException) {
            // expected
        }
    }

    @Test
    fun unknownElementsAreDroppedAndCountedNotFatal() {
        val json = """
            {"format":"knowly-notebook","version":1,
             "notebook":{"id":"nb1","title":"T","pageIds":["pg1"]},
             "pages":[{"id":"pg1","notebookId":"nb1","template":"lined",
               "width":794,"height":1123,
               "elements":[
                 {"id":"a","type":"hologram","x":0,"y":0},
                 {"id":"b","type":"text","x":0,"y":0,"width":100,"height":40,"text":"kept"}
               ]}],
             "exportedAt":1}
        """.trimIndent()
        val result = NotebookBundleCodec.importJson(json)
        assertEquals(1, result.droppedElements)
        assertEquals(1, result.notebook.pages[0].elements.size)
        // Missing sections are repaired with the default section.
        assertEquals(1, result.notebook.meta.sections.size)
        assertEquals("Notes", result.notebook.meta.sections[0].name)
    }

    @Test
    fun zipSlipEntriesAreRejected() {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("../evil.json"))
            zip.write("{}".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("notebook.json"))
            zip.write("{}".toByteArray())
            zip.closeEntry()
        }
        try {
            NotebookBundleCodec.importZip(out.toByteArray())
            fail("expected BundleException")
        } catch (_: BundleException) {
            // expected
        }
    }

    @Test
    fun remapIdsRegeneratesEverythingAndFixesReferences() {
        val original = sampleNotebook()
        val remapped = NotebookBundleCodec.remapNotebookIds(original)
        assertNotEquals(original.meta.id, remapped.meta.id)
        assertNotEquals(original.pages[0].id, remapped.pages[0].id)
        assertEquals(listOf(remapped.pages[0].id), remapped.meta.pageIds)
        assertEquals(remapped.meta.id, remapped.pages[0].notebookId)
        assertEquals(remapped.meta.sections[0].id, remapped.pages[0].sectionId)
        assertTrue(
            remapped.pages[0].elements.none { element ->
                original.pages[0].elements.any { it.id == element.id }
            },
        )
    }

    @Test
    fun dataUrlParsingIsStrict() {
        val parsed = NotebookBundleCodec.parseDataUrl("data:image/png;base64,AQID")
        assertEquals(listOf<Byte>(1, 2, 3), parsed!!.first.toList())
        assertEquals("image/png", parsed.second)
        assertEquals(null, NotebookBundleCodec.parseDataUrl("https://example.com/x.png"))
        assertEquals(null, NotebookBundleCodec.parseDataUrl("data:image/png,notbase64"))
        assertEquals(null, NotebookBundleCodec.parseDataUrl("data:image/png;base64,!!!"))
    }

    @Test
    fun cappedReadReturnsBytesAtAndUnderTheCap() {
        val bytes = ByteArray(100_000) { (it % 251).toByte() }
        assertTrue(
            bytes.contentEquals(
                readBytesCapped(ByteArrayInputStream(bytes), bytes.size),
            ),
        )
        assertTrue(
            bytes.contentEquals(
                readBytesCapped(ByteArrayInputStream(bytes), bytes.size + 1),
            ),
        )
        assertEquals(0, readBytesCapped(ByteArrayInputStream(ByteArray(0)), 10)!!.size)
    }

    @Test
    fun cappedReadRefusesPastTheCapWithoutDrainingTheStream() {
        // An endless picker stream must be refused as soon as the cap
        // is crossed, not read to EOF (there is none).
        var served = 0L
        val endless = object : InputStream() {
            override fun read(): Int = 0
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                served += length
                return length
            }
        }
        assertEquals(null, readBytesCapped(endless, 64 * 1024))
        assertTrue("served $served", served <= 64 * 1024 + 16 * 1024)
    }
}
