package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.PreservedBlobPresenceEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobQuarantineEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Runtime preserved-blob drop: the pure plan
 * ([preservedBlobDropPlan]) and its composition with the
 * sweep + gate + post-drop re-verification, mirroring the
 * DAO seam (SettingsDao.dropPreservedBlobsIfGatePasses),
 * which needs Room and is covered by CI
 * compile/instrumentation, not host tests. The load-bearing
 * cases: one inconsistent generation refuses the drop for
 * EVERY generation (nothing deleted, fallback intact), and
 * a passing drop deletes preserved blob rows only — shadow
 * rows, quarantine rows, and presence markers, the copies
 * the gate proved, are byte-for-byte untouched.
 */
class PreservedBlobDropTest {

    private val blob = """
        [{"container":"deck","containerId":"deck-1","question":{
          "id":"q-1","type":"essay","question":"Why?",
          "answer":"Model"}}]
    """.trimIndent()

    /** In-memory tables, mirroring the DAO's four stores. */
    private class Store(
        val blobs: MutableMap<String, String> = mutableMapOf(),
        val rows: MutableMap<
            String,
            List<PreservedExamQuestionShadowEntity>,
            > = mutableMapOf(),
        val quarantine: MutableMap<
            String,
            PreservedBlobQuarantineEntity,
            > = mutableMapOf(),
        val presence: MutableMap<
            String,
            PreservedBlobPresenceEntity,
            > = mutableMapOf(),
    )

    /**
     * The DAO sequence in memory: no blob rows is a no-op;
     * otherwise sweep, verify, re-verify, delete blob rows
     * only under a passing plan, then post-verify.
     */
    private fun drop(
        store: Store,
        generations: List<String>,
    ): PreservedBlobDropResult {
        if (store.blobs.isEmpty()) {
            return PreservedBlobDropResult(
                gateRun = PreservedBlobDropGateRun(
                    backfill = PreservedShadowBackfillReport(0, 0, 0),
                    gate = verifyPreservedBlobDropGate(
                        emptyList(), emptyMap(), emptyMap(),
                    ),
                ),
                droppedGenerationIds = emptyList(),
                deletedBlobRows = 0,
            )
        }
        val plan = preservedShadowBackfillPlan(
            generationIds = generations,
            preservedBlobsByGeneration = store.blobs,
            existingRowsByGeneration = store.rows,
            existingQuarantineByGeneration = store.quarantine,
            existingPresenceByGeneration = store.presence,
        )
        for ((id, rows) in plan.rewrites) {
            if (rows.isEmpty()) store.rows.remove(id)
            else store.rows[id] = rows
        }
        for ((id, row) in plan.quarantineRewrites) {
            if (row == null) store.quarantine.remove(id)
            else store.quarantine[id] = row
        }
        for ((id, row) in plan.presenceRewrites) {
            if (row == null) store.presence.remove(id)
            else store.presence[id] = row
        }
        fun verify() = verifyPreservedBlobDropGate(
            generationIds = generations,
            preservedBlobsByGeneration = store.blobs,
            existingRowsByGeneration = store.rows,
            quarantineByGeneration = store.quarantine,
            presenceByGeneration = store.presence,
        )
        val gate = verify()
        val run = PreservedBlobDropGateRun(plan.report, gate)
        if (!gate.passed) {
            return PreservedBlobDropResult(run, emptyList(), 0)
        }
        // Re-verify immediately before deleting, as the DAO does.
        val reverified = verify()
        if (!reverified.passed) {
            return PreservedBlobDropResult(
                run.copy(gate = reverified), emptyList(), 0,
            )
        }
        val targets = preservedBlobDropPlan(
            reverified, store.blobs.keys,
        )
        // Delete preserved blob rows ONLY.
        targets.forEach { store.blobs.remove(it) }
        val postDrop = verify()
        assertTrue(
            "post-drop gate must pass: ${postDrop.blockers}",
            postDrop.passed,
        )
        return PreservedBlobDropResult(
            gateRun = run.copy(gate = reverified),
            droppedGenerationIds = targets,
            deletedBlobRows = targets.size,
            postDropGate = postDrop,
        )
    }

    @Test
    fun `passing drop deletes blob rows only and post-verifies`() {
        val store = Store(
            blobs = mutableMapOf(
                "gen-ok" to blob,
                "gen-corrupt" to "not json {",
                "gen-empty" to "[]",
            ),
            rows = mutableMapOf(
                "gen-ok" to preservedShadowRows("gen-ok", blob),
            ),
        )
        val generations = listOf("gen-ok", "gen-corrupt", "gen-empty")
        val result = drop(store, generations)
        assertFalse(result.refused)
        assertTrue(result.dropped)
        assertEquals(
            listOf("gen-corrupt", "gen-empty", "gen-ok"),
            result.droppedGenerationIds,
        )
        assertEquals(3, result.deletedBlobRows)
        assertTrue(store.blobs.isEmpty())
        // The proven copies survive untouched: shadow rows for
        // gen-ok, the verbatim quarantine text, the [] marker.
        assertEquals(
            preservedShadowRows("gen-ok", blob),
            store.rows.getValue("gen-ok"),
        )
        assertEquals(
            "not json {",
            store.quarantine.getValue("gen-corrupt").blobJson,
        )
        assertEquals(
            PreservedBlobPresenceEntity("gen-empty"),
            store.presence.getValue("gen-empty"),
        )
        // Post-drop proof surfaces each only-copy state by name.
        val post = result.postDropGate!!
        assertTrue(post.passed)
        assertEquals(listOf("gen-ok"), post.shadowOnlyGenerationIds)
        assertEquals(
            listOf("gen-corrupt"), post.quarantinedGenerationIds,
        )
        assertEquals(listOf("gen-empty"), post.emptyBlobGenerationIds)
        // Idempotent: a second drop has no blob rows to prove
        // or delete, and touches nothing.
        val rowsBefore = store.rows.toMap()
        val second = drop(store, generations)
        assertFalse(second.dropped)
        assertEquals(0, second.deletedBlobRows)
        assertEquals(rowsBefore, store.rows)
        assertEquals(1, store.quarantine.size)
        assertEquals(1, store.presence.size)
    }

    @Test
    fun `never-read generation is swept then dropped`() {
        // Pre-v7: blob present, no derived rows at all. The
        // sweep inside the drop repairs it; the blob row then
        // deletes behind the proof.
        val store = Store(blobs = mutableMapOf("gen-old" to blob))
        val result = drop(store, listOf("gen-old"))
        assertTrue(result.dropped)
        assertTrue(store.blobs.isEmpty())
        assertEquals(
            preservedShadowRows("gen-old", blob),
            store.rows.getValue("gen-old"),
        )
        assertEquals(
            listOf("gen-old"),
            result.postDropGate!!.shadowOnlyGenerationIds,
        )
    }

    @Test
    fun `one inconsistent generation refuses the whole drop`() {
        // gen-ok is in exact parity; gen-bad has an absent
        // blob beside a self-inconsistent row set (entry
        // indices start at 1) that the sweep must not clear.
        val badRows = preservedShadowRows("gen-bad", blob)
            .map { it.copy(entryIndex = it.entryIndex + 1) }
        val store = Store(
            blobs = mutableMapOf("gen-ok" to blob),
            rows = mutableMapOf(
                "gen-ok" to preservedShadowRows("gen-ok", blob),
                "gen-bad" to badRows,
            ),
        )
        val result = drop(store, listOf("gen-ok", "gen-bad"))
        assertTrue(result.refused)
        assertFalse(result.dropped)
        assertEquals(0, result.deletedBlobRows)
        assertTrue(result.droppedGenerationIds.isEmpty())
        assertTrue(
            result.gateRun.gate.blockers.all {
                it.generationId == "gen-bad"
            },
        )
        // Nothing deleted — not even the proven generation's
        // blob row — and the inconsistent rows are named, not
        // discarded.
        assertEquals(mapOf("gen-ok" to blob), store.blobs)
        assertEquals(badRows, store.rows.getValue("gen-bad"))
    }

    @Test
    fun `conflicting presence claim refuses the drop`() {
        // Absent blob, self-consistent rows, AND a presence
        // marker claiming []: the gate blocks STALE_PRESENCE,
        // so the other generation's blob row stays too.
        val store = Store(
            blobs = mutableMapOf("gen-ok" to blob),
            rows = mutableMapOf(
                "gen-ok" to preservedShadowRows("gen-ok", blob),
                "gen-clash" to preservedShadowRows("gen-clash", blob),
            ),
            presence = mutableMapOf(
                "gen-clash" to PreservedBlobPresenceEntity("gen-clash"),
            ),
        )
        val result = drop(store, listOf("gen-ok", "gen-clash"))
        assertTrue(result.refused)
        assertTrue(
            result.gateRun.gate.blockers.any {
                it.kind ==
                    PreservedBlobDropBlockerKind.STALE_PRESENCE
            },
        )
        assertTrue(
            result.gateRun.gate.blockers.all {
                it.generationId == "gen-clash"
            },
        )
        assertEquals(mapOf("gen-ok" to blob), store.blobs)
        assertEquals(1, store.presence.size)
    }

    @Test
    fun `drop plan is all generations or none`() {
        val passing = verifyPreservedBlobDropGate(
            listOf("gen-1", "gen-2"),
            mapOf("gen-2" to blob, "gen-1" to blob),
            mapOf(
                "gen-1" to preservedShadowRows("gen-1", blob),
                "gen-2" to preservedShadowRows("gen-2", blob),
            ),
        )
        assertTrue(passing.passed)
        assertEquals(
            listOf("gen-1", "gen-2"),
            preservedBlobDropPlan(
                passing, listOf("gen-2", "gen-1", "gen-2"),
            ),
        )
        val failing = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            mapOf("gen-1" to blob),
            emptyMap(),
        )
        assertFalse(failing.passed)
        assertTrue(
            preservedBlobDropPlan(failing, listOf("gen-1")).isEmpty(),
        )
    }
}
