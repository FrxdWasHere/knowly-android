package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.domain.DeckSplitGroup
import io.github.frxdwashere.knowly.core.domain.DeckSplitMode
import io.github.frxdwashere.knowly.core.domain.buildSplitDeckPiece
import io.github.frxdwashere.knowly.core.domain.isMoreAdvancedSrsCard
import io.github.frxdwashere.knowly.core.domain.mergeDeckColor
import io.github.frxdwashere.knowly.core.domain.mergeDecks
import io.github.frxdwashere.knowly.core.domain.normalizeSplitSize
import io.github.frxdwashere.knowly.core.domain.splitDeckGroups
import io.github.frxdwashere.knowly.core.domain.splitPieceColor
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.backup.PRESERVED_POSITION_KEY
import io.github.frxdwashere.knowly.data.library.backup.PRESERVED_POSITION_QUESTION_KEY
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobQuarantineReason
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.backup.PreservedPoolState
import io.github.frxdwashere.knowly.data.library.backup.normalizePreservedEntries
import io.github.frxdwashere.knowly.data.library.backup.parsePreservedExamQuestions
import io.github.frxdwashere.knowly.data.library.backup.preservedBlobQuarantineReason
import io.github.frxdwashere.knowly.data.library.backup.stripPreservedPositionMirror
import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.generation.ProfileKind
import io.github.frxdwashere.knowly.data.library.importing.StagedDeck
import io.github.frxdwashere.knowly.data.library.importing.StagedImport
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestion
import io.github.frxdwashere.knowly.data.library.importing.StagedSrsCard
import io.github.frxdwashere.knowly.data.library.mapping.deckStudyStateKeys
import io.github.frxdwashere.knowly.data.library.mapping.mergeQuestionPayloadPreserving
import io.github.frxdwashere.knowly.data.library.mapping.overlay
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.questionDtoToJson
import io.github.frxdwashere.knowly.data.library.mapping.questionSearchBodyText
import io.github.frxdwashere.knowly.data.library.mapping.questionToDto
import io.github.frxdwashere.knowly.data.library.mapping.stringArrayJson
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import io.github.frxdwashere.knowly.data.library.mapping.stripPotatoModeFromObject
import io.github.frxdwashere.knowly.data.library.mapping.toJsonText
import io.github.frxdwashere.knowly.data.library.mapping.withoutKeys
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure planning for deck merge/split (web deck-tools parity): turn
 * the stored source decks into a staged import of the result decks
 * plus the source ids to remove, all applied by the import applier
 * in one candidate-generation swap — so the pre-merge/split library
 * becomes the recovery generation and a failed apply changes
 * nothing.
 *
 * The domain builders ([mergeDecks], [splitDeckGroups],
 * [buildSplitDeckPiece]) own the web semantics over the native
 * nine-type pool. This layer adds what storage knows and the model
 * does not:
 * - preserved exam-grade questions (the side-channel blob) follow
 *   the same rule as native cards: merge dedupes them by id
 *   first-wins into the merged deck; split partitions them by the
 *   same tag/size rule into the matching piece (a piece holding
 *   only exam-grade cards is still a real deck);
 * - stored card rows (unknown SRS payload fields, flag-only rows)
 *   are carried, not rebuilt from the model: merge keeps the more
 *   advanced schedule, ORs the flags, and takes the first note;
 * - unknown question/deck payload fields survive via the same
 *   preserving merges the deck editor save uses; a split piece
 *   keeps the original payload minus its learning path (paths are
 *   derived per deck on Android, and the original path references
 *   cards the piece does not hold);
 * - duplicate native question ids landing in one piece (possible
 *   in the web model, impossible in stored rows) are suffixed like
 *   import does, with their card row duplicated, instead of
 *   failing the whole split.
 *
 * Orphan card rows of the source decks (questions already removed
 * by earlier edits) do not ride into the result: web replaces the
 * decks wholesale, and the recovery generation retains them.
 */

/** One stored source deck, as loaded for a merge/split plan. */
internal data class DeckToolsSource(
    val deck: Deck,
    /** Stored deck payload_json (learning path, unknown fields). */
    val payloadJson: String?,
    /** Stored question payloads by question id (first copy wins). */
    val questionPayloads: Map<String, String>,
    /** Every stored card row of the deck, orphans included. */
    val cards: List<StagedSrsCard>,
    val sortIndex: Int,
)

/** A planned merge/split, ready for the applier's atomic swap. */
internal data class DeckToolsPlan(
    val staged: StagedImport,
    val removeDeckIds: Set<String>,
    /**
     * Whole replacement preserved pool for the swap, or null
     * to leave the copied pool untouched — an absent pool
     * stays absent (never invented as `[]`, which would
     * change the backup state key) when no result deck
     * carries exam-grade questions.
     */
    val preservedBlobJson: String?,
    /**
     * Card rows for preserved exam-grade questions. They cannot ride
     * in [StagedImport.srsCards] (staged validation keys cards to
     * staged native questions), so the applier inserts them beside
     * the staged cards in the same transaction.
     */
    val extraCards: List<StagedSrsCard>,
    val newDeckIds: List<String>,
)

/** One result deck plus the exam-grade questions assigned to it. */
private data class ResultDeck(
    val deck: Deck,
    val payloadBaseJson: String?,
    val preserved: List<PreservedExamQuestion>,
    val sortIndex: Int,
)

/**
 * Plan merging [sources] (in pick order) into one deck, or null
 * when fewer than two sources are given, or when the preserved
 * pool cannot be rewritten safely ([preservedPool] untrusted,
 * or present but corrupt/non-array — rewriting it whole would
 * silently destroy every other container's exam-grade
 * questions, the refusal editor save already makes; a blank
 * pool carries no entries and rewrites like an empty one).
 * Blank [title] falls back to web's "Merged deck"; blank
 * [subject] to the first deck's.
 */
internal fun planDeckMerge(
    profileId: String,
    sources: List<DeckToolsSource>,
    title: String,
    subject: String,
    newDeckId: String,
    nowMs: Long,
    deckCount: Int,
    preservedPool: PreservedPoolState,
): DeckToolsPlan? {
    if (sources.size < 2) return null
    val preservedBlobJson =
        (rewritablePreservedPoolJson(preservedPool) ?: return null).json
    val merged = mergeDecks(
        decks = sources.map { it.deck },
        newId = DeckId(newDeckId),
        title = title.trim().ifBlank { "Merged deck" },
        subject = subject.trim().ifBlank { sources.first().deck.subject },
        color = mergeDeckColor(deckCount),
        nowMs = nowMs,
    ) ?: return null

    val preserved = preservedForDecks(preservedBlobJson, sources.map { it.deck.id.value })
    // Exam-grade pool dedupes by id, first deck wins — the same rule
    // the domain merge applies to native questions. An exam-grade id
    // colliding with a surviving native id keeps the native card
    // (import's identity rule), so it is dropped here.
    val nativeIds = merged.questions.mapTo(HashSet()) { it.id.value }
    val seenPreserved = HashSet<String>()
    val mergedPreserved = preserved.filter { entry ->
        entry.question.id !in nativeIds && seenPreserved.add(entry.question.id)
    }

    return buildPlan(
        profileId = profileId,
        sources = sources,
        results = listOf(
            ResultDeck(
                deck = merged,
                payloadBaseJson = null,
                preserved = mergedPreserved,
                sortIndex = sources.minOf { it.sortIndex },
            ),
        ),
        preservedBlobJson = preservedBlobJson,
        mergeCards = true,
    )
}

/**
 * Plan splitting [source] by tag or size, or null when the split
 * would produce fewer than two non-empty pieces (web refuses the
 * same way), or when the preserved pool cannot be rewritten
 * safely (see [planDeckMerge]). [newDeckId] mints each piece id
 * in piece order.
 * [pickedTags] empty in tag mode means every tag on the deck's
 * cards, matching web's default.
 */
internal fun planDeckSplit(
    profileId: String,
    source: DeckToolsSource,
    mode: DeckSplitMode,
    size: Double,
    pickedTags: List<String>,
    newDeckId: () -> String,
    preservedPool: PreservedPoolState,
): DeckToolsPlan? {
    val preservedBlobJson =
        (rewritablePreservedPoolJson(preservedPool) ?: return null).json
    val original = source.deck
    val preserved = preservedForDecks(preservedBlobJson, listOf(original.id.value))
    val allTags = (
        original.questions.flatMap { it.tags } +
            preserved.flatMap { it.question.tags }
        ).distinct().sorted()
    val picked = pickedTags.ifEmpty { allTags }

    val groups = splitDeckGroups(original, mode, size, picked)
        .map { group -> group to mutableListOf<PreservedExamQuestion>() }
        .toMutableList()

    // Partition the exam-grade pool by the same rule. Tag mode: the
    // first picked tag the card carries, else the "other" piece
    // (created when only exam-grade cards fall there). Size mode:
    // chunks of the same size, piece by piece, extra chunks become
    // extra pieces titled like the native ones.
    when (mode) {
        DeckSplitMode.TAGS -> {
            for (entry in preserved) {
                val tag = picked.firstOrNull { it in entry.question.tags }
                val index = if (tag == null) {
                    val otherIndex = groups.indexOfFirst {
                        it.first.tags.isEmpty() &&
                            it.first.title == "${original.title} — other"
                    }
                    if (otherIndex >= 0) {
                        otherIndex
                    } else {
                        groups += DeckSplitGroup(
                            title = "${original.title} — other",
                            tags = emptyList(),
                            questions = emptyList(),
                        ) to mutableListOf()
                        groups.lastIndex
                    }
                } else {
                    groups.indexOfFirst { it.first.tags == listOf(tag) }
                }
                if (index >= 0) groups[index].second += entry
            }
        }
        DeckSplitMode.SIZE -> {
            val perDeck = normalizeSplitSize(size)
            preserved.chunked(perDeck).forEachIndexed { index, chunk ->
                while (groups.size <= index) {
                    groups += DeckSplitGroup(
                        title = "${original.title} (${groups.size + 1})",
                        tags = original.tags,
                        questions = emptyList(),
                    ) to mutableListOf()
                }
                groups[index].second += chunk
            }
        }
    }

    val pieces = groups.filter { (group, examGrade) ->
        group.questions.isNotEmpty() || examGrade.isNotEmpty()
    }
    if (pieces.size < 2) return null

    val results = pieces.mapIndexed { index, (group, examGrade) ->
        val pieceId = newDeckId()
        ResultDeck(
            deck = buildSplitDeckPiece(
                original = original,
                group = group,
                newId = DeckId(pieceId),
                color = splitPieceColor(original.color, index),
            ),
            payloadBaseJson = source.payloadJson,
            preserved = examGrade,
            sortIndex = source.sortIndex + index,
        )
    }
    return buildPlan(
        profileId = profileId,
        sources = listOf(source),
        results = results,
        preservedBlobJson = preservedBlobJson,
        mergeCards = false,
    )
}

/** Preserved exam-grade entries owned by [deckIds], in blob order. */
private fun preservedForDecks(
    preservedBlobJson: String?,
    deckIds: List<String>,
): List<PreservedExamQuestion> {
    val wanted = deckIds.toSet()
    return parsePreservedExamQuestions(preservedBlobJson)
        .filter { it.container == "deck" && it.containerId in wanted }
        // Source order first (merge first-wins), blob order within.
        .sortedBy { deckIds.indexOf(it.containerId) }
}

private fun buildPlan(
    profileId: String,
    sources: List<DeckToolsSource>,
    results: List<ResultDeck>,
    preservedBlobJson: String?,
    mergeCards: Boolean,
): DeckToolsPlan {
    // Stored question payloads, first source wins (merge) — the
    // surviving question copy is the first deck's, so its payload
    // is the one whose unknown fields must survive.
    val questionPayloads = LinkedHashMap<String, String>()
    for (source in sources) {
        for ((id, payload) in source.questionPayloads) {
            questionPayloads.putIfAbsent(id, payload)
        }
    }
    // Stored card rows by question id, in source order.
    val cardRows = LinkedHashMap<String, MutableList<StagedSrsCard>>()
    for (source in sources) {
        for (card in source.cards) {
            cardRows.getOrPut(card.questionId) { mutableListOf() } += card
        }
    }

    val stagedDecks = mutableListOf<StagedDeck>()
    val stagedQuestions = mutableListOf<StagedQuestion>()
    val stagedCards = mutableListOf<StagedSrsCard>()
    val extraCards = mutableListOf<StagedSrsCard>()

    for (result in results) {
        val deck = result.deck
        stagedDecks += StagedDeck(
            deckId = deck.id.value,
            title = deck.title,
            subject = deck.subject,
            description = deck.description,
            colorToken = deck.color.ifBlank { null },
            tags = deck.tags,
            favorite = deck.favorite,
            isStem = deck.isSTEM,
            needsEquations = deck.needsEquations,
            needsGraphs = deck.needsGraphs,
            createdAtMs = deck.createdAtMs,
            lastStudiedAtMs = deck.lastStudiedAtMs,
            sortIndex = result.sortIndex,
            payloadJson = resultPayloadJson(result),
        )

        // Native questions; a duplicate id inside one piece is
        // suffixed (import's rule) so storage can hold both
        // copies. Authored ids are reserved up front so the
        // suffix never steals a later question's id ([q, q, q-2]
        // keeps the authored q-2; its card row stays attached).
        val reservedIds = deck.questions.mapTo(HashSet()) {
            it.id.value
        }
        val usedIds = HashSet<String>()
        val seenAuthoredIds = HashSet<String>()
        val resolvedIds = deck.questions.map { question ->
            val authoredId = question.id.value
            if (seenAuthoredIds.add(authoredId)) {
                usedIds += authoredId
                authoredId
            } else {
                var candidate = authoredId
                var suffix = 2
                while (candidate in usedIds ||
                    candidate in reservedIds
                ) {
                    candidate = "$authoredId-$suffix"
                    suffix++
                }
                usedIds += candidate
                candidate
            }
        }
        deck.questions.forEachIndexed { index, question ->
            val resolvedId = resolvedIds[index]
            val dto = questionToDto(question)
            val edited = questionDtoToJson(dto, resolvedId)
            val payload = mergeQuestionPayloadPreserving(
                questionPayloads[question.id.value],
                edited,
            ).overlay(mapOf("id" to JsonPrimitive(resolvedId)))
            stagedQuestions += StagedQuestion(
                deckId = deck.id.value,
                questionId = resolvedId,
                type = question.type.wireName,
                difficulty = question.difficulty.wireName,
                concept = question.concept,
                sortIndex = index,
                promptText = question.question,
                answerText = dto.answer,
                payloadJson = payload.toJsonText(),
                searchBodyText = questionSearchBodyText(dto),
            )
            cardFor(
                rows = cardRows[question.id.value].orEmpty(),
                deckId = deck.id.value,
                questionId = resolvedId,
                merge = mergeCards,
            )?.let { stagedCards += it }
        }

        // Exam-grade card rows ride beside the staged import.
        for (entry in result.preserved) {
            cardFor(
                rows = cardRows[entry.question.id].orEmpty(),
                deckId = deck.id.value,
                questionId = entry.question.id,
                merge = mergeCards,
            )?.let { extraCards += it }
        }
    }

    return DeckToolsPlan(
        staged = StagedImport(
            profileId = profileId,
            profileKind = ProfileKind.LOCAL,
            source = GenerationSource.DECK_IMPORT,
            decks = stagedDecks,
            questions = stagedQuestions,
            srsCards = stagedCards,
        ),
        removeDeckIds = sources.mapTo(LinkedHashSet()) { it.deck.id.value },
        preservedBlobJson = rewritePreservedBlob(
            preservedBlobJson = preservedBlobJson,
            removeDeckIds = sources.mapTo(HashSet()) { it.deck.id.value },
            results = results,
        ),
        extraCards = extraCards,
        newDeckIds = results.map { it.deck.id.value },
    )
}

/**
 * The card row a result deck carries for one question, from the
 * stored [rows] across the source decks. Merge: the more advanced
 * schedule wins, flags OR together, the first note wins (web
 * first-wins notes; a flag-only row never beats a reviewed one).
 * Split: the single stored row, remapped. Null when no source deck
 * had a row — the card stays brand new.
 */
private fun cardFor(
    rows: List<StagedSrsCard>,
    deckId: String,
    questionId: String,
    merge: Boolean,
): StagedSrsCard? {
    if (rows.isEmpty()) return null
    if (!merge) {
        return rows.first().copy(deckId = deckId, questionId = questionId)
    }
    val reviewed = rows.filter { it.reps > 0 || it.lastReviewedAtMs > 0 }
    val base = (reviewed.ifEmpty { rows }).reduce { best, row ->
        if (isMoreAdvancedSrsCard(row.toSrsCard(), best.toSrsCard())) row else best
    }
    return base.copy(
        deckId = deckId,
        questionId = questionId,
        suspended = rows.any { it.suspended },
        bookmarked = rows.any { it.bookmarked },
        mastered = rows.any { it.mastered },
        note = rows.firstNotNullOfOrNull { it.note?.takeIf(String::isNotBlank) },
    )
}

private fun StagedSrsCard.toSrsCard(): SrsCard = SrsCard(
    ease = ease,
    intervalDays = intervalDays,
    dueMs = dueAtMs,
    reps = reps,
    lapses = lapses,
    lastReviewedMs = lastReviewedAtMs,
    streak = streak,
)

/**
 * Deck payload for a result deck. Split pieces inherit the
 * original payload (unknown fields, length preset) minus the
 * learning path and study state; merged decks start fresh. Either
 * way the editable fields are synced from the result deck so
 * payload and columns cannot disagree.
 */
private fun resultPayloadJson(result: ResultDeck): String {
    val deck = result.deck
    val fields = LinkedHashMap<String, JsonElement>()
    parseJsonObjectOrNull(result.payloadBaseJson)?.forEach { (key, value) ->
        if (key !in deckStudyStateKeys && key != "learningPath" &&
            key != "potatoMode"
        ) {
            fields[key] = value
        }
    }
    fields["title"] = JsonPrimitive(deck.title)
    fields["subject"] = JsonPrimitive(deck.subject)
    if (deck.description.isNullOrBlank()) {
        fields.remove("description")
    } else {
        fields["description"] = JsonPrimitive(deck.description)
    }
    if (deck.tags.isEmpty()) {
        fields.remove("tags")
    } else {
        fields["tags"] = stringArrayJson(deck.tags)
    }
    if (deck.color.isNotBlank()) fields["color"] = JsonPrimitive(deck.color)
    fields["favorite"] = JsonPrimitive(deck.favorite)
    deck.isSTEM?.let { fields["isSTEM"] = JsonPrimitive(it) }
        ?: fields.remove("isSTEM")
    deck.needsEquations?.let { fields["needsEquations"] = JsonPrimitive(it) }
        ?: fields.remove("needsEquations")
    deck.needsGraphs?.let { fields["needsGraphs"] = JsonPrimitive(it) }
        ?: fields.remove("needsGraphs")
    if (deck.labelIds.isEmpty()) {
        fields.remove("labelIds")
    } else {
        fields["labelIds"] = stringArrayJson(deck.labelIds)
    }
    if (deck.linkedModuleIds.isEmpty()) {
        fields.remove("linkedModuleIds")
    } else {
        fields["linkedModuleIds"] = stringArrayJson(deck.linkedModuleIds)
    }
    return stripPotatoModeFromObject(JsonObject(fields)).toJsonText()
}

/**
 * The pool text a merge/split may rewrite whole, or null to
 * refuse the plan: [PreservedPoolState.Absent] rewrites as
 * an absent pool (null text, distinguished from refusal by
 * the wrapper), a present array or blank pool rewrites as
 * its text, and an untrusted pool or a present corrupt/
 * non-array pool refuses — its entries cannot be re-homed,
 * and replacing it whole would destroy them. The wrapper
 * keeps "absent" and "refuse" apart for the two plan
 * functions; [rewritePreservedBlob] then decides whether
 * the replacement itself is null (absent stays absent).
 */
private fun rewritablePreservedPoolJson(
    preservedPool: PreservedPoolState,
): RewritablePool? = when (preservedPool) {
    PreservedPoolState.Absent -> RewritablePool(null)
    is PreservedPoolState.Present -> {
        val reason = preservedBlobQuarantineReason(preservedPool.json)
        if (reason == null ||
            reason == PreservedBlobQuarantineReason.BLANK
        ) {
            RewritablePool(preservedPool.json)
        } else {
            null
        }
    }
    is PreservedPoolState.Untrusted -> null
}

/** [json] null means the pool is absent, not refused. */
private data class RewritablePool(val json: String?)

/**
 * Whole replacement preserved pool: every entry not owned
 * by a removed deck verbatim (malformed non-object entries
 * included, exactly as editor save and import merge keep
 * them), plus the result decks' exam-grade questions
 * re-homed under their new deck ids. Positions reindex
 * after each result deck's native pool (the authored
 * interleaving of the source decks cannot survive a
 * merge/split), then the pool is normalized so identity
 * stays total. Null when the pool was absent and no result
 * carries exam-grade questions: the copied pool stays
 * absent instead of being invented as `[]`. Callers have
 * already refused a corrupt/non-array pool
 * ([rewritablePreservedPoolJson]), so a present text here
 * is an array or blank (no entries either way).
 */
private fun rewritePreservedBlob(
    preservedBlobJson: String?,
    removeDeckIds: Set<String>,
    results: List<ResultDeck>,
): String? {
    if (preservedBlobJson == null &&
        results.all { it.preserved.isEmpty() }
    ) {
        return null
    }
    val kept = mutableListOf<JsonObject>()
    val malformed = mutableListOf<JsonElement>()
    val existing = preservedBlobJson?.let {
        runCatching { Json.parseToJsonElement(it) as? JsonArray }
            .getOrNull()
    }
    for (entry in existing.orEmpty()) {
        val obj = entry as? JsonObject
        if (obj == null) {
            malformed += entry
            continue
        }
        val ownedByRemoved = obj.stringOrNull("container") == "deck" &&
            obj.stringOrNull("containerId") in removeDeckIds
        if (!ownedByRemoved) kept += obj
    }
    for (result in results) {
        result.preserved.forEachIndexed { index, entry ->
            val position = result.deck.questions.size + index
            val raw = parseJsonObjectOrNull(entry.rawJson)
                ?: JsonObject(emptyMap())
            val question = stripPreservedPositionMirror(raw).overlay(
                mapOf(
                    "id" to JsonPrimitive(entry.question.id),
                    PRESERVED_POSITION_QUESTION_KEY to JsonPrimitive(position),
                ),
            )
            kept += JsonObject(
                linkedMapOf(
                    "container" to JsonPrimitive("deck"),
                    "containerId" to JsonPrimitive(result.deck.id.value),
                    PRESERVED_POSITION_KEY to JsonPrimitive(position),
                    "question" to question,
                ),
            )
        }
    }
    return JsonArray(
        normalizePreservedEntries(kept) + malformed,
    ).toJsonText()
}
