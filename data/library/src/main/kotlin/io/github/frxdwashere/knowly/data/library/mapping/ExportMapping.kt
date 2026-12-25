package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.BackupCounts
import io.github.frxdwashere.knowly.core.contracts.ExamExport
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.isExamPaperFingerprint
import io.github.frxdwashere.knowly.data.library.backup.PRESERVED_ATTEMPT_FINGERPRINTS_KEY
import io.github.frxdwashere.knowly.data.library.backup.PRESERVED_QUESTIONS_KEY
import io.github.frxdwashere.knowly.data.library.backup.interleaveByAuthoredPosition
import io.github.frxdwashere.knowly.data.library.backup.normalizePreservedEntries
import io.github.frxdwashere.knowly.data.library.backup.preservedEntryPosition
import io.github.frxdwashere.knowly.data.library.backup.stripPreservedPositionMirror
import io.github.frxdwashere.knowly.data.library.backup.BackupSectionMarkers
import io.github.frxdwashere.knowly.data.library.backup.ProductivityBackup
import io.github.frxdwashere.knowly.data.library.backup.StudySystemsBackup
import io.github.frxdwashere.knowly.data.library.backup.progressPayloadWithAchievements
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestion
import io.github.frxdwashere.knowly.data.library.importing.StagedStructuredContent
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
    /** Fallback identity/content if [payloadJson] is unparseable (M2). */
    val type: String = "flashcard",
    val promptText: String = "",
    val answerText: String? = null,
)

/** One answer-history event for backup export (H3), field-for-field. */
data class ExportAnswerHistoryInput(
    val eventId: String,
    val deckId: String,
    val questionId: String,
    val sessionId: String?,
    val answeredAtMs: Long,
    val correct: Boolean?,
    val grade: String?,
    val responseMs: Long?,
    val xpAwarded: Int,
    val payloadJson: String?,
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
    /** Unknown SRS-card fields preserved from import (M2). */
    val payloadJson: String? = null,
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
    /** Per-answer events, emitted as envelope `answerHistory` (H3). */
    val answerHistory: List<ExportAnswerHistoryInput> = emptyList(),
    /**
     * Modelled structured content (v3). Non-null (even when empty)
     * means promotion has run: courses/modules/cheatSheets/progress
     * export from rows and any stale `state:*` blob for those fields
     * is ignored (blob-promotion registry). Null is the legacy
     * pre-promotion shape, where blobs are the only copy.
     */
    val structured: StagedStructuredContent? = null,
    /** Checkpoint/assessment questions belonging to [structured]. */
    val structuredQuestions: List<StagedQuestion> = emptyList(),
    /**
     * Study-systems history (Wave 3). Non-null (even when empty)
     * emits the additive `studySystems` envelope section and
     * suppresses any preserved `envelope:studySystems` blob, so a
     * cleared history cannot resurrect. Null is the legacy shape
     * where an opaque blob, if any, is the only copy.
     */
    val studySystems: StudySystemsBackup? = null,
    /**
     * Productivity participant payload. Non-null overlays
     * `state.journal` + `settings.dailyGoal` and suppresses the
     * stale `state:journal` blob. Null falls back to the blob
     * unless the promoted marker is present (then journal exports
     * empty rather than resurrecting).
     */
    val productivity: ProductivityBackup? = null,
    /**
     * Notebooks participant payload (normalized `notes` envelope,
     * media inlined). Non-null replaces the `notes` opaque blob.
     * Null falls back to the blob unless the promoted marker is
     * present (then notebooks export empty).
     */
    val notebooks: JsonObject? = null,
    /**
     * Proper Exam papers + attempts (state v10 carriage). Non-null
     * (even when empty) overlays `state.exams`/`state.examAttempts`
     * from modelled rows and suppresses any stale `state:exams`
     * blob, so a deleted paper cannot resurrect. Null is the legacy
     * shape where an opaque blob, if any, is the only copy.
     */
    val properExams: List<Exam>? = null,
    val properExamAttempts: List<ExamAttempt>? = null,
    val appVersion: String,
    val createdAtIso: String,
)

/** One deck in web AppState shape: payload + questions + study state. */
fun deckToBackupJson(deck: ExportDeckInput): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    parseJsonObjectOrNull(deck.payloadJson)?.forEach { (key, value) ->
        if (key !in deckStudyStateKeys && key != "potatoMode") {
            fields[key] = stripPotatoMode(value)
        }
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
        // Unparseable payload: emit a minimal valid question from the
        // row columns instead of {} so restore keeps the card (M2).
        val payload = parseJsonObjectOrNull(question.payloadJson)
            ?: JsonObject(
                mapOf(
                    "type" to JsonPrimitive(question.type),
                    "question" to JsonPrimitive(question.promptText),
                    "answer" to JsonPrimitive(question.answerText ?: ""),
                ),
            )
        stripPotatoModeFromObject(
            payload.overlay(mapOf("id" to JsonPrimitive(question.questionId))),
        )
    })

    // Orphan rows (question removed by a deck update) export too: dropping
    // them would break the C1 preservation promise across backup/restore (N2).
    val rows = deck.srs
    // Flag-only rows (bookmark/suspend/note on a never-reviewed card)
    // are not web srs cards; they export through the flag lists below.
    val srsMap = rows
        .filter { !isFlagOnlySrs(it.reps, it.lastReviewedAtMs, it.intervalDays) }
        .associate { row ->
            // Unknown preserved fields first; modelled columns win.
            val fields = LinkedHashMap<String, JsonElement>()
            parseJsonObjectOrNull(row.payloadJson)?.forEach { (key, value) ->
                if (key != "potatoMode") fields[key] = stripPotatoMode(value)
            }
            fields["ease"] = JsonPrimitive(row.ease)
            fields["interval"] = JsonPrimitive(row.intervalDays)
            fields["due"] = JsonPrimitive(row.dueAtMs)
            fields["reps"] = JsonPrimitive(row.reps)
            fields["lapses"] = JsonPrimitive(row.lapses)
            fields["lastReviewed"] = JsonPrimitive(row.lastReviewedAtMs)
            fields["streak"] = JsonPrimitive(row.streak)
            row.questionId to JsonObject(fields)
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
fun deckToStrictJson(
    deck: ExportDeckInput,
    preservedExamQuestions: List<JsonObject> = emptyList(),
): JsonObject? {
    // Preserved items may be bare question objects (position
    // mirrored inside) or full side-channel entries; normalize
    // either shape so blank-id questions are minted stable ids
    // and exact duplicates cannot resurrect, then interleave at
    // authored positions instead of appending the whole pool.
    val preservedEntries = normalizePreservedEntries(
        preservedExamQuestions.map { item ->
            if (item["question"] is JsonObject &&
                item.stringOrNull("container") != null
            ) {
                item
            } else {
                preservedEntry("deck", deck.deckId, item)
            }
        },
    )
    val nativeIds = deck.questions.map { it.questionId }.toSet()
    // Suffixing a preserved id that collides with a native one
    // must also avoid every other preserved authored id (and ids
    // already handed out), or the strict export itself carries a
    // duplicate id and fails re-import.
    val preservedAuthoredIds = preservedEntries.mapNotNull { entry ->
        (entry["question"] as? JsonObject)?.stringOrNull("id")
    }.toSet()
    val usedPreservedIds = HashSet<String>()
    val preserved = preservedEntries.mapNotNull { entry ->
        val question = entry["question"] as? JsonObject
            ?: return@mapNotNull null
        val clean = stripPotatoModeFromObject(
            stripPreservedPositionMirror(question),
        )
        val id = clean.stringOrNull("id")
        val resolved = if (id != null &&
            (id in nativeIds || id in usedPreservedIds)
        ) {
            var candidate = "$id-2"
            var suffix = 3
            while (candidate in nativeIds ||
                candidate in preservedAuthoredIds ||
                candidate in usedPreservedIds
            ) {
                candidate = "$id-$suffix"
                suffix++
            }
            usedPreservedIds += candidate
            clean.overlay(mapOf("id" to JsonPrimitive(candidate)))
        } else {
            if (id != null) usedPreservedIds += id
            clean
        }
        preservedEntryPosition(entry) to resolved
    }
    val questions = interleaveByAuthoredPosition(
        deck.questions.map { question ->
            parseJsonObjectOrNull(question.payloadJson)
                ?.let { strictQuestionJson(it, question.questionId) }
        },
        preserved,
    )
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

    val baseSettings = stripPotatoModeFromObject(
        parseJsonObjectOrNull(input.settingsJson) ?: JsonObject(emptyMap()),
    )
    // Productivity participant is canonical for the daily goal; the
    // settings row copy is the web-parity mirror from restore time.
    val settings = input.productivity?.let { productivity ->
        baseSettings.overlay(
            mapOf("dailyGoal" to JsonPrimitive(productivity.dailyGoal)),
        )
    } ?: baseSettings
    val owner = settings.stringOrNull("displayName") ?: ""

    val emptyNotes = JsonObject(
        mapOf(
            "notebooks" to JsonArray(emptyList()),
            "pages" to JsonArray(emptyList()),
        ),
    )
    val notes = input.notebooks
        ?: if (BackupSectionMarkers.NOTEBOOKS_PROMOTED in blobs) {
            // Participant modelled notebooks before; the blob is
            // stale by definition and must not resurrect.
            emptyNotes
        } else {
            opaqueObject(blobs, "notes") ?: emptyNotes
        }
    val localContent = stripPotatoMode(
        opaqueObject(blobs, "localContent") ?: JsonObject(
            mapOf(
                "restorePoints" to JsonArray(emptyList()),
                "modulePrintPages" to JsonObject(emptyMap()),
            ),
        ),
    ) as JsonObject

    val history = JsonArray(
        input.historyEntryJson.mapNotNull { parseJsonObjectOrNull(it) }
            .map { stripPotatoModeFromObject(it) },
    )

    // Answer history (H3): additive envelope field. Every stored
    // column is emitted explicitly (nulls included) plus the payload
    // object, so restore is field-for-field. If rows are empty but an
    // opaque blob from an older build carries events, emit it verbatim
    // rather than dropping it.
    val answerHistoryJson: JsonElement? = when {
        input.answerHistory.isNotEmpty() -> JsonArray(
            input.answerHistory.map { event ->
                val fields = LinkedHashMap<String, JsonElement>()
                fields["eventId"] = JsonPrimitive(event.eventId)
                fields["deckId"] = JsonPrimitive(event.deckId)
                fields["questionId"] = JsonPrimitive(event.questionId)
                fields["sessionId"] = event.sessionId
                    ?.let { JsonPrimitive(it) } ?: JsonNull
                fields["answeredAtMs"] = JsonPrimitive(event.answeredAtMs)
                fields["correct"] = event.correct
                    ?.let { JsonPrimitive(it) } ?: JsonNull
                fields["grade"] = event.grade
                    ?.let { JsonPrimitive(it) } ?: JsonNull
                fields["responseMs"] = event.responseMs
                    ?.let { JsonPrimitive(it) } ?: JsonNull
                fields["xpAwarded"] = JsonPrimitive(event.xpAwarded)
                val payloadObject = parseJsonObjectOrNull(event.payloadJson)
                if (payloadObject != null) {
                    fields["payload"] = stripPotatoModeFromObject(payloadObject)
                } else if (event.payloadJson != null) {
                    fields["payloadJson"] = JsonPrimitive(event.payloadJson)
                }
                JsonObject(fields)
            },
        )
        blobs["envelope:answerHistory"] != null ->
            parseJsonOrNull(blobs["envelope:answerHistory"])
                ?.let { stripPotatoMode(it) }
        else -> null
    }

    // AppState: version 10, opaque state fields restored, then modelled
    // fields overlaid. The blob-promotion registry decides per field:
    // modelled fields with modelled values never emit their blob, so a
    // stale pre-promotion blob cannot resurrect over newer rows.
    val structured = input.structured
    val stateFields = LinkedHashMap<String, JsonElement>()
    stateFields["version"] = JsonPrimitive(10)
    for ((key, blobJson) in blobs) {
        if (!key.startsWith("state:")) continue
        val field = key.removePrefix("state:")
        val hasModelledValue = field in setOf(
            "decks", "progress", "settings", "version", "history",
        ) || (structured != null && field in BlobPromotionRegistry.structuredFields) ||
            (input.properExams != null && field in BlobPromotionRegistry.examFields) ||
            field == PRESERVED_ATTEMPT_FINGERPRINTS_KEY && input.properExamAttempts != null ||
            (field == "journal" && (input.productivity != null ||
                BackupSectionMarkers.PRODUCTIVITY_PROMOTED in blobs))
        if (!BlobPromotionRegistry.shouldEmitBlob(field, hasModelledValue)) {
            continue
        }
        val value = parseJsonOrNull(blobJson) ?: continue
        stateFields[field] = if (field == PRESERVED_QUESTIONS_KEY &&
            value is JsonArray
        ) {
            // Stored blob -> web shape: identity normalized (blank
            // ids minted, exact duplicates dropped), authored
            // position kept on the envelope, internal mirror
            // stripped from the question object.
            JsonArray(
                normalizePreservedEntries(
                    value.mapNotNull { it as? JsonObject },
                ).map { entry ->
                    val question = entry["question"] as? JsonObject
                    if (question == null) {
                        entry
                    } else {
                        entry.overlay(
                            mapOf(
                                "question" to stripPotatoModeFromObject(
                                    stripPreservedPositionMirror(question),
                                ),
                            ),
                        )
                    }
                } + value.filter { it !is JsonObject },
            )
        } else {
            stripPotatoMode(value)
        }
    }
    if (structured != null) {
        stateFields["courses"] = JsonArray(
            structured.courses.sortedBy { it.sortIndex }.map { course ->
                courseToJson(course, structured, input.structuredQuestions)
            },
        )
        stateFields["courseProgress"] = courseProgressToJson(structured)
        stateFields["modules"] = JsonArray(
            structured.modules.sortedBy { it.sortIndex }.map { module ->
                moduleToJson(module, structured, input.structuredQuestions)
            },
        )
        stateFields["moduleProgress"] = moduleProgressToJson(structured)
        stateFields["cheatSheets"] = JsonArray(
            structured.cheatSheets.sortedBy { it.sortIndex }.map { sheet ->
                cheatSheetToJson(sheet, structured)
            },
        )
    }
    if (input.properExams != null) {
        stateFields["exams"] = JsonArray(
            input.properExams.map { ExamExport.toJson(it) },
        )
        val attempts = input.properExamAttempts.orEmpty()
        stateFields["examAttempts"] = JsonArray(
            attempts.mapNotNull {
                parseJsonObjectOrNull(examAttemptToJson(it))
            },
        )
        // Side channel web writes so a pre-stamp client round-trip
        // cannot lose paper bindings (PR #95): regenerate it from
        // the modelled attempts, never from a stale blob.
        val stamps = attempts.mapNotNull { attempt ->
            attempt.paperFingerprint
                ?.takeIf(::isExamPaperFingerprint)
                ?.let { stamp ->
                    JsonObject(
                        mapOf(
                            "attemptId" to JsonPrimitive(attempt.id),
                            "paperFingerprint" to JsonPrimitive(stamp),
                        ),
                    )
                }
        }
        if (stamps.isNotEmpty()) {
            stateFields[PRESERVED_ATTEMPT_FINGERPRINTS_KEY] =
                JsonArray(stamps)
        } else {
            stateFields.remove(PRESERVED_ATTEMPT_FINGERPRINTS_KEY)
        }
    } else {
        // Legacy shape: guarantee the v10 collections exist so web
        // loads empty lists instead of undefined.
        if ("exams" !in stateFields) stateFields["exams"] = JsonArray(emptyList())
        if ("examAttempts" !in stateFields) {
            stateFields["examAttempts"] = JsonArray(emptyList())
        }
    }
    if (input.productivity != null) {
        stateFields["journal"] = JsonArray(input.productivity.journal)
    } else if (BackupSectionMarkers.PRODUCTIVITY_PROMOTED in blobs &&
        "journal" !in stateFields
    ) {
        stateFields["journal"] = JsonArray(emptyList())
    }
    for (collection in listOf("courses", "modules")) {
        if (collection !in stateFields) stateFields[collection] = JsonArray(emptyList())
    }
    stateFields["decks"] = JsonArray(input.decks.map { deckToBackupJson(it) })
    stateFields["progress"] = progressToJson(
        input.progress,
        progressPayloadWithAchievements(
            parseJsonObjectOrNull(input.progressPayloadJson),
            input.studySystems?.achievementUnlocks?.map { it.id }.orEmpty(),
        ),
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
        answerHistoryJson?.let { fields["answerHistory"] = it }
        input.studySystems?.let { fields["studySystems"] = it.toJson() }
        for ((key, blobJson) in blobs) {
            if (!key.startsWith("envelope:")) continue
            val field = key.removePrefix("envelope:")
            // Modelled studySystems (above) wins; with no modelled
            // value an opaque blob from an older build is emitted
            // verbatim rather than dropped.
            if (field in fields || field == "answerHistory") continue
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
