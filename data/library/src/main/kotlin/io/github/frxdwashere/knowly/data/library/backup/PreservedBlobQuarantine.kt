package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.PreservedBlobQuarantineEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/**
 * Quarantine for unrepresentable preserved blobs: the
 * blank/corrupt/non-array present blobs whose text is the
 * only copy of whatever they carry, because shadow rows
 * derive zero rows for them (see PreservedBlobDropGate).
 * Such blobs are deliberately preserved today — backup
 * restore keeps a non-array value opaquely, editor save
 * refuses to overwrite a corrupt blob, import merge keeps
 * it verbatim — so a future blob drop must not silently
 * empty those pools.
 *
 * The quarantine is a verbatim second copy, one row per
 * generation in `preserved_blob_quarantine` (schema v8),
 * synced at the same DAO seams as the shadow rows: every
 * preserved-blob upsert/delete, generation copy/prune,
 * erase, backfill-on-read, and the all-generations sweep.
 * Invariant while the blob exists: a quarantine row exists
 * exactly when the present blob is unrepresentable, and
 * then it holds the blob text byte-for-byte (exact
 * [String] equality — blank whitespace included) plus the
 * derived [PreservedBlobQuarantineReason]. A representable
 * (array, empty included) or explicitly deleted blob has
 * no quarantine row; nothing about representable blobs
 * changes, the blob itself is never written or dropped by
 * quarantine sync, and the quarantine table is local-only
 * — it is not an opaque blob, so backup export still
 * emits a present blob verbatim under the web state key.
 *
 * An absent blob beside a quarantine row is the one state
 * sync deliberately leaves alone: it cannot arise through
 * the write seams (delete clears quarantine, upsert
 * re-derives it), so it means either a missed seam or the
 * future post-drop state where the quarantine is the only
 * copy. Clearing it could destroy that copy, so sweeps
 * keep it and the drop gate surfaces it. Readers and
 * backup export now find it there
 * ([preservedBlobQuarantineTextForAbsentBlob]): a
 * self-consistent row beside an absent blob is read and
 * exported verbatim, exactly as if that text were still
 * the present blob, while a stale or self-inconsistent
 * row is never trusted (the gate's STALE_QUARANTINE
 * semantics). Likewise generation copy carries an
 * absent-blob quarantine row-wise
 * ([preservedBlobQuarantineForCopy]) so copying a
 * generation cannot lose the only copy.
 *
 * All decisions here are pure and total: a corrupt blob is
 * a quarantine reason, never an exception, and no blob
 * content is copied into reports or details.
 */

/** Why a present preserved blob cannot be held by shadow rows. */
enum class PreservedBlobQuarantineReason {
    /** Present but empty/whitespace-only text. */
    BLANK,

    /** Present, non-blank, and not parseable JSON at all. */
    CORRUPT,

    /** Parseable JSON, but not an array (object, string, …). */
    NON_ARRAY,
}

/**
 * The quarantine reason for [blobJson], or null when there
 * is nothing to quarantine: an absent blob (null — absence
 * is preserved as absence, never quarantined into a
 * presence) or a representable JSON array (empty array
 * included; its entries, if any, mirror as shadow rows).
 * Uses the same parser as shadow derivation, so
 * "unrepresentable" here is exactly "derives zero rows
 * while present" there.
 */
fun preservedBlobQuarantineReason(
    blobJson: String?,
): PreservedBlobQuarantineReason? {
    if (blobJson == null) return null
    if (blobJson.isBlank()) {
        return PreservedBlobQuarantineReason.BLANK
    }
    val parsed = runCatching {
        Json.parseToJsonElement(blobJson)
    }.getOrNull() ?: return PreservedBlobQuarantineReason.CORRUPT
    return if (parsed is JsonArray) {
        null
    } else {
        PreservedBlobQuarantineReason.NON_ARRAY
    }
}

/**
 * The quarantine row [blobJson] requires for [generationId]:
 * a verbatim copy when the present blob is unrepresentable,
 * null when it is absent or representable. This is the
 * derivation every sync seam and the drop gate check
 * against — exact equality, never a normalized form, so
 * whitespace, key order, and corrupt bytes all survive.
 */
fun preservedBlobQuarantineFor(
    generationId: String,
    blobJson: String?,
): PreservedBlobQuarantineEntity? {
    val reason = preservedBlobQuarantineReason(blobJson)
        ?: return null
    return PreservedBlobQuarantineEntity(
        generationId = generationId,
        // Non-null: a reason only exists for a present blob.
        blobJson = blobJson!!,
        reason = reason.name,
    )
}

/**
 * One quarantine rewrite a sync/sweep must apply:
 * [quarantine] is the row to store, or null to clear the
 * generation's row. Wrapped so "clear" is distinct from
 * the no-write null [preservedBlobQuarantineRewrite]
 * returns when the stored row already matches.
 */
data class PreservedBlobQuarantineRewrite(
    val quarantine: PreservedBlobQuarantineEntity?,
)

/**
 * Quarantine sync decision for one generation: null when
 * [existing] already satisfies the invariant (nothing to
 * write), otherwise the rewrite that restores it.
 *
 * A present blob is the authority: unrepresentable derives
 * its verbatim row (repairing a missing, stale, or
 * mis-stamped one), representable clears any stale row
 * (the blob write that superseded the quarantined text
 * already discarded it). An absent blob never rewrites:
 * an existing row may be the post-drop only copy, and
 * deleting it here could lose the very text quarantine
 * exists to keep — explicit blob deletion, generation
 * prune, and erase clear quarantine at their own seams,
 * where the deletion is intentional and generation-scoped.
 */
fun preservedBlobQuarantineRewrite(
    generationId: String,
    blobJson: String?,
    existing: PreservedBlobQuarantineEntity?,
): PreservedBlobQuarantineRewrite? {
    if (blobJson == null) return null
    val derived = preservedBlobQuarantineFor(generationId, blobJson)
    return if (existing == derived) {
        null
    } else {
        PreservedBlobQuarantineRewrite(derived)
    }
}

/**
 * Quarantine row for a generation copy: derived from the
 * copied blob when one was copied (so a pre-v8 source
 * self-heals in the candidate, like shadow rows), and —
 * when no blob was copied — the source generation's
 * quarantine carried row-wise, re-stamped to
 * [toGenerationId], because beside an absent blob that
 * row may be the only copy and an exact generation copy
 * must not lose it. A source row stamped with some other
 * generation is not trusted and not carried. Null when
 * the copy needs no quarantine row.
 */
fun preservedBlobQuarantineForCopy(
    fromGenerationId: String,
    toGenerationId: String,
    copiedBlobJson: String?,
    sourceQuarantine: PreservedBlobQuarantineEntity?,
): PreservedBlobQuarantineEntity? {
    if (copiedBlobJson != null) {
        return preservedBlobQuarantineFor(
            toGenerationId,
            copiedBlobJson,
        )
    }
    val source = sourceQuarantine ?: return null
    if (source.generationId != fromGenerationId) return null
    // Only a self-consistent row (its text really is
    // unrepresentable for the stored reason) is carried;
    // anything else is corrupt state for the gate to name
    // in the source generation, not data to propagate.
    val reason = preservedBlobQuarantineReason(source.blobJson)
        ?: return null
    if (source.reason != reason.name) return null
    return source.copy(generationId = toGenerationId)
}

/**
 * Whether [quarantine] is a trustworthy standalone copy:
 * stamped for [generationId] and self-consistent (its text
 * is unrepresentable for exactly the stored reason). The
 * drop gate uses this for the absent-blob state, where no
 * blob remains to compare the copy against.
 */
fun preservedBlobQuarantineIsSelfConsistent(
    generationId: String,
    quarantine: PreservedBlobQuarantineEntity,
): Boolean {
    if (quarantine.generationId != generationId) return false
    val reason = preservedBlobQuarantineReason(quarantine.blobJson)
        ?: return false
    return quarantine.reason == reason.name
}

/**
 * The verbatim preserved text for [generationId] when the
 * blob is absent and [quarantine] is its only copy: the
 * row's text exactly as stored (blank whitespace and
 * corrupt bytes included) when the row is self-consistent
 * for this generation, null in every other case. Null
 * covers three distinct states the callers keep apart by
 * what they already hold: a present [blobJson] (the blob
 * always wins — present text is the authority, and a row
 * beside it is either its exact copy or stale text that
 * must not resurrect), an absent blob with no row (absence
 * stays absence), and an absent blob beside a stale or
 * self-inconsistent row (wrong generation, representable
 * text, or a reason that does not match its text — never
 * trusted, matching the drop gate's STALE_QUARANTINE
 * fail-closed semantics). Pure and total.
 */
fun preservedBlobQuarantineTextForAbsentBlob(
    generationId: String,
    blobJson: String?,
    quarantine: PreservedBlobQuarantineEntity?,
): String? {
    if (blobJson != null || quarantine == null) return null
    return quarantine.blobJson.takeIf {
        preservedBlobQuarantineIsSelfConsistent(
            generationId,
            quarantine,
        )
    }
}
