package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.LenientImportParser
import io.github.frxdwashere.knowly.core.contracts.MatchPairDto
import io.github.frxdwashere.knowly.core.contracts.QuestionDto
import io.github.frxdwashere.knowly.core.contracts.TutorDto
import io.github.frxdwashere.knowly.core.contracts.WhyWrongDto
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.data.library.DeckContentUpdate
import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.generation.ProfileKind
import io.github.frxdwashere.knowly.data.library.importing.StagedDeck
import io.github.frxdwashere.knowly.data.library.importing.StagedImport
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestion
import io.github.frxdwashere.knowly.data.library.importing.mergeDeckPreservingState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure mapping for the lossless deck-editor save
 * ([io.github.frxdwashere.knowly.data.library.KnowlyRepository.updateDeck])
 * and for deck-replace preservation generally.
 *
 * Preservation contract: an authored/edit payload only carries the
 * editable fields (title, subject, description, tags, STEM flags,
 * questions). Everything else the stored deck carries — colour,
 * `labelIds`, `linkedModuleIds`, favourite, learning path, length
 * preset and unknown/future payload fields — survives a replace
 * unless the incoming payload explicitly carries its own value.
 * Editable fields are authoritative in the other direction: clearing
 * the description/tags/flags in the editor deletes them from the
 * payload instead of resurrecting the stored copy.
 */

/** Deck payload keys the editor/authored format owns. */
val deckEditablePayloadKeys: Set<String> = setOf(
    "title", "subject", "description", "tags",
    "isSTEM", "needsEquations", "needsGraphs",
)

/** Question payload keys the editor/authored format owns. */
private val questionEditableKeys: Set<String> = setOf(
    "id", "type", "question", "answer", "difficulty", "options",
    "correctOptions", "items", "pairs", "blanks", "wordBank",
    "explanation", "incorrectExplanation", "concept", "hint", "tags",
    "tutor",
)

/**
 * Stored deck payload after a content replace: existing payload as the
 * base (colour/labels/linked modules/learning path/unknown fields
 * survive), editable keys rewritten from [incoming] (absent editable
 * values are deleted, never resurrected), and any non-editable key the
 * incoming payload explicitly carries wins over the stored one.
 * Study-state keys and `potatoMode` never enter the payload.
 */
fun mergeDeckPayloadPreserving(
    existingPayloadJson: String?,
    incoming: StagedDeck,
): String? {
    val fields = LinkedHashMap<String, JsonElement>()
    parseJsonObjectOrNull(existingPayloadJson)?.forEach { (key, value) ->
        if (key !in deckEditablePayloadKeys &&
            key !in deckStudyStateKeys && key != "potatoMode"
        ) {
            fields[key] = stripPotatoMode(value)
        }
    }
    // Non-editable keys the incoming payload carries explicitly
    // (backup replace: colour, labels, linked modules, favourite,
    // learning path, unknown fields) win over the stored copy.
    parseJsonObjectOrNull(incoming.payloadJson)?.forEach { (key, value) ->
        if (key !in deckEditablePayloadKeys &&
            key !in deckStudyStateKeys && key != "potatoMode"
        ) {
            fields[key] = stripPotatoMode(value)
        }
    }
    // Editable keys, synced from the incoming columns so payload and
    // columns can never disagree after a replace.
    fields["title"] = JsonPrimitive(incoming.title)
    fields["subject"] = JsonPrimitive(incoming.subject)
    incoming.description?.let { fields["description"] = JsonPrimitive(it) }
    if (incoming.tags.isNotEmpty()) {
        fields["tags"] = stringArrayJson(incoming.tags)
    }
    incoming.isStem?.let { fields["isSTEM"] = JsonPrimitive(it) }
    incoming.needsEquations?.let {
        fields["needsEquations"] = JsonPrimitive(it)
    }
    incoming.needsGraphs?.let { fields["needsGraphs"] = JsonPrimitive(it) }
    // Colour may live only in the payload (legacy rows); keep the
    // column and payload in agreement when either side knows it.
    val color = incoming.colorToken ?: fields["color"]?.let {
        (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content
    }
    color?.let { fields["color"] = JsonPrimitive(it) }
    return JsonObject(fields).toJsonText()
}

/**
 * Full deck-row merge for a replace: scalar preservation
 * ([mergeDeckPreservingState]) plus payload preservation. The applier
 * runs this for every same-id deck replace — import, Forge replace
 * and editor update alike — so no replace path can drop colour,
 * labels or linked modules again.
 */
fun mergeStagedDeckPreservingState(
    existing: StagedDeck,
    incoming: StagedDeck,
): StagedDeck {
    val merged = mergeDeckPreservingState(existing, incoming)
    var payload = mergeDeckPayloadPreserving(existing.payloadJson, merged)
    val payloadObject = parseJsonObjectOrNull(payload)
    val payloadColor = payloadObject?.stringOrNull("color")
    // Favourite is OR-preserved in the columns; keep the payload copy
    // in agreement so no reader sees a stale explicit false.
    if (merged.favorite && payloadObject != null &&
        (payloadObject["favorite"] as? JsonPrimitive)?.content != "true"
    ) {
        val fields = LinkedHashMap(payloadObject)
        fields["favorite"] = JsonPrimitive(true)
        payload = JsonObject(fields).toJsonText()
    }
    return merged.copy(
        colorToken = merged.colorToken ?: payloadColor,
        payloadJson = payload,
    )
}

/**
 * Stored question payload after an edit: the edited question's known
 * fields are authoritative (cross-type/removed keys are deleted, not
 * resurrected), unknown/future keys from the stored payload survive,
 * including unknown tutor sub-keys.
 */
fun mergeQuestionPayloadPreserving(
    existingPayloadJson: String?,
    edited: JsonObject,
): JsonObject {
    val existing = parseJsonObjectOrNull(existingPayloadJson)
        ?: return stripPotatoModeFromObject(edited)
    val fields = LinkedHashMap<String, JsonElement>()
    existing.forEach { (key, value) ->
        if (key !in questionEditableKeys && key != "potatoMode") {
            fields[key] = stripPotatoMode(value)
        }
    }
    // Unknown tutor sub-keys survive; known tutor keys come from the
    // edit (or stay deleted when the edit removed the tutor).
    val existingTutor = existing["tutor"] as? JsonObject
    val editedTutor = edited["tutor"] as? JsonObject
    val tutorFields = LinkedHashMap<String, JsonElement>()
    existingTutor?.forEach { (key, value) ->
        if (key !in TUTOR_EDITABLE_KEYS && key != "potatoMode") {
            tutorFields[key] = stripPotatoMode(value)
        }
    }
    editedTutor?.forEach { (key, value) -> tutorFields[key] = value }
    edited.forEach { (key, value) ->
        if (key != "tutor") fields[key] = value
    }
    if (tutorFields.isNotEmpty()) fields["tutor"] = JsonObject(tutorFields)
    return stripPotatoModeFromObject(JsonObject(fields))
}

private val TUTOR_EDITABLE_KEYS: Set<String> = setOf(
    "simple", "whyCorrect", "mnemonic", "example", "whyWrong",
)

/** Model question -> authored DTO (canonical answer re-derived). */
fun questionToDto(question: Question): QuestionDto = QuestionDto(
    id = question.id.value,
    type = question.type,
    question = question.question,
    answer = question.canonicalAnswer(),
    difficulty = question.difficulty.wireName,
    options = question.options,
    correctOptions = question.correctOptions,
    explanation = question.explanation,
    incorrectExplanation = question.incorrectExplanation,
    concept = question.concept,
    hint = question.hint,
    tags = question.tags,
    items = question.items,
    pairs = question.pairs.map { MatchPairDto(it.left, it.right) },
    blanks = question.blanks,
    wordBank = question.wordBank,
    tutor = question.tutor?.let { tutor ->
        TutorDto(
            simple = tutor.simple,
            whyCorrect = tutor.whyCorrect,
            mnemonic = tutor.mnemonic,
            example = tutor.example,
            whyWrong = tutor.whyWrong.map { WhyWrongDto(it.option, it.why) },
        )
    },
)

/** Authored deck JSON for [update] (editable fields only). */
fun deckContentUpdateToAuthoredJson(update: DeckContentUpdate): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["title"] = JsonPrimitive(update.title)
    fields["subject"] = JsonPrimitive(update.subject.ifBlank { "General" })
    update.description?.takeIf { it.isNotBlank() }?.let {
        fields["description"] = JsonPrimitive(it)
    }
    if (update.tags.isNotEmpty()) fields["tags"] = stringArrayJson(update.tags)
    update.isSTEM?.let { fields["isSTEM"] = JsonPrimitive(it) }
    update.needsEquations?.let { fields["needsEquations"] = JsonPrimitive(it) }
    update.needsGraphs?.let { fields["needsGraphs"] = JsonPrimitive(it) }
    fields["questions"] = JsonArray(
        update.questions.map { question ->
            questionDtoToJson(questionToDto(question), question.id.value)
        },
    )
    return JsonObject(fields)
}

/**
 * Validate [update] to the same bar as the import save it replaces
 * (lenient tutor regime, everything else strict) plus identity rules
 * the authored format cannot express: question ids must be present
 * and unique, because study state keys on them and an edit must
 * never silently re-key a card. Returns problem strings; empty = ok.
 */
fun validateDeckContentUpdate(update: DeckContentUpdate): List<String> {
    val problems = mutableListOf<String>()
    val seenIds = HashSet<String>()
    for (question in update.questions) {
        val id = question.id.value
        if (id.isBlank()) {
            problems += "A question has a blank id; study state cannot key on it."
        } else if (!seenIds.add(id)) {
            problems += "Duplicate question id '$id' in the edited deck."
        }
    }
    if (problems.isNotEmpty()) return problems
    val result = LenientImportParser.parse(
        deckContentUpdateToAuthoredJson(update).toJsonText(),
    )
    if (!result.report.isValid) {
        problems += result.report.errors.map { "${it.path}: ${it.message}" }
    }
    return problems
}

/**
 * Stage [update] as a same-id deck replace for the import applier.
 * [existingQuestionPayloads] (question id -> stored payload_json)
 * feeds unknown-field preservation per kept question. The staged
 * deck carries no colour/favourite/labels: the applier's preserving
 * merge fills them from the stored row.
 */
fun deckContentUpdateToStagedImport(
    deckId: String,
    update: DeckContentUpdate,
    profileId: String,
    existingQuestionPayloads: Map<String, String> = emptyMap(),
): StagedImport {
    val subject = update.subject.ifBlank { "General" }
    val description = update.description?.takeIf { it.isNotBlank() }
    val payloadFields = LinkedHashMap<String, JsonElement>()
    payloadFields["title"] = JsonPrimitive(update.title)
    payloadFields["subject"] = JsonPrimitive(subject)
    description?.let { payloadFields["description"] = JsonPrimitive(it) }
    if (update.tags.isNotEmpty()) {
        payloadFields["tags"] = stringArrayJson(update.tags)
    }
    update.isSTEM?.let { payloadFields["isSTEM"] = JsonPrimitive(it) }
    update.needsEquations?.let {
        payloadFields["needsEquations"] = JsonPrimitive(it)
    }
    update.needsGraphs?.let { payloadFields["needsGraphs"] = JsonPrimitive(it) }

    val deck = StagedDeck(
        deckId = deckId,
        title = update.title,
        subject = subject,
        description = description,
        tags = update.tags,
        isStem = update.isSTEM,
        needsEquations = update.needsEquations,
        needsGraphs = update.needsGraphs,
        payloadJson = JsonObject(payloadFields).toJsonText(),
    )
    val questions = update.questions.mapIndexed { index, question ->
        val dto = questionToDto(question)
        val editedJson = questionDtoToJson(dto, question.id.value)
        val payload = mergeQuestionPayloadPreserving(
            existingQuestionPayloads[question.id.value],
            editedJson,
        )
        StagedQuestion(
            deckId = deckId,
            questionId = question.id.value,
            type = question.type.wireName,
            difficulty = question.difficulty.wireName,
            concept = question.concept,
            sortIndex = index,
            promptText = question.question,
            answerText = dto.answer,
            payloadJson = payload.toJsonText(),
            searchBodyText = questionSearchBodyText(dto),
        )
    }
    return StagedImport(
        profileId = profileId,
        profileKind = ProfileKind.LOCAL,
        source = GenerationSource.DECK_IMPORT,
        decks = listOf(deck),
        questions = questions,
    )
}
