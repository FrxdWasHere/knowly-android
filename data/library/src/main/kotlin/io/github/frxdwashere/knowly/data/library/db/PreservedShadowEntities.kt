package io.github.frxdwashere.knowly.data.library.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

/**
 * P3 storage-split shadow rows (schema v7): one row per entry of
 * the preserved exam-grade side-channel blob
 * (`state:__knowlyPreservedExamQuestions` in `opaque_blobs`),
 * generation-scoped like every other content table.
 *
 * Reads have flipped to these rows, with the blob as fallback
 * authority: a preserved read proves or repairs parity in one
 * transaction and returns the JSON reassembled from rows in
 * entry-index order only under exact parity with an array
 * blob, the blob text exactly as stored otherwise
 * (SettingsDao.preservedBlobJsonBackfillingShadows). The blob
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
