package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Row-wise shadow copy in generation copy
 * ([preservedShadowRowsForCopy], wired in
 * GenerationDao.copyOpaqueBlobs): parity-proven source rows
 * are re-stamped to the target instead of re-derived from
 * the copied blob, a self-consistent row set beside an
 * absent blob is carried as the pool's only copy (like an
 * absent-blob quarantine row / presence marker), and
 * derivation from the copied blob remains only as the
 * repair for missing/stale rows beside a present blob, so
 * a pre-v7 source still self-heals. The blob is still
 * copied and dual-written, not dropped. The DAO
 * transaction wiring itself is Room-side and covered by CI
 * compile/instrumentation, not host tests; these tests pin
 * the pure decision it calls.
 */
class PreservedShadowCopyTest {

    private val blob = """
        [
          {"container":"deck","containerId":"deck-1","position":2,"question":{
            "id":"q-comp","type":"computation","question":"6 * 7?",
            "answer":"42"}},
          {"container":"lesson","containerId":"lesson-1","question":{
            "id":"q-essay","type":"essay","question":"Discuss.",
            "answer":"Model"}},
          {"container":"deck","containerId":"deck-1","question":{
            "id":"q-comp","type":"computation","question":"dup?",
            "answer":"1"}},
          {"container":"module","containerId":"mod-1","question":{
            "id":"  ","type":"diagram-labelling","question":"Label."}},
          {"nope":true},
          "junk"
        ]
    """.trimIndent()

    private fun copy(
        copiedBlobJson: String?,
        sourceRows: List<PreservedExamQuestionShadowEntity>,
    ): List<PreservedExamQuestionShadowEntity> =
        preservedShadowRowsForCopy(
            fromGenerationId = "gen-from",
            toGenerationId = "gen-to",
            copiedBlobJson = copiedBlobJson,
            sourceRows = sourceRows,
        )

    @Test
    fun `parity rows copy row-wise restamped in index order`() {
        val source = preservedShadowRows("gen-from", blob)
        // Arrival order does not matter; the copy is in
        // entry-index order, identity columns and raw JSON
        // carried exactly (malformed, duplicate-id, and
        // blank-id entries included).
        val copied = copy(blob, source.reversed())
        assertEquals(
            source.map { it.copy(generationId = "gen-to") },
            copied,
        )
        assertTrue(
            preservedShadowsInParity("gen-to", blob, copied),
        )
        // Copying the copy onward is a fixed point.
        assertEquals(
            copied.map { it.copy(generationId = "gen-from") },
            preservedShadowRowsForCopy(
                fromGenerationId = "gen-to",
                toGenerationId = "gen-from",
                copiedBlobJson = blob,
                sourceRows = copied,
            ),
        )
    }

    @Test
    fun `missing rows beside a present blob derive as before`() {
        // Pre-v7 source: blob but no shadow rows yet. The
        // candidate still self-heals by derivation.
        assertEquals(
            preservedShadowRows("gen-to", blob),
            copy(blob, emptyList()),
        )
    }

    @Test
    fun `stale or drifted rows beside a present blob derive`() {
        val source = preservedShadowRows("gen-from", blob)
        val derived = preservedShadowRows("gen-to", blob)
        // Same-count stale raw JSON.
        val stale = source.mapIndexed { index, row ->
            if (index == 0) {
                row.copy(rawEntryJson = """{"container":"deck"}""")
            } else {
                row
            }
        }
        assertEquals(derived, copy(blob, stale))
        // Identity-column drift alone.
        val drifted = source.mapIndexed { index, row ->
            if (index == 1) row.copy(questionId = "q-other") else row
        }
        assertEquals(derived, copy(blob, drifted))
        // Rows filed under another generation are not
        // trusted as this source's rows.
        val foreign = preservedShadowRows("gen-other", blob)
        assertEquals(derived, copy(blob, foreign))
        // A truncated row set derives whole, never partial.
        assertEquals(derived, copy(blob, source.dropLast(1)))
    }

    @Test
    fun `empty and unrepresentable blobs copy as zero rows`() {
        val stale = preservedShadowRows("gen-from", blob)
        for (present in listOf("[]", "[ ]", "", "  ", "{oops", "{}")) {
            assertEquals(
                "blob <$present> with no rows",
                emptyList<PreservedExamQuestionShadowEntity>(),
                copy(present, emptyList()),
            )
            // Stale rows beside a present empty or
            // unrepresentable blob never resurrect: the
            // blob superseded them (presence marker /
            // quarantine carry those states, not rows).
            assertEquals(
                "blob <$present> with stale rows",
                emptyList<PreservedExamQuestionShadowEntity>(),
                copy(present, stale),
            )
        }
    }

    @Test
    fun `absent blob carries self-consistent rows as only copy`() {
        val source = preservedShadowRows("gen-from", blob)
        val copied = copy(null, source.reversed())
        assertEquals(
            source.map { it.copy(generationId = "gen-to") },
            copied,
        )
        // The carried set is exactly what backup export
        // synthesizes the state key from beside an absent
        // blob, now under the target generation.
        assertEquals(
            reassemblePreservedBlobJson(copied),
            preservedBackupExportBlobJson(
                generationId = "gen-to",
                blobJson = null,
                rows = copied,
            ),
        )
        // Absent with no rows stays absent: zero rows, and
        // no presence is invented (that is the marker's
        // half, carried separately).
        assertEquals(
            emptyList<PreservedExamQuestionShadowEntity>(),
            copy(null, emptyList()),
        )
    }

    @Test
    fun `absent blob rejects self-inconsistent row sets`() {
        val source = preservedShadowRows("gen-from", blob)
        val rejected = listOf(
            // Corrupt raw entry JSON.
            source.mapIndexed { index, row ->
                if (index == 0) row.copy(rawEntryJson = "{oops") else row
            },
            // Non-canonical raw JSON (spacing derivation
            // would not reproduce).
            source.mapIndexed { index, row ->
                if (index == 0) {
                    row.copy(
                        rawEntryJson =
                            row.rawEntryJson.replace(":", ": "),
                    )
                } else {
                    row
                }
            },
            // Identity drift against the raw entry.
            source.mapIndexed { index, row ->
                if (index == 1) {
                    row.copy(containerId = "lesson-other")
                } else {
                    row
                }
            },
            // Gapped, duplicate, and negative indices.
            source.mapIndexed { index, row ->
                if (index == 0) row.copy(entryIndex = 99) else row
            },
            source.mapIndexed { index, row ->
                if (index == 1) row.copy(entryIndex = 0) else row
            },
            source.mapIndexed { index, row ->
                if (index == 0) row.copy(entryIndex = -1) else row
            },
            // Rows stamped for another generation.
            preservedShadowRows("gen-other", blob),
        )
        for (rows in rejected) {
            assertEquals(
                emptyList<PreservedExamQuestionShadowEntity>(),
                copy(null, rows),
            )
        }
    }

    @Test
    fun `present-blob copy always lands in parity with the blob`() {
        val source = preservedShadowRows("gen-from", blob)
        val cases: List<Pair<String, List<PreservedExamQuestionShadowEntity>>> =
            listOf(
                blob to source,
                blob to emptyList(),
                blob to source.drop(2),
                "[]" to emptyList(),
                "[]" to source,
                "{oops" to source,
                "{}" to emptyList(),
            )
        for ((present, rows) in cases) {
            val copied = copy(present, rows)
            assertTrue(
                "blob <$present>",
                preservedShadowsInParity("gen-to", present, copied),
            )
            assertTrue(copied.all { it.generationId == "gen-to" })
        }
    }
}
