package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabaseFactory
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobPresenceEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobQuarantineEntity
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Absent-vs-empty presence for the preserved blob: absent
 * and `[]` both derive zero shadow rows and no quarantine
 * row, and every pool read/count treats them identically,
 * but backup export distinguishes them (state key absent
 * vs `[]`). These tests pin the schema-v9 presence marker
 * decisions (classification, sync/sweep rewrites, copy
 * carry), their composition with the drop gate, the
 * flipped read, and backup-export synthesis, mirroring
 * the DAO seams (write/copy/prune/erase/backfill-on-read/
 * sweep/gate in Daos.kt), which need Room and are covered
 * by CI compile/instrumentation, not host tests. The blob
 * is never dropped here; representable and absent blobs
 * must behave exactly as before the marker existed.
 */
class PreservedBlobPresenceTest {

    private val arrayBlob = """
        [{"container":"deck","containerId":"deck-1","question":{
          "id":"q-1","type":"essay","question":"Why?",
          "answer":"Model"}}]
    """.trimIndent()

    private fun marker(generationId: String) =
        PreservedBlobPresenceEntity(generationId)

    @Test
    fun `classification is present empty array only`() {
        for (empty in listOf("[]", "[ ]", "[\n\t]")) {
            assertTrue(empty, preservedBlobIsPresentEmptyArray(empty))
        }
        // Absent, blank, corrupt, non-array, and non-empty
        // arrays carry presence (or absence) elsewhere:
        // shadow rows, quarantine, or absence itself.
        for (other in listOf<String?>(
            null, "", "  ", "not json {", """{"a":1}""",
            "\"text\"", "42", "null", arrayBlob, "[42]",
        )) {
            assertFalse(
                "blob <$other>",
                preservedBlobIsPresentEmptyArray(other),
            )
        }
        assertEquals(marker("gen-1"), preservedBlobPresenceFor("gen-1", "[ ]"))
        assertNull(preservedBlobPresenceFor("gen-1", arrayBlob))
        assertNull(preservedBlobPresenceFor("gen-1", "not json {"))
        assertNull(preservedBlobPresenceFor("gen-1", null))
    }

    @Test
    fun `sync rewrite stores repairs clears and never touches absent`() {
        val derived = marker("gen-1")
        // Missing marker beside []: store.
        assertEquals(
            PreservedBlobPresenceRewrite(derived),
            preservedBlobPresenceRewrite("gen-1", "[]", null),
        )
        // Exact marker already stored: no write, any
        // empty-array formatting.
        assertNull(
            preservedBlobPresenceRewrite("gen-1", "[ ]", derived),
        )
        // Mis-stamped marker beside []: repair.
        assertEquals(
            PreservedBlobPresenceRewrite(derived),
            preservedBlobPresenceRewrite(
                "gen-1", "[]", marker("gen-other"),
            ),
        )
        // Any other present blob clears a stale marker, and
        // no marker stays no marker (no write).
        for (blob in listOf(arrayBlob, "not json {", """{"a":1}""", "")) {
            assertEquals(
                blob,
                PreservedBlobPresenceRewrite(null),
                preservedBlobPresenceRewrite("gen-1", blob, derived),
            )
            assertNull(
                blob,
                preservedBlobPresenceRewrite("gen-1", blob, null),
            )
        }
        // Absent blob: never rewrite — an existing marker
        // may be the post-drop [] proof.
        assertNull(preservedBlobPresenceRewrite("gen-1", null, derived))
        assertNull(preservedBlobPresenceRewrite("gen-1", null, null))
    }

    @Test
    fun `sweep records empty presence and is idempotent`() {
        val blobs = mapOf(
            "gen-empty" to "[ ]",
            "gen-ok" to arrayBlob,
            "gen-corrupt" to "not json {",
        )
        val generations = blobs.keys + "gen-absent"
        val plan = preservedShadowBackfillPlan(
            generations,
            blobs,
            existingRowsByGeneration = mapOf(
                "gen-ok" to preservedShadowRows("gen-ok", arrayBlob),
            ),
            existingPresenceByGeneration = mapOf(
                // Stale marker beside a non-empty blob clears.
                "gen-ok" to marker("gen-ok"),
                // Absent-blob marker is kept untouched.
                "gen-absent" to marker("gen-absent"),
            ),
        )
        assertEquals(
            setOf("gen-empty", "gen-ok"),
            plan.presenceRewrites.keys,
        )
        assertEquals(marker("gen-empty"), plan.presenceRewrites["gen-empty"])
        assertNull(plan.presenceRewrites.getValue("gen-ok"))
        assertEquals(2, plan.report.presenceRewrites)

        // Apply in memory like the DAO, then a second sweep
        // rewrites nothing: rows, quarantine, or marker.
        val presenceAfter = mutableMapOf(
            "gen-ok" to marker("gen-ok"),
            "gen-absent" to marker("gen-absent"),
        )
        for ((generationId, presence) in plan.presenceRewrites) {
            if (presence == null) {
                presenceAfter.remove(generationId)
            } else {
                presenceAfter[generationId] = presence
            }
        }
        val quarantineAfter = plan.quarantineRewrites.entries
            .mapNotNull { (id, row) -> row?.let { id to it } }
            .toMap()
        val second = preservedShadowBackfillPlan(
            generations,
            blobs,
            existingRowsByGeneration = mapOf(
                "gen-ok" to preservedShadowRows("gen-ok", arrayBlob),
            ),
            existingQuarantineByGeneration = quarantineAfter,
            existingPresenceByGeneration = presenceAfter,
        )
        assertTrue(second.rewrites.isEmpty())
        assertTrue(second.quarantineRewrites.isEmpty())
        assertTrue(second.presenceRewrites.isEmpty())
        assertEquals(0, second.report.presenceRewrites)
        // The absent-blob marker survived both sweeps.
        assertEquals(marker("gen-absent"), presenceAfter["gen-absent"])
    }

    @Test
    fun `gate requires the marker for a present empty array`() {
        // Zero-row parity holds either way; only the marker
        // keeps a drop from collapsing [] into absent.
        assertTrue(preservedShadowsInParity("gen-1", "[]", emptyList()))
        for (presence in listOf(
            emptyMap(),
            mapOf("gen-1" to marker("gen-other")),
        )) {
            val report = verifyPreservedBlobDropGate(
                listOf("gen-1", "gen-absent"),
                mapOf("gen-1" to "[ ]"),
                emptyMap(),
                presenceByGeneration = presence,
            )
            assertFalse(report.passed)
            assertEquals(
                listOf(
                    PreservedBlobDropBlockerKind
                        .EMPTY_PRESENCE_NOT_RECORDED,
                ),
                report.blockers.map { it.kind },
            )
            assertEquals("gen-1", report.blockers.single().generationId)
            assertTrue(report.emptyBlobGenerationIds.isEmpty())
        }
        val proven = verifyPreservedBlobDropGate(
            listOf("gen-1", "gen-absent"),
            mapOf("gen-1" to "[ ]"),
            emptyMap(),
            presenceByGeneration = mapOf("gen-1" to marker("gen-1")),
        )
        assertTrue(proven.passed)
        assertEquals(listOf("gen-1"), proven.emptyBlobGenerationIds)
        assertEquals(0, proven.checkedEntries)
    }

    @Test
    fun `gate surfaces absent-blob marker and blocks stale markers`() {
        // Post-drop present-but-empty: pass, named.
        val postDrop = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            emptyMap(),
            emptyMap(),
            presenceByGeneration = mapOf("gen-1" to marker("gen-1")),
        )
        assertTrue(postDrop.passed)
        assertEquals(listOf("gen-1"), postDrop.emptyBlobGenerationIds)
        // Mis-stamped absent-blob marker cannot be trusted.
        val misStamped = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            emptyMap(),
            emptyMap(),
            presenceByGeneration = mapOf("gen-1" to marker("gen-other")),
        )
        assertFalse(misStamped.passed)
        assertEquals(
            listOf(PreservedBlobDropBlockerKind.STALE_PRESENCE),
            misStamped.blockers.map { it.kind },
        )
        // Marker beside a present non-empty blob: stale.
        val nonEmpty = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            mapOf("gen-1" to arrayBlob),
            mapOf("gen-1" to preservedShadowRows("gen-1", arrayBlob)),
            presenceByGeneration = mapOf("gen-1" to marker("gen-1")),
        )
        assertFalse(nonEmpty.passed)
        assertEquals(
            listOf(PreservedBlobDropBlockerKind.STALE_PRESENCE),
            nonEmpty.blockers.map { it.kind },
        )
        // Marker beside a quarantined unrepresentable blob:
        // stale, and only that — quarantine still proven.
        val corrupt = "not json {"
        val unrepresentable = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            mapOf("gen-1" to corrupt),
            emptyMap(),
            quarantineByGeneration = mapOf(
                "gen-1" to preservedBlobQuarantineFor("gen-1", corrupt)!!,
            ),
            presenceByGeneration = mapOf("gen-1" to marker("gen-1")),
        )
        assertFalse(unrepresentable.passed)
        assertEquals(
            listOf(PreservedBlobDropBlockerKind.STALE_PRESENCE),
            unrepresentable.blockers.map { it.kind },
        )
        assertEquals(
            listOf("gen-1"),
            unrepresentable.quarantinedGenerationIds,
        )
        // Marker + quarantine both claiming an absent blob:
        // conflicting claims block; quarantine is surfaced.
        val conflict = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            emptyMap(),
            emptyMap(),
            quarantineByGeneration = mapOf(
                "gen-1" to PreservedBlobQuarantineEntity(
                    "gen-1", corrupt, "CORRUPT",
                ),
            ),
            presenceByGeneration = mapOf("gen-1" to marker("gen-1")),
        )
        assertFalse(conflict.passed)
        assertEquals(
            listOf(PreservedBlobDropBlockerKind.STALE_PRESENCE),
            conflict.blockers.map { it.kind },
        )
        assertEquals(listOf("gen-1"), conflict.quarantinedGenerationIds)
        assertTrue(conflict.emptyBlobGenerationIds.isEmpty())
        // Marker + rows claiming a non-empty pool beside an
        // absent blob: stale marker, extra rows named too.
        val rowsConflict = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            emptyMap(),
            mapOf("gen-1" to preservedShadowRows("gen-1", arrayBlob)),
            presenceByGeneration = mapOf("gen-1" to marker("gen-1")),
        )
        assertFalse(rowsConflict.passed)
        assertEquals(
            setOf(
                PreservedBlobDropBlockerKind.STALE_PRESENCE,
                PreservedBlobDropBlockerKind.EXTRA_SHADOW_ROW,
            ),
            rowsConflict.blockers.map { it.kind }.toSet(),
        )
        // Orphan marker (no generations-table entry) is
        // checked and surfaced like orphan blobs/rows.
        val orphan = verifyPreservedBlobDropGate(
            listOf("gen-known"),
            emptyMap(),
            emptyMap(),
            presenceByGeneration = mapOf(
                "gen-orphan" to marker("gen-orphan"),
            ),
        )
        assertTrue(orphan.passed)
        assertEquals(listOf("gen-orphan"), orphan.orphanGenerationIds)
        assertEquals(listOf("gen-orphan"), orphan.emptyBlobGenerationIds)
    }

    @Test
    fun `flipped read recovers empty array from the marker only`() {
        // Absent + marker + nothing else: present-but-empty.
        assertEquals(
            "[]",
            preservedBlobJsonFromShadowRows(
                "gen-1", null, emptyList(),
                presence = marker("gen-1"),
            ),
        )
        // Absent with no marker stays absent; a mis-stamped
        // marker proves nothing.
        assertNull(
            preservedBlobJsonFromShadowRows("gen-1", null, emptyList()),
        )
        assertNull(
            preservedBlobJsonFromShadowRows(
                "gen-1", null, emptyList(),
                presence = marker("gen-other"),
            ),
        )
        // Rows beside the marker claim a non-empty pool and
        // win over it, exactly as in backup export: the
        // marker is the conflicting claim (the gate blocks
        // it as STALE_PRESENCE), never a reason to hide the
        // rows-only pool behind [] or absent.
        assertEquals(
            reassemblePreservedBlobJson(
                preservedShadowRows("gen-1", arrayBlob),
            ),
            preservedBlobJsonFromShadowRows(
                "gen-1", null,
                preservedShadowRows("gen-1", arrayBlob),
                presence = marker("gen-1"),
            ),
        )
        // Quarantine text wins over a conflicting marker.
        assertEquals(
            "not json {",
            preservedBlobJsonFromShadowRows(
                "gen-1", null, emptyList(),
                quarantine = PreservedBlobQuarantineEntity(
                    "gen-1", "not json {", "CORRUPT",
                ),
                presence = marker("gen-1"),
            ),
        )
        // A present blob always wins over its marker.
        assertEquals(
            "[ ]",
            preservedBlobJsonFromShadowRows(
                "gen-1", "[ ]",
                preservedShadowRows("gen-1", arrayBlob),
                presence = marker("gen-1"),
            ),
        )
    }

    @Test
    fun `backup export synthesizes empty array from the marker only`() {
        assertEquals(
            "[]",
            preservedBackupExportBlobJson(
                "gen-1", null, emptyList(),
                presence = marker("gen-1"),
            ),
        )
        assertNull(
            preservedBackupExportBlobJson("gen-1", null, emptyList()),
        )
        assertNull(
            preservedBackupExportBlobJson(
                "gen-1", null, emptyList(),
                presence = marker("gen-other"),
            ),
        )
        // Rows win over a conflicting marker: the non-empty
        // pool synthesizes exactly as without it.
        val rows = preservedShadowRows("gen-1", arrayBlob)
        assertEquals(
            preservedBackupExportBlobJson("gen-1", null, rows),
            preservedBackupExportBlobJson(
                "gen-1", null, rows, presence = marker("gen-1"),
            ),
        )
        // Quarantine wins over a conflicting marker.
        assertEquals(
            "not json {",
            preservedBackupExportBlobJson(
                "gen-1", null, emptyList(),
                quarantine = PreservedBlobQuarantineEntity(
                    "gen-1", "not json {", "CORRUPT",
                ),
                presence = marker("gen-1"),
            ),
        )
        // Present blobs are untouched by the marker.
        assertEquals(
            "[]",
            preservedBackupExportBlobJson(
                "gen-1", "[]", rows, presence = marker("gen-1"),
            ),
        )
        assertEquals(
            arrayBlob,
            preservedBackupExportBlobJson(
                "gen-1", arrayBlob, emptyList(),
                presence = marker("gen-1"),
            ),
        )
    }

    @Test
    fun `generation copy derives or carries the marker losslessly`() {
        // Copied empty array: derive for the target (pre-v9
        // source self-heals), ignoring any source row.
        assertEquals(
            marker("gen-to"),
            preservedBlobPresenceForCopy(
                "gen-from", "gen-to", "[ ]", null,
            ),
        )
        // Copied non-empty/unrepresentable blob: no marker,
        // even if the source had a stale one.
        for (blob in listOf(arrayBlob, "not json {")) {
            assertNull(
                blob,
                preservedBlobPresenceForCopy(
                    "gen-from", "gen-to", blob, marker("gen-from"),
                ),
            )
        }
        // No blob copied: carry the source marker row-wise,
        // re-stamped.
        assertEquals(
            marker("gen-to"),
            preservedBlobPresenceForCopy(
                "gen-from", "gen-to", null, marker("gen-from"),
            ),
        )
        assertNull(
            preservedBlobPresenceForCopy(
                "gen-from", "gen-to", null, null,
            ),
        )
        // A mis-stamped source row is not propagated.
        assertNull(
            preservedBlobPresenceForCopy(
                "gen-from", "gen-to", null, marker("gen-other"),
            ),
        )
    }

    @Test
    fun `absent and empty are equivalent for pool reads and counts`() {
        // The proof half of the audit: every pool consumer
        // parses the blob, and parse collapses absent/empty
        // to the same empty pool and zero counts. Only
        // presence-carrying surfaces (export key, flipped
        // raw text, gate surfacing) distinguish them, and
        // those are what the marker preserves.
        for (blob in listOf<String?>(null, "[]", "[ ]")) {
            assertTrue(parsePreservedExamQuestions(blob).isEmpty())
            assertTrue(
                parsePreservedExamQuestions(blob, container = "deck")
                    .isEmpty(),
            )
            assertTrue(preservedCheckpointExamCounts(blob).isEmpty())
            assertTrue(preservedShadowRows("gen-1", blob).isEmpty())
            assertNull(preservedBlobQuarantineFor("gen-1", blob))
        }
        // Write paths already collapse the distinction in
        // the present direction: an editor clear and an
        // import merge both land on a present blob, so a
        // marker derived from the written blob records the
        // result exactly.
        assertEquals(
            "[]",
            replacePreservedEntries(null, "deck", "deck-1", emptyList()),
        )
        assertEquals(
            "[]",
            replacePreservedEntries("[]", "deck", "deck-1", emptyList()),
        )
        assertEquals("[]", mergePreservedEntries(null, "[]"))
        assertEquals("[]", mergePreservedEntries("[]", "[]"))
        // KeepBoth collapses in the absent direction: an
        // empty merged pool removes the state key whether
        // mine carried [] or no key at all.
        val withEmpty = buildJsonObject {
            putJsonArray(PRESERVED_QUESTIONS_KEY) {}
        }
        val without = JsonObject(emptyMap())
        for (mine in listOf(withEmpty, without)) {
            val merged = mergeKeepBothSnapshots(mine, without, nowMs = 36L)
            assertFalse(PRESERVED_QUESTIONS_KEY in merged)
        }
    }

    @Test
    fun `migration 8 to 9 is additive presence table only`() {
        val statements = KnowlyDatabaseFactory.MIGRATION_8_9_STATEMENTS
        assertTrue(statements.isNotEmpty())
        assertTrue(
            statements.all {
                it.startsWith("CREATE TABLE IF NOT EXISTS") ||
                    it.startsWith("CREATE INDEX IF NOT EXISTS")
            },
        )
        val joined = statements.joinToString("\n")
        assertTrue(joined.contains("`preserved_blob_presence`"))
        assertTrue(joined.contains("PRIMARY KEY(`generation_id`)"))
        assertFalse(joined.contains("DROP"))
        assertFalse(joined.contains("ALTER"))
        assertFalse(joined.contains("UPDATE"))
        assertFalse(joined.contains("INSERT"))
    }
}
