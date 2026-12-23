package io.github.frxdwashere.knowly.data.library.mapping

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
 * `labelIds`, preserving every other field verbatim. Corrupt
 * entries are skipped on read and a non-array blob is never
 * rewritten (null), so a damaged shelf is never destroyed by a
 * label toggle.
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
            val sittings = (obj["sittings"] as? JsonArray)
                ?.mapNotNull { it as? JsonObject }
                .orEmpty()
            val percentages = sittings.mapNotNull { sitting ->
                (sitting["percentage"] as? JsonPrimitive)
                    ?.takeIf { !it.isString }?.doubleOrNull
                    ?.takeIf { it.isFinite() }
            }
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
}
