package io.github.frxdwashere.knowly.feature.print.export

import io.github.frxdwashere.knowly.feature.print.layout.ApproxTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.MonoApproxTextMeasurer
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
import java.util.zip.Deflater

/**
 * Real PDF 1.4 generation with no Android dependency, so unit tests
 * produce and verify actual files. Uses the PDF core fonts (Helvetica /
 * Times / Courier families) with WinAnsi encoding — the Android
 * counterpart of web's vector PDF (#112): it never refuses a document
 * and never silently garbles or drops text. Characters outside
 * WinAnsi: Greek/math glyphs print as real vector text in the
 * embedded math font ([EmbeddedMathFont], web #112's embedded
 * KaTeX faces in Android terms) and LaTeX is first read as glyph
 * text (`\frac{a}{b}` -> `(a)/(b)`, `\alpha` -> α); peso and
 * friends transliterate. Anything else (CJK, emoji, other
 * scripts) is rasterized with device fonts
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
     * True when [text] still has characters neither the WinAnsi
     * core fonts, the embedded math font, nor transliteration can
     * carry — those lines must be device-rasterized or they print
     * as `?`. Greek/math lines stay vector text.
     */
    fun needsDeviceRaster(text: String): Boolean =
        readableMathText(text).any { ch ->
            ch.code !in 0x20..0x7E && ch.code !in 0xA0..0xFF &&
                ch != '\n' && ch != '\r' &&
                ch !in EmbeddedMathFont.MATH_FONT_CHARS &&
                CHAR_MAP[ch] == null
        }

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
        mathFont: EmbeddedMathFont? = EmbeddedMathFont.bundled(),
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

        // Monospace runs (fenced code, inline code spans) in
        // a non-mono document print in Courier, as the reader
        // renders code mono whatever the surrounding face:
        // four more core-font objects (F6–F9), only when such
        // a run exists. A
        // mono document's F1–F4 already are Courier.
        val monoFontIds = if (!mono && pages.any { page ->
                page.texts.any { it.mono }
            }
        ) {
            (1..4).map { addTextObject("") }
        } else {
            emptyList()
        }

        // Embedded math font: only when a non-rasterized line
        // actually prints subset glyphs, so plain decks embed no
        // font at all. Object ids are reserved up front (page
        // dictionaries reference the Type0 font) and filled after
        // the page loop, once the used glyph set is final.
        val usedMathGlyphs = sortedMapOf<Int, Char>()
        if (mathFont != null) {
            for (page in pages) {
                for (text in page.texts) {
                    if (text in rasterText) continue
                    // Mono lines are verbatim code, never read
                    // as LaTeX (`\alpha` in a listing stays
                    // `\alpha`); a literal Greek glyph in code
                    // still embeds via the math subset.
                    val readable = if (text.mono) {
                        text.text
                    } else {
                        readableMathText(text.text)
                    }
                    for (ch in readable) {
                        mathFont.glyphId(ch)?.let { gid ->
                            usedMathGlyphs[gid] = ch
                        }
                    }
                }
            }
        }
        val mathFontId = if (usedMathGlyphs.isEmpty()) {
            null
        } else {
            // FontFile2, FontDescriptor, CIDFont, ToUnicode, Type0.
            val ids = (1..5).map { addTextObject("") }
            ids.last()
        }
        val mathFontObjectIds = if (mathFontId == null) {
            emptyList()
        } else {
            (mathFontId - 4..mathFontId).toList()
        }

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
                mathFont?.takeIf { mathFontId != null },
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
                    "/F3 $fontItalic 0 R /F4 $fontBoldItalic 0 R" +
                    (mathFontId?.let { " /F5 $it 0 R" } ?: "") +
                    monoFontIds.mapIndexed { index, id ->
                        " /F${6 + index} $id 0 R"
                    }.joinToString("") + " >> " +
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
        listOf(
            "Courier", "Courier-Bold",
            "Courier-Oblique", "Courier-BoldOblique",
        ).forEachIndexed { index, baseFont ->
            monoFontIds.getOrNull(index)?.let { id ->
                objects[id - 1] = (
                    "<< /Type /Font /Subtype /Type1 /BaseFont /$baseFont " +
                        "/Encoding /WinAnsiEncoding >>"
                    ).toByteArray(Charsets.ISO_8859_1)
            }
        }
        if (mathFont != null && mathFontObjectIds.isNotEmpty()) {
            fillMathFontObjects(
                objects, mathFontObjectIds, mathFont, usedMathGlyphs,
            )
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

    /**
     * Fill the five reserved math-font objects: FontFile2 (the
     * subset TTF, Flate-compressed), FontDescriptor, CIDFontType2
     * descendant with per-glyph widths, ToUnicode CMap (glyph id
     * back to the printed character, so math stays selectable and
     * copyable), and the Type0 font pages reference as /F5.
     * Encoding is Identity-H: content streams carry 2-byte glyph
     * ids directly.
     */
    private fun fillMathFontObjects(
        objects: MutableList<ByteArray>,
        ids: List<Int>,
        font: EmbeddedMathFont,
        usedGlyphs: Map<Int, Char>,
    ) {
        val (fileId, descriptorId, cidId, toUnicodeId, type0Id) = ids
        fun stream(dict: String, data: ByteArray): ByteArray =
            ("<< $dict /Length ${data.size} >>\nstream\n")
                .toByteArray(Charsets.ISO_8859_1) + data +
                "\nendstream".toByteArray(Charsets.ISO_8859_1)
        fun scaled(value: Int): Int =
            (value * 1000.0 / font.unitsPerEm).toInt()
        objects[fileId - 1] = stream(
            "/Length1 ${font.bytes.size} /Filter /FlateDecode",
            flate(font.bytes),
        )
        val bbox = font.bbox.joinToString(" ") { scaled(it).toString() }
        objects[descriptorId - 1] = (
            "<< /Type /FontDescriptor /FontName /KnowlyMath+NotoSansMath " +
                "/Flags 4 /FontBBox [$bbox] /ItalicAngle 0 " +
                "/Ascent ${scaled(font.ascent)} " +
                "/Descent ${scaled(font.descent)} " +
                "/CapHeight 700 /StemV 80 /FontFile2 $fileId 0 R >>"
            ).toByteArray(Charsets.ISO_8859_1)
        val widths = usedGlyphs.keys.sorted().joinToString(" ") { gid ->
            "$gid [${(font.advanceEm(gid) * 1000).toInt()}]"
        }
        objects[cidId - 1] = (
            "<< /Type /Font /Subtype /CIDFontType2 " +
                "/BaseFont /KnowlyMath+NotoSansMath " +
                "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) " +
                "/Supplement 0 >> /FontDescriptor $descriptorId 0 R " +
                "/DW 1000 /W [$widths] >>"
            ).toByteArray(Charsets.ISO_8859_1)
        val bfchar = usedGlyphs.entries.sortedBy { it.key }
            .chunked(100).joinToString("\n") { chunk ->
                "${chunk.size} beginbfchar\n" + chunk.joinToString("\n") {
                    "<%04X> <%04X>".format(Locale.US, it.key, it.value.code)
                } + "\nendbfchar"
            }
        val cmap = "/CIDInit /ProcSet findresource begin\n" +
            "12 dict begin\nbegincmap\n" +
            "/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) " +
            "/Supplement 0 >> def\n/CMapName /Adobe-Identity-UCS def\n" +
            "/CMapType 2 def\n1 begincodespacerange\n" +
            "<0000> <FFFF>\nendcodespacerange\n" + bfchar +
            "\nendcmap\nCMapName currentdict /CMap defineresource " +
            "pop\nend\nend"
        objects[toUnicodeId - 1] = stream(
            "/Filter /FlateDecode",
            flate(cmap.toByteArray(Charsets.ISO_8859_1)),
        )
        objects[type0Id - 1] = (
            "<< /Type /Font /Subtype /Type0 " +
                "/BaseFont /KnowlyMath+NotoSansMath " +
                "/Encoding /Identity-H " +
                "/DescendantFonts [$cidId 0 R] " +
                "/ToUnicode $toUnicodeId 0 R >>"
            ).toByteArray(Charsets.ISO_8859_1)
    }

    private fun flate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!deflater.finished()) {
            out.write(buffer, 0, deflater.deflate(buffer))
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun contentStream(
        page: PrintPage,
        serif: Boolean,
        mono: Boolean,
        imageNames: Map<String, String> = emptyMap(),
        rasterText: Map<PlacedText, RasterTextRun> = emptyMap(),
        runNames: Map<PlacedText, String> = emptyMap(),
        mathFont: EmbeddedMathFont? = null,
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
            // Alignment widths must match the face actually
            // drawn: Courier (mono document or mono code run)
            // advances 0.6em/glyph, not proportional widths.
            val measurer = if (mono || text.mono) {
                MonoApproxTextMeasurer
            } else {
                ApproxTextMeasurer
            }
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
            // Mono code runs take the Courier family (F6–F9)
            // in a non-mono document; in a mono document
            // F1–F4 already are Courier.
            val fontBase = if (text.mono && !mono) 6 else 1
            val font = "F" + (fontBase + when {
                text.bold && text.italic -> 3
                text.bold -> 1
                text.italic -> 2
                else -> 0
            })
            // Placed y is the top of the line; baseline sits ~0.8em below.
            val baseline = height - text.yPt - text.fontSizePt * 0.85
            val (r, g, b) = rgb(text.colorHex)
            // Code is verbatim, never read as LaTeX.
            val readable = if (text.mono) {
                text.text
            } else {
                readableMathText(text.text)
            }
            val mf = mathFont?.takeIf { font ->
                readable.any { font.glyphId(it) != null }
            }
            if (mf == null) {
                // Centre/right on the text actually drawn
                // (LaTeX read as glyphs, transliterated), not
                // the raw source — a centred display-math line
                // measured as `\frac{a}{b}` sat off-centre as
                // the shorter `(a)/(b)`.
                val textWidth = measurer.widthPt(
                    transliterateForPdf(text.text, text.mono).first,
                    text.fontSizePt, text.bold, serif,
                )
                val x = when (text.align) {
                    PlacedAlign.LEFT -> text.xPt
                    PlacedAlign.CENTER ->
                        text.xPt + (text.widthPt - textWidth) / 2
                    PlacedAlign.RIGHT -> text.xPt + text.widthPt - textWidth
                }
                sb.append("BT /$font ${fmt(text.fontSizePt)} Tf ")
                sb.append("${fmt(r)} ${fmt(g)} ${fmt(b)} rg ")
                sb.append(
                    "${fmt(x)} ${fmt(baseline)} Td " +
                        "(${escapePdfText(text.text, text.mono)}) Tj ET\n",
                )
                continue
            }
            // Mixed line: WinAnsi runs in the core font, Greek/math
            // runs in the embedded subset (F5, 2-byte glyph ids).
            // The subset has one weight/style, so bold/italic math
            // is synthesized below (fill+stroke / sheared matrix)
            // instead of dropping to the regular face while the
            // Latin runs beside it keep F2/F3/F4.
            data class Run(val math: Boolean, val text: String, val widthPt: Double)
            val runs = mutableListOf<Run>()
            var i = 0
            while (i < readable.length) {
                val math = mf.glyphId(readable[i]) != null
                var j = i
                while (j < readable.length &&
                    (mf.glyphId(readable[j]) != null) == math
                ) {
                    j++
                }
                val slice = readable.substring(i, j)
                if (math) {
                    val width = slice.sumOf { ch ->
                        mf.advanceEm(mf.glyphId(ch)!!)
                    } * text.fontSizePt
                    runs += Run(true, slice, width)
                } else {
                    val plain =
                        transliterateForPdf(slice, text.mono).first
                    runs += Run(
                        false, plain,
                        measurer.widthPt(
                            plain, text.fontSizePt, text.bold, serif,
                        ),
                    )
                }
                i = j
            }
            val totalWidth = runs.sumOf { it.widthPt }
            var x = when (text.align) {
                PlacedAlign.LEFT -> text.xPt
                PlacedAlign.CENTER -> text.xPt + (text.widthPt - totalWidth) / 2
                PlacedAlign.RIGHT -> text.xPt + text.widthPt - totalWidth
            }
            for (run in runs) {
                if (run.text.isNotEmpty()) {
                    // Synthetic faces for the single-weight math
                    // subset: bold = fill+stroke (Tr 2) in the
                    // text colour at ~1/30em, italic = oblique
                    // shear (tan 12°) in the text matrix. Advance
                    // widths are unchanged, so run positioning and
                    // alignment match the regular face. Tr is text
                    // state that outlives BT/ET, so it is reset to
                    // 0 right after a stroked run — later runs and
                    // pages must not inherit the stroke.
                    val synthBold = run.math && text.bold
                    val shear = if (run.math && text.italic) {
                        "0.21"
                    } else {
                        "0"
                    }
                    sb.append("BT /${if (run.math) "F5" else font} ")
                    sb.append("${fmt(text.fontSizePt)} Tf ")
                    sb.append("${fmt(r)} ${fmt(g)} ${fmt(b)} rg ")
                    if (synthBold) {
                        sb.append(
                            "2 Tr ${fmt(text.fontSizePt / 30.0)} w " +
                                "${fmt(r)} ${fmt(g)} ${fmt(b)} RG ",
                        )
                    }
                    sb.append("1 0 $shear 1 ${fmt(x)} ${fmt(baseline)} Tm ")
                    if (run.math) {
                        val hex = buildString {
                            for (ch in run.text) {
                                append(
                                    "%04X".format(
                                        Locale.US, mf.glyphId(ch)!!,
                                    ),
                                )
                            }
                        }
                        sb.append("<$hex> Tj ")
                    } else {
                        sb.append(
                            "(${escapePdfText(run.text, text.mono)}) Tj ",
                        )
                    }
                    if (synthBold) sb.append("0 Tr ")
                    sb.append("ET\n")
                }
                x += run.widthPt
            }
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
     * Read LaTeX as glyph text for print: `\frac{a}{b}` ->
     * `(a)/(b)`, `\sqrt{x}` -> `√(x)`, Greek/operator commands ->
     * their glyphs (α, ≤, ∫, …); currency `$5` is preserved, math
     * `$x$` delimiters drop, unknown commands keep their name.
     * This is the text the embedded math font and the device-font
     * rasterizer print; [transliterateForPdf] is its WinAnsi
     * fallback when no math font is available.
     */
    fun readableMathText(text: String): String {
        var out = text
        out = out.replace(LATEX_FRAC) { m ->
            "(${m.groupValues[1]})/(${m.groupValues[2]})"
        }
        out = out.replace(LATEX_SQRT) { m -> "√(${m.groupValues[1]})" }
        out = out.replace(LATEX_COMMAND) { m ->
            LATEX_GLYPHS[m.groupValues[1]] ?: m.groupValues[1]
        }
        // Math delimiters drop; a lone currency amount keeps its $.
        out = out.replace(MATH_SPAN) { m -> m.groupValues[1] }
        return out.replace("\\$", "$").replace("\\%", "%")
    }

    /**
     * Transliterate text the WinAnsi core fonts cannot carry into a
     * readable equivalent (#112): LaTeX read as glyph text first
     * (see [readableMathText]), then Greek/math/peso characters to
     * names (`π` -> `pi`, `₱` -> `PHP `). Returns the text plus
     * how many characters still had no equivalent and became `?`.
     * This stays the fallback for callers with no math font and
     * for the non-math runs of a mixed line.
     */
    fun transliterateForPdf(text: String): Pair<String, Int> =
        transliterateForPdf(text, literal = false)

    /**
     * [literal] (mono code runs): skip the LaTeX reading —
     * `\alpha` in a listing is source text, not α — while
     * still transliterating characters WinAnsi cannot carry.
     */
    private fun transliterateForPdf(
        text: String,
        literal: Boolean,
    ): Pair<String, Int> {
        val out = if (literal) text else readableMathText(text)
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
    fun escapePdfText(text: String): String =
        escapePdfText(text, literal = false)

    private fun escapePdfText(text: String, literal: Boolean): String {
        val (plain, _) = transliterateForPdf(text, literal)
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

    /** LaTeX command -> printed glyph (all in the math subset,
     * except the WinAnsi ones: × ÷ ± · °). */
    private val LATEX_GLYPHS = mapOf(
        "alpha" to "α", "beta" to "β", "gamma" to "γ",
        "delta" to "δ", "epsilon" to "ε", "varepsilon" to "ε",
        "zeta" to "ζ", "eta" to "η", "theta" to "θ",
        "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
        "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
        "pi" to "π", "rho" to "ρ", "sigma" to "σ", "tau" to "τ",
        "upsilon" to "υ", "phi" to "φ", "varphi" to "ϕ",
        "chi" to "χ", "psi" to "ψ", "omega" to "ω",
        "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ",
        "Lambda" to "Λ", "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ",
        "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
        "times" to "×", "div" to "÷", "pm" to "±", "mp" to "∓",
        "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥",
        "neq" to "≠", "ne" to "≠", "approx" to "≈", "equiv" to "≡",
        "propto" to "∝", "infty" to "∞", "in" to "∈",
        "notin" to "∉", "subset" to "⊂", "subseteq" to "⊆",
        "supset" to "⊃", "supseteq" to "⊇", "cup" to "∪",
        "cap" to "∩", "emptyset" to "∅", "varnothing" to "∅",
        "rightarrow" to "→", "leftarrow" to "←",
        "leftrightarrow" to "↔", "Rightarrow" to "⇒",
        "Leftarrow" to "⇐", "Leftrightarrow" to "⇔",
        "mapsto" to "↦", "longrightarrow" to "⟶",
        "sum" to "∑", "prod" to "∏", "int" to "∫", "oint" to "∮",
        "partial" to "∂", "nabla" to "∇", "angle" to "∠",
        "perp" to "⊥", "parallel" to "∥", "triangle" to "△",
        "degree" to "°", "circ" to "°", "prime" to "′",
        "ldots" to "…", "cdots" to "⋯", "dots" to "…",
        "forall" to "∀", "exists" to "∃", "neg" to "¬",
        "land" to "∧", "lor" to "∨", "oplus" to "⊕",
        "otimes" to "⊗", "cdot" to "·", "star" to "⋆",
        "sin" to "sin", "cos" to "cos", "tan" to "tan",
        "log" to "log", "ln" to "ln", "lim" to "lim",
        "min" to "min", "max" to "max", "det" to "det",
        "gcd" to "gcd", "exp" to "exp", "deg" to "deg",
        "quad" to "  ", "qquad" to "    ",
        "text" to "", "mathrm" to "", "mathbf" to "", "mathit" to "",
        "mathbb" to "", "mathcal" to "", "operatorname" to "",
        "ce" to "", "boxed" to "",
        "begin" to "", "end" to "", "left" to "", "right" to "",
        "displaystyle" to "", "textstyle" to "",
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
        '∓' to "-/+", '∏' to "prod", '∮' to "integral",
        '∂' to "d", '∇' to "nabla", '∠' to "angle",
        '⊥' to "perp", '∥' to "||", '△' to "triangle",
        '′' to "'", '⋯' to "...", '⋆' to "*", '∝' to "propto",
        '≡' to "==", '⊆' to " subset of ", '⊇' to " superset of ",
        '⊃' to " superset of ", '↔' to "<->", '⇐' to "<=",
        '⇔' to "<=>", '↦' to "->", '⟶' to "->",
        '∃' to "exists ", '¬' to "not ", '∧' to " and ",
        '∨' to " or ", '⊕' to "(+)", '⊗' to "(x)",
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
