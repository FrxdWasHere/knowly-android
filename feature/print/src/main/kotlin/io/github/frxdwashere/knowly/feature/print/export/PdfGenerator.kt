package io.github.frxdwashere.knowly.feature.print.export

import io.github.frxdwashere.knowly.feature.print.layout.ApproxTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.PlacedAlign
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Real PDF 1.4 generation with no Android dependency, so unit tests
 * produce and verify actual files. Uses the PDF core fonts (Helvetica /
 * Times / Courier families) with WinAnsi encoding; characters outside
 * WinAnsi are transliterated where a close equivalent exists and replaced
 * otherwise — text is never silently dropped without a placeholder.
 *
 * Every page paints its doc theme's light paper background first:
 * printed output is always a light sheet, whatever the app theme.
 */
object PdfGenerator {

    fun generate(document: PrintDocument, options: PrintOptions): ByteArray {
        val pages = PrintPaginator.paginate(document, options)
        return render(pages, document.title, options, document.themeId)
    }

    fun render(
        pages: List<PrintPage>,
        title: String,
        options: PrintOptions,
        documentThemeId: String? = null,
    ): ByteArray {
        require(pages.isNotEmpty()) { "Nothing to print" }
        val theme = options.resolvedDocTheme(documentThemeId)
        val serif = options.typeface == PaperTypeface.SERIF ||
            (options.typeface == PaperTypeface.THEME &&
                theme.typeface == PaperTypeface.SERIF)
        val mono = options.typeface == PaperTypeface.MONO ||
            (options.typeface == PaperTypeface.THEME &&
                theme.typeface == PaperTypeface.MONO)

        // Object layout: 1 catalog, 2 pages, 3-6 fonts, then per page:
        // page object + content stream. Info object last.
        val objects = mutableListOf<ByteArray>()
        fun addObject(body: ByteArray): Int {
            objects += body
            return objects.size // 1-based object number
        }
        fun addTextObject(text: String): Int = addObject(text.toByteArray(Charsets.ISO_8859_1))

        val catalogId = 1
        val pagesId = 2
        val fontRegular = 3
        val fontBold = 4
        val fontItalic = 5
        val fontBoldItalic = 6
        // Placeholders replaced once page object ids are known.
        repeat(6) { addTextObject("") }

        val pageIds = mutableListOf<Int>()
        for (page in pages) {
            val content = contentStream(page, serif, mono)
            val contentId = addObject(
                "<< /Length ${content.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1) +
                    content + "\nendstream".toByteArray(Charsets.ISO_8859_1),
            )
            val pageId = addTextObject(
                "<< /Type /Page /Parent $pagesId 0 R " +
                    "/MediaBox [0 0 ${fmt(page.geometry.widthPt)} ${fmt(page.geometry.heightPt)}] " +
                    "/Resources << /Font << /F1 $fontRegular 0 R /F2 $fontBold 0 R " +
                    "/F3 $fontItalic 0 R /F4 $fontBoldItalic 0 R >> >> " +
                    "/Contents $contentId 0 R >>",
            )
            pageIds += pageId
        }
        val infoId = addTextObject(
            "<< /Title (${escapePdfText(title)}) /Creator (Knowly) /Producer (Knowly) >>",
        )

        objects[catalogId - 1] =
            "<< /Type /Catalog /Pages $pagesId 0 R >>".toByteArray(Charsets.ISO_8859_1)
        objects[pagesId - 1] = (
            "<< /Type /Pages /Kids [" +
                pageIds.joinToString(" ") { "$it 0 R" } +
                "] /Count ${pageIds.size} >>"
            ).toByteArray(Charsets.ISO_8859_1)
        val family = when {
            mono -> listOf("Courier", "Courier-Bold", "Courier-Oblique", "Courier-BoldOblique")
            serif -> listOf("Times-Roman", "Times-Bold", "Times-Italic", "Times-BoldItalic")
            else -> listOf("Helvetica", "Helvetica-Bold", "Helvetica-Oblique", "Helvetica-BoldOblique")
        }
        family.forEachIndexed { index, baseFont ->
            objects[fontRegular + index - 1] = (
                "<< /Type /Font /Subtype /Type1 /BaseFont /$baseFont " +
                    "/Encoding /WinAnsiEncoding >>"
                ).toByteArray(Charsets.ISO_8859_1)
        }

        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n%âãÏÓ\n".toByteArray(Charsets.ISO_8859_1))
        val offsets = IntArray(objects.size + 1)
        objects.forEachIndexed { index, body ->
            offsets[index + 1] = out.size()
            out.write("${index + 1} 0 obj\n".toByteArray(Charsets.ISO_8859_1))
            out.write(body)
            out.write("\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        }
        val xrefStart = out.size()
        val xref = StringBuilder()
        xref.append("xref\n0 ${objects.size + 1}\n")
        xref.append("0000000000 65535 f \n")
        for (i in 1..objects.size) {
            xref.append("%010d 00000 n \n".format(Locale.US, offsets[i]))
        }
        xref.append(
            "trailer\n<< /Size ${objects.size + 1} /Root $catalogId 0 R " +
                "/Info $infoId 0 R >>\nstartxref\n$xrefStart\n%%EOF\n",
        )
        out.write(xref.toString().toByteArray(Charsets.ISO_8859_1))
        return out.toByteArray()
    }

    private fun contentStream(page: PrintPage, serif: Boolean, mono: Boolean): ByteArray {
        val height = page.geometry.heightPt
        val sb = StringBuilder()
        // Always-light paper.
        val (pr, pg, pb) = rgb(page.paperHex)
        sb.append("${fmt(pr)} ${fmt(pg)} ${fmt(pb)} rg\n")
        sb.append(
            "0 0 ${fmt(page.geometry.widthPt)} ${fmt(height)} re f\n",
        )
        for (rect in page.rects) {
            val y = height - rect.yPt - rect.heightPt
            rect.fillHex?.let { fill ->
                val (r, g, b) = rgb(fill)
                sb.append("${fmt(r)} ${fmt(g)} ${fmt(b)} rg\n")
                sb.append(
                    "${fmt(rect.xPt)} ${fmt(y)} ${fmt(rect.widthPt)} ${fmt(rect.heightPt)} re f\n",
                )
            }
            rect.strokeHex?.let { stroke ->
                val (r, g, b) = rgb(stroke)
                sb.append("${fmt(r)} ${fmt(g)} ${fmt(b)} RG\n")
                sb.append("${fmt(rect.strokeWidthPt)} w\n")
                sb.append(
                    "${fmt(rect.xPt)} ${fmt(y)} ${fmt(rect.widthPt)} ${fmt(rect.heightPt)} re S\n",
                )
            }
        }
        for (rule in page.rules) {
            val (r, g, b) = rgb(rule.colorHex)
            sb.append("${fmt(r)} ${fmt(g)} ${fmt(b)} RG\n")
            sb.append("${fmt(rule.widthPt)} w\n")
            sb.append(
                "${fmt(rule.x1Pt)} ${fmt(height - rule.y1Pt)} m " +
                    "${fmt(rule.x2Pt)} ${fmt(height - rule.y2Pt)} l S\n",
            )
        }
        for (text in page.texts) {
            if (text.text.isEmpty()) continue
            val font = when {
                text.bold && text.italic -> "F4"
                text.bold -> "F2"
                text.italic -> "F3"
                else -> "F1"
            }
            val textWidth = ApproxTextMeasurer.widthPt(
                text.text, text.fontSizePt, text.bold, serif,
            )
            val x = when (text.align) {
                PlacedAlign.LEFT -> text.xPt
                PlacedAlign.CENTER -> text.xPt + (text.widthPt - textWidth) / 2
                PlacedAlign.RIGHT -> text.xPt + text.widthPt - textWidth
            }
            // Placed y is the top of the line; baseline sits ~0.8em below.
            val baseline = height - text.yPt - text.fontSizePt * 0.85
            val (r, g, b) = rgb(text.colorHex)
            sb.append("BT /$font ${fmt(text.fontSizePt)} Tf ")
            sb.append("${fmt(r)} ${fmt(g)} ${fmt(b)} rg ")
            sb.append("${fmt(x)} ${fmt(baseline)} Td (${escapePdfText(text.text)}) Tj ET\n")
        }
        return sb.toString().toByteArray(Charsets.ISO_8859_1)
    }

    /** Hex colour → 0–1 RGB triple. */
    fun rgb(hex: String): Triple<Double, Double, Double> {
        val raw = hex.trim().removePrefix("#")
        val value = raw.toLongOrNull(16) ?: return Triple(0.0, 0.0, 0.0)
        val (r, g, b) = when (raw.length) {
            3 -> Triple(
                ((value shr 8) and 0xF).toInt() * 17,
                ((value shr 4) and 0xF).toInt() * 17,
                (value and 0xF).toInt() * 17,
            )
            6, 8 -> Triple(
                ((value shr 16) and 0xFF).toInt(),
                ((value shr 8) and 0xFF).toInt(),
                (value and 0xFF).toInt(),
            )
            else -> Triple(0, 0, 0)
        }
        return Triple(r / 255.0, g / 255.0, b / 255.0)
    }

    /**
     * Escape a string for a PDF literal in WinAnsi: parentheses/backslash
     * escaped, common Unicode punctuation mapped to WinAnsi equivalents,
     * anything else replaced with `?` (visible, never silent corruption).
     */
    fun escapePdfText(text: String): String {
        val sb = StringBuilder()
        for (ch in text) {
            when {
                ch == '(' || ch == ')' || ch == '\\' -> sb.append('\\').append(ch)
                ch == '\n' || ch == '\r' -> sb.append(' ')
                ch.code in 0x20..0x7E -> sb.append(ch)
                ch.code in 0xA0..0xFF -> sb.append('\\').append(ch.code.toString(8))
                else -> sb.append(
                    when (ch) {
                        '‘', '’' -> "'"
                        '“', '”' -> "\""
                        '–' -> "\\226"
                        '—' -> "\\227"
                        '•' -> "\\225"
                        '…' -> "\\205"
                        '→' -> "->"
                        '×' -> "\\327"
                        '÷' -> "\\367"
                        '≤' -> "<="
                        '≥' -> ">="
                        '≠' -> "!="
                        '✓' -> "[x]"
                        else -> "?"
                    },
                )
            }
        }
        return sb.toString()
    }

    private fun fmt(value: Double): String =
        "%.2f".format(Locale.US, value).trimEnd('0').trimEnd('.').ifEmpty { "0" }
}
