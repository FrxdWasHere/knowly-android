package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.contracts.ExamImportParser
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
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
 * Proper Exam machinery.
 */
data class PreservedExamQuestion(
    val container: String,
    val containerId: String,
    val question: ExamQuestion,
    /** Verbatim stored question JSON (unknown fields survive edits). */
    val rawJson: String = "",
)

/**
 * Parse the preserved-questions blob (a JSON array of
 * `{container, containerId, question}` entries) into sit-able
 * questions. Tolerant and total: malformed entries, non-exam-grade
 * types, and questions that no longer validate are dropped, never
 * thrown; duplicates (same container kind + container id +
 * question id) keep the first.
 * Each question is validated by wrapping it in a one-question exam
 * paper through the strict exam parser, so sitting/grading see
 * exactly the shape a Proper Exam paper would carry.
 */
fun parsePreservedExamQuestions(
    blobJson: String?,
    container: String? = null,
    containerId: String? = null,
): List<PreservedExamQuestion> {
    if (blobJson.isNullOrBlank()) return emptyList()
    val entries = runCatching {
        Json.parseToJsonElement(blobJson) as? JsonArray
    }.getOrNull() ?: return emptyList()
    // Identity is container kind + container id + question id:
    // a deck and a lesson may share an id string, and keying on
    // containerId alone dropped the second pool's question.
    val seen = mutableSetOf<Triple<String, String, String>>()
    val out = mutableListOf<PreservedExamQuestion>()
    for (entry in entries) {
        val obj = entry as? JsonObject ?: continue
        val entryContainer = obj.stringOrNull("container")
            ?.takeIf { it.isNotBlank() } ?: continue
        val entryContainerId = obj.stringOrNull("containerId")
            ?.takeIf { it.isNotBlank() } ?: continue
        if (container != null && entryContainer != container) continue
        if (containerId != null && entryContainerId != containerId) {
            continue
        }
        val raw = obj["question"] as? JsonObject ?: continue
        val questionId = raw.stringOrNull("id")
            ?.takeIf { it.isNotBlank() } ?: continue
        val identity = Triple(entryContainer, entryContainerId, questionId)
        if (!seen.add(identity)) continue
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
        )
    }
    return out
}


/**
 * Editor save for one container's preserved exam-grade questions:
 * replace that container's entries with [rawQuestions] (verbatim
 * question JSON objects, common fields already overlaid by the
 * editor), keeping every other container's entries byte-for-byte.
 * Returns the new blob, or null when any candidate fails the same
 * strict validation sitting uses, ids duplicate, or the container
 * is unknown — nothing is written on null.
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
        runCatching { Json.parseToJsonElement(raw) as? JsonObject }
            .getOrNull() ?: return null
    }
    val ids = raws.map {
        it.stringOrNull("id")?.takeIf { id -> id.isNotBlank() }
            ?: return null
    }
    if (ids.distinct().size != ids.size) return null
    val candidate = JsonArray(
        raws.map { raw ->
            buildJsonObject {
                put("container", container)
                put("containerId", containerId)
                put("question", raw)
            }
        },
    ).toString()
    // Every candidate must survive strict exam validation; a
    // dropped entry means the edit broke the question shape.
    if (parsePreservedExamQuestions(candidate, container, containerId)
            .size != raws.size
    ) {
        return null
    }
    val existing = blobJson?.takeIf { it.isNotBlank() }?.let {
        runCatching { Json.parseToJsonElement(it) as? JsonArray }
            .getOrNull()
    } ?: JsonArray(emptyList())
    val kept = existing.filter { entry ->
        val obj = entry as? JsonObject ?: return@filter true
        !(obj.stringOrNull("container") == container &&
            obj.stringOrNull("containerId") == containerId)
    }
    val merged = kept + raws.map { raw ->
        buildJsonObject {
            put("container", container)
            put("containerId", containerId)
            put("question", raw)
        }
    }
    return JsonArray(merged).toString()
}

/**
 * Merge staged preserved entries into an existing blob: containers
 * present in [stagedEntriesJson] replace their stored pool whole;
 * every other container is kept byte-for-byte. Used by import
 * apply so a single deck/module/course import can never clobber
 * other containers' exam-grade questions. Malformed staged input
 * keeps the existing blob; malformed existing entries are kept
 * verbatim (never silently dropped).
 */
fun mergePreservedEntries(
    existingBlobJson: String?,
    stagedEntriesJson: String,
): String {
    val staged = runCatching {
        Json.parseToJsonElement(stagedEntriesJson) as? JsonArray
    }.getOrNull() ?: return existingBlobJson ?: "[]"
    if (staged.isEmpty()) return existingBlobJson ?: "[]"
    val stagedContainers = staged.mapNotNull { entry ->
        val obj = entry as? JsonObject ?: return@mapNotNull null
        val container = obj.stringOrNull("container") ?: return@mapNotNull null
        val containerId = obj.stringOrNull("containerId")
            ?: return@mapNotNull null
        container to containerId
    }.toSet()
    val existing = existingBlobJson?.takeIf { it.isNotBlank() }?.let {
        runCatching { Json.parseToJsonElement(it) as? JsonArray }
            .getOrNull()
    } ?: JsonArray(emptyList())
    val kept = existing.filter { entry ->
        val obj = entry as? JsonObject ?: return@filter true
        val key = obj.stringOrNull("container") to
            obj.stringOrNull("containerId")
        key !in stagedContainers
    }
    return JsonArray(kept + staged).toString()
}
