package io.github.frxdwashere.knowly.feature.print.model

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Bounded pure-Kotlin SVG rasterizer for print figures.
 *
 * Android has no platform SVG decoder (`BitmapFactory` returns null
 * for SVG, and no SVG library is on the classpath), so an SVG
 * source used to print as a labelled placeholder. This renderer
 * covers the subset study diagrams actually use — shapes, paths
 * (all commands incl. arcs), transforms, presentation attributes,
 * inline `style` and simple `<style>` class/id/tag rules, solid and
 * linear/radial gradient paint, opacity, dashing, clip paths,
 * `<use>`/`<symbol>`, nested `<svg>` with `viewBox` /
 * `preserveAspectRatio`, and `<text>` in a small built-in bitmap
 * face — and rasterizes it into the same bounded ARGB raster every
 * other print image becomes, so preview, PDF, DOCX and flattened
 * sheets embed it identically. Pure JVM: no Android types, so the
 * whole pipeline unit-tests directly.
 *
 * Bounds (failure degrades to the labelled placeholder, never a
 * crash or a refused export): source at most
 * [MAX_SVG_SOURCE_BYTES], at most [MAX_SVG_ELEMENTS] elements,
 * nesting depth [MAX_SVG_DEPTH], flattened points at most
 * [MAX_SVG_POINTS], output longest side at most the caller's cap
 * ([MAX_IMAGE_DIMENSION_PX] in the loader). The parser is a hand
 * tokenizer: DOCTYPE internal subsets are skipped and external
 * entities are never resolved (no XXE), `<script>`, `<image>`
 * (external/nested raster), `<foreignObject>`, filters, masks,
 * patterns and markers are ignored rather than fetched or run —
 * the rest of the drawing still prints. Group opacity is applied
 * per element (multiplied down the tree) instead of composited
 * offscreen, which differs only where translucent siblings
 * overlap inside one translucent group.
 *
 * Output size is the declared size (`width`/`height`, else the
 * `viewBox` size, else 300×150) capped like every prepared image,
 * rendered at 2× supersampling for anti-aliasing when the area
 * allows. A document with nothing drawable returns null.
 */

/** SVG source cap: diagrams are text; 4 MB is already generous. */
const val MAX_SVG_SOURCE_BYTES: Int = 4_000_000

const val MAX_SVG_ELEMENTS: Int = 6_000
const val MAX_SVG_DEPTH: Int = 64
const val MAX_SVG_POINTS: Int = 250_000

/** One rasterized SVG: row-major ARGB pixels. */
data class SvgRaster(
    val widthPx: Int,
    val heightPx: Int,
    val argb: IntArray,
) {
    override fun equals(other: Any?): Boolean =
        other is SvgRaster && widthPx == other.widthPx &&
            heightPx == other.heightPx && argb.contentEquals(other.argb)

    override fun hashCode(): Int =
        31 * (31 * widthPx + heightPx) + argb.contentHashCode()
}

object PrintSvg {

    /**
     * True when [bytes] look like an SVG document (or gzipped
     * `.svgz`): an XML/text document whose root element is `<svg>`.
     * The rasterizer re-validates the root, so a false positive
     * here still degrades to the placeholder.
     */
    fun isSvg(bytes: ByteArray): Boolean {
        if (bytes.size > MAX_SVG_SOURCE_BYTES) return false
        if (isGzip(bytes)) return true
        val head = decodeText(bytes.copyOf(min(bytes.size, 8192)))
            .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (!head.startsWith("<")) return false
        val lower = head.lowercase()
        val svgAt = lower.indexOf("<svg")
        if (svgAt < 0) return false
        val htmlAt = lower.indexOf("<html")
        return htmlAt < 0 || svgAt < htmlAt
    }

    /**
     * Rasterize [bytes] (SVG or `.svgz`), longest side at most
     * [maxDimension]. Null on any parse/bounds/no-drawable failure.
     */
    fun rasterize(
        bytes: ByteArray,
        maxDimension: Int = MAX_IMAGE_DIMENSION_PX,
    ): SvgRaster? {
        if (bytes.isEmpty() || bytes.size > MAX_SVG_SOURCE_BYTES) {
            return null
        }
        val raw = if (isGzip(bytes)) {
            gunzipBounded(bytes) ?: return null
        } else {
            bytes
        }
        if (raw.size > MAX_SVG_SOURCE_BYTES) return null
        return rasterize(decodeText(raw), maxDimension)
    }

    /** Rasterize SVG [text]; see [rasterize] for the bounds. */
    fun rasterize(
        text: String,
        maxDimension: Int = MAX_IMAGE_DIMENSION_PX,
    ): SvgRaster? {
        if (text.length > MAX_SVG_SOURCE_BYTES || maxDimension <= 0) {
            return null
        }
        return try {
            val root = SvgXmlParser(text).parse() ?: return null
            if (root.name != "svg") return null
            SvgRenderer(root, maxDimension).render()
        } catch (e: SvgTooComplex) {
            null
        } catch (e: Exception) {
            // A malformed/hostile SVG is a placeholder, not a crash.
            null
        }
    }

    private fun isGzip(bytes: ByteArray): Boolean =
        bytes.size >= 2 && bytes[0] == 0x1F.toByte() &&
            bytes[1] == 0x8B.toByte()

    private fun gunzipBounded(bytes: ByteArray): ByteArray? =
        try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_SVG_SOURCE_BYTES) return null
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
        } catch (e: Exception) {
            null
        }

    private fun decodeText(bytes: ByteArray): String = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xFE.toByte() ->
            String(bytes, Charsets.UTF_16LE).removePrefix("\uFEFF")
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() &&
            bytes[1] == 0xFF.toByte() ->
            String(bytes, Charsets.UTF_16BE).removePrefix("\uFEFF")
        else -> String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
    }
}

private class SvgTooComplex : Exception()

// ------------------------------------------------------------ geometry

private data class Pt(val x: Double, val y: Double) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun times(s: Double) = Pt(x * s, y * s)
    fun length(): Double = hypot(x, y)
}

/** Affine matrix: x' = a·x + c·y + e, y' = b·x + d·y + f. */
private data class Mat(
    val a: Double, val b: Double, val c: Double,
    val d: Double, val e: Double, val f: Double,
) {
    fun apply(p: Pt): Pt =
        Pt(a * p.x + c * p.y + e, b * p.x + d * p.y + f)

    /** this ∘ other (other applied first). */
    operator fun times(o: Mat): Mat = Mat(
        a * o.a + c * o.b,
        b * o.a + d * o.b,
        a * o.c + c * o.d,
        b * o.c + d * o.d,
        a * o.e + c * o.f + e,
        b * o.e + d * o.f + f,
    )

    fun determinant(): Double = a * d - b * c

    /** Mean linear scale (for flattening tolerance / stroke width). */
    fun scaleFactor(): Double = sqrt(abs(determinant()))

    fun inverse(): Mat? {
        val det = determinant()
        if (abs(det) < 1e-12) return null
        return Mat(
            d / det, -b / det, -c / det, a / det,
            (c * f - d * e) / det, (b * e - a * f) / det,
        )
    }

    companion object {
        val IDENTITY = Mat(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        fun translate(x: Double, y: Double) =
            Mat(1.0, 0.0, 0.0, 1.0, x, y)
        fun scale(x: Double, y: Double) = Mat(x, 0.0, 0.0, y, 0.0, 0.0)
        fun rotate(degrees: Double): Mat {
            val rad = Math.toRadians(degrees)
            val cos = cos(rad)
            val sin = sin(rad)
            return Mat(cos, sin, -sin, cos, 0.0, 0.0)
        }
    }
}

private sealed interface Seg {
    val to: Pt
    data class Line(override val to: Pt) : Seg
    data class Cubic(val c1: Pt, val c2: Pt, override val to: Pt) : Seg
    data class Quad(val c: Pt, override val to: Pt) : Seg
}

private data class Subpath(
    val start: Pt,
    val segs: List<Seg>,
    val closed: Boolean = false,
)

/** Flatten one subpath to a polyline (start point included). */
private fun flattenSubpath(
    subpath: Subpath,
    tolerance: Double,
    budget: PointBudget,
): List<Pt> {
    val points = mutableListOf(subpath.start)
    var current = subpath.start
    fun add(p: Pt) {
        if (points.isEmpty() || (p - points.last()).length() > 1e-9) {
            points += p
            budget.add(1)
        }
    }
    fun cubic(p0: Pt, c1: Pt, c2: Pt, p1: Pt, depth: Int) {
        val flatness = max(
            distanceToLine(c1, p0, p1), distanceToLine(c2, p0, p1),
        )
        if (flatness <= tolerance || depth >= 16) {
            add(p1)
            return
        }
        val m01 = midpoint(p0, c1)
        val m12 = midpoint(c1, c2)
        val m23 = midpoint(c2, p1)
        val m012 = midpoint(m01, m12)
        val m123 = midpoint(m12, m23)
        val mid = midpoint(m012, m123)
        cubic(p0, m01, m012, mid, depth + 1)
        cubic(mid, m123, m23, p1, depth + 1)
    }
    fun quad(p0: Pt, c: Pt, p1: Pt, depth: Int) {
        if (distanceToLine(c, p0, p1) <= tolerance || depth >= 16) {
            add(p1)
            return
        }
        val m0 = midpoint(p0, c)
        val m1 = midpoint(c, p1)
        val mid = midpoint(m0, m1)
        quad(p0, m0, mid, depth + 1)
        quad(mid, m1, p1, depth + 1)
    }
    for (seg in subpath.segs) {
        when (seg) {
            is Seg.Line -> add(seg.to)
            is Seg.Cubic -> cubic(current, seg.c1, seg.c2, seg.to, 0)
            is Seg.Quad -> quad(current, seg.c, seg.to, 0)
        }
        current = seg.to
    }
    return points
}

private fun midpoint(a: Pt, b: Pt): Pt =
    Pt((a.x + b.x) / 2, (a.y + b.y) / 2)

private fun distanceToLine(p: Pt, a: Pt, b: Pt): Double {
    val ab = b - a
    val len = ab.length()
    if (len < 1e-12) return (p - a).length()
    return abs(ab.x * (a.y - p.y) - (a.x - p.x) * ab.y) / len
}

private class PointBudget {
    private var used = 0
    fun add(count: Int) {
        used += count
        if (used > MAX_SVG_POINTS) throw SvgTooComplex()
    }
}

// ------------------------------------------------------------ XML tree

private sealed interface SvgNode {
    data class El(val element: SvgElement) : SvgNode
    data class Text(val text: String) : SvgNode
}

private class SvgElement(
    val name: String,
    val attrs: Map<String, String>,
    val children: MutableList<SvgNode> = mutableListOf(),
) {
    /** Attribute by exact name, then case-insensitive (viewBox!). */
    fun attr(name: String): String? = attrs[name]
        ?: attrs.entries.firstOrNull {
            it.key.equals(name, ignoreCase = true)
        }?.value

    fun childElements(): List<SvgElement> =
        children.filterIsInstance<SvgNode.El>().map { it.element }

    fun textContent(): String = buildString {
        for (node in children) {
            when (node) {
                is SvgNode.Text -> append(node.text)
                is SvgNode.El -> append(node.element.textContent())
            }
        }
    }
}

/**
 * Hand XML tokenizer: elements, attributes, text, CDATA, comments,
 * processing instructions and DOCTYPE (skipped whole, internal
 * subset included — external entities are never resolved). Any
 * malformation, element-count or depth overflow returns null.
 */
private class SvgXmlParser(private val text: String) {
    private var pos = 0
    private var elementCount = 0

    fun parse(): SvgElement? {
        val stack = mutableListOf<SvgElement>()
        var root: SvgElement? = null
        while (pos < text.length) {
            if (text[pos] == '<') {
                when {
                    startsWith("<!--") -> {
                        val end = text.indexOf("-->", pos + 4)
                        if (end < 0) return null
                        pos = end + 3
                    }
                    startsWith("<![CDATA[") -> {
                        val end = text.indexOf("]]>", pos + 9)
                        if (end < 0) return null
                        appendText(
                            stack, text.substring(pos + 9, end),
                        )
                        pos = end + 3
                    }
                    startsWith("<?") -> {
                        val end = text.indexOf("?>", pos + 2)
                        if (end < 0) return null
                        pos = end + 2
                    }
                    startsWith("<!") -> if (!skipDeclaration()) return null
                    startsWith("</") -> {
                        val end = text.indexOf('>', pos + 2)
                        if (end < 0) return null
                        val name = text.substring(pos + 2, end)
                            .trim().lowercase()
                            .substringAfterLast(':')
                        if (stack.isEmpty() ||
                            stack.last().name != name
                        ) {
                            return null
                        }
                        stack.removeAt(stack.lastIndex)
                        pos = end + 1
                    }
                    else -> {
                        val parsed = parseStartTag() ?: return null
                        val (element, selfClosing) = parsed
                        elementCount++
                        if (elementCount > MAX_SVG_ELEMENTS) return null
                        if (stack.size >= MAX_SVG_DEPTH) return null
                        if (stack.isEmpty()) {
                            if (root != null) return null
                            root = element
                        } else {
                            stack.last().children +=
                                SvgNode.El(element)
                        }
                        if (!selfClosing) stack += element
                    }
                }
            } else {
                val next = text.indexOf('<', pos)
                val end = if (next < 0) text.length else next
                appendText(
                    stack,
                    decodeEntities(text.substring(pos, end)),
                )
                pos = end
            }
        }
        return if (stack.isEmpty()) root else null
    }

    private fun startsWith(prefix: String): Boolean =
        text.startsWith(prefix, pos)

    private fun appendText(stack: List<SvgElement>, value: String) {
        if (value.isEmpty()) return
        stack.lastOrNull()?.children?.add(SvgNode.Text(value))
    }

    /** Skip `<!DOCTYPE …>` incl. a `[ … ]` internal subset. */
    private fun skipDeclaration(): Boolean {
        var i = pos + 2
        var bracketDepth = 0
        var quote: Char? = null
        while (i < text.length) {
            val ch = text[i]
            when {
                quote != null -> if (ch == quote) quote = null
                ch == '"' || ch == '\'' -> quote = ch
                ch == '[' -> bracketDepth++
                ch == ']' -> bracketDepth--
                ch == '>' && bracketDepth <= 0 -> {
                    pos = i + 1
                    return true
                }
            }
            i++
        }
        return false
    }

    private fun parseStartTag(): Pair<SvgElement, Boolean>? {
        var i = pos + 1
        val nameStart = i
        while (i < text.length &&
            !text[i].isWhitespace() && text[i] != '>' && text[i] != '/'
        ) {
            i++
        }
        if (i == nameStart) return null
        val name = text.substring(nameStart, i)
            .lowercase().substringAfterLast(':')
        val attrs = linkedMapOf<String, String>()
        while (true) {
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length) return null
            when {
                text.startsWith("/>", i) -> {
                    pos = i + 2
                    return SvgElement(name, attrs) to true
                }
                text[i] == '>' -> {
                    pos = i + 1
                    return SvgElement(name, attrs) to false
                }
                else -> {
                    val attrStart = i
                    while (i < text.length &&
                        !text[i].isWhitespace() &&
                        text[i] != '=' && text[i] != '>' &&
                        text[i] != '/'
                    ) {
                        i++
                    }
                    if (i == attrStart) return null
                    val attrName = text.substring(attrStart, i)
                    while (i < text.length &&
                        text[i].isWhitespace()
                    ) {
                        i++
                    }
                    var value = ""
                    if (i < text.length && text[i] == '=') {
                        i++
                        while (i < text.length &&
                            text[i].isWhitespace()
                        ) {
                            i++
                        }
                        if (i >= text.length) return null
                        val quote = text[i]
                        if (quote == '"' || quote == '\'') {
                            val end = text.indexOf(quote, i + 1)
                            if (end < 0) return null
                            value = text.substring(i + 1, end)
                            i = end + 1
                        } else {
                            val valueStart = i
                            while (i < text.length &&
                                !text[i].isWhitespace() &&
                                text[i] != '>' &&
                                !text.startsWith("/>", i)
                            ) {
                                i++
                            }
                            value = text.substring(valueStart, i)
                        }
                    }
                    attrs[attrName] = decodeEntities(value)
                }
            }
        }
    }

    private fun decodeEntities(value: String): String {
        if (!value.contains('&')) return value
        return ENTITY.replace(value) { match ->
            val body = match.groupValues[1]
            when {
                body == "amp" -> "&"
                body == "lt" -> "<"
                body == "gt" -> ">"
                body == "quot" -> "\""
                body == "apos" -> "'"
                body.startsWith("#x") || body.startsWith("#X") ->
                    body.drop(2).toIntOrNull(16)
                        ?.let { codePointToString(it) }
                        ?: match.value
                body.startsWith("#") ->
                    body.drop(1).toIntOrNull()
                        ?.let { codePointToString(it) }
                        ?: match.value
                else -> match.value
            }
        }
    }

    private fun codePointToString(codePoint: Int): String? =
        if (codePoint in 0..0x10FFFF) {
            String(Character.toChars(codePoint))
        } else {
            null
        }

    private companion object {
        val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#X[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""")
    }
}

// ------------------------------------------------------------ style

private val INHERITED_PROPS = setOf(
    "fill", "fill-opacity", "fill-rule", "stroke", "stroke-width",
    "stroke-opacity", "stroke-linecap", "stroke-linejoin",
    "stroke-miterlimit", "stroke-dasharray", "stroke-dashoffset",
    "color", "font-size", "font-weight", "font-style",
    "text-anchor", "letter-spacing", "visibility",
)

private val PRESENTATION_PROPS = INHERITED_PROPS + setOf(
    "opacity", "display", "clip-path", "clip-rule",
    "stop-color", "stop-opacity", "text-decoration",
)

private class CssRule(
    val tag: String?,
    val id: String?,
    val classes: List<String>,
    val order: Int,
    val decls: Map<String, String>,
) {
    val specificity: Int =
        (if (id != null) 100 else 0) + classes.size * 10 +
            (if (tag != null) 1 else 0)

    fun matches(element: SvgElement): Boolean {
        if (tag != null && tag != element.name) return false
        if (id != null && id != element.attr("id")) return false
        if (classes.isNotEmpty()) {
            val own = element.attr("class")
                ?.split(Regex("\\s+"))?.toSet() ?: emptySet()
            if (!own.containsAll(classes)) return false
        }
        return true
    }
}

private fun parseDeclarations(text: String): Map<String, String> {
    val decls = linkedMapOf<String, String>()
    for (part in text.split(';')) {
        val colon = part.indexOf(':')
        if (colon <= 0) continue
        val name = part.substring(0, colon).trim().lowercase()
        val value = part.substring(colon + 1).trim()
            .removeSuffix("!important").trim()
        if (name.isNotEmpty() && value.isNotEmpty()) {
            decls[name] = value
        }
    }
    return decls
}

/** Simple `<style>` rules: tag / .class / #id / tag.class / *. */
private fun parseCss(text: String, startOrder: Int): List<CssRule> {
    val cleaned = text.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
    val rules = mutableListOf<CssRule>()
    var order = startOrder
    for (match in Regex("""([^{}]+)\{([^{}]*)\}""").findAll(cleaned)) {
        val decls = parseDeclarations(match.groupValues[2])
            .filterKeys { it in PRESENTATION_PROPS }
        if (decls.isEmpty()) continue
        for (selector in match.groupValues[1].split(',')) {
            val trimmed = selector.trim()
            // Descendant/child/pseudo selectors are out of subset.
            if (trimmed.isEmpty() ||
                trimmed.any { it in " >+~:[]()" }
            ) {
                continue
            }
            var rest = trimmed
            var id: String? = null
            val idMatch = Regex("""#([\w-]+)""").find(rest)
            if (idMatch != null) {
                id = idMatch.groupValues[1]
                rest = rest.removeRange(idMatch.range)
            }
            val classes = Regex("""\.([\w-]+)""").findAll(rest)
                .map { it.groupValues[1] }.toList()
            rest = rest.replace(Regex("""\.[\w-]+"""), "")
            val tag = rest.trim().lowercase()
                .takeIf { it.isNotEmpty() && it != "*" }
            rules += CssRule(tag, id, classes, order++, decls)
        }
    }
    return rules
}

// ------------------------------------------------------------ values

private val NUMBER_PREFIX =
    Regex("""^[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?""")

private fun parseNumber(value: String?): Double? =
    value?.trim()?.let { NUMBER_PREFIX.find(it)?.value?.toDoubleOrNull() }

private fun parseNumberList(value: String?): List<Double> =
    value?.let {
        Regex("""[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?""")
            .findAll(it).mapNotNull { m -> m.value.toDoubleOrNull() }
            .toList()
    } ?: emptyList()

/**
 * An SVG length in px (96 dpi), or null when unparseable or a
 * percentage with no [percentBase]. `em`/`ex` resolve against
 * [fontSizePx]; viewport units are out of subset (null).
 */
private fun parseLength(
    value: String?,
    percentBase: Double? = null,
    fontSizePx: Double = 16.0,
): Double? {
    val raw = value?.trim()?.lowercase() ?: return null
    val number = NUMBER_PREFIX.find(raw)?.value?.toDoubleOrNull()
        ?: return null
    val unit = raw.substring(NUMBER_PREFIX.find(raw)!!.range.last + 1)
        .trim()
    return when (unit) {
        "", "px" -> number
        "pt" -> number * 96.0 / 72.0
        "pc" -> number * 16.0
        "mm" -> number * 96.0 / 25.4
        "cm" -> number * 96.0 / 2.54
        "in" -> number * 96.0
        "em" -> number * fontSizePx
        "ex" -> number * fontSizePx / 2
        "rem" -> number * 16.0
        "%" -> percentBase?.let { number * it / 100.0 }
        else -> null
    }
}

private fun parseOpacity(value: String?): Double {
    val raw = value?.trim() ?: return 1.0
    val number = parseNumber(raw) ?: return 1.0
    val scaled = if (raw.endsWith("%")) number / 100.0 else number
    return scaled.coerceIn(0.0, 1.0)
}

private val NAMED_COLORS: Map<String, Int> = mapOf(
    "black" to 0xFF000000.toInt(), "silver" to 0xFFC0C0C0.toInt(),
    "gray" to 0xFF808080.toInt(), "grey" to 0xFF808080.toInt(),
    "white" to 0xFFFFFFFF.toInt(), "maroon" to 0xFF800000.toInt(),
    "red" to 0xFFFF0000.toInt(), "purple" to 0xFF800080.toInt(),
    "fuchsia" to 0xFFFF00FF.toInt(), "magenta" to 0xFFFF00FF.toInt(),
    "green" to 0xFF008000.toInt(), "lime" to 0xFF00FF00.toInt(),
    "olive" to 0xFF808000.toInt(), "yellow" to 0xFFFFFF00.toInt(),
    "navy" to 0xFF000080.toInt(), "blue" to 0xFF0000FF.toInt(),
    "teal" to 0xFF008080.toInt(), "aqua" to 0xFF00FFFF.toInt(),
    "cyan" to 0xFF00FFFF.toInt(), "orange" to 0xFFFFA500.toInt(),
    "pink" to 0xFFFFC0CB.toInt(), "brown" to 0xFFA52A2A.toInt(),
    "gold" to 0xFFFFD700.toInt(), "violet" to 0xFFEE82EE.toInt(),
    "indigo" to 0xFF4B0082.toInt(), "coral" to 0xFFFF7F50.toInt(),
    "salmon" to 0xFFFA8072.toInt(), "khaki" to 0xFFF0E68C.toInt(),
    "beige" to 0xFFF5F5DC.toInt(), "ivory" to 0xFFFFFFF0.toInt(),
    "turquoise" to 0xFF40E0D0.toInt(), "tan" to 0xFFD2B48C.toInt(),
    "skyblue" to 0xFF87CEEB.toInt(), "steelblue" to 0xFF4682B4.toInt(),
    "seagreen" to 0xFF2E8B57.toInt(), "darkgray" to 0xFFA9A9A9.toInt(),
    "darkgrey" to 0xFFA9A9A9.toInt(), "lightgray" to 0xFFD3D3D3.toInt(),
    "lightgrey" to 0xFFD3D3D3.toInt(), "darkblue" to 0xFF00008B.toInt(),
    "darkgreen" to 0xFF006400.toInt(), "darkred" to 0xFF8B0000.toInt(),
    "crimson" to 0xFFDC143C.toInt(), "tomato" to 0xFFFF6347.toInt(),
    "royalblue" to 0xFF4169E1.toInt(), "forestgreen" to 0xFF228B22.toInt(),
    "slategray" to 0xFF708090.toInt(), "slategrey" to 0xFF708090.toInt(),
    "dimgray" to 0xFF696969.toInt(), "dimgrey" to 0xFF696969.toInt(),
    "whitesmoke" to 0xFFF5F5F5.toInt(), "snow" to 0xFFFFFAFA.toInt(),
    "lavender" to 0xFFE6E6FA.toInt(), "plum" to 0xFFDDA0DD.toInt(),
    "orchid" to 0xFFDA70D6.toInt(), "sienna" to 0xFFA0522D.toInt(),
    "peru" to 0xFFCD853F.toInt(), "chocolate" to 0xFFD2691E.toInt(),
    "firebrick" to 0xFFB22222.toInt(), "hotpink" to 0xFFFF69B4.toInt(),
    "deeppink" to 0xFFFF1493.toInt(), "mediumblue" to 0xFF0000CD.toInt(),
    "limegreen" to 0xFF32CD32.toInt(), "springgreen" to 0xFF00FF7F.toInt(),
    "darkorange" to 0xFFFF8C00.toInt(), "goldenrod" to 0xFFDAA520.toInt(),
    "rebeccapurple" to 0xFF663399.toInt(),
)

/** A CSS colour as ARGB, or null (none/unknown/currentColor). */
private fun parseColor(value: String?): Int? {
    val raw = value?.trim()?.lowercase() ?: return null
    if (raw == "none" || raw == "currentcolor") return null
    if (raw == "transparent") return 0
    NAMED_COLORS[raw]?.let { return it }
    if (raw.startsWith("#")) {
        val hex = raw.drop(1)
        val digits = hex.toLongOrNull(16) ?: return null
        return when (hex.length) {
            3 -> {
                val r = ((digits shr 8) and 0xF).toInt() * 17
                val g = ((digits shr 4) and 0xF).toInt() * 17
                val b = (digits and 0xF).toInt() * 17
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            4 -> {
                val r = ((digits shr 12) and 0xF).toInt() * 17
                val g = ((digits shr 8) and 0xF).toInt() * 17
                val b = ((digits shr 4) and 0xF).toInt() * 17
                val a = (digits and 0xF).toInt() * 17
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            6 -> (0xFF shl 24) or digits.toInt()
            8 -> {
                val r = (digits shr 24).toInt() and 0xFF
                val g = (digits shr 16).toInt() and 0xFF
                val b = (digits shr 8).toInt() and 0xFF
                val a = digits.toInt() and 0xFF
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            else -> null
        }
    }
    val fn = Regex("""^(rgba?|hsla?)\((.*)\)$""").find(raw)
        ?: return null
    val parts = fn.groupValues[2].replace('/', ' ')
        .split(Regex("""[\s,]+""")).filter { it.isNotEmpty() }
    fun channel(token: String): Int? {
        val number = parseNumber(token) ?: return null
        return if (token.endsWith("%")) {
            (number * 255.0 / 100.0).roundToInt().coerceIn(0, 255)
        } else {
            number.roundToInt().coerceIn(0, 255)
        }
    }
    fun alpha(token: String?): Int {
        if (token == null) return 0xFF
        return (parseOpacity(token) * 255).roundToInt()
    }
    return when (fn.groupValues[1]) {
        "rgb", "rgba" -> {
            if (parts.size < 3) return null
            val r = channel(parts[0]) ?: return null
            val g = channel(parts[1]) ?: return null
            val b = channel(parts[2]) ?: return null
            (alpha(parts.getOrNull(3)) shl 24) or
                (r shl 16) or (g shl 8) or b
        }
        else -> {
            if (parts.size < 3) return null
            val hue = ((parseNumber(parts[0]) ?: return null) % 360 + 360) % 360
            val sat = parseOpacity(parts[1])
            val light = parseOpacity(parts[2])
            val c = (1 - abs(2 * light - 1)) * sat
            val x = c * (1 - abs((hue / 60) % 2 - 1))
            val m = light - c / 2
            val (r, g, b) = when {
                hue < 60 -> Triple(c, x, 0.0)
                hue < 120 -> Triple(x, c, 0.0)
                hue < 180 -> Triple(0.0, c, x)
                hue < 240 -> Triple(0.0, x, c)
                hue < 300 -> Triple(x, 0.0, c)
                else -> Triple(c, 0.0, x)
            }
            (alpha(parts.getOrNull(3)) shl 24) or
                (((r + m) * 255).roundToInt() shl 16) or
                (((g + m) * 255).roundToInt() shl 8) or
                ((b + m) * 255).roundToInt()
        }
    }
}

private fun withAlphaScale(argb: Int, scale: Double): Int {
    val a = ((argb ushr 24) and 0xFF) * scale.coerceIn(0.0, 1.0)
    return (a.roundToInt().coerceIn(0, 255) shl 24) or
        (argb and 0x00FFFFFF)
}

// ------------------------------------------------------------ paint

private sealed interface SvgPaint {
    /** Non-null when the paint is one flat colour (fast path). */
    val solidArgb: Int?
    fun argbAt(x: Double, y: Double): Int

    class Solid(val argb: Int) : SvgPaint {
        override val solidArgb: Int = argb
        override fun argbAt(x: Double, y: Double): Int = argb
    }

    class Gradient(
        private val deviceToGradient: Mat,
        private val stops: List<Pair<Double, Int>>,
        private val spread: String,
        private val alphaScale: Double,
        private val tAt: (Pt) -> Double,
    ) : SvgPaint {
        override val solidArgb: Int? = null
        override fun argbAt(x: Double, y: Double): Int {
            var t = tAt(deviceToGradient.apply(Pt(x, y)))
            if (!t.isFinite()) t = 1.0
            t = when (spread) {
                "repeat" -> t - floor(t)
                "reflect" -> {
                    val cycle = t - floor(t / 2) * 2
                    if (cycle <= 1) cycle else 2 - cycle
                }
                else -> t.coerceIn(0.0, 1.0)
            }
            val argb = when {
                stops.isEmpty() -> 0
                t <= stops.first().first -> stops.first().second
                t >= stops.last().first -> stops.last().second
                else -> {
                    var result = stops.last().second
                    for (i in 1 until stops.size) {
                        if (t <= stops[i].first) {
                            val (o0, c0) = stops[i - 1]
                            val (o1, c1) = stops[i]
                            val f = if (o1 > o0) {
                                (t - o0) / (o1 - o0)
                            } else {
                                1.0
                            }
                            result = lerpArgb(c0, c1, f)
                            break
                        }
                    }
                    result
                }
            }
            return withAlphaScale(argb, alphaScale)
        }
    }
}

private fun lerpArgb(c0: Int, c1: Int, f: Double): Int {
    fun channel(shift: Int): Int {
        val a = (c0 shr shift) and 0xFF
        val b = (c1 shr shift) and 0xFF
        return (a + (b - a) * f).roundToInt().coerceIn(0, 255)
    }
    return (channel(24) shl 24) or (channel(16) shl 16) or
        (channel(8) shl 8) or channel(0)
}

// ------------------------------------------------------------ renderer

private data class ViewBox(
    val x: Double, val y: Double, val w: Double, val h: Double,
)

private class ClipSet(
    val polys: List<List<Pt>>,
    val evenOdd: Boolean,
)

private data class SvgContext(
    val inherited: Map<String, String>,
    val alpha: Double = 1.0,
    val clip: List<List<ClipSet>> = emptyList(),
    val viewportW: Double = 300.0,
    val viewportH: Double = 150.0,
    val useStack: Set<String> = emptySet(),
)

private class SvgRenderer(
    private val root: SvgElement,
    private val maxDimension: Int,
) {
    private val ids = mutableMapOf<String, SvgElement>()
    private val cssRules: List<CssRule>
    private val budget = PointBudget()
    private var buffer = IntArray(0)
    private var bufW = 0
    private var bufH = 0
    private var painted = false

    init {
        val rules = mutableListOf<CssRule>()
        fun visit(element: SvgElement) {
            element.attr("id")?.let { id ->
                if (id !in ids) ids[id] = element
            }
            if (element.name == "style") {
                rules += parseCss(element.textContent(), rules.size)
            }
            element.childElements().forEach(::visit)
        }
        visit(root)
        cssRules = rules
    }

    fun render(): SvgRaster? {
        val viewBox = parseViewBox(root)
        var declaredW = parseLength(root.attr("width"))
        var declaredH = parseLength(root.attr("height"))
        when {
            declaredW == null && declaredH == null -> {
                declaredW = viewBox?.w ?: 300.0
                declaredH = viewBox?.h ?: 150.0
            }
            declaredW == null -> declaredW =
                if (viewBox != null) {
                    declaredH!! * viewBox.w / viewBox.h
                } else {
                    300.0
                }
            declaredH == null -> declaredH =
                if (viewBox != null) {
                    declaredW * viewBox.h / viewBox.w
                } else {
                    150.0
                }
        }
        val width = declaredW
        val height = declaredH ?: return null
        if (width <= 0 || height <= 0 ||
            !width.isFinite() || !height.isFinite()
        ) {
            return null
        }
        val (outW, outH) = fitImageDimensions(
            max(1, width.roundToInt()), max(1, height.roundToInt()),
            maxDimension,
        )
        if (outW <= 0 || outH <= 0) return null
        // 2x supersampling for anti-aliasing unless the raster is
        // already large (memory bound on low-end devices).
        val ss = if (outW.toLong() * outH <= 900_000L) 2 else 1
        bufW = outW * ss
        bufH = outH * ss
        buffer = IntArray(bufW * bufH)
        val rootStyle = resolveStyle(root, emptyMap())
        if (rootStyle["display"] == "none") return null
        val ctm = Mat.scale(
            ss * outW / width, ss * outH / height,
        ) * viewBoxMatrix(
            viewBox, width, height, preserveAspectRatio(root),
        )
        val context = SvgContext(
            inherited = childInherited(rootStyle),
            alpha = parseOpacity(rootStyle["opacity"]),
            viewportW = viewBox?.w ?: width,
            viewportH = viewBox?.h ?: height,
        )
        for (child in root.childElements()) {
            walk(child, ctm, context)
        }
        if (!painted) return null
        return SvgRaster(outW, outH, downsample(outW, outH, ss))
    }

    private fun downsample(outW: Int, outH: Int, ss: Int): IntArray {
        if (ss == 1) return buffer.copyOf()
        val out = IntArray(outW * outH)
        val samples = ss * ss
        for (y in 0 until outH) {
            for (x in 0 until outW) {
                var a = 0.0
                var r = 0.0
                var g = 0.0
                var b = 0.0
                for (dy in 0 until ss) {
                    for (dx in 0 until ss) {
                        val pixel = buffer[(y * ss + dy) * bufW + x * ss + dx]
                        val alpha = ((pixel ushr 24) and 0xFF) / 255.0
                        a += alpha
                        r += ((pixel shr 16) and 0xFF) * alpha
                        g += ((pixel shr 8) and 0xFF) * alpha
                        b += (pixel and 0xFF) * alpha
                    }
                }
                out[y * outW + x] = if (a <= 0.0) {
                    0
                } else {
                    val outA = (a / samples * 255).roundToInt()
                        .coerceIn(0, 255)
                    (outA shl 24) or
                        ((r / a).roundToInt().coerceIn(0, 255) shl 16) or
                        ((g / a).roundToInt().coerceIn(0, 255) shl 8) or
                        (b / a).roundToInt().coerceIn(0, 255)
                }
            }
        }
        return out
    }

    // -------------------------------------------------------- style

    private fun childInherited(
        resolved: Map<String, String>,
    ): Map<String, String> =
        resolved.filterKeys { it in INHERITED_PROPS }

    /**
     * Cascaded style for [element]: inherited values, then
     * presentation attributes, `<style>` rules by specificity, then
     * the inline `style` attribute. `font-size` is normalised to px
     * against the parent size so `em`/`%` compound correctly.
     */
    private fun resolveStyle(
        element: SvgElement,
        inherited: Map<String, String>,
    ): Map<String, String> {
        val resolved = inherited.toMutableMap()
        val parentFontSize = inherited["font-size"]
            ?.toDoubleOrNull() ?: 16.0
        fun apply(decls: Map<String, String>) {
            for ((name, value) in decls) {
                if (name !in PRESENTATION_PROPS) continue
                resolved[name] = if (name == "font-size") {
                    fontSizePx(value, parentFontSize).toString()
                } else {
                    value
                }
            }
        }
        val presentation = mutableMapOf<String, String>()
        for ((name, value) in element.attrs) {
            val key = name.lowercase()
            if (key in PRESENTATION_PROPS) presentation[key] = value
        }
        apply(presentation)
        cssRules.filter { it.matches(element) }
            .sortedWith(compareBy({ it.specificity }, { it.order }))
            .forEach { apply(it.decls) }
        element.attr("style")?.let { apply(parseDeclarations(it)) }
        return resolved
    }

    private fun fontSizePx(value: String, parentPx: Double): Double {
        val keyword = when (value.trim().lowercase()) {
            "xx-small" -> 9.0
            "x-small" -> 10.0
            "small" -> 13.0
            "medium" -> 16.0
            "large" -> 18.0
            "x-large" -> 24.0
            "xx-large" -> 32.0
            "smaller" -> parentPx / 1.2
            "larger" -> parentPx * 1.2
            else -> null
        }
        if (keyword != null) return keyword
        return parseLength(value, percentBase = parentPx, fontSizePx = parentPx)
            ?.takeIf { it > 0 } ?: parentPx
    }

    private fun fontSizeOf(resolved: Map<String, String>): Double =
        resolved["font-size"]?.toDoubleOrNull()?.takeIf { it > 0 }
            ?: 16.0

    private fun lengthAttr(
        element: SvgElement,
        name: String,
        percentBase: Double?,
        resolved: Map<String, String>,
        default: Double = 0.0,
    ): Double = parseLength(
        element.attr(name), percentBase, fontSizeOf(resolved),
    ) ?: default

    private fun diagonal(context: SvgContext): Double =
        hypot(context.viewportW, context.viewportH) / sqrt(2.0)

    // -------------------------------------------------------- walk

    private fun walk(
        element: SvgElement,
        ctm: Mat,
        context: SvgContext,
    ) {
        val resolved = resolveStyle(element, context.inherited)
        if (resolved["display"] == "none") return
        val transform = element.attr("transform")
            ?.let { parseTransform(it) } ?: Mat.IDENTITY
        val localCtm = ctm * transform
        var localContext = context.copy(
            inherited = childInherited(resolved),
            alpha = context.alpha * parseOpacity(resolved["opacity"]),
        )
        resolved["clip-path"]?.let { clipValue ->
            localContext = applyClip(
                clipValue, localCtm, localContext, resolved,
            )
        }
        when (element.name) {
            "defs", "title", "desc", "metadata", "style", "script",
            "symbol", "marker", "pattern", "lineargradient",
            "radialgradient", "clippath", "mask", "filter",
            "foreignobject", "image", "animate", "animatetransform",
            "set" -> Unit
            "svg" -> {
                val x = lengthAttr(
                    element, "x", context.viewportW, resolved,
                )
                val y = lengthAttr(
                    element, "y", context.viewportH, resolved,
                )
                val w = parseLength(
                    element.attr("width"), context.viewportW,
                    fontSizeOf(resolved),
                ) ?: context.viewportW
                val h = parseLength(
                    element.attr("height"), context.viewportH,
                    fontSizeOf(resolved),
                ) ?: context.viewportH
                if (w <= 0 || h <= 0) return
                val viewBox = parseViewBox(element)
                val innerCtm = localCtm * Mat.translate(x, y) *
                    viewBoxMatrix(
                        viewBox, w, h, preserveAspectRatio(element),
                    )
                val innerContext = localContext.copy(
                    viewportW = viewBox?.w ?: w,
                    viewportH = viewBox?.h ?: h,
                )
                element.childElements().forEach {
                    walk(it, innerCtm, innerContext)
                }
            }
            "use" -> walkUse(element, localCtm, localContext, resolved)
            "switch" -> element.childElements().firstOrNull()
                ?.let { walk(it, localCtm, localContext) }
            "text" -> renderText(element, localCtm, localContext, resolved)
            "rect", "circle", "ellipse", "line", "polyline",
            "polygon", "path" -> {
                val subpaths = geometry(
                    element, localContext, resolved,
                    localCtm.scaleFactor(),
                )
                if (!subpaths.isNullOrEmpty()) {
                    paintSubpaths(subpaths, localCtm, resolved, localContext)
                }
            }
            else -> element.childElements().forEach {
                walk(it, localCtm, localContext)
            }
        }
    }

    private fun walkUse(
        element: SvgElement,
        ctm: Mat,
        context: SvgContext,
        resolved: Map<String, String>,
    ) {
        val href = element.attr("href") ?: element.attr("xlink:href")
            ?: return
        if (!href.startsWith("#")) return
        val id = href.drop(1)
        if (id in context.useStack || context.useStack.size >= 16) return
        val target = ids[id] ?: return
        val x = lengthAttr(element, "x", context.viewportW, resolved)
        val y = lengthAttr(element, "y", context.viewportH, resolved)
        val useCtm = ctm * Mat.translate(x, y)
        val useContext = context.copy(
            useStack = context.useStack + id,
        )
        if (target.name == "symbol" || target.name == "svg") {
            val w = parseLength(
                element.attr("width"), context.viewportW,
                fontSizeOf(resolved),
            ) ?: context.viewportW
            val h = parseLength(
                element.attr("height"), context.viewportH,
                fontSizeOf(resolved),
            ) ?: context.viewportH
            if (w <= 0 || h <= 0) return
            val viewBox = parseViewBox(target)
            val innerCtm = useCtm * viewBoxMatrix(
                viewBox, w, h, preserveAspectRatio(target),
            )
            val innerContext = useContext.copy(
                viewportW = viewBox?.w ?: w,
                viewportH = viewBox?.h ?: h,
            )
            target.childElements().forEach {
                walk(it, innerCtm, innerContext)
            }
        } else {
            walk(target, useCtm, useContext)
        }
    }

    private fun applyClip(
        clipValue: String,
        ctm: Mat,
        context: SvgContext,
        resolved: Map<String, String>,
    ): SvgContext {
        val id = Regex("""url\(\s*['"]?#([^'")]+)['"]?\s*\)""")
            .find(clipValue)?.groupValues?.get(1) ?: return context
        val clipPath = ids[id] ?: return context
        if (clipPath.name != "clippath") return context
        // objectBoundingBox clip units need the clipped shape's
        // box; out of subset — the drawing prints unclipped.
        if (clipPath.attr("clipPathUnits") == "objectBoundingBox") {
            return context
        }
        val clipCtm = ctm * (clipPath.attr("transform")
            ?.let { parseTransform(it) } ?: Mat.IDENTITY)
        val level = clipPath.childElements().mapNotNull { child ->
            val childStyle = resolveStyle(child, context.inherited)
            val subpaths = geometry(
                child, context, childStyle, clipCtm.scaleFactor(),
            ) ?: return@mapNotNull null
            val polys = subpaths.map { subpath ->
                flattenSubpath(
                    subpath,
                    0.75 / max(clipCtm.scaleFactor(), 1e-9),
                    budget,
                ).map { clipCtm.apply(it) }
            }
            ClipSet(
                polys,
                evenOdd = childStyle["clip-rule"] == "evenodd" ||
                    resolved["clip-rule"] == "evenodd",
            )
        }
        return context.copy(clip = context.clip + listOf(level))
    }

    // -------------------------------------------------------- shapes

    private fun geometry(
        element: SvgElement,
        context: SvgContext,
        resolved: Map<String, String>,
        scale: Double,
    ): List<Subpath>? {
        fun len(
            name: String,
            percentBase: Double?,
            default: Double = 0.0,
        ): Double = lengthAttr(element, name, percentBase, resolved, default)
        return when (element.name) {
            "rect" -> {
                val x = len("x", context.viewportW)
                val y = len("y", context.viewportH)
                val w = len("width", context.viewportW)
                val h = len("height", context.viewportH)
                if (w <= 0 || h <= 0) return emptyList()
                var rx = parseLength(
                    element.attr("rx"), context.viewportW,
                    fontSizeOf(resolved),
                )
                var ry = parseLength(
                    element.attr("ry"), context.viewportH,
                    fontSizeOf(resolved),
                )
                if (rx == null && ry == null) {
                    rx = 0.0
                    ry = 0.0
                } else if (rx == null) {
                    rx = ry
                } else if (ry == null) {
                    ry = rx
                }
                val cornerX = min(rx!!, w / 2)
                val cornerY = min(ry!!, h / 2)
                if (cornerX <= 0 || cornerY <= 0) {
                    listOf(
                        Subpath(
                            Pt(x, y),
                            listOf(
                                Seg.Line(Pt(x + w, y)),
                                Seg.Line(Pt(x + w, y + h)),
                                Seg.Line(Pt(x, y + h)),
                            ),
                            closed = true,
                        ),
                    )
                } else {
                    val k = 0.5522847498
                    listOf(
                        Subpath(
                            Pt(x + cornerX, y),
                            listOf(
                                Seg.Line(Pt(x + w - cornerX, y)),
                                Seg.Cubic(
                                    Pt(x + w - cornerX + k * cornerX, y),
                                    Pt(x + w, y + cornerY - k * cornerY),
                                    Pt(x + w, y + cornerY),
                                ),
                                Seg.Line(Pt(x + w, y + h - cornerY)),
                                Seg.Cubic(
                                    Pt(x + w, y + h - cornerY + k * cornerY),
                                    Pt(x + w - cornerX + k * cornerX, y + h),
                                    Pt(x + w - cornerX, y + h),
                                ),
                                Seg.Line(Pt(x + cornerX, y + h)),
                                Seg.Cubic(
                                    Pt(x + cornerX - k * cornerX, y + h),
                                    Pt(x, y + h - cornerY + k * cornerY),
                                    Pt(x, y + h - cornerY),
                                ),
                                Seg.Line(Pt(x, y + cornerY)),
                                Seg.Cubic(
                                    Pt(x, y + cornerY - k * cornerY),
                                    Pt(x + cornerX - k * cornerX, y),
                                    Pt(x + cornerX, y),
                                ),
                            ),
                            closed = true,
                        ),
                    )
                }
            }
            "circle" -> {
                val r = len("r", diagonal(context))
                if (r <= 0) return emptyList()
                ellipseSubpaths(
                    len("cx", context.viewportW),
                    len("cy", context.viewportH), r, r, scale,
                )
            }
            "ellipse" -> {
                val rx = len("rx", context.viewportW)
                val ry = len("ry", context.viewportH)
                if (rx <= 0 || ry <= 0) return emptyList()
                ellipseSubpaths(
                    len("cx", context.viewportW),
                    len("cy", context.viewportH), rx, ry, scale,
                )
            }
            "line" -> listOf(
                Subpath(
                    Pt(
                        len("x1", context.viewportW),
                        len("y1", context.viewportH),
                    ),
                    listOf(
                        Seg.Line(
                            Pt(
                                len("x2", context.viewportW),
                                len("y2", context.viewportH),
                            ),
                        ),
                    ),
                ),
            )
            "polyline", "polygon" -> {
                val numbers = parseNumberList(element.attr("points"))
                if (numbers.size < 4) return emptyList()
                val points = numbers.chunked(2)
                    .filter { it.size == 2 }
                    .map { Pt(it[0], it[1]) }
                if (points.size < 2) return emptyList()
                budget.add(points.size)
                listOf(
                    Subpath(
                        points.first(),
                        points.drop(1).map { Seg.Line(it) },
                        closed = element.name == "polygon",
                    ),
                )
            }
            "path" -> element.attr("d")
                ?.let { parsePathData(it, budget) }
                ?: emptyList()
            else -> null
        }
    }

    private fun ellipseSubpaths(
        cx: Double,
        cy: Double,
        rx: Double,
        ry: Double,
        scale: Double,
    ): List<Subpath> {
        val deviceRadius = max(rx, ry) * scale
        val segments = (deviceRadius * 1.2).roundToInt()
            .coerceIn(16, 256)
        budget.add(segments)
        val points = (0 until segments).map { i ->
            val angle = 2 * Math.PI * i / segments
            Pt(cx + rx * cos(angle), cy + ry * sin(angle))
        }
        return listOf(
            Subpath(
                points.first(),
                points.drop(1).map { Seg.Line(it) },
                closed = true,
            ),
        )
    }

    // -------------------------------------------------------- painting

    private fun paintSubpaths(
        subpaths: List<Subpath>,
        ctm: Mat,
        resolved: Map<String, String>,
        context: SvgContext,
    ) {
        val visibility = resolved["visibility"]
        if (visibility == "hidden" || visibility == "collapse") return
        val scale = ctm.scaleFactor()
        if (scale <= 0 || !scale.isFinite()) return
        val tolerance = 0.75 / scale
        val userPolys = subpaths.map { subpath ->
            flattenSubpath(subpath, tolerance, budget) to subpath.closed
        }.filter { it.first.isNotEmpty() }
        if (userPolys.isEmpty()) return
        val devicePolys = userPolys.map { (points, _) ->
            points.map { ctm.apply(it) }
        }
        val bbox = bboxOf(devicePolys) ?: return

        val fillValue = resolved["fill"] ?: "black"
        if (fillValue.trim().lowercase() != "none") {
            val paint = resolvePaint(
                fillValue, bbox, ctm, resolved, context,
                context.alpha * parseOpacity(resolved["fill-opacity"]),
            )
            if (paint != null) {
                val touched = fillPolygons(
                    devicePolys,
                    evenOdd = resolved["fill-rule"] == "evenodd",
                    paint = paint,
                    clip = context.clip,
                )
                if (touched > 0) painted = true
            }
        }

        val strokeValue = resolved["stroke"] ?: "none"
        if (strokeValue.trim().lowercase() == "none") return
        val strokeWidth = parseLength(
            resolved["stroke-width"], diagonal(context),
            fontSizeOf(resolved),
        ) ?: 1.0
        if (strokeWidth <= 0) return
        val paint = resolvePaint(
            strokeValue, bbox, ctm, resolved, context,
            context.alpha * parseOpacity(resolved["stroke-opacity"]),
        ) ?: return
        val dashPattern = parseDashPattern(resolved, context)
        val dashOffset = parseLength(
            resolved["stroke-dashoffset"], diagonal(context),
            fontSizeOf(resolved),
        ) ?: 0.0
        val outlinePolys = mutableListOf<List<Pt>>()
        for ((points, closed) in userPolys) {
            val pieces = if (dashPattern == null) {
                listOf(points to closed)
            } else {
                dashSplit(points, closed, dashPattern, dashOffset)
                    .map { it to false }
            }
            for ((piece, pieceClosed) in pieces) {
                outlinePolys += strokeOutline(
                    piece, pieceClosed, strokeWidth / 2,
                    cap = resolved["stroke-linecap"] ?: "butt",
                    join = resolved["stroke-linejoin"] ?: "miter",
                    miterLimit = parseNumber(
                        resolved["stroke-miterlimit"],
                    ) ?: 4.0,
                ).map { polygon -> polygon.map { ctm.apply(it) } }
            }
        }
        if (outlinePolys.isEmpty()) return
        val touched = fillPolygons(
            outlinePolys, evenOdd = false, paint = paint,
            clip = context.clip,
        )
        if (touched > 0) painted = true
    }

    private fun bboxOf(polys: List<List<Pt>>): DoubleArray? {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (poly in polys) {
            for (point in poly) {
                if (!point.x.isFinite() || !point.y.isFinite()) continue
                minX = min(minX, point.x)
                minY = min(minY, point.y)
                maxX = max(maxX, point.x)
                maxY = max(maxY, point.y)
            }
        }
        if (minX > maxX || minY > maxY) return null
        return doubleArrayOf(minX, minY, maxX, maxY)
    }

    private class Edge(
        val x1: Double, val y1: Double,
        val x2: Double, val y2: Double,
        val dir: Int,
    ) {
        val minY: Double = min(y1, y2)
        val maxY: Double = max(y1, y2)
        fun xAt(y: Double): Double =
            x1 + (y - y1) * (x2 - x1) / (y2 - y1)
    }

    /**
     * Scanline fill (nonzero winding or even-odd) with src-over
     * compositing. Returns pixels touched with alpha > 0.
     */
    private fun fillPolygons(
        polys: List<List<Pt>>,
        evenOdd: Boolean,
        paint: SvgPaint,
        clip: List<List<ClipSet>>,
    ): Int {
        if (bufW <= 0 || bufH <= 0) return 0
        val buckets = Array(bufH) { mutableListOf<Edge>() }
        for (poly in polys) {
            if (poly.size < 2) continue
            for (i in poly.indices) {
                val p1 = poly[i]
                val p2 = poly[(i + 1) % poly.size]
                if (p1.y == p2.y) continue
                if (!p1.x.isFinite() || !p1.y.isFinite() ||
                    !p2.x.isFinite() || !p2.y.isFinite()
                ) {
                    continue
                }
                val edge = Edge(
                    p1.x, p1.y, p2.x, p2.y,
                    dir = if (p2.y > p1.y) 1 else -1,
                )
                val firstScan = ceil(edge.minY - 0.5).toInt()
                    .coerceIn(0, bufH - 1)
                if (edge.maxY > 0.5 && edge.minY < bufH - 0.5) {
                    buckets[firstScan] += edge
                }
            }
        }
        var touched = 0
        val active = mutableListOf<Edge>()
        val crossings = mutableListOf<Pair<Double, Int>>()
        for (scanY in 0 until bufH) {
            active += buckets[scanY]
            val centerY = scanY + 0.5
            active.removeAll { centerY >= it.maxY || centerY < it.minY }
            if (active.isEmpty()) continue
            crossings.clear()
            for (edge in active) {
                crossings += edge.xAt(centerY) to edge.dir
            }
            crossings.sortBy { it.first }
            var winding = 0
            var parity = false
            for (i in crossings.indices) {
                winding += crossings[i].second
                parity = !parity
                if (i + 1 >= crossings.size) break
                val filled = if (evenOdd) parity else winding != 0
                if (!filled) continue
                val xStart = ceil(crossings[i].first - 0.5).toInt()
                    .coerceIn(0, bufW - 1)
                val xEnd = ceil(crossings[i + 1].first - 0.5).toInt() - 1
                if (xEnd < 0 || xStart >= bufW) continue
                val clampedEnd = min(xEnd, bufW - 1)
                for (x in xStart..clampedEnd) {
                    if (clip.isNotEmpty() &&
                        !pointInClip(Pt(x + 0.5, centerY), clip)
                    ) {
                        continue
                    }
                    val src = paint.solidArgb
                        ?: paint.argbAt(x + 0.5, centerY)
                    if ((src ushr 24) == 0) continue
                    val index = scanY * bufW + x
                    buffer[index] = srcOver(buffer[index], src)
                    touched++
                }
            }
        }
        return touched
    }

    private fun srcOver(dst: Int, src: Int): Int {
        val srcA = ((src ushr 24) and 0xFF) / 255.0
        if (srcA >= 1.0) return src
        val dstA = ((dst ushr 24) and 0xFF) / 255.0
        val outA = srcA + dstA * (1 - srcA)
        if (outA <= 0.0) return 0
        fun channel(shift: Int): Int {
            val s = (src shr shift) and 0xFF
            val d = (dst shr shift) and 0xFF
            return ((s * srcA + d * dstA * (1 - srcA)) / outA)
                .roundToInt().coerceIn(0, 255)
        }
        return ((outA * 255).roundToInt().coerceIn(0, 255) shl 24) or
            (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun pointInClip(
        point: Pt,
        clip: List<List<ClipSet>>,
    ): Boolean = clip.all { level ->
        level.any { set ->
            pointInPolys(point, set.polys, set.evenOdd)
        }
    }

    private fun pointInPolys(
        point: Pt,
        polys: List<List<Pt>>,
        evenOdd: Boolean,
    ): Boolean {
        var winding = 0
        var crossings = 0
        for (poly in polys) {
            for (i in poly.indices) {
                val p1 = poly[i]
                val p2 = poly[(i + 1) % poly.size]
                if (p1.y <= point.y) {
                    if (p2.y > point.y &&
                        isLeft(p1, p2, point) > 0
                    ) {
                        winding++
                        crossings++
                    }
                } else {
                    if (p2.y <= point.y &&
                        isLeft(p1, p2, point) < 0
                    ) {
                        winding--
                        crossings++
                    }
                }
            }
        }
        return if (evenOdd) crossings % 2 == 1 else winding != 0
    }

    private fun isLeft(a: Pt, b: Pt, p: Pt): Double =
        (b.x - a.x) * (p.y - a.y) - (p.x - a.x) * (b.y - a.y)

    // -------------------------------------------------------- stroke

    private fun parseDashPattern(
        resolved: Map<String, String>,
        context: SvgContext,
    ): List<Double>? {
        val raw = resolved["stroke-dasharray"]?.trim()?.lowercase()
            ?: return null
        if (raw == "none" || raw.isEmpty()) return null
        val values = raw.split(Regex("""[\s,]+"""))
            .filter { it.isNotEmpty() }
            .mapNotNull {
                parseLength(
                    it, diagonal(context), fontSizeOf(resolved),
                )
            }
            .filter { it >= 0 }
        if (values.isEmpty() || values.all { it == 0.0 }) return null
        return if (values.size % 2 == 1) values + values else values
    }

    /** Split a polyline into dash pieces (user units). */
    private fun dashSplit(
        points: List<Pt>,
        closed: Boolean,
        pattern: List<Double>,
        offset: Double,
    ): List<List<Pt>> {
        val line = if (closed && points.size > 1) {
            points + points.first()
        } else {
            points
        }
        if (line.size < 2) return listOf(line)
        val totalPattern = pattern.sum()
        if (totalPattern <= 0) return listOf(points)
        var patternIndex = 0
        var remaining = pattern[0]
        var skip = ((offset % totalPattern) + totalPattern) % totalPattern
        while (skip > 0) {
            if (skip < remaining) {
                remaining -= skip
                skip = 0.0
            } else {
                skip -= remaining
                patternIndex = (patternIndex + 1) % pattern.size
                remaining = pattern[patternIndex]
            }
        }
        val pieces = mutableListOf<List<Pt>>()
        var currentPiece = mutableListOf<Pt>()
        fun endPiece() {
            if (currentPiece.isNotEmpty()) {
                pieces += currentPiece
                if (pieces.size > 10_000) throw SvgTooComplex()
                currentPiece = mutableListOf()
            }
        }
        for (i in 0 until line.size - 1) {
            var from = line[i]
            val to = line[i + 1]
            var segmentRemaining = (to - from).length()
            if (segmentRemaining <= 0) continue
            val direction = (to - from) * (1.0 / segmentRemaining)
            while (segmentRemaining > 0) {
                val on = patternIndex % 2 == 0
                val step = min(remaining, segmentRemaining)
                if (on) {
                    if (currentPiece.isEmpty()) currentPiece += from
                    currentPiece += from + direction * step
                }
                from += direction * step
                segmentRemaining -= step
                remaining -= step
                if (remaining <= 1e-12) {
                    if (on) endPiece()
                    patternIndex = (patternIndex + 1) % pattern.size
                    remaining = pattern[patternIndex]
                    // Zero-length dash: a dot for round/square caps.
                    if (remaining == 0.0 && patternIndex % 2 == 0) {
                        pieces += listOf(from)
                    }
                }
            }
        }
        endPiece()
        return pieces.filter { it.isNotEmpty() }
    }

    /**
     * Stroke outline polygon(s) for one polyline, in user units:
     * offset chains with miter/bevel/round joins and
     * butt/square/round caps. A closed stroke becomes one
     * self-touching ring polygon (nonzero fill leaves the hole).
     */
    private fun strokeOutline(
        rawPoints: List<Pt>,
        closed: Boolean,
        halfWidth: Double,
        cap: String,
        join: String,
        miterLimit: Double,
    ): List<List<Pt>> {
        val points = mutableListOf<Pt>()
        for (point in rawPoints) {
            if (points.isEmpty() ||
                (point - points.last()).length() > 1e-12
            ) {
                points += point
            }
        }
        if (closed && points.size > 1 &&
            (points.first() - points.last()).length() <= 1e-12
        ) {
            points.removeAt(points.lastIndex)
        }
        if (points.isEmpty()) return emptyList()
        if (points.size == 1) {
            val center = points.first()
            return when (cap) {
                "round" -> listOf(
                    (0 until 16).map { i ->
                        val angle = 2 * Math.PI * i / 16
                        center + Pt(
                            cos(angle) * halfWidth,
                            sin(angle) * halfWidth,
                        )
                    },
                )
                "square" -> listOf(
                    listOf(
                        center + Pt(-halfWidth, -halfWidth),
                        center + Pt(halfWidth, -halfWidth),
                        center + Pt(halfWidth, halfWidth),
                        center + Pt(-halfWidth, halfWidth),
                    ),
                )
                else -> emptyList()
            }
        }
        budget.add(points.size * 4)
        fun direction(from: Pt, to: Pt): Pt {
            val delta = to - from
            val length = delta.length()
            return if (length <= 0) Pt(1.0, 0.0)
            else delta * (1.0 / length)
        }
        fun normal(dir: Pt): Pt = Pt(-dir.y, dir.x)
        fun joinPoints(
            vertex: Pt,
            dirIn: Pt,
            dirOut: Pt,
            side: Double,
        ): List<Pt> {
            val offsetIn = normal(dirIn) * (side * halfWidth)
            val offsetOut = normal(dirOut) * (side * halfWidth)
            val pIn = vertex + offsetIn
            val pOut = vertex + offsetOut
            val cross = dirIn.x * dirOut.y - dirIn.y * dirOut.x
            if (abs(cross) < 1e-12) return listOf(pIn)
            // Outer side of the turn gets the join treatment; the
            // inner side meets at the offset-line intersection.
            val isOuter = (cross > 0) == (side > 0)
            val intersection = lineIntersection(
                pIn, dirIn, pOut, dirOut,
            )
            if (!isOuter) {
                return listOf(intersection ?: pIn)
            }
            return when (join) {
                "bevel" -> listOf(pIn, pOut)
                "round" -> {
                    val startAngle = atan2(offsetIn.y, offsetIn.x)
                    var delta = atan2(offsetOut.y, offsetOut.x) -
                        startAngle
                    while (delta > Math.PI) delta -= 2 * Math.PI
                    while (delta < -Math.PI) delta += 2 * Math.PI
                    val segments = max(
                        2, ceil(abs(delta) / (Math.PI / 8)).toInt(),
                    )
                    (0..segments).map { i ->
                        val angle = startAngle + delta * i / segments
                        vertex + Pt(
                            cos(angle) * halfWidth,
                            sin(angle) * halfWidth,
                        )
                    }
                }
                else -> {
                    // miter (also miter-clip / arcs fall back here)
                    val miter = intersection
                    if (miter != null &&
                        (miter - vertex).length() / halfWidth <=
                        max(miterLimit, 1.0)
                    ) {
                        listOf(miter)
                    } else {
                        listOf(pIn, pOut)
                    }
                }
            }
        }
        val count = points.size
        val leftChain = mutableListOf<Pt>()
        val rightChain = mutableListOf<Pt>()
        for (i in 0 until count) {
            val vertex = points[i]
            val dirIn = when {
                i > 0 -> direction(points[i - 1], vertex)
                closed -> direction(points[count - 1], vertex)
                else -> direction(vertex, points[1])
            }
            val dirOut = when {
                i < count - 1 -> direction(vertex, points[i + 1])
                closed -> direction(vertex, points[0])
                else -> direction(points[count - 2], vertex)
            }
            if (!closed && (i == 0 || i == count - 1)) {
                val dir = if (i == 0) dirOut else dirIn
                leftChain += vertex + normal(dir) * halfWidth
                rightChain += vertex - normal(dir) * halfWidth
            } else {
                leftChain += joinPoints(vertex, dirIn, dirOut, 1.0)
                rightChain += joinPoints(vertex, dirIn, dirOut, -1.0)
            }
        }
        if (closed) {
            return listOf(leftChain + rightChain.reversed())
        }
        fun capPoints(end: Pt, dir: Pt, atStart: Boolean): List<Pt> {
            // Polygon order: end cap runs left -> right through
            // +dir; start cap runs right -> left through -dir.
            val through = if (atStart) dir * -1.0 else dir
            return when (cap) {
                "square" -> {
                    val tip = end + through * halfWidth
                    val side = normal(dir) * halfWidth
                    if (atStart) {
                        listOf(tip - side, tip + side)
                    } else {
                        listOf(tip + side, tip - side)
                    }
                }
                "round" -> {
                    val baseAngle = atan2(through.y, through.x)
                    (1 until 8).map { i ->
                        val angle = baseAngle +
                            (0.5 - i / 8.0) * Math.PI
                        end + Pt(
                            cos(angle) * halfWidth,
                            sin(angle) * halfWidth,
                        )
                    }
                }
                else -> emptyList()
            }
        }
        val startDir = direction(points[0], points[1])
        val endDir = direction(points[count - 2], points[count - 1])
        return listOf(
            leftChain +
                capPoints(points.last(), endDir, atStart = false) +
                rightChain.reversed() +
                capPoints(points.first(), startDir, atStart = true),
        )
    }

    private fun lineIntersection(
        p1: Pt, dir1: Pt, p2: Pt, dir2: Pt,
    ): Pt? {
        val denominator = dir1.x * dir2.y - dir1.y * dir2.x
        if (abs(denominator) < 1e-12) return null
        val delta = p2 - p1
        val t = (delta.x * dir2.y - delta.y * dir2.x) / denominator
        return p1 + dir1 * t
    }

    // -------------------------------------------------------- paint servers

    private fun resolvePaint(
        value: String,
        bbox: DoubleArray,
        ctm: Mat,
        resolved: Map<String, String>,
        context: SvgContext,
        alphaScale: Double,
    ): SvgPaint? {
        val raw = value.trim()
        if (raw.lowercase() == "none") return null
        fun solidColor(token: String): SvgPaint? {
            if (token.trim().lowercase() == "currentcolor") {
                val argb = parseColor(resolved["color"]) ?: 0xFF000000.toInt()
                return SvgPaint.Solid(withAlphaScale(argb, alphaScale))
            }
            val argb = parseColor(token) ?: return null
            return SvgPaint.Solid(withAlphaScale(argb, alphaScale))
        }
        val urlMatch = Regex(
            """^url\(\s*['"]?#([^'")]+)['"]?\s*\)\s*(.*)$""",
        ).find(raw)
        if (urlMatch == null) return solidColor(raw)
        val target = ids[urlMatch.groupValues[1]]
        val fallback = urlMatch.groupValues[2].trim()
        if (target != null &&
            (target.name == "lineargradient" ||
                target.name == "radialgradient")
        ) {
            gradientPaint(
                target, bbox, ctm, resolved, context, alphaScale,
            )?.let { return it }
        }
        // Pattern / unknown paint server: the fallback paint if the
        // author gave one, else no paint (documented subset).
        return if (fallback.isNotEmpty() &&
            fallback.lowercase() != "none"
        ) {
            solidColor(fallback)
        } else {
            null
        }
    }

    private fun gradientPaint(
        element: SvgElement,
        bbox: DoubleArray,
        ctm: Mat,
        resolved: Map<String, String>,
        context: SvgContext,
        alphaScale: Double,
    ): SvgPaint? {
        // Attributes and stops inherit through href chains.
        val attrs = mutableMapOf<String, String>()
        var stops: List<SvgElement> = emptyList()
        var current: SvgElement? = element
        var depth = 0
        while (current != null && depth < 8) {
            for ((name, attrValue) in current.attrs) {
                if (name !in attrs) attrs[name] = attrValue
            }
            if (stops.isEmpty()) {
                stops = current.childElements()
                    .filter { it.name == "stop" }
            }
            val href = current.attr("href")
                ?: current.attr("xlink:href")
            current = href?.takeIf { it.startsWith("#") }
                ?.let { ids[it.drop(1)] }
            depth++
        }
        if (stops.isEmpty()) return null
        var lastOffset = 0.0
        val stopList = stops.map { stop ->
            val offsetRaw = stop.attr("offset")?.trim() ?: "0"
            var offset = if (offsetRaw.endsWith("%")) {
                (parseNumber(offsetRaw) ?: 0.0) / 100.0
            } else {
                parseNumber(offsetRaw) ?: 0.0
            }
            offset = offset.coerceIn(0.0, 1.0)
            if (offset < lastOffset) offset = lastOffset
            lastOffset = offset
            val stopStyle = resolveStyle(stop, context.inherited)
            val colorValue = stopStyle["stop-color"] ?: "black"
            val argb = if (colorValue.trim().lowercase() ==
                "currentcolor"
            ) {
                parseColor(resolved["color"]) ?: 0xFF000000.toInt()
            } else {
                parseColor(colorValue) ?: 0xFF000000.toInt()
            }
            offset to withAlphaScale(
                argb, parseOpacity(stopStyle["stop-opacity"]),
            )
        }
        if (stopList.size == 1) {
            return SvgPaint.Solid(
                withAlphaScale(stopList.first().second, alphaScale),
            )
        }
        val userSpace = attrs["gradientUnits"] == "userSpaceOnUse"
        val gradientTransform = attrs["gradientTransform"]
            ?.let { parseTransform(it) } ?: Mat.IDENTITY
        val inverseGradientTransform = gradientTransform.inverse()
            ?: return null
        val deviceToGradient: Mat
        fun coord(
            name: String,
            default: Double,
            percentBase: Double,
        ): Double {
            val raw = attrs[name] ?: return default
            return if (userSpace) {
                parseLength(raw, percentBase, fontSizeOf(resolved))
                    ?: default
            } else {
                val trimmed = raw.trim()
                if (trimmed.endsWith("%")) {
                    (parseNumber(trimmed) ?: default * 100) / 100.0
                } else {
                    parseNumber(trimmed) ?: default
                }
            }
        }
        if (userSpace) {
            val inverseCtm = ctm.inverse() ?: return null
            deviceToGradient = inverseGradientTransform * inverseCtm
        } else {
            val bboxW = bbox[2] - bbox[0]
            val bboxH = bbox[3] - bbox[1]
            if (bboxW <= 0 || bboxH <= 0) return null
            val toBbox = Mat(
                1 / bboxW, 0.0, 0.0, 1 / bboxH,
                -bbox[0] / bboxW, -bbox[1] / bboxH,
            )
            deviceToGradient = inverseGradientTransform * toBbox
        }
        val spread = attrs["spreadMethod"]?.lowercase() ?: "pad"
        val tAt: (Pt) -> Double = if (element.name == "lineargradient") {
            val x1 = coord("x1", 0.0, context.viewportW)
            val y1 = coord("y1", 0.0, context.viewportH)
            val x2 = coord("x2", if (userSpace) context.viewportW else 1.0, context.viewportW)
            val y2 = coord("y2", 0.0, context.viewportH)
            val dx = x2 - x1
            val dy = y2 - y1
            val lengthSq = dx * dx + dy * dy
            ({ point: Pt ->
                if (lengthSq <= 0) {
                    1.0
                } else {
                    ((point.x - x1) * dx + (point.y - y1) * dy) /
                        lengthSq
                }
            })
        } else {
            val cx = coord("cx", if (userSpace) context.viewportW / 2 else 0.5, context.viewportW)
            val cy = coord("cy", if (userSpace) context.viewportH / 2 else 0.5, context.viewportH)
            val r = coord("r", if (userSpace) diagonal(context) / 2 else 0.5, diagonal(context))
            val fx = coord("fx", cx, context.viewportW)
            val fy = coord("fy", cy, context.viewportH)
            val fr = coord("fr", 0.0, diagonal(context))
            ({ point: Pt ->
                // Solve |p - (f + t·(c-f))| = fr + t·(r-fr).
                val dcx = cx - fx
                val dcy = cy - fy
                val ex = point.x - fx
                val ey = point.y - fy
                val dr = r - fr
                val a = dcx * dcx + dcy * dcy - dr * dr
                val b = -2 * (ex * dcx + ey * dcy + fr * dr)
                val c = ex * ex + ey * ey - fr * fr
                when {
                    abs(a) < 1e-12 ->
                        if (abs(b) < 1e-12) 1.0 else -c / b
                    else -> {
                        val discriminant = b * b - 4 * a * c
                        if (discriminant < 0) {
                            1.0
                        } else {
                            val root = sqrt(discriminant)
                            max(
                                (-b + root) / (2 * a),
                                (-b - root) / (2 * a),
                            )
                        }
                    }
                }
            })
        }
        return SvgPaint.Gradient(
            deviceToGradient, stopList, spread, alphaScale, tAt,
        )
    }

    // -------------------------------------------------------- text

    private class TextRun(
        val text: String,
        val resolved: Map<String, String>,
        val x: Double?,
        val y: Double?,
        val dx: Double,
        val dy: Double,
    )

    /**
     * `<text>`/`<tspan>` in the built-in 3×5 face (small caps for
     * lowercase): labels stay legible at print size without a font
     * dependency. text-anchor, font-size, letter-spacing, fill /
     * stroke, faux-bold and underline are honoured; textLength,
     * rotation and textPath layout are out of subset.
     */
    private fun renderText(
        element: SvgElement,
        ctm: Mat,
        context: SvgContext,
        resolved: Map<String, String>,
    ) {
        if (resolved["visibility"] == "hidden") return
        val runs = mutableListOf<TextRun>()
        fun collect(
            parent: SvgElement,
            parentStyle: Map<String, String>,
        ) {
            for (node in parent.children) {
                when (node) {
                    is SvgNode.Text -> {
                        val collapsed = node.text
                            .replace(Regex("\\s+"), " ")
                        if (collapsed.isNotEmpty()) {
                            runs += TextRun(
                                collapsed, parentStyle,
                                null, null, 0.0, 0.0,
                            )
                        }
                    }
                    is SvgNode.El -> {
                        val child = node.element
                        if (child.name == "tspan" ||
                            child.name == "textpath" ||
                            child.name == "a"
                        ) {
                            val childStyle = resolveStyle(
                                child, childInherited(parentStyle),
                            )
                            if (childStyle["display"] == "none") continue
                            val before = runs.size
                            collect(child, childStyle)
                            if (runs.size > before) {
                                val first = runs[before]
                                runs[before] = TextRun(
                                    first.text, first.resolved,
                                    parseLength(
                                        child.attr("x"),
                                        context.viewportW,
                                        fontSizeOf(childStyle),
                                    ) ?: first.x,
                                    parseLength(
                                        child.attr("y"),
                                        context.viewportH,
                                        fontSizeOf(childStyle),
                                    ) ?: first.y,
                                    parseLength(
                                        child.attr("dx"),
                                        context.viewportW,
                                        fontSizeOf(childStyle),
                                    ) ?: first.dx,
                                    parseLength(
                                        child.attr("dy"),
                                        context.viewportH,
                                        fontSizeOf(childStyle),
                                    ) ?: first.dy,
                                )
                            }
                        }
                    }
                }
            }
        }
        collect(element, resolved)
        if (runs.isEmpty()) return
        // Trim the chunk's outer whitespace for anchoring.
        runs[0] = TextRun(
            runs[0].text.trimStart(), runs[0].resolved,
            runs[0].x, runs[0].y, runs[0].dx, runs[0].dy,
        )
        val lastIndex = runs.lastIndex
        runs[lastIndex] = TextRun(
            runs[lastIndex].text.trimEnd(), runs[lastIndex].resolved,
            runs[lastIndex].x, runs[lastIndex].y,
            runs[lastIndex].dx, runs[lastIndex].dy,
        )
        val visibleRuns = runs.filter { it.text.isNotEmpty() }
        if (visibleRuns.isEmpty()) return

        fun unitOf(style: Map<String, String>): Double =
            fontSizeOf(style) * 0.14
        fun advanceOf(run: TextRun): Double {
            val spacing = parseLength(
                run.resolved["letter-spacing"], null,
                fontSizeOf(run.resolved),
            ) ?: 0.0
            return run.text.length *
                (unitOf(run.resolved) * 4 + spacing)
        }
        val totalWidth = visibleRuns.sumOf { advanceOf(it) }
        val anchor = resolved["text-anchor"]?.lowercase() ?: "start"
        val anchorOffset = when (anchor) {
            "middle" -> totalWidth / 2
            "end" -> totalWidth
            else -> 0.0
        }
        var cursorX = lengthAttr(
            element, "x", context.viewportW, resolved,
        ) - anchorOffset + (parseLength(
            element.attr("dx"), context.viewportW, fontSizeOf(resolved),
        ) ?: 0.0)
        var baselineY = lengthAttr(
            element, "y", context.viewportH, resolved,
        ) + (parseLength(
            element.attr("dy"), context.viewportH, fontSizeOf(resolved),
        ) ?: 0.0)

        for (run in visibleRuns) {
            if (run.x != null) cursorX = run.x
            if (run.y != null) baselineY = run.y
            cursorX += run.dx
            baselineY += run.dy
            val unit = unitOf(run.resolved)
            val spacing = parseLength(
                run.resolved["letter-spacing"], null,
                fontSizeOf(run.resolved),
            ) ?: 0.0
            val subpaths = mutableListOf<Subpath>()
            var charX = cursorX
            for (ch in run.text) {
                subpaths += glyphSubpaths(ch, charX, baselineY, unit)
                charX += unit * 4 + spacing
            }
            val weight = run.resolved["font-weight"]?.lowercase()
            val bold = weight == "bold" || weight == "bolder" ||
                (weight?.toIntOrNull() ?: 0) >= 600
            val runStyle = if (bold &&
                (run.resolved["stroke"] ?: "none") == "none"
            ) {
                run.resolved + mapOf(
                    "stroke" to (run.resolved["fill"] ?: "black"),
                    "stroke-width" to (unit * 0.35).toString(),
                )
            } else {
                run.resolved
            }
            if (subpaths.isNotEmpty()) {
                paintSubpaths(subpaths, ctm, runStyle, context)
            }
            val decoration = run.resolved["text-decoration"]
                ?: element.attr("text-decoration")
            if (decoration?.contains("underline") == true) {
                val underline = listOf(
                    Subpath(
                        Pt(cursorX, baselineY + unit * 0.9),
                        listOf(
                            Seg.Line(
                                Pt(
                                    cursorX + advanceOf(run) - spacing,
                                    baselineY + unit * 0.9,
                                ),
                            ),
                        ),
                    ),
                )
                paintSubpaths(
                    underline, ctm,
                    run.resolved + mapOf(
                        "fill" to "none",
                        "stroke" to (run.resolved["fill"] ?: "black"),
                        "stroke-width" to (unit * 0.3).toString(),
                    ),
                    context,
                )
            }
            cursorX += advanceOf(run)
        }
    }

    private fun glyphSubpaths(
        ch: Char,
        x: Double,
        baselineY: Double,
        unit: Double,
    ): List<Subpath> {
        if (ch == ' ') return emptyList()
        val lower = ch.isLowerCase()
        val glyph = GLYPHS[ch.uppercaseChar()] ?: GLYPHS.getValue('�')
        val cellH = if (lower) unit * 0.8 else unit
        val top = baselineY - 5 * cellH
        val subpaths = mutableListOf<Subpath>()
        glyph.forEachIndexed { row, line ->
            var col = 0
            while (col < line.length) {
                if (line[col] != '#') {
                    col++
                    continue
                }
                var end = col
                while (end + 1 < line.length && line[end + 1] == '#') {
                    end++
                }
                val rectX = x + col * unit
                val rectY = top + row * cellH
                val rectW = (end - col + 1) * unit
                subpaths += Subpath(
                    Pt(rectX, rectY),
                    listOf(
                        Seg.Line(Pt(rectX + rectW, rectY)),
                        Seg.Line(Pt(rectX + rectW, rectY + cellH)),
                        Seg.Line(Pt(rectX, rectY + cellH)),
                    ),
                    closed = true,
                )
                col = end + 1
            }
        }
        budget.add(subpaths.size * 4)
        return subpaths
    }
}

// ------------------------------------------------------------ viewBox / transform

private fun parseViewBox(element: SvgElement): ViewBox? {
    val numbers = parseNumberList(element.attr("viewBox"))
    if (numbers.size != 4) return null
    val (x, y, w, h) = numbers
    if (w <= 0 || h <= 0) return null
    return ViewBox(x, y, w, h)
}

/** (align, meetOrSlice) from preserveAspectRatio. */
private fun preserveAspectRatio(
    element: SvgElement,
): Pair<String, String> {
    val raw = element.attr("preserveAspectRatio")?.trim()
        ?: return "xMidYMid" to "meet"
    val parts = raw.split(Regex("\\s+"))
        .filter { it.isNotEmpty() && it != "defer" }
    val align = parts.getOrNull(0) ?: "xMidYMid"
    val meetOrSlice = parts.getOrNull(1) ?: "meet"
    return align to meetOrSlice
}

private fun viewBoxMatrix(
    viewBox: ViewBox?,
    viewportW: Double,
    viewportH: Double,
    preserveAspectRatio: Pair<String, String>,
): Mat {
    if (viewBox == null) return Mat.IDENTITY
    val (align, meetOrSlice) = preserveAspectRatio
    if (align == "none") {
        return Mat.scale(
            viewportW / viewBox.w, viewportH / viewBox.h,
        ) * Mat.translate(-viewBox.x, -viewBox.y)
    }
    val scaleX = viewportW / viewBox.w
    val scaleY = viewportH / viewBox.h
    val scale = if (meetOrSlice == "slice") {
        max(scaleX, scaleY)
    } else {
        min(scaleX, scaleY)
    }
    val alignX = when {
        align.startsWith("xMin") -> 0.0
        align.startsWith("xMax") -> 1.0
        else -> 0.5
    }
    val alignY = when {
        align.contains("YMin") -> 0.0
        align.contains("YMax") -> 1.0
        else -> 0.5
    }
    return Mat.translate(
        (viewportW - viewBox.w * scale) * alignX - viewBox.x * scale,
        (viewportH - viewBox.h * scale) * alignY - viewBox.y * scale,
    ) * Mat.scale(scale, scale)
}

private fun parseTransform(value: String): Mat {
    var result = Mat.IDENTITY
    val pattern = Regex("""([a-zA-Z]+)\s*\(([^)]*)\)""")
    for (match in pattern.findAll(value)) {
        val args = parseNumberList(match.groupValues[2])
        val matrix = when (match.groupValues[1].lowercase()) {
            "matrix" -> if (args.size >= 6) {
                Mat(args[0], args[1], args[2], args[3], args[4], args[5])
            } else {
                Mat.IDENTITY
            }
            "translate" -> Mat.translate(
                args.getOrElse(0) { 0.0 }, args.getOrElse(1) { 0.0 },
            )
            "scale" -> Mat.scale(
                args.getOrElse(0) { 1.0 },
                args.getOrElse(1) { args.getOrElse(0) { 1.0 } },
            )
            "rotate" -> {
                val angle = args.getOrElse(0) { 0.0 }
                if (args.size >= 3) {
                    Mat.translate(args[1], args[2]) *
                        Mat.rotate(angle) *
                        Mat.translate(-args[1], -args[2])
                } else {
                    Mat.rotate(angle)
                }
            }
            "skewx" -> Mat(
                1.0, 0.0,
                tan(Math.toRadians(args.getOrElse(0) { 0.0 })),
                1.0, 0.0, 0.0,
            )
            "skewy" -> Mat(
                1.0,
                tan(Math.toRadians(args.getOrElse(0) { 0.0 })),
                0.0, 1.0, 0.0, 0.0,
            )
            else -> Mat.IDENTITY
        }
        result *= matrix
    }
    return result
}

// ------------------------------------------------------------ path data

/**
 * Full SVG path grammar: M/L/H/V/C/S/Q/T/A/Z, absolute and
 * relative, implicit repeats, packed arc flags. Malformed data
 * stops the path (what parsed still prints); command overflow
 * throws [SvgTooComplex] via the point budget checks.
 */
private fun parsePathData(
    data: String,
    budget: PointBudget,
): List<Subpath> {
    var pos = 0
    fun skipSeparators() {
        while (pos < data.length &&
            (data[pos].isWhitespace() || data[pos] == ',')
        ) {
            pos++
        }
    }
    fun peekCommand(): Char? {
        skipSeparators()
        return if (pos < data.length && data[pos].isLetter()) {
            data[pos]
        } else {
            null
        }
    }
    fun readNumber(): Double? {
        skipSeparators()
        if (pos >= data.length) return null
        val match = NUMBER_PREFIX.find(data.substring(pos))
            ?: return null
        pos += match.value.length
        return match.value.toDoubleOrNull()
    }
    fun readFlag(): Boolean? {
        skipSeparators()
        if (pos >= data.length) return null
        return when (data[pos]) {
            '0' -> {
                pos++
                false
            }
            '1' -> {
                pos++
                true
            }
            else -> null
        }
    }
    fun hasNumber(): Boolean {
        skipSeparators()
        return pos < data.length &&
            (data[pos].isDigit() || data[pos] in "+-.")
    }

    val subpaths = mutableListOf<Subpath>()
    var start: Pt? = null
    var current = Pt(0.0, 0.0)
    var segs = mutableListOf<Seg>()
    var closed = false
    var prevCubicControl: Pt? = null
    var prevQuadControl: Pt? = null
    var command: Char? = null
    var iterations = 0

    fun flush() {
        val subpathStart = start ?: return
        if (segs.isNotEmpty() || closed) {
            subpaths += Subpath(subpathStart, segs.toList(), closed)
        }
        segs = mutableListOf()
        closed = false
    }
    fun beginSubpath(point: Pt) {
        flush()
        start = point
        current = point
        prevCubicControl = null
        prevQuadControl = null
    }
    fun ensureSubpath() {
        if (start == null) beginSubpath(current)
    }

    while (true) {
        if (++iterations > 40_000) throw SvgTooComplex()
        val nextCommand = peekCommand()
        if (nextCommand != null) {
            command = nextCommand
            pos++
            if (command == 'Z' || command == 'z') {
                val subpathStart = start
                if (subpathStart != null) {
                    closed = true
                    current = subpathStart
                    flush()
                    start = null
                }
                command = null
                prevCubicControl = null
                prevQuadControl = null
                continue
            }
        } else if (command == null || !hasNumber()) {
            break
        }
        val cmd = command
        val relative = cmd.isLowerCase()
        fun point(x: Double, y: Double): Pt =
            if (relative) Pt(current.x + x, current.y + y)
            else Pt(x, y)
        when (cmd.uppercaseChar()) {
            'M' -> {
                val x = readNumber() ?: break
                val y = readNumber() ?: break
                beginSubpath(point(x, y))
                // Subsequent coordinate pairs are implicit linetos.
                command = if (relative) 'l' else 'L'
            }
            'L' -> {
                val x = readNumber() ?: break
                val y = readNumber() ?: break
                ensureSubpath()
                val to = point(x, y)
                segs += Seg.Line(to)
                current = to
                prevCubicControl = null
                prevQuadControl = null
            }
            'H' -> {
                val x = readNumber() ?: break
                ensureSubpath()
                val to = Pt(
                    if (relative) current.x + x else x, current.y,
                )
                segs += Seg.Line(to)
                current = to
                prevCubicControl = null
                prevQuadControl = null
            }
            'V' -> {
                val y = readNumber() ?: break
                ensureSubpath()
                val to = Pt(
                    current.x,
                    if (relative) current.y + y else y,
                )
                segs += Seg.Line(to)
                current = to
                prevCubicControl = null
                prevQuadControl = null
            }
            'C' -> {
                val x1 = readNumber() ?: break
                val y1 = readNumber() ?: break
                val x2 = readNumber() ?: break
                val y2 = readNumber() ?: break
                val x = readNumber() ?: break
                val y = readNumber() ?: break
                ensureSubpath()
                val c1 = point(x1, y1)
                val c2 = point(x2, y2)
                val to = point(x, y)
                segs += Seg.Cubic(c1, c2, to)
                prevCubicControl = c2
                prevQuadControl = null
                current = to
            }
            'S' -> {
                val x2 = readNumber() ?: break
                val y2 = readNumber() ?: break
                val x = readNumber() ?: break
                val y = readNumber() ?: break
                ensureSubpath()
                val c1 = prevCubicControl?.let {
                    Pt(2 * current.x - it.x, 2 * current.y - it.y)
                } ?: current
                val c2 = point(x2, y2)
                val to = point(x, y)
                segs += Seg.Cubic(c1, c2, to)
                prevCubicControl = c2
                prevQuadControl = null
                current = to
            }
            'Q' -> {
                val x1 = readNumber() ?: break
                val y1 = readNumber() ?: break
                val x = readNumber() ?: break
                val y = readNumber() ?: break
                ensureSubpath()
                val control = point(x1, y1)
                val to = point(x, y)
                segs += Seg.Quad(control, to)
                prevQuadControl = control
                prevCubicControl = null
                current = to
            }
            'T' -> {
                val x = readNumber() ?: break
                val y = readNumber() ?: break
                ensureSubpath()
                val control = prevQuadControl?.let {
                    Pt(2 * current.x - it.x, 2 * current.y - it.y)
                } ?: current
                val to = point(x, y)
                segs += Seg.Quad(control, to)
                prevQuadControl = control
                prevCubicControl = null
                current = to
            }
            'A' -> {
                val rx = readNumber() ?: break
                val ry = readNumber() ?: break
                val rotation = readNumber() ?: break
                val largeArc = readFlag() ?: break
                val sweep = readFlag() ?: break
                val x = readNumber() ?: break
                val y = readNumber() ?: break
                ensureSubpath()
                val to = point(x, y)
                segs += arcToCubics(
                    current, abs(rx), abs(ry), rotation,
                    largeArc, sweep, to,
                )
                prevCubicControl = null
                prevQuadControl = null
                current = to
            }
            else -> break
        }
        budget.add(1)
    }
    flush()
    return subpaths
}

/** Elliptical arc (endpoint form) as cubic segments. */
private fun arcToCubics(
    from: Pt,
    rxIn: Double,
    ryIn: Double,
    rotationDegrees: Double,
    largeArc: Boolean,
    sweep: Boolean,
    to: Pt,
): List<Seg> {
    if (from == to) return emptyList()
    if (rxIn <= 0 || ryIn <= 0) return listOf(Seg.Line(to))
    var rx = rxIn
    var ry = ryIn
    val phi = Math.toRadians(rotationDegrees % 360)
    val cosPhi = cos(phi)
    val sinPhi = sin(phi)
    val halfDelta = (from - to) * 0.5
    val x1p = cosPhi * halfDelta.x + sinPhi * halfDelta.y
    val y1p = -sinPhi * halfDelta.x + cosPhi * halfDelta.y
    val lambda = x1p * x1p / (rx * rx) + y1p * y1p / (ry * ry)
    if (lambda > 1) {
        val scale = sqrt(lambda)
        rx *= scale
        ry *= scale
    }
    val numerator = rx * rx * ry * ry -
        rx * rx * y1p * y1p - ry * ry * x1p * x1p
    val denominator = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    var factor = if (denominator <= 0) {
        0.0
    } else {
        sqrt(max(0.0, numerator / denominator))
    }
    if (largeArc == sweep) factor = -factor
    val cxp = factor * rx * y1p / ry
    val cyp = -factor * ry * x1p / rx
    val center = Pt(
        cosPhi * cxp - sinPhi * cyp + (from.x + to.x) / 2,
        sinPhi * cxp + cosPhi * cyp + (from.y + to.y) / 2,
    )
    fun angleOf(ux: Double, uy: Double, vx: Double, vy: Double): Double {
        val dot = ux * vx + uy * vy
        val length = hypot(ux, uy) * hypot(vx, vy)
        var angle = acos((dot / length).coerceIn(-1.0, 1.0))
        if (ux * vy - uy * vx < 0) angle = -angle
        return angle
    }
    val startAngle = angleOf(
        1.0, 0.0, (x1p - cxp) / rx, (y1p - cyp) / ry,
    )
    var deltaAngle = angleOf(
        (x1p - cxp) / rx, (y1p - cyp) / ry,
        (-x1p - cxp) / rx, (-y1p - cyp) / ry,
    )
    if (!sweep && deltaAngle > 0) deltaAngle -= 2 * Math.PI
    if (sweep && deltaAngle < 0) deltaAngle += 2 * Math.PI
    val segments = max(
        1, ceil(abs(deltaAngle) / (Math.PI / 2)).toInt(),
    )
    val segmentAngle = deltaAngle / segments
    val kappa = 4.0 / 3.0 * tan(segmentAngle / 4)
    fun ellipsePoint(angle: Double): Pt {
        val ex = rx * cos(angle)
        val ey = ry * sin(angle)
        return Pt(
            center.x + cosPhi * ex - sinPhi * ey,
            center.y + sinPhi * ex + cosPhi * ey,
        )
    }
    fun ellipseDerivative(angle: Double): Pt {
        val ex = -rx * sin(angle)
        val ey = ry * cos(angle)
        return Pt(
            cosPhi * ex - sinPhi * ey,
            sinPhi * ex + cosPhi * ey,
        )
    }
    val result = mutableListOf<Seg>()
    var angle = startAngle
    var segmentStart = from
    repeat(segments) {
        val nextAngle = angle + segmentAngle
        val segmentEnd = ellipsePoint(nextAngle)
        val c1 = segmentStart + ellipseDerivative(angle) * kappa
        val c2 = segmentEnd - ellipseDerivative(nextAngle) * kappa
        result += Seg.Cubic(c1, c2, segmentEnd)
        segmentStart = segmentEnd
        angle = nextAngle
    }
    return result
}

// ------------------------------------------------------------ 3x5 face

private fun glyph(vararg rows: String): List<String> = rows.toList()

private val GLYPHS: Map<Char, List<String>> = mapOf(
    'A' to glyph(".#.", "#.#", "###", "#.#", "#.#"),
    'B' to glyph("##.", "#.#", "##.", "#.#", "##."),
    'C' to glyph(".##", "#..", "#..", "#..", ".##"),
    'D' to glyph("##.", "#.#", "#.#", "#.#", "##."),
    'E' to glyph("###", "#..", "##.", "#..", "###"),
    'F' to glyph("###", "#..", "##.", "#..", "#.."),
    'G' to glyph(".##", "#..", "#.#", "#.#", ".#."),
    'H' to glyph("#.#", "#.#", "###", "#.#", "#.#"),
    'I' to glyph("###", ".#.", ".#.", ".#.", "###"),
    'J' to glyph("..#", "..#", "..#", "#.#", ".#."),
    'K' to glyph("#.#", "#.#", "##.", "#.#", "#.#"),
    'L' to glyph("#..", "#..", "#..", "#..", "###"),
    'M' to glyph("#.#", "###", "#.#", "#.#", "#.#"),
    'N' to glyph("#.#", "###", "###", "#.#", "#.#"),
    'O' to glyph(".#.", "#.#", "#.#", "#.#", ".#."),
    'P' to glyph("##.", "#.#", "##.", "#..", "#.."),
    'Q' to glyph(".#.", "#.#", "#.#", "##.", ".##"),
    'R' to glyph("##.", "#.#", "##.", "#.#", "#.#"),
    'S' to glyph(".##", "#..", ".#.", "..#", "##."),
    'T' to glyph("###", ".#.", ".#.", ".#.", ".#."),
    'U' to glyph("#.#", "#.#", "#.#", "#.#", ".#."),
    'V' to glyph("#.#", "#.#", "#.#", "#.#", ".#."),
    'W' to glyph("#.#", "#.#", "#.#", "###", "#.#"),
    'X' to glyph("#.#", "#.#", ".#.", "#.#", "#.#"),
    'Y' to glyph("#.#", "#.#", ".#.", ".#.", ".#."),
    'Z' to glyph("###", "..#", ".#.", "#..", "###"),
    '0' to glyph("###", "#.#", "#.#", "#.#", "###"),
    '1' to glyph(".#.", "##.", ".#.", ".#.", "###"),
    '2' to glyph("##.", "..#", ".#.", "#..", "###"),
    '3' to glyph("##.", "..#", ".#.", "..#", "##."),
    '4' to glyph("#.#", "#.#", "###", "..#", "..#"),
    '5' to glyph("###", "#..", "##.", "..#", "##."),
    '6' to glyph(".##", "#..", "##.", "#.#", ".#."),
    '7' to glyph("###", "..#", ".#.", ".#.", ".#."),
    '8' to glyph(".#.", "#.#", ".#.", "#.#", ".#."),
    '9' to glyph(".#.", "#.#", ".##", "..#", "##."),
    '.' to glyph("...", "...", "...", "...", ".#."),
    ',' to glyph("...", "...", "...", ".#.", "#.."),
    ':' to glyph("...", ".#.", "...", ".#.", "..."),
    ';' to glyph("...", ".#.", "...", ".#.", "#.."),
    '!' to glyph(".#.", ".#.", ".#.", "...", ".#."),
    '?' to glyph("##.", "..#", ".#.", "...", ".#."),
    '\'' to glyph(".#.", ".#.", "...", "...", "..."),
    '"' to glyph("#.#", "#.#", "...", "...", "..."),
    '-' to glyph("...", "...", "###", "...", "..."),
    '+' to glyph("...", ".#.", "###", ".#.", "..."),
    '=' to glyph("...", "###", "...", "###", "..."),
    '/' to glyph("..#", "..#", ".#.", "#..", "#.."),
    '\\' to glyph("#..", "#..", ".#.", "..#", "..#"),
    '(' to glyph("..#", ".#.", ".#.", ".#.", "..#"),
    ')' to glyph("#..", ".#.", ".#.", ".#.", "#.."),
    '[' to glyph(".##", ".#.", ".#.", ".#.", ".##"),
    ']' to glyph("##.", ".#.", ".#.", ".#.", "##."),
    '%' to glyph("#.#", "..#", ".#.", "#..", "#.#"),
    '&' to glyph(".#.", "#.#", ".#.", "#.#", ".##"),
    '*' to glyph("...", "#.#", ".#.", "#.#", "..."),
    '#' to glyph("#.#", "###", "#.#", "###", "#.#"),
    '@' to glyph(".#.", "#.#", "###", "#..", ".##"),
    '$' to glyph(".##", "##.", ".#.", "..#", "##."),
    '<' to glyph("..#", ".#.", "#..", ".#.", "..#"),
    '>' to glyph("#..", ".#.", "..#", ".#.", "#.."),
    '|' to glyph(".#.", ".#.", ".#.", ".#.", ".#."),
    '_' to glyph("...", "...", "...", "...", "###"),
    '~' to glyph("...", "...", ".##", "##.", "..."),
    '^' to glyph(".#.", "#.#", "...", "...", "..."),
    '`' to glyph("#..", ".#.", "...", "...", "..."),
    '{' to glyph("..#", ".#.", "##.", ".#.", "..#"),
    '}' to glyph("#..", ".#.", ".##", ".#.", "#.."),
    '°' to glyph(".#.", "#.#", "...", "...", "..."),
    '×' to glyph("...", "#.#", ".#.", "#.#", "..."),
    '÷' to glyph("...", ".#.", "###", ".#.", "..."),
    '→' to glyph("...", "..#", "###", "..#", "..."),
    '←' to glyph("...", "#..", "###", "#..", "..."),
    '·' to glyph("...", "...", ".#.", "...", "..."),
    '�' to glyph("###", "#.#", "#.#", "#.#", "###"),
)
