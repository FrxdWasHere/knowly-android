package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.PreservedBlobPresenceEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/**
 * Presence marker for a present-but-empty preserved blob:
 * the `[]` state shadow rows and quarantine cannot hold.
 * Absent and `[]` both derive zero shadow rows and no
 * quarantine row, and every pool read, count, and deck
 * assembly treats them identically (empty) — but backup
 * export distinguishes them (web state key absent vs
 * `[]`), backup restore stages a blob for `[]` and none
 * for absent, the flipped read returns null vs `[]`, and
 * the drop gate surfaces empty-blob generations by name.
 * Dropping the blob with only rows + quarantine would
 * silently collapse `[]` into absent and change the
 * backup wire shape a web/older client restores.
 *
 * The marker is one row per generation in
 * `preserved_blob_presence` (schema v9), synced at the
 * same DAO seams as the shadow rows: every preserved-blob
 * upsert/delete, generation copy/prune, erase,
 * backfill-on-read, and the all-generations sweep.
 * Invariant while the blob exists: a marker row exists
 * exactly when the present blob is an empty JSON array
 * (any formatting — `[ ]` counts; the marker records
 * presence, not text, and export already normalizes a
 * present empty array to `[]`). A non-empty array needs
 * no marker (its shadow rows are the presence proof), an
 * unrepresentable blob needs none (its quarantine row
 * is), and an absent or explicitly deleted blob has no
 * marker; nothing about representable/absent reads,
 * counts, or exports changes while the blob exists, the
 * blob itself is never written or dropped by marker sync,
 * and the marker table is local-only — it is not an
 * opaque blob, so backup export is unchanged.
 *
 * An absent blob beside a marker row is the one state
 * sync deliberately leaves alone: it cannot arise through
 * the write seams (delete clears the marker, upsert
 * re-derives it), so it means either a missed seam or
 * the future post-drop state where the marker is the
 * only proof the pool was present-but-empty. Clearing it
 * could lose that distinction, so sweeps keep it, the
 * flipped read returns `[]` for it (unless a quarantine
 * row claims the generation instead — that conflict is
 * the gate's to block, and quarantine text wins the
 * read/export), backup export synthesizes `[]` from it,
 * and the drop gate surfaces it. Likewise generation
 * copy carries an absent-blob marker row-wise
 * ([preservedBlobPresenceForCopy]) so copying a
 * generation cannot lose the proof.
 *
 * All decisions here are pure and total: a corrupt blob
 * is simply not an empty array, never an exception.
 */

/**
 * Whether [blobJson] is a present empty JSON array — the
 * one state the marker records. Absent (null), blank,
 * corrupt, non-array, and non-empty-array blobs are all
 * false: their presence (or absence) is already carried
 * by shadow rows, quarantine, or absence itself. Uses
 * the same parser as shadow derivation, so "empty array"
 * here is exactly "representable with zero entries"
 * there.
 */
fun preservedBlobIsPresentEmptyArray(blobJson: String?): Boolean {
    if (blobJson.isNullOrBlank()) return false
    val parsed = runCatching {
        Json.parseToJsonElement(blobJson)
    }.getOrNull() ?: return false
    return parsed is JsonArray && parsed.isEmpty()
}

/**
 * The marker row [blobJson] requires for [generationId]:
 * a row when the present blob is an empty array, null
 * otherwise. This is the derivation every sync seam and
 * the drop gate check against.
 */
fun preservedBlobPresenceFor(
    generationId: String,
    blobJson: String?,
): PreservedBlobPresenceEntity? =
    if (preservedBlobIsPresentEmptyArray(blobJson)) {
        PreservedBlobPresenceEntity(generationId)
    } else {
        null
    }

/**
 * One marker rewrite a sync/sweep must apply: [presence]
 * is the row to store, or null to clear the generation's
 * row. Wrapped so "clear" is distinct from the no-write
 * null [preservedBlobPresenceRewrite] returns when the
 * stored row already matches.
 */
data class PreservedBlobPresenceRewrite(
    val presence: PreservedBlobPresenceEntity?,
)

/**
 * Marker sync decision for one generation: null when
 * [existing] already satisfies the invariant (nothing to
 * write), otherwise the rewrite that restores it.
 *
 * A present blob is the authority: an empty array derives
 * its marker (repairing a missing or mis-stamped one),
 * any other present blob clears a stale marker (the blob
 * write that superseded the empty pool already discarded
 * its presence claim; rows or quarantine carry presence
 * now). An absent blob never rewrites: an existing
 * marker may be the post-drop `[]` proof, and deleting
 * it here could lose the very distinction the marker
 * exists to keep — explicit blob deletion, generation
 * prune, and erase clear the marker at their own seams,
 * where the deletion is intentional and
 * generation-scoped.
 */
fun preservedBlobPresenceRewrite(
    generationId: String,
    blobJson: String?,
    existing: PreservedBlobPresenceEntity?,
): PreservedBlobPresenceRewrite? {
    if (blobJson == null) return null
    val derived = preservedBlobPresenceFor(generationId, blobJson)
    return if (existing == derived) {
        null
    } else {
        PreservedBlobPresenceRewrite(derived)
    }
}

/**
 * Marker row for a generation copy: derived from the
 * copied blob when one was copied (so a pre-v9 source
 * self-heals in the candidate, like shadow rows), and —
 * when no blob was copied — the source generation's
 * marker carried row-wise, re-stamped to [toGenerationId],
 * because beside an absent blob that row may be the only
 * `[]` proof and an exact generation copy must not lose
 * it. A source row stamped with some other generation is
 * not trusted and not carried. Null when the copy needs
 * no marker row.
 */
fun preservedBlobPresenceForCopy(
    fromGenerationId: String,
    toGenerationId: String,
    copiedBlobJson: String?,
    sourcePresence: PreservedBlobPresenceEntity?,
): PreservedBlobPresenceEntity? {
    if (copiedBlobJson != null) {
        return preservedBlobPresenceFor(
            toGenerationId,
            copiedBlobJson,
        )
    }
    val source = sourcePresence ?: return null
    if (source.generationId != fromGenerationId) return null
    return source.copy(generationId = toGenerationId)
}
