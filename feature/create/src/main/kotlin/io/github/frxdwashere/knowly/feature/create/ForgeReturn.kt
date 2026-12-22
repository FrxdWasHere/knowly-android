package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.contracts.ImportKind
import io.github.frxdwashere.knowly.core.contracts.LenientImportParser
import io.github.frxdwashere.knowly.core.contracts.StrictImportParser
import io.github.frxdwashere.knowly.core.contracts.StrictImportResult
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The return half of Prompt Forge: whatever the user's LLM gave back
 * (clean JSON, fenced JSON, JSON buried in prose) is extracted,
 * detected, and validated before any import is offered.
 *
 * Two validation regimes, labelled honestly in the UI:
 * - STRICT ([StrictImportParser]): the generator contract the Forge
 *   prompt asks for. Tutor coverage, nulls, unknown fields — all
 *   errors.
 * - LENIENT ([LenientImportParser]): what the repository import
 *   pipeline will actually accept (missing/null whyCorrect repaired
 *   with warnings). Import is offered when lenient passes, with the
 *   strict defects still shown so the user can ask their LLM to fix
 *   them or import as-is with eyes open.
 */

data class ExtractedJson(
    val jsonText: String,
    /** The reply wrapped JSON in a markdown fence. */
    val hadFence: Boolean,
    /** Non-JSON prose surrounded the JSON. */
    val hadProse: Boolean,
)

object ForgeReturnParser {

    /**
     * Pull the JSON payload out of an LLM reply. Preference order:
     * fenced blocks that parse as JSON (largest first), then the
     * first balanced {...} / [...] span in the text. Returns null
     * when nothing JSON-shaped exists.
     */
    fun extract(reply: String): ExtractedJson? {
        val text = reply.removePrefix("\uFEFF").trim()
        if (text.isEmpty()) return null
        val fences = FENCE_REGEX.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val parseableFence = fences
            .filter { parsesAsJson(it) }
            .maxByOrNull { it.length }
        if (parseableFence != null) {
            return ExtractedJson(
                jsonText = parseableFence,
                hadFence = true,
                hadProse = text.replace(FENCE_REGEX, "").isNotBlank(),
            )
        }
        if (parsesAsJson(text)) {
            return ExtractedJson(text, hadFence = false, hadProse = false)
        }
        // Fence content that does not parse may still contain a
        // balanced span; search fences first, then the whole reply.
        for (candidate in fences + text) {
            val span = firstBalancedSpan(candidate) ?: continue
            return ExtractedJson(
                jsonText = span,
                hadFence = fences.isNotEmpty(),
                hadProse = true,
            )
        }
        return null
    }

    private val FENCE_REGEX =
        Regex("```(?:json)?\\s*\\n?(.*?)```", setOf(RegexOption.DOT_MATCHES_ALL))

    private fun parsesAsJson(text: String): Boolean =
        runCatching { Json.parseToJsonElement(text) }.isSuccess

    /**
     * First balanced {...} or [...] span, string/escape aware. The
     * span may still be invalid JSON (trailing commas etc.) — the
     * validator reports that with paths instead of us guessing.
     */
    internal fun firstBalancedSpan(text: String): String? {
        val start = text.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val ch = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{', '[' -> depth++
                '}', ']' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                    if (depth < 0) return null
                }
            }
        }
        // Unbalanced (truncated reply): hand the tail to the
        // validator so the error says "invalid JSON" honestly.
        return text.substring(start)
    }
}

enum class DetectedKind { DECK, QUESTION_PACK, MODULE, COURSE, CHEAT_SHEET, EXAM, BACKUP, UNKNOWN }

data class ForgePreview(
    val detected: DetectedKind,
    val title: String,
    val questionCount: Int = 0,
    val blockCount: Int = 0,
    val lessonCount: Int = 0,
    val moduleCount: Int = 0,
    val sectionCount: Int = 0,
    val pointCount: Int = 0,
    /** Question type wire name -> count, for the preview breakdown. */
    val questionTypes: Map<String, Int> = emptyMap(),
)

data class ForgeAnalysis(
    val extracted: ExtractedJson?,
    val strict: StrictImportResult?,
    val lenient: StrictImportResult?,
    val preview: ForgePreview?,
    /** True when the payload is a whole-library backup, not an
     * artifact: importing replaces the library generation. */
    val isBackup: Boolean,
) {
    val strictReport: ValidationReport? get() = strict?.report
    val lenientReport: ValidationReport? get() = lenient?.report

    /** Import may be offered (repository preview still re-checks). */
    val canImport: Boolean
        get() = isBackup || (lenient?.isValid == true)

    /** The LLM met the full generator contract. */
    val meetsStrictContract: Boolean get() = strict?.isValid == true
}

object ForgeAnalyzer {

    fun analyze(reply: String): ForgeAnalysis {
        val extracted = ForgeReturnParser.extract(reply)
            ?: return ForgeAnalysis(null, null, null, null, isBackup = false)
        val json = extracted.jsonText
        if (looksLikeBackup(json)) {
            return ForgeAnalysis(
                extracted = extracted,
                strict = null,
                lenient = null,
                preview = ForgePreview(
                    detected = DetectedKind.BACKUP,
                    title = "",
                ),
                isBackup = true,
            )
        }
        val strict = StrictImportParser.parse(json)
        val lenient = LenientImportParser.parse(json)
        // Preview from whichever regime produced a DTO (lenient is a
        // superset); when both failed, still name the detected kind.
        val source = if (lenient.isValid) lenient else strict
        return ForgeAnalysis(
            extracted = extracted,
            strict = strict,
            lenient = lenient,
            preview = previewOf(source),
            isBackup = false,
        )
    }

    internal fun looksLikeBackup(json: String): Boolean {
        val root = runCatching { Json.parseToJsonElement(json) }
            .getOrNull() as? JsonObject ?: return false
        val kind = (root["kind"] as? JsonPrimitive)
            ?.takeIf { it.isString }?.content
        if (kind == "knowly-backup") return true
        // Legacy v1: raw AppState with version + decks + settings.
        return root.containsKey("version") &&
            root.containsKey("decks") &&
            root.containsKey("settings") &&
            root.containsKey("progress")
    }

    private fun previewOf(result: StrictImportResult): ForgePreview {
        val detected = when (result.kind) {
            ImportKind.DECK -> DetectedKind.DECK
            ImportKind.QUESTION_PACK -> DetectedKind.QUESTION_PACK
            ImportKind.MODULE -> DetectedKind.MODULE
            ImportKind.COURSE -> DetectedKind.COURSE
            ImportKind.CHEAT_SHEET -> DetectedKind.CHEAT_SHEET
            ImportKind.EXAM -> DetectedKind.EXAM
            // Forge return is a single artifact; selection envelopes
            // belong to the library importer, not the Forge paste box.
            ImportKind.SELECTION -> DetectedKind.UNKNOWN
            null -> DetectedKind.UNKNOWN
        }
        val deck = result.deck
        val module = result.module
        val course = result.course
        val cheatSheet = result.cheatSheet
        val exam = result.exam
        // Exam-grade questions in a pool stage through the DTOs'
        // preserved side channel, not `questions`; the preview must
        // count the whole authored pool the import will land, or a
        // deck/module/course of exam-grade questions previews as
        // empty. (Proper Exam papers carry all 29 types natively.)
        return when {
            deck != null -> ForgePreview(
                detected = detected,
                title = deck.title,
                questionCount = deck.questions.size +
                    deck.preservedExamQuestions.size,
                questionTypes = typeCounts(
                    deck.questions.map { it.type.wireName },
                    deck.preservedExamQuestions,
                ),
            )
            module != null -> ForgePreview(
                detected = detected,
                title = module.title,
                questionCount = module.questions.size +
                    module.preservedExamQuestions.size,
                blockCount = module.blocks.size,
                questionTypes = typeCounts(
                    module.questions.map { it.type.wireName },
                    module.preservedExamQuestions,
                ),
            )
            course != null -> {
                val lessons = course.modules.flatMap { it.lessons }
                val questions = lessons.flatMap { it.questions } +
                    course.modules.mapNotNull { it.quiz }
                        .flatMap { it.questions } +
                    (course.finalExam?.questions ?: emptyList())
                val preserved = lessons.flatMap { it.preservedExamQuestions } +
                    course.modules.mapNotNull { it.quiz }
                        .flatMap { it.preservedExamQuestions } +
                    (course.finalExam?.preservedExamQuestions ?: emptyList())
                ForgePreview(
                    detected = detected,
                    title = course.title,
                    questionCount = questions.size + preserved.size,
                    blockCount = lessons.sumOf { it.blocks.size },
                    lessonCount = lessons.size,
                    moduleCount = course.modules.size,
                    questionTypes = typeCounts(
                        questions.map { it.type.wireName },
                        preserved,
                    ),
                )
            }
            exam != null -> ForgePreview(
                detected = detected,
                title = exam.title,
                questionCount = exam.questions.size,
                questionTypes = exam.questions
                    .groupingBy { it.type.wireName }.eachCount(),
                sectionCount = exam.sections.size,
            )
            cheatSheet != null -> ForgePreview(
                detected = detected,
                title = cheatSheet.title,
                sectionCount = cheatSheet.sections.size,
                pointCount = cheatSheet.sections.sumOf { it.points.size },
            )
            else -> ForgePreview(detected = detected, title = "")
        }
    }

    /**
     * Type breakdown over the whole pool: native wire names plus
     * each preserved question's authored `type`. A preserved entry
     * without a readable type still counts, under "unknown", so the
     * breakdown always sums to the preview question count.
     */
    private fun typeCounts(
        nativeTypes: List<String>,
        preserved: List<JsonObject>,
    ): Map<String, Int> {
        val preservedTypes = preserved.map { entry ->
            (entry["type"] as? JsonPrimitive)
                ?.takeIf { it.isString }?.content
                ?.takeIf { it.isNotBlank() } ?: "unknown"
        }
        return (nativeTypes + preservedTypes)
            .groupingBy { it }.eachCount()
    }
}
