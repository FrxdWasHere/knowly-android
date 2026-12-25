package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.contracts.ExamExport
import io.github.frxdwashere.knowly.core.contracts.ExamImportParser
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.isExamPaperFingerprint
import io.github.frxdwashere.knowly.data.library.mapping.asStringOrNull
import io.github.frxdwashere.knowly.data.library.mapping.examAttemptFromJson
import io.github.frxdwashere.knowly.data.library.mapping.examAttemptToJson
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.toJsonText
import io.github.frxdwashere.knowly.data.library.mapping.boolOrNull
import io.github.frxdwashere.knowly.data.library.mapping.doubleOrNull
import io.github.frxdwashere.knowly.data.library.mapping.longOrNull
import io.github.frxdwashere.knowly.data.library.mapping.overlay
import io.github.frxdwashere.knowly.data.library.mapping.stringList
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import io.github.frxdwashere.knowly.data.library.mapping.stripPotatoMode
import io.github.frxdwashere.knowly.data.library.mapping.stripPotatoModeFromObject
import io.github.frxdwashere.knowly.data.library.mapping.withoutKeys
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Backup sections that live outside the deck/structured generations
 * (Wave 3 backup coverage): study-systems history, productivity
 * (daily goal + journal) and notebooks/media.
 *
 * Wire format — still backup **v2**, additive only, mirroring the
 * `answerHistory` precedent so old Android builds preserve the new
 * field opaquely and web backups restore unchanged:
 *
 * - `studySystems` (new envelope field):
 *   `{version:1, examAttempts:[…], learningPaths:[…],
 *     achievementUnlocks:[{id,unlockedAtMs}], focusBlocks:[…]}`.
 *   The in-progress sitting snapshot is device-local restore state
 *   and is never exported; a restore clears it so a stale sitting
 *   cannot resurrect against a different library.
 * - productivity reuses the web shapes: `state.settings.dailyGoal`
 *   and `state.journal` (web `JournalEntry[]`, unknown fields kept).
 * - notebooks reuse the web `notes` envelope:
 *   `{notebooks:[NotebookMeta…], pages:[NotePage…]}` with media
 *   `src`/`background` as `data:` URLs (or https). Android
 *   `media:<id>` references are device-local and are sanitized out
 *   on restore — exporters must inline media bytes.
 *
 * Absent-vs-empty semantics on restore (whole-library replace):
 * an absent `studySystems`/`journal`/`notes` section restores as
 * empty/default, never as "keep whatever is on this device" —
 * keeping it would resurrect history the backup does not contain.
 *
 * Parsing here is tolerant like the contracts BackupParser:
 * damaged entries are dropped or
 * repaired with counts, never thrown, and unknown fields inside
 * journal/notebook/page objects survive verbatim.
 */

const val STUDY_SYSTEMS_BACKUP_VERSION: Int = 1
const val DEFAULT_DAILY_GOAL: Int = 20

/** Blob keys recording that a section is modelled by a participant. */
object BackupSectionMarkers {
    const val PRODUCTIVITY_PROMOTED: String = "meta:productivity-promoted"
    const val NOTEBOOKS_PROMOTED: String = "meta:notebooks-promoted"
}

// ------------------------------------------------------------ study systems

data class ExamAttemptBackup(
    val sessionId: String,
    val deckIds: List<String> = emptyList(),
    val total: Int = 0,
    val correct: Int = 0,
    val accuracyPercent: Double = 0.0,
    val passed: Boolean = false,
    val durationMs: Long = 0,
    val finishedAtMs: Long = 0,
)

data class LearningPathBackup(
    val id: String,
    val deckId: String,
    val title: String = "",
    /** JSON array of `{id,title,cardKeys[]}`; state is derived. */
    val nodes: JsonArray = JsonArray(emptyList()),
    val updatedAtMs: Long = 0,
)

data class AchievementUnlockBackup(
    val id: String,
    /** 0 = timestamp unknown (recovered from progress id list). */
    val unlockedAtMs: Long = 0,
)

data class FocusBlockBackup(
    /** Stable across round-trips; derived for pre-v5 rows. */
    val id: String,
    val workMs: Long,
    val finishedAtMs: Long,
)

data class StudySystemsBackup(
    val examAttempts: List<ExamAttemptBackup> = emptyList(),
    val learningPaths: List<LearningPathBackup> = emptyList(),
    val achievementUnlocks: List<AchievementUnlockBackup> = emptyList(),
    val focusBlocks: List<FocusBlockBackup> = emptyList(),
) {
    val isEmpty: Boolean
        get() = examAttempts.isEmpty() && learningPaths.isEmpty() &&
            achievementUnlocks.isEmpty() && focusBlocks.isEmpty()

    fun toJson(): JsonObject = JsonObject(
        linkedMapOf<String, JsonElement>(
            "version" to JsonPrimitive(STUDY_SYSTEMS_BACKUP_VERSION),
            "examAttempts" to JsonArray(examAttempts.map { attempt ->
                JsonObject(
                    linkedMapOf<String, JsonElement>(
                        "sessionId" to JsonPrimitive(attempt.sessionId),
                        "deckIds" to JsonArray(
                            attempt.deckIds.map { JsonPrimitive(it) },
                        ),
                        "total" to JsonPrimitive(attempt.total),
                        "correct" to JsonPrimitive(attempt.correct),
                        "accuracyPercent" to JsonPrimitive(attempt.accuracyPercent),
                        "passed" to JsonPrimitive(attempt.passed),
                        "durationMs" to JsonPrimitive(attempt.durationMs),
                        "finishedAtMs" to JsonPrimitive(attempt.finishedAtMs),
                    ),
                )
            }),
            "learningPaths" to JsonArray(learningPaths.map { path ->
                JsonObject(
                    linkedMapOf<String, JsonElement>(
                        "id" to JsonPrimitive(path.id),
                        "deckId" to JsonPrimitive(path.deckId),
                        "title" to JsonPrimitive(path.title),
                        "nodes" to path.nodes,
                        "updatedAtMs" to JsonPrimitive(path.updatedAtMs),
                    ),
                )
            }),
            "achievementUnlocks" to JsonArray(achievementUnlocks.map { unlock ->
                JsonObject(
                    linkedMapOf<String, JsonElement>(
                        "id" to JsonPrimitive(unlock.id),
                        "unlockedAtMs" to JsonPrimitive(unlock.unlockedAtMs),
                    ),
                )
            }),
            "focusBlocks" to JsonArray(focusBlocks.map { block ->
                JsonObject(
                    linkedMapOf<String, JsonElement>(
                        "id" to JsonPrimitive(block.id),
                        "workMs" to JsonPrimitive(block.workMs),
                        "finishedAtMs" to JsonPrimitive(block.finishedAtMs),
                    ),
                )
            }),
        ),
    )
}

/** Deterministic id for a focus row that predates stable ids (v5). */
fun derivedFocusBlockId(finishedAtMs: Long, workMs: Long, ordinal: Int): String =
    "focus-$finishedAtMs-$workMs-$ordinal"

// ------------------------------------------------------------ productivity

/**
 * Daily goal + journal. Journal entries stay raw web-shaped objects
 * (unknown fields such as `sessionId` preserved); the known fields
 * are normalized by [parseProductivityBackup].
 */
data class ProductivityBackup(
    val dailyGoal: Int = DEFAULT_DAILY_GOAL,
    val journal: List<JsonObject> = emptyList(),
) {
    /** Participant payload shape: `{dailyGoal, journal}`. */
    fun toJson(): JsonObject = JsonObject(
        linkedMapOf<String, JsonElement>(
            "dailyGoal" to JsonPrimitive(dailyGoal),
            "journal" to JsonArray(journal),
        ),
    )
}

// ------------------------------------------------------------ notebooks

/** Normalized web `notes` envelope plus recomputed counts. */
data class NotebooksBackup(
    val notes: JsonObject = JsonObject(
        mapOf(
            "notebooks" to JsonArray(emptyList()),
            "pages" to JsonArray(emptyList()),
        ),
    ),
    val notebookCount: Int = 0,
    val pageCount: Int = 0,
)

// ------------------------------------------------------------ proper exams

/**
 * Proper Exam papers + attempts carried in web AppState v10
 * (`state.exams` / `state.examAttempts`, PR #94/#95). Modelled rows
 * are canonical on Android; backup export overlays them and restore
 * replaces them whole, exactly like the deck library. An absent
 * section (pre-v10 backup) restores empty — whole-library replace
 * semantics, never "keep whatever papers are on this device".
 */
data class ProperExamsBackup(
    val exams: List<Exam> = emptyList(),
    val attempts: List<ExamAttempt> = emptyList(),
) {
    val isEmpty: Boolean get() = exams.isEmpty() && attempts.isEmpty()

    /** Snapshot payload shape: `{exams:[…], examAttempts:[…]}` (web state). */
    fun toJson(): JsonObject = JsonObject(
        linkedMapOf<String, JsonElement>(
            "exams" to JsonArray(exams.map { ExamExport.toJson(it) }),
            "examAttempts" to JsonArray(
                attempts.mapNotNull {
                    parseJsonObjectOrNull(examAttemptToJson(it))
                },
            ),
        ),
    )
}

/** Preserved attempt paper stamps key (web PRESERVED_ATTEMPT_FINGERPRINTS_KEY). */
const val PRESERVED_ATTEMPT_FINGERPRINTS_KEY: String =
    "__knowlyPreservedAttemptPaperFingerprints"

/** Preserved exam-grade questions key (web PRESERVED_QUESTIONS_KEY). */
const val PRESERVED_QUESTIONS_KEY: String = "__knowlyPreservedExamQuestions"

// ------------------------------------------------------------ parsed bundle

/**
 * All three sections as staged for a backup restore, with the
 * tolerant-repair accounting the preview must disclose.
 * [studySystemsPresent] distinguishes a pre-Wave-3/web backup
 * (section absent, history restores empty) from an explicit empty
 * section.
 */
data class ParsedBackupSections(
    val studySystems: StudySystemsBackup = StudySystemsBackup(),
    val studySystemsPresent: Boolean = false,
    val properExams: ProperExamsBackup = ProperExamsBackup(),
    /** False for pre-v10 backups: papers/attempts restore empty. */
    val properExamsPresent: Boolean = false,
    val productivity: ProductivityBackup = ProductivityBackup(),
    val notebooks: NotebooksBackup = NotebooksBackup(),
    val droppedEntries: Int = 0,
    val repairedEntries: Int = 0,
    val sanitizedMedia: Int = 0,
)

// ------------------------------------------------------------ caps

private const val MAX_EXAM_ATTEMPTS = 20_000
private const val MAX_LEARNING_PATHS = 5_000
private const val MAX_UNLOCKS = 10_000
private const val MAX_FOCUS_BLOCKS = 100_000
private const val MAX_JOURNAL_ENTRIES = 20_000
private const val MAX_NOTEBOOKS = 5_000
private const val MAX_NOTEBOOK_PAGES = 100_000
private const val MAX_PATH_NODES = 10_000
private const val MAX_PROPER_EXAMS = 5_000
private const val MAX_PROPER_ATTEMPTS = 20_000

internal class SectionRepairs {
    var dropped = 0
    var repaired = 0
    var sanitizedMedia = 0
}

private fun JsonElement?.objectEntries(
    cap: Int,
    repairs: SectionRepairs,
): List<JsonObject> {
    val array = this as? JsonArray ?: run {
        // Present but not an array: the section is damaged and its
        // entries restore empty — counted, never silently dropped.
        if (this != null && this !is JsonNull) repairs.dropped++
        return emptyList()
    }
    if (array.size > cap) repairs.dropped += array.size - cap
    val objects = array.take(cap).mapNotNull { it as? JsonObject }
    repairs.dropped += minOf(array.size, cap) - objects.size
    return objects
}

private fun Long?.clampedCount(): Int =
    (this ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

private fun Long?.clampedMs(): Long = (this ?: 0L).coerceAtLeast(0L)

// ------------------------------------------------------------ study parsing

fun parseStudySystemsBackup(
    element: JsonElement?,
): Pair<StudySystemsBackup, ParsedBackupSections> {
    val repairs = SectionRepairs()
    val data = parseStudySystems(element, repairs)
    return data to ParsedBackupSections(
        studySystems = data,
        studySystemsPresent = element is JsonObject,
        droppedEntries = repairs.dropped,
        repairedEntries = repairs.repaired,
    )
}

internal fun parseStudySystems(
    element: JsonElement?,
    repairs: SectionRepairs,
): StudySystemsBackup {
    val root = element as? JsonObject ?: return StudySystemsBackup()
    // A newer section version is not guessed at: entries we cannot
    // read restore empty (counted), the rest of the backup proceeds.
    val version = root.longOrNull("version") ?: STUDY_SYSTEMS_BACKUP_VERSION.toLong()
    if (version > STUDY_SYSTEMS_BACKUP_VERSION) {
        repairs.dropped += listOf(
            "examAttempts", "learningPaths", "achievementUnlocks", "focusBlocks",
        ).sumOf { (root[it] as? JsonArray)?.size ?: 0 }
        return StudySystemsBackup()
    }

    val attempts = mutableListOf<ExamAttemptBackup>()
    val seenSessions = HashSet<String>()
    for (entry in root["examAttempts"].objectEntries(MAX_EXAM_ATTEMPTS, repairs)) {
        val sessionId = entry.stringOrNull("sessionId")?.takeIf { it.isNotBlank() }
        if (sessionId == null || !seenSessions.add(sessionId)) {
            repairs.dropped++
            continue
        }
        val total = entry.longOrNull("total").clampedCount()
        val correct = entry.longOrNull("correct").clampedCount().coerceAtMost(total)
        val claimedAccuracy = entry.doubleOrNull("accuracyPercent")
        val accuracy = if (claimedAccuracy != null && claimedAccuracy.isFinite() &&
            claimedAccuracy in 0.0..100.0
        ) {
            claimedAccuracy
        } else {
            if (claimedAccuracy != null) repairs.repaired++
            if (total == 0) 0.0 else correct * 100.0 / total
        }
        attempts += ExamAttemptBackup(
            sessionId = sessionId,
            deckIds = entry.stringList("deckIds").filter { it.isNotBlank() },
            total = total,
            correct = correct,
            accuracyPercent = accuracy,
            passed = entry.boolOrNull("passed") ?: false,
            durationMs = entry.longOrNull("durationMs").clampedMs(),
            finishedAtMs = entry.longOrNull("finishedAtMs").clampedMs(),
        )
    }
    attempts.sortBy { it.finishedAtMs }

    val paths = mutableListOf<LearningPathBackup>()
    val seenPaths = HashSet<String>()
    for (entry in root["learningPaths"].objectEntries(MAX_LEARNING_PATHS, repairs)) {
        val id = entry.stringOrNull("id")?.takeIf { it.isNotBlank() }
        val deckId = entry.stringOrNull("deckId")?.takeIf { it.isNotBlank() }
        if (id == null || deckId == null || !seenPaths.add(id)) {
            repairs.dropped++
            continue
        }
        paths += LearningPathBackup(
            id = id,
            deckId = deckId,
            title = entry.stringOrNull("title") ?: "",
            nodes = normalizePathNodes(entry["nodes"], repairs),
            updatedAtMs = entry.longOrNull("updatedAtMs").clampedMs(),
        )
    }
    paths.sortBy { it.updatedAtMs }

    // Earliest unlock timestamp wins; 0 (unknown) never beats a real one.
    val unlocks = LinkedHashMap<String, Long>()
    for (entry in root["achievementUnlocks"].objectEntries(MAX_UNLOCKS, repairs)) {
        val id = entry.stringOrNull("id")?.takeIf { it.isNotBlank() }
        if (id == null) {
            repairs.dropped++
            continue
        }
        val atMs = entry.longOrNull("unlockedAtMs").clampedMs()
        val existing = unlocks[id]
        unlocks[id] = when {
            existing == null -> atMs
            existing == 0L -> atMs
            atMs == 0L -> existing
            else -> minOf(existing, atMs)
        }
    }

    val focus = mutableListOf<FocusBlockBackup>()
    val seenFocus = HashSet<String>()
    val focusEntries = root["focusBlocks"].objectEntries(MAX_FOCUS_BLOCKS, repairs)
    // Authored ids are reserved up front so a derived id never
    // steals one a later entry authored (stable identity wins).
    val reservedFocus = focusEntries.mapNotNull {
        it.stringOrNull("id")?.takeIf { id -> id.isNotBlank() }
    }.toSet()
    val seenAuthoredFocus = HashSet<String>()
    focusEntries.forEachIndexed { index, entry ->
        val workMs = entry.longOrNull("workMs").clampedMs()
        val finishedAtMs = entry.longOrNull("finishedAtMs").clampedMs()
        if (workMs <= 0L) {
            repairs.dropped++
            return@forEachIndexed
        }
        val authored = entry.stringOrNull("id")?.takeIf { it.isNotBlank() }
        var id = authored
            ?: derivedFocusBlockId(finishedAtMs, workMs, index)
        val keepsAuthored = authored != null && seenAuthoredFocus.add(authored)
        if (keepsAuthored) {
            seenFocus += id
        } else if (id in seenFocus || id in reservedFocus) {
            val base = id
            var suffix = 2
            while ("$base-$suffix" in seenFocus ||
                "$base-$suffix" in reservedFocus
            ) {
                suffix++
            }
            id = "$base-$suffix"
            seenFocus += id
            repairs.repaired++
        } else {
            seenFocus += id
        }
        focus += FocusBlockBackup(id, workMs, finishedAtMs)
    }
    focus.sortWith(compareBy({ it.finishedAtMs }, { it.id }))

    return StudySystemsBackup(
        examAttempts = attempts,
        learningPaths = paths,
        achievementUnlocks = unlocks.entries
            .map { AchievementUnlockBackup(it.key, it.value) }
            .sortedBy { it.id },
        focusBlocks = focus,
    )
}

private fun normalizePathNodes(
    element: JsonElement?,
    repairs: SectionRepairs,
): JsonArray {
    val array = element as? JsonArray ?: return JsonArray(emptyList())
    if (array.size > MAX_PATH_NODES) repairs.dropped += array.size - MAX_PATH_NODES
    val nodes = mutableListOf<JsonElement>()
    val seen = HashSet<String>()
    for (raw in array.take(MAX_PATH_NODES)) {
        val node = raw as? JsonObject
        val id = node?.stringOrNull("id")?.takeIf { it.isNotBlank() }
        if (node == null || id == null || !seen.add(id)) {
            repairs.dropped++
            continue
        }
        // Derived state (state/doneCards/…) is never trusted from a
        // backup; only identity, title and card keys carry over.
        nodes += JsonObject(
            linkedMapOf<String, JsonElement>(
                "id" to JsonPrimitive(id),
                "title" to JsonPrimitive(node.stringOrNull("title") ?: ""),
                "cardKeys" to JsonArray(
                    node.stringList("cardKeys")
                        .filter { it.isNotBlank() }
                        .map { JsonPrimitive(it) },
                ),
            ),
        )
    }
    return JsonArray(nodes)
}

// ------------------------------------------------------------ productivity parsing

private val journalMoods = setOf("great", "good", "okay", "rough")

fun parseProductivityBackup(
    journalElement: JsonElement?,
    dailyGoalElement: JsonElement?,
): Pair<ProductivityBackup, ParsedBackupSections> {
    val repairs = SectionRepairs()
    val data = parseProductivity(journalElement, dailyGoalElement, repairs)
    return data to ParsedBackupSections(
        productivity = data,
        droppedEntries = repairs.dropped,
        repairedEntries = repairs.repaired,
    )
}

internal fun parseProductivity(
    journalElement: JsonElement?,
    dailyGoalElement: JsonElement?,
    repairs: SectionRepairs,
): ProductivityBackup {
    val rawGoal = (dailyGoalElement as? JsonPrimitive)?.content?.toDoubleOrNull()
    val dailyGoal = when {
        rawGoal == null || !rawGoal.isFinite() -> {
            if (dailyGoalElement != null && dailyGoalElement !is JsonNull) {
                repairs.repaired++
            }
            DEFAULT_DAILY_GOAL
        }
        else -> rawGoal.toInt().coerceIn(1, 500).also {
            if (it.toDouble() != rawGoal) repairs.repaired++
        }
    }

    val entries = journalElement.objectEntries(MAX_JOURNAL_ENTRIES, repairs)
    val journal = mutableListOf<JsonObject>()
    val seen = HashSet<String>()
    // Minted ids never steal an id a later entry authored.
    val reserved = entries.mapNotNull {
        it.stringOrNull("id")?.takeIf { id -> id.isNotBlank() }
    }.toSet()
    val seenAuthored = HashSet<String>()
    entries.forEachIndexed { index, entry ->
        val authored = entry.stringOrNull("id")?.takeIf { it.isNotBlank() }
        var id = authored
        if (id == null) {
            // Journal text is user writing: repair identity instead
            // of dropping the entry.
            id = "journal-restored-${index + 1}"
            repairs.repaired++
        }
        if (authored != null && seenAuthored.add(authored)) {
            seen += id
        } else if (id in seen || id in reserved) {
            val base = id
            var suffix = 2
            while ("$base-$suffix" in seen || "$base-$suffix" in reserved) {
                suffix++
            }
            id = "$base-$suffix"
            seen += id
            repairs.repaired++
        } else {
            seen += id
        }
        val mood = entry.stringOrNull("mood")
        val normalizedMood = if (mood in journalMoods) mood else "okay"
        if (mood != null && mood != normalizedMood) repairs.repaired++
        val createdAt = entry.longOrNull("createdAt").clampedMs()
        val updatedAt = entry.longOrNull("updatedAt").clampedMs()
            .let { if (it == 0L) createdAt else it }
        journal += stripPotatoModeFromObject(entry).overlay(
            mapOf(
                "id" to JsonPrimitive(id),
                "createdAt" to JsonPrimitive(createdAt),
                "updatedAt" to JsonPrimitive(updatedAt),
                "title" to JsonPrimitive(entry.stringOrNull("title") ?: ""),
                "body" to JsonPrimitive(entry.stringOrNull("body") ?: ""),
                "mood" to JsonPrimitive(normalizedMood),
                "tags" to JsonArray(
                    entry.stringList("tags").map { JsonPrimitive(it) },
                ),
            ),
        )
    }
    // Web order is newest first.
    journal.sortByDescending { it.longOrNull("createdAt") ?: 0L }
    return ProductivityBackup(dailyGoal = dailyGoal, journal = journal)
}

/** Participant payload (`{dailyGoal, journal}`) -> normalized backup. */
fun productivityFromParticipantPayload(element: JsonElement?): ProductivityBackup {
    val root = element as? JsonObject ?: return ProductivityBackup()
    val repairs = SectionRepairs()
    return parseProductivity(root["journal"], root["dailyGoal"], repairs)
}

// ------------------------------------------------------------ notebooks parsing

/**
 * Media that may travel in a backup. `media:<id>` references and
 * scriptable/unknown schemes are sanitized out: they either dangle
 * on the restoring device or are unsafe to render.
 */
fun isPortableNotebookMedia(src: String): Boolean {
    val lower = src.lowercase()
    return lower.startsWith("data:image/") ||
        lower.startsWith("data:audio/") ||
        lower.startsWith("data:application/pdf") ||
        lower.startsWith("https://")
}

fun parseNotebooksBackup(
    notesElement: JsonElement?,
): Pair<NotebooksBackup, ParsedBackupSections> {
    val repairs = SectionRepairs()
    val data = parseNotebooks(notesElement, repairs)
    return data to ParsedBackupSections(
        notebooks = data,
        droppedEntries = repairs.dropped,
        repairedEntries = repairs.repaired,
        sanitizedMedia = repairs.sanitizedMedia,
    )
}

internal fun parseNotebooks(
    notesElement: JsonElement?,
    repairs: SectionRepairs,
): NotebooksBackup {
    val root = notesElement as? JsonObject
    val rawNotebooks = root?.get("notebooks")
        .objectEntries(MAX_NOTEBOOKS, repairs)
    val rawPages = root?.get("pages")
        .objectEntries(MAX_NOTEBOOK_PAGES, repairs)

    val notebooks = mutableListOf<JsonObject>()
    val notebookIds = HashSet<String>()
    for (entry in rawNotebooks) {
        val id = entry.stringOrNull("id")?.takeIf { it.isNotBlank() }
        if (id == null || !notebookIds.add(id)) {
            repairs.dropped++
            continue
        }
        notebooks += stripPotatoModeFromObject(entry)
    }

    val pages = mutableListOf<JsonObject>()
    val pageIdsByNotebook = mutableMapOf<String, MutableSet<String>>()
    val seenPages = HashSet<String>()
    for (entry in rawPages) {
        val id = entry.stringOrNull("id")?.takeIf { it.isNotBlank() }
        val notebookId = entry.stringOrNull("notebookId")
            ?.takeIf { it.isNotBlank() }
        if (id == null || notebookId == null || notebookId !in notebookIds ||
            !seenPages.add(id)
        ) {
            repairs.dropped++
            continue
        }
        pageIdsByNotebook.getOrPut(notebookId) { HashSet() } += id
        pages += sanitizeNotebookPage(entry, repairs)
    }

    // Repair meta page references to the pages that survived.
    val repairedNotebooks = notebooks.map { meta ->
        val id = meta.stringOrNull("id")!!
        val owned = pageIdsByNotebook[id].orEmpty()
        val ordered = meta.stringList("pageIds")
            .filter { it in owned }
            .distinct()
        val rest = pages
            .filter { it.stringOrNull("notebookId") == id }
            .mapNotNull { it.stringOrNull("id") }
            .filter { it !in ordered.toSet() }
        val pageIds = ordered + rest
        if (pageIds != meta.stringList("pageIds")) repairs.repaired++
        meta.overlay(
            mapOf(
                "pageIds" to JsonArray(pageIds.map { JsonPrimitive(it) }),
                "bookmarkedPageIds" to JsonArray(
                    meta.stringList("bookmarkedPageIds")
                        .filter { it in owned }
                        .distinct()
                        .map { JsonPrimitive(it) },
                ),
            ),
        )
    }

    val notes = buildMap<String, JsonElement> {
        // Preserve unknown notes-envelope fields, replace the two
        // modelled collections with their normalized forms.
        root?.forEach { (key, value) ->
            if (key != "notebooks" && key != "pages") {
                put(key, stripPotatoMode(value))
            }
        }
        put("notebooks", JsonArray(repairedNotebooks))
        put("pages", JsonArray(pages))
    }
    return NotebooksBackup(
        notes = JsonObject(notes),
        notebookCount = repairedNotebooks.size,
        pageCount = pages.size,
    )
}

private fun sanitizeNotebookPage(
    page: JsonObject,
    repairs: SectionRepairs,
): JsonObject {
    var result = stripPotatoModeFromObject(page)
    val background = result.stringOrNull("background")
    if (background != null && !isPortableNotebookMedia(background)) {
        repairs.sanitizedMedia++
        result = result.withoutKeys(setOf("background"))
    }
    val elements = result["elements"] as? JsonArray ?: return result
    val kept = mutableListOf<JsonElement>()
    for (element in elements) {
        val obj = element as? JsonObject
        val src = obj?.stringOrNull("src")
        if (obj != null && src != null && !isPortableNotebookMedia(src)) {
            // Drop the media element whole; keeping a dangling or
            // unsafe src would resurrect as a broken/unsafe render.
            repairs.sanitizedMedia++
            continue
        }
        kept += element
    }
    if (kept.size != elements.size) {
        result = result.overlay(mapOf("elements" to JsonArray(kept)))
    }
    return result
}

// ------------------------------------------------------------ proper exams parsing

/**
 * Tolerant read of `state.exams` / `state.examAttempts`. A paper
 * that no longer validates against the strict exam contract is
 * dropped and counted, never half-restored; duplicate paper/attempt
 * ids keep the first copy. Attempts keep their paper stamp; a stamp
 * only present in the preserved-fingerprints side channel (written
 * by web so pre-stamp clients cannot lose it) is re-applied here.
 * Orphan attempts (paper absent) are kept: they are history, and
 * dropping them would lose sittings a later paper copy could bind.
 */
internal fun parseProperExams(
    state: JsonObject,
    repairs: SectionRepairs,
): ProperExamsBackup {
    val exams = mutableListOf<Exam>()
    val seenExams = HashSet<String>()
    for (entry in state["exams"].objectEntries(MAX_PROPER_EXAMS, repairs)) {
        val id = entry.stringOrNull("id")?.takeIf { it.isNotBlank() }
        if (id == null || id in seenExams) {
            repairs.dropped++
            continue
        }
        val exam = ExamImportParser.parseStored(entry.toJsonText(), id)
        if (exam == null || exam.questions.isEmpty()) {
            // An invalid first copy does not consume the id: a
            // later valid copy of the same paper still restores.
            repairs.dropped++
            continue
        }
        seenExams += id
        exams += exam
    }
    val preservedStamps = HashMap<String, String>()
    for (entry in state[PRESERVED_ATTEMPT_FINGERPRINTS_KEY]
        .objectEntries(MAX_PROPER_ATTEMPTS, repairs)) {
        val attemptId = entry.stringOrNull("attemptId")
            ?.takeIf { it.isNotBlank() } ?: continue
        val stamp = entry.stringOrNull("paperFingerprint")
            ?.takeIf(::isExamPaperFingerprint) ?: continue
        preservedStamps.putIfAbsent(attemptId, stamp)
    }
    val attempts = mutableListOf<ExamAttempt>()
    val seenAttempts = HashSet<String>()
    for (entry in state["examAttempts"]
        .objectEntries(MAX_PROPER_ATTEMPTS, repairs)) {
        val attempt = examAttemptFromJson(entry.toJsonText())
        if (attempt == null || !seenAttempts.add(attempt.id)) {
            repairs.dropped++
            continue
        }
        val stamped = if (attempt.paperFingerprint == null) {
            preservedStamps[attempt.id]?.let {
                repairs.repaired++
                attempt.copy(paperFingerprint = it)
            } ?: attempt
        } else {
            attempt
        }
        attempts += stamped
    }
    attempts.sortBy { it.submittedAt }
    return ProperExamsBackup(exams = exams, attempts = attempts)
}

/** Snapshot payload (`{exams, examAttempts}`) -> normalized backup. */
fun properExamsFromSnapshotPayload(element: JsonElement?): ProperExamsBackup {
    val root = element as? JsonObject ?: return ProperExamsBackup()
    val repairs = SectionRepairs()
    return parseProperExams(root, repairs)
}

// ------------------------------------------------------------ combined parse

/**
 * Parse all three sections from a repaired backup's parts.
 * [state] supplies journal + settings.dailyGoal, [notes] the notes
 * envelope, [studySystemsElement] the additive envelope field.
 */
fun parseBackupSections(
    state: JsonObject,
    notes: JsonObject,
    studySystemsElement: JsonElement?,
): ParsedBackupSections {
    val repairs = SectionRepairs()
    val study = parseStudySystems(studySystemsElement, repairs)
    val settings = state["settings"] as? JsonObject
    val productivity = parseProductivity(
        state["journal"],
        settings?.get("dailyGoal"),
        repairs,
    )
    val notebooks = parseNotebooks(notes, repairs)
    val properExams = parseProperExams(state, repairs)
    return ParsedBackupSections(
        studySystems = study,
        studySystemsPresent = studySystemsElement is JsonObject,
        properExams = properExams,
        properExamsPresent = "exams" in state || "examAttempts" in state,
        productivity = productivity,
        notebooks = notebooks,
        droppedEntries = repairs.dropped,
        repairedEntries = repairs.repaired,
        sanitizedMedia = repairs.sanitizedMedia,
    )
}

/**
 * Union achievement ids into a progress payload object so web and
 * the productivity screen (which read `progress.unlockedAchievements`)
 * agree with the study-systems unlock table after export/restore.
 */
fun progressPayloadWithAchievements(
    payload: JsonObject?,
    achievementIds: Collection<String>,
): JsonObject? {
    if (achievementIds.isEmpty()) return payload
    val existing = payload?.stringList("unlockedAchievements").orEmpty()
    val union = (existing + achievementIds).distinct()
    if (union == existing && payload != null) return payload
    return (payload ?: JsonObject(emptyMap())).overlay(
        mapOf(
            "unlockedAchievements" to JsonArray(
                union.map { JsonPrimitive(it) },
            ),
        ),
    )
}
