package io.github.frxdwashere.knowly.core.sync

import java.math.BigDecimal
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Web cloud-snapshot contract (FrxdWasHere/knowly main 1f31f7c,
 * `src/lib/cloud-app-state.ts` + `src/store/cloud-sync.tsx`):
 *
 * The `user_app_state.payload` snapshot is NOT a backup-v2 envelope.
 * It is the raw AppState object spread at top level
 * (`version` = STATE_VERSION 10, `decks`, `courses`, … `settings`,
 * `progress`, `history`, `exams`, `examAttempts`, plus unknown
 * top-level fields such as `__knowlyPreservedExamQuestions`), with
 * three extra top-level keys merged in:
 * `restorePoints` + `modulePrintPages` (web CloudLocalContent) and
 * `notes` (`{notebooks, pages}`).
 *
 * Pushing an Android backup envelope (`{kind:"knowly-backup",
 * version:2, state:{…}}`) as the snapshot would corrupt the web
 * library: web `asSnapshot` accepts any plain object, version 2 is
 * not newer than STATE_VERSION, and normalize defaults the absent
 * `decks` to empty — the next web push would upload that empty
 * library over the real one. This converter is the only sanctioned
 * bridge, and both directions refuse the wrong shape.
 *
 * Android-only backup-envelope sections (`answerHistory`,
 * `studySystems`, `avatar`, `wallpaper`, and any unknown envelope
 * field) have no web cloud field. They ride inside the snapshot
 * under [ANDROID_SECTIONS_KEY], an unknown top-level key: web
 * `normalizeState` spreads unknown top-level fields through
 * untouched and `captureSnapshot` re-uploads them, so they survive
 * a web round-trip without affecting web behaviour (the same trick
 * web itself uses for preserved exam questions). `avatar`/
 * `wallpaper` are carried even though web cloud sync does not sync
 * its own avatar/wallpaper stores; the settings mirrors
 * (`settings.avatarImage`/`settings.wallpaper`) already travel in
 * `state`, and carrying the envelope copies only prevents Android
 * losing them on pull.
 *
 * Device-local stripping matches web exactly: only
 * `settings.potatoMode` (and the same inside each restore point's
 * `data.settings`) is removed. Nothing else is stripped — user
 * content that happens to contain a `deviceId`/`potatoMode` key
 * deeper in the tree is library data, not a device setting.
 */
object CloudSnapshotCodec {

    /** State schema version this build reads/writes (web STATE_VERSION). */
    const val STATE_VERSION: Int = 10

    /** Unknown top-level key carrying Android-only envelope sections. */
    const val ANDROID_SECTIONS_KEY: String = "__knowlyAndroidBackupSections"

    private val envelopeFields = setOf(
        "kind", "version", "manifest", "state", "notes", "localContent",
    )

    class SnapshotException(message: String) : Exception(message)

    // ------------------------------------------------------------ backup -> cloud

    /**
     * Convert an Android backup-v2 envelope text (repository
     * `exportBackup`) into the web cloud snapshot JSON text.
     * Throws [SnapshotException] on any shape deviation; callers
     * must not push anything when this throws.
     */
    fun backupToCloud(backupText: String): String {
        val root = parseObject(backupText, "local backup")
        if (root.stringOrNull("kind") != "knowly-backup") {
            throw SnapshotException("local export is not a knowly-backup envelope")
        }
        val envelopeVersion = (root["version"] as? JsonPrimitive)?.doubleOrNull
        if (envelopeVersion != 2.0) {
            throw SnapshotException("local backup envelope version is not 2")
        }
        val state = root["state"] as? JsonObject
            ?: throw SnapshotException("local backup is missing its state")
        validateState(state, "local backup state")
        val notes = root["notes"] as? JsonObject
            ?: throw SnapshotException("local backup is missing its notebooks")
        validateNotes(notes, "local backup notes")
        val localContent = root["localContent"] as? JsonObject
        val restorePoints = localContent?.get("restorePoints")
            ?.also {
                if (it !is JsonArray) {
                    throw SnapshotException("local backup restorePoints is not a list")
                }
            } ?: JsonArray(emptyList())
        val modulePrintPages = localContent?.get("modulePrintPages")
            ?.also {
                if (it !is JsonObject) {
                    throw SnapshotException("local backup modulePrintPages is not an object")
                }
            } ?: JsonObject(emptyMap())

        val cloud = LinkedHashMap<String, JsonElement>()
        for ((key, value) in state) {
            cloud[key] = if (key == "settings") stripPotatoSettings(value) else value
        }
        if ("version" !in cloud) cloud["version"] = JsonPrimitive(STATE_VERSION)
        cloud["restorePoints"] = stripRestorePointPotato(restorePoints as JsonArray)
        cloud["modulePrintPages"] = modulePrintPages
        cloud["notes"] = notes

        val sections = LinkedHashMap<String, JsonElement>()
        for ((key, value) in root) {
            if (key !in envelopeFields) sections[key] = value
        }
        // Always present from an Android push (avatar/wallpaper are
        // always envelope fields, possibly null), so a later pull can
        // tell "Android cleared this section" (key present, field
        // absent) from "snapshot never carried Android sections"
        // (key absent: web-origin, preserve local sections).
        if ("avatar" !in sections) sections["avatar"] = JsonNull
        if ("wallpaper" !in sections) sections["wallpaper"] = JsonNull
        cloud[ANDROID_SECTIONS_KEY] = JsonObject(sections)
        return JsonObject(cloud).toString()
    }

    // ------------------------------------------------------------ cloud -> backup

    /**
     * Convert a validated web cloud snapshot into a backup-v2
     * envelope text the repository import path can apply as a
     * whole-library replace. [localBackupText], when given, fills
     * only what the snapshot provably does not carry:
     * - `notes` absent (pre-notes snapshot; web apply also keeps
     *   local notes in that case),
     * - `restorePoints`/`modulePrintPages` absent (web apply
     *   defaults these to empty and wipes; preserving the local
     *   copies is the safer deviation — the next push uploads
     *   them, nothing is silently lost),
     * - Android sections absent entirely (web-origin snapshot;
     *   local `answerHistory`/`studySystems`/`avatar`/`wallpaper`
     *   are preserved instead of wiped).
     * A present-but-empty section always wins over the local copy:
     * deletions propagate.
     */
    fun cloudToBackup(
        cloudText: String,
        localBackupText: String?,
        appVersion: String,
        createdAtIso: String,
    ): String {
        val cloud = parseObject(cloudText, "cloud snapshot")
        validateCloudSnapshot(cloud)
        val local = localBackupText?.let {
            runCatching { parseObject(it, "local backup") }.getOrNull()
        }

        val notes = (cloud["notes"] as? JsonObject)?.also {
            validateNotes(it, "cloud snapshot notes")
        } ?: (local?.get("notes") as? JsonObject)
            ?: emptyNotes()
        val localContent = local?.get("localContent") as? JsonObject
        val restorePoints = (cloud["restorePoints"] as? JsonArray)
            ?: (localContent?.get("restorePoints") as? JsonArray)
            ?: JsonArray(emptyList())
        val modulePrintPages = (cloud["modulePrintPages"] as? JsonObject)
            ?: (localContent?.get("modulePrintPages") as? JsonObject)
            ?: JsonObject(emptyMap())

        val state = LinkedHashMap<String, JsonElement>()
        for ((key, value) in cloud) {
            if (key in setOf("notes", "restorePoints", "modulePrintPages", ANDROID_SECTIONS_KEY)) {
                continue
            }
            state[key] = if (key == "settings") stripPotatoSettings(value) else value
        }
        if ("version" !in state) state["version"] = JsonPrimitive(STATE_VERSION)
        val stateObject = JsonObject(state)

        val sections = cloud[ANDROID_SECTIONS_KEY] as? JsonObject
        val extras = LinkedHashMap<String, JsonElement>()
        if (sections != null) {
            for ((key, value) in sections) {
                if (key !in envelopeFields) extras[key] = value
            }
        } else if (local != null) {
            for ((key, value) in local) {
                if (key !in envelopeFields) extras[key] = value
            }
        }
        if ("avatar" !in extras) extras["avatar"] = JsonNull
        if ("wallpaper" !in extras) extras["wallpaper"] = JsonNull

        val counts = countsOf(cloud)
        val owner = (stateObject["settings"] as? JsonObject)
            ?.stringOrNull("displayName") ?: ""

        fun envelope(byteSize: Long): JsonObject {
            val manifest = JsonObject(
                mapOf(
                    "version" to JsonPrimitive(2),
                    "appVersion" to JsonPrimitive(appVersion),
                    "createdAt" to JsonPrimitive(createdAtIso),
                    "owner" to JsonPrimitive(owner),
                    "counts" to JsonObject(
                        mapOf(
                            "decks" to JsonPrimitive(counts.decks),
                            "cards" to JsonPrimitive(counts.cards),
                            "courses" to JsonPrimitive(counts.courses),
                            "modules" to JsonPrimitive(counts.modules),
                            "sessions" to JsonPrimitive(counts.sessions),
                            "notebooks" to JsonPrimitive(counts.notebooks),
                            "notebookPages" to JsonPrimitive(counts.notebookPages),
                            "restorePoints" to JsonPrimitive(arraySize(restorePoints)),
                            "modulePrintPages" to JsonPrimitive(modulePrintPages.size),
                        ),
                    ),
                    "byteSize" to JsonPrimitive(byteSize),
                ),
            )
            val fields = LinkedHashMap<String, JsonElement>()
            fields["kind"] = JsonPrimitive("knowly-backup")
            fields["version"] = JsonPrimitive(2)
            fields["manifest"] = manifest
            fields["state"] = stateObject
            fields["notes"] = notes
            fields["localContent"] = JsonObject(
                mapOf(
                    "restorePoints" to stripRestorePointPotato(restorePoints),
                    "modulePrintPages" to modulePrintPages,
                ),
            )
            for ((key, value) in extras) fields[key] = value
            return JsonObject(fields)
        }

        var byteSize = 0L
        repeat(8) {
            val text = envelope(byteSize).toString()
            val actual = text.toByteArray(Charsets.UTF_8).size.toLong()
            if (actual == byteSize) return text
            byteSize = actual
        }
        return envelope(byteSize).toString()
    }

    // ------------------------------------------------------------ validation / counts

    /**
     * Refuse anything that is not a readable web cloud snapshot:
     * not an object, a backup envelope in the cloud row (the
     * corruption shape), a state version newer than this build
     * (web `assertRemoteSnapshotCompatible`; missing/non-numeric
     * version is a pre-versioning save and is allowed), or no
     * `decks` list (every snapshot web writes has one; treating a
     * decks-less object as an empty library is how libraries get
     * wiped).
     */
    fun validateCloudSnapshot(cloud: JsonObject) {
        if (cloud.stringOrNull("kind") == "knowly-backup") {
            throw SnapshotException(
                "cloud copy holds a backup envelope, not a sync snapshot; refusing it",
            )
        }
        validateState(cloud, "cloud snapshot")
        cloud["notes"]?.let { notes ->
            val notesObject = notes as? JsonObject
                ?: throw SnapshotException("cloud snapshot notes is not an object")
            validateNotes(notesObject, "cloud snapshot notes")
        }
        cloud["restorePoints"]?.let {
            if (it !is JsonArray) {
                throw SnapshotException("cloud snapshot restorePoints is not a list")
            }
        }
        cloud["modulePrintPages"]?.let {
            if (it !is JsonObject) {
                throw SnapshotException("cloud snapshot modulePrintPages is not an object")
            }
        }
    }

    fun parseAndValidateCloud(cloudText: String): JsonObject {
        val cloud = parseObject(cloudText, "cloud snapshot")
        validateCloudSnapshot(cloud)
        return cloud
    }

    private fun validateState(state: JsonObject, what: String) {
        val version = (state["version"] as? JsonPrimitive)?.doubleOrNull
        if (version != null && version > STATE_VERSION) {
            throw SnapshotException(
                "$what was saved by a newer Knowly (state version " +
                    "${version.toInt()}; this build understands up to " +
                    "$STATE_VERSION). Update Knowly — nothing was changed.",
            )
        }
        if (state["decks"] !is JsonArray) {
            throw SnapshotException("$what is missing its decks list; refusing it")
        }
    }

    private fun validateNotes(notes: JsonObject, what: String) {
        if (notes["notebooks"] !is JsonArray || notes["pages"] !is JsonArray) {
            throw SnapshotException("$what is missing notebooks/pages lists")
        }
    }

    data class SnapshotCounts(
        val decks: Int,
        val cards: Int,
        val courses: Int,
        val modules: Int,
        val exams: Int,
        val sessions: Int,
        val notebooks: Int,
        val notebookPages: Int,
        /** Web `countLibraryItems`: every content collection summed. */
        val items: Int,
        /** Nested questions across decks/modules/papers (web guard). */
        val questions: Int,
    )

    fun countsOf(cloud: JsonObject): SnapshotCounts {
        fun size(key: String): Int = arraySize(cloud[key])
        fun nestedQuestions(key: String): Int =
            (cloud[key] as? JsonArray)?.sumOf { entry ->
                arraySize((entry as? JsonObject)?.get("questions"))
            } ?: 0
        val notes = cloud["notes"] as? JsonObject
        val items = listOf(
            "decks", "courses", "modules", "cheatSheets", "exams",
            "history", "results", "templates", "journal", "timetable",
            "labels", "papers", "readingHighlights", "savedQuizSessions",
            "restorePoints",
        ).sumOf { size(it) } +
            arraySize(notes?.get("notebooks")) +
            arraySize(notes?.get("pages")) +
            ((cloud["modulePrintPages"] as? JsonObject)?.size ?: 0)
        return SnapshotCounts(
            decks = size("decks"),
            cards = nestedQuestions("decks"),
            courses = size("courses"),
            modules = size("modules"),
            exams = size("exams"),
            sessions = size("history"),
            notebooks = arraySize(notes?.get("notebooks")),
            notebookPages = arraySize(notes?.get("pages")),
            items = items,
            questions = nestedQuestions("decks") +
                nestedQuestions("modules") + nestedQuestions("papers"),
        )
    }

    /** Web `isEffectivelyEmptyLibrary`: settings/progress alone never count. */
    fun isEffectivelyEmpty(cloud: JsonObject): Boolean = countsOf(cloud).items == 0

    /**
     * Canonical-content hash for baseline comparison. Object key
     * order and number representation (`1.0` vs `1`, `1e2` vs `100`
     * — web JSON.stringify normalises both) must not read as a
     * change, or every web round-trip would fake a both-sides
     * conflict.
     */
    fun canonicalHash(cloudText: String): String {
        val element = Json.parseToJsonElement(cloudText)
        val canonical = StringBuilder()
        writeCanonical(element, canonical)
        return SyncCodec.sha256Hex(canonical.toString().toByteArray(Charsets.UTF_8))
    }

    private fun writeCanonical(element: JsonElement, out: StringBuilder) {
        when (element) {
            is JsonObject -> {
                out.append('{')
                element.entries.sortedBy { it.key }.forEachIndexed { index, (key, value) ->
                    if (index > 0) out.append(',')
                    out.append(JsonPrimitive(key).toString())
                    out.append(':')
                    writeCanonical(value, out)
                }
                out.append('}')
            }
            is JsonArray -> {
                out.append('[')
                element.forEachIndexed { index, value ->
                    if (index > 0) out.append(',')
                    writeCanonical(value, out)
                }
                out.append(']')
            }
            is JsonPrimitive -> out.append(
                when {
                    element is JsonNull -> "null"
                    element.isString -> element.toString()
                    element.booleanOrNull != null -> element.content
                    else -> runCatching {
                        val decimal = BigDecimal(element.content)
                        if (decimal.signum() == 0) {
                            "0"
                        } else {
                            decimal.stripTrailingZeros().toPlainString()
                        }
                    }.getOrDefault(element.content)
                },
            )
        }
    }

    // ------------------------------------------------------------ helpers

    internal fun parseObject(text: String, what: String): JsonObject {
        val element = runCatching { Json.parseToJsonElement(text) }.getOrNull()
            ?: throw SnapshotException("$what is not valid JSON")
        return element as? JsonObject
            ?: throw SnapshotException("$what is not a JSON object")
    }

    internal fun stripPotatoSettings(settings: JsonElement): JsonElement {
        val obj = settings as? JsonObject ?: return settings
        if ("potatoMode" !in obj) return obj
        return JsonObject(obj.filterKeys { it != "potatoMode" })
    }

    internal fun stripRestorePointPotato(points: JsonArray): JsonArray =
        JsonArray(
            points.map { point ->
                val obj = point as? JsonObject ?: return@map point
                val data = obj["data"] as? JsonObject ?: return@map point
                val settings = data["settings"] ?: return@map point
                val stripped = stripPotatoSettings(settings)
                if (stripped === settings) {
                    point
                } else {
                    JsonObject(
                        obj + ("data" to JsonObject(data + ("settings" to stripped))),
                    )
                }
            },
        )

    private fun emptyNotes(): JsonObject = JsonObject(
        mapOf(
            "notebooks" to JsonArray(emptyList()),
            "pages" to JsonArray(emptyList()),
        ),
    )

    internal fun arraySize(element: JsonElement?): Int =
        (element as? JsonArray)?.size ?: 0
}

internal fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
