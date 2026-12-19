package io.github.frxdwashere.knowly.feature.home.importexport

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.contracts.ValidationError
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.feature.home.R
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Busy { NONE, READING, CHECKING, IMPORTING, CANCELLING, PREPARING_EXPORT, WRITING_EXPORT }

private enum class ErrorKind {
    TOO_LARGE, EMPTY_FILE, READ_FAILED, PREVIEW_FAILED, CONFIRM_FAILED,
    CANCEL_FAILED, EXPORT_FAILED, EXPORT_UNAVAILABLE, WRITE_FAILED,
    NO_SHARE_APP, SHARE_TOO_LARGE,
}

private data class UiError(val kind: ErrorKind, val detail: String? = null)

private enum class InfoKind { CANCELLED, EXPORT_CANCELLED, EXPORT_SAVED }

/**
 * Import / export for one profile.
 *
 * Import is staged: pick a file, the repository parses and validates it
 * without writing, the user reviews kind/counts/duplicates/repairs and
 * every validation error and warning, then confirms or cancels. Backup
 * export saves through CreateDocument (primary) or shares the JSON as
 * text (honestly labelled fallback; no FileProvider is configured).
 *
 * The demo profile shows the same screen with every action disabled:
 * demo content is never exported and imports are never merged into it.
 *
 * Process death: the preview id, file name, and outcome summary are
 * rememberSaveable. The preview itself is not (it can be large); after a
 * restore with a staged id but no preview, the user is told nothing was
 * imported and asked to pick the file again to rebuild the preview,
 * rather than confirming something they can no longer review.
 */
@Composable
fun ImportExportScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    isDemo: Boolean,
    onBack: () -> Unit,
    onImported: () -> Unit,
) {
    val demo = isDemo || profile == AppProfile.DEMO
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val unknownFileName = stringResource(R.string.w3i_unknown_file_name)
    val shareChooserTitle = stringResource(R.string.w3i_share_chooser_title)
    val demoStateDescription = stringResource(R.string.w3i_demo_body)

    var busy by remember { mutableStateOf(Busy.NONE) }
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var outcome by remember { mutableStateOf<OutcomeSummary?>(null) }
    var error by remember { mutableStateOf<UiError?>(null) }
    var info by remember { mutableStateOf<InfoKind?>(null) }
    var exportPayload by remember { mutableStateOf<ExportPayload?>(null) }

    var savedPreviewId by rememberSaveable { mutableStateOf<String?>(null) }
    var savedFileName by rememberSaveable { mutableStateOf<String?>(null) }
    var savedOutcome by rememberSaveable { mutableStateOf<String?>(null) }

    val displayOutcome = outcome ?: decodeOutcomeSummary(savedOutcome)
    val previewInterrupted =
        preview == null && savedPreviewId != null && displayOutcome == null
    val actionsEnabled = !demo && busy == Busy.NONE

    fun fail(kind: ErrorKind, detail: String? = null) {
        error = UiError(kind, detail?.takeIf { it.isNotBlank() })
        busy = Busy.NONE
    }

    suspend fun cancelStagedQuietly(id: String?) {
        if (id == null) return
        try {
            repository.cancelImport(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Best effort: a staged preview writes nothing on its own.
        }
    }

    fun handlePicked(uri: Uri) {
        scope.launch {
            busy = Busy.READING
            error = null
            info = null
            outcome = null
            savedOutcome = null
            try {
                val (displayName, sizeBytes) =
                    withContext(Dispatchers.IO) { queryDisplayNameAndSize(context, uri) }
                val fileName = displayName ?: unknownFileName
                if (exceedsImportCap(sizeBytes)) {
                    fail(ErrorKind.TOO_LARGE)
                    return@launch
                }
                val read = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { readTextCapped(it) }
                }
                when (read) {
                    null -> fail(ErrorKind.READ_FAILED)
                    ImportReadResult.TooLarge -> fail(ErrorKind.TOO_LARGE)
                    ImportReadResult.Empty -> fail(ErrorKind.EMPTY_FILE)
                    is ImportReadResult.Ok -> {
                        busy = Busy.CHECKING
                        // The new file supersedes any previously staged one.
                        cancelStagedQuietly(preview?.id ?: savedPreviewId)
                        val staged = repository.previewImport(profile, fileName, read.text)
                        preview = staged
                        savedPreviewId = staged.id
                        savedFileName = fileName
                        busy = Busy.NONE
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(
                    if (busy == Busy.CHECKING) ErrorKind.PREVIEW_FAILED else ErrorKind.READ_FAILED,
                    e.message,
                )
            }
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        // A cancelled picker leaves any staged preview untouched.
        if (uri != null) handlePicked(uri)
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) {
            info = InfoKind.EXPORT_CANCELLED
            return@rememberLauncherForActivityResult
        }
        val payload = exportPayload
        if (payload == null) {
            fail(ErrorKind.EXPORT_UNAVAILABLE)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            busy = Busy.WRITING_EXPORT
            error = null
            info = null
            try {
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("No output stream for chosen file")
                    stream.use {
                        it.write(payload.jsonText.toByteArray(Charsets.UTF_8))
                        it.flush()
                    }
                }
                info = InfoKind.EXPORT_SAVED
                busy = Busy.NONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(ErrorKind.WRITE_FAILED, e.message)
            }
        }
    }

    suspend fun prepareExport(): ExportPayload? {
        exportPayload?.let { return it }
        busy = Busy.PREPARING_EXPORT
        error = null
        info = null
        return try {
            val payload = repository.exportBackup(profile)
            busy = Busy.NONE
            if (payload == null) {
                // Null means demo (never exported) or nothing to export.
                fail(ErrorKind.EXPORT_UNAVAILABLE)
                null
            } else {
                exportPayload = payload
                payload
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(ErrorKind.EXPORT_FAILED, e.message)
            null
        }
    }

    fun onSaveBackup() {
        if (!actionsEnabled) return
        scope.launch {
            val payload = prepareExport() ?: return@launch
            try {
                createDocumentLauncher.launch(ensureJsonFileName(payload.fileName))
            } catch (e: ActivityNotFoundException) {
                fail(ErrorKind.EXPORT_FAILED, e.message)
            }
        }
    }

    fun onShareBackup() {
        if (!actionsEnabled) return
        scope.launch {
            val payload = prepareExport() ?: return@launch
            if (isTooLargeForTextShare(payload.jsonText.length)) {
                fail(ErrorKind.SHARE_TOO_LARGE)
                return@launch
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_SUBJECT, ensureJsonFileName(payload.fileName))
                putExtra(Intent.EXTRA_TEXT, payload.jsonText)
            }
            try {
                context.startActivity(Intent.createChooser(send, shareChooserTitle))
            } catch (e: ActivityNotFoundException) {
                fail(ErrorKind.NO_SHARE_APP, e.message)
            }
        }
    }

    fun onConfirmImport() {
        val staged = preview ?: return
        if (!staged.canConfirm || busy != Busy.NONE) return
        scope.launch {
            busy = Busy.IMPORTING
            error = null
            info = null
            try {
                val result = repository.confirmImport(staged.id)
                val summary = result.toSummary()
                outcome = summary
                savedOutcome = encodeOutcomeSummary(summary)
                preview = null
                savedPreviewId = null
                // Library changed (or may have): a prepared backup is stale.
                exportPayload = null
                busy = Busy.NONE
                if (!result.success) cancelStagedQuietly(staged.id)
                if (result.success) onImported()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep the preview so the user can retry or cancel.
                fail(ErrorKind.CONFIRM_FAILED, e.message)
            }
        }
    }

    fun onCancelImport() {
        val id = preview?.id ?: savedPreviewId ?: return
        if (busy != Busy.NONE) return
        scope.launch {
            busy = Busy.CANCELLING
            error = null
            try {
                repository.cancelImport(id)
                preview = null
                savedPreviewId = null
                savedFileName = null
                info = InfoKind.CANCELLED
                busy = Busy.NONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(ErrorKind.CANCEL_FAILED, e.message)
            }
        }
    }

    fun handleBack() {
        val id = preview?.id ?: savedPreviewId
        if (id == null || busy != Busy.NONE) {
            onBack()
            return
        }
        // Leaving discards the staged preview; cancel it first so the
        // repository does not keep an orphaned stage. Failure to cancel
        // never traps the user on this screen.
        scope.launch {
            cancelStagedQuietly(id)
            onBack()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column {
                    TextButton(
                        onClick = ::handleBack,
                        modifier = Modifier.heightIn(min = KnowlyMinTarget),
                    ) {
                        Text(
                            text = stringResource(R.string.w3i_back),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Text(
                        text = stringResource(R.string.w3i_title),
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.w3i_intro),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (demo) {
                item {
                    StatusCard(
                        glyph = "!",
                        title = stringResource(R.string.w3i_demo_title),
                        body = stringResource(R.string.w3i_demo_body),
                    )
                }
            }

            if (busy != Busy.NONE) {
                item {
                    val busyText = busyText(busy)
                    KnowlyCard(
                        modifier = Modifier.semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Polite
                        },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.clearAndSetSemantics { },
                            )
                            Spacer(Modifier.width(16.dp))
                            Text(text = busyText, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }

            error?.let { uiError ->
                item {
                    KnowlyCard(
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Assertive
                        },
                    ) {
                        StatusHeading(
                            glyph = "✕",
                            title = stringResource(R.string.w3i_error_title),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = errorBody(uiError.kind),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        uiError.detail?.let { detail ->
                            Spacer(Modifier.height(8.dp))
                            SelectionContainer {
                                Text(
                                    text = stringResource(R.string.w3i_error_detail, detail),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_dismiss),
                            onClick = { error = null },
                        )
                    }
                }
            }

            info?.let { kind ->
                item {
                    KnowlyCard(
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        StatusHeading(
                            glyph = if (kind == InfoKind.EXPORT_SAVED) "✓" else "i",
                            title = stringResource(
                                if (kind == InfoKind.EXPORT_SAVED) {
                                    R.string.w3i_export_saved_title
                                } else {
                                    R.string.w3i_info_title
                                },
                            ),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                when (kind) {
                                    InfoKind.CANCELLED -> R.string.w3i_cancelled_info
                                    InfoKind.EXPORT_CANCELLED -> R.string.w3i_export_cancelled
                                    InfoKind.EXPORT_SAVED -> R.string.w3i_export_saved_body
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(16.dp))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_dismiss),
                            onClick = { info = null },
                        )
                    }
                }
            }

            displayOutcome?.let { summary ->
                item {
                    KnowlyCard(
                        modifier = Modifier.semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Polite
                        },
                    ) {
                        StatusHeading(
                            glyph = if (summary.success) "✓" else "✕",
                            title = stringResource(
                                if (summary.success) {
                                    R.string.w3i_outcome_success_title
                                } else {
                                    R.string.w3i_outcome_failure_title
                                },
                            ),
                        )
                        Spacer(Modifier.height(8.dp))
                        LabelCountRow(
                            stringResource(R.string.w3i_outcome_added_decks),
                            summary.addedDecks,
                        )
                        LabelCountRow(
                            stringResource(R.string.w3i_outcome_replaced_decks),
                            summary.replacedDecks,
                        )
                        LabelCountRow(
                            stringResource(R.string.w3i_outcome_added_questions),
                            summary.addedQuestions,
                        )
                        if (summary.problems.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            KnowlySectionHeader(
                                stringResource(R.string.w3i_outcome_problems_title),
                            )
                            SelectionContainer {
                                Column {
                                    summary.problems.forEach { problem ->
                                        Text(
                                            text = problem,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (previewInterrupted) {
                item {
                    KnowlyCard {
                        StatusHeading(
                            glyph = "!",
                            title = stringResource(R.string.w3i_restored_preview_title),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                R.string.w3i_restored_preview_body,
                                savedFileName ?: unknownFileName,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(16.dp))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_cancel_import),
                            onClick = ::onCancelImport,
                            enabled = busy == Busy.NONE,
                        )
                    }
                }
            }

            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.w3i_import_header))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.w3i_import_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3i_import_pick),
                        onClick = {
                            // JSON first; */* fallback so mislabelled
                            // .json files are still pickable. Validation,
                            // not the picker, decides what can import.
                            openDocumentLauncher.launch(
                                arrayOf("application/json", "text/plain", "*/*"),
                            )
                        },
                        enabled = actionsEnabled,
                        modifier = if (demo) {
                            Modifier.semantics { stateDescription = demoStateDescription }
                        } else {
                            Modifier
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.w3i_import_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (preview == null && displayOutcome == null && !previewInterrupted) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.w3i_import_none_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = stringResource(R.string.w3i_import_none_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            preview?.let { staged ->
                val summary = summarizePreview(staged)
                item {
                    KnowlyCard {
                        KnowlySectionHeader(stringResource(R.string.w3i_preview_header))
                        Spacer(Modifier.height(8.dp))
                        SelectionContainer {
                            Column {
                                Text(
                                    text = stringResource(
                                        R.string.w3i_file_label,
                                        savedFileName ?: unknownFileName,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                if (summary.title.isNotBlank()) {
                                    Text(
                                        text = stringResource(
                                            R.string.w3i_preview_title_label,
                                            summary.title,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                        Text(
                            text = stringResource(
                                when (summary.kind) {
                                    ImportSourceKind.DECK_JSON -> R.string.w3i_kind_deck
                                    ImportSourceKind.BACKUP_V2 -> R.string.w3i_kind_backup
                                    ImportSourceKind.UNKNOWN -> R.string.w3i_kind_unknown
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        LabelCountRow(
                            stringResource(R.string.w3i_count_decks),
                            summary.deckCount,
                        )
                        LabelCountRow(
                            stringResource(R.string.w3i_count_questions),
                            summary.questionCount,
                        )
                        if (summary.replacesLibrary) {
                            Spacer(Modifier.height(16.dp))
                            StatusHeading(
                                glyph = "!",
                                title = stringResource(R.string.w3i_replaces_library_title),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.w3i_replaces_library_body),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        if (summary.duplicateDeckIds.isEmpty()) {
                            if (!summary.replacesLibrary) {
                                Text(
                                    text = stringResource(R.string.w3i_no_duplicates),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        } else {
                            KnowlySectionHeader(
                                stringResource(
                                    R.string.w3i_duplicates_title,
                                    summary.duplicateDeckIds.size,
                                ),
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.w3i_duplicates_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            val (visible, overflow) =
                                visibleDuplicates(summary.duplicateDeckIds)
                            SelectionContainer {
                                Column {
                                    visible.forEach { id ->
                                        Text(
                                            text = id,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(vertical = 2.dp),
                                        )
                                    }
                                    if (overflow > 0) {
                                        Text(
                                            text = stringResource(
                                                R.string.w3i_duplicates_more,
                                                overflow,
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                            }
                        }
                        if (staged.repairs != null) {
                            Spacer(Modifier.height(16.dp))
                            KnowlySectionHeader(stringResource(R.string.w3i_repairs_title))
                            Spacer(Modifier.height(8.dp))
                            if (summary.repairs.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.w3i_repairs_none),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.w3i_repairs_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(8.dp))
                                summary.repairs.forEach { line ->
                                    LabelCountRow(repairLabel(line.kind), line.count)
                                }
                            }
                        }
                    }
                }

                item {
                    KnowlySectionHeader(
                        stringResource(R.string.w3i_errors_title, summary.errorCount),
                    )
                }
                if (staged.report.errors.isEmpty()) {
                    item {
                        KnowlyCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Glyph("✓")
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.w3i_no_errors),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        staged.report.errors,
                        key = { index, issue -> "error-$index-${issue.code}-${issue.path}" },
                    ) { _, issue ->
                        IssueCard(issue = issue, isError = true)
                    }
                }

                item {
                    KnowlySectionHeader(
                        stringResource(R.string.w3i_warnings_title, summary.warningCount),
                    )
                }
                if (staged.report.warnings.isEmpty()) {
                    item {
                        KnowlyCard {
                            Text(
                                text = stringResource(R.string.w3i_no_warnings),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                } else {
                    itemsIndexed(
                        staged.report.warnings,
                        key = { index, issue -> "warning-$index-${issue.code}-${issue.path}" },
                    ) { _, issue ->
                        IssueCard(issue = issue, isError = false)
                    }
                }

                item {
                    KnowlyCard {
                        val blockedText = if (summary.canConfirm) {
                            null
                        } else {
                            stringResource(
                                if (summary.kind == ImportSourceKind.UNKNOWN) {
                                    R.string.w3i_confirm_blocked_unknown
                                } else {
                                    R.string.w3i_confirm_blocked_errors
                                },
                            )
                        }
                        if (blockedText != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Glyph("✕")
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = blockedText,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.w3i_confirm),
                            onClick = ::onConfirmImport,
                            enabled = summary.canConfirm && busy == Busy.NONE,
                            modifier = if (blockedText != null) {
                                Modifier.semantics { stateDescription = blockedText }
                            } else {
                                Modifier
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_cancel_import),
                            onClick = ::onCancelImport,
                            enabled = busy == Busy.NONE,
                        )
                    }
                }
            }

            item {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.w3i_export_header))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.w3i_export_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    exportPayload?.let { payload ->
                        Spacer(Modifier.height(16.dp))
                        StatusHeading(
                            glyph = "✓",
                            title = stringResource(R.string.w3i_export_ready_title),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                R.string.w3i_export_ready_body,
                                ensureJsonFileName(payload.fileName),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LabelCountRow(
                            stringResource(R.string.w3i_count_decks),
                            payload.deckCount,
                        )
                        LabelCountRow(
                            stringResource(R.string.w3i_count_questions),
                            payload.questionCount,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3i_export_backup),
                        onClick = ::onSaveBackup,
                        enabled = actionsEnabled,
                        modifier = if (demo) {
                            Modifier.semantics { stateDescription = demoStateDescription }
                        } else {
                            Modifier
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    KnowlySecondaryButton(
                        text = stringResource(R.string.w3i_export_share),
                        onClick = ::onShareBackup,
                        enabled = actionsEnabled,
                        modifier = if (demo) {
                            Modifier.semantics { stateDescription = demoStateDescription }
                        } else {
                            Modifier
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.w3i_export_share_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Decorative status glyph; the adjacent text label carries the meaning. */
@Composable
private fun Glyph(glyph: String) {
    Text(
        text = glyph,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.clearAndSetSemantics { },
    )
}

@Composable
private fun StatusHeading(glyph: String, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Glyph(glyph)
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
private fun StatusCard(glyph: String, title: String, body: String) {
    KnowlyCard {
        StatusHeading(glyph = glyph, title = title)
        Spacer(Modifier.height(8.dp))
        Text(text = body, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun LabelCountRow(label: String, count: Int) {
    Text(
        text = stringResource(R.string.w3i_label_count, label, count),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

/**
 * One validation error/warning: word label (never colour-only), then the
 * code, JSON path, and message as selectable text for bug reports.
 */
@Composable
private fun IssueCard(issue: ValidationError, isError: Boolean) {
    KnowlyCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(if (isError) "✕" else "!")
            Spacer(Modifier.width(12.dp))
            Text(
                text = stringResource(
                    if (isError) R.string.w3i_issue_error else R.string.w3i_issue_warning,
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(8.dp))
        SelectionContainer {
            Text(
                text = formatIssueLine(issue.code, issue.path, issue.message),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun busyText(busy: Busy): String = stringResource(
    when (busy) {
        Busy.NONE -> R.string.w3i_busy_reading
        Busy.READING -> R.string.w3i_busy_reading
        Busy.CHECKING -> R.string.w3i_busy_checking
        Busy.IMPORTING -> R.string.w3i_busy_importing
        Busy.CANCELLING -> R.string.w3i_busy_cancelling
        Busy.PREPARING_EXPORT -> R.string.w3i_busy_preparing_export
        Busy.WRITING_EXPORT -> R.string.w3i_busy_writing_export
    },
)

@Composable
private fun errorBody(kind: ErrorKind): String = stringResource(
    when (kind) {
        ErrorKind.TOO_LARGE -> R.string.w3i_error_too_large
        ErrorKind.EMPTY_FILE -> R.string.w3i_error_empty_file
        ErrorKind.READ_FAILED -> R.string.w3i_error_read_failed
        ErrorKind.PREVIEW_FAILED -> R.string.w3i_error_preview_failed
        ErrorKind.CONFIRM_FAILED -> R.string.w3i_error_confirm_failed
        ErrorKind.CANCEL_FAILED -> R.string.w3i_error_cancel_failed
        ErrorKind.EXPORT_FAILED -> R.string.w3i_error_export_failed
        ErrorKind.EXPORT_UNAVAILABLE -> R.string.w3i_error_export_unavailable
        ErrorKind.WRITE_FAILED -> R.string.w3i_error_write_failed
        ErrorKind.NO_SHARE_APP -> R.string.w3i_error_no_share_app
        ErrorKind.SHARE_TOO_LARGE -> R.string.w3i_export_share_too_large
    },
)

@Composable
private fun repairLabel(kind: RepairKind): String = stringResource(
    when (kind) {
        RepairKind.DROPPED_DECKS -> R.string.w3i_repair_dropped_decks
        RepairKind.DROPPED_QUESTIONS -> R.string.w3i_repair_dropped_questions
        RepairKind.DROPPED_COURSES -> R.string.w3i_repair_dropped_courses
        RepairKind.DROPPED_MODULES -> R.string.w3i_repair_dropped_modules
        RepairKind.DROPPED_NOTEBOOKS -> R.string.w3i_repair_dropped_notebooks
        RepairKind.DROPPED_NOTEBOOK_PAGES -> R.string.w3i_repair_dropped_notebook_pages
        RepairKind.DROPPED_RESTORE_POINTS -> R.string.w3i_repair_dropped_restore_points
        RepairKind.DROPPED_OTHER_ENTRIES -> R.string.w3i_repair_dropped_other
        RepairKind.REPAIRED_ENTRIES -> R.string.w3i_repair_repaired
        RepairKind.STRIPPED_POTATO_MODE -> R.string.w3i_repair_stripped_potato
        RepairKind.SANITIZED_MEDIA -> R.string.w3i_repair_sanitized_media
    },
)

/**
 * Display name and size from the provider, when it offers them. A failed
 * query is not fatal: the stream read (with its own cap) still decides.
 */
private fun queryDisplayNameAndSize(context: Context, uri: Uri): Pair<String?, Long?> {
    return try {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return Pair(null, null)
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
            val name = if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                cursor.getLong(sizeIndex).takeIf { it >= 0 }
            } else {
                null
            }
            Pair(name, size)
        } ?: Pair(null, null)
    } catch (_: Exception) {
        Pair(null, null)
    }
}
