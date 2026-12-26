package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.export.PrintImageLoader
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintImageFormat
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintSvg
import io.github.frxdwashere.knowly.feature.print.model.SvgRaster
import io.github.frxdwashere.knowly.feature.print.model.imageSources
import io.github.frxdwashere.knowly.feature.print.model.packPrintImageRaster
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SVG print figures (bounded pure-Kotlin rasterizer) and
 * question-prompt figures: markdown images in a prompt build real
 * figure blocks that pagination places between prompt and options,
 * and the vector PDF / DOCX embed them like standalone figures
 * (flattened sheets and preview draw the same placed images).
 * Unprepared sources keep the labelled placeholder.
 */
class PrintSvgPromptImageTest {

    // ------------------------------------------------------------ helpers

    private fun raster(svg: String): SvgRaster {
        val result = PrintSvg.rasterize(svg)
        assertNotNull("expected SVG to rasterize: $svg", result)
        return result!!
    }

    private fun pixel(raster: SvgRaster, x: Int, y: Int): Int =
        raster.argb[y * raster.widthPx + x]

    private fun alpha(argb: Int): Int = (argb ushr 24) and 0xFF
    private fun red(argb: Int): Int = (argb shr 16) and 0xFF
    private fun green(argb: Int): Int = (argb shr 8) and 0xFF
    private fun blue(argb: Int): Int = argb and 0xFF

    private fun assertNear(expected: Int, actual: Int, tolerance: Int = 24) {
        assertTrue(
            "expected $actual within $tolerance of $expected",
            kotlin.math.abs(expected - actual) <= tolerance,
        )
    }

    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
    ) + "prompt-jpeg".toByteArray() +
        byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    private fun preparedJpeg(source: String) = PreparedPrintImage(
        source = source,
        bytes = jpegBytes,
        format = PrintImageFormat.JPEG,
        widthPx = 800,
        heightPx = 600,
    )

    private fun promptQuestion() = Question(
        id = QuestionId("q1"),
        type = QuestionType.MULTIPLE_CHOICE,
        question = "Look at ![Cell diagram](cell.png) — " +
            "which organelle makes ATP?",
        answer = "Mitochondrion",
        options = listOf("Nucleus", "Mitochondrion"),
    )

    private fun promptDeck() = Deck(
        id = DeckId("deck1"),
        title = "Cell Biology",
        subject = "Science",
        questions = listOf(promptQuestion()),
    )

    private fun noCover() = PrintOptions(
        includeCover = false,
        runningHeader = false,
        includeAnswerKey = false,
    )

    // ------------------------------------------------------------ SVG basics

    @Test
    fun svgShapesViewBoxAndDeclaredSize() {
        val image = raster(
            """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 50">
               <rect width="50" height="50" fill="#ff0000"/>
               <circle cx="75" cy="25" r="20" fill="rgb(0,0,255)"/>
               </svg>""",
        )
        assertEquals(100, image.widthPx)
        assertEquals(50, image.heightPx)
        assertEquals(0xFFFF0000.toInt(), pixel(image, 25, 25))
        assertEquals(0xFF0000FF.toInt(), pixel(image, 75, 25))
        assertEquals(0, alpha(pixel(image, 75, 2)))

        // Declared size wins over viewBox units; output is capped
        // like every prepared print image.
        val scaled = raster(
            """<svg width="400" height="200" viewBox="0 0 100 50">
               <rect width="100" height="50" fill="green"/></svg>""",
        )
        assertEquals(400, scaled.widthPx)
        assertEquals(200, scaled.heightPx)
        assertEquals(0xFF008000.toInt(), pixel(scaled, 200, 100))
        val capped = raster(
            """<svg width="4000" height="2000">
               <rect width="4000" height="2000" fill="red"/></svg>""",
        )
        assertEquals(1200, capped.widthPx)
        assertEquals(600, capped.heightPx)
    }

    @Test
    fun svgPreserveAspectRatioLetterboxes() {
        val image = raster(
            """<svg width="100" height="100" viewBox="0 0 100 50">
               <rect width="100" height="50" fill="#ff0000"/></svg>""",
        )
        assertEquals(0, alpha(pixel(image, 50, 10)))
        assertEquals(0xFFFF0000.toInt(), pixel(image, 50, 50))
        assertEquals(0, alpha(pixel(image, 50, 90)))
    }

    @Test
    fun svgPathStrokeDashAndArc() {
        val triangle = raster(
            """<svg width="100" height="50">
               <path d="M10 40 L50 10 L90 40 Z" fill="none"
                     stroke="black" stroke-width="4"/></svg>""",
        )
        assertTrue(alpha(pixel(triangle, 30, 25)) > 200)
        assertEquals(0, alpha(pixel(triangle, 50, 35)))

        val dashed = raster(
            """<svg width="100" height="20">
               <line x1="0" y1="10" x2="100" y2="10" stroke="black"
                     stroke-width="6" stroke-dasharray="10 10"/></svg>""",
        )
        assertTrue(alpha(pixel(dashed, 5, 10)) > 200)
        assertEquals(0, alpha(pixel(dashed, 15, 10)))
        assertTrue(alpha(pixel(dashed, 25, 10)) > 200)

        val arc = raster(
            """<svg width="100" height="100">
               <path d="M50 10 A40 40 0 1 1 49 10 Z" fill="navy"/></svg>""",
        )
        assertEquals(0xFF000080.toInt(), pixel(arc, 50, 50))
        assertEquals(0, alpha(pixel(arc, 5, 5)))
    }

    @Test
    fun svgGradientCssUseClipOpacityEvenOdd() {
        val gradient = raster(
            """<svg width="100" height="10">
               <defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="0">
                 <stop offset="0" stop-color="#ff0000"/>
                 <stop offset="1" stop-color="#0000ff"/>
               </linearGradient></defs>
               <rect width="100" height="10" fill="url(#g)"/></svg>""",
        )
        assertTrue(red(pixel(gradient, 4, 5)) > 220)
        assertTrue(blue(pixel(gradient, 95, 5)) > 220)
        assertNear(red(pixel(gradient, 50, 5)), blue(pixel(gradient, 50, 5)), 40)

        val styled = raster(
            """<svg width="100" height="20">
               <style>.hot { fill: #00ff00; } #cold { fill: blue; }</style>
               <rect class="hot" width="40" height="20"/>
               <rect id="cold" x="40" width="30" height="20"/>
               <rect class="hot" x="70" width="30" height="20"
                     style="fill:#ff0000"/></svg>""",
        )
        assertEquals(0xFF00FF00.toInt(), pixel(styled, 20, 10))
        assertEquals(0xFF0000FF.toInt(), pixel(styled, 55, 10))
        assertEquals(0xFFFF0000.toInt(), pixel(styled, 85, 10))

        val used = raster(
            """<svg width="100" height="50">
               <defs><circle id="dot" cx="0" cy="0" r="10" fill="red"/></defs>
               <use href="#dot" x="25" y="25"/>
               <g transform="translate(75 25) rotate(45)">
                 <rect x="-10" y="-10" width="20" height="20" fill="blue"/>
               </g></svg>""",
        )
        assertEquals(0xFFFF0000.toInt(), pixel(used, 25, 25))
        assertTrue(blue(pixel(used, 75, 25)) > 200)

        val clipped = raster(
            """<svg width="100" height="20">
               <defs><clipPath id="half">
                 <rect width="50" height="20"/></clipPath></defs>
               <rect width="100" height="20" fill="red"
                     clip-path="url(#half)"/></svg>""",
        )
        assertEquals(0xFFFF0000.toInt(), pixel(clipped, 25, 10))
        assertEquals(0, alpha(pixel(clipped, 75, 10)))

        val translucent = raster(
            """<svg width="20" height="20">
               <rect width="20" height="20" fill="black" opacity="0.5"/>
               </svg>""",
        )
        assertNear(128, alpha(pixel(translucent, 10, 10)), 4)

        val donut = raster(
            """<svg width="100" height="100">
               <path fill-rule="evenodd" fill="teal"
                     d="M10 10 H90 V90 H10 Z M30 30 H70 V70 H30 Z"/>
               </svg>""",
        )
        assertTrue(alpha(pixel(donut, 20, 50)) > 200)
        assertEquals(0, alpha(pixel(donut, 50, 50)))
    }

    @Test
    fun svgTextRendersAnchoredLabel() {
        val image = raster(
            """<svg width="200" height="60">
               <text x="100" y="40" font-size="28" text-anchor="middle"
                     fill="black">CELL</text></svg>""",
        )
        var dark = 0
        var darkLeft = Int.MAX_VALUE
        var darkRight = Int.MIN_VALUE
        for (y in 0 until image.heightPx) {
            for (x in 0 until image.widthPx) {
                if (alpha(pixel(image, x, y)) > 128) {
                    dark++
                    darkLeft = minOf(darkLeft, x)
                    darkRight = maxOf(darkRight, x)
                }
            }
        }
        assertTrue("label painted $dark px", dark > 200)
        // Anchored around the centre, not at the left edge.
        assertTrue(darkLeft > 40)
        assertTrue(darkRight < 170)
        assertNear(100, (darkLeft + darkRight) / 2, 12)
    }

    @Test
    fun svgSniffingSvgzAndFailureDegrade() {
        val svg = """<?xml version="1.0"?>
            <svg width="10" height="10">
            <rect width="10" height="10" fill="red"/></svg>"""
        assertTrue(PrintSvg.isSvg(svg.toByteArray()))
        assertFalse(PrintSvg.isSvg(jpegBytes))
        assertFalse(
            PrintSvg.isSvg("<html><body>hi</body></html>".toByteArray()),
        )
        assertNotNull(PrintSvg.rasterize(svg.toByteArray()))

        val gzipped = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(svg.toByteArray()) }
        }.toByteArray()
        assertTrue(PrintSvg.isSvg(gzipped))
        assertNotNull(PrintSvg.rasterize(gzipped))

        // Malformed, empty and non-SVG input degrade to null (the
        // labelled placeholder), never throw.
        assertNull(PrintSvg.rasterize("<svg><rect></svg>"))
        assertNull(PrintSvg.rasterize("""<svg width="10" height="10"/>"""))
        assertNull(PrintSvg.rasterize("<html><svg/></html>"))
        assertNull(PrintSvg.rasterize(""))
        assertNull(PrintSvg.rasterize(ByteArray(0)))
        // Element-count bound.
        val huge = buildString {
            append("""<svg width="10" height="10">""")
            repeat(6_100) {
                append("""<rect width="1" height="1"/>""")
            }
            append("</svg>")
        }
        assertNull(PrintSvg.rasterize(huge))
        // DOCTYPE external entities are never resolved; the drawing
        // itself still prints.
        val xxe = raster(
            """<?xml version="1.0"?>
               <!DOCTYPE svg [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
               <svg width="10" height="10">
               <rect width="10" height="10" fill="red"/></svg>""",
        )
        assertEquals(0xFFFF0000.toInt(), pixel(xxe, 5, 5))
    }

    @Test
    fun svgDataUriPercentDecoding() {
        val decoded = PrintImageLoader.decodeDataUri(
            "data:image/svg+xml;utf8," +
                "%3Csvg%20width%3D%2210%22%3E%3C%2Fsvg%3E",
        )
        assertEquals(
            """<svg width="10"></svg>""",
            decoded!!.toString(Charsets.UTF_8),
        )
        // Raw (unencoded) SVG data URI, plus stays a plus.
        val raw = PrintImageLoader.decodeDataUri(
            "data:image/svg+xml;utf8,<svg><text>a+b</text></svg>",
        )
        assertTrue(raw!!.toString(Charsets.UTF_8).contains("a+b"))
        assertNull(PrintImageLoader.decodeDataUri("data:no-comma"))
    }

    @Test
    fun svgRasterFlowsIntoPdfAndDocx() {
        // The loader turns an SVG into a PNG PreparedPrintImage;
        // here the same raster packs straight into the PDF/DOCX
        // pipeline to prove the embedding end of the chain.
        val svg = raster(
            """<svg width="40" height="20">
               <rect width="20" height="20" fill="#ff0000"/>
               <rect x="20" width="20" height="20" fill="#0000ff"/>
               </svg>""",
        )
        val prepared = PreparedPrintImage(
            source = "diagram.svg",
            bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47),
            format = PrintImageFormat.PNG,
            widthPx = svg.widthPx,
            heightPx = svg.heightPx,
            raster = packPrintImageRaster(
                svg.argb, svg.widthPx, svg.heightPx,
            ),
        )
        val document = PrintDocumentBuilders.deck(
            Deck(
                id = DeckId("d"), title = "T",
                questions = listOf(
                    Question(
                        id = QuestionId("q"),
                        type = QuestionType.SHORT_ANSWER,
                        question = "Study ![Diagram](diagram.svg) first.",
                        answer = "x",
                    ),
                ),
            ),
            noCover(),
        )
        val images = mapOf(prepared.source to prepared)
        val pdf = PdfGenerator.generate(document, noCover(), images)
            .toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("/Subtype /Image"))
        assertTrue(pdf.contains("/Width 40 /Height 20"))
        assertTrue(pdf.contains("/Im0 Do"))
        val docx = docxEntries(
            DocxGenerator.generate(document, noCover(), images),
        )
        assertTrue(docx.containsKey("word/media/image1.png"))
    }

    // ------------------------------------------------------------ prompt figures

    @Test
    fun promptImageBuildsFigureNotAltText() {
        val document = PrintDocumentBuilders.deck(promptDeck(), noCover())
        val question = document.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>().single()
        assertEquals(
            "Look at — which organelle makes ATP?",
            question.prompt.plainText,
        )
        assertEquals(1, question.promptImages.size)
        assertEquals("cell.png", question.promptImages[0].source)
        assertEquals("Cell diagram", question.promptImages[0].alt)
        assertEquals(listOf("cell.png"), document.imageSources())

        // Image-only prompt keeps its alt as the prompt line.
        val imageOnly = PrintDocumentBuilders.questionBlock(
            1,
            Question(
                id = QuestionId("q2"),
                type = QuestionType.SHORT_ANSWER,
                question = "![Cell diagram](cell.png)",
                answer = "x",
            ),
            noCover(),
        )
        assertEquals("Cell diagram", imageOnly.prompt.plainText)
        assertEquals(1, imageOnly.promptImages.size)
    }

    @Test
    fun promptImagePlacesBetweenPromptAndOptions() {
        val document = PrintDocumentBuilders.deck(promptDeck(), noCover())
        val prepared = preparedJpeg("cell.png")
        val pages = PrintPaginator.paginate(
            document, noCover(),
            images = mapOf(prepared.source to prepared),
        )
        val placed = pages.flatMap { it.images }.single()
        assertEquals("cell.png", placed.source)
        val texts = pages.flatMap { it.texts }
        val promptY = texts.first { it.text.contains("Look at") }.yPt
        val optionY = texts.first {
            it.text.contains("Mitochondrion")
        }.yPt
        assertTrue(
            "figure ${placed.yPt} between prompt $promptY and " +
                "options $optionY",
            placed.yPt > promptY && placed.yPt < optionY,
        )
        // Indented to the prompt column, inside the content area.
        val geometry = noCover().geometry()
        assertTrue(placed.xPt >= geometry.marginLeftPt)
        assertTrue(
            placed.xPt + placed.widthPt <=
                geometry.marginLeftPt + geometry.contentWidthPt + 0.01,
        )

        // Unprepared: labelled placeholder, still between prompt
        // and options; pending reserves the same figure box.
        val failed = PrintPaginator.paginate(document, noCover())
        assertTrue(failed.all { it.images.isEmpty() })
        assertTrue(
            failed.flatMap { it.texts }
                .any { it.text == "[Image: Cell diagram]" },
        )
        val pending = PrintPaginator.paginate(
            document, noCover(),
            pendingImageSources = setOf("cell.png"),
        )
        assertTrue(
            pending.flatMap { it.texts }
                .any { it.text == "[Image: Cell diagram]" },
        )
    }

    @Test
    fun promptImageEmbedsInPdfAndDocxInOrder() {
        val document = PrintDocumentBuilders.deck(promptDeck(), noCover())
        val prepared = preparedJpeg("cell.png")
        val images = mapOf(prepared.source to prepared)

        val pdf = PdfGenerator.generate(document, noCover(), images)
            .toString(Charsets.ISO_8859_1)
        assertEquals(1, pdf.split("/Subtype /Image").size - 1)
        assertTrue(pdf.contains("/Im0 Do"))
        assertFalse(pdf.contains("[Image:"))

        val entries = docxEntries(
            DocxGenerator.generate(document, noCover(), images),
        )
        assertTrue(entries.containsKey("word/media/image1.jpg"))
        val documentXml = entries.getValue("word/document.xml")
            .toString(Charsets.UTF_8)
        val promptAt = documentXml.indexOf("Look at")
        val embedAt = documentXml.indexOf("r:embed=\"rIdImage1\"")
        val optionAt = documentXml.indexOf("Mitochondrion")
        assertTrue(promptAt in 0 until embedAt)
        assertTrue(embedAt in 0 until optionAt)
        assertFalse(documentXml.contains("[Image:"))

        // Without preparation the DOCX keeps the labelled line.
        val unprepared = docxEntries(
            DocxGenerator.generate(document, noCover()),
        ).getValue("word/document.xml").toString(Charsets.UTF_8)
        assertTrue(unprepared.contains("[Image: Cell diagram]"))
    }

    @Test
    fun examPromptAndStimulusImagesBuildFigures() {
        val exam = Exam(
            id = "exam1",
            title = "Biology",
            subject = "Science",
            sections = listOf(
                ExamSection(
                    id = "s1",
                    title = "Section A",
                    stimulus = "Refer to ![Figure 1](fig1.png).",
                    questions = listOf(
                        ExamQuestion(
                            id = "q1",
                            type = ExamQuestionType.MULTIPLE_CHOICE,
                            question = "In ![the cell](cell.png), " +
                                "what is labelled X?",
                            answer = "Nucleus",
                            options = listOf("Nucleus", "Ribosome"),
                            points = 2.0,
                        ),
                    ),
                ),
            ),
        )
        val document = PrintDocumentBuilders.properExam(exam, noCover())
        val question = document.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>().single()
        assertEquals(listOf("cell.png"), question.promptImages.map { it.source })
        assertFalse(question.prompt.plainText.contains("the cell"))
        // Section stimulus image is a standalone figure block.
        assertTrue(
            document.blocks.filterIsInstance<PrintBlock.Image>()
                .any { it.source == "fig1.png" },
        )
        assertEquals(
            listOf("fig1.png", "cell.png"),
            document.imageSources(),
        )
    }

    @Test
    fun moduleCheckpointPromptImageBuildsFigure() {
        val module = StudyModule(
            id = ModuleId("m1"),
            title = "Cells",
            blocks = listOf(
                ContentBlock(
                    id = BlockId("b1"),
                    type = BlockType.CHECKPOINT,
                    questionId = QuestionId("q1"),
                ),
            ),
            questions = listOf(promptQuestion()),
        )
        val document = PrintDocumentBuilders.module(module, noCover())
        val question = document.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>().single()
        assertEquals(
            listOf("cell.png"),
            question.promptImages.map { it.source },
        )
        assertEquals(listOf("cell.png"), document.imageSources())
    }

    @Test
    fun flashcardPromptImageOnFrontSheetAndDocx() {
        val options = noCover().copy(
            deckPrintMode = DeckPrintMode.FLASHCARDS,
        )
        val document = PrintDocumentBuilders.deck(promptDeck(), options)
        val card = document.blocks
            .filterIsInstance<PrintBlock.Flashcard>().single()
        assertFalse(card.front.plainText.contains("Cell diagram"))
        assertEquals(
            listOf("cell.png"),
            card.promptImages.map { it.source },
        )
        assertEquals(listOf("cell.png"), document.imageSources())

        val prepared = preparedJpeg("cell.png")
        val pages = PrintPaginator.paginate(
            document, options,
            images = mapOf(prepared.source to prepared),
        )
        // Fronts sheet carries the figure; the backs sheet does not.
        assertEquals(2, pages.size)
        assertEquals(1, pages[0].images.size)
        assertEquals("cell.png", pages[0].images[0].source)
        assertTrue(pages[1].images.isEmpty())

        // Unprepared front keeps the labelled placeholder in-cell.
        val failed = PrintPaginator.paginate(document, options)
        assertTrue(
            failed[0].texts.any { it.text == "[Image: Cell diagram]" },
        )

        val entries = docxEntries(
            DocxGenerator.generate(
                document, options,
                mapOf(prepared.source to prepared),
            ),
        )
        assertTrue(entries.containsKey("word/media/image1.jpg"))
        val documentXml = entries.getValue("word/document.xml")
            .toString(Charsets.UTF_8)
        assertTrue(documentXml.contains("r:embed=\"rIdImage1\""))
    }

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
}
