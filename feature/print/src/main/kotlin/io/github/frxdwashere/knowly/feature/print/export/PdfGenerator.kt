package io.github.frxdwashere.knowly.feature.print.export

import io.github.frxdwashere.knowly.feature.print.layout.ApproxTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.PlacedAlign
import io.github.frxdwashere.knowly.feature.print.layout.PlacedText
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintImageFormat
import io.github.frxdwashere.knowly.feature.print.model.PrintImageRaster
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Real PDF 1.4 generation with no Android dependency, so unit tests
 * produce and verify actual files. Uses the PDF core fonts (Helvetica /
 * Times / Courier families) with WinAnsi encoding — the Android
 * counterpart of web's vector PDF (#112): it never refuses a document
 * and never silently garbles or drops text. Characters outside
 * WinAnsi are transliterated where a readable equivalent exists
 * (Greek letter names, math symbols, peso, LaTeX commands); anything
 * else (CJK, emoji, other scripts) is rasterized with device fonts
 * by the Android layer and embedded as a transparent image XObject
 * per placed line ([RasterTextRun], web #112 device-font faces);
 * only a caller that supplies no raster for such a line gets the
 * visible `?` placeholder, never silent corruption. Long content
 * flows across pages in pagination instead of clipping, so there is
 * no clipped-content banner to show (#111).
 *
 * Every page paints its doc theme's light paper background first:
 * printed output is always a light sheet, whatever the app theme.
 */
object PdfGenerator {

    /**
     * One placed text line rasterized with device fonts because the
     * WinAnsi core fonts cannot carry it (CJK, emoji, other scripts).
     * [raster] is transparent (alpha plane) so the line sits on any
     * paper/callout fill; [widthPt]/[heightPt] are its printed size,
     * [baselineFromTopPt] the distance from the bitmap top to the
     * text baseline, and [xOffsetPt] shifts the bitmap so the glyph
     * origin (not the padded bitmap edge) aligns with the placed x.
     */
    data class RasterTextRun(
        val raster: PrintImageRaster,
        val widthPt: Double,
        val heightPt: Double,
        val baselineFromTopPt: Double,
        val xOffsetPt: Double = 0.0,
    )

    /**
     * True when [text] still has characters with no WinAnsi
     * equivalent after transliteration — those lines must be
     * device-rasterized or they print as `?`.
     */
    fun needsDeviceRaster(text: String): Boolean =
        transliterateForPdf(text).second > 0

    fun generate(
        document: PrintDocument,
        options: PrintOptions,
        images: Map<String, PreparedPrintImage> = emptyMap(),
        shouldContinue: () -> Boolean = { true },
    ): ByteArray {
        val pages = PrintPaginator.paginate(
            document, options, images = images,
        )
        return render(
            pages, document.title, options, document.themeId,
            images, shouldContinue,
        )
    }

    fun render(
        pages: List<PrintPage>,
        title: String,
        options: PrintOptions,
        documentThemeId: String? = null,
        images: Map<String, PreparedPrintImage> = emptyMap(),
        shouldContinue: () -> Boolean = { true },
        rasterText: Map<PlacedText, RasterTextRun> = emptyMap(),
    ): ByteArray {
        require(pages.isNotEmpty()) { "Nothing to print" }
        // Invalid geometry fails loudly instead of emitting a
        // corrupt file (#112); valid custom paper/margins are
        // honoured at exact nominal millimetres via geometry().
        for (page in pages) {
            val g = page.geometry
            require(
                g.widthPt.isFinite() && g.heightPt.isFinite() &&
                    g.widthPt > 0.0 && g.heightPt > 0.0,
            ) { "Invalid paper geometry" }
        }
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

        // Embedded figures: one XObject per distinct source in the
        // whole document (a repeated diagram embeds once), named
        // /Im0, /Im1, … in first-use order. A placed image whose
        // source was not prepared simply has no XObject and no
        // draw operator — pagination already drew its placeholder.
        val imageObjectIds = linkedMapOf<String, Int>()
        fun imageObjectId(image: PreparedPrintImage): Int =
            imageObjectIds.getOrPut(image.source) {
                addImageObject(image, ::addObject)
            }

        val runObjectIds = linkedMapOf<PlacedText, Int>()
        val pageIds = mutableListOf<Int>()
        for (page in pages) {
            // Huge decks: cancellable per sheet (#112).
            if (!shouldContinue()) {
                throw PdfCancelledException()
            }
            val pageImages = page.images
                .mapNotNull { placed -> images[placed.source] }
                // Embeddable only: JPEG as-is, PNG via its raster.
                // Anything else degrades to the placeholder figure
                // pagination drew, never a failed export.
                .filter {
                    it.format == PrintImageFormat.JPEG || it.raster != null
                }
                .distinctBy { it.source }
            // Resource names are page-local; object ids dedupe
            // document-wide via imageObjectId.
            val imageNames = pageImages.mapIndexed { index, image ->
                imageObjectId(image)
                image.source to "Im$index"
            }.toMap()
            // Device-rasterized non-WinAnsi lines on this sheet,
            // deduped by placed line; object ids dedupe document-wide.
            val pageRuns = page.texts.distinct()
                .mapNotNull { text -> rasterText[text]?.let { text to it } }
            val runNames = pageRuns.mapIndexed { index, (text, run) ->
                runObjectIds.getOrPut(text) {
                    addRasterObject(run.raster, ::addObject)
                }
                text to "Tx$index"
            }.toMap()
            val content = contentStream(
                page, serif, mono, imageNames, rasterText, runNames,
            )
            val contentId = addObject(
                "<< /Length ${content.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1) +
                    content + "\nendstream".toByteArray(Charsets.ISO_8859_1),
            )
            val xObjectEntries = pageImages.map { image ->
                "/${imageNames.getValue(image.source)} " +
                    "${imageObjectIds.getValue(image.source)} 0 R"
            } + pageRuns.map { (text, _) ->
                "/${runNames.getValue(text)} " +
                    "${runObjectIds.getValue(text)} 0 R"
            }
            val xObjects = if (xObjectEntries.isEmpty()) {
                ""
            } else {
                "/XObject << " + xObjectEntries.joinToString(" ") + " >> "
            }
            val pageId = addTextObject(
                "<< /Type /Page /Parent $pagesId 0 R " +
                    "/MediaBox [0 0 ${fmt(page.geometry.widthPt)} ${fmt(page.geometry.heightPt)}] " +
                    "/Resources << /Font << /F1 $fontRegular 0 R /F2 $fontBold 0 R " +
                    "/F3 $fontItalic 0 R /F4 $fontBoldItalic 0 R >> " +
                    xObjects + ">> " +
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

        return writePdf(objects, catalogId, infoId)
    }

    /** One flattened sheet: JPEG bytes plus its pixel dimensions. */
    data class FlattenedSheet(
        val jpeg: ByteArray,
        val widthPx: Int,
        val heightPx: Int,
    ) {
        override fun equals(other: Any?): Boolean =
            other is FlattenedSheet && widthPx == other.widthPx &&
                heightPx == other.heightPx && jpeg.contentEquals(other.jpeg)

        override fun hashCode(): Int =
            31 * (31 * widthPx + heightPx) + jpeg.contentHashCode()
    }

    /**
     * Flattened printer-safe PDF (#115): one JPEG image per sheet
     * and nothing else — no fonts, no transparency, no per-glyph
     * operators — so a printer RIP sees a single DCTDecode image
     * per page. Rasterizing the sheets is the caller's job (the
     * Android canvas layer); assembly stays pure and testable.
     */
    fun renderFlattened(
        pages: List<PrintPage>,
        title: String,
        sheets: List<FlattenedSheet>,
        shouldContinue: () -> Boolean = { true },
    ): ByteArray {
        require(pages.isNotEmpty()) { "Nothing to print" }
        require(sheets.size == pages.size) {
            "Flattened PDF needs one image per page"
        }
        val objects = mutableListOf<ByteArray>()
        fun addObject(body: ByteArray): Int {
            objects += body
            return objects.size
        }
        fun addTextObject(text: String): Int =
            addObject(text.toByteArray(Charsets.ISO_8859_1))

        val catalogId = 1
        val pagesId = 2
        repeat(2) { addTextObject("") }

        val pageIds = mutableListOf<Int>()
        pages.forEachIndexed { index, page ->
            if (!shouldContinue()) {
                throw PdfCancelledException()
            }
            val sheet = sheets[index]
            require(
                sheet.widthPx > 0 && sheet.heightPx > 0 &&
                    sheet.jpeg.size > 2 &&
                    sheet.jpeg[0] == 0xFF.toByte() &&
                    sheet.jpeg[1] == 0xD8.toByte(),
            ) { "Flattened sheet $index is not a JPEG image" }
            val imageId = addObject(
                (
                    "<< /Type /XObject /Subtype /Image " +
                        "/Width ${sheet.widthPx} /Height ${sheet.heightPx} " +
                        "/ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                        "/Filter /DCTDecode /Length ${sheet.jpeg.size} >>\n" +
                        "stream\n"
                    ).toByteArray(Charsets.ISO_8859_1) +
                    sheet.jpeg +
                    "\nendstream".toByteArray(Charsets.ISO_8859_1),
            )
            val content = (
                "q ${fmt(page.geometry.widthPt)} 0 0 " +
                    "${fmt(page.geometry.heightPt)} 0 0 cm /Im0 Do Q\n"
                ).toByteArray(Charsets.ISO_8859_1)
            val contentId = addObject(
                "<< /Length ${content.size} >>\nstream\n"
                    .toByteArray(Charsets.ISO_8859_1) +
                    content + "\nendstream".toByteArray(Charsets.ISO_8859_1),
            )
            pageIds += addTextObject(
                "<< /Type /Page /Parent $pagesId 0 R " +
                    "/MediaBox [0 0 ${fmt(page.geometry.widthPt)} " +
                    "${fmt(page.geometry.heightPt)}] " +
                    "/Resources << /XObject << /Im0 $imageId 0 R >> >> " +
                    "/Contents $contentId 0 R >>",
            )
        }
        val infoId = addTextObject(
            "<< /Title (${escapePdfText(title)}) /Creator (Knowly) " +
                "/Producer (Knowly) >>",
        )
        objects[catalogId - 1] =
            "<< /Type /Catalog /Pages $pagesId 0 R >>"
                .toByteArray(Charsets.ISO_8859_1)
        objects[pagesId - 1] = (
            "<< /Type /Pages /Kids [" +
                pageIds.joinToString(" ") { "$it 0 R" } +
                "] /Count ${pageIds.size} >>"
            ).toByteArray(Charsets.ISO_8859_1)
        return writePdf(objects, catalogId, infoId)
    }

    /** Serialize indirect objects with a classic xref table. */
    private fun writePdf(
        objects: List<ByteArray>,
        catalogId: Int,
        infoId: Int,
    ): ByteArray {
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

    /**
     * One image XObject: JPEG embeds as-is (DCTDecode); PNG embeds
     * its prepared raster losslessly (FlateDecode DeviceRGB, with a
     * grayscale /SMask when the source had transparency, composited
     * over the light paper). Returns the object id.
     */
    private fun addImageObject(
        image: PreparedPrintImage,
        addObject: (ByteArray) -> Int,
    ): Int {
        fun streamObject(dict: String, data: ByteArray): Int = addObject(
            ("<< $dict /Length ${data.size} >>\nstream\n")
                .toByteArray(Charsets.ISO_8859_1) + data +
                "\nendstream".toByteArray(Charsets.ISO_8859_1),
        )
        val raster = image.raster
        return if (image.format == PrintImageFormat.JPEG || raster == null) {
            // A PNG without a raster (should not happen from the
            // loader) still embeds its bytes under DCTDecode only
            // when they really are JPEG; otherwise the caller
            // treats the figure as unprepared. Guard by format:
            check(image.format == PrintImageFormat.JPEG) {
                "PNG print image is missing its PDF raster"
            }
            streamObject(
                "/Type /XObject /Subtype /Image " +
                    "/Width ${image.widthPx} /Height ${image.heightPx} " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                    "/Filter /DCTDecode",
                image.bytes,
            )
        } else {
            val smask = raster.alphaFlate?.let { alpha ->
                " /SMask " + streamObject(
                    "/Type /XObject /Subtype /Image " +
                        "/Width ${raster.widthPx} " +
                        "/Height ${raster.heightPx} " +
                        "/ColorSpace /DeviceGray " +
                        "/BitsPerComponent 8 /Filter /FlateDecode",
                    alpha,
                ) + " 0 R"
            } ?: ""
            streamObject(
                "/Type /XObject /Subtype /Image " +
                    "/Width ${raster.widthPx} /Height ${raster.heightPx} " +
                    "/ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                    "/Filter /FlateDecode$smask",
                raster.rgbFlate,
            )
        }
    }

    /** One transparent raster XObject (DeviceRGB + /SMask alpha). */
    private fun addRasterObject(
        raster: PrintImageRaster,
        addObject: (ByteArray) -> Int,
    ): Int {
        fun streamObject(dict: String, data: ByteArray): Int = addObject(
            ("<< $dict /Length ${data.size} >>\nstream\n")
                .toByteArray(Charsets.ISO_8859_1) + data +
                "\nendstream".toByteArray(Charsets.ISO_8859_1),
        )
        val smask = raster.alphaFlate?.let { alpha ->
            " /SMask " + streamObject(
                "/Type /XObject /Subtype /Image " +
                    "/Width ${raster.widthPx} " +
                    "/Height ${raster.heightPx} " +
                    "/ColorSpace /DeviceGray " +
                    "/BitsPerComponent 8 /Filter /FlateDecode",
                alpha,
            ) + " 0 R"
        } ?: ""
        return streamObject(
            "/Type /XObject /Subtype /Image " +
                "/Width ${raster.widthPx} /Height ${raster.heightPx} " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 " +
                "/Filter /FlateDecode$smask",
            raster.rgbFlate,
        )
    }

    private fun contentStream(
        page: PrintPage,
        serif: Boolean,
        mono: Boolean,
        imageNames: Map<String, String> = emptyMap(),
        rasterText: Map<PlacedText, RasterTextRun> = emptyMap(),
        runNames: Map<PlacedText, String> = emptyMap(),
    ): ByteArray {
        val height = page.geometry.heightPt
        val sb = StringBuilder()
        // Always-light paper.
        val (pr, pg, pb) = rgb(page.paperHex)
        sb.append("${fmt(pr)} ${fmt(pg)} ${fmt(pb)} rg\n")
        sb.append(
            "0 0 ${fmt(page.geometry.widthPt)} ${fmt(height)} re f\n",
        )
        // Embedded figures first, so their hairline border rects
        // (drawn below) stroke on top of the image edge.
        for (placed in page.images) {
            val name = imageNames[placed.source] ?: continue
            val y = height - placed.yPt - placed.heightPt
            sb.append(
                "q ${fmt(placed.widthPt)} 0 0 ${fmt(placed.heightPt)} " +
                    "${fmt(placed.xPt)} ${fmt(y)} cm /$name Do Q\n",
            )
        }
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
            val run = rasterText[text]
            val runName = runNames[text]
            if (run != null && runName != null) {
                // Device-rasterized line: same alignment/baseline
                // rules as vector text, drawn as an image XObject.
                val x = when (text.align) {
                    PlacedAlign.LEFT -> text.xPt
                    PlacedAlign.CENTER ->
                        text.xPt + (text.widthPt - run.widthPt) / 2
                    PlacedAlign.RIGHT ->
                        text.xPt + text.widthPt - run.widthPt
                } + run.xOffsetPt
                val topPt = text.yPt + text.fontSizePt * 0.85 -
                    run.baselineFromTopPt
                val y = height - topPt - run.heightPt
                sb.append(
                    "q ${fmt(run.widthPt)} 0 0 ${fmt(run.heightPt)} " +
                        "${fmt(x)} ${fmt(y)} cm /$runName Do Q\n",
                )
                continue
            }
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
     * Transliterate text the WinAnsi core fonts cannot carry into a
     * readable equivalent (#112): LaTeX commands first
     * (`\frac{a}{b}` -> `(a)/(b)`, `\sqrt{x}` -> `sqrt(x)`, Greek
     * commands -> names; currency `$5` is preserved, math `$x$`
     * delimiters drop), then Greek/math/peso characters. Returns
     * the text plus how many characters still had no equivalent
     * and became `?`.
     */
    fun transliterateForPdf(text: String): Pair<String, Int> {
        var out = text
        out = out.replace(LATEX_FRAC) { m ->
            "(${m.groupValues[1]})/(${m.groupValues[2]})"
        }
        out = out.replace(LATEX_SQRT) { m -> "sqrt(${m.groupValues[1]})" }
        out = out.replace(LATEX_COMMAND) { m ->
            LATEX_NAMES[m.groupValues[1]] ?: m.groupValues[1]
        }
        // Math delimiters drop; a lone currency amount keeps its $.
        out = out.replace(MATH_SPAN) { m -> m.groupValues[1] }
        out = out.replace("\\$", "$").replace("\\%", "%")
        var substituted = 0
        val sb = StringBuilder()
        for (ch in out) {
            val mapped = CHAR_MAP[ch]
            when {
                mapped != null -> sb.append(mapped)
                ch.code in 0x20..0x7E || ch.code in 0xA0..0xFF ||
                    ch == '\n' || ch == '\r' -> sb.append(ch)
                else -> {
                    sb.append('?')
                    substituted++
                }
            }
        }
        return sb.toString() to substituted
    }

    /**
     * Escape a string for a PDF literal in WinAnsi: transliterated
     * first (see [transliterateForPdf]), parentheses/backslash
     * escaped, WinAnsi punctuation as octal escapes.
     */
    fun escapePdfText(text: String): String {
        val (plain, _) = transliterateForPdf(text)
        val sb = StringBuilder()
        for (ch in plain) {
            when {
                ch == '(' || ch == ')' || ch == '\\' -> sb.append('\\').append(ch)
                ch == '\n' || ch == '\r' -> sb.append(' ')
                ch.code in 0x20..0x7E -> sb.append(ch)
                ch.code in 0xA0..0xFF -> sb.append('\\').append(ch.code.toString(8))
                // WinAnsi punctuation above U+00FF, as octal escapes.
                ch == '–' -> sb.append("\\226")
                ch == '—' -> sb.append("\\227")
                ch == '•' -> sb.append("\\225")
                ch == '…' -> sb.append("\\205")
                else -> sb.append('?')
            }
        }
        return sb.toString()
    }

    private val LATEX_FRAC = Regex("""\\[dt]?frac\{([^{}]*)\}\{([^{}]*)\}""")
    private val LATEX_SQRT = Regex("""\\sqrt(?:\[[^\]]*\])?\{([^{}]*)\}""")
    private val LATEX_COMMAND = Regex("""\\([a-zA-Z]+)""")
    private val MATH_SPAN = Regex("""\$([^$\n]+)\$""")

    private val LATEX_NAMES = mapOf(
        "alpha" to "alpha", "beta" to "beta", "gamma" to "gamma",
        "delta" to "delta", "epsilon" to "epsilon", "theta" to "theta",
        "lambda" to "lambda", "mu" to "mu", "pi" to "pi",
        "sigma" to "sigma", "phi" to "phi", "omega" to "omega",
        "Delta" to "Delta", "Sigma" to "Sigma", "Omega" to "Omega",
        "times" to "x", "div" to "/", "pm" to "+/-", "mp" to "-/+",
        "leq" to "<=", "geq" to ">=", "neq" to "!=", "approx" to "~",
        "infty" to "inf", "rightarrow" to "->", "leftarrow" to "<-",
        "Rightarrow" to "=>", "sum" to "sum", "int" to "integral",
        "cdot" to ".", "degree" to "deg", "circ" to "deg",
        "text" to "", "mathrm" to "", "mathbf" to "", "mathit" to "",
        "begin" to "", "end" to "", "left" to "", "right" to "",
    )

    /** Non-WinAnsi characters with a readable WinAnsi equivalent. */
    private val CHAR_MAP: Map<Char, String> = mapOf(
        '‘' to "'", '’' to "'", '“' to "\"", '”' to "\"",
        '–' to "–", '—' to "—", '•' to "•", '…' to "…",
        '→' to "->", '←' to "<-", '↔' to "<->", '⇒' to "=>",
        '×' to "×", '÷' to "÷", '≤' to "<=", '≥' to ">=",
        '≠' to "!=", '≈' to "~", '✓' to "[x]", '✔' to "[x]",
        '✗' to "[ ]", '✘' to "[ ]", '−' to "-", '·' to "·",
        '₱' to "PHP ", '∞' to "inf", '√' to "sqrt", '∑' to "sum",
        '∫' to "integral", 'π' to "pi", 'α' to "alpha",
        'β' to "beta", 'γ' to "gamma", 'δ' to "delta",
        'ε' to "epsilon", 'θ' to "theta", 'λ' to "lambda",
        'μ' to "mu", 'σ' to "sigma", 'φ' to "phi", 'ω' to "omega",
        'Δ' to "Delta", 'Σ' to "Sigma", 'Ω' to "Omega",
        '∈' to " in ", '∉' to " not in ", '∀' to "for all ",
        '∃' to "exists ", '∪' to " union ", '∩' to " intersect ",
        '⊂' to " subset of ", '∅' to "empty set", '°' to "°",
        '²' to "2", '³' to "3", '½' to "1/2", '¼' to "1/4",
        '¾' to "3/4", ' ' to " ",
    )

    private fun fmt(value: Double): String =
        "%.2f".format(Locale.US, value).trimEnd('0').trimEnd('.').ifEmpty { "0" }
}

/** Thrown when a huge-deck PDF render is cancelled per sheet (#112). */
class PdfCancelledException : Exception("PDF generation cancelled")
