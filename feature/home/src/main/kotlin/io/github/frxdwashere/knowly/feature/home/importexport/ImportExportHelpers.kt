package io.github.frxdwashere.knowly.feature.home.importexport

import io.github.frxdwashere.knowly.core.contracts.RepairSummary
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Pure, JVM-testable helpers for the import/export screen. No Android
 * types here: the screen owns ContentResolver, intents, and strings.
 */

/** Hard cap on an import file. 64 MiB, checked before and while reading. */
const val MAX_IMPORT_BYTES: Long = 64L * 1024L * 1024L

/**
 * Largest backup text we will put in an ACTION_SEND extra. Binder
 * transactions fail around 1 MB total, so stay well under that and tell
 * the user to save to a file instead.
 */
const val MAX_SHARE_TEXT_CHARS: Int = 512_000

/** Duplicate deck ids listed individually before collapsing to "+N more". */
const val MAX_LISTED_DUPLICATES: Int = 20

/** True when a known size already exceeds the import cap. */
fun exceedsImportCap(sizeBytes: Long?): Boolean =
    sizeBytes != null && sizeBytes > MAX_IMPORT_BYTES

fun isTooLargeForTextShare(charCount: Int): Boolean = charCount > MAX_SHARE_TEXT_CHARS

sealed interface ImportReadResult {
    data class Ok(val text: String, val byteCount: Long) : ImportReadResult
    data object TooLarge : ImportReadResult
    data object Empty : ImportReadResult
}

/**
 * Read [input] fully as UTF-8, aborting as soon as more than [maxBytes]
 * bytes arrive (a provider-reported size can lie, so the cap is enforced
 * on the stream itself, not just the metadata).
 */
fun readTextCapped(input: InputStream, maxBytes: Long = MAX_IMPORT_BYTES): ImportReadResult {
    val buffer = ByteArray(64 * 1024)
    val out = ByteArrayOutputStream()
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) return ImportReadResult.TooLarge
        out.write(buffer, 0, read)
    }
    if (total == 0L) return ImportReadResult.Empty
    val text = out.toString(Charsets.UTF_8.name())
    return if (text.isBlank()) ImportReadResult.Empty else ImportReadResult.Ok(text, total)
}

/** One validation error/warning as a single selectable line. */
fun formatIssueLine(code: String, path: String, message: String): String {
    val head = listOf(code.trim(), path.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
    return if (head.isEmpty()) message else "$head — $message"
}

/** Repair categories in display order; labels live in string resources. */
enum class RepairKind {
    DROPPED_DECKS,
    DROPPED_QUESTIONS,
    DROPPED_COURSES,
    DROPPED_MODULES,
    DROPPED_NOTEBOOKS,
    DROPPED_NOTEBOOK_PAGES,
    DROPPED_RESTORE_POINTS,
    DROPPED_OTHER_ENTRIES,
    REPAIRED_ENTRIES,
    STRIPPED_POTATO_MODE,
    SANITIZED_MEDIA,
}

data class RepairLine(val kind: RepairKind, val count: Int)

/** Non-zero repair counts only, in a stable order. Nothing dropped silently. */
fun repairLines(repairs: RepairSummary?): List<RepairLine> {
    if (repairs == null) return emptyList()
    val all = listOf(
        RepairLine(RepairKind.DROPPED_DECKS, repairs.droppedDecks),
        RepairLine(RepairKind.DROPPED_QUESTIONS, repairs.droppedQuestions),
        RepairLine(RepairKind.DROPPED_COURSES, repairs.droppedCourses),
        RepairLine(RepairKind.DROPPED_MODULES, repairs.droppedModules),
        RepairLine(RepairKind.DROPPED_NOTEBOOKS, repairs.droppedNotebooks),
        RepairLine(RepairKind.DROPPED_NOTEBOOK_PAGES, repairs.droppedNotebookPages),
        RepairLine(RepairKind.DROPPED_RESTORE_POINTS, repairs.droppedRestorePoints),
        RepairLine(RepairKind.DROPPED_OTHER_ENTRIES, repairs.droppedOtherEntries),
        RepairLine(RepairKind.REPAIRED_ENTRIES, repairs.repairedEntries),
        RepairLine(RepairKind.STRIPPED_POTATO_MODE, repairs.strippedPotatoMode),
        RepairLine(RepairKind.SANITIZED_MEDIA, repairs.sanitizedMedia),
    )
    return all.filter { it.count > 0 }
}

/** Flat summary of a staged preview, ready for the UI to render. */
data class PreviewSummary(
    val kind: ImportSourceKind,
    val title: String,
    val deckCount: Int,
    val questionCount: Int,
    val duplicateDeckIds: List<String>,
    val replacesLibrary: Boolean,
    val errorCount: Int,
    val warningCount: Int,
    val repairs: List<RepairLine>,
    val canConfirm: Boolean,
) {
    val totalRepairs: Int get() = repairs.sumOf { it.count }
}

fun summarizePreview(preview: ImportPreview): PreviewSummary = PreviewSummary(
    kind = preview.kind,
    title = preview.title,
    deckCount = preview.deckCount,
    questionCount = preview.questionCount,
    duplicateDeckIds = preview.duplicateDeckIds,
    replacesLibrary = preview.replacesLibrary,
    errorCount = preview.report.errors.size,
    warningCount = preview.report.warnings.size,
    repairs = repairLines(preview.repairs),
    canConfirm = preview.canConfirm,
)

/** First [max] ids plus how many were collapsed, for long duplicate lists. */
fun visibleDuplicates(
    ids: List<String>,
    max: Int = MAX_LISTED_DUPLICATES,
): Pair<List<String>, Int> =
    if (ids.size <= max) ids to 0 else ids.take(max) to (ids.size - max)

/**
 * Suggested export file name: never a path, always ending in .json.
 * The payload's own name wins when it is usable.
 */
fun ensureJsonFileName(name: String?, fallback: String = "knowly-backup.json"): String {
    val cleaned = name.orEmpty().trim().replace('/', '-').replace('\\', '-')
    if (cleaned.isEmpty() || cleaned == ".json") return fallback
    return if (cleaned.endsWith(".json", ignoreCase = true)) cleaned else "$cleaned.json"
}

/** Outcome as shown on screen, including after process-death restore. */
data class OutcomeSummary(
    val success: Boolean,
    val addedDecks: Int,
    val replacedDecks: Int,
    val addedQuestions: Int,
    val problems: List<String>,
)

fun ImportOutcome.toSummary(): OutcomeSummary = OutcomeSummary(
    success = success,
    addedDecks = addedDecks,
    replacedDecks = replacedDecks,
    addedQuestions = addedQuestions,
    problems = problems,
)

private const val FIELD_SEP = "\u001F"
private const val PROBLEM_SEP = "\u001E"

/**
 * Encode an outcome for rememberSaveable. Control-character separators
 * keep problem text (which may contain pipes/colons) intact.
 */
fun encodeOutcomeSummary(summary: OutcomeSummary): String = listOf(
    "v1",
    if (summary.success) "1" else "0",
    summary.addedDecks.toString(),
    summary.replacedDecks.toString(),
    summary.addedQuestions.toString(),
    summary.problems.joinToString(PROBLEM_SEP),
).joinToString(FIELD_SEP)

fun decodeOutcomeSummary(encoded: String?): OutcomeSummary? {
    if (encoded.isNullOrEmpty()) return null
    val parts = encoded.split(FIELD_SEP)
    if (parts.size != 6 || parts[0] != "v1") return null
    val added = parts[2].toIntOrNull() ?: return null
    val replaced = parts[3].toIntOrNull() ?: return null
    val questions = parts[4].toIntOrNull() ?: return null
    return OutcomeSummary(
        success = parts[1] == "1",
        addedDecks = added,
        replacedDecks = replaced,
        addedQuestions = questions,
        problems = if (parts[5].isEmpty()) emptyList() else parts[5].split(PROBLEM_SEP),
    )
}
