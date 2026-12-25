package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.MatchPairDto
import io.github.frxdwashere.knowly.core.contracts.QuestionDto
import io.github.frxdwashere.knowly.core.contracts.TutorDto
import io.github.frxdwashere.knowly.core.contracts.WhyWrongDto
import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.TutorNotes
import io.github.frxdwashere.knowly.core.model.WhyWrong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Pure JSON mapping helpers for the data layer (Wave 3 slice A).
 *
 * Everything here is plain JVM: no Android, no Room. The repository feeds
 * rows/DTOs in and persists what comes out, so import/export/model mapping
 * is unit-testable via JUnitCore without a device.
 *
 * Wire shapes (web parity, see contracts):
 * - question payload_json is the full structured question object;
 * - deck payload_json is the deck object minus questions and minus the
 *   per-question study state (srs/masteredIds/bookmarks/suspended/notes),
 *   which lives in srs_cards rows and is re-attached on export;
 * - progress payload_json is the full web Progress object; scalar columns
 *   are authoritative for the fields they cover and overlay the payload
 *   on export, so unknown progress fields survive a round-trip.
 */

internal val mappingJson = Json { ignoreUnknownKeys = true }
internal val prettyJson = Json { prettyPrint = true; ignoreUnknownKeys = true }

/** Parse or null; never throws on damaged/hostile input. */
fun parseJsonOrNull(text: String?): JsonElement? {
    if (text.isNullOrBlank()) return null
    return try {
        mappingJson.parseToJsonElement(text.removePrefix("\uFEFF").trim())
    } catch (e: Exception) {
        null
    } catch (e: StackOverflowError) {
        null
    }
}

fun parseJsonObjectOrNull(text: String?): JsonObject? = parseJsonOrNull(text) as? JsonObject

fun JsonElement.toJsonText(): String = toString()

fun JsonElement.toPrettyJsonText(): String = prettyJson.encodeToString(JsonElement.serializer(), this)

// ------------------------------------------------------------ accessors
// Wrong JSON type reads as absent; validators upstream report damage.

fun JsonObject.stringOrNull(key: String): String? {
    val p = this[key] as? JsonPrimitive ?: return null
    return if (p.isString) p.contentOrNull else null
}

fun JsonObject.boolOrNull(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

fun JsonObject.longOrNull(key: String): Long? =
    (this[key] as? JsonPrimitive)?.longOrNull
        ?: (this[key] as? JsonPrimitive)?.doubleOrNull?.toLong()

fun JsonObject.doubleOrNull(key: String): Double? =
    (this[key] as? JsonPrimitive)?.doubleOrNull

fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? JsonArray)?.mapNotNull { el ->
        (el as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    } ?: emptyList()

fun JsonElement?.asStringOrNull(): String? {
    val p = this as? JsonPrimitive ?: return null
    return if (p.isString) p.contentOrNull else null
}

fun stringArrayJson(values: List<String>): JsonArray =
    JsonArray(values.map { JsonPrimitive(it) })

/** Copy of this object without [keys]. */
fun JsonObject.withoutKeys(keys: Set<String>): JsonObject =
    JsonObject(filterKeys { it !in keys })

/** Copy of this object with [entries] overlaid (existing keys keep position). */
fun JsonObject.overlay(entries: Map<String, JsonElement>): JsonObject {
    if (entries.isEmpty()) return this
    val merged = LinkedHashMap<String, JsonElement>(this)
    merged.putAll(entries)
    return JsonObject(merged)
}

/**
 * Recursively delete every `potatoMode` key. Potato is device-local
 * (Phase 0 ruling 7): it is stripped on backup import by the contracts
 * parser and stripped again here on export, so it can never leak into an
 * export, a backup, or stored settings_json through this layer.
 */
fun stripPotatoMode(element: JsonElement): JsonElement {
    // Iterative post-order rebuild: hostile nesting depth cannot
    // overflow the stack (backup parser caps depth, stored payloads
    // are not re-capped).
    val rebuilt = java.util.IdentityHashMap<JsonElement, JsonElement>()
    val stack = ArrayDeque<Pair<JsonElement, Boolean>>()
    stack.addLast(element to false)
    while (stack.isNotEmpty()) {
        val (node, expanded) = stack.removeLast()
        if (!expanded) {
            stack.addLast(node to true)
            when (node) {
                is JsonObject -> node.values.forEach { stack.addLast(it to false) }
                is JsonArray -> node.forEach { stack.addLast(it to false) }
                else -> Unit
            }
        } else {
            rebuilt[node] = when (node) {
                is JsonObject -> JsonObject(
                    node.entries
                        .filter { it.key != "potatoMode" }
                        .associate { it.key to (rebuilt[it.value] ?: it.value) },
                )
                is JsonArray -> JsonArray(node.map { rebuilt[it] ?: it })
                else -> node
            }
        }
    }
    return rebuilt[element] ?: element
}

fun stripPotatoModeFromObject(obj: JsonObject): JsonObject =
    stripPotatoMode(obj) as JsonObject

// ------------------------------------------------------------ questions

/** Structured fields that belong to specific question types (strict import). */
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

private val tutorWhyCorrectTypes = setOf(
    QuestionType.MULTIPLE_CHOICE, QuestionType.MULTIPLE_SELECT, QuestionType.TRUE_FALSE,
)

fun tutorDtoToJson(tutor: TutorDto, type: QuestionType): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    tutor.simple?.let { fields["simple"] = JsonPrimitive(it) }
    // whyCorrect is forbidden off MC/MS/TF in strict import; never emit it there.
    if (type in tutorWhyCorrectTypes) {
        tutor.whyCorrect?.let { fields["whyCorrect"] = JsonPrimitive(it) }
    }
    tutor.mnemonic?.let { fields["mnemonic"] = JsonPrimitive(it) }
    tutor.example?.let { fields["example"] = JsonPrimitive(it) }
    if (tutor.whyWrong.isNotEmpty()) {
        fields["whyWrong"] = JsonArray(tutor.whyWrong.map { entry ->
            JsonObject(
                mapOf(
                    "option" to JsonPrimitive(entry.option),
                    "why" to JsonPrimitive(entry.why),
                ),
            )
        })
    }
    return JsonObject(fields)
}

/**
 * Rebuild the full structured question JSON from a DTO (incl. tutor).
 * Only fields that belong to the question's type are emitted, empty
 * optional collections and null optionals are omitted (never JSON null),
 * so the result re-imports under strict rules whenever the DTO was valid.
 */
fun questionDtoToJson(dto: QuestionDto, questionId: String): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["id"] = JsonPrimitive(questionId)
    fields["type"] = JsonPrimitive(dto.type.wireName)
    fields["question"] = JsonPrimitive(dto.question)
    fields["answer"] = JsonPrimitive(dto.answer)
    fields["difficulty"] = JsonPrimitive(dto.difficulty)
    fun putList(key: String, values: List<String>) {
        val allowed = crossTypeFields[key]
        if (values.isNotEmpty() && (allowed == null || dto.type in allowed)) {
            fields[key] = stringArrayJson(values)
        }
    }
    putList("options", dto.options)
    putList("correctOptions", dto.correctOptions)
    putList("items", dto.items)
    if (dto.pairs.isNotEmpty() && dto.type == QuestionType.MATCHING) {
        fields["pairs"] = JsonArray(dto.pairs.map { pair ->
            JsonObject(
                mapOf(
                    "left" to JsonPrimitive(pair.left),
                    "right" to JsonPrimitive(pair.right),
                ),
            )
        })
    }
    putList("blanks", dto.blanks)
    // wordBank pool is required by strict import even when small; emit it
    // whenever the type is word-bank so a re-import does not lose the key.
    if (dto.type == QuestionType.WORD_BANK) {
        fields["wordBank"] = stringArrayJson(dto.wordBank)
    }
    dto.explanation?.let { fields["explanation"] = JsonPrimitive(it) }
    dto.incorrectExplanation?.let { fields["incorrectExplanation"] = JsonPrimitive(it) }
    dto.concept?.let { fields["concept"] = JsonPrimitive(it) }
    dto.hint?.let { fields["hint"] = JsonPrimitive(it) }
    if (dto.tags.isNotEmpty()) fields["tags"] = stringArrayJson(dto.tags)
    dto.tutor?.let { tutor ->
        val tutorJson = tutorDtoToJson(tutor, dto.type)
        if (tutorJson.isNotEmpty()) fields["tutor"] = tutorJson
    }
    return JsonObject(fields)
}

/** Plain text folded into the search body for one question. */
fun questionSearchBodyText(dto: QuestionDto): String = listOf(
    dto.answer,
    dto.concept.orEmpty(),
    dto.explanation.orEmpty(),
    dto.incorrectExplanation.orEmpty(),
    dto.hint.orEmpty(),
    dto.tags.joinToString(" "),
    dto.options.joinToString(" "),
    dto.correctOptions.joinToString(" "),
    dto.items.joinToString(" "),
    dto.pairs.joinToString(" ") { "${it.left} ${it.right}" },
    dto.blanks.joinToString(" "),
    dto.wordBank.joinToString(" "),
    dto.tutor?.whyCorrect.orEmpty(),
    dto.tutor?.simple.orEmpty(),
).filter { it.isNotBlank() }.joinToString(" ")

/** Tolerant DTO read of a stored question payload (backup/demo shapes). */
fun questionJsonToDto(obj: JsonObject): QuestionDto? {
    val type = obj.stringOrNull("type")?.let { QuestionTypeRegistry.nativeFromWireName(it) } ?: return null
    val question = obj.stringOrNull("question") ?: return null
    val options = obj.stringList("options")
    val correctOptions = obj.stringList("correctOptions")
    val items = obj.stringList("items")
    val blanks = obj.stringList("blanks")
    val pairs = (obj["pairs"] as? JsonArray)?.mapNotNull { el ->
        val pair = el as? JsonObject ?: return@mapNotNull null
        val left = pair.stringOrNull("left") ?: return@mapNotNull null
        val right = pair.stringOrNull("right") ?: return@mapNotNull null
        MatchPairDto(left, right)
    } ?: emptyList()
    val authored = (obj["answer"] as? JsonPrimitive)?.contentOrNull
    val derived = when (type) {
        QuestionType.MULTIPLE_SELECT ->
            if (correctOptions.isNotEmpty()) stringArrayJson(correctOptions).toString() else null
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
    val tutorObj = obj["tutor"] as? JsonObject
    val tutor = tutorObj?.let {
        TutorDto(
            simple = it.stringOrNull("simple"),
            whyCorrect = it.stringOrNull("whyCorrect"),
            mnemonic = it.stringOrNull("mnemonic"),
            example = it.stringOrNull("example"),
            whyWrong = (it["whyWrong"] as? JsonArray)?.mapNotNull { el ->
                val entry = el as? JsonObject ?: return@mapNotNull null
                val option = entry.stringOrNull("option") ?: return@mapNotNull null
                val why = entry.stringOrNull("why") ?: entry.stringOrNull("reason")
                    ?: return@mapNotNull null
                WhyWrongDto(option, why)
            } ?: emptyList(),
        )
    }
    val difficulty = obj.stringOrNull("difficulty")
        ?.takeIf { it in setOf("easy", "medium", "hard") } ?: "medium"
    return QuestionDto(
        id = obj.stringOrNull("id")?.takeIf { it.isNotBlank() },
        type = type,
        question = question,
        answer = if (type == QuestionType.TRUE_FALSE) answer.trim().lowercase() else answer,
        difficulty = difficulty,
        options = options,
        correctOptions = correctOptions,
        explanation = obj.stringOrNull("explanation"),
        incorrectExplanation = obj.stringOrNull("incorrectExplanation"),
        concept = obj.stringOrNull("concept"),
        hint = obj.stringOrNull("hint"),
        tags = obj.stringList("tags"),
        items = items,
        pairs = pairs,
        blanks = blanks,
        wordBank = obj.stringList("wordBank"),
        tutor = tutor,
    )
}

fun questionDtoToModel(dto: QuestionDto, questionId: String): Question = Question(
    id = QuestionId(questionId),
    type = dto.type,
    question = dto.question,
    answer = dto.answer,
    difficulty = Difficulty.fromWireName(dto.difficulty) ?: Difficulty.MEDIUM,
    options = dto.options,
    correctOptions = dto.correctOptions,
    items = dto.items,
    pairs = dto.pairs.map { MatchPair(it.left, it.right) },
    blanks = dto.blanks,
    wordBank = dto.wordBank,
    explanation = dto.explanation,
    incorrectExplanation = dto.incorrectExplanation,
    concept = dto.concept,
    hint = dto.hint,
    tags = dto.tags,
    tutor = dto.tutor?.let {
        TutorNotes(
            simple = it.simple,
            whyCorrect = it.whyCorrect,
            mnemonic = it.mnemonic,
            example = it.example,
            whyWrong = it.whyWrong.map { entry -> WhyWrong(entry.option, entry.why) },
        )
    },
)

/**
 * Reconstruct the domain [Question] from a stored payload_json.
 * Falls back to the row's prompt/answer text if the payload is damaged,
 * so a single bad row degrades instead of breaking the whole deck.
 */
fun questionPayloadToModel(
    payloadJson: String,
    questionId: String,
    typeWireName: String,
    promptText: String,
    answerText: String?,
    difficultyWireName: String,
    concept: String?,
): Question {
    val dto = parseJsonObjectOrNull(payloadJson)?.let { questionJsonToDto(it) }
    if (dto != null) return questionDtoToModel(dto, questionId)
    return Question(
        id = QuestionId(questionId),
        type = QuestionTypeRegistry.nativeFromWireName(typeWireName) ?: QuestionType.FLASHCARD,
        question = promptText,
        answer = answerText ?: "",
        difficulty = Difficulty.fromWireName(difficultyWireName) ?: Difficulty.MEDIUM,
        concept = concept,
    )
}

/**
 * Strict-import-safe view of a stored question payload: only known
 * question fields, no JSON nulls, no cross-type fields, whyCorrect only
 * on MC/MS/TF, canonical answer present. Used for single-deck export.
 */
fun strictQuestionJson(payload: JsonObject, questionId: String): JsonObject? {
    val dto = questionJsonToDto(payload) ?: return null
    return questionDtoToJson(dto, questionId)
}

// ------------------------------------------------------------ progress

/** Progress fields carried by columns; everything else stays in payload. */
val progressColumnKeys: Set<String> = setOf(
    "xp", "lifetimeXp", "totalAnswered", "totalCorrect", "totalIncorrect",
    "totalSkipped", "studyTimeMs", "streak", "longestStreak", "lastStudyDay",
    "nightOwl", "earlyBird", "perfectQuizzes", "quizzesCompleted",
    "bestAccuracy", "bestCombo",
)

/** studyDays map from a progress payload object (tolerant). */
fun studyDaysFromProgressJson(obj: JsonObject?): Map<String, Int> {
    val days = obj?.get("studyDays") as? JsonObject ?: return emptyMap()
    return days.entries.mapNotNull { (day, value) ->
        // Corrupt-state repair (web #122): "__"-prefixed keys are flags
        // (see progressFromJson), never days; counts clamp at 0 and a
        // non-finite count drops instead of persisting as garbage.
        if (day.startsWith("__")) return@mapNotNull null
        val raw = (value as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        if (!raw.isFinite()) return@mapNotNull null
        day to raw.toInt().coerceAtLeast(0)
    }.toMap()
}

fun conceptStatsFromProgressJson(obj: JsonObject?): Map<String, ConceptStat> {
    val stats = obj?.get("conceptStats") as? JsonObject ?: return emptyMap()
    return stats.entries.mapNotNull { (concept, value) ->
        val entry = value as? JsonObject ?: return@mapNotNull null
        // Corrupt-state repair (web #122): totals clamp at 0 and
        // correct can never exceed total (>100% concept accuracy).
        val total = (entry.longOrNull("total") ?: 0L)
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        concept to ConceptStat(
            correct = (entry.longOrNull("correct") ?: 0L)
                .coerceIn(0L, total.toLong()).toInt(),
            total = total,
        )
    }.toMap()
}

fun unlockedAchievementsFromProgressJson(obj: JsonObject?): List<String> =
    (obj?.stringList("unlockedAchievements") ?: emptyList())
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

/**
 * Full web Progress JSON: unknown fields from [payload] preserved,
 * column-backed fields and studyDays/conceptStats/unlockedAchievements
 * overlaid from [progress] (the live projection).
 */
fun progressToJson(progress: Progress, payload: JsonObject?): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    payload?.forEach { (key, value) ->
        if (key != "potatoMode") fields[key] = stripPotatoMode(value)
    }
    fields["xp"] = JsonPrimitive(progress.xp)
    fields["lifetimeXp"] = JsonPrimitive(progress.lifetimeXp)
    fields["totalAnswered"] = JsonPrimitive(progress.totalAnswered)
    fields["totalCorrect"] = JsonPrimitive(progress.totalCorrect)
    fields["totalIncorrect"] = JsonPrimitive(progress.totalIncorrect)
    fields["totalSkipped"] = JsonPrimitive(progress.totalSkipped)
    fields["studyTimeMs"] = JsonPrimitive(progress.studyTimeMs)
    fields["streak"] = JsonPrimitive(progress.streak)
    fields["longestStreak"] = JsonPrimitive(progress.longestStreak)
    // lastStudyDay is string|null on web; preserve the null explicitly.
    fields["lastStudyDay"] = progress.lastStudyDay?.let { JsonPrimitive(it) } ?: JsonNull
    fields["studyDays"] = JsonObject(
        progress.studyDays.mapValues { JsonPrimitive(it.value) },
    )
    fields["nightOwl"] = JsonPrimitive(progress.nightOwl)
    fields["earlyBird"] = JsonPrimitive(progress.earlyBird)
    fields["unlockedAchievements"] = stringArrayJson(progress.unlockedAchievements)
    fields["perfectQuizzes"] = JsonPrimitive(progress.perfectQuizzes)
    fields["quizzesCompleted"] = JsonPrimitive(progress.quizzesCompleted)
    fields["bestAccuracy"] = JsonPrimitive(progress.bestAccuracy)
    fields["bestCombo"] = JsonPrimitive(progress.bestCombo)
    fields["appliedSessionIds"] = stringArrayJson(progress.appliedSessionIds.takeLast(512))
    fields["conceptStats"] = JsonObject(
        progress.conceptStats.mapValues { (_, stat) ->
            JsonObject(
                mapOf(
                    "correct" to JsonPrimitive(stat.correct),
                    "total" to JsonPrimitive(stat.total),
                ),
            )
        },
    )
    return JsonObject(fields)
}

private fun studyDayFlag(obj: JsonObject, key: String): Boolean {
    val days = obj["studyDays"] as? JsonObject ?: return false
    val value = days[key] as? JsonPrimitive ?: return false
    return value.doubleOrNull?.let { it.isFinite() && it != 0.0 }
        ?: (value.contentOrNull == "true")
}

/** Tolerant Progress read from a web progress object (backup restore). */
fun progressFromJson(obj: JsonObject?): Progress {
    if (obj == null) return Progress()
    fun long(key: String): Long = (obj.longOrNull(key) ?: 0L).coerceAtLeast(0L)
    fun int(key: String): Int =
        (obj.longOrNull(key) ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    fun bool(key: String): Boolean = obj.boolOrNull(key) ?: false
    return Progress(
        xp = long("xp"),
        lifetimeXp = long("lifetimeXp"),
        totalAnswered = int("totalAnswered"),
        totalCorrect = int("totalCorrect"),
        totalIncorrect = int("totalIncorrect"),
        totalSkipped = int("totalSkipped"),
        studyTimeMs = long("studyTimeMs"),
        streak = int("streak"),
        longestStreak = int("longestStreak"),
        lastStudyDay = obj.stringOrNull("lastStudyDay")
            ?.trim()?.takeIf { it.isNotEmpty() },
        studyDays = studyDaysFromProgressJson(obj),
        // Legacy web encoded these as "__nightowl"/"__earlybird"
        // studyDays flags; honour either spelling (web #122).
        nightOwl = bool("nightOwl") || studyDayFlag(obj, "__nightowl"),
        earlyBird = bool("earlyBird") || studyDayFlag(obj, "__earlybird"),
        unlockedAchievements = unlockedAchievementsFromProgressJson(obj),
        perfectQuizzes = int("perfectQuizzes"),
        quizzesCompleted = int("quizzesCompleted"),
        bestAccuracy = obj.doubleOrNull("bestAccuracy")
            ?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 0.0,
        bestCombo = int("bestCombo"),
        conceptStats = conceptStatsFromProgressJson(obj),
        appliedSessionIds = (obj.stringList("appliedSessionIds") ?: emptyList())
            .map { it.trim() }.filter { it.isNotEmpty() }
            .distinct().takeLast(512),
    )
}
