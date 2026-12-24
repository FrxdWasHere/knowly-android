package io.github.frxdwashere.knowly.feature.notebooks.data

import io.github.frxdwashere.knowly.feature.notebooks.model.InkPoint
import io.github.frxdwashere.knowly.feature.notebooks.model.InkTool
import io.github.frxdwashere.knowly.feature.notebooks.model.NOTE_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePage
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePaperMode
import io.github.frxdwashere.knowly.feature.notebooks.model.Notebook
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookKind
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookMeta
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookSection
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
import io.github.frxdwashere.knowly.feature.notebooks.model.ShapeKind
import io.github.frxdwashere.knowly.feature.notebooks.model.TextAlign
import io.github.frxdwashere.knowly.feature.notebooks.model.clampTemplateOpacity
import io.github.frxdwashere.knowly.feature.notebooks.model.newNotebookId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Notebook bundle import/export.
 *
 * JSON form is byte-compatible with the web bundle
 * (`{format:"knowly-notebook", version:1, notebook, pages, exportedAt}`):
 * stroke points are flat `[x,y,pressure]` triples, media `src` values are
 * `data:` URLs. On Android, stored pages reference media as `media:<id>`
 * into the media store; export inlines the bytes as data URLs (so the web
 * app can open the file), import extracts data URLs back into the media
 * store (so Room/files never hold megabytes of base64).
 *
 * Zip form (`.knowly-notebook.zip`) keeps media as real files:
 * `notebook.json` (src = `media/<file>`) plus `media/…` entries. Import is
 * hardened: entry-count/size caps, zip-slip rejection, strict field
 * validation, unknown element types dropped with a count, never a crash.
 */
object BundleLimits {
    const val MAX_BUNDLE_BYTES: Int = 64 * 1024 * 1024
    const val MAX_PAGES: Int = 500
    const val MAX_ELEMENTS_PER_PAGE: Int = 5_000
    const val MAX_POINTS_PER_STROKE: Int = 50_000
    const val MAX_TEXT_CHARS: Int = 100_000
    const val MAX_MEDIA_BYTES: Int = 25 * 1024 * 1024
    const val MAX_ZIP_ENTRIES: Int = 1_000
}

class BundleException(message: String) : Exception(message)

/**
 * Read [input] fully, or null the moment it exceeds [maxBytes] —
 * never materialising an unbounded picker stream. The bundle and
 * image imports used to `readBytes()` first and let the
 * [BundleLimits] checks run only after the whole file was already
 * allocated, so a multi-gigabyte pick OOMed before it could be
 * refused. Every other picker in the app already caps its stream
 * this way (import, Forge, reader/print images).
 */
internal fun readBytesCapped(input: InputStream, maxBytes: Int): ByteArray? {
    val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) return null
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** Media bytes resolved/stored outside the page JSON. */
interface BundleMediaStore {
    /** Bytes + mime for a `media:<id>` reference, or null if missing. */
    fun read(mediaId: String): Pair<ByteArray, String>?

    /** Store bytes, returning the new media id. */
    fun write(bytes: ByteArray, mimeType: String): String
}

/** In-memory media store for tests and previews. */
class InMemoryBundleMediaStore : BundleMediaStore {
    private val items = mutableMapOf<String, Pair<ByteArray, String>>()
    override fun read(mediaId: String): Pair<ByteArray, String>? = items[mediaId]
    override fun write(bytes: ByteArray, mimeType: String): String {
        val id = newNotebookId("md")
        items[id] = bytes.copyOf() to mimeType
        return id
    }

    val size: Int get() = items.size
    fun ids(): Set<String> = items.keys.toSet()
}

data class BundleImportResult(
    val notebook: Notebook,
    val droppedElements: Int,
    val extractedMedia: Int,
    val warnings: List<String>,
)

object NotebookBundleCodec {
    const val FORMAT: String = "knowly-notebook"
    const val VERSION: Int = 1
    const val JSON_MIME: String = "application/json"
    const val ZIP_MIME: String = "application/zip"

    private val json = Json { ignoreUnknownKeys = true }

    // ------------------------------------------------------------ export

    /**
     * Serialise to the web-compatible JSON bundle. [media] resolves
     * `media:<id>` references to bytes, inlined as data URLs; a missing
     * media file keeps its reference and is reported via [onWarning]
     * rather than silently dropping the element.
     */
    fun exportJson(
        notebook: Notebook,
        media: BundleMediaStore? = null,
        exportedAtMs: Long = System.currentTimeMillis(),
        onWarning: (String) -> Unit = {},
    ): String {
        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("notebook", metaToJson(notebook.meta))
            putJsonArray("pages") {
                notebook.orderedPages().forEach { page ->
                    add(pageToJson(page) { src -> inlineMedia(src, media, onWarning) })
                }
            }
            put("exportedAt", exportedAtMs)
        }
        return root.toString()
    }

    /** Zip bundle: `notebook.json` + `media/<id>.<ext>` real files. */
    fun exportZip(
        notebook: Notebook,
        media: BundleMediaStore? = null,
        exportedAtMs: Long = System.currentTimeMillis(),
        onWarning: (String) -> Unit = {},
    ): ByteArray {
        val mediaFiles = linkedMapOf<String, ByteArray>()
        fun zipSrc(src: String): String {
            val mediaId = mediaIdOf(src)
            if (mediaId != null && media != null) {
                val found = media.read(mediaId)
                if (found == null) {
                    onWarning("Media $mediaId is missing and was not bundled")
                    return src
                }
                val name = "media/$mediaId.${extensionForMime(found.second)}"
                mediaFiles[name] = found.first
                return name
            }
            val data = parseDataUrl(src)
            if (data != null) {
                val id = newNotebookId("md")
                val name = "media/$id.${extensionForMime(data.second)}"
                mediaFiles[name] = data.first
                return name
            }
            return src
        }
        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("notebook", metaToJson(notebook.meta))
            putJsonArray("pages") {
                notebook.orderedPages().forEach { page -> add(pageToJson(page, ::zipSrc)) }
            }
            put("exportedAt", exportedAtMs)
        }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("notebook.json"))
            zip.write(root.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for ((name, bytes) in mediaFiles) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    // ------------------------------------------------------------ import

    /**
     * Parse a JSON bundle. When [media] is given, `data:` media is
     * extracted into it and rewritten to `media:<id>`; without a store the
     * data URLs are kept inline (still renderable). When [remapIds] is set
     * (importing beside an existing copy), notebook/page/element/section
     * ids are regenerated and cross-references fixed.
     */
    fun importJson(
        text: String,
        media: BundleMediaStore? = null,
        remapIds: Boolean = false,
    ): BundleImportResult {
        if (text.length > BundleLimits.MAX_BUNDLE_BYTES) {
            throw BundleException("Bundle is too large")
        }
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
                ?: throw BundleException("Bundle is not a JSON object")
        } catch (e: BundleException) {
            throw e
        } catch (e: Exception) {
            throw BundleException("Bundle is not valid JSON: ${e.message}")
        }
        return importRoot(root, media, remapIds, zipMedia = emptyMap())
    }

    /** Parse a zip bundle produced by [exportZip] (or any zip with notebook.json). */
    fun importZip(
        bytes: ByteArray,
        media: BundleMediaStore? = null,
        remapIds: Boolean = false,
    ): BundleImportResult {
        if (bytes.size > BundleLimits.MAX_BUNDLE_BYTES) {
            throw BundleException("Bundle is too large")
        }
        var manifest: String? = null
        val zipMedia = mutableMapOf<String, ByteArray>()
        var entries = 0
        var totalBytes = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries++
                if (entries > BundleLimits.MAX_ZIP_ENTRIES) {
                    throw BundleException("Bundle has too many files")
                }
                val name = entry.name.replace('\\', '/')
                // Zip-slip: never let an entry escape the bundle root.
                if (name.startsWith("/") || name.split('/').any { it == ".." }) {
                    throw BundleException("Bundle contains an unsafe path: ${entry.name}")
                }
                if (!entry.isDirectory) {
                    val data = readCapped(zip, BundleLimits.MAX_MEDIA_BYTES)
                    totalBytes += data.size
                    if (totalBytes > BundleLimits.MAX_BUNDLE_BYTES) {
                        throw BundleException("Bundle expands too large")
                    }
                    when {
                        name == "notebook.json" || name.endsWith("/notebook.json") ->
                            manifest = data.toString(Charsets.UTF_8)
                        name.startsWith("media/") -> zipMedia[name] = data
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        val text = manifest ?: throw BundleException("Bundle has no notebook.json")
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
                ?: throw BundleException("notebook.json is not a JSON object")
        } catch (e: BundleException) {
            throw e
        } catch (e: Exception) {
            throw BundleException("notebook.json is not valid JSON: ${e.message}")
        }
        return importRoot(root, media, remapIds, zipMedia)
    }

    private fun readCapped(zip: ZipInputStream, cap: Int): ByteArray =
        readBytesCapped(zip, cap)
            ?: throw BundleException("A bundled file is too large")

    private fun importRoot(
        root: JsonObject,
        media: BundleMediaStore?,
        remapIds: Boolean,
        zipMedia: Map<String, ByteArray>,
    ): BundleImportResult {
        val format = root.str("format")
        if (format != FORMAT) throw BundleException("Not a Knowly notebook bundle")
        val version = root.int("version") ?: 1
        if (version > VERSION) {
            throw BundleException("Bundle version $version is newer than this app supports")
        }
        val metaObj = root["notebook"] as? JsonObject
            ?: throw BundleException("Bundle has no notebook metadata")
        val pagesArray = root["pages"] as? JsonArray
            ?: throw BundleException("Bundle has no pages")
        if (pagesArray.size > BundleLimits.MAX_PAGES) {
            throw BundleException("Bundle has too many pages")
        }

        val warnings = mutableListOf<String>()
        var dropped = 0
        var extracted = 0

        fun resolveSrc(src: String): String {
            // Zip form: media/<file> entries.
            val zipBytes = zipMedia[src]
            if (zipBytes != null) {
                if (media != null) {
                    extracted++
                    return "media:" + media.write(zipBytes, mimeForExtension(src))
                }
                extracted++
                return dataUrl(zipBytes, mimeForExtension(src))
            }
            val data = parseDataUrl(src)
            if (data != null && media != null) {
                if (data.first.size > BundleLimits.MAX_MEDIA_BYTES) {
                    warnings += "A media file was too large and was kept inline"
                    return src
                }
                extracted++
                return "media:" + media.write(data.first, data.second)
            }
            return src
        }

        var meta = metaFromJson(metaObj)
        val pages = pagesArray.mapNotNull { element ->
            val obj = element as? JsonObject ?: run { dropped++; return@mapNotNull null }
            val (page, pageDropped) = pageFromJson(obj, meta.id, ::resolveSrc)
            dropped += pageDropped
            page
        }
        // Meta page order is authoritative; repair it to the pages we got.
        val knownIds = pages.map { it.id }.toSet()
        meta = meta.copy(
            pageIds = meta.pageIds.filter { it in knownIds } +
                pages.map { it.id }.filter { it !in meta.pageIds.toSet() },
            bookmarkedPageIds = meta.bookmarkedPageIds.filter { it in knownIds },
        ).withDefaultSection()

        var notebook = Notebook(meta, pages)
        if (remapIds) notebook = remapNotebookIds(notebook)
        return BundleImportResult(notebook, dropped, extracted, warnings)
    }

    /** Fresh ids for notebook/pages/sections/elements, references fixed. */
    fun remapNotebookIds(notebook: Notebook): Notebook {
        val notebookId = newNotebookId("nb")
        val sectionIds = notebook.meta.sections.associate { it.id to newNotebookId("sc") }
        val pageIds = notebook.pages.associate { it.id to newNotebookId("pg") }
        val pages = notebook.pages.map { page ->
            page.copy(
                id = pageIds.getValue(page.id),
                notebookId = notebookId,
                sectionId = page.sectionId?.let { sectionIds[it] },
                elements = page.elements.map { it.withId(newNotebookId("el")) },
            )
        }
        val meta = notebook.meta.copy(
            id = notebookId,
            pageIds = notebook.meta.pageIds.mapNotNull { pageIds[it] },
            bookmarkedPageIds = notebook.meta.bookmarkedPageIds.mapNotNull { pageIds[it] },
            sections = notebook.meta.sections.map { it.copy(id = sectionIds.getValue(it.id)) },
        )
        return Notebook(meta, pages)
    }

    // ------------------------------------------------------------ media src

    fun mediaIdOf(src: String): String? =
        if (src.startsWith("media:")) src.removePrefix("media:").takeIf { it.isNotBlank() } else null

    fun dataUrl(bytes: ByteArray, mimeType: String): String =
        "data:$mimeType;base64," + Base64.getEncoder().encodeToString(bytes)

    /** Parse a base64 `data:` URL into bytes + mime, or null. */
    fun parseDataUrl(src: String): Pair<ByteArray, String>? {
        if (!src.startsWith("data:")) return null
        val comma = src.indexOf(',')
        if (comma < 0) return null
        val header = src.substring(5, comma)
        if (!header.endsWith(";base64")) return null
        val mime = header.removeSuffix(";base64").ifBlank { "application/octet-stream" }
        val payload = src.substring(comma + 1)
        if (payload.length > BundleLimits.MAX_MEDIA_BYTES * 4 / 3 + 1024) return null
        return try {
            Base64.getDecoder().decode(payload) to mime
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun inlineMedia(
        src: String,
        media: BundleMediaStore?,
        onWarning: (String) -> Unit,
    ): String {
        val mediaId = mediaIdOf(src) ?: return src
        val found = media?.read(mediaId)
        if (found == null) {
            onWarning("Media $mediaId is missing and was exported as a reference")
            return src
        }
        return dataUrl(found.first, found.second)
    }

    fun extensionForMime(mimeType: String): String = when (mimeType.lowercase()) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
        "audio/mpeg" -> "mp3"
        "audio/ogg" -> "ogg"
        "audio/wav", "audio/x-wav" -> "wav"
        "application/pdf" -> "pdf"
        else -> "bin"
    }

    fun mimeForExtension(name: String): String =
        when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }

    // ------------------------------------------------------------ JSON out

    private fun metaToJson(meta: NotebookMeta): JsonObject = buildJsonObject {
        put("id", meta.id)
        put("title", meta.title)
        put("subject", meta.subject)
        put("color", meta.color)
        put("emoji", meta.emoji)
        putJsonArray("tags") { meta.tags.forEach { add(JsonPrimitive(it)) } }
        put("favorite", meta.favorite)
        put("createdAt", meta.createdAtMs)
        put("updatedAt", meta.updatedAtMs)
        put("lastOpenedAt", meta.lastOpenedAtMs)
        putJsonArray("pageIds") { meta.pageIds.forEach { add(JsonPrimitive(it)) } }
        putJsonArray("bookmarkedPageIds") {
            meta.bookmarkedPageIds.forEach { add(JsonPrimitive(it)) }
        }
        put("defaultTemplate", meta.defaultTemplate.wireName)
        put("width", meta.width)
        put("height", meta.height)
        putJsonArray("sections") {
            meta.sections.forEach { section ->
                add(
                    buildJsonObject {
                        put("id", section.id)
                        put("name", section.name)
                        put("color", section.color)
                        put("createdAt", section.createdAtMs)
                    },
                )
            }
        }
        put("type", meta.kind.wireName)
        putJsonArray("moduleIds") { meta.moduleIds.forEach { add(JsonPrimitive(it)) } }
        meta.linkedCourseId?.let { put("linkedCourseId", it) }
        meta.linkedLessonId?.let { put("linkedLessonId", it) }
        meta.linkedDeckId?.let { put("linkedDeckId", it) }
    }

    private fun pageToJson(page: NotePage, mapSrc: (String) -> String): JsonObject =
        buildJsonObject {
            put("id", page.id)
            put("notebookId", page.notebookId)
            put("template", page.template.wireName)
            put("width", page.width)
            put("height", page.height)
            putJsonArray("elements") { page.elements.forEach { add(elementToJson(it, mapSrc)) } }
            put("paperMode", page.paperMode.wireName)
            page.sectionId?.let { put("sectionId", it) }
            page.background?.let { put("background", mapSrc(it)) }
            put("templateOpacity", page.templateOpacity)
            page.searchText?.let { put("searchText", it) }
            put("createdAt", page.createdAtMs)
            put("updatedAt", page.updatedAtMs)
        }

    private fun elementToJson(element: NoteElement, mapSrc: (String) -> String): JsonObject =
        buildJsonObject {
            put("id", element.id)
            put("type", element.typeName)
            when (element) {
                is NoteElement.Stroke -> {
                    put("tool", element.tool.wireName)
                    putJsonArray("points") {
                        element.points.forEach { point ->
                            add(JsonPrimitive(point.x))
                            add(JsonPrimitive(point.y))
                            add(JsonPrimitive(point.pressure))
                        }
                    }
                    put("color", element.color)
                    put("width", element.width)
                    put("opacity", element.opacity)
                }
                is NoteElement.TextBox -> {
                    putFrame(element.x, element.y, element.width, element.height)
                    put("text", element.text)
                    put("fontSize", element.fontSize)
                    put("color", element.color)
                    put("bold", element.bold)
                    put("italic", element.italic)
                    put("align", element.align.wireName)
                }
                is NoteElement.Sticky -> {
                    putFrame(element.x, element.y, element.width, element.height)
                    put("text", element.text)
                    put("color", element.color)
                }
                is NoteElement.Tape -> {
                    putFrame(element.x, element.y, element.width, element.height)
                    put("color", element.color)
                    put("revealed", element.revealed)
                    element.label?.let { put("label", it) }
                }
                is NoteElement.Shape -> {
                    put("shape", element.shape.wireName)
                    putFrame(element.x, element.y, element.width, element.height)
                    put("stroke", element.stroke)
                    element.fill?.let { put("fill", it) }
                    put("strokeWidth", element.strokeWidth)
                }
                is NoteElement.ImageBox -> {
                    putFrame(element.x, element.y, element.width, element.height)
                    put("src", mapSrc(element.src))
                    element.alt?.let { put("alt", it) }
                }
                is NoteElement.AudioBox -> {
                    putFrame(element.x, element.y, element.width, element.height)
                    put("src", mapSrc(element.src))
                    put("label", element.label)
                    element.durationMs?.let { put("durationMs", it) }
                    if (element.waveform.isNotEmpty()) {
                        putJsonArray("waveform") {
                            element.waveform.forEach { add(JsonPrimitive(it)) }
                        }
                    }
                    element.transcript?.let { put("transcript", it) }
                }
            }
        }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putFrame(
        x: Double, y: Double, width: Double, height: Double,
    ) {
        put("x", x); put("y", y); put("width", width); put("height", height)
    }

    // ------------------------------------------------------------ JSON in

    private fun metaFromJson(obj: JsonObject): NotebookMeta {
        val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: newNotebookId("nb")
        val sections = (obj["sections"] as? JsonArray)?.mapNotNull { element ->
            val section = element as? JsonObject ?: return@mapNotNull null
            NotebookSection(
                id = section.str("id")?.takeIf { it.isNotBlank() } ?: newNotebookId("sc"),
                name = section.str("name")?.take(200) ?: "Notes",
                color = section.str("color") ?: NOTE_COLORS[0],
                createdAtMs = section.long("createdAt") ?: 0L,
            )
        } ?: emptyList()
        return NotebookMeta(
            id = id,
            title = obj.str("title")?.take(300)?.ifBlank { "Untitled notebook" }
                ?: "Untitled notebook",
            subject = obj.str("subject")?.take(200) ?: "General",
            color = obj.str("color") ?: NOTE_COLORS[0],
            emoji = obj.str("emoji")?.take(16) ?: "",
            tags = obj.strList("tags").map { it.take(80) }.take(50),
            favorite = obj.bool("favorite") ?: false,
            createdAtMs = obj.long("createdAt") ?: 0L,
            updatedAtMs = obj.long("updatedAt") ?: 0L,
            lastOpenedAtMs = obj.long("lastOpenedAt") ?: 0L,
            pageIds = obj.strList("pageIds").take(BundleLimits.MAX_PAGES),
            bookmarkedPageIds = obj.strList("bookmarkedPageIds"),
            defaultTemplate = PageTemplate.fromWireName(obj.str("defaultTemplate") ?: "")
                ?: PageTemplate.LINED,
            width = obj.double("width")?.coerceIn(100.0, 5000.0) ?: 794.0,
            height = obj.double("height")?.coerceIn(100.0, 5000.0) ?: 1123.0,
            sections = sections,
            kind = NotebookKind.fromWireName(obj.str("type")),
            moduleIds = obj.strList("moduleIds"),
            linkedCourseId = obj.str("linkedCourseId"),
            linkedLessonId = obj.str("linkedLessonId"),
            linkedDeckId = obj.str("linkedDeckId"),
        )
    }

    private fun pageFromJson(
        obj: JsonObject,
        notebookId: String,
        resolveSrc: (String) -> String,
    ): Pair<NotePage, Int> {
        var dropped = 0
        val elementsArray = obj["elements"] as? JsonArray
        val elements = mutableListOf<NoteElement>()
        if (elementsArray != null) {
            for (element in elementsArray.take(BundleLimits.MAX_ELEMENTS_PER_PAGE)) {
                val parsed = (element as? JsonObject)?.let { elementFromJson(it, resolveSrc) }
                if (parsed == null) dropped++ else elements += parsed
            }
            if (elementsArray.size > BundleLimits.MAX_ELEMENTS_PER_PAGE) {
                dropped += elementsArray.size - BundleLimits.MAX_ELEMENTS_PER_PAGE
            }
        }
        val page = NotePage(
            id = obj.str("id")?.takeIf { it.isNotBlank() } ?: newNotebookId("pg"),
            notebookId = notebookId,
            template = PageTemplate.fromWireName(obj.str("template") ?: "") ?: PageTemplate.BLANK,
            width = obj.double("width")?.coerceIn(100.0, 5000.0) ?: 794.0,
            height = obj.double("height")?.coerceIn(100.0, 5000.0) ?: 1123.0,
            elements = elements,
            paperMode = NotePaperMode.fromWireName(obj.str("paperMode")),
            sectionId = obj.str("sectionId"),
            background = obj.str("background")?.let(resolveSrc),
            templateOpacity = clampTemplateOpacity(obj.int("templateOpacity")),
            searchText = obj.str("searchText")?.take(BundleLimits.MAX_TEXT_CHARS),
            createdAtMs = obj.long("createdAt") ?: 0L,
            updatedAtMs = obj.long("updatedAt") ?: 0L,
        )
        return page to dropped
    }

    private fun elementFromJson(
        obj: JsonObject,
        resolveSrc: (String) -> String,
    ): NoteElement? {
        val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: newNotebookId("el")
        fun frame(): DoubleArray? {
            val x = obj.double("x") ?: return null
            val y = obj.double("y") ?: return null
            val w = obj.double("width") ?: return null
            val h = obj.double("height") ?: return null
            if (!x.isFinite() || !y.isFinite() || !w.isFinite() || !h.isFinite()) return null
            return doubleArrayOf(x, y, w.coerceIn(1.0, 5000.0), h.coerceIn(1.0, 5000.0))
        }
        return when (obj.str("type")) {
            "stroke" -> {
                val flat = (obj["points"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull() }
                    ?: return null
                val points = mutableListOf<InkPoint>()
                var i = 0
                while (i + 2 < flat.size && points.size < BundleLimits.MAX_POINTS_PER_STROKE) {
                    points += InkPoint(flat[i], flat[i + 1], flat[i + 2]).coerced()
                    i += 3
                }
                if (points.isEmpty()) return null
                NoteElement.Stroke(
                    id = id,
                    tool = InkTool.fromWireName(obj.str("tool") ?: "") ?: InkTool.PEN,
                    points = points,
                    color = obj.str("color") ?: "#1f2937",
                    width = (obj.double("width") ?: 3.0).coerceIn(0.5, 64.0),
                    opacity = (obj.double("opacity") ?: 1.0).coerceIn(0.05, 1.0),
                )
            }
            "text" -> frame()?.let { f ->
                NoteElement.TextBox(
                    id = id, x = f[0], y = f[1], width = f[2], height = f[3],
                    text = (obj.str("text") ?: "").take(BundleLimits.MAX_TEXT_CHARS),
                    fontSize = (obj.double("fontSize") ?: 20.0).coerceIn(8.0, 200.0),
                    color = obj.str("color") ?: "#1f2937",
                    bold = obj.bool("bold") ?: false,
                    italic = obj.bool("italic") ?: false,
                    align = TextAlign.fromWireName(obj.str("align")),
                )
            }
            "sticky" -> frame()?.let { f ->
                NoteElement.Sticky(
                    id = id, x = f[0], y = f[1], width = f[2], height = f[3],
                    text = (obj.str("text") ?: "").take(BundleLimits.MAX_TEXT_CHARS),
                    color = obj.str("color") ?: "#fde68a",
                )
            }
            "tape" -> frame()?.let { f ->
                NoteElement.Tape(
                    id = id, x = f[0], y = f[1], width = f[2], height = f[3],
                    color = obj.str("color") ?: "#bfdbfe",
                    revealed = obj.bool("revealed") ?: false,
                    label = obj.str("label")?.take(500),
                )
            }
            "shape" -> frame()?.let { f ->
                NoteElement.Shape(
                    id = id,
                    shape = ShapeKind.fromWireName(obj.str("shape") ?: "") ?: ShapeKind.RECT,
                    x = f[0], y = f[1], width = f[2], height = f[3],
                    stroke = obj.str("stroke") ?: "#1f2937",
                    fill = obj.str("fill"),
                    strokeWidth = (obj.double("strokeWidth") ?: 3.0).coerceIn(0.5, 64.0),
                )
            }
            "image" -> frame()?.let { f ->
                val src = obj.str("src")?.takeIf { it.isNotBlank() } ?: return@let null
                NoteElement.ImageBox(
                    id = id, x = f[0], y = f[1], width = f[2], height = f[3],
                    src = resolveSrc(src),
                    alt = obj.str("alt")?.take(1000),
                )
            }
            "audio" -> frame()?.let { f ->
                val src = obj.str("src")?.takeIf { it.isNotBlank() } ?: return@let null
                NoteElement.AudioBox(
                    id = id, x = f[0], y = f[1], width = f[2], height = f[3],
                    src = resolveSrc(src),
                    label = (obj.str("label") ?: "Voice note").take(300),
                    durationMs = obj.long("durationMs"),
                    waveform = (obj["waveform"] as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull() }
                        ?.map { it.coerceIn(0.0, 1.0) }
                        ?.take(512) ?: emptyList(),
                    transcript = obj.str("transcript")?.take(10_000),
                )
            }
            else -> null // Unknown/future element: dropped, counted by caller.
        }
    }

    // ------------------------------------------------------------ helpers

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.let {
            if (it is JsonNull) null else it.content.toBooleanStrictOrNull()
        }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.content?.toIntOrNull()

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
            ?: (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong()

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull()

    private fun JsonObject.strList(key: String): List<String> =
        (this[key] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            ?: emptyList()

    private fun JsonPrimitive.doubleOrNull(): Double? =
        if (isString) null else content.toDoubleOrNull()?.takeIf { it.isFinite() }
}
