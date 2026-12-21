package io.github.frxdwashere.knowly.core.contracts

import io.github.frxdwashere.knowly.core.model.ASSERTION_REASON_VERDICTS
import io.github.frxdwashere.knowly.core.model.ChartType
import io.github.frxdwashere.knowly.core.model.ChecklistStep
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.EXAM_COLORS
import io.github.frxdwashere.knowly.core.model.EXAM_THEME_IDS
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamPart
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.ExamSource
import io.github.frxdwashere.knowly.core.model.ExamSourceKind
import io.github.frxdwashere.knowly.core.model.GridSpec
import io.github.frxdwashere.knowly.core.model.MAX_EXAM_QUESTIONS
import io.github.frxdwashere.knowly.core.model.MAX_EXAM_SECTIONS
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.RubricCriterion
import io.github.frxdwashere.knowly.core.model.StimulusChart
import io.github.frxdwashere.knowly.core.model.StimulusTable
import io.github.frxdwashere.knowly.core.model.Tier2
import io.github.frxdwashere.knowly.core.model.TutorNotes
import io.github.frxdwashere.knowly.core.model.WhyWrong
import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Proper Exam import/export (web PR #94 `validateExamJson`, PR #95 caps).
 *
 * Import meets the same trust boundary as deck import, in Android strict
 * form: field allowlists at every level, recursive null hunt, duplicate
 * JSON keys are errors, per-type payload rules from web `schema.ts`
 * (computation needs numeric, grid correct cells must exist in the grid,
 * assertion–reason answer is a fixed verdict, cloze blank count matches,
 * ranking/diagram uniqueness, parts need answers among their options…),
 * caps of [MAX_EXAM_SECTIONS] sections / [MAX_EXAM_QUESTIONS] questions
 * counted before per-question work. All-or-nothing: any error refuses the
 * whole paper rather than silently dropping malformed questions.
 *
 * Web behaviours kept: `{"exam": …}` wrapper unwrapped, flat `questions[]`
 * shorthand becomes one section, a fresh exam id is minted on import (a
 * shared file never overwrites an existing exam or inherits its attempt
 * history), duplicate question ids are regenerated, canonical answers are
 * re-derived from structured fields. Unlike deck strict import, tutor
 * whyCorrect coverage is not required — web exam/forge papers do not
 * carry it.
 */
data class ExamImportResult(val exam: Exam?, val report: ValidationReport) {
    val isValid: Boolean get() = exam != null && report.isValid
}

object ExamImportParser {

    private const val MAX_BYTES = 50L * 1024 * 1024
    private const val MAX_DEPTH = 64
    private const val MAX_NODES = 2_000_000

    private val EXAM_FIELDS = setOf(
        "id", "title", "subject", "description", "color", "tags", "instructions",
        "timeLimitMinutes", "passingScore", "theme", "sections", "questions",
        "source", "favorite", "archived", "createdAt", "updatedAt",
    )
    private val SECTION_FIELDS = setOf("id", "title", "instructions", "stimulus", "questions")
    private val QUESTION_FIELDS = setOf(
        "id", "type", "question", "answer", "options", "correctOptions",
        "explanation", "incorrectExplanation", "difficulty", "concept", "hint",
        "tags", "items", "pairs", "blanks", "wordBank", "tutor", "stimulus",
        "stimulusTable", "stimulusChart", "numeric", "rubric", "parts", "points",
        "assertion", "reason", "diagram", "grid", "checklist", "tier2",
    )

    fun parse(
        text: String,
        nowMs: Long = System.currentTimeMillis(),
        idFactory: (String) -> String = { prefix -> "$prefix-${UUID.randomUUID()}" },
    ): ExamImportResult {
        val bag = ErrorBag()
        if (JsonSupport.utf8LengthUpTo(text, MAX_BYTES) > MAX_BYTES) {
            bag.err(ContractCodes.SIZE_CAP, "$", "File exceeds the 50 MB import cap.")
            return ExamImportResult(null, bag.report())
        }
        for ((path, key) in JsonSupport.duplicateKeys(text)) {
            bag.err(
                ContractCodes.DUPLICATE_KEY, JsonSupport.child(path, key),
                "Duplicate JSON key '$key'; strict import never collapses duplicates last-wins.",
            )
        }
        val root = JsonSupport.parseOrNull(text)
        if (root == null) {
            bag.err(ContractCodes.INVALID_JSON, "$", "File is not valid JSON.")
            return ExamImportResult(null, bag.report())
        }
        val scan = JsonSupport.scanTree(root, MAX_DEPTH, MAX_NODES)
        if (scan.depthExceeded || scan.nodeBudgetExceeded) {
            bag.err(
                if (scan.depthExceeded) ContractCodes.DEPTH_CAP else ContractCodes.NODE_CAP,
                "$", "JSON is too deep or too large to validate.",
            )
            return ExamImportResult(null, bag.report())
        }
        JsonSupport.huntNulls(root, bag)
        return try {
            val exam = validateExam(root, "$", bag, nowMs, idFactory)
            val report = bag.report()
            ExamImportResult(if (report.isValid) exam else null, report)
        } catch (e: Exception) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$", "Exam could not be validated: ${e.message}")
            ExamImportResult(null, bag.report())
        } catch (e: StackOverflowError) {
            bag.err(ContractCodes.DEPTH_CAP, "$", "JSON nesting is too deep.")
            ExamImportResult(null, bag.report())
        }
    }

    /**
     * Re-read a paper this device already stored (payload written by
     * [ExamExport]). Unlike import, identity is preserved: the stored
     * id wins, so attempts keep binding to the same paper. Returns
     * null when the stored payload no longer validates — callers
     * surface that instead of silently dropping the paper.
     */
    fun parseStored(text: String, storedId: String): Exam? =
        parse(text).exam?.copy(id = storedId)

    /**
     * Validate an already-parsed root inside strict-import dispatch,
     * sharing its [bag] (duplicate-key / null hunts already ran there,
     * so they are not repeated). Mints a fresh exam id like [parse].
     */
    internal fun parseRoot(root: JsonObject, path: String, bag: ErrorBag): Exam? =
        validateExam(
            root, path, bag, System.currentTimeMillis(),
        ) { prefix -> "$prefix-${UUID.randomUUID()}" }

    /** True when [root] has the shape of an exam (vs deck/cheat-sheet). */
    fun looksLikeExam(root: JsonObject): Boolean {
        if (root.size == 1 && root["exam"] is JsonObject) return true
        val sections = root["sections"] as? JsonArray
        if (sections != null) {
            // Cheat-sheet sections carry points; exam sections carry questions.
            return sections.any { (it as? JsonObject)?.get("questions") is JsonArray }
        }
        // Flat shorthand needs an exam-only marker, else it is a deck.
        return root["questions"] is JsonArray &&
            ("instructions" in root || "passingScore" in root || "timeLimitMinutes" in root)
    }


    // -------------------------------------------------------------- exam

    private fun validateExam(
        root: JsonElement,
        path: String,
        bag: ErrorBag,
        nowMs: Long,
        idFactory: (String) -> String,
    ): Exam? {
        var obj = root as? JsonObject
        var objPath = path
        if (obj != null && obj.size == 1 && obj["exam"] is JsonObject) {
            bag.warn(ContractCodes.WRAPPER_UNWRAPPED, "$path.exam", "Unwrapped {exam: …} envelope.")
            obj = obj["exam"] as JsonObject
            objPath = "$path.exam"
        }
        if (obj == null) {
            bag.err(ContractCodes.UNKNOWN_IMPORT_KIND, path, "That doesn't look like an exam.")
            return null
        }
        unknownFields(obj, EXAM_FIELDS, objPath, bag)

        // Caps counted before any per-question work (web validateExamJson).
        val rawSections = obj["sections"]
        val sectionArrays: List<Pair<JsonObject?, String>> = when {
            rawSections is JsonArray -> {
                if (rawSections.size > MAX_EXAM_SECTIONS) {
                    bag.err(
                        ContractCodes.MAX_ITEMS, "$objPath.sections",
                        "That exam has too many sections (max $MAX_EXAM_SECTIONS).",
                    )
                    return null
                }
                rawSections.mapIndexed { i, el ->
                    val section = el as? JsonObject
                    if (section == null && el !is JsonNull) {
                        bag.err(
                            ContractCodes.TYPE_MISMATCH, "$objPath.sections[$i]",
                            "Each section must be an object with a questions list.",
                        )
                    }
                    section to "$objPath.sections[$i]"
                }
            }
            rawSections != null -> {
                if (rawSections !is JsonNull) {
                    bag.err(
                        ContractCodes.TYPE_MISMATCH, "$objPath.sections",
                        "'sections' must be an array.",
                    )
                }
                emptyList()
            }
            else -> emptyList()
        }
        var rawQuestionCount = 0
        for ((section, sectionPath) in sectionArrays) {
            val qs = section?.get("questions")
            when {
                qs is JsonArray -> rawQuestionCount += qs.size
                qs != null && qs !is JsonNull -> bag.err(
                    ContractCodes.TYPE_MISMATCH, "$sectionPath.questions",
                    "'questions' must be a list of questions.",
                )
            }
        }
        val flatQuestions = obj["questions"] as? JsonArray
        if (sectionArrays.isEmpty() && flatQuestions != null) {
            rawQuestionCount += flatQuestions.size
        }
        if (rawQuestionCount > MAX_EXAM_QUESTIONS) {
            bag.err(
                ContractCodes.MAX_ITEMS, objPath,
                "That exam has too many questions (max $MAX_EXAM_QUESTIONS).",
            )
            return null
        }

        val seenQuestionIds = mutableSetOf<String>()
        val sections = mutableListOf<ExamSection>()
        if (sectionArrays.isNotEmpty()) {
            sectionArrays.forEachIndexed { index, (section, sectionPath) ->
                if (section == null) return@forEachIndexed
                unknownFields(section, SECTION_FIELDS, sectionPath, bag)
                val questions = validateQuestions(
                    section["questions"] as? JsonArray, "$sectionPath.questions",
                    bag, idFactory, seenQuestionIds,
                )
                sections += ExamSection(
                    id = optString(section, "id", sectionPath, bag, 500)
                        ?.takeIf { it.isNotBlank() } ?: idFactory("exs"),
                    title = optString(section, "title", sectionPath, bag, 500)
                        ?.trim()?.takeIf { it.isNotEmpty() }
                        ?: "Section ${('A' + index)}",
                    instructions = optString(section, "instructions", sectionPath, bag, 20_000)
                        ?.takeIf { it.isNotEmpty() },
                    stimulus = optString(section, "stimulus", sectionPath, bag, 50_000)
                        ?.takeIf { it.isNotEmpty() },
                    questions = questions,
                )
            }
        } else if (flatQuestions != null) {
            val questions = validateQuestions(
                flatQuestions, "$objPath.questions", bag, idFactory, seenQuestionIds,
            )
            if (questions.isNotEmpty()) {
                sections += ExamSection(idFactory("exs"), "Section A", questions = questions)
            }
        }

        if (sections.all { it.questions.isEmpty() }) {
            bag.err(
                ContractCodes.MIN_ITEMS, objPath,
                "That exam has no questions — nothing to import.",
            )
        }

        val passingScore = optNumber(obj, "passingScore", objPath, bag)
        if (passingScore != null && (passingScore < 0 || passingScore > 100)) {
            bag.err(
                ContractCodes.TYPE_MISMATCH, "$objPath.passingScore",
                "'passingScore' must be a percent between 0 and 100.",
            )
        }
        val timeLimit = optNumber(obj, "timeLimitMinutes", objPath, bag)
        if (timeLimit != null && (timeLimit <= 0 || timeLimit > 100_000)) {
            bag.err(
                ContractCodes.TYPE_MISMATCH, "$objPath.timeLimitMinutes",
                "'timeLimitMinutes' must be positive (omit it for untimed).",
            )
        }
        val theme = optString(obj, "theme", objPath, bag, 100)
        if (theme != null && theme !in EXAM_THEME_IDS) {
            bag.err(
                ContractCodes.ENUM_VALUE, "$objPath.theme",
                "Unknown exam theme '$theme'.",
            )
        }
        val color = optString(obj, "color", objPath, bag, 100)
        if (color != null && !isSafeColor(color)) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$objPath.color", "'color' is not a safe colour.")
        }

        return Exam(
            // Fresh id on import: never overwrite or inherit attempts.
            id = idFactory("exam"),
            title = (optString(obj, "title", objPath, bag, 500)?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "Untitled exam"),
            subject = (optString(obj, "subject", objPath, bag, 200)?.trim()
                ?.takeIf { it.isNotEmpty() } ?: "General"),
            description = optString(obj, "description", objPath, bag, 10_000)
                ?.takeIf { it.isNotEmpty() },
            color = color?.takeIf(::isSafeColor) ?: EXAM_COLORS.first(),
            tags = stringList(obj, "tags", objPath, bag, maxItems = 100, maxLen = 200),
            instructions = optString(obj, "instructions", objPath, bag, 20_000) ?: "",
            timeLimitMinutes = timeLimit?.takeIf { it > 0 },
            passingScore = passingScore?.coerceIn(0.0, 100.0) ?: 60.0,
            theme = theme?.takeIf { it in EXAM_THEME_IDS } ?: "classic",
            sections = sections,
            source = validateSource(obj, objPath, bag),
            favorite = optBool(obj, "favorite", objPath, bag) ?: false,
            archived = optBool(obj, "archived", objPath, bag) ?: false,
            createdAt = optLong(obj, "createdAt", objPath, bag) ?: nowMs,
            updatedAt = optLong(obj, "updatedAt", objPath, bag) ?: nowMs,
        )
    }

    private fun validateSource(obj: JsonObject, path: String, bag: ErrorBag): ExamSource? {
        val raw = obj["source"] ?: return null
        val source = raw as? JsonObject
        if (source == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.source", "'source' must be an object.")
            }
            return null
        }
        unknownFields(source, setOf("kind", "id", "title"), "$path.source", bag)
        val kindName = optString(source, "kind", "$path.source", bag, 50)
        val kind = kindName?.let { ExamSourceKind.fromWireName(it) }
        if (kindName != null && kind == null) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.source.kind", "Unknown source kind '$kindName'.")
            return null
        }
        return ExamSource(
            kind = kind ?: ExamSourceKind.MANUAL,
            id = optString(source, "id", "$path.source", bag, 500),
            title = optString(source, "title", "$path.source", bag, 500),
        )
    }

    // ---------------------------------------------------------- questions

    private fun validateQuestions(
        arr: JsonArray?,
        path: String,
        bag: ErrorBag,
        idFactory: (String) -> String,
        seenIds: MutableSet<String>,
    ): List<ExamQuestion> {
        if (arr == null) return emptyList()
        val out = mutableListOf<ExamQuestion>()
        val seenText = mutableSetOf<String>()
        for (i in arr.indices) {
            if (bag.saturated) break
            val qPath = "$path[$i]"
            val obj = arr[i] as? JsonObject
            if (obj == null) {
                if (arr[i] !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, qPath, "Question must be an object.")
                }
                continue
            }
            val question = validateQuestion(obj, qPath, bag, idFactory) ?: continue
            // Duplicate ids regenerated so one answer never fills two items.
            val unique = if (seenIds.add(question.id)) {
                question
            } else {
                val regenerated = question.copy(id = idFactory("q"))
                seenIds += regenerated.id
                regenerated
            }
            if (!seenText.add(JsonSupport.normalizeKey(unique.question))) {
                bag.warn(
                    ContractCodes.DUPLICATE_QUESTION_TEXT, "$qPath.question",
                    "Duplicate question text: “${unique.question.take(60)}…”",
                )
            }
            out += unique
        }
        return out
    }

    private fun validateQuestion(
        obj: JsonObject,
        path: String,
        bag: ErrorBag,
        idFactory: (String) -> String,
    ): ExamQuestion? {
        unknownFields(obj, QUESTION_FIELDS, path, bag)
        val typeName = optString(obj, "type", path, bag, 100)
        if (typeName == null) {
            if ("type" !in obj) {
                bag.err(ContractCodes.REQUIRED_FIELD, "$path.type", "'type' is required.")
            }
            return null
        }
        val type = ExamQuestionType.fromWireName(typeName)
        if (type == null) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.type", "Unknown question type '$typeName'.")
            return null
        }
        val id = optString(obj, "id", path, bag, 500)?.takeIf { it.isNotBlank() }
            ?: idFactory("q")
        val questionText = optString(obj, "question", path, bag, 20_000) ?: ""
        if (questionText.isBlank()) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.question", "'question' must not be blank.")
        }
        val authoredAnswer = obj["answer"]?.asAnswerString()
        if (obj["answer"] != null && authoredAnswer == null && obj["answer"] !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.answer", "'answer' must be a string.")
        }
        val difficultyName = optString(obj, "difficulty", path, bag, 50) ?: "medium"
        val difficulty = Difficulty.fromWireName(difficultyName)
        if (difficulty == null) {
            bag.err(
                ContractCodes.ENUM_VALUE, "$path.difficulty",
                "Difficulty must be easy, medium or hard.",
            )
        }
        val options = stringList(obj, "options", path, bag, maxItems = 50, maxLen = 5_000)
        val correctOptions =
            stringList(obj, "correctOptions", path, bag, maxItems = 50, maxLen = 5_000)
        val items = stringList(obj, "items", path, bag, maxItems = 100, maxLen = 5_000)
        val blanks = stringList(obj, "blanks", path, bag, maxItems = 100, maxLen = 5_000)
        val wordBank = stringList(obj, "wordBank", path, bag, maxItems = 200, maxLen = 5_000)
        val pairs = validatePairs(obj, path, bag)
        val stimulus = optString(obj, "stimulus", path, bag, 50_000)
        val points = optNumber(obj, "points", path, bag)
        if (points != null && (points <= 0 || points > 1000)) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.points", "'points' must be in (0, 1000].")
        }
        val numeric = validateNumeric(obj, path, bag)
        val rubric = validateRubric(obj, path, bag)
        val parts = validateParts(obj, path, bag, id)
        val grid = validateGrid(obj, path, bag)
        val checklist = validateChecklist(obj, path, bag)
        val tier2 = validateTier2(obj, path, bag)
        val stimulusTable = validateStimulusTable(obj, path, bag)
        val stimulusChart = validateStimulusChart(obj, path, bag)

        var answer = authoredAnswer ?: ""
        fun requireOptions() {
            if (options.size < 2) {
                bag.err(ContractCodes.MIN_ITEMS, "$path.options", "${type.wireName} needs at least 2 options.")
            } else if (answer !in options) {
                bag.err(
                    ContractCodes.ANSWER_NOT_IN_OPTIONS, "$path.answer",
                    "The correct answer isn't one of the options listed.",
                )
            }
            checkNormalizedUnique(options, "$path.options", bag, "option")
        }
        fun requireParts(needsStimulus: Boolean) {
            if (parts.size < 2) {
                bag.err(ContractCodes.MIN_ITEMS, "$path.parts", "${type.wireName} needs at least 2 parts.")
            }
            if (needsStimulus && stimulus.isNullOrBlank()) {
                bag.err(
                    ContractCodes.REQUIRED_FIELD, "$path.stimulus",
                    "${type.wireName} needs a stimulus (passage/source/case).",
                )
            }
            parts.forEachIndexed { pi, part ->
                if (part.answer.isBlank()) {
                    bag.err(
                        ContractCodes.REQUIRED_FIELD, "$path.parts[$pi].answer",
                        "Part ${part.label} is missing its correct answer.",
                    )
                } else if (part.options.isNotEmpty() && part.answer !in part.options) {
                    bag.err(
                        ContractCodes.ANSWER_NOT_IN_OPTIONS, "$path.parts[$pi].answer",
                        "Part ${part.label}'s correct answer isn't one of its options.",
                    )
                }
            }
            answer = encodeCompound(parts.map { it.answer })
        }

        when (type) {
            ExamQuestionType.MULTIPLE_CHOICE -> requireOptions()
            ExamQuestionType.MULTIPLE_SELECT -> {
                if (options.size < 2) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.options", "multiple-select needs options.")
                }
                if (correctOptions.isEmpty()) {
                    bag.err(
                        ContractCodes.MIN_ITEMS, "$path.correctOptions",
                        "multiple-select needs at least one correct option.",
                    )
                }
                correctOptions.forEachIndexed { i, correct ->
                    if (correct !in options) {
                        bag.err(
                            ContractCodes.ANSWER_NOT_IN_OPTIONS, "$path.correctOptions[$i]",
                            "Correct option must exactly match one option.",
                        )
                    }
                }
                answer = jsonStringArray(correctOptions)
            }
            ExamQuestionType.TRUE_FALSE -> {
                val lowered = answer.trim().lowercase()
                if (lowered !in setOf("true", "false")) {
                    bag.err(
                        ContractCodes.ENUM_VALUE, "$path.answer",
                        "True/false answer must be \"true\" or \"false\".",
                    )
                } else {
                    answer = lowered
                }
            }
            ExamQuestionType.FILL_BLANK -> {
                if (JsonSupport.placeholderCount(questionText) < 1) {
                    bag.err(
                        ContractCodes.PLACEHOLDER_COUNT_MISMATCH, "$path.question",
                        "fill-blank must include at least one ___ placeholder.",
                    )
                }
            }
            ExamQuestionType.WORD_BANK -> {
                val slots = JsonSupport.placeholderCount(questionText)
                if (blanks.isEmpty() || slots != blanks.size) {
                    bag.err(
                        ContractCodes.PLACEHOLDER_COUNT_MISMATCH, "$path.question",
                        "Question has $slots ___ blank(s) but ${blanks.size} answer word(s).",
                    )
                }
                if (blanks.any { it.isBlank() }) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.blanks", "Word-bank blanks cannot be blank.")
                }
                answer = encodeCompound(blanks)
            }
            ExamQuestionType.ORDERING -> {
                if (items.size < 2) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.items", "ordering needs at least 2 items.")
                }
                checkNormalizedUnique(items, "$path.items", bag, "item")
                answer = encodeCompound(items)
            }
            ExamQuestionType.MATCHING -> {
                if (pairs.size < 2) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.pairs", "matching needs at least 2 pairs.")
                }
                answer = encodePairs(pairs)
            }
            ExamQuestionType.PASSAGE_SET, ExamQuestionType.CASE_SET,
            ExamQuestionType.SOURCE_ANALYSIS,
            -> requireParts(needsStimulus = true)
            ExamQuestionType.MULTI_PART -> requireParts(needsStimulus = false)
            ExamQuestionType.CLOZE_PASSAGE -> {
                val slots = JsonSupport.placeholderCount(stimulus ?: questionText)
                if (blanks.isEmpty() || slots != blanks.size) {
                    bag.err(
                        ContractCodes.PLACEHOLDER_COUNT_MISMATCH, "$path.blanks",
                        "cloze-passage needs one blank answer per ___ " +
                            "($slots blanks, ${blanks.size} answers).",
                    )
                }
                answer = encodeCompound(blanks)
            }
            ExamQuestionType.TABLE_INTERPRETATION -> {
                requireOptions()
                if (stimulusTable == null) {
                    bag.err(
                        ContractCodes.REQUIRED_FIELD, "$path.stimulusTable",
                        "table-interpretation needs a stimulusTable.",
                    )
                }
            }
            ExamQuestionType.CHART_READING -> {
                requireOptions()
                if (stimulusChart == null) {
                    bag.err(
                        ContractCodes.REQUIRED_FIELD, "$path.stimulusChart",
                        "chart-reading needs a stimulusChart.",
                    )
                }
            }
            ExamQuestionType.ERROR_SPOTTING, ExamQuestionType.ODD_ONE_OUT,
            ExamQuestionType.CONFIDENCE_MC,
            -> requireOptions()
            ExamQuestionType.COMPUTATION -> {
                if (numeric == null) {
                    bag.err(
                        ContractCodes.REQUIRED_FIELD, "$path.numeric",
                        "computation questions need numeric {value, tolerance, unit}.",
                    )
                } else {
                    answer = jsNumber(numeric.value)
                }
            }
            ExamQuestionType.ASSERTION_REASON -> {
                val assertion = optString(obj, "assertion", path, bag, 20_000)
                val reason = optString(obj, "reason", path, bag, 20_000)
                if (assertion.isNullOrBlank() || reason.isNullOrBlank()) {
                    bag.err(
                        ContractCodes.REQUIRED_FIELD, path,
                        "assertion-reason needs both assertion and reason.",
                    )
                }
                if (answer !in ASSERTION_REASON_VERDICTS) {
                    bag.err(
                        ContractCodes.ENUM_VALUE, "$path.answer",
                        "assertion-reason answer must be exactly one of: " +
                            ASSERTION_REASON_VERDICTS.joinToString(" / ") + ".",
                    )
                }
            }
            ExamQuestionType.DIAGRAM_LABELLING -> {
                if (pairs.size < 2) {
                    bag.err(
                        ContractCodes.MIN_ITEMS, "$path.pairs",
                        "diagram-labelling needs at least 2 label pairs.",
                    )
                } else {
                    if (pairs.any { it.left.isBlank() || it.right.isBlank() }) {
                        bag.err(
                            ContractCodes.REQUIRED_FIELD, "$path.pairs",
                            "Every diagram label needs both sides filled in.",
                        )
                    }
                    checkNormalizedUnique(pairs.map { it.left }, "$path.pairs", bag, "pair prompt side")
                    checkNormalizedUnique(pairs.map { it.right }, "$path.pairs", bag, "label")
                }
                answer = encodePairs(pairs)
            }
            ExamQuestionType.RANKING -> {
                if (items.size < 3) {
                    bag.err(
                        ContractCodes.MIN_ITEMS, "$path.items",
                        "ranking needs at least 3 items in correct order.",
                    )
                }
                if (items.any { it.isBlank() }) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.items", "Ranking items cannot be blank.")
                }
                checkNormalizedUnique(items, "$path.items", bag, "ranking item")
                answer = encodeCompound(items)
            }
            ExamQuestionType.TWO_TIER -> {
                requireOptions()
                if (tier2 == null || tier2.answer !in tier2.options) {
                    bag.err(
                        ContractCodes.REQUIRED_FIELD, "$path.tier2",
                        "two-tier needs tier2 with its answer among its options.",
                    )
                }
            }
            ExamQuestionType.GRID_SELECTION -> {
                if (grid == null || grid.rows.isEmpty() ||
                    grid.columns.isEmpty() || grid.correct.isEmpty()
                ) {
                    bag.err(
                        ContractCodes.REQUIRED_FIELD, "$path.grid",
                        "grid-selection needs grid rows, columns and correct cells.",
                    )
                } else {
                    if ((grid.rows + grid.columns).any { it.isBlank() }) {
                        bag.err(
                            ContractCodes.REQUIRED_FIELD, "$path.grid",
                            "Grid rows and columns must be non-blank.",
                        )
                    }
                    checkNormalizedUnique(grid.rows, "$path.grid.rows", bag, "grid row")
                    checkNormalizedUnique(grid.columns, "$path.grid.columns", bag, "grid column")
                    if (grid.correct.toSet().size != grid.correct.size) {
                        bag.err(
                            ContractCodes.DUPLICATE_NORMALIZED, "$path.grid.correct",
                            "Grid correct cells must not contain duplicates.",
                        )
                    }
                    val cells = grid.rows.flatMap { row ->
                        grid.columns.map { col -> grid.cell(row, col) }
                    }.toSet()
                    val outside = grid.correct.filter { it !in cells }
                    if (outside.isNotEmpty()) {
                        bag.err(
                            ContractCodes.ANSWER_NOT_IN_OPTIONS, "$path.grid.correct",
                            "Grid correct cell(s) ${outside.joinToString { "\"$it\"" }} " +
                                "aren't in the grid — use \"Row × Column\".",
                        )
                    }
                    answer = jsonStringArray(grid.correct)
                }
            }
            ExamQuestionType.SHORT_RESPONSE, ExamQuestionType.ESSAY -> {
                if (rubric.isEmpty()) {
                    bag.warn(
                        ContractCodes.REQUIRED_FIELD, "$path.rubric",
                        "${type.wireName} should carry a rubric for self-marking.",
                    )
                }
            }
            ExamQuestionType.PRACTICAL_TASK -> {
                if (checklist.isEmpty()) {
                    bag.err(
                        ContractCodes.REQUIRED_FIELD, "$path.checklist",
                        "practical-task needs a checklist of observable steps.",
                    )
                }
            }
            ExamQuestionType.SHORT_ANSWER, ExamQuestionType.FLASHCARD,
            ExamQuestionType.SENTENCE_CORRECTION,
            -> Unit
        }

        val answerOptional = type in setOf(
            ExamQuestionType.MULTIPLE_SELECT, ExamQuestionType.ORDERING,
            ExamQuestionType.MATCHING, ExamQuestionType.WORD_BANK,
            ExamQuestionType.PASSAGE_SET, ExamQuestionType.CASE_SET,
            ExamQuestionType.SOURCE_ANALYSIS, ExamQuestionType.MULTI_PART,
            ExamQuestionType.CLOZE_PASSAGE, ExamQuestionType.DIAGRAM_LABELLING,
            ExamQuestionType.RANKING, ExamQuestionType.GRID_SELECTION,
            ExamQuestionType.PRACTICAL_TASK,
        )
        if (answer.isBlank() && !answerOptional) {
            bag.err(
                ContractCodes.REQUIRED_FIELD, "$path.answer",
                "This ${type.wireName} question is missing its correct answer.",
            )
        }
        if (!authoredAnswer.isNullOrBlank() && authoredAnswer != answer && answerOptional) {
            bag.warn(
                ContractCodes.ANSWER_CONFLICT, "$path.answer",
                "Authored answer differed from the structured fields; " +
                    "the structured fields are authoritative and were kept.",
            )
        }

        return ExamQuestion(
            id = id,
            type = type,
            question = questionText,
            answer = answer,
            difficulty = difficulty ?: Difficulty.MEDIUM,
            options = if (type == ExamQuestionType.TRUE_FALSE && options.isEmpty()) {
                listOf("true", "false")
            } else {
                options
            },
            correctOptions = correctOptions,
            explanation = optString(obj, "explanation", path, bag, 20_000),
            incorrectExplanation = optString(obj, "incorrectExplanation", path, bag, 20_000),
            concept = optString(obj, "concept", path, bag, 20_000),
            hint = optString(obj, "hint", path, bag, 20_000),
            tags = stringList(obj, "tags", path, bag, maxItems = 100, maxLen = 200),
            tutor = validateTutor(obj, path, bag),
            items = items,
            pairs = pairs,
            blanks = blanks,
            wordBank = wordBank,
            stimulus = stimulus,
            stimulusTable = stimulusTable,
            stimulusChart = stimulusChart,
            numeric = numeric,
            rubric = rubric,
            parts = parts,
            points = points?.takeIf { it > 0 } ?: 1.0,
            assertion = optString(obj, "assertion", path, bag, 20_000),
            reason = optString(obj, "reason", path, bag, 20_000),
            diagram = optString(obj, "diagram", path, bag, 20_000),
            grid = grid,
            checklist = checklist,
            tier2 = tier2,
        )
    }

    // ------------------------------------------------------------ payloads

    private fun validatePairs(obj: JsonObject, path: String, bag: ErrorBag): List<MatchPair> {
        val raw = obj["pairs"] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.pairs", "'pairs' must be an array.")
            }
            return emptyList()
        }
        if (arr.size > 100) {
            bag.err(ContractCodes.MAX_ITEMS, "$path.pairs", "'pairs' cap is 100.")
        }
        return arr.take(100).mapIndexedNotNull { i, el ->
            val pair = el as? JsonObject
            if (pair == null) {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$path.pairs[$i]", "Pair must be an object.")
                }
                return@mapIndexedNotNull null
            }
            unknownFields(pair, setOf("left", "right"), "$path.pairs[$i]", bag)
            val left = optString(pair, "left", "$path.pairs[$i]", bag, 5_000)
            val right = optString(pair, "right", "$path.pairs[$i]", bag, 5_000)
            if (left == null || right == null) {
                bag.err(
                    ContractCodes.REQUIRED_FIELD, "$path.pairs[$i]",
                    "Pair needs both 'left' and 'right'.",
                )
                null
            } else {
                MatchPair(left, right)
            }
        }
    }

    private fun validateNumeric(obj: JsonObject, path: String, bag: ErrorBag): NumericAnswer? {
        val raw = obj["numeric"] ?: return null
        val numeric = raw as? JsonObject
        if (numeric == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.numeric", "'numeric' must be an object.")
            }
            return null
        }
        unknownFields(numeric, setOf("value", "tolerance", "unit"), "$path.numeric", bag)
        val value = optNumber(numeric, "value", "$path.numeric", bag)
        if (value == null) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.numeric.value", "'value' is required.")
            return null
        }
        val tolerance = optNumber(numeric, "tolerance", "$path.numeric", bag)
        if (tolerance != null && tolerance < 0) {
            bag.err(
                ContractCodes.TYPE_MISMATCH, "$path.numeric.tolerance",
                "'tolerance' must not be negative.",
            )
        }
        return NumericAnswer(
            value = value,
            tolerance = tolerance?.takeIf { it >= 0 },
            unit = optString(numeric, "unit", "$path.numeric", bag, 100),
        )
    }

    private fun validateRubric(
        obj: JsonObject, path: String, bag: ErrorBag,
    ): List<RubricCriterion> {
        val raw = obj["rubric"] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.rubric", "'rubric' must be an array.")
            }
            return emptyList()
        }
        if (arr.size > 50) bag.err(ContractCodes.MAX_ITEMS, "$path.rubric", "'rubric' cap is 50.")
        return arr.take(50).mapIndexedNotNull { i, el ->
            val entry = el as? JsonObject ?: run {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$path.rubric[$i]", "Rubric entry must be an object.")
                }
                return@mapIndexedNotNull null
            }
            unknownFields(entry, setOf("criterion", "points"), "$path.rubric[$i]", bag)
            val criterion = optString(entry, "criterion", "$path.rubric[$i]", bag, 2_000)
            val points = optNumber(entry, "points", "$path.rubric[$i]", bag)
            if (criterion.isNullOrBlank() || points == null || points <= 0 || points > 1000) {
                bag.err(
                    ContractCodes.REQUIRED_FIELD, "$path.rubric[$i]",
                    "Rubric entry needs a criterion and points in (0, 1000].",
                )
                null
            } else {
                RubricCriterion(criterion, points)
            }
        }
    }

    private fun validateChecklist(
        obj: JsonObject, path: String, bag: ErrorBag,
    ): List<ChecklistStep> {
        val raw = obj["checklist"] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.checklist", "'checklist' must be an array.")
            }
            return emptyList()
        }
        if (arr.size > 100) {
            bag.err(ContractCodes.MAX_ITEMS, "$path.checklist", "'checklist' cap is 100.")
        }
        return arr.take(100).mapIndexedNotNull { i, el ->
            val entry = el as? JsonObject ?: run {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$path.checklist[$i]", "Checklist entry must be an object.")
                }
                return@mapIndexedNotNull null
            }
            unknownFields(entry, setOf("step", "points"), "$path.checklist[$i]", bag)
            val step = optString(entry, "step", "$path.checklist[$i]", bag, 2_000)
            val points = optNumber(entry, "points", "$path.checklist[$i]", bag)
            if (step.isNullOrBlank() || points == null || points <= 0 || points > 1000) {
                bag.err(
                    ContractCodes.REQUIRED_FIELD, "$path.checklist[$i]",
                    "Checklist entry needs a step and points in (0, 1000].",
                )
                null
            } else {
                ChecklistStep(step, points)
            }
        }
    }

    private fun validateParts(
        obj: JsonObject, path: String, bag: ErrorBag, questionId: String,
    ): List<ExamPart> {
        val raw = obj["parts"] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.parts", "'parts' must be an array.")
            }
            return emptyList()
        }
        if (arr.size > 50) bag.err(ContractCodes.MAX_ITEMS, "$path.parts", "'parts' cap is 50.")
        return arr.take(50).mapIndexedNotNull { i, el ->
            val part = el as? JsonObject ?: run {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$path.parts[$i]", "Part must be an object.")
                }
                return@mapIndexedNotNull null
            }
            unknownFields(
                part, setOf("id", "label", "question", "answer", "options", "points"),
                "$path.parts[$i]", bag,
            )
            val points = optNumber(part, "points", "$path.parts[$i]", bag)
            if (points != null && (points <= 0 || points > 1000)) {
                bag.err(
                    ContractCodes.TYPE_MISMATCH, "$path.parts[$i].points",
                    "'points' must be in (0, 1000].",
                )
            }
            ExamPart(
                id = optString(part, "id", "$path.parts[$i]", bag, 200)
                    ?.takeIf { it.isNotBlank() } ?: "$questionId-part-${i + 1}",
                label = optString(part, "label", "$path.parts[$i]", bag, 50)
                    ?.takeIf { it.isNotBlank() } ?: "${'a' + i}",
                question = optString(part, "question", "$path.parts[$i]", bag, 20_000) ?: "",
                answer = part["answer"]?.asAnswerString() ?: "",
                options = stringList(part, "options", "$path.parts[$i]", bag, 50, 5_000),
                points = points?.takeIf { it > 0 },
            )
        }
    }

    private fun validateGrid(obj: JsonObject, path: String, bag: ErrorBag): GridSpec? {
        val raw = obj["grid"] ?: return null
        val grid = raw as? JsonObject
        if (grid == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.grid", "'grid' must be an object.")
            }
            return null
        }
        unknownFields(grid, setOf("rows", "columns", "correct"), "$path.grid", bag)
        return GridSpec(
            rows = stringList(grid, "rows", "$path.grid", bag, maxItems = 50, maxLen = 500),
            columns = stringList(grid, "columns", "$path.grid", bag, maxItems = 50, maxLen = 500),
            correct = stringList(grid, "correct", "$path.grid", bag, maxItems = 2500, maxLen = 1000),
        )
    }

    private fun validateTier2(obj: JsonObject, path: String, bag: ErrorBag): Tier2? {
        val raw = obj["tier2"] ?: return null
        val tier2 = raw as? JsonObject
        if (tier2 == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.tier2", "'tier2' must be an object.")
            }
            return null
        }
        unknownFields(tier2, setOf("question", "options", "answer"), "$path.tier2", bag)
        val options = stringList(tier2, "options", "$path.tier2", bag, maxItems = 50, maxLen = 5_000)
        if (options.size < 2) {
            bag.err(ContractCodes.MIN_ITEMS, "$path.tier2.options", "tier2 needs at least 2 options.")
        }
        return Tier2(
            question = optString(tier2, "question", "$path.tier2", bag, 20_000) ?: "",
            options = options,
            answer = tier2["answer"]?.asAnswerString() ?: "",
        )
    }

    private fun validateStimulusTable(
        obj: JsonObject, path: String, bag: ErrorBag,
    ): StimulusTable? {
        val raw = obj["stimulusTable"] ?: return null
        val table = raw as? JsonObject
        if (table == null) {
            if (raw !is JsonNull) {
                bag.err(
                    ContractCodes.TYPE_MISMATCH, "$path.stimulusTable",
                    "'stimulusTable' must be an object {columns, rows}.",
                )
            }
            return null
        }
        unknownFields(table, setOf("columns", "rows"), "$path.stimulusTable", bag)
        val columns = stringList(table, "columns", "$path.stimulusTable", bag, 20, 500)
        val rawRows = table["rows"] as? JsonArray
        if (table["rows"] != null && rawRows == null && table["rows"] !is JsonNull) {
            bag.err(
                ContractCodes.TYPE_MISMATCH, "$path.stimulusTable.rows",
                "'rows' must be an array of string arrays.",
            )
        }
        if ((rawRows?.size ?: 0) > 100) {
            bag.err(ContractCodes.MAX_ITEMS, "$path.stimulusTable.rows", "'rows' cap is 100.")
        }
        val rows = (rawRows ?: JsonArray(emptyList())).take(100).mapIndexed { i, el ->
            val row = el as? JsonArray
            if (row == null) {
                if (el !is JsonNull) {
                    bag.err(
                        ContractCodes.TYPE_MISMATCH, "$path.stimulusTable.rows[$i]",
                        "Table row must be an array of strings.",
                    )
                }
                emptyList()
            } else {
                if (row.size > 20) {
                    bag.err(
                        ContractCodes.MAX_ITEMS, "$path.stimulusTable.rows[$i]",
                        "Table row cap is 20 cells.",
                    )
                }
                row.take(20).mapIndexed { j, cell ->
                    cell.asStringOrNull() ?: run {
                        if (cell !is JsonNull) {
                            bag.err(
                                ContractCodes.TYPE_MISMATCH,
                                "$path.stimulusTable.rows[$i][$j]",
                                "Table cell must be a string.",
                            )
                        }
                        ""
                    }
                }
            }
        }
        return StimulusTable(columns, rows)
    }

    private fun validateStimulusChart(
        obj: JsonObject, path: String, bag: ErrorBag,
    ): StimulusChart? {
        val raw = obj["stimulusChart"] ?: return null
        val chart = raw as? JsonObject
        if (chart == null) {
            if (raw !is JsonNull) {
                bag.err(
                    ContractCodes.TYPE_MISMATCH, "$path.stimulusChart",
                    "'stimulusChart' must be an object {chartType, labels, values}.",
                )
            }
            return null
        }
        unknownFields(
            chart, setOf("chartType", "labels", "values", "unit"),
            "$path.stimulusChart", bag,
        )
        val chartTypeName = optString(chart, "chartType", "$path.stimulusChart", bag, 50)
        val chartType = chartTypeName?.let { ChartType.fromWireName(it) }
        if (chartType == null) {
            bag.err(
                ContractCodes.ENUM_VALUE, "$path.stimulusChart.chartType",
                "chartType must be bar, line or pie.",
            )
        }
        val labels = stringList(chart, "labels", "$path.stimulusChart", bag, 50, 500)
        val rawValues = chart["values"] as? JsonArray
        if (chart["values"] != null && rawValues == null && chart["values"] !is JsonNull) {
            bag.err(
                ContractCodes.TYPE_MISMATCH, "$path.stimulusChart.values",
                "'values' must be an array of numbers.",
            )
        }
        if ((rawValues?.size ?: 0) > 50) {
            bag.err(ContractCodes.MAX_ITEMS, "$path.stimulusChart.values", "'values' cap is 50.")
        }
        val values = (rawValues ?: JsonArray(emptyList())).take(50).mapIndexed { i, el ->
            val value = el.asStrictDoubleOrNull()
            if (value == null || !value.isFinite()) {
                if (el !is JsonNull) {
                    bag.err(
                        ContractCodes.TYPE_MISMATCH, "$path.stimulusChart.values[$i]",
                        "Chart value must be a finite number.",
                    )
                }
                0.0
            } else {
                value
            }
        }
        if (labels.size != values.size) {
            bag.err(
                ContractCodes.TYPE_MISMATCH, "$path.stimulusChart",
                "Chart labels (${labels.size}) and values (${values.size}) must align.",
            )
        }
        return StimulusChart(
            chartType = chartType ?: ChartType.BAR,
            labels = labels,
            values = values,
            unit = optString(chart, "unit", "$path.stimulusChart", bag, 100),
        )
    }

    private fun validateTutor(obj: JsonObject, path: String, bag: ErrorBag): TutorNotes? {
        val raw = obj["tutor"] ?: return null
        val tutor = raw as? JsonObject
        if (tutor == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.tutor", "'tutor' must be an object.")
            }
            return null
        }
        unknownFields(
            tutor, setOf("simple", "whyCorrect", "mnemonic", "example", "whyWrong"),
            "$path.tutor", bag,
        )
        val rawWhyWrong = tutor["whyWrong"] as? JsonArray
        if (tutor["whyWrong"] != null && rawWhyWrong == null && tutor["whyWrong"] !is JsonNull) {
            bag.err(
                ContractCodes.TYPE_MISMATCH, "$path.tutor.whyWrong",
                "'whyWrong' must be an array of {option, why}.",
            )
        }
        val whyWrong = (rawWhyWrong ?: JsonArray(emptyList())).take(50).mapIndexedNotNull { i, el ->
            val entry = el as? JsonObject ?: return@mapIndexedNotNull null
            unknownFields(entry, setOf("option", "why"), "$path.tutor.whyWrong[$i]", bag)
            val option = optString(entry, "option", "$path.tutor.whyWrong[$i]", bag, 5_000)
            val why = optString(entry, "why", "$path.tutor.whyWrong[$i]", bag, 20_000)
            if (option.isNullOrBlank() || why.isNullOrBlank()) null else WhyWrong(option, why)
        }
        return TutorNotes(
            simple = optString(tutor, "simple", "$path.tutor", bag, 20_000),
            whyCorrect = optString(tutor, "whyCorrect", "$path.tutor", bag, 20_000),
            mnemonic = optString(tutor, "mnemonic", "$path.tutor", bag, 20_000),
            example = optString(tutor, "example", "$path.tutor", bag, 20_000),
            whyWrong = whyWrong,
        )
    }

    // -------------------------------------------------------------- helpers

    private fun isSafeColor(value: String): Boolean =
        Regex("^#[0-9a-fA-F]{3}([0-9a-fA-F]{3}([0-9a-fA-F]{2})?)?$").matches(value.trim())

    private fun unknownFields(obj: JsonObject, allowed: Set<String>, path: String, bag: ErrorBag) {
        var reported = 0
        for (key in obj.keys) {
            if (key !in allowed) {
                bag.err(
                    ContractCodes.UNKNOWN_FIELD, JsonSupport.child(path, key),
                    "Unknown field '${key.take(64)}'.",
                )
                if (++reported >= 50 || bag.saturated) break
            }
        }
    }

    private fun optString(
        obj: JsonObject, key: String, path: String, bag: ErrorBag, maxLen: Int,
    ): String? {
        val raw = obj[key] ?: return null
        val value = raw.asStringOrNull()
        if (value == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key", "'$key' must be a string.")
            }
            return null
        }
        if (value.length > maxLen) {
            bag.err(ContractCodes.SIZE_CAP, "$path.$key", "'$key' exceeds $maxLen characters.")
        }
        return value
    }

    private fun optNumber(obj: JsonObject, key: String, path: String, bag: ErrorBag): Double? {
        val raw = obj[key] ?: return null
        val value = raw.asStrictDoubleOrNull()
        if (value == null || !value.isFinite()) {
            if (raw !is JsonNull) {
                bag.err(
                    ContractCodes.TYPE_MISMATCH, "$path.$key",
                    "'$key' must be a finite number.",
                )
            }
            return null
        }
        return value
    }

    private fun optLong(obj: JsonObject, key: String, path: String, bag: ErrorBag): Long? {
        val value = optNumber(obj, key, path, bag) ?: return null
        return value.toLong()
    }

    private fun optBool(obj: JsonObject, key: String, path: String, bag: ErrorBag): Boolean? {
        val raw = obj[key] ?: return null
        val value = obj.boolOrNull(key)
        if (value == null && raw !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key", "'$key' must be a boolean.")
        }
        return value
    }

    private fun stringList(
        obj: JsonObject, key: String, path: String, bag: ErrorBag,
        maxItems: Int, maxLen: Int,
    ): List<String> {
        val raw = obj[key] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(
                    ContractCodes.TYPE_MISMATCH, "$path.$key",
                    "'$key' must be an array of strings.",
                )
            }
            return emptyList()
        }
        if (arr.size > maxItems) {
            bag.err(
                ContractCodes.MAX_ITEMS, "$path.$key",
                "'$key' has ${arr.size} entries; cap is $maxItems.",
            )
        }
        val out = ArrayList<String>(minOf(arr.size, maxItems))
        for (i in 0 until minOf(arr.size, maxItems)) {
            val el = arr[i]
            val s = el.asStringOrNull()
            if (s == null) {
                if (el !is JsonNull) {
                    bag.err(
                        ContractCodes.TYPE_MISMATCH, "$path.$key[$i]",
                        "Entry must be a string.",
                    )
                }
            } else {
                if (s.length > maxLen) {
                    bag.err(
                        ContractCodes.SIZE_CAP, "$path.$key[$i]",
                        "Entry exceeds $maxLen characters.",
                    )
                }
                out += s
            }
        }
        return out
    }

    private fun checkNormalizedUnique(
        values: List<String>, path: String, bag: ErrorBag, what: String,
    ) {
        val seen = mutableSetOf<String>()
        values.forEachIndexed { i, v ->
            if (v.isNotBlank() && !seen.add(JsonSupport.normalizeKey(v))) {
                bag.err(
                    ContractCodes.DUPLICATE_NORMALIZED, "$path[$i]",
                    "Duplicate $what '${v.trim()}'.",
                )
            }
        }
    }

    // Compound codec (contracts cannot depend on domain; keep in sync
    // with ExamGrading.encodeCompoundAnswer).
    private fun escapePart(part: String): String =
        part.replace("\\", "\\\\").replace("|", "\\|").replace(" => ", " =\\> ")

    private fun encodeCompound(parts: List<String>): String =
        parts.joinToString(" | ") { escapePart(it) }

    private fun encodePairs(pairs: List<MatchPair>): String =
        pairs.joinToString(" | ") { "${escapePart(it.left)} => ${escapePart(it.right)}" }

    private fun jsonStringArray(values: List<String>): String =
        JsonArray(values.map { JsonPrimitive(it) }).toString()

    private fun jsNumber(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
}

/**
 * Exam export: the exact web wire shape, so a paper exported here imports
 * on web (and re-imports here). Empty payloads and nulls are omitted —
 * never emitted as JSON null (strict import hunts nulls anywhere).
 */
object ExamExport {
    fun toJson(exam: Exam): JsonObject = buildJsonObject {
        put("id", exam.id)
        put("title", exam.title)
        put("subject", exam.subject)
        exam.description?.let { put("description", it) }
        put("color", exam.color)
        if (exam.tags.isNotEmpty()) {
            put("tags", buildJsonArray { exam.tags.forEach { add(JsonPrimitive(it)) } })
        }
        put("instructions", exam.instructions)
        exam.timeLimitMinutes?.let { put("timeLimitMinutes", it) }
        put("passingScore", exam.passingScore)
        exam.theme?.let { put("theme", it) }
        put(
            "sections",
            buildJsonArray {
                exam.sections.forEach { section ->
                    add(
                        buildJsonObject {
                            put("id", section.id)
                            put("title", section.title)
                            section.instructions?.let { put("instructions", it) }
                            section.stimulus?.let { put("stimulus", it) }
                            put(
                                "questions",
                                buildJsonArray {
                                    section.questions.forEach { add(questionJson(it)) }
                                },
                            )
                        },
                    )
                }
            },
        )
        exam.source?.let { source ->
            put(
                "source",
                buildJsonObject {
                    put("kind", source.kind.wireName)
                    source.id?.let { put("id", it) }
                    source.title?.let { put("title", it) }
                },
            )
        }
        if (exam.favorite) put("favorite", true)
        if (exam.archived) put("archived", true)
        put("createdAt", exam.createdAt)
        put("updatedAt", exam.updatedAt)
    }

    fun toJsonString(exam: Exam): String = toJson(exam).toString()

    private fun stringArray(values: List<String>): JsonArray =
        buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }

    private fun questionJson(q: ExamQuestion): JsonObject = buildJsonObject {
        put("id", q.id)
        put("type", q.type.wireName)
        put("question", q.question)
        put("answer", q.answer)
        if (q.options.isNotEmpty()) put("options", stringArray(q.options))
        if (q.correctOptions.isNotEmpty()) put("correctOptions", stringArray(q.correctOptions))
        q.explanation?.let { put("explanation", it) }
        q.incorrectExplanation?.let { put("incorrectExplanation", it) }
        put("difficulty", q.difficulty.wireName)
        q.concept?.let { put("concept", it) }
        q.hint?.let { put("hint", it) }
        if (q.tags.isNotEmpty()) put("tags", stringArray(q.tags))
        if (q.items.isNotEmpty()) put("items", stringArray(q.items))
        if (q.pairs.isNotEmpty()) {
            put(
                "pairs",
                buildJsonArray {
                    q.pairs.forEach { pair ->
                        add(
                            buildJsonObject {
                                put("left", pair.left)
                                put("right", pair.right)
                            },
                        )
                    }
                },
            )
        }
        if (q.blanks.isNotEmpty()) put("blanks", stringArray(q.blanks))
        if (q.wordBank.isNotEmpty()) put("wordBank", stringArray(q.wordBank))
        q.tutor?.let { tutor ->
            put(
                "tutor",
                buildJsonObject {
                    tutor.simple?.let { put("simple", it) }
                    tutor.whyCorrect?.let { put("whyCorrect", it) }
                    tutor.mnemonic?.let { put("mnemonic", it) }
                    tutor.example?.let { put("example", it) }
                    if (tutor.whyWrong.isNotEmpty()) {
                        put(
                            "whyWrong",
                            buildJsonArray {
                                tutor.whyWrong.forEach { entry ->
                                    add(
                                        buildJsonObject {
                                            put("option", entry.option)
                                            put("why", entry.why)
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )
        }
        q.stimulus?.let { put("stimulus", it) }
        q.stimulusTable?.let { table ->
            put(
                "stimulusTable",
                buildJsonObject {
                    put("columns", stringArray(table.columns))
                    put(
                        "rows",
                        buildJsonArray { table.rows.forEach { add(stringArray(it)) } },
                    )
                },
            )
        }
        q.stimulusChart?.let { chart ->
            put(
                "stimulusChart",
                buildJsonObject {
                    put("chartType", chart.chartType.wireName)
                    put("labels", stringArray(chart.labels))
                    put(
                        "values",
                        buildJsonArray { chart.values.forEach { add(JsonPrimitive(it)) } },
                    )
                    chart.unit?.let { put("unit", it) }
                },
            )
        }
        q.numeric?.let { numeric ->
            put(
                "numeric",
                buildJsonObject {
                    put("value", numeric.value)
                    numeric.tolerance?.let { put("tolerance", it) }
                    numeric.unit?.let { put("unit", it) }
                },
            )
        }
        if (q.rubric.isNotEmpty()) {
            put(
                "rubric",
                buildJsonArray {
                    q.rubric.forEach { criterion ->
                        add(
                            buildJsonObject {
                                put("criterion", criterion.criterion)
                                put("points", criterion.points)
                            },
                        )
                    }
                },
            )
        }
        if (q.parts.isNotEmpty()) {
            put(
                "parts",
                buildJsonArray {
                    q.parts.forEach { part ->
                        add(
                            buildJsonObject {
                                put("id", part.id)
                                put("label", part.label)
                                put("question", part.question)
                                put("answer", part.answer)
                                if (part.options.isNotEmpty()) {
                                    put("options", stringArray(part.options))
                                }
                                part.points?.let { put("points", it) }
                            },
                        )
                    }
                },
            )
        }
        put("points", q.points)
        q.assertion?.let { put("assertion", it) }
        q.reason?.let { put("reason", it) }
        q.diagram?.let { put("diagram", it) }
        q.grid?.let { grid ->
            put(
                "grid",
                buildJsonObject {
                    put("rows", stringArray(grid.rows))
                    put("columns", stringArray(grid.columns))
                    put("correct", stringArray(grid.correct))
                },
            )
        }
        if (q.checklist.isNotEmpty()) {
            put(
                "checklist",
                buildJsonArray {
                    q.checklist.forEach { step ->
                        add(
                            buildJsonObject {
                                put("step", step.step)
                                put("points", step.points)
                            },
                        )
                    }
                },
            )
        }
        q.tier2?.let { tier2 ->
            put(
                "tier2",
                buildJsonObject {
                    put("question", tier2.question)
                    put("options", stringArray(tier2.options))
                    put("answer", tier2.answer)
                },
            )
        }
    }
}
