package io.github.frxdwashere.knowly.feature.reader

/**
 * Small, total Markdown reader for lesson/module block text.
 *
 * Knowly content is authored Markdown with inline LaTeX (`$…$`, `$$…$$`)
 * and exact-substring highlights ([io.github.frxdwashere.knowly.core.model.ContentBlock.highlightedText]).
 * No Markdown library is on the catalog, so this parser covers the subset
 * authored content actually uses — headings, paragraphs, lists, quotes,
 * fenced code, tables, rules, emphasis/strong/code/links/images and math —
 * and never throws: anything unrecognised degrades to literal text, so
 * content is never silently dropped. Parsing is pure and unit-tested;
 * rendering lives in BlockRenderer.kt.
 */

sealed interface MdInline {
    data class Text(val text: String) : MdInline
    data class Strong(val children: List<MdInline>) : MdInline
    data class Emphasis(val children: List<MdInline>) : MdInline
    data class Strikethrough(val children: List<MdInline>) : MdInline
    data class Code(val text: String) : MdInline
    data class Link(val label: List<MdInline>, val url: String) : MdInline
    data class Image(val alt: String, val url: String) : MdInline

    /** Inline (`$…$`) or display (`$$…$$`) LaTeX, delimiters stripped. */
    data class Math(val latex: String, val display: Boolean = false) : MdInline

    /** Author-highlighted span (exact substring of the source block). */
    data class Highlight(val children: List<MdInline>) : MdInline
}

sealed interface MdNode {
    data class Heading(val level: Int, val inlines: List<MdInline>) : MdNode
    data class Paragraph(val inlines: List<MdInline>) : MdNode
    data class ListBlock(
        val ordered: Boolean,
        val start: Int,
        val items: List<Item>,
    ) : MdNode {
        data class Item(val level: Int, val inlines: List<MdInline>)
    }

    data class Quote(val children: List<MdNode>) : MdNode
    data class CodeBlock(val code: String, val language: String? = null) : MdNode
    data class Table(
        val headers: List<List<MdInline>>,
        val rows: List<List<List<MdInline>>>,
    ) : MdNode

    data class MathBlock(val latex: String) : MdNode
    data object Rule : MdNode
}

private const val HL_START = '\u0001'
private const val HL_END = '\u0002'

/**
 * Wrap exact, case-sensitive [highlights] occurrences in sentinel markers
 * before parsing, so a highlight survives inline formatting inside it.
 * Longest first, non-overlapping; highlights that are not substrings of
 * [source] (damaged content) are ignored rather than invented.
 */
internal fun markHighlights(source: String, highlights: List<String>): String {
    val wanted = highlights.filter { it.isNotEmpty() }
        .distinct().sortedByDescending { it.length }
    if (wanted.isEmpty()) return source
    val taken = BooleanArray(source.length)
    val marks = mutableListOf<Pair<Int, Int>>()
    for (highlight in wanted) {
        var from = 0
        while (true) {
            val at = source.indexOf(highlight, from)
            if (at < 0) break
            val end = at + highlight.length
            if ((at until end).none { taken[it] }) {
                for (i in at until end) taken[i] = true
                marks += at to end
            }
            from = at + 1
        }
    }
    if (marks.isEmpty()) return source
    val out = StringBuilder(source.length + marks.size * 2)
    var cursor = 0
    for ((start, end) in marks.sortedBy { it.first }) {
        out.append(source, cursor, start)
        out.append(HL_START)
        out.append(source, start, end)
        out.append(HL_END)
        cursor = end
    }
    out.append(source, cursor, source.length)
    return out.toString()
}

/** Parse [markdown] into block nodes, applying [highlights] inline. */
fun parseMarkdown(
    markdown: String,
    highlights: List<String> = emptyList(),
): List<MdNode> = parseBlocks(markHighlights(markdown, highlights).lines())

/**
 * Parse-cost budget for parsing on the main thread in composition.
 * Most blocks (questions, options, blurbs) are well under this and
 * parse synchronously, so they render on the first frame with no
 * blank flash. A long lesson block is several thousand chars of
 * line/inline scanning — plus one full [markHighlights] scan per
 * distinct highlight — and parsing it as it scrolls into a
 * LazyColumn stalls that frame, so past this budget the caller
 * parses on a background dispatcher instead (see ReaderText.kt).
 */
internal const val MARKDOWN_OFF_MAIN_CHARS: Int = 4_000

internal fun shouldParseMarkdownOffMain(
    markdown: String,
    highlights: List<String>,
): Boolean {
    val highlightPasses = highlights.filter { it.isNotEmpty() }.distinct().size
    return markdown.length.toLong() * (1L + highlightPasses) >
        MARKDOWN_OFF_MAIN_CHARS
}

/**
 * Retained-size estimate for one cached parse (source + highlights
 * as UTF-16, plus node overhead), so the parse cache in
 * ReaderText.kt stays byte-budgeted rather than entry-counted: one
 * huge block must not pin as much as a whole chapter of small ones.
 */
internal fun markdownCacheCostBytes(
    markdown: String,
    highlights: List<String>,
): Long = (markdown.length + highlights.sumOf { it.length }) * 2L + 256L

private fun parseBlocks(lines: List<String>): List<MdNode> {
    val nodes = mutableListOf<MdNode>()
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.isEmpty() -> i++

            trimmed.startsWith("```") -> {
                val language = trimmed.removePrefix("```").trim()
                    .takeIf { it.isNotEmpty() }
                val body = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    body.append(lines[i].replace(HL_START, ' ').replace(HL_END, ' '))
                    body.append('\n')
                    i++
                }
                if (i < lines.size) i++ // closing fence
                nodes += MdNode.CodeBlock(body.toString().trimEnd('\n'), language)
            }

            trimmed.startsWith("$$") -> {
                val rest = trimmed.removePrefix("$$")
                if (rest.endsWith("$$") && rest.length >= 2) {
                    nodes += MdNode.MathBlock(rest.removeSuffix("$$").trim())
                    i++
                } else {
                    val body = StringBuilder(rest)
                    i++
                    while (i < lines.size && !lines[i].trim().endsWith("$$")) {
                        body.append('\n').append(lines[i])
                        i++
                    }
                    if (i < lines.size) {
                        body.append('\n')
                            .append(lines[i].trim().removeSuffix("$$"))
                        i++
                    }
                    nodes += MdNode.MathBlock(body.toString().trim())
                }
            }

            HEADING.matches(trimmed) -> {
                val match = HEADING.matchEntire(trimmed)!!
                nodes += MdNode.Heading(
                    level = match.groupValues[1].length,
                    inlines = parseInlines(match.groupValues[2].trim()),
                )
                i++
            }

            RULE.matches(trimmed) -> {
                nodes += MdNode.Rule
                i++
            }

            trimmed.startsWith(">") -> {
                val quoted = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoted += lines[i].trim().removePrefix(">").removePrefix(" ")
                    i++
                }
                nodes += MdNode.Quote(parseBlocks(quoted))
            }

            isTableStart(lines, i) -> {
                val headers = splitTableRow(lines[i]).map(::parseInlines)
                i += 2 // header + separator
                val rows = mutableListOf<List<List<MdInline>>>()
                while (i < lines.size && lines[i].contains('|') &&
                    lines[i].isNotBlank()
                ) {
                    val cells = splitTableRow(lines[i])
                    rows += List(headers.size) { index ->
                        parseInlines(cells.getOrElse(index) { "" })
                    }
                    i++
                }
                nodes += MdNode.Table(headers, rows)
            }

            LIST_ITEM.matches(line) -> {
                val first = LIST_ITEM.matchEntire(line)!!
                val ordered = first.groupValues[2].first().isDigit()
                val start = if (ordered) {
                    first.groupValues[2].trimEnd('.', ')').toIntOrNull() ?: 1
                } else {
                    1
                }
                val items = mutableListOf<MdNode.ListBlock.Item>()
                while (i < lines.size) {
                    val match = LIST_ITEM.matchEntire(lines[i]) ?: break
                    val indent = match.groupValues[1].replace("\t", "  ").length
                    var text = match.groupValues[3].trim()
                    i++
                    // Continuation lines indented under the item.
                    while (i < lines.size && lines[i].isNotBlank() &&
                        lines[i].startsWith("  ") &&
                        LIST_ITEM.matchEntire(lines[i]) == null
                    ) {
                        text += " " + lines[i].trim()
                        i++
                    }
                    items += MdNode.ListBlock.Item(
                        level = (indent / 2).coerceAtMost(3),
                        inlines = parseInlines(text),
                    )
                }
                nodes += MdNode.ListBlock(ordered, start, items)
            }

            else -> {
                val paragraph = StringBuilder(trimmed)
                i++
                while (i < lines.size && lines[i].isNotBlank() &&
                    !startsBlock(lines, i)
                ) {
                    paragraph.append(' ').append(lines[i].trim())
                    i++
                }
                nodes += MdNode.Paragraph(parseInlines(paragraph.toString()))
            }
        }
    }
    return nodes
}

private fun startsBlock(lines: List<String>, i: Int): Boolean {
    val trimmed = lines[i].trim()
    return trimmed.startsWith("```") || trimmed.startsWith("$$") ||
        trimmed.startsWith(">") || HEADING.matches(trimmed) ||
        RULE.matches(trimmed) || LIST_ITEM.matches(lines[i]) ||
        isTableStart(lines, i)
}

private val HEADING = Regex("""^(#{1,6})\s+(.*?)\s*#*$""")
private val RULE = Regex("""^([-*_])(\s*\1){2,}$""")
private val LIST_ITEM = Regex("""^(\s*)([-*+]|\d+[.)])\s+(.*)$""")
private val TABLE_SEPARATOR = Regex("""^\|?[\s:|-]+\|?$""")

private fun isTableStart(lines: List<String>, i: Int): Boolean {
    if (i + 1 >= lines.size) return false
    val header = lines[i]
    val separator = lines[i + 1].trim()
    return header.contains('|') && separator.contains('-') &&
        TABLE_SEPARATOR.matches(separator)
}

private fun splitTableRow(line: String): List<String> {
    var row = line.trim()
    if (row.startsWith("|")) row = row.substring(1)
    if (row.endsWith("|") && !row.endsWith("\\|")) row = row.dropLast(1)
    val cells = mutableListOf<String>()
    val current = StringBuilder()
    var j = 0
    while (j < row.length) {
        when {
            row[j] == '\\' && j + 1 < row.length && row[j + 1] == '|' -> {
                current.append('|')
                j += 2
            }
            row[j] == '|' -> {
                cells += current.toString().trim()
                current.clear()
                j++
            }
            else -> {
                current.append(row[j])
                j++
            }
        }
    }
    cells += current.toString().trim()
    return cells
}

/** Parse inline Markdown. Total: malformed markup stays literal. */
fun parseInlines(source: String): List<MdInline> {
    val out = mutableListOf<MdInline>()
    val text = StringBuilder()
    fun flush() {
        if (text.isNotEmpty()) {
            out += MdInline.Text(text.toString())
            text.clear()
        }
    }
    var i = 0
    while (i < source.length) {
        val c = source[i]
        when {
            c == HL_START -> {
                val end = source.indexOf(HL_END, i + 1)
                if (end < 0) {
                    i++
                } else {
                    flush()
                    out += MdInline.Highlight(
                        parseInlines(source.substring(i + 1, end)),
                    )
                    i = end + 1
                }
            }
            c == HL_END -> i++
            c == '\\' && i + 1 < source.length &&
                source[i + 1] in "\\`*_{}[]()#+-.!|>$" -> {
                text.append(source[i + 1])
                i += 2
            }
            c == '`' -> {
                val ticks = source.drop(i).takeWhile { it == '`' }.length
                val fence = "`".repeat(ticks)
                val end = source.indexOf(fence, i + ticks)
                if (end < 0) {
                    text.append(fence)
                    i += ticks
                } else {
                    flush()
                    out += MdInline.Code(
                        source.substring(i + ticks, end).trim()
                            .replace(HL_START.toString(), "")
                            .replace(HL_END.toString(), ""),
                    )
                    i = end + ticks
                }
            }
            c == '$' -> {
                val display = source.startsWith("$$", i)
                val fence = if (display) "$$" else "$"
                val end = source.indexOf(fence, i + fence.length)
                val latex = if (end < 0) {
                    null
                } else {
                    source.substring(i + fence.length, end)
                }
                // Currency like "$5 and $10" must not become math: inline
                // math may not start/end with a space or contain a newline.
                if (latex.isNullOrEmpty() ||
                    (!display && (latex.first().isWhitespace() ||
                        latex.last().isWhitespace() || '\n' in latex))
                ) {
                    text.append('$')
                    i++
                } else {
                    flush()
                    out += MdInline.Math(latex.trim(), display)
                    i = end + fence.length
                }
            }
            c == '!' && i + 1 < source.length && source[i + 1] == '[' -> {
                val link = parseLink(source, i + 1)
                if (link == null) {
                    text.append(c)
                    i++
                } else {
                    flush()
                    out += MdInline.Image(link.first, link.second)
                    i = link.third
                }
            }
            c == '[' -> {
                val link = parseLink(source, i)
                if (link == null) {
                    text.append(c)
                    i++
                } else {
                    flush()
                    out += MdInline.Link(parseInlines(link.first), link.second)
                    i = link.third
                }
            }
            source.startsWith("**", i) || source.startsWith("__", i) -> {
                val fence = source.substring(i, i + 2)
                val end = source.indexOf(fence, i + 2)
                if (end <= i + 2) {
                    text.append(fence)
                    i += 2
                } else {
                    flush()
                    out += MdInline.Strong(
                        parseInlines(source.substring(i + 2, end)),
                    )
                    i = end + 2
                }
            }
            source.startsWith("~~", i) -> {
                val end = source.indexOf("~~", i + 2)
                if (end <= i + 2) {
                    text.append("~~")
                    i += 2
                } else {
                    flush()
                    out += MdInline.Strikethrough(
                        parseInlines(source.substring(i + 2, end)),
                    )
                    i = end + 2
                }
            }
            c == '*' || c == '_' -> {
                // Underscore emphasis only at word boundaries, so
                // snake_case identifiers stay literal.
                val boundaryOk = c == '*' ||
                    i == 0 || !source[i - 1].isLetterOrDigit()
                val end = if (boundaryOk) {
                    findEmphasisEnd(source, i + 1, c)
                } else {
                    -1
                }
                if (end <= i + 1) {
                    text.append(c)
                    i++
                } else {
                    flush()
                    out += MdInline.Emphasis(
                        parseInlines(source.substring(i + 1, end)),
                    )
                    i = end + 1
                }
            }
            else -> {
                text.append(c)
                i++
            }
        }
    }
    flush()
    return out
}

private fun findEmphasisEnd(source: String, from: Int, marker: Char): Int {
    var j = from
    while (j < source.length) {
        if (source[j] == marker) {
            val boundaryOk = marker == '*' ||
                j + 1 >= source.length || !source[j + 1].isLetterOrDigit()
            if (boundaryOk && j > from) return j
        }
        j++
    }
    return -1
}

/**
 * `[label](url)` at [start] (the `[`); returns label, url, next index.
 *
 * The label scan is bracket-balanced (`[a [b]](url)`) and the
 * destination scan is paren-balanced, so URLs that legitimately
 * contain parentheses — Wikipedia's `…/wiki/Foo_(bar)` is the
 * common case — are not truncated at the first `)` with a stray
 * `)` left in the rendered text. Angle-bracket destinations
 * (`[label](<url>)`), an optional quoted title after the
 * destination, and `\(` / `\)` escapes in the destination are
 * honoured. Anything the balanced scan cannot make sense of
 * falls back to the original first-`)` reading, so content that
 * parsed before still parses the same way.
 */
private fun parseLink(source: String, start: Int): Triple<String, String, Int>? {
    var close = -1
    var depth = 0
    var j = start + 1
    while (j < source.length) {
        when (source[j]) {
            '\\' -> j++
            '[' -> depth++
            ']' -> if (depth == 0) {
                close = j
                break
            } else {
                depth--
            }
        }
        j++
    }
    if (close < 0 || close + 1 >= source.length || source[close + 1] != '(') {
        return null
    }
    val label = source.substring(start + 1, close)
    return parseLinkDestination(source, close + 2)?.let { (url, next) ->
        Triple(label, url, next)
    } ?: run {
        // Legacy fallback: first closing paren, first token wins.
        val end = source.indexOf(')', close + 2)
        if (end < 0) return null
        val url = source.substring(close + 2, end).trim()
            .substringBefore(' ').trim('<', '>')
        if (url.isEmpty()) null else Triple(label, url, end + 1)
    }
}

/**
 * Link destination starting just after `](`: returns the url and
 * the index just past the closing `)`, or null when the text is
 * not a well-formed destination (the caller then falls back).
 */
private fun parseLinkDestination(source: String, from: Int): Pair<String, Int>? {
    var i = from
    while (i < source.length && source[i].isWhitespace()) i++
    if (i >= source.length) return null
    val url: String
    if (source[i] == '<') {
        val gt = source.indexOf('>', i + 1)
        if (gt < 0) return null
        url = source.substring(i + 1, gt)
        i = gt + 1
    } else {
        val urlStart = i
        var depth = 0
        var urlEnd = -1
        while (i < source.length) {
            val c = source[i]
            when {
                c == '\\' && i + 1 < source.length &&
                    source[i + 1] in "()\\" -> i++
                c == '(' -> depth++
                c == ')' -> if (depth == 0) {
                    urlEnd = i
                    break
                } else {
                    depth--
                }
                c.isWhitespace() -> if (depth == 0) {
                    urlEnd = i
                    break
                } else {
                    // A space inside unbalanced parens is not a
                    // destination; let the fallback read it.
                    return null
                }
            }
            i++
        }
        if (urlEnd < 0) return null
        // Single-pass unescape: sequential replaces would
        // re-read an escaped backslash as escaping the paren
        // after it (`\\\)` is `\)`, not `)`).
        val raw = source.substring(urlStart, urlEnd)
        val unescaped = StringBuilder(raw.length)
        var k = 0
        while (k < raw.length) {
            if (raw[k] == '\\' && k + 1 < raw.length &&
                raw[k + 1] in "()\\"
            ) {
                unescaped.append(raw[k + 1])
                k += 2
            } else {
                unescaped.append(raw[k])
                k++
            }
        }
        url = unescaped.toString()
        i = urlEnd
    }
    if (url.isEmpty()) return null
    // Optional quoted title between destination and closing paren.
    while (i < source.length && source[i].isWhitespace()) i++
    if (i < source.length && (source[i] == '"' || source[i] == '\'')) {
        val quoteEnd = source.indexOf(source[i], i + 1)
        if (quoteEnd < 0) return null
        i = quoteEnd + 1
        while (i < source.length && source[i].isWhitespace()) i++
    }
    if (i >= source.length || source[i] != ')') return null
    return url to i + 1
}

/** Plain-text projection of inlines (semantics, search, sharing). */
fun List<MdInline>.plainText(): String = joinToString("") { inline ->
    when (inline) {
        is MdInline.Text -> inline.text
        is MdInline.Code -> inline.text
        is MdInline.Strong -> inline.children.plainText()
        is MdInline.Emphasis -> inline.children.plainText()
        is MdInline.Strikethrough -> inline.children.plainText()
        is MdInline.Highlight -> inline.children.plainText()
        is MdInline.Link -> inline.label.plainText()
        is MdInline.Image -> inline.alt
        is MdInline.Math -> latexPlainText(inline.latex)
    }
}

/**
 * One width (dp) per table column, shared by the header and every
 * body row. Cells must not size to their own content: header cells
 * were `widthIn(140..260)` and body cells `widthIn(120..240)`, so
 * column boundaries landed at different x in every row and the
 * table never lined up. Width follows the longest cell in the
 * column (~8dp/char at body size plus cell padding), clamped so
 * short columns stay scannable and long prose wraps instead of
 * pushing the table ever wider (it scrolls horizontally).
 */
internal fun markdownTableColumnWidthsDp(
    table: MdNode.Table,
): List<Int> = table.headers.indices.map { column ->
    val longest = maxOf(
        table.headers[column].plainText().length,
        table.rows.maxOfOrNull { row ->
            row.getOrNull(column)?.plainText()?.length ?: 0
        } ?: 0,
    )
    (longest * 8 + 24).coerceIn(120, 260)
}
