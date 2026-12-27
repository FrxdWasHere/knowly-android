package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.PreservedBlobPresenceEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Blob-drop gate: the proof that must pass before the
 * preserved blob and its dual-write can be dropped. These
 * tests pin the pure verification
 * ([verifyPreservedBlobDropGate]) and its composition with
 * the all-generations backfill sweep, mirroring the DAO seam
 * (SettingsDao.runPreservedBlobDropGate), which needs Room
 * and is covered by CI compile/instrumentation, not host
 * tests. The load-bearing case is the one parity alone
 * misses: a corrupt/non-array/blank blob derives zero rows,
 * so it is "in parity" with zero rows while the blob text is
 * still the only copy — the gate must fail there unless an
 * exact quarantine copy is proven (see
 * PreservedBlobQuarantineTest), name the generation either
 * way, and leave the blob untouched.
 */
class PreservedBlobDropGateTest {

    private val blob = """
        [
          {"container":"deck","containerId":"deck-1","position":2,"question":{
            "id":"q-comp","type":"computation","question":"6 * 7?",
            "answer":"42","numeric":{"value":42,"tolerance":0.5}}},
          {"container":"lesson","containerId":"lesson-1","question":{
            "id":"q-essay","type":"essay","question":"Discuss.",
            "answer":"Model","__knowlyAuthoredPosition":5}},
          {"container":"deck","containerId":"deck-1","question":{
            "id":"q-comp","type":"computation","question":"dup?",
            "answer":"1","numeric":{"value":1}}},
          {"container":"module","containerId":"mod-1","question":{
            "id":"  ","type":"diagram-labelling","question":"Label."}},
          {"nope":true},
          "junk",
          42
        ]
    """.trimIndent()

    private val otherBlob = """
        [{"container":"assessment","containerId":"assess-1","question":{
          "id":"q-1","type":"essay","question":"Why?",
          "answer":"Model"}}]
    """.trimIndent()

    /** In-memory apply of a sweep plan, mirroring the DAO. */
    private fun applyPlan(
        existing: Map<String, List<PreservedExamQuestionShadowEntity>>,
        plan: PreservedShadowBackfillPlan,
    ): Map<String, List<PreservedExamQuestionShadowEntity>> {
        val next = existing.toMutableMap()
        for ((generationId, rows) in plan.rewrites) {
            if (rows.isEmpty()) {
                next.remove(generationId)
            } else {
                next[generationId] = rows
            }
        }
        return next
    }

    @Test
    fun `gate passes when parity holds for every generation`() {
        val report = verifyPreservedBlobDropGate(
            generationIds = listOf("gen-1", "gen-2", "gen-empty"),
            preservedBlobsByGeneration = mapOf(
                "gen-1" to blob,
                "gen-2" to otherBlob,
            ),
            existingRowsByGeneration = mapOf(
                "gen-1" to preservedShadowRows("gen-1", blob),
                "gen-2" to preservedShadowRows("gen-2", otherBlob),
            ),
        )
        assertTrue(report.passed)
        assertTrue(report.blockers.isEmpty())
        assertEquals(
            listOf("gen-1", "gen-2", "gen-empty"),
            report.checkedGenerationIds,
        )
        // Malformed, duplicate-id, and blank-id entries are
        // checked entries too: they mirror as rows.
        assertEquals(8, report.checkedEntries)
        // Every named container, sorted; malformed entries
        // name no container.
        assertEquals(
            listOf(
                PreservedBlobDropContainer("gen-1", "deck", "deck-1"),
                PreservedBlobDropContainer(
                    "gen-1", "lesson", "lesson-1",
                ),
                PreservedBlobDropContainer("gen-1", "module", "mod-1"),
                PreservedBlobDropContainer(
                    "gen-2", "assessment", "assess-1",
                ),
            ),
            report.checkedContainers,
        )
        assertTrue(report.emptyBlobGenerationIds.isEmpty())
        assertTrue(report.orphanGenerationIds.isEmpty())
    }

    @Test
    fun `missing shadow rows fail and name their containers`() {
        // Pre-v7 generation: blob present, no rows yet, beside
        // a generation already in parity.
        val report = verifyPreservedBlobDropGate(
            generationIds = listOf("gen-old", "gen-ok"),
            preservedBlobsByGeneration = mapOf(
                "gen-old" to blob,
                "gen-ok" to otherBlob,
            ),
            existingRowsByGeneration = mapOf(
                "gen-ok" to preservedShadowRows("gen-ok", otherBlob),
            ),
        )
        assertFalse(report.passed)
        assertEquals(7, report.blockers.size)
        assertTrue(
            report.blockers.all {
                it.generationId == "gen-old" &&
                    it.kind ==
                    PreservedBlobDropBlockerKind.MISSING_SHADOW_ROW
            },
        )
        assertEquals(
            "deck" to "deck-1",
            report.blockers[0].containerKind to
                report.blockers[0].containerId,
        )
        assertEquals("q-comp", report.blockers[0].questionId)
        assertEquals(
            "lesson" to "lesson-1",
            report.blockers[1].containerKind to
                report.blockers[1].containerId,
        )
    }

    @Test
    fun `stale shadow row fails and names its container`() {
        val rows = preservedShadowRows("gen-1", blob).toMutableList()
        rows[1] = rows[1].copy(
            rawEntryJson = """{"container":"lesson"}""",
        )
        val report = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            mapOf("gen-1" to blob),
            mapOf("gen-1" to rows),
        )
        assertFalse(report.passed)
        assertEquals(1, report.blockers.size)
        val blocker = report.blockers.single()
        assertEquals(
            PreservedBlobDropBlockerKind.STALE_SHADOW_ROW,
            blocker.kind,
        )
        assertEquals(1, blocker.entryIndex)
        assertEquals("lesson", blocker.containerKind)
        assertEquals("lesson-1", blocker.containerId)
        assertEquals("q-essay", blocker.questionId)
        // Structural detail only: no question content leaks.
        assertFalse(blocker.detail.contains("Discuss"))
    }

    @Test
    fun `corrupt shadow row fails and names its container`() {
        val rows = preservedShadowRows("gen-1", otherBlob)
            .map { it.copy(rawEntryJson = "not json {") }
        val report = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            mapOf("gen-1" to otherBlob),
            mapOf("gen-1" to rows),
        )
        assertFalse(report.passed)
        val blocker = report.blockers.single()
        assertEquals(
            PreservedBlobDropBlockerKind.CORRUPT_SHADOW_ROW,
            blocker.kind,
        )
        assertEquals("assessment", blocker.containerKind)
        assertEquals("assess-1", blocker.containerId)
    }

    @Test
    fun `identity drift alone fails and names the columns`() {
        val rows = preservedShadowRows("gen-1", blob).toMutableList()
        rows[0] = rows[0].copy(
            containerId = "deck-9",
            authoredPosition = 9,
        )
        val report = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            mapOf("gen-1" to blob),
            mapOf("gen-1" to rows),
        )
        assertFalse(report.passed)
        val blocker = report.blockers.single()
        assertEquals(
            PreservedBlobDropBlockerKind.IDENTITY_DRIFT,
            blocker.kind,
        )
        // Named from the blob entry, not the drifted row.
        assertEquals("deck-1", blocker.containerId)
        assertTrue(blocker.detail.contains("containerId"))
        assertTrue(blocker.detail.contains("authoredPosition"))
    }

    @Test
    fun `self-consistent rows beside absent blob pass shadow-only`() {
        // The post-drop only-copy state: rows reassemble and
        // re-derive exactly, so they are checked entries,
        // surfaced by generation, not extra rows.
        val report = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            emptyMap(),
            mapOf("gen-1" to preservedShadowRows("gen-1", otherBlob)),
        )
        assertTrue(report.passed)
        assertEquals(listOf("gen-1"), report.shadowOnlyGenerationIds)
        assertEquals(1, report.checkedEntries)
        assertEquals(
            listOf(
                PreservedBlobDropContainer(
                    "gen-1", "assessment", "assess-1",
                ),
            ),
            report.checkedContainers,
        )
    }

    @Test
    fun `inconsistent rows beside absent blob fail by container`() {
        // Identity drift breaks self-consistency: the sweep
        // keeps the rows (possible only copy), the gate
        // names them instead of discarding them.
        val rows = preservedShadowRows("gen-1", otherBlob)
            .map { it.copy(wireType = "computation") }
        val report = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            emptyMap(),
            mapOf("gen-1" to rows),
        )
        assertFalse(report.passed)
        assertTrue(report.shadowOnlyGenerationIds.isEmpty())
        val blocker = report.blockers.single()
        assertEquals(
            PreservedBlobDropBlockerKind.EXTRA_SHADOW_ROW,
            blocker.kind,
        )
        assertEquals("assessment", blocker.containerKind)
        assertEquals("assess-1", blocker.containerId)
    }

    @Test
    fun `duplicate index and wrong generation rows fail`() {
        val rows = preservedShadowRows("gen-1", otherBlob)
        val duplicated = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            mapOf("gen-1" to otherBlob),
            mapOf("gen-1" to rows + rows),
        )
        assertFalse(duplicated.passed)
        assertEquals(
            listOf(
                PreservedBlobDropBlockerKind.DUPLICATE_ENTRY_INDEX,
            ),
            duplicated.blockers.map { it.kind },
        )
        val misfiled = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            mapOf("gen-1" to otherBlob),
            mapOf(
                "gen-1" to preservedShadowRows("gen-other", otherBlob),
            ),
        )
        assertFalse(misfiled.passed)
        assertEquals(
            listOf(PreservedBlobDropBlockerKind.WRONG_GENERATION),
            misfiled.blockers.map { it.kind },
        )
        assertTrue(
            misfiled.blockers.single().detail.contains("gen-other"),
        )
    }

    @Test
    fun `unrepresentable blobs fail even at zero-row parity`() {
        // The case parity alone misses: each of these derives
        // zero rows, so parity holds with zero rows — but the
        // blob text is the only copy and rows cannot hold it.
        for (gone in listOf("", "  ", "not json", """{"a":1}""", "42")) {
            assertTrue(
                preservedShadowsInParity("gen-1", gone, emptyList()),
            )
            val report = verifyPreservedBlobDropGate(
                listOf("gen-1"),
                mapOf("gen-1" to gone),
                emptyMap(),
            )
            assertFalse("blob <$gone> must block", report.passed)
            val blocker = report.blockers.single()
            assertEquals(
                PreservedBlobDropBlockerKind.UNREPRESENTABLE_BLOB,
                blocker.kind,
            )
            assertEquals("gen-1", blocker.generationId)
            assertNull(blocker.entryIndex)
            // The blob text itself never enters the report.
            if (gone.isNotBlank()) {
                assertFalse(blocker.detail.contains(gone))
            }
        }
    }

    @Test
    fun `empty array blob passes but its presence is surfaced`() {
        val report = verifyPreservedBlobDropGate(
            listOf("gen-empty-array", "gen-absent"),
            mapOf("gen-empty-array" to "[]"),
            emptyMap(),
            presenceByGeneration = mapOf(
                "gen-empty-array" to
                    PreservedBlobPresenceEntity("gen-empty-array"),
            ),
        )
        // No entry data is at stake and the marker records
        // the absent-vs-empty distinction export preserves,
        // so this passes — named, not silent. Without the
        // marker it blocks (see PreservedBlobPresenceTest).
        assertTrue(report.passed)
        assertEquals(
            listOf("gen-empty-array"),
            report.emptyBlobGenerationIds,
        )
        assertEquals(0, report.checkedEntries)
    }

    @Test
    fun `orphan generations are checked and surfaced`() {
        val blobs = mapOf("gen-orphan" to otherBlob)
        val parity = verifyPreservedBlobDropGate(
            listOf("gen-known"),
            blobs,
            mapOf(
                "gen-orphan" to
                    preservedShadowRows("gen-orphan", otherBlob),
            ),
        )
        assertTrue(parity.passed)
        assertEquals(listOf("gen-orphan"), parity.orphanGenerationIds)
        // Orphaned does not mean unchecked: missing rows for
        // an orphan blob still block, naming the container.
        val missing = verifyPreservedBlobDropGate(
            listOf("gen-known"),
            blobs,
            emptyMap(),
        )
        assertFalse(missing.passed)
        assertEquals(
            "assess-1",
            missing.blockers.single().containerId,
        )
    }

    @Test
    fun `sweep then verify passes and a second run is a no-op`() {
        // The DAO gate sequence in memory: sweep repairs
        // missing/stale/extra rows from the blob, then
        // verification of the re-read snapshot must pass.
        val blobs = mapOf(
            "gen-never-read" to blob,
            "gen-stale" to otherBlob,
            "gen-gone" to "[]",
        )
        val existing = mapOf(
            "gen-stale" to preservedShadowRows("gen-stale", otherBlob)
                .map { it.copy(wireType = "computation") },
            "gen-gone" to preservedShadowRows("gen-gone", otherBlob),
        )
        val generations = listOf("gen-never-read", "gen-stale", "gen-gone")
        // Before the sweep the gate fails: proof is not assumed.
        assertFalse(
            verifyPreservedBlobDropGate(
                generations, blobs, existing,
            ).passed,
        )
        val plan = preservedShadowBackfillPlan(
            generations, blobs, existing,
        )
        val repaired = applyPlan(existing, plan)
        // The sweep also records gen-gone's [] presence.
        val presence = plan.presenceRewrites.entries
            .mapNotNull { (id, marker) -> marker?.let { id to it } }
            .toMap()
        assertEquals(setOf("gen-gone"), presence.keys)
        val gate = verifyPreservedBlobDropGate(
            generations, blobs, repaired,
            presenceByGeneration = presence,
        )
        assertTrue(gate.passed)
        assertEquals(listOf("gen-gone"), gate.emptyBlobGenerationIds)
        // Idempotent: a second sweep rewrites nothing and the
        // gate passes identically.
        val secondPlan = preservedShadowBackfillPlan(
            generations, blobs, repaired,
            existingPresenceByGeneration = presence,
        )
        assertTrue(secondPlan.rewrites.isEmpty())
        assertTrue(secondPlan.presenceRewrites.isEmpty())
        assertEquals(
            gate,
            verifyPreservedBlobDropGate(
                generations, blobs, repaired,
                presenceByGeneration = presence,
            ),
        )
    }

    @Test
    fun `sweep quarantines a corrupt blob and never destroys it`() {
        val blobs = mapOf(
            "gen-corrupt" to "not json {",
            "gen-ok" to otherBlob,
        )
        val existing = mapOf(
            "gen-corrupt" to
                preservedShadowRows("gen-corrupt", otherBlob),
            "gen-ok" to preservedShadowRows("gen-ok", otherBlob),
        )
        val generations = listOf("gen-corrupt", "gen-ok")
        val plan = preservedShadowBackfillPlan(
            generations, blobs, existing,
        )
        // The sweep clears the stale rows beside the corrupt
        // blob and stores its text verbatim in quarantine;
        // the blob itself is only ever read.
        assertTrue(plan.rewrites.getValue("gen-corrupt").isEmpty())
        val quarantined =
            plan.quarantineRewrites.getValue("gen-corrupt")
        assertEquals("not json {", quarantined?.blobJson)
        assertEquals("CORRUPT", quarantined?.reason)
        // Without the quarantine copy the gate still blocks,
        // by name: clearing rows alone never made the corrupt
        // blob droppable.
        val unproven = verifyPreservedBlobDropGate(
            generations, blobs, applyPlan(existing, plan),
        )
        assertFalse(unproven.passed)
        assertEquals(
            listOf(
                PreservedBlobDropBlockerKind.UNREPRESENTABLE_BLOB,
            ),
            unproven.blockers.map { it.kind },
        )
        assertEquals(
            "gen-corrupt",
            unproven.blockers.single().generationId,
        )
        // With the exact quarantine copy proven, the gate
        // passes and names the quarantined generation: the
        // text would survive a blob drop in quarantine.
        val gate = verifyPreservedBlobDropGate(
            generations,
            blobs,
            applyPlan(existing, plan),
            mapOf("gen-corrupt" to quarantined!!),
        )
        assertTrue(gate.passed)
        assertEquals(
            listOf("gen-corrupt"),
            gate.quarantinedGenerationIds,
        )
        // Either way the blob is exactly as it was.
        assertEquals("not json {", blobs.getValue("gen-corrupt"))
        assertEquals(otherBlob, blobs.getValue("gen-ok"))
    }

    @Test
    fun `verification is deterministic under input reordering`() {
        val rows = preservedShadowRows("gen-1", blob)
        val stale = rows.toMutableList().also {
            it[0] = it[0].copy(rawEntryJson = """{"x":1}""")
        }
        val first = verifyPreservedBlobDropGate(
            listOf("gen-1", "gen-2"),
            mapOf("gen-1" to blob, "gen-2" to otherBlob),
            mapOf(
                "gen-1" to stale,
                "gen-2" to preservedShadowRows("gen-2", otherBlob),
            ),
        )
        val second = verifyPreservedBlobDropGate(
            listOf("gen-2", "gen-1", "gen-1"),
            mapOf("gen-2" to otherBlob, "gen-1" to blob),
            mapOf(
                "gen-2" to preservedShadowRows("gen-2", otherBlob),
                "gen-1" to stale.reversed(),
            ),
        )
        assertFalse(first.passed)
        assertEquals(first, second)
    }

    @Test
    fun `empty snapshot passes with nothing checked`() {
        val report = verifyPreservedBlobDropGate(
            emptyList(), emptyMap(), emptyMap(),
        )
        assertTrue(report.passed)
        assertTrue(report.checkedGenerationIds.isEmpty())
        assertTrue(report.checkedContainers.isEmpty())
        assertEquals(0, report.checkedEntries)
    }
}
