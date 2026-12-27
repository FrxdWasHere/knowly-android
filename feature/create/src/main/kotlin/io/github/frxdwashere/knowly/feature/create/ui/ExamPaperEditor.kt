package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.model.EXAM_COLORS
import io.github.frxdwashere.knowly.core.model.EXAM_THEME_IDS
import io.github.frxdwashere.knowly.feature.create.EXAM_ALL_TYPE_WIRES
import io.github.frxdwashere.knowly.feature.create.ExamPaperDraft
import io.github.frxdwashere.knowly.feature.create.ExamQuestionDraft
import io.github.frxdwashere.knowly.feature.create.ExamSectionDraft
import io.github.frxdwashere.knowly.feature.create.R
import io.github.frxdwashere.knowly.feature.create.SaveFailure
import io.github.frxdwashere.knowly.feature.create.SaveResult
import io.github.frxdwashere.knowly.feature.create.errors
import io.github.frxdwashere.knowly.feature.create.examNumberText
import io.github.frxdwashere.knowly.feature.create.isSavedSuccess
import io.github.frxdwashere.knowly.feature.create.moveExamQuestion
import io.github.frxdwashere.knowly.feature.create.newLocalId
import io.github.frxdwashere.knowly.feature.create.nextExamSectionLabel
import io.github.frxdwashere.knowly.feature.create.parsedExamNumber
import io.github.frxdwashere.knowly.feature.create.seededExamPayload
import io.github.frxdwashere.knowly.feature.create.toEnvelope
import io.github.frxdwashere.knowly.feature.create.totalMarks
import io.github.frxdwashere.knowly.feature.create.validateExamPaper
import kotlinx.coroutines.launch

/**
 * Proper Exam paper editor: paper meta (instructions, passing
 * score, time limit, theme, colour, tags, favourite/archived),
 * sections (title, instructions, shared stimulus, reorder) and
 * every question of all 29 types with marks and type-specific
 * payloads. Same session pattern as the other editors: debounced
 * autosave for recovery, debounced live validation
 * ([rememberDebouncedIssues]) flushed immediately on save, and
 * success only when the gateway confirms the upsert.
 */
@Composable
internal fun ExamPaperEditor(
    session: EditorSession,
    initial: ExamPaperDraft,
) {
    // Explicit state holder so remembered row callbacks can act
    // on the latest draft without capturing a snapshot (see
    // StableDrafts); `draft` remains the delegated view.
    val draftState = remember(session.draftId) { mutableStateOf(initial) }
    var draft by draftState
    val (busy, saved, saveError) = rememberSaveState()
    val failureTexts = rememberSaveFailureTexts()
    val scope = rememberCoroutineScope()
    LaunchedEffect(draft) {
        session.autosaveDraft {
            draft.toEnvelope(session.draftId, session.nowMs())
        }
    }
    val validation = rememberDebouncedIssues(
        session.draftId, draft, ::validateExamPaper,
    )
    val issues = validation.issues

    fun updateSection(
        index: Int,
        transform: (ExamSectionDraft) -> ExamSectionDraft,
    ) {
        draft = draft.copy(
            sections = draft.sections.replaced(
                index, transform(draft.sections[index]),
            ),
        )
    }

    CreatePage(
        title = stringResource(
            if (draft.isExisting) R.string.cr_edit_exam
            else R.string.cr_new_exam,
        ),
        description = stringResource(R.string.cr_exam_editor_description),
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
                    onValueChange = {
                        draft = draft.copy(description = it)
                    },
                    label = stringResource(R.string.cr_description),
                    singleLine = false,
                )
                Field(
                    value = draft.instructions,
                    onValueChange = {
                        draft = draft.copy(instructions = it)
                    },
                    label = stringResource(R.string.cr_exam_instructions),
                    singleLine = false,
                    minLines = 2,
                )
                Field(
                    value = draft.passingScore,
                    onValueChange = {
                        draft = draft.copy(passingScore = it)
                    },
                    label = stringResource(R.string.cr_exam_passing_score),
                )
                Field(
                    value = draft.timeLimitMinutes,
                    onValueChange = {
                        draft = draft.copy(timeLimitMinutes = it)
                    },
                    label = stringResource(R.string.cr_exam_time_limit),
                    supportingText = stringResource(
                        R.string.cr_exam_time_limit_supporting,
                    ),
                )
                ChipRow(
                    options = EXAM_THEME_IDS.map { it to it },
                    selected = draft.theme.ifBlank { "classic" },
                    onSelect = { draft = draft.copy(theme = it) },
                    label = stringResource(R.string.cr_exam_theme),
                )
                ChipRow(
                    options = EXAM_COLORS.map { it to it },
                    selected = draft.color.ifBlank { EXAM_COLORS.first() },
                    onSelect = { draft = draft.copy(color = it) },
                    label = stringResource(R.string.cr_exam_color),
                )
                TagsField(
                    values = draft.tags,
                    onValuesChange = { draft = draft.copy(tags = it) },
                    label = stringResource(R.string.cr_tags),
                )
                SwitchRow(
                    label = stringResource(R.string.cr_exam_favorite),
                    checked = draft.favorite,
                    onCheckedChange = {
                        draft = draft.copy(favorite = it)
                    },
                )
                SwitchRow(
                    label = stringResource(R.string.cr_exam_archived),
                    checked = draft.archived,
                    onCheckedChange = {
                        draft = draft.copy(archived = it)
                    },
                )
                if (draft.sourceKind.isNotBlank()) {
                    Text(
                        text = stringResource(
                            R.string.cr_exam_source,
                            draft.sourceTitle.ifBlank { draft.sourceKind },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.cr_exam_total_marks,
                        pluralStringResource(
                            R.plurals.cr_count_marks,
                            if (draft.totalMarks == 1.0) 1 else 2,
                            examNumberText(draft.totalMarks),
                        ),
                        pluralStringResource(
                            R.plurals.cr_count_questions,
                            draft.sections.sumOf { it.questions.size },
                            draft.sections.sumOf { it.questions.size },
                        ),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
                if (draft.isExisting) {
                    StatusMessage(
                        title = stringResource(
                            R.string.cr_exam_attempts_note_title,
                        ),
                        body = stringResource(
                            R.string.cr_exam_attempts_note_body,
                        ),
                        status = KnowlyStatus.Warning,
                    )
                }
            }
        }
        draft.sections.forEachIndexed { sectionIndex, section ->
            item(key = "exam-section-${section.id}", contentType = "exam-section") {
                KnowlyCard(
        variant = KnowlyCardVariant.Flat,
        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
    ) {
                    Column(
                        verticalArrangement = Arrangement
                            .spacedBy(KnowlySpacing.Md),
                    ) {
                        RowControls(
                            label = stringResource(
                                R.string.cr_section_number,
                                sectionIndex + 1,
                            ),
                            canMoveUp = sectionIndex > 0,
                            canMoveDown =
                                sectionIndex < draft.sections.size - 1,
                            onMoveUp = {
                                draft = draft.copy(
                                    sections = draft.sections.moved(
                                        sectionIndex, sectionIndex - 1,
                                    ),
                                )
                            },
                            onMoveDown = {
                                draft = draft.copy(
                                    sections = draft.sections.moved(
                                        sectionIndex, sectionIndex + 1,
                                    ),
                                )
                            },
                            onDelete = {
                                draft = draft.copy(
                                    sections = draft.sections
                                        .filterIndexed { i, _ ->
                                            i != sectionIndex
                                        },
                                )
                            },
                            deleteEnabled = draft.sections.size > 1,
                        )
                        Field(
                            value = section.title,
                            onValueChange = { title ->
                                updateSection(sectionIndex) {
                                    it.copy(title = title)
                                }
                            },
                            label = stringResource(
                                R.string.cr_section_title,
                            ),
                        )
                        Field(
                            value = section.instructions,
                            onValueChange = { instructions ->
                                updateSection(sectionIndex) {
                                    it.copy(instructions = instructions)
                                }
                            },
                            label = stringResource(
                                R.string.cr_exam_section_instructions,
                            ),
                            singleLine = false,
                        )
                        Field(
                            value = section.stimulus,
                            onValueChange = { stimulus ->
                                updateSection(sectionIndex) {
                                    it.copy(stimulus = stimulus)
                                }
                            },
                            label = stringResource(
                                R.string.cr_exam_section_stimulus,
                            ),
                            singleLine = false,
                        )
                        Text(
                            text = run {
                                val sectionMarks =
                                    section.questions.sumOf { question ->
                                        question.points
                                            .parsedExamNumber()
                                            ?.takeIf { it > 0 } ?: 0.0
                                    }
                                stringResource(
                                    R.string.cr_exam_section_marks,
                                    pluralStringResource(
                                        R.plurals.cr_count_marks,
                                        if (sectionMarks == 1.0) 1 else 2,
                                        examNumberText(sectionMarks),
                                    ),
                                    pluralStringResource(
                                        R.plurals.cr_count_questions,
                                        section.questions.size,
                                        section.questions.size,
                                    ),
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalKnowlyPalette.current
                                .mutedForeground,
                        )
                    }
                }
            }
            // Each question is its own lazy item with a stable key,
            // so a long paper only composes questions on screen.
            items(
                count = section.questions.size,
                key = { questionIndex ->
                    "exam-question-${section.id}-" +
                        section.questions[questionIndex].id
                },
                contentType = { "exam-question-row" },
            ) { questionIndex ->
                val question = section.questions[questionIndex]
                // Every other section is a move target, labelled by
                // position and title so duplicate titles stay
                // distinguishable. Empty on a single-section paper,
                // which shows the add-a-section hint instead.
                val moveTargets = mutableListOf<Pair<Int, String>>()
                for (targetIndex in draft.sections.indices) {
                    if (targetIndex == sectionIndex) continue
                    val number = stringResource(
                        R.string.cr_section_number, targetIndex + 1,
                    )
                    val targetTitle = draft.sections[targetIndex]
                        .title.trim()
                    moveTargets += targetIndex to
                        if (targetTitle.isBlank()) {
                            number
                        } else {
                            "$number · $targetTitle"
                        }
                }
                // Stable row parameters + callbacks (StableDrafts):
                // typing in one question must not recompose every
                // visible question row on the paper. The move
                // targets are rebuilt here per keystroke but wrap
                // in StableList, whose equality is the list's, so
                // an unchanged target set still lets the row skip.
                val callbacks = rememberExamPaperRowCallbacks(
                    draftState = draftState,
                    sectionIndex = sectionIndex,
                    questionIndex = questionIndex,
                )
                val typeWires = remember {
                    StableList(EXAM_ALL_TYPE_WIRES)
                }
                ExamQuestionEditor(
                    stableDraft = StableExamQuestionDraft(question),
                    index = questionIndex,
                    total = section.questions.size,
                    onChange = callbacks.onChange,
                    onMoveUp = callbacks.onMoveUp,
                    onMoveDown = callbacks.onMoveDown,
                    onDelete = callbacks.onDelete,
                    typeWires = typeWires,
                    onDuplicate = callbacks.onDuplicate,
                    sectionMoveTargets = StableList(moveTargets),
                    onMoveToSection = callbacks.onMoveToSection,
                )
            }
            item(key = "add-question-${section.id}", contentType = "add-question") {
                AddButton(
                    text = stringResource(R.string.cr_add_exam_question),
                    onClick = {
                        updateSection(sectionIndex) { current ->
                            current.copy(
                                questions = current.questions +
                                    ExamQuestionDraft(
                                        type = "multiple-choice",
                                        payloadLoaded = true,
                                    ).seededExamPayload(
                                        "multiple-choice",
                                    ),
                            )
                        }
                    },
                )
            }
        }
        item(key = "add-section", contentType = "add-section") {
            val nextSectionTitle = stringResource(
                R.string.cr_section_letter_title,
                nextExamSectionLabel(
                    draft.sections.map { it.title },
                ),
            )
            AddButton(
                text = stringResource(R.string.cr_add_section),
                onClick = {
                    draft = draft.copy(
                        sections = draft.sections + ExamSectionDraft(
                            title = nextSectionTitle,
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
                    if (validation.validateNow(draft).errors()
                        .isNotEmpty()
                    ) {
                        return@onSave
                    }
                    scope.launch {
                        busy.value = true
                        saveError.value = null
                        saved.value = false
                        val result = runCatching {
                            session.gateway.saveExam(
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

/** Stable callbacks for one exam-paper question row. */
private class ExamPaperRowCallbacks(
    val onChange: (ExamQuestionDraft) -> Unit,
    val onMoveUp: () -> Unit,
    val onMoveDown: () -> Unit,
    val onDelete: () -> Unit,
    val onDuplicate: () -> Unit,
    val onMoveToSection: (Int) -> Unit,
)

/**
 * Row callbacks minted once per (section, question) position,
 * acting on the latest draft through [draftState] — the
 * exam-paper twin of `rememberPoolRowCallbacks` (StableDrafts).
 * Every action is the same transform the captured-snapshot
 * lambdas performed; a stale position (row deleted without an
 * intervening recomposition) no-ops instead of resurrecting the
 * captured paper. Move-to-section relocates the draft as-is
 * (id, marks, payload, rawJson); autosave and debounced
 * validation pick the new draft up as usual.
 */
@Composable
private fun rememberExamPaperRowCallbacks(
    draftState: MutableState<ExamPaperDraft>,
    sectionIndex: Int,
    questionIndex: Int,
): ExamPaperRowCallbacks = remember(sectionIndex, questionIndex) {
    fun updateQuestions(
        transform: (List<ExamQuestionDraft>) -> List<ExamQuestionDraft>,
    ) {
        val current = draftState.value
        val section = current.sections.getOrNull(sectionIndex) ?: return
        if (questionIndex !in section.questions.indices) return
        draftState.value = current.copy(
            sections = current.sections.replaced(
                sectionIndex,
                section.copy(questions = transform(section.questions)),
            ),
        )
    }
    ExamPaperRowCallbacks(
        onChange = { updated ->
            updateQuestions { it.replaced(questionIndex, updated) }
        },
        onMoveUp = {
            updateQuestions { it.moved(questionIndex, questionIndex - 1) }
        },
        onMoveDown = {
            updateQuestions { it.moved(questionIndex, questionIndex + 1) }
        },
        onDelete = {
            updateQuestions {
                it.filterIndexed { i, _ -> i != questionIndex }
            }
        },
        onDuplicate = {
            updateQuestions { questions ->
                val copy = questions[questionIndex].copy(
                    id = newLocalId("eq"),
                    rawJson = "",
                )
                questions.toMutableList()
                    .also { it.add(questionIndex + 1, copy) }
            }
        },
        onMoveToSection = { targetIndex ->
            draftState.value = draftState.value.moveExamQuestion(
                fromSectionIndex = sectionIndex,
                questionIndex = questionIndex,
                toSectionIndex = targetIndex,
            )
        },
    )
}
