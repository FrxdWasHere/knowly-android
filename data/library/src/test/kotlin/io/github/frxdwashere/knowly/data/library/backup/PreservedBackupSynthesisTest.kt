package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.contracts.BackupParser
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity
import io.github.frxdwashere.knowly.data.library.mapping.BackupExportInput
import io.github.frxdwashere.knowly.data.library.mapping.buildBackupExportText
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Backup-export synthesis from P3 shadow rows: the state key
 * export derives when the preserved blob is absent, so a
 * future blob drop cannot make preserved questions vanish
 * from backups. Synthesis is absent-blob-only — a present
 * blob (array, empty, blank, corrupt, non-array) always wins
 * verbatim, because an unrepresentable blob is the only copy
 * of whatever it carries and rows beside it are stale by
 * derivation. The Room wiring (readBackupExportInput: flip
 * for a present blob, direct synthesis for an absent one so
 * a row-read failure fails the export instead of silently
 * dropping the pool) needs Room, which host tests do not
 * run; these tests pin the pure decision it calls and the
 * synthesized text through the real backup export builder.
 */
class PreservedBackupSynthesisTest {

    private val blob = """
        [
          {"container":"deck","containerId":"deck-1","position":2,"question":{
            "id":"q-comp","type":"computation","question":"6 * 7?",
            "answer":"42","numeric":{"value":42,"tolerance":0.5},
            "__knowlyAuthoredPosition":2}},
          {"container":"lesson","containerId":"lesson-1","question":{
            "id":"  ","type":"essay","question":"Discuss.",
            "answer":"Model"}},
          {"nope":true},
          "junk"
        ]
    """.trimIndent()

    private fun rows(): List<PreservedExamQuestionShadowEntity> =
        preservedShadowRows("gen-1", blob)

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

    @Test
    fun `absent blob synthesizes entry for entry from rows`() {
        val synthesized = preservedBackupExportBlobJson(
            "gen-1", blobJson = null, rows = rows(),
        )
        // Same entries as the blob the rows mirror — malformed
        // and blank-id entries included, order by entry index
        // even when rows arrive shuffled.
        assertEquals(
            Json.parseToJsonElement(blob),
            Json.parseToJsonElement(synthesized!!),
        )
        assertEquals(
            synthesized,
            preservedBackupExportBlobJson(
                "gen-1", blobJson = null, rows = rows().reversed(),
            ),
        )
        // The synthesized pool parses sit-able exactly like the
        // blob pool (blank id minted, malformed dropped there).
        assertEquals(
            parsePreservedExamQuestions(blob).map {
                it.container to it.question.id
            },
            parsePreservedExamQuestions(synthesized).map {
                it.container to it.question.id
            },
        )
    }

    @Test
    fun `absent blob with no rows stays absent`() {
        assertNull(
            preservedBackupExportBlobJson(
                "gen-1", blobJson = null, rows = emptyList(),
            ),
        )
    }

    @Test
    fun `present array blob wins verbatim over any rows`() {
        // Drifted/extra rows never override the stored blob;
        // its exact text (formatting included) is returned.
        val drifted = rows().map {
            it.copy(containerId = "elsewhere")
        } + rows().first().copy(entryIndex = 99)
        assertEquals(
            blob,
            preservedBackupExportBlobJson("gen-1", blob, drifted),
        )
        assertEquals(
            blob,
            preservedBackupExportBlobJson("gen-1", blob, emptyList()),
        )
    }

    @Test
    fun `present empty array stays empty and rows do not resurrect`() {
        assertEquals(
            "[]",
            preservedBackupExportBlobJson("gen-1", "[]", rows()),
        )
    }

    @Test
    fun `unrepresentable blob wins verbatim and never synthesizes`() {
        // Blank/corrupt/non-array: the blob is the only copy,
        // rows beside it are stale by derivation. Synthesis
        // here would replace the preserved opaque value with
        // a possibly resurrected pool — fail closed instead.
        for (unrepresentable in listOf(
            "",
            "   ",
            "{not json",
            """{"container":"deck"}""",
            "\"a string\"",
            "42",
            "null",
        )) {
            assertEquals(
                unrepresentable,
                preservedBackupExportBlobJson(
                    "gen-1", unrepresentable, rows(),
                ),
            )
        }
    }

    @Test
    fun `absent blob with corrupt raw row synthesizes nothing`() {
        val corrupt = rows().mapIndexed { index, row ->
            if (index == 1) row.copy(rawEntryJson = "{broken") else row
        }
        assertNull(
            preservedBackupExportBlobJson("gen-1", null, corrupt),
        )
        // A raw entry that would smuggle extra array elements
        // past the join is rejected by the same parity proof.
        val smuggled = listOf(
            rows().first().copy(rawEntryJson = "1,2"),
        )
        assertNull(
            preservedBackupExportBlobJson("gen-1", null, smuggled),
        )
    }

    @Test
    fun `absent blob with broken indices synthesizes nothing`() {
        val valid = rows()
        val variants = listOf(
            // Duplicate entry index.
            valid + valid.first(),
            // Gap: index 1 missing.
            valid.filter { it.entryIndex != 1 },
            // Negative index.
            valid.mapIndexed { index, row ->
                if (index == 0) row.copy(entryIndex = -1) else row
            },
            // Shifted: no index 0.
            valid.map { it.copy(entryIndex = it.entryIndex + 1) },
        )
        for (variant in variants) {
            assertNull(
                preservedBackupExportBlobJson("gen-1", null, variant),
            )
        }
    }

    @Test
    fun `absent blob with wrong generation or drift synthesizes nothing`() {
        val valid = rows()
        assertNull(
            preservedBackupExportBlobJson(
                "gen-1",
                null,
                valid.map { it.copy(generationId = "gen-2") },
            ),
        )
        // Identity columns disagreeing with the raw entry.
        assertNull(
            preservedBackupExportBlobJson(
                "gen-1",
                null,
                valid.mapIndexed { index, row ->
                    if (index == 0) {
                        row.copy(containerId = "deck-other")
                    } else {
                        row
                    }
                },
            ),
        )
        assertNull(
            preservedBackupExportBlobJson(
                "gen-1",
                null,
                valid.mapIndexed { index, row ->
                    if (index == 0) {
                        row.copy(authoredPosition = 7)
                    } else {
                        row
                    }
                },
            ),
        )
        // Non-canonical raw text is not what the write seam
        // stores; exact parity rejects it rather than guessing.
        assertNull(
            preservedBackupExportBlobJson(
                "gen-1",
                null,
                valid.mapIndexed { index, row ->
                    if (index == 2) {
                        row.copy(rawEntryJson = "{ \"nope\" : true }")
                    } else {
                        row
                    }
                },
            ),
        )
    }

    @Test
    fun `synthesized state key exports normalized and re-parses`() {
        val synthesized = preservedBackupExportBlobJson(
            "gen-1", blobJson = null, rows = rows(),
        )!!
        val text = exportText(mapOf(PRESERVED_BLOB_KEY to synthesized))
        // Same export normalization as a stored blob: authored
        // position kept on the envelope, internal mirror never
        // reaches the backup's question objects.
        assertFalse(text.contains("__knowlyAuthoredPosition"))
        val state = exportedState(text)
        val entries = state[PRESERVED_QUESTIONS_KEY] as JsonArray
        val objects = entries.mapNotNull { it as? JsonObject }
        assertEquals(3, objects.size)
        // Malformed non-object entry kept verbatim, as with a blob.
        assertTrue(entries.any { it == JsonPrimitive("junk") })
        val deckEntry = objects.first {
            it.stringOrNull("container") == "deck"
        }
        assertEquals(
            JsonPrimitive(2),
            deckEntry[PRESERVED_POSITION_KEY],
        )
        // Blank question id minted by export normalization.
        val lessonEntry = objects.first {
            it.stringOrNull("container") == "lesson"
        }
        val lessonQuestion = lessonEntry["question"] as JsonObject
        assertFalse(
            lessonQuestion.stringOrNull("id").isNullOrBlank(),
        )
        // The backup re-parses and the pool survives restore
        // staging shape: both sit-able questions present.
        val reparsed = BackupParser.parse(text)
        assertTrue(
            reparsed.report.errors.toString(),
            reparsed.isValid,
        )
        assertEquals(
            2,
            parsePreservedExamQuestions(
                entries.toString(),
            ).size,
        )
    }

    @Test
    fun `export without blob or rows keeps state key absent`() {
        val state = exportedState(exportText(emptyMap()))
        assertFalse(PRESERVED_QUESTIONS_KEY in state)
    }

    @Test
    fun `export of unrepresentable blob is unchanged`() {
        // Non-array value preserved opaquely, exactly as before
        // synthesis existed; corrupt text still drops the key
        // rather than emitting synthesized rows in its place.
        val objectState = exportedState(
            exportText(
                mapOf(PRESERVED_BLOB_KEY to """{"kept":true}"""),
            ),
        )
        assertEquals(
            Json.parseToJsonElement("""{"kept":true}"""),
            objectState[PRESERVED_QUESTIONS_KEY],
        )
        val corruptState = exportedState(
            exportText(mapOf(PRESERVED_BLOB_KEY to "{not json")),
        )
        assertFalse(PRESERVED_QUESTIONS_KEY in corruptState)
        val emptyState = exportedState(
            exportText(mapOf(PRESERVED_BLOB_KEY to "[]")),
        )
        assertEquals(
            JsonArray(emptyList()),
            emptyState[PRESERVED_QUESTIONS_KEY],
        )
    }
}
