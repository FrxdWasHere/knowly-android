package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabaseFactory
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobPresenceEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobQuarantineEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P3 storage split: shadow rows mirror the preserved blob
 * exactly, and preserved reads flip to rows reassembled in
 * entry-index order only under exact parity with the blob
 * (blob text exactly as stored otherwise; blob dual-written,
 * not dropped). The DAO seams that rewrite rows on every blob
 * write, prove/repair/flip on read, and sweep every generation
 * need Room, which this module's host tests do not run; these
 * tests pin the derivation, the parity/rewrite decision, the
 * reassembly + flip decision, and the all-generations backfill
 * plan those seams call, the blob transforms the import /
 * editor-save / backup-restore paths feed them, and the
 * additive migration.
 */
class PreservedShadowRowsTest {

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

    @Test
    fun `shadow rows mirror every blob entry in order`() {
        val rows = preservedShadowRows("gen-1", blob)
        val entries = Json.parseToJsonElement(blob) as JsonArray
        assertEquals(entries.size, rows.size)
        assertEquals(entries.indices.toList(), rows.map { it.entryIndex })
        assertTrue(rows.all { it.generationId == "gen-1" })
        // Raw entry JSON reassembles the blob array exactly.
        assertEquals(
            entries,
            JsonArray(rows.map { Json.parseToJsonElement(it.rawEntryJson) }),
        )
    }

    @Test
    fun `identity columns project container question type position`() {
        val rows = preservedShadowRows("gen-1", blob)
        assertEquals("deck", rows[0].containerKind)
        assertEquals("deck-1", rows[0].containerId)
        assertEquals("q-comp", rows[0].questionId)
        assertEquals("computation", rows[0].wireType)
        assertEquals(2, rows[0].authoredPosition)
        // Position mirrored inside the question object is read too.
        assertEquals(5, rows[1].authoredPosition)
        assertEquals("essay", rows[1].wireType)
        // Duplicate authored ids are mirrored, not collapsed:
        // entry_index is the row key, not the question id.
        assertEquals("q-comp", rows[2].questionId)
        assertNull(rows[2].authoredPosition)
        // Blank question id extracts as absent; type still mirrors.
        assertNull(rows[3].questionId)
        assertEquals("diagram-labelling", rows[3].wireType)
        // Malformed entries keep a row with null identity.
        for (row in rows.drop(4)) {
            assertNull(row.containerKind)
            assertNull(row.containerId)
            assertNull(row.questionId)
            assertNull(row.wireType)
            assertNull(row.authoredPosition)
        }
    }

    @Test
    fun `blank corrupt and non-array blobs derive zero rows`() {
        assertTrue(preservedShadowRows("gen-1", null).isEmpty())
        assertTrue(preservedShadowRows("gen-1", "").isEmpty())
        assertTrue(preservedShadowRows("gen-1", "  ").isEmpty())
        assertTrue(preservedShadowRows("gen-1", "not json").isEmpty())
        assertTrue(preservedShadowRows("gen-1", """{"a":1}""").isEmpty())
        assertTrue(preservedShadowRows("gen-1", "[]").isEmpty())
    }

    @Test
    fun `parity holds after import merge transform`() {
        // Import apply merges staged entries per container, then
        // upserts the merged blob through the DAO seam.
        val staged = """
            [{"container":"deck","containerId":"deck-9","position":0,
              "question":{"id":"q-new","type":"essay","question":"Why?",
              "answer":"Model"}}]
        """.trimIndent()
        val merged = mergePreservedEntries(blob, staged)
        assertParity("gen-2", merged)
    }

    @Test
    fun `parity holds after editor save transform`() {
        // Editor save replaces one container's entries, then
        // upserts the new blob through the DAO seam.
        val edited = replacePreservedEntries(
            blob,
            "deck",
            "deck-1",
            listOf(
                """{"id":"q-comp","type":"computation","question":"6 * 7?",""" +
                    """"answer":"42","numeric":{"value":42,"tolerance":0.5}}""",
            ),
        )
        assertTrue(edited != null)
        assertParity("gen-3", edited)
    }

    @Test
    fun `parity holds for a whole restored blob`() {
        // Backup restore upserts the restored blob as-is.
        assertParity("gen-4", blob)
    }

    private fun assertParity(generationId: String, blobJson: String?) {
        val rows = preservedShadowRows(generationId, blobJson)
        val entries = Json.parseToJsonElement(blobJson!!) as JsonArray
        assertEquals(entries.size, rows.size)
        assertEquals(
            entries,
            JsonArray(rows.map { Json.parseToJsonElement(it.rawEntryJson) }),
        )
    }

    @Test
    fun `parity holds for derived rows in any order`() {
        val rows = preservedShadowRows("gen-1", blob)
        assertTrue(preservedShadowsInParity("gen-1", blob, rows))
        assertTrue(
            preservedShadowsInParity("gen-1", blob, rows.reversed()),
        )
        assertNull(preservedShadowRewrite("gen-1", blob, rows))
    }

    @Test
    fun `missing rows for a pre-v7 blob rewrite from the blob`() {
        // Pre-v7 generation: blob present, no shadow rows yet.
        assertFalse(preservedShadowsInParity("gen-1", blob, emptyList()))
        assertEquals(
            preservedShadowRows("gen-1", blob),
            preservedShadowRewrite("gen-1", blob, emptyList()),
        )
    }

    @Test
    fun `same-count stale rows are not parity`() {
        // A count-only check would pass this set: same size, one
        // entry's content drifted from the blob.
        val rows = preservedShadowRows("gen-1", blob).toMutableList()
        rows[0] = rows[0].copy(rawEntryJson = """{"container":"deck"}""")
        assertFalse(preservedShadowsInParity("gen-1", blob, rows))
        assertEquals(
            preservedShadowRows("gen-1", blob),
            preservedShadowRewrite("gen-1", blob, rows),
        )
    }

    @Test
    fun `identity column drift alone is not parity`() {
        val rows = preservedShadowRows("gen-1", blob).toMutableList()
        rows[1] = rows[1].copy(wireType = "computation")
        assertFalse(preservedShadowsInParity("gen-1", blob, rows))
        assertTrue(preservedShadowRewrite("gen-1", blob, rows) != null)
    }

    @Test
    fun `stale rows beside a present empty or corrupt blob clear`() {
        val rows = preservedShadowRows("gen-1", blob)
        for (gone in listOf("", "[]", "not json")) {
            assertFalse(preservedShadowsInParity("gen-1", gone, rows))
            assertTrue(
                preservedShadowRewrite("gen-1", gone, rows)!!.isEmpty(),
            )
        }
        assertNull(preservedShadowRewrite("gen-1", "[]", emptyList()))
    }

    @Test
    fun `rows beside an absent blob are never rewritten`() {
        // Beside no blob the rows may be the pool's only copy
        // (post-drop, copy-carried): the rewrite decision
        // keeps them exactly as the quarantine/marker
        // rewrites keep their rows, self-consistent or not —
        // a self-inconsistent set is the drop gate's to name,
        // not a read's or sweep's to discard.
        val rows = preservedShadowRows("gen-1", blob)
        assertFalse(preservedShadowsInParity("gen-1", null, rows))
        assertNull(preservedShadowRewrite("gen-1", null, rows))
        assertNull(
            preservedShadowRewrite(
                "gen-1",
                null,
                rows.map { it.copy(wireType = "essay") },
            ),
        )
        // No blob and no rows: nothing to write either.
        assertTrue(preservedShadowsInParity("gen-1", null, emptyList()))
        assertNull(preservedShadowRewrite("gen-1", null, emptyList()))
    }

    @Test
    fun `rows of another generation are not parity`() {
        val rows = preservedShadowRows("gen-other", blob)
        assertFalse(preservedShadowsInParity("gen-1", blob, rows))
        assertEquals(
            preservedShadowRows("gen-1", blob),
            preservedShadowRewrite("gen-1", blob, rows),
        )
    }

    private val otherBlob = """
        [{"container":"deck","containerId":"deck-2","question":{
          "id":"q-1","type":"essay","question":"Why?",
          "answer":"Model"}}]
    """.trimIndent()

    /** In-memory apply of a plan, mirroring the DAO sweep. */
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
    fun `sweep plan covers never-read orphan and stale generations`() {
        // gen-never-read: pre-v7 blob, no rows, never read since
        // v7 — the gap backfill-on-read cannot close.
        // gen-orphan-blob: blob with no generations-table entry.
        // gen-stale: rows beside an absent blob (kept: they
        // may be the pool's only copy).
        // gen-parity: already mirrored. gen-empty: neither.
        val parityRows = preservedShadowRows("gen-parity", otherBlob)
        val staleRows = preservedShadowRows("gen-stale", otherBlob)
        val plan = preservedShadowBackfillPlan(
            generationIds = listOf(
                "gen-parity", "gen-never-read", "gen-empty",
                "gen-stale", "gen-never-read",
            ),
            preservedBlobsByGeneration = mapOf(
                "gen-never-read" to blob,
                "gen-parity" to otherBlob,
                "gen-orphan-blob" to otherBlob,
            ),
            existingRowsByGeneration = mapOf(
                "gen-parity" to parityRows,
                "gen-stale" to staleRows,
            ),
        )
        // Checked set is the sorted union of all three sources,
        // duplicates collapsed.
        assertEquals(
            listOf(
                "gen-empty", "gen-never-read", "gen-orphan-blob",
                "gen-parity", "gen-stale",
            ),
            plan.checkedGenerationIds,
        )
        // Only generations out of parity with a present blob
        // rewrite, in sorted order; gen-stale's absent-blob
        // rows are kept, not cleared.
        assertEquals(
            listOf("gen-never-read", "gen-orphan-blob"),
            plan.rewrites.keys.toList(),
        )
        assertEquals(
            preservedShadowRows("gen-never-read", blob),
            plan.rewrites["gen-never-read"],
        )
        assertEquals(
            preservedShadowRows("gen-orphan-blob", otherBlob),
            plan.rewrites["gen-orphan-blob"],
        )
        assertEquals(5, plan.report.checkedGenerations)
        assertEquals(2, plan.report.rewrittenGenerations)
        assertEquals(
            preservedShadowRows("gen-never-read", blob).size + 1,
            plan.report.rowsWritten,
        )
    }

    @Test
    fun `sweep plan is idempotent once applied`() {
        val blobs = mapOf(
            "gen-a" to blob,
            "gen-b" to otherBlob,
            // Corrupt blob derives zero rows; its stale rows
            // clear and stay cleared (blob itself untouched).
            "gen-corrupt" to "not json",
        )
        val existing = mapOf(
            "gen-b" to preservedShadowRows("gen-b", otherBlob)
                .map { it.copy(wireType = "computation") },
            "gen-corrupt" to
                preservedShadowRows("gen-corrupt", otherBlob),
        )
        val first = preservedShadowBackfillPlan(
            listOf("gen-a", "gen-b", "gen-corrupt"), blobs, existing,
        )
        assertEquals(3, first.report.rewrittenGenerations)
        assertTrue(first.rewrites.getValue("gen-corrupt").isEmpty())
        val second = preservedShadowBackfillPlan(
            listOf("gen-a", "gen-b", "gen-corrupt"),
            blobs,
            applyPlan(existing, first),
        )
        assertEquals(first.checkedGenerationIds, second.checkedGenerationIds)
        assertTrue(second.rewrites.isEmpty())
        assertEquals(0, second.report.rewrittenGenerations)
        assertEquals(0, second.report.rowsWritten)
        // Every generation with a present blob is in exact
        // parity afterwards.
        val applied = applyPlan(existing, first)
        for ((generationId, blobJson) in blobs) {
            assertTrue(
                preservedShadowsInParity(
                    generationId,
                    blobJson,
                    applied[generationId].orEmpty(),
                ),
            )
        }
    }

    @Test
    fun `sweep plan derives from blob never from existing rows`() {
        // Rows claiming content the blob does not carry lose:
        // the rewrite is a fresh derivation from the blob.
        val lyingRows = preservedShadowRows("gen-a", otherBlob)
        val plan = preservedShadowBackfillPlan(
            generationIds = listOf("gen-a"),
            preservedBlobsByGeneration = mapOf("gen-a" to blob),
            existingRowsByGeneration = mapOf("gen-a" to lyingRows),
        )
        assertEquals(
            preservedShadowRows("gen-a", blob),
            plan.rewrites["gen-a"],
        )
    }

    @Test
    fun `sweep plan restamps rows filed under another generation`() {
        val misfiled = preservedShadowRows("gen-other", otherBlob)
        val plan = preservedShadowBackfillPlan(
            generationIds = listOf("gen-a"),
            preservedBlobsByGeneration = mapOf("gen-a" to otherBlob),
            existingRowsByGeneration = mapOf("gen-a" to misfiled),
        )
        assertEquals(
            preservedShadowRows("gen-a", otherBlob),
            plan.rewrites["gen-a"],
        )
    }

    @Test
    fun `empty sweep plan checks and rewrites nothing`() {
        val plan = preservedShadowBackfillPlan(
            emptyList(), emptyMap(), emptyMap(),
        )
        assertTrue(plan.checkedGenerationIds.isEmpty())
        assertTrue(plan.rewrites.isEmpty())
        assertEquals(
            PreservedShadowBackfillReport(0, 0, 0), plan.report,
        )
    }


    @Test
    fun `flip reassembles blob entries from parity rows`() {
        val rows = preservedShadowRows("gen-1", otherBlob)
        val flipped = preservedBlobJsonFromShadowRows(
            "gen-1", otherBlob, rows,
        )
        // Entry-for-entry the blob array, compacted: the blob
        // fixture is pretty-printed, the reassembly is not.
        assertEquals(
            Json.parseToJsonElement(otherBlob),
            Json.parseToJsonElement(flipped!!),
        )
        assertEquals(
            "[{\"container\":\"deck\",\"containerId\":\"deck-2\"," +
                "\"question\":{\"id\":\"q-1\",\"type\":\"essay\"," +
                "\"question\":\"Why?\",\"answer\":\"Model\"}}]",
            flipped,
        )
        // Rows arriving out of order still reassemble in
        // entry-index order.
        val many = preservedShadowRows("gen-1", blob)
        assertEquals(
            Json.parseToJsonElement(blob),
            Json.parseToJsonElement(
                preservedBlobJsonFromShadowRows(
                    "gen-1", blob, many.reversed(),
                )!!,
            ),
        )
    }

    @Test
    fun `reassembly joins raw entry json verbatim in index order`() {
        val rows = preservedShadowRows("gen-1", blob)
        assertEquals(
            "[" + rows.joinToString(",") { it.rawEntryJson } + "]",
            reassemblePreservedBlobJson(rows.reversed()),
        )
        assertEquals("[]", reassemblePreservedBlobJson(emptyList()))
    }

    @Test
    fun `flip round-trips malformed duplicate and blank-id entries`() {
        // The fixture carries a duplicate question id, a blank
        // id, a non-entry object, and non-object junk: all of
        // it flips, nothing filtered or collapsed.
        val flipped = preservedBlobJsonFromShadowRows(
            "gen-1", blob, preservedShadowRows("gen-1", blob),
        )!!
        val entries = Json.parseToJsonElement(flipped) as JsonArray
        assertEquals(
            Json.parseToJsonElement(blob) as JsonArray, entries,
        )
        assertEquals(7, entries.size)
    }

    @Test
    fun `flip of empty array blob is empty array`() {
        assertEquals(
            "[]",
            preservedBlobJsonFromShadowRows(
                "gen-1", "[]", emptyList(),
            ),
        )
        assertEquals(
            "[]",
            preservedBlobJsonFromShadowRows(
                "gen-1", "[ ]", emptyList(),
            ),
        )
        // Stale rows beside an empty array do not flip.
        assertEquals(
            "[]",
            preservedBlobJsonFromShadowRows(
                "gen-1",
                "[]",
                preservedShadowRows("gen-1", otherBlob),
            ),
        )
    }

    @Test
    fun `gone blank and corrupt blobs fall back exactly`() {
        val stale = preservedShadowRows("gen-1", otherBlob)
        // Absent blob with no rows stays absent, never
        // invented as [].
        assertNull(
            preservedBlobJsonFromShadowRows(
                "gen-1", null, emptyList(),
            ),
        )
        // Absent blob beside a self-consistent row set: the
        // rows are the only copy and reassemble, exactly as
        // backup export synthesizes them.
        assertEquals(
            reassemblePreservedBlobJson(stale),
            preservedBlobJsonFromShadowRows("gen-1", null, stale),
        )
        // A self-inconsistent set fails closed to absent.
        assertNull(
            preservedBlobJsonFromShadowRows(
                "gen-1",
                null,
                stale.map { it.copy(wireType = "computation") },
            ),
        )
        // Blank/corrupt/non-array text returns byte-for-byte,
        // never sanitized into an empty pool.
        for (gone in listOf("", "  ", "not json", "{\"a\":1}")) {
            assertEquals(
                gone,
                preservedBlobJsonFromShadowRows(
                    "gen-1", gone, emptyList(),
                ),
            )
            assertEquals(
                gone,
                preservedBlobJsonFromShadowRows(
                    "gen-1", gone, stale,
                ),
            )
        }
    }

    @Test
    fun `stale or missing rows fall back to blob text`() {
        // Pre-v7 generation before repair: no rows, no flip.
        assertEquals(
            blob,
            preservedBlobJsonFromShadowRows(
                "gen-1", blob, emptyList(),
            ),
        )
        // Same-count content drift.
        val drifted = preservedShadowRows("gen-1", blob)
            .toMutableList()
        drifted[0] = drifted[0].copy(
            rawEntryJson = "{\"container\":\"deck\"}",
        )
        assertEquals(
            blob,
            preservedBlobJsonFromShadowRows(
                "gen-1", blob, drifted,
            ),
        )
        // A row short and a row extra both fall back.
        val rows = preservedShadowRows("gen-1", blob)
        assertEquals(
            blob,
            preservedBlobJsonFromShadowRows(
                "gen-1", blob, rows.dropLast(1),
            ),
        )
        assertEquals(
            blob,
            preservedBlobJsonFromShadowRows(
                "gen-1",
                blob,
                rows + rows.last().copy(entryIndex = rows.size),
            ),
        )
    }

    @Test
    fun `identity drift alone falls back to blob text`() {
        // Raw entry JSON identical; only projection columns (or
        // the generation stamp) drifted. Exact parity fails, so
        // the flip must not trust these rows.
        val rows = preservedShadowRows("gen-1", blob)
        val drifts = listOf(
            rows.mapIndexed { i, row ->
                if (i == 1) row.copy(wireType = "computation")
                else row
            },
            rows.mapIndexed { i, row ->
                if (i == 0) row.copy(containerId = "deck-9")
                else row
            },
            rows.mapIndexed { i, row ->
                if (i == 0) row.copy(authoredPosition = 9) else row
            },
            rows.mapIndexed { i, row ->
                if (i == 0) row.copy(questionId = null) else row
            },
            preservedShadowRows("gen-other", blob),
        )
        for (drifted in drifts) {
            assertEquals(
                blob,
                preservedBlobJsonFromShadowRows(
                    "gen-1", blob, drifted,
                ),
            )
        }
    }

    @Test
    fun `repair then flip reassembles pre-v7 and stale rows`() {
        // The DAO sequence, in memory: rewrite decision applied
        // (rows replaced), then the flip decision over the
        // stored rows. Missing and stale sets both end flipped,
        // entry-for-entry equal to the blob.
        val stale = preservedShadowRows("gen-1", otherBlob)
        for (existing in listOf(emptyList(), stale)) {
            val rewrite = preservedShadowRewrite(
                "gen-1", blob, existing,
            )
            assertTrue(rewrite != null)
            val flipped = preservedBlobJsonFromShadowRows(
                "gen-1", blob, rewrite!!,
            )
            assertEquals(
                Json.parseToJsonElement(blob),
                Json.parseToJsonElement(flipped!!),
            )
        }
        // Already in parity: no rewrite, flip reads the rows.
        val rows = preservedShadowRows("gen-1", blob)
        assertNull(preservedShadowRewrite("gen-1", blob, rows))
        assertEquals(
            reassemblePreservedBlobJson(rows),
            preservedBlobJsonFromShadowRows("gen-1", blob, rows),
        )
    }

    @Test
    fun `preserved blob key is the side channel key`() {
        assertEquals(
            "state:__knowlyPreservedExamQuestions",
            PRESERVED_BLOB_KEY,
        )
    }

    @Test
    fun `write resolution reads rows quarantine and marker`() {
        val rows = preservedShadowRows("gen-1", otherBlob)
        // Present array blob: reassembled from parity rows;
        // stale rows fall back to the blob text (the DAO seam
        // repairs them first in practice).
        assertEquals(
            PreservedPoolState.Present(
                reassemblePreservedBlobJson(rows),
            ),
            preservedPoolStateForWrite("gen-1", otherBlob, rows),
        )
        assertEquals(
            PreservedPoolState.Present(otherBlob),
            preservedPoolStateForWrite("gen-1", otherBlob, emptyList()),
        )
        // Present unrepresentable blob: verbatim, so the
        // editor-save refusal / import-merge keep rules apply.
        assertEquals(
            PreservedPoolState.Present("{not json"),
            preservedPoolStateForWrite("gen-1", "{not json", rows),
        )
        // Absent blob: rows-only pool reassembles, quarantine
        // text is verbatim, marker is [], nothing is absent.
        assertEquals(
            PreservedPoolState.Present(
                reassemblePreservedBlobJson(rows),
            ),
            preservedPoolStateForWrite("gen-1", null, rows),
        )
        assertEquals(
            PreservedPoolState.Present("{not json"),
            preservedPoolStateForWrite(
                "gen-1",
                null,
                emptyList(),
                quarantine = PreservedBlobQuarantineEntity(
                    "gen-1", "{not json", "CORRUPT",
                ),
            ),
        )
        assertEquals(
            PreservedPoolState.Present("[]"),
            preservedPoolStateForWrite(
                "gen-1",
                null,
                emptyList(),
                presence = PreservedBlobPresenceEntity("gen-1"),
            ),
        )
        assertEquals(
            PreservedPoolState.Absent,
            preservedPoolStateForWrite("gen-1", null, emptyList()),
        )
    }

    @Test
    fun `write resolution fails closed on untrusted claims`() {
        val rows = preservedShadowRows("gen-1", otherBlob)
        val quarantine = PreservedBlobQuarantineEntity(
            "gen-1", "{not json", "CORRUPT",
        )
        val marker = PreservedBlobPresenceEntity("gen-1")
        // Self-inconsistent rows beside an absent blob.
        assertEquals(
            PreservedPoolState.Untrusted(
                PreservedPoolUntrustedReason
                    .INCONSISTENT_SHADOW_ROWS,
            ),
            preservedPoolStateForWrite(
                "gen-1",
                null,
                rows.map { it.copy(entryIndex = 3) },
            ),
        )
        // Stale quarantine: reason does not match its text.
        assertEquals(
            PreservedPoolState.Untrusted(
                PreservedPoolUntrustedReason.STALE_QUARANTINE,
            ),
            preservedPoolStateForWrite(
                "gen-1",
                null,
                emptyList(),
                quarantine = quarantine.copy(reason = "BLANK"),
            ),
        )
        // Conflicting claims: quarantine or marker beside
        // rows, quarantine beside a marker, mis-stamped
        // marker. No writer may pick a side.
        for (state in listOf(
            preservedPoolStateForWrite(
                "gen-1", null, rows, quarantine = quarantine,
            ),
            preservedPoolStateForWrite(
                "gen-1", null, rows, presence = marker,
            ),
            preservedPoolStateForWrite(
                "gen-1",
                null,
                emptyList(),
                quarantine = quarantine,
                presence = marker,
            ),
            preservedPoolStateForWrite(
                "gen-1",
                null,
                emptyList(),
                presence = PreservedBlobPresenceEntity("gen-other"),
            ),
        )) {
            assertEquals(
                PreservedPoolState.Untrusted(
                    PreservedPoolUntrustedReason.CONFLICTING_CLAIMS,
                ),
                state,
            )
        }
    }

    @Test
    fun `editor and import transforms keep rows-only pools whole`() {
        // The write-path sequence over a rows-only pool: the
        // resolved base carries every container, so replacing
        // one container or merging staged entries cannot
        // clobber the others the way an absent-blob read did.
        val rows = preservedShadowRows("gen-1", blob)
        val base = (
            preservedPoolStateForWrite("gen-1", null, rows)
                as PreservedPoolState.Present
            ).json
        val edited = replacePreservedEntries(
            base,
            "deck",
            "deck-1",
            listOf(
                """{"id":"q-new","type":"essay","question":"Why?",""" +
                    """"answer":"Model"}""",
            ),
        )!!
        val editedEntries = Json.parseToJsonElement(edited) as JsonArray
        // Lesson/module/malformed entries survive the deck edit.
        assertTrue(editedEntries.size >= 5)
        assertTrue(edited.contains("lesson-1"))
        assertTrue(edited.contains("mod-1"))
        val merged = mergePreservedEntries(
            base,
            """[{"container":"deck","containerId":"deck-9",""" +
                """"question":{"id":"q-x","type":"essay",""" +
                """"question":"Why?","answer":"Model"}}]""",
        )
        assertTrue(merged.contains("deck-1"))
        assertTrue(merged.contains("deck-9"))
        assertTrue(merged.contains("lesson-1"))
    }

    @Test
    fun `pool write plan derives exactly one presence claim`() {
        // Array pool: rows only.
        val arrayPlan = preservedPoolWritePlan("gen-1", blob)
        assertEquals(
            preservedShadowRows("gen-1", blob),
            arrayPlan.rows,
        )
        assertNull(arrayPlan.quarantine)
        assertNull(arrayPlan.presence)
        // Empty array: marker only.
        val emptyPlan = preservedPoolWritePlan("gen-1", "[ ]")
        assertTrue(emptyPlan.rows.isEmpty())
        assertNull(emptyPlan.quarantine)
        assertEquals(
            PreservedBlobPresenceEntity("gen-1"),
            emptyPlan.presence,
        )
        // Unrepresentable: verbatim quarantine only, for
        // blank, corrupt, and non-array text alike.
        for (text in listOf("  ", "{not json", """{"kept":true}""")) {
            val plan = preservedPoolWritePlan("gen-1", text)
            assertTrue(plan.rows.isEmpty())
            assertEquals(
                preservedBlobQuarantineFor("gen-1", text),
                plan.quarantine,
            )
            assertNull(plan.presence)
        }
        // A plan written then resolved absent-blob round-trips
        // to the same pool state the writer started from.
        assertEquals(
            PreservedPoolState.Present(
                reassemblePreservedBlobJson(arrayPlan.rows),
            ),
            preservedPoolStateForWrite(
                "gen-1",
                null,
                arrayPlan.rows,
                arrayPlan.quarantine,
                arrayPlan.presence,
            ),
        )
    }

    @Test
    fun `migration 6 to 7 is additive shadow table only`() {
        val statements = KnowlyDatabaseFactory.MIGRATION_6_7_STATEMENTS
        assertTrue(statements.isNotEmpty())
        assertTrue(
            statements.all {
                it.startsWith("CREATE TABLE IF NOT EXISTS") ||
                    it.startsWith("CREATE INDEX IF NOT EXISTS")
            },
        )
        val joined = statements.joinToString("\n")
        assertTrue(joined.contains("`preserved_exam_question_shadows`"))
        assertTrue(
            joined.contains("PRIMARY KEY(`generation_id`, `entry_index`)"),
        )
        assertFalse(joined.contains("DROP"))
        assertFalse(joined.contains("ALTER"))
        assertFalse(joined.contains("UPDATE"))
        assertFalse(joined.contains("INSERT"))
    }
}
