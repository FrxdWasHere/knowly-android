package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.PreservedBlobPresenceEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobQuarantineEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity
import kotlinx.serialization.json.Json

/**
 * Blob-drop gate: the proof that must pass before the preserved
 * exam-grade blob (`state:__knowlyPreservedExamQuestions` in
 * `opaque_blobs`) and its dual-write can be dropped in favour of
 * the P3 shadow rows alone.
 *
 * Why this is stricter than parity: exact parity
 * ([preservedShadowsInParity]) is necessary but NOT sufficient
 * for a drop. A null/blank/corrupt/non-array blob derives zero
 * shadow rows, so a corrupt blob beside zero rows is "in
 * parity" — yet the blob text is the only copy of whatever it
 * carries. Such blobs really occur: backup restore preserves a
 * non-array preserved value opaquely (BackupParser keeps it,
 * ImportMapping stages it verbatim), the editor save refuses
 * to overwrite a corrupt blob, and the import merge keeps it
 * verbatim, precisely so other containers' entries are never
 * silently clobbered. Dropping the blob for such a generation
 * would silently turn that pool into an empty one. Such
 * blobs are now quarantined verbatim in local storage
 * (schema v8, see PreservedBlobQuarantine), synced at the
 * blob-write seams and repaired by the sweep this gate
 * runs. The gate therefore fails closed on any present
 * blob the rows cannot represent UNLESS an exact quarantine
 * copy is proven beside it — same generation, blob text
 * byte-for-byte, derived reason — naming the generation
 * either way (blocker, or
 * [PreservedBlobDropGateReport.quarantinedGenerationIds]).
 * A missing, stale, or mis-stamped quarantine copy blocks
 * exactly as no quarantine did; a stale quarantine beside
 * a representable blob, or a self-inconsistent one beside
 * an absent blob, blocks as [PreservedBlobDropBlockerKind
 * .STALE_QUARANTINE], because a drop must not resurrect
 * superseded text or trust a corrupt copy. A
 * self-consistent quarantine beside an absent blob is the
 * post-drop only-copy state: surfaced, not a blocker.
 *
 * The same zero-row parity hides one representable state:
 * a present empty array (`[]`) and an absent blob both
 * derive zero rows and no quarantine, yet backup export
 * distinguishes them (state key `[]` vs absent). Such
 * generations are now recorded by an empty-array presence
 * marker (schema v9, see PreservedBlobPresence), synced
 * at the blob-write seams and repaired by the sweep. The
 * gate therefore fails closed on a present empty array
 * with no exactly-stamped marker
 * ([PreservedBlobDropBlockerKind
 * .EMPTY_PRESENCE_NOT_RECORDED]) and on a marker beside
 * any state it does not describe — a present
 * non-empty/unrepresentable blob, or an absent blob whose
 * rows or quarantine claim a different pool
 * ([PreservedBlobDropBlockerKind.STALE_PRESENCE]) —
 * because a drop must not collapse `[]` into absent or
 * resurrect it over a superseding pool. A marker beside
 * an absent blob with no rows and no quarantine is the
 * post-drop present-but-empty state: surfaced in
 * [PreservedBlobDropGateReport.emptyBlobGenerationIds],
 * not a blocker.
 *
 * The gate also names the container of every missing, stale,
 * corrupt, extra, duplicated, or identity-drifted shadow row,
 * so a failure says where the proof broke instead of only
 * that it broke. Details are structural only — no blob or
 * question content is copied into a report.
 *
 * A self-consistent shadow-row set beside an absent blob
 * ([preservedShadowRowsAreSelfConsistent], no quarantine
 * or marker claiming the generation instead) is likewise
 * the post-drop only-copy state: surfaced in
 * [PreservedBlobDropGateReport.shadowOnlyGenerationIds],
 * not a blocker, and its entries count as checked. A
 * self-inconsistent set beside an absent blob blocks row
 * by row as before — the sweep no longer clears it, so the
 * gate is where it is named, never silently discarded.
 *
 * What a pass does and does not prove: a pass proves every
 * checked generation's preserved entries (malformed,
 * duplicate-id, and blank-id entries included — they mirror
 * as rows) are held entry-for-entry by shadow rows, so the
 * blob *content* is redundant. The runtime data step that
 * deletes the blob rows behind a passing gate, re-verifying
 * in its transaction, has landed
 * (SettingsDao.dropPreservedBlobsIfGatePasses, planned by
 * [preservedBlobDropPlan]): one inconsistent generation
 * refuses the drop for all generations, only preserved blob
 * rows are deleted (never shadow/quarantine/presence rows),
 * and the absent-blob state is re-verified before commit.
 * What it deliberately does NOT yet do is remove the blob
 * fallback reads, the gate's blob snapshot, or the
 * dual-write in replacePreservedPool: removing those in the
 * same release as the first drop would leave a
 * gate-refused database (absent-blob row/quarantine/marker
 * conflicts the sweep cannot repair) with no fallback in
 * the very build that discovered the refusal, and the
 * dual-write recreating blob rows after a drop is what
 * makes the transitional drop re-runnable and reversible
 * by ordinary writes. That removal is the next slice, once
 * the drop has run in the field; until then a dropped
 * generation simply reads/exports from its proven copies,
 * exactly as the post-drop gate surfaces them. No schema
 * change or version bump accompanies the drop: it deletes
 * data rows from `opaque_blobs`, a table other keys still
 * use, and a Room migration could not run this gate anyway
 * (no DAO exists inside a migration). The
 * absent-vs-empty-array presence distinction is recorded
 * by the schema-v9 marker this gate proves (surfaced in
 * [PreservedBlobDropGateReport.emptyBlobGenerationIds]),
 * and the flipped read and backup export already recover
 * `[]` from it beside an absent blob. Backup-export
 * synthesis from rows has landed for the absent-blob case
 * only ([preservedBackupExportBlobJson]), and reading and
 * exporting a self-consistent quarantine copy verbatim
 * when the blob is absent has landed with it — a gate
 * pass with quarantined generations now also means
 * current readers and backup export find that text in
 * quarantine, and a self-inconsistent copy fails closed
 * to absent in both, matching STALE_QUARANTINE here. See
 * docs/QUESTION-TYPE-UNIFICATION.md for the full audit.
 *
 * The gate never writes the blob. The DAO seam
 * (SettingsDao.runPreservedBlobDropGate) runs the
 * all-generations backfill sweep, re-reads, and verifies in
 * one transaction; on failure the repairs (derived rows only)
 * may stand, the blob is untouched, and the caller must not
 * drop. Verification itself is pure, total, and idempotent:
 * verifying the same snapshot twice yields the same report.
 */

/** Why one generation/container blocks dropping the blob. */
enum class PreservedBlobDropBlockerKind {
    /**
     * A present blob is blank, corrupt, or not a JSON array,
     * and no exact quarantine copy is proven beside it.
     * Shadow rows derive zero rows for it, so the blob text
     * would be the only copy a drop could lose.
     */
    UNREPRESENTABLE_BLOB,

    /**
     * A quarantine row exists where it must not, or cannot
     * be trusted: beside a present representable blob
     * (superseded text a drop must not resurrect), or
     * beside an absent blob but self-inconsistent (its text
     * is representable, or its reason does not match its
     * text).
     */
    STALE_QUARANTINE,

    /**
     * A present empty-array blob has no exactly-stamped
     * presence marker. It derives zero shadow rows and no
     * quarantine, exactly like an absent blob, so without
     * the marker a drop would collapse the `[]` backup
     * state key into an absent one.
     */
    EMPTY_PRESENCE_NOT_RECORDED,

    /**
     * A presence marker exists where it must not: beside a
     * present non-empty or unrepresentable blob
     * (superseded presence a drop must not resurrect as
     * `[]`), beside an absent blob whose shadow rows claim
     * a non-empty pool, or beside an absent blob whose
     * quarantine row claims an unrepresentable one.
     */
    STALE_PRESENCE,

    /** A blob entry has no shadow row at its entry index. */
    MISSING_SHADOW_ROW,

    /** A shadow row exists where the blob has no entry. */
    EXTRA_SHADOW_ROW,

    /** A shadow row's raw entry JSON differs from the blob's. */
    STALE_SHADOW_ROW,

    /**
     * A shadow row's raw entry JSON is not parseable JSON at
     * all, so it cannot reassemble into a blob array.
     */
    CORRUPT_SHADOW_ROW,

    /**
     * Raw entry JSON matches but a projection column
     * (container kind/id, question id, wire type, authored
     * position) differs from a fresh derivation.
     */
    IDENTITY_DRIFT,

    /** Two shadow rows claim the same entry index. */
    DUPLICATE_ENTRY_INDEX,

    /** A shadow row is stamped with another generation id. */
    WRONG_GENERATION,

    /**
     * The blob map changed while the gate ran. The gate never
     * writes the blob, so this means the proof snapshot moved
     * under the sweep and nothing was proven.
     */
    BLOB_MODIFIED_DURING_GATE,
}

/**
 * One named reason the blob must not be dropped yet.
 * [containerKind]/[containerId]/[questionId] name the owning
 * container when one can be identified (from the blob entry
 * first — it is the truth the rows must mirror — then from
 * the row); they are null for malformed entries and for
 * whole-blob blockers. [detail] is structural only.
 */
data class PreservedBlobDropBlocker(
    val generationId: String,
    val kind: PreservedBlobDropBlockerKind,
    val entryIndex: Int?,
    val containerKind: String?,
    val containerId: String?,
    val questionId: String?,
    val detail: String,
)

/** One (generation, container) pair the gate checked. */
data class PreservedBlobDropContainer(
    val generationId: String,
    val containerKind: String,
    val containerId: String,
)

/**
 * Outcome of verifying one snapshot against the drop gate.
 * [passed] is the only field a drop slice may act on: true
 * means no blockers anywhere — every generation, every
 * container. Anything else keeps the blob.
 */
data class PreservedBlobDropGateReport(
    /** Generations checked, including no-blob/no-row ones. */
    val checkedGenerationIds: List<String>,
    /** Distinct named containers seen in blob entries/rows. */
    val checkedContainers: List<PreservedBlobDropContainer>,
    /** Blob entries checked (array blobs only). */
    val checkedEntries: Int,
    /**
     * Generations whose pool is present-but-empty: a
     * present empty-array blob with its presence marker
     * proven beside it, or an absent blob with a marker
     * and no rows/quarantine (the post-drop state). Their
     * content is droppable (zero entries, zero rows) and
     * the marker now records the absent-vs-empty
     * distinction export preserves, so a drop keeps the
     * `[]` state key — surfaced here so the generations
     * relying on the marker are named, never silent. A
     * present empty array WITHOUT the marker is not
     * listed here as proven; it blocks as
     * EMPTY_PRESENCE_NOT_RECORDED instead.
     */
    val emptyBlobGenerationIds: List<String>,
    /**
     * Generations with a blob or shadow rows but no
     * generations-table entry. Checked like any other (their
     * content must be in parity to pass), but not blockers by
     * themselves: the rows hold the same data the blob does,
     * orphaned either way. Surfaced so the leak is visible.
     */
    val orphanGenerationIds: List<String>,
    /** Every blocker found, in deterministic order. */
    val blockers: List<PreservedBlobDropBlocker>,
    /**
     * Generations whose unrepresentable blob text is proven
     * held verbatim by quarantine: a present blank/corrupt/
     * non-array blob with an exact quarantine copy, or an
     * absent blob with a self-consistent quarantine row
     * (the post-drop only-copy state). Not blockers — the
     * text survives a blob drop in quarantine — but named
     * so the drop slice knows exactly which generations it
     * must keep reading/exporting from quarantine.
     */
    val quarantinedGenerationIds: List<String> = emptyList(),
    /**
     * Generations whose pool is held by shadow rows alone:
     * an absent blob beside a self-consistent row set with
     * no quarantine or presence claim (the post-drop
     * only-copy state). Not blockers — the entries survive
     * a blob drop in the rows, and flipped reads, backup
     * export, generation copy, and write-path resolution
     * already find them there — but named so the drop slice
     * knows exactly which generations rely on rows alone.
     */
    val shadowOnlyGenerationIds: List<String> = emptyList(),
) {
    /** True only when the blob content is proven redundant. */
    val passed: Boolean
        get() = blockers.isEmpty()
}

/**
 * One full gate run: the backfill sweep that repaired what
 * it could, then the verification of the re-read snapshot.
 * [passed] delegates to the verification — a sweep that
 * rewrote rows is not itself proof, and a failed gate keeps
 * the blob exactly as it was (the sweep only ever writes
 * derived rows).
 */
data class PreservedBlobDropGateRun(
    val backfill: PreservedShadowBackfillReport,
    val gate: PreservedBlobDropGateReport,
) {
    val passed: Boolean
        get() = gate.passed
}

/**
 * Outcome of the runtime blob-drop data step
 * (SettingsDao.dropPreservedBlobsIfGatePasses): the gate run
 * that decided it, the generations whose preserved blob row
 * was deleted, and how many blob rows that was. A refused
 * drop ([refused]) deleted nothing — the blob rows, shadow
 * rows, quarantine rows, and presence markers are all exactly
 * as the gate found them (the sweep's derived-row repairs may
 * stand, as with a plain gate run). A drop deletes preserved
 * blob rows ONLY: shadow rows, quarantine rows, and presence
 * markers are the copies the gate just proved, so they are
 * never touched by it. [postDropGate] is the re-verification
 * of the absent-blob state inside the same transaction,
 * present only when rows were deleted; the DAO rolls the
 * whole transaction back if it does not pass, so a returned
 * result with deleted rows always carries a passing
 * post-drop proof (shadow-only / quarantined / empty
 * generations surfaced there are the pool's only copies).
 */
data class PreservedBlobDropResult(
    val gateRun: PreservedBlobDropGateRun,
    val droppedGenerationIds: List<String>,
    val deletedBlobRows: Int,
    val postDropGate: PreservedBlobDropGateReport? = null,
) {
    /** True when the gate refused and nothing was deleted. */
    val refused: Boolean
        get() = !gateRun.passed

    /** True when at least one preserved blob row was deleted. */
    val dropped: Boolean
        get() = deletedBlobRows > 0
}

/**
 * The generations whose preserved blob row may be deleted:
 * every generation that HAS a blob row, but only when the
 * gate passed for ALL generations — one inconsistent
 * generation refuses the drop for every generation, because
 * the fallback reads and dual-write are removed (in a later
 * slice) for the whole database at once, never per
 * generation. Pure and deterministic: sorted, de-duplicated,
 * empty on any blocker.
 */
fun preservedBlobDropPlan(
    gate: PreservedBlobDropGateReport,
    blobGenerationIds: Collection<String>,
): List<String> = if (gate.passed) {
    blobGenerationIds.distinct().sorted()
} else {
    emptyList()
}

/**
 * Verify one snapshot against the blob-drop gate, without
 * repairing anything: [generationIds] from the generations
 * table (every profile and state), [preservedBlobsByGeneration]
 * the preserved blob text per generation that HAS one (key
 * presence is the absent-vs-present distinction, so values
 * are non-null), and [existingRowsByGeneration] the current
 * shadow rows per generation that has any.
 * [quarantineByGeneration] and [presenceByGeneration]
 * carry the schema-v8/v9 rows the same way. The checked
 * set is the union of all five, exactly like
 * [preservedShadowBackfillPlan]: never-read pre-v7
 * generations, orphan blobs, and stale rows beside a gone
 * blob are all checked, and no-blob/no-row generations count
 * as checked. Deterministic: generations, containers, and
 * blockers are sorted whatever order the snapshot arrived
 * in. Pure and total — a corrupt blob or row is a blocker,
 * never an exception.
 */
fun verifyPreservedBlobDropGate(
    generationIds: Collection<String>,
    preservedBlobsByGeneration: Map<String, String>,
    existingRowsByGeneration: Map<
        String,
        List<PreservedExamQuestionShadowEntity>,
        >,
    quarantineByGeneration: Map<
        String,
        PreservedBlobQuarantineEntity,
        > = emptyMap(),
    presenceByGeneration: Map<
        String,
        PreservedBlobPresenceEntity,
        > = emptyMap(),
): PreservedBlobDropGateReport {
    val knownGenerations = generationIds.toSet()
    val checked = (generationIds +
        preservedBlobsByGeneration.keys +
        existingRowsByGeneration.keys +
        quarantineByGeneration.keys +
        presenceByGeneration.keys).distinct().sorted()
    val blockers = mutableListOf<PreservedBlobDropBlocker>()
    val containers = sortedSetOf<PreservedBlobDropContainer>(
        compareBy(
            { it.generationId },
            { it.containerKind },
            { it.containerId },
        ),
    )
    val emptyBlobGenerationIds = mutableListOf<String>()
    val orphanGenerationIds = mutableListOf<String>()
    val quarantinedGenerationIds = mutableListOf<String>()
    val shadowOnlyGenerationIds = mutableListOf<String>()
    var checkedEntries = 0

    for (generationId in checked) {
        val blobJson = preservedBlobsByGeneration[generationId]
        val rows = existingRowsByGeneration[generationId].orEmpty()
        val quarantine = quarantineByGeneration[generationId]
        val presence = presenceByGeneration[generationId]
        if (generationId !in knownGenerations &&
            (blobJson != null || rows.isNotEmpty() ||
                quarantine != null || presence != null)
        ) {
            orphanGenerationIds += generationId
        }
        // Quarantine proof. Details are structural only:
        // reason names and mismatch facts, never blob text.
        val reason = preservedBlobQuarantineReason(blobJson)
        when {
            blobJson != null && reason != null -> {
                val derived = preservedBlobQuarantineFor(
                    generationId,
                    blobJson,
                )
                if (quarantine == derived) {
                    quarantinedGenerationIds += generationId
                } else {
                    blockers += blocker(
                        generationId,
                        PreservedBlobDropBlockerKind
                            .UNREPRESENTABLE_BLOB,
                        entryIndex = null,
                        detail = "present preserved blob is " +
                            "unrepresentable (" +
                            reason.name.lowercase() +
                            "); shadow rows derive zero rows " +
                            "for it and " +
                            when {
                                quarantine == null ->
                                    "no quarantine copy exists"
                                quarantine.generationId !=
                                    generationId ->
                                    "the quarantine copy is " +
                                        "stamped with generation " +
                                        quarantine.generationId
                                quarantine.blobJson != blobJson ->
                                    "the quarantine copy does " +
                                        "not match the blob text"
                                else ->
                                    "the quarantine copy reason " +
                                        "does not match the blob"
                            } +
                            ", so the blob text is the " +
                            "only copy",
                    )
                }
            }
            blobJson != null -> {
                if (quarantine != null) {
                    blockers += blocker(
                        generationId,
                        PreservedBlobDropBlockerKind
                            .STALE_QUARANTINE,
                        entryIndex = null,
                        detail = "quarantine copy exists beside " +
                            "a representable preserved blob; " +
                            "it holds superseded text a drop " +
                            "must not resurrect",
                    )
                }
            }
            quarantine != null -> {
                if (preservedBlobQuarantineIsSelfConsistent(
                        generationId,
                        quarantine,
                    )
                ) {
                    quarantinedGenerationIds += generationId
                } else {
                    blockers += blocker(
                        generationId,
                        PreservedBlobDropBlockerKind
                            .STALE_QUARANTINE,
                        entryIndex = null,
                        detail = if (quarantine.generationId !=
                            generationId
                        ) {
                            "quarantine copy beside an absent " +
                                "blob is stamped with " +
                                "generation " +
                                quarantine.generationId
                        } else {
                            "quarantine copy beside an absent " +
                                "blob is not self-consistent " +
                                "(its text is representable or " +
                                "its reason does not match " +
                                "its text), so it cannot be " +
                                "trusted as the only copy"
                        },
                    )
                }
            }
        }

        // Presence proof. A present empty array must carry
        // its marker; a marker beside anything else is a
        // conflicting claim. Details are structural only.
        val presentEmpty =
            preservedBlobIsPresentEmptyArray(blobJson)
        when {
            presentEmpty -> {
                if (presence?.generationId == generationId) {
                    // Proven present-but-empty: content is
                    // droppable, presence is surfaced.
                    emptyBlobGenerationIds += generationId
                } else {
                    blockers += blocker(
                        generationId,
                        PreservedBlobDropBlockerKind
                            .EMPTY_PRESENCE_NOT_RECORDED,
                        entryIndex = null,
                        detail = "present preserved blob is " +
                            "an empty array and " +
                            if (presence == null) {
                                "no presence marker exists"
                            } else {
                                "the presence marker is " +
                                    "stamped with generation " +
                                    presence.generationId
                            } +
                            "; shadow rows and quarantine " +
                            "derive nothing for it, exactly " +
                            "as for an absent blob, so a " +
                            "drop would collapse the [] " +
                            "state key into an absent one",
                    )
                }
            }
            presence != null && blobJson != null -> {
                blockers += blocker(
                    generationId,
                    PreservedBlobDropBlockerKind.STALE_PRESENCE,
                    entryIndex = null,
                    detail = "presence marker exists beside " +
                        "a present " +
                        if (reason != null) {
                            "unrepresentable"
                        } else {
                            "non-empty"
                        } +
                        " preserved blob; it holds " +
                        "superseded empty presence a drop " +
                        "must not resurrect as []",
                )
            }
            presence != null && quarantine != null -> {
                blockers += blocker(
                    generationId,
                    PreservedBlobDropBlockerKind.STALE_PRESENCE,
                    entryIndex = null,
                    detail = "presence marker and quarantine " +
                        "copy both claim an absent preserved " +
                        "blob; the pool cannot be both " +
                        "present-but-empty and " +
                        "unrepresentable",
                )
            }
            presence != null && rows.isNotEmpty() -> {
                blockers += blocker(
                    generationId,
                    PreservedBlobDropBlockerKind.STALE_PRESENCE,
                    entryIndex = null,
                    detail = "presence marker exists beside " +
                        "an absent preserved blob whose " +
                        "shadow rows claim a non-empty pool; " +
                        "the pool cannot be both " +
                        "present-but-empty and non-empty",
                )
            }
            presence != null -> {
                if (presence.generationId == generationId) {
                    // Post-drop present-but-empty state:
                    // surfaced, not a blocker.
                    emptyBlobGenerationIds += generationId
                } else {
                    blockers += blocker(
                        generationId,
                        PreservedBlobDropBlockerKind
                            .STALE_PRESENCE,
                        entryIndex = null,
                        detail = "presence marker beside an " +
                            "absent preserved blob is " +
                            "stamped with generation " +
                            presence.generationId +
                            ", so it cannot be trusted as " +
                            "the [] proof",
                    )
                }
            }
        }

        // Absent blob, no quarantine/marker claim, and a
        // self-consistent row set: the rows are the pool's
        // only copy and their own derivation — reassembling
        // and re-deriving reproduces them exactly — so they
        // check as entries, not as extra rows. Any other
        // absent-blob row set (inconsistent, or beside a
        // conflicting claim) derives from the absent blob:
        // zero entries, every row extra and named below.
        val shadowOnly = blobJson == null &&
            quarantine == null && presence == null &&
            rows.isNotEmpty() &&
            preservedShadowRowsAreSelfConsistent(
                generationId,
                rows,
            )
        if (shadowOnly) shadowOnlyGenerationIds += generationId
        val derived = if (shadowOnly) {
            rows.sortedBy { it.entryIndex }
        } else {
            preservedShadowRows(generationId, blobJson)
        }
        checkedEntries += derived.size
        for (row in derived + rows) {
            val kind = row.containerKind
            val id = row.containerId
            if (kind != null && id != null) {
                containers += PreservedBlobDropContainer(
                    generationId, kind, id,
                )
            }
        }

        val rowsByIndex = LinkedHashMap<
            Int,
            PreservedExamQuestionShadowEntity,
            >()
        for (row in rows.sortedBy { it.entryIndex }) {
            if (row.generationId != generationId) {
                blockers += blocker(
                    generationId,
                    PreservedBlobDropBlockerKind.WRONG_GENERATION,
                    entryIndex = row.entryIndex,
                    row = row,
                    detail = "shadow row is stamped with " +
                        "generation ${row.generationId}",
                )
            }
            val prior = rowsByIndex.putIfAbsent(row.entryIndex, row)
            if (prior != null) {
                blockers += blocker(
                    generationId,
                    PreservedBlobDropBlockerKind
                        .DUPLICATE_ENTRY_INDEX,
                    entryIndex = row.entryIndex,
                    row = row,
                    detail = "two shadow rows claim entry " +
                        "index ${row.entryIndex}",
                )
            }
        }

        val derivedIndices = derived.mapTo(HashSet()) { it.entryIndex }
        for (expected in derived) {
            val actual = rowsByIndex[expected.entryIndex]
            if (actual == null) {
                blockers += blocker(
                    generationId,
                    PreservedBlobDropBlockerKind.MISSING_SHADOW_ROW,
                    entryIndex = expected.entryIndex,
                    row = expected,
                    detail = "blob entry has no shadow row",
                )
                continue
            }
            if (actual.rawEntryJson != expected.rawEntryJson) {
                val parseable = runCatching {
                    Json.parseToJsonElement(actual.rawEntryJson)
                }.isSuccess
                blockers += blocker(
                    generationId,
                    if (parseable) {
                        PreservedBlobDropBlockerKind.STALE_SHADOW_ROW
                    } else {
                        PreservedBlobDropBlockerKind
                            .CORRUPT_SHADOW_ROW
                    },
                    entryIndex = expected.entryIndex,
                    row = expected,
                    fallbackRow = actual,
                    detail = if (parseable) {
                        "shadow row raw entry JSON differs " +
                            "from the blob entry"
                    } else {
                        "shadow row raw entry JSON is not " +
                            "parseable JSON"
                    },
                )
            }
            val drifted = mutableListOf<String>()
            if (actual.containerKind != expected.containerKind) {
                drifted += "containerKind"
            }
            if (actual.containerId != expected.containerId) {
                drifted += "containerId"
            }
            if (actual.questionId != expected.questionId) {
                drifted += "questionId"
            }
            if (actual.wireType != expected.wireType) {
                drifted += "wireType"
            }
            if (actual.authoredPosition !=
                expected.authoredPosition
            ) {
                drifted += "authoredPosition"
            }
            if (drifted.isNotEmpty()) {
                blockers += blocker(
                    generationId,
                    PreservedBlobDropBlockerKind.IDENTITY_DRIFT,
                    entryIndex = expected.entryIndex,
                    row = expected,
                    fallbackRow = actual,
                    detail = "shadow row projection columns " +
                        "differ from the blob entry: " +
                        drifted.joinToString(", "),
                )
            }
        }
        for (row in rowsByIndex.values.sortedBy { it.entryIndex }) {
            if (row.entryIndex in derivedIndices) continue
            val parseable = runCatching {
                Json.parseToJsonElement(row.rawEntryJson)
            }.isSuccess
            blockers += blocker(
                generationId,
                PreservedBlobDropBlockerKind.EXTRA_SHADOW_ROW,
                entryIndex = row.entryIndex,
                row = row,
                detail = "shadow row has no blob entry" +
                    if (parseable) {
                        ""
                    } else {
                        " and its raw entry JSON is not " +
                            "parseable JSON"
                    },
            )
        }
    }

    return PreservedBlobDropGateReport(
        checkedGenerationIds = checked,
        checkedContainers = containers.toList(),
        checkedEntries = checkedEntries,
        emptyBlobGenerationIds = emptyBlobGenerationIds,
        orphanGenerationIds = orphanGenerationIds,
        blockers = blockers,
        quarantinedGenerationIds = quarantinedGenerationIds,
        shadowOnlyGenerationIds = shadowOnlyGenerationIds,
    )
}

private fun blocker(
    generationId: String,
    kind: PreservedBlobDropBlockerKind,
    entryIndex: Int?,
    row: PreservedExamQuestionShadowEntity? = null,
    fallbackRow: PreservedExamQuestionShadowEntity? = null,
    detail: String,
): PreservedBlobDropBlocker = PreservedBlobDropBlocker(
    generationId = generationId,
    kind = kind,
    entryIndex = entryIndex,
    containerKind = row?.containerKind ?: fallbackRow?.containerKind,
    containerId = row?.containerId ?: fallbackRow?.containerId,
    questionId = row?.questionId ?: fallbackRow?.questionId,
    detail = detail,
)
