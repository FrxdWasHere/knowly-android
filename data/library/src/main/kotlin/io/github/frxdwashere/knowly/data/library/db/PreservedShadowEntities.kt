package io.github.frxdwashere.knowly.data.library.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * P3 storage-split shadow rows (schema v7): one row per entry of
 * the preserved exam-grade side-channel blob
 * (`state:__knowlyPreservedExamQuestions` in `opaque_blobs`),
 * generation-scoped like every other content table.
 *
 * Reads have flipped to these rows, with the blob as fallback
 * authority: a preserved read proves or repairs parity in one
 * transaction and returns the JSON reassembled from rows in
 * entry-index order under exact parity with an array blob,
 * the blob text exactly as stored otherwise, and — beside an
 * absent blob, where these rows may be the pool's only
 * copy — the pool reassembled from a self-consistent row
 * set, never cleared by a read or sweep
 * (SettingsDao.preservedBlobJsonBackfillingShadows). Write
 * paths resolve and replace the pool through the same rows
 * (SettingsDao.preservedPoolStateForWrite /
 * replacePreservedPool). The blob
 * is still dual-written and not dropped — dropping it is the
 * later slice, gated on the blob-drop gate
 * (SettingsDao.runPreservedBlobDropGate: all-generations
 * sweep plus verification, fail-closed on blobs the rows
 * cannot represent) rather than per-read repair. These rows
 * are a derived mirror, rewritten in the same transaction as
 * every blob write (see the blob-write seam in `Daos.kt`:
 * SettingsDao upsert/delete, GenerationDao copy/prune,
 * EraseDao erase) and backfilled on read when missing or
 * stale (pre-v7 generations); parity is pinned by tests.
 *
 * Identity columns are projections of [rawEntryJson] (the whole
 * blob entry, verbatim as parsed): container kind/id, question
 * id, wire type, and authored pool position. They are nullable
 * because the blob is mirrored as stored, not normalized —
 * malformed or legacy entries (non-object, missing container,
 * blank question id, duplicate ids) still get a row, keyed by
 * [entryIndex] (position in the blob array), with whichever
 * identity fields could be extracted. Reassembling
 * [rawEntryJson] in [entryIndex] order reproduces the blob's
 * entry array exactly.
 */
@Entity(
    tableName = "preserved_exam_question_shadows",
    primaryKeys = ["generation_id", "entry_index"],
    indices = [
        Index(value = ["generation_id", "container_kind", "container_id"]),
        Index(value = ["generation_id", "question_id"]),
    ],
)
data class PreservedExamQuestionShadowEntity(
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    /** Position of the entry in the blob array (blob order). */
    @ColumnInfo(name = "entry_index")
    val entryIndex: Int,
    /** `deck` | `lesson` | `module` | `assessment`, when present. */
    @ColumnInfo(name = "container_kind")
    val containerKind: String?,
    @ColumnInfo(name = "container_id")
    val containerId: String?,
    @ColumnInfo(name = "question_id")
    val questionId: String?,
    /** Exam-grade wire type name (e.g. `essay`), when present. */
    @ColumnInfo(name = "wire_type")
    val wireType: String?,
    /** Authored index in the full pool, when the entry carries one. */
    @ColumnInfo(name = "authored_position")
    val authoredPosition: Int?,
    /** Whole blob entry JSON, verbatim as parsed. */
    @ColumnInfo(name = "raw_entry_json")
    val rawEntryJson: String,
)

/**
 * Quarantine copy of an unrepresentable preserved blob
 * (schema v8): one row per generation whose present
 * preserved blob is blank, corrupt, or not a JSON array —
 * the blobs shadow rows derive zero rows for, so the blob
 * text is the only copy and a future blob drop would
 * silently empty those pools. [blobJson] is that text
 * verbatim (exact string, whitespace included) and
 * [reason] the derived classification
 * (`PreservedBlobQuarantineReason` name: BLANK / CORRUPT /
 * NON_ARRAY). Synced in the same transactions as the
 * shadow rows at every preserved-blob write/copy/prune/
 * erase seam and repaired by backfill-on-read and the
 * all-generations sweep; representable and absent blobs
 * have no row, and the blob itself is still dual-written
 * and not dropped. Local-only storage: never exported as
 * an opaque blob — but beside an absent blob (the
 * post-drop only-copy state) a self-consistent row is
 * read and backup-exported verbatim under the web state
 * key, exactly as if its text were still the present
 * blob. See backup/PreservedBlobQuarantine.kt for the
 * invariant, including why an absent blob beside a row
 * is kept.
 */
@Entity(tableName = "preserved_blob_quarantine")
data class PreservedBlobQuarantineEntity(
    @PrimaryKey
    @ColumnInfo(name = "generation_id")
    val generationId: String,
    /** Present unrepresentable blob text, verbatim. */
    @ColumnInfo(name = "blob_json")
    val blobJson: String,
    /** `PreservedBlobQuarantineReason` name for [blobJson]. */
    @ColumnInfo(name = "reason")
    val reason: String,
)

/**
 * Empty-array presence marker for the preserved blob
 * (schema v9): one row per generation whose present
 * preserved blob is an empty JSON array (`[]`, any
 * formatting). That is the one representable state shadow
 * rows and quarantine cannot hold: absent and `[]` both
 * derive zero shadow rows and no quarantine row, yet
 * backup export distinguishes them (state key absent vs
 * `[]`), so dropping the blob without this marker would
 * silently turn a present empty pool into an absent one.
 * Non-empty arrays need no marker (their shadow rows are
 * the presence proof) and unrepresentable blobs need none
 * (their quarantine row is). Synced in the same
 * transactions as the shadow rows at every preserved-blob
 * write/copy/prune/erase seam and repaired by
 * backfill-on-read and the all-generations sweep; the
 * blob itself is still dual-written and not dropped.
 * Local-only storage: never exported as an opaque blob,
 * so backup wire shape is unchanged while the blob
 * exists. See backup/PreservedBlobPresence.kt for the
 * invariant, including why an absent blob beside a marker
 * is kept (the future post-drop `[]` proof).
 */
@Entity(tableName = "preserved_blob_presence")
data class PreservedBlobPresenceEntity(
    @PrimaryKey
    @ColumnInfo(name = "generation_id")
    val generationId: String,
)
