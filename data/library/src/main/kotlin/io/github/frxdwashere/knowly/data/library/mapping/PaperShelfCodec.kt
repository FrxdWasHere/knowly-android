package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.data.library.PaperSittingSummary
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
}
