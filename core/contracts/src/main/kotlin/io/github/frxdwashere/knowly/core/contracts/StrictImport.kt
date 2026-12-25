package io.github.frxdwashere.knowly.core.contracts

import io.github.frxdwashere.knowly.core.model.DeckWireRoute
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Strict structured import: deck / question-pack / module / course /
 * cheat-sheet JSON. All-or-nothing, collects errors (bounded, with an
 * explicit truncation marker), never throws. Rules frozen in P0-05:
 * recursive null hunt, unknown and cross-type fields are errors at every
 * nesting level (block `content` internals and `learningPath` included),
 * highlightedText must be a list of exact case-sensitive substrings of
 * its own block, tutor.whyCorrect only on multiple-choice /
 * multiple-select / true-false with complete whyWrong coverage (errors,
 * not warnings), word-bank placeholder count == blanks with >= 2
 * distractors, checkpoint questionId resolves exactly once in its own
 * pool, duplicate ids/text/JSON keys are errors.
 *
 * Caps are resource bounds, not just validation errors: collections stop
 * being iterated/accumulated past their cap, container and total
 * question/block budgets bound the whole file, checkpoint and highlight
 * checks are linear-time, and error accumulation is capped. Callers
 * should still enforce the byte cap while reading the file (see
 * [parse] ByteArray overload) instead of materialising an unbounded
 * String first.
 */
object StrictImportParser {

    private const val MAX_BYTES = 50L * 1024 * 1024
    private const val MAX_DEPTH = 64
    private const val MAX_NODES = 2_000_000
    private const val MAX_QUESTIONS_PER_POOL = 10_000
    private const val MAX_BLOCKS_PER_CONTAINER = 2_000
    private const val MAX_TOTAL_QUESTIONS = 20_000
    private const val MAX_TOTAL_BLOCKS = 20_000
    private const val MAX_COURSE_MODULES = 200
    private const val MAX_LESSONS_PER_MODULE = 200
    private const val MAX_TOTAL_LESSONS = 1_000
    private const val MAX_SOURCES = 200
    private const val MAX_WHYWRONG = 50
    private const val MAX_HIGHLIGHTS = 50
    private const val MAX_HIGHLIGHT_CHARS = 1_000
    private const val MAX_CONTENT_ENTRIES = 500
    private const val MAX_CONTENT_ROWS = 500
    private const val MAX_TABLE_CELLS = 50
    private const val MAX_PATH_STAGES = 100
    private const val MAX_PATH_ACTIVITIES = 100
    private const val MAX_PATH_REFS = 50_000
    private const val MAX_SELECTION_ITEMS = 500

    /** Whole-file work budget shared across nested containers. */
    private class Budget(val lenientTutor: Boolean = false) {
        var questions = 0
        var blocks = 0
        var lessons = 0
        var budgetErrorReported = false

        /**
         * Consume up to [count] of a total cap; returns how many may be
         * validated (0 when exhausted, with one MAX_ITEMS error). Work
         * therefore stops at the cap, never past it.
         */
        fun consume(kind: String, count: Int, path: String, bag: ErrorBag): Int {
            val (used, cap) = when (kind) {
                "questions" -> questions to MAX_TOTAL_QUESTIONS
                "blocks" -> blocks to MAX_TOTAL_BLOCKS
                else -> lessons to MAX_TOTAL_LESSONS
            }
            val allowed = minOf(count, cap - used).coerceAtLeast(0)
            if (allowed < count && !budgetErrorReported) {
                budgetErrorReported = true
                bag.err(
                    ContractCodes.MAX_ITEMS, path,
                    "File exceeds the total $kind cap ($cap); refusing to validate further containers.",
                )
            }
            when (kind) {
                "questions" -> questions += allowed
                "blocks" -> blocks += allowed
                else -> lessons += allowed
            }
            return allowed
        }
    }

    /**
     * Byte entry point: the size cap is checked on the raw bytes before
     * any decoding, so callers reading a file can hand over at most
     * cap+1 bytes and never materialise an oversized String.
     */
    fun parse(bytes: ByteArray): StrictImportResult {
        if (bytes.size > MAX_BYTES) {
            val bag = ErrorBag()
            bag.err(ContractCodes.SIZE_CAP, "$", "File exceeds the 50 MB import cap.")
            return StrictImportResult(null, report = bag.report())
        }
        return parse(String(bytes, Charsets.UTF_8))
    }

    fun parse(text: String): StrictImportResult = parseInternal(text, lenientTutor = false)

    /**
     * Lenient-tutor variant backing [LenientImportParser]: identical to
     * strict except tutor-coverage defects (missing whyCorrect, incomplete
     * / stale / duplicate whyWrong) are warnings, not errors. Every other
     * strict rule still errors. Generator validation must use [parse].
     */
    internal fun parseLenientTutor(text: String): StrictImportResult =
        parseInternal(text, lenientTutor = true)

    private fun parseInternal(text: String, lenientTutor: Boolean): StrictImportResult {
        val bag = ErrorBag()
        // Byte-accurate cap (UTF-16 length understates multi-byte text),
        // measured without copying the string into a byte array.
        if (JsonSupport.utf8LengthUpTo(text, MAX_BYTES) > MAX_BYTES) {
            bag.err(ContractCodes.SIZE_CAP, "$", "File exceeds the 50 MB import cap.")
            return StrictImportResult(null, report = bag.report())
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
            return StrictImportResult(null, report = bag.report())
        }
        val scan = JsonSupport.scanTree(root, MAX_DEPTH, MAX_NODES)
        if (scan.depthExceeded) {
            bag.err(ContractCodes.DEPTH_CAP, "$", "JSON nesting exceeds $MAX_DEPTH levels.")
            return StrictImportResult(null, report = bag.report())
        }
        if (scan.nodeBudgetExceeded) {
            bag.err(
                ContractCodes.NODE_CAP, "$",
                "File has more than $MAX_NODES JSON values; refusing to validate it.",
            )
            return StrictImportResult(null, report = bag.report())
        }
        JsonSupport.huntNulls(root, bag)
        return try {
            dispatch(root, bag, Budget(lenientTutor))
        } catch (e: Exception) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$", "Import could not be validated: ${e.message}")
            StrictImportResult(null, report = bag.report())
        } catch (e: StackOverflowError) {
            bag.err(ContractCodes.DEPTH_CAP, "$", "JSON nesting is too deep.")
            StrictImportResult(null, report = bag.report())
        }
    }

    private fun dispatch(root: JsonElement, bag: ErrorBag, budget: Budget): StrictImportResult {
        if (root is JsonArray) {
            val pool = validatePool(root, "$", bag, budget, requireNonEmpty = true)
            val deck = DeckDto(
                title = "Imported Deck",
                questions = pool.questions,
                preservedExamQuestions = pool.preservedExamQuestions,
            )
            return finish(ImportKind.QUESTION_PACK, bag, deck = deck)
        }
        val obj = root as? JsonObject
        if (obj == null) {
            bag.err(ContractCodes.UNKNOWN_IMPORT_KIND, "$", "Expected a deck, pack, module, course or cheat-sheet object.")
            return StrictImportResult(null, report = bag.report())
        }
        // Web multi-select bulk export (PR #97):
        // {"format":"knowly-selection-export","kind":"deck","items":[…]}.
        // Web exports it but its own import-detect does not recognise
        // it yet; Android imports it all-or-nothing like any file.
        if (obj.stringOrNull("format") == "knowly-selection-export") {
            return dispatchSelection(obj, bag, budget)
        }
        // Listed wrapper repair: {"module": {...}} etc., one level.
        for ((key, kind) in listOf(
            "module" to ImportKind.MODULE, "course" to ImportKind.COURSE,
            "cheatSheet" to ImportKind.CHEAT_SHEET, "deck" to ImportKind.DECK,
            "exam" to ImportKind.EXAM,
        )) {
            val inner = obj[key] as? JsonObject
            if (inner != null && obj.size == 1) {
                bag.warn(ContractCodes.WRAPPER_UNWRAPPED, "$.$key", "Unwrapped {$key: …} envelope.")
                return dispatchKind(kind, inner, "$.$key", bag, budget)
            }
        }
        val kind = when {
            obj["modules"] is JsonArray -> ImportKind.COURSE
            obj["blocks"] is JsonArray -> ImportKind.MODULE
            // Proper Exams before cheat sheets: both carry sections[],
            // but exam sections hold questions[] (web PR #94).
            ExamImportParser.looksLikeExam(obj) -> ImportKind.EXAM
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
        return dispatchKind(kind, obj, "$", bag, budget)
    }

    private fun dispatchKind(
        kind: ImportKind, obj: JsonObject, path: String, bag: ErrorBag, budget: Budget,
    ): StrictImportResult = when (kind) {
        ImportKind.DECK -> finish(kind, bag, deck = validateDeck(obj, path, bag, budget))
        ImportKind.QUESTION_PACK -> finish(kind, bag, deck = validatePack(obj, path, bag, budget))
        ImportKind.MODULE -> finish(kind, bag, module = validateModule(obj, path, bag, budget))
        ImportKind.COURSE -> finish(kind, bag, course = validateCourse(obj, path, bag, budget))
        ImportKind.CHEAT_SHEET -> finish(kind, bag, cheatSheet = validateCheatSheet(obj, path, bag))
        ImportKind.EXAM -> finish(
            kind, bag, exam = ExamImportParser.parseRoot(obj, path, bag),
        )
        // Selection entries never nest: dispatchSelection validates
        // each entry through its declared single-item kind.
        ImportKind.SELECTION -> {
            bag.err(
                ContractCodes.UNKNOWN_IMPORT_KIND, path,
                "A selection export cannot contain another selection export.",
            )
            StrictImportResult(kind, report = bag.report())
        }
    }

    /**
     * Web selection decks are stored-shape (exportableDeck): they
     * carry identity/progress/private fields the authored-deck
     * validator rightly rejects. Drop exactly those known keys —
     * progress and notes never import — and warn; anything else
     * unknown still errors in validateDeck.
     */
    private fun stripStoredDeckFields(
        obj: JsonObject, path: String, bag: ErrorBag,
    ): JsonObject {
        val storedOnly = setOf(
            "id", "color", "labelIds", "createdAt", "lastStudiedAt",
            "favorite", "masteredIds", "bookmarks", "notes", "srs",
            "suspended", "linkedModuleIds", "archived",
        )
        val present = obj.keys intersect storedOnly
        if (present.isEmpty()) return obj
        bag.warn(
            ContractCodes.ENTRY_DROPPED, path,
            "Stored deck fields not imported: " +
                present.sorted().joinToString(", ") + ".",
        )
        return JsonObject(obj.filterKeys { it !in storedOnly })
    }

    private fun dispatchSelection(
        obj: JsonObject, bag: ErrorBag, budget: Budget,
    ): StrictImportResult {
        unknownFields(obj, setOf("format", "kind", "items"), "$", bag)
        val kindName = obj.stringOrNull("kind")
        val kind = when (kindName) {
            "deck" -> ImportKind.DECK
            "course" -> ImportKind.COURSE
            "module" -> ImportKind.MODULE
            "cheat-sheet" -> ImportKind.CHEAT_SHEET
            "exam" -> ImportKind.EXAM
            "notebook" -> {
                bag.err(
                    ContractCodes.UNKNOWN_IMPORT_KIND, "$.kind",
                    "Notebook selection exports import from Notes, " +
                        "not the library importer.",
                )
                null
            }
            else -> {
                bag.err(
                    ContractCodes.UNKNOWN_IMPORT_KIND, "$.kind",
                    "Selection export kind must be deck, course, " +
                        "module, cheat-sheet or exam.",
                )
                null
            }
        }
        val items = obj["items"] as? JsonArray
        if (items == null || items.isEmpty()) {
            bag.err(
                ContractCodes.REQUIRED_FIELD, "$.items",
                "Selection export needs a non-empty items list.",
            )
        } else if (items.size > MAX_SELECTION_ITEMS) {
            bag.err(
                ContractCodes.MAX_ITEMS, "$.items",
                "Selection export has more than $MAX_SELECTION_ITEMS items.",
            )
        }
        if (kind == null || items == null || items.isEmpty() ||
            items.size > MAX_SELECTION_ITEMS
        ) {
            return StrictImportResult(
                ImportKind.SELECTION, selectionKind = kindName,
                report = bag.report(),
            )
        }
        val results = ArrayList<StrictImportResult>(items.size)
        for ((index, item) in items.withIndex()) {
            val path = "$.items[$index]"
            val itemObj = item as? JsonObject
            if (itemObj == null) {
                bag.err(
                    ContractCodes.TYPE_MISMATCH, path,
                    "Selection item must be an object.",
                )
                continue
            }
            // Validate directly into DTO slots: the shared bag makes
            // the whole file all-or-nothing, so per-item finish()
            // validity (which reads the shared bag) must not drop
            // later items' DTOs or mask earlier errors.
            results += when (kind) {
                ImportKind.DECK -> StrictImportResult(
                    kind,
                    deck = validateDeck(
                        stripStoredDeckFields(itemObj, path, bag),
                        path, bag, budget,
                    ),
                    report = ValidationReport(),
                )
                ImportKind.MODULE -> StrictImportResult(
                    kind, module = validateModule(itemObj, path, bag, budget),
                    report = ValidationReport(),
                )
                ImportKind.COURSE -> StrictImportResult(
                    kind, course = validateCourse(itemObj, path, bag, budget),
                    report = ValidationReport(),
                )
                ImportKind.CHEAT_SHEET -> StrictImportResult(
                    kind, cheatSheet = validateCheatSheet(itemObj, path, bag),
                    report = ValidationReport(),
                )
                ImportKind.EXAM -> StrictImportResult(
                    kind, exam = ExamImportParser.parseRoot(itemObj, path, bag),
                    report = ValidationReport(),
                )
                else -> StrictImportResult(kind, report = ValidationReport())
            }
            if (bag.saturated) break
        }
        val report = bag.report()
        return if (report.isValid) {
            StrictImportResult(
                ImportKind.SELECTION, items = results,
                selectionKind = kindName, report = report,
            )
        } else {
            StrictImportResult(
                ImportKind.SELECTION, selectionKind = kindName,
                report = report,
            )
        }
    }

    private fun finish(
        kind: ImportKind, bag: ErrorBag,
        deck: DeckDto? = null, module: ModuleDto? = null,
        course: CourseDto? = null, cheatSheet: CheatSheetDto? = null,
        exam: io.github.frxdwashere.knowly.core.model.Exam? = null,
    ): StrictImportResult {
        val report = bag.report()
        return if (report.isValid) {
            StrictImportResult(
                kind, deck, module, course, cheatSheet, exam,
                report = report,
            )
        } else {
            StrictImportResult(kind, report = report)
        }
    }

    // ------------------------------------------------------------ helpers

    private fun unknownFields(
        obj: JsonObject, allowed: Set<String>, path: String, bag: ErrorBag,
    ) {
        var reported = 0
        for (key in obj.keys) {
            if (key !in allowed) {
                bag.err(
                    ContractCodes.UNKNOWN_FIELD, JsonSupport.child(path, key),
                    "Unknown field '${key.take(64)}'.",
                )
                // Bounded: a key flood cannot grow the report or the walk.
                if (++reported >= 50 || bag.saturated) break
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
        nonBlank: Boolean = false,
    ): String? {
        val raw = obj[key] ?: return null
        val value = raw.asStringOrNull()
        if (value == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key", "'$key' must be a string.")
            }
            return null
        }
        if (nonBlank && value.isBlank()) {
            bag.err(
                ContractCodes.REQUIRED_FIELD, "$path.$key",
                "'$key' must not be blank; delete the key instead of emptying it.",
            )
        }
        if (value.length > maxLen) {
            bag.err(ContractCodes.SIZE_CAP, "$path.$key", "'$key' exceeds $maxLen characters.")
        }
        return value
    }

    /** Optional id: absent is fine, present-but-blank is a generator bug. */
    private fun optId(obj: JsonObject, path: String, bag: ErrorBag): String? =
        optString(obj, "id", path, bag, maxLen = 500, nonBlank = true)?.takeIf { it.isNotBlank() }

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
        val out = ArrayList<String>(minOf(arr.size, maxItems))
        // Cap is a resource bound: entries past it are never iterated.
        for (i in 0 until minOf(arr.size, maxItems)) {
            val el = arr[i]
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

    /**
     * One pool split by regime: nine-type DTOs + exam-grade raw.
     * [authoredIds] is the full authored pool by position (native
     * and exam-grade interleaved; null where a question authored
     * no id or failed validation), so references into the pool —
     * learning-path indices and ids — resolve against every
     * question the file authored, not the native nine alone.
     */
    private data class PoolResult(
        val questions: List<QuestionDto> = emptyList(),
        val preservedExamQuestions: List<JsonObject> = emptyList(),
        val authoredIds: List<String?> = emptyList(),
    ) {
        val preservedIds: List<String>
            get() = preservedExamQuestions.mapNotNull {
                it.stringOrNull("id")?.takeIf { id -> id.isNotBlank() }
            }
    }

    private fun validatePool(
        arr: JsonArray, path: String, bag: ErrorBag, budget: Budget,
        requireNonEmpty: Boolean,
    ): PoolResult {
        if (arr.size > MAX_QUESTIONS_PER_POOL) {
            bag.err(ContractCodes.MAX_ITEMS, path, "Question pool has ${arr.size} questions; cap is $MAX_QUESTIONS_PER_POOL.")
        }
        if (requireNonEmpty && arr.isEmpty()) {
            bag.err(ContractCodes.MIN_ITEMS, path, "At least one question is required.")
        }
        // Caps stop work: never iterate or accumulate past the pool cap or
        // the whole-file question budget.
        val limit = budget.consume(
            "questions", minOf(arr.size, MAX_QUESTIONS_PER_POOL), path, bag,
        )
        val questions = ArrayList<QuestionDto>(limit)
        val preserved = ArrayList<JsonObject>()
        val indices = ArrayList<Int>(limit)
        val preservedIndices = ArrayList<Int>()
        for (i in 0 until limit) {
            if (bag.saturated) break
            val el = arr[i]
            val qPath = "$path[$i]"
            val obj = el as? JsonObject
            if (obj == null) {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, qPath, "Question must be an object.")
                }
            } else if (isExamGrade(obj)) {
                // Exam-grade types live in the preserved side
                // channel; they validate to the Proper Exam bar
                // and keep their authored id (checkpoint blocks
                // reference it), never a nine-type DTO. The raw
                // object carries its authored pool index under the
                // position-mirror key: the mapping layer's
                // normalizePreservedEntries already promotes that
                // mirror to the side-channel envelope `position`,
                // so first-import interleaving survives the split
                // with no consumer change. Added only after strict
                // validation — an authored file carrying the key
                // itself fails as an unknown exam-question field,
                // so the position cannot be spoofed.
                if (validatePreservedExamQuestion(obj, qPath, bag)) {
                    preserved += JsonObject(
                        obj + (
                            BackupParser.PRESERVED_POSITION_QUESTION_KEY to
                                JsonPrimitive(i)
                        ),
                    )
                    preservedIndices += i
                }
            } else {
                validateQuestion(obj, qPath, bag, budget.lenientTutor)?.let {
                    questions += it.copy(authoredPosition = i)
                    indices += i
                }
            }
        }
        checkDuplicateIds(
            questions.mapIndexed { n, q -> q.id to "$path[${indices[n]}].id" } +
                preserved.mapIndexed { n, q ->
                    q.stringOrNull("id") to
                        "$path[${preservedIndices[n]}].id"
                },
            ContractCodes.QUESTION_ID_DUPLICATE, bag, "question",
        )
        val seenText = mutableSetOf<String>()
        questions.forEachIndexed { n, q ->
            if (!seenText.add(JsonSupport.normalizeKey(q.question))) {
                bag.err(
                    ContractCodes.DUPLICATE_QUESTION_TEXT, "$path[${indices[n]}].question",
                    "Duplicate question text in the same pool.",
                )
            }
        }
        preserved.forEachIndexed { n, q ->
            val text = q.stringOrNull("question").orEmpty()
            if (text.isNotBlank() &&
                !seenText.add(JsonSupport.normalizeKey(text))
            ) {
                bag.err(
                    ContractCodes.DUPLICATE_QUESTION_TEXT,
                    "$path[${preservedIndices[n]}].question",
                    "Duplicate question text in the same pool.",
                )
            }
        }
        val authoredIds = MutableList<String?>(limit) { null }
        questions.forEachIndexed { n, q -> authoredIds[indices[n]] = q.id }
        preserved.forEachIndexed { n, q ->
            authoredIds[preservedIndices[n]] =
                q.stringOrNull("id")?.takeIf { it.isNotBlank() }
        }
        return PoolResult(questions, preserved, authoredIds)
    }

    private fun isExamGrade(obj: JsonObject): Boolean =
        obj.stringOrNull("type")
            ?.let { QuestionTypeRegistry.routeForWireName(it) } ==
            DeckWireRoute.PRESERVED_EXAM_GRADE

    /**
     * Strict validation for one preserved exam-grade question:
     * authored id required (checkpoint identity), then the same
     * one-question Proper Exam wrap sitting uses. Errors are
     * reported at [path]; the raw object is kept verbatim.
     */
    private fun validatePreservedExamQuestion(
        obj: JsonObject,
        path: String,
        bag: ErrorBag,
    ): Boolean {
        val id = obj.stringOrNull("id")?.takeIf { it.isNotBlank() }
        if (id == null) {
            bag.err(
                ContractCodes.REQUIRED_FIELD, "$path.id",
                "Exam-grade questions in a pool need an id; " +
                    "checkpoint blocks reference it.",
            )
            return false
        }
        val wrapped = buildJsonObject {
            put("title", "Preserved exam-grade question")
            putJsonArray("sections") {
                add(
                    buildJsonObject {
                        put("title", "Section A")
                        putJsonArray("questions") { add(obj) }
                    },
                )
            }
        }
        val result = ExamImportParser.parse(wrapped.toString())
        val parsed = result.exam?.questions?.firstOrNull()
        if (parsed == null || !parsed.type.examGrade) {
            val detail = result.report.errors.firstOrNull()?.message
                ?: "question does not validate"
            bag.err(
                ContractCodes.ENUM_VALUE, path,
                "Exam-grade question '$id' is invalid: $detail",
            )
            return false
        }
        return true
    }

    private fun validateQuestion(
        obj: JsonObject, path: String, bag: ErrorBag, lenientTutor: Boolean = false,
    ): QuestionDto? {
        unknownFields(obj, questionFields, path, bag)
        val typeName = reqString(obj, "type", path, bag)
        val type = typeName?.let { QuestionTypeRegistry.nativeFromWireName(it) }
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

        val id = optId(obj, path, bag)
        val question = reqString(obj, "question", path, bag) ?: ""
        val authoredAnswer = obj["answer"]?.asAnswerString()
        if (obj["answer"] != null && authoredAnswer == null && obj["answer"] !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.answer", "'answer' must be a string.")
        }
        if (authoredAnswer != null && authoredAnswer.length > 200_000) {
            bag.err(ContractCodes.SIZE_CAP, "$path.answer", "'answer' exceeds 200000 characters.")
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
                val optionSet = options.toSet()
                correctOptions.forEachIndexed { i, c ->
                    if (c !in optionSet) {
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
                // Authored options, when present, must be exactly the two
                // gradeable sides — ["yes","no"] would import as an
                // unpassable question (grading compares "true"/"false").
                if ("options" in obj && options.toSet() != setOf("true", "false")) {
                    bag.err(
                        ContractCodes.ENUM_VALUE, "$path.options",
                        "True/false options must be exactly [\"true\", \"false\"] when present.",
                    )
                }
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
                        bag.err(
                            ContractCodes.WORDBANK_FEW_DISTRACTORS, "$path.wordBank",
                            "Word bank needs at least 2 distractor words beyond the blanks (P0-05).",
                        )
                    }
                }
                canonical = blanks.joinToString(" | ")
                checkAnswerConflict(authoredAnswer, canonical, path, bag)
            }
        }

        // Tutor coverage is an ERROR in strict import (P0-05 R-1 frozen):
        // generated decks missing tutor explanations must not import as
        // valid. Every incorrect option exactly once, by exact content;
        // stale, duplicate and correct-option entries are errors too.
        if (type in setOf(
                QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT, QuestionType.TRUE_FALSE,
            )
        ) {
            // Lenient import (existing content) downgrades tutor-coverage
            // defects to warnings: the question imports without the tutor
            // explanation instead of the whole file being refused. Strict
            // generator validation keeps them as errors (P0-05).
            fun tutorIssue(code: String, issuePath: String, message: String) {
                if (lenientTutor) {
                    bag.warn(code, issuePath, "$message Imported without it (lenient repair).")
                } else {
                    bag.err(code, issuePath, message)
                }
            }
            if (tutor?.whyCorrect.isNullOrBlank()) {
                tutorIssue(
                    ContractCodes.WHYCORRECT_MISSING, "$path.tutor.whyCorrect",
                    "MC/MS/TF questions need a non-blank tutor.whyCorrect explanation.",
                )
            }
            val correctSet = when (type) {
                QuestionType.MULTIPLE_CHOICE -> setOfNotNull(authoredAnswer)
                QuestionType.MULTIPLE_SELECT -> correctOptions.toSet()
                else -> setOf(canonical)
            }
            val incorrect = when (type) {
                QuestionType.TRUE_FALSE ->
                    listOf(if (canonical == "true") "false" else "true")
                else -> options.filter { it !in correctSet }
            }
            // TF sides match case-insensitively ("False" explains "false");
            // MC/MS options match by exact content, never by position.
            fun keyOf(option: String): String =
                if (type == QuestionType.TRUE_FALSE) option.trim().lowercase() else option
            val incorrectKeys = incorrect.map { keyOf(it) }.toSet()
            val correctKeys = correctSet.map { keyOf(it) }.toSet()
            val coveredKeys = mutableSetOf<String>()
            tutor?.whyWrong?.forEachIndexed { i, entry ->
                val ePath = "$path.tutor.whyWrong[$i].option"
                val key = keyOf(entry.option)
                when {
                    key in correctKeys -> tutorIssue(
                        ContractCodes.WHYWRONG_CORRECT_OPTION, ePath,
                        "whyWrong explains the correct option '${entry.option.take(64)}'; " +
                            "it must explain an incorrect option.",
                    )
                    key !in incorrectKeys -> tutorIssue(
                        ContractCodes.WHYWRONG_STALE, ePath,
                        "whyWrong option '${entry.option.take(64)}' is not an incorrect option " +
                            "of this question (stale entry).",
                    )
                    !coveredKeys.add(key) -> tutorIssue(
                        ContractCodes.WHYWRONG_DUPLICATE, ePath,
                        "Duplicate whyWrong entry for '${entry.option.take(64)}'.",
                    )
                }
            }
            val uncovered = incorrect.filter { keyOf(it) !in coveredKeys }
            if (uncovered.isNotEmpty()) {
                tutorIssue(
                    ContractCodes.WHYWRONG_INCOMPLETE, "$path.tutor.whyWrong",
                    "Missing whyWrong for: ${uncovered.joinToString(", ") { it.take(64) }}.",
                )
            }
        }

        return QuestionDto(
            id = id,
            type = type,
            question = question,
            answer = canonical,
            difficulty = difficulty,
            // TF presentation order is fixed True-then-False.
            options = if (type == QuestionType.TRUE_FALSE) listOf("true", "false") else options,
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
        val out = ArrayList<MatchPairDto>(minOf(arr.size, 500))
        for (i in 0 until minOf(arr.size, 500)) {
            val el = arr[i]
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
                if (arr.size > MAX_WHYWRONG) {
                    bag.err(
                        ContractCodes.MAX_ITEMS, "$tPath.whyWrong",
                        "whyWrong has ${arr.size} entries; cap is $MAX_WHYWRONG.",
                    )
                }
                for (i in 0 until minOf(arr.size, MAX_WHYWRONG)) {
                    val el = arr[i]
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
            simple = optString(tutor, "simple", tPath, bag, nonBlank = true),
            whyCorrect = optString(tutor, "whyCorrect", tPath, bag, nonBlank = true),
            mnemonic = optString(tutor, "mnemonic", tPath, bag, nonBlank = true),
            example = optString(tutor, "example", tPath, bag, nonBlank = true),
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
        arr: JsonArray, path: String, bag: ErrorBag, budget: Budget,
        pool: PoolResult,
    ): List<BlockDto> {
        if (arr.size > MAX_BLOCKS_PER_CONTAINER) {
            bag.err(
                ContractCodes.MAX_ITEMS, path,
                "Block count ${arr.size} exceeds cap $MAX_BLOCKS_PER_CONTAINER.",
            )
        }
        val limit = budget.consume(
            "blocks", minOf(arr.size, MAX_BLOCKS_PER_CONTAINER), path, bag,
        )
        // Checkpoint resolution is a map lookup, never a pool scan per
        // block (2000 blocks x 10000 questions was quadratic).
        val poolIdCounts = HashMap<String, Int>()
        for (question in pool.questions) {
            val qid = question.id ?: continue
            poolIdCounts[qid] = (poolIdCounts[qid] ?: 0) + 1
        }
        for (qid in pool.preservedIds) {
            poolIdCounts[qid] = (poolIdCounts[qid] ?: 0) + 1
        }
        val blocks = ArrayList<BlockDto>(limit)
        val indices = ArrayList<Int>(limit)
        for (i in 0 until limit) {
            if (bag.saturated) break
            val el = arr[i]
            val bPath = "$path[$i]"
            val obj = el as? JsonObject
            if (obj == null) {
                if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, bPath, "Block must be an object.")
            } else {
                validateBlock(obj, bPath, bag, poolIdCounts)?.let {
                    blocks += it
                    indices += i
                }
            }
        }
        checkDuplicateIds(
            blocks.mapIndexed { n, b -> b.id to "$path[${indices[n]}].id" },
            ContractCodes.BLOCK_ID_DUPLICATE, bag, "block",
        )
        return blocks
    }

    private fun validateBlock(
        obj: JsonObject, path: String, bag: ErrorBag, poolIdCounts: Map<String, Int>,
    ): BlockDto? {
        val type = reqString(obj, "type", path, bag) ?: return null
        if (type !in coreBlockTypes && type !in structuredBlockTypes) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.type", "Unknown block type '$type'.")
            return null
        }
        val allowed = blockAllowedFields(type)
        val knownBlockFields = setOf(
            "id", "type", "markdown", "highlightedText", "tone", "title",
            "url", "alt", "caption", "questionId", "deckId", "content",
        )
        var reportedBlockFields = 0
        for (key in obj.keys) {
            if (key !in allowed) {
                // highlightedText gets its dedicated code below.
                if (key == "highlightedText") continue
                if (key in knownBlockFields) {
                    bag.err(
                        ContractCodes.CROSS_TYPE_FIELD, JsonSupport.child(path, key),
                        "'$key' does not belong on a $type block; delete the key.",
                    )
                } else {
                    bag.err(
                        ContractCodes.UNKNOWN_FIELD, JsonSupport.child(path, key),
                        "Unknown field '${key.take(64)}'.",
                    )
                }
                if (++reportedBlockFields >= 50 || bag.saturated) break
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
                    val matches = poolIdCounts[qid] ?: 0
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
            id = optId(obj, path, bag),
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
            bag.warn(ContractCodes.HIGHLIGHT_EMPTY, "$path.highlightedText", "Empty highlightedText; omit the key instead.")
            return emptyList()
        }
        if (arr.size > MAX_HIGHLIGHTS) {
            bag.err(
                ContractCodes.MAX_ITEMS, "$path.highlightedText",
                "highlightedText has ${arr.size} entries; cap is $MAX_HIGHLIGHTS.",
            )
        } else if (arr.size > 4) {
            bag.warn(ContractCodes.HIGHLIGHT_MANY, "$path.highlightedText", "More than 4 highlights on one block.")
        }
        val out = mutableListOf<String>()
        val outIndices = mutableListOf<Int>()
        val seen = mutableSetOf<String>()
        // Cap stops work: entries past it are never iterated, and the
        // substring check below is one linear pass over the markdown
        // (Aho-Corasick), not a contains() scan per entry.
        for (i in 0 until minOf(arr.size, MAX_HIGHLIGHTS)) {
            val el = arr[i]
            val ePath = "$path.highlightedText[$i]"
            val entry = el.asStringOrNull()
            if (entry == null) {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, ePath, "Highlight entry must be a string.")
                }
                continue
            }
            if (entry.isBlank()) {
                bag.err(ContractCodes.REQUIRED_FIELD, ePath, "Highlight entry must not be blank.")
                continue
            }
            if (entry.length > MAX_HIGHLIGHT_CHARS) {
                bag.err(
                    ContractCodes.SIZE_CAP, ePath,
                    "Highlight entry exceeds $MAX_HIGHLIGHT_CHARS characters.",
                )
                continue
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
            out += entry
            outIndices += i
        }
        // Exact, case-sensitive substring of its OWN block's markdown.
        val present = JsonSupport.patternsPresent(markdown, out)
        out.forEachIndexed { i, _ ->
            if (!present[i]) {
                bag.err(
                    ContractCodes.HIGHLIGHT_NOT_SUBSTRING, "$path.highlightedText[${outIndices[i]}]",
                    "Highlight is not an exact substring of this block's markdown.",
                )
            }
        }
        return out
    }

    /**
     * Structured block payloads, strict at every nesting level (P0-05 §3):
     * unknown/cross-type fields, wrong types, blank required strings,
     * out-of-range numbers and malformed nested entries are all errors
     * with paths — nothing is silently skipped.
     */
    private fun validateContent(
        type: String, content: JsonObject, path: String, bag: ErrorBag,
    ) {
        val (allowed, required) = contentFields[type] ?: return
        val knownAnywhere = contentFields.values.flatMap { it.first }.toSet()
        var reported = 0
        for (key in content.keys) {
            if (key !in allowed) {
                val code = if (key in knownAnywhere) {
                    ContractCodes.CROSS_TYPE_FIELD
                } else {
                    ContractCodes.UNKNOWN_FIELD
                }
                bag.err(
                    code, JsonSupport.child(path, key),
                    "'${key.take(64)}' does not belong in $type content; delete the key.",
                )
                if (++reported >= 50 || bag.saturated) break
            }
        }
        for (key in required) {
            if (key !in content) {
                bag.err(ContractCodes.REQUIRED_FIELD, "$path.$key", "$type content needs '$key'.")
            }
        }
        when (type) {
            "timeline" -> validateObjectArray(
                content, "events", path, bag,
                allowed = setOf("date", "label", "detail"),
                requiredStrings = setOf("date", "label"),
                optionalStrings = setOf("detail"),
                minItems = 2,
            )
            "worked-problem" -> {
                reqString(content, "problem", path, bag)
                optString(content, "hint", path, bag, nonBlank = true)
                optString(content, "answer", path, bag, nonBlank = true)
                validateObjectArray(
                    content, "steps", path, bag,
                    allowed = setOf("title", "body"),
                    requiredStrings = setOf("body"),
                    optionalStrings = setOf("title"),
                    minItems = 1,
                )
            }
            "comparison-table" -> validateComparisonTable(content, path, bag)
            "flowchart" -> {
                val steps = validateObjectArray(
                    content, "steps", path, bag,
                    allowed = setOf("label", "kind", "detail", "branch"),
                    requiredStrings = setOf("label"),
                    optionalStrings = setOf("detail", "branch"),
                    minItems = 1,
                )
                steps.forEachIndexed { i, step ->
                    val kind = optString(step, "kind", "$path.steps[$i]", bag, nonBlank = true)
                    if (kind != null && kind !in setOf("start", "step", "decision", "end")) {
                        bag.err(
                            ContractCodes.ENUM_VALUE, "$path.steps[$i].kind",
                            "Unknown flowchart step kind '${kind.take(64)}'.",
                        )
                    }
                    if (kind == "decision" && step.stringOrNull("branch").isNullOrBlank()) {
                        bag.warn(
                            ContractCodes.FLOWCHART_BRANCH_MISSING, "$path.steps[$i].branch",
                            "Decision step should say what each branch means.",
                        )
                    }
                }
            }
            "chart" -> validateChart(content, path, bag)
            "reading-passage" -> {
                val passage = reqString(content, "passage", path, bag, maxLen = 200_000)
                val lineOffset = content["lineOffset"]
                if (lineOffset != null) {
                    val n = lineOffset.asStrictDoubleOrNull()
                    if (n == null || n % 1.0 != 0.0 || n < 0 || n > 1_000_000) {
                        if (lineOffset !is JsonNull) {
                            bag.err(
                                ContractCodes.ENUM_VALUE, "$path.lineOffset",
                                "lineOffset must be an integer >= 0.",
                            )
                        }
                    }
                }
                val lineCount = passage?.count { it == '\n' }?.plus(1) ?: 0
                validateChoiceQuestions(
                    content, path, bag, allowLineFields = true, passageLines = lineCount,
                )
            }
            "vocabulary" -> {
                val entries = validateObjectArray(
                    content, "entries", path, bag,
                    allowed = setOf("word", "definition", "pronunciation", "example"),
                    requiredStrings = setOf("word", "definition"),
                    optionalStrings = setOf("pronunciation", "example"),
                    minItems = 1,
                )
                val seenWords = mutableSetOf<String>()
                entries.forEachIndexed { i, entry ->
                    val word = entry.stringOrNull("word") ?: return@forEachIndexed
                    if (!seenWords.add(JsonSupport.normalizeKey(word))) {
                        bag.warn(
                            ContractCodes.VOCABULARY_DUPLICATE_WORD, "$path.entries[$i].word",
                            "Duplicate vocabulary word '${word.trim().take(64)}'.",
                        )
                    }
                }
            }
            "formula" -> {
                val latex = reqString(content, "latex", path, bag)
                if (latex != null && latex.contains('$')) {
                    bag.warn(ContractCodes.FORMULA_DELIMITERS, "$path.latex", "Formula latex should omit $ delimiters.")
                }
                optString(content, "example", path, bag, nonBlank = true)
                if ("variables" in content) {
                    validateObjectArray(
                        content, "variables", path, bag,
                        allowed = setOf("symbol", "meaning"),
                        requiredStrings = setOf("symbol", "meaning"),
                        optionalStrings = emptySet(),
                        minItems = 0,
                    )
                }
            }
            "mind-map" -> {
                reqString(content, "center", path, bag, maxLen = 5_000)
                val branches = validateObjectArray(
                    content, "branches", path, bag,
                    allowed = setOf("label", "children"),
                    requiredStrings = setOf("label"),
                    optionalStrings = emptySet(),
                    minItems = 1,
                )
                branches.forEachIndexed { i, branch ->
                    if ("children" in branch) {
                        val children = stringList(
                            branch, "children", "$path.branches[$i]", bag,
                            maxItems = 100, maxLen = 5_000,
                        )
                        checkNormalizedUnique(
                            children, "$path.branches[$i].children", bag, "mind-map child",
                        )
                    }
                }
            }
            "scenario" -> {
                reqString(content, "situation", path, bag)
                val choices = validateObjectArray(
                    content, "choices", path, bag,
                    allowed = setOf("label", "outcome", "verdict"),
                    requiredStrings = setOf("label", "outcome"),
                    optionalStrings = emptySet(),
                    minItems = 2,
                )
                var hasBest = false
                choices.forEachIndexed { i, choice ->
                    val verdict = optString(
                        choice, "verdict", "$path.choices[$i]", bag, nonBlank = true,
                    )
                    if (verdict != null && verdict !in setOf("best", "okay", "poor")) {
                        bag.err(
                            ContractCodes.ENUM_VALUE, "$path.choices[$i].verdict",
                            "Verdict must be best, okay or poor.",
                        )
                    }
                    if (verdict == "best") hasBest = true
                }
                if (choices.isNotEmpty() && !hasBest) {
                    bag.warn(
                        ContractCodes.SCENARIO_NO_BEST, "$path.choices",
                        "Scenario has no choice marked verdict \"best\".",
                    )
                }
            }
        }
    }

    private fun validateComparisonTable(content: JsonObject, path: String, bag: ErrorBag) {
        val columns = stringList(content, "columns", path, bag, maxItems = 5, maxLen = 5_000)
        if ("columns" in content && columns.size !in 2..5) {
            bag.err(ContractCodes.MIN_ITEMS, "$path.columns", "Comparison table needs 2–5 columns.")
        }
        checkNormalizedUnique(columns, "$path.columns", bag, "column heading")
        val rawRows = content["rows"] ?: return
        val rows = rawRows as? JsonArray
        if (rows == null) {
            if (rawRows !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.rows", "'rows' must be an array.")
            }
            return
        }
        if (rows.isEmpty()) {
            bag.err(ContractCodes.MIN_ITEMS, "$path.rows", "'rows' needs at least 1 entry.")
        }
        if (rows.size > MAX_CONTENT_ROWS) {
            bag.err(
                ContractCodes.MAX_ITEMS, "$path.rows",
                "'rows' has ${rows.size} entries; cap is $MAX_CONTENT_ROWS.",
            )
        }
        for (i in 0 until minOf(rows.size, MAX_CONTENT_ROWS)) {
            if (bag.saturated) break
            val el = rows[i]
            val rPath = "$path.rows[$i]"
            val row = el as? JsonObject
            if (row == null) {
                // Never a silent skip: a non-object row is an error.
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, rPath, "Comparison row must be an object {label, cells}.")
                }
                continue
            }
            unknownFields(row, setOf("label", "cells"), rPath, bag)
            reqString(row, "label", rPath, bag, maxLen = 5_000)
            val rawCells = row["cells"]
            if (rawCells == null) {
                bag.err(ContractCodes.REQUIRED_FIELD, "$rPath.cells", "Comparison row needs 'cells'.")
                continue
            }
            val cells = rawCells as? JsonArray
            if (cells == null) {
                if (rawCells !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$rPath.cells", "'cells' must be an array of strings.")
                }
                continue
            }
            if (columns.isNotEmpty() && cells.size > columns.size) {
                bag.err(
                    ContractCodes.MAX_ITEMS, "$rPath.cells",
                    "Row has ${cells.size} cells but the table has ${columns.size} columns.",
                )
            } else if (columns.isNotEmpty() && cells.size < columns.size) {
                bag.warn(
                    ContractCodes.COMPARISON_ROW_PADDED, "$rPath.cells",
                    "Row has fewer cells than columns; missing cells render empty.",
                )
            }
            for (j in 0 until minOf(cells.size, MAX_TABLE_CELLS)) {
                val cell = cells[j]
                val text = cell.asStringOrNull()
                if (text == null) {
                    if (cell !is JsonNull) {
                        bag.err(
                            ContractCodes.TYPE_MISMATCH, "$rPath.cells[$j]",
                            "Comparison cell must be a string.",
                        )
                    }
                } else if (text.length > 5_000) {
                    bag.err(
                        ContractCodes.SIZE_CAP, "$rPath.cells[$j]",
                        "Comparison cell exceeds 5000 characters.",
                    )
                }
            }
        }
    }

    private fun validateChart(content: JsonObject, path: String, bag: ErrorBag) {
        val chartType = reqString(content, "chartType", path, bag)
        if (chartType != null && chartType !in setOf("bar", "line", "pie")) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.chartType", "chartType must be bar, line or pie.")
        }
        optString(content, "unit", path, bag, maxLen = 500, nonBlank = true)
        val labels = stringList(content, "labels", path, bag, maxItems = 500, maxLen = 5_000)
        if ("labels" in content && labels.size < 2) {
            bag.err(ContractCodes.MIN_ITEMS, "$path.labels", "Chart needs at least 2 labels.")
        }
        checkNormalizedUnique(labels, "$path.labels", bag, "chart label")
        val rawValues = content["values"]
        val values = rawValues as? JsonArray
        if (rawValues != null && values == null && rawValues !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.values", "'values' must be an array of numbers.")
        }
        if (values != null) {
            if (values.size > 500) {
                bag.err(
                    ContractCodes.MAX_ITEMS, "$path.values",
                    "'values' has ${values.size} entries; cap is 500.",
                )
            }
            if (values.size < 2) {
                bag.err(ContractCodes.MIN_ITEMS, "$path.values", "Chart needs at least 2 values.")
            }
            if (labels.isNotEmpty() && values.size != labels.size) {
                bag.err(
                    ContractCodes.PLACEHOLDER_COUNT_MISMATCH, "$path.values",
                    "Chart labels (${labels.size}) and values (${values.size}) must have equal length.",
                )
            }
            var pieTotal = 0.0
            for (i in 0 until minOf(values.size, 500)) {
                val el = values[i]
                // Strict numeric type: "3" is not a chart value.
                val n = el.asStrictDoubleOrNull()
                if (n == null || !n.isFinite()) {
                    if (el !is JsonNull) {
                        bag.err(
                            ContractCodes.TYPE_MISMATCH, "$path.values[$i]",
                            "Chart value must be a finite number.",
                        )
                    }
                } else if (chartType == "pie" && n < 0) {
                    bag.err(ContractCodes.ENUM_VALUE, "$path.values[$i]", "Pie chart values must be ≥ 0.")
                } else {
                    pieTotal += n
                }
            }
            if (chartType == "pie" && values.isNotEmpty() && pieTotal <= 0.0) {
                bag.err(ContractCodes.ENUM_VALUE, "$path.values", "Pie chart values must total more than 0.")
            }
        }
        validateChoiceQuestions(content, path, bag, allowLineFields = false, passageLines = 0)
    }

    /**
     * Array of small objects with strict fields. Returns the object
     * entries actually validated (capped), for caller-specific checks.
     * Non-object entries are errors, never silent skips.
     */
    private fun validateObjectArray(
        content: JsonObject, key: String, path: String, bag: ErrorBag,
        allowed: Set<String>, requiredStrings: Set<String>,
        optionalStrings: Set<String>, minItems: Int,
    ): List<JsonObject> {
        val raw = content[key] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key", "'$key' must be an array.")
            }
            return emptyList()
        }
        if (arr.size < minItems) {
            bag.err(ContractCodes.MIN_ITEMS, "$path.$key", "'$key' needs at least $minItems entries.")
        }
        if (arr.size > MAX_CONTENT_ENTRIES) {
            bag.err(
                ContractCodes.MAX_ITEMS, "$path.$key",
                "'$key' has ${arr.size} entries; cap is $MAX_CONTENT_ENTRIES.",
            )
        }
        val objects = ArrayList<JsonObject>(minOf(arr.size, MAX_CONTENT_ENTRIES))
        for (i in 0 until minOf(arr.size, MAX_CONTENT_ENTRIES)) {
            if (bag.saturated) break
            val el = arr[i]
            val ePath = "$path.$key[$i]"
            val obj = el as? JsonObject
            if (obj == null) {
                if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, ePath, "Entry must be an object.")
            } else {
                unknownFields(obj, allowed, ePath, bag)
                for (req in requiredStrings) reqString(obj, req, ePath, bag)
                for (opt in optionalStrings) {
                    optString(obj, opt, ePath, bag, nonBlank = true)
                }
                objects += obj
            }
        }
        return objects
    }

    private fun validateChoiceQuestions(
        content: JsonObject, path: String, bag: ErrorBag,
        allowLineFields: Boolean, passageLines: Int,
    ) {
        val raw = content["questions"] ?: return
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.questions", "'questions' must be an array.")
            }
            return
        }
        if (arr.size > MAX_CONTENT_ENTRIES) {
            bag.err(
                ContractCodes.MAX_ITEMS, "$path.questions",
                "'questions' has ${arr.size} entries; cap is $MAX_CONTENT_ENTRIES.",
            )
        }
        val allowed = if (allowLineFields) {
            setOf("question", "options", "answer", "explanation", "lineStart", "lineEnd")
        } else {
            setOf("question", "options", "answer", "explanation")
        }
        for (i in 0 until minOf(arr.size, MAX_CONTENT_ENTRIES)) {
            if (bag.saturated) break
            val el = arr[i]
            val qPath = "$path.questions[$i]"
            val obj = el as? JsonObject
            if (obj == null) {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, qPath, "Choice question must be an object.")
                }
                continue
            }
            var reportedChoiceFields = 0
            for (key in obj.keys) {
                if (key !in allowed) {
                    val code = if (key in setOf("lineStart", "lineEnd")) {
                        ContractCodes.CROSS_TYPE_FIELD
                    } else {
                        ContractCodes.UNKNOWN_FIELD
                    }
                    bag.err(code, JsonSupport.child(qPath, key), "Field '${key.take(64)}' does not belong here.")
                    if (++reportedChoiceFields >= 50 || bag.saturated) break
                }
            }
            reqString(obj, "question", qPath, bag)
            optString(obj, "explanation", qPath, bag, nonBlank = true)
            val options = stringList(obj, "options", qPath, bag, maxItems = 6, maxLen = 5_000, required = true)
            if (options.size !in 2..6 && "options" in obj) {
                bag.err(ContractCodes.MIN_ITEMS, "$qPath.options", "Choice question needs 2–6 options.")
            }
            checkNormalizedUnique(options, "$qPath.options", bag, "option")
            val answer = reqString(obj, "answer", qPath, bag, maxLen = 5_000)
            if (answer != null && options.isNotEmpty() && answer !in options.toSet()) {
                bag.err(ContractCodes.ANSWER_NOT_IN_OPTIONS, "$qPath.answer", "Answer must exactly match one option.")
            }
            if (allowLineFields) {
                validateLineRange(obj, qPath, bag, passageLines)
            }
        }
    }

    /** Reading-passage line references: positive ints, ordered, in range. */
    private fun validateLineRange(
        obj: JsonObject, qPath: String, bag: ErrorBag, passageLines: Int,
    ) {
        fun lineField(key: String): Int? {
            val raw = obj[key] ?: return null
            val n = raw.asStrictDoubleOrNull()
            if (n == null || n % 1.0 != 0.0 || n < 1 || n > Int.MAX_VALUE) {
                if (raw !is JsonNull) {
                    bag.err(
                        ContractCodes.ENUM_VALUE, "$qPath.$key",
                        "'$key' must be a positive integer line number.",
                    )
                }
                return null
            }
            return n.toInt()
        }
        val start = lineField("lineStart")
        val end = lineField("lineEnd")
        if (start != null && end != null && start > end) {
            bag.err(
                ContractCodes.ENUM_VALUE, "$qPath.lineEnd",
                "lineEnd ($end) must not be before lineStart ($start).",
            )
        }
        if (passageLines > 0) {
            if (start != null && start > passageLines) {
                bag.err(
                    ContractCodes.ENUM_VALUE, "$qPath.lineStart",
                    "lineStart ($start) is past the passage's $passageLines line(s).",
                )
            }
            if (end != null && end > passageLines) {
                bag.err(
                    ContractCodes.ENUM_VALUE, "$qPath.lineEnd",
                    "lineEnd ($end) is past the passage's $passageLines line(s).",
                )
            }
        }
    }

    // ---------------------------------------------------------- containers

    private val deckFields = setOf(
        "title", "subject", "description", "tags", "isSTEM", "needsEquations",
        "needsGraphs", "questions", "learningPath", "lengthPreset",
    )

    private fun validateDeck(obj: JsonObject, path: String, bag: ErrorBag, budget: Budget): DeckDto {
        unknownFields(obj, deckFields, path, bag)
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        val rawQuestions = obj["questions"]
        val pool = when (val arr = rawQuestions as? JsonArray) {
            null -> {
                if (rawQuestions == null) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$path.questions", "'questions' is required.")
                } else if (rawQuestions !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$path.questions", "'questions' must be an array.")
                }
                PoolResult()
            }
            else -> validatePool(arr, "$path.questions", bag, budget, requireNonEmpty = true)
        }
        if ("learningPath" in obj) {
            validateLearningPath(
                obj["learningPath"], "$path.learningPath", bag,
                pool.authoredIds,
            )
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
            questions = pool.questions,
            preservedExamQuestions = pool.preservedExamQuestions,
            learningPathRaw = obj["learningPath"],
            lengthPreset = lengthPreset,
        )
    }

    private fun validatePack(obj: JsonObject, path: String, bag: ErrorBag, budget: Budget): DeckDto {
        unknownFields(obj, setOf("deckTitle", "questions"), path, bag)
        val arr = obj["questions"] as? JsonArray
        val pool = if (arr == null) {
            bag.err(ContractCodes.REQUIRED_FIELD, "$path.questions", "'questions' is required.")
            PoolResult()
        } else {
            validatePool(arr, "$path.questions", bag, budget, requireNonEmpty = true)
        }
        return DeckDto(
            title = optString(obj, "deckTitle", path, bag, maxLen = 500) ?: "Imported Deck",
            questions = pool.questions,
            preservedExamQuestions = pool.preservedExamQuestions,
        )
    }

    private fun validateModule(obj: JsonObject, path: String, bag: ErrorBag, budget: Budget): ModuleDto {
        unknownFields(
            obj,
            setOf(
                "id", "title", "subject", "description", "difficulty", "emoji", "color",
                "tags", "isSTEM", "needsEquations", "needsGraphs", "objectives",
                "estimatedMinutes", "blocks", "questions", "linkedDeckIds",
                "labelIds", "favorite", "archived", "createdAt", "updatedAt",
                "notes", "notebookId",
            ),
            path, bag,
        )
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        var difficulty = 2
        val rawDifficulty = obj["difficulty"]
        if (rawDifficulty == null) {
            bag.warn(ContractCodes.DIFFICULTY_DEFAULTED, "$path.difficulty", "Module difficulty absent; defaulted to 2 (Core).")
        } else {
            val n = obj.doubleOrNull("difficulty")
            if (n == null || n % 1.0 != 0.0 || n.toInt() !in 1..3) {
                bag.err(ContractCodes.ENUM_VALUE, "$path.difficulty", "Module difficulty must be the integer 1, 2 or 3.")
            } else {
                difficulty = n.toInt()
            }
        }
        val estimated = positiveNumber(obj, "estimatedMinutes", path, bag)
        val pool = poolOrEmpty(obj, path, bag, budget)
        val blocks = blocksOrEmpty(obj, path, bag, budget, pool)
        if (blocks.isEmpty() && pool.questions.isEmpty() &&
            pool.preservedExamQuestions.isEmpty()
        ) {
            bag.warn(ContractCodes.EMPTY_MODULE, path, "Module has no blocks and no questions.")
        }
        return ModuleDto(
            id = optId(obj, path, bag),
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
            questions = pool.questions,
            preservedExamQuestions = pool.preservedExamQuestions,
            linkedDeckIds = stringList(obj, "linkedDeckIds", path, bag, maxItems = 1_000, maxLen = 500),
            labelIds = stringList(obj, "labelIds", path, bag, maxItems = 1_000, maxLen = 500),
            favorite = optBool(obj, "favorite", path, bag) ?: false,
            archived = optBool(obj, "archived", path, bag) ?: false,
            createdAt = nonNegativeInt(obj, "createdAt", path, bag),
            updatedAt = nonNegativeInt(obj, "updatedAt", path, bag),
            notes = optString(obj, "notes", path, bag, maxLen = 200_000),
            notebookId = optString(obj, "notebookId", path, bag, maxLen = 500, nonBlank = true),
        )
    }

    private fun positiveNumber(
        obj: JsonObject, key: String, path: String, bag: ErrorBag,
    ): Double? {
        val raw = obj[key] ?: return null
        val n = obj.doubleOrNull(key)
        if (n == null || !n.isFinite() || n <= 0 || n > 1_000_000.0) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.$key", "'$key' must be a positive number.")
            }
            return null
        }
        return n
    }

    private fun poolOrEmpty(obj: JsonObject, path: String, bag: ErrorBag, budget: Budget): PoolResult {
        val raw = obj["questions"] ?: return PoolResult()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.questions", "'questions' must be an array.")
            }
            return PoolResult()
        }
        return validatePool(arr, "$path.questions", bag, budget, requireNonEmpty = false)
    }

    private fun blocksOrEmpty(
        obj: JsonObject, path: String, bag: ErrorBag, budget: Budget,
        pool: PoolResult,
    ): List<BlockDto> {
        val raw = obj["blocks"] ?: return emptyList()
        val arr = raw as? JsonArray
        if (arr == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.blocks", "'blocks' must be an array.")
            }
            return emptyList()
        }
        return validateBlocks(arr, "$path.blocks", bag, budget, pool)
    }

    private fun validateAssessment(obj: JsonObject, path: String, bag: ErrorBag, budget: Budget): AssessmentDto {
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
        val pool = poolOrEmpty(obj, path, bag, budget)
        return AssessmentDto(
            id = optId(obj, path, bag),
            title = optString(obj, "title", path, bag, maxLen = 500) ?: "Assessment",
            passingScore = passing,
            timeLimitMinutes = positiveNumber(obj, "timeLimitMinutes", path, bag),
            questions = pool.questions,
            preservedExamQuestions = pool.preservedExamQuestions,
        )
    }

    private fun validateCourse(obj: JsonObject, path: String, bag: ErrorBag, budget: Budget): CourseDto {
        unknownFields(
            obj,
            setOf(
                "id", "title", "subject", "description", "level", "emoji", "color", "tags",
                "isSTEM", "needsEquations", "needsGraphs", "objectives",
                "estimatedMinutes", "sources", "modules", "finalExam", "linkedDeckIds",
                "labelIds", "favorite", "archived", "createdAt", "updatedAt",
            ),
            path, bag,
        )
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        val sources = mutableListOf<SourceDto>()
        val sourceArr = obj["sources"] as? JsonArray
        if (sourceArr != null && sourceArr.size > MAX_SOURCES) {
            bag.err(
                ContractCodes.MAX_ITEMS, "$path.sources",
                "Course has ${sourceArr.size} sources; cap is $MAX_SOURCES.",
            )
        }
        for (i in 0 until minOf(sourceArr?.size ?: 0, MAX_SOURCES)) {
            val el = sourceArr!![i]
            val sPath = "$path.sources[$i]"
            val source = el as? JsonObject
            if (source == null) {
                if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, sPath, "Source must be an object.")
            } else {
                unknownFields(source, setOf("id", "title", "content"), sPath, bag)
                sources += SourceDto(
                    id = optId(source, sPath, bag),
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
            if (moduleArr.size > MAX_COURSE_MODULES) {
                bag.err(
                    ContractCodes.MAX_ITEMS, "$path.modules",
                    "Course has ${moduleArr.size} modules; cap is $MAX_COURSE_MODULES.",
                )
            }
            for (i in 0 until minOf(moduleArr.size, MAX_COURSE_MODULES)) {
                if (bag.saturated) break
                val el = moduleArr[i]
                val mPath = "$path.modules[$i]"
                val module = el as? JsonObject
                if (module == null) {
                    if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, mPath, "Course module must be an object.")
                } else {
                    modules += validateCourseModule(module, mPath, bag, budget)
                }
            }
        }
        checkDuplicateIds(
            modules.mapIndexed { i, m -> m.id to "$path.modules[$i].id" },
            ContractCodes.DUPLICATE_ID, bag, "course module",
        )

        val finalExam = (obj["finalExam"] as? JsonObject)?.let {
            validateAssessment(it, "$path.finalExam", bag, budget)
        }
        if (obj["finalExam"] != null && finalExam == null && obj["finalExam"] !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.finalExam", "'finalExam' must be an object.")
        }

        return CourseDto(
            id = optId(obj, path, bag),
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
            labelIds = stringList(obj, "labelIds", path, bag, maxItems = 1_000, maxLen = 500),
            favorite = optBool(obj, "favorite", path, bag) ?: false,
            archived = optBool(obj, "archived", path, bag) ?: false,
            createdAt = nonNegativeInt(obj, "createdAt", path, bag),
            updatedAt = nonNegativeInt(obj, "updatedAt", path, bag),
        )
    }

    private fun validateCourseModule(
        obj: JsonObject, path: String, bag: ErrorBag, budget: Budget,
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
            if (lessonArr.size > MAX_LESSONS_PER_MODULE) {
                bag.err(
                    ContractCodes.MAX_ITEMS, "$path.lessons",
                    "Course module has ${lessonArr.size} lessons; cap is $MAX_LESSONS_PER_MODULE.",
                )
            }
            val lessonLimit = budget.consume(
                "lessons", minOf(lessonArr.size, MAX_LESSONS_PER_MODULE),
                "$path.lessons", bag,
            )
            run {
                for (i in 0 until lessonLimit) {
                    if (bag.saturated) break
                    val el = lessonArr[i]
                    val lPath = "$path.lessons[$i]"
                    val lesson = el as? JsonObject
                    if (lesson == null) {
                        if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, lPath, "Lesson must be an object.")
                    } else {
                        lessons += validateLesson(lesson, lPath, bag, budget)
                    }
                }
            }
        }
        checkDuplicateIds(
            lessons.mapIndexed { i, l -> l.id to "$path.lessons[$i].id" },
            ContractCodes.DUPLICATE_ID, bag, "lesson",
        )
        val quiz = (obj["quiz"] as? JsonObject)?.let { validateAssessment(it, "$path.quiz", bag, budget) }
        if (obj["quiz"] != null && quiz == null && obj["quiz"] !is JsonNull) {
            bag.err(ContractCodes.TYPE_MISMATCH, "$path.quiz", "'quiz' must be an object.")
        }
        return CourseModuleDto(
            id = optId(obj, path, bag),
            title = title,
            summary = optString(obj, "summary", path, bag, maxLen = 10_000),
            objectives = stringList(obj, "objectives", path, bag, maxItems = 500, maxLen = 5_000),
            lessons = lessons,
            quiz = quiz,
            linkedDeckIds = stringList(obj, "linkedDeckIds", path, bag, maxItems = 1_000, maxLen = 500),
        )
    }

    private fun validateLesson(obj: JsonObject, path: String, bag: ErrorBag, budget: Budget): LessonDto {
        unknownFields(
            obj,
            setOf(
                "id", "title", "summary", "objectives", "estimatedMinutes",
                "blocks", "questions", "linkedDeckIds",
            ),
            path, bag,
        )
        val title = reqString(obj, "title", path, bag, maxLen = 500) ?: ""
        val pool = poolOrEmpty(obj, path, bag, budget)
        val blocks = blocksOrEmpty(obj, path, bag, budget, pool)
        return LessonDto(
            id = optId(obj, path, bag),
            title = title,
            summary = optString(obj, "summary", path, bag, maxLen = 10_000),
            objectives = stringList(obj, "objectives", path, bag, maxItems = 500, maxLen = 5_000),
            estimatedMinutes = positiveNumber(obj, "estimatedMinutes", path, bag),
            blocks = blocks,
            questions = pool.questions,
            preservedExamQuestions = pool.preservedExamQuestions,
            linkedDeckIds = stringList(obj, "linkedDeckIds", path, bag, maxItems = 1_000, maxLen = 500),
        )
    }

    private fun validateCheatSheet(obj: JsonObject, path: String, bag: ErrorBag): CheatSheetDto {
        unknownFields(obj, setOf("id", "title", "subject", "color", "sections", "createdAt", "updatedAt"), path, bag)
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
            for (i in 0 until minOf(sectionArr.size, 20)) {
                val el = sectionArr[i]
                val sPath = "$path.sections[$i]"
                val section = el as? JsonObject
                if (section == null) {
                    if (el !is JsonNull) bag.err(ContractCodes.TYPE_MISMATCH, sPath, "Section must be an object.")
                    continue
                }
                unknownFields(section, setOf("id", "title", "points"), sPath, bag)
                val points = mutableListOf<CheatPointDto>()
                val rawPoints = section["points"]
                val pointArr = rawPoints as? JsonArray
                if (pointArr == null) {
                    bag.err(ContractCodes.REQUIRED_FIELD, "$sPath.points", "A section needs a points array.")
                } else {
                    if (pointArr.size > 15) {
                        bag.err(ContractCodes.MAX_ITEMS, "$sPath.points", "Cheat-sheet cap is 15 points per section.")
                    }
                    for (j in 0 until minOf(pointArr.size, 15)) {
                        val point = pointArr[j]
                        val pPath = "$sPath.points[$j]"
                        val text = point.asStringOrNull()
                        if (text != null) {
                            if (text.isBlank()) {
                                bag.err(ContractCodes.REQUIRED_FIELD, pPath, "Point must not be blank.")
                            }
                            if (text.length > 20_000) {
                                bag.err(ContractCodes.SIZE_CAP, pPath, "Point exceeds 20000 characters.")
                            }
                            points += CheatPointDto(text = text)
                        } else {
                            val pointObj = point as? JsonObject
                            if (pointObj == null) {
                                if (point !is JsonNull) {
                                    bag.err(ContractCodes.TYPE_MISMATCH, pPath, "Point must be a string or {text} object.")
                                }
                            } else {
                                unknownFields(pointObj, setOf("id", "text"), pPath, bag)
                                val pointId = optId(pointObj, pPath, bag)
                                reqString(pointObj, "text", pPath, bag)?.let {
                                    points += CheatPointDto(id = pointId, text = it)
                                }
                            }
                        }
                    }
                }
                sections += CheatSectionDto(
                    id = optId(section, sPath, bag),
                    title = reqString(section, "title", sPath, bag, maxLen = 500) ?: "",
                    points = points,
                )
            }
        }
        checkDuplicateIds(
            sections.mapIndexed { i, s -> s.id to "$path.sections[$i].id" },
            ContractCodes.DUPLICATE_ID, bag, "cheat-sheet section",
        )
        // Duplicate point ids across the sheet would break point identity.
        checkDuplicateIds(
            sections.flatMapIndexed { si, section ->
                section.points.mapIndexed { pi, point ->
                    point.id to "$path.sections[$si].points[$pi].id"
                }
            },
            ContractCodes.DUPLICATE_ID, bag, "cheat-sheet point",
        )
        return CheatSheetDto(
            id = optId(obj, path, bag),
            title = title,
            subject = optString(obj, "subject", path, bag) ?: "General",
            color = optString(obj, "color", path, bag, maxLen = 100),
            sections = sections,
            createdAt = nonNegativeInt(obj, "createdAt", path, bag),
            updatedAt = nonNegativeInt(obj, "updatedAt", path, bag),
        )
    }

    // ------------------------------------------------------- learning path

    private val stagePurposes = setOf(
        "concept-exposure", "comprehension", "active-recall", "application",
        "reinforcement", "integration", "retention", "mastery",
    )

    // Stored ActivityType values plus the authored aliases generated decks
    // actually emit (web coerces those silently; strict import accepts the
    // known aliases and rejects anything else).
    private val activityTypes = setOf(
        "concept-introduction", "understanding-check", "active-recall",
        "application-exercises", "reinforcement-practice",
        "integration-challenge", "final-assessment", "review-session",
        "practice-quiz", "scenario-based", "problem-solving",
        "concept-mapping", "self-assessment", "mastery-check",
        "bonus-challenge", "error-analysis",
        // Authored aliases.
        "quiz", "review", "mixed-review", "concept-exposure",
        "comprehension", "application",
    )

    /**
     * `learningPath` strict validation (H5): the authored shape
     * ({title, stages[{title, purpose, activities[{type, questions:
     * [1-based indices]}]}]}) and the stored shape (ids, progress,
     * mastery, question-reference objects) form one union schema.
     * Unknown fields, wrong types, bad enums, out-of-range numbers and
     * dangling question references are errors — never opaque pass-through.
     * Question references resolve against this deck's full authored
     * pool only: [pool] holds every question's id by authored
     * position, exam-grade included, so an index or id naming a
     * preserved exam-grade question resolves exactly like a native
     * one (and index/id forms of the same question duplicate).
     */
    private fun validateLearningPath(
        raw: JsonElement?, path: String, bag: ErrorBag, pool: List<String?>,
    ) {
        val lp = raw as? JsonObject
        if (lp == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, path, "'learningPath' must be an object.")
            }
            return
        }
        unknownFields(
            lp,
            setOf(
                "id", "deckId", "title", "description", "source", "lengthPreset",
                "stages", "createdAt", "updatedAt", "completedAt",
                "totalMasteryPct", "conceptsCovered", "estimatedMinutes",
                "reinforcementQuestionIds",
            ),
            path, bag,
        )
        optId(lp, path, bag)
        optString(lp, "deckId", path, bag, maxLen = 500, nonBlank = true)
        reqString(lp, "title", path, bag, maxLen = 500)
        optString(lp, "description", path, bag, maxLen = 10_000, nonBlank = true)
        val source = optString(lp, "source", path, bag, nonBlank = true)
        if (source != null && source !in setOf("auto", "smart", "manual", "imported")) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.source", "Unknown learning-path source '${source.take(64)}'.")
        }
        val preset = optString(lp, "lengthPreset", path, bag, nonBlank = true)
        if (preset != null && preset !in setOf("shorter", "short", "regular", "long", "longer")) {
            bag.err(ContractCodes.ENUM_VALUE, "$path.lengthPreset", "Unknown length preset '${preset.take(64)}'.")
        }
        for (key in listOf("createdAt", "updatedAt", "completedAt")) {
            nonNegativeInt(lp, key, path, bag)
        }
        percentField(lp, "totalMasteryPct", path, bag)
        positiveNumber(lp, "estimatedMinutes", path, bag)
        stringList(lp, "conceptsCovered", path, bag, maxItems = 500, maxLen = 500)
        val poolIds = pool.filterNotNull().toSet()
        val reinforcement = stringList(
            lp, "reinforcementQuestionIds", path, bag, maxItems = 10_000, maxLen = 500,
        )
        reinforcement.forEachIndexed { i, qid ->
            if (qid !in poolIds) {
                bag.err(
                    ContractCodes.LEARNING_PATH_UNRESOLVED,
                    "$path.reinforcementQuestionIds[$i]",
                    "Reinforcement question '$qid' is not in this deck.",
                )
            }
        }

        val rawStages = lp["stages"]
        val stages = rawStages as? JsonArray
        if (stages == null) {
            if (rawStages == null) {
                bag.err(ContractCodes.REQUIRED_FIELD, "$path.stages", "A learning path needs 'stages'.")
            } else if (rawStages !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$path.stages", "'stages' must be an array.")
            }
            return
        }
        if (stages.isEmpty()) {
            bag.err(ContractCodes.MIN_ITEMS, "$path.stages", "A learning path needs at least one stage.")
        }
        if (stages.size > MAX_PATH_STAGES) {
            bag.err(
                ContractCodes.MAX_ITEMS, "$path.stages",
                "Learning path has ${stages.size} stages; cap is $MAX_PATH_STAGES.",
            )
        }
        val stageIds = mutableListOf<Pair<String?, String>>()
        val activityIds = mutableListOf<Pair<String?, String>>()
        var totalRefs = 0
        for (i in 0 until minOf(stages.size, MAX_PATH_STAGES)) {
            if (bag.saturated) break
            val el = stages[i]
            val sPath = "$path.stages[$i]"
            val stage = el as? JsonObject
            if (stage == null) {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, sPath, "Learning-path stage must be an object.")
                }
                continue
            }
            totalRefs += validateLearningStage(
                stage, sPath, i, bag, pool, poolIds, stageIds, activityIds,
            )
            if (totalRefs > MAX_PATH_REFS) {
                bag.err(
                    ContractCodes.MAX_ITEMS, path,
                    "Learning path references more than $MAX_PATH_REFS questions in total.",
                )
                break
            }
        }
        checkDuplicateIds(stageIds, ContractCodes.DUPLICATE_ID, bag, "learning-path stage")
        checkDuplicateIds(activityIds, ContractCodes.DUPLICATE_ID, bag, "learning-path activity")
    }

    /** Returns the number of question references validated in this stage. */
    private fun validateLearningStage(
        stage: JsonObject, sPath: String, position: Int, bag: ErrorBag,
        pool: List<String?>, poolIds: Set<String>,
        stageIds: MutableList<Pair<String?, String>>,
        activityIds: MutableList<Pair<String?, String>>,
    ): Int {
        unknownFields(
            stage,
            setOf(
                "id", "index", "title", "description", "purpose", "objectives",
                "concepts", "prerequisiteConcepts", "difficultyTarget",
                "progress", "activities", "masteryPct", "estimatedMinutes",
            ),
            sPath, bag,
        )
        stageIds += optId(stage, sPath, bag) to "$sPath.id"
        val index = nonNegativeInt(stage, "index", sPath, bag)
        if (index != null && index != position.toLong()) {
            bag.err(
                ContractCodes.ENUM_VALUE, "$sPath.index",
                "Stage index $index does not match its position $position.",
            )
        }
        reqString(stage, "title", sPath, bag, maxLen = 500)
        optString(stage, "description", sPath, bag, maxLen = 10_000, nonBlank = true)
        val purpose = reqString(stage, "purpose", sPath, bag, maxLen = 100)
        if (purpose != null && purpose !in stagePurposes) {
            bag.err(ContractCodes.ENUM_VALUE, "$sPath.purpose", "Unknown stage purpose '${purpose.take(64)}'.")
        }
        stringList(stage, "objectives", sPath, bag, maxItems = 100, maxLen = 5_000)
        stringList(stage, "concepts", sPath, bag, maxItems = 500, maxLen = 500)
        stringList(stage, "prerequisiteConcepts", sPath, bag, maxItems = 500, maxLen = 500)
        val target = optString(stage, "difficultyTarget", sPath, bag, nonBlank = true)
        if (target != null && target !in setOf("easy", "medium", "hard")) {
            bag.err(
                ContractCodes.ENUM_VALUE, "$sPath.difficultyTarget",
                "difficultyTarget must be easy, medium or hard.",
            )
        }
        percentField(stage, "masteryPct", sPath, bag)
        positiveNumber(stage, "estimatedMinutes", sPath, bag)
        validateStageProgress(stage, sPath, bag, poolIds)

        val rawActivities = stage["activities"]
        val activities = rawActivities as? JsonArray
        if (activities == null) {
            if (rawActivities == null) {
                bag.err(ContractCodes.REQUIRED_FIELD, "$sPath.activities", "A stage needs 'activities'.")
            } else if (rawActivities !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$sPath.activities", "'activities' must be an array.")
            }
            return 0
        }
        if (activities.isEmpty()) {
            bag.err(ContractCodes.MIN_ITEMS, "$sPath.activities", "A stage needs at least one activity.")
        }
        if (activities.size > MAX_PATH_ACTIVITIES) {
            bag.err(
                ContractCodes.MAX_ITEMS, "$sPath.activities",
                "Stage has ${activities.size} activities; cap is $MAX_PATH_ACTIVITIES.",
            )
        }
        var refs = 0
        for (i in 0 until minOf(activities.size, MAX_PATH_ACTIVITIES)) {
            if (bag.saturated) break
            val el = activities[i]
            val aPath = "$sPath.activities[$i]"
            val activity = el as? JsonObject
            if (activity == null) {
                if (el !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, aPath, "Learning-path activity must be an object.")
                }
                continue
            }
            refs += validateLearningActivity(activity, aPath, bag, pool, poolIds, activityIds)
        }
        return refs
    }

    private fun validateStageProgress(
        stage: JsonObject, sPath: String, bag: ErrorBag, poolIds: Set<String>,
    ) {
        val raw = stage["progress"] ?: return
        val progress = raw as? JsonObject
        if (progress == null) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.TYPE_MISMATCH, "$sPath.progress", "'progress' must be an object.")
            }
            return
        }
        val pPath = "$sPath.progress"
        unknownFields(
            progress,
            setOf(
                "status", "completedAt", "startedAt", "totalQuestionsAnswered",
                "correctAnswers", "questionsRequiringReinforcement",
            ),
            pPath, bag,
        )
        val status = optString(progress, "status", pPath, bag, nonBlank = true)
        if (status != null && status !in setOf("not-started", "in-progress", "completed")) {
            bag.err(ContractCodes.ENUM_VALUE, "$pPath.status", "Unknown stage status '${status.take(64)}'.")
        }
        nonNegativeInt(progress, "completedAt", pPath, bag)
        nonNegativeInt(progress, "startedAt", pPath, bag)
        val total = nonNegativeInt(progress, "totalQuestionsAnswered", pPath, bag)
        val correct = nonNegativeInt(progress, "correctAnswers", pPath, bag)
        if (total != null && correct != null && correct > total) {
            bag.err(
                ContractCodes.ENUM_VALUE, "$pPath.correctAnswers",
                "correctAnswers ($correct) exceeds totalQuestionsAnswered ($total).",
            )
        }
        val reinforcement = stringList(
            progress, "questionsRequiringReinforcement", pPath, bag,
            maxItems = 10_000, maxLen = 500,
        )
        reinforcement.forEachIndexed { i, qid ->
            if (qid !in poolIds) {
                bag.err(
                    ContractCodes.LEARNING_PATH_UNRESOLVED,
                    "$pPath.questionsRequiringReinforcement[$i]",
                    "Reinforcement question '$qid' is not in this deck.",
                )
            }
        }
    }

    /** Returns the number of question references validated in this activity. */
    private fun validateLearningActivity(
        activity: JsonObject, aPath: String, bag: ErrorBag,
        pool: List<String?>, poolIds: Set<String>,
        activityIds: MutableList<Pair<String?, String>>,
    ): Int {
        unknownFields(
            activity,
            setOf(
                "id", "type", "title", "description", "objective", "questions",
                "questionIds", "estimatedMinutes", "masteryPct", "completed",
                "completedAt",
            ),
            aPath, bag,
        )
        activityIds += optId(activity, aPath, bag) to "$aPath.id"
        val type = reqString(activity, "type", aPath, bag, maxLen = 100)
        if (type != null && type !in activityTypes) {
            bag.err(ContractCodes.ENUM_VALUE, "$aPath.type", "Unknown activity type '${type.take(64)}'.")
        }
        reqString(activity, "title", aPath, bag, maxLen = 500)
        optString(activity, "description", aPath, bag, maxLen = 10_000, nonBlank = true)
        optString(activity, "objective", aPath, bag, maxLen = 10_000, nonBlank = true)
        positiveNumber(activity, "estimatedMinutes", aPath, bag)
        percentField(activity, "masteryPct", aPath, bag)
        optBool(activity, "completed", aPath, bag)
        nonNegativeInt(activity, "completedAt", aPath, bag)

        if ("questions" !in activity && "questionIds" !in activity) {
            bag.err(
                ContractCodes.REQUIRED_FIELD, "$aPath.questions",
                "An activity needs question references ('questions' or 'questionIds').",
            )
            return 0
        }
        var refs = 0
        val seenRefs = mutableSetOf<String>()
        val rawQuestions = activity["questions"]
        if (rawQuestions != null) {
            val arr = rawQuestions as? JsonArray
            if (arr == null) {
                if (rawQuestions !is JsonNull) {
                    bag.err(ContractCodes.TYPE_MISMATCH, "$aPath.questions", "'questions' must be an array.")
                }
            } else {
                if (arr.isEmpty()) {
                    bag.err(ContractCodes.MIN_ITEMS, "$aPath.questions", "An activity needs at least one question.")
                }
                if (arr.size > MAX_QUESTIONS_PER_POOL) {
                    bag.err(
                        ContractCodes.MAX_ITEMS, "$aPath.questions",
                        "Activity references ${arr.size} questions; cap is $MAX_QUESTIONS_PER_POOL.",
                    )
                }
                for (i in 0 until minOf(arr.size, MAX_QUESTIONS_PER_POOL)) {
                    if (bag.saturated) break
                    refs++
                    validateQuestionRef(
                        arr[i], "$aPath.questions[$i]", bag, pool, poolIds, seenRefs,
                    )
                }
            }
        }
        val rawIds = activity["questionIds"]
        if (rawIds != null) {
            val ids = stringList(activity, "questionIds", aPath, bag, maxItems = 10_000, maxLen = 500)
            if (ids.isEmpty() && rawQuestions == null) {
                bag.err(ContractCodes.MIN_ITEMS, "$aPath.questionIds", "An activity needs at least one question.")
            }
            ids.forEachIndexed { i, qid ->
                refs++
                if (qid !in poolIds) {
                    bag.err(
                        ContractCodes.LEARNING_PATH_UNRESOLVED, "$aPath.questionIds[$i]",
                        "Activity question '$qid' is not in this deck.",
                    )
                } else if (!seenRefs.add("id:$qid")) {
                    bag.err(
                        ContractCodes.DUPLICATE_ID, "$aPath.questionIds[$i]",
                        "Duplicate question reference '$qid' in one activity.",
                    )
                }
            }
        }
        return refs
    }

    /**
     * One activity question reference: 1-based index into the deck pool,
     * a question id string, or a stored reference object. Every form must
     * resolve; duplicates within one activity are errors (revisits across
     * activities/stages are legitimate).
     */
    private fun validateQuestionRef(
        el: JsonElement, rPath: String, bag: ErrorBag,
        pool: List<String?>, poolIds: Set<String>, seenRefs: MutableSet<String>,
    ) {
        fun noteRef(key: String, label: String) {
            if (!seenRefs.add(key)) {
                bag.err(
                    ContractCodes.DUPLICATE_ID, rPath,
                    "Duplicate question reference $label in one activity.",
                )
            }
        }
        when (el) {
            is JsonNull -> Unit // null hunt already reported it
            is JsonPrimitive -> {
                val asId = el.asStringOrNull()
                if (asId != null) {
                    if (asId !in poolIds) {
                        bag.err(
                            ContractCodes.LEARNING_PATH_UNRESOLVED, rPath,
                            "Activity question '$asId' is not in this deck.",
                        )
                    } else {
                        noteRef("id:$asId", "'$asId'")
                    }
                    return
                }
                val n = el.asStrictDoubleOrNull()
                if (n == null || n % 1.0 != 0.0) {
                    bag.err(
                        ContractCodes.TYPE_MISMATCH, rPath,
                        "Question reference must be a 1-based index, a question id, or a reference object.",
                    )
                    return
                }
                val index = n.toLong()
                if (index < 1 || index > pool.size) {
                    bag.err(
                        ContractCodes.LEARNING_PATH_UNRESOLVED, rPath,
                        "Question index $index is outside this deck's ${pool.size} question(s) (1-based).",
                    )
                } else {
                    val qid = pool[(index - 1).toInt()]
                    noteRef(qid?.let { "id:$it" } ?: "index:$index", "at index $index")
                }
            }
            is JsonObject -> {
                unknownFields(
                    el,
                    setOf(
                        "questionId", "id", "index", "isReinforcement", "mastered",
                        "attempts", "correctAttempts", "lastAnsweredAt",
                    ),
                    rPath, bag,
                )
                val qid = optString(el, "questionId", rPath, bag, maxLen = 500, nonBlank = true)
                    ?: optString(el, "id", rPath, bag, maxLen = 500, nonBlank = true)
                val index = nonNegativeInt(el, "index", rPath, bag)
                when {
                    qid != null -> {
                        if (qid !in poolIds) {
                            bag.err(
                                ContractCodes.LEARNING_PATH_UNRESOLVED, rPath,
                                "Activity question '$qid' is not in this deck.",
                            )
                        } else {
                            noteRef("id:$qid", "'$qid'")
                        }
                    }
                    index != null -> {
                        if (index < 1 || index > pool.size) {
                            bag.err(
                                ContractCodes.LEARNING_PATH_UNRESOLVED, "$rPath.index",
                                "Question index $index is outside this deck's ${pool.size} question(s) (1-based).",
                            )
                        } else {
                            val resolved = pool[(index - 1).toInt()]
                            noteRef(resolved?.let { "id:$it" } ?: "index:$index", "at index $index")
                        }
                    }
                    else -> bag.err(
                        ContractCodes.REQUIRED_FIELD, rPath,
                        "Question reference object needs 'questionId' or 'index'.",
                    )
                }
                optBool(el, "isReinforcement", rPath, bag)
                optBool(el, "mastered", rPath, bag)
                val attempts = nonNegativeInt(el, "attempts", rPath, bag)
                val correctAttempts = nonNegativeInt(el, "correctAttempts", rPath, bag)
                if (attempts != null && correctAttempts != null && correctAttempts > attempts) {
                    bag.err(
                        ContractCodes.ENUM_VALUE, "$rPath.correctAttempts",
                        "correctAttempts ($correctAttempts) exceeds attempts ($attempts).",
                    )
                }
                nonNegativeInt(el, "lastAnsweredAt", rPath, bag)
            }
            else -> bag.err(
                ContractCodes.TYPE_MISMATCH, rPath,
                "Question reference must be a 1-based index, a question id, or a reference object.",
            )
        }
    }

    /** Optional integer >= 0 (strict numeric type); null when absent/invalid. */
    private fun nonNegativeInt(
        obj: JsonObject, key: String, path: String, bag: ErrorBag,
    ): Long? {
        val raw = obj[key] ?: return null
        val n = raw.asStrictDoubleOrNull()
        if (n == null || !n.isFinite() || n % 1.0 != 0.0 || n < 0 || n > 9.0e15) {
            if (raw !is JsonNull) {
                bag.err(
                    ContractCodes.ENUM_VALUE, "$path.$key",
                    "'$key' must be an integer >= 0.",
                )
            }
            return null
        }
        return n.toLong()
    }

    /** Optional percentage in 0..100 (strict numeric type). */
    private fun percentField(obj: JsonObject, key: String, path: String, bag: ErrorBag) {
        val raw = obj[key] ?: return
        val n = raw.asStrictDoubleOrNull()
        if (n == null || !n.isFinite() || n < 0.0 || n > 100.0) {
            if (raw !is JsonNull) {
                bag.err(ContractCodes.ENUM_VALUE, "$path.$key", "'$key' must be a number in 0..100.")
            }
        }
    }
}
