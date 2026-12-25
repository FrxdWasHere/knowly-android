package io.github.frxdwashere.knowly.feature.create.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.feature.create.ArtifactKind
import io.github.frxdwashere.knowly.feature.create.CreateGateway
import io.github.frxdwashere.knowly.feature.create.DetectedKind
import io.github.frxdwashere.knowly.feature.create.ForgeAnalysis
import io.github.frxdwashere.knowly.feature.create.ForgeAnalyzer
import io.github.frxdwashere.knowly.feature.create.ForgeNotebookSources
import io.github.frxdwashere.knowly.feature.create.ForgePickedContent
import io.github.frxdwashere.knowly.feature.create.ForgePromptBuilder
import io.github.frxdwashere.knowly.feature.create.ForgeRequest
import io.github.frxdwashere.knowly.feature.create.ForgeSourceKind
import io.github.frxdwashere.knowly.feature.create.ForgeSourceLimits
import io.github.frxdwashere.knowly.feature.create.ForgeSourceOption
import io.github.frxdwashere.knowly.feature.create.R
import io.github.frxdwashere.knowly.feature.create.authoredFileName
import io.github.frxdwashere.knowly.feature.create.forgeContentNeedsSummary
import io.github.frxdwashere.knowly.feature.create.formatByteSize
import io.github.frxdwashere.knowly.feature.create.truncatedTextPreview
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Prompt Forge (BYO-LLM): build a prompt, copy/share it to the
 * user's own LLM, then paste or pick the returned JSON. The return
 * is detected + strictly validated + previewed here, and import is
 * handed to the repository's staged preview/confirm pipeline — the
 * same one file import uses, including same-title replace choice
 * and backup-replace disclosure. Knowly sends nothing anywhere.
 */

private const val MAX_FORGE_FILE_BYTES: Long = 64L * 1024L * 1024L

@Composable
internal fun ForgeScreen(
    gateway: CreateGateway,
    profile: AppProfile,
    isDemo: Boolean,
    onBack: () -> Unit,
    onImported: () -> Unit,
    notebookSources: ForgeNotebookSources? = null,
    /** Prefill (e.g. Forge an Exam from a course/module). */
    initialRequest: ForgeRequest? = null,
    /** Source-picker keys preselected for [initialRequest]. */
    initialSourceKeys: List<String> = emptyList(),
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var request by remember(initialRequest) {
        mutableStateOf(initialRequest ?: ForgeRequest())
    }
    var prompt by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }
    var reply by remember { mutableStateOf("") }
    var analysis by remember { mutableStateOf<ForgeAnalysis?>(null) }
    var staged by remember { mutableStateOf<ImportPreview?>(null) }
    var replaceSameTitle by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // Picked-file / oversized-paste content, held OUTSIDE the paste
    // box: the box never receives the full JSON (see
    // ForgePickedContent). Null while the reply is typed/pasted inline.
    var pickedContent by remember { mutableStateOf<ForgePickedContent?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // Source picker (#98): null options = still loading.
    var sourceOptions by remember { mutableStateOf<List<ForgeSourceOption>?>(null) }
    var selectedSourceKeys by remember(initialSourceKeys) {
        mutableStateOf(initialSourceKeys)
    }
    var sourceQuery by remember { mutableStateOf("") }
    var sourceFilter by remember { mutableStateOf("ALL") }
    var building by remember { mutableStateOf(false) }
    var buildError by remember { mutableStateOf<String?>(null) }
    val sourceLoadFailed = stringResource(R.string.cr_forge_source_load_failed)
    val actionFailed =
        stringResource(R.string.cr_forge_action_failed)

    LaunchedEffect(gateway, profile, notebookSources) {
        // Each source family fails independently: a broken notebook
        // store must not hide decks, and vice versa.
        val fromLibrary = runCatching { gateway.forgeSources(profile) }
            .getOrDefault(emptyList())
        val fromNotebooks = notebookSources?.let { port ->
            runCatching { port.options() }.getOrDefault(emptyList())
        } ?: emptyList()
        sourceOptions = (fromLibrary + fromNotebooks).sortedWith(
            compareBy<ForgeSourceOption> { it.kind.ordinal }
                .thenBy { it.title.lowercase() },
        )
    }
    val shareTitle = stringResource(R.string.cr_forge_share_title)
    val unknownFile = stringResource(R.string.cr_forge_unknown_file)
    val tooLarge = stringResource(R.string.cr_forge_file_too_large)
    val readFailed = stringResource(R.string.cr_forge_file_read_failed)
    val pastedContentName = stringResource(R.string.cr_forge_pasted_content)

    fun analyze(text: String) {
        analysis = ForgeAnalyzer.analyze(text)
        staged = null
        replaceSameTitle = false
        error = null
    }

    /** New inline text supersedes any picked file and stale result. */
    fun onReplyEdited(text: String) {
        reply = text
        if (pickedContent != null) pickedContent = null
        if (analysis != null) analysis = null
        staged = null
        replaceSameTitle = false
    }

    fun clearPickedContent() {
        pickedContent = null
        analysis = null
        staged = null
        replaceSameTitle = false
        error = null
    }

    fun handlePicked(uri: Uri) {
        scope.launch {
            busy = true
            error = null
            try {
                val read = withContext(Dispatchers.IO) {
                    val (name, sizeBytes) = queryDisplayNameAndSize(context, uri)
                    val text = context.contentResolver.openInputStream(uri)
                        ?.use { readTextCapped(it, MAX_FORGE_FILE_BYTES) }
                    Triple(name, sizeBytes, text)
                }
                val text = read.third
                when {
                    text == null -> error = readFailed
                    text.isEmpty() -> error = tooLarge
                    else -> {
                        // Summary card only — never dump the file into
                        // the paste box. Any typed reply is superseded.
                        reply = ""
                        pickedContent = ForgePickedContent(
                            name = read.first ?: unknownFile,
                            sizeBytes = read.second
                                ?: text.toByteArray(Charsets.UTF_8).size.toLong(),
                            text = text,
                        )
                        analyze(text)
                    }
                }
            } catch (e: Exception) {
                error = readFailed
            } finally {
                busy = false
            }
        }
    }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) handlePicked(uri) }

    CreatePage(
        title = stringResource(R.string.cr_forge_title),
        description = stringResource(R.string.cr_forge_description),
        eyebrow = stringResource(R.string.cr_create_eyebrow),
        onBack = onBack,
    ) {
        item(key = "request") {
            SectionCard(title = stringResource(R.string.cr_forge_step1)) {
                TypeChoiceGrid(
                    options = listOf(
                        Triple(
                            ArtifactKind.DECK.name,
                            stringResource(R.string.cr_kind_deck),
                            KnowlyIcons.Layers,
                        ),
                        Triple(
                            ArtifactKind.MODULE.name,
                            stringResource(R.string.cr_kind_module),
                            KnowlyIcons.BookOpen,
                        ),
                        Triple(
                            ArtifactKind.COURSE.name,
                            stringResource(R.string.cr_kind_course),
                            KnowlyIcons.GraduationCap,
                        ),
                        Triple(
                            ArtifactKind.CHEAT_SHEET.name,
                            stringResource(R.string.cr_kind_cheat_sheet),
                            KnowlyIcons.ListChecks,
                        ),
                        Triple(
                            ArtifactKind.EXAM.name,
                            stringResource(R.string.cr_kind_exam),
                            KnowlyIcons.Award,
                        ),
                    ),
                    selected = request.kind.name,
                    onSelect = {
                        request = request.copy(
                            kind = ArtifactKind.valueOf(it),
                            targetCount = when (ArtifactKind.valueOf(it)) {
                                ArtifactKind.DECK -> 20
                                ArtifactKind.MODULE -> 24
                                ArtifactKind.COURSE -> 8
                                ArtifactKind.CHEAT_SHEET -> 6
                                ArtifactKind.EXAM -> 30
                            },
                        )
                    },
                    label = stringResource(R.string.cr_forge_artifact),
                )
                Field(
                    value = request.topic,
                    onValueChange = { request = request.copy(topic = it) },
                    label = stringResource(R.string.cr_forge_topic),
                    placeholder = stringResource(R.string.cr_forge_topic_placeholder),
                )
                AdaptiveFieldRow(
                    first = {
                        Field(
                            value = request.subject,
                            onValueChange = { request = request.copy(subject = it) },
                            label = stringResource(R.string.cr_subject),
                        )
                    },
                    second = {
                        Field(
                            value = request.gradeLevel,
                            onValueChange = {
                                request = request.copy(gradeLevel = it)
                            },
                            label = stringResource(R.string.cr_forge_grade_level),
                        )
                    },
                )
                ChipRow(
                    options = listOf(
                        "en" to stringResource(R.string.cr_language_english),
                        "fil" to stringResource(R.string.cr_language_filipino),
                    ),
                    selected = request.contentLanguage,
                    onSelect = { request = request.copy(contentLanguage = it) },
                    label = stringResource(R.string.cr_forge_content_language),
                )
                ChipRow(
                    options = countOptions(request.kind),
                    selected = request.targetCount.toString(),
                    onSelect = {
                        request = request.copy(
                            targetCount = it.toIntOrNull() ?: request.targetCount,
                        )
                    },
                    label = stringResource(
                        when (request.kind) {
                            ArtifactKind.DECK -> R.string.cr_forge_count_questions
                            ArtifactKind.MODULE -> R.string.cr_forge_count_blocks
                            ArtifactKind.COURSE -> R.string.cr_forge_count_lessons
                            ArtifactKind.CHEAT_SHEET ->
                                R.string.cr_forge_count_sections
                            ArtifactKind.EXAM ->
                                R.string.cr_forge_count_questions
                        },
                    ),
                )
                if (request.kind != ArtifactKind.CHEAT_SHEET) {
                    ChipRow(
                        options = listOf(
                            "easy" to stringResource(R.string.cr_difficulty_easy),
                            "medium" to stringResource(R.string.cr_difficulty_medium),
                            "hard" to stringResource(R.string.cr_difficulty_hard),
                            "mixed" to stringResource(R.string.cr_difficulty_mixed),
                        ),
                        selected = request.difficulty,
                        onSelect = { request = request.copy(difficulty = it) },
                        label = stringResource(R.string.cr_question_difficulty),
                    )
                }
                if (request.kind == ArtifactKind.MODULE) {
                    ChipRow(
                        options = listOf(
                            "1" to stringResource(R.string.cr_module_difficulty_1),
                            "2" to stringResource(R.string.cr_module_difficulty_2),
                            "3" to stringResource(R.string.cr_module_difficulty_3),
                        ),
                        selected = request.moduleDifficulty.toString(),
                        onSelect = {
                            request = request.copy(
                                moduleDifficulty = it.toIntOrNull() ?: 2,
                            )
                        },
                        label = stringResource(R.string.cr_forge_module_level),
                    )
                }
                if (request.kind == ArtifactKind.DECK) {
                    MultiChipRow(
                        options = QUESTION_TYPE_WIRES.map {
                            it to questionTypeLabel(it)
                        },
                        selected = request.questionTypes.toSet(),
                        onToggle = { type ->
                            request = request.copy(
                                questionTypes = if (type in request.questionTypes) {
                                    request.questionTypes - type
                                } else {
                                    request.questionTypes + type
                                },
                            )
                        },
                        label = stringResource(R.string.cr_forge_question_types),
                    )
                    SwitchRow(
                        label = stringResource(R.string.cr_forge_learning_path),
                        checked = request.includeLearningPath,
                        onCheckedChange = {
                            request = request.copy(includeLearningPath = it)
                        },
                    )
                }
                Field(
                    value = request.sourceMaterial,
                    onValueChange = {
                        request = request.copy(sourceMaterial = it)
                    },
                    label = stringResource(R.string.cr_forge_source_material),
                    supportingText = stringResource(
                        R.string.cr_forge_source_supporting,
                    ),
                    singleLine = false,
                    minLines = 4,
                    maxLines = 8,
                )
                Field(
                    value = request.instructions,
                    onValueChange = {
                        request = request.copy(instructions = it)
                    },
                    label = stringResource(R.string.cr_forge_instructions),
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                )
                ForgeSourcePicker(
                    options = sourceOptions,
                    selectedKeys = selectedSourceKeys,
                    query = sourceQuery,
                    onQueryChange = { sourceQuery = it },
                    filter = sourceFilter,
                    onFilterChange = { sourceFilter = it },
                    onToggle = { option ->
                        selectedSourceKeys = if (option.key in selectedSourceKeys) {
                            selectedSourceKeys - option.key
                        } else if (
                            selectedSourceKeys.size < ForgeSourceLimits.MAX_SELECTED
                        ) {
                            selectedSourceKeys + option.key
                        } else {
                            selectedSourceKeys
                        }
                    },
                    onClear = { selectedSourceKeys = emptyList() },
                )
                if (buildError != null) {
                    StatusMessage(
                        title = stringResource(R.string.cr_forge_error_title),
                        body = buildError,
                        status = KnowlyStatus.Destructive,
                    )
                }
                KnowlyPrimaryButton(
                    text = stringResource(R.string.cr_forge_build_prompt),
                    onClick = {
                        buildError = null
                        val picked = selectedSourceKeys.mapNotNull { key ->
                            sourceOptions?.firstOrNull { it.key == key }
                        }
                        if (picked.isEmpty()) {
                            prompt = ForgePromptBuilder.build(request)
                            copied = false
                        } else {
                            // Load picked content only now, so opening
                            // Forge never reads whole courses/decks.
                            scope.launch {
                                building = true
                                try {
                                    val materials = picked.map { option ->
                                        if (option.kind == ForgeSourceKind.NOTEBOOK) {
                                            notebookSources?.load(option)
                                        } else {
                                            gateway.loadForgeSource(profile, option)
                                        }
                                    }
                                    if (materials.any {
                                            it == null || it.text.isBlank()
                                        }
                                    ) {
                                        // Never silently drop a picked
                                        // source from the prompt.
                                        buildError = sourceLoadFailed
                                    } else {
                                        prompt = ForgePromptBuilder.build(
                                            request.copy(
                                                sources = materials.filterNotNull(),
                                            ),
                                        )
                                        copied = false
                                    }
                                } catch (e: Exception) {
                                    buildError = sourceLoadFailed
                                } finally {
                                    building = false
                                }
                            }
                        }
                    },
                    enabled = !building,
                    loading = building,
                )
            }
        }
        if (prompt.isNotEmpty()) {
            item(key = "prompt") {
                SectionCard(title = stringResource(R.string.cr_forge_step2)) {
                    Text(
                        text = stringResource(R.string.cr_forge_step2_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                    ButtonRow {
                        val copyFailedText =
                            stringResource(R.string.cr_copy_failed)
                        KnowlyButton(
                            text = stringResource(
                                if (copied) R.string.cr_copied else R.string.cr_copy,
                            ),
                            onClick = {
                                // Web #110: copy must never claim
                                // success it did not achieve (clipboard
                                // rejection toasted "copied" anyway).
                                val ok = runCatching {
                                    clipboard.setText(AnnotatedString(prompt))
                                }.isSuccess
                                copied = ok
                                error = if (ok) null else copyFailedText
                            },
                            variant = KnowlyButtonVariant.Primary,
                            size = KnowlyControlSize.Default,
                        )
                        KnowlyButton(
                            text = stringResource(R.string.cr_share),
                            onClick = {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, prompt)
                                }
                                try {
                                    context.startActivity(
                                        Intent.createChooser(send, shareTitle),
                                    )
                                } catch (e: ActivityNotFoundException) {
                                    error = actionFailed
                                }
                            },
                            variant = KnowlyButtonVariant.Secondary,
                            size = KnowlyControlSize.Small,
                        )
                    }
                    KnowlyCard(
                        variant = KnowlyCardVariant.Flat,
                        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
                    ) {
                        SelectionContainer {
                            Text(
                                text = truncatedTextPreview(
                                    prompt, maxChars = 1_200, maxLines = 12,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalKnowlyPalette.current.foreground,
                                maxLines = 13,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (prompt.length > 1_200) {
                        Text(
                            text = stringResource(
                                R.string.cr_forge_prompt_preview_truncated,
                                prompt.length,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalKnowlyPalette.current.mutedForeground,
                        )
                    }
                }
            }
        }
        item(key = "return") {
            SectionCard(title = stringResource(R.string.cr_forge_step3)) {
                // Fixed height: min == max lines, longer replies
                // scroll inside the box instead of expanding it (and
                // pushing Check/Pick/Paste off screen).
                Field(
                    value = reply,
                    onValueChange = ::onReplyEdited,
                    label = stringResource(R.string.cr_forge_reply),
                    fieldTestTag = "forge_reply_field",
                    supportingText = stringResource(R.string.cr_forge_reply_supporting),
                    singleLine = false,
                    minLines = 6,
                    maxLines = 6,
                )
                ButtonRow {
                    KnowlyButton(
                        text = stringResource(R.string.cr_forge_check),
                        onClick = { analyze(pickedContent?.text ?: reply) },
                        variant = KnowlyButtonVariant.Primary,
                        size = KnowlyControlSize.Default,
                        enabled = (reply.isNotBlank() || pickedContent != null) &&
                            !busy,
                        loading = busy,
                    )
                    KnowlyButton(
                        text = stringResource(R.string.cr_forge_pick_file),
                        onClick = {
                            try {
                                openDocument.launch(
                                    arrayOf(
                                        "application/json", "text/plain", "*/*",
                                    ),
                                )
                            } catch (e: ActivityNotFoundException) {
                                error = actionFailed
                            }
                        },
                        variant = KnowlyButtonVariant.Secondary,
                        size = KnowlyControlSize.Small,
                        enabled = !busy,
                    )
                    KnowlyButton(
                        text = stringResource(R.string.cr_forge_paste),
                        onClick = {
                            clipboard.getText()?.text?.let { text ->
                                if (forgeContentNeedsSummary(text)) {
                                    // Too large for the editable box:
                                    // summary + truncated preview, like
                                    // a picked file.
                                    reply = ""
                                    pickedContent = ForgePickedContent(
                                        name = pastedContentName,
                                        sizeBytes = text
                                            .toByteArray(Charsets.UTF_8)
                                            .size.toLong(),
                                        text = text,
                                    )
                                } else {
                                    pickedContent = null
                                    reply = text
                                }
                                analyze(text)
                            }
                        },
                        variant = KnowlyButtonVariant.Secondary,
                        size = KnowlyControlSize.Small,
                        enabled = !busy,
                    )
                }
                pickedContent?.let { picked ->
                    PickedContentCard(
                        picked = picked,
                        detected = analysis?.preview?.detected,
                        enabled = !busy,
                        onRemove = ::clearPickedContent,
                    )
                }
                if (error != null) {
                    StatusMessage(
                        title = stringResource(R.string.cr_forge_error_title),
                        body = error,
                        status = KnowlyStatus.Destructive,
                    )
                }
            }
        }
        val current = analysis
        if (current != null) {
            item(key = "analysis") {
                ForgeAnalysisCard(
                    analysis = current,
                    expectedKind = request.kind,
                    isDemo = isDemo,
                    busy = busy,
                    staged = staged,
                    replaceSameTitle = replaceSameTitle,
                    onReplaceSameTitleChange = { replaceSameTitle = it },
                    onStage = {
                        val extracted = current.extracted ?: return@ForgeAnalysisCard
                        scope.launch {
                            busy = true
                            error = null
                            try {
                                staged = gateway.previewForgeImport(
                                    profile,
                                    authoredFileName(
                                        request.kind,
                                        current.preview?.title ?: request.topic,
                                    ),
                                    extracted.jsonText,
                                )
                            } catch (e: Exception) {
                                error = actionFailed
                            } finally {
                                busy = false
                            }
                        }
                    },
                    onConfirm = {
                        val preview = staged ?: return@ForgeAnalysisCard
                        scope.launch {
                            busy = true
                            error = null
                            try {
                                val sameTitleId = preview.impact
                                    ?.sameTitleDeckIds?.firstOrNull()
                                val outcome = gateway.confirmForgeImport(
                                    preview.id,
                                    if (replaceSameTitle) sameTitleId else null,
                                )
                                if (outcome.success) {
                                    staged = null
                                    analysis = null
                                    reply = ""
                                    pickedContent = null
                                    onImported()
                                } else {
                                    error = outcome.problems.joinToString("\n")
                                    staged = null
                                }
                            } catch (e: Exception) {
                                error = actionFailed
                            } finally {
                                busy = false
                            }
                        }
                    },
                    onCancelStaged = {
                        val preview = staged ?: return@ForgeAnalysisCard
                        scope.launch {
                            runCatching { gateway.cancelForgeImport(preview.id) }.getOrNull()
                            staged = null
                            replaceSameTitle = false
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun countOptions(kind: ArtifactKind): List<Pair<String, String>> {
    val counts = when (kind) {
        ArtifactKind.DECK -> listOf(10, 20, 30, 50, 60, 100)
        ArtifactKind.MODULE -> listOf(12, 20, 24, 30, 40)
        ArtifactKind.COURSE -> listOf(4, 6, 8, 12, 16)
        ArtifactKind.CHEAT_SHEET -> listOf(4, 6, 8, 10, 12)
        ArtifactKind.EXAM -> listOf(10, 20, 30, 40, 50, 60)
    }
    return counts.map { it.toString() to it.toString() }
}

/**
 * Summary for picked-file / oversized-paste content: name, size,
 * line/character counts, detected kind, and a truncated preview.
 * The full JSON stays in state for analysis/import and is never
 * rendered into (or above) the paste box.
 */
@Composable
private fun PickedContentCard(
    picked: ForgePickedContent,
    detected: DetectedKind?,
    enabled: Boolean,
    onRemove: () -> Unit,
) {
    KnowlyCard(
        variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
            Text(
                text = picked.name,
                style = MaterialTheme.typography.titleMedium,
                color = LocalKnowlyPalette.current.foreground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    R.string.cr_forge_file_summary,
                    formatByteSize(picked.sizeBytes),
                    pluralStringResource(
                        R.plurals.cr_count_lines,
                        picked.lineCount, picked.lineCount,
                    ),
                    pluralStringResource(
                        R.plurals.cr_count_characters,
                        picked.charCount, picked.charCount,
                    ),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
            if (detected != null) {
                Text(
                    text = stringResource(
                        R.string.cr_forge_detected_kind,
                        detectedLabel(detected),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
            SelectionContainer {
                Text(
                    text = picked.preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalKnowlyPalette.current.foreground,
                    // 8 preview lines + ellipsis line, hard-capped.
                    maxLines = 9,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (picked.previewIsTruncated) {
                Text(
                    text = stringResource(R.string.cr_forge_preview_truncated),
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
            KnowlyButton(
                text = stringResource(R.string.cr_forge_remove_file),
                onClick = onRemove,
                variant = KnowlyButtonVariant.Secondary,
                size = KnowlyControlSize.Small,
                enabled = enabled,
            )
        }
    }
}

@Composable
private fun ForgeAnalysisCard(
    analysis: ForgeAnalysis,
    expectedKind: ArtifactKind,
    isDemo: Boolean,
    busy: Boolean,
    staged: ImportPreview?,
    replaceSameTitle: Boolean,
    onReplaceSameTitleChange: (Boolean) -> Unit,
    onStage: () -> Unit,
    onConfirm: () -> Unit,
    onCancelStaged: () -> Unit,
) {
    SectionCard(title = stringResource(R.string.cr_forge_result)) {
        if (analysis.extracted == null) {
            StatusMessage(
                title = stringResource(R.string.cr_forge_no_json_title),
                body = stringResource(R.string.cr_forge_no_json_body),
                status = KnowlyStatus.Destructive,
            )
            return@SectionCard
        }
        if (analysis.extracted.hadFence || analysis.extracted.hadProse) {
            Text(
                text = stringResource(R.string.cr_forge_extracted_note),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
        val preview = analysis.preview
        if (preview != null) {
            Text(
                text = stringResource(
                    R.string.cr_forge_detected,
                    detectedLabel(preview.detected),
                    preview.title.ifBlank {
                        stringResource(R.string.cr_untitled)
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                color = LocalKnowlyPalette.current.foreground,
            )
            val counts = mutableListOf<String>()
            if (preview.questionCount > 0) {
                counts += pluralStringResource(
                    R.plurals.cr_count_questions, preview.questionCount, preview.questionCount,
                )
            }
            if (preview.blockCount > 0) {
                counts += pluralStringResource(R.plurals.cr_count_blocks, preview.blockCount, preview.blockCount)
            }
            if (preview.lessonCount > 0) {
                counts += pluralStringResource(
                    R.plurals.cr_count_lessons, preview.lessonCount, preview.lessonCount,
                )
            }
            if (preview.moduleCount > 0) {
                counts += pluralStringResource(
                    R.plurals.cr_count_modules, preview.moduleCount, preview.moduleCount,
                )
            }
            if (preview.sectionCount > 0) {
                counts += pluralStringResource(
                    R.plurals.cr_count_sections, preview.sectionCount, preview.sectionCount,
                )
            }
            if (preview.pointCount > 0) {
                counts += pluralStringResource(R.plurals.cr_count_points, preview.pointCount, preview.pointCount)
            }
            if (counts.isNotEmpty()) {
                Text(
                    text = counts.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
            if (preview.questionTypes.isNotEmpty()) {
                val typeLines = preview.questionTypes.entries
                    .sortedByDescending { it.value }
                    .map { (type, count) -> "${questionTypeLabel(type)} $count" }
                Text(
                    text = typeLines.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
            val kindMatches = when (expectedKind) {
                ArtifactKind.DECK -> preview.detected in
                    setOf(DetectedKind.DECK, DetectedKind.QUESTION_PACK)
                ArtifactKind.MODULE -> preview.detected == DetectedKind.MODULE
                ArtifactKind.COURSE -> preview.detected == DetectedKind.COURSE
                ArtifactKind.CHEAT_SHEET ->
                    preview.detected == DetectedKind.CHEAT_SHEET
                ArtifactKind.EXAM -> preview.detected == DetectedKind.EXAM
            }
            if (!kindMatches && !analysis.isBackup) {
                StatusMessage(
                    title = stringResource(R.string.cr_forge_kind_mismatch_title),
                    body = stringResource(R.string.cr_forge_kind_mismatch_body),
                    status = KnowlyStatus.Warning,
                )
            }
        }
        if (analysis.isBackup) {
            StatusMessage(
                title = stringResource(R.string.cr_forge_backup_title),
                body = stringResource(R.string.cr_forge_backup_body),
                status = KnowlyStatus.Warning,
            )
        } else {
            // Strict generator contract vs lenient import reality.
            val strict = analysis.strictReport
            val lenient = analysis.lenientReport
            when {
                analysis.meetsStrictContract -> StatusMessage(
                    title = stringResource(R.string.cr_forge_strict_pass_title),
                    body = stringResource(R.string.cr_forge_strict_pass_body),
                    status = KnowlyStatus.Success,
                )
                analysis.canImport -> StatusMessage(
                    title = stringResource(R.string.cr_forge_lenient_pass_title),
                    body = stringResource(R.string.cr_forge_lenient_pass_body),
                    status = KnowlyStatus.Warning,
                )
                else -> StatusMessage(
                    title = stringResource(R.string.cr_forge_invalid_title),
                    body = stringResource(R.string.cr_forge_invalid_body),
                    status = KnowlyStatus.Destructive,
                )
            }
            if (strict != null && strict.errors.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.cr_forge_strict_errors, strict.errors.size,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = LocalKnowlyPalette.current.foreground,
                )
                SelectionContainer {
                    Text(
                        text = strict.errors.take(30).joinToString("\n") {
                            "${it.path} [${it.code}] ${it.message}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                }
            }
            val warnings = (lenient?.warnings ?: emptyList()) +
                (strict?.warnings ?: emptyList())
            if (warnings.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.cr_forge_warnings, warnings.size,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = LocalKnowlyPalette.current.foreground,
                )
                SelectionContainer {
                    Text(
                        text = warnings.distinctBy { it.path + it.code }
                            .take(20).joinToString("\n") {
                                "${it.path} [${it.code}] ${it.message}"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                }
            }
        }
        if (isDemo) {
            StatusMessage(
                title = stringResource(R.string.cr_demo_cannot_save_title),
                body = stringResource(R.string.cr_demo_cannot_save_body),
                status = KnowlyStatus.Warning,
            )
        }
        if (staged == null) {
            KnowlyPrimaryButton(
                text = stringResource(R.string.cr_forge_preview_import),
                onClick = onStage,
                enabled = analysis.canImport && !isDemo && !busy,
                loading = busy,
            )
        } else {
            StagedImportCard(
                staged = staged,
                replaceSameTitle = replaceSameTitle,
                onReplaceSameTitleChange = onReplaceSameTitleChange,
                busy = busy,
                onConfirm = onConfirm,
                onCancel = onCancelStaged,
            )
        }
    }
}

@Composable
private fun StagedImportCard(
    staged: ImportPreview,
    replaceSameTitle: Boolean,
    onReplaceSameTitleChange: (Boolean) -> Unit,
    busy: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        Text(
            text = stringResource(R.string.cr_forge_staged_title, staged.title),
            style = MaterialTheme.typography.titleMedium,
            color = LocalKnowlyPalette.current.foreground,
        )
        val counts = mutableListOf<String>()
        if (staged.deckCount > 0) {
            counts += pluralStringResource(R.plurals.cr_count_decks, staged.deckCount, staged.deckCount)
        }
        if (staged.questionCount > 0) {
            counts += pluralStringResource(
                R.plurals.cr_count_questions, staged.questionCount, staged.questionCount,
            )
        }
        if (staged.courseCount > 0) {
            counts += pluralStringResource(R.plurals.cr_count_courses, staged.courseCount, staged.courseCount)
        }
        if (staged.moduleCount > 0) {
            counts += pluralStringResource(R.plurals.cr_count_modules, staged.moduleCount, staged.moduleCount)
        }
        if (staged.cheatSheetCount > 0) {
            counts += pluralStringResource(
                R.plurals.cr_count_cheat_sheets, staged.cheatSheetCount, staged.cheatSheetCount,
            )
        }
        if (counts.isNotEmpty()) {
            Text(
                text = counts.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
        if (staged.replacesLibrary) {
            StatusMessage(
                title = stringResource(R.string.cr_forge_replace_library_title),
                body = stringResource(R.string.cr_forge_replace_library_body),
                status = KnowlyStatus.Warning,
            )
        }
        val impact = staged.impact
        if (impact != null && impact.replacedDeckIds.isNotEmpty()) {
            Text(
                text = stringResource(
                    R.string.cr_forge_impact_replace,
                    pluralStringResource(
                        R.plurals.cr_count_study_cards,
                        impact.preservedCardCount,
                        impact.preservedCardCount,
                    ),
                    pluralStringResource(
                        R.plurals.cr_count_bookmarks,
                        impact.preservedBookmarkCount,
                        impact.preservedBookmarkCount,
                    ),
                    pluralStringResource(
                        R.plurals.cr_count_notes,
                        impact.preservedNoteCount,
                        impact.preservedNoteCount,
                    ),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
        if (impact != null && impact.sameTitleDeckIds.isNotEmpty()) {
            SwitchRow(
                label = stringResource(R.string.cr_forge_replace_same_title),
                supportingText = stringResource(
                    R.string.cr_forge_replace_same_title_body,
                ),
                checked = replaceSameTitle,
                onCheckedChange = onReplaceSameTitleChange,
            )
        }
        if (!staged.canConfirm) {
            StatusMessage(
                title = stringResource(R.string.cr_forge_cannot_confirm_title),
                body = staged.report.errors.joinToString("\n") {
                    "${it.path}: ${it.message}"
                },
                status = KnowlyStatus.Destructive,
            )
        }
        ButtonRow {
            KnowlyButton(
                text = stringResource(R.string.cr_forge_confirm_import),
                onClick = onConfirm,
                variant = KnowlyButtonVariant.Primary,
                size = KnowlyControlSize.Small,
                enabled = staged.canConfirm && !busy,
                loading = busy,
            )
            KnowlyButton(
                text = stringResource(R.string.cr_cancel),
                onClick = onCancel,
                variant = KnowlyButtonVariant.Secondary,
                size = KnowlyControlSize.Small,
                enabled = !busy,
            )
        }
    }
}

@Composable
private fun detectedLabel(kind: DetectedKind): String = stringResource(
    when (kind) {
        DetectedKind.DECK -> R.string.cr_kind_deck
        DetectedKind.QUESTION_PACK -> R.string.cr_kind_question_pack
        DetectedKind.MODULE -> R.string.cr_kind_module
        DetectedKind.COURSE -> R.string.cr_kind_course
        DetectedKind.CHEAT_SHEET -> R.string.cr_kind_cheat_sheet
        DetectedKind.EXAM -> R.string.cr_kind_exam
        DetectedKind.BACKUP -> R.string.cr_kind_backup
        DetectedKind.UNKNOWN -> R.string.cr_kind_unknown
    },
)

private fun queryDisplayNameAndSize(
    context: android.content.Context,
    uri: Uri,
): Pair<String?, Long?> = runCatching {
    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null, null, null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val name = cursor.getString(0)
            val size = if (cursor.isNull(1)) null else cursor.getLong(1)
            name to size?.takeIf { it >= 0 }
        } else {
            null to null
        }
    } ?: (null to null)
}.getOrDefault(null to null)

/** Capped read; empty string signals "too large" to the caller. */
private fun readTextCapped(input: InputStream, maxBytes: Long): String {
    val buffer = ByteArray(64 * 1024)
    val out = java.io.ByteArrayOutputStream()
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) return ""
        out.write(buffer, 0, read)
    }
    return out.toString(Charsets.UTF_8.name())
}

/** Cap rendered rows; search/filter narrows beyond this. */
private const val MAX_SOURCE_ROWS: Int = 30

@Composable
private fun ForgeSourcePicker(
    options: List<ForgeSourceOption>?,
    selectedKeys: List<String>,
    query: String,
    onQueryChange: (String) -> Unit,
    filter: String,
    onFilterChange: (String) -> Unit,
    onToggle: (ForgeSourceOption) -> Unit,
    onClear: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        Text(
            text = stringResource(R.string.cr_forge_source_picker),
            style = MaterialTheme.typography.titleSmall,
            color = LocalKnowlyPalette.current.foreground,
        )
        Text(
            text = stringResource(R.string.cr_forge_source_picker_body) +
                " " + stringResource(
                    R.string.cr_forge_source_max,
                    ForgeSourceLimits.MAX_SELECTED,
                ),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        if (options == null) {
            Text(
                text = stringResource(R.string.cr_forge_source_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
            return@Column
        }
        ChipRow(
            options = listOf(
                "ALL" to stringResource(R.string.cr_forge_source_filter_all),
                ForgeSourceKind.DECK.name to
                    stringResource(R.string.cr_forge_source_filter_decks),
                ForgeSourceKind.MODULE.name to
                    stringResource(R.string.cr_forge_source_filter_modules),
                ForgeSourceKind.COURSE.name to
                    stringResource(R.string.cr_forge_source_filter_courses),
                ForgeSourceKind.CHEAT_SHEET.name to
                    stringResource(R.string.cr_forge_source_filter_cheat_sheets),
                ForgeSourceKind.NOTEBOOK.name to
                    stringResource(R.string.cr_forge_source_filter_notebooks),
            ),
            selected = filter,
            onSelect = onFilterChange,
        )
        Field(
            value = query,
            onValueChange = onQueryChange,
            label = stringResource(R.string.cr_forge_source_search),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
        ) {
            Text(
                text = stringResource(
                    R.string.cr_forge_source_selected,
                    selectedKeys.size,
                    pluralStringResource(
                        R.plurals.cr_count_sources,
                        ForgeSourceLimits.MAX_SELECTED,
                        ForgeSourceLimits.MAX_SELECTED,
                    ),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
                modifier = Modifier.weight(1f),
            )
            if (selectedKeys.isNotEmpty()) {
                KnowlyButton(
                    text = stringResource(R.string.cr_forge_source_clear),
                    onClick = onClear,
                    variant = KnowlyButtonVariant.Secondary,
                    size = KnowlyControlSize.Small,
                )
            }
        }
        // Filtering lowercases every title/subject; memoize so
        // unrelated Forge edits (topic, reply text) don't redo it
        // for the whole library on each keystroke.
        val visible = remember(options, query, filter) {
            val needle = query.trim().lowercase()
            options.filter { option ->
                (filter == "ALL" || option.kind.name == filter) &&
                    (needle.isEmpty() ||
                        option.title.lowercase().contains(needle) ||
                        option.subject.lowercase().contains(needle))
            }
        }
        if (visible.isEmpty()) {
            Text(
                text = stringResource(R.string.cr_forge_source_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
        visible.take(MAX_SOURCE_ROWS).forEach { option ->
            key(option.key) {
            val selected = option.key in selectedKeys
            KnowlyOptionRow(
                text = option.title.ifBlank {
                    stringResource(R.string.cr_untitled)
                },
                selected = selected,
                onClick = { onToggle(option) },
                checkbox = true,
                enabled = selected ||
                    selectedKeys.size < ForgeSourceLimits.MAX_SELECTED,
                stateDescription = sourceDetail(option),
            )
            Text(
                text = sourceDetail(option),
                style = MaterialTheme.typography.bodySmall,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
            }
        }
        if (visible.size > MAX_SOURCE_ROWS) {
            Text(
                text = stringResource(
                    R.string.cr_forge_source_showing,
                    MAX_SOURCE_ROWS,
                    visible.size,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
    }
}

@Composable
private fun sourceDetail(option: ForgeSourceOption): String {
    val kind = stringResource(
        when (option.kind) {
            ForgeSourceKind.DECK -> R.string.cr_kind_deck
            ForgeSourceKind.MODULE -> R.string.cr_kind_module
            ForgeSourceKind.COURSE -> R.string.cr_kind_course
            ForgeSourceKind.CHEAT_SHEET -> R.string.cr_kind_cheat_sheet
            ForgeSourceKind.NOTEBOOK -> R.string.cr_kind_notebook
        },
    )
    val count = pluralStringResource(
        when (option.kind) {
            ForgeSourceKind.DECK -> R.plurals.cr_count_questions
            ForgeSourceKind.MODULE -> R.plurals.cr_count_blocks
            ForgeSourceKind.COURSE -> R.plurals.cr_count_lessons
            ForgeSourceKind.CHEAT_SHEET -> R.plurals.cr_count_points
            ForgeSourceKind.NOTEBOOK -> R.plurals.cr_count_pages
        },
        option.itemCount,
        option.itemCount,
    )
    return listOf(kind, option.subject, count)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}
