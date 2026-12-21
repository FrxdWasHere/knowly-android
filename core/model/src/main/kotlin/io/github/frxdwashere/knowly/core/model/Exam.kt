package io.github.frxdwashere.knowly.core.model

/**
 * Proper Exams (web PR #94, merged; PR #95 paper-bound attempts).
 *
 * This is a first-class exam content type, deliberately separate from the
 * nine-type deck [Question]/[QuestionType]: extending that enum would break
 * exhaustive `when`s in library/home/reader/print/create, which this slice
 * does not own. [ExamQuestion] therefore carries the full 29-type wire
 * shape (original nine + the twenty exam-grade types) so an exam paper
 * imported from web Prompt Forge sits and grades identically here.
 * Unifying deck questions onto this shape is a follow-up that must land
 * with the library mapping, not silently here.
 */

/** All 29 Knowly question types as they appear on an exam paper. */
enum class ExamQuestionType(
    val wireName: String,
    val label: String,
    /** True when the app can mark it without learner self-marking. */
    val autoGraded: Boolean,
    /** Introduced with Proper Exams rather than the original nine. */
    val examGrade: Boolean,
) {
    FLASHCARD("flashcard", "Flashcard", autoGraded = false, examGrade = false),
    MULTIPLE_CHOICE("multiple-choice", "Multiple Choice", true, false),
    MULTIPLE_SELECT("multiple-select", "Select All That Apply", true, false),
    TRUE_FALSE("true-false", "True / False", true, false),
    FILL_BLANK("fill-blank", "Fill in the Blank", true, false),
    SHORT_ANSWER("short-answer", "Short Answer", true, false),
    ORDERING("ordering", "Ordering", true, false),
    MATCHING("matching", "Matching", true, false),
    WORD_BANK("word-bank", "Word Bank", true, false),
    PASSAGE_SET("passage-set", "Passage Set", true, true),
    CLOZE_PASSAGE("cloze-passage", "Cloze Passage", true, true),
    TABLE_INTERPRETATION("table-interpretation", "Table Interpretation", true, true),
    CHART_READING("chart-reading", "Chart / Graph Reading", true, true),
    MULTI_PART("multi-part", "Multi-Part Structured", true, true),
    COMPUTATION("computation", "Computation", true, true),
    ERROR_SPOTTING("error-spotting", "Error Spotting", true, true),
    SENTENCE_CORRECTION("sentence-correction", "Sentence Correction", true, true),
    ASSERTION_REASON("assertion-reason", "Assertion–Reason", true, true),
    CASE_SET("case-set", "Case / Scenario Set", true, true),
    SOURCE_ANALYSIS("source-analysis", "Source Analysis", true, true),
    DIAGRAM_LABELLING("diagram-labelling", "Diagram Labelling", true, true),
    ODD_ONE_OUT("odd-one-out", "Odd One Out", true, true),
    RANKING("ranking", "Ranking by Criteria", true, true),
    TWO_TIER("two-tier", "Two-Tier Diagnostic", true, true),
    CONFIDENCE_MC("confidence-mc", "Confidence-Weighted MC", true, true),
    GRID_SELECTION("grid-selection", "Grid / Matrix Selection", true, true),
    SHORT_RESPONSE("short-response", "Short Constructed Response", false, true),
    ESSAY("essay", "Essay / Long Answer", false, true),
    PRACTICAL_TASK("practical-task", "Practical / Performance Task", false, true),
    ;

    companion object {
        fun fromWireName(name: String): ExamQuestionType? =
            entries.firstOrNull { it.wireName == name }

        /** The twenty types Proper Exams introduced. */
        val examGradeTypes: List<ExamQuestionType> get() = entries.filter { it.examGrade }
    }
}

data class StimulusTable(val columns: List<String>, val rows: List<List<String>>)

enum class ChartType(val wireName: String) {
    BAR("bar"), LINE("line"), PIE("pie"),
    ;

    companion object {
        fun fromWireName(name: String): ChartType? = entries.firstOrNull { it.wireName == name }
    }
}

data class StimulusChart(
    val chartType: ChartType,
    val labels: List<String>,
    val values: List<Double>,
    val unit: String? = null,
)

data class NumericAnswer(val value: Double, val tolerance: Double? = null, val unit: String? = null)

data class RubricCriterion(val criterion: String, val points: Double)

data class ExamPart(
    val id: String,
    val label: String,
    val question: String,
    val answer: String,
    val options: List<String> = emptyList(),
    val points: Double? = null,
)

data class GridSpec(val rows: List<String>, val columns: List<String>, val correct: List<String>) {
    /** Canonical cell name, exactly as web generates it: `"Row × Column"`. */
    fun cell(row: String, column: String): String = "$row × $column"
}

data class ChecklistStep(val step: String, val points: Double)

data class Tier2(val question: String, val options: List<String>, val answer: String)

/**
 * One exam-paper item. Structured payloads are authoritative for grading;
 * [answer] is the canonical flat string (compound-encoded where the type
 * is structured), kept for the answer key and web round-trip.
 */
data class ExamQuestion(
    val id: String,
    val type: ExamQuestionType,
    val question: String,
    val answer: String = "",
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val options: List<String> = emptyList(),
    val correctOptions: List<String> = emptyList(),
    val explanation: String? = null,
    val incorrectExplanation: String? = null,
    val concept: String? = null,
    val hint: String? = null,
    val tags: List<String> = emptyList(),
    val tutor: TutorNotes? = null,
    val items: List<String> = emptyList(),
    val pairs: List<MatchPair> = emptyList(),
    val blanks: List<String> = emptyList(),
    val wordBank: List<String> = emptyList(),
    val stimulus: String? = null,
    val stimulusTable: StimulusTable? = null,
    val stimulusChart: StimulusChart? = null,
    val numeric: NumericAnswer? = null,
    val rubric: List<RubricCriterion> = emptyList(),
    val parts: List<ExamPart> = emptyList(),
    /** Marks this item is worth on the paper (web default 1). */
    val points: Double = 1.0,
    val assertion: String? = null,
    val reason: String? = null,
    val diagram: String? = null,
    val grid: GridSpec? = null,
    val checklist: List<ChecklistStep> = emptyList(),
    val tier2: Tier2? = null,
) {
    /** Self-marked against a rubric/checklist; never auto-passed. */
    val isSelfMarked: Boolean
        get() = type == ExamQuestionType.SHORT_RESPONSE ||
            type == ExamQuestionType.ESSAY ||
            type == ExamQuestionType.PRACTICAL_TASK ||
            type == ExamQuestionType.FLASHCARD
}

data class ExamSection(
    val id: String,
    val title: String,
    val instructions: String? = null,
    /** Shared passage/source/scenario printed above the section's items. */
    val stimulus: String? = null,
    val questions: List<ExamQuestion> = emptyList(),
)

enum class ExamSourceKind(val wireName: String) {
    DECK("deck"), COURSE("course"), MODULE("module"), FORGE("forge"), MANUAL("manual"),
    ;

    companion object {
        fun fromWireName(name: String): ExamSourceKind? =
            entries.firstOrNull { it.wireName == name }
    }
}

data class ExamSource(val kind: ExamSourceKind, val id: String? = null, val title: String? = null)

data class Exam(
    val id: String,
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    val color: String = EXAM_COLORS.first(),
    val tags: List<String> = emptyList(),
    val instructions: String = "",
    /** Minutes allowed; null = untimed. */
    val timeLimitMinutes: Double? = null,
    /** Percent needed to pass. */
    val passingScore: Double = 60.0,
    /** Doc theme id the paper wears (web EXAM_THEMES); null = classic. */
    val theme: String? = null,
    val sections: List<ExamSection> = emptyList(),
    val source: ExamSource? = null,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    val questions: List<ExamQuestion> get() = sections.flatMap { it.questions }
    val totalPoints: Double get() = questions.sumOf { it.points }
}

data class ExamAttemptItem(
    val questionId: String,
    val given: String,
    /** Marks earned (may be fractional: partial credit / self-mark). */
    val earned: Double,
    val possible: Double,
    val correct: Boolean,
    val selfMarked: Boolean = false,
)

data class ExamAttempt(
    val id: String,
    val examId: String,
    /**
     * Fingerprint of the grading-relevant paper this attempt was marked
     * against (web PR #95). Null only for pre-fingerprint attempts, which
     * keep counting toward best score because nothing can prove which
     * revision they sat.
     */
    val paperFingerprint: String? = null,
    val startedAt: Long,
    val submittedAt: Long,
    val durationMs: Long,
    val items: List<ExamAttemptItem>,
    val score: Double,
    val total: Double,
    val percentage: Double,
    val passed: Boolean,
)

val EXAM_COLORS: List<String> =
    listOf("#c1282e", "#8a4ada", "#1d4e89", "#35735b", "#b45309", "#1b1610")

/** Exam size caps, enforced at creation/import (web MAX_EXAM_*). */
const val MAX_EXAM_QUESTIONS: Int = 2000
const val MAX_EXAM_SECTIONS: Int = 50

/** Fixed assertion–reason verdicts; input and answer must use exactly these. */
val ASSERTION_REASON_VERDICTS: List<String> = listOf(
    "Both true, and the reason correctly explains the assertion",
    "Both true, but the reason does not explain the assertion",
    "Assertion true, reason false",
    "Assertion false, reason true",
    "Both false",
)

/** Whether [attempt] counts toward [exam]'s best score (web PR #95 rule). */
fun examAttemptCountsForPaper(attempt: ExamAttempt, exam: Exam): Boolean =
    attempt.paperFingerprint == null || attempt.paperFingerprint == examPaperFingerprint(exam)

/** Best percentage among attempts that count for this paper revision. */
fun examBestPercentage(exam: Exam, attempts: List<ExamAttempt>): Double? {
    val fingerprint = examPaperFingerprint(exam)
    return attempts
        .filter { it.examId == exam.id }
        .filter { it.paperFingerprint == null || it.paperFingerprint == fingerprint }
        .maxOfOrNull { it.percentage }
}

/**
 * Grading-relevant paper fingerprint, byte-compatible with web
 * `examPaperFingerprint` (PR #95) for a normalised paper: canonical JSON
 * of [passingScore, sections[[stimulus, questionTuples]]] hashed with two
 * cyrb53 seeds (32 hex chars). Cosmetic/study-only fields (title, theme,
 * concept, difficulty, hint, tags, tutor, explanation — except odd-one-out,
 * where explanation is the model justification grading reads) are excluded,
 * so retitling never orphans attempts; changing what was asked, what is
 * correct, or the marks does.
 */
fun examPaperFingerprint(exam: Exam): String {
    val canonical = StringBuilder()
    canonical.append('[')
    canonical.append(jsNumber(exam.passingScore.coerceIn(0.0, 100.0)))
    canonical.append(",[")
    exam.sections.forEachIndexed { si, section ->
        if (si > 0) canonical.append(',')
        canonical.append('[')
        canonical.append(
            section.stimulus?.takeIf { it.isNotEmpty() }?.let(::jsString) ?: "null",
        )
        canonical.append(",[")
        section.questions.forEachIndexed { qi, q ->
            if (qi > 0) canonical.append(',')
            canonical.append(canonicalQuestionTuple(q))
        }
        canonical.append("]]")
    }
    canonical.append("]]")
    val text = canonical.toString()
    return cyrb53Pair(text, 0) + cyrb53Pair(text, 0x9e3779b9.toInt())
}

/** True when [value] has the shape of a fingerprint this build could mint. */
fun isExamPaperFingerprint(value: String?): Boolean =
    value != null && value.length == 32 && value.all { it in '0'..'9' || it in 'a'..'f' }

private fun canonicalQuestionTuple(q: ExamQuestion): String {
    // Field order is web PAPER_QUESTION_FIELDS; absent optional payloads
    // canonicalise to null / empty exactly as the normalised web paper:
    // list payloads the schema keeps only when present stay null when
    // empty here, except options/correctOptions/items/pairs/blanks/
    // wordBank/tags-shaped fields are not in the tuple at all unless
    // listed — see tuple below.
    val fields = mutableListOf<String>()
    fields += jsString(q.id)
    fields += jsString(q.type.wireName)
    fields += jsString(q.question)
    fields += jsString(q.answer)
    fields += jsStringListOrNull(q.options)
    fields += jsStringListOrNull(q.correctOptions)
    fields += jsStringListOrNull(q.items)
    fields += if (q.pairs.isEmpty()) {
        "null"
    } else {
        q.pairs.joinToString(",", "[", "]") {
            "{\"left\":${jsString(it.left)},\"right\":${jsString(it.right)}}"
        }
    }
    fields += jsStringListOrNull(q.blanks)
    fields += jsStringListOrNull(q.wordBank)
    fields += q.stimulus?.let(::jsString) ?: "null"
    fields += q.stimulusTable?.let { table ->
        "{\"columns\":${jsStringList(table.columns)},\"rows\":[" +
            table.rows.joinToString(",") { jsStringList(it) } + "]}"
    } ?: "null"
    fields += q.stimulusChart?.let { chart ->
        // stable(): object keys sorted — chartType, labels, unit, values.
        val unit = chart.unit?.let { "\"unit\":${jsString(it)}," } ?: ""
        "{\"chartType\":${jsString(chart.chartType.wireName)}," +
            "\"labels\":${jsStringList(chart.labels)},$unit" +
            "\"values\":[${chart.values.joinToString(",") { jsNumber(it) }}]}"
    } ?: "null"
    fields += q.numeric?.let { numeric ->
        val tolerance = numeric.tolerance?.let { "\"tolerance\":${jsNumber(it)}," } ?: ""
        val unit = numeric.unit?.let { "\"unit\":${jsString(it)}," } ?: ""
        // sorted keys: tolerance, unit, value
        "{$tolerance$unit\"value\":${jsNumber(numeric.value)}}"
    } ?: "null"
    fields += if (q.rubric.isEmpty()) {
        "null"
    } else {
        q.rubric.joinToString(",", "[", "]") {
            "{\"criterion\":${jsString(it.criterion)},\"points\":${jsNumber(it.points)}}"
        }
    }
    fields += if (q.parts.isEmpty()) {
        "null"
    } else {
        q.parts.joinToString(",", "[", "]") { part ->
            // sorted keys: answer, id, label, options, points, question
            val options = part.options.takeIf { it.isNotEmpty() }
                ?.let { "\"options\":${jsStringList(it)}," } ?: ""
            val points = part.points?.let { "\"points\":${jsNumber(it)}," } ?: ""
            "{\"answer\":${jsString(part.answer)},\"id\":${jsString(part.id)}," +
                "\"label\":${jsString(part.label)},$options$points" +
                "\"question\":${jsString(part.question)}}"
        }
    }
    fields += jsNumber(q.points)
    fields += q.assertion?.let(::jsString) ?: "null"
    fields += q.reason?.let(::jsString) ?: "null"
    fields += q.diagram?.let(::jsString) ?: "null"
    fields += q.grid?.let { grid ->
        "{\"columns\":${jsStringList(grid.columns)}," +
            "\"correct\":${jsStringList(grid.correct)}," +
            "\"rows\":${jsStringList(grid.rows)}}"
    } ?: "null"
    fields += if (q.checklist.isEmpty()) {
        "null"
    } else {
        q.checklist.joinToString(",", "[", "]") {
            "{\"points\":${jsNumber(it.points)},\"step\":${jsString(it.step)}}"
        }
    }
    fields += q.tier2?.let { tier2 ->
        "{\"answer\":${jsString(tier2.answer)}," +
            "\"options\":${jsStringList(tier2.options)}," +
            "\"question\":${jsString(tier2.question)}}"
    } ?: "null"
    if (q.type == ExamQuestionType.ODD_ONE_OUT) {
        fields += q.explanation?.let(::jsString) ?: "null"
    }
    return fields.joinToString(",", "[", "]")
}

private fun jsStringList(values: List<String>): String =
    values.joinToString(",", "[", "]") { jsString(it) }

private fun jsStringListOrNull(values: List<String>): String =
    if (values.isEmpty()) "null" else jsStringList(values)

/** JSON.stringify string escaping (lone surrogates stay \uXXXX, as JS). */
private fun jsString(value: String): String {
    val out = StringBuilder(value.length + 2)
    out.append('"')
    for (ch in value) {
        when (ch) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            '\b' -> out.append("\\b")
            '\u000C' -> out.append("\\f")
            else -> if (ch < ' ') {
                out.append("\\u")
                out.append(ch.code.toString(16).padStart(4, '0'))
            } else {
                out.append(ch)
            }
        }
    }
    out.append('"')
    return out.toString()
}

/** JSON.stringify number formatting for finite values (72.0 -> "72"). */
private fun jsNumber(value: Double): String {
    if (!value.isFinite()) return "null"
    if (value == 0.0) return "0"
    if (value == value.toLong().toDouble() && kotlin.math.abs(value) < 1e21) {
        return value.toLong().toString()
    }
    // Kotlin Double.toString is shortest-round-trip like JS for the
    // magnitudes exam marks/values use; JS switches to exponent form
    // outside [1e-6, 1e21), Kotlin outside [1e-3, 1e7) — normalise the
    // plain-decimal range JS would print without an exponent.
    val raw = value.toString()
    if ('E' !in raw && 'e' !in raw) return raw
    val abs = kotlin.math.abs(value)
    if (abs in 1e-6..<1e21) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }
    // JS exponent form: mantissa, e, signed exponent without leading zeros.
    val parts = raw.lowercase().split("e")
    val exponent = parts[1].toInt()
    val mantissa = parts[0].removeSuffix(".0")
    return mantissa + "e" + (if (exponent >= 0) "+" else "-") + kotlin.math.abs(exponent)
}

/** One cyrb53 hash as 16 hex chars, ported from web exams.ts. */
private fun cyrb53Pair(text: String, seed: Int): String {
    var h1 = 0xdeadbeef.toInt() xor seed
    var h2 = 0x41c6ce57 xor seed
    for (ch in text) {
        val code = ch.code
        h1 = (h1 xor code) * 2654435761L.toInt()
        h2 = (h2 xor code) * 1597334677
    }
    h1 = (h1 xor (h1 ushr 16)) * 2246822507L.toInt() xor
        ((h2 xor (h2 ushr 13)) * 3266489909L.toInt())
    h2 = (h2 xor (h2 ushr 16)) * 2246822507L.toInt() xor
        ((h1 xor (h1 ushr 13)) * 3266489909L.toInt())
    fun hex(v: Int): String = (v.toLong() and 0xffffffffL).toString(16).padStart(8, '0')
    return hex(h2) + hex(h1)
}

/** The 35 doc-theme ids an exam paper may wear (web EXAM_THEMES). */
val EXAM_THEME_IDS: List<String> = listOf(
    "classic", "module", "field-notes", "lab-report", "workbook", "blueprint",
    "manuscript", "newspaper", "comic", "botanical", "terminal", "minimalist",
    "retro", "neon", "watercolor", "leather", "chalkboard", "denim", "marble",
    "vintage-map", "forest-green", "sunset", "ocean", "desert", "arctic",
    "autumn", "cherry-blossom", "concrete", "gold-leaf", "indigo", "coral",
    "sage", "charcoal", "mint", "burnt-sienna",
)
