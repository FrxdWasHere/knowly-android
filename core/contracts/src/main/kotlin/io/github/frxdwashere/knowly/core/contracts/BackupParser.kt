package io.github.frxdwashere.knowly.core.contracts

import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull

/**
 * Tolerant backup-v2 restore (plus legacy v1 raw-state routing).
 *
 * Never throws and never trusts the manifest: counts, owner and
 * byteSize are recomputed from the payload / input bytes. Device-local
 * potatoMode is stripped wherever it leaked (state settings and restore
 * points). Malformed entries are repaired or dropped with counts and
 * warnings — nothing is dropped silently. Unknown fields survive
 * opaquely as raw [JsonElement]s so a round-trip loses nothing.
 * Future envelope versions and a missing/damaged state or notes
 * envelope are typed errors, not crashes.
 */
object BackupParser {

    private const val MAX_BYTES = 256L * 1024 * 1024
    private const val MAX_DEPTH = 512
    private const val MAX_NODES = 8_000_000
    private const val MAX_DECKS = 5_000
    private const val MAX_QUESTIONS_PER_DECK = 20_000
    private const val MAX_TOTAL_QUESTIONS = 200_000
    private const val MAX_COLLECTION_ENTRIES = 100_000
    private const val MAX_RESTORE_POINTS = 100
    private const val SUPPORTED_VERSION = 2

    /** Web side channel for exam-grade questions (PRESERVED_QUESTIONS_KEY). */
    const val PRESERVED_QUESTIONS_KEY: String =
        "__knowlyPreservedExamQuestions"

    private val envelopeFields = setOf(
        "kind", "version", "manifest", "state", "notes", "localContent",
        "avatar", "wallpaper",
    )

    /**
     * Byte entry point: size cap checked before decoding, so callers can
     * stream at most cap+1 bytes instead of materialising the whole file.
     */
    fun parse(bytes: ByteArray): BackupParseResult {
        if (bytes.size > MAX_BYTES) {
            val bag = ErrorBag()
            bag.err(ContractCodes.SIZE_CAP, "$", "Backup exceeds the 256 MB cap.")
            return BackupParseResult(null, bag.report())
        }
        return parse(String(bytes, Charsets.UTF_8))
    }

    fun parse(text: String): BackupParseResult {
        val bag = ErrorBag()
        // Byte-accurate cap without a UTF-8 copy of the whole backup.
        if (JsonSupport.utf8LengthUpTo(text, MAX_BYTES) > MAX_BYTES) {
            bag.err(ContractCodes.SIZE_CAP, "$", "Backup exceeds the 256 MB cap.")
            return BackupParseResult(null, bag.report())
        }
        val root = JsonSupport.parseOrNull(text)
        if (root == null) {
            bag.err(ContractCodes.INVALID_JSON, "$", "We can't read that file — is it the right backup file?")
            return BackupParseResult(null, bag.report())
        }
        val scan = JsonSupport.scanTree(root, MAX_DEPTH, MAX_NODES)
        if (scan.depthExceeded) {
            bag.err(ContractCodes.DEPTH_CAP, "$", "Backup nesting is implausibly deep; refusing it.")
            return BackupParseResult(null, bag.report())
        }
        if (scan.nodeBudgetExceeded) {
            bag.err(
                ContractCodes.NODE_CAP, "$",
                "Backup has more than $MAX_NODES JSON values; refusing it.",
            )
            return BackupParseResult(null, bag.report())
        }
        val obj = root as? JsonObject
        if (obj == null) {
            bag.err(ContractCodes.NOT_A_BACKUP, "$", "That file is not a Knowly backup.")
            return BackupParseResult(null, bag.report())
        }
        return try {
            parseEnvelope(obj, text, bag)
        } catch (e: Exception) {
            bag.err(ContractCodes.ENVELOPE_DAMAGED, "$", "Backup could not be read: ${e.message}")
            BackupParseResult(null, bag.report())
        } catch (e: StackOverflowError) {
            bag.err(ContractCodes.DEPTH_CAP, "$", "Backup nesting is too deep.")
            BackupParseResult(null, bag.report())
        }
    }

    private fun parseEnvelope(
        obj: JsonObject, text: String, bag: ErrorBag,
    ): BackupParseResult {
        val kind = obj.stringOrNull("kind")
        // Legacy v1: raw AppState, recognised by a top-level decks array
        // and no backup envelope. Routed to legacy import with preview.
        if (kind == null && obj["decks"] is JsonArray && obj["state"] == null) {
            bag.warn(
                ContractCodes.LEGACY_V1, "$",
                "Older (v1) backup: decks/state only, no notebooks or restore points.",
            )
            return buildBackup(
                version = 1, legacy = true, manifest = null, stateRaw = obj,
                notesRaw = null, localRaw = null,
                avatarRaw = null, wallpaperRaw = null,
                unknownEnvelope = emptyMap(), text = text, bag = bag,
            )
        }
        if (kind != "knowly-backup") {
            bag.err(ContractCodes.NOT_A_BACKUP, "$.kind", "That file is not a Knowly backup.")
            return BackupParseResult(null, bag.report())
        }
        val versionRaw = obj["version"]
        val versionNumber = (versionRaw as? JsonPrimitive)?.doubleOrNull
        if (versionNumber == null || versionNumber % 1.0 != 0.0) {
            bag.err(
                ContractCodes.MISSING_VERSION, "$.version",
                "That backup file is missing its version — it may be damaged.",
            )
            return BackupParseResult(null, bag.report())
        }
        val version = versionNumber.toInt()
        if (version > SUPPORTED_VERSION) {
            bag.err(
                ContractCodes.FUTURE_VERSION, "$.version",
                "That backup was made by a newer Knowly (v$version) — update the app before restoring it.",
            )
            return BackupParseResult(null, bag.report())
        }
        if (version < 1) {
            bag.err(ContractCodes.MISSING_VERSION, "$.version", "Backup version $version is not readable.")
            return BackupParseResult(null, bag.report())
        }
        val stateRaw = obj["state"] as? JsonObject
        if (stateRaw == null || stateRaw["decks"] !is JsonArray) {
            bag.err(
                ContractCodes.MISSING_STATE, "$.state",
                "That backup file is missing its library state — it may be damaged.",
            )
            return BackupParseResult(null, bag.report())
        }
        // Notes envelope: present-but-damaged (or absent) is a refusal,
        // matching web; garbage *entries* inside are repaired instead.
        val notesRaw = obj["notes"] as? JsonObject
        if (notesRaw == null || notesRaw["notebooks"] !is JsonArray ||
            notesRaw["pages"] !is JsonArray
        ) {
            bag.err(
                ContractCodes.ENVELOPE_DAMAGED, "$.notes",
                "That backup file is missing its notebooks — it may be damaged.",
            )
            return BackupParseResult(null, bag.report())
        }
        val unknownEnvelope = obj.filterKeys { it !in envelopeFields }
        if (unknownEnvelope.isNotEmpty()) {
            bag.warn(
                ContractCodes.UNKNOWN_PRESERVED, "$",
                "Preserved unknown envelope field(s): ${unknownEnvelope.keys.joinToString(", ")}.",
            )
        }
        return buildBackup(
            version = version, legacy = version < SUPPORTED_VERSION,
            manifest = obj["manifest"] as? JsonObject,
            stateRaw = stateRaw, notesRaw = notesRaw,
            localRaw = obj["localContent"] as? JsonObject,
            avatarRaw = obj["avatar"], wallpaperRaw = obj["wallpaper"],
            unknownEnvelope = unknownEnvelope, text = text, bag = bag,
        )
    }

    // ------------------------------------------------------------ building

    private class Repairs {
        var droppedDecks = 0
        var droppedQuestions = 0
        var droppedCourses = 0
        var droppedModules = 0
        var droppedNotebooks = 0
        var droppedNotebookPages = 0
        var droppedRestorePoints = 0
        var droppedOtherEntries = 0
        var repairedEntries = 0
        var strippedPotatoMode = 0
        var sanitizedMedia = 0

        fun summary() = RepairSummary(
            droppedDecks, droppedQuestions, droppedCourses, droppedModules,
            droppedNotebooks, droppedNotebookPages, droppedRestorePoints,
            droppedOtherEntries, repairedEntries, strippedPotatoMode, sanitizedMedia,
        )
    }

    private fun buildBackup(
        version: Int, legacy: Boolean, manifest: JsonObject?,
        stateRaw: JsonObject, notesRaw: JsonObject?, localRaw: JsonObject?,
        avatarRaw: JsonElement?, wallpaperRaw: JsonElement?,
        unknownEnvelope: Map<String, JsonElement>, text: String, bag: ErrorBag,
    ): BackupParseResult {
        val repairs = Repairs()

        // Decks + questions first: counts and previews derive from these.
        val deckDtos = mutableListOf<BackupDeckDto>()
        val repairedDecks = mutableListOf<JsonElement>()
        val rawDecks = (stateRaw["decks"] as? JsonArray) ?: JsonArray(emptyList())
        if (rawDecks.size > MAX_DECKS) {
            bag.err(
                ContractCodes.SIZE_CAP, "$.state.decks",
                "Backup has ${rawDecks.size} decks; cap is $MAX_DECKS. Refusing it whole.",
            )
            return BackupParseResult(null, bag.report())
        }
        var totalQuestions = 0
        // Exam-grade deck questions (web state v10) cannot enter the
        // nine-type deck model yet; they are preserved verbatim in
        // the web side channel instead of being dropped, so a
        // web -> Android -> web round-trip loses nothing.
        val preservedExamQuestions = mutableListOf<JsonObject>()
        for (i in rawDecks.indices) {
            val el = rawDecks[i]
            val deck = el as? JsonObject
            if (deck == null) {
                repairs.droppedDecks++
                bag.warn(ContractCodes.ENTRY_DROPPED, "$.state.decks[$i]", "Dropped a malformed deck entry.")
                continue
            }
            val deckQuestionCount = (deck["questions"] as? JsonArray)?.size ?: 0
            if (deckQuestionCount > MAX_QUESTIONS_PER_DECK ||
                totalQuestions + deckQuestionCount > MAX_TOTAL_QUESTIONS
            ) {
                bag.err(
                    ContractCodes.SIZE_CAP, "$.state.decks[$i].questions",
                    "Backup question count exceeds the restore caps " +
                        "($MAX_QUESTIONS_PER_DECK per deck, $MAX_TOTAL_QUESTIONS total). Refusing it whole.",
                )
                return BackupParseResult(null, bag.report())
            }
            totalQuestions += deckQuestionCount
            val (repairedDeck, questions) = repairDeck(
                deck, "$.state.decks[$i]", bag, repairs,
                preservedExamQuestions,
            )
            repairedDecks += repairedDeck
            deckDtos += BackupDeckDto(
                id = repairedDeck.stringOrNull("id"),
                title = repairedDeck.stringOrNull("title") ?: "Untitled deck",
                subject = repairedDeck.stringOrNull("subject") ?: "",
                questions = questions,
                raw = repairedDeck,
            )
        }

        // Other state collections: shape-repair, count the drops.
        val collectionCounts = mutableMapOf<String, Int>()
        val repairedState = buildJsonObject {
            for ((key, value) in stateRaw) {
                when (key) {
                    "decks" -> put(key, JsonArray(repairedDecks))
                    "settings" -> put(key, repairSettings(value, "$.state.settings", bag, repairs))
                    "courses", "modules" -> {
                        val (kept, dropped) = keepObjects(value, "$.state.$key", bag)
                        if (key == "courses") repairs.droppedCourses += dropped
                        else repairs.droppedModules += dropped
                        collectionCounts[key] = kept.size
                        put(key, JsonArray(kept))
                    }
                    "cheatSheets", "history", "results", "savedQuizSessions",
                    "templates", "journal", "timetable", "labels", "papers",
                    "readingHighlights" -> {
                        val (kept, dropped) = keepObjects(value, "$.state.$key", bag)
                        repairs.droppedOtherEntries += dropped
                        collectionCounts[key] = kept.size
                        put(key, JsonArray(kept))
                    }
                    // Unknown / record fields preserved opaquely.
                    else -> put(key, value)
                }
            }
            // Guarantee the collections the data layer relies on.
            for (key in listOf("courses", "modules", "history")) {
                if (key !in stateRaw) {
                    put(key, JsonArray(emptyList()))
                    collectionCounts[key] = 0
                }
            }
            if ("settings" !in stateRaw) put("settings", JsonObject(emptyMap()))
            if ("decks" !in stateRaw) put("decks", JsonArray(repairedDecks))
            if (preservedExamQuestions.isNotEmpty()) {
                val existing = (stateRaw[PRESERVED_QUESTIONS_KEY] as? JsonArray)
                    ?.mapNotNull { it as? JsonObject }.orEmpty()
                val seen = HashSet<List<String?>>()
                val merged = (existing + preservedExamQuestions)
                    .filter { entry ->
                        seen.add(
                            listOf(
                                entry.stringOrNull("container"),
                                entry.stringOrNull("containerId"),
                                (entry["question"] as? JsonObject)
                                    ?.stringOrNull("id"),
                            ),
                        )
                    }
                put(PRESERVED_QUESTIONS_KEY, JsonArray(merged))
            }
        }

        // Notes: keep object entries with an id; count the rest.
        val (notebooks, droppedNotebooks) = keepIdentified(
            notesRaw?.get("notebooks"), "$.notes.notebooks", bag,
        )
        val (pages, droppedPages) = keepIdentified(notesRaw?.get("pages"), "$.notes.pages", bag)
        repairs.droppedNotebooks += droppedNotebooks
        repairs.droppedNotebookPages += droppedPages
        val repairedNotes = buildJsonObject {
            notesRaw?.forEach { (key, value) ->
                when (key) {
                    "notebooks" -> put(key, JsonArray(notebooks))
                    "pages" -> put(key, JsonArray(pages))
                    else -> put(key, value)
                }
            }
            if (notesRaw == null || "notebooks" !in notesRaw) put("notebooks", JsonArray(notebooks))
            if (notesRaw == null || "pages" !in notesRaw) put("pages", JsonArray(pages))
        }

        // Local content: restore points need a usable embedded state;
        // print pages must be arrays. Potato stripped inside both.
        if (localRaw == null && !legacy) {
            bag.warn(
                ContractCodes.ENTRY_REPAIRED, "$.localContent",
                "Backup has no localContent section; restore points default to empty.",
            )
        }
        val restorePoints = mutableListOf<JsonElement>()
        val rawPoints = localRaw?.get("restorePoints") as? JsonArray
        if (localRaw != null && localRaw["restorePoints"] != null && rawPoints == null) {
            bag.warn(ContractCodes.ENTRY_REPAIRED, "$.localContent.restorePoints", "restorePoints was not an array; treated as empty.")
            repairs.repairedEntries++
        }
        if (rawPoints != null && rawPoints.size > MAX_RESTORE_POINTS) {
            bag.err(
                ContractCodes.SIZE_CAP, "$.localContent.restorePoints",
                "Backup has ${rawPoints.size} restore points; cap is $MAX_RESTORE_POINTS. Refusing it whole.",
            )
            return BackupParseResult(null, bag.report())
        }
        rawPoints?.forEachIndexed { i, el ->
            val point = el as? JsonObject
            val data = point?.get("data") as? JsonObject
            if (point == null || data == null || data["decks"] !is JsonArray) {
                repairs.droppedRestorePoints++
                bag.warn(
                    ContractCodes.ENTRY_DROPPED, "$.localContent.restorePoints[$i]",
                    "Dropped a restore point without a usable embedded state.",
                )
                return@forEachIndexed
            }
            restorePoints += buildJsonObject {
                for ((key, value) in point) {
                    if (key == "data") {
                        put(key, stripPotatoFromState(value as JsonObject, repairs, bag,
                            "$.localContent.restorePoints[$i].data"))
                    } else {
                        put(key, value)
                    }
                }
            }
        }
        val printPages = mutableMapOf<String, JsonElement>()
        val rawPrint = localRaw?.get("modulePrintPages") as? JsonObject
        if (localRaw != null && localRaw["modulePrintPages"] != null && rawPrint == null) {
            bag.warn(ContractCodes.ENTRY_REPAIRED, "$.localContent.modulePrintPages", "modulePrintPages was not an object; treated as empty.")
            repairs.repairedEntries++
        }
        rawPrint?.forEach { (key, value) ->
            if (value is JsonArray) {
                printPages[key] = value
            } else {
                repairs.droppedOtherEntries++
                bag.warn(
                    ContractCodes.ENTRY_DROPPED, "$.localContent.modulePrintPages.$key",
                    "Dropped print pages that were not an array.",
                )
            }
        }
        val repairedLocal = buildJsonObject {
            localRaw?.forEach { (key, value) ->
                when (key) {
                    "restorePoints" -> put(key, JsonArray(restorePoints))
                    "modulePrintPages" -> put(key, JsonObject(printPages))
                    else -> put(key, value)
                }
            }
            if (localRaw == null || "restorePoints" !in localRaw) {
                put("restorePoints", JsonArray(restorePoints))
            }
            if (localRaw == null || "modulePrintPages" !in localRaw) {
                put("modulePrintPages", JsonObject(printPages))
            }
        }

        // Media: top-level wins over settings copies; unsafe URLs dropped.
        val settings = repairedState["settings"] as? JsonObject
        val avatar = sanitizeMedia(
            avatarRaw.asStringOrNull() ?: settings?.stringOrNull("avatarImage"),
            "$.avatar", bag, repairs,
        )
        val wallpaper = sanitizeMedia(
            wallpaperRaw.asStringOrNull() ?: settings?.stringOrNull("wallpaper"),
            "$.wallpaper", bag, repairs,
        )

        val counts = BackupCounts(
            decks = deckDtos.size,
            cards = deckDtos.sumOf { it.questions.size },
            courses = collectionCounts["courses"] ?: 0,
            modules = collectionCounts["modules"] ?: 0,
            sessions = collectionCounts["history"] ?: 0,
            notebooks = notebooks.size,
            notebookPages = pages.size,
            restorePoints = restorePoints.size,
            modulePrintPages = printPages.size,
        )
        val byteSize = JsonSupport.utf8LengthUpTo(text, Long.MAX_VALUE)
        val owner = settings?.stringOrNull("displayName")
            ?: manifest?.stringOrNull("owner") ?: ""

        var mismatch = false
        if (manifest == null) {
            if (!legacy) {
                bag.warn(
                    ContractCodes.MANIFEST_MISSING, "$.manifest",
                    "Backup has no manifest; preview recomputed from the payload.",
                )
            }
        } else {
            val claimed = manifest["counts"] as? JsonObject
            val claimedCounts = BackupCounts(
                decks = claimed?.intOrZero("decks") ?: 0,
                cards = claimed?.intOrZero("cards") ?: 0,
                courses = claimed?.intOrZero("courses") ?: 0,
                modules = claimed?.intOrZero("modules") ?: 0,
                sessions = claimed?.intOrZero("sessions") ?: 0,
                notebooks = claimed?.intOrZero("notebooks") ?: 0,
                notebookPages = claimed?.intOrZero("notebookPages") ?: 0,
                restorePoints = claimed?.intOrZero("restorePoints") ?: 0,
                modulePrintPages = claimed?.intOrZero("modulePrintPages") ?: 0,
            )
            val claimedBytes = (manifest["byteSize"] as? JsonPrimitive)?.doubleOrNull
            val claimedOwner = manifest.stringOrNull("owner")
            // byteSize in web manifests is a compact-JSON estimate, so it
            // legitimately differs from the true file size; only flag it
            // when wildly off (lying manifest), not for the known quirk.
            val bytesLie = claimedBytes != null &&
                (claimedBytes <= 0 || claimedBytes > byteSize * 2 || claimedBytes < byteSize / 4)
            mismatch = claimedCounts != counts || bytesLie ||
                (claimedOwner != null && claimedOwner != owner)
            if (mismatch) {
                bag.warn(
                    ContractCodes.MANIFEST_MISMATCH, "$.manifest",
                    "Manifest disagreed with the payload; preview shows recomputed counts.",
                )
            }
        }

        val preview = BackupPreview(
            version = version,
            legacyV1 = legacy,
            appVersion = manifest?.stringOrNull("appVersion"),
            createdAt = manifest?.stringOrNull("createdAt"),
            owner = owner,
            counts = counts,
            byteSize = byteSize,
            manifestMismatch = mismatch,
        )
        val backup = ParsedBackup(
            preview = preview,
            state = repairedState,
            notes = repairedNotes,
            localContent = repairedLocal,
            avatar = avatar,
            wallpaper = wallpaper,
            decks = deckDtos,
            unknownEnvelopeFields = unknownEnvelope,
            repairs = repairs.summary(),
        )
        return BackupParseResult(backup, bag.report())
    }

    private fun JsonObject.intOrZero(key: String): Int =
        ((this[key] as? JsonPrimitive)?.doubleOrNull ?: 0.0).toInt()

    /** Keep object entries; non-array repairs to empty with a warning. */
    private fun keepObjects(
        value: JsonElement, path: String, bag: ErrorBag,
    ): Pair<List<JsonElement>, Int> {
        val arr = value as? JsonArray
        if (arr == null) {
            bag.warn(ContractCodes.ENTRY_REPAIRED, path, "Expected an array; treated as empty.")
            return emptyList<JsonElement>() to 0
        }
        val bounded = if (arr.size > MAX_COLLECTION_ENTRIES) {
            bag.warn(
                ContractCodes.SIZE_CAP, path,
                "Collection has ${arr.size} entries; only the first $MAX_COLLECTION_ENTRIES were restored.",
            )
            arr.subList(0, MAX_COLLECTION_ENTRIES)
        } else {
            arr
        }
        val kept = bounded.filter { it is JsonObject }
        val dropped = arr.size - kept.size
        if (dropped > 0) {
            bag.warn(ContractCodes.ENTRY_DROPPED, path, "Dropped $dropped malformed entr${if (dropped == 1) "y" else "ies"}.")
        }
        return kept to dropped
    }

    /** Keep object entries carrying a string id (notes/pages). */
    private fun keepIdentified(
        value: JsonElement?, path: String, bag: ErrorBag,
    ): Pair<List<JsonElement>, Int> {
        val arr = value as? JsonArray ?: return emptyList<JsonElement>() to 0
        val bounded = if (arr.size > MAX_COLLECTION_ENTRIES) {
            bag.warn(
                ContractCodes.SIZE_CAP, path,
                "Collection has ${arr.size} entries; only the first $MAX_COLLECTION_ENTRIES were restored.",
            )
            arr.subList(0, MAX_COLLECTION_ENTRIES)
        } else {
            arr
        }
        val kept = bounded.filter { (it as? JsonObject)?.stringOrNull("id") != null }
        val dropped = arr.size - kept.size
        if (dropped > 0) {
            bag.warn(ContractCodes.ENTRY_DROPPED, path, "Dropped $dropped malformed entr${if (dropped == 1) "y" else "ies"}.")
        }
        return kept to dropped
    }

    private fun repairSettings(
        value: JsonElement, path: String, bag: ErrorBag, repairs: Repairs,
    ): JsonObject {
        val settings = value as? JsonObject
        if (settings == null) {
            bag.warn(ContractCodes.ENTRY_REPAIRED, path, "Settings were damaged; defaults will apply.")
            repairs.repairedEntries++
            return JsonObject(emptyMap())
        }
        return stripPotatoFromSettings(settings, path, bag, repairs)
    }

    private fun stripPotatoFromSettings(
        settings: JsonObject, path: String, bag: ErrorBag, repairs: Repairs,
    ): JsonObject {
        var result = settings
        if ("potatoMode" in settings) {
            repairs.strippedPotatoMode++
            bag.warn(
                ContractCodes.POTATO_STRIPPED, "$path.potatoMode",
                "Ignored device-local potatoMode from the backup.",
            )
            result = JsonObject(settings.filterKeys { it != "potatoMode" })
        }
        // Sanitize settings media copies too; top-level media wins later.
        for (key in listOf("avatarImage", "wallpaper")) {
            val url = result.stringOrNull(key)
            if (url != null && !JsonSupport.isSafeMediaUrl(url)) {
                repairs.sanitizedMedia++
                bag.warn(ContractCodes.UNSAFE_MEDIA, "$path.$key", "Dropped an unsafe media URL.")
                result = JsonObject(result + (key to JsonNull))
            }
        }
        return result
    }

    private fun stripPotatoFromState(
        state: JsonObject, repairs: Repairs, bag: ErrorBag, path: String,
    ): JsonObject {
        val settings = state["settings"] as? JsonObject ?: return state
        val cleaned = stripPotatoFromSettings(settings, "$path.settings", bag, repairs)
        if (cleaned === settings) return state
        return JsonObject(state + ("settings" to cleaned))
    }

    private fun sanitizeMedia(
        url: String?, path: String, bag: ErrorBag, repairs: Repairs,
    ): String? {
        if (url == null) return null
        if (JsonSupport.isSafeMediaUrl(url)) return url
        repairs.sanitizedMedia++
        bag.warn(ContractCodes.UNSAFE_MEDIA, path, "Dropped an unsafe media URL (only https:// and data:image/ are kept).")
        return null
    }

    // -------------------------------------------------------- deck repair

    private fun repairDeck(
        deck: JsonObject,
        path: String,
        bag: ErrorBag,
        repairs: Repairs,
        preservedExamQuestions: MutableList<JsonObject>,
    ): Pair<JsonObject, List<QuestionDto>> {
        val questions = mutableListOf<QuestionDto>()
        val keptRaw = mutableListOf<JsonElement>()
        val seenIds = mutableSetOf<String>()
        val rawQuestions = deck["questions"] as? JsonArray
        if (deck["questions"] != null && rawQuestions == null) {
            bag.warn(ContractCodes.ENTRY_REPAIRED, "$path.questions", "Deck questions were not an array; treated as empty.")
            repairs.repairedEntries++
        }
        rawQuestions?.forEachIndexed { i, el ->
            val qPath = "$path.questions[$i]"
            val q = el as? JsonObject
            val dto = q?.let { tolerantQuestion(it, qPath, bag, repairs) }
            if (q == null || dto == null) {
                // Exam-grade type with a usable id: preserve verbatim
                // (web side channel), do not count as dropped.
                val deckId = deck.stringOrNull("id")
                    ?.takeIf { it.isNotBlank() }
                val examType = q?.stringOrNull("type")
                    ?.let { ExamQuestionType.fromWireName(it) }
                val questionId = q?.stringOrNull("id")
                    ?.takeIf { it.isNotBlank() }
                if (q != null && deckId != null && questionId != null &&
                    examType != null && examType.examGrade &&
                    seenIds.add(questionId)
                ) {
                    preservedExamQuestions += buildJsonObject {
                        put("container", JsonPrimitive("deck"))
                        put("containerId", JsonPrimitive(deckId))
                        put(
                            "question",
                            stripNullOptionals(q, qPath, bag, repairs),
                        )
                    }
                    repairs.repairedEntries++
                    bag.warn(
                        ContractCodes.ENTRY_REPAIRED, qPath,
                        "Preserved exam-grade question '$questionId' " +
                            "(${examType.wireName}) for round-trip; it " +
                            "sits in Proper Exams, not deck study yet.",
                    )
                    return@forEachIndexed
                }
                repairs.droppedQuestions++
                bag.warn(ContractCodes.ENTRY_DROPPED, qPath, "Dropped a malformed question entry.")
                return@forEachIndexed
            }
            val id = dto.id
            if (id != null && !seenIds.add(id)) {
                repairs.droppedQuestions++
                bag.warn(
                    ContractCodes.DUPLICATE_ID, "$qPath.id",
                    "Dropped a question with duplicate id '$id' (first copy kept).",
                )
                return@forEachIndexed
            }
            questions += dto
            keptRaw += stripNullOptionals(q, qPath, bag, repairs)
        }
        val repaired = buildJsonObject {
            for ((key, value) in deck) {
                if (key == "questions") put(key, JsonArray(keptRaw)) else put(key, value)
            }
            if ("questions" !in deck) put("questions", JsonArray(keptRaw))
            if (deck.stringOrNull("title") == null) {
                put("title", JsonPrimitive("Untitled deck"))
                repairs.repairedEntries++
            }
        }
        return repaired to questions
    }

    /** Null-valued optional keys are deleted, never carried forward. */
    private fun stripNullOptionals(
        q: JsonObject, path: String, bag: ErrorBag, repairs: Repairs,
    ): JsonObject {
        val nullKeys = q.filterValues { it is JsonNull }.keys
        if (nullKeys.isEmpty()) return q
        repairs.repairedEntries++
        bag.warn(
            ContractCodes.ENTRY_REPAIRED, path,
            "Removed null field(s): ${nullKeys.joinToString(", ")}.",
        )
        return JsonObject(q.filterKeys { it !in nullKeys })
    }

    /**
     * Tolerant question read: known type + string question required;
     * answer derived from structured fields when absent/blank; unknown
     * fields stay in the raw object (opaque preservation).
     */
    private fun tolerantQuestion(
        q: JsonObject, path: String, bag: ErrorBag, repairs: Repairs,
    ): QuestionDto? {
        val type = q.stringOrNull("type")?.let { QuestionType.fromWireName(it) }
        if (type == null) {
            bag.warn(ContractCodes.ENTRY_DROPPED, "$path.type", "Unknown or missing question type.")
            return null
        }
        val question = q.stringOrNull("question") ?: return null
        val options = tolerantStringList(q["options"])
        val correctOptions = tolerantStringList(q["correctOptions"])
        val items = tolerantStringList(q["items"])
        val blanks = tolerantStringList(q["blanks"])
        val wordBank = tolerantStringList(q["wordBank"])
        val pairs = (q["pairs"] as? JsonArray)?.take(1_000)?.mapNotNull { el ->
            val pair = el as? JsonObject ?: return@mapNotNull null
            val left = pair.stringOrNull("left") ?: return@mapNotNull null
            val right = pair.stringOrNull("right") ?: return@mapNotNull null
            MatchPairDto(left, right)
        } ?: emptyList()

        val authored = q["answer"]?.asAnswerString()
        val derived = when (type) {
            QuestionType.MULTIPLE_SELECT ->
                if (correctOptions.isNotEmpty()) {
                    JsonArray(correctOptions.map { JsonPrimitive(it) }).toString()
                } else null
            QuestionType.ORDERING -> items.takeIf { it.isNotEmpty() }?.joinToString(" | ")
            QuestionType.MATCHING ->
                pairs.takeIf { it.isNotEmpty() }?.joinToString(" | ") { "${it.left} => ${it.right}" }
            QuestionType.WORD_BANK -> blanks.takeIf { it.isNotEmpty() }?.joinToString(" | ")
            else -> null
        }
        val answer = when {
            !authored.isNullOrBlank() && type != QuestionType.MULTIPLE_SELECT -> authored
            derived != null -> derived
            !authored.isNullOrBlank() -> authored
            else -> return null
        }
        if (authored.isNullOrBlank() && derived != null) repairs.repairedEntries++

        val tutorObj = q["tutor"] as? JsonObject
        val tutor = tutorObj?.let {
            TutorDto(
                simple = it.stringOrNull("simple"),
                whyCorrect = it.stringOrNull("whyCorrect"),
                mnemonic = it.stringOrNull("mnemonic"),
                example = it.stringOrNull("example"),
                whyWrong = (it["whyWrong"] as? JsonArray)?.take(1_000)?.mapNotNull { el ->
                    val entry = el as? JsonObject ?: return@mapNotNull null
                    val option = entry.stringOrNull("option") ?: return@mapNotNull null
                    val why = entry.stringOrNull("why") ?: entry.stringOrNull("reason")
                        ?: return@mapNotNull null
                    WhyWrongDto(option, why)
                } ?: emptyList(),
            )
        }
        val difficulty = q.stringOrNull("difficulty")
            ?.takeIf { it in setOf("easy", "medium", "hard") } ?: "medium"
        return QuestionDto(
            id = q.stringOrNull("id")?.takeIf { it.isNotBlank() },
            type = type,
            question = question,
            answer = if (type == QuestionType.TRUE_FALSE) answer.trim().lowercase() else answer,
            difficulty = difficulty,
            options = options,
            correctOptions = correctOptions,
            explanation = q.stringOrNull("explanation"),
            incorrectExplanation = q.stringOrNull("incorrectExplanation"),
            concept = q.stringOrNull("concept"),
            hint = q.stringOrNull("hint"),
            tags = tolerantStringList(q["tags"]),
            items = items,
            pairs = pairs,
            blanks = blanks,
            wordBank = wordBank,
            tutor = tutor,
        )
    }

    private fun tolerantStringList(value: JsonElement?): List<String> {
        val arr = value as? JsonArray ?: return emptyList()
        val out = ArrayList<String>(minOf(arr.size, 1_000))
        for (i in 0 until minOf(arr.size, 1_000)) {
            arr[i].asStringOrNull()?.let { out += it }
        }
        return out
    }
}
