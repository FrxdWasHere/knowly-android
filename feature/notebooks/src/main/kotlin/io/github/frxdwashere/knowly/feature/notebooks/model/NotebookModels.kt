package io.github.frxdwashere.knowly.feature.notebooks.model

import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * Notebook model — the Android mirror of the web notes shapes
 * (`knowly-web-source/src/lib/notes/types.ts`). Wire names, page sizes,
 * templates, colours and the `knowly-notebook` bundle format match the web
 * app exactly so a bundle exported on either platform imports on the other.
 *
 * Coordinates are page units (web CSS px at 96dpi: A4 = 794×1123). The canvas
 * scales page units to device px; stored geometry never depends on screen
 * density, so ink survives rotation, foldables and export unchanged.
 */

fun newNotebookId(prefix: String): String =
    prefix + "_" + UUID.randomUUID().toString().replace("-", "").take(16)

enum class NoteTool(val wireName: String) {
    PEN("pen"), PENCIL("pencil"), HIGHLIGHTER("highlighter"), ERASER("eraser"),
    SELECT("select"), MOVE("move"), TEXT("text"), STICKY("sticky"),
    TAPE("tape"), SHAPE("shape"), IMAGE("image"), PAN("pan"),
    ;

    val isInk: Boolean get() = this == PEN || this == PENCIL || this == HIGHLIGHTER

    companion object {
        fun fromWireName(name: String): NoteTool? = entries.firstOrNull { it.wireName == name }
    }
}

enum class PageTemplate(val wireName: String) {
    BLANK("blank"), LINED("lined"), GRID("grid"), DOTTED("dotted"),
    CORNELL("cornell"), CHECKLIST("checklist"), GRAPH("graph"), MUSIC("music"),
    ;

    companion object {
        fun fromWireName(name: String): PageTemplate? =
            entries.firstOrNull { it.wireName == name }
    }
}

/** Paper a page was written on. Legacy pages (no field) render light. */
enum class NotePaperMode(val wireName: String) {
    LIGHT("light"), DARK("dark"),
    ;

    companion object {
        fun fromWireName(name: String?): NotePaperMode =
            entries.firstOrNull { it.wireName == name } ?: LIGHT
    }
}

/** Explicit paper/ink pair per mode (web `NOTE_PAPER_PAIR`). */
object NotePaperPair {
    const val LIGHT_PAPER: String = "#fffefa"
    const val LIGHT_INK: String = "#1f2937"
    const val DARK_PAPER: String = "#201e1a"
    const val DARK_INK: String = "#e7e4de"

    fun paper(mode: NotePaperMode): String =
        if (mode == NotePaperMode.DARK) DARK_PAPER else LIGHT_PAPER

    fun ink(mode: NotePaperMode): String =
        if (mode == NotePaperMode.DARK) DARK_INK else LIGHT_INK
}

enum class NotebookPageSize(val wireName: String, val width: Double, val height: Double) {
    A4("a4", 794.0, 1123.0),
    LETTER("letter", 816.0, 1056.0),
    SQUARE("square", 900.0, 900.0),
    WIDE("wide", 1280.0, 800.0),
    ;

    companion object {
        fun closest(width: Double, height: Double): NotebookPageSize =
            entries.minByOrNull { kotlin.math.abs(it.width - width) + kotlin.math.abs(it.height - height) }
                ?: A4
    }
}

val NOTE_COLORS: List<String> = listOf(
    "#6d8cff", "#35c2a1", "#f2a65a", "#e06c9f",
    "#9b7bf7", "#e35d6a", "#42a5f5", "#8aa35a",
)

val PEN_COLORS: List<String> = listOf(
    "#1f2937", "#2563eb", "#dc2626", "#059669",
    "#7c3aed", "#d97706", "#f8fafc", "#cbd5e1",
)

val HIGHLIGHTER_COLORS: List<String> =
    listOf("#fde68a", "#bbf7d0", "#bfdbfe", "#fecdd3", "#e9d5ff")

/** One sampled ink point in page coordinates. [pressure] is 0–1 (0.5 = unknown). */
data class InkPoint(val x: Double, val y: Double, val pressure: Double = 0.5) {
    fun coerced(): InkPoint = copy(
        x = if (x.isFinite()) x else 0.0,
        y = if (y.isFinite()) y else 0.0,
        pressure = if (pressure.isFinite()) pressure.coerceIn(0.0, 1.0) else 0.5,
    )
}

enum class InkTool(val wireName: String) {
    PEN("pen"), PENCIL("pencil"), HIGHLIGHTER("highlighter"),
    ;

    companion object {
        fun fromWireName(name: String): InkTool? = entries.firstOrNull { it.wireName == name }
    }
}

enum class ShapeKind(val wireName: String) {
    RECT("rect"), ELLIPSE("ellipse"), LINE("line"), ARROW("arrow"),
    ;

    companion object {
        fun fromWireName(name: String): ShapeKind? = entries.firstOrNull { it.wireName == name }
    }
}

enum class TextAlign(val wireName: String) {
    LEFT("left"), CENTER("center"), RIGHT("right"),
    ;

    companion object {
        fun fromWireName(name: String?): TextAlign =
            entries.firstOrNull { it.wireName == name } ?: LEFT
    }
}

/** Axis-aligned box in page coordinates; width/height are never negative. */
data class NoteBounds(val x: Double, val y: Double, val width: Double, val height: Double) {
    val left: Double get() = x
    val top: Double get() = y
    val right: Double get() = x + width
    val bottom: Double get() = y + height
    val centerX: Double get() = x + width / 2
    val centerY: Double get() = y + height / 2

    fun contains(px: Double, py: Double, tolerance: Double = 0.0): Boolean =
        px >= left - tolerance && px <= right + tolerance &&
            py >= top - tolerance && py <= bottom + tolerance

    fun intersects(other: NoteBounds): Boolean =
        left <= other.right && right >= other.left && top <= other.bottom && bottom >= other.top

    fun inflated(by: Double): NoteBounds =
        NoteBounds(x - by, y - by, width + by * 2, height + by * 2)

    fun union(other: NoteBounds): NoteBounds {
        val l = min(left, other.left)
        val t = min(top, other.top)
        return NoteBounds(l, t, max(right, other.right) - l, max(bottom, other.bottom) - t)
    }

    companion object {
        fun ofPoints(points: List<InkPoint>, pad: Double = 0.0): NoteBounds {
            if (points.isEmpty()) return NoteBounds(0.0, 0.0, 0.0, 0.0)
            var l = points[0].x; var r = points[0].x
            var t = points[0].y; var b = points[0].y
            for (p in points) {
                l = min(l, p.x); r = max(r, p.x); t = min(t, p.y); b = max(b, p.y)
            }
            return NoteBounds(l - pad, t - pad, (r - l) + pad * 2, (b - t) + pad * 2)
        }

        /** Normalise a drag between two corners into a positive-size box. */
        fun between(x1: Double, y1: Double, x2: Double, y2: Double): NoteBounds =
            NoteBounds(min(x1, x2), min(y1, y2), kotlin.math.abs(x2 - x1), kotlin.math.abs(y2 - y1))
    }
}

/**
 * One element on a page. [Stroke] is free ink; every other kind is a boxed
 * element with an explicit frame that can be selected, moved and resized.
 * Media elements carry [src] as either a `data:` URL (web bundle form) or a
 * `media:<id>` reference into the on-device media store (Android form); the
 * bundle codec converts between the two so stored pages stay small.
 */
sealed interface NoteElement {
    val id: String
    val typeName: String
    fun bounds(): NoteBounds
    fun movedBy(dx: Double, dy: Double): NoteElement
    fun resizedTo(bounds: NoteBounds): NoteElement
    fun withId(newId: String): NoteElement

    data class Stroke(
        override val id: String,
        val tool: InkTool = InkTool.PEN,
        val points: List<InkPoint> = emptyList(),
        val color: String = "#1f2937",
        val width: Double = 3.0,
        val opacity: Double = 1.0,
    ) : NoteElement {
        override val typeName: String get() = "stroke"
        override fun bounds(): NoteBounds = NoteBounds.ofPoints(points, pad = width / 2)
        override fun movedBy(dx: Double, dy: Double): NoteElement =
            copy(points = points.map { it.copy(x = it.x + dx, y = it.y + dy) })

        override fun resizedTo(bounds: NoteBounds): NoteElement {
            val current = bounds()
            if (current.width <= 0.0 || current.height <= 0.0) return movedBy(
                bounds.x - current.x, bounds.y - current.y,
            )
            val sx = bounds.width / current.width
            val sy = bounds.height / current.height
            return copy(
                points = points.map {
                    it.copy(
                        x = bounds.x + (it.x - current.x) * sx,
                        y = bounds.y + (it.y - current.y) * sy,
                    )
                },
                width = (width * ((sx + sy) / 2)).coerceIn(0.5, 64.0),
            )
        }

        override fun withId(newId: String): NoteElement = copy(id = newId)
    }

    data class TextBox(
        override val id: String,
        val x: Double, val y: Double, val width: Double, val height: Double,
        val text: String = "",
        val fontSize: Double = 20.0,
        val color: String = "#1f2937",
        val bold: Boolean = false,
        val italic: Boolean = false,
        val align: TextAlign = TextAlign.LEFT,
    ) : NoteElement {
        override val typeName: String get() = "text"
        override fun bounds(): NoteBounds = NoteBounds(x, y, width, height)
        override fun movedBy(dx: Double, dy: Double): NoteElement = copy(x = x + dx, y = y + dy)
        override fun resizedTo(bounds: NoteBounds): NoteElement =
            copy(x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height)
        override fun withId(newId: String): NoteElement = copy(id = newId)
    }

    data class Sticky(
        override val id: String,
        val x: Double, val y: Double, val width: Double, val height: Double,
        val text: String = "",
        val color: String = "#fde68a",
    ) : NoteElement {
        override val typeName: String get() = "sticky"
        override fun bounds(): NoteBounds = NoteBounds(x, y, width, height)
        override fun movedBy(dx: Double, dy: Double): NoteElement = copy(x = x + dx, y = y + dy)
        override fun resizedTo(bounds: NoteBounds): NoteElement =
            copy(x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height)
        override fun withId(newId: String): NoteElement = copy(id = newId)
    }

    /** Study tape: covers content until tapped to reveal (web `tape`). */
    data class Tape(
        override val id: String,
        val x: Double, val y: Double, val width: Double, val height: Double,
        val color: String = "#bfdbfe",
        val revealed: Boolean = false,
        val label: String? = null,
    ) : NoteElement {
        override val typeName: String get() = "tape"
        override fun bounds(): NoteBounds = NoteBounds(x, y, width, height)
        override fun movedBy(dx: Double, dy: Double): NoteElement = copy(x = x + dx, y = y + dy)
        override fun resizedTo(bounds: NoteBounds): NoteElement =
            copy(x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height)
        override fun withId(newId: String): NoteElement = copy(id = newId)
    }

    data class Shape(
        override val id: String,
        val shape: ShapeKind = ShapeKind.RECT,
        val x: Double, val y: Double, val width: Double, val height: Double,
        val stroke: String = "#1f2937",
        val fill: String? = null,
        val strokeWidth: Double = 3.0,
    ) : NoteElement {
        override val typeName: String get() = "shape"
        override fun bounds(): NoteBounds = NoteBounds(x, y, width, height)
        override fun movedBy(dx: Double, dy: Double): NoteElement = copy(x = x + dx, y = y + dy)
        override fun resizedTo(bounds: NoteBounds): NoteElement =
            copy(x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height)
        override fun withId(newId: String): NoteElement = copy(id = newId)
    }

    data class ImageBox(
        override val id: String,
        val x: Double, val y: Double, val width: Double, val height: Double,
        val src: String,
        val alt: String? = null,
    ) : NoteElement {
        override val typeName: String get() = "image"
        override fun bounds(): NoteBounds = NoteBounds(x, y, width, height)
        override fun movedBy(dx: Double, dy: Double): NoteElement = copy(x = x + dx, y = y + dy)
        override fun resizedTo(bounds: NoteBounds): NoteElement =
            copy(x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height)
        override fun withId(newId: String): NoteElement = copy(id = newId)
    }

    data class AudioBox(
        override val id: String,
        val x: Double, val y: Double, val width: Double, val height: Double,
        val src: String,
        val label: String = "Voice note",
        val durationMs: Long? = null,
        /** Downsampled analyser peaks, 0–1, rendered as bars (web feature 132). */
        val waveform: List<Double> = emptyList(),
        /** Owner-typed transcript; feeds search/study text like written notes. */
        val transcript: String? = null,
    ) : NoteElement {
        override val typeName: String get() = "audio"
        override fun bounds(): NoteBounds = NoteBounds(x, y, width, height)
        override fun movedBy(dx: Double, dy: Double): NoteElement = copy(x = x + dx, y = y + dy)
        override fun resizedTo(bounds: NoteBounds): NoteElement =
            copy(x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height)
        override fun withId(newId: String): NoteElement = copy(id = newId)
    }
}

data class NotePage(
    val id: String,
    val notebookId: String,
    val template: PageTemplate = PageTemplate.LINED,
    val width: Double = NotebookPageSize.A4.width,
    val height: Double = NotebookPageSize.A4.height,
    val elements: List<NoteElement> = emptyList(),
    val paperMode: NotePaperMode = NotePaperMode.LIGHT,
    val sectionId: String? = null,
    /** PDF/image page background: `data:` URL or `media:<id>` reference. */
    val background: String? = null,
    /** Template pattern strength, 0 (hidden) to 100. */
    val templateOpacity: Int = 100,
    /** Extracted text for search (e.g. from an imported PDF page). */
    val searchText: String? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
) {
    fun element(id: String): NoteElement? = elements.firstOrNull { it.id == id }

    companion object {
        fun empty(
            notebookId: String,
            template: PageTemplate,
            width: Double,
            height: Double,
            paperMode: NotePaperMode = NotePaperMode.LIGHT,
            sectionId: String? = null,
            nowMs: Long = System.currentTimeMillis(),
        ): NotePage = NotePage(
            id = newNotebookId("pg"),
            notebookId = notebookId,
            template = template,
            width = width,
            height = height,
            paperMode = paperMode,
            sectionId = sectionId,
            createdAtMs = nowMs,
            updatedAtMs = nowMs,
        )
    }
}

data class NotebookSection(
    val id: String,
    val name: String,
    val color: String,
    val createdAtMs: Long = 0L,
)

enum class NotebookKind(val wireName: String) {
    NOTEBOOK("notebook"), TEXTBOOK("textbook"),
    ;

    companion object {
        fun fromWireName(name: String?): NotebookKind =
            entries.firstOrNull { it.wireName == name } ?: NOTEBOOK
    }
}

const val DEFAULT_SECTION_NAME: String = "Notes"

data class NotebookMeta(
    val id: String,
    val title: String,
    val subject: String = "General",
    val color: String = NOTE_COLORS[0],
    val emoji: String = "",
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val lastOpenedAtMs: Long = 0L,
    val pageIds: List<String> = emptyList(),
    val bookmarkedPageIds: List<String> = emptyList(),
    val defaultTemplate: PageTemplate = PageTemplate.LINED,
    val width: Double = NotebookPageSize.A4.width,
    val height: Double = NotebookPageSize.A4.height,
    val sections: List<NotebookSection> = emptyList(),
    val kind: NotebookKind = NotebookKind.NOTEBOOK,
    /** Textbook notebooks: module ids living inside (web `moduleIds`). */
    val moduleIds: List<String> = emptyList(),
    val linkedCourseId: String? = null,
    val linkedLessonId: String? = null,
    val linkedDeckId: String? = null,
) {
    /** Guarantee at least one section; pages fall back to it (web rule). */
    fun withDefaultSection(): NotebookMeta =
        if (sections.isNotEmpty()) this else copy(
            sections = listOf(
                NotebookSection(
                    id = newNotebookId("sc"),
                    name = DEFAULT_SECTION_NAME,
                    color = color,
                    createdAtMs = createdAtMs,
                ),
            ),
        )

    fun sectionFor(page: NotePage): NotebookSection? =
        sections.firstOrNull { it.id == page.sectionId } ?: sections.firstOrNull()
}

/** A notebook plus its pages, in [NotebookMeta.pageIds] order. */
data class Notebook(
    val meta: NotebookMeta,
    val pages: List<NotePage> = emptyList(),
) {
    fun page(id: String): NotePage? = pages.firstOrNull { it.id == id }

    /** Pages ordered by meta.pageIds; orphans (damaged meta) go last. */
    fun orderedPages(): List<NotePage> {
        val byId = pages.associateBy { it.id }
        val ordered = meta.pageIds.mapNotNull { byId[it] }
        val rest = pages.filter { it.id !in meta.pageIds.toSet() }
        return ordered + rest
    }

    fun pagesInSection(sectionId: String?): List<NotePage> {
        val fallback = meta.sections.firstOrNull()?.id
        return orderedPages().filter { (it.sectionId ?: fallback) == (sectionId ?: fallback) }
    }
}

/** Searchable/study text of a page (web `textFromPage`). */
fun textFromPage(page: NotePage): String {
    val parts = mutableListOf<String>()
    page.searchText?.takeIf { it.isNotBlank() }?.let { parts += it }
    for (element in page.elements) {
        when (element) {
            is NoteElement.TextBox -> if (element.text.isNotBlank()) parts += element.text
            is NoteElement.Sticky -> if (element.text.isNotBlank()) parts += element.text
            is NoteElement.Tape -> element.label?.takeIf { it.isNotBlank() }?.let { parts += it }
            is NoteElement.AudioBox ->
                element.transcript?.takeIf { it.isNotBlank() }?.let { parts += it }
            is NoteElement.ImageBox ->
                element.alt?.takeIf { it.isNotBlank() }?.let { parts += it }
            else -> Unit
        }
    }
    return parts.joinToString("\n")
}

fun clampTemplateOpacity(value: Int?): Int = (value ?: 100).coerceIn(0, 100)

/** Relative luminance of a `#rgb`/`#rrggbb` hex colour (0–1), or null. */
fun hexLuminance(hex: String): Double? {
    val raw = hex.trim().removePrefix("#")
    val full = when (raw.length) {
        3 -> raw.map { "$it$it" }.joinToString("")
        6 -> raw
        else -> return null
    }
    val channels = try {
        listOf(0, 2, 4).map { full.substring(it, it + 2).toInt(16) / 255.0 }
    } catch (_: NumberFormatException) {
        return null
    }
    val linear = channels.map { c ->
        if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]
}

/**
 * True when black ink beats white ink on [hex] by WCAG contrast.
 * The notebook-row initial sits on an arbitrary stored colour
 * (NOTE_COLORS are all mid/light: white on them is only
 * 2.0-3.5:1), so the ink must follow the fill. Picking the
 * better of pure black/white guarantees >= 4.5:1 on any colour
 * (crossover luminance ~0.179, where both are ~4.58:1); a
 * near-black ink would leave a mid-luminance band under 4.5:1.
 * Null when [hex] is unparseable (caller falls back to its
 * on-colour); an `#aarrggbb` alpha prefix is ignored, matching
 * the row fill, which paints the colour as stored.
 */
fun useDarkInkOn(hex: String): Boolean? {
    val raw = hex.trim().removePrefix("#")
    val rgb = if (raw.length == 8) "#" + raw.drop(2) else hex
    val luminance = hexLuminance(rgb) ?: return null
    return (luminance + 0.05) / 0.05 >= 1.05 / (luminance + 0.05)
}

/** Near-black ink is invisible on dark paper (web `isDarkHex`). */
fun isDarkHex(hex: String): Boolean {
    val luminance = hexLuminance(hex) ?: return false
    return luminance < 0.05
}

/**
 * Remap one stored ink colour for a light-paper export: near-white ink that
 * was written on dark paper becomes the light ink colour, so an exported
 * sheet is readable whatever theme it was written in (web
 * `remapInkForLightExport`). Everything else is left exactly as authored.
 */
fun remapInkForLightExport(color: String): String {
    val luminance = hexLuminance(color) ?: return color
    return if (luminance > 0.85) NotePaperPair.LIGHT_INK else color
}
