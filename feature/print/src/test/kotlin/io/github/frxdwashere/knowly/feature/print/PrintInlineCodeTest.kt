package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.StimulusTable
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.ApproxTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.MonoApproxTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.PlacedAlign
import io.github.frxdwashere.knowly.feature.print.layout.PlacedText
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.layout.PrintTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.wrapPrintText
import io.github.frxdwashere.knowly.feature.print.layout.wrapText
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.PaperFooterStyle
import io.github.frxdwashere.knowly.feature.print.model.PaperGeometry
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintText
import io.github.frxdwashere.knowly.feature.print.model.PrintTextRun
import io.github.frxdwashere.knowly.feature.print.model.joinPrintText
import io.github.frxdwashere.knowly.feature.print.ui.previewPlacedLines
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Inline code spans (markdown backticks) print mono and
 * verbatim on every surface: [PrintText] keeps them as code
 * runs from the builders through pagination, so vector PDF
 * sets them in Courier (F6–F9 in a non-mono document), DOCX
 * in Consolas, and flattened / raster / preview in their
 * monospace face — the last three consume the same
 * [PlacedText.mono] flag pinned here, since their Android
 * canvas / Compose drawing cannot run in a JVM test. Code
 * content is never read as markdown or LaTeX, and code
 * segments measure at the 0.6em courier advance so wrapping
 * and run offsets match the face actually drawn.
 */
class PrintInlineCodeTest {

    private val options = PrintOptions(
        includeCover = false,
        runningHeader = false,
        footerStyle = PaperFooterStyle.NONE,
        typeface = PaperTypeface.SANS,
    )

    private fun rich(markdown: String): PrintText =
        PrintDocumentBuilders.richMarkdown(markdown)

    private fun codeRuns(text: PrintText): List<String> =
        text.runs.filter { it.code }.map { it.text }

    private fun document(
        blocks: List<PrintBlock>,
        kind: PrintDocumentKind = PrintDocumentKind.MODULE,
    ) = PrintDocument(title = "Inline code", kind = kind, blocks = blocks)

    private fun placed(
        blocks: List<PrintBlock>,
        printOptions: PrintOptions = options,
        kind: PrintDocumentKind = PrintDocumentKind.MODULE,
    ): List<PlacedText> = PrintPaginator
        .paginate(document(blocks, kind), printOptions)
        .flatMap { it.texts }

    private fun pdf(
        blocks: List<PrintBlock>,
        printOptions: PrintOptions = options,
    ): String = PdfGenerator.generate(document(blocks), printOptions)
        .toString(Charsets.ISO_8859_1)

    private fun docxEntries(
        blocks: List<PrintBlock>,
        printOptions: PrintOptions = options,
    ): Map<String, String> {
        val entries = linkedMapOf<String, String>()
        ZipInputStream(
            ByteArrayInputStream(
                DocxGenerator.generate(document(blocks), printOptions),
            ),
        ).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] =
                    zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        return entries
    }

    private fun documentXml(
        blocks: List<PrintBlock>,
        printOptions: PrintOptions = options,
    ): String = docxEntries(blocks, printOptions)
        .getValue("word/document.xml")

    /** The exact DOCX run a plain inline code span emits. */
    private fun consolasRun(text: String): String =
        "<w:r><w:rPr><w:rFonts w:ascii=\"Consolas\" " +
            "w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/></w:rPr>" +
            "<w:t xml:space=\"preserve\">$text</w:t></w:r>"

    /** The exact DOCX run a bold inline code span emits. */
    private fun consolasBoldRun(text: String): String =
        "<w:r><w:rPr><w:rFonts w:ascii=\"Consolas\" " +
            "w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/>" +
            "<w:b/></w:rPr>" +
            "<w:t xml:space=\"preserve\">$text</w:t></w:r>"

    // ------------------------------------------------ PrintText runs

    @Test
    fun `print text normalises merges and compares by runs`() {
        val text = PrintText.of(
            listOf(
                PrintTextRun("a"),
                PrintTextRun("b"),
                PrintTextRun("x", code = true),
                PrintTextRun("y", code = true),
                PrintTextRun(""),
                PrintTextRun("c"),
            ),
        )
        assertEquals(
            listOf(
                PrintTextRun("ab"),
                PrintTextRun("xy", code = true),
                PrintTextRun("c"),
            ),
            text.runs,
        )
        assertEquals("abxyc", text.plainText)
        assertEquals("abxyc", text.toString())
        assertTrue(text.hasCode)
        assertFalse(text.isBlank())
        // However it was assembled, identical printing is equal.
        val assembled = PrintText.plain("ab") +
            PrintText.code("xy") + "c"
        assertEquals(text, assembled)
        assertEquals(text.hashCode(), assembled.hashCode())

        assertEquals(PrintText.EMPTY, PrintText.plain(""))
        assertEquals(PrintText.EMPTY, PrintText.code(""))
        assertTrue(PrintText.EMPTY.runs.isEmpty())
        assertTrue(PrintText.EMPTY.isBlank())
        assertFalse(PrintText.EMPTY.hasCode)
        assertFalse(PrintText.plain("prose").hasCode)

        val joined = listOf(PrintText.code("a"), PrintText.plain("b"))
            .joinPrintText(" | ")
        assertEquals(
            listOf(
                PrintTextRun("a", code = true),
                PrintTextRun(" | b"),
            ),
            joined.runs,
        )
    }

    @Test
    fun `trim and collapse spaces never eat into a code run`() {
        // A code run at either edge stops the trim: its edge
        // spaces are authored content.
        val edged = PrintText.of(
            listOf(
                PrintTextRun("  "),
                PrintTextRun(" x  y ", code = true),
                PrintTextRun("  "),
            ),
        )
        assertEquals(
            listOf(PrintTextRun(" x  y ", code = true)),
            edged.trim().runs,
        )
        // Prose space runs collapse; the code span keeps both
        // of its spaces (and, at this level, its tabs).
        val collapsed = PrintText.of(
            listOf(
                PrintTextRun("  a  "),
                PrintTextRun("b  c", code = true),
                PrintTextRun("  d  "),
            ),
        ).collapseSpaces().trim()
        assertEquals(
            listOf(
                PrintTextRun("a "),
                PrintTextRun("b  c", code = true),
                PrintTextRun(" d"),
            ),
            collapsed.runs,
        )
        assertEquals(
            "a b",
            PrintText.plain("a\t\tb").collapseSpaces().plainText,
        )
        assertEquals(
            "a\t\tb",
            PrintText.code("a\t\tb").collapseSpaces().plainText,
        )
    }

    // ------------------------------------------------ stripMarkdown runs

    @Test
    fun `rich markdown splits code runs from prose`() {
        assertEquals(
            listOf(
                PrintTextRun("Use "),
                PrintTextRun("println(x)", code = true),
                PrintTextRun(" now"),
            ),
            rich("Use `println(x)` now").runs,
        )
        assertEquals(
            listOf(
                PrintTextRun("pre"),
                PrintTextRun("mid", code = true),
                PrintTextRun("post"),
            ),
            rich("pre`mid`post").runs,
        )
        assertEquals(
            listOf("a_b", "c_d"),
            codeRuns(rich("Use `a_b` or `c_d`.")),
        )
        val prose = rich("plain **bold** text")
        assertEquals(
            listOf(PrintTextRun("plain bold text")),
            prose.runs,
        )
        assertFalse(prose.hasCode)
        // Adjacent spans merge into one code run.
        assertEquals(
            listOf(PrintTextRun("ab", code = true)),
            rich("`a``b`").runs,
        )
    }

    @Test
    fun `code content is verbatim markup latex and currency`() {
        // Nothing inside the backticks is read as markup: not
        // emphasis, not a link, not math, not an escape.
        assertEquals(
            listOf(
                PrintTextRun(
                    "**not bold** _x_ \$x_1\$ \\alpha",
                    code = true,
                ),
                PrintTextRun(" end"),
            ),
            rich("`**not bold** _x_ \$x_1\$ \\alpha` end").runs,
        )
        assertEquals(
            listOf("[a](b)"),
            codeRuns(rich("`[a](b)` linklike")),
        )
        assertEquals(
            listOf("\\*"),
            codeRuns(rich("`\\*` prints")),
        )
        assertEquals(
            listOf(
                PrintTextRun("\$5 and \$10", code = true),
                PrintTextRun(" cost \$5 and \$10"),
            ),
            rich("`\$5 and \$10` cost \$5 and \$10").runs,
        )
        // Math beside a span keeps its source in the prose
        // run; only the span is code.
        assertEquals(
            listOf(
                PrintTextRun("\$x_1\$ and "),
                PrintTextRun("y_2", code = true),
            ),
            rich("\$x_1\$ and `y_2`").runs,
        )
    }

    @Test
    fun `tick runs escapes unclosed and labels follow the reader`() {
        // A double-tick fence can hold single ticks.
        assertEquals(
            listOf("a `b` c"),
            codeRuns(rich("``a `b` c`` done")),
        )
        assertEquals(
            listOf("`"),
            codeRuns(rich("`` ` `` literal")),
        )
        assertEquals(
            listOf("triple"),
            codeRuns(rich("```triple```")),
        )
        // An escaped backtick opens nothing; an unclosed span
        // is literal text. Neither produces a code run.
        val escaped = rich("\\`not code\\` here")
        assertEquals("`not code` here", escaped.plainText)
        assertFalse(escaped.hasCode)
        val unclosed = rich("`oops never closed")
        assertEquals("`oops never closed", unclosed.plainText)
        assertFalse(unclosed.hasCode)
        // Emphasis around a span strips; the span stays code.
        assertEquals(
            listOf(
                PrintTextRun("x", code = true),
                PrintTextRun(" and "),
                PrintTextRun("y", code = true),
            ),
            rich("**`x`** and *`y`*").runs,
        )
        // A span inside a link label survives the label strip.
        assertEquals(
            listOf(
                PrintTextRun("see "),
                PrintTextRun("foo", code = true),
                PrintTextRun(" end"),
            ),
            rich("[see `foo`](https://example.com) end").runs,
        )
        // Authored private-use text cannot collide with the
        // placeholders the stripper protects spans behind.
        assertEquals(
            listOf(
                PrintTextRun("\uE000 and "),
                PrintTextRun("x", code = true),
            ),
            rich("\uE000 and `x`").runs,
        )
    }

    @Test
    fun `span edges trim tabs expand and prompt paths keep spacing`() {
        // The reader trims inside the backticks; tabs expand
        // to four spaces as a fenced listing prints them.
        assertEquals(listOf("x"), codeRuns(rich("` x ` y")))
        assertEquals(listOf("a    b"), codeRuns(rich("`a\tb`")))
        assertEquals(
            listOf(PrintTextRun("x", code = true)),
            rich("  `x`  ").runs,
        )
        // richMarkdown alone does not collapse prose spacing…
        assertEquals(
            listOf(
                PrintTextRun("a   "),
                PrintTextRun("b  c", code = true),
                PrintTextRun("   d"),
            ),
            rich("a   `b  c`   d").runs,
        )
        // …but the prompt/option normalisation collapses the
        // prose only, keeping the span verbatim.
        assertEquals(
            listOf(
                PrintTextRun("a "),
                PrintTextRun("b  c", code = true),
                PrintTextRun(" d"),
            ),
            PrintDocumentBuilders.promptText("a   `b  c`   d").runs,
        )
        assertEquals(
            listOf(
                PrintTextRun("First "),
                PrintTextRun("a  b", code = true),
                PrintTextRun("\nSecond "),
                PrintTextRun("c", code = true),
            ),
            PrintDocumentBuilders
                .promptText("First `a  b`\nSecond `c`").runs,
        )
        assertEquals(
            listOf(
                PrintTextRun("Use "),
                PrintTextRun("x", code = true),
                PrintTextRun(" now"),
            ),
            PrintDocumentBuilders
                .textWithoutImages("Use `x` ![alt](img.png) now")
                .runs,
        )
    }

    @Test
    fun `strip markdown plain text is exactly the rich plain text`() {
        val samples = listOf(
            "Use `println(x)` now",
            "**bold** and `code` and [a link](https://example.com)",
            "\$x_1 + y_2\$ beside `snake_case`",
            "``a `b` c`` then \\`literal\\`",
            "snake_case_name with `a_b`",
            "# Heading `code`",
        )
        for (sample in samples) {
            val text = rich(sample)
            assertEquals(
                sample,
                PrintDocumentBuilders.stripMarkdown(sample),
                text.plainText,
            )
            assertTrue(sample, text.hasCode)
            // No protection placeholder ever leaks into print.
            assertTrue(
                sample,
                text.plainText.none { it in '\uE000'..'\uF8FF' },
            )
        }
        assertEquals(
            "Use println(x) now",
            PrintDocumentBuilders.stripMarkdown(
                "Use `println(x)` now",
            ),
        )
    }

    @Test
    fun `markdown blocks keep code in heading para bullet quote table`() {
        val blocks = PrintDocumentBuilders.markdownToBlocks(
            "# Title `headCode`\n\n" +
                "Para `paraCode` text.\n\n" +
                "- item `bulletCode`\n\n" +
                "> quote `quoteCode`\n\n" +
                "| Col `colCode` | B |\n" +
                "| --- | --- |\n" +
                "| cell `cellCode` | 2 |",
        )
        assertEquals(5, blocks.size)
        val heading = blocks[0] as PrintBlock.Heading
        assertEquals(listOf("headCode"), codeRuns(heading.text))
        val paragraph = blocks[1] as PrintBlock.Paragraph
        assertEquals(listOf("paraCode"), codeRuns(paragraph.text))
        val bullet = blocks[2] as PrintBlock.Bullet
        assertEquals(listOf("bulletCode"), codeRuns(bullet.text))
        val callout = blocks[3] as PrintBlock.Callout
        assertEquals(listOf("quoteCode"), codeRuns(callout.text))
        val table = blocks[4] as PrintBlock.Table
        assertEquals(listOf("colCode"), codeRuns(table.columns[0]))
        assertEquals(
            listOf("cellCode"),
            codeRuns(table.rows[0][0]),
        )

        // Structure inside a quote keeps its spans too.
        val quoted = PrintDocumentBuilders.markdownToBlocks(
            "> ## Inside `qHead`\n> - item `qBullet`",
        ).single() as PrintBlock.Quote
        val quotedHeading = quoted.children[0] as PrintBlock.Heading
        assertEquals(listOf("qHead"), codeRuns(quotedHeading.text))
        val quotedBullet = quoted.children[1] as PrintBlock.Bullet
        assertEquals(listOf("qBullet"), codeRuns(quotedBullet.text))
    }

    @Test
    fun `exam stimulus table prompt and options keep code runs`() {
        val exam = Exam(
            id = "exam-code",
            title = "Code Paper",
            subject = "Computing",
            instructions = "Answer.",
            timeLimitMinutes = 30.0,
            sections = listOf(
                ExamSection(
                    id = "s1",
                    title = "Section A",
                    questions = listOf(
                        ExamQuestion(
                            id = "q1",
                            type = ExamQuestionType
                                .TABLE_INTERPRETATION,
                            question = "What does `size` return?",
                            answer = "`1`",
                            options = listOf("`1`", "`2`"),
                            stimulusTable = StimulusTable(
                                columns = listOf("Name", "`count`"),
                                rows = listOf(
                                    listOf("`alpha`", "3"),
                                ),
                            ),
                            points = 1.0,
                        ),
                    ),
                ),
            ),
        )
        val doc = PrintDocumentBuilders.properExam(
            exam,
            PrintOptions(includeAnswerKey = true),
        )
        // The stimulus table is rich like a markdown table: a
        // span in a cell is a code run, not flattened prose.
        val table = doc.blocks
            .filterIsInstance<PrintBlock.Table>().single()
        assertEquals(listOf("count"), codeRuns(table.columns[1]))
        assertEquals(listOf("alpha"), codeRuns(table.rows[0][0]))
        assertEquals("count", table.columns[1].plainText)
        val question = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>().single()
        assertEquals(listOf("size"), codeRuns(question.prompt))
        // Options shuffle under the paper seed; both keep
        // their span whichever order they print in.
        assertEquals(
            setOf(listOf("1"), listOf("2")),
            question.options.map { codeRuns(it) }.toSet(),
        )
    }

    // ------------------------------------------------ wrapping / widths

    @Test
    fun `wrap measures code at courier advance not proportional`() {
        // `iiii` in code is 4 glyphs at 0.6em; the same prose
        // is priced at the narrow proportional advance.
        val codeLine = wrapPrintText(
            PrintText.code("iiii"), 200.0, 11.0,
            bold = false, serif = false,
        ).single().single()
        assertTrue(codeLine.code)
        assertEquals(4 * 0.6 * 11.0, codeLine.widthPt, 0.001)
        val proseLine = wrapPrintText(
            PrintText.plain("iiii"), 200.0, 11.0,
            bold = false, serif = false,
        ).single().single()
        assertFalse(proseLine.code)
        assertEquals(
            ApproxTextMeasurer.widthPt("iiii", 11.0, false, false),
            proseLine.widthPt,
            0.001,
        )
        assertTrue(codeLine.widthPt > proseLine.widthPt)
        // Bold/serif never widen Courier; prose bold does.
        val boldCode = wrapPrintText(
            PrintText.code("iiii"), 200.0, 11.0,
            bold = true, serif = true,
        ).single().single()
        assertEquals(codeLine.widthPt, boldCode.widthPt, 0.001)

        // The wrap point follows Courier: prose "word " plus
        // ten code glyphs is ~96pt, so a 90pt bound breaks
        // before the span (proportional pricing would fit).
        val wrapped = wrapPrintText(
            rich("word `iiiiiiiiii`"), 90.0, 11.0,
            bold = false, serif = false,
        )
        assertEquals(2, wrapped.size)
        assertEquals(
            listOf("word" to false),
            wrapped[0].map { it.text to it.code },
        )
        assertEquals(
            listOf("iiiiiiiiii" to true),
            wrapped[1].map { it.text to it.code },
        )
        assertEquals(10 * 0.6 * 11.0, wrapped[1][0].widthPt, 0.001)
    }

    @Test
    fun `wrap keeps code spacing breaks and hard splits verbatim`() {
        // Both spaces inside the span survive, at mono width.
        val spaced = wrapPrintText(
            rich("`a  b`"), 200.0, 11.0,
            bold = false, serif = false,
        ).single().single()
        assertEquals("a  b", spaced.text)
        assertEquals(4 * 0.6 * 11.0, spaced.widthPt, 0.001)
        // A break may fall at a code space, consuming it like
        // a prose break; both sides stay code.
        val broken = wrapPrintText(
            PrintText.code("aaaa bbbb"), 40.0, 11.0,
            bold = false, serif = false,
        )
        assertEquals(
            listOf(
                listOf("aaaa" to true),
                listOf("bbbb" to true),
            ),
            broken.map { line -> line.map { it.text to it.code } },
        )
        // A long identifier hard-splits by character at the
        // courier advance: 66pt / (0.6em * 11pt) = 10 glyphs.
        val split = wrapPrintText(
            PrintText.code("i".repeat(20)), 66.0, 11.0,
            bold = false, serif = false,
        )
        assertEquals(
            listOf("i".repeat(10), "i".repeat(10)),
            split.map { line -> line.single().text },
        )
        assertTrue(split.all { line -> line.single().code })
        // A word spanning prose/code boundaries hard-splits
        // keeping each segment's kind.
        val mixed = wrapPrintText(
            rich("foo`barbazqux`end"), 40.0, 11.0,
            bold = false, serif = false,
        )
        assertEquals(
            listOf(
                listOf("foo" to false, "bar" to true),
                listOf("bazqux" to true),
                listOf("end" to false),
            ),
            mixed.map { line -> line.map { it.text to it.code } },
        )
        // A span authored across lines is two mono lines.
        val multiline = wrapPrintText(
            PrintText.code("one\ntwo"), 200.0, 11.0,
            bold = false, serif = false,
        )
        assertEquals(
            listOf("one", "two"),
            multiline.map { line -> line.single().text },
        )
        assertTrue(multiline.all { line -> line.single().code })
        // No code span: plain pagination is exactly wrapText.
        assertEquals(
            wrapText(
                "alpha beta gamma delta", 60.0, 11.0,
                bold = false, serif = false,
            ),
            wrapPrintText(
                PrintText.plain("alpha beta gamma delta"), 60.0,
                11.0, bold = false, serif = false,
            ).map { line -> line.joinToString("") { it.text } },
        )
        // A caller-injected measurer owns code widths too.
        val unitMeasurer = object : PrintTextMeasurer {
            override fun widthPt(
                text: String,
                fontSizePt: Double,
                bold: Boolean,
                serif: Boolean,
            ): Double = text.length * fontSizePt
        }
        val custom = wrapPrintText(
            PrintText.code("iiii"), 200.0, 11.0,
            bold = false, serif = false, measurer = unitMeasurer,
        ).single().single()
        assertEquals(44.0, custom.widthPt, 0.001)
    }

    // ------------------------------------------------ pagination

    @Test
    fun `pagination places code mono upright at measured offsets`() {
        val texts = placed(
            listOf(
                PrintBlock.Paragraph(
                    rich("Use `iiii` now"),
                    italic = true,
                ),
            ),
        ).filter { it.text.isNotBlank() }
        assertEquals(
            listOf("Use ", "iiii", " now"),
            texts.map { it.text },
        )
        assertEquals(
            listOf(false, true, false),
            texts.map { it.mono },
        )
        // Code stays upright inside an italic paragraph.
        assertEquals(
            listOf(true, false, true),
            texts.map { it.italic },
        )
        assertTrue(texts.all { it.yPt == texts[0].yPt })
        assertTrue(texts.all { it.fontSizePt == 11.0 })
        // Runs sit at their measured offsets: prose priced
        // proportionally, the span at 0.6em per glyph.
        assertEquals(
            ApproxTextMeasurer.widthPt("Use ", 11.0, false, false),
            texts[1].xPt - texts[0].xPt,
            0.001,
        )
        assertEquals(
            4 * 0.6 * 11.0,
            texts[2].xPt - texts[1].xPt,
            0.001,
        )

        // A heading's span is bold mono at the heading size.
        val heading = placed(
            listOf(PrintBlock.Heading(2, rich("Head `code`"))),
        ).filter { it.text.isNotBlank() }
        val headingCode = heading.single { it.mono }
        assertEquals("code", headingCode.text)
        assertTrue(headingCode.bold)
        assertEquals(11.0 * 1.3, headingCode.fontSizePt, 0.001)
    }

    @Test
    fun `every block kind paginates its spans as mono runs`() {
        val blocks = listOf(
            PrintBlock.Bullet(rich("item `bulletCode`")),
            PrintBlock.Callout(
                title = rich("Title `titleCode`"),
                text = rich("body `calloutCode`"),
            ),
            PrintBlock.Table(
                columns = listOf(rich("H `headCode`")),
                rows = listOf(listOf(rich("c `cellCode`"))),
            ),
            PrintBlock.QuestionBlock(
                number = 1,
                prompt = rich("Pick `promptCode`"),
                options = listOf(rich("opt `optionCode`")),
                wordBank = listOf(rich("bank `bankCode`")),
                matchLeft = listOf(rich("left `leftCode`")),
                matchRight = listOf(rich("right `rightCode`")),
            ),
            PrintBlock.AnswerKeyEntry(
                number = 1,
                answer = rich("ans `answerCode`"),
                explanation = rich("why `whyCode`"),
            ),
            PrintBlock.Flashcard(
                front = rich("front `frontCode`"),
                back = rich("back `backCode`"),
            ),
        )
        val monoTexts = placed(blocks)
            .filter { it.mono }
            .map { it.text }
        assertEquals(
            setOf(
                "bulletCode", "titleCode", "calloutCode",
                "headCode", "cellCode", "promptCode",
                "optionCode", "bankCode", "leftCode",
                "rightCode", "answerCode", "whyCode",
                "frontCode", "backCode",
            ),
            monoTexts.toSet(),
        )
        assertEquals(14, monoTexts.size)
    }

    @Test
    fun `code heavy paragraph wraps inside the column`() {
        val markdown =
            ("illuminating `iiiiiiii` little `llll` lists ")
                .repeat(30)
        val pages = PrintPaginator.paginate(
            document(
                listOf(PrintBlock.Paragraph(rich(markdown))),
            ),
            options,
        )
        val texts = pages.flatMap { it.texts }
            .filter { it.text.isNotBlank() }
        // Every span survives whole; none hard-splits or drops.
        val mono = texts.filter { it.mono }
        assertEquals(60, mono.size)
        assertTrue(
            mono.all { it.text == "iiiiiiii" || it.text == "llll" },
        )
        // Each placed line fits the column at the widths its
        // faces actually advance.
        val geometry = options.geometry()
        val columnWidth = options.columnWidthPt(geometry)
        for ((_, line) in texts.groupBy { it.yPt }) {
            val measured = line.sumOf { run ->
                val measurer = if (run.mono) {
                    MonoApproxTextMeasurer
                } else {
                    ApproxTextMeasurer
                }
                measurer.widthPt(
                    run.text, run.fontSizePt, run.bold, false,
                )
            }
            assertTrue(
                line.joinToString("") { it.text },
                measured <= columnWidth + 0.001,
            )
            assertTrue(
                line.minOf { it.xPt } + measured <=
                    geometry.marginLeftPt + columnWidth + 0.001,
            )
        }
        // Courier pricing wraps earlier than the same words
        // set entirely in the proportional face.
        val plainLines = placed(
            listOf(
                PrintBlock.Paragraph(
                    PrintText.plain(rich(markdown).plainText),
                ),
            ),
        ).filter { it.text.isNotBlank() }
            .map { it.yPt }.distinct().size
        val richLines = texts.map { it.yPt }.distinct().size
        assertTrue(
            "$richLines vs plain $plainLines",
            richLines > plainLines,
        )
    }

    @Test
    fun `mono document and mono theme price prose and code alike`() {
        val blocks = listOf(
            PrintBlock.Paragraph(rich("Use `iiii` now")),
        )
        for (
            printOptions in listOf(
                options.copy(typeface = PaperTypeface.MONO),
                options.copy(
                    typeface = PaperTypeface.THEME,
                    docThemeId = "terminal",
                ),
            )
        ) {
            val texts = placed(blocks, printOptions)
                .filter { it.text.isNotBlank() }
            assertEquals(
                listOf(false, true, false),
                texts.map { it.mono },
            )
            // The prose before the span now advances at the
            // courier width too: 4 glyphs * 0.6em * 11pt.
            assertEquals(
                4 * 0.6 * 11.0,
                texts[1].xPt - texts[0].xPt,
                0.001,
            )
            // And the PDF needs no extra Courier family: the
            // document face already is Courier (F1).
            val rendered = pdf(blocks, printOptions)
            assertTrue(rendered.contains("/BaseFont /Courier"))
            assertFalse(rendered.contains("/F6 "))
            assertTrue(
                Regex("""/F1 11 Tf [^)]*\(iiii\) Tj""")
                    .containsMatchIn(rendered),
            )
        }
        // Serif prose is priced at the serif factor while the
        // span keeps the courier advance.
        val serifTexts = placed(
            blocks,
            options.copy(typeface = PaperTypeface.SERIF),
        ).filter { it.text.isNotBlank() }
        assertEquals(
            ApproxTextMeasurer.widthPt("Use ", 11.0, false, true),
            serifTexts[1].xPt - serifTexts[0].xPt,
            0.001,
        )
        assertEquals(
            4 * 0.6 * 11.0,
            serifTexts[2].xPt - serifTexts[1].xPt,
            0.001,
        )
    }

    @Test
    fun `quoted code keeps foreground upright in pagination and docx`() {
        val blocks = PrintDocumentBuilders.markdownToBlocks(
            "> ## Inside\n> quoted `quoteCode` prose",
        )
        val texts = placed(blocks).filter { it.text.isNotBlank() }
        val code = texts.single { it.mono }
        assertEquals("quoteCode", code.text)
        assertFalse(code.italic)
        // Classic theme ink, not the quote muted colour.
        assertEquals("#1b1610", code.colorHex)
        val prose = texts.single { it.text == "quoted " }
        assertTrue(prose.italic)
        assertEquals("#6b5d4f", prose.colorHex)

        // DOCX agrees: the Consolas run carries no muted
        // colour and no italic; the prose run carries both.
        val xml = documentXml(blocks)
        assertTrue(xml, xml.contains(consolasRun("quoteCode")))
        assertTrue(xml.contains("<w:color w:val=\"6B5D4F\"/>"))
        assertTrue(xml.contains("<w:i/>"))
    }

    // ------------------------------------------------ PDF Courier

    @Test
    fun `pdf sets inline code in courier whatever the document face`() {
        val blocks = listOf(
            PrintBlock.Paragraph(rich("Use `println` now")),
        )
        val sans = pdf(blocks)
        assertTrue(sans.contains("/BaseFont /Helvetica"))
        assertTrue(sans.contains("/BaseFont /Courier"))
        // Prose in F1 (Helvetica), the span in F6 (Courier).
        assertTrue(
            Regex("""/F1 11 Tf [^)]*\(Use \) Tj""")
                .containsMatchIn(sans),
        )
        assertTrue(
            Regex("""/F6 11 Tf [^)]*\(println\) Tj""")
                .containsMatchIn(sans),
        )

        val serif = pdf(
            blocks,
            options.copy(typeface = PaperTypeface.SERIF),
        )
        assertTrue(serif.contains("/BaseFont /Times-Roman"))
        assertTrue(serif.contains("/BaseFont /Courier"))
        assertTrue(
            Regex("""/F6 11 Tf [^)]*\(println\) Tj""")
                .containsMatchIn(serif),
        )

        // No span, no Courier family is embedded at all.
        val plain = pdf(
            listOf(PrintBlock.Paragraph("Use println now")),
        )
        assertFalse(plain.contains("/Courier"))
        assertFalse(plain.contains("/F6 "))
    }

    @Test
    fun `pdf courier weight and slant follow the run`() {
        // Bold heading span: Courier-Bold (F7) at heading size.
        val heading = pdf(
            listOf(
                PrintBlock.Heading(2, rich("Head `boldCode`")),
            ),
        )
        assertTrue(heading.contains("/BaseFont /Courier-Bold"))
        assertTrue(
            Regex("""/F7 14\.3 Tf [^)]*\(boldCode\) Tj""")
                .containsMatchIn(heading),
        )
        // An italic paragraph's span stays upright Courier
        // (F6), never Courier-Oblique (F8).
        val italic = pdf(
            listOf(
                PrintBlock.Paragraph(
                    rich("soft `uprightCode` soft"),
                    italic = true,
                ),
            ),
        )
        assertTrue(
            Regex("""/F6 11 Tf [^)]*\(uprightCode\) Tj""")
                .containsMatchIn(italic),
        )
        assertFalse(
            Regex("""/F8 [0-9.]+ Tf""").containsMatchIn(italic),
        )

        // Directly placed mono runs take the matching member
        // of the Courier family, and right alignment centres
        // on the courier width (42 + 400 - 4*0.6*11 = 415.6).
        fun monoText(
            text: String,
            bold: Boolean = false,
            italic: Boolean = false,
            align: PlacedAlign = PlacedAlign.LEFT,
        ) = PlacedText(
            text = text,
            xPt = 42.0, yPt = 42.0, widthPt = 400.0,
            fontSizePt = 11.0, bold = bold, italic = italic,
            align = align, mono = true,
        )
        val page = PrintPage(
            number = 1,
            totalPages = 1,
            geometry = PaperGeometry(
                widthPt = 595.0,
                heightPt = 842.0,
                margins = PrintMarginsMm(15.0, 15.0, 15.0, 15.0),
            ),
            texts = listOf(
                monoText("italCode", italic = true),
                monoText("bothCode", bold = true, italic = true),
                monoText("iiii", align = PlacedAlign.RIGHT),
            ),
            rects = emptyList(),
            rules = emptyList(),
        )
        val rendered = PdfGenerator
            .render(listOf(page), "Code", options)
            .toString(Charsets.ISO_8859_1)
        assertTrue(
            Regex("""/F8 11 Tf [^)]*\(italCode\) Tj""")
                .containsMatchIn(rendered),
        )
        assertTrue(
            Regex("""/F9 11 Tf [^)]*\(bothCode\) Tj""")
                .containsMatchIn(rendered),
        )
        assertTrue(rendered, rendered.contains("415.6 "))
        assertTrue(
            Regex("""/F6 11 Tf [^)]*\(iiii\) Tj""")
                .containsMatchIn(rendered),
        )
    }

    @Test
    fun `pdf code is verbatim latex beside prose math`() {
        // The span prints its source; the prose math beside
        // it is read as a glyph in the embedded math font.
        val rendered = pdf(
            listOf(
                PrintBlock.Paragraph(
                    rich("Code `\\alpha` and math \$\\alpha\$ end"),
                ),
            ),
        )
        assertTrue(rendered, rendered.contains("(\\\\alpha) Tj"))
        assertTrue(rendered.contains("/F5 "))
        assertFalse(rendered.contains("(alpha) Tj"))
        // A fraction in code is not read as (a)/(b).
        val fraction = pdf(
            listOf(
                PrintBlock.Paragraph(rich("`\\frac{a}{b}`")),
            ),
        )
        assertTrue(
            fraction,
            fraction.contains("(\\\\frac{a}{b}) Tj"),
        )
        assertFalse(fraction.contains("\\(a\\)/\\(b\\)"))
        // Dollar delimiters inside a span print literally.
        val dollars = pdf(
            listOf(PrintBlock.Paragraph(rich("`\$x\$`"))),
        )
        assertTrue(dollars, dollars.contains("(\$x\$) Tj"))
        // PDF literal escaping still applies to code text.
        val escaped = pdf(
            listOf(PrintBlock.Paragraph(rich("`a(b)\\c`"))),
        )
        assertTrue(escaped, escaped.contains("(a\\(b\\)\\\\c) Tj"))
    }

    // ------------------------------------------------ DOCX Consolas

    @Test
    fun `docx sets inline code in consolas whatever the document face`() {
        val blocks = listOf(
            PrintBlock.Paragraph(rich("Use `println` now")),
        )
        val sans = docxEntries(blocks)
        val sansXml = sans.getValue("word/document.xml")
        assertTrue(sansXml, sansXml.contains(consolasRun("println")))
        // The prose run carries no run properties at all.
        assertTrue(
            sansXml.contains(
                "<w:r><w:t xml:space=\"preserve\">Use </w:t></w:r>",
            ),
        )
        assertTrue(
            sans.getValue("word/styles.xml").contains("Calibri"),
        )
        assertFalse(sansXml.contains("Calibri"))

        val serif = docxEntries(
            blocks,
            options.copy(typeface = PaperTypeface.SERIF),
        )
        assertTrue(
            serif.getValue("word/styles.xml").contains("Georgia"),
        )
        assertTrue(
            serif.getValue("word/document.xml")
                .contains(consolasRun("println")),
        )

        // No span, no Consolas anywhere in the document body.
        val plainXml = documentXml(
            listOf(PrintBlock.Paragraph("Use println now")),
        )
        assertFalse(plainXml.contains("Consolas"))

        // Heading span: Consolas (the style carries the bold).
        val headingXml = documentXml(
            listOf(
                PrintBlock.Heading(2, rich("Head `headCode`")),
            ),
        )
        assertTrue(headingXml.contains(consolasRun("headCode")))
        // Bold callout title: Consolas plus bold on the run.
        val calloutXml = documentXml(
            listOf(
                PrintBlock.Callout(
                    title = rich("Title `titleCode`"),
                    text = rich("body"),
                ),
            ),
        )
        assertTrue(
            calloutXml,
            calloutXml.contains(
                "<w:r><w:rPr><w:rFonts w:ascii=\"Consolas\" " +
                    "w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/>" +
                    "<w:b/></w:rPr><w:t xml:space=\"preserve\">" +
                    "titleCode</w:t></w:r>",
            ),
        )
        // Italic paragraph: prose italic, span upright.
        val italicXml = documentXml(
            listOf(
                PrintBlock.Paragraph(
                    rich("soft `uprightCode` soft"),
                    italic = true,
                ),
            ),
        )
        assertTrue(italicXml.contains("<w:i/>"))
        assertTrue(italicXml.contains(consolasRun("uprightCode")))
    }

    @Test
    fun `docx every block kind sets its spans in consolas`() {
        val blocks = listOf(
            PrintBlock.Bullet(rich("item `bulletCode`")),
            PrintBlock.Callout(
                title = rich("Title `titleCode`"),
                text = rich("body `calloutCode`"),
            ),
            PrintBlock.Table(
                columns = listOf(rich("H `headCode`")),
                rows = listOf(listOf(rich("c `cellCode`"))),
            ),
            PrintBlock.QuestionBlock(
                number = 1,
                prompt = rich("Pick `promptCode`"),
                options = listOf(rich("opt `optionCode`")),
                wordBank = listOf(rich("bank `bankCode`")),
                matchLeft = listOf(rich("left `leftCode`")),
                matchRight = listOf(rich("right `rightCode`")),
            ),
            PrintBlock.AnswerKeyEntry(
                number = 1,
                answer = rich("ans `answerCode`"),
                explanation = rich("why `whyCode`"),
            ),
            PrintBlock.Flashcard(
                front = rich("front `frontCode`"),
                back = rich("back `backCode`"),
            ),
        )
        val xml = documentXml(blocks)
        // Each span is one Consolas run (three font slots);
        // fourteen spans, no prose run in Consolas.
        assertEquals(14 * 3, xml.split("Consolas").size - 1)
        for (
            code in listOf(
                "bulletCode", "calloutCode", "cellCode",
                "promptCode", "optionCode", "bankCode",
                "leftCode", "rightCode", "answerCode",
                "whyCode", "backCode",
            )
        ) {
            assertTrue(code, xml.contains(consolasRun(code)))
        }
        // Callout title, table header and card front are
        // bold contexts: Consolas plus bold on the run.
        for (
            code in listOf("titleCode", "headCode", "frontCode")
        ) {
            assertTrue(code, xml.contains(consolasBoldRun(code)))
        }
    }

    @Test
    fun `docx code is verbatim escaped spaced and broken`() {
        // XML escaping applies; the double space is preserved
        // under xml:space="preserve".
        val escaped = documentXml(
            listOf(
                PrintBlock.Paragraph(
                    PrintText.of(
                        listOf(
                            PrintTextRun("a "),
                            PrintTextRun(
                                "x < y & z > w  q",
                                code = true,
                            ),
                            PrintTextRun(" b"),
                        ),
                    ),
                ),
            ),
        )
        assertTrue(
            escaped,
            escaped.contains(
                consolasRun("x &lt; y &amp; z &gt; w  q"),
            ),
        )
        // A newline inside a span is a real break between
        // two Consolas runs.
        val broken = documentXml(
            listOf(
                PrintBlock.Paragraph(PrintText.code("one\ntwo")),
            ),
        )
        assertTrue(
            broken,
            broken.contains(
                consolasRun("one") + "<w:r><w:br/></w:r>" +
                    consolasRun("two"),
            ),
        )
        // LaTeX-looking code stays source text in DOCX too.
        val latex = documentXml(
            listOf(
                PrintBlock.Paragraph(
                    rich("`\\alpha` and \$\\alpha\$"),
                ),
            ),
        )
        assertTrue(latex.contains(consolasRun("\\alpha")))
        assertTrue(latex.contains("\$\\alpha\$"))
    }

    // ------------------------------------------------ flattened / preview

    @Test
    fun `placed mono flag is the flattened and preview contract`() {
        // FlattenedPdf, PrintTextRasterizer and the Compose
        // preview all pick their monospace face from
        // PlacedText.mono (Typeface.MONOSPACE /
        // FontFamily.Monospace) and draw the run text
        // verbatim; that drawing is Android/Compose code, so
        // the JVM pins the placed runs they consume, plus the
        // preview's line merge reading them as one line.
        val pages = PrintPaginator.paginate(
            document(
                listOf(
                    PrintBlock.Paragraph(
                        rich("Use `println` now"),
                    ),
                ),
            ),
            options,
        )
        val texts = pages.single().texts
            .filter { it.text.isNotBlank() }
        assertEquals(
            listOf(
                "Use " to false,
                "println" to true,
                " now" to false,
            ),
            texts.map { it.text to it.mono },
        )
        assertEquals(
            listOf("Use println now"),
            previewPlacedLines(texts),
        )

        // Flashcard sheets (fronts and mirrored backs) place
        // the same mono runs inside their cells.
        val cardTexts = placed(
            listOf(
                PrintBlock.Flashcard(
                    front = rich("front `frontCode`"),
                    back = rich("back `backCode`"),
                ),
            ),
            options.copy(deckPrintMode = DeckPrintMode.FLASHCARDS),
            kind = PrintDocumentKind.DECK,
        )
        assertEquals(
            setOf("frontCode", "backCode"),
            cardTexts.filter { it.mono }.map { it.text }.toSet(),
        )

        // Two-column flow keeps every span mono and inside
        // the sheet.
        val twoColumn = placed(
            listOf(
                PrintBlock.Paragraph(
                    rich(
                        "word `codeOne` word `codeTwo` ".repeat(20),
                    ),
                ),
            ),
            options.copy(columns = 2),
        )
        val geometry = options.geometry()
        val mono = twoColumn.filter { it.mono }
        assertEquals(40, mono.size)
        for (run in mono) {
            val width = MonoApproxTextMeasurer.widthPt(
                run.text, run.fontSizePt, run.bold, false,
            )
            assertTrue(
                run.text,
                run.xPt + width <=
                    geometry.marginLeftPt +
                    geometry.contentWidthPt + 0.001,
            )
        }
    }
}
