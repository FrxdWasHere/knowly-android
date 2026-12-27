package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.db.PreservedBlobQuarantineEntity
import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity
import io.github.frxdwashere.knowly.data.library.mapping.BackupExportInput
import io.github.frxdwashere.knowly.data.library.mapping.buildBackupExportText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Quarantine as the only copy: preserved reads and backup
 * export when the blob is absent (the post-drop state).
 * A self-consistent quarantine row is read and exported
 * verbatim, exactly as if its text were still the present
 * blob; a present blob always wins over any row; absent
 * with no row stays absent; and a stale or
 * self-inconsistent row beside an absent blob is never
 * trusted — both decisions fail closed to absent, matching
 * the drop gate's STALE_QUARANTINE semantics (export does
 * not even fall back to synthesizing shadow rows, which
 * would resurrect a pool the quarantine says was
 * unrepresentable). The Room wiring (the DAO read seam
 * passing its quarantine row into the read decision,
 * readBackupExportInput reading quarantine beside rows in
 * the absent branch) needs Room, which host tests do not
 * run; these tests pin the pure decisions it calls and
 * the exported state key through the real backup builder.
 */
class PreservedQuarantineReadExportTest {

    private val arrayBlob = """
        [{"container":"deck","containerId":"deck-1","question":{
          "id":"q-1","type":"essay","question":"Discuss.",
          "answer":"Model"}}]
    """.trimIndent()

    private fun rows(): List<PreservedExamQuestionShadowEntity> =
        preservedShadowRows("gen-1", arrayBlob)

    private fun quarantine(
        blobJson: String,
        reason: String,
        generationId: String = "gen-1",
    ): PreservedBlobQuarantineEntity =
        PreservedBlobQuarantineEntity(generationId, blobJson, reason)

    /** One self-consistent row per quarantine reason. */
    private val selfConsistent = listOf(
        quarantine("   ", "BLANK"),
        quarantine("{not json", "CORRUPT"),
        quarantine("""{"kept":true}""", "NON_ARRAY"),
        quarantine("\"a string\"", "NON_ARRAY"),
        quarantine("42", "NON_ARRAY"),
        quarantine("null", "NON_ARRAY"),
    )

    private fun read(
        blobJson: String?,
        rows: List<PreservedExamQuestionShadowEntity> = emptyList(),
        quarantine: PreservedBlobQuarantineEntity? = null,
    ): String? = preservedBlobJsonFromShadowRows(
        "gen-1", blobJson, rows, quarantine,
    )

    private fun exportDecision(
        blobJson: String?,
        rows: List<PreservedExamQuestionShadowEntity> = emptyList(),
        quarantine: PreservedBlobQuarantineEntity? = null,
    ): String? = preservedBackupExportBlobJson(
        "gen-1", blobJson, rows, quarantine,
    )

    private fun exportText(opaqueBlobs: Map<String, String>): String =
        buildBackupExportText(
            BackupExportInput(
                decks = emptyList(),
                progress = Progress(),
                progressPayloadJson = null,
                settingsJson = null,
                opaqueBlobs = opaqueBlobs,
                historyEntryJson = emptyList(),
                appVersion = "0.1.0-dev",
                createdAtIso = "2026-12-26T00:00:00Z",
            ),
        )

    private fun exportedState(text: String): JsonObject =
        (Json.parseToJsonElement(text) as JsonObject)["state"]
            as JsonObject

    /**
     * The state key the wiring emits for one decision: the
     * blob map carries the decision text only when there is
     * one, exactly as readBackupExportInput builds it.
     */
    private fun exportedStateFor(decision: String?): JsonObject =
        exportedState(
            exportText(
                if (decision != null) {
                    mapOf(PRESERVED_BLOB_KEY to decision)
                } else {
                    emptyMap()
                },
            ),
        )

    @Test
    fun `absent blob reads self-consistent quarantine verbatim`() {
        for (row in selfConsistent) {
            // Exact text, blank whitespace and corrupt bytes
            // included — never normalized, never `[]`.
            assertEquals(row.blobJson, read(null, quarantine = row))
            assertEquals(
                row.blobJson,
                preservedBlobQuarantineTextForAbsentBlob(
                    "gen-1", null, row,
                ),
            )
        }
    }

    @Test
    fun `absent blob exports self-consistent quarantine verbatim`() {
        for (row in selfConsistent) {
            assertEquals(
                row.blobJson,
                exportDecision(null, quarantine = row),
            )
        }
    }

    @Test
    fun `quarantine wins over shadow rows beside absent blob`() {
        // Rows beside a quarantine row are extra by
        // derivation (the gate blocks them as such): neither
        // the read nor export may resurrect that pool in
        // place of the only copy of the unrepresentable text.
        val row = quarantine("""{"kept":true}""", "NON_ARRAY")
        assertEquals(row.blobJson, read(null, rows(), row))
        assertEquals(
            row.blobJson,
            exportDecision(null, rows(), row),
        )
    }

    @Test
    fun `present blob always wins over quarantine`() {
        val stale = quarantine("{not json", "CORRUPT")
        // Representable array: flips from parity rows, and
        // returns its own text without them — the stale row
        // never resurrects.
        assertEquals(
            reassemblePreservedBlobJson(rows()),
            read(arrayBlob, rows(), stale),
        )
        assertEquals(arrayBlob, read(arrayBlob, quarantine = stale))
        assertEquals(
            arrayBlob,
            exportDecision(arrayBlob, rows(), stale),
        )
        // Present empty array stays `[]`.
        assertEquals("[]", read("[]", rows(), stale))
        assertEquals("[]", exportDecision("[]", rows(), stale))
        // Present unrepresentable blob: its own text wins,
        // whether the row is its exact copy or stale text
        // from a superseded blob.
        val exact = quarantine("""{"kept":true}""", "NON_ARRAY")
        assertEquals(
            exact.blobJson,
            read(exact.blobJson, rows(), exact),
        )
        assertEquals(
            exact.blobJson,
            exportDecision(exact.blobJson, rows(), stale),
        )
        assertEquals(
            "  ",
            read("  ", quarantine = quarantine("{old", "CORRUPT")),
        )
        assertEquals(
            "{new corrupt",
            exportDecision("{new corrupt", rows(), stale),
        )
    }

    @Test
    fun `absent blob with no quarantine reads from rows only`() {
        assertNull(read(null))
        // Self-consistent rows beside an absent blob are the
        // pool's only copy (the post-drop state): the read
        // reassembles them exactly as export synthesizes.
        assertEquals(
            reassemblePreservedBlobJson(rows()),
            read(null, rows()),
        )
        assertNull(exportDecision(null))
        // Export synthesis from rows is unchanged when no
        // quarantine row claims the pool.
        assertEquals(
            reassemblePreservedBlobJson(rows()),
            exportDecision(null, rows()),
        )
        val state = exportedStateFor(exportDecision(null))
        assertFalse(PRESERVED_QUESTIONS_KEY in state)
    }

    @Test
    fun `self-inconsistent quarantine beside absent blob fails closed`() {
        val untrusted = listOf(
            // Stamped for another generation.
            quarantine(
                "{not json", "CORRUPT", generationId = "gen-2",
            ),
            // Reason does not match its text.
            quarantine("{not json", "NON_ARRAY"),
            quarantine("""{"kept":true}""", "CORRUPT"),
            quarantine("   ", "CORRUPT"),
            // Representable text is not quarantine material,
            // whatever reason it claims.
            quarantine(arrayBlob, "NON_ARRAY"),
            quarantine("[]", "BLANK"),
            // Unknown reason name.
            quarantine("{not json", "WHATEVER"),
        )
        for (row in untrusted) {
            assertNull(read(null, quarantine = row))
            assertNull(exportDecision(null, quarantine = row))
            // Fail closed means absent, full stop: export
            // does not fall back to synthesizing the rows
            // beside an untrusted row either.
            assertNull(read(null, rows(), row))
            assertNull(exportDecision(null, rows(), row))
            val state = exportedStateFor(
                exportDecision(null, rows(), row),
            )
            assertFalse(PRESERVED_QUESTIONS_KEY in state)
        }
    }

    @Test
    fun `absent quarantine exports under state key like present blob`() {
        // Parseable non-array text is emitted opaquely under
        // state.__knowlyPreservedExamQuestions, exactly as
        // the same text exports while the blob is present.
        for (row in selfConsistent.filter {
            it.reason == "NON_ARRAY"
        }) {
            val state = exportedStateFor(
                exportDecision(null, quarantine = row),
            )
            assertEquals(
                Json.parseToJsonElement(row.blobJson),
                state[PRESERVED_QUESTIONS_KEY],
            )
        }
        // Blank/corrupt text cannot ride in a JSON document
        // verbatim: the key drops, exactly as it does for a
        // present blank/corrupt blob today — the exported
        // state is identical either way, never synthesized
        // rows in its place.
        for (row in selfConsistent.filter {
            it.reason != "NON_ARRAY"
        }) {
            val absentState = exportedStateFor(
                exportDecision(null, rows(), row),
            )
            val presentState = exportedStateFor(
                exportDecision(row.blobJson, rows(), row),
            )
            assertFalse(PRESERVED_QUESTIONS_KEY in absentState)
            assertEquals(presentState, absentState)
        }
        // And the non-array shapes match present-blob export
        // state-for-state too.
        for (row in selfConsistent) {
            assertEquals(
                exportedStateFor(
                    exportDecision(row.blobJson, rows(), row),
                ),
                exportedStateFor(
                    exportDecision(null, rows(), row),
                ),
            )
        }
    }

    @Test
    fun `absent quarantine read parses like the present blob did`() {
        // Whatever a reader made of the unrepresentable blob
        // (an empty pool), it makes of the quarantine text:
        // finding the only copy changes no parse outcome,
        // only that the text itself survives the read.
        for (row in selfConsistent) {
            assertEquals(
                parsePreservedExamQuestions(row.blobJson),
                parsePreservedExamQuestions(
                    read(null, quarantine = row),
                ),
            )
            assertEquals(
                emptyList<PreservedExamQuestion>(),
                parsePreservedExamQuestions(
                    read(null, quarantine = row),
                ),
            )
        }
        // The empty-array presence distinction is untouched:
        // a present `[]` is not an absent blob, quarantine
        // or not.
        assertEquals(
            JsonArray(emptyList()),
            exportedStateFor(
                exportDecision(
                    "[]",
                    quarantine = quarantine("{x", "CORRUPT"),
                ),
            )[PRESERVED_QUESTIONS_KEY],
        )
        assertEquals(
            JsonPrimitive("a string"),
            exportedStateFor(
                exportDecision(
                    null,
                    quarantine = quarantine(
                        "\"a string\"", "NON_ARRAY",
                    ),
                ),
            )[PRESERVED_QUESTIONS_KEY],
        )
    }
}
