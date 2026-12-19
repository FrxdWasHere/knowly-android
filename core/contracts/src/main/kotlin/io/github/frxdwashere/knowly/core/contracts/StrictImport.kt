package io.github.frxdwashere.knowly.core.contracts

import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Strict structured import: deck / question-pack / module / course /
 * cheat-sheet JSON. All-or-nothing, collects every error (not fail-fast),
 * never throws. Rules frozen in P0-05: recursive null hunt, unknown and
 * cross-type fields are errors, highlightedText must be a list of exact
 * case-sensitive substrings of its own block, tutor.whyCorrect only on
 * multiple-choice/multiple-select/true-false, word-bank placeholder
 * count == blanks, checkpoint questionId resolves exactly once in its
 * own pool, duplicate ids/text are errors, caps are errors (no trim).
 */
object StrictImportParser {

    private const val MAX_BYTES = 50 * 1024 * 1024
    private const val MAX_DEPTH = 64
    private const val MAX_QUESTIONS_PER_POOL = 10_000
    private const val MAX_BLOCKS = 2_000

    fun parse(text: String): StrictImportResult {
        val bag = ErrorBag()
        if (text.length > MAX_BYTES) {
            bag.err(ContractCodes.SIZE_CAP, "$", "File exceeds the 50 MB import cap.")
            return StrictImportResult(null, report = bag.report())
        }
        val root = JsonSupport.parseOrNull(text)
        if (root == null) {
            bag.err(ContractCodes.INVALID_JSON, "$", "File is not valid JSON.")
            return StrictImportResult(null, report = bag.report())
        }
        if (JsonSupport.depth(root) > MAX_DEPTH) {
            bag.err(ContractCodes.DEPTH_CAP, "$", "JSON nesting exceeds $MAX_DEPTH levels.")
            return StrictImportResult(null, report = bag.report())
        }
        JsonSupport.huntNulls(root, bag)
        return try {
            dispatch(root, bag)
        } catch (e: Exception) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$", "Import could not be validated: ${e.message}")
            StrictImportResult(null, report = bag.report())
        } catch (e: StackOverflowError) {
            bag.err(ContractCodes.DEPTH_CAP, "$", "JSON nesting is too deep.")
            StrictImportResult(null, report = bag.report())
        }
    }

    private fun dispatch(root: JsonElement, bag: ErrorBag): StrictImportResult {
        if (root is JsonArray) {
            val questions = validatePool(root, "$", bag, requireNonEmpty = true)
            val deck = DeckDto(title = "Imported Deck", questions = questions)
            return finish(ImportKind.QUESTION_PACK, bag, deck = deck)
        }
        val obj = root as? JsonObject
        if (obj == null) {
            bag.err(ContractCodes.UNKNOWN_IMPORT_KIND, "$", "Expected a deck, pack, module, course or cheat-sheet object.")
            return StrictImportResult(null, report = bag.report())
        }
        // Listed wrapper repair: {"module": {...}} etc., one level.
        for ((key, kind) in listOf(
            "module" to ImportKind.MODULE, "course" to ImportKind.COURSE,
            "cheatSheet" to ImportKind.CHEAT_SHEET, "deck" to ImportKind.DECK,
        )) {
            val inner = obj[key] as? JsonObject
            if (inner != null && obj.size == 1) {
                bag.warn("WRAPPER_UNWRAPPED", "$.$key", "Unwrapped {$key: …} envelope.")
                return dispatchKind(kind, inner, "$.$key", bag)
            }
        }
        val kind = when {
            obj["modules"] is JsonArray -> ImportKind.COURSE
            obj["blocks"] is JsonArray -> ImportKind.MODULE
            obj["sections"] is JsonArray -> ImportKind.CHEAT_SHEET
            obj["questions"] is JsonArray && obj.stringOrNull("title") != null -> ImportKind.DECK
            obj["questions"] is JsonArray -> ImportKind.QUESTION_PACK
            else -> null
        }
        if (kind == null) {
            bag.err(
                ContractCodes.UNKNOWN_IMPORT_KIND, "$",
                "Cannot tell what this file is: expected questions[], blocks[], modules[] or sections[].",
            )
            return StrictImportResult(null, report = bag.report())
        }
        return dispatchKind(kind, obj, "$", bag)
    }

    private fun dispatchKind(
        kind: ImportKind, obj: JsonObject, path: String, bag: ErrorBag,
    ): StrictImportResult = when (kind) {
        ImportKind.DECK -> finish(kind, bag, deck = validateDeck(obj, path, bag))
        ImportKind.QUESTION_PACK -> finish(kind, bag, deck = validatePack(obj, path, bag))
        ImportKind.MODULE -> finish(kind, bag, module = validateModule(obj, path, bag))
        ImportKind.COURSE -> finish(kind, bag, course = validateCourse(obj, path, bag))
        ImportKind.CHEAT_SHEET -> finish(kind, bag, cheatSheet = validateCheatSheet(obj, path, bag))
    }

    private fun finish(
        kind: ImportKind, bag: ErrorBag,
        deck: DeckDto? = null, module: ModuleDto? = null,
        course: CourseDto? = null, cheatSheet: CheatSheetDto? = null,
    ): StrictImportResult {
        val report = bag.report()
        return if (report.isValid) {
            StrictImportResult(kind, deck, module, course, cheatSheet, report)
        } else {
            StrictImportResult(kind, report = report)
        }
    }

    // ------------------------------------------------------------ helpers

    private fun unknownFields(
        obj: JsonObject, allowed: Set<String>, path: String, bag: ErrorBag,
    ) {
        for (key in obj.keys) {
            if (key !in allowed) {
                bag.err(ContractCodes.UNKNOWN_FIELD, "$path.$key", "Unknown field '$key'.")
            }
        }
    }

    private fun reqString(
        obj: JsonObject, key: String, path: String, bag: ErrorBag,
        maxLen: Int = 20_000, nonBlank: Boolean = true,
    ): String? {
        val raw = obj[key]
        if (raw == null) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.$key", "'$key' is required.")
            return null
        }
        val value = raw.asStringOrNull()
        if (value == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key", "'$key' must be a string.")
            }
            return null
        }
        if (nonBlank && value.isBlank()) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.$key", "'$key' must not be blank.")
        }
        if (value.length > maxLen) {
            bag.err(ContractCodes.SIZE_CAP, "$path.$key", "'$key' exceeds $maxLen characters.")
        }
        return value
    }

    private fun optString(
        obj: JsonObject, key: String, path: String, bag: ErrorBag, maxLen: Int = 20_000,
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
        maxItems: Int, maxLen: Int, required: Boolean = false,
    ): List<String> {
        val raw = obj[key]
        if (raw == null) {
            if (required) bag.err(ContractCodes.REQUIRED_FIELD, "$path.$key", "'$key' is required.")
            return emptyList()
        }
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key", "'$key' must be an array of strings.")
            }
            return emptyList()
        }
        if (arr.size > maxItems) {
            bag.err(ContractCodes.MAX_ITEMS, "$path.$key", "'$key' has ${arr.size} entries; cap is $maxItems.")
        }
        val out = mutableListOf<String>()
        arr.forEachIndexed { i, el ->
            val s = el.asStringOrNull()
            if (s == null) {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key[$i]", "Entry must be a string.")
                }
            } else {
                if (s.length > maxLen) {
                    bag.err(ContractCodes.SIZE_CAP, "$path.$key[$i]", "Entry exceeds $maxLen characters.")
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
            if (v.isBlank()) {
                bag.err(ContractCodes.REQUIRED_FIELD, "$path[$i]", "$what must not be blank.")
            } else if (!seen.add(JsonSupport.normalizeKey(v))) {
                bag.err(ContractCodes.DUPLICATE_NORMALIZED, "$path[$i]", "Duplicate $what '${v.trim()}'.")
            }
        }
    }

    private fun checkDuplicateIds(
        ids: List<Pair<String?, String>>, code: String, bag: ErrorBag, what: String,
    ) {
        val seen = mutableSetOf<String>()
        for ((id, path) in ids) {
            if (id.isNullOrBlank()) continue
            if (!seen.add(id)) {
                bag.err(code, path, "Duplicate $what id '$id' in the same pool.")
            }
        }
    }

    // ---------------------------------------------------------- questions

    private val questionFields = setOf(
        "id", "type", "question", "answer", "options", "correctOptions",
        "explanation", "incorrectExplanation", "difficulty", "concept",
        "hint", "tags", "items", "pairs", "blanks", "wordBank", "tutor",
    )

    /** Fields that belong to specific types; elsewhere = cross-type error. */
    private val crossTypeFields: Map<String, Set<QuestionType>> = mapOf(
        "options" to setOf(
            QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT, QuestionType.TRUE_FALSE,
        ),
        "correctOptions" to setOf(QuestionType.MULTIPLE_SELECT),
        "items" to setOf(QuestionType.ORDERING),
        "pairs" to setOf(QuestionType.MATCHING),
        "blanks" to setOf(QuestionType.WORD_BANK),
        "wordBank" to setOf(QuestionType.WORD_BANK),
    )

    private fun validatePool(
        arr: JsonArray, path: String, bag: ErrorBag, requireNonEmpty: Boolean,
    ): List<QuestionDto> {
        if (arr.size > MAX_QUESTIONS_PER_POOL) {
            bag.err(ContractCodes.MAX_ITEMS, path, "Question pool has ${arr.size} questions; cap is $MAX_QUESTIONS_PER_POOL.")
        }
        if (requireNonEmpty && arr.isEmpty()) {
            bag.err(ContractCodes.MIN_ITEMS, path, "At least one question is required.")
        }
        val questions = mutableListOf<QuestionDto>()
        arr.forEachIndexed { i, el ->
            val qPath = "$path[$i]"
            val obj = el as? JsonObject
            if (obj == null) {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, qPath, "Question must be an object.")
                }
            } else {
                validateQuestion(obj, qPath, bag)?.let { questions += it }
            }
        }
        checkDuplicateIds(
            questions.mapIndexed { i, q -> q.id to "$path[$i].id" },
            ContractCodes.QUESTION_ID_DUPLICATE, bag, "question",
        )
        val seenText = mutableSetOf<String>()
        questions.forEachIndexed { i, q ->
            if (!seenText.add(JsonSupport.normalizeKey(q.question))) {
                bag.err(
                    ContractCodes.DUPLICATE_QUESTION_TEXT, "$path[$i].question",
                    "Duplicate question text in the same pool.",
                )
            }
        }
        return questions
    }

    private fun validateQuestion(obj: JsonObject, path: String, bag: ErrorBag): QuestionDto? {
        unknownFields(obj, questionFields, path, bag)
        val typeName = reqString(obj, "type", path, bag)
        val type = typeName?.let { QuestionType.fromWireName(it) }
        if (typeName != null && type == null) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.type", "Unknown question type '$typeName'.")
            return null
        }
        if (type == null) return null

        for ((field, allowedTypes) in crossTypeFields) {
            if (field in obj && type !in allowedTypes) {
                bag.err(
                    ContractCodes.CROSS_TYPE_FIELD, "$path.$field",
                    "'$field' does not belong on a ${type.wireName} question; delete the key.",
                )
            }
        }

        val id = optString(obj, "id", path, bag, maxLen = 500)
        if (id != null && id.isBlank()) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.id", "Question id must not be blank.")
        }
        val question = reqString(obj, "question", path, bag) ?: ""
        val authoredAnswer = obj["answer"]?.asAnswerString()
        if (obj["answer"] != null && authoredAnswer == null && obj["answer"] !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.answer", "'answer' must be a string.")
        }
        val difficulty = optString(obj, "difficulty", path, bag) ?: "medium"
        if (difficulty !in setOf("easy", "medium", "hard")) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.difficulty", "Difficulty must be easy, medium or hard.")
        }
        val options = stringList(obj, "options", path, bag, maxItems = 50, maxLen = 5_000)
        val correctOptions = stringList(obj, "correctOptions", path, bag, maxItems = 50, maxLen = 5_000)
        val items = stringList(obj, "items", path, bag, maxItems = 100, maxLen = 5_000)
        val blanks = stringList(obj, "blanks", path, bag, maxItems = 100, maxLen = 5_000)
        val wordBank = stringList(obj, "wordBank", path, bag, maxItems = 200, maxLen = 5_000)
        val tags = stringList(obj, "tags", path, bag, maxItems = 100, maxLen = 200)
        val pairs = validatePairs(obj, path, bag)
        val tutor = validateTutor(obj, path, bag, type)

        var canonical = authoredAnswer ?: ""
        when (type) {
            QuestionType.MULTIPLE_CHOICE -> {
                if (options.size < 2) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.options", "Multiple-choice needs at least 2 options.")
                }
                checkNormalizedUnique(options, "$path.options", bag, "option")
                if (authoredAnswer.isNullOrBlank()) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.answer", "Multiple-choice answer is required.")
                } else if (authoredAnswer !in options) {
                    bag.err(
                        ContractCodes.ANSWER_NOT_IN_OPTIONS, "$path.answer",
                        "Answer must exactly match one option.",
                    )
                }
            }
            QuestionType.MULTIPLE_SELECT -> {
                if (options.size !in 3..6) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.options", "Multiple-select needs 3–6 options.")
                }
                checkNormalizedUnique(options, "$path.options", bag, "option")
                if (correctOptions.size < 2) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.correctOptions", "Multiple-select needs at least 2 correct options.")
                }
                checkNormalizedUnique(correctOptions, "$path.correctOptions", bag, "correct option")
                correctOptions.forEachIndexed { i, c ->
                    if (c !in options) {
                        bag.err(
                            ContractCodes.ANSWER_NOT_IN_OPTIONS, "$path.correctOptions[$i]",
                            "Correct option must exactly match one option.",
                        )
                    }
                }
                if (options.isNotEmpty() && correctOptions.size >= options.size) {
                    bag.err(
                        ContractCodes.MIN_ITEMS, "$path.correctOptions",
                        "Multiple-select needs at least one incorrect option.",
                    )
                }
                canonical = JsonArray(correctOptions.map { JsonPrimitive(it) }).toString()
                checkAnswerConflict(authoredAnswer, canonical, path, bag)
            }
            QuestionType.TRUE_FALSE -> {
                val lowered = authoredAnswer?.trim()?.lowercase()
                if (lowered !in setOf("true", "false")) {
                    bag.err(ContractCodes.ENUM_VALUE, "$path.answer", "True/false answer must be \"true\" or \"false\".")
                } else {
                    canonical = lowered!!
                }
                if (options.isNotEmpty()) checkNormalizedUnique(options, "$path.options", bag, "option")
            }
            QuestionType.FILL_BLANK -> {
                if (JsonSupport.placeholderCount(question) < 1) {
                    bag.err(
                        ContractCodes.PLACEHOLDER_COUNT_MISMATCH, "$path.question",
                        "Fill-blank question needs at least one ___ placeholder.",
                    )
                }
                if (authoredAnswer.isNullOrBlank()) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.answer", "Fill-blank answer is required.")
                }
            }
            QuestionType.SHORT_ANSWER, QuestionType.FLASHCARD -> {
                if (authoredAnswer.isNullOrBlank()) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.answer", "Answer is required.")
                }
            }
            QuestionType.ORDERING -> {
                if (items.size < 2) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.items", "Ordering needs at least 2 items.")
                }
                checkNormalizedUnique(items, "$path.items", bag, "item")
                canonical = items.joinToString(" | ")
                checkAnswerConflict(authoredAnswer, canonical, path, bag)
            }
            QuestionType.MATCHING -> {
                if (pairs.size < 2) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.pairs", "Matching needs at least 2 pairs.")
                }
                checkNormalizedUnique(pairs.map { it.left }, "$path.pairs", bag, "pair left side")
                checkNormalizedUnique(pairs.map { it.right }, "$path.pairs", bag, "pair right side")
                canonical = pairs.joinToString(" | ") { "${it.left} => ${it.right}" }
                checkAnswerConflict(authoredAnswer, canonical, path, bag)
            }
            QuestionType.WORD_BANK -> {
                val placeholders = JsonSupport.placeholderCount(question)
                if (blanks.isEmpty()) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.blanks", "Word-bank needs at least one blank.")
                }
                if (placeholders != blanks.size) {
                    bag.err(
                        ContractCodes.PLACEHOLDER_COUNT_MISMATCH, "$path.question",
                        "Question has $placeholders ___ placeholder(s) but ${blanks.size} blank(s); counts must match.",
                    )
                }
                checkNormalizedUnique(blanks, "$path.blanks", bag, "blank")
                if ("wordBank" !in obj) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.wordBank", "Word-bank pool is required.")
                } else {
                    checkNormalizedUnique(wordBank, "$path.wordBank", bag, "word-bank entry")
                    val pool = wordBank.map { JsonSupport.normalizeKey(it) }.toSet()
                    blanks.forEachIndexed { i, blank ->
                        if (JsonSupport.normalizeKey(blank) !in pool) {
                            bag.err(
                                ContractCodes.WORDBANK_BLANK_NOT_IN_POOL, "$path.blanks[$i]",
                                "Blank '${blank.trim()}' does not appear in the word bank.",
                            )
                        }
                    }
                    if (wordBank.size < blanks.size + 2) {
                        bag.warn(
                            "WORDBANK_FEW_DISTRACTORS", "$path.wordBank",
                            "Word bank has fewer than 2 distractor words; too easy to guess.",
                        )
                    }
                }
                canonical = blanks.joinToString(" | ")
                checkAnswerConflict(authoredAnswer, canonical, path, bag)
            }
        }

        // Tutor coverage: missing whyCorrect/whyWrong is a warning here
        // (P0-05 R-1 error upgrade not yet ruled); wrong placement errors.
        if (type in setOf(
                QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT, QuestionType.TRUE_FALSE,
            )
        ) {
            if (tutor?.whyCorrect.isNullOrBlank()) {
                bag.warn("WHYCORRECT_MISSING", "$path.tutor.whyCorrect", "No tutor.whyCorrect explanation.")
            }
            val incorrect = when (type) {
                QuestionType.MULTIPLE_CHOICE -> options.filter { it != authoredAnswer }
                QuestionType.MULTIPLE_SELECT -> options.filter { it !in correctOptions }
                else -> listOf(if (canonical == "true") "false" else "true")
            }
            val covered = tutor?.whyWrong?.map { it.option }?.toSet() ?: emptySet()
            val uncovered = incorrect.filter { opt ->
                covered.none { it.equals(opt, ignoreCase = type == QuestionType.TRUE_FALSE) }
            }
            if (uncovered.isNotEmpty()) {
                bag.warn(
                    "WHYWRONG_INCOMPLETE", "$path.tutor.whyWrong",
                    "Missing whyWrong for: ${uncovered.joinToString(", ")}.",
                )
            }
        }

        return QuestionDto(
            id = id?.takeIf { it.isNotBlank() },
            type = type,
            question = question,
            answer = canonical,
            difficulty = difficulty,
            options = options,
            correctOptions = correctOptions,
            explanation = optString(obj, "explanation", path, bag),
            incorrectExplanation = optString(obj, "incorrectExplanation", path, bag),
            concept = optString(obj, "concept", path, bag),
            hint = optString(obj, "hint", path, bag),
            tags = tags,
            items = items,
            pairs = pairs,
            blanks = blanks,
            wordBank = wordBank,
            tutor = tutor,
        )
    }

    private fun checkAnswerConflict(
        authored: String?, canonical: String, path: String, bag: ErrorBag,
    ) {
        if (!authored.isNullOrBlank() && authored != canonical) {
            bag.err(
                ContractCodes.ANSWER_CONFLICT, "$path.answer",
                "Authored answer conflicts with the structured fields; " +
                    "the structured fields are authoritative — fix or delete 'answer'.",
            )
        }
    }

    private fun validatePairs(obj: JsonObject, path: String, bag: ErrorBag): List<MatchPairDto> {
        val raw = obj["pairs"] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.pairs", "'pairs' must be an array.")
            }
            return emptyList()
        }
        if (arr.size > 500) {
            bag.err(ContractCodes.MAX_ITEMS, "$path.pairs", "Matching pairs cap is 500.")
        }
        val out = mutableListOf<MatchPairDto>()
        arr.forEachIndexed { i, el ->
            val pPath = "$path.pairs[$i]"
            val pair = el as? JsonObject
            if (pair == null) {
                if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, pPath, "Pair must be an object.")
            } else {
                unknownFields(pair, setOf("left", "right"), pPath, bag)
                val left = reqString(pair, "left", pPath, bag, maxLen = 5_000)
                val right = reqString(pair, "right", pPath, bag, maxLen = 5_000)
                if (left != null && right != null) out += MatchPairDto(left, right)
            }
        }
        return out
    }

    private fun validateTutor(
        obj: JsonObject, path: String, bag: ErrorBag, type: QuestionType,
    ): TutorDto? {
        val raw = obj["tutor"] ?: return null
        val tutor = raw as? JsonObject
        if (tutor == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.tutor", "'tutor' must be an object.")
            }
            return null
        }
        val tPath = "$path.tutor"
        unknownFields(
            tutor,
            setOf("simple", "whyCorrect", "mnemonic", "example", "whyWrong"),
            tPath, bag,
        )
        val whyCorrectAllowed = type in setOf(
            QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT, QuestionType.TRUE_FALSE,
        )
        if ("whyCorrect" in tutor && !whyCorrectAllowed) {
            bag.err(
                ContractCodes.WHYCORRECT_FORBIDDEN, "$tPath.whyCorrect",
                "tutor.whyCorrect is only allowed on multiple-choice, " +
                    "multiple-select and true-false; delete the key, do not fill it.",
            )
        }
        val whyWrong = mutableListOf<WhyWrongDto>()
        val rawWrong = tutor["whyWrong"]
        if (rawWrong != null) {
            val arr = rawWrong as? JsonArray
            if (arr == null) {
                if (rawWrong !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$tPath.whyWrong", "'whyWrong' must be an array.")
                }
            } else {
                if (arr.isNotEmpty() && !whyCorrectAllowed) {
                    bag.err(
                        ContractCodes.CROSS_TYPE_FIELD, "$tPath.whyWrong",
                        "tutor.whyWrong entries only belong on multiple-choice, " +
                            "multiple-select and true-false questions.",
                    )
                }
                arr.forEachIndexed { i, el ->
                    val wPath = "$tPath.whyWrong[$i]"
                    val entry = el as? JsonObject
                    if (entry == null) {
                        if (el !is JsonNull) {
                            bag.err(
                                ContractCodes.TYPE_MISMATCH, wPath,
                                "whyWrong entry must be an object {option, why}.",
                            )
                        }
                    } else {
                        unknownFields(entry, setOf("option", "why"), wPath, bag)
                        val option = reqString(entry, "option", wPath, bag, maxLen = 5_000)
                        val why = reqString(entry, "why", wPath, bag)
                        if (option != null && why != null) whyWrong += WhyWrongDto(option, why)
                    }
                }
            }
        }
        return TutorDto(
            simple = optString(tutor, "simple", tPath, bag),
            whyCorrect = optString(tutor, "whyCorrect", tPath, bag),
            mnemonic = optString(tutor, "mnemonic", tPath, bag),
            example = optString(tutor, "example", tPath, bag),
            whyWrong = whyWrong,
        )
    }

    // ------------------------------------------------------------- blocks

    private val structuredBlockTypes = setOf(
        "timeline", "worked-problem", "comparison-table", "flowchart", "chart",
        "reading-passage", "vocabulary", "formula", "mind-map", "scenario",
    )
    private val coreBlockTypes = setOf(
        "markdown", "callout", "example", "image", "checkpoint", "divider", "activity",
    )

    /** Envelope fields allowed per block type; anything else is cross-type. */
    private fun blockAllowedFields(type: String): Set<String> = when (type) {
        "markdown" -> setOf("id", "type", "markdown", "highlightedText", "title")
        "callout" -> setOf("id", "type", "markdown", "highlightedText", "title", "tone")
        "example" -> setOf("id", "type", "markdown", "highlightedText", "title")
        "image" -> setOf("id", "type", "url", "alt", "caption", "title")
        "checkpoint" -> setOf("id", "type", "questionId")
        "divider" -> setOf("id", "type")
        "activity" -> setOf("id", "type", "deckId", "markdown", "title")
        else -> setOf("id", "type", "content", "title", "markdown", "highlightedText")
    }

    private val contentFields: Map<String, Pair<Set<String>, Set<String>>> = mapOf(
        // type -> (allowed, required)
        "timeline" to (setOf("events") to setOf("events")),
        "worked-problem" to (setOf("problem", "steps", "hint", "answer") to setOf("problem", "steps")),
        "comparison-table" to (setOf("columns", "rows") to setOf("columns", "rows")),
        "flowchart" to (setOf("steps") to setOf("steps")),
        "chart" to (setOf("chartType", "labels", "values", "unit", "questions") to
            setOf("chartType", "labels", "values")),
        "reading-passage" to (setOf("passage", "lineOffset", "questions") to setOf("passage")),
        "vocabulary" to (setOf("entries") to setOf("entries")),
        "formula" to (setOf("latex", "variables", "example") to setOf("latex")),
        "mind-map" to (setOf("center", "branches") to setOf("center", "branches")),
        "scenario" to (setOf("situation", "choices") to setOf("situation", "choices")),
    )

    private fun validateBlocks(
        arr: JsonArray, path: String, bag: ErrorBag, pool: List<QuestionDto>,
    ): List<BlockDto> {
        if (arr.size > MAX_BLOCKS) {
            bag.err(ContractCodes.MAX_ITEMS, path, "Block count ${arr.size} exceeds cap $MAX_BLOCKS.")
        }
        val blocks = mutableListOf<BlockDto>()
        arr.forEachIndexed { i, el ->
            val bPath = "$path[$i]"
            val obj = el as? JsonObject
            if (obj == null) {
                if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, bPath, "Block must be an object.")
            } else {
                validateBlock(obj, bPath, bag, pool)?.let { blocks += it }
            }
        }
        checkDuplicateIds(
            blocks.mapIndexed { i, b -> b.id to "$path[$i].id" },
            ContractCodes.BLOCK_ID_DUPLICATE, bag, "block",
        )
        return blocks
    }

    private fun validateBlock(
        obj: JsonObject, path: String, bag: ErrorBag, pool: List<QuestionDto>,
    ): BlockDto? {
        val type = reqString(obj, "type", path, bag) ?: return null
        if (type !in coreBlockTypes && type !in structuredBlockTypes) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.type", "Unknown block type '$type'.")
            return null
        }
        val allowed = blockAllowedFields(type)
        for (key in obj.keys) {
            if (key !in allowed) {
                // highlightedText gets its dedicated code below.
                if (key == "highlightedText") continue
                val known = setOf(
                    "id", "type", "markdown", "highlightedText", "tone", "title",
                    "url", "alt", "caption", "questionId", "deckId", "content",
                )
                if (key in known) {
                    bag.err(
                        ContractCodes.CROSS_TYPE_FIELD, "$path.$key",
                        "'$key' does not belong on a $type block; delete the key.",
                    )
                } else {
                    bag.err(ContractCodes.UNKNOWN_FIELD, "$path.$key", "Unknown field '$key'.")
                }
            }
        }

        val markdown = optString(obj, "markdown", path, bag, maxLen = 200_000)
        when (type) {
            "markdown", "callout", "example" -> {
                if (markdown.isNullOrBlank()) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.markdown", "A $type block needs a non-blank markdown body.")
                }
            }
            "image" -> {
                val url = reqString(obj, "url", path, bag, maxLen = 15_000_000)
                if (url != null && !JsonSupport.isSafeMediaUrl(url)) {
                    bag.err(ContractCodes.UNSAFE_URL, "$path.url", "Image url must be https:// or data:image/….")
                }
                reqString(obj, "alt", path, bag)
            }
            "checkpoint" -> {
                val qid = reqString(obj, "questionId", path, bag, maxLen = 500)
                if (qid != null) {
                    val matches = pool.count { it.id == qid }
                    when {
                        matches == 0 -> bag.err(
                            ContractCodes.CHECKPOINT_UNRESOLVED, "$path.questionId",
                            "Checkpoint references question '$qid', which is not in this pool.",
                        )
                        matches > 1 -> bag.err(
                            ContractCodes.CHECKPOINT_AMBIGUOUS, "$path.questionId",
                            "Checkpoint references question '$qid', which appears $matches times in this pool.",
                        )
                    }
                }
            }
            "activity" -> {
                val deckId = optString(obj, "deckId", path, bag, maxLen = 500)
                if (deckId.isNullOrBlank() && markdown.isNullOrBlank()) {
                    bag.err(
                        ContractCodes.REQUIRED_FIELD, "$path.deckId",
                        "An activity block needs a deckId (or the deck id in markdown).",
                    )
                }
            }
            else -> Unit
        }
        if (type == "callout") {
            val tone = optString(obj, "tone", path, bag)
            if (tone != null && tone !in setOf("info", "tip", "warning", "definition")) {
                bag.err(ContractCodes.ENUM_VALUE, "$path.tone", "Tone must be info, tip, warning or definition.")
            }
        }

        var content: JsonObject? = null
        if (type in structuredBlockTypes) {
            val raw = obj["content"]
            content = raw as? JsonObject
            if (content == null) {
                if (raw == null) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.content", "A $type block needs a content object.")
                } else if (raw !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$path.content", "'content' must be an object.")
                }
            } else {
                validateContent(type, content, "$path.content", bag)
            }
        }

        val highlights = validateHighlights(obj, path, bag, type, markdown)

        return BlockDto(
            id = optString(obj, "id", path, bag, maxLen = 500)?.takeIf { it.isNotBlank() },
            type = type,
            markdown = markdown,
            highlightedText = highlights,
            tone = optString(obj, "tone", path, bag),
            title = optString(obj, "title", path, bag),
            url = optString(obj, "url", path, bag, maxLen = 15_000_000),
            alt = optString(obj, "alt", path, bag),
            caption = optString(obj, "caption", path, bag),
            questionId = optString(obj, "questionId", path, bag, maxLen = 500),
            deckId = optString(obj, "deckId", path, bag, maxLen = 500),
            content = content,
        )
    }

    private fun validateHighlights(
        obj: JsonObject, path: String, bag: ErrorBag, type: String, markdown: String?,
    ): List<String> {
        val raw = obj["highlightedText"] ?: return emptyList()
        // Assert the list BEFORE iterating: iterating a string yields
        // single characters that pass a substring check (Fred's lesson).
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(
                    ContractCodes.HIGHLIGHT_NOT_LIST, "$path.highlightedText",
                    "highlightedText must be a JSON array of strings, never a single string.",
                )
            }
            return emptyList()
        }
        if (type in setOf("checkpoint", "divider", "image", "activity") || markdown.isNullOrBlank()) {
            bag.err(
                ContractCodes.HIGHLIGHT_NO_BODY, "$path.highlightedText",
                "highlightedText needs a markdown body on the same block to highlight.",
            )
            return emptyList()
        }
        if (arr.isEmpty()) {
            bag.warn("HIGHLIGHT_EMPTY", "$path.highlightedText", "Empty highlightedText; omit the key instead.")
            return emptyList()
        }
        if (arr.size > 4) {
            bag.warn("HIGHLIGHT_MANY", "$path.highlightedText", "More than 4 highlights on one block.")
        }
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        arr.forEachIndexed { i, el ->
            val ePath = "$path.highlightedText[$i]"
            val entry = el.asStringOrNull()
            if (entry == null) {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, ePath, "Highlight entry must be a string.")
                }
                return@forEachIndexed
            }
            if (entry.isBlank()) {
                bag.err(ContractCodes.REQUIRED_FIELD, ePath, "Highlight entry must not be blank.")
                return@forEachIndexed
            }
            if (!seen.add(entry)) {
                bag.err(ContractCodes.HIGHLIGHT_DUPLICATE, ePath, "Duplicate highlight entry.")
            }
            if (entry.contains("**") || entry.contains("__") || entry.contains('`') ||
                entry.contains('$') || entry.startsWith("#") || entry.startsWith(">")
            ) {
                bag.err(
                    ContractCodes.HIGHLIGHT_HAS_MARKUP, ePath,
                    "Highlight must be visible text without Markdown markers or LaTeX delimiters.",
                )
            }
            // Exact, case-sensitive substring of its OWN block's markdown.
            if (!markdown.contains(entry)) {
                bag.err(
                    ContractCodes.HIGHLIGHT_NOT_SUBSTRING, ePath,
                    "Highlight is not an exact substring of this block's markdown.",
                )
            }
            out += entry
        }
        return out
    }

    private fun validateContent(
        type: String, content: JsonObject, path: String, bag: ErrorBag,
    ) {
        val (allowed, required) = contentFields[type] ?: return
        for (key in content.keys) {
            if (key !in allowed) {
                val knownAnywhere = contentFields.values.flatMap { it.first }.toSet()
                if (key in knownAnywhere) {
                    bag.err(
                        ContractCodes.CROSS_TYPE_FIELD, "$path.$key",
                        "'$key' does not belong in $type content; delete the key.",
                    )
                } else {
                    bag.err(ContractCodes.UNKNOWN_FIELD, "$path.$key", "Unknown field '$key'.")
                }
            }
        }
        for (key in required) {
            if (key !in content) {
                bag.err(ContractCodes.REQUIRED_FIELD, "$path.$key", "$type content needs '$key'.")
            }
        }
        fun minArray(key: String, min: Int) {
            val arr = content[key] as? JsonArray ?: return
            if (arr.size < min) {
                bag.err(ContractCodes.MIN_ITEMS, "$path.$key", "'$key' needs at least $min entries.")
            }
        }
        when (type) {
            "timeline" -> {
                minArray("events", 2)
                validateObjectArray(content, "events", path, bag, setOf("date", "label", "detail"), setOf("date", "label"))
            }
            "worked-problem" -> {
                reqString(content, "problem", path, bag)
                minArray("steps", 1)
                validateObjectArray(content, "steps", path, bag, setOf("title", "body"), setOf("body"))
            }
            "comparison-table" -> {
                val columns = stringList(content, "columns", path, bag, maxItems = 5, maxLen = 5_000)
                if ("columns" in content && columns.size !in 2..5) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.columns", "Comparison table needs 2–5 columns.")
                }
                minArray("rows", 1)
                val rows = content["rows"] as? JsonArray
                rows?.forEachIndexed { i, el ->
                    val row = el as? JsonObject ?: return@forEachIndexed
                    unknownFields(row, setOf("label", "cells"), "$path.rows[$i]", bag)
                    reqString(row, "label", "$path.rows[$i]", bag, maxLen = 5_000)
                    val cells = row["cells"] as? JsonArray
                    if (cells != null && columns.isNotEmpty() && cells.size > columns.size) {
                        bag.err(
                            ContractCodes.MAX_ITEMS, "$path.rows[$i].cells",
                            "Row has more cells than the ${columns.size} columns.",
                        )
                    }
                }
            }
            "flowchart" -> {
                minArray("steps", 1)
                validateObjectArray(
                    content, "steps", path, bag,
                    setOf("label", "kind", "detail", "branch"), setOf("label"),
                )
                (content["steps"] as? JsonArray)?.forEachIndexed { i, el ->
                    val kind = (el as? JsonObject)?.stringOrNull("kind")
                    if (kind != null && kind !in setOf("start", "step", "decision", "end")) {
                        bag.err(ContractCodes.ENUM_VALUE, "$path.steps[$i].kind", "Unknown flowchart step kind '$kind'.")
                    }
                }
            }
            "chart" -> {
                val chartType = optString(content, "chartType", path, bag)
                if (chartType != null && chartType !in setOf("bar", "line", "pie")) {
                    bag.err(ContractCodes.ENUM_VALUE, "$path.chartType", "chartType must be bar, line or pie.")
                }
                val labels = stringList(content, "labels", path, bag, maxItems = 500, maxLen = 5_000)
                val values = content["values"] as? JsonArray
                if (labels.size < 2 && "labels" in content) {
                    bag.err(ContractCodes.MIN_ITEMS, "$path.labels", "Chart needs at least 2 labels.")
                }
                if (values != null) {
                    if (values.size < 2) {
                        bag.err(ContractCodes.MIN_ITEMS, "$path.values", "Chart needs at least 2 values.")
                    }
                    if (labels.isNotEmpty() && values.size != labels.size) {
                        bag.err(
                            ContractCodes.PLACEHOLDER_COUNT_MISMATCH, "$path.values",
                            "Chart labels (${labels.size}) and values (${values.size}) must have equal length.",
                        )
                    }
                    values.forEachIndexed { i, el ->
                        val n = (el as? JsonPrimitive)?.content?.toDoubleOrNull()
                        if (n == null || !n.isFinite()) {
                            bag.err(ContractCodes.TYPE_MISMATCH, "$path.values[$i]", "Chart value must be a finite number.")
                        } else if (chartType == "pie" && n < 0) {
                            bag.err(ContractCodes.ENUM_VALUE, "$path.values[$i]", "Pie chart values must be ≥ 0.")
                        }
                    }
                }
                validateChoiceQuestions(content, path, bag, allowLineFields = false)
            }
            "reading-passage" -> {
                reqString(content, "passage", path, bag, maxLen = 200_000)
                validateChoiceQuestions(content, path, bag, allowLineFields = true)
            }
            "vocabulary" -> {
                minArray("entries", 1)
                validateObjectArray(
                    content, "entries", path, bag,
                    setOf("word", "definition", "pronunciation", "example"),
                    setOf("word", "definition"),
                )
            }
            "formula" -> {
                val latex = reqString(content, "latex", path, bag)
                if (latex != null && latex.contains('$')) {
                    bag.warn("FORMULA_DELIMITERS", "$path.latex", "Formula latex should omit $ delimiters.")
                }
                validateObjectArray(content, "variables", path, bag, setOf("symbol", "meaning"), setOf("symbol", "meaning"))
            }
            "mind-map" -> {
                reqString(content, "center", path, bag, maxLen = 5_000)
                minArray("branches", 1)
                validateObjectArray(content, "branches", path, bag, setOf("label", "children"), setOf("label"))
            }
            "scenario" -> {
                reqString(content, "situation", path, bag)
                minArray("choices", 2)
                validateObjectArray(content, "choices", path, bag, setOf("label", "outcome", "verdict"), setOf("label", "outcome"))
                (content["choices"] as? JsonArray)?.forEachIndexed { i, el ->
                    val verdict = (el as? JsonObject)?.stringOrNull("verdict")
                    if (verdict != null && verdict !in setOf("best", "okay", "poor")) {
                        bag.err(ContractCodes.ENUM_VALUE, "$path.choices[$i].verdict", "Verdict must be best, okay or poor.")
                    }
                }
            }
        }
    }

    private fun validateObjectArray(
        content: JsonObject, key: String, path: String, bag: ErrorBag,
        allowed: Set<String>, requiredStrings: Set<String>,
    ) {
        val raw = content[key] ?: return
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key", "'$key' must be an array.")
            }
            return
        }
        if (arr.size > 2_000) {
            bag.err(ContractCodes.MAX_ITEMS, "$path.$key", "'$key' exceeds 2000 entries.")
        }
        arr.forEachIndexed { i, el ->
            val ePath = "$path.$key[$i]"
            val obj = el as? JsonObject
            if (obj == null) {
                if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, ePath, "Entry must be an object.")
            } else {
                unknownFields(obj, allowed, ePath, bag)
                for (req in requiredStrings) reqString(obj, req, ePath, bag)
            }
        }
    }

    private fun validateChoiceQuestions(
        content: JsonObject, path: String, bag: ErrorBag, allowLineFields: Boolean,
    ) {
        val raw = content["questions"] ?: return
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.questions", "'questions' must be an array.")
            }
            return
        }
        val allowed = if (allowLineFields) {
            setOf("question", "options", "answer", "explanation", "lineStart", "lineEnd")
        } else {
            setOf("question", "options", "answer", "explanation")
        }
        arr.forEachIndexed { i, el ->
            val qPath = "$path.questions[$i]"
            val obj = el as? JsonObject
            if (obj == null) {
                if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, qPath, "Choice question must be an object.")
                return@forEachIndexed
            }
            for (key in obj.keys) {
                if (key !in allowed) {
                    val code = if (key in setOf("lineStart", "lineEnd")) {
                        ContractCodes.CROSS_TYPE_FIELD
                    } else {
                        ContractCodes.UNKNOWN_FIELD
                    }
                    bag.err(code, "$qPath.$key", "Field '$key' does not belong here.")
                }
            }
            reqString(obj, "question", qPath, bag)
            val options = stringList(obj, "options", qPath, bag, maxItems = 6, maxLen = 5_000, required = true)
            if (options.size !in 2..6 && "options" in obj) {
                bag.err(ContractCodes.MIN_ITEMS, "$qPath.options", "Choice question needs 2–6 options.")
            }
            checkNormalizedUnique(options, "$qPath.options", bag, "option")
            val answer = reqString(obj, "answer", qPath, bag, maxLen = 5_000)
            if (answer != null && options.isNotEmpty() && answer !in options) {
                bag.err(ContractCodes.ANSWER_NOT_IN_OPTIONS, "$qPath.answer", "Answer must exactly match one option.")
            }
        }
    }

    // ---------------------------------------------------------- containers

    private val deckFields = setOf(
        "title", "subject", "description", "tags", "isSTEM", "needsEquations",
        "needsGraphs", "questions", "learningPath", "lengthPreset",
    )

    private fun validateDeck(obj: JsonObject, path: String, bag: ErrorBag): DeckDto {
        unknownFields(obj, deckFields, path, bag)
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        val rawQuestions = obj["questions"]
        val questions = when (val arr = rawQuestions as? JsonArray) {
            null -> {
                if (rawQuestions == null) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.questions", "'questions' is required.")
                } else if (rawQuestions !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$path.questions", "'questions' must be an array.")
                }
                emptyList()
            }
            else -> validatePool(arr, "$path.questions", bag, requireNonEmpty = true)
        }
        val lengthPreset = optString(obj, "lengthPreset", path, bag)
        if (lengthPreset != null &&
            lengthPreset !in setOf("shorter", "short", "regular", "long", "longer")
        ) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.lengthPreset", "Unknown length preset '$lengthPreset'.")
        }
        return DeckDto(
            title = title,
            subject = optString(obj, "subject", path, bag) ?: "General",
            description = optString(obj, "description", path, bag, maxLen = 10_000),
            tags = stringList(obj, "tags", path, bag, maxItems = 100, maxLen = 200),
            isSTEM = optBool(obj, "isSTEM", path, bag),
            needsEquations = optBool(obj, "needsEquations", path, bag),
            needsGraphs = optBool(obj, "needsGraphs", path, bag),
            questions = questions,
            learningPathRaw = obj["learningPath"],
            lengthPreset = lengthPreset,
        )
    }

    private fun validatePack(obj: JsonObject, path: String, bag: ErrorBag): DeckDto {
        unknownFields(obj, setOf("deckTitle", "questions"), path, bag)
        val arr = obj["questions"] as? JsonArray
        val questions = if (arr == null) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.questions", "'questions' is required.")
            emptyList()
        } else {
            validatePool(arr, "$path.questions", bag, requireNonEmpty = true)
        }
        return DeckDto(
            title = optString(obj, "deckTitle", path, bag, maxLen = 500) ?: "Imported Deck",
            questions = questions,
        )
    }

    private fun validateModule(obj: JsonObject, path: String, bag: ErrorBag): ModuleDto {
        unknownFields(
            obj,
            setOf(
                "title", "subject", "description", "difficulty", "emoji", "color",
                "tags", "isSTEM", "needsEquations", "needsGraphs", "objectives",
                "estimatedMinutes", "blocks", "questions", "linkedDeckIds",
            ),
            path, bag,
        )
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        var difficulty = 2
        val rawDifficulty = obj["difficulty"]
        if (rawDifficulty == null) {
            bag.warn("DIFFICULTY_DEFAULTED", "$path.difficulty", "Module difficulty absent; defaulted to 2 (Core).")
        } else {
            val n = obj.doubleOrNull("difficulty")
            if (n == null || n % 1.0 != 0.0 || n.toInt() !in 1..3) {
                bag.err(ContractCodes.ENUM_VALUE, "$path.difficulty", "Module difficulty must be the integer 1, 2 or 3.")
            } else {
                difficulty = n.toInt()
            }
        }
        val estimated = positiveNumber(obj, "estimatedMinutes", path, bag)
        val questions = poolOrEmpty(obj, path, bag)
        val blocks = blocksOrEmpty(obj, path, bag, questions)
        if (blocks.isEmpty() && questions.isEmpty()) {
            bag.warn("EMPTY_MODULE", path, "Module has no blocks and no questions.")
        }
        return ModuleDto(
            title = title,
            subject = optString(obj, "subject", path, bag) ?: "General",
            description = optString(obj, "description", path, bag, maxLen = 10_000),
            difficulty = difficulty,
            emoji = optString(obj, "emoji", path, bag, maxLen = 100),
            color = optString(obj, "color", path, bag, maxLen = 100),
            tags = stringList(obj, "tags", path, bag, maxItems = 100, maxLen = 200),
            isSTEM = optBool(obj, "isSTEM", path, bag),
            needsEquations = optBool(obj, "needsEquations", path, bag),
            needsGraphs = optBool(obj, "needsGraphs", path, bag),
            objectives = stringList(obj, "objectives", path, bag, maxItems = 500, maxLen = 5_000),
            estimatedMinutes = estimated ?: 15.0,
            blocks = blocks,
            questions = questions,
            linkedDeckIds = stringList(obj, "linkedDeckIds", path, bag, maxItems = 1_000, maxLen = 500),
        )
    }

    private fun positiveNumber(
        obj: JsonObject, key: String, path: String, bag: ErrorBag,
    ): Double? {
        val raw = obj[key] ?: return null
        val n = obj.doubleOrNull(key)
        if (n == null || !n.isFinite() || n <= 0) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key", "'$key' must be a positive number.")
            }
            return null
        }
        return n
    }

    private fun poolOrEmpty(obj: JsonObject, path: String, bag: ErrorBag): List<QuestionDto> {
        val raw = obj["questions"] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.questions", "'questions' must be an array.")
            }
            return emptyList()
        }
        return validatePool(arr, "$path.questions", bag, requireNonEmpty = false)
    }

    private fun blocksOrEmpty(
        obj: JsonObject, path: String, bag: ErrorBag, pool: List<QuestionDto>,
    ): List<BlockDto> {
        val raw = obj["blocks"] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.blocks", "'blocks' must be an array.")
            }
            return emptyList()
        }
        return validateBlocks(arr, "$path.blocks", bag, pool)
    }

    private fun validateAssessment(obj: JsonObject, path: String, bag: ErrorBag): AssessmentDto {
        unknownFields(
            obj,
            setOf("id", "title", "passingScore", "timeLimitMinutes", "questions"),
            path, bag,
        )
        var passing = 80.0
        val rawPassing = obj["passingScore"]
        if (rawPassing != null) {
            val n = obj.doubleOrNull("passingScore")
            if (n == null || n !in 0.0..100.0) {
                bag.err(ContractCodes.ENUM_VALUE, "$path.passingScore", "passingScore must be 0–100.")
            } else {
                passing = n
            }
        }
        return AssessmentDto(
            id = optString(obj, "id", path, bag, maxLen = 500),
            title = optString(obj, "title", path, bag, maxLen = 500) ?: "Assessment",
            passingScore = passing,
            timeLimitMinutes = positiveNumber(obj, "timeLimitMinutes", path, bag),
            questions = poolOrEmpty(obj, path, bag),
        )
    }

    private fun validateCourse(obj: JsonObject, path: String, bag: ErrorBag): CourseDto {
        unknownFields(
            obj,
            setOf(
                "title", "subject", "description", "level", "emoji", "color", "tags",
                "isSTEM", "needsEquations", "needsGraphs", "objectives",
                "estimatedMinutes", "sources", "modules", "finalExam", "linkedDeckIds",
            ),
            path, bag,
        )
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        val sources = mutableListOf<SourceDto>()
        (obj["sources"] as? JsonArray)?.forEachIndexed { i, el ->
            val sPath = "$path.sources[$i]"
            val source = el as? JsonObject
            if (source == null) {
                if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, sPath, "Source must be an object.")
            } else {
                unknownFields(source, setOf("id", "title", "content"), sPath, bag)
                sources += SourceDto(
                    id = optString(source, "id", sPath, bag, maxLen = 500),
                    title = optString(source, "title", sPath, bag, maxLen = 500) ?: "Reference",
                    content = optString(source, "content", sPath, bag, maxLen = 200_000) ?: "",
                )
            }
        }
        if (obj["sources"] != null && obj["sources"] !is JsonArray && obj["sources"] !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.sources", "'sources' must be an array.")
        }

        val modules = mutableListOf<CourseModuleDto>()
        val rawModules = obj["modules"]
        val moduleArr = rawModules as? JsonArray
        if (moduleArr == null) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.modules", "A course needs a modules array.")
        } else {
            if (moduleArr.isEmpty()) {
                bag.err(ContractCodes.MIN_ITEMS, "$path.modules", "A course needs at least one module.")
            }
            moduleArr.forEachIndexed { i, el ->
                val mPath = "$path.modules[$i]"
                val module = el as? JsonObject
                if (module == null) {
                    if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, mPath, "Course module must be an object.")
                } else {
                    modules += validateCourseModule(module, mPath, bag)
                }
            }
        }
        checkDuplicateIds(
            modules.mapIndexed { i, m -> m.id to "$path.modules[$i].id" },
            ContractCodes.DUPLICATE_ID, bag, "course module",
        )

        val finalExam = (obj["finalExam"] as? JsonObject)?.let {
            validateAssessment(it, "$path.finalExam", bag)
        }
        if (obj["finalExam"] != null && finalExam == null && obj["finalExam"] !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.finalExam", "'finalExam' must be an object.")
        }

        return CourseDto(
            title = title,
            subject = optString(obj, "subject", path, bag) ?: "General",
            description = optString(obj, "description", path, bag, maxLen = 10_000),
            level = optString(obj, "level", path, bag, maxLen = 500),
            emoji = optString(obj, "emoji", path, bag, maxLen = 100),
            color = optString(obj, "color", path, bag, maxLen = 100),
            tags = stringList(obj, "tags", path, bag, maxItems = 100, maxLen = 200),
            isSTEM = optBool(obj, "isSTEM", path, bag),
            needsEquations = optBool(obj, "needsEquations", path, bag),
            needsGraphs = optBool(obj, "needsGraphs", path, bag),
            objectives = stringList(obj, "objectives", path, bag, maxItems = 500, maxLen = 5_000),
            estimatedMinutes = positiveNumber(obj, "estimatedMinutes", path, bag),
            sources = sources,
            modules = modules,
            finalExam = finalExam,
            linkedDeckIds = stringList(obj, "linkedDeckIds", path, bag, maxItems = 1_000, maxLen = 500),
        )
    }

    private fun validateCourseModule(
        obj: JsonObject, path: String, bag: ErrorBag,
    ): CourseModuleDto {
        unknownFields(
            obj,
            setOf("id", "title", "summary", "objectives", "lessons", "quiz", "linkedDeckIds"),
            path, bag,
        )
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        val lessons = mutableListOf<LessonDto>()
        val rawLessons = obj["lessons"]
        val lessonArr = rawLessons as? JsonArray
        if (lessonArr == null) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.lessons", "A course module needs a lessons array.")
        } else {
            if (lessonArr.isEmpty()) {
                bag.err(ContractCodes.MIN_ITEMS, "$path.lessons", "A course module needs at least one lesson.")
            }
            lessonArr.forEachIndexed { i, el ->
                val lPath = "$path.lessons[$i]"
                val lesson = el as? JsonObject
                if (lesson == null) {
                    if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, lPath, "Lesson must be an object.")
                } else {
                    lessons += validateLesson(lesson, lPath, bag)
                }
            }
        }
        checkDuplicateIds(
            lessons.mapIndexed { i, l -> l.id to "$path.lessons[$i].id" },
            ContractCodes.DUPLICATE_ID, bag, "lesson",
        )
        val quiz = (obj["quiz"] as? JsonObject)?.let { validateAssessment(it, "$path.quiz", bag) }
        if (obj["quiz"] != null && quiz == null && obj["quiz"] !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.quiz", "'quiz' must be an object.")
        }
        return CourseModuleDto(
            id = optString(obj, "id", path, bag, maxLen = 500),
            title = title,
            summary = optString(obj, "summary", path, bag, maxLen = 10_000),
            objectives = stringList(obj, "objectives", path, bag, maxItems = 500, maxLen = 5_000),
            lessons = lessons,
            quiz = quiz,
            linkedDeckIds = stringList(obj, "linkedDeckIds", path, bag, maxItems = 1_000, maxLen = 500),
        )
    }

    private fun validateLesson(obj: JsonObject, path: String, bag: ErrorBag): LessonDto {
        unknownFields(
            obj,
            setOf(
                "id", "title", "summary", "objectives", "estimatedMinutes",
                "blocks", "questions", "linkedDeckIds",
            ),
            path, bag,
        )
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        val questions = poolOrEmpty(obj, path, bag)
        val blocks = blocksOrEmpty(obj, path, bag, questions)
        return LessonDto(
            id = optString(obj, "id", path, bag, maxLen = 500),
            title = title,
            summary = optString(obj, "summary", path, bag, maxLen = 10_000),
            objectives = stringList(obj, "objectives", path, bag, maxItems = 500, maxLen = 5_000),
            estimatedMinutes = positiveNumber(obj, "estimatedMinutes", path, bag),
            blocks = blocks,
            questions = questions,
            linkedDeckIds = stringList(obj, "linkedDeckIds", path, bag, maxItems = 1_000, maxLen = 500),
        )
    }

    private fun validateCheatSheet(obj: JsonObject, path: String, bag: ErrorBag): CheatSheetDto {
        unknownFields(obj, setOf("title", "subject", "color", "sections"), path, bag)
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        val sections = mutableListOf<CheatSectionDto>()
        val rawSections = obj["sections"]
        val sectionArr = rawSections as? JsonArray
        if (sectionArr == null) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.sections", "A cheat sheet needs a sections array.")
        } else {
            if (sectionArr.isEmpty()) {
                bag.err(ContractCodes.MIN_ITEMS, "$path.sections", "A cheat sheet needs at least one section.")
            }
            if (sectionArr.size > 20) {
                bag.err(ContractCodes.MAX_ITEMS, "$path.sections", "Cheat-sheet cap is 20 sections; strict import never trims.")
            }
            sectionArr.forEachIndexed { i, el ->
                val sPath = "$path.sections[$i]"
                val section = el as? JsonObject
                if (section == null) {
                    if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, sPath, "Section must be an object.")
                    return@forEachIndexed
                }
                unknownFields(section, setOf("id", "title", "points"), sPath, bag)
                val points = mutableListOf<String>()
                val rawPoints = section["points"]
                val pointArr = rawPoints as? JsonArray
                if (pointArr == null) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$sPath.points", "A section needs a points array.")
                } else {
                    if (pointArr.size > 15) {
                        bag.err(ContractCodes.MAX_ITEMS, "$sPath.points", "Cheat-sheet cap is 15 points per section.")
                    }
                    pointArr.forEachIndexed { j, point ->
                        val pPath = "$sPath.points[$j]"
                        val text = point.asStringOrNull()
                        if (text != null) {
                            if (text.isBlank()) {
                                bag.err(ContractCodes.REQUIRED_FIELD, pPath, "Point must not be blank.")
                            }
                            points += text
                        } else {
                            val pointObj = point as? JsonObject
                            if (pointObj == null) {
                                if (point !is JsonNull) {
                                    bag.err(ContractCodes.TYPE_MISMATCH, pPath, "Point must be a string or {text} object.")
                                }
                            } else {
                                unknownFields(pointObj, setOf("id", "text"), pPath, bag)
                                reqString(pointObj, "text", pPath, bag)?.let { points += it }
                            }
                        }
                    }
                }
                sections += CheatSectionDto(
                    id = optString(section, "id", sPath, bag, maxLen = 500),
                    title = reqString(section, "title", sPath, bag, maxLen = 500) ?: "",
                    points = points,
                )
            }
        }
        checkDuplicateIds(
            sections.mapIndexed { i, s -> s.id to "$path.sections[$i].id" },
            ContractCodes.DUPLICATE_ID, bag, "cheat-sheet section",
        )
        return CheatSheetDto(
            title = title,
            subject = optString(obj, "subject", path, bag) ?: "General",
            color = optString(obj, "color", path, bag, maxLen = 100),
            sections = sections,
        )
    }
}
