package io.github.frxdwashere.knowly.feature.home.importexport

import androidx.activity.compose.BackHandler

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.frxdwashere.knowly.core.contracts.ValidationError
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.knowlyPaperBackground
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBorder
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcon
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyKpi
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import io.github.frxdwashere.knowly.data.library.importing.DeckImportDisposition
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.feature.home.DemoBanner
import io.github.frxdwashere.knowly.feature.home.LoadingCard
import io.github.frxdwashere.knowly.feature.home.R
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Import / export for one profile.
 *
 * Import is staged: pick a file, the repository parses and validates it
 * without writing, the user reviews kind/counts/duplicates/repairs and
 * every validation error and warning, then confirms or cancels. Backup
 * export saves through CreateDocument (primary) or shares the JSON as
 * text (honestly labelled fallback; no FileProvider is configured).
 *
 * The demo profile shows only the demo explanation: no import/export
 * invitations, and Confirm is gated off even if a preview exists (H9).
 *
 * State lives in [ImportExportViewModel] (H10): rotation/navigation keep
 * the staged preview, prepared export, and busy work; process death
 * restores the outcome summary and honestly reports an interrupted
 * preview/export. Confirm requires warnings/repairs/replace
 * acknowledgements, a backup-first prompt, and a second explicit
 * replace-library confirmation naming the target profile (H11). Export
 * is prepared and reviewed (file name, counts, profile) before any
 * picker or share sheet opens, and sharing needs its own confirmation.
 */
@Composable
fun ImportExportScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    isDemo: Boolean,
    onBack: () -> Unit,
    onImported: () -> Unit,
    existingDeckTitles: Map<String, String> = emptyMap(),
) {
    ImportExportScreen(
        repository = repository,
        profile = profile,
        isDemo = isDemo,
        onBack = onBack,
        onImported = onImported,
        existingDeckTitles = existingDeckTitles,
        stagedPreview = null,
    )
}

/**
 * QA seam overload: [stagedPreview] is staged into the screen's
 * ViewModel when it is first created, exactly as if the system file
 * picker had returned it, so the preview/confirm/replace/leave
 * dialogs can be instrumented without launching the picker
 * (docs/QA-WAVE3-CLICK-EVERY-BUTTON.md). Internal only — production
 * callers use the public overload above and always stage through
 * the picker. The seam is applied in the ViewModel factory, so it
 * runs once per ViewModel: rotation and navigating away/back keep
 * the staged preview (or its cancellation/outcome) instead of
 * re-staging it. Demo, busy, already-staged, and restored-state
 * guards live in [ImportExportViewModel.applyStagedPreviewSeam].
 * No JSON text is rendered or edited here; the preview is the same
 * summary card the picker path shows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImportExportScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    isDemo: Boolean,
    onBack: () -> Unit,
    onImported: () -> Unit,
    existingDeckTitles: Map<String, String> = emptyMap(),
    stagedPreview: StagedImportPreview?,
) {
    val demo = isDemo || profile == AppProfile.DEMO
    val context = LocalContext.current
    val vm: ImportExportViewModel = viewModel(
        key = "importExport:${profile.name}",
        factory = viewModelFactory {
            initializer {
                ImportExportViewModel(createSavedStateHandle()).also { created ->
                    stagedPreview?.let {
                        created.applyStagedPreviewSeam(it, demo)
                    }
                }
            }
        },
    )
    val scope = vm.scope
    val unknownFileName = stringResource(R.string.w3i_unknown_file_name)
    val shareChooserTitle = stringResource(R.string.w3i_share_chooser_title)
    val profileName = stringResource(
        if (demo) R.string.w4_profile_demo else R.string.w4_profile_local,
    )
    var showLeaveDialog by remember { mutableStateOf(false) }
    var showBusyDialog by remember { mutableStateOf(false) }

    val displayOutcome = vm.outcome ?: vm.savedOutcome
    val previewInterrupted = vm.preview == null && vm.previewInterrupted &&
        displayOutcome == null
    val actionsEnabled = !demo && vm.busy == Busy.NONE
    val listState = rememberLazyListState()
    // Status cards (error/info/preview/outcome) are inserted at the
    // top of the list while the actions that produce them (prepare
    // export, share, save) sit in cards at the bottom. Without
    // scrolling back up, a failure there is never composed: the user
    // sees nothing happen and the assertive live region on the error
    // card never announces. Scroll to the top whenever a status card
    // appears; dismissing one (value -> null) must not scroll.
    LaunchedEffect(vm.preview?.id, displayOutcome, vm.error, vm.info) {
        if (
            vm.preview != null || displayOutcome != null ||
            vm.error != null || vm.info != null
        ) {
            listState.scrollToItem(0)
        }
    }

    fun fail(kind: ErrorKind, detail: String? = null) = vm.fail(kind, detail)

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
        if (demo) return
        scope.launch {
            vm.busy = Busy.READING
            vm.error = null
            vm.info = null
            vm.clearOutcome()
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
                        vm.busy = Busy.CHECKING
                        // The new file supersedes any previously staged one.
                        cancelStagedQuietly(vm.preview?.id ?: vm.savedPreviewId)
                        val staged = repository.previewImport(profile, fileName, read.text)
                        vm.onPreviewStaged(staged, fileName, read.byteCount)
                        vm.busy = Busy.NONE
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(
                    if (vm.busy == Busy.CHECKING) {
                        ErrorKind.PREVIEW_FAILED
                    } else {
                        ErrorKind.READ_FAILED
                    },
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

    suspend fun prepareExport(): ExportPayload? {
        if (demo) {
            fail(ErrorKind.EXPORT_UNAVAILABLE)
            return null
        }
        vm.exportPayload?.let { return it }
        vm.busy = Busy.PREPARING_EXPORT
        vm.error = null
        vm.info = null
        return try {
            val payload = repository.exportBackup(profile)
            vm.busy = Busy.NONE
            if (payload == null) {
                fail(ErrorKind.EXPORT_UNAVAILABLE)
                null
            } else {
                vm.onExportPrepared(payload)
                payload
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(ErrorKind.EXPORT_FAILED, e.message)
            null
        }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        vm.clearExportWritePending()
        if (uri == null) {
            vm.info = InfoKind.EXPORT_CANCELLED
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            // The payload may be gone after rotation/process death while
            // the picker already created the destination file: re-prepare
            // from the repository and write, never leave an empty file
            // behind with a silent no-op (H10).
            val payload = vm.exportPayload ?: prepareExport()
            if (payload == null) {
                fail(ErrorKind.EXPORT_UNAVAILABLE)
                return@launch
            }
            vm.busy = Busy.WRITING_EXPORT
            vm.error = null
            vm.info = null
            try {
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException("No output stream for chosen file")
                    stream.use {
                        it.write(payload.jsonText.toByteArray(Charsets.UTF_8))
                        it.flush()
                    }
                }
                vm.info = InfoKind.EXPORT_SAVED
                vm.busy = Busy.NONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(ErrorKind.WRITE_FAILED, e.message)
            }
        }
    }

    fun onPrepareExport(forBackupFirst: Boolean = false) {
        if (!actionsEnabled) return
        scope.launch {
            if (prepareExport() != null && forBackupFirst) {
                vm.backupFirstPrepared = true
            }
        }
    }

    fun onSaveBackup() {
        // Picker opens only after the review card is on screen (H11).
        if (!canProceedWithExport(vm.exportPayload != null, demo, vm.busy != Busy.NONE)) {
            return
        }
        val payload = vm.exportPayload ?: return
        vm.markExportWritePending()
        try {
            createDocumentLauncher.launch(ensureJsonFileName(payload.fileName))
        } catch (e: ActivityNotFoundException) {
            vm.clearExportWritePending()
            fail(ErrorKind.EXPORT_FAILED, e.message)
        }
    }

    fun onShareBackup() {
        if (!canProceedWithExport(vm.exportPayload != null, demo, vm.busy != Busy.NONE)) {
            return
        }
        val payload = vm.exportPayload ?: return
        if (isTooLargeForTextShare(payload.jsonText.length)) {
            fail(ErrorKind.SHARE_TOO_LARGE)
            return
        }
        // Whole-library plain-text share needs its own confirmation (H11).
        vm.showShareDialog = true
    }

    fun confirmShareBackup() {
        vm.showShareDialog = false
        val payload = vm.exportPayload ?: return
        if (demo) return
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

    fun onConfirmImport() {
        val staged = vm.preview ?: return
        val summary = summarizePreview(staged)
        if (!canConfirmImport(summary, vm.acknowledgements, demo, vm.busy != Busy.NONE)) {
            return
        }
        vm.showReplaceDialog = false
        scope.launch {
            vm.busy = Busy.IMPORTING
            vm.error = null
            vm.info = null
            try {
                val sameTitleId = staged.impact?.sameTitleDeckIds?.firstOrNull()
                val result = if (vm.replaceSameTitle && sameTitleId != null) {
                    repository.confirmImportReplacing(staged.id, sameTitleId)
                } else {
                    repository.confirmImport(staged.id)
                }
                // Show/announce the outcome summary first (H10); the user
                // chooses when to go to the library from the outcome card.
                vm.onOutcome(result.toSummary())
                vm.clearPreview()
                vm.busy = Busy.NONE
                if (!result.success) cancelStagedQuietly(staged.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keep the preview so the user can retry or cancel.
                fail(ErrorKind.CONFIRM_FAILED, e.message)
            }
        }
    }

    fun onCancelImport() {
        val id = vm.preview?.id ?: vm.savedPreviewId ?: return
        if (vm.busy != Busy.NONE) return
        scope.launch {
            vm.busy = Busy.CANCELLING
            vm.error = null
            try {
                repository.cancelImport(id)
                vm.clearPreview()
                vm.info = InfoKind.CANCELLED
                vm.busy = Busy.NONE
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(ErrorKind.CANCEL_FAILED, e.message)
            }
        }
    }

    fun leaveNow() {
        val id = vm.preview?.id ?: vm.savedPreviewId
        if (id == null) {
            onBack()
            return
        }
        // Leaving discards the staged preview; cancel it first so the
        // repository does not keep an orphaned stage. Failure to cancel
        // never traps the user on this screen.
        scope.launch {
            cancelStagedQuietly(id)
            vm.clearPreview()
            onBack()
        }
    }

    fun handleBack() {
        when {
            vm.busy != Busy.NONE -> showBusyDialog = true
            vm.preview != null || previewInterrupted -> showLeaveDialog = true
            else -> onBack()
        }
    }
    BackHandler { handleBack() }

    val palette = LocalKnowlyPalette.current
    Box(
        modifier = Modifier.fillMaxSize().background(palette.background).knowlyPaperBackground(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .testTag("import-export-list")
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .padding(
                    horizontal = KnowlySpacing.GutterCompact,
                    vertical = KnowlySpacing.Lg,
                ),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
        ) {
            item(contentType = "header") {
                Column {
                    KnowlyButton(
                        text = stringResource(R.string.w3i_back),
                        onClick = ::handleBack,
                        variant = KnowlyButtonVariant.Ghost,
                        leadingIcon = KnowlyIcons.ChevronLeft,
                    )
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    val titleFocus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { titleFocus.requestFocus() } }
                    Box(
                        modifier = Modifier
                            .focusRequester(titleFocus)
                            .focusable()
                            .semantics { heading() }
                            .padding(KnowlySpacing.Xxs),
                    ) {
                        KnowlyPageHeader(
                            title = stringResource(R.string.w3i_title),
                            eyebrow = stringResource(R.string.w5_import_eyebrow),
                            description = stringResource(R.string.w3i_intro),
                            compactTitle = true,
                        )
                    }
                }
            }

            if (demo) {
                item(contentType = "banner") { DemoBanner() }
                item(contentType = "status") {
                    StatusCard(
                        status = KnowlyStatus.Warning,
                        title = stringResource(R.string.w3i_demo_title),
                        body = stringResource(R.string.w3i_demo_body),
                    )
                }
            }

            if (vm.busy != Busy.NONE) {
                item(contentType = "loading") { LoadingCard(busyText(vm.busy)) }
            }

            vm.error?.let { uiError ->
                item(contentType = "error") {
                    KnowlyCard(
                        modifier = Modifier
                            .testTag("import-export-error")
                            .semantics {
                                liveRegion = LiveRegionMode.Assertive
                            },
                    ) {
                        StatusHeading(
                            status = KnowlyStatus.Destructive,
                            title = stringResource(R.string.w3i_error_title),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        Text(
                            text = errorBody(uiError.kind),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        uiError.detail?.let { detail ->
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            SelectionContainer {
                                Text(
                                    text = stringResource(R.string.w3i_error_detail, detail),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LocalKnowlyPalette.current.mutedForeground,
                                )
                            }
                        }
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_dismiss),
                            onClick = { vm.error = null },
                        )
                    }
                }
            }

            vm.info?.let { kind ->
                item(contentType = "status") {
                    KnowlyCard(
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        StatusHeading(
                            status = if (kind == InfoKind.EXPORT_SAVED) {
                                KnowlyStatus.Success
                            } else {
                                KnowlyStatus.Info
                            },
                            title = stringResource(
                                if (kind == InfoKind.EXPORT_SAVED) {
                                    R.string.w3i_export_saved_title
                                } else {
                                    R.string.w3i_info_title
                                },
                            ),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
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
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_dismiss),
                            onClick = { vm.info = null },
                        )
                    }
                }
            }

            displayOutcome?.let { summary ->
                item(contentType = "status") {
                    KnowlyCard(
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    ) {
                        StatusHeading(
                            status = if (summary.success) {
                                KnowlyStatus.Success
                            } else {
                                KnowlyStatus.Destructive
                            },
                            title = stringResource(
                                when {
                                    summary.stalePreview ->
                                        R.string.w4i_outcome_stale_title
                                    summary.success ->
                                        R.string.w3i_outcome_success_title
                                    else -> R.string.w3i_outcome_failure_title
                                },
                            ),
                        )
                        if (summary.stalePreview) {
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            Text(
                                text = stringResource(
                                    R.string.w4i_outcome_stale_body,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Spacer(Modifier.height(KnowlySpacing.Xs))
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
                        if (summary.preservedCards > 0) {
                            Text(
                                text = stringResource(
                                    R.string.w4i_outcome_preserved,
                                    summary.preservedCards,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (summary.retainedOrphanCards > 0) {
                            Text(
                                text = stringResource(
                                    R.string.w4i_outcome_retained,
                                    summary.retainedOrphanCards,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (summary.hasRecoveryPoint) {
                            Text(
                                text = stringResource(
                                    R.string.w4i_outcome_recovery,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (summary.problems.isNotEmpty()) {
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                            KnowlySectionHeader(
                                stringResource(R.string.w3i_outcome_problems_title),
                            )
                            SelectionContainer {
                                Column {
                                    summary.problems.forEach { problem ->
                                        Text(
                                            text = problem,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(vertical = KnowlySpacing.Xxs),
                                        )
                                    }
                                }
                            }
                        }
                        if (summary.success) {
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            KnowlyPrimaryButton(
                                text = stringResource(R.string.w4i_outcome_next),
                                onClick = {
                                    vm.clearOutcome()
                                    onImported()
                                },
                            )
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                            KnowlySecondaryButton(
                                text = stringResource(R.string.w4i_outcome_stay),
                                onClick = { vm.clearOutcome() },
                            )
                        }
                    }
                }
            }

            if (vm.exportInterrupted && !demo) {
                item(contentType = "status") {
                    KnowlyCard(
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    ) {
                        StatusHeading(
                            status = KnowlyStatus.Warning,
                            title = stringResource(
                                R.string.w4i_export_interrupted_title,
                            ),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        Text(
                            text = stringResource(
                                R.string.w4i_export_interrupted_body,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_dismiss),
                            onClick = { vm.dismissExportInterrupted() },
                        )
                    }
                }
            }

            if (previewInterrupted) {
                item(contentType = "status") {
                    KnowlyCard {
                        StatusHeading(
                            status = KnowlyStatus.Warning,
                            title = stringResource(R.string.w3i_restored_preview_title),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        Text(
                            text = stringResource(
                                R.string.w3i_restored_preview_body,
                                vm.savedFileName ?: unknownFileName,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_cancel_import),
                            onClick = ::onCancelImport,
                            enabled = vm.busy == Busy.NONE,
                        )
                    }
                }
            }

            if (!demo) {
            item(contentType = "section") {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.w3i_import_header))
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    Text(
                        text = stringResource(R.string.w3i_import_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                    Spacer(Modifier.height(KnowlySpacing.Md))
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
                        leadingIcon = KnowlyIcons.FileUp,
                    )
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Text(
                        text = stringResource(R.string.w3i_import_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                    if (vm.preview == null && displayOutcome == null && !previewInterrupted) {
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        KnowlyEmptyState(
                            title = stringResource(R.string.w3i_import_none_title),
                            body = stringResource(R.string.w3i_import_none_body),
                            icon = KnowlyIcons.Inbox,
                        )
                    }
                }
            }

            vm.preview?.let { staged ->
                val summary = summarizePreview(staged)
                item(contentType = "section") {
                    KnowlyCard(modifier = Modifier.testTag("import-preview")) {
                        KnowlySectionHeader(stringResource(R.string.w3i_preview_header))
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        SelectionContainer {
                            Column {
                                Text(
                                    text = stringResource(
                                        R.string.w3i_file_label,
                                        vm.savedFileName ?: unknownFileName,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                vm.savedFileSizeBytes?.let { sizeBytes ->
                                    Text(
                                        text = stringResource(
                                            R.string.w3i_file_size_label,
                                            formatImportByteSize(sizeBytes),
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = LocalKnowlyPalette.current
                                            .mutedForeground,
                                    )
                                }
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
                                when {
                                    summary.examCount > 0 ->
                                        R.string.w3i_kind_exam
                                    summary.kind ==
                                        ImportSourceKind.DECK_JSON ->
                                        R.string.w3i_kind_deck
                                    summary.kind ==
                                        ImportSourceKind.BACKUP_V2 ->
                                        R.string.w3i_kind_backup
                                    else -> R.string.w3i_kind_unknown
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        Text(
                            text = stringResource(
                                R.string.w4i_target_profile,
                                profileName,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(
                                KnowlySpacing.Xl,
                            ),
                            verticalArrangement = Arrangement.spacedBy(
                                KnowlySpacing.Md,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            KnowlyKpi(
                                value = summary.deckCount.toString(),
                                label = stringResource(R.string.w3i_count_decks),
                                icon = KnowlyIcons.Library,
                            )
                            if (summary.examCount > 0) {
                                KnowlyKpi(
                                    value = summary.examCount.toString(),
                                    label = stringResource(
                                        R.string.w3i_count_exams,
                                    ),
                                    icon = KnowlyIcons.ListChecks,
                                )
                            }
                            KnowlyKpi(
                                value = summary.questionCount.toString(),
                                label = stringResource(
                                    R.string.w3i_count_questions,
                                ),
                                icon = KnowlyIcons.Layers,
                            )
                        }
                        if (summary.replacesLibrary) {
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            StatusHeading(
                                status = KnowlyStatus.Warning,
                                title = stringResource(R.string.w3i_replaces_library_title),
                            )
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            Text(
                                text = stringResource(R.string.w3i_replaces_library_body),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Spacer(Modifier.height(KnowlySpacing.Md))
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
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            Text(
                                text = stringResource(R.string.w3i_duplicates_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LocalKnowlyPalette.current.mutedForeground,
                            )
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            val (visible, overflow) =
                                visibleDuplicates(summary.duplicateDeckIds)
                            SelectionContainer {
                                Column {
                                    visible.forEach { id ->
                                        val (title, deckId) = duplicateLabelParts(
                                            id,
                                            existingDeckTitles,
                                        )
                                        Text(
                                            text = if (title != null) {
                                                stringResource(
                                                    R.string.w4i_duplicate_named,
                                                    title,
                                                    deckId,
                                                )
                                            } else {
                                                stringResource(
                                                    R.string.w4i_duplicate_unknown,
                                                    deckId,
                                                )
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(vertical = KnowlySpacing.Xxs),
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
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            KnowlySectionHeader(stringResource(R.string.w3i_repairs_title))
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            if (summary.repairs.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.w3i_repairs_none),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.w3i_repairs_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current.mutedForeground,
                                )
                                Spacer(Modifier.height(KnowlySpacing.Xs))
                                summary.repairs.forEach { line ->
                                    LabelCountRow(repairLabel(line.kind), line.count)
                                }
                            }
                        }
                        staged.impact?.let { impact ->
                            Spacer(Modifier.height(KnowlySpacing.Md))
                            Text(
                                text = when (impact.disposition) {
                                    DeckImportDisposition.NEW_DECK ->
                                        stringResource(R.string.w4i_impact_new)
                                    DeckImportDisposition
                                        .REPLACE_PRESERVING_STUDY_STATE ->
                                        stringResource(
                                            R.string.w4i_impact_replace_preserving,
                                            pluralStringResource(
                                                R.plurals.home_count_cards,
                                                impact.preservedCardCount,
                                                impact.preservedCardCount,
                                            ),
                                            pluralStringResource(
                                                R.plurals.home_count_bookmarks,
                                                impact.preservedBookmarkCount,
                                                impact.preservedBookmarkCount,
                                            ),
                                            pluralStringResource(
                                                R.plurals.home_count_notes,
                                                impact.preservedNoteCount,
                                                impact.preservedNoteCount,
                                            ),
                                        )
                                    DeckImportDisposition.KEEP_BOTH_SAME_TITLE ->
                                        stringResource(
                                            R.string.w4i_impact_keep_both,
                                        )
                                    DeckImportDisposition.REPLACE_LIBRARY ->
                                        stringResource(
                                            R.string.w4i_impact_replace_library,
                                        )
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (impact.retainedOrphanCardCount > 0) {
                                Spacer(Modifier.height(KnowlySpacing.Xs))
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.w4i_impact_orphans,
                                        impact.retainedOrphanCardCount,
                                        impact.retainedOrphanCardCount,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (impact.answerHistoryEventCount > 0) {
                                Spacer(Modifier.height(KnowlySpacing.Xs))
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.w4i_impact_history,
                                        impact.answerHistoryEventCount,
                                        impact.answerHistoryEventCount,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            if (impact.replacesNonEmptyLibraryWithEmpty) {
                                Spacer(Modifier.height(KnowlySpacing.Xs))
                                Text(
                                    text = stringResource(
                                        R.string.w4i_impact_empty_replace,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current.destructive,
                                )
                            }
                        }
                    }
                }


                item(contentType = "section") {
                    KnowlyCard {
                        val blockers = confirmBlockers(
                            summary,
                            vm.acknowledgements,
                            demo,
                            vm.busy != Busy.NONE,
                        )
                        if (summary.replacesLibrary) {
                            StatusHeading(
                                status = KnowlyStatus.Warning,
                                title = stringResource(
                                    R.string.w4i_backup_first_title,
                                ),
                            )
                            Spacer(Modifier.height(KnowlySpacing.Xs))
                            Text(
                                text = stringResource(
                                    R.string.w4i_backup_first_body,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                            KnowlySecondaryButton(
                                text = stringResource(
                                    R.string.w4i_backup_first_action,
                                ),
                                onClick = { onPrepareExport(forBackupFirst = true) },
                                enabled = actionsEnabled,
                            )
                            if (vm.backupFirstPrepared) {
                                Spacer(Modifier.height(KnowlySpacing.Xs))
                                Text(
                                    text = stringResource(
                                        R.string.w4i_backup_first_done,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.semantics {
                                        liveRegion = LiveRegionMode.Polite
                                    },
                                )
                            }
                            Spacer(Modifier.height(KnowlySpacing.Md))
                        }
                        if (summary.warningCount > 0) {
                            KnowlyOptionRow(
                                text = pluralStringResource(
                                    R.plurals.w4i_ack_warnings,
                                    summary.warningCount, summary.warningCount,
                                ),
                                selected = vm.acknowledgements.warnings,
                                modifier = Modifier.testTag("import-ack-warnings"),
                                checkbox = true,
                                enabled = vm.busy == Busy.NONE,
                                onClick = {
                                    vm.acknowledgements = vm.acknowledgements.copy(
                                        warnings = !vm.acknowledgements.warnings,
                                    )
                                },
                            )
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                        }
                        if (summary.totalRepairs > 0) {
                            KnowlyOptionRow(
                                text = pluralStringResource(
                                    R.plurals.w4i_ack_repairs,
                                    summary.totalRepairs, summary.totalRepairs,
                                ),
                                selected = vm.acknowledgements.repairs,
                                modifier = Modifier.testTag("import-ack-repairs"),
                                checkbox = true,
                                enabled = vm.busy == Busy.NONE,
                                onClick = {
                                    vm.acknowledgements = vm.acknowledgements.copy(
                                        repairs = !vm.acknowledgements.repairs,
                                    )
                                },
                            )
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                        }
                        if (summary.replacesLibrary) {
                            KnowlyOptionRow(
                                text = stringResource(R.string.w4i_ack_replace),
                                selected = vm.acknowledgements.replacesLibrary,
                                modifier = Modifier.testTag("import-ack-replace"),
                                checkbox = true,
                                enabled = vm.busy == Busy.NONE,
                                onClick = {
                                    vm.acknowledgements = vm.acknowledgements.copy(
                                        replacesLibrary =
                                            !vm.acknowledgements.replacesLibrary,
                                    )
                                },
                            )
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                        }
                        if (
                            staged.impact?.disposition ==
                            DeckImportDisposition.KEEP_BOTH_SAME_TITLE
                        ) {
                            KnowlyOptionRow(
                                text = stringResource(
                                    R.string.w4i_replace_same_title,
                                ),
                                selected = vm.replaceSameTitle,
                                checkbox = true,
                                enabled = vm.busy == Busy.NONE,
                                onClick = {
                                    vm.replaceSameTitle = !vm.replaceSameTitle
                                },
                            )
                            Spacer(Modifier.height(KnowlySpacing.Sm))
                        }
                        val blockedText = when {
                            !summary.canConfirm -> stringResource(
                                if (summary.kind == ImportSourceKind.UNKNOWN) {
                                    R.string.w3i_confirm_blocked_unknown
                                } else {
                                    R.string.w3i_confirm_blocked_errors
                                },
                            )
                            blockers.any {
                                it.name.endsWith("NOT_ACKNOWLEDGED")
                            } -> stringResource(R.string.w4i_confirm_blocked_ack)
                            else -> null
                        }
                        if (blockedText != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusIcon(KnowlyStatus.Destructive)
                                Spacer(Modifier.width(KnowlySpacing.Sm))
                                Text(
                                    text = blockedText,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            Spacer(Modifier.height(KnowlySpacing.Md))
                        }
                        KnowlyPrimaryButton(
                            text = stringResource(
                                if (summary.replacesLibrary) {
                                    R.string.w4i_confirm_replace_review
                                } else {
                                    R.string.w3i_confirm
                                },
                            ),
                            onClick = {
                                if (summary.replacesLibrary) {
                                    vm.showReplaceDialog = true
                                } else {
                                    onConfirmImport()
                                }
                            },
                            enabled = blockers.isEmpty(),
                            modifier = Modifier
                                .testTag("import-confirm")
                                .then(
                                    if (blockedText != null) {
                                        Modifier.semantics {
                                            stateDescription = blockedText
                                        }
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_cancel_import),
                            onClick = ::onCancelImport,
                            modifier = Modifier.testTag("import-cancel"),
                            enabled = vm.busy == Busy.NONE,
                        )
                    }
                }

                // Copy-all (web 1f31f7c): every error and warning
                // is already listed below with no truncation; this
                // puts the whole list on the clipboard in one tap.
                if (staged.report.errors.isNotEmpty() ||
                    staged.report.warnings.isNotEmpty()
                ) {
                    item(contentType = "copy-all-issues") {
                        val clipboard = LocalClipboardManager.current
                        var copied by remember(staged.id) {
                            mutableStateOf(false)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Sm),
                        ) {
                            KnowlySecondaryButton(
                                text = stringResource(
                                    R.string.w3i_copy_all_issues,
                                ),
                                onClick = {
                                    clipboard.setText(
                                        AnnotatedString(
                                            formatImportIssues(
                                                staged.report.errors.map {
                                                    formatIssueLine(
                                                        it.code,
                                                        it.path,
                                                        it.message,
                                                    )
                                                },
                                                staged.report.warnings.map {
                                                    formatIssueLine(
                                                        it.code,
                                                        it.path,
                                                        it.message,
                                                    )
                                                },
                                            ),
                                        ),
                                    )
                                    copied = true
                                },
                                fillWidth = false,
                            )
                            if (copied) {
                                Text(
                                    text = stringResource(
                                        R.string.w3i_copy_all_issues_done,
                                    ),
                                    style =
                                        MaterialTheme.typography.bodyMedium,
                                    color = LocalKnowlyPalette.current
                                        .mutedForeground,
                                    modifier = Modifier.semantics {
                                        liveRegion =
                                            LiveRegionMode.Polite
                                    },
                                )
                            }
                        }
                    }
                }
                item(contentType = "header") {
                    KnowlySectionHeader(
                        stringResource(R.string.w3i_errors_title, summary.errorCount),
                    )
                }
                if (staged.report.errors.isEmpty()) {
                    item(contentType = "issue-empty") {
                        KnowlyCard(variant = KnowlyCardVariant.Flat) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusIcon(KnowlyStatus.Success)
                                Spacer(Modifier.width(KnowlySpacing.Sm))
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
                        contentType = { _, _ -> "issue-row" },
                    ) { _, issue ->
                        IssueCard(issue = issue, isError = true)
                    }
                }

                item(contentType = "header") {
                    KnowlySectionHeader(
                        stringResource(R.string.w3i_warnings_title, summary.warningCount),
                    )
                }
                if (staged.report.warnings.isEmpty()) {
                    item(contentType = "issue-empty") {
                        KnowlyCard(variant = KnowlyCardVariant.Flat) {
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
                        contentType = { _, _ -> "issue-row" },
                    ) { _, issue ->
                        IssueCard(issue = issue, isError = false)
                    }
                }
            }

            item(contentType = "section") {
                KnowlyCard {
                    KnowlySectionHeader(stringResource(R.string.w3i_export_header))
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    Text(
                        text = stringResource(R.string.w3i_export_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                    val payload = vm.exportPayload
                    if (payload == null) {
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.w4i_export_prepare),
                            onClick = { onPrepareExport() },
                            enabled = actionsEnabled,
                            leadingIcon = KnowlyIcons.Download,
                        )
                    } else {
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        StatusHeading(
                            status = KnowlyStatus.Success,
                            title = stringResource(
                                R.string.w4i_export_review_title,
                            ),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        Text(
                            text = stringResource(
                                R.string.w4i_export_review_body,
                                ensureJsonFileName(payload.fileName),
                                pluralStringResource(
                                    R.plurals.home_count_decks,
                                    payload.deckCount, payload.deckCount,
                                ),
                                pluralStringResource(
                                    R.plurals.home_count_questions,
                                    payload.questionCount,
                                    payload.questionCount,
                                ),
                                profileName,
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
                        Spacer(Modifier.height(KnowlySpacing.Md))
                        KnowlyPrimaryButton(
                            text = stringResource(R.string.w3i_export_backup),
                            onClick = ::onSaveBackup,
                            enabled = actionsEnabled,
                            leadingIcon = KnowlyIcons.Download,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3i_export_share),
                            onClick = ::onShareBackup,
                            enabled = actionsEnabled,
                            leadingIcon = KnowlyIcons.Upload,
                        )
                    }
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Text(
                        text = stringResource(R.string.w3i_export_share_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                }
            }
            }
        }
    }
    if (showLeaveDialog) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.w4i_leave_title),
            body = stringResource(R.string.w4i_leave_body),
            confirmText = stringResource(R.string.w4i_leave_confirm),
            dismissText = stringResource(R.string.w4i_leave_stay),
            onConfirm = {
                showLeaveDialog = false
                leaveNow()
            },
            onDismiss = { showLeaveDialog = false },
            closeContentDescription = stringResource(R.string.w5_close),
            modifier = Modifier.testTag("import-leave-dialog"),
            confirmModifier = Modifier.testTag("import-leave-confirm"),
        )
    }
    if (showBusyDialog) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.w4i_busy_leave_title),
            body = stringResource(R.string.w4i_busy_leave_body),
            confirmText = stringResource(R.string.w4_ok),
            dismissText = stringResource(R.string.w4i_leave_stay),
            onConfirm = { showBusyDialog = false },
            onDismiss = { showBusyDialog = false },
            closeContentDescription = stringResource(R.string.w5_close),
        )
    }
    val replaceSummary = vm.preview?.let { summarizePreview(it) }
    if (vm.showReplaceDialog && replaceSummary != null && !demo) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.w4i_replace_dialog_title),
            body = stringResource(
                R.string.w4i_replace_dialog_body,
                pluralStringResource(
                    R.plurals.home_count_decks,
                    replaceSummary.deckCount, replaceSummary.deckCount,
                ),
                pluralStringResource(
                    R.plurals.home_count_questions,
                    replaceSummary.questionCount,
                    replaceSummary.questionCount,
                ),
                profileName,
            ),
            confirmText = stringResource(R.string.w4i_replace_confirm),
            dismissText = stringResource(R.string.w4i_keep_library),
            confirmEnabled = canConfirmImport(
                replaceSummary,
                vm.acknowledgements,
                demo,
                vm.busy != Busy.NONE,
            ),
            onConfirm = { onConfirmImport() },
            onDismiss = { vm.showReplaceDialog = false },
            destructive = true,
            closeContentDescription = stringResource(R.string.w5_close),
            modifier = Modifier.testTag("import-replace-dialog"),
            confirmModifier = Modifier.testTag("import-replace-confirm"),
        )
    }
    val sharePayload = vm.exportPayload
    if (vm.showShareDialog && sharePayload != null && !demo) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.w4i_share_dialog_title),
            body = stringResource(
                R.string.w4i_share_dialog_body,
                ensureJsonFileName(sharePayload.fileName),
                pluralStringResource(
                    R.plurals.home_count_decks,
                    sharePayload.deckCount, sharePayload.deckCount,
                ),
                pluralStringResource(
                    R.plurals.home_count_questions,
                    sharePayload.questionCount, sharePayload.questionCount,
                ),
            ),
            confirmText = stringResource(R.string.w4i_share_confirm),
            dismissText = stringResource(R.string.w4_cancel),
            onConfirm = { confirmShareBackup() },
            onDismiss = { vm.showShareDialog = false },
            closeContentDescription = stringResource(R.string.w5_close),
        )
    }
}

/** Decorative status icon; the adjacent text label carries the meaning. */
@Composable
private fun StatusIcon(status: KnowlyStatus) {
    val palette = LocalKnowlyPalette.current
    val (accent, _) = palette.statusColors(status)
    KnowlyIcon(
        icon = when (status) {
            KnowlyStatus.Success -> KnowlyIcons.CircleCheck
            KnowlyStatus.Warning -> KnowlyIcons.TriangleAlert
            KnowlyStatus.Destructive -> KnowlyIcons.CircleX
            KnowlyStatus.Info -> KnowlyIcons.Info
            KnowlyStatus.Neutral -> KnowlyIcons.Info
        },
        tint = accent,
        modifier = Modifier.clearAndSetSemantics { },
    )
}

@Composable
private fun StatusHeading(status: KnowlyStatus, title: String) {
    val palette = LocalKnowlyPalette.current
    val (accent, _) = palette.statusColors(status)
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusIcon(status)
        Spacer(Modifier.width(KnowlySpacing.Sm))
        Text(
            text = title,
            style = KnowlyTextStyles.CardTitle,
            color = if (status == KnowlyStatus.Neutral) palette.foreground else accent,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
private fun StatusCard(status: KnowlyStatus, title: String, body: String) {
    KnowlyBanner(
        title = title,
        body = body,
        status = status,
    )
}

@Composable
private fun LabelCountRow(label: String, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = KnowlySpacing.Xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            style = KnowlyTextStyles.MonoCount,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
    }
}

/**
 * One validation error/warning: word label (never colour-only), then the
 * code, JSON path, and message as selectable text for bug reports.
 */
@Composable
private fun IssueCard(issue: ValidationError, isError: Boolean) {
    // List row (a bad import can list many): Flat, no shadow layer.
    KnowlyCard(variant = KnowlyCardVariant.Flat) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusIcon(if (isError) KnowlyStatus.Destructive else KnowlyStatus.Warning)
            Spacer(Modifier.width(KnowlySpacing.Sm))
            Text(
                text = stringResource(
                    if (isError) R.string.w3i_issue_error else R.string.w3i_issue_warning,
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Xs))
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
