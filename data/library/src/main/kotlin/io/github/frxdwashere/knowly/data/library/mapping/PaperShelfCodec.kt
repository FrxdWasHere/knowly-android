package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.data.library.PaperSittingSummary
import io.github.frxdwashere.knowly.core.contracts.ExamImportParser
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.PaperExamGradeQuestion
import io.github.frxdwashere.knowly.data.library.PaperPrintConfig
import io.github.frxdwashere.knowly.data.library.PaperReprint
import io.github.frxdwashere.knowly.data.library.PaperSummary
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Web past-paper shelf (`state:papers`, src/lib/papers.ts): a JSON
 * array of PaperRecord {id, title, createdAt, options, questions,
 * deckIds?, labelIds?, sittings}. Android keeps the blob opaque so
 * a paper always round-trips exactly as web wrote it; this codec
 * only projects display summaries and rewrites one paper's
 * `labelIds` / `sittings` (or drops the record), preserving
 * every other field verbatim. Corrupt entries are skipped on
 * read and a non-array blob is never rewritten (null), so a
 * damaged shelf is never destroyed by a shelf action.
 * projects display summaries, rewrites one paper's `labelIds`,
 * decodes one paper's snapshot for reprinting, and appends a
 * newly saved paper — always preserving every other field
 * verbatim. Corrupt entries are skipped on summary read and a
 * non-array blob is never rewritten (null), so a damaged shelf
 * is never destroyed by a label toggle or a save.
 */
object PaperShelfCodec {
    const val BLOB_KEY: String = "state:papers"

    fun summaries(blobJson: String?): List<PaperSummary> {
        val root = parseJsonOrNull(blobJson) as? JsonArray
            ?: return emptyList()
        val seen = HashSet<String>()
        return root.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.stringOrNull("id")?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            if (!seen.add(id)) return@mapNotNull null
            val sittings = sittingSummaries(obj)
            val percentages = sittings.map { it.percentage }
            PaperSummary(
                id = id,
                title = obj.stringOrNull("title")
                    ?.takeIf { it.isNotBlank() } ?: id,
                createdAtMs = (obj["createdAt"] as? JsonPrimitive)
                    ?.takeIf { !it.isString }?.longOrNull ?: 0L,
                questionCount = (obj["questions"] as? JsonArray)
                    ?.size ?: 0,
                sittingCount = sittings.size,
                bestPercentage = percentages.maxOrNull(),
                labelIds = obj.stringList("labelIds").distinct(),
                subject = (obj["options"] as? JsonObject)
                    ?.stringOrNull("subject")
                    ?.trim().orEmpty(),
                sittings = sittings,
            )
        }.sortedWith(
            compareByDescending<PaperSummary> { it.createdAtMs }
                .thenBy { it.title.lowercase() }
                .thenBy { it.id },
        )
    }

    /**
     * The blob with [paperId]'s `labelIds` replaced (key removed
     * when empty, matching web's optional-field shape), or null
     * when the blob is not a JSON array or no such paper exists —
     * the caller writes nothing then.
     */
    fun withLabelIds(
        blobJson: String,
        paperId: String,
        labelIds: List<String>,
    ): String? {
        val root = parseJsonOrNull(blobJson) as? JsonArray
            ?: return null
        var found = false
        val next = root.map { element ->
            val obj = element as? JsonObject ?: return@map element
            if (obj.stringOrNull("id") != paperId) {
                element
            } else {
                found = true
                val fields = LinkedHashMap<String, JsonElement>(obj)
                val distinct = labelIds.distinct()
                if (distinct.isEmpty()) {
                    fields.remove("labelIds")
                } else {
                    fields["labelIds"] = stringArrayJson(distinct)
                }
                JsonObject(fields)
            }
        }
        return if (found) JsonArray(next).toJsonText() else null
    }

    /**
     * Sittings projected for display, newest first. Entries
     * without a usable id are skipped (they could never be
     * removed again); numeric fields read fail-soft so a
     * damaged sitting still shows instead of vanishing.
     */
    private fun sittingSummaries(
        paper: JsonObject,
    ): List<PaperSittingSummary> {
        val raw = (paper["sittings"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()
        val seen = HashSet<String>()
        return raw.mapNotNull { sitting ->
            val id = sitting.stringOrNull("id")
                ?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            if (!seen.add(id)) return@mapNotNull null
            PaperSittingSummary(
                id = id,
                takenAtMs = sitting.numberOrNull("takenAt")
                    ?.toLong() ?: 0L,
                score = sitting.numberOrNull("score")
                    ?.toInt() ?: 0,
                total = sitting.numberOrNull("total")
                    ?.toInt() ?: 0,
                percentage = sitting.numberOrNull("percentage")
                    ?.takeIf { it.isFinite() } ?: 0.0,
                minutes = sitting.numberOrNull("minutes")
                    ?.takeIf { it.isFinite() }?.toInt(),
                notes = sitting.stringOrNull("notes")
                    ?.takeIf { it.isNotBlank() },
            )
        }.sortedWith(
            compareByDescending<PaperSittingSummary> {
                it.takenAtMs
            }.thenBy { it.id },
        )
    }

    private fun JsonObject.numberOrNull(key: String): Double? =
        (this[key] as? JsonPrimitive)
            ?.takeIf { !it.isString }?.doubleOrNull

    /** Snapshotted question count, or null if no such paper. */
    fun questionCount(blobJson: String, paperId: String): Int? {
        val root = parseJsonOrNull(blobJson) as? JsonArray
            ?: return null
        val paper = root.filterIsInstance<JsonObject>()
            .firstOrNull { it.stringOrNull("id") == paperId }
            ?: return null
        return (paper["questions"] as? JsonArray)?.size ?: 0
    }

    /**
     * The blob with [sitting] appended to [paperId]'s
     * `sittings` in web's exact shape (optional `minutes` /
     * `notes` omitted when absent), or null when the blob is
     * not a JSON array, no such paper exists, or its existing
     * `sittings` is present but not an array — the caller
     * writes nothing then, never destroying a damaged shelf.
     */
    fun withSitting(
        blobJson: String,
        paperId: String,
        sitting: PaperSittingSummary,
    ): String? = rewritePaper(blobJson, paperId) { paper ->
        val existing = paper["sittings"]
        val sittings = when {
            existing == null -> emptyList()
            existing is JsonArray -> existing.toList()
            else -> return@rewritePaper null
        }
        val fields = LinkedHashMap<String, JsonElement>(paper)
        fields["sittings"] = JsonArray(
            sittings + sittingJson(sitting),
        )
        JsonObject(fields)
    }

    /**
     * The blob with one sitting removed, or null when the
     * paper or sitting does not exist (nothing to write).
     */
    fun withoutSitting(
        blobJson: String,
        paperId: String,
        sittingId: String,
    ): String? = rewritePaper(blobJson, paperId) { paper ->
        val existing = paper["sittings"] as? JsonArray
            ?: return@rewritePaper null
        val kept = existing.filter { element ->
            (element as? JsonObject)
                ?.stringOrNull("id") != sittingId
        }
        if (kept.size == existing.size) {
            return@rewritePaper null
        }
        val fields = LinkedHashMap<String, JsonElement>(paper)
        fields["sittings"] = JsonArray(kept)
        JsonObject(fields)
    }

    /**
     * The blob with [paperId]'s record removed (web
     * `deletePaper`), or null when no such paper exists.
     * Other entries, corrupt ones included, stay verbatim.
     */
    fun withoutPaper(
        blobJson: String,
        paperId: String,
    ): String? {
        val root = parseJsonOrNull(blobJson) as? JsonArray
            ?: return null
        val kept = root.filter { element ->
            (element as? JsonObject)
                ?.stringOrNull("id") != paperId
        }
        return if (kept.size == root.size) {
            null
        } else {
            JsonArray(kept).toJsonText()
        }
    }

    private fun sittingJson(
        sitting: PaperSittingSummary,
    ): JsonObject {
        val fields = LinkedHashMap<String, JsonElement>()
        fields["id"] = JsonPrimitive(sitting.id)
        fields["takenAt"] = JsonPrimitive(sitting.takenAtMs)
        fields["score"] = JsonPrimitive(sitting.score)
        fields["total"] = JsonPrimitive(sitting.total)
        fields["percentage"] = JsonPrimitive(
            sitting.percentage.toInt(),
        )
        sitting.minutes?.let {
            fields["minutes"] = JsonPrimitive(it)
        }
        sitting.notes?.trim()?.takeIf { it.isNotEmpty() }?.let {
            fields["notes"] = JsonPrimitive(it)
        }
        return JsonObject(fields)
    }

    /**
     * Rewrite the first paper with [paperId] via [rewrite];
     * null (write nothing) for a non-array blob, a missing
     * paper, or a rewrite that refuses.
     */
    private fun rewritePaper(
        blobJson: String,
        paperId: String,
        rewrite: (JsonObject) -> JsonObject?,
    ): String? {
        val root = parseJsonOrNull(blobJson) as? JsonArray
            ?: return null
        var done = false
        val next = root.map { element ->
            val obj = element as? JsonObject ?: return@map element
            if (done || obj.stringOrNull("id") != paperId) {
                element
            } else {
                val rewritten = rewrite(obj) ?: return null
                done = true
                rewritten
            }
        }
        return if (done) JsonArray(next).toJsonText() else null
    }

    /**
     * One paper decoded for reprinting (web `/print?paper=<id>`):
     * the snapshotted questions in saved order, native nine-type
     * questions as [Question]s and exam-grade ones parsed through
     * the strict Proper Exam parser at their snapshot positions.
     * Null when the blob is not an array, the paper is missing,
     * or ANY snapshotted question fails to decode — a reprint
     * must print exactly what was saved, never a silent subset.
     */
    fun snapshot(blobJson: String?, paperId: String): PaperReprint? {
        val root = parseJsonOrNull(blobJson) as? JsonArray ?: return null
        val obj = root.firstNotNullOfOrNull { element ->
            (element as? JsonObject)
                ?.takeIf { it.stringOrNull("id") == paperId }
        } ?: return null
        val rawQuestions = obj["questions"] as? JsonArray ?: return null
        val questions = mutableListOf<Question>()
        val examGrade = mutableListOf<PaperExamGradeQuestion>()
        rawQuestions.forEachIndexed { index, element ->
            val questionObj = element as? JsonObject ?: return null
            val typeWire = questionObj.stringOrNull("type")
                ?.takeIf { it.isNotBlank() } ?: return null
            val questionId = questionObj.stringOrNull("id")
                ?.takeIf { it.isNotBlank() } ?: "paper-q-${index + 1}"
            if (QuestionTypeRegistry.nativeFromWireName(typeWire) != null) {
                val dto = questionJsonToDto(questionObj) ?: return null
                questions += questionDtoToModel(dto, questionId)
            } else {
                val parsed = parseExamGradeQuestion(questionObj)
                    ?: return null
                examGrade += PaperExamGradeQuestion(
                    question = parsed.copy(id = questionId),
                    rawJson = questionObj.toJsonText(),
                    position = index,
                )
            }
        }
        val config = configFromJson(obj["options"] as? JsonObject)
        val title = obj.stringOrNull("title")
            ?.takeIf { it.isNotBlank() } ?: config.title
        return PaperReprint(
            id = paperId,
            title = title,
            config = config.copy(
                title = config.title.takeIf { it.isNotBlank() }
                    ?: title,
            ),
            questions = questions,
            examGrade = examGrade,
            deckIds = obj.stringList("deckIds").distinct(),
        )
    }

    /**
     * The blob with a newly saved paper appended (web
     * `addPaper`): `{id, title, createdAt, options, questions,
     * deckIds?, sittings: []}` snapshotting [questions] plus
     * [examGrade] raw question JSON at authored positions.
     * A null/blank blob starts a fresh shelf; a corrupt
     * (non-array) blob, an empty pool, a duplicate paper id, or
     * an exam-grade entry without usable raw JSON returns null
     * and the caller writes nothing.
     */
    fun withNewPaper(
        blobJson: String?,
        paperId: String,
        title: String,
        createdAtMs: Long,
        config: PaperPrintConfig,
        questions: List<Question>,
        examGrade: List<PaperExamGradeQuestion>,
        deckIds: List<String>,
    ): String? {
        if (paperId.isBlank() ||
            (questions.isEmpty() && examGrade.isEmpty())
        ) {
            return null
        }
        val existing: List<JsonElement> = when {
            blobJson.isNullOrBlank() -> emptyList()
            else -> (parseJsonOrNull(blobJson) as? JsonArray)
                ?: return null
        }
        if (existing.any { element ->
                (element as? JsonObject)
                    ?.stringOrNull("id") == paperId
            }
        ) {
            return null
        }
        val total = questions.size + examGrade.size
        val slots = arrayOfNulls<JsonElement>(total)
        val unplaced = mutableListOf<JsonElement>()
        for (entry in examGrade) {
            val raw = parseJsonOrNull(entry.rawJson) as? JsonObject
                ?: return null
            val position = entry.position
            if (position != null && position in 0 until total &&
                slots[position] == null
            ) {
                slots[position] = raw
            } else {
                unplaced += raw
            }
        }
        val native = questions.map { question ->
            questionDtoToJson(
                questionToDto(question), question.id.value,
            )
        }
        var nativeIndex = 0
        var unplacedIndex = 0
        for (index in slots.indices) {
            if (slots[index] == null) {
                slots[index] = when {
                    nativeIndex < native.size ->
                        native[nativeIndex++]
                    else -> unplaced[unplacedIndex++]
                }
            }
        }
        // Exam-grade entries whose authored slot was taken or
        // out of range keep their relative order after the
        // placed pool instead of vanishing.
        val ordered = slots.filterNotNull() +
            unplaced.drop(unplacedIndex)
        val fields = LinkedHashMap<String, JsonElement>()
        fields["id"] = JsonPrimitive(paperId)
        fields["title"] = JsonPrimitive(
            title.takeIf { it.isNotBlank() } ?: config.title,
        )
        fields["createdAt"] = JsonPrimitive(createdAtMs)
        fields["options"] = configToJson(config)
        fields["questions"] = JsonArray(ordered)
        val distinctDeckIds = deckIds.distinct()
            .filter { it.isNotBlank() }
        if (distinctDeckIds.isNotEmpty()) {
            fields["deckIds"] = stringArrayJson(distinctDeckIds)
        }
        fields["sittings"] = JsonArray(emptyList())
        return JsonArray(existing + JsonObject(fields)).toJsonText()
    }

    /** Strict-parse one exam-grade snapshot question, or null. */
    private fun parseExamGradeQuestion(
        raw: JsonObject,
    ): io.github.frxdwashere.knowly.core.model.ExamQuestion? {
        val wrapped = JsonObject(
            mapOf(
                "title" to JsonPrimitive("Saved paper question"),
                "sections" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "title" to JsonPrimitive("Section A"),
                                "questions" to JsonArray(listOf(raw)),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val question = ExamImportParser.parse(wrapped.toJsonText())
            .exam?.questions?.firstOrNull() ?: return null
        return question.takeIf { it.type.examGrade }
    }

    /** Tolerant per-field ExamOptions read; defaults are web's. */
    fun configFromJson(obj: JsonObject?): PaperPrintConfig {
        val defaults = PaperPrintConfig()
        if (obj == null) return defaults
        fun str(key: String, fallback: String): String =
            obj.stringOrNull(key) ?: fallback
        fun optStr(key: String): String? = obj.stringOrNull(key)
        fun bool(key: String, fallback: Boolean): Boolean =
            obj.boolOrNull(key) ?: fallback
        fun num(key: String, fallback: Double): Double =
            obj.doubleOrNull(key)?.takeIf { it.isFinite() }
                ?: fallback
        fun int(key: String, fallback: Int): Int =
            obj.doubleOrNull(key)?.takeIf { it.isFinite() }
                ?.toInt() ?: fallback
        val margins = obj["margins"] as? JsonObject
        fun margin(key: String, fallback: Double): Double =
            margins?.doubleOrNull(key)?.takeIf { it.isFinite() }
                ?: fallback
        val custom = obj["customPaper"] as? JsonObject
        return PaperPrintConfig(
            title = str("title", defaults.title),
            subject = str("subject", defaults.subject),
            headerText = optStr("headerText") ?: defaults.headerText,
            footerText = optStr("footerText") ?: defaults.footerText,
            date = str("date", defaults.date),
            studentName = str("studentName", defaults.studentName),
            studentClass = str("studentClass", defaults.studentClass),
            instructions = str("instructions", defaults.instructions),
            showNameLines = bool(
                "showNameLines", defaults.showNameLines,
            ),
            showInstructions = bool(
                "showInstructions", defaults.showInstructions,
            ),
            showPoints = bool("showPoints", defaults.showPoints),
            pointsPerQuestion = num(
                "pointsPerQuestion", defaults.pointsPerQuestion,
            ).takeIf { it > 0 } ?: defaults.pointsPerQuestion,
            columns = if (int("columns", defaults.columns) == 2) {
                2
            } else {
                1
            },
            spacing = str("spacing", defaults.spacing)
                .takeIf { it == "compact" || it == "roomy" }
                ?: defaults.spacing,
            answerLines = int("answerLines", defaults.answerLines)
                .coerceIn(0, 20),
            includeAnswerKey = bool(
                "includeAnswerKey", defaults.includeAnswerKey,
            ),
            themeId = optStr("theme") ?: defaults.themeId,
            palette = optStr("palette"),
            printStyle = optStr("printStyle")
                ?.takeIf { it == "design" || it == "friendly" }
                ?: defaults.printStyle,
            fontFamily = str("fontFamily", defaults.fontFamily),
            fontSize = str("fontSize", defaults.fontSize)
                .takeIf { it in setOf("small", "normal", "large") }
                ?: defaults.fontSize,
            fontSizePt = obj.doubleOrNull("fontSizePt")
                ?.takeIf { it.isFinite() && it > 0 },
            headerAlign = str("headerAlign", defaults.headerAlign)
                .takeIf { it == "left" || it == "center" }
                ?: defaults.headerAlign,
            numberStyle = str("numberStyle", defaults.numberStyle)
                .takeIf { it in setOf("dot", "q", "paren") }
                ?: defaults.numberStyle,
            optionCase = str("optionCase", defaults.optionCase)
                .takeIf { it == "upper" || it == "lower" }
                ?: defaults.optionCase,
            paperSize = str("paper", defaults.paperSize),
            orientation = str("orientation", defaults.orientation)
                .takeIf { it == "portrait" || it == "landscape" }
                ?: defaults.orientation,
            marginTopMm = margin("top", defaults.marginTopMm),
            marginRightMm = margin("right", defaults.marginRightMm),
            marginBottomMm = margin(
                "bottom", defaults.marginBottomMm,
            ),
            marginLeftMm = margin("left", defaults.marginLeftMm),
            customWidth = custom?.doubleOrNull("width")
                ?.takeIf { it.isFinite() && it > 0 }
                ?: defaults.customWidth,
            customHeight = custom?.doubleOrNull("height")
                ?.takeIf { it.isFinite() && it > 0 }
                ?: defaults.customHeight,
            customUnit = custom?.stringOrNull("unit")
                ?.takeIf { it == "mm" || it == "in" }
                ?: defaults.customUnit,
        )
    }

    /** ExamOptions wire object; optionals omitted when null. */
    fun configToJson(config: PaperPrintConfig): JsonObject {
        val fields = LinkedHashMap<String, JsonElement>()
        fields["title"] = JsonPrimitive(config.title)
        fields["subject"] = JsonPrimitive(config.subject)
        config.headerText?.let {
            fields["headerText"] = JsonPrimitive(it)
        }
        config.footerText?.let {
            fields["footerText"] = JsonPrimitive(it)
        }
        fields["date"] = JsonPrimitive(config.date)
        fields["studentName"] = JsonPrimitive(config.studentName)
        fields["studentClass"] = JsonPrimitive(config.studentClass)
        fields["instructions"] = JsonPrimitive(config.instructions)
        fields["showNameLines"] = JsonPrimitive(config.showNameLines)
        fields["showInstructions"] =
            JsonPrimitive(config.showInstructions)
        fields["showPoints"] = JsonPrimitive(config.showPoints)
        fields["pointsPerQuestion"] =
            JsonPrimitive(config.pointsPerQuestion)
        fields["columns"] = JsonPrimitive(
            if (config.columns == 2) 2 else 1,
        )
        fields["spacing"] = JsonPrimitive(config.spacing)
        fields["answerLines"] = JsonPrimitive(config.answerLines)
        fields["includeAnswerKey"] =
            JsonPrimitive(config.includeAnswerKey)
        config.themeId?.let { fields["theme"] = JsonPrimitive(it) }
        config.palette?.let {
            fields["palette"] = JsonPrimitive(it)
        }
        config.printStyle?.let {
            fields["printStyle"] = JsonPrimitive(it)
        }
        fields["fontFamily"] = JsonPrimitive(config.fontFamily)
        fields["fontSize"] = JsonPrimitive(config.fontSize)
        config.fontSizePt?.let {
            fields["fontSizePt"] = JsonPrimitive(it)
        }
        fields["headerAlign"] = JsonPrimitive(config.headerAlign)
        fields["numberStyle"] = JsonPrimitive(config.numberStyle)
        fields["optionCase"] = JsonPrimitive(config.optionCase)
        fields["paper"] = JsonPrimitive(config.paperSize)
        fields["orientation"] = JsonPrimitive(config.orientation)
        fields["margins"] = JsonObject(
            mapOf(
                "top" to JsonPrimitive(config.marginTopMm),
                "right" to JsonPrimitive(config.marginRightMm),
                "bottom" to JsonPrimitive(config.marginBottomMm),
                "left" to JsonPrimitive(config.marginLeftMm),
            ),
        )
        fields["customPaper"] = JsonObject(
            mapOf(
                "width" to JsonPrimitive(config.customWidth),
                "height" to JsonPrimitive(config.customHeight),
                "unit" to JsonPrimitive(config.customUnit),
            ),
        )
        return JsonObject(fields)
    }
}
