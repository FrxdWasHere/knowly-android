package io.github.frxdwashere.knowly.feature.home.importexport

import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QA control proof (CONTROL-QA-MATRIX §4.2, IE-10..IE-14/IE-24):
 * confirm-gate truth table and boundary cases behind the ack
 * checkboxes and Confirm button. Dialog/picker wiring is UI-untested.
 */
class ImportExportHelpersQaTest {

    private fun summary(
        canConfirm: Boolean = true,
        warningCount: Int = 0,
        repairCount: Int = 0,
        replacesLibrary: Boolean = false,
    ) = PreviewSummary(
        kind = ImportSourceKind.DECK_JSON,
        title = "Deck",
        deckCount = 1,
        questionCount = 10,
        duplicateDeckIds = emptyList(),
        replacesLibrary = replacesLibrary,
        errorCount = if (canConfirm) 0 else 1,
        warningCount = warningCount,
        repairs = if (repairCount > 0) {
            listOf(RepairLine(RepairKind.STRIPPED_POTATO_MODE, repairCount))
        } else {
            emptyList()
        },
        canConfirm = canConfirm,
    )

    private val allAcked = ImportAcknowledgements(
        warnings = true,
        repairs = true,
        replacesLibrary = true,
    )

    @Test fun everyBlockerCanApplyAtOnceInStableOrder() {
        // The screen renders blockers as the spoken reason Confirm is
        // disabled (IE-14); order and completeness are user-visible.
        val blockers = confirmBlockers(
            summary(canConfirm = false, warningCount = 2, repairCount = 1, replacesLibrary = true),
            ImportAcknowledgements(),
            isDemo = true,
            busy = true,
        )
        assertEquals(
            listOf(
                ConfirmBlocker.DEMO_PROFILE,
                ConfirmBlocker.BUSY,
                ConfirmBlocker.NOT_CONFIRMABLE,
                ConfirmBlocker.WARNINGS_NOT_ACKNOWLEDGED,
                ConfirmBlocker.REPAIRS_NOT_ACKNOWLEDGED,
                ConfirmBlocker.REPLACE_NOT_ACKNOWLEDGED,
            ),
            blockers,
        )
    }

    @Test fun acknowledgementsClearOnlyTheirOwnBlocker() {
        val risky = summary(warningCount = 1, repairCount = 1, replacesLibrary = true)
        assertEquals(
            listOf(
                ConfirmBlocker.REPAIRS_NOT_ACKNOWLEDGED,
                ConfirmBlocker.REPLACE_NOT_ACKNOWLEDGED,
            ),
            confirmBlockers(
                risky,
                ImportAcknowledgements(warnings = true),
                isDemo = false,
                busy = false,
            ),
        )
        assertTrue(
            confirmBlockers(risky, allAcked, isDemo = false, busy = false).isEmpty(),
        )
        assertTrue(canConfirmImport(risky, allAcked, isDemo = false, busy = false))
    }

    @Test fun ackCheckboxesAreNotRequiredWhenNothingToAcknowledge() {
        // Clean preview: Confirm enabled with no ack interaction at all,
        // and stray ack state never blocks a clean import.
        val clean = summary()
        assertTrue(canConfirmImport(clean, ImportAcknowledgements(), isDemo = false, busy = false))
        assertTrue(canConfirmImport(clean, allAcked, isDemo = false, busy = false))
    }

    @Test fun demoAndBusyBlockEvenFullyAcknowledgedCleanImport() {
        val clean = summary()
        assertEquals(
            listOf(ConfirmBlocker.DEMO_PROFILE),
            confirmBlockers(clean, allAcked, isDemo = true, busy = false),
        )
        assertEquals(
            listOf(ConfirmBlocker.BUSY),
            confirmBlockers(clean, allAcked, isDemo = false, busy = true),
        )
        assertFalse(canConfirmImport(clean, allAcked, isDemo = true, busy = true))
    }

    @Test fun visibleDuplicatesBoundaryAtMax() {
        val ids = (1..MAX_LISTED_DUPLICATES).map { "deck-$it" }
        assertEquals(ids to 0, visibleDuplicates(ids))
        val (visible, overflow) = visibleDuplicates(ids + "deck-extra")
        assertEquals(ids, visible)
        assertEquals(1, overflow)
        assertEquals(emptyList<String>() to 0, visibleDuplicates(emptyList()))
    }

    @Test fun exportFileNameFallbackAndTrimming() {
        assertEquals("custom.json", ensureJsonFileName(null, fallback = "custom.json"))
        assertEquals("deck.json", ensureJsonFileName("  deck  "))
        assertEquals("deck.json", ensureJsonFileName("deck.json "))
        // A name that is only an extension is not a usable file name.
        assertEquals("knowly-backup.json", ensureJsonFileName(".JSON"))
    }
}
