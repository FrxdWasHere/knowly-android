package io.github.frxdwashere.knowly.feature.print.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySlider
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyRadius
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlySwitch
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.designsystem.rememberKnowlyFocus
import io.github.frxdwashere.knowly.core.designsystem.PaperSurface
import io.github.frxdwashere.knowly.core.model.DeckWireRoute
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.QuestionSurface
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.QuestionTypeInfo
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.feature.print.R
import io.github.frxdwashere.knowly.feature.print.builders.FlashcardSelection
import io.github.frxdwashere.knowly.feature.print.export.PrintExportFormat
import io.github.frxdwashere.knowly.feature.print.export.PrintImageLoader
import io.github.frxdwashere.knowly.feature.print.export.createDocumentIntent
import io.github.frxdwashere.knowly.feature.print.export.printDocument
import io.github.frxdwashere.knowly.feature.print.export.shareExportIntent
import io.github.frxdwashere.knowly.feature.print.export.writeExportToUri
import io.github.frxdwashere.knowly.feature.print.layout.PlacedAlign
import io.github.frxdwashere.knowly.feature.print.layout.PlacedText
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSelectionMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSheetLayout
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSubset
import io.github.frxdwashere.knowly.feature.print.model.HeaderAlign
import io.github.frxdwashere.knowly.feature.print.model.NumberStyle
import io.github.frxdwashere.knowly.feature.print.model.OptionCase
import io.github.frxdwashere.knowly.feature.print.model.PaperBreaks
import io.github.frxdwashere.knowly.feature.print.model.PaperFontScale
import io.github.frxdwashere.knowly.feature.print.model.PaperFooterStyle
import io.github.frxdwashere.knowly.feature.print.model.PaperOrientation
import io.github.frxdwashere.knowly.feature.print.model.PaperSizeId
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PdfExportMode
import io.github.frxdwashere.knowly.feature.print.model.PrintDocPalettes
import io.github.frxdwashere.knowly.feature.print.model.PrintDocThemes
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintStyle
import io.github.frxdwashere.knowly.feature.print.model.imageSources
import io.github.frxdwashere.knowly.feature.print.settings.FilePrintSettingsStore
import io.github.frxdwashere.knowly.feature.print.settings.PrintSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Flashcard type-filter chips (unification step 3, print
 * surface): both lists derive from the registry PRINT capability
 * flags split by deck-wire route, instead of a hardcoded
 * native-nine list. Native chips keep their resource labels
 * (keyed by native type) and QuestionType order; exam-grade
 * chips keep registry order and EN/FIL registry labels. Exact
 * contents/order pinned by PrintTypeFilterSurfaceTest.
 */
internal val PRINT_NATIVE_TYPE_LABEL_RES:
    List<Pair<ExamQuestionType, Int>> = run {
    val labelRes = mapOf(
        QuestionType.MULTIPLE_CHOICE to R.string.pr_type_mc,
        QuestionType.MULTIPLE_SELECT to R.string.pr_type_ms,
        QuestionType.TRUE_FALSE to R.string.pr_type_tf,
        QuestionType.FILL_BLANK to R.string.pr_type_fill,
        QuestionType.SHORT_ANSWER to R.string.pr_type_short,
        QuestionType.FLASHCARD to R.string.pr_type_flashcard,
        QuestionType.MATCHING to R.string.pr_type_matching,
        QuestionType.ORDERING to R.string.pr_type_ordering,
        QuestionType.WORD_BANK to R.string.pr_type_wordbank,
    )
    QuestionTypeRegistry
        .typesFor(QuestionSurface.PRINT)
        .filter { it.deckWireRoute == DeckWireRoute.NATIVE }
        .sortedBy { it.native!!.ordinal }
        .mapNotNull { info ->
            labelRes[info.native]?.let { info.exam to it }
        }
}

internal val PRINT_EXAM_GRADE_TYPES: List<QuestionTypeInfo> =
    QuestionTypeRegistry
        .typesFor(QuestionSurface.PRINT)
        .filter {
            it.deckWireRoute == DeckWireRoute.PRESERVED_EXAM_GRADE
        }

/**
 * Print studio: options + live paginated preview + print/share/save.
 * The preview renders the exact [PrintPage]s the PDF generator consumes,
 * inside [PaperSurface] so the sheet is always light. [rebuildDocument]
 * lets the host regenerate the document when options that affect content
 * (answer key, TOC, columns of questions) change.
 *
 * Base settings are shared (#96): with no explicit [initialOptions],
 * the studio starts from the device-wide stored settings
 * ([settingsStore], defaulting to one file in app-private storage)
 * and persists every change back, so deck/module/course/cheat-sheet/
 * exam/notebook printing all share one base. Passing
 * [initialOptions] makes the session caller-owned and non-persisting
 * (previews, tests, one-off documents).
 */
@Composable
fun PrintStudioScreen(
    document: PrintDocument,
    initialOptions: PrintOptions? = null,
    onBack: (() -> Unit)? = null,
    rebuildDocument: (PrintOptions) -> PrintDocument = { document },
    fileProviderAuthority: String? = null,
    modifier: Modifier = Modifier,
    settingsStore: PrintSettingsStore? = null,
    /** One-shot deck subdivision from the picker (Questions/Flashcards). */
    initialDeckPrintMode: DeckPrintMode? = null,
    /**
     * Save this exam configuration to the paper shelf (web
     * "Save to paper shelf"); null hides the action (demo,
     * non-exam documents). Returns true only when persisted.
     */
    onSaveToShelf: (suspend (PrintOptions) -> Boolean)? = null,
) {
    val context = LocalContext.current
    val store = remember(settingsStore, context) {
        settingsStore ?: FilePrintSettingsStore.inFilesDir(context.filesDir)
    }
    val sharedSettings = initialOptions == null
    var options by remember(document.title, store, initialOptions) {
        val loaded = initialOptions ?: store.load() ?: PrintOptions()
        mutableStateOf(
            if (initialDeckPrintMode != null) {
                loaded.copy(deckPrintMode = initialDeckPrintMode)
            } else {
                loaded
            },
        )
    }
    LaunchedEffect(options, sharedSettings, store) {
        if (sharedSettings) {
            withContext(Dispatchers.IO) { store.save(options) }
        }
    }
    val currentDocument = remember(options, document) { rebuildDocument(options) }
    // Content images: fetched/decoded bounded off the main thread,
    // keyed by the document's image sources so option changes that
    // rebuild the same document do not refetch. Until a source
    // lands (or fails) pagination reserves its figure box; once
    // prepared, the preview embeds the real image at its aspect
    // ratio — the same prepared map export embeds. A failed source
    // settles as the labelled placeholder figure.
    val imageSources = remember(currentDocument) {
        currentDocument.imageSources()
    }
    val imageState by produceState<Pair<
        Map<String, PreparedPrintImage>, Boolean,
        >?>(
        initialValue = null,
        imageSources,
    ) {
        value = null
        value = if (imageSources.isEmpty()) {
            emptyMap<String, PreparedPrintImage>() to true
        } else {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    PrintImageLoader.load(context, currentDocument)
                }.getOrDefault(emptyMap())
            }
            loaded to true
        }
    }
    val preparedImages = imageState?.first ?: emptyMap()
    val pendingImages = if (imageState == null) {
        imageSources.toSet()
    } else {
        emptySet()
    }
    // Pagination of a huge deck is real work: the first sheet set is
    // synchronous (no blank preview), later option changes coalesce
    // for a beat and paginate off the main thread, keeping the old
    // sheets visible meanwhile. Export never uses these pages — it
    // regenerates from the current document + options directly.
    val initialPages = remember(document.title) {
        PrintPaginator.paginate(
            currentDocument, options,
            pendingImageSources = imageSources.toSet(),
        )
    }
    val pages by produceState(
        initialPages, currentDocument, options,
        preparedImages, pendingImages,
    ) {
        delay(60)
        value = withContext(Dispatchers.Default) {
            PrintPaginator.paginate(
                currentDocument, options,
                images = preparedImages,
                pendingImageSources = pendingImages,
            )
        }
    }
    var pageIndex by remember(pages.size) { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val savedText = stringResource(R.string.pr_saved)
    val shelfSavedText = stringResource(R.string.pr_saved_shelf)
    val shelfFailedText =
        stringResource(R.string.pr_save_shelf_failed)
    val failedText = stringResource(R.string.pr_failed)
    val chooserTitle = stringResource(R.string.pr_share_chooser)
    val redrawnText = stringResource(R.string.pr_redrawn)

    var pendingSaveFormat by remember { mutableStateOf(PrintExportFormat.PDF) }
    // Double-tap guard + cancellable export for huge decks (#112).
    var exportJob by remember { mutableStateOf<Job?>(null) }
    val exportBusy = exportJob?.isActive == true
    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uri = result.data?.data
        if (uri != null && exportJob?.isActive != true) {
            exportJob = scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        writeExportToUri(
                            context, uri, currentDocument, options, pendingSaveFormat,
                        )
                    }
                    message = savedText
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    message = failedText
                }
            }
        }
    }

    fun share(format: PrintExportFormat) {
        if (exportJob?.isActive == true) return
        val authority = fileProviderAuthority
        if (authority == null) {
            message = failedText
            return
        }
        exportJob = scope.launch {
            try {
                val intent = withContext(Dispatchers.IO) {
                    shareExportIntent(
                        context, currentDocument, options, format, authority, chooserTitle,
                    )
                }
                context.startActivity(intent)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = failedText
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = KnowlySpacing.GutterCompact),
    ) {
        if (onBack != null) {
            KnowlyIconButton(
                icon = KnowlyIcons.ArrowLeft,
                contentDescription = stringResource(R.string.pr_back),
                onClick = onBack,
            )
        }
        KnowlyPageHeader(
            title = stringResource(R.string.pr_title),
            description = stringResource(R.string.pr_subtitle),
        )
        Spacer(Modifier.height(KnowlySpacing.Md))

        // Preview (always light paper).
        val page = pages.getOrNull(pageIndex.coerceIn(0, maxOf(0, pages.lastIndex)))
        if (page != null) {
            PaperSurface(modifier = Modifier.fillMaxWidth()) {
                PrintPagePreview(
                    page = page,
                    options = options,
                    documentThemeId = currentDocument.themeId,
                    images = preparedImages,
                    contentDescription = stringResource(
                        R.string.pr_preview_desc, page.number, page.totalPages,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(KnowlySpacing.Sm),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                KnowlyIconButton(
                    icon = KnowlyIcons.ChevronLeft,
                    contentDescription = stringResource(R.string.pr_previous_page),
                    onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) },
                    enabled = pageIndex > 0,
                )
                Text(
                    stringResource(R.string.pr_page_of, page.number, page.totalPages),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.foreground,
                    // Paging announces the new page; focus stays
                    // on the chevron that was pressed.
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                )
                KnowlyIconButton(
                    icon = KnowlyIcons.ChevronRight,
                    contentDescription = stringResource(R.string.pr_next_page),
                    onClick = { pageIndex = (pageIndex + 1).coerceAtMost(pages.lastIndex) },
                    enabled = pageIndex < pages.lastIndex,
                )
            }
        }

        // Actions.
        Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            KnowlyPrimaryButton(
                text = stringResource(R.string.pr_print),
                onClick = {
                    runCatching {
                        printDocument(
                            context, currentDocument, options,
                            preparedImages,
                        )
                    }
                        .onFailure { message = failedText }
                },
                modifier = Modifier.weight(1f),
                enabled = !exportBusy,
            )
            KnowlySecondaryButton(
                text = stringResource(R.string.pr_share_pdf),
                onClick = { share(PrintExportFormat.PDF) },
                modifier = Modifier.weight(1f),
                enabled = !exportBusy,
            )
            KnowlySecondaryButton(
                text = stringResource(R.string.pr_share_docx),
                onClick = { share(PrintExportFormat.DOCX) },
                modifier = Modifier.weight(1f),
                enabled = !exportBusy,
            )
        }
        if (onSaveToShelf != null) {
            Spacer(Modifier.height(KnowlySpacing.Xs))
            KnowlySecondaryButton(
                text = stringResource(R.string.pr_save_shelf),
                onClick = {
                    scope.launch {
                        message = if (
                            runCatching { onSaveToShelf(options) }
                                .getOrDefault(false)
                        ) {
                            shelfSavedText
                        } else {
                            shelfFailedText
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
                    .testTag("print-save-shelf"),
                enabled = !exportBusy,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Xs))
        Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            KnowlySecondaryButton(
                text = stringResource(R.string.pr_save_pdf),
                onClick = {
                    pendingSaveFormat = PrintExportFormat.PDF
                    saveLauncher.launch(
                        createDocumentIntent(currentDocument, PrintExportFormat.PDF, options),
                    )
                },
                modifier = Modifier.weight(1f),
            )
            KnowlySecondaryButton(
                text = stringResource(R.string.pr_save_docx),
                onClick = {
                    pendingSaveFormat = PrintExportFormat.DOCX
                    saveLauncher.launch(
                        createDocumentIntent(currentDocument, PrintExportFormat.DOCX, options),
                    )
                },
                modifier = Modifier.weight(1f),
            )
        }
        if (exportBusy) {
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
            ) {
                Text(
                    stringResource(R.string.pr_preparing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.foreground,
                    modifier = Modifier.weight(1f),
                )
                KnowlySecondaryButton(
                    text = stringResource(R.string.pr_cancel_export),
                    onClick = { exportJob?.cancel() },
                )
            }
        }
        message?.let {
            Spacer(Modifier.height(KnowlySpacing.Xs))
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.foreground,
                modifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                },
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Md))
        if (sharedSettings) {
            Text(
                text = stringResource(R.string.pr_shared_settings),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }


        // Deck subdivision + flashcard selection (#113).
        if (currentDocument.kind == PrintDocumentKind.DECK) {
            OptionLabel(stringResource(R.string.pr_deck_mode))
            ChipRow {
                KnowlyChip(
                    text = stringResource(R.string.pr_mode_questions),
                    selected = options.deckPrintMode == DeckPrintMode.QUESTIONS,
                    onClick = {
                        options = options.copy(
                            deckPrintMode = DeckPrintMode.QUESTIONS,
                        )
                    },
                )
                KnowlyChip(
                    text = stringResource(R.string.pr_mode_flashcards),
                    selected = options.deckPrintMode == DeckPrintMode.FLASHCARDS,
                    onClick = {
                        options = options.copy(
                            deckPrintMode = DeckPrintMode.FLASHCARDS,
                        )
                    },
                )
            }
            if (options.deckPrintMode == DeckPrintMode.FLASHCARDS) {
                FlashcardControls(
                    options = options,
                    poolSize = currentDocument.flashcardPoolSize,
                    onOptionsChange = { options = it },
                    onRedrawn = { message = redrawnText },
                )
            }
        }

        // Options.
        OptionLabel(stringResource(R.string.pr_paper))
        ChipRow {
            PaperSizeId.entries.forEach { size ->
                KnowlyChip(
                    text = when (size) {
                        PaperSizeId.CUSTOM ->
                            stringResource(R.string.pr_paper_custom)
                        PaperSizeId.LETTER ->
                            stringResource(R.string.pr_paper_letter)
                        PaperSizeId.LEGAL ->
                            stringResource(R.string.pr_paper_legal)
                        else -> size.wireName.uppercase()
                    },
                    selected = options.paper == size,
                    onClick = { options = options.copy(paper = size) },
                )
            }
        }
        if (options.paper == PaperSizeId.CUSTOM) {
            CustomPaperFields(
                options = options,
                onOptionsChange = { options = it },
            )
        }
        OptionLabel(stringResource(R.string.pr_orientation))
        ChipRow {
            KnowlyChip(
                text = stringResource(R.string.pr_portrait),
                selected = options.orientation == PaperOrientation.PORTRAIT,
                onClick = { options = options.copy(orientation = PaperOrientation.PORTRAIT) },
            )
            KnowlyChip(
                text = stringResource(R.string.pr_landscape),
                selected = options.orientation == PaperOrientation.LANDSCAPE,
                onClick = { options = options.copy(orientation = PaperOrientation.LANDSCAPE) },
            )
        }
        // Flowing subdivisions get the columns choice (#114);
        // flashcards are cut cards on an N-up grid — the grid is
        // their column layout, so no columns control there.
        val flashcardStudio = currentDocument.kind ==
            PrintDocumentKind.DECK &&
            options.deckPrintMode == DeckPrintMode.FLASHCARDS
        if (!flashcardStudio) {
            OptionLabel(stringResource(R.string.pr_columns))
            ChipRow {
                KnowlyChip(
                    text = stringResource(R.string.pr_one_column),
                    selected = options.columnCount == 1,
                    onClick = { options = options.copy(columns = 1) },
                )
                KnowlyChip(
                    text = stringResource(R.string.pr_two_columns),
                    selected = options.columnCount == 2,
                    onClick = { options = options.copy(columns = 2) },
                )
            }
            HintText(stringResource(R.string.pr_columns_hint))
        }
        // PDF export mode (#115): vector vs flattened printer-safe.
        OptionLabel(stringResource(R.string.pr_pdf_mode))
        ChipRow {
            KnowlyChip(
                text = stringResource(R.string.pr_pdf_vector),
                selected = options.pdfMode == PdfExportMode.VECTOR,
                onClick = { options = options.copy(pdfMode = PdfExportMode.VECTOR) },
            )
            KnowlyChip(
                text = stringResource(R.string.pr_pdf_flattened),
                selected = options.pdfMode == PdfExportMode.FLATTENED,
                onClick = {
                    options = options.copy(pdfMode = PdfExportMode.FLATTENED)
                },
            )
        }
        if (options.pdfMode == PdfExportMode.FLATTENED) {
            OptionLabel(stringResource(R.string.pr_pdf_flattened_dpi))
            ChipRow {
                PrintOptions.FLATTENED_DPI_CHOICES.forEach { dpi ->
                    KnowlyChip(
                        text = "$dpi DPI",
                        selected = options.effectiveFlattenedDpi == dpi,
                        onClick = { options = options.copy(flattenedDpi = dpi) },
                    )
                }
            }
            HintText(
                stringResource(
                    R.string.pr_pdf_flattened_hint,
                    options.effectiveFlattenedDpi,
                ),
            )
        } else if (pages.size > 60) {
            HintText(stringResource(R.string.pr_pdf_large_hint, pages.size))
        }
        OptionLabel(stringResource(R.string.pr_font_size))
        ChipRow {
            KnowlyChip(
                text = stringResource(R.string.pr_small),
                selected = options.fontSizePt == null &&
                        options.fontScale == PaperFontScale.SMALL,
                onClick = { options = options.copy(fontScale = PaperFontScale.SMALL, fontSizePt = null) },
            )
            KnowlyChip(
                text = stringResource(R.string.pr_normal),
                selected = options.fontSizePt == null &&
                        options.fontScale == PaperFontScale.NORMAL,
                onClick = { options = options.copy(fontScale = PaperFontScale.NORMAL, fontSizePt = null) },
            )
            KnowlyChip(
                text = stringResource(R.string.pr_large),
                selected = options.fontSizePt == null &&
                        options.fontScale == PaperFontScale.LARGE,
                onClick = { options = options.copy(fontScale = PaperFontScale.LARGE, fontSizePt = null) },
            )
        }
        OptionLabel(
            stringResource(R.string.pr_font_size_exact) +
                " · ${formatPt(options.bodyPt)} pt",
        )
        val exactFontDescription = stringResource(
            R.string.pr_font_size_exact_desc, formatPt(options.bodyPt),
        )
        val numberDotDescription =
            stringResource(R.string.pr_number_dot)
        val numberQDescription =
            stringResource(R.string.pr_number_q)
        val numberParenDescription =
            stringResource(R.string.pr_number_paren)
        val optionUpperDescription =
            stringResource(R.string.pr_option_upper)
        val optionLowerDescription =
            stringResource(R.string.pr_option_lower)
        KnowlySlider(
            value = options.bodyPt.toFloat().coerceIn(8f, 16f),
            onValueChange = { value ->
                val stepped = (value * 2).toInt() / 2.0
                options = options.copy(fontSizePt = stepped.coerceIn(8.0, 16.0))
            },
            valueRange = 8f..16f,
            steps = 15,
            modifier = Modifier.semantics {
                contentDescription = exactFontDescription
            },
        )
        OptionLabel(stringResource(R.string.pr_typeface))
        ChipRow {
            listOf(
                PaperTypeface.THEME to R.string.pr_typeface_theme,
                PaperTypeface.SANS to R.string.pr_typeface_sans,
                PaperTypeface.SERIF to R.string.pr_typeface_serif,
                PaperTypeface.MONO to R.string.pr_typeface_mono,
            ).forEach { (typeface, labelRes) ->
                KnowlyChip(
                    text = stringResource(labelRes),
                    selected = options.typeface == typeface,
                    onClick = { options = options.copy(typeface = typeface) },
                )
            }
        }
        OptionLabel(stringResource(R.string.pr_margins))
        ChipRow {
            KnowlyChip(
                text = stringResource(R.string.pr_margins_narrow),
                selected = options.margins == PrintMarginsMm.NARROW,
                onClick = { options = options.copy(margins = PrintMarginsMm.NARROW) },
            )
            KnowlyChip(
                text = stringResource(R.string.pr_margins_normal),
                selected = options.margins == PrintMarginsMm.HALF_INCH,
                onClick = { options = options.copy(margins = PrintMarginsMm.HALF_INCH) },
            )
            KnowlyChip(
                text = stringResource(R.string.pr_margins_wide),
                selected = options.margins == PrintMarginsMm.WIDE,
                onClick = { options = options.copy(margins = PrintMarginsMm.WIDE) },
            )
        }
        OptionLabel(
            stringResource(R.string.pr_spacing) + " · ${options.spacingPercent}%",
        )
        val spacingDescription = stringResource(
            R.string.pr_spacing_desc, options.spacingPercent,
        )
        KnowlySlider(
            value = options.spacingPercent.toFloat(),
            onValueChange = { value ->
                val stepped = (value / PrintOptions.SPACING_STEP).toInt() *
                    PrintOptions.SPACING_STEP
                options = options.copy(
                    spacingPercent = stepped.coerceIn(
                        PrintOptions.SPACING_MIN, PrintOptions.SPACING_MAX,
                    ),
                )
            },
            valueRange = PrintOptions.SPACING_MIN.toFloat()..PrintOptions.SPACING_MAX.toFloat(),
            steps = (PrintOptions.SPACING_MAX - PrintOptions.SPACING_MIN) /
                PrintOptions.SPACING_STEP - 1,
            modifier = Modifier.semantics {
                contentDescription = spacingDescription
            },
        )
        OptionLabel(stringResource(R.string.pr_style))
        ChipRow {
            KnowlyChip(
                text = stringResource(R.string.pr_style_design),
                selected = options.printStyle == PrintStyle.DESIGN,
                onClick = { options = options.copy(printStyle = PrintStyle.DESIGN) },
            )
            KnowlyChip(
                text = stringResource(R.string.pr_style_friendly),
                selected = options.printStyle == PrintStyle.FRIENDLY,
                onClick = { options = options.copy(printStyle = PrintStyle.FRIENDLY) },
            )
        }
        OptionLabel(stringResource(R.string.pr_footer))
        ChipRow {
            listOf(
                PaperFooterStyle.COUNT to R.string.pr_footer_count,
                PaperFooterStyle.OF to R.string.pr_footer_of,
                PaperFooterStyle.PLAIN to R.string.pr_footer_plain,
                PaperFooterStyle.NONE to R.string.pr_footer_none,
            ).forEach { (style, labelRes) ->
                KnowlyChip(
                    text = stringResource(labelRes),
                    selected = options.footerStyle == style,
                    onClick = { options = options.copy(footerStyle = style) },
                )
            }
        }
        // Two different settings, two labelled groups: they used
        // to share one "Numbering" row, so TalkBack heard two
        // selected chips with no hint that A./a. were a separate
        // choice (pr_option_case existed but was never shown).
        OptionLabel(stringResource(R.string.pr_number_style))
        ChipRow {
            KnowlyChip(
                text = "1.",
                selected = options.numberStyle == NumberStyle.DOT,
                onClick = { options = options.copy(numberStyle = NumberStyle.DOT) },
                modifier = Modifier.semantics {
                    contentDescription = numberDotDescription
                },
            )
            KnowlyChip(
                text = "Q1.",
                selected = options.numberStyle == NumberStyle.Q,
                onClick = { options = options.copy(numberStyle = NumberStyle.Q) },
                modifier = Modifier.semantics {
                    contentDescription = numberQDescription
                },
            )
            KnowlyChip(
                text = "(1)",
                selected = options.numberStyle == NumberStyle.PAREN,
                onClick = { options = options.copy(numberStyle = NumberStyle.PAREN) },
                modifier = Modifier.semantics {
                    contentDescription = numberParenDescription
                },
            )
        }
        OptionLabel(stringResource(R.string.pr_option_case))
        ChipRow {
            KnowlyChip(
                text = "A.",
                selected = options.optionCase == OptionCase.UPPER,
                onClick = { options = options.copy(optionCase = OptionCase.UPPER) },
                modifier = Modifier.semantics {
                    contentDescription = optionUpperDescription
                },
            )
            KnowlyChip(
                text = "a.",
                selected = options.optionCase == OptionCase.LOWER,
                onClick = { options = options.copy(optionCase = OptionCase.LOWER) },
                modifier = Modifier.semantics {
                    contentDescription = optionLowerDescription
                },
            )
        }
        OptionLabel(stringResource(R.string.pr_answer_lines) + " · ${options.answerLines}")
        val answerLinesDescription = stringResource(
            R.string.pr_answer_lines_desc, options.answerLines,
        )
        KnowlySlider(
            value = options.answerLines.toFloat(),
            onValueChange = { options = options.copy(answerLines = it.toInt().coerceIn(0, 8)) },
            valueRange = 0f..8f,
            steps = 7,
            modifier = Modifier.semantics {
                contentDescription = answerLinesDescription
            },
        )
        OptionLabel(stringResource(R.string.pr_breaks))
        ChipRow {
            listOf(
                PaperBreaks.FLOW to R.string.pr_breaks_flow,
                PaperBreaks.MODULES to R.string.pr_breaks_modules,
                PaperBreaks.LESSONS to R.string.pr_breaks_lessons,
            ).forEach { (breaks, labelRes) ->
                KnowlyChip(
                    text = stringResource(labelRes),
                    selected = options.breaks == breaks,
                    onClick = { options = options.copy(breaks = breaks) },
                )
            }
        }
        OptionLabel(stringResource(R.string.pr_header_align))
        ChipRow {
            KnowlyChip(
                text = stringResource(R.string.pr_header_left),
                selected = options.headerAlign == HeaderAlign.LEFT,
                onClick = { options = options.copy(headerAlign = HeaderAlign.LEFT) },
            )
            KnowlyChip(
                text = stringResource(R.string.pr_header_center),
                selected = options.headerAlign == HeaderAlign.CENTER,
                onClick = {
                    options = options.copy(headerAlign = HeaderAlign.CENTER)
                },
            )
        }
        OptionLabel(stringResource(R.string.pr_doc_theme))
        ChipRow {
            PrintDocThemes.all.forEach { theme ->
                KnowlyChip(
                    text = theme.label,
                    selected = options.resolvedDocTheme(
                        currentDocument.themeId,
                    ).id == theme.id,
                    onClick = {
                        options = options.copy(docThemeId = theme.id)
                    },
                )
            }
        }
        OptionLabel(stringResource(R.string.pr_palette))
        ChipRow {
            KnowlyChip(
                text = stringResource(R.string.pr_palette_theme),
                selected = options.resolvedPalette(
                    currentDocument.themeId,
                ) == null,
                onClick = { options = options.copy(paletteId = null) },
            )
            PrintDocPalettes.forTheme(
                options.resolvedDocTheme(currentDocument.themeId).id,
            ).forEach { palette ->
                KnowlyChip(
                    text = palette.label,
                    selected = options.paletteId == palette.id,
                    onClick = {
                        options = options.copy(paletteId = palette.id)
                    },
                    swatchColor = parsePrintColor(palette.accentHex),
                )
            }
        }
        KnowlyTextField(
            value = options.headerText
                ?: currentDocument.headerText ?: "",
            onValueChange = { text ->
                options = options.copy(headerText = text)
            },
            label = stringResource(R.string.pr_header_text),
        )
        OptionLabel(stringResource(R.string.pr_accent))
        ChipRow {
            listOf(
                "#c1282e" to R.string.pr_accent_red,
                "#2563eb" to R.string.pr_accent_blue,
                "#127a4a" to R.string.pr_accent_green,
                "#7c3aed" to R.string.pr_accent_purple,
                "#a05e0a" to R.string.pr_accent_amber,
                "#1f2937" to R.string.pr_accent_ink,
            ).forEach { (hex, labelRes) ->
                KnowlyChip(
                    text = stringResource(labelRes),
                    selected = options.accentHex.equals(hex, ignoreCase = true),
                    onClick = { options = options.copy(accentHex = hex) },
                    // The colour choice itself, not just its name.
                    swatchColor = parsePrintColor(hex),
                )
            }
        }
        if (!flashcardStudio) {
            SwitchRow(
                label = stringResource(R.string.pr_cover),
                checked = options.includeCover,
                onCheckedChange = { options = options.copy(includeCover = it) },
            )
            SwitchRow(
                label = stringResource(R.string.pr_cover_as_page),
                checked = options.coverAsPage,
                onCheckedChange = { options = options.copy(coverAsPage = it) },
            )
        }
        SwitchRow(
            label = stringResource(R.string.pr_toc),
            checked = options.includeToc,
            onCheckedChange = { options = options.copy(includeToc = it) },
        )
        SwitchRow(
            label = stringResource(R.string.pr_answer_key),
            checked = options.includeAnswerKey,
            onCheckedChange = { options = options.copy(includeAnswerKey = it) },
        )
        SwitchRow(
            label = stringResource(R.string.pr_notes_lines),
            checked = options.includeNotesLines,
            onCheckedChange = { options = options.copy(includeNotesLines = it) },
        )
        SwitchRow(
            label = stringResource(R.string.pr_running_header),
            checked = options.runningHeader,
            onCheckedChange = { options = options.copy(runningHeader = it) },
        )
        Spacer(Modifier.height(KnowlySpacing.Md))
        KnowlySecondaryButton(
            text = stringResource(R.string.pr_reset_settings),
            onClick = { options = PrintOptions() },
        )
        Spacer(Modifier.height(KnowlySpacing.Xl))
    }
}

private fun formatPt(pt: Double): String =
    if (pt == pt.toInt().toDouble()) pt.toInt().toString() else pt.toString()


/**
 * Flashcard pool + selection controls (web #113): subset and type
 * filters first, then How many — all / random N (typable count +
 * Redraw, seed persisted in options) / range From..To. The hint
 * always states the clamped numbers that actually print; on an
 * empty pool the inputs disable instead of claiming "1 of 0".
 */
@Composable
private fun FlashcardControls(
    options: PrintOptions,
    poolSize: Int?,
    onOptionsChange: (PrintOptions) -> Unit,
    onRedrawn: () -> Unit,
) {
    val pool = poolSize ?: 0
    val normalized = FlashcardSelection.normalize(options, pool)
    val printing = when (normalized.mode) {
        FlashcardSelectionMode.ALL -> pool
        FlashcardSelectionMode.RANDOM -> minOf(normalized.count, pool)
        FlashcardSelectionMode.RANGE ->
            if (pool == 0) 0 else normalized.end - normalized.start + 1
    }
    OptionLabel(stringResource(R.string.pr_which_cards))
    ChipRow {
        listOf(
            FlashcardSubset.ALL to R.string.pr_subset_all,
            FlashcardSubset.DUE to R.string.pr_subset_due,
            FlashcardSubset.MISSED to R.string.pr_subset_missed,
            FlashcardSubset.BOOKMARKED to R.string.pr_subset_bookmarked,
        ).forEach { (subset, labelRes) ->
            KnowlyChip(
                text = stringResource(labelRes),
                selected = options.flashcardSubset == subset,
                onClick = {
                    onOptionsChange(options.copy(flashcardSubset = subset))
                },
            )
        }
    }
    OptionLabel(stringResource(R.string.pr_type_filter))
    ChipRow {
        KnowlyChip(
            text = stringResource(R.string.pr_type_all),
            selected = options.flashcardTypeFilter == null,
            onClick = {
                onOptionsChange(options.copy(flashcardTypeFilter = null))
            },
        )
        // All 29 deck-wire types, derived from the registry
        // PRINT flags (see PRINT_NATIVE_TYPE_LABEL_RES /
        // PRINT_EXAM_GRADE_TYPES above).
        PRINT_NATIVE_TYPE_LABEL_RES.forEach { (type, labelRes) ->
            KnowlyChip(
                text = stringResource(labelRes),
                selected = options.flashcardTypeFilter == type,
                onClick = {
                    onOptionsChange(options.copy(flashcardTypeFilter = type))
                },
            )
        }
        val language = LocalConfiguration.current.locales[0].language
        val filipino = language.startsWith("fil") ||
            language.startsWith("tl")
        PRINT_EXAM_GRADE_TYPES.forEach { info ->
            KnowlyChip(
                text = info.label(filipino),
                selected = options.flashcardTypeFilter == info.exam,
                onClick = {
                    onOptionsChange(
                        options.copy(flashcardTypeFilter = info.exam),
                    )
                },
            )
        }
    }
    OptionLabel(stringResource(R.string.pr_how_many))
    ChipRow {
        listOf(
            FlashcardSelectionMode.ALL to R.string.pr_selection_all,
            FlashcardSelectionMode.RANDOM to R.string.pr_selection_random,
            FlashcardSelectionMode.RANGE to R.string.pr_selection_range,
        ).forEach { (mode, labelRes) ->
            KnowlyChip(
                text = stringResource(labelRes),
                selected = options.flashcardSelectionMode == mode,
                onClick = {
                    onOptionsChange(options.copy(flashcardSelectionMode = mode))
                },
            )
        }
    }
    when (options.flashcardSelectionMode) {
        FlashcardSelectionMode.RANDOM -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectionNumberField(
                    value = options.flashcardSelectionCount,
                    label = stringResource(R.string.pr_cards_to_draw),
                    enabled = pool > 0,
                    modifier = Modifier.weight(1f),
                ) { count ->
                    onOptionsChange(
                        options.copy(flashcardSelectionCount = count),
                    )
                }
                KnowlySecondaryButton(
                    text = stringResource(R.string.pr_redraw),
                    onClick = {
                        onOptionsChange(
                            options.copy(
                                flashcardSelectionSeed =
                                    "flashcard-print-" +
                                        System.currentTimeMillis(),
                            ),
                        )
                        onRedrawn()
                    },
                    enabled = pool > 0,
                )
            }
        }
        FlashcardSelectionMode.RANGE -> {
            Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                SelectionNumberField(
                    value = options.flashcardSelectionStart,
                    label = stringResource(R.string.pr_range_from),
                    enabled = pool > 0,
                    modifier = Modifier.weight(1f),
                ) { start ->
                    onOptionsChange(
                        options.copy(flashcardSelectionStart = start),
                    )
                }
                SelectionNumberField(
                    value = options.flashcardSelectionEnd,
                    label = stringResource(R.string.pr_range_to),
                    enabled = pool > 0,
                    modifier = Modifier.weight(1f),
                ) { end ->
                    onOptionsChange(options.copy(flashcardSelectionEnd = end))
                }
            }
        }
        FlashcardSelectionMode.ALL -> Unit
    }
    // Typable cards per page (#116): any count up to the sheet's
    // ceiling; at 6+ the backs are answer-only.
    val ceiling = options.cardsPerPageCeiling()
    val perPage = options.effectiveCardsPerPage()
    OptionLabel(stringResource(R.string.pr_cards_per_page))
    CardsPerPageField(
        value = perPage,
        max = ceiling,
        label = stringResource(R.string.pr_cards_per_page),
    ) { count ->
        onOptionsChange(options.copy(flashcardCardsPerPage = count))
    }
    HintText(stringResource(R.string.pr_cards_per_page_max, ceiling))
    if (FlashcardSheetLayout.flashcardBackOmitsExplanation(perPage)) {
        HintText(stringResource(R.string.pr_answer_only_backs, perPage))
    }
    Text(
        text = if (pool == 0) {
            stringResource(R.string.pr_no_cards)
        } else {
            stringResource(
                R.string.pr_printing_cards,
                printing,
                pluralStringResource(
                    R.plurals.pr_count_cards, pool, pool,
                ),
            )
        },
        style = MaterialTheme.typography.bodyMedium,
        color = LocalKnowlyPalette.current.mutedForeground,
        modifier = Modifier
            .padding(top = KnowlySpacing.Xs)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Small muted explanation under an option group. */
@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = LocalKnowlyPalette.current.mutedForeground,
        modifier = Modifier
            .padding(top = KnowlySpacing.Xs)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * Typable cards-per-page count (#116). The draft is the only thing
 * typing changes: the count commits on focus loss / IME Done,
 * clamped to the sheet ceiling, and merely tabbing through commits
 * nothing — so intermediate keystrokes ("1" on the way to "12")
 * never rebuild the preview or flash explanations back on, and an
 * untouched effective value never overwrites a larger typed count
 * after a paper change. Invalid/empty drafts revert.
 */
@Composable
private fun CardsPerPageField(
    value: Int,
    max: Int,
    label: String,
    onValueChange: (Int) -> Unit,
) {
    var draft by remember { mutableStateOf(value.toString()) }
    var focused by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }
    // Follow external changes (paper ceiling, reset) only while the
    // field is not being edited.
    LaunchedEffect(value, focused) {
        if (!focused) {
            draft = value.toString()
            dirty = false
        }
    }
    fun commit() {
        if (!dirty) return
        val parsed = draft.toIntOrNull()
        if (parsed != null) {
            val clamped = FlashcardSheetLayout.clampCardsPerPage(parsed, max)
            onValueChange(clamped)
            draft = clamped.toString()
        } else {
            draft = value.toString()
        }
        dirty = false
    }
    KnowlyTextField(
        value = draft,
        onValueChange = { raw ->
            draft = raw.filter { it.isDigit() }.take(3)
            dirty = true
        },
        label = label,
        supportingText = "1–$max",
        modifier = Modifier.onFocusChanged { state ->
            val wasFocused = focused
            focused = state.isFocused
            if (wasFocused && !state.isFocused) commit()
        },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { commit() }),
    )
}

/**
 * Typable selection number. Local text keeps partial input ("", "2"
 * on the way to "20") from snapping back; only a parseable positive
 * integer reaches options, and the hint above states the clamped
 * value that prints.
 */
@Composable
private fun SelectionNumberField(
    value: Int,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onValueChange: (Int) -> Unit,
) {
    var text by remember(label) { mutableStateOf(value.toString()) }
    // Follow external changes (reset, pool-driven defaults) when the
    // field is not mid-edit with a different parseable value.
    LaunchedEffect(value) {
        if (text.toIntOrNull() != value && text.isNotEmpty()) {
            text = value.toString()
        }
    }
    KnowlyTextField(
        value = text,
        onValueChange = { raw ->
            val digits = raw.filter { it.isDigit() }.take(6)
            text = digits
            digits.toIntOrNull()?.takeIf { it >= 1 }?.let(onValueChange)
        },
        label = label,
        enabled = enabled,
        modifier = modifier,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = KeyboardType.Number,
        ),
    )
}

/**
 * Custom sheet dimensions with mm/inch unit. Text state is local so
 * partial input ("2", "") never snaps back; only a parseable
 * positive number reaches [PrintOptions]. Switching unit converts
 * the numbers so the physical sheet stays the same.
 */
@Composable
private fun CustomPaperFields(
    options: PrintOptions,
    onOptionsChange: (PrintOptions) -> Unit,
) {
    val custom = options.customPaper
    var widthText by remember(custom.unitInches) {
        mutableStateOf(formatPt(custom.width))
    }
    var heightText by remember(custom.unitInches) {
        mutableStateOf(formatPt(custom.height))
    }
    val unitLabel = stringResource(
        if (custom.unitInches) {
            R.string.pr_unit_inches
        } else {
            R.string.pr_unit_mm
        },
    )
    val invalidText = stringResource(R.string.pr_custom_invalid)
    fun invalid(raw: String): Boolean =
        raw.isNotBlank() &&
            raw.toDoubleOrNull()?.let { it > 0.0 && it.isFinite() } != true
    Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
        KnowlyTextField(
            value = widthText,
            onValueChange = { text ->
                widthText = text
                text.toDoubleOrNull()?.takeIf { it > 0.0 && it.isFinite() }
                    ?.let { width ->
                        onOptionsChange(
                            options.copy(
                                customPaper = custom.copy(width = width),
                            ),
                        )
                    }
            },
            label = stringResource(R.string.pr_custom_width),
            // Unit in the field itself: the unit chips below are
            // a separate stop, so the field alone must say
            // whether 210 means millimetres or inches.
            supportingText = unitLabel,
            errorText = if (invalid(widthText)) invalidText else null,
            modifier = Modifier.weight(1f),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
            ),
        )
        KnowlyTextField(
            value = heightText,
            onValueChange = { text ->
                heightText = text
                text.toDoubleOrNull()?.takeIf { it > 0.0 && it.isFinite() }
                    ?.let { height ->
                        onOptionsChange(
                            options.copy(
                                customPaper = custom.copy(height = height),
                            ),
                        )
                    }
            },
            label = stringResource(R.string.pr_custom_height),
            supportingText = unitLabel,
            errorText = if (invalid(heightText)) invalidText else null,
            modifier = Modifier.weight(1f),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
            ),
        )
    }
    OptionLabel(stringResource(R.string.pr_custom_unit))
    ChipRow {
        KnowlyChip(
            text = stringResource(R.string.pr_unit_mm),
            selected = !custom.unitInches,
            onClick = {
                if (custom.unitInches) {
                    onOptionsChange(
                        options.copy(
                            customPaper = custom.copy(
                                width = custom.width * 25.4,
                                height = custom.height * 25.4,
                                unitInches = false,
                            ),
                        ),
                    )
                }
            },
        )
        KnowlyChip(
            text = stringResource(R.string.pr_unit_inches),
            selected = custom.unitInches,
            onClick = {
                if (!custom.unitInches) {
                    onOptionsChange(
                        options.copy(
                            customPaper = custom.copy(
                                width = custom.width / 25.4,
                                height = custom.height / 25.4,
                                unitInches = true,
                            ),
                        ),
                    )
                }
            },
        )
    }
}

@Composable
private fun OptionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = LocalKnowlyPalette.current.foreground,
        modifier = Modifier.padding(top = KnowlySpacing.Sm, bottom = KnowlySpacing.Xxs),
    )
}

/**
 * Option chips wrap, never scroll sideways: the old horizontal
 * scroll strip hid most options off the right edge with no
 * affordance — at 200% text (and in Filipino, where labels run
 * long: "Bagong pahina bawat aralin") whole choices were
 * undiscoverable, and the nested scroll fought the studio's
 * vertical scroll. Create's ChipRow already wraps the same way.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
    ) {
        content()
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val palette = LocalKnowlyPalette.current
    val focus = rememberKnowlyFocus()
    // The whole row toggles, not just the 48dp switch at its end:
    // the label was a dead tap target the full width of the studio.
    // One semantics node carries label + switch state; the inner
    // switch paints only (interactive = false), no duplicate node.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = KnowlyMinTarget)
            .clip(RoundedCornerShape(KnowlyRadius.Md))
            .then(focus.modifier(RoundedCornerShape(KnowlyRadius.Md), palette.ring))
            // Canonical toggle semantics (KnowlySwitch fix):
            // toggleable is the one merge root carrying OnClick +
            // toggleableState + Role.Switch; the label semantics
            // merge into it.
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = palette.primary),
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .semantics {
                contentDescription = label
            }
            .padding(vertical = KnowlySpacing.Xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = palette.foreground,
            // Weight, not SpaceBetween alone: at 200% a long label
            // ("Header sa bawat pahina") must wrap in the space
            // left of the 48dp switch, never squeeze it.
            modifier = Modifier.weight(1f),
        )
        KnowlySwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            contentDescription = label,
            interactive = false,
        )
    }
}

/** Renders one paginated sheet at preview scale. Always light. */
@Composable
fun PrintPagePreview(
    page: PrintPage,
    options: PrintOptions,
    contentDescription: String,
    /** Document's own theme, for THEME typeface resolution. */
    documentThemeId: String? = null,
    modifier: Modifier = Modifier,
    /** Prepared content images to embed on the sheet. */
    images: Map<String, PreparedPrintImage> = emptyMap(),
) {
    val textMeasurer = rememberTextMeasurer()
    // Bucketed sheet width in px, learned at first layout, so
    // figures decode sampled toward their on-screen size. 0 =
    // not laid out yet; decode waits for it rather than guessing
    // a width and decoding twice. Bucketing keeps minor width
    // changes from re-decoding the sheet.
    var previewWidthPx by remember { mutableIntStateOf(0) }
    // Decode this sheet's figures off the main thread (sampled,
    // deduplicated by source — see PrintPreviewBitmaps). The
    // value is deliberately not reset when the sheet changes:
    // the previous sheet's bitmaps stay until the new decode
    // lands, so shared figures do not flicker on a page flip and
    // new figures pop into their reserved boxes when ready.
    // Paper and text draw immediately either way.
    val bitmaps by produceState<Map<String, ImageBitmap>>(
        initialValue = emptyMap(),
        page.images, page.geometry.widthPt, previewWidthPx, images,
    ) {
        if (previewWidthPx > 0) {
            value = decodePreviewBitmaps(
                placedImages = page.images,
                pageWidthPt = page.geometry.widthPt,
                previewWidthPx = previewWidthPx,
                images = images,
            )
        }
    }
    val palette = LocalKnowlyPalette.current
    val aspect = (page.geometry.widthPt / page.geometry.heightPt).toFloat()
    Box(
        modifier = modifier
            .aspectRatio(aspect)
            .onSizeChanged { size ->
                val bucketed = bucketPreviewWidthPx(size.width)
                if (bucketed != previewWidthPx) {
                    previewWidthPx = bucketed
                }
            }
            .clip(RoundedCornerShape(4.dp))
            .background(parsePrintColor(page.paperHex))
            .border(1.dp, palette.border, RoundedCornerShape(4.dp))
            .semantics {
                // The sheet is a canvas: without the placed text
                // in the description a TalkBack user hears only
                // "page 1 of 4" and cannot check what will print.
                this.contentDescription =
                    printPreviewDescription(
                        contentDescription,
                        previewPlacedLines(page.texts),
                    )
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val scale = size.width / page.geometry.widthPt.toFloat()
            // Themed light paper, always.
            drawRect(parsePrintColor(page.paperHex), size = size)
            // Embedded figures first, border rects stroke on top.
            for (placed in page.images) {
                val bitmap: ImageBitmap = bitmaps[placed.source] ?: continue
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(
                        (placed.xPt * scale).toInt(),
                        (placed.yPt * scale).toInt(),
                    ),
                    dstSize = IntSize(
                        (placed.widthPt * scale).toInt().coerceAtLeast(1),
                        (placed.heightPt * scale).toInt().coerceAtLeast(1),
                    ),
                )
            }
            for (rect in page.rects) {
                val topLeft = Offset(rect.xPt.toFloat() * scale, rect.yPt.toFloat() * scale)
                val rectSize = Size(
                    rect.widthPt.toFloat() * scale,
                    rect.heightPt.toFloat() * scale,
                )
                rect.fillHex?.let { drawRect(parsePrintColor(it), topLeft, rectSize) }
                rect.strokeHex?.let {
                    drawRect(
                        parsePrintColor(it), topLeft, rectSize,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = maxOf(0.75f, rect.strokeWidthPt.toFloat() * scale),
                        ),
                    )
                }
            }
            for (rule in page.rules) {
                drawLine(
                    color = parsePrintColor(rule.colorHex),
                    start = Offset(rule.x1Pt.toFloat() * scale, rule.y1Pt.toFloat() * scale),
                    end = Offset(rule.x2Pt.toFloat() * scale, rule.y2Pt.toFloat() * scale),
                    strokeWidth = maxOf(0.75f, rule.widthPt.toFloat() * scale),
                )
            }
            for (text in page.texts) {
                if (text.text.isEmpty()) continue
                val style = TextStyle(
                    color = parsePrintColor(text.colorHex),
                    // Canvas coordinates are px; TextStyle fontSize
                    // is sp, which Compose multiplies by density *
                    // fontScale. Passing pt*scale as sp rendered
                    // preview text ~density x too large, re-wrapping
                    // placed lines over the lines below (cover title
                    // over its rule/subtitle, CI 51493540601 frames).
                    // Paper also must not grow with system font
                    // scale, so divide both back out.
                    fontSize = previewFontSizeSp(
                        fontSizePt = text.fontSizePt,
                        scalePxPerPt = scale.toDouble(),
                        density = density,
                        fontScale = fontScale,
                    ).sp,
                    fontWeight = if (text.bold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (text.italic) FontStyle.Italic else FontStyle.Normal,
                    fontFamily = when {
                        // Code runs (fenced lines and inline
                        // spans) are mono whatever the document
                        // face, as in vector PDF.
                        text.mono -> FontFamily.Monospace
                        options.typeface == PaperTypeface.SERIF ||
                            (options.typeface == PaperTypeface.THEME &&
                                options.resolvedDocTheme(documentThemeId).typeface ==
                                PaperTypeface.SERIF) -> FontFamily.Serif
                        options.typeface == PaperTypeface.MONO ||
                            (options.typeface == PaperTypeface.THEME &&
                                options.resolvedDocTheme(documentThemeId).typeface ==
                                PaperTypeface.MONO) -> FontFamily.Monospace
                        else -> FontFamily.SansSerif
                    },
                    textAlign = when (text.align) {
                        PlacedAlign.LEFT -> TextAlign.Left
                        PlacedAlign.CENTER -> TextAlign.Center
                        PlacedAlign.RIGHT -> TextAlign.Right
                    },
                )
                val layout = textMeasurer.measure(
                    text = text.text,
                    style = style,
                    constraints = Constraints(
                        maxWidth = (text.widthPt * scale).toInt().coerceAtLeast(1),
                    ),
                )
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(text.xPt.toFloat() * scale, text.yPt.toFloat() * scale),
                )
            }
        }
    }
}

/**
 * Preview font size in sp for a placed [fontSizePt] at
 * [scalePxPerPt] canvas px per point. Compose converts sp to px
 * by multiplying by [density] * [fontScale], so both divide back
 * out: the rendered px size is exactly fontSizePt * scalePxPerPt,
 * matching pagination/PDF and independent of system font scale
 * (paper is paper). Degenerate density/fontScale fall back to 1.
 */
internal fun previewFontSizeSp(
    fontSizePt: Double,
    scalePxPerPt: Double,
    density: Float,
    fontScale: Float,
): Float {
    val divisor = density.toDouble() * fontScale.toDouble()
    val px = fontSizePt * scalePxPerPt
    return (if (divisor > 0.0) px / divisor else px).toFloat()
}

fun parsePrintColor(hex: String): Color {
    val raw = hex.trim().removePrefix("#")
    val value = raw.toLongOrNull(16) ?: return Color(0xFF1F2937)
    return when (raw.length) {
        3 -> Color(
            (((value shr 8) and 0xF).toInt() * 17),
            (((value shr 4) and 0xF).toInt() * 17),
            ((value and 0xF).toInt() * 17),
        )
        6 -> Color(0xFF000000L or value)
        8 -> Color(value)
        else -> Color(0xFF1F2937)
    }
}

/**
 * Placed runs merged back into lines for the TalkBack
 * description: runs sharing a baseline (an inline code span
 * between prose runs, a bullet marker beside its item, a
 * question number beside its prompt) read as one line, not
 * as fragments separated by full stops. Runs join directly
 * when either side already carries the spacing or closing
 * punctuation, with a space otherwise (marker/number beside
 * its text, table cells on one row).
 */
internal fun previewPlacedLines(texts: List<PlacedText>): List<String> {
    val lines = mutableListOf<String>()
    var lineY: Double? = null
    for (text in texts) {
        if (text.text.isEmpty()) continue
        if (lineY == text.yPt && lines.isNotEmpty()) {
            val line = lines.last()
            val separator = if (
                line.isEmpty() ||
                line.last().isWhitespace() ||
                text.text.first().isWhitespace() ||
                text.text.first() in ".,;:!?)]}"
            ) {
                ""
            } else {
                " "
            }
            lines[lines.lastIndex] = line + separator + text.text
        } else {
            lines += text.text
            lineY = text.yPt
        }
    }
    return lines
}

/**
 * TalkBack description for one preview sheet: the caller's
 * "page X of Y" plus the sheet's placed text in placement
 * order, capped so a dense page stays one listenable
 * utterance. Blank/duplicate-adjacent runs (rules, repeated
 * headers) are dropped; an ellipsis marks truncation.
 */
internal fun printPreviewDescription(
    base: String,
    placedTexts: List<String>,
    maxChars: Int = 600,
): String {
    val runs = placedTexts
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .fold(mutableListOf<String>()) { acc, run ->
            if (acc.lastOrNull() != run) acc += run
            acc
        }
    if (runs.isEmpty()) return base
    val joined = runs.joinToString(". ")
    val shown = if (joined.length <= maxChars) {
        joined
    } else {
        joined.take(maxChars).trimEnd() + "…"
    }
    return "$base $shown"
}
