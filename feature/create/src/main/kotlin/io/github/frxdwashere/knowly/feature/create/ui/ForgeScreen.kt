package io.github.frxdwashere.knowly.feature.create.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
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
import io.github.frxdwashere.knowly.feature.create.ForgePromptBuilder
import io.github.frxdwashere.knowly.feature.create.ForgeRequest
import io.github.frxdwashere.knowly.feature.create.R
import io.github.frxdwashere.knowly.feature.create.authoredFileName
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
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf(ForgeRequest()) }
    var prompt by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }
    var reply by remember { mutableStateOf("") }
    var analysis by remember { mutableStateOf<ForgeAnalysis?>(null) }
    var staged by remember { mutableStateOf<ImportPreview?>(null) }
    var replaceSameTitle by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val shareTitle = stringResource(R.string.cr_forge_share_title)
    val unknownFile = stringResource(R.string.cr_forge_unknown_file)
    val tooLarge = stringResource(R.string.cr_forge_file_too_large)
    val readFailed = stringResource(R.string.cr_forge_file_read_failed)

    fun analyze(text: String) {
        analysis = ForgeAnalyzer.analyze(text)
        staged = null
        replaceSameTitle = false
        status = null
        error = null
    }

    fun handlePicked(uri: Uri) {
        scope.launch {
            busy = true
            error = null
            try {
                val read = withContext(Dispatchers.IO) {
                    val name = queryDisplayName(context, uri)
                    val text = context.contentResolver.openInputStream(uri)
                        ?.use { readTextCapped(it, MAX_FORGE_FILE_BYTES) }
                    name to text
                }
                when {
                    read.second == null -> error = readFailed
                    read.second!!.isEmpty() -> error = tooLarge
                    else -> {
                        reply = read.second!!
                        analyze(reply)
                        status = read.first ?: unknownFile
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: readFailed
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
                ChipRow(
                    options = listOf(
                        ArtifactKind.DECK.name to stringResource(R.string.cr_kind_deck),
                        ArtifactKind.MODULE.name to
                            stringResource(R.string.cr_kind_module),
                        ArtifactKind.COURSE.name to
                            stringResource(R.string.cr_kind_course),
                        ArtifactKind.CHEAT_SHEET.name to
                            stringResource(R.string.cr_kind_cheat_sheet),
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
                Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Field(
                            value = request.subject,
                            onValueChange = { request = request.copy(subject = it) },
                            label = stringResource(R.string.cr_subject),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Field(
                            value = request.gradeLevel,
                            onValueChange = {
                                request = request.copy(gradeLevel = it)
                            },
                            label = stringResource(R.string.cr_forge_grade_level),
                        )
                    }
                }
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
                )
                Field(
                    value = request.instructions,
                    onValueChange = {
                        request = request.copy(instructions = it)
                    },
                    label = stringResource(R.string.cr_forge_instructions),
                    singleLine = false,
                    minLines = 2,
                )
                KnowlyPrimaryButton(
                    text = stringResource(R.string.cr_forge_build_prompt),
                    onClick = {
                        prompt = ForgePromptBuilder.build(request)
                        copied = false
                    },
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
                    Row(
                        horizontalArrangement = Arrangement
                            .spacedBy(KnowlySpacing.Xs),
                    ) {
                        KnowlyButton(
                            text = stringResource(
                                if (copied) R.string.cr_copied else R.string.cr_copy,
                            ),
                            onClick = {
                                clipboard.setText(AnnotatedString(prompt))
                                copied = true
                            },
                            variant = KnowlyButtonVariant.Primary,
                            size = KnowlyControlSize.Small,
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
                                    error = e.message
                                }
                            },
                            variant = KnowlyButtonVariant.Secondary,
                            size = KnowlyControlSize.Small,
                        )
                    }
                    KnowlyCard {
                        SelectionContainer {
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalKnowlyPalette.current.foreground,
                            )
                        }
                    }
                }
            }
        }
        item(key = "return") {
            SectionCard(title = stringResource(R.string.cr_forge_step3)) {
                Field(
                    value = reply,
                    onValueChange = { reply = it },
                    label = stringResource(R.string.cr_forge_reply),
                    supportingText = stringResource(R.string.cr_forge_reply_supporting),
                    singleLine = false,
                    minLines = 6,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                    KnowlyButton(
                        text = stringResource(R.string.cr_forge_check),
                        onClick = { analyze(reply) },
                        variant = KnowlyButtonVariant.Primary,
                        size = KnowlyControlSize.Small,
                        enabled = reply.isNotBlank() && !busy,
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
                                error = e.message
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
                                reply = text
                                analyze(text)
                            }
                        },
                        variant = KnowlyButtonVariant.Secondary,
                        size = KnowlyControlSize.Small,
                        enabled = !busy,
                    )
                }
                if (status != null) {
                    Text(
                        text = status!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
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
                                error = e.message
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
                                    status = null
                                    onImported()
                                } else {
                                    error = outcome.problems.joinToString("\n")
                                    staged = null
                                }
                            } catch (e: Exception) {
                                error = e.message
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
    }
    return counts.map { it.toString() to it.toString() }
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
                counts += stringResource(
                    R.string.cr_count_questions, preview.questionCount,
                )
            }
            if (preview.blockCount > 0) {
                counts += stringResource(R.string.cr_count_blocks, preview.blockCount)
            }
            if (preview.lessonCount > 0) {
                counts += stringResource(
                    R.string.cr_count_lessons, preview.lessonCount,
                )
            }
            if (preview.moduleCount > 0) {
                counts += stringResource(
                    R.string.cr_count_modules, preview.moduleCount,
                )
            }
            if (preview.sectionCount > 0) {
                counts += stringResource(
                    R.string.cr_count_sections, preview.sectionCount,
                )
            }
            if (preview.pointCount > 0) {
                counts += stringResource(R.string.cr_count_points, preview.pointCount)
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
            counts += stringResource(R.string.cr_count_decks, staged.deckCount)
        }
        if (staged.questionCount > 0) {
            counts += stringResource(
                R.string.cr_count_questions, staged.questionCount,
            )
        }
        if (staged.courseCount > 0) {
            counts += stringResource(R.string.cr_count_courses, staged.courseCount)
        }
        if (staged.moduleCount > 0) {
            counts += stringResource(R.string.cr_count_modules, staged.moduleCount)
        }
        if (staged.cheatSheetCount > 0) {
            counts += stringResource(
                R.string.cr_count_cheat_sheets, staged.cheatSheetCount,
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
                    impact.preservedCardCount,
                    impact.preservedBookmarkCount,
                    impact.preservedNoteCount,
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
        Row(horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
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
        DetectedKind.BACKUP -> R.string.cr_kind_backup
        DetectedKind.UNKNOWN -> R.string.cr_kind_unknown
    },
)

private fun queryDisplayName(
    context: android.content.Context,
    uri: Uri,
): String? = runCatching {
    context.contentResolver.query(
        uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()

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
