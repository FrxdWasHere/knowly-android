package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.export.PrintExportFormat
import io.github.frxdwashere.knowly.feature.print.export.generateExport
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintImageBudget
import io.github.frxdwashere.knowly.feature.print.model.PrintImageFormat
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.deflatePrintBytes
import io.github.frxdwashere.knowly.feature.print.model.fitImageDimensions
import io.github.frxdwashere.knowly.feature.print.model.fitImageDisplayPt
import io.github.frxdwashere.knowly.feature.print.model.imageSampleSize
import io.github.frxdwashere.knowly.feature.print.model.imageSources
import io.github.frxdwashere.knowly.feature.print.model.packPrintImageRaster
import io.github.frxdwashere.knowly.feature.print.model.sniffImageFormat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Print image embedding: content-block and markdown images build
 * figure blocks, pagination places them at aspect ratio under the
 * web height cap, and the vector PDF / DOCX embed the prepared
 * bytes for real (deduplicated), degrading to a labelled
 * placeholder only when a source was not prepared.
 */
class PrintImageEmbeddingTest {

    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
    ) + "knowly-jpeg-payload".toByteArray() +
        byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    /** A real 4x2 RGB PNG, built with only java.util.zip. */
    private fun pngBytes(): ByteArray {
        fun chunk(type: String, data: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            fun int32(value: Int) {
                out.write(value ushr 24); out.write(value ushr 16)
                out.write(value ushr 8); out.write(value)
            }
            int32(data.size)
            val typeBytes = type.toByteArray(Charsets.US_ASCII)
            out.write(typeBytes)
            out.write(data)
            val crc = CRC32()
            crc.update(typeBytes)
            crc.update(data)
            int32(crc.value.toInt())
            return out.toByteArray()
        }
        val ihdr = ByteArrayOutputStream().apply {
            fun int32(value: Int) {
                write(value ushr 24); write(value ushr 16)
                write(value ushr 8); write(value)
            }
            int32(4); int32(2)
            write(8); write(2); write(0); write(0); write(0)
        }.toByteArray()
        // Two rows: filter byte + 4 RGB pixels each.
        val raw = ByteArray(2 * (1 + 4 * 3)) { (it * 37 % 256).toByte() }
        raw[0] = 0; raw[13] = 0
        val deflated = deflatePrintBytes(raw)
        return byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        ) + chunk("IHDR", ihdr) + chunk("IDAT", deflated) +
            chunk("IEND", ByteArray(0))
    }

    private fun jpegImage(
        source: String = "https://example.com/cell.jpg",
        widthPx: Int = 800,
        heightPx: Int = 600,
    ) = PreparedPrintImage(
        source = source,
        bytes = jpegBytes,
        format = PrintImageFormat.JPEG,
        widthPx = widthPx,
        heightPx = heightPx,
    )

    private fun pngImage(
        source: String = "data:image/png;base64,iVBORw0KGgo=",
        withAlpha: Boolean = false,
    ): PreparedPrintImage {
        val argb = IntArray(4 * 2) { i ->
            val alpha = if (withAlpha && i == 0) 0x80 else 0xFF
            (alpha shl 24) or (i * 0x102030)
        }
        return PreparedPrintImage(
            source = source,
            bytes = pngBytes(),
            format = PrintImageFormat.PNG,
            widthPx = 4,
            heightPx = 2,
            raster = packPrintImageRaster(argb, 4, 2),
        )
    }

    private fun documentWith(vararg blocks: PrintBlock) = PrintDocument(
        title = "Cells",
        subject = "Science",
        kind = PrintDocumentKind.MODULE,
        blocks = blocks.toList(),
    )

    private fun noCover() = PrintOptions(
        includeCover = false,
        runningHeader = false,
    )

    // ------------------------------------------------------------ builders

    @Test
    fun imageContentBlockBuildsFigureBlock() {
        val module = StudyModule(
            id = ModuleId("m1"),
            title = "Cells",
            blocks = listOf(
                ContentBlock(
                    id = BlockId("b1"), type = BlockType.IMAGE,
                    url = "https://example.com/cell.jpg",
                    alt = "Mitochondrion",
                    caption = "Figure 1. The mitochondrion.",
                ),
                ContentBlock(
                    id = BlockId("b2"), type = BlockType.IMAGE,
                    url = "  ", alt = "Missing diagram",
                ),
                ContentBlock(
                    id = BlockId("b3"), type = BlockType.MARKDOWN,
                    markdown = "Before ![Leaf](leaf.png) after.\n\n" +
                        "![Root](root.png \"Root title\")",
                ),
                ContentBlock(
                    id = BlockId("b4"), type = BlockType.CALLOUT,
                    markdown = "Look: ![Stem](stem.png)",
                ),
            ),
        )
        val document = PrintDocumentBuilders.module(module, PrintOptions())
        val images = document.blocks.filterIsInstance<PrintBlock.Image>()
        assertEquals(
            listOf(
                "https://example.com/cell.jpg",
                "leaf.png", "root.png", "stem.png",
            ),
            images.map { it.source },
        )
        assertEquals("Mitochondrion", images[0].alt)
        assertEquals("Figure 1. The mitochondrion.", images[0].caption)
        assertEquals("Leaf", images[1].alt)
        // Blank source keeps the labelled placeholder line.
        assertTrue(
            document.blocks.filterIsInstance<PrintBlock.Paragraph>()
                .any { it.text.plainText == "[Image: Missing diagram]" },
        )
        // Inline markdown text survives around the figure, in order.
        val texts = document.blocks.map {
            when (it) {
                is PrintBlock.Paragraph -> it.text.plainText
                is PrintBlock.Image -> "IMG:${it.source}"
                else -> ""
            }
        }.filter { it.isNotEmpty() }
        assertEquals(
            listOf(
                "IMG:https://example.com/cell.jpg",
                "[Image: Missing diagram]",
                "Before", "IMG:leaf.png", "after.",
                "IMG:root.png",
                "IMG:stem.png",
            ),
            texts,
        )
        assertEquals(
            listOf(
                "https://example.com/cell.jpg",
                "leaf.png", "root.png", "stem.png",
            ),
            document.imageSources(),
        )
    }

    // ------------------------------------------------------------ sizing

    @Test
    fun imageSizingIsBounded() {
        assertEquals(1200 to 600, fitImageDimensions(4000, 2000))
        assertEquals(800 to 600, fitImageDimensions(800, 600))
        assertEquals(0 to 0, fitImageDimensions(0, 600))
        assertEquals(4, imageSampleSize(4800, 2400))
        assertEquals(1, imageSampleSize(800, 600))
        // Natural size at 96dpi, never upscaled.
        assertEquals(75.0 to 37.5, fitImageDisplayPt(100, 50, 500.0))
        // Column width caps a wide image, aspect preserved.
        val (wideW, wideH) = fitImageDisplayPt(1600, 400, 400.0)
        assertEquals(400.0, wideW, 0.001)
        assertEquals(100.0, wideH, 0.001)
        // Web max-h-64 caps a tall image at 192pt.
        val (tallW, tallH) = fitImageDisplayPt(400, 1600, 500.0)
        assertEquals(192.0, tallH, 0.001)
        assertEquals(48.0, tallW, 0.001)
    }

    @Test
    fun sniffBudgetAndRasterPacking() {
        assertEquals(PrintImageFormat.JPEG, sniffImageFormat(jpegBytes))
        assertEquals(PrintImageFormat.PNG, sniffImageFormat(pngBytes()))
        assertNull(sniffImageFormat("GIF89a".toByteArray()))
        assertNull(sniffImageFormat(ByteArray(0)))

        val budget = PrintImageBudget(totalBytes = 100)
        assertTrue(budget.tryReserve(60))
        assertFalse(budget.tryReserve(41))
        assertTrue(budget.tryReserve(40))
        assertEquals(100, budget.reservedBytes)

        val opaque = packPrintImageRaster(
            intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()), 2, 1,
        )
        assertNull(opaque.alphaFlate)
        val rgb = InflaterInputStream(
            ByteArrayInputStream(opaque.rgbFlate),
        ).readBytes()
        assertArrayEquals(
            byteArrayOf(0xFF.toByte(), 0, 0, 0, 0xFF.toByte(), 0), rgb,
        )
        val translucent = packPrintImageRaster(
            intArrayOf(0x80FF0000.toInt(), 0xFF00FF00.toInt()), 2, 1,
        )
        val alpha = InflaterInputStream(
            ByteArrayInputStream(translucent.alphaFlate!!),
        ).readBytes()
        assertArrayEquals(
            byteArrayOf(0x80.toByte(), 0xFF.toByte()), alpha,
        )
    }

    // ------------------------------------------------------------ pagination

    @Test
    fun paginationPlacesFigureWithCaption() {
        val image = jpegImage(widthPx = 800, heightPx = 800)
        val document = documentWith(
            PrintBlock.Paragraph("Intro."),
            PrintBlock.Image(image.source, alt = "Cell", caption = "A cell."),
            PrintBlock.Paragraph("After."),
        )
        val pages = PrintPaginator.paginate(
            document, noCover(), images = mapOf(image.source to image),
        )
        val placed = pages.flatMap { it.images }
        assertEquals(1, placed.size)
        // Square image capped by the web 192pt figure height.
        assertEquals(192.0, placed[0].heightPt, 0.001)
        assertEquals(192.0, placed[0].widthPt, 0.001)
        // Centred in the content column.
        val geometry = noCover().geometry()
        assertEquals(
            geometry.marginLeftPt +
                (geometry.contentWidthPt - 192.0) / 2,
            placed[0].xPt, 0.001,
        )
        assertTrue(
            pages.flatMap { it.texts }.any { it.text == "A cell." && it.italic },
        )
        // Border rect around the figure.
        assertTrue(
            pages.flatMap { it.rects }.any {
                it.xPt == placed[0].xPt && it.yPt == placed[0].yPt &&
                    it.widthPt == 192.0 && it.strokeHex != null
            },
        )
    }

    @Test
    fun paginationPlaceholderAndPendingFigures() {
        val document = documentWith(
            PrintBlock.Image("https://example.com/gone.jpg", alt = "Gone"),
        )
        // Not prepared and not pending: labelled placeholder box.
        val failed = PrintPaginator.paginate(document, noCover())
        assertTrue(failed.all { it.images.isEmpty() })
        assertTrue(
            failed.flatMap { it.texts }.any { it.text == "[Image: Gone]" },
        )
        // Pending (preview still loading): reserved box, same label,
        // taller than the settled placeholder.
        val pending = PrintPaginator.paginate(
            document, noCover(),
            pendingImageSources = setOf("https://example.com/gone.jpg"),
        )
        assertTrue(pending.all { it.images.isEmpty() })
        assertTrue(
            pending.flatMap { it.texts }.any { it.text == "[Image: Gone]" },
        )
        val failedBox = failed.flatMap { it.rects }.maxOf { it.heightPt }
        val pendingBox = pending.flatMap { it.rects }.maxOf { it.heightPt }
        assertTrue(pendingBox > failedBox)
    }

    @Test
    fun figureFitsTwoColumnWidth() {
        val image = jpegImage(widthPx = 1200, heightPx = 300)
        val document = documentWith(
            PrintBlock.Image(image.source, alt = "Wide"),
        )
        val options = noCover().copy(columns = 2)
        val pages = PrintPaginator.paginate(
            document, options, images = mapOf(image.source to image),
        )
        val placed = pages.flatMap { it.images }.single()
        assertTrue(placed.widthPt <= options.columnWidthPt() + 0.001)
        assertEquals(placed.widthPt / 4, placed.heightPt, 0.001)
    }

    // ------------------------------------------------------------ PDF

    @Test
    fun pdfEmbedsJpegOnceAndDrawsIt() {
        val image = jpegImage()
        val document = documentWith(
            PrintBlock.Image(image.source, alt = "Cell", caption = "A cell."),
            PrintBlock.Paragraph("Again:"),
            PrintBlock.Image(image.source, alt = "Cell again"),
        )
        val pdf = PdfGenerator.generate(
            document, noCover(), images = mapOf(image.source to image),
        )
        val text = pdf.toString(Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        // One XObject for the repeated source, JPEG as-is.
        assertEquals(1, text.split("/Subtype /Image").size - 1)
        assertTrue(text.contains("/Filter /DCTDecode"))
        assertTrue(text.contains("/Width 800 /Height 600"))
        assertTrue(text.contains("/XObject << /Im0 "))
        // Drawn twice, caption is real text, bytes embedded verbatim.
        assertEquals(2, text.split("/Im0 Do").size - 1)
        assertTrue(text.contains("(A cell.)"))
        assertTrue(
            pdf.toString(Charsets.ISO_8859_1)
                .contains("knowly-jpeg-payload"),
        )
    }

    @Test
    fun pdfEmbedsPngRasterWithAlphaMask() {
        val image = pngImage(withAlpha = true)
        val document = documentWith(
            PrintBlock.Image(image.source, alt = "Diagram"),
        )
        val pdf = PdfGenerator.generate(
            document, noCover(), images = mapOf(image.source to image),
        )
        val text = pdf.toString(Charsets.ISO_8859_1)
        // Colour image + grayscale SMask, both FlateDecode.
        assertEquals(2, text.split("/Subtype /Image").size - 1)
        assertTrue(text.contains("/ColorSpace /DeviceRGB"))
        assertTrue(text.contains("/ColorSpace /DeviceGray"))
        assertTrue(text.contains("/SMask "))
        assertEquals(2, text.split("/Filter /FlateDecode").size - 1)
        assertTrue(text.contains("/Im0 Do"))
        assertFalse(text.contains("/DCTDecode"))
    }

    @Test
    fun pdfWithoutPreparedImagePrintsPlaceholder() {
        val document = documentWith(
            PrintBlock.Image("https://example.com/gone.jpg", alt = "Gone"),
        )
        val pdf = PdfGenerator.generate(document, noCover())
        val text = pdf.toString(Charsets.ISO_8859_1)
        assertFalse(text.contains("/Subtype /Image"))
        assertTrue(text.contains("([Image: Gone])"))
    }

    // ------------------------------------------------------------ DOCX

    private fun docxEntries(bytes: ByteArray): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = zip.readBytes()
                entry = zip.nextEntry
            }
        }
        return entries
    }

    @Test
    fun docxEmbedsMediaPartAndDrawing() {
        val image = jpegImage()
        val document = documentWith(
            PrintBlock.Image(image.source, alt = "Cell", caption = "A cell."),
            PrintBlock.Image(image.source, alt = "Cell again"),
        )
        val entries = docxEntries(
            DocxGenerator.generate(
                document, noCover(), images = mapOf(image.source to image),
            ),
        )
        // One deduplicated media part carrying the exact bytes.
        assertArrayEquals(jpegBytes, entries["word/media/image1.jpg"])
        assertFalse(entries.containsKey("word/media/image2.jpg"))
        val contentTypes = entries.getValue("[Content_Types].xml")
            .toString(Charsets.UTF_8)
        assertTrue(contentTypes.contains("Extension=\"jpg\""))
        assertTrue(contentTypes.contains("image/jpeg"))
        val rels = entries.getValue("word/_rels/document.xml.rels")
            .toString(Charsets.UTF_8)
        assertTrue(rels.contains("Id=\"rIdImage1\""))
        assertTrue(rels.contains("Target=\"media/image1.jpg\""))
        assertTrue(rels.contains("relationships/image"))
        val documentXml = entries.getValue("word/document.xml")
            .toString(Charsets.UTF_8)
        assertEquals(2, documentXml.split("r:embed=\"rIdImage1\"").size - 1)
        assertTrue(documentXml.contains("<wp:inline"))
        assertTrue(documentXml.contains("descr=\"Cell\""))
        assertTrue(documentXml.contains("A cell."))
        assertFalse(documentXml.contains("[Image:"))
        // Display extent: 800x600px at 96dpi capped to 192pt tall
        // -> 256x192pt -> EMUs.
        assertTrue(documentXml.contains("cx=\"${256 * 12700}\""))
        assertTrue(documentXml.contains("cy=\"${192 * 12700}\""))
    }

    @Test
    fun docxEmbedsPngAndPlaceholdersWhenUnprepared() {
        val image = pngImage()
        val document = documentWith(
            PrintBlock.Image(image.source, alt = "Diagram"),
            PrintBlock.Image("https://example.com/gone.jpg", alt = "Gone"),
        )
        val entries = docxEntries(
            DocxGenerator.generate(
                document, noCover(), images = mapOf(image.source to image),
            ),
        )
        assertArrayEquals(pngBytes(), entries["word/media/image1.png"])
        val contentTypes = entries.getValue("[Content_Types].xml")
            .toString(Charsets.UTF_8)
        assertTrue(contentTypes.contains("Extension=\"png\""))
        val documentXml = entries.getValue("word/document.xml")
            .toString(Charsets.UTF_8)
        assertTrue(documentXml.contains("r:embed=\"rIdImage1\""))
        assertTrue(documentXml.contains("[Image: Gone]"))
    }

    @Test
    fun generateExportThreadsImagesToBothFormats() {
        val image = jpegImage()
        val document = documentWith(
            PrintBlock.Image(image.source, alt = "Cell"),
        )
        val images = mapOf(image.source to image)
        val pdf = generateExport(
            document, noCover(), PrintExportFormat.PDF, images,
        ).toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("/Subtype /Image"))
        val docx = docxEntries(
            generateExport(document, noCover(), PrintExportFormat.DOCX, images),
        )
        assertTrue(docx.containsKey("word/media/image1.jpg"))
    }
}
