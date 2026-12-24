package io.github.frxdwashere.knowly.feature.home.importexport

import io.github.frxdwashere.knowly.core.contracts.RepairSummary
import io.github.frxdwashere.knowly.core.contracts.ValidationError
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportExportHelpersTest {

    @Test fun sizeCapCheckUsesKnownSizeOnly() {
        assertFalse(exceedsImportCap(null))
        assertFalse(exceedsImportCap(0))
        assertFalse(exceedsImportCap(MAX_IMPORT_BYTES))
        assertTrue(exceedsImportCap(MAX_IMPORT_BYTES + 1))
    }

    @Test fun byteSizeFormatsForPreviewSummary() {
        assertEquals("512 B", formatImportByteSize(512))
        assertEquals("1 KB", formatImportByteSize(1024))
        assertEquals("12.4 KB", formatImportByteSize(12_700))
        assertEquals("64 MB", formatImportByteSize(MAX_IMPORT_BYTES))
    }

    @Test fun readTextCappedReadsUtf8() {
        val bytes = "{\"title\":\"Kumusta, mundo\"}".toByteArray(Charsets.UTF_8)
        val result = readTextCapped(ByteArrayInputStream(bytes))
        assertEquals(
            ImportReadResult.Ok("{\"title\":\"Kumusta, mundo\"}", bytes.size.toLong()),
            result,
        )
    }

    @Test fun readTextCappedAbortsOverCap() {
        val bytes = ByteArray(1025) { 'a'.code.toByte() }
        assertEquals(
            ImportReadResult.TooLarge,
            readTextCapped(ByteArrayInputStream(bytes), maxBytes = 1024),
        )
        // Exactly at the cap is allowed.
        val exact = ByteArray(1024) { 'a'.code.toByte() }
        assertTrue(readTextCapped(ByteArrayInputStream(exact), maxBytes = 1024)
            is ImportReadResult.Ok)
    }

    @Test fun readTextCappedTreatsEmptyAndBlankAsEmpty() {
        assertEquals(
            ImportReadResult.Empty,
            readTextCapped(ByteArrayInputStream(ByteArray(0))),
        )
        assertEquals(
            ImportReadResult.Empty,
            readTextCapped(ByteArrayInputStream("  \n\t ".toByteArray(Charsets.UTF_8))),
        )
    }

    @Test fun issueLineCarriesCodePathAndMessage() {
        assertEquals(
            "missing_field · $.decks[0].title — Title is required",
            formatIssueLine("missing_field", "$.decks[0].title", "Title is required"),
        )
        assertEquals("Only a message", formatIssueLine("", " ", "Only a message"))
        assertEquals(
            "bad_json — Not JSON",
            formatIssueLine("bad_json", "", "Not JSON"),
        )
    }

    @Test fun formatImportIssuesCopiesEveryIssueWebStyle() {
        assertEquals(
            "ERRORS (2)\n- a\n- b\n\nWARNINGS (1)\n- c",
            formatImportIssues(listOf("a", "b"), listOf("c")),
        )
        assertEquals(
            "WARNINGS (1)\n- c",
            formatImportIssues(emptyList(), listOf("c")),
        )
        assertEquals("", formatImportIssues(emptyList(), emptyList()))
    }

    @Test fun repairLinesKeepNonZeroInStableOrder() {
        val lines = repairLines(
            RepairSummary(
                droppedDecks = 2,
                droppedQuestions = 0,
                repairedEntries = 5,
                strippedPotatoMode = 1,
                sanitizedMedia = 3,
            ),
        )
        assertEquals(
            listOf(
                RepairLine(RepairKind.DROPPED_DECKS, 2),
                RepairLine(RepairKind.REPAIRED_ENTRIES, 5),
                RepairLine(RepairKind.STRIPPED_POTATO_MODE, 1),
                RepairLine(RepairKind.SANITIZED_MEDIA, 3),
            ),
            lines,
        )
        assertEquals(emptyList<RepairLine>(), repairLines(null))
        assertEquals(emptyList<RepairLine>(), repairLines(RepairSummary()))
    }

    @Test fun summarizePreviewCarriesCountsDuplicatesAndConfirmGate() {
        val preview = ImportPreview(
            id = "p1",
            kind = ImportSourceKind.BACKUP_V2,
            title = "My backup",
            deckCount = 4,
            questionCount = 120,
            duplicateDeckIds = listOf("deck-a", "deck-b"),
            report = ValidationReport(
                warnings = listOf(ValidationError("w", "$.x", "Careful")),
            ),
            repairs = RepairSummary(droppedQuestions = 1, repairedEntries = 2),
            replacesLibrary = true,
        )
        val summary = summarizePreview(preview)
        assertEquals(ImportSourceKind.BACKUP_V2, summary.kind)
        assertEquals(4, summary.deckCount)
        assertEquals(120, summary.questionCount)
        assertEquals(listOf("deck-a", "deck-b"), summary.duplicateDeckIds)
        assertTrue(summary.replacesLibrary)
        assertEquals(0, summary.errorCount)
        assertEquals(1, summary.warningCount)
        assertEquals(3, summary.totalRepairs)
        assertTrue(summary.canConfirm)
    }

    @Test fun summarizePreviewBlocksConfirmOnErrorsAndUnknownKind() {
        val withError = ImportPreview(
            id = "p2",
            kind = ImportSourceKind.DECK_JSON,
            title = "Broken",
            report = ValidationReport(
                errors = listOf(ValidationError("e", "$", "Broken")),
            ),
        )
        assertFalse(summarizePreview(withError).canConfirm)
        val unknown = ImportPreview(id = "p3", kind = ImportSourceKind.UNKNOWN, title = "?")
        assertFalse(summarizePreview(unknown).canConfirm)
    }

    @Test fun visibleDuplicatesCollapsesOverflow() {
        val ids = (1..25).map { "deck-$it" }
        val (visible, overflow) = visibleDuplicates(ids, max = 20)
        assertEquals(20, visible.size)
        assertEquals("deck-1", visible.first())
        assertEquals(5, overflow)
        assertEquals(listOf("a") to 0, visibleDuplicates(listOf("a"), max = 20))
    }

    @Test fun ensureJsonFileNameSanitizesAndSuffixes() {
        assertEquals("knowly-backup.json", ensureJsonFileName(null))
        assertEquals("knowly-backup.json", ensureJsonFileName("  "))
        assertEquals("knowly-backup.json", ensureJsonFileName(".json"))
        assertEquals("backup.json", ensureJsonFileName("backup"))
        assertEquals("backup.JSON", ensureJsonFileName("backup.JSON"))
        assertEquals("a-b-c.json", ensureJsonFileName("a/b\\c"))
    }

    @Test fun shareTextSizeGuard() {
        assertFalse(isTooLargeForTextShare(MAX_SHARE_TEXT_CHARS))
        assertTrue(isTooLargeForTextShare(MAX_SHARE_TEXT_CHARS + 1))
    }

    @Test fun outcomeSummaryRoundTripsThroughSaveableEncoding() {
        val summary = ImportOutcome(
            success = false,
            addedDecks = 1,
            replacedDecks = 2,
            addedQuestions = 30,
            problems = listOf("Deck x: bad | pipe", "Path $.a — broken: yes"),
        ).toSummary()
        assertEquals(summary, decodeOutcomeSummary(encodeOutcomeSummary(summary)))
        val clean = OutcomeSummary(true, 3, 0, 60, emptyList())
        assertEquals(clean, decodeOutcomeSummary(encodeOutcomeSummary(clean)))
    }

    @Test fun decodeOutcomeSummaryRejectsGarbage() {
        assertNull(decodeOutcomeSummary(null))
        assertNull(decodeOutcomeSummary(""))
        assertNull(decodeOutcomeSummary("not an outcome"))
        assertNull(decodeOutcomeSummary("v2\u001F1\u001F0\u001F0\u001F0\u001F"))
        assertNull(decodeOutcomeSummary("v1\u001F1\u001Fx\u001F0\u001F0\u001F"))
    }

    // -- Wave 4 H9/H11 confirm gating -------------------------------------

    private fun summary(
        replacesLibrary: Boolean = false,
        warningCount: Int = 0,
        repairs: List<RepairLine> = emptyList(),
        canConfirm: Boolean = true,
    ) = PreviewSummary(
        kind = ImportSourceKind.BACKUP_V2,
        title = "Backup",
        deckCount = 2,
        questionCount = 20,
        duplicateDeckIds = emptyList(),
        replacesLibrary = replacesLibrary,
        errorCount = 0,
        warningCount = warningCount,
        repairs = repairs,
        canConfirm = canConfirm,
    )

    @Test fun demoCanNeverConfirmEvenWithAcknowledgements() {
        val ack = ImportAcknowledgements(
            warnings = true,
            repairs = true,
            replacesLibrary = true,
        )
        assertFalse(canConfirmImport(summary(replacesLibrary = true), ack, isDemo = true, busy = false))
        assertTrue(
            ConfirmBlocker.DEMO_PROFILE in
                confirmBlockers(summary(), ack, isDemo = true, busy = false),
        )
    }

    @Test fun warningsRepairsAndReplaceEachNeedAcknowledgement() {
        val staged = summary(
            replacesLibrary = true,
            warningCount = 3,
            repairs = listOf(RepairLine(RepairKind.DROPPED_QUESTIONS, 2)),
        )
        assertEquals(
            listOf(
                ConfirmBlocker.WARNINGS_NOT_ACKNOWLEDGED,
                ConfirmBlocker.REPAIRS_NOT_ACKNOWLEDGED,
                ConfirmBlocker.REPLACE_NOT_ACKNOWLEDGED,
            ),
            confirmBlockers(staged, ImportAcknowledgements(), isDemo = false, busy = false),
        )
        assertFalse(
            canConfirmImport(
                staged,
                ImportAcknowledgements(warnings = true, repairs = true),
                isDemo = false,
                busy = false,
            ),
        )
        assertTrue(
            canConfirmImport(
                staged,
                ImportAcknowledgements(
                    warnings = true,
                    repairs = true,
                    replacesLibrary = true,
                ),
                isDemo = false,
                busy = false,
            ),
        )
    }

    @Test fun cleanDeckImportNeedsNoAcknowledgementButBusyBlocks() {
        assertTrue(
            canConfirmImport(summary(), ImportAcknowledgements(), isDemo = false, busy = false),
        )
        assertFalse(
            canConfirmImport(summary(), ImportAcknowledgements(), isDemo = false, busy = true),
        )
        assertFalse(
            canConfirmImport(
                summary(canConfirm = false),
                ImportAcknowledgements(),
                isDemo = false,
                busy = false,
            ),
        )
    }

    @Test fun duplicateLabelPrefersTitleAndKeepsId() {
        val titles = mapOf("deck-1" to "Science 10")
        assertEquals("Science 10" to "deck-1", duplicateLabelParts("deck-1", titles))
        assertEquals(null to "deck-9", duplicateLabelParts("deck-9", titles))
        assertEquals(
            null to "deck-2",
            duplicateLabelParts("deck-2", mapOf("deck-2" to "  ")),
        )
    }

    @Test fun exportProceedsOnlyAfterReviewAndNeverInDemo() {
        assertTrue(canProceedWithExport(true, isDemo = false, busy = false))
        assertFalse(canProceedWithExport(false, isDemo = false, busy = false))
        assertFalse(canProceedWithExport(true, isDemo = true, busy = false))
        assertFalse(canProceedWithExport(true, isDemo = false, busy = true))
    }
}
