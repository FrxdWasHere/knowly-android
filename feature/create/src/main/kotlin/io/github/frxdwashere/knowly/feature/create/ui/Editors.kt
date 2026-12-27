package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.feature.create.ALL_BLOCK_TYPES
import io.github.frxdwashere.knowly.feature.create.AssessmentDraft
import io.github.frxdwashere.knowly.feature.create.BlockContentDraft
import io.github.frxdwashere.knowly.feature.create.BlockDraft
import io.github.frxdwashere.knowly.feature.create.CheatPointDraft
import io.github.frxdwashere.knowly.feature.create.CheatSectionDraft
import io.github.frxdwashere.knowly.feature.create.CheatSheetDraft
import io.github.frxdwashere.knowly.feature.create.CourseDraft
import io.github.frxdwashere.knowly.feature.create.CourseModuleDraft
import io.github.frxdwashere.knowly.feature.create.CreateGateway
import io.github.frxdwashere.knowly.feature.create.DeckDraft
import io.github.frxdwashere.knowly.feature.create.DraftEnvelope
import io.github.frxdwashere.knowly.feature.create.DraftIssue
import io.github.frxdwashere.knowly.feature.create.DraftStore
import io.github.frxdwashere.knowly.feature.create.ExamQuestionDraft
import io.github.frxdwashere.knowly.feature.create.LessonDraft
import io.github.frxdwashere.knowly.feature.create.ModuleDraft
import io.github.frxdwashere.knowly.feature.create.QuestionDraft
import io.github.frxdwashere.knowly.feature.create.R
import io.github.frxdwashere.knowly.feature.create.STRUCTURED_BLOCK_TYPES
import io.github.frxdwashere.knowly.feature.create.SaveFailure
import io.github.frxdwashere.knowly.feature.create.SaveResult
import io.github.frxdwashere.knowly.feature.create.SourceDraft
import io.github.frxdwashere.knowly.feature.create.ValidationDebouncer
import io.github.frxdwashere.knowly.feature.create.defaultBlockContent
import io.github.frxdwashere.knowly.feature.create.effectiveContent
import io.github.frxdwashere.knowly.feature.create.errors
import io.github.frxdwashere.knowly.feature.create.isSavedSuccess
import io.github.frxdwashere.knowly.feature.create.newLocalId
import io.github.frxdwashere.knowly.feature.create.seededExamPayload
import io.github.frxdwashere.knowly.feature.create.seededFor
import io.github.frxdwashere.knowly.feature.create.toEnvelope
import io.github.frxdwashere.knowly.feature.create.validateCheatSheet
import io.github.frxdwashere.knowly.feature.create.validateCourse
import io.github.frxdwashere.knowly.feature.create.validateDeck
import io.github.frxdwashere.knowly.feature.create.validateModule
import io.github.frxdwashere.knowly.feature.create.withContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The four artifact editors. Each owns its draft state, autosaves to
 * [DraftStore] (debounced) for crash/process-death recovery, shows
 * live validation, and saves through [CreateGateway] — success is
 * only shown when the repository outcome confirms it, and the
 * autosaved draft is deleted only then.
 */

internal class EditorSession(
    val gateway: CreateGateway,
    val profile: AppProfile,
    val isDemo: Boolean,
    val draftStore: DraftStore,
    val draftId: String,
    val nowMs: () -> Long,
    val onSaved: () -> Unit,
    val onBack: () -> Unit,
)

/**
 * Debounced draft autosave shared by every editor. The envelope is a
 * full JSON encode of the whole draft (a course draft is lessons +
 * blocks + checkpoints), so it runs on [Dispatchers.Default]: on the
 * main thread it landed 700 ms after typing stopped, exactly when
 * the next keystroke or scroll wants the frame. The store write was
 * already on IO. A newer keystroke cancels the effect, discarding a
 * superseded encode instead of saving a stale draft over fresher
 * state; the newer effect saves the newer draft.
 */
internal suspend fun EditorSession.autosaveDraft(
    envelope: () -> DraftEnvelope,
) {
    delay(700)
    val encoded = withContext(Dispatchers.Default) { envelope() }
    draftStore.save(encoded)
}

@Composable
internal fun SaveBar(
    issues: List<DraftIssue>,
    busy: Boolean,
    saved: Boolean,
    saveError: String?,
    isDemo: Boolean,
    onSave: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        IssueList(issues)
        if (isDemo) {
            StatusMessage(
                title = stringResource(R.string.cr_demo_cannot_save_title),
                body = stringResource(R.string.cr_demo_cannot_save_body),
                status = KnowlyStatus.Warning,
            )
        }
        if (saved) {
            StatusMessage(
                title = stringResource(R.string.cr_saved_title),
                body = stringResource(R.string.cr_saved_body),
                status = KnowlyStatus.Success,
            )
        }
        if (saveError != null) {
            StatusMessage(
                title = stringResource(R.string.cr_save_failed_title),
                body = saveError,
                status = KnowlyStatus.Destructive,
            )
        }
        KnowlyPrimaryButton(
            text = stringResource(R.string.cr_save),
            size = io.github.frxdwashere.knowly.core.designsystem
                .KnowlyControlSize.Large,
            onClick = onSave,
            enabled = !busy && !isDemo && issues.errors().isEmpty(),
            loading = busy,
        )
        Text(
            text = stringResource(R.string.cr_autosave_note),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
    }
}

@Composable
internal fun rememberSaveState(): Triple<
    androidx.compose.runtime.MutableState<Boolean>,
    androidx.compose.runtime.MutableState<Boolean>,
    androidx.compose.runtime.MutableState<String?>,
    > = Triple(
    remember { mutableStateOf(false) },
    remember { mutableStateOf(false) },
    remember { mutableStateOf<String?>(null) },
)

/**
 * Live validation for one editor, debounced: the initial draft is
 * validated immediately, later drafts only after a quiet period
 * (see ValidationDebouncer), and [validateNow] flushes on save so
 * a save attempt never acts on stale issues. Keyed by draft id so
 * switching drafts revalidates from scratch.
 */
internal class DebouncedIssues<T>(
    private val debouncer: ValidationDebouncer<T, List<DraftIssue>>,
) {
    var issues by mutableStateOf(debouncer.result)
        private set

    suspend fun validateAfterQuietPeriod(draft: T) {
        debouncer.validateAfterQuietPeriod(draft)?.let { issues = it }
    }

    fun validateNow(draft: T): List<DraftIssue> {
        val fresh = debouncer.validateNow(draft)
        issues = fresh
        return fresh
    }
}

@Composable
internal fun <T> rememberDebouncedIssues(
    draftId: String,
    draft: T,
    validate: (T) -> List<DraftIssue>,
): DebouncedIssues<T> {
    val state = remember(draftId) {
        DebouncedIssues(ValidationDebouncer(draft, validate = validate))
    }
    // Restarting on every draft change cancels the pending wait, so
    // a burst of keystrokes validates once, for the latest draft.
    LaunchedEffect(draft) { state.validateAfterQuietPeriod(draft) }
    return state
}

/**
 * Localised text for every gateway-owned [SaveFailure], resolved
 * in composition and captured by the save coroutine (which cannot
 * call stringResource). Repository-owned problem strings and
 * import-validation messages pass through verbatim: their wording
 * belongs to the data/contracts layers, outside this module.
 */
@Composable
internal fun rememberSaveFailureTexts(): Map<SaveFailure, String> =
    mapOf(
        SaveFailure.EXAM_EDITING_UNAVAILABLE to stringResource(
            R.string.cr_save_failure_exam_editing_unavailable,
        ),
        SaveFailure.SAVE_DECK_FIRST to stringResource(
            R.string.cr_save_failure_save_deck_first,
        ),
        SaveFailure.DEMO_CANNOT_SAVE to stringResource(
            R.string.cr_save_failure_demo,
        ),
        SaveFailure.DECK_EXAM_QUESTION_NOT_SAVED to stringResource(
            R.string.cr_save_failure_deck_exam_question,
        ),
        SaveFailure.DECK_NOT_FOUND to stringResource(
            R.string.cr_save_failure_deck_not_found,
        ),
        SaveFailure.MODULE_EXAM_QUESTION_NOT_SAVED to stringResource(
            R.string.cr_save_failure_module_exam_question,
        ),
        SaveFailure.COURSE_EXAM_QUESTION_NOT_SAVED to stringResource(
            R.string.cr_save_failure_course_exam_question,
        ),
        SaveFailure.EXAM_PAPER_NOT_SAVED to stringResource(
            R.string.cr_save_failure_exam_paper_not_saved,
        ),
        SaveFailure.SAVE_FAILED to stringResource(
            R.string.cr_save_failed_body,
        ),
    )

internal fun SaveResult.errorText(
    failureTexts: Map<SaveFailure, String>,
): String? = when (this) {
    is SaveResult.Saved -> null
    is SaveResult.UpdatedDeck -> null
    is SaveResult.SavedExam -> null
    is SaveResult.InvalidDraft -> null // shown via IssueList
    is SaveResult.InvalidImport -> errors.joinToString("\n") {
        "${it.path}: ${it.message}"
    }
    is SaveResult.Failed -> listOfNotNull(
        failure?.let { failureTexts[it] },
    ).plus(problems).joinToString("\n").ifEmpty { null }
}


/**
 * One exam-grade pool (deck / module checkpoint / lesson
 * checkpoint / assessment). [onChange] always marks the pool
 * loaded in the caller, so a save may authoritatively replace it.
 * [allowAdd] is false only when the pool was never loaded (a
 * recovered pre-pool draft): adding there would let the save
 * replace a stored pool the author never saw. Preserved
 * questions stay editable/deletable either way.
 */
@Composable
internal fun ExamPoolEditor(
    examQuestions: List<ExamQuestionDraft>,
    body: String,
    allowAdd: Boolean = true,
    onChange: (List<ExamQuestionDraft>) -> Unit,
) {
    // Latest-pool holders for the stable row callbacks; see
    // StableDrafts. Untouched rows skip while typing in one.
    val questionsState = rememberUpdatedState(examQuestions)
    val onChangeState = rememberUpdatedState(onChange)
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
        Text(
            text = stringResource(
                R.string.cr_exam_questions_count, examQuestions.size,
            ),
            style = MaterialTheme.typography.titleMedium,
            color = LocalKnowlyPalette.current.foreground,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = LocalKnowlyPalette.current.mutedForeground,
        )
        examQuestions.forEachIndexed { index, exam ->
            key(exam.id) {
            val callbacks = rememberPoolRowCallbacks(
                index = index,
                itemsState = questionsState,
                onChangeState = onChangeState,
            )
            ExamQuestionEditor(
                stableDraft = StableExamQuestionDraft(exam),
                index = index,
                total = examQuestions.size,
                onChange = callbacks.onChange,
                onMoveUp = callbacks.onMoveUp,
                onMoveDown = callbacks.onMoveDown,
                onDelete = callbacks.onDelete,
            )
            }
        }
        if (allowAdd) {
            val onAdd = remember {
                { addExamQuestion(questionsState, onChangeState) }
            }
            KnowlyButton(
                text = stringResource(R.string.cr_add_exam_question),
                onClick = onAdd,
            )
        }
    }
}

/** Append a seeded exam question to the latest pool. */
internal fun addExamQuestion(
    questionsState: State<List<ExamQuestionDraft>>,
    onChangeState: State<(List<ExamQuestionDraft>) -> Unit>,
) {
    onChangeState.value(
        questionsState.value + ExamQuestionDraft(
            payloadLoaded = true,
        ).seededExamPayload("odd-one-out"),
    )
}

/**
 * Lazy variant of [ExamPoolEditor] for top-level editor pages:
 * each exam question is its own LazyColumn item with a stable key,
 * so off-screen questions are not composed at all. The Column
 * version above remains for pools nested inside a card (course
 * lessons/assessments), where a nested lazy list cannot scroll.
 */
internal fun LazyListScope.examPoolItems(
    examQuestions: List<ExamQuestionDraft>,
    bodyRes: Int,
    allowAdd: Boolean = true,
    onChange: (List<ExamQuestionDraft>) -> Unit,
) {
    item(key = "exam-questions-header", contentType = "exam-questions-header") {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
            Text(
                text = stringResource(
                    R.string.cr_exam_questions_count, examQuestions.size,
                ),
                style = MaterialTheme.typography.titleMedium,
                color = LocalKnowlyPalette.current.foreground,
            )
            Text(
                text = stringResource(bodyRes),
                style = MaterialTheme.typography.bodyMedium,
                color = LocalKnowlyPalette.current.mutedForeground,
            )
        }
    }
    items(
        count = examQuestions.size,
        key = { index -> "exam-question-${examQuestions[index].id}" },
        contentType = { "exam-question-row" },
    ) { index ->
        val exam = examQuestions[index]
        // Item content still runs per keystroke (it captures the
        // pool), but it only refreshes the latest-state holders;
        // the row itself skips unless its own draft changed.
        // See StableDrafts.
        val questionsState = rememberUpdatedState(examQuestions)
        val onChangeState = rememberUpdatedState(onChange)
        val callbacks = rememberPoolRowCallbacks(
            index = index,
            itemsState = questionsState,
            onChangeState = onChangeState,
        )
        ExamQuestionEditor(
            stableDraft = StableExamQuestionDraft(exam),
            index = index,
            total = examQuestions.size,
            onChange = callbacks.onChange,
            onMoveUp = callbacks.onMoveUp,
            onMoveDown = callbacks.onMoveDown,
            onDelete = callbacks.onDelete,
        )
    }
    if (allowAdd) {
        item(key = "add-exam-question", contentType = "add-exam-question") {
            val questionsState = rememberUpdatedState(examQuestions)
            val onChangeState = rememberUpdatedState(onChange)
            val onAdd = remember {
                { addExamQuestion(questionsState, onChangeState) }
            }
            KnowlyButton(
                text = stringResource(R.string.cr_add_exam_question),
                onClick = onAdd,
            )
        }
    }
}

// ------------------------------------------------------------- deck

@Composable
internal fun DeckEditor(
    session: EditorSession,
    initial: DeckDraft,
) {
    var draft by remember(session.draftId) { mutableStateOf(initial) }
    val (busy, saved, saveError) = rememberSaveState()
    val failureTexts = rememberSaveFailureTexts()
    val scope = rememberCoroutineScope()
    LaunchedEffect(draft) {
        session.autosaveDraft {
            draft.toEnvelope(session.draftId, session.nowMs())
        }
    }
    val validation = rememberDebouncedIssues(session.draftId, draft, ::validateDeck)
    val issues = validation.issues
    CreatePage(
        title = stringResource(
            if (draft.existingDeckId == null) R.string.cr_new_deck
            else R.string.cr_edit_deck,
        ),
        description = stringResource(R.string.cr_deck_editor_description),
        eyebrow = stringResource(R.string.cr_create_eyebrow),
        onBack = session.onBack,
    ) {
        item(key = "meta", contentType = "meta") {
            SectionCard(title = stringResource(R.string.cr_details)) {
                Field(
                    value = draft.title,
                    onValueChange = { draft = draft.copy(title = it) },
                    label = stringResource(R.string.cr_title),
                    errorText = if (draft.title.isBlank()) {
                        stringResource(R.string.cr_issue_title_blank)
                    } else {
                        null
                    },
                )
                Field(
                    value = draft.subject,
                    onValueChange = { draft = draft.copy(subject = it) },
                    label = stringResource(R.string.cr_subject),
                )
                Field(
                    value = draft.description,
                    onValueChange = { draft = draft.copy(description = it) },
                    label = stringResource(R.string.cr_description),
                    singleLine = false,
                )
                TagsField(
                    values = draft.tags,
                    onValuesChange = { draft = draft.copy(tags = it) },
                    label = stringResource(R.string.cr_tags),
                )
                SwitchRow(
                    label = stringResource(R.string.cr_is_stem),
                    checked = draft.isSTEM == true,
                    onCheckedChange = { draft = draft.copy(isSTEM = it) },
                )
                SwitchRow(
                    label = stringResource(R.string.cr_needs_equations),
                    checked = draft.needsEquations == true,
                    onCheckedChange = { draft = draft.copy(needsEquations = it) },
                )
                SwitchRow(
                    label = stringResource(R.string.cr_needs_graphs),
                    checked = draft.needsGraphs == true,
                    onCheckedChange = { draft = draft.copy(needsGraphs = it) },
                )
                if (draft.existingDeckId != null && draft.hasPreservedFields) {
                    StatusMessage(
                        title = stringResource(R.string.cr_deck_preserved_title),
                        body = stringResource(R.string.cr_deck_preserved_body),
                        status = KnowlyStatus.Info,
                    )
                }
            }
        }
        item(key = "questions-header", contentType = "questions-header") {
            Text(
                text = stringResource(
                    R.string.cr_questions_count, draft.questions.size,
                ),
                style = MaterialTheme.typography.titleMedium,
                color = LocalKnowlyPalette.current.foreground,
            )
        }
        questionPoolItems(
            questions = draft.questions,
            onChange = { draft = draft.copy(questions = it) },
            addTextRes = R.string.cr_add_question,
        )
        if (draft.existingDeckId == null) {
            item(key = "exam-questions", contentType = "exam-questions") {
                Column(
                    verticalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Sm),
                ) {
                    Text(
                        text = stringResource(
                            R.string.cr_exam_questions_count, 0,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = LocalKnowlyPalette.current.foreground,
                    )
                    Text(
                        text = stringResource(
                            R.string.cr_exam_new_deck_note,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                }
            }
        } else {
            examPoolItems(
                examQuestions = draft.examQuestions,
                bodyRes = R.string.cr_exam_questions_body,
                onChange = {
                    draft = draft.copy(
                        examQuestions = it,
                        examQuestionsLoaded = true,
                    )
                },
            )
        }
        item(key = "save", contentType = "save") {
            SaveBar(
                issues = issues,
                busy = busy.value,
                saved = saved.value,
                saveError = saveError.value,
                isDemo = session.isDemo,
                onSave = onSave@{
                    // Immediate validation on save: never act on
                    // debounced (stale) issues.
                    if (validation.validateNow(draft).errors().isNotEmpty()) {
                        return@onSave
                    }
                    scope.launch {
                        busy.value = true
                        saveError.value = null
                        saved.value = false
                        val result = runCatching {
                            session.gateway.saveDeck(session.profile, draft)
                        }.getOrElse {
                            SaveResult.Failed(
                                failure = SaveFailure.SAVE_FAILED,
                            )
                        }
                        busy.value = false
                        if (result.isSavedSuccess) {
                            session.draftStore.delete(session.draftId)
                            saved.value = true
                            session.onSaved()
                        } else {
                            saveError.value = result.errorText(failureTexts)
                        }
                    }
                },
            )
        }
    }
}

// ----------------------------------------------------------- blocks

@Composable
internal fun BlockEditor(
    stableDraft: StableBlockDraft,
    index: Int,
    total: Int,
    stablePool: StableList<QuestionDraft>,
    stableExamPool: StableList<ExamQuestionDraft> =
        StableList(emptyList()),
    onChange: (BlockDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val draft = stableDraft.draft
    // Checkpoint pools; callers pass empty lists for other block
    // types so question-pool keystrokes cannot recompose them.
    val pool = stablePool.items
    val examPool = stableExamPool.items
    KnowlyCard(variant = KnowlyCardVariant.Flat) {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
            RowControls(
                label = stringResource(R.string.cr_block_number, index + 1) +
                    " · " + blockTypeLabel(draft.type),
                canMoveUp = index > 0,
                canMoveDown = index < total - 1,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onDelete = onDelete,
            )
            ChipRow(
                options = ALL_BLOCK_TYPES.map { it to blockTypeLabel(it) },
                selected = draft.type,
                onSelect = { type ->
                    // Switching to a structured type seeds its native
                    // form from the validated template, unless the
                    // block already carries that type's content (typed
                    // fields survive a round-trip through core types;
                    // each form edits only its own fields). Legacy
                    // JSON payloads are parsed into the form, never
                    // shown as JSON.
                    val seeded = when {
                        type !in STRUCTURED_BLOCK_TYPES -> draft
                        draft.type == type -> draft
                        else -> draft.copy(
                            content = (draft.content
                                ?: draft.effectiveContent()
                                ?: BlockContentDraft()).seededFor(type),
                        )
                    }
                    onChange(
                        seeded.copy(
                            type = type,
                            contentJson = if (type in STRUCTURED_BLOCK_TYPES) {
                                ""
                            } else {
                                seeded.contentJson
                            },
                            tone = if (type == "callout" && draft.tone.isBlank()) {
                                "info"
                            } else {
                                draft.tone
                            },
                        ),
                    )
                },
                label = stringResource(R.string.cr_block_type),
            )
            when (draft.type) {
                "markdown", "callout", "example" -> {
                    Field(
                        value = draft.title,
                        onValueChange = { onChange(draft.copy(title = it)) },
                        label = stringResource(R.string.cr_block_title_optional),
                    )
                    Field(
                        value = draft.markdown,
                        onValueChange = { onChange(draft.copy(markdown = it)) },
                        label = stringResource(R.string.cr_block_markdown),
                        supportingText = stringResource(
                            R.string.cr_block_markdown_supporting,
                        ),
                        singleLine = false,
                        minLines = 4,
                    )
                    if (draft.type == "callout") {
                        ChipRow(
                            options = listOf(
                                "info" to stringResource(R.string.cr_tone_info),
                                "tip" to stringResource(R.string.cr_tone_tip),
                                "warning" to stringResource(R.string.cr_tone_warning),
                                "definition" to
                                    stringResource(R.string.cr_tone_definition),
                            ),
                            selected = draft.tone.ifBlank { "info" },
                            onSelect = { onChange(draft.copy(tone = it)) },
                            label = stringResource(R.string.cr_callout_tone),
                        )
                    }
                    LinesField(
                        values = draft.highlightedText,
                        onValuesChange = {
                            onChange(draft.copy(highlightedText = it))
                        },
                        label = stringResource(R.string.cr_highlights),
                        supportingText = stringResource(
                            R.string.cr_highlights_supporting,
                        ),
                    )
                }
                "image" -> {
                    Field(
                        value = draft.title,
                        onValueChange = { onChange(draft.copy(title = it)) },
                        label = stringResource(R.string.cr_block_title_optional),
                    )
                    Field(
                        value = draft.url,
                        onValueChange = { onChange(draft.copy(url = it)) },
                        label = stringResource(R.string.cr_image_url),
                        supportingText = stringResource(
                            R.string.cr_image_url_supporting,
                        ),
                    )
                    Field(
                        value = draft.alt,
                        onValueChange = { onChange(draft.copy(alt = it)) },
                        label = stringResource(R.string.cr_image_alt),
                    )
                    Field(
                        value = draft.caption,
                        onValueChange = { onChange(draft.copy(caption = it)) },
                        label = stringResource(R.string.cr_image_caption),
                    )
                }
                "checkpoint" -> {
                    if (pool.isEmpty() && examPool.isEmpty()) {
                        StatusMessage(
                            title = stringResource(
                                R.string.cr_checkpoint_no_pool_title,
                            ),
                            body = stringResource(
                                R.string.cr_checkpoint_no_pool_body,
                            ),
                            status = KnowlyStatus.Warning,
                        )
                    } else {
                        ChipRow(
                            options = pool.mapIndexed { i, q ->
                                q.id to stringResource(
                                    R.string.cr_checkpoint_option,
                                    i + 1,
                                    q.question.ifBlank { "…" }.take(40),
                                )
                            } + examPool.mapIndexed { i, q ->
                                q.id to stringResource(
                                    R.string.cr_checkpoint_exam_option,
                                    pool.size + i + 1,
                                    q.question.ifBlank { "…" }.take(40),
                                )
                            },
                            selected = draft.questionId,
                            onSelect = { onChange(draft.copy(questionId = it)) },
                            label = stringResource(R.string.cr_checkpoint_question),
                        )
                    }
                }
                "divider" -> Text(
                    text = stringResource(R.string.cr_divider_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
                "activity" -> {
                    Field(
                        value = draft.title,
                        onValueChange = { onChange(draft.copy(title = it)) },
                        label = stringResource(R.string.cr_block_title_optional),
                    )
                    Field(
                        value = draft.deckId,
                        onValueChange = { onChange(draft.copy(deckId = it)) },
                        label = stringResource(R.string.cr_activity_deck_id),
                        supportingText = stringResource(
                            R.string.cr_activity_deck_id_supporting,
                        ),
                    )
                    Field(
                        value = draft.markdown,
                        onValueChange = { onChange(draft.copy(markdown = it)) },
                        label = stringResource(R.string.cr_block_markdown),
                        singleLine = false,
                        minLines = 2,
                    )
                }
                in STRUCTURED_BLOCK_TYPES -> {
                    // Bespoke native form per structured type; the
                    // validated template only seeds/resets the form.
                    Field(
                        value = draft.title,
                        onValueChange = { onChange(draft.copy(title = it)) },
                        label = stringResource(R.string.cr_block_title_optional),
                    )
                    StructuredBlockForm(
                        type = draft.type,
                        content = draft.effectiveContent()
                            ?: defaultBlockContent(draft.type)
                            ?: BlockContentDraft(),
                        onChange = { onChange(draft.withContent(it)) },
                    )
                    KnowlyButton(
                        text = stringResource(R.string.cr_reset_template),
                        onClick = {
                            defaultBlockContent(draft.type)?.let { seed ->
                                onChange(draft.withContent(seed))
                            }
                        },
                        variant = KnowlyButtonVariant.Ghost,
                        size = KnowlyControlSize.Small,
                    )
                    Field(
                        value = draft.markdown,
                        onValueChange = { onChange(draft.copy(markdown = it)) },
                        label = stringResource(R.string.cr_block_markdown_optional),
                        singleLine = false,
                        minLines = 2,
                    )
                    if (draft.markdown.isNotBlank()) {
                        LinesField(
                            values = draft.highlightedText,
                            onValuesChange = {
                                onChange(draft.copy(highlightedText = it))
                            },
                            label = stringResource(R.string.cr_highlights),
                            supportingText = stringResource(
                                R.string.cr_highlights_supporting,
                            ),
                        )
                    }
                }
                else -> {
                    // Unknown/future type: payload is preserved
                    // verbatim; there is no JSON editor to corrupt it.
                    StatusMessage(
                        title = stringResource(R.string.cr_block_unknown_title),
                        body = stringResource(R.string.cr_block_unknown_body),
                        status = KnowlyStatus.Warning,
                    )
                    Field(
                        value = draft.title,
                        onValueChange = { onChange(draft.copy(title = it)) },
                        label = stringResource(R.string.cr_block_title_optional),
                    )
                    Field(
                        value = draft.markdown,
                        onValueChange = { onChange(draft.copy(markdown = it)) },
                        label = stringResource(R.string.cr_block_markdown_optional),
                        singleLine = false,
                        minLines = 2,
                    )
                }
            }
        }
    }
}

@Composable
internal fun BlockListEditor(
    blocks: List<BlockDraft>,
    pool: List<QuestionDraft>,
    onChange: (List<BlockDraft>) -> Unit,
    examPool: List<ExamQuestionDraft> = emptyList(),
) {
    val blocksState = rememberUpdatedState(blocks)
    val onChangeState = rememberUpdatedState(onChange)
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        blocks.forEachIndexed { index, block ->
            key(block.id) {
            val callbacks = rememberPoolRowCallbacks(
                index = index,
                itemsState = blocksState,
                onChangeState = onChangeState,
            )
            BlockEditor(
                stableDraft = StableBlockDraft(block),
                index = index,
                total = blocks.size,
                // Only checkpoint blocks read the pools; passing
                // them to every block would recompose all blocks
                // on every question-pool keystroke.
                stablePool = if (block.type == "checkpoint") {
                    StableList(pool)
                } else {
                    StableList(emptyList())
                },
                stableExamPool = if (block.type == "checkpoint") {
                    StableList(examPool)
                } else {
                    StableList(emptyList())
                },
                onChange = callbacks.onChange,
                onMoveUp = callbacks.onMoveUp,
                onMoveDown = callbacks.onMoveDown,
                onDelete = callbacks.onDelete,
            )
            }
        }
        val onAdd = remember {
            { onChangeState.value(blocksState.value + BlockDraft()) }
        }
        AddButton(
            text = stringResource(R.string.cr_add_block),
            onClick = onAdd,
        )
    }
}

/**
 * Lazy variant of [BlockListEditor] for top-level editor pages:
 * each block is its own LazyColumn item with a stable key, so
 * off-screen blocks (and their structured forms) are not composed.
 * The Column version remains for blocks nested in course lessons.
 */
internal fun LazyListScope.blockListItems(
    blocks: List<BlockDraft>,
    pool: List<QuestionDraft>,
    onChange: (List<BlockDraft>) -> Unit,
    examPool: List<ExamQuestionDraft> = emptyList(),
) {
    items(
        count = blocks.size,
        key = { index -> "block-${blocks[index].id}" },
        contentType = { "block-editor-row" },
    ) { index ->
        val block = blocks[index]
        val blocksState = rememberUpdatedState(blocks)
        val onChangeState = rememberUpdatedState(onChange)
        val callbacks = rememberPoolRowCallbacks(
            index = index,
            itemsState = blocksState,
            onChangeState = onChangeState,
        )
        BlockEditor(
            stableDraft = StableBlockDraft(block),
            index = index,
            total = blocks.size,
            stablePool = if (block.type == "checkpoint") {
                StableList(pool)
            } else {
                StableList(emptyList())
            },
            stableExamPool = if (block.type == "checkpoint") {
                StableList(examPool)
            } else {
                StableList(emptyList())
            },
            onChange = callbacks.onChange,
            onMoveUp = callbacks.onMoveUp,
            onMoveDown = callbacks.onMoveDown,
            onDelete = callbacks.onDelete,
        )
    }
    item(key = "add-block", contentType = "add-block") {
        val blocksState = rememberUpdatedState(blocks)
        val onChangeState = rememberUpdatedState(onChange)
        val onAdd = remember {
            { onChangeState.value(blocksState.value + BlockDraft()) }
        }
        AddButton(
            text = stringResource(R.string.cr_add_block),
            onClick = onAdd,
        )
    }
}

// ----------------------------------------------------------- module

@Composable
internal fun ModuleEditor(
    session: EditorSession,
    initial: ModuleDraft,
) {
    var draft by remember(session.draftId) { mutableStateOf(initial) }
    val (busy, saved, saveError) = rememberSaveState()
    val failureTexts = rememberSaveFailureTexts()
    val scope = rememberCoroutineScope()
    LaunchedEffect(draft) {
        session.autosaveDraft {
            draft.toEnvelope(session.draftId, session.nowMs())
        }
    }
    val validation = rememberDebouncedIssues(session.draftId, draft, ::validateModule)
    val issues = validation.issues
    CreatePage(
        title = stringResource(
            if (draft.isExisting) R.string.cr_edit_module else R.string.cr_new_module,
        ),
        description = stringResource(R.string.cr_module_editor_description),
        eyebrow = stringResource(R.string.cr_create_eyebrow),
        onBack = session.onBack,
    ) {
        item(key = "meta", contentType = "meta") {
            SectionCard(title = stringResource(R.string.cr_details)) {
                Field(
                    value = draft.title,
                    onValueChange = { draft = draft.copy(title = it) },
                    label = stringResource(R.string.cr_title),
                    errorText = if (draft.title.isBlank()) {
                        stringResource(R.string.cr_issue_title_blank)
                    } else {
                        null
                    },
                )
                Field(
                    value = draft.subject,
                    onValueChange = { draft = draft.copy(subject = it) },
                    label = stringResource(R.string.cr_subject),
                )
                Field(
                    value = draft.description,
                    onValueChange = { draft = draft.copy(description = it) },
                    label = stringResource(R.string.cr_description),
                    singleLine = false,
                )
                ChipRow(
                    options = listOf(
                        "1" to stringResource(R.string.cr_module_difficulty_1),
                        "2" to stringResource(R.string.cr_module_difficulty_2),
                        "3" to stringResource(R.string.cr_module_difficulty_3),
                    ),
                    selected = draft.difficulty.toString(),
                    onSelect = {
                        draft = draft.copy(difficulty = it.toIntOrNull() ?: 2)
                    },
                    label = stringResource(R.string.cr_question_difficulty),
                )
                AdaptiveFieldRow(
                    first = {
                        Field(
                            value = draft.emoji,
                            onValueChange = { draft = draft.copy(emoji = it) },
                            label = stringResource(R.string.cr_emoji),
                        )
                    },
                    second = {
                        Field(
                            value = draft.estimatedMinutes,
                            onValueChange = {
                                draft = draft.copy(estimatedMinutes = it)
                        },
                        label = stringResource(R.string.cr_estimated_minutes),
                    )
                    },
                )
                LinesField(
                    values = draft.objectives,
                    onValuesChange = { draft = draft.copy(objectives = it) },
                    label = stringResource(R.string.cr_objectives),
                    supportingText = stringResource(R.string.cr_one_per_line),
                )
                TagsField(
                    values = draft.tags,
                    onValuesChange = { draft = draft.copy(tags = it) },
                    label = stringResource(R.string.cr_tags),
                )
                SwitchRow(
                    label = stringResource(R.string.cr_is_stem),
                    checked = draft.isSTEM,
                    onCheckedChange = { draft = draft.copy(isSTEM = it) },
                )
                SwitchRow(
                    label = stringResource(R.string.cr_needs_equations),
                    checked = draft.needsEquations,
                    onCheckedChange = { draft = draft.copy(needsEquations = it) },
                )
                SwitchRow(
                    label = stringResource(R.string.cr_needs_graphs),
                    checked = draft.needsGraphs,
                    onCheckedChange = { draft = draft.copy(needsGraphs = it) },
                )
            }
        }
        item(key = "blocks-header", contentType = "blocks-header") {
            Text(
                text = stringResource(R.string.cr_blocks_count, draft.blocks.size),
                style = MaterialTheme.typography.titleMedium,
                color = LocalKnowlyPalette.current.foreground,
            )
        }
        blockListItems(
            blocks = draft.blocks,
            pool = draft.questions,
            onChange = { draft = draft.copy(blocks = it) },
            examPool = draft.examQuestions,
        )
        item(key = "checkpoints-header", contentType = "checkpoints-header") {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm)) {
                Text(
                    text = stringResource(
                        R.string.cr_checkpoints_count,
                        draft.questions.size + draft.examQuestions.size,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = LocalKnowlyPalette.current.foreground,
                )
                Text(
                    text = stringResource(R.string.cr_checkpoints_supporting),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
        }
        questionPoolItems(
            questions = draft.questions,
            onChange = { draft = draft.copy(questions = it) },
            addTextRes = R.string.cr_add_checkpoint,
        )
        examPoolItems(
            examQuestions = draft.examQuestions,
            bodyRes = R.string.cr_exam_checkpoint_body,
            onChange = {
                draft = draft.copy(
                    examQuestions = it,
                    examQuestionsLoaded = true,
                )
            },
        )
        item(key = "save", contentType = "save") {
            SaveBar(
                issues = issues,
                busy = busy.value,
                saved = saved.value,
                saveError = saveError.value,
                isDemo = session.isDemo,
                onSave = onSave@{
                    // Immediate validation on save: never act on
                    // debounced (stale) issues.
                    if (validation.validateNow(draft).errors().isNotEmpty()) {
                        return@onSave
                    }
                    scope.launch {
                        busy.value = true
                        saveError.value = null
                        saved.value = false
                        val result = runCatching {
                            session.gateway.saveModule(
                                session.profile, draft, session.nowMs(),
                            )
                        }.getOrElse {
                            SaveResult.Failed(
                                failure = SaveFailure.SAVE_FAILED,
                            )
                        }
                        busy.value = false
                        if (result.isSavedSuccess) {
                            session.draftStore.delete(session.draftId)
                            saved.value = true
                            draft = draft.copy(isExisting = true)
                            session.onSaved()
                        } else {
                            saveError.value = result.errorText(failureTexts)
                        }
                    }
                },
            )
        }
    }
}

// ----------------------------------------------------------- course

@Composable
internal fun CourseEditor(
    session: EditorSession,
    initial: CourseDraft,
) {
    var draft by remember(session.draftId) { mutableStateOf(initial) }
    val (busy, saved, saveError) = rememberSaveState()
    val failureTexts = rememberSaveFailureTexts()
    val scope = rememberCoroutineScope()
    LaunchedEffect(draft) {
        session.autosaveDraft {
            draft.toEnvelope(session.draftId, session.nowMs())
        }
    }
    val validation = rememberDebouncedIssues(session.draftId, draft, ::validateCourse)
    val issues = validation.issues
    CreatePage(
        title = stringResource(
            if (draft.isExisting) R.string.cr_edit_course else R.string.cr_new_course,
        ),
        description = stringResource(R.string.cr_course_editor_description),
        eyebrow = stringResource(R.string.cr_create_eyebrow),
        onBack = session.onBack,
    ) {
        item(key = "meta", contentType = "meta") {
            SectionCard(title = stringResource(R.string.cr_details)) {
                Field(
                    value = draft.title,
                    onValueChange = { draft = draft.copy(title = it) },
                    label = stringResource(R.string.cr_title),
                    errorText = if (draft.title.isBlank()) {
                        stringResource(R.string.cr_issue_title_blank)
                    } else {
                        null
                    },
                )
                Field(
                    value = draft.subject,
                    onValueChange = { draft = draft.copy(subject = it) },
                    label = stringResource(R.string.cr_subject),
                )
                Field(
                    value = draft.description,
                    onValueChange = { draft = draft.copy(description = it) },
                    label = stringResource(R.string.cr_description),
                    singleLine = false,
                )
                AdaptiveFieldRow(
                    first = {
                        Field(
                            value = draft.level,
                            onValueChange = { draft = draft.copy(level = it) },
                            label = stringResource(R.string.cr_level),
                        )
                    },
                    second = {
                        Field(
                            value = draft.estimatedMinutes,
                            onValueChange = {
                                draft = draft.copy(estimatedMinutes = it)
                        },
                        label = stringResource(R.string.cr_estimated_minutes),
                    )
                    },
                )
                LinesField(
                    values = draft.objectives,
                    onValuesChange = { draft = draft.copy(objectives = it) },
                    label = stringResource(R.string.cr_objectives),
                    supportingText = stringResource(R.string.cr_one_per_line),
                )
                TagsField(
                    values = draft.tags,
                    onValuesChange = { draft = draft.copy(tags = it) },
                    label = stringResource(R.string.cr_tags),
                )
                SwitchRow(
                    label = stringResource(R.string.cr_is_stem),
                    checked = draft.isSTEM,
                    onCheckedChange = { draft = draft.copy(isSTEM = it) },
                )
                SwitchRow(
                    label = stringResource(R.string.cr_needs_equations),
                    checked = draft.needsEquations,
                    onCheckedChange = { draft = draft.copy(needsEquations = it) },
                )
                SwitchRow(
                    label = stringResource(R.string.cr_needs_graphs),
                    checked = draft.needsGraphs,
                    onCheckedChange = { draft = draft.copy(needsGraphs = it) },
                )
            }
        }
        item(key = "sources", contentType = "sources") {
            SectionCard(title = stringResource(R.string.cr_sources)) {
                draft.sources.forEachIndexed { index, source ->
                    key(source.id) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    ) {
                        RowControls(
                            label = stringResource(
                                R.string.cr_source_number, index + 1,
                            ),
                            canMoveUp = index > 0,
                            canMoveDown = index < draft.sources.size - 1,
                            onMoveUp = {
                                draft = draft.copy(
                                    sources = draft.sources.moved(index, index - 1),
                                )
                            },
                            onMoveDown = {
                                draft = draft.copy(
                                    sources = draft.sources.moved(index, index + 1),
                                )
                            },
                            onDelete = {
                                draft = draft.copy(
                                    sources = draft.sources
                                        .filterIndexed { i, _ -> i != index },
                                )
                            },
                        )
                        Field(
                            value = source.title,
                            onValueChange = {
                                draft = draft.copy(
                                    sources = draft.sources.replaced(
                                        index, source.copy(title = it),
                                    ),
                                )
                            },
                            label = stringResource(R.string.cr_source_title),
                        )
                        Field(
                            value = source.content,
                            onValueChange = {
                                draft = draft.copy(
                                    sources = draft.sources.replaced(
                                        index, source.copy(content = it),
                                    ),
                                )
                            },
                            label = stringResource(R.string.cr_source_content),
                            singleLine = false,
                            minLines = 3,
                        )
                    }
                    }
                }
                val sourceTitle =
                    stringResource(R.string.cr_source_default_title)
                AddButton(
                    text = stringResource(R.string.cr_add_source),
                    onClick = {
                        draft = draft.copy(
                            sources = draft.sources +
                                SourceDraft(title = sourceTitle),
                        )
                    },
                )
            }
        }
        items(
            count = draft.modules.size,
            key = { index -> "course-module-${draft.modules[index].id}" },
            contentType = { "course-module-row" },
        ) { moduleIndex ->
            val module = draft.modules[moduleIndex]
            CourseModuleEditor(
                module = module,
                index = moduleIndex,
                total = draft.modules.size,
                onChange = { updated ->
                    draft = draft.copy(
                        modules = draft.modules.replaced(moduleIndex, updated),
                    )
                },
                onMoveUp = {
                    draft = draft.copy(
                        modules = draft.modules.moved(moduleIndex, moduleIndex - 1),
                    )
                },
                onMoveDown = {
                    draft = draft.copy(
                        modules = draft.modules.moved(moduleIndex, moduleIndex + 1),
                    )
                },
                onDelete = {
                    draft = draft.copy(
                        modules = draft.modules
                            .filterIndexed { i, _ -> i != moduleIndex },
                    )
                },
            )
        }
        item(key = "add-module", contentType = "add-module") {
            AddButton(
                text = stringResource(R.string.cr_add_course_module),
                onClick = {
                    draft = draft.copy(modules = draft.modules + CourseModuleDraft())
                },
            )
        }
        item(key = "final-exam", contentType = "final-exam") {
            val finalExamTitle =
                stringResource(R.string.cr_final_exam)
            SectionCard(title = finalExamTitle) {
                if (draft.finalExam == null) {
                    AddButton(
                        text = stringResource(R.string.cr_add_final_exam),
                        onClick = {
                            draft = draft.copy(
                                finalExam = AssessmentDraft(
                                    title = finalExamTitle,
                                    // Fresh id: the empty exam-grade
                                    // pool is authoritative, so new
                                    // questions may be authored now.
                                    examQuestionsLoaded = true,
                                ),
                            )
                        },
                    )
                } else {
                    AssessmentEditor(
                        assessment = draft.finalExam!!,
                        onChange = { draft = draft.copy(finalExam = it) },
                        onRemove = { draft = draft.copy(finalExam = null) },
                    )
                }
            }
        }
        item(key = "save", contentType = "save") {
            SaveBar(
                issues = issues,
                busy = busy.value,
                saved = saved.value,
                saveError = saveError.value,
                isDemo = session.isDemo,
                onSave = onSave@{
                    // Immediate validation on save: never act on
                    // debounced (stale) issues.
                    if (validation.validateNow(draft).errors().isNotEmpty()) {
                        return@onSave
                    }
                    scope.launch {
                        busy.value = true
                        saveError.value = null
                        saved.value = false
                        val result = runCatching {
                            session.gateway.saveCourse(
                                session.profile, draft, session.nowMs(),
                            )
                        }.getOrElse {
                            SaveResult.Failed(
                                failure = SaveFailure.SAVE_FAILED,
                            )
                        }
                        busy.value = false
                        if (result.isSavedSuccess) {
                            session.draftStore.delete(session.draftId)
                            saved.value = true
                            draft = draft.copy(isExisting = true)
                            session.onSaved()
                        } else {
                            saveError.value = result.errorText(failureTexts)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun CourseModuleEditor(
    module: CourseModuleDraft,
    index: Int,
    total: Int,
    onChange: (CourseModuleDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    SectionCard(
        title = stringResource(R.string.cr_course_module_number, index + 1),
        variant = KnowlyCardVariant.Flat,
    ) {
        RowControls(
            label = module.title.ifBlank {
                stringResource(R.string.cr_course_module_number, index + 1)
            },
            canMoveUp = index > 0,
            canMoveDown = index < total - 1,
            onMoveUp = onMoveUp,
            onMoveDown = onMoveDown,
            onDelete = onDelete,
            deleteEnabled = total > 1,
        )
        Field(
            value = module.title,
            onValueChange = { onChange(module.copy(title = it)) },
            label = stringResource(R.string.cr_title),
        )
        Field(
            value = module.summary,
            onValueChange = { onChange(module.copy(summary = it)) },
            label = stringResource(R.string.cr_summary),
            singleLine = false,
        )
        LinesField(
            values = module.objectives,
            onValuesChange = { onChange(module.copy(objectives = it)) },
            label = stringResource(R.string.cr_objectives),
            supportingText = stringResource(R.string.cr_one_per_line),
        )
        module.lessons.forEachIndexed { lessonIndex, lesson ->
            key(lesson.id) {
            LessonEditor(
                lesson = lesson,
                index = lessonIndex,
                total = module.lessons.size,
                onChange = { updated ->
                    onChange(
                        module.copy(
                            lessons = module.lessons.replaced(lessonIndex, updated),
                        ),
                    )
                },
                onMoveUp = {
                    onChange(
                        module.copy(
                            lessons = module.lessons.moved(
                                lessonIndex, lessonIndex - 1,
                            ),
                        ),
                    )
                },
                onMoveDown = {
                    onChange(
                        module.copy(
                            lessons = module.lessons.moved(
                                lessonIndex, lessonIndex + 1,
                            ),
                        ),
                    )
                },
                onDelete = {
                    onChange(
                        module.copy(
                            lessons = module.lessons
                                .filterIndexed { i, _ -> i != lessonIndex },
                        ),
                    )
                },
            )
            }
        }
        AddButton(
            text = stringResource(R.string.cr_add_lesson),
            onClick = {
                onChange(module.copy(lessons = module.lessons + LessonDraft()))
            },
        )
        if (module.quiz == null) {
            val quizTitle = stringResource(R.string.cr_module_quiz)
            AddButton(
                text = stringResource(R.string.cr_add_module_quiz),
                onClick = {
                    onChange(
                        module.copy(
                            quiz = AssessmentDraft(
                                title = quizTitle,
                                // Fresh id: see final-exam creation.
                                examQuestionsLoaded = true,
                            ),
                        ),
                    )
                },
            )
        } else {
            Text(
                text = stringResource(R.string.cr_module_quiz),
                style = MaterialTheme.typography.titleMedium,
                color = LocalKnowlyPalette.current.foreground,
            )
            AssessmentEditor(
                assessment = module.quiz,
                onChange = { onChange(module.copy(quiz = it)) },
                onRemove = { onChange(module.copy(quiz = null)) },
            )
        }
    }
}

@Composable
private fun LessonEditor(
    lesson: LessonDraft,
    index: Int,
    total: Int,
    onChange: (LessonDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    KnowlyCard(variant = KnowlyCardVariant.Flat) {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
            RowControls(
                label = stringResource(R.string.cr_lesson_number, index + 1) +
                    if (lesson.title.isNotBlank()) " · ${lesson.title}" else "",
                canMoveUp = index > 0,
                canMoveDown = index < total - 1,
                onMoveUp = onMoveUp,
                onMoveDown = onMoveDown,
                onDelete = onDelete,
                deleteEnabled = total > 1,
            )
            Field(
                value = lesson.title,
                onValueChange = { onChange(lesson.copy(title = it)) },
                label = stringResource(R.string.cr_title),
            )
            Field(
                value = lesson.summary,
                onValueChange = { onChange(lesson.copy(summary = it)) },
                label = stringResource(R.string.cr_summary),
                singleLine = false,
            )
            Field(
                value = lesson.estimatedMinutes,
                onValueChange = { onChange(lesson.copy(estimatedMinutes = it)) },
                label = stringResource(R.string.cr_estimated_minutes),
            )
            LinesField(
                values = lesson.objectives,
                onValuesChange = { onChange(lesson.copy(objectives = it)) },
                label = stringResource(R.string.cr_objectives),
                supportingText = stringResource(R.string.cr_one_per_line),
            )
            Text(
                text = stringResource(R.string.cr_blocks_count, lesson.blocks.size),
                style = MaterialTheme.typography.titleMedium,
                color = LocalKnowlyPalette.current.foreground,
            )
            BlockListEditor(
                blocks = lesson.blocks,
                pool = lesson.questions,
                onChange = { onChange(lesson.copy(blocks = it)) },
                examPool = lesson.examQuestions,
            )
            Text(
                text = stringResource(
                    R.string.cr_checkpoints_count,
                    lesson.questions.size + lesson.examQuestions.size,
                ),
                style = MaterialTheme.typography.titleMedium,
                color = LocalKnowlyPalette.current.foreground,
            )
            QuestionPoolEditor(
                questions = lesson.questions,
                onChange = { onChange(lesson.copy(questions = it)) },
                addText = stringResource(R.string.cr_add_checkpoint),
            )
            ExamPoolEditor(
                examQuestions = lesson.examQuestions,
                body = stringResource(R.string.cr_exam_checkpoint_body),
                onChange = {
                    onChange(
                        lesson.copy(
                            examQuestions = it,
                            examQuestionsLoaded = true,
                        ),
                    )
                },
            )
        }
    }
}

@Composable
private fun AssessmentEditor(
    assessment: AssessmentDraft,
    onChange: (AssessmentDraft) -> Unit,
    onRemove: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
        Field(
            value = assessment.title,
            onValueChange = { onChange(assessment.copy(title = it)) },
            label = stringResource(R.string.cr_title),
        )
        AdaptiveFieldRow(
            first = {
                Field(
                    value = assessment.passingScore,
                    onValueChange = { onChange(assessment.copy(passingScore = it)) },
                    label = stringResource(R.string.cr_passing_score),
                )
            },
            second = {
                Field(
                    value = assessment.timeLimitMinutes,
                    onValueChange = {
                        onChange(assessment.copy(timeLimitMinutes = it))
                },
                label = stringResource(R.string.cr_time_limit),
            )
            },
        )
        QuestionPoolEditor(
            questions = assessment.questions,
            onChange = { onChange(assessment.copy(questions = it)) },
            addText = stringResource(R.string.cr_add_question),
        )
        // Always shown, even empty: new exam-grade questions are
        // authored here (20 pool types, same payload editor as
        // every other pool) and sit with the assessment. Adding
        // is gated on the stored pool having been loaded, so a
        // recovered pre-pool draft can never replace questions
        // it never saw; a brand-new assessment is created with
        // the pool marked loaded (fresh id, empty pool).
        ExamPoolEditor(
            examQuestions = assessment.examQuestions,
            body = stringResource(
                if (assessment.examQuestionsLoaded) {
                    R.string.cr_exam_assessment_body
                } else {
                    R.string.cr_exam_assessment_unloaded_note
                },
            ),
            allowAdd = assessment.examQuestionsLoaded,
            onChange = {
                onChange(
                    assessment.copy(
                        examQuestions = it,
                        examQuestionsLoaded = true,
                    ),
                )
            },
        )
        KnowlyButton(
            text = stringResource(R.string.cr_remove_assessment),
            onClick = onRemove,
            variant = KnowlyButtonVariant.Destructive,
            size = KnowlyControlSize.Small,
        )
    }
}

// ------------------------------------------------------- cheat sheet

@Composable
internal fun CheatSheetEditor(
    session: EditorSession,
    initial: CheatSheetDraft,
) {
    var draft by remember(session.draftId) { mutableStateOf(initial) }
    val (busy, saved, saveError) = rememberSaveState()
    val failureTexts = rememberSaveFailureTexts()
    val scope = rememberCoroutineScope()
    LaunchedEffect(draft) {
        session.autosaveDraft {
            draft.toEnvelope(session.draftId, session.nowMs())
        }
    }
    val validation = rememberDebouncedIssues(session.draftId, draft, ::validateCheatSheet)
    val issues = validation.issues
    CreatePage(
        title = stringResource(
            if (draft.isExisting) R.string.cr_edit_cheat_sheet
            else R.string.cr_new_cheat_sheet,
        ),
        description = stringResource(R.string.cr_cheat_editor_description),
        eyebrow = stringResource(R.string.cr_create_eyebrow),
        onBack = session.onBack,
    ) {
        item(key = "meta", contentType = "meta") {
            SectionCard(title = stringResource(R.string.cr_details)) {
                Field(
                    value = draft.title,
                    onValueChange = { draft = draft.copy(title = it) },
                    label = stringResource(R.string.cr_title),
                    errorText = if (draft.title.isBlank()) {
                        stringResource(R.string.cr_issue_title_blank)
                    } else {
                        null
                    },
                )
                Field(
                    value = draft.subject,
                    onValueChange = { draft = draft.copy(subject = it) },
                    label = stringResource(R.string.cr_subject),
                )
                Text(
                    text = stringResource(
                        R.string.cr_cheat_caps,
                        draft.sections.size,
                        pluralStringResource(
                            R.plurals.cr_count_points,
                            draft.sections.sumOf { it.points.size },
                            draft.sections.sumOf { it.points.size },
                        ),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
            }
        }
        items(
            count = draft.sections.size,
            key = { index -> "cheat-section-${draft.sections[index].id}" },
            contentType = { "cheat-section-row" },
        ) { sectionIndex ->
            val section = draft.sections[sectionIndex]
            KnowlyCard(variant = KnowlyCardVariant.Flat) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                    RowControls(
                        label = stringResource(
                            R.string.cr_section_number, sectionIndex + 1,
                        ),
                        canMoveUp = sectionIndex > 0,
                        canMoveDown = sectionIndex < draft.sections.size - 1,
                        onMoveUp = {
                            draft = draft.copy(
                                sections = draft.sections
                                    .moved(sectionIndex, sectionIndex - 1),
                            )
                        },
                        onMoveDown = {
                            draft = draft.copy(
                                sections = draft.sections
                                    .moved(sectionIndex, sectionIndex + 1),
                            )
                        },
                        onDelete = {
                            draft = draft.copy(
                                sections = draft.sections
                                    .filterIndexed { i, _ -> i != sectionIndex },
                            )
                        },
                        deleteEnabled = draft.sections.size > 1,
                    )
                    Field(
                        value = section.title,
                        onValueChange = { title ->
                            draft = draft.copy(
                                sections = draft.sections.replaced(
                                    sectionIndex, section.copy(title = title),
                                ),
                            )
                        },
                        label = stringResource(R.string.cr_section_title),
                    )
                    section.points.forEachIndexed { pointIndex, point ->
                        key(point.id) {
                        Row(
                            horizontalArrangement = Arrangement
                                .spacedBy(KnowlySpacing.Xs),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Field(
                                    value = point.text,
                                    onValueChange = { text ->
                                        val updatedSection = section.copy(
                                            points = section.points.replaced(
                                                pointIndex,
                                                point.copy(text = text),
                                            ),
                                        )
                                        draft = draft.copy(
                                            sections = draft.sections.replaced(
                                                sectionIndex, updatedSection,
                                            ),
                                        )
                                    },
                                    label = stringResource(
                                        R.string.cr_point_number, pointIndex + 1,
                                    ),
                                    singleLine = false,
                                )
                            }
                            KnowlyButton(
                                text = stringResource(R.string.cr_remove),
                                onClick = {
                                    val updatedSection = section.copy(
                                        points = section.points
                                            .filterIndexed { i, _ -> i != pointIndex },
                                    )
                                    draft = draft.copy(
                                        sections = draft.sections.replaced(
                                            sectionIndex, updatedSection,
                                        ),
                                    )
                                },
                                variant = KnowlyButtonVariant.Ghost,
                                size = KnowlyControlSize.Small,
                                enabled = section.points.size > 1,
                            )
                        }
                        }
                    }
                    AddButton(
                        text = stringResource(R.string.cr_add_point),
                        onClick = {
                            val updatedSection = section.copy(
                                points = section.points + CheatPointDraft(
                                    id = newLocalId("point"),
                                ),
                            )
                            draft = draft.copy(
                                sections = draft.sections.replaced(
                                    sectionIndex, updatedSection,
                                ),
                            )
                        },
                    )
                }
            }
        }
        item(key = "add-section", contentType = "add-section") {
            AddButton(
                text = stringResource(R.string.cr_add_section),
                onClick = {
                    draft = draft.copy(
                        sections = draft.sections + CheatSectionDraft(
                            id = newLocalId("section"),
                        ),
                    )
                },
            )
        }
        item(key = "save", contentType = "save") {
            SaveBar(
                issues = issues,
                busy = busy.value,
                saved = saved.value,
                saveError = saveError.value,
                isDemo = session.isDemo,
                onSave = onSave@{
                    // Immediate validation on save: never act on
                    // debounced (stale) issues.
                    if (validation.validateNow(draft).errors().isNotEmpty()) {
                        return@onSave
                    }
                    scope.launch {
                        busy.value = true
                        saveError.value = null
                        saved.value = false
                        val result = runCatching {
                            session.gateway.saveCheatSheet(
                                session.profile, draft, session.nowMs(),
                            )
                        }.getOrElse {
                            SaveResult.Failed(
                                failure = SaveFailure.SAVE_FAILED,
                            )
                        }
                        busy.value = false
                        if (result.isSavedSuccess) {
                            session.draftStore.delete(session.draftId)
                            saved.value = true
                            draft = draft.copy(isExisting = true)
                            session.onSaved()
                        } else {
                            saveError.value = result.errorText(failureTexts)
                        }
                    }
                },
            )
        }
    }
}
