package io.github.frxdwashere.knowly.feature.home.importexport

import io.github.frxdwashere.knowly.core.contracts.RepairSummary
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale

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

/** "512 B", "12.4 KB", "3 MB" — one decimal, trailing ".0" dropped. */
fun formatImportByteSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes.toDouble()
    var unit = "B"
    for (next in units) {
        if (value < 1024) break
        value /= 1024
        unit = next
    }
    val formatted = String.format(Locale.US, "%.1f", value)
        .removeSuffix(".0")
    return "$formatted $unit"
}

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

/**
 * Every import issue as one copyable block (web `1f31f7c`
 * ProblemList Copy-all): `ERRORS (n)` / `WARNINGS (n)` headings
 * with `- ` lines, blank line between blocks, empty block omitted.
 * Lines are [formatIssueLine] output, so the clipboard text matches
 * what is on screen. Empty when there are no issues.
 */
fun formatImportIssues(
    errorLines: List<String>,
    warningLines: List<String>,
): String = listOf(
    errorLines.takeIf { it.isNotEmpty() }?.let { lines ->
        "ERRORS (${lines.size})\n" +
            lines.joinToString("\n") { "- $it" }
    },
    warningLines.takeIf { it.isNotEmpty() }?.let { lines ->
        "WARNINGS (${lines.size})\n" +
            lines.joinToString("\n") { "- $it" }
    },
).filterNotNull().joinToString("\n\n")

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
    val examCount: Int = 0,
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
    examCount = preview.examCount,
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
    if (cleaned.isEmpty() || cleaned.equals(".json", ignoreCase = true)) return fallback
    return if (cleaned.endsWith(".json", ignoreCase = true)) cleaned else "$cleaned.json"
}

/** Outcome as shown on screen, including after process-death restore. */
data class OutcomeSummary(
    val success: Boolean,
    val addedDecks: Int,
    val replacedDecks: Int,
    val addedQuestions: Int,
    val problems: List<String>,
    val preservedCards: Int = 0,
    val retainedOrphanCards: Int = 0,
    val hasRecoveryPoint: Boolean = false,
    val stalePreview: Boolean = false,
)

fun ImportOutcome.toSummary(): OutcomeSummary = OutcomeSummary(
    success = success,
    addedDecks = addedDecks,
    replacedDecks = replacedDecks,
    addedQuestions = addedQuestions,
    problems = problems,
    preservedCards = preservedCards,
    retainedOrphanCards = retainedOrphanCards,
    hasRecoveryPoint = recoveryGenerationId != null,
    stalePreview = stalePreview,
)

private const val FIELD_SEP = "\u001F"
private const val PROBLEM_SEP = "\u001E"

/**
 * Encode an outcome for rememberSaveable. Control-character separators
 * keep problem text (which may contain pipes/colons) intact.
 */
fun encodeOutcomeSummary(summary: OutcomeSummary): String = listOf(
    "v2",
    if (summary.success) "1" else "0",
    summary.addedDecks.toString(),
    summary.replacedDecks.toString(),
    summary.addedQuestions.toString(),
    summary.problems.joinToString(PROBLEM_SEP),
    summary.preservedCards.toString(),
    summary.retainedOrphanCards.toString(),
    if (summary.hasRecoveryPoint) "1" else "0",
    if (summary.stalePreview) "1" else "0",
).joinToString(FIELD_SEP)

fun decodeOutcomeSummary(encoded: String?): OutcomeSummary? {
    if (encoded.isNullOrEmpty()) return null
    val parts = encoded.split(FIELD_SEP)
    if (parts.size == 6 && parts[0] == "v1") {
        val added = parts[2].toIntOrNull() ?: return null
        val replaced = parts[3].toIntOrNull() ?: return null
        val questions = parts[4].toIntOrNull() ?: return null
        return OutcomeSummary(
            success = parts[1] == "1",
            addedDecks = added,
            replacedDecks = replaced,
            addedQuestions = questions,
            problems = if (parts[5].isEmpty()) {
                emptyList()
            } else {
                parts[5].split(PROBLEM_SEP)
            },
        )
    }
    if (parts.size != 10 || parts[0] != "v2") return null
    val added = parts[2].toIntOrNull() ?: return null
    val replaced = parts[3].toIntOrNull() ?: return null
    val questions = parts[4].toIntOrNull() ?: return null
    return OutcomeSummary(
        success = parts[1] == "1",
        addedDecks = added,
        replacedDecks = replaced,
        addedQuestions = questions,
        problems = if (parts[5].isEmpty()) emptyList() else parts[5].split(PROBLEM_SEP),
        preservedCards = parts[6].toIntOrNull() ?: return null,
        retainedOrphanCards = parts[7].toIntOrNull() ?: return null,
        hasRecoveryPoint = parts[8] == "1",
        stalePreview = parts[9] == "1",
    )
}

// ---------------------------------------------------------------------------
// Wave 4 H9/H11: confirm gating, acknowledgements, human-readable duplicates
// ---------------------------------------------------------------------------

/** Acknowledgements the user must actively select before confirming. */
data class ImportAcknowledgements(
    val warnings: Boolean = false,
    val repairs: Boolean = false,
    val replacesLibrary: Boolean = false,
)

/** Why Confirm is not currently allowed; empty means it is. */
enum class ConfirmBlocker {
    DEMO_PROFILE,
    BUSY,
    NOT_CONFIRMABLE,
    WARNINGS_NOT_ACKNOWLEDGED,
    REPAIRS_NOT_ACKNOWLEDGED,
    REPLACE_NOT_ACKNOWLEDGED,
}

/**
 * Pure confirm gate (Wave 4 H9/H11). Demo can never confirm, even if a
 * preview was staged before a profile flip; warnings/repairs/replace each
 * need their own acknowledgement when present. The screen renders the
 * blockers; this function is the single source of truth and is unit-tested.
 */
fun confirmBlockers(
    summary: PreviewSummary,
    acknowledgements: ImportAcknowledgements,
    isDemo: Boolean,
    busy: Boolean,
): List<ConfirmBlocker> {
    val blockers = mutableListOf<ConfirmBlocker>()
    if (isDemo) blockers += ConfirmBlocker.DEMO_PROFILE
    if (busy) blockers += ConfirmBlocker.BUSY
    if (!summary.canConfirm) blockers += ConfirmBlocker.NOT_CONFIRMABLE
    if (summary.warningCount > 0 && !acknowledgements.warnings) {
        blockers += ConfirmBlocker.WARNINGS_NOT_ACKNOWLEDGED
    }
    if (summary.totalRepairs > 0 && !acknowledgements.repairs) {
        blockers += ConfirmBlocker.REPAIRS_NOT_ACKNOWLEDGED
    }
    if (summary.replacesLibrary && !acknowledgements.replacesLibrary) {
        blockers += ConfirmBlocker.REPLACE_NOT_ACKNOWLEDGED
    }
    return blockers
}

fun canConfirmImport(
    summary: PreviewSummary,
    acknowledgements: ImportAcknowledgements,
    isDemo: Boolean,
    busy: Boolean,
): Boolean = confirmBlockers(summary, acknowledgements, isDemo, busy).isEmpty()

/**
 * Human-readable duplicate: the existing deck's title when the shell can
 * resolve it, with the raw id kept as a secondary identifier. Returns
 * (titleOrNull, id) so the screen can pick the right string resource.
 */
fun duplicateLabelParts(
    deckId: String,
    existingDeckTitles: Map<String, String>,
): Pair<String?, String> =
    existingDeckTitles[deckId]?.takeIf { it.isNotBlank() } to deckId

/**
 * Export may only proceed to a picker/share sheet after a payload has
 * been prepared and reviewed on screen (Wave 4 H11), and never in demo.
 */
fun canProceedWithExport(
    hasReviewedPayload: Boolean,
    isDemo: Boolean,
    busy: Boolean,
): Boolean = hasReviewedPayload && !isDemo && !busy
