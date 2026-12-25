package io.github.frxdwashere.knowly.feature.home.importexport

import androidx.lifecycle.SavedStateHandle
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards for the staged-preview QA seam: instrumented tests stage a
 * preview without the system picker, but the seam must never change
 * demo, picker, busy, or process-death behaviour.
 */
class ImportExportStagedPreviewSeamTest {

    private fun staged(id: String = "seam-preview") = StagedImportPreview(
        preview = ImportPreview(
            id = id,
            kind = ImportSourceKind.DECK_JSON,
            title = "Biology 10",
            deckCount = 1,
            questionCount = 12,
        ),
        fileName = "biology.json",
        fileSizeBytes = 2_048,
    )

    private fun viewModel(
        saved: Map<String, Any?> = emptyMap(),
    ) = ImportExportViewModel(SavedStateHandle(saved))

    @Test fun seamStagesPreviewLikeThePickerPath() {
        val vm = viewModel()
        assertTrue(vm.applyStagedPreviewSeam(staged(), isDemo = false))
        assertEquals("seam-preview", vm.preview?.id)
        assertEquals("biology.json", vm.savedFileName)
        assertEquals(2_048L, vm.savedFileSizeBytes)
        assertEquals(ImportAcknowledgements(), vm.acknowledgements)
        assertFalse(vm.showReplaceDialog)
    }

    @Test fun seamNeverStagesInDemo() {
        val vm = viewModel()
        assertFalse(vm.applyStagedPreviewSeam(staged(), isDemo = true))
        assertNull(vm.preview)
        assertNull(vm.savedPreviewId)
    }

    @Test fun seamStagesAtMostOnceAndNeverResurrects() {
        val vm = viewModel()
        assertTrue(vm.applyStagedPreviewSeam(staged(), isDemo = false))
        // Same preview again while staged: no reset of acknowledgements.
        vm.acknowledgements = ImportAcknowledgements(warnings = true)
        assertFalse(vm.applyStagedPreviewSeam(staged(), isDemo = false))
        assertTrue(vm.acknowledgements.warnings)
        // After cancel/confirm clears it, the seam does not bring it back.
        vm.clearPreview()
        assertFalse(vm.applyStagedPreviewSeam(staged(), isDemo = false))
        assertNull(vm.preview)
    }

    @Test fun seamNeverClobbersPickerPreviewOrBusyWork() {
        val vm = viewModel()
        vm.onPreviewStaged(
            staged(id = "picker-preview").preview,
            "picked.json",
        )
        assertFalse(vm.applyStagedPreviewSeam(staged(), isDemo = false))
        assertEquals("picker-preview", vm.preview?.id)

        val busyVm = viewModel()
        busyVm.busy = Busy.READING
        assertFalse(busyVm.applyStagedPreviewSeam(staged(), isDemo = false))
        assertNull(busyVm.preview)
    }

    @Test fun seamNeverOverwritesRestoredState() {
        // Process death with a staged preview: interrupted, not restaged.
        val interrupted = viewModel(
            mapOf(
                "importPreviewId" to "picker-preview",
                "importFileName" to "picked.json",
            ),
        )
        assertTrue(interrupted.previewInterrupted)
        assertFalse(
            interrupted.applyStagedPreviewSeam(staged(), isDemo = false),
        )
        assertNull(interrupted.preview)
        assertTrue(interrupted.previewInterrupted)

        // A restored outcome stays the visible state.
        val withOutcome = viewModel(
            mapOf(
                "importOutcome" to encodeOutcomeSummary(
                    OutcomeSummary(
                        success = true,
                        addedDecks = 1,
                        replacedDecks = 0,
                        addedQuestions = 12,
                        problems = emptyList(),
                    ),
                ),
            ),
        )
        assertFalse(
            withOutcome.applyStagedPreviewSeam(staged(), isDemo = false),
        )
        assertNull(withOutcome.preview)
        assertEquals(1, withOutcome.savedOutcome?.addedDecks)
    }
}
