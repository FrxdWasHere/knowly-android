package io.github.frxdwashere.knowly.core.contracts

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F-01..F-17 backup fixtures (staging fixtures/, read relative to the
 * module working dir) against backup-expectations.json semantics:
 * accept / legacy-route / reject / recomputed-preview / repair.
 */
class BackupFixtureTest {

    private fun fixture(name: String): String =
        File("../../fixtures/$name").readText(Charsets.UTF_8)

    private fun parse(name: String): BackupParseResult = BackupParser.parse(fixture(name))

    private fun codes(result: BackupParseResult): Set<String> =
        (result.report.errors + result.report.warnings).map { it.code }.toSet()

    @Test fun expectationsCoverAll17Fixtures() {
        val expectations = Json.parseToJsonElement(fixture("backup-expectations.json")).jsonObject
        assertEquals(17, expectations.size)
        val manifest = Json.parseToJsonElement(fixture("manifest.json")).jsonObject
        assertNotNull(manifest["fixtures"])
    }

    @Test fun f01FullValidAcceptsWithManifestCounts() {
        val result = parse("F-01-full-valid.json")
        assertTrue(result.report.errors.toString(), result.isValid)
        val preview = result.backup!!.preview
        assertEquals(BackupCounts(1, 9, 1, 1, 1, 1, 1, 1, 1), preview.counts)
        assertEquals("Synthetic Scholar", preview.owner)
        assertFalse(preview.manifestMismatch)
        assertEquals(
            fixture("F-01-full-valid.json").toByteArray(Charsets.UTF_8).size.toLong(),
            preview.byteSize,
        )
        assertEquals(9, result.backup.decks.single().questions.size)
        assertEquals(9, result.backup.decks.single().questions.map { it.type }.distinct().size)
    }

    @Test fun f02SignedOutMinimalAccepts() {
        val result = parse("F-02-signed-out-minimal.json")
        assertTrue(result.isValid)
        assertEquals(BackupCounts(), result.backup!!.preview.counts)
        assertEquals("", result.backup.preview.owner)
    }

    @Test fun f03EmptyLibraryProgressAccepts() {
        val result = parse("F-03-empty-library-progress.json")
        assertTrue(result.isValid)
        assertEquals(0, result.backup!!.preview.counts.decks)
        assertEquals(1, result.backup.preview.counts.sessions)
        assertNotNull(result.backup.state["progress"])
    }

    @Test fun f04LegacyV1RoutesToLegacyImport() {
        val result = parse("F-04-legacy-v1-raw-state.json")
        assertTrue(result.report.errors.toString(), result.isValid)
        assertTrue(result.backup!!.preview.legacyV1)
        assertEquals(1, result.backup.preview.version)
        assertTrue(ContractCodes.LEGACY_V1 in codes(result))
        assertEquals(1, result.backup.preview.counts.decks)
        assertEquals(9, result.backup.preview.counts.cards)
    }

    @Test fun f05CorruptRejectsTyped() {
        val result = parse("F-05-corrupt-not-json.json")
        assertFalse(result.isValid)
        assertNull(result.backup)
        assertTrue(ContractCodes.INVALID_JSON in codes(result))
    }

    @Test fun f06FutureVersionRefused() {
        val result = parse("F-06-future-version.json")
        assertFalse(result.isValid)
        assertNull(result.backup)
        assertTrue(ContractCodes.FUTURE_VERSION in codes(result))
    }

    @Test fun f07MissingVersionRefused() {
        val result = parse("F-07-missing-version.json")
        assertFalse(result.isValid)
        assertTrue(ContractCodes.MISSING_VERSION in codes(result))
    }

    @Test fun f08DamagedNotesEnvelopeRefused() {
        val result = parse("F-08-damaged-notes-envelope.json")
        assertFalse(result.isValid)
        assertTrue(ContractCodes.ENVELOPE_DAMAGED in codes(result))
    }

    @Test fun f09LyingManifestRecomputedAndFlagged() {
        val result = parse("F-09-lying-manifest.json")
        assertTrue(result.report.errors.toString(), result.isValid)
        val preview = result.backup!!.preview
        assertEquals(1, preview.counts.decks)
        assertEquals(9, preview.counts.cards)
        assertEquals("Synthetic Scholar", preview.owner)
        assertTrue(preview.manifestMismatch)
        assertTrue(ContractCodes.MANIFEST_MISMATCH in codes(result))
        assertTrue(preview.byteSize > 1_000)
    }

    @Test fun f10MissingManifestRecomputedWithWarning() {
        val result = parse("F-10-missing-manifest.json")
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(1, result.backup!!.preview.counts.decks)
        assertEquals(9, result.backup.preview.counts.cards)
        assertNull(result.backup.preview.appVersion)
        assertTrue(ContractCodes.MANIFEST_MISSING in codes(result))
    }

    @Test fun f11DamagedInternalsRepairedWithCounts() {
        val result = parse("F-11-damaged-internals-manifest.json")
        assertTrue(result.report.errors.toString(), result.isValid)
        val backup = result.backup!!
        // [null, {id only}, "garbage"] questions all dropped, deck kept.
        assertEquals(1, backup.preview.counts.decks)
        assertEquals(0, backup.preview.counts.cards)
        assertEquals(3, backup.repairs.droppedQuestions)
        // courses was a string, history null: both repaired to empty.
        assertEquals(0, backup.preview.counts.courses)
        assertEquals(0, backup.preview.counts.sessions)
        assertTrue(ContractCodes.ENTRY_DROPPED in codes(result))
        assertTrue(ContractCodes.ENTRY_REPAIRED in codes(result))
    }

    @Test fun f12PotatoStrippedEverywhere() {
        val result = parse("F-12-potato-leak.json")
        assertTrue(result.isValid)
        val backup = result.backup!!
        val settings = backup.state["settings"] as JsonObject
        assertFalse("potatoMode" in settings)
        assertTrue(backup.repairs.strippedPotatoMode >= 2)
        assertTrue(ContractCodes.POTATO_STRIPPED in codes(result))
        assertFalse(backup.localContent.toString().contains("potatoMode"))
        assertFalse(backup.state.toString().contains("potatoMode"))
    }

    @Test fun f13MediaDuplicationTopLevelWins() {
        val result = parse("F-13-media-duplication.json")
        assertTrue(result.isValid)
        val avatar = result.backup!!.avatar
        assertNotNull(avatar)
        assertTrue(avatar!!.startsWith("data:image/"))
        assertNotNull(result.backup.wallpaper)
    }

    @Test fun f14Large500Cards() {
        val result = parse("F-14-large-500-cards.json")
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(500, result.backup!!.preview.counts.cards)
        assertEquals(500, result.backup.decks.single().questions.size)
    }

    @Test fun f15HostileSanitizedNotExecuted() {
        val result = parse("F-15-hostile.json")
        assertTrue(result.report.errors.toString(), result.isValid)
        val backup = result.backup!!
        // javascript: avatar and data:text/html wallpaper dropped.
        assertNull(backup.avatar)
        assertNull(backup.wallpaper)
        assertTrue(backup.repairs.sanitizedMedia >= 2)
        assertTrue(ContractCodes.UNSAFE_MEDIA in codes(result))
        // Duplicate id + unknown type dropped; null optionals stripped.
        assertEquals(2, backup.preview.counts.cards)
        assertTrue(backup.repairs.droppedQuestions >= 1)
        // __proto__ and unknown deck fields preserved opaquely, inert.
        assertNotNull(backup.state["__proto__"])
        assertNotNull(backup.decks.single().raw["unknownFutureField"])
        // Script text survives only as inert question text data.
        assertTrue(backup.decks.single().questions.any { it.question.contains("<script>") })
    }

    @Test fun f16RoundTripMasterPreservesLearningPath() {
        val result = parse("F-16-round-trip-master.json")
        assertTrue(result.isValid)
        assertEquals(9, result.backup!!.preview.counts.cards)
        assertNotNull(result.backup.decks.single().raw["learningPath"])
        assertFalse(result.backup.preview.manifestMismatch)
    }

    @Test fun f17GarbageEntriesDroppedWithReport() {
        val result = parse("F-17-leniency-garbage-entries.json")
        assertTrue(result.report.errors.toString(), result.isValid)
        val backup = result.backup!!
        assertEquals(9, backup.preview.counts.cards)
        // notebooks [null, 42, {id}] -> 1 kept; pages [garbage, null] -> 0.
        assertEquals(1, backup.preview.counts.notebooks)
        assertEquals(0, backup.preview.counts.notebookPages)
        assertEquals(2, backup.repairs.droppedNotebooks)
        assertEquals(2, backup.repairs.droppedNotebookPages)
        // restorePoints [null, {id only}] -> 0; print page non-array dropped.
        assertEquals(0, backup.preview.counts.restorePoints)
        assertEquals(2, backup.repairs.droppedRestorePoints)
        assertEquals(0, backup.preview.counts.modulePrintPages)
        assertTrue(ContractCodes.ENTRY_DROPPED in codes(result))
    }

    @Test fun missingStateIsTypedErrorNotThrow() {
        val result = BackupParser.parse(
            """{"kind":"knowly-backup","version":2,"notes":{"notebooks":[],"pages":[]}}""",
        )
        assertFalse(result.isValid)
        assertTrue(ContractCodes.MISSING_STATE in codes(result))
    }

    @Test fun garbageInputsNeverThrow() {
        for (input in listOf("", " ", "null", "[]", "42", "\"x\"", "{", "[[[[[[[[[[")) {
            val result = BackupParser.parse(input)
            assertFalse("input=$input", result.isValid)
            assertTrue(result.report.errors.isNotEmpty())
        }
    }

    @Test fun unknownEnvelopeAndStateFieldsPreserved() {
        val result = BackupParser.parse(
            """
            {"kind":"knowly-backup","version":2,"futureField":{"a":1},
             "state":{"version":9,"decks":[],"settings":{"displayName":"Ana"},
                      "futureStateField":[1,2]},
             "notes":{"notebooks":[],"pages":[]},
             "localContent":{"restorePoints":[],"modulePrintPages":{}}}
            """.trimIndent(),
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertNotNull(result.backup!!.unknownEnvelopeFields["futureField"])
        assertNotNull(result.backup.state["futureStateField"])
        assertEquals("Ana", result.backup.preview.owner)
    }

    @Test fun webManifestCardsIncludeExamGradeDeckQuestions() {
        // Web countCards counts every deck.questions entry, exam-grade
        // included. Those extract to the preserved side channel on
        // Android, so the recomputed preview must add them back or a
        // valid web backup undercounts and falsely flags mismatch.
        val result = BackupParser.parse(
            """
            {"kind":"knowly-backup","version":2,
             "manifest":{"version":2,"owner":"Ana",
               "counts":{"decks":1,"cards":3,"courses":0,"modules":0,
                         "sessions":0,"notebooks":0,"notebookPages":0,
                         "restorePoints":0,"modulePrintPages":0}},
             "state":{"version":10,"settings":{"displayName":"Ana"},
               "decks":[{"id":"d1","title":"Mixed","subject":"General",
                 "questions":[
                   {"id":"q1","type":"flashcard","question":"2+2?","answer":"4"},
                   {"id":"q2","type":"essay","question":"Discuss.","answer":"Model.",
                    "rubric":[{"criterion":"Point","points":1}],"points":1},
                   {"id":"q3","type":"computation","question":"Speed?","answer":"72",
                    "numeric":{"value":72,"tolerance":0.5},"points":1}]}]},
             "notes":{"notebooks":[],"pages":[]},
             "localContent":{"restorePoints":[],"modulePrintPages":{}}}
            """.trimIndent(),
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        val preview = result.backup!!.preview
        assertEquals(3, preview.counts.cards)
        assertFalse(preview.manifestMismatch)
        assertFalse(ContractCodes.MANIFEST_MISMATCH in codes(result))
        // Native pool is one; the other two ride the side channel.
        assertEquals(1, result.backup.decks.single().questions.size)
    }

    @Test fun unsupportedEnvelopeVersionRefusedRawLegacyStillRoutes() {
        // Web #122: knowly-backup envelope v1/1.5/0 is damaged, not a
        // legacy backup (legacy v1 is raw state, no envelope).
        for (version in listOf("1", "1.5", "0")) {
            val result = BackupParser.parse(
                """{"kind":"knowly-backup","version":$version,""" +
                    """"state":{"decks":[]},"notes":{"notebooks":[],"pages":[]}}""",
            )
            assertFalse("version=$version", result.isValid)
        }
    }
}
