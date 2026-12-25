package io.github.frxdwashere.knowly.feature.home.importexport

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportPreview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

internal enum class Busy {
    NONE, READING, CHECKING, IMPORTING, CANCELLING, PREPARING_EXPORT, WRITING_EXPORT,
}

internal enum class ErrorKind {
    TOO_LARGE, EMPTY_FILE, READ_FAILED, PREVIEW_FAILED, CONFIRM_FAILED,
    CANCEL_FAILED, EXPORT_FAILED, EXPORT_UNAVAILABLE, WRITE_FAILED,
    NO_SHARE_APP, SHARE_TOO_LARGE,
}

internal data class UiError(val kind: ErrorKind, val detail: String? = null)

internal enum class InfoKind { CANCELLED, EXPORT_CANCELLED, EXPORT_SAVED }

/**
 * A preview staged without the system file picker: the repository
 * result plus the file metadata the picker path would have supplied.
 * Only the internal [ImportExportScreen] overload accepts one (QA
 * seam, docs/QA-WAVE3-CLICK-EVERY-BUTTON.md); production callers use
 * the public overload, which always stages through the picker.
 */
internal data class StagedImportPreview(
    val preview: ImportPreview,
    val fileName: String,
    val fileSizeBytes: Long? = null,
)

/**
 * Import/export state holder (Wave 4 H9/H10/H11).
 *
 * A ViewModel (activity-scoped, keyed by profile in the screen) so
 * rotation and navigating away/back neither destroy a staged preview or
 * a prepared export nor cancel busy work. Small restore fields (staged
 * preview id + file name, outcome summary, pending export write) are
 * mirrored into [SavedStateHandle] for process death: a staged preview
 * is honestly reported as interrupted (never confirmable unseen), the
 * outcome summary is shown again, and an export whose picker created a
 * file before death is reported so the user can re-save instead of
 * trusting a possibly empty file. The export payload itself is
 * re-preparable from the repository, so a picker result that arrives
 * after recreation re-prepares and writes instead of no-oping.
 */
internal class ImportExportViewModel(
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    /** Screen work runs here so navigation does not cancel it. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var busy by mutableStateOf(Busy.NONE)
    var preview by mutableStateOf<ImportPreview?>(null)
    var outcome by mutableStateOf<OutcomeSummary?>(null)
    var error by mutableStateOf<UiError?>(null)
    var info by mutableStateOf<InfoKind?>(null)
    var exportPayload by mutableStateOf<ExportPayload?>(null)
    var acknowledgements by mutableStateOf(ImportAcknowledgements())
    var showReplaceDialog by mutableStateOf(false)
    var showShareDialog by mutableStateOf(false)
    var backupFirstPrepared by mutableStateOf(false)
    var replaceSameTitle by mutableStateOf(false)

    /** True when a previous process died with a staged preview. */
    var previewInterrupted by mutableStateOf(false)
        private set

    /** True when a previous process died while saving an export. */
    var exportInterrupted by mutableStateOf(false)
        private set

    val savedPreviewId: String?
        get() = savedStateHandle[KEY_PREVIEW_ID]
    val savedFileName: String?
        get() = savedStateHandle[KEY_FILE_NAME]
    val savedFileSizeBytes: Long?
        get() = savedStateHandle[KEY_FILE_SIZE]
    val savedOutcome: OutcomeSummary?
        get() = decodeOutcomeSummary(savedStateHandle[KEY_OUTCOME])

    init {
        previewInterrupted = savedPreviewId != null && savedOutcome == null
        if (savedStateHandle.get<Boolean>(KEY_EXPORT_WRITE_PENDING) == true) {
            exportInterrupted = true
            savedStateHandle[KEY_EXPORT_WRITE_PENDING] = false
        }
    }

    fun fail(kind: ErrorKind, detail: String? = null) {
        error = UiError(kind, detail?.takeIf { it.isNotBlank() })
        busy = Busy.NONE
    }

    fun onPreviewStaged(
        staged: ImportPreview,
        fileName: String,
        fileSizeBytes: Long? = null,
    ) {
        preview = staged
        previewInterrupted = false
        acknowledgements = ImportAcknowledgements()
        backupFirstPrepared = false
        replaceSameTitle = false
        savedStateHandle[KEY_PREVIEW_ID] = staged.id
        savedStateHandle[KEY_FILE_NAME] = fileName
        if (fileSizeBytes != null) {
            savedStateHandle[KEY_FILE_SIZE] = fileSizeBytes
        } else {
            savedStateHandle.remove<Long>(KEY_FILE_SIZE)
        }
    }

    /** Preview id already staged through the QA seam, if any. */
    private var seamPreviewId: String? = null

    /**
     * Stage [staged] exactly as the picker path would, for instrumented
     * tests of the preview/confirm/replace dialogs. Guards keep the
     * seam from changing production behaviour if it is ever wired up
     * by mistake: demo never stages, a real picker-staged preview or
     * busy work is never clobbered, a restored (interrupted) preview
     * or outcome is never overwritten, and the same preview is staged
     * at most once per ViewModel — cancelling or confirming it does
     * not resurrect it on recomposition or navigation back.
     *
     * Returns true when the preview was staged.
     */
    fun applyStagedPreviewSeam(
        staged: StagedImportPreview,
        isDemo: Boolean,
    ): Boolean {
        if (isDemo) return false
        if (seamPreviewId == staged.preview.id) return false
        if (preview != null || busy != Busy.NONE) return false
        if (savedPreviewId != null || savedOutcome != null) return false
        seamPreviewId = staged.preview.id
        onPreviewStaged(staged.preview, staged.fileName, staged.fileSizeBytes)
        return true
    }

    fun clearPreview() {
        preview = null
        previewInterrupted = false
        acknowledgements = ImportAcknowledgements()
        backupFirstPrepared = false
        replaceSameTitle = false
        showReplaceDialog = false
        savedStateHandle.remove<String>(KEY_PREVIEW_ID)
        savedStateHandle.remove<String>(KEY_FILE_NAME)
        savedStateHandle.remove<Long>(KEY_FILE_SIZE)
    }

    fun onOutcome(summary: OutcomeSummary) {
        outcome = summary
        savedStateHandle[KEY_OUTCOME] = encodeOutcomeSummary(summary)
        // The library changed (or may have): a prepared backup is stale.
        exportPayload = null
        backupFirstPrepared = false
    }

    fun clearOutcome() {
        outcome = null
        savedStateHandle.remove<String>(KEY_OUTCOME)
    }

    fun onExportPrepared(payload: ExportPayload) {
        exportPayload = payload
        exportInterrupted = false
    }

    /** Record that a document picker is about to create the export file. */
    fun markExportWritePending() {
        savedStateHandle[KEY_EXPORT_WRITE_PENDING] = true
    }

    fun clearExportWritePending() {
        savedStateHandle[KEY_EXPORT_WRITE_PENDING] = false
        exportInterrupted = false
    }

    fun dismissExportInterrupted() {
        exportInterrupted = false
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }

    companion object {
        private const val KEY_PREVIEW_ID = "importPreviewId"
        private const val KEY_FILE_NAME = "importFileName"
        private const val KEY_FILE_SIZE = "importFileSizeBytes"
        private const val KEY_OUTCOME = "importOutcome"
        private const val KEY_EXPORT_WRITE_PENDING = "exportWritePending"
    }
}
