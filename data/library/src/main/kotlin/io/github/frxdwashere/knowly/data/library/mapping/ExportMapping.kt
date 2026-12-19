package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.BackupCounts
import io.github.frxdwashere.knowly.core.model.Progress
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure export builders (Wave 3 slice A): stored rows in, wire JSON out.
 *
 * Backup export reconstructs the backup-v2 envelope losslessly:
 * `{kind, version, manifest, state, notes, localContent, avatar,
 * wallpaper}` plus any preserved unknown envelope fields. Manifest
 * counts are recomputed from the payload and `byteSize` is the true
 * UTF-8 length of the final text, solved by fixed-point iteration
 * (writing the size can change the size). Potato mode is stripped
 * wherever it could hide; the result re-parses with BackupParser.
 *
 * Single-deck export emits strict deck JSON (known fields only, no
 * nulls, no cross-type fields) so it re-imports via StrictImportParser.
 */

data class ExportQuestionInput(
    val questionId: String,
    val payloadJson: String,
)

data class ExportSrsInput(
    val questionId: String,
    val ease: Double,
    val intervalDays: Double,
    val dueAtMs: Long,
    val reps: Int,
    val lapses: Int,
    val lastReviewedAtMs: Long,
    val streak: Int,
    val suspended: Boolean,
    val bookmarked: Boolean,
    val mastered: Boolean,
    val note: String?,
)

data class ExportDeckInput(
    val deckId: String,
    val title: String,
    val subject: String,
    val description: String?,
    val colorToken: String?,
    val tags: List<String>,
    val favorite: Boolean,
    val isStem: Boolean?,
    val needsEquations: Boolean?,
    val needsGraphs: Boolean?,
    val createdAtMs: Long,
    val lastStudiedAtMs: Long?,
    val payloadJson: String?,
    val questions: List<ExportQuestionInput>,
    val srs: List<ExportSrsInput>,
)

data class BackupExportInput(
    val decks: List<ExportDeckInput>,
    val progress: Progress,
    val progressPayloadJson: String?,
    val settingsJson: String?,
    /** Opaque blobs by key (see ImportMapping for the key scheme). */
    val opaqueBlobs: Map<String, String>,
    /** state.history entries as JSON object texts, oldest first. */
    val historyEntryJson: List<String>,
    val appVersion: String,
    val createdAtIso: String,
)

/** One deck in web AppState shape: payload + questions + study state. */
fun deckToBackupJson(deck: ExportDeckInput): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    parseJsonObjectOrNull(deck.payloadJson)?.forEach { (key, value) ->
        if (key !in deckStudyStateKeys) fields[key] = value
    }
    fields["id"] = JsonPrimitive(deck.deckId)
    fields["title"] = JsonPrimitive(deck.title)
    fields["subject"] = JsonPrimitive(deck.subject)
    deck.description?.let { fields["description"] = JsonPrimitive(it) }
    deck.colorToken?.let { fields["color"] = JsonPrimitive(it) }
    fields["tags"] = stringArrayJson(deck.tags)
    if (deck.createdAtMs > 0L || "createdAt" !in fields) {
        fields["createdAt"] = JsonPrimitive(deck.createdAtMs)
    }
    deck.lastStudiedAtMs?.let { fields["lastStudiedAt"] = JsonPrimitive(it) }
    fields["favorite"] = JsonPrimitive(deck.favorite)
    deck.isStem?.let { fields["isSTEM"] = JsonPrimitive(it) }
    deck.needsEquations?.let { fields["needsEquations"] = JsonPrimitive(it) }
    deck.needsGraphs?.let { fields["needsGraphs"] = JsonPrimitive(it) }
    fields["questions"] = JsonArray(deck.questions.map { question ->
        val payload = parseJsonObjectOrNull(question.payloadJson) ?: JsonObject(emptyMap())
        payload.overlay(mapOf("id" to JsonPrimitive(question.questionId)))
    })

    val questionIds = deck.questions.map { it.questionId }.toSet()
    val rows = deck.srs.filter { it.questionId in questionIds }
    // Flag-only rows (bookmark/suspend/note on a never-reviewed card)
    // are not web srs cards; they export through the flag lists below.
    val srsMap = rows
        .filter { !isFlagOnlySrs(it.reps, it.lastReviewedAtMs, it.intervalDays) }
        .associate { row ->
            row.questionId to JsonObject(
                mapOf(
                    "ease" to JsonPrimitive(row.ease),
                    "interval" to JsonPrimitive(row.intervalDays),
                    "due" to JsonPrimitive(row.dueAtMs),
                    "reps" to JsonPrimitive(row.reps),
                    "lapses" to JsonPrimitive(row.lapses),
                    "lastReviewed" to JsonPrimitive(row.lastReviewedAtMs),
                    "streak" to JsonPrimitive(row.streak),
                ),
            )
        }
    fields["srs"] = JsonObject(srsMap)
    fields["masteredIds"] = stringArrayJson(rows.filter { it.mastered }.map { it.questionId })
    fields["bookmarks"] = stringArrayJson(rows.filter { it.bookmarked }.map { it.questionId })
    fields["suspended"] = stringArrayJson(rows.filter { it.suspended }.map { it.questionId })
    fields["notes"] = JsonObject(
        rows.mapNotNull { row -> row.note?.let { row.questionId to JsonPrimitive(it) } }.toMap(),
    )
    return JsonObject(fields)
}

/**
 * Strict single-deck JSON, or null when no question survives strict
 * filtering (an empty pool would not re-import).
 */
fun deckToStrictJson(deck: ExportDeckInput): JsonObject? {
    val questions = deck.questions.mapNotNull { question ->
        parseJsonObjectOrNull(question.payloadJson)
            ?.let { strictQuestionJson(it, question.questionId) }
    }
    if (questions.isEmpty()) return null
    val payload = parseJsonObjectOrNull(deck.payloadJson)
    val fields = LinkedHashMap<String, JsonElement>()
    fields["title"] = JsonPrimitive(deck.title)
    fields["subject"] = JsonPrimitive(deck.subject.ifBlank { "General" })
    deck.description?.let { fields["description"] = JsonPrimitive(it) }
    if (deck.tags.isNotEmpty()) fields["tags"] = stringArrayJson(deck.tags)
    deck.isStem?.let { fields["isSTEM"] = JsonPrimitive(it) }
    deck.needsEquations?.let { fields["needsEquations"] = JsonPrimitive(it) }
    deck.needsGraphs?.let { fields["needsGraphs"] = JsonPrimitive(it) }
    payload?.get("learningPath")?.let { fields["learningPath"] = it }
    payload?.get("lengthPreset")?.let { fields["lengthPreset"] = it }
    fields["questions"] = JsonArray(questions)
    return JsonObject(fields)
}

private fun opaqueObject(blobs: Map<String, String>, key: String): JsonObject? =
    parseJsonObjectOrNull(blobs[key])

private fun arraySize(element: JsonElement?): Int =
    (element as? JsonArray)?.size ?: 0

private fun objectSize(element: JsonElement?): Int =
    (element as? JsonObject)?.size ?: 0

/**
 * Build the backup-v2 envelope text. Counts and owner are recomputed;
 * byteSize is iterated to the fixed point where it equals the final
 * text's true UTF-8 length.
 */
fun buildBackupExportText(input: BackupExportInput): String {
    val blobs = input.opaqueBlobs

    val settings = stripPotatoModeFromObject(
        parseJsonObjectOrNull(input.settingsJson) ?: JsonObject(emptyMap()),
    )
    val owner = settings.stringOrNull("displayName") ?: ""

    val notes = opaqueObject(blobs, "notes") ?: JsonObject(
        mapOf(
            "notebooks" to JsonArray(emptyList()),
            "pages" to JsonArray(emptyList()),
        ),
    )
    val localContent = stripPotatoMode(
        opaqueObject(blobs, "localContent") ?: JsonObject(
            mapOf(
                "restorePoints" to JsonArray(emptyList()),
                "modulePrintPages" to JsonObject(emptyMap()),
            ),
        ),
    ) as JsonObject

    val history = JsonArray(
        input.historyEntryJson.mapNotNull { parseJsonObjectOrNull(it) },
    )

    // AppState: version 9, opaque state fields restored, then the
    // modelled decks/progress/settings/history overlaid.
    val stateFields = LinkedHashMap<String, JsonElement>()
    stateFields["version"] = JsonPrimitive(9)
    for ((key, blobJson) in blobs) {
        if (!key.startsWith("state:")) continue
        val field = key.removePrefix("state:")
        if (field in setOf("decks", "progress", "settings", "version", "history")) continue
        val value = parseJsonOrNull(blobJson) ?: continue
        stateFields[field] = stripPotatoMode(value)
    }
    for (collection in listOf("courses", "modules")) {
        if (collection !in stateFields) stateFields[collection] = JsonArray(emptyList())
    }
    stateFields["decks"] = JsonArray(input.decks.map { deckToBackupJson(it) })
    stateFields["progress"] = progressToJson(
        input.progress,
        parseJsonObjectOrNull(input.progressPayloadJson),
    )
    stateFields["settings"] = settings
    stateFields["history"] = history
    val state = JsonObject(stateFields)

    val counts = BackupCounts(
        decks = input.decks.size,
        cards = input.decks.sumOf { it.questions.size },
        courses = arraySize(stateFields["courses"]),
        modules = arraySize(stateFields["modules"]),
        sessions = history.size,
        notebooks = arraySize(notes["notebooks"]),
        notebookPages = arraySize(notes["pages"]),
        restorePoints = arraySize(localContent["restorePoints"]),
        modulePrintPages = objectSize(localContent["modulePrintPages"]),
    )

    val avatar = parseJsonOrNull(blobs["avatar"]).asStringOrNull()
        ?: settings.stringOrNull("avatarImage")
    val wallpaper = parseJsonOrNull(blobs["wallpaper"]).asStringOrNull()
        ?: settings.stringOrNull("wallpaper")

    fun envelope(byteSize: Long): JsonObject {
        val manifest = JsonObject(
            mapOf(
                "version" to JsonPrimitive(2),
                "appVersion" to JsonPrimitive(input.appVersion),
                "createdAt" to JsonPrimitive(input.createdAtIso),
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
                        "restorePoints" to JsonPrimitive(counts.restorePoints),
                        "modulePrintPages" to JsonPrimitive(counts.modulePrintPages),
                    ),
                ),
                "byteSize" to JsonPrimitive(byteSize),
            ),
        )
        val fields = LinkedHashMap<String, JsonElement>()
        fields["kind"] = JsonPrimitive("knowly-backup")
        fields["version"] = JsonPrimitive(2)
        fields["manifest"] = manifest
        fields["state"] = state
        fields["notes"] = stripPotatoMode(notes)
        fields["localContent"] = localContent
        fields["avatar"] = avatar?.let { JsonPrimitive(it) } ?: JsonNull
        fields["wallpaper"] = wallpaper?.let { JsonPrimitive(it) } ?: JsonNull
        for ((key, blobJson) in blobs) {
            if (!key.startsWith("envelope:")) continue
            val field = key.removePrefix("envelope:")
            if (field in fields) continue
            val value = parseJsonOrNull(blobJson) ?: continue
            fields[field] = stripPotatoMode(value)
        }
        return JsonObject(fields)
    }

    // Fixed point: byteSize must equal the final UTF-8 length, and
    // writing it can change the digit count. Iterate until stable.
    var byteSize = 0L
    repeat(8) {
        val text = envelope(byteSize).toPrettyJsonText()
        val actual = text.toByteArray(Charsets.UTF_8).size.toLong()
        if (actual == byteSize) return text
        byteSize = actual
    }
    // Unreachable in practice (digit count stabilises in <=3 rounds);
    // return the last text rather than looping forever.
    return envelope(byteSize).toPrettyJsonText()
}
