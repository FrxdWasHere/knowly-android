package io.github.frxdwashere.knowly.feature.notebooks.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySearchField
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySlider
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.feature.notebooks.R
import io.github.frxdwashere.knowly.feature.notebooks.data.BundleException
import io.github.frxdwashere.knowly.feature.notebooks.data.BundleLimits
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookBundleCodec
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookLibrary
import io.github.frxdwashere.knowly.feature.notebooks.data.readBytesCapped
import io.github.frxdwashere.knowly.feature.notebooks.media.NotebookAudioPlayer
import io.github.frxdwashere.knowly.feature.notebooks.media.NotebookAudioRecorder
import io.github.frxdwashere.knowly.feature.notebooks.media.NotebookImageImporter
import io.github.frxdwashere.knowly.feature.notebooks.media.NotebookPdfImporter
import io.github.frxdwashere.knowly.feature.notebooks.media.formatRecordingTime
import io.github.frxdwashere.knowly.feature.notebooks.media.mediaDecodeSampleSize
import io.github.frxdwashere.knowly.feature.notebooks.model.EraserMode
import io.github.frxdwashere.knowly.feature.notebooks.model.HIGHLIGHTER_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.NOTE_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteBounds
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePage
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteTool
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookMeta
import io.github.frxdwashere.knowly.feature.notebooks.model.PEN_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
import io.github.frxdwashere.knowly.feature.notebooks.model.ShapeKind
import io.github.frxdwashere.knowly.feature.notebooks.model.newNotebookId
import io.github.frxdwashere.knowly.feature.notebooks.model.useDarkInkOn
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Notebook library + editor screens (Bound Edition, EN/FIL via string
 * resources). The host supplies the store-backed [NotebookLibrary] /
 * [NotebookController] and media implementations; export/share intents are
 * host callbacks because FileProvider/manifest wiring is app-owned.
 */

@Composable
fun NotebookLibraryScreen(
    library: NotebookLibrary,
    onOpenNotebook: (String) -> Unit,
    onExportJson: (notebookId: String, title: String) -> Unit = { _, _ -> },
    onExportZip: (notebookId: String, title: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val state by library.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<NotebookMeta?>(null) }
    var deleteTarget by remember { mutableStateOf<NotebookMeta?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val importFailed = stringResource(R.string.nb_import_failed)

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                // Capped stream: MAX_BUNDLE_BYTES is refused while
                // reading, not after allocating the whole pick.
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)
                        ?.use { readBytesCapped(it, BundleLimits.MAX_BUNDLE_BYTES) }
                } ?: throw BundleException("Could not open file, or it is too large")
                val name = uri.lastPathSegment.orEmpty().lowercase()
                val isZip = name.endsWith(".zip") ||
                    (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())
                val result = library.importBundle(bytes, isZip)
                onOpenNotebook(result.notebook.meta.id)
            } catch (_: Exception) {
                message = importFailed
            }
        }
    }

    LaunchedEffect(Unit) { library.refresh() }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = KnowlySpacing.GutterCompact),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        item(contentType = "header") {
            KnowlyPageHeader(
                title = stringResource(R.string.nb_title),
                description = stringResource(R.string.nb_subtitle),
            )
            Spacer(Modifier.height(KnowlySpacing.Md))
            KnowlySearchField(
                value = state.query,
                onValueChange = { library.setQuery(it) },
                label = stringResource(R.string.nb_search),
                // Web #121: clear must actually clear.
                clearContentDescription = stringResource(R.string.nb_clear_search),
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
            Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                KnowlyPrimaryButton(
                    text = stringResource(R.string.nb_new),
                    onClick = { showCreate = true },
                    modifier = Modifier.weight(1f),
                )
                KnowlySecondaryButton(
                    text = stringResource(R.string.nb_import),
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/json", "application/zip", "application/octet-stream"),
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            message?.let {
                Spacer(Modifier.height(KnowlySpacing.Xs))
                // Async import result: announce it, do not leave
                // it as silent text a TalkBack user must hunt for.
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Sm))
        }
        if (!state.loading && state.visible.isEmpty()) {
            item(contentType = "empty") {
                KnowlyEmptyState(
                    title = stringResource(
                        if (state.query.isBlank()) R.string.nb_empty_title else R.string.nb_no_results,
                    ),
                    body = stringResource(R.string.nb_empty_body),
                )
            }
        }
        items(state.visible, key = { it.id }, contentType = { "notebook-row" }) { meta ->
            NotebookRow(
                meta = meta,
                onOpen = { onOpenNotebook(meta.id) },
                onFavorite = { scope.launch { library.setFavorite(meta.id, !meta.favorite) } },
                onRename = { renameTarget = meta },
                onDuplicate = { scope.launch { library.duplicate(meta.id) } },
                onDelete = { deleteTarget = meta },
                onExportJson = { onExportJson(meta.id, meta.title) },
                onExportZip = { onExportZip(meta.id, meta.title) },
            )
        }
        item(contentType = "spacer") { Spacer(Modifier.height(KnowlySpacing.Xl)) }
    }

    if (showCreate) {
        NotebookCreateDialog(
            onDismiss = { showCreate = false },
            onCreate = { title, subject, template, color ->
                showCreate = false
                scope.launch {
                    val notebook = library.create(title, subject, template, color)
                    onOpenNotebook(notebook.meta.id)
                }
            },
        )
    }
    renameTarget?.let { meta ->
        var title by remember(meta.id) { mutableStateOf(meta.title) }
        KnowlyDialog(
            title = stringResource(R.string.nb_rename),
            confirmText = stringResource(R.string.nb_save),
            dismissText = stringResource(R.string.nb_cancel),
            onConfirm = {
                renameTarget = null
                scope.launch { library.rename(meta.id, title) }
            },
            onDismiss = { renameTarget = null },
        ) {
            KnowlyTextField(
                value = title,
                onValueChange = { title = it },
                label = stringResource(R.string.nb_title_label),
            )
        }
    }
    deleteTarget?.let { meta ->
        KnowlyConfirmDialog(
            title = stringResource(R.string.nb_delete_title),
            body = stringResource(R.string.nb_delete_body, meta.title),
            confirmText = stringResource(R.string.nb_delete),
            dismissText = stringResource(R.string.nb_cancel),
            destructive = true,
            onConfirm = {
                deleteTarget = null
                scope.launch { library.delete(meta.id) }
            },
            onDismiss = { deleteTarget = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotebookRow(
    meta: NotebookMeta,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onExportJson: () -> Unit,
    onExportZip: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    KnowlyCard(
        onClick = onOpen,
        contentDescription = meta.title,
        variant = KnowlyCardVariant.Flat,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(parseNoteColor(meta.color, palette.primary)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = meta.emoji.ifBlank { meta.title.take(1).uppercase() },
                    style = MaterialTheme.typography.titleMedium,
                    // Ink follows the arbitrary fill colour: white
                    // on NOTE_COLORS is only 2.0-3.5:1. Unparseable
                    // colours fall back to primary/onPrimary above.
                    color = when (useDarkInkOn(meta.color)) {
                        true -> androidx.compose.ui.graphics.Color.Black
                        false -> androidx.compose.ui.graphics.Color.White
                        null -> palette.onPrimary
                    },
                )
            }
            Spacer(Modifier.width(KnowlySpacing.Sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(meta.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = meta.subject + " · " +
                        pluralStringResource(R.plurals.nb_pages, meta.pageIds.size, meta.pageIds.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                )
            }
            KnowlyIconButton(
                icon = KnowlyIcons.Star,
                contentDescription = stringResource(
                    if (meta.favorite) R.string.nb_unfavorite else R.string.nb_favorite,
                ),
                onClick = onFavorite,
                tint = if (meta.favorite) palette.primary else palette.mutedForeground,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Xs))
        // FlowRow, not a scroll row: all five actions stay
        // discoverable at 200% text / Filipino label lengths
        // instead of hiding past the card edge with no affordance.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
        ) {
            KnowlyChip(text = stringResource(R.string.nb_rename), onClick = onRename)
            KnowlyChip(text = stringResource(R.string.nb_duplicate), onClick = onDuplicate)
            KnowlyChip(text = stringResource(R.string.nb_export_json), onClick = onExportJson)
            KnowlyChip(text = stringResource(R.string.nb_export_zip), onClick = onExportZip)
            KnowlyChip(text = stringResource(R.string.nb_delete), onClick = onDelete)
        }
    }
}

/**
 * Create dialog on the paper KnowlyDialog shell instead of a
 * hand-rolled stock M3 surface: the shell scrolls and rides above
 * the keyboard via imePadding (fields + chips + actions are taller
 * than the IME-shrunk window, which occluded the old stock
 * AlertDialog), the template/colour chips wrap instead of clipping
 * in a horizontal scroll row, and the actions stack on narrow
 * widths so long EN/FIL labels never squeeze.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotebookCreateDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, subject: String, template: PageTemplate, color: String) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var template by remember { mutableStateOf(PageTemplate.LINED) }
    var color by remember { mutableStateOf(NOTE_COLORS[0]) }
    KnowlyDialog(
        title = stringResource(R.string.nb_new),
        confirmText = stringResource(R.string.nb_new),
        dismissText = stringResource(R.string.nb_cancel),
        onConfirm = { onCreate(title, subject, template, color) },
        onDismiss = onDismiss,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            KnowlyTextField(
                value = title,
                onValueChange = { title = it },
                label = stringResource(R.string.nb_title_label),
            )
            KnowlyTextField(
                value = subject,
                onValueChange = { subject = it },
                label = stringResource(R.string.nb_subject_label),
            )
            Text(
                stringResource(R.string.nb_template),
                style = MaterialTheme.typography.titleSmall,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(
                    KnowlySpacing.Xxs,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    KnowlySpacing.Xxs,
                ),
            ) {
                PageTemplate.entries.forEach { entry ->
                    KnowlyChip(
                        text = stringResource(templateLabelRes(entry)),
                        selected = template == entry,
                        onClick = { template = entry },
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(
                    KnowlySpacing.Xxs,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    KnowlySpacing.Xxs,
                ),
            ) {
                NOTE_COLORS.forEach { option ->
                    ColorSwatch(
                        color = option,
                        selected = color == option,
                        contentDescription = colorDescription(option),
                        onClick = { color = option },
                    )
                }
            }
        }
    }
}

fun templateLabelRes(template: PageTemplate): Int = when (template) {
    PageTemplate.BLANK -> R.string.nb_template_blank
    PageTemplate.LINED -> R.string.nb_template_lined
    PageTemplate.GRID -> R.string.nb_template_grid
    PageTemplate.DOTTED -> R.string.nb_template_dotted
    PageTemplate.CORNELL -> R.string.nb_template_cornell
    PageTemplate.CHECKLIST -> R.string.nb_template_checklist
    PageTemplate.GRAPH -> R.string.nb_template_graph
    PageTemplate.MUSIC -> R.string.nb_template_music
}

@Composable
private fun ColorSwatch(
    color: String,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val palette = LocalKnowlyPalette.current
    Box(
        modifier = Modifier
            .size(KnowlyMinTarget)
            .clip(CircleShape)
            // Canonical radio semantics: selectable carries
            // OnClick + selected + Role.RadioButton on one merge
            // root — the old clickable announced the role but
            // never which colour was chosen (border-only state).
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = palette.primary),
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription }
            .padding(8.dp)
            .clip(CircleShape)
            .background(parseNoteColor(color))
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) palette.primary else palette.border,
                shape = CircleShape,
            ),
    )
}

/**
 * Named colour for every palette swatch. The old label was the
 * raw hex ("Colour #2563eb"), which TalkBack reads as digits —
 * useless for choosing a pen colour. Unknown/imported colours
 * keep the hex fallback so nothing is misnamed.
 */
internal fun colorNameRes(color: String): Int? =
    when (color.trim().lowercase()) {
        "#1f2937" -> R.string.nb_color_ink
        "#2563eb" -> R.string.nb_color_blue
        "#dc2626" -> R.string.nb_color_red
        "#059669" -> R.string.nb_color_green
        "#7c3aed" -> R.string.nb_color_purple
        "#d97706" -> R.string.nb_color_amber
        "#f8fafc" -> R.string.nb_color_white
        "#cbd5e1" -> R.string.nb_color_grey
        "#fde68a" -> R.string.nb_color_pale_yellow
        "#bbf7d0" -> R.string.nb_color_pale_green
        "#bfdbfe" -> R.string.nb_color_pale_blue
        "#fecdd3" -> R.string.nb_color_pale_pink
        "#e9d5ff" -> R.string.nb_color_pale_purple
        "#6d8cff" -> R.string.nb_color_periwinkle
        "#35c2a1" -> R.string.nb_color_teal
        "#f2a65a" -> R.string.nb_color_orange
        "#e06c9f" -> R.string.nb_color_pink
        "#9b7bf7" -> R.string.nb_color_violet
        "#e35d6a" -> R.string.nb_color_coral
        "#42a5f5" -> R.string.nb_color_sky
        "#8aa35a" -> R.string.nb_color_olive
        else -> null
    }

@Composable
private fun colorDescription(color: String): String {
    val nameRes = colorNameRes(color)
    return if (nameRes != null) {
        stringResource(R.string.nb_color, stringResource(nameRes))
    } else {
        stringResource(R.string.nb_color, color)
    }
}

/** Screen-reader name for one canvas element. */
@Composable
private fun elementDescription(element: NoteElement): String =
    when (element) {
        is NoteElement.TextBox -> element.text.trim()
        is NoteElement.Sticky -> if (element.text.isBlank()) {
            stringResource(R.string.nb_tool_sticky)
        } else {
            stringResource(
                R.string.nb_element_sticky, element.text.trim(),
            )
        }
        is NoteElement.Tape -> {
            val state = stringResource(
                if (element.revealed) {
                    R.string.nb_element_tape_shown
                } else {
                    R.string.nb_element_tape_hidden
                },
            )
            // The label is painted on the hidden tape, so it is
            // part of the cue; the covered content is not.
            val label = element.label?.trim().orEmpty()
            if (label.isEmpty()) state else "$state $label"
        }
        is NoteElement.Shape -> stringResource(
            R.string.nb_element_shape,
        ) + ": " + stringResource(
            when (element.shape) {
                ShapeKind.RECT -> R.string.nb_shape_rect
                ShapeKind.ELLIPSE -> R.string.nb_shape_ellipse
                ShapeKind.LINE -> R.string.nb_shape_line
                ShapeKind.ARROW -> R.string.nb_shape_arrow
            },
        )
        is NoteElement.ImageBox -> {
            val alt = element.alt?.trim().orEmpty()
            if (alt.isEmpty()) {
                stringResource(R.string.nb_element_image_no_alt)
            } else {
                stringResource(R.string.nb_element_image, alt)
            }
        }
        is NoteElement.AudioBox -> {
            val base = stringResource(
                R.string.nb_element_audio, element.label,
            )
            val transcript = element.transcript?.trim().orEmpty()
            if (transcript.isEmpty()) base else "$base. $transcript"
        }
        is NoteElement.Stroke -> stringResource(
            R.string.nb_element_stroke,
        )
    }

/**
 * Canvas announcement: what the page is, then its readable
 * elements in reading order, then the handwriting count.
 * Before this the canvas was one generic sentence and every
 * text box, sticky, image alt and voice note on the page was
 * invisible to TalkBack.
 */
@Composable
private fun canvasDescription(page: NotePage): String {
    val descriptions = accessibleNotebookElements(page.elements)
        .map { elementDescription(it) }
        .toMutableList()
    val strokes = page.elements.count {
        it is NoteElement.Stroke
    }
    if (strokes > 0) {
        descriptions += pluralStringResource(
            R.plurals.nb_canvas_strokes, strokes, strokes,
        )
    }
    // Resolve the overflow wording here: the summary helper is
    // pure, string resources are not. Cap matches the helper's
    // default maxElements.
    val omitted = (descriptions.size - 12).coerceAtLeast(0)
    val more = if (omitted > 0) {
        pluralStringResource(
            R.plurals.nb_canvas_more_elements, omitted, omitted,
        )
    } else {
        ""
    }
    return canvasAccessibilitySummary(
        base = stringResource(R.string.nb_canvas_desc),
        elementDescriptions = descriptions,
        moreDescription = { more },
    )
}

// ------------------------------------------------------------ editor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotebookEditorScreen(
    controller: NotebookController,
    onBack: () -> Unit,
    mediaFileFor: (mediaId: String) -> File? = { null },
    imageImporter: NotebookImageImporter? = null,
    pdfImporter: NotebookPdfImporter? = null,
    audioRecorder: NotebookAudioRecorder? = null,
    audioPlayer: NotebookAudioPlayer? = null,
    onExportJson: () -> Unit = {},
    onExportZip: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val notebook = state.notebook
    val page = state.currentPage
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var fitSignal by remember { mutableIntStateOf(0) }
    var editingElement by remember { mutableStateOf<NoteElement?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var showSections by remember { mutableStateOf(false) }
    // #106: leaving the editor mid-recording must stop the recorder
    // and drop the partial file, never leak the mic.
    DisposableEffect(audioRecorder) {
        onDispose {
            if (audioRecorder?.state?.value?.recording == true) {
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    audioRecorder.cancel()
                }
            }
        }
    }
    val micDenied = stringResource(R.string.nb_mic_permission)
    val imageImportFailed =
        stringResource(R.string.nb_import_image_failed)
    val pdfImportFailed =
        stringResource(R.string.nb_import_pdf_failed)
    val pdfTruncatedText = stringResource(R.string.nb_pdf_truncated, 100)

    val imageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null || imageImporter == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { imageImporter.importImage(uri) }
                .onSuccess { imported ->
                    val aspect = if (imported.heightPx > 0) {
                        imported.widthPx.toDouble() / imported.heightPx
                    } else {
                        1.0
                    }
                    val width = 420.0
                    controller.addElement(
                        NoteElement.ImageBox(
                            id = newNotebookId("el"),
                            x = 120.0, y = 140.0,
                            width = width, height = (width / aspect).coerceIn(80.0, 640.0),
                            src = "media:${imported.mediaId}",
                        ),
                    )
                }
                .onFailure { message = imageImportFailed }
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val current = state.notebook
        if (uri == null || pdfImporter == null || current == null) {
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            runCatching {
                pdfImporter.importPdf(
                    uri, current.meta.id, state.currentPage?.sectionId,
                )
            }.onSuccess { result ->
                controller.addPages(result.pages)
                if (result.truncated) message = pdfTruncatedText
            }.onFailure { message = pdfImportFailed }
        }
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted && audioRecorder != null) {
            scope.launch { audioRecorder.start() }
        } else {
            message = micDenied
        }
    }

    // Decode media bitmaps for the current page (images + PDF background).
    // Keyed on the page id + the distinct media sources only: keying on
    // the element list re-decoded every bitmap on each stroke/edit,
    // even though the sources had not changed. The page id stays in
    // the key because mediaBitmaps resets per page, so landing on a
    // page whose sources equal the previous page's must still decode.
    var mediaBitmaps by remember(page?.id) { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    val mediaSrcs = buildList {
        page?.background?.let { add(it) }
        page?.elements?.filterIsInstance<NoteElement.ImageBox>()?.forEach { add(it.src) }
    }.distinct()
    LaunchedEffect(page?.id, mediaSrcs) {
        if (page == null) return@LaunchedEffect
        mediaBitmaps = withContext(Dispatchers.IO) {
            mediaSrcs.mapNotNull { src ->
                val bitmap = decodeMediaBitmap(src, mediaFileFor) ?: return@mapNotNull null
                src to bitmap
            }.toMap()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header: back, title, undo/redo, export.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KnowlySpacing.Sm, vertical = KnowlySpacing.Xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KnowlyIconButton(
                icon = KnowlyIcons.ArrowLeft,
                contentDescription = stringResource(R.string.nb_back),
                onClick = {
                    scope.launch { controller.flush() }
                    onBack()
                },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = notebook?.meta?.title.orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    // 200% font scale: allow the title to wrap instead
                    // of truncating to a single line.
                    maxLines = 2,
                )
                if (page != null) {
                    Text(
                        text = stringResource(
                            R.string.nb_page_of,
                            state.currentPageIndex + 1,
                            state.pageCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
                        // Page flips announce the new page instead
                        // of leaving focus on the chevron in silence.
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                }
            }
            KnowlyIconButton(
                icon = KnowlyIcons.RotateCcw,
                contentDescription = stringResource(R.string.nb_undo),
                onClick = { controller.undo() },
                enabled = state.canUndo,
            )
            KnowlyIconButton(
                icon = KnowlyIcons.ArrowRight,
                contentDescription = stringResource(R.string.nb_redo),
                onClick = { controller.redo() },
                enabled = state.canRedo,
            )
            KnowlyIconButton(
                icon = KnowlyIcons.Bookmark,
                contentDescription = stringResource(
                    if (controller.currentPageBookmarked) {
                        R.string.nb_remove_bookmark
                    } else {
                        R.string.nb_bookmark_page
                    },
                ),
                onClick = { controller.toggleBookmarkCurrentPage() },
                tint = if (controller.currentPageBookmarked) {
                    LocalKnowlyPalette.current.primary
                } else {
                    LocalKnowlyPalette.current.foreground
                },
            )
            KnowlyIconButton(
                icon = KnowlyIcons.Download,
                contentDescription = stringResource(R.string.nb_export),
                onClick = onExportJson,
            )
        }

        // Tool row.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = KnowlySpacing.Sm),
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
        ) {
            val tools = listOf(
                NoteTool.PEN to R.string.nb_tool_pen,
                NoteTool.PENCIL to R.string.nb_tool_pencil,
                NoteTool.HIGHLIGHTER to R.string.nb_tool_highlighter,
                NoteTool.ERASER to R.string.nb_tool_eraser,
                NoteTool.SELECT to R.string.nb_tool_select,
                NoteTool.MOVE to R.string.nb_tool_move,
                NoteTool.TEXT to R.string.nb_tool_text,
                NoteTool.STICKY to R.string.nb_tool_sticky,
                NoteTool.TAPE to R.string.nb_tool_tape,
                NoteTool.SHAPE to R.string.nb_tool_shape,
                NoteTool.PAN to R.string.nb_tool_pan,
            )
            tools.forEach { (tool, labelRes) ->
                KnowlyChip(
                    text = stringResource(labelRes),
                    selected = state.tool == tool,
                    onClick = { controller.setTool(tool) },
                )
            }
        }

        // Tool options row: colours / width / eraser mode / shape kind.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = KnowlySpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
        ) {
            when (state.tool) {
                NoteTool.PEN, NoteTool.PENCIL, NoteTool.TEXT, NoteTool.SHAPE -> {
                    PEN_COLORS.forEach { color ->
                        ColorSwatch(
                            color = color,
                            selected = state.penColor == color,
                            contentDescription = colorDescription(color),
                            onClick = { controller.setColor(color) },
                        )
                    }
                }
                NoteTool.HIGHLIGHTER -> {
                    HIGHLIGHTER_COLORS.forEach { color ->
                        ColorSwatch(
                            color = color,
                            selected = state.highlighterColor == color,
                            contentDescription = colorDescription(color),
                            onClick = { controller.setColor(color) },
                        )
                    }
                }
                NoteTool.ERASER -> {
                    KnowlyChip(
                        text = stringResource(R.string.nb_eraser_stroke),
                        selected = state.eraserMode == EraserMode.STROKE,
                        onClick = { controller.setEraserMode(EraserMode.STROKE) },
                    )
                    KnowlyChip(
                        text = stringResource(R.string.nb_eraser_point),
                        selected = state.eraserMode == EraserMode.POINT,
                        onClick = { controller.setEraserMode(EraserMode.POINT) },
                    )
                }
                else -> Unit
            }
            if (state.tool == NoteTool.SHAPE) {
                ShapeKind.entries.forEach { kind ->
                    KnowlyChip(
                        text = stringResource(
                            when (kind) {
                                ShapeKind.RECT -> R.string.nb_shape_rect
                                ShapeKind.ELLIPSE -> R.string.nb_shape_ellipse
                                ShapeKind.LINE -> R.string.nb_shape_line
                                ShapeKind.ARROW -> R.string.nb_shape_arrow
                            },
                        ),
                        selected = state.shapeKind == kind,
                        onClick = { controller.setShapeKind(kind) },
                    )
                }
            }
            if (state.tool.isInk || state.tool == NoteTool.ERASER) {
                Text(
                    stringResource(R.string.nb_width),
                    style = MaterialTheme.typography.labelMedium,
                )
                val strokeWidthDescription = stringResource(
                    R.string.nb_width_desc,
                    state.strokeWidth.toInt(),
                )
                KnowlySlider(
                    value = state.strokeWidth.toFloat(),
                    onValueChange = { controller.setStrokeWidth(it.toDouble()) },
                    valueRange = 1f..16f,
                    modifier = Modifier.width(140.dp)
                        .semantics {
                            contentDescription =
                                strokeWidthDescription
                        },
                )
            }
        }

        message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .padding(horizontal = KnowlySpacing.Md)
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
            )
        }

        // Canvas.
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (page != null) {
                NotebookCanvas(
                    page = page,
                    tool = state.tool,
                    inkTool = state.inkTool,
                    activeColor = state.activeColor,
                    strokeWidth = state.strokeWidth,
                    selectedElementId = state.selectedElementId,
                    mediaBitmaps = mediaBitmaps,
                    contentDescription = canvasDescription(page),
                    fitSignal = fitSignal,
                    callbacks = CanvasCallbacks(
                        onStrokeFinished = { controller.addStroke(it) },
                        onErase = { x, y, begin ->
                            if (begin) controller.beginDrag()
                            controller.eraseAt(
                                x, y,
                                radius = 10.0 + state.strokeWidth * 3,
                                recordHistory = false,
                            )
                        },
                        onSelectAt = { x, y ->
                            controller.selectElement(controller.elementAt(x, y)?.id)
                        },
                        onTapAt = { x, y ->
                            val element = controller.elementAt(x, y)
                            when (element) {
                                is NoteElement.Tape -> controller.toggleTape(element.id)
                                is NoteElement.AudioBox -> {
                                    val mediaId = NotebookBundleCodec.mediaIdOf(element.src)
                                    if (audioPlayer != null && mediaId != null) {
                                        scope.launch {
                                            // mediaFileFor scans the media
                                            // directory (listFiles); that
                                            // is file IO, not tap-handler
                                            // work on Main.
                                            val file = withContext(Dispatchers.IO) {
                                                mediaFileFor(mediaId)
                                            }
                                            if (file != null) {
                                                audioPlayer.play(mediaId, file)
                                            }
                                        }
                                    }
                                }
                                else -> Unit
                            }
                        },
                        onDragElement = { id, dx, dy, begin ->
                            if (begin) controller.beginDrag()
                            controller.moveElement(id, dx, dy)
                        },
                        onResizeElement = { id, bounds, begin ->
                            if (begin) controller.beginDrag()
                            controller.resizeElement(id, bounds)
                        },
                        onBoxCreated = { bounds ->
                            val element = boxedElementForTool(
                                tool = state.tool,
                                bounds = bounds,
                                color = state.penColor,
                                shapeKind = state.shapeKind,
                            )
                            if (element != null) {
                                controller.addElement(element)
                                if (element is NoteElement.TextBox ||
                                    element is NoteElement.Sticky ||
                                    element is NoteElement.Tape
                                ) {
                                    editingElement = element
                                }
                            }
                        },
                        elementAt = { x, y -> controller.elementAt(x, y) },
                        selectedElement = {
                            page.element(state.selectedElementId ?: "")
                        },
                    ),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Selected-element actions.
        val selected = page?.element(state.selectedElementId ?: "")
        if (selected != null) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KnowlySpacing.Sm),
                horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(
                        R.string.nb_selected_element_desc,
                        elementDescription(selected),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .padding(top = 14.dp)
                        .semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                )
                if (selected !is NoteElement.Stroke && selected !is NoteElement.Shape) {
                    KnowlyChip(
                        text = stringResource(R.string.nb_edit_element),
                        onClick = { editingElement = selected },
                    )
                }
                KnowlyChip(
                    text = stringResource(R.string.nb_duplicate_element),
                    onClick = { controller.duplicateElement(selected.id) },
                )
                KnowlyChip(
                    text = stringResource(R.string.nb_delete_element),
                    onClick = { controller.deleteElement(selected.id) },
                )
            }
        }

        // Page + media actions.
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KnowlySpacing.Sm, vertical = KnowlySpacing.Xxs),
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            KnowlyIconButton(
                icon = KnowlyIcons.ChevronLeft,
                contentDescription = stringResource(R.string.nb_previous_page),
                onClick = { controller.selectPage(state.currentPageIndex - 1) },
                enabled = state.currentPageIndex > 0,
            )
            KnowlyIconButton(
                icon = KnowlyIcons.ChevronRight,
                contentDescription = stringResource(R.string.nb_next_page),
                onClick = { controller.selectPage(state.currentPageIndex + 1) },
                enabled = state.currentPageIndex < state.pageCount - 1,
            )
            KnowlyChip(
                text = stringResource(R.string.nb_add_page),
                onClick = { controller.addPage() },
            )
            KnowlyChip(
                text = stringResource(R.string.nb_delete_page),
                onClick = { controller.deleteCurrentPage() },
                enabled = state.pageCount > 1,
            )
            KnowlyChip(
                text = stringResource(R.string.nb_sections),
                onClick = { showSections = !showSections },
            )
            KnowlyChip(
                text = stringResource(R.string.nb_zoom_reset),
                onClick = { fitSignal++ },
            )
            if (imageImporter != null) {
                KnowlyChip(
                    text = stringResource(R.string.nb_tool_image),
                    onClick = { imageLauncher.launch(arrayOf("image/*")) },
                )
            }
            if (pdfImporter != null) {
                KnowlyChip(
                    text = stringResource(R.string.nb_import_pdf),
                    onClick = { pdfLauncher.launch(arrayOf("application/pdf")) },
                )
            }
            if (audioRecorder != null) {
                val recorderState by audioRecorder.state.collectAsStateWithLifecycle()
                if (recorderState.recording) {
                    KnowlyChip(
                        text = stringResource(
                            R.string.nb_recording,
                            formatRecordingTime(recorderState.elapsedMs),
                        ) + " · " + stringResource(R.string.nb_stop_recording),
                        selected = true,
                        onClick = {
                            scope.launch {
                                val result = audioRecorder.stop()
                                if (result != null) {
                                    controller.addElement(
                                        NoteElement.AudioBox(
                                            id = newNotebookId("el"),
                                            x = 120.0, y = 160.0,
                                            width = 460.0, height = 110.0,
                                            src = "media:${result.mediaId}",
                                            durationMs = result.durationMs,
                                            waveform = result.waveform,
                                        ),
                                    )
                                }
                            }
                        },
                    )
                } else {
                    KnowlyChip(
                        text = stringResource(R.string.nb_record),
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context, Manifest.permission.RECORD_AUDIO,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                scope.launch { audioRecorder.start() }
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                    )
                }
            }
            KnowlyChip(
                text = stringResource(R.string.nb_export_zip),
                onClick = onExportZip,
            )
        }

        if (showSections && notebook != null) {
            SectionBar(
                sections = notebook.meta.sections,
                currentSectionId = page?.sectionId ?: notebook.meta.sections.firstOrNull()?.id,
                onSelectSection = { sectionId ->
                    val firstPage = notebook.pagesInSection(sectionId).firstOrNull()
                    if (firstPage != null) {
                        val index = notebook.orderedPages().indexOfFirst { it.id == firstPage.id }
                        if (index >= 0) controller.selectPage(index)
                    } else {
                        controller.addPage(sectionId = sectionId)
                    }
                },
                onAddSection = { name -> controller.addSection(name) },
                onMovePageHere = { sectionId -> controller.moveCurrentPageToSection(sectionId) },
            )
        }

        // Template row.
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KnowlySpacing.Sm, vertical = KnowlySpacing.Xxs),
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.nb_template),
                style = MaterialTheme.typography.labelMedium,
            )
            PageTemplate.entries.forEach { template ->
                KnowlyChip(
                    text = stringResource(templateLabelRes(template)),
                    selected = page?.template == template,
                    onClick = { controller.setCurrentTemplate(template) },
                )
            }
        }
        Text(
            stringResource(R.string.nb_stylus_hint),
            style = MaterialTheme.typography.bodySmall,
            color = LocalKnowlyPalette.current.mutedForeground,
            modifier = Modifier.padding(horizontal = KnowlySpacing.Md, vertical = KnowlySpacing.Xxs),
        )
    }

    editingElement?.let { element ->
        ElementEditDialog(
            element = element,
            onDismiss = { editingElement = null },
            onSave = { updated ->
                editingElement = null
                controller.updateElement(updated)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionBar(
    sections: List<io.github.frxdwashere.knowly.feature.notebooks.model.NotebookSection>,
    currentSectionId: String?,
    onSelectSection: (String) -> Unit,
    onAddSection: (String) -> Unit,
    onMovePageHere: (String) -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    Column(modifier = Modifier.padding(horizontal = KnowlySpacing.Sm)) {
        // Wrap, never scroll sideways: a section chip hidden
        // past the edge has no affordance at 200% text.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xxs),
        ) {
            sections.forEach { section ->
                KnowlyChip(
                    text = section.name,
                    selected = section.id == currentSectionId,
                    onClick = { onSelectSection(section.id) },
                )
                if (section.id != currentSectionId) {
                    KnowlyChip(
                        text = stringResource(
                        R.string.nb_move_page_to_section,
                        section.name,
                    ),
                        onClick = { onMovePageHere(section.id) },
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                KnowlyTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = stringResource(R.string.nb_section_name),
                )
            }
            KnowlySecondaryButton(
                text = stringResource(R.string.nb_add_section),
                onClick = {
                    if (newName.isNotBlank()) {
                        onAddSection(newName)
                        newName = ""
                    }
                },
                fillWidth = false,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ElementEditDialog(
    element: NoteElement,
    onDismiss: () -> Unit,
    onSave: (NoteElement) -> Unit,
) {
    var text by remember(element.id) {
        mutableStateOf(
            when (element) {
                is NoteElement.TextBox -> element.text
                is NoteElement.Sticky -> element.text
                is NoteElement.Tape -> element.label.orEmpty()
                is NoteElement.AudioBox -> element.label
                is NoteElement.ImageBox -> element.alt.orEmpty()
                else -> ""
            },
        )
    }
    var transcript by remember(element.id) {
        mutableStateOf((element as? NoteElement.AudioBox)?.transcript.orEmpty())
    }
    KnowlyDialog(
        title = stringResource(R.string.nb_edit_element),
        confirmText = stringResource(R.string.nb_save),
        dismissText = stringResource(R.string.nb_cancel),
        onConfirm = {
            onSave(
                when (element) {
                    is NoteElement.TextBox -> element.copy(text = text)
                    is NoteElement.Sticky -> element.copy(text = text)
                    is NoteElement.Tape -> element.copy(label = text.ifBlank { null })
                    is NoteElement.AudioBox -> element.copy(
                        label = text.ifBlank { element.label },
                        transcript = transcript.ifBlank { null },
                    )
                    is NoteElement.ImageBox -> element.copy(alt = text.ifBlank { null })
                    else -> element
                },
            )
        },
        onDismiss = onDismiss,
    ) {
        // Shell scrolls; no nested verticalScroll here.
        Column(
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            KnowlyTextField(
                value = text,
                onValueChange = { text = it },
                label = stringResource(
                    when (element) {
                        is NoteElement.Tape, is NoteElement.AudioBox -> R.string.nb_label_label
                        else -> R.string.nb_text_label
                    },
                ),
                singleLine = false,
                minLines = 3,
            )
            if (element is NoteElement.AudioBox) {
                KnowlyTextField(
                    value = transcript,
                    onValueChange = { transcript = it },
                    label = stringResource(R.string.nb_transcript_label),
                    singleLine = false,
                    minLines = 3,
                )
            }
            if (element is NoteElement.Sticky || element is NoteElement.Tape) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(
                        KnowlySpacing.Xxs,
                    ),
                    verticalArrangement = Arrangement.spacedBy(
                        KnowlySpacing.Xxs,
                    ),
                ) {
                    HIGHLIGHTER_COLORS.forEach { color ->
                        ColorSwatch(
                            color = color,
                            selected = when (element) {
                                is NoteElement.Sticky -> element.color == color
                                is NoteElement.Tape -> element.color == color
                                else -> false
                            },
                            contentDescription = colorDescription(color),
                            onClick = {
                                onSave(
                                    when (element) {
                                        is NoteElement.Sticky ->
                                            element.copy(text = text, color = color)
                                        is NoteElement.Tape ->
                                            element.copy(label = text.ifBlank { null }, color = color)
                                        else -> element
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun boxedElementForTool(
    tool: NoteTool,
    bounds: NoteBounds,
    color: String,
    shapeKind: ShapeKind,
): NoteElement? = when (tool) {
    NoteTool.TEXT -> NoteElement.TextBox(
        id = newNotebookId("el"),
        x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height,
        color = color,
    )
    NoteTool.STICKY -> NoteElement.Sticky(
        id = newNotebookId("el"),
        x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height,
    )
    NoteTool.TAPE -> NoteElement.Tape(
        id = newNotebookId("el"),
        x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height,
    )
    NoteTool.SHAPE -> NoteElement.Shape(
        id = newNotebookId("el"),
        shape = shapeKind,
        x = bounds.x, y = bounds.y, width = bounds.width, height = bounds.height,
        stroke = color,
    )
    else -> null
}

private fun decodeMediaBitmap(src: String, mediaFileFor: (String) -> File?): ImageBitmap? {
    val mediaId = NotebookBundleCodec.mediaIdOf(src)
    val bytes = when {
        // Never materialise an oversized media file: bundle media is
        // capped at MAX_MEDIA_BYTES, so anything larger is not ours
        // to decode (and readBytes() would allocate it whole).
        mediaId != null -> mediaFileFor(mediaId)
            ?.takeIf { it.isFile && it.length() in 1..BundleLimits.MAX_MEDIA_BYTES.toLong() }
            ?.readBytes()
        src.startsWith("data:") -> NotebookBundleCodec.parseDataUrl(src)?.first
        else -> null
    } ?: return null
    // Bounds first, then a sampled decode: bundle/web media can be
    // camera-sized even though app-produced media never is.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply {
            inSampleSize = mediaDecodeSampleSize(bounds.outWidth, bounds.outHeight)
        },
    )?.asImageBitmap()
}
