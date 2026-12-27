package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.contracts.ExamImportParser
import io.github.frxdwashere.knowly.core.model.DeckQuestion
import io.github.frxdwashere.knowly.core.model.mergeAuthoredPool
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobPresenceEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobQuarantineEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity
import io.github.frxdwashere.knowly.data.library.mapping.overlay
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import io.github.frxdwashere.knowly.data.library.mapping.withoutKeys
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * One exam-grade question preserved in the web
 * `__knowlyPreservedExamQuestions` side channel: a deck /
 * lesson / module / assessment question of one of the 20
 * exam-grade types, which the nine-type deck/checkpoint model
 * cannot hold. [container] is the web container kind
 * (`deck` | `lesson` | `module` | `assessment`) and
 * [containerId] the owning entity's id; [question] is the fully
 * parsed 29-type question, sit-able and gradeable through the
 * Proper Exam machinery. [position] is the authored index of the
 * question in its full pool (native + exam-grade interleaved),
 * when the import path knew it; null for legacy blobs and for
 * pools whose authored interleaving was already split upstream.
 */
data class PreservedExamQuestion(
    val container: String,
    val containerId: String,
    val question: ExamQuestion,
    /** Verbatim stored question JSON (unknown fields survive edits). */
    val rawJson: String = "",
    /** Authored index in the full pool, when known. */
    val position: Int? = null,
) {
    /**
     * This entry as a unified deck-pool question (all-29-type
     * accessor): shared-shape consumers read native and preserved
     * questions through [DeckQuestion] instead of branching on
     * the pool half. Storage is unchanged — this is a view.
     */
    val deckQuestion: DeckQuestion
        get() = DeckQuestion(preserved = question)
}

/** Envelope key carrying the authored pool index of an entry. */
const val PRESERVED_POSITION_KEY: String = "position"

/**
 * Mirror of [PRESERVED_POSITION_KEY] inside the question object.
 * Some export callers hand over bare question objects (the entry
 * envelope is stripped before the mapping layer sees it), so the
 * position rides inside the question while stored and is stripped
 * by every export/validation path before the question leaves the
 * side channel — it never reaches an authored file or a backup's
 * question objects (backup export keeps only the envelope key).
 */
const val PRESERVED_POSITION_QUESTION_KEY: String =
    "__knowlyAuthoredPosition"

private fun positionValue(element: kotlinx.serialization.json.JsonElement?): Int? {
    val primitive = element as? JsonPrimitive ?: return null
    if (primitive.isString) return null
    val value = primitive.longOrNull ?: return null
    return value.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt()
}

/** Authored pool index of a preserved entry, envelope or mirror. */
fun preservedEntryPosition(entry: JsonObject): Int? =
    positionValue(entry[PRESERVED_POSITION_KEY])
        ?: (entry["question"] as? JsonObject)
            ?.let { positionValue(it[PRESERVED_POSITION_QUESTION_KEY]) }

/** Authored pool index mirrored in a bare question object. */
fun preservedQuestionPosition(question: JsonObject): Int? =
    positionValue(question[PRESERVED_POSITION_QUESTION_KEY])

/** Question object with the internal position mirror removed. */
fun stripPreservedPositionMirror(question: JsonObject): JsonObject =
    question.withoutKeys(setOf(PRESERVED_POSITION_QUESTION_KEY))

/**
 * Normalize preserved side-channel entries so identity is total
 * and stable:
 * - a blank/missing question id is minted deterministically as
 *   `<containerId>-exam-<position+1>` (or the entry's occurrence
 *   within its container when no position is known), suffixed
 *   until unique — distinct blank-id questions never collapse
 *   into one, and re-importing the normalized blob is a no-op;
 * - a duplicate authored id with distinct content is suffixed
 *   `-2`, `-3`, … (first copy keeps the id checkpoint blocks
 *   reference), mirroring native `resolveChildIds`;
 * - an exact duplicate (same container, same authored id, same
 *   content, compatible positions) is dropped, upgrading the
 *   kept copy's position when only the duplicate carried one —
 *   the same question arriving via both the stored blob and a
 *   freshly extracted pool cannot resurrect as a second copy;
 * - a valid authored [PRESERVED_POSITION_KEY] is kept on the
 *   envelope and mirrored into the question object (see
 *   [PRESERVED_POSITION_QUESTION_KEY]); an invalid one is removed.
 * Malformed entries (no container/containerId/question object)
 * are kept verbatim; normalization never silently drops data it
 * cannot interpret. Input order is preserved.
 */
fun normalizePreservedEntries(
    entries: List<JsonObject>,
): List<JsonObject> {
    // Authored ids are reserved up front per container so a minted
    // or suffixed id never steals an id some entry authored.
    val reserved = HashMap<Pair<String, String>, MutableSet<String>>()
    for (entry in entries) {
        val container = entry.stringOrNull("container")
            ?.takeIf { it.isNotBlank() } ?: continue
        val containerId = entry.stringOrNull("containerId")
            ?.takeIf { it.isNotBlank() } ?: continue
        val question = entry["question"] as? JsonObject ?: continue
        val id = question.stringOrNull("id")
            ?.takeIf { it.isNotBlank() } ?: continue
        reserved.getOrPut(container to containerId) { mutableSetOf() } += id
    }
    val used = HashMap<Pair<String, String>, MutableSet<String>>()
    val occurrence = HashMap<Pair<String, String>, Int>()
    val out = mutableListOf<JsonObject>()
    // Exact-duplicate index: identity -> index into [out].
    data class ExactKey(
        val container: String,
        val containerId: String,
        val authoredId: String?,
        val content: JsonObject,
    )
    val exact = HashMap<ExactKey, MutableList<Int>>()
    for (entry in entries) {
        val container = entry.stringOrNull("container")
            ?.takeIf { it.isNotBlank() }
        val containerId = entry.stringOrNull("containerId")
            ?.takeIf { it.isNotBlank() }
        val question = entry["question"] as? JsonObject
        if (container == null || containerId == null || question == null) {
            out += entry
            continue
        }
        val key = container to containerId
        val slot = occurrence.getOrDefault(key, 0)
        occurrence[key] = slot + 1
        val position = preservedEntryPosition(entry)
        val authoredId = question.stringOrNull("id")
            ?.takeIf { it.isNotBlank() }
        val content = stripPreservedPositionMirror(question)
            .withoutKeys(setOf("id"))
        val exactKey = ExactKey(container, containerId, authoredId, content)
        val priorIndex = exact[exactKey]?.firstOrNull { index ->
            val priorPosition = preservedEntryPosition(out[index])
            priorPosition == null || position == null ||
                priorPosition == position
        }
        if (priorIndex != null) {
            // Exact duplicate: drop it, but do not lose a position
            // only the duplicate carried.
            if (preservedEntryPosition(out[priorIndex]) == null &&
                position != null
            ) {
                out[priorIndex] = withPosition(out[priorIndex], position)
            }
            continue
        }
        val containerUsed = used.getOrPut(key) { mutableSetOf() }
        val containerReserved = reserved[key].orEmpty()
        val resolvedId = when {
            authoredId != null && containerUsed.add(authoredId) ->
                authoredId
            else -> {
                val base = authoredId
                    ?: "$containerId-exam-${(position ?: slot) + 1}"
                var candidate = base
                var suffix = 2
                while (candidate in containerUsed ||
                    (candidate != base && candidate in containerReserved) ||
                    (authoredId == null && candidate in containerReserved)
                ) {
                    candidate = "$base-$suffix"
                    suffix++
                }
                containerUsed += candidate
                candidate
            }
        }
        var normalizedQuestion = stripPreservedPositionMirror(question)
            .overlay(mapOf("id" to JsonPrimitive(resolvedId)))
        if (position != null) {
            normalizedQuestion = normalizedQuestion.overlay(
                mapOf(
                    PRESERVED_POSITION_QUESTION_KEY to
                        JsonPrimitive(position),
                ),
            )
        }
        var normalized = entry.overlay(
            mapOf("question" to normalizedQuestion),
        )
        normalized = if (position != null) {
            normalized.overlay(
                mapOf(PRESERVED_POSITION_KEY to JsonPrimitive(position)),
            )
        } else {
            normalized.withoutKeys(setOf(PRESERVED_POSITION_KEY))
        }
        exact.getOrPut(exactKey) { mutableListOf() } += out.size
        out += normalized
    }
    return out
}

private fun withPosition(entry: JsonObject, position: Int): JsonObject {
    val question = entry["question"] as? JsonObject ?: return entry
    return entry.overlay(
        mapOf(
            PRESERVED_POSITION_KEY to JsonPrimitive(position),
            "question" to question.overlay(
                mapOf(
                    PRESERVED_POSITION_QUESTION_KEY to
                        JsonPrimitive(position),
                ),
            ),
        ),
    )
}

/**
 * Interleave preserved exam-grade questions into a native pool at
 * their authored positions. [native] is the native pool in
 * authored order (null placeholders for questions an export
 * filter will drop, so positions still count them); each
 * preserved pair is (authored position or null, question).
 * Positioned questions land at their authored index; unpositioned
 * (legacy) questions append in order, matching the historical
 * export shape. Positions are clamped, never thrown on.
 */
fun interleaveByAuthoredPosition(
    native: List<JsonObject?>,
    preserved: List<Pair<Int?, JsonObject>>,
): List<JsonObject> = mergeAuthoredPool(native, preserved)

/**
 * Parse the preserved-questions blob (a JSON array of
 * `{container, containerId, question}` entries) into sit-able
 * questions. Tolerant and total: malformed entries, non-exam-grade
 * types, and questions that no longer validate are dropped, never
 * thrown. Entries are normalized first (see
 * [normalizePreservedEntries]): blank-id questions are minted a
 * stable id instead of dropped, distinct duplicates are suffixed
 * instead of collapsed, exact duplicates keep the first.
 * Each question is validated by wrapping it in a one-question exam
 * paper through the strict exam parser, so sitting/grading see
 * exactly the shape a Proper Exam paper would carry.
 */
fun parsePreservedExamQuestions(
    blobJson: String?,
    container: String? = null,
    containerId: String? = null,
    containers: Set<String>? = null,
): List<PreservedExamQuestion> {
    if (blobJson.isNullOrBlank()) return emptyList()
    val entries = runCatching {
        Json.parseToJsonElement(blobJson) as? JsonArray
    }.getOrNull() ?: return emptyList()
    val normalized = normalizePreservedEntries(
        entries.mapNotNull { it as? JsonObject },
    )
    val out = mutableListOf<PreservedExamQuestion>()
    for (entry in normalized) {
        val entryContainer = entry.stringOrNull("container")
            ?.takeIf { it.isNotBlank() } ?: continue
        val entryContainerId = entry.stringOrNull("containerId")
            ?.takeIf { it.isNotBlank() } ?: continue
        if (container != null && entryContainer != container) continue
        // Multi-container callers (course detail, summary counts)
        // skip unwanted pools before the strict per-question parse,
        // so a large deck pool is never parsed for a reader count.
        if (containers != null && entryContainer !in containers) {
            continue
        }
        if (containerId != null && entryContainerId != containerId) {
            continue
        }
        val stored = entry["question"] as? JsonObject ?: continue
        val questionId = stored.stringOrNull("id")
            ?.takeIf { it.isNotBlank() } ?: continue
        // The position mirror is internal carriage; the strict
        // exam parser rejects unknown question fields.
        val raw = stripPreservedPositionMirror(stored)
        val wrapped = buildJsonObject {
            put("title", "Preserved exam-grade question")
            putJsonArray("sections") {
                add(
                    buildJsonObject {
                        put("title", "Section A")
                        putJsonArray("questions") { add(raw) }
                    },
                )
            }
        }
        val question = ExamImportParser.parse(wrapped.toString())
            .exam?.questions?.firstOrNull() ?: continue
        if (!question.type.examGrade) continue
        // The strict parser may regenerate a duplicate id; the
        // preserved identity is the container's question id, which
        // checkpoint blocks reference.
        out += PreservedExamQuestion(
            container = entryContainer,
            containerId = entryContainerId,
            question = question.copy(id = questionId),
            rawJson = raw.toString(),
            position = preservedEntryPosition(entry),
        )
    }
    return out
}

/** Containers whose preserved pool is checkpoint questions. */
val PRESERVED_CHECKPOINT_CONTAINERS: Set<String> =
    setOf("lesson", "module", "assessment")

/**
 * Sit-able preserved checkpoint count per (container, containerId),
 * for course/module summary checkpoint counts. Same strict parse
 * as sitting, so malformed or native-type entries never inflate a
 * count the reader cannot actually sit; the deck pool is skipped
 * before parsing. Orphan container ids are counted here and
 * ignored by callers that join against live lessons/modules.
 */
fun preservedCheckpointExamCounts(
    blobJson: String?,
): Map<Pair<String, String>, Int> =
    parsePreservedExamQuestions(
        blobJson, containers = PRESERVED_CHECKPOINT_CONTAINERS,
    ).groupingBy { it.container to it.containerId }.eachCount()

/** Preserved count for [container] summed over [containerIds]. */
fun Map<Pair<String, String>, Int>.preservedCount(
    container: String,
    containerIds: Collection<String>,
): Int = containerIds.sumOf { this[container to it] ?: 0 }


/**
 * Editor save for one container's preserved exam-grade questions:
 * replace that container's entries with [rawQuestions] (verbatim
 * question JSON objects, common fields already overlaid by the
 * editor), keeping every other container's entries. Returns the
 * new blob, or null when any candidate fails the same strict
 * validation sitting uses, authored ids duplicate, or the
 * container is unknown — nothing is written on null. Blank
 * candidate ids are minted deterministically instead of refusing
 * the save. Authored positions survive the edit: a kept question
 * keeps its slot, a pure reorder permutes the old slots, and new
 * questions append after the last known slot (or stay
 * unpositioned for legacy pools, exporting after the native pool
 * as before).
 */
fun replacePreservedEntries(
    blobJson: String?,
    container: String,
    containerId: String,
    rawQuestions: List<String>,
): String? {
    if (container !in setOf("deck", "lesson", "module", "assessment") ||
        containerId.isBlank()
    ) {
        return null
    }
    val raws = rawQuestions.map { raw ->
        val parsed = runCatching { Json.parseToJsonElement(raw) as? JsonObject }
            .getOrNull() ?: return null
        stripPreservedPositionMirror(parsed)
    }
    val authoredIds = raws.map {
        it.stringOrNull("id")?.takeIf { id -> id.isNotBlank() }
    }
    val presentIds = authoredIds.filterNotNull()
    if (presentIds.distinct().size != presentIds.size) return null
    // Mint blank ids up front (distinct even for identical
    // candidates) so normalization cannot collapse them.
    val reserved = presentIds.toMutableSet()
    val identified = raws.mapIndexed { index, raw ->
        val authored = authoredIds[index]
        if (authored != null) {
            raw
        } else {
            var candidate = "$containerId-exam-${index + 1}"
            var suffix = 2
            while (candidate in reserved) {
                candidate = "$containerId-exam-${index + 1}-$suffix"
                suffix++
            }
            reserved += candidate
            raw.overlay(mapOf("id" to JsonPrimitive(candidate)))
        }
    }
    // A corrupt stored blob is not an empty pool: refusing the save
    // (null) keeps every other container's entries instead of
    // silently replacing the whole side channel with this edit.
    val existing = if (blobJson.isNullOrBlank()) {
        JsonArray(emptyList())
    } else {
        runCatching { Json.parseToJsonElement(blobJson) as? JsonArray }
            .getOrNull() ?: return null
    }
    val existingEntries = existing.mapNotNull { it as? JsonObject }
    val oldForContainer = existingEntries.filter { entry ->
        entry.stringOrNull("container") == container &&
            entry.stringOrNull("containerId") == containerId
    }
    val oldPositionById = oldForContainer.mapNotNull { entry ->
        val id = (entry["question"] as? JsonObject)
            ?.stringOrNull("id")?.takeIf { it.isNotBlank() }
        val position = preservedEntryPosition(entry)
        if (id != null && position != null) id to position else null
    }.toMap()
    val oldSlots = oldPositionById.values.sorted()
    val candidateIds = identified.map {
        it.stringOrNull("id")!!.takeIf { id -> id.isNotBlank() }!!
    }
    val pureReorder = oldSlots.isNotEmpty() &&
        candidateIds.size == oldPositionById.size &&
        candidateIds.toSet() == oldPositionById.keys
    var nextSlot = (oldSlots.maxOrNull() ?: -1) + 1
    val entries = identified.mapIndexed { index, raw ->
        val position = when {
            pureReorder -> oldSlots[index]
            oldPositionById[candidateIds[index]] != null ->
                oldPositionById[candidateIds[index]]
            oldSlots.isNotEmpty() -> nextSlot++
            else -> null
        }
        val fields = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        fields["container"] = JsonPrimitive(container)
        fields["containerId"] = JsonPrimitive(containerId)
        if (position != null) {
            fields[PRESERVED_POSITION_KEY] = JsonPrimitive(position)
        }
        fields["question"] = raw
        JsonObject(fields)
    }
    val normalizedEntries = normalizePreservedEntries(entries)
    // Every candidate must survive strict exam validation; a
    // dropped entry means the edit broke the question shape.
    if (parsePreservedExamQuestions(
            JsonArray(normalizedEntries).toString(),
            container,
            containerId,
        ).size != raws.size
    ) {
        return null
    }
    val kept = existingEntries.filter { entry ->
        !(entry.stringOrNull("container") == container &&
            entry.stringOrNull("containerId") == containerId)
    }
    // Malformed existing entries (non-objects) are kept verbatim.
    val malformed = existing.filter { it !is JsonObject }
    return JsonArray(
        normalizePreservedEntries(kept) + malformed + normalizedEntries,
    ).toString()
}

/**
 * Merge staged preserved entries into an existing blob: containers
 * present in [stagedEntriesJson] replace their stored pool whole;
 * every other container is kept. Used by import apply so a single
 * deck/module/course import can never clobber other containers'
 * exam-grade questions. Malformed staged input keeps the existing
 * blob; malformed existing entries are kept verbatim (never
 * silently dropped). The merged blob is normalized (blank ids
 * minted, exact duplicates dropped), and a staged entry without
 * a position inherits the stored slot of the same question id, so
 * re-importing a pool whose interleaving the import path could
 * not see does not demote its questions to the end of the pool.
 */
fun mergePreservedEntries(
    existingBlobJson: String?,
    stagedEntriesJson: String,
): String {
    val staged = runCatching {
        Json.parseToJsonElement(stagedEntriesJson) as? JsonArray
    }.getOrNull() ?: return existingBlobJson ?: "[]"
    if (staged.isEmpty()) return existingBlobJson ?: "[]"
    val stagedEntries = staged.mapNotNull { it as? JsonObject }
    val stagedContainers = stagedEntries.mapNotNull { entry ->
        val container = entry.stringOrNull("container")
            ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val containerId = entry.stringOrNull("containerId")
            ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        container to containerId
    }.toSet()
    // A corrupt existing blob is kept verbatim, exactly like
    // malformed staged input: merging over it would silently drop
    // every container the blob still carries.
    val existing = if (existingBlobJson.isNullOrBlank()) {
        JsonArray(emptyList())
    } else {
        runCatching {
            Json.parseToJsonElement(existingBlobJson) as? JsonArray
        }.getOrNull() ?: return existingBlobJson
    }
    val existingEntries = existing.mapNotNull { it as? JsonObject }
    val storedPositionByIdentity = existingEntries.mapNotNull { entry ->
        val container = entry.stringOrNull("container")
            ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val containerId = entry.stringOrNull("containerId")
            ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val id = (entry["question"] as? JsonObject)
            ?.stringOrNull("id")?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        val position = preservedEntryPosition(entry)
            ?: return@mapNotNull null
        Triple(container, containerId, id) to position
    }.toMap()
    val stagedWithSlots = stagedEntries.map { entry ->
        if (preservedEntryPosition(entry) != null) {
            entry
        } else {
            val container = entry.stringOrNull("container")
            val containerId = entry.stringOrNull("containerId")
            val id = (entry["question"] as? JsonObject)
                ?.stringOrNull("id")?.takeIf { it.isNotBlank() }
            val slot = if (container != null && containerId != null &&
                id != null
            ) {
                storedPositionByIdentity[Triple(container, containerId, id)]
            } else {
                null
            }
            if (slot != null) withPosition(entry, slot) else entry
        }
    }
    val kept = existingEntries.filter { entry ->
        val key = entry.stringOrNull("container") to
            entry.stringOrNull("containerId")
        key !in stagedContainers
    }
    // Malformed entries carry no identity, so exact copies are
    // indistinguishable: dedupe them or re-importing the same pool
    // grows the blob by one copy per import (not idempotent).
    val malformed = (existing + staged)
        .filter { it !is JsonObject }
        .distinct()
    val normalized = normalizePreservedEntries(kept + stagedWithSlots)
    // Keep the LAST copy of a malformed object (the staged one):
    // keeping the first would move it ahead of the staged pool on
    // re-import, so the merged blob would not be a fixed point.
    val lastMalformedIndex = HashMap<JsonObject, Int>()
    normalized.forEachIndexed { index, entry ->
        val interpretable =
            !entry.stringOrNull("container").isNullOrBlank() &&
                !entry.stringOrNull("containerId").isNullOrBlank() &&
                entry["question"] is JsonObject
        if (!interpretable) lastMalformedIndex[entry] = index
    }
    val deduped = normalized.filterIndexed { index, entry ->
        lastMalformedIndex[entry]?.let { it == index } ?: true
    }
    return JsonArray(deduped + malformed).toString()
}

/** Opaque-blob key of the preserved-questions side channel. */
const val PRESERVED_BLOB_KEY: String = "state:$PRESERVED_QUESTIONS_KEY"

/**
 * P3 shadow rows for one generation's preserved blob: one row
 * per blob array element, in blob order, mirroring the blob as
 * stored (no normalization, no filtering — malformed, duplicate,
 * and native-type entries are mirrored too, with null identity
 * fields where extraction fails). Reads flip to these rows only
 * under exact parity with the blob (see
 * [preservedBlobJsonFromShadowRows]); the blob stays the
 * fallback authority and is still dual-written, not dropped.
 * A null/blank/corrupt/non-array blob derives zero rows, matching
 * what every blob reader already sees. Total: never throws.
 */
fun preservedShadowRows(
    generationId: String,
    blobJson: String?,
): List<PreservedExamQuestionShadowEntity> {
    if (blobJson.isNullOrBlank()) return emptyList()
    val entries = runCatching {
        Json.parseToJsonElement(blobJson) as? JsonArray
    }.getOrNull() ?: return emptyList()
    return preservedShadowRows(generationId, entries)
}

private fun preservedShadowRows(
    generationId: String,
    entries: JsonArray,
): List<PreservedExamQuestionShadowEntity> =
    entries.mapIndexed { index, element ->
        val entry = element as? JsonObject
        val question = entry?.get("question") as? JsonObject
        PreservedExamQuestionShadowEntity(
            generationId = generationId,
            entryIndex = index,
            containerKind = entry?.stringOrNull("container")
                ?.takeIf { it.isNotBlank() },
            containerId = entry?.stringOrNull("containerId")
                ?.takeIf { it.isNotBlank() },
            questionId = question?.stringOrNull("id")
                ?.takeIf { it.isNotBlank() },
            wireType = question?.stringOrNull("type")
                ?.takeIf { it.isNotBlank() },
            authoredPosition = entry?.let { preservedEntryPosition(it) },
            rawEntryJson = element.toString(),
        )
    }

/**
 * Exact parity between a generation's preserved blob and its
 * P3 shadow [rows]: same generation, one row per blob entry,
 * every identity column and raw entry JSON identical to a fresh
 * derivation. Row order does not matter (rows are compared in
 * entry-index order), so a DAO read in any order can be checked.
 * A null/blank/corrupt/non-array blob is in parity only with
 * zero rows — rows beside an emptied or unrepresentable
 * present blob are a mismatch the write seam clears, and
 * rows beside an absent blob are not blob parity at all:
 * they stand or fall as a standalone pool under
 * [preservedShadowRowsAreSelfConsistent].
 */
fun preservedShadowsInParity(
    generationId: String,
    blobJson: String?,
    rows: List<PreservedExamQuestionShadowEntity>,
): Boolean = rows.sortedBy { it.entryIndex } ==
    preservedShadowRows(generationId, blobJson)

/**
 * Backfill decision for one generation: null when [existing]
 * rows already mirror [blobJson] exactly (nothing to write),
 * otherwise the full derived row set to replace them with —
 * possibly empty, when a present empty/blank/corrupt/
 * non-array blob supersedes stale rows and they must clear.
 * An absent blob never rewrites, exactly like the quarantine
 * and presence-marker rewrites: beside no blob the rows may
 * be the pool's only copy (the post-drop state backup export
 * synthesizes from and generation copy carries), and clearing
 * them here would destroy that copy in the act of reading or
 * sweeping it. Explicit blob deletion, generation prune, and
 * erase clear rows at their own seams, where the deletion is
 * intentional and generation-scoped; a self-inconsistent
 * absent-blob row set is left for the drop gate to name, not
 * silently discarded. Pure and total, so the DAO transaction
 * that applies it stays a thin read-check-rewrite.
 */
fun preservedShadowRewrite(
    generationId: String,
    blobJson: String?,
    existing: List<PreservedExamQuestionShadowEntity>,
): List<PreservedExamQuestionShadowEntity>? {
    if (blobJson == null) return null
    val derived = preservedShadowRows(generationId, blobJson)
    return if (existing.sortedBy { it.entryIndex } == derived) {
        null
    } else {
        derived
    }
}

/**
 * Whether [rows] are a trustworthy standalone pool for
 * [generationId] beside an absent blob: reassembling them
 * and re-deriving shadow rows from the result reproduces
 * them exactly (same generation, contiguous entry indices
 * from 0, identity columns and canonical raw entry JSON
 * matching the entries). That one parity proof rejects
 * corrupt or non-canonical raw JSON, duplicate/gapped/
 * negative indices, wrong-generation rows, and identity
 * drift together. It is the proof backup-export synthesis,
 * generation copy, the flipped read, and write-path pool
 * resolution all share for the absent-blob state; an empty
 * row set is trivially self-consistent (an empty pool, whose
 * absent-vs-`[]` presence the marker records separately).
 * Pure and total: never throws.
 */
fun preservedShadowRowsAreSelfConsistent(
    generationId: String,
    rows: List<PreservedExamQuestionShadowEntity>,
): Boolean = rows.isEmpty() || preservedShadowsInParity(
    generationId,
    reassemblePreservedBlobJson(rows),
    rows,
)

/**
 * Shadow rows for a generation copy: the row-wise copy the
 * blob-drop list owed, with derivation kept only as the
 * repair for a source whose rows cannot be proven.
 *
 * When a blob was copied ([copiedBlobJson] present — the
 * copy carries the source blob verbatim, so it is also the
 * text [sourceRows] must mirror), source rows in exact
 * parity with it ([preservedShadowsInParity] under
 * [fromGenerationId]: indices, identity columns, and raw
 * entry JSON all matching a fresh derivation, malformed /
 * duplicate-id / blank-id entries included) are copied
 * row-wise, re-stamped to [toGenerationId] in entry-index
 * order — the blob is not re-derived from. Rows that are
 * missing or stale beside a present blob (a pre-v7 source
 * generation, same-count drift, identity drift, rows filed
 * under another generation, stale rows beside an empty or
 * unrepresentable blob) fall back to deriving from the
 * copied blob exactly as before, so such a source still
 * self-heals in the candidate and stale rows never
 * resurrect beside the blob that superseded them. An
 * empty-array or unrepresentable blob in parity with zero
 * rows copies as zero rows; its presence/quarantine halves
 * are [preservedBlobPresenceForCopy] /
 * [preservedBlobQuarantineForCopy], unchanged.
 *
 * When no blob was copied ([copiedBlobJson] null), a
 * self-consistent source row set is carried row-wise,
 * re-stamped — beside an absent blob the rows may be the
 * only copy of the pool (the post-drop state backup export
 * already synthesizes from; see
 * [preservedBackupExportBlobJson]), and an exact
 * generation copy must not lose it, exactly as an
 * absent-blob quarantine row or presence marker is
 * carried. Self-consistent is the same proof export
 * synthesis uses: reassembling the rows and re-deriving
 * reproduces them exactly, which rejects corrupt or
 * non-canonical raw JSON, duplicate/gapped/negative
 * indices, wrong-generation rows, and identity drift
 * together. A rejected set copies as zero rows — corrupt
 * state for the drop gate to name in the source
 * generation, not data to propagate — which is also what
 * derivation from an absent blob produced before. The
 * blob itself is still dual-written and not dropped.
 * Pure and total: never throws.
 */
fun preservedShadowRowsForCopy(
    fromGenerationId: String,
    toGenerationId: String,
    copiedBlobJson: String?,
    sourceRows: List<PreservedExamQuestionShadowEntity>,
): List<PreservedExamQuestionShadowEntity> {
    if (copiedBlobJson != null) {
        if (!preservedShadowsInParity(
                fromGenerationId,
                copiedBlobJson,
                sourceRows,
            )
        ) {
            return preservedShadowRows(
                toGenerationId,
                copiedBlobJson,
            )
        }
    } else if (!preservedShadowRowsAreSelfConsistent(
            fromGenerationId,
            sourceRows,
        )
    ) {
        return emptyList()
    }
    return sourceRows.sortedBy { it.entryIndex }
        .map { it.copy(generationId = toGenerationId) }
}

/**
 * Reassemble the preserved-blob JSON array from shadow [rows]:
 * each row's raw entry JSON verbatim, in entry-index order,
 * whatever order the rows arrived in. Pure text join — callers
 * must only trust the result for rows proven in exact parity
 * with the blob (see [preservedBlobJsonFromShadowRows]), since
 * a drifted row's raw JSON is joined just as faithfully.
 */
fun reassemblePreservedBlobJson(
    rows: List<PreservedExamQuestionShadowEntity>,
): String = rows.sortedBy { it.entryIndex }
    .joinToString(separator = ",", prefix = "[", postfix = "]") {
        it.rawEntryJson
    }

/**
 * Read-flip decision for one generation: the preserved JSON a
 * read returns, reassembled from shadow [rows] — but only when
 * the rows are proven in exact parity with [blobJson] (same
 * generation, entry indices, identity columns, and raw entry
 * JSON as a fresh derivation) and the blob is a JSON array.
 * Every other present-blob case returns [blobJson] exactly as
 * stored: missing/stale/drifted rows, and a blank/corrupt/
 * non-array blob (never sanitized into `[]`; an actual empty
 * array flips to `[]`). A present blob always wins over
 * [quarantine] too — the row beside it is either its exact
 * copy or stale text that must not resurrect.
 *
 * An absent blob is the post-drop only-copy state: a
 * self-consistent [quarantine] row (see
 * [preservedBlobQuarantineTextForAbsentBlob]) is returned
 * verbatim, exactly as if that text were still the present
 * blob — rows beside it are extra by derivation and never
 * override it. Absent with no quarantine row and a
 * self-consistent shadow-row set
 * ([preservedShadowRowsAreSelfConsistent]) returns the pool
 * reassembled from those rows — the same synthesis backup
 * export performs ([preservedBackupExportBlobJson]), so a
 * rows-only pool reads exactly as it exports and copies;
 * rows win over a conflicting presence marker, as in
 * export. Absent beside an empty-array presence marker
 * ([presence], schema v9), no quarantine row, and no rows
 * returns `[]` — the marker is the post-drop proof the
 * pool was present-but-empty, a distinction rows alone
 * cannot hold — while absent with neither rows nor marker
 * stays absent (never invented as `[]`, so callers that
 * distinguish absent from empty keep doing so), absent
 * beside a stale or self-inconsistent quarantine row
 * fails closed to absent, matching the drop gate's
 * STALE_QUARANTINE semantics, and absent beside a
 * self-inconsistent row set fails closed to absent too
 * (the marker beside it is not resurrected as `[]`): the
 * rows are left in place for the gate to name, never
 * cleared by a read.
 * Entry-for-entry the reassembled array equals the blob
 * array; only text formatting compacts, since raw entry JSON
 * is stored as parsed. The DAO seam repairs rows and
 * quarantine from a present blob and re-reads them in the
 * same transaction before calling this, so a repairable
 * mismatch still flips; this helper alone never repairs and
 * never throws. The blob remains the fallback authority and
 * is still dual-written — this flip drops nothing.
 */
fun preservedBlobJsonFromShadowRows(
    generationId: String,
    blobJson: String?,
    rows: List<PreservedExamQuestionShadowEntity>,
    quarantine: PreservedBlobQuarantineEntity? = null,
    presence: PreservedBlobPresenceEntity? = null,
): String? {
    if (blobJson == null) {
        // Quarantine claims the generation first: a marker
        // beside it is a conflicting claim the gate blocks
        // as STALE_PRESENCE, never a reason to replace the
        // quarantined text with `[]`.
        if (quarantine != null) {
            return preservedBlobQuarantineTextForAbsentBlob(
                generationId,
                blobJson,
                quarantine,
            )
        }
        // Rows-only pool: a self-consistent row set is the
        // only copy, reassembled exactly as backup export
        // synthesizes it. It wins over a conflicting marker;
        // a self-inconsistent set fails closed to absent.
        if (rows.isNotEmpty()) {
            return reassemblePreservedBlobJson(rows).takeIf {
                preservedShadowRowsAreSelfConsistent(
                    generationId,
                    rows,
                )
            }
        }
        // Present-but-empty proof, exactly stamped and with
        // no rows claiming a non-empty pool beside it.
        if (presence?.generationId == generationId) {
            return "[]"
        }
        return null
    }
    if (blobJson.isBlank()) return blobJson
    val entries = runCatching {
        Json.parseToJsonElement(blobJson) as? JsonArray
    }.getOrNull() ?: return blobJson
    val sorted = rows.sortedBy { it.entryIndex }
    if (sorted != preservedShadowRows(generationId, entries)) {
        return blobJson
    }
    return reassemblePreservedBlobJson(sorted)
}

/**
 * Backup-export decision for one generation: the preserved
 * blob text export should emit under the web
 * `state.__knowlyPreservedExamQuestions` key, or null when
 * the key stays absent. This is the export-synthesis step
 * the blob-drop gate lists as owed (see
 * PreservedBlobDropGate): once the blob is dropped, shadow
 * rows are the only copy, so export must be able to derive
 * the state key from them or preserved questions vanish
 * from backups restored into web/older clients.
 *
 * Synthesis happens ONLY when the blob is absent
 * ([blobJson] null) and [rows] are a self-consistent row
 * set: reassembling them and re-deriving shadow rows from
 * the result reproduces [rows] exactly (same generation,
 * contiguous entry indices from 0, identity columns and
 * canonical raw entry JSON matching the entries). That one
 * parity proof rejects corrupt raw JSON, duplicate/gapped/
 * negative indices, wrong-generation rows, and identity
 * drift together; anything it rejects synthesizes nothing
 * (null — export keeps today's absent shape, and the rows
 * are left for the drop gate to name, never emitted as
 * garbage and never cleared by an export). Malformed,
 * duplicate-id, and blank-id entries synthesize like any
 * other, exactly as they mirror. The synthesized text then
 * flows through the same export normalization as a stored
 * blob (identity normalization, position mirror stripped),
 * so the wire shape is unchanged.
 *
 * A present blob always wins verbatim, whatever the rows
 * or [quarantine] say — including a blank/corrupt/
 * non-array (unrepresentable) blob beside valid-looking
 * rows. Deliberately no synthesis there: such a blob is
 * the only copy of whatever it carries (restore preserves
 * a non-array value opaquely, editor save and import merge
 * keep a corrupt blob verbatim), rows beside it are stale
 * by derivation (the write seam clears them when such a
 * blob is written), and synthesizing would replace the
 * preserved opaque value in the backup with a possibly
 * resurrected pool.
 *
 * The same rule covers the post-drop only-copy state: an
 * absent blob beside a quarantine row exports the row's
 * text verbatim (see
 * [preservedBlobQuarantineTextForAbsentBlob]) under the
 * state key, exactly as if that text were still the
 * present blob — a parseable non-array value is emitted
 * opaquely, and blank/corrupt text drops the key in the
 * export builder just as a present blank/corrupt blob
 * does today, never replaced by synthesized rows. Rows
 * beside a quarantine row are extra by derivation, so
 * they never win over it; and a stale or self-inconsistent
 * row beside an absent blob is not trusted at all — the
 * decision fails closed to absent (null, no synthesis
 * either: the row claims an unrepresentable pool while
 * rows claim a representable one, and export must not
 * pick a side the drop gate would block as
 * STALE_QUARANTINE). Synthesis from rows therefore
 * happens only for an absent blob with no quarantine row.
 * Likewise a present empty array stays `[]`, an absent
 * blob with an exactly-stamped empty-array presence
 * marker ([presence], schema v9) and no rows or
 * quarantine synthesizes `[]` — the post-drop proof the
 * pool was present-but-empty, without which the drop
 * would collapse it into absent — and an absent blob
 * with no rows, no quarantine, and no marker stays
 * absent. The marker never wins over rows or quarantine:
 * beside either it is a conflicting claim for the gate
 * to block as STALE_PRESENCE, and export follows the
 * rows/quarantine decision exactly as without it. Pure
 * and total: never throws, never writes.
 */
fun preservedBackupExportBlobJson(
    generationId: String,
    blobJson: String?,
    rows: List<PreservedExamQuestionShadowEntity>,
    quarantine: PreservedBlobQuarantineEntity? = null,
    presence: PreservedBlobPresenceEntity? = null,
): String? {
    if (blobJson != null) return blobJson
    if (quarantine != null) {
        return preservedBlobQuarantineTextForAbsentBlob(
            generationId,
            blobJson,
            quarantine,
        )
    }
    if (rows.isEmpty()) {
        return "[]".takeIf {
            presence?.generationId == generationId
        }
    }
    return reassemblePreservedBlobJson(rows).takeIf {
        preservedShadowRowsAreSelfConsistent(generationId, rows)
    }
}

/**
 * Outcome of one all-generations shadow backfill sweep (see
 * [preservedShadowBackfillPlan]): the proof denominator a
 * sweep-gated read would need. A sweep that returns a
 * report has proven every checked generation; a sweep that
 * throws has proven nothing (its transaction rolled back).
 */
data class PreservedShadowBackfillReport(
    /** Generations checked, including no-blob/no-row ones. */
    val checkedGenerations: Int,
    /** Generations whose rows were rewritten (clears count). */
    val rewrittenGenerations: Int,
    /** Shadow rows inserted across rewrites; clears count 0. */
    val rowsWritten: Int,
    /**
     * Generations whose quarantine row was rewritten by the
     * same sweep (stores and stale-row clears count; an
     * absent-blob quarantine is never rewritten, so it
     * never counts here).
     */
    val quarantineRewrites: Int = 0,
    /**
     * Generations whose empty-array presence marker was
     * rewritten by the same sweep (stores and stale-marker
     * clears count; an absent-blob marker is never
     * rewritten, so it never counts here).
     */
    val presenceRewrites: Int = 0,
)

/**
 * Pure plan for backfilling P3 shadow rows across every
 * generation, closing the gap backfill-on-read cannot: a
 * generation never read or written since schema v7 still has
 * a preserved blob with no shadow rows. [checkedGenerationIds]
 * is the sorted union of every generation id the caller knows
 * about; [rewrites] holds only the generations not already
 * in exact parity with a present blob, mapped to the full
 * derived row set that replaces their rows (empty = clear
 * stale rows beside a present empty/blank/corrupt/
 * non-array blob). Rows beside an absent blob are never
 * rewritten — they may be the pool's only copy, exactly as
 * an absent blob's quarantine row and presence marker are
 * kept below. Applying every rewrite makes a
 * second plan over the result empty — idempotent. The blob
 * is only read, never rewritten: it stays the fallback
 * authority the flipped read checks rows against.
 * [quarantineRewrites] is the same sweep's quarantine half
 * (see [preservedBlobQuarantineRewrite]): only generations
 * whose quarantine row must change, mapped to the row to
 * store or null to clear a stale one beside a present
 * representable blob. An absent blob's quarantine is never
 * planned away — it may be the only copy left.
 * [presenceRewrites] is the marker half (see
 * [preservedBlobPresenceRewrite], schema v9): only
 * generations whose marker must change, mapped to the
 * row to store or null to clear a stale one beside a
 * present non-empty/unrepresentable blob. An absent
 * blob's marker is never planned away — it may be the
 * only `[]` proof left.
 */
data class PreservedShadowBackfillPlan(
    val checkedGenerationIds: List<String>,
    val rewrites: Map<String, List<PreservedExamQuestionShadowEntity>>,
    val quarantineRewrites: Map<
        String,
        PreservedBlobQuarantineEntity?,
        > = emptyMap(),
    val presenceRewrites: Map<
        String,
        PreservedBlobPresenceEntity?,
        > = emptyMap(),
) {
    /** Report for a sweep that applied this plan whole. */
    val report: PreservedShadowBackfillReport
        get() = PreservedShadowBackfillReport(
            checkedGenerations = checkedGenerationIds.size,
            rewrittenGenerations = rewrites.size,
            rowsWritten = rewrites.values.sumOf { it.size },
            quarantineRewrites = quarantineRewrites.size,
            presenceRewrites = presenceRewrites.size,
        )
}

/**
 * Plan the all-generations backfill from one snapshot:
 * [generationIds] from the generations table (every profile
 * and state — active, previous, candidate, pinned, demo),
 * [preservedBlobsByGeneration] the preserved blob text per
 * generation that has one, and [existingRowsByGeneration]
 * the current shadow rows per generation that has any. The
 * checked set is the union of all three, because there are
 * no foreign keys: the generations table alone would miss an
 * orphan blob or orphan rows, blobs alone would miss rows
 * beside an absent blob (kept, as the possible only copy,
 * and checked by the drop gate), and rows alone would
 * miss exactly the pre-v7 blob this sweep exists for.
 * [existingQuarantineByGeneration] (schema v8) joins the
 * union the same way, so an orphan quarantine row is
 * checked too — and kept, when its blob is absent.
 * [existingPresenceByGeneration] (schema v9) likewise, so
 * an orphan empty-array marker is checked — and kept,
 * when its blob is absent.
 * Generations with neither blob nor rows are already in
 * parity and are checked-but-not-rewritten, so the report
 * denominator covers them. Deterministic: checked ids and
 * rewrite iteration are sorted by generation id, whatever
 * order the snapshot arrived in. Pure and total.
 */
fun preservedShadowBackfillPlan(
    generationIds: Collection<String>,
    preservedBlobsByGeneration: Map<String, String?>,
    existingRowsByGeneration: Map<
        String,
        List<PreservedExamQuestionShadowEntity>,
        >,
    existingQuarantineByGeneration: Map<
        String,
        PreservedBlobQuarantineEntity,
        > = emptyMap(),
    existingPresenceByGeneration: Map<
        String,
        PreservedBlobPresenceEntity,
        > = emptyMap(),
): PreservedShadowBackfillPlan {
    val checked = (generationIds +
        preservedBlobsByGeneration.keys +
        existingRowsByGeneration.keys +
        existingQuarantineByGeneration.keys +
        existingPresenceByGeneration.keys).distinct().sorted()
    val rewrites =
        LinkedHashMap<String, List<PreservedExamQuestionShadowEntity>>()
    val quarantineRewrites =
        LinkedHashMap<String, PreservedBlobQuarantineEntity?>()
    val presenceRewrites =
        LinkedHashMap<String, PreservedBlobPresenceEntity?>()
    for (generationId in checked) {
        val blobJson = preservedBlobsByGeneration[generationId]
        val rewrite = preservedShadowRewrite(
            generationId,
            blobJson,
            existingRowsByGeneration[generationId].orEmpty(),
        )
        if (rewrite != null) rewrites[generationId] = rewrite
        val quarantineRewrite = preservedBlobQuarantineRewrite(
            generationId,
            blobJson,
            existingQuarantineByGeneration[generationId],
        )
        if (quarantineRewrite != null) {
            quarantineRewrites[generationId] =
                quarantineRewrite.quarantine
        }
        val presenceRewrite = preservedBlobPresenceRewrite(
            generationId,
            blobJson,
            existingPresenceByGeneration[generationId],
        )
        if (presenceRewrite != null) {
            presenceRewrites[generationId] =
                presenceRewrite.presence
        }
    }
    return PreservedShadowBackfillPlan(
        checked,
        rewrites,
        quarantineRewrites,
        presenceRewrites,
    )
}
