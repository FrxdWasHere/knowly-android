package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.PreservedBlobPresenceEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobQuarantineEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity

/**
 * Write-path resolution of the preserved exam-grade pool:
 * the state a writer (editor save, import merge, deck-tools
 * merge/split, orphan guard, card-flag write) must base its
 * decision on, derived from shadow rows, quarantine, and
 * the presence marker — with the still-dual-written blob as
 * fallback authority while it exists — instead of reading
 * the blob column directly.
 *
 * Why writers need their own resolution when reads already
 * flip ([preservedBlobJsonFromShadowRows]): a read may fail
 * closed to absent, but a writer that mistook an untrusted
 * or rows-only pool for an empty one would clobber the only
 * copy of every other container's questions when it writes
 * its replacement. So resolution is three-valued:
 *
 * - [PreservedPoolState.Absent]: no pool anywhere — no
 *   blob, no rows, no quarantine, no marker. Writers treat
 *   it as the empty pool, exactly as an absent blob today.
 * - [PreservedPoolState.Present]: the pool text writers
 *   already understand. An array pool reassembled from
 *   shadow rows under proven parity (present blob) or
 *   self-consistency (absent blob, rows the only copy),
 *   `[]` from the presence marker, or an unrepresentable
 *   (blank/corrupt/non-array) text verbatim from the blob
 *   or its quarantine copy — the existing pure transforms
 *   keep their refuse/keep-verbatim semantics over it
 *   ([replacePreservedEntries] refuses corrupt/non-array,
 *   [mergePreservedEntries] keeps it verbatim).
 * - [PreservedPoolState.Untrusted]: stored state claims a
 *   pool no proof can vouch for — a self-inconsistent
 *   shadow-row set beside an absent blob, a stale or
 *   self-inconsistent quarantine row, or conflicting
 *   claims (quarantine or marker beside rows, quarantine
 *   beside a marker, a mis-stamped marker). Writers must
 *   not write over it: editor save and deck-tools refuse,
 *   import merge leaves the pool untouched, membership
 *   guards answer "not known". The drop gate names the
 *   same states as blockers; nothing is cleared here.
 *
 * A present blob remains the fallback authority: an array
 * blob whose rows are missing/stale/drifted resolves to
 * the blob text (the DAO seam repairs the rows from it in
 * the same transaction before resolving, so this is the
 * pure function's total fallback, not the steady state),
 * and a present unrepresentable blob resolves verbatim
 * whatever rows/quarantine/marker claim beside it — those
 * are derived state the write seam re-syncs on the next
 * pool write. The blob is still dual-written and not
 * dropped; this resolution is what lets the drop slice
 * delete it without any writer changing behaviour.
 * Pure and total: corrupt state is [Untrusted], never an
 * exception, and no pool content is copied into reasons.
 */

/** Why a stored preserved pool cannot be trusted to write over. */
enum class PreservedPoolUntrustedReason {
    /**
     * Shadow rows beside an absent blob are not a
     * self-consistent pool (corrupt/non-canonical raw JSON,
     * duplicate/gapped/negative indices, wrong generation,
     * or identity drift — see
     * [preservedShadowRowsAreSelfConsistent]).
     */
    INCONSISTENT_SHADOW_ROWS,

    /**
     * A quarantine row beside an absent blob is stale or
     * self-inconsistent (wrong generation, representable
     * text, or a reason that does not match its text — the
     * drop gate's STALE_QUARANTINE state).
     */
    STALE_QUARANTINE,

    /**
     * Two stored claims disagree about the pool beside an
     * absent blob: quarantine or presence marker beside
     * shadow rows, quarantine beside a marker, or a marker
     * stamped with another generation. The pool cannot be
     * both things at once, so no writer may pick a side.
     */
    CONFLICTING_CLAIMS,
}

/** The preserved pool as a writer must see it; see file doc. */
sealed interface PreservedPoolState {
    /** No pool stored anywhere for the generation. */
    data object Absent : PreservedPoolState

    /**
     * Pool text for the existing pure transforms: an array
     * reassembled from rows, `[]` from the marker, or an
     * unrepresentable text verbatim.
     */
    data class Present(val json: String) : PreservedPoolState

    /** Stored pool claims no proof can vouch for; do not write. */
    data class Untrusted(
        val reason: PreservedPoolUntrustedReason,
    ) : PreservedPoolState
}

/**
 * Resolve one generation's preserved pool for a write-path
 * decision from its stored [blobJson] (null when absent),
 * shadow [rows], [quarantine] row, and [presence] marker.
 * See the file doc for the three-valued contract. Callers
 * that hold a database read through the DAO seam
 * (SettingsDao.preservedPoolStateForWrite), which repairs
 * derived rows from a present blob in the same transaction
 * first; this pure decision never writes.
 */
fun preservedPoolStateForWrite(
    generationId: String,
    blobJson: String?,
    rows: List<PreservedExamQuestionShadowEntity>,
    quarantine: PreservedBlobQuarantineEntity? = null,
    presence: PreservedBlobPresenceEntity? = null,
): PreservedPoolState {
    if (blobJson != null) {
        // Present blob wins verbatim or reassembled under
        // exact parity — the flipped read's decision, so a
        // writer bases its replacement on exactly what a
        // reader sees, malformed entries included.
        return PreservedPoolState.Present(
            preservedBlobJsonFromShadowRows(
                generationId,
                blobJson,
                rows,
                quarantine,
                presence,
            ) ?: blobJson,
        )
    }
    if (quarantine != null) {
        if (rows.isNotEmpty() || presence != null) {
            return PreservedPoolState.Untrusted(
                PreservedPoolUntrustedReason.CONFLICTING_CLAIMS,
            )
        }
        val text = preservedBlobQuarantineTextForAbsentBlob(
            generationId,
            blobJson,
            quarantine,
        ) ?: return PreservedPoolState.Untrusted(
            PreservedPoolUntrustedReason.STALE_QUARANTINE,
        )
        return PreservedPoolState.Present(text)
    }
    if (rows.isNotEmpty()) {
        if (presence != null) {
            return PreservedPoolState.Untrusted(
                PreservedPoolUntrustedReason.CONFLICTING_CLAIMS,
            )
        }
        if (!preservedShadowRowsAreSelfConsistent(
                generationId,
                rows,
            )
        ) {
            return PreservedPoolState.Untrusted(
                PreservedPoolUntrustedReason
                    .INCONSISTENT_SHADOW_ROWS,
            )
        }
        return PreservedPoolState.Present(
            reassemblePreservedBlobJson(rows),
        )
    }
    if (presence != null) {
        return if (presence.generationId == generationId) {
            PreservedPoolState.Present("[]")
        } else {
            PreservedPoolState.Untrusted(
                PreservedPoolUntrustedReason.CONFLICTING_CLAIMS,
            )
        }
    }
    return PreservedPoolState.Absent
}

/**
 * The derived rows one whole-pool write stores: shadow
 * [rows] mirroring [PreservedPoolWritePlan.poolJson]'s
 * entries, the [quarantine] copy when the text is
 * unrepresentable, and the [presence] marker when it is a
 * present empty array — exactly one of the three claims
 * carries presence for any text, matching the invariants
 * the blob-write seam has always synced. The DAO write
 * seam (SettingsDao.replacePreservedPool) applies a plan
 * plus the dual-written blob row in one transaction; when
 * the blob drops, the plan half is the whole write.
 */
data class PreservedPoolWritePlan(
    val poolJson: String,
    val rows: List<PreservedExamQuestionShadowEntity>,
    val quarantine: PreservedBlobQuarantineEntity?,
    val presence: PreservedBlobPresenceEntity?,
)

/**
 * Plan a whole-pool write of [poolJson] for [generationId]:
 * derive the shadow rows, quarantine copy, and presence
 * marker the text requires. Total: a blank/corrupt/
 * non-array text plans zero rows and its verbatim
 * quarantine copy, an empty array plans zero rows and its
 * marker, any other array plans one row per entry.
 */
fun preservedPoolWritePlan(
    generationId: String,
    poolJson: String,
): PreservedPoolWritePlan = PreservedPoolWritePlan(
    poolJson = poolJson,
    rows = preservedShadowRows(generationId, poolJson),
    quarantine = preservedBlobQuarantineFor(generationId, poolJson),
    presence = preservedBlobPresenceFor(generationId, poolJson),
)
