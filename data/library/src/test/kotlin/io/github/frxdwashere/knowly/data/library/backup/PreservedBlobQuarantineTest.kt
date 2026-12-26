package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabaseFactory
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobPresenceEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobQuarantineEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Quarantine of unrepresentable preserved blobs: a present
 * blank/corrupt/non-array blob derives zero shadow rows, so
 * its text is the only copy a future blob drop could lose.
 * These tests pin the pure decisions (classification,
 * verbatim derivation, sync/sweep rewrites, copy carry)
 * and their composition with the drop gate, mirroring the
 * DAO seams (write/copy/prune/erase/backfill-on-read/
 * sweep/gate in Daos.kt), which need Room and are covered
 * by CI compile/instrumentation, not host tests. The blob
 * is never dropped here; representable and absent blobs
 * must behave exactly as before quarantine existed.
 */
class PreservedBlobQuarantineTest {

    private val arrayBlob = """
        [{"container":"deck","containerId":"deck-1","question":{
          "id":"q-1","type":"essay","question":"Why?",
          "answer":"Model"}}]
    """.trimIndent()

    @Test
    fun `classification splits blank corrupt and non-array`() {
        assertEquals(
            PreservedBlobQuarantineReason.BLANK,
            preservedBlobQuarantineReason(""),
        )
        assertEquals(
            PreservedBlobQuarantineReason.BLANK,
            preservedBlobQuarantineReason("  \n\t "),
        )
        assertEquals(
            PreservedBlobQuarantineReason.CORRUPT,
            preservedBlobQuarantineReason("not json {"),
        )
        assertEquals(
            PreservedBlobQuarantineReason.CORRUPT,
            preservedBlobQuarantineReason("[{\"a\":1},]"),
        )
        for (nonArray in listOf(
            """{"a":1}""", "\"text\"", "42", "null", "true",
        )) {
            assertEquals(
                nonArray,
                PreservedBlobQuarantineReason.NON_ARRAY,
                preservedBlobQuarantineReason(nonArray),
            )
        }
        // Representable: any array, empty and malformed-entry
        // arrays included — entries mirror as shadow rows.
        for (array in listOf("[]", "[ ]", arrayBlob, "[42,\"junk\"]")) {
            assertNull(array, preservedBlobQuarantineReason(array))
        }
        // Absent is absence, never quarantined into presence.
        assertNull(preservedBlobQuarantineReason(null))
    }

    @Test
    fun `quarantine copy is the blob text verbatim`() {
        // Whitespace, key order, and corrupt bytes survive
        // exactly; nothing is normalized or re-serialized.
        for (blob in listOf(
            "   ",
            "  {\"b\":1,  \"a\" : [1,2]}  ",
            "not json {\n  \"unterminated",
            "\"café ☕\"",
        )) {
            val quarantine =
                preservedBlobQuarantineFor("gen-1", blob)!!
            assertEquals("gen-1", quarantine.generationId)
            assertEquals(blob, quarantine.blobJson)
            assertEquals(
                preservedBlobQuarantineReason(blob)!!.name,
                quarantine.reason,
            )
        }
        assertNull(preservedBlobQuarantineFor("gen-1", arrayBlob))
        assertNull(preservedBlobQuarantineFor("gen-1", "[]"))
        assertNull(preservedBlobQuarantineFor("gen-1", null))
    }

    @Test
    fun `sync rewrite stores repairs clears and never touches absent`() {
        val corrupt = "not json {"
        val derived = preservedBlobQuarantineFor("gen-1", corrupt)
        // Missing copy beside an unrepresentable blob: store.
        assertEquals(
            PreservedBlobQuarantineRewrite(derived),
            preservedBlobQuarantineRewrite("gen-1", corrupt, null),
        )
        // Exact copy already stored: no write.
        assertNull(
            preservedBlobQuarantineRewrite(
                "gen-1", corrupt, derived,
            ),
        )
        // Stale text, wrong reason, wrong generation: repair
        // to the exact derived copy.
        for (stale in listOf(
            derived!!.copy(blobJson = "older {"),
            derived.copy(reason = "BLANK"),
            derived.copy(generationId = "gen-other"),
        )) {
            assertEquals(
                PreservedBlobQuarantineRewrite(derived),
                preservedBlobQuarantineRewrite(
                    "gen-1", corrupt, stale,
                ),
            )
        }
        // Representable blob: stale quarantine clears, and
        // no quarantine stays no quarantine (no write).
        assertEquals(
            PreservedBlobQuarantineRewrite(null),
            preservedBlobQuarantineRewrite(
                "gen-1", arrayBlob, derived,
            ),
        )
        assertEquals(
            PreservedBlobQuarantineRewrite(null),
            preservedBlobQuarantineRewrite("gen-1", "[]", derived),
        )
        assertNull(
            preservedBlobQuarantineRewrite(
                "gen-1", arrayBlob, null,
            ),
        )
        // Absent blob: never rewrite — an existing row may be
        // the post-drop only copy.
        assertNull(
            preservedBlobQuarantineRewrite("gen-1", null, derived),
        )
        assertNull(
            preservedBlobQuarantineRewrite("gen-1", null, null),
        )
    }

    @Test
    fun `sweep quarantines unrepresentable and is idempotent`() {
        val blobs = mapOf(
            "gen-corrupt" to "not json {",
            "gen-nonarray" to """{"a":1}""",
            "gen-blank" to "  ",
            "gen-ok" to arrayBlob,
            "gen-empty" to "[]",
        )
        val generations = blobs.keys + "gen-absent"
        val plan = preservedShadowBackfillPlan(
            generations,
            blobs,
            existingRowsByGeneration = mapOf(
                "gen-ok" to preservedShadowRows("gen-ok", arrayBlob),
            ),
            existingQuarantineByGeneration = mapOf(
                // Stale row beside a representable blob clears.
                "gen-ok" to PreservedBlobQuarantineEntity(
                    "gen-ok", "old {", "CORRUPT",
                ),
                // Absent-blob quarantine is kept untouched.
                "gen-absent" to PreservedBlobQuarantineEntity(
                    "gen-absent", "kept {", "CORRUPT",
                ),
            ),
        )
        assertEquals(
            setOf(
                "gen-corrupt", "gen-nonarray", "gen-blank",
                "gen-ok",
            ),
            plan.quarantineRewrites.keys,
        )
        assertEquals(
            "not json {",
            plan.quarantineRewrites.getValue("gen-corrupt")
                ?.blobJson,
        )
        assertEquals(
            "NON_ARRAY",
            plan.quarantineRewrites.getValue("gen-nonarray")
                ?.reason,
        )
        assertEquals(
            "  ",
            plan.quarantineRewrites.getValue("gen-blank")
                ?.blobJson,
        )
        assertNull(plan.quarantineRewrites.getValue("gen-ok"))
        assertEquals(4, plan.report.quarantineRewrites)
        // The blob map itself is only read.
        assertEquals("not json {", blobs.getValue("gen-corrupt"))

        // Apply in memory like the DAO, then a second sweep
        // rewrites nothing: shadow or quarantine.
        val quarantineAfter = mutableMapOf(
            "gen-ok" to PreservedBlobQuarantineEntity(
                "gen-ok", "old {", "CORRUPT",
            ),
            "gen-absent" to PreservedBlobQuarantineEntity(
                "gen-absent", "kept {", "CORRUPT",
            ),
        )
        for ((generationId, quarantine) in
            plan.quarantineRewrites
        ) {
            if (quarantine == null) {
                quarantineAfter.remove(generationId)
            } else {
                quarantineAfter[generationId] = quarantine
            }
        }
        val second = preservedShadowBackfillPlan(
            generations,
            blobs,
            existingRowsByGeneration = mapOf(
                "gen-ok" to preservedShadowRows("gen-ok", arrayBlob),
            ),
            existingQuarantineByGeneration = quarantineAfter,
        )
        assertTrue(second.rewrites.isEmpty())
        assertTrue(second.quarantineRewrites.isEmpty())
        assertEquals(0, second.report.quarantineRewrites)
        // The absent-blob copy survived both sweeps.
        assertEquals(
            "kept {",
            quarantineAfter.getValue("gen-absent").blobJson,
        )
    }

    @Test
    fun `gate passes quarantined unrepresentable and names it`() {
        for (blob in listOf("", "  ", "not json {", """{"a":1}""")) {
            val report = verifyPreservedBlobDropGate(
                generationIds = listOf("gen-1", "gen-ok"),
                preservedBlobsByGeneration = mapOf(
                    "gen-1" to blob,
                    "gen-ok" to arrayBlob,
                ),
                existingRowsByGeneration = mapOf(
                    "gen-ok" to
                        preservedShadowRows("gen-ok", arrayBlob),
                ),
                quarantineByGeneration = mapOf(
                    "gen-1" to
                        preservedBlobQuarantineFor("gen-1", blob)!!,
                ),
            )
            assertTrue("blob <$blob>", report.passed)
            assertEquals(
                listOf("gen-1"),
                report.quarantinedGenerationIds,
            )
            assertTrue(report.emptyBlobGenerationIds.isEmpty())
        }
    }

    @Test
    fun `gate still blocks missing mismatched or mis-stamped quarantine`() {
        val blob = "not json {"
        val exact = preservedBlobQuarantineFor("gen-1", blob)!!
        val variants = listOf(
            emptyMap(),
            mapOf("gen-1" to exact.copy(blobJson = "other {")),
            mapOf("gen-1" to exact.copy(reason = "BLANK")),
            mapOf(
                "gen-1" to exact.copy(generationId = "gen-other"),
            ),
        )
        for (quarantine in variants) {
            val report = verifyPreservedBlobDropGate(
                listOf("gen-1"),
                mapOf("gen-1" to blob),
                emptyMap(),
                quarantine,
            )
            assertFalse(report.passed)
            assertEquals(
                listOf(
                    PreservedBlobDropBlockerKind
                        .UNREPRESENTABLE_BLOB,
                ),
                report.blockers.map { it.kind },
            )
            assertTrue(report.quarantinedGenerationIds.isEmpty())
            // Blob content never enters the report.
            assertFalse(
                report.blockers.single().detail.contains(blob),
            )
        }
        // Extra shadow rows beside a quarantined blob still
        // block on their own: quarantine excuses only the
        // unrepresentable text, not row drift.
        val drifted = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            mapOf("gen-1" to blob),
            mapOf(
                "gen-1" to preservedShadowRows("gen-1", arrayBlob),
            ),
            mapOf("gen-1" to exact),
        )
        assertFalse(drifted.passed)
        assertEquals(
            listOf(PreservedBlobDropBlockerKind.EXTRA_SHADOW_ROW),
            drifted.blockers.map { it.kind },
        )
        assertEquals(
            listOf("gen-1"),
            drifted.quarantinedGenerationIds,
        )
    }

    @Test
    fun `gate blocks stale quarantine and surfaces absent-blob copy`() {
        val stale = PreservedBlobQuarantineEntity(
            "gen-1", "old {", "CORRUPT",
        )
        // Beside a representable (or empty-array) blob the
        // quarantine holds superseded text: block.
        for (blob in listOf(arrayBlob, "[]", "[ ]")) {
            val report = verifyPreservedBlobDropGate(
                listOf("gen-1"),
                mapOf("gen-1" to blob),
                mapOf(
                    "gen-1" to
                        preservedShadowRows("gen-1", blob),
                ),
                mapOf("gen-1" to stale),
                // Empty-array variants carry their marker, so
                // the only blocker is the stale quarantine.
                presenceByGeneration =
                    if (preservedBlobIsPresentEmptyArray(blob)) {
                        mapOf(
                            "gen-1" to
                                PreservedBlobPresenceEntity("gen-1"),
                        )
                    } else {
                        emptyMap()
                    },
            )
            assertFalse(blob, report.passed)
            assertEquals(
                listOf(
                    PreservedBlobDropBlockerKind.STALE_QUARANTINE,
                ),
                report.blockers.map { it.kind },
            )
        }
        // Beside an absent blob a self-consistent copy is
        // the post-drop only copy: pass, named.
        val postDrop = verifyPreservedBlobDropGate(
            listOf("gen-1"),
            emptyMap(),
            emptyMap(),
            mapOf("gen-1" to stale),
        )
        assertTrue(postDrop.passed)
        assertEquals(
            listOf("gen-1"),
            postDrop.quarantinedGenerationIds,
        )
        // Self-inconsistent absent-blob copies block: array
        // text, wrong reason, wrong generation stamp.
        for (bad in listOf(
            stale.copy(blobJson = "[]", reason = "CORRUPT"),
            stale.copy(reason = "NON_ARRAY"),
            stale.copy(generationId = "gen-other"),
        )) {
            val report = verifyPreservedBlobDropGate(
                listOf("gen-1"),
                emptyMap(),
                emptyMap(),
                mapOf("gen-1" to bad),
            )
            assertFalse(report.passed)
            assertEquals(
                listOf(
                    PreservedBlobDropBlockerKind.STALE_QUARANTINE,
                ),
                report.blockers.map { it.kind },
            )
        }
        // Orphan quarantine (no generations-table entry) is
        // checked and surfaced like orphan blobs/rows.
        val orphan = verifyPreservedBlobDropGate(
            listOf("gen-known"),
            emptyMap(),
            emptyMap(),
            mapOf("gen-orphan" to stale.copy(
                generationId = "gen-orphan",
            )),
        )
        assertTrue(orphan.passed)
        assertEquals(listOf("gen-orphan"), orphan.orphanGenerationIds)
        assertEquals(
            listOf("gen-orphan"),
            orphan.quarantinedGenerationIds,
        )
    }

    @Test
    fun `representable and absent blobs unchanged sans quarantine`() {
        val report = verifyPreservedBlobDropGate(
            generationIds = listOf("gen-ok", "gen-empty", "gen-absent"),
            preservedBlobsByGeneration = mapOf(
                "gen-ok" to arrayBlob,
                "gen-empty" to "[ ]",
            ),
            existingRowsByGeneration = mapOf(
                "gen-ok" to preservedShadowRows("gen-ok", arrayBlob),
            ),
            presenceByGeneration = mapOf(
                "gen-empty" to
                    PreservedBlobPresenceEntity("gen-empty"),
            ),
        )
        assertTrue(report.passed)
        assertEquals(listOf("gen-empty"), report.emptyBlobGenerationIds)
        assertTrue(report.quarantinedGenerationIds.isEmpty())
        // Backup export decision is untouched: present blob
        // wins verbatim, absent stays absent.
        assertEquals(
            "not json {",
            preservedBackupExportBlobJson(
                "gen-1", "not json {", emptyList(),
            ),
        )
        assertNull(
            preservedBackupExportBlobJson(
                "gen-1", null, emptyList(),
            ),
        )
    }

    @Test
    fun `generation copy derives or carries quarantine losslessly`() {
        val source = PreservedBlobQuarantineEntity(
            "gen-from", "not json {", "CORRUPT",
        )
        // Copied unrepresentable blob: derive for the target
        // (pre-v8 source self-heals), ignoring any source row.
        assertEquals(
            PreservedBlobQuarantineEntity(
                "gen-to", """{"a":1}""", "NON_ARRAY",
            ),
            preservedBlobQuarantineForCopy(
                "gen-from", "gen-to", """{"a":1}""", source,
            ),
        )
        // Copied representable blob: no quarantine, even if
        // the source had a stale row.
        assertNull(
            preservedBlobQuarantineForCopy(
                "gen-from", "gen-to", arrayBlob, source,
            ),
        )
        // No blob copied: carry the source copy row-wise,
        // re-stamped, text verbatim.
        assertEquals(
            source.copy(generationId = "gen-to"),
            preservedBlobQuarantineForCopy(
                "gen-from", "gen-to", null, source,
            ),
        )
        assertNull(
            preservedBlobQuarantineForCopy(
                "gen-from", "gen-to", null, null,
            ),
        )
        // Mis-stamped or self-inconsistent source rows are
        // not propagated.
        assertNull(
            preservedBlobQuarantineForCopy(
                "gen-from",
                "gen-to",
                null,
                source.copy(generationId = "gen-other"),
            ),
        )
        assertNull(
            preservedBlobQuarantineForCopy(
                "gen-from",
                "gen-to",
                null,
                source.copy(reason = "BLANK"),
            ),
        )
    }

    @Test
    fun `migration 7 to 8 is additive quarantine table only`() {
        val statements = KnowlyDatabaseFactory.MIGRATION_7_8_STATEMENTS
        assertTrue(statements.isNotEmpty())
        assertTrue(
            statements.all {
                it.startsWith("CREATE TABLE IF NOT EXISTS") ||
                    it.startsWith("CREATE INDEX IF NOT EXISTS")
            },
        )
        val joined = statements.joinToString("\n")
        assertTrue(joined.contains("`preserved_blob_quarantine`"))
        assertTrue(
            joined.contains("PRIMARY KEY(`generation_id`)"),
        )
        assertFalse(joined.contains("DROP"))
        assertFalse(joined.contains("ALTER"))
        assertFalse(joined.contains("UPDATE"))
        assertFalse(joined.contains("INSERT"))
    }
}
