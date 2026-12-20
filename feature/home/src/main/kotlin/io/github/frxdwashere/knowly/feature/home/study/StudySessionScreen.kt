package io.github.frxdwashere.knowly.feature.home.study

import androidx.activity.compose.BackHandler

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMonoTextStyle
import io.github.frxdwashere.knowly.core.designsystem.KnowlyProgressIndicator
import io.github.frxdwashere.knowly.core.designsystem.KnowlyColors
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.PaperSurface
import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionPhase
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.domain.summary
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsGrade
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.feature.home.DemoBanner
import io.github.frxdwashere.knowly.feature.home.R

/**
 * Study / Daily Review session screen (Wave 3 Slice C, Wave 4 H9/H10/H12).
 *
 * State lives in [StudySessionViewModel]: rotation and navigating
 * away/back neither cancel commits nor lose the session, process death
 * restores the compact chunked snapshot, persist failures are retryable
 * and block advancing, and finishSession failure retries from the
 * summary. MC/TF need an explicit Check (no tap-to-submit), focus moves
 * to each new prompt/result, scroll resets per question, and the hint
 * comes before the answer controls.
 *
 * [deckId] is the deck for a single-deck session. For mixed review, pass
 * [questionDeckIds] so each answer commits against its own deck.
 * Bookmark/suspend are available in-session (never in demo); there is no
 * note API in the repository yet, so no note control is shown.
 * Only STUDY and REVIEW are UI modes in 0.1; QUIZ is treated as STUDY.
 */
@Composable
fun StudySessionScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    title: String,
    deckId: String?,
    mode: SessionMode,
    questions: List<Question>,
    initialSrs: Map<QuestionId, SrsCard>,
    seed: Int,
    onBack: () -> Unit,
    onFinished: () -> Unit,
    questionDeckIds: Map<QuestionId, String> = emptyMap(),
    isDemo: Boolean = false,
    initialBookmarks: Set<QuestionId> = emptySet(),
    initialSuspended: Set<QuestionId> = emptySet(),
) {
    val effectiveMode = if (mode == SessionMode.REVIEW) SessionMode.REVIEW else SessionMode.STUDY
    val demo = isDemo || profile == AppProfile.DEMO
    val viewModel: StudySessionViewModel = viewModel(
        key = "study:${profile.name}:${deckId ?: "mixed"}:${effectiveMode.name}:" +
            "$seed:${questionListHash(questions)}",
        factory = viewModelFactory {
            initializer {
                StudySessionViewModel(
                    savedStateHandle = createSavedStateHandle(),
                    repository = repository,
                    profile = profile,
                    deckId = deckId,
                    questionDeckIds = questionDeckIds,
                    mode = effectiveMode,
                    questions = questions,
                    initialSrs = initialSrs,
                    seed = seed,
                    initialBookmarks = initialBookmarks,
                    initialSuspended = initialSuspended,
                )
            }
        },
    )
    LaunchedEffect(viewModel, initialSrs) { viewModel.seedInitialSrs(initialSrs) }
    val snapshot = viewModel.snapshot

    var showLeaveDialog by remember { mutableStateOf(false) }
    fun requestBack() {
        if (viewModel.leaveNeedsConfirmation) {
            showLeaveDialog = true
        } else {
            if (snapshot.session.isComplete) {
                viewModel.clearFinishedSession(initialBookmarks, initialSuspended)
            }
            onBack()
        }
    }
    // System back goes through the same guard as the on-screen Back
    // button; it never silently cancels commits or abandons progress.
    BackHandler { requestBack() }

    val scrollState = rememberScrollState()
    LaunchedEffect(
        snapshot.session.index,
        snapshot.session.phase,
        snapshot.draft.pending != null,
        snapshot.session.isComplete,
    ) {
        scrollState.scrollTo(0)
    }
    LaunchedEffect(snapshot.session.isComplete, questions.isEmpty()) {
        viewModel.finishIfComplete()
    }

    val session = snapshot.session
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = { requestBack() },
                modifier = Modifier.heightIn(min = KnowlyMinTarget),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(text = stringResource(R.string.w3s_back))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() },
            )
        }
        Spacer(Modifier.height(16.dp))

        if (demo) {
            DemoBanner()
            Spacer(Modifier.height(16.dp))
        }

        if (viewModel.persistQueue.hasFailure) {
            KnowlyCard(
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(
                    text = stringResource(R.string.w3s_save_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(12.dp))
                KnowlyPrimaryButton(
                    text = stringResource(R.string.w4s_retry_save),
                    onClick = { viewModel.retryPersist() },
                )
            }
            Spacer(Modifier.height(12.dp))
        } else if (viewModel.persistQueue.hasUnpersisted) {
            Text(
                text = stringResource(R.string.w4s_saving),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Spacer(Modifier.height(12.dp))
        }

        if (viewModel.finishFailed) {
            KnowlyCard(
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(
                    text = stringResource(R.string.w4s_finish_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(12.dp))
                KnowlyPrimaryButton(
                    text = stringResource(R.string.w4s_retry_finish),
                    onClick = { viewModel.finishIfComplete() },
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        if (viewModel.flagFailed) {
            Text(
                text = stringResource(R.string.w4s_flag_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Spacer(Modifier.height(12.dp))
        }

        when {
            questions.isEmpty() -> {
                KnowlyCard {
                    Text(
                        text = stringResource(R.string.w3s_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.w3s_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3s_back),
                        onClick = { requestBack() },
                    )
                }
            }

            session.isComplete -> {
                val summary = session.summary()
                val summaryFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { summaryFocus.requestFocus() } }
                KnowlyCard {
                    Text(
                        text = stringResource(R.string.w3s_complete_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier
                            .focusRequester(summaryFocus)
                            .semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            },
                    )
                    Spacer(Modifier.height(12.dp))
                    SummaryRow(stringResource(R.string.w3s_summary_correct, summary.correct))
                    SummaryRow(
                        stringResource(
                            R.string.w3s_summary_answered,
                            summary.answered,
                            summary.total,
                        ),
                    )
                    SummaryRow(stringResource(R.string.w3s_summary_skipped, summary.skipped))
                    SummaryRow(
                        stringResource(
                            R.string.w3s_summary_accuracy,
                            summary.accuracyPercent.toInt(),
                        ),
                    )
                    SummaryRow(stringResource(R.string.w3s_summary_xp, summary.xpEarned))
                    SummaryRow(
                        stringResource(R.string.w3s_summary_best_combo, summary.bestCombo),
                    )
                    Spacer(Modifier.height(16.dp))
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3s_done),
                        onClick = {
                            viewModel.clearFinishedSession(
                                initialBookmarks,
                                initialSuspended,
                            )
                            onFinished()
                        },
                    )
                }
            }

            else -> {
                val presented = session.currentPresentation()
                val question = session.currentQuestion
                if (presented != null && question != null) {
                    SessionBody(
                        snapshot = snapshot,
                        presented = presented,
                        isReview = effectiveMode == SessionMode.REVIEW,
                        isDemo = demo,
                        nextEnabled = !viewModel.persistQueue.hasFailure,
                        onDraftChange = { draft -> viewModel.onDraftChange(draft) },
                        onSubmit = { submission -> viewModel.submit(submission) },
                        onSkip = { viewModel.skip() },
                        onGrade = { grade -> viewModel.gradeRow(grade) },
                        onNext = { viewModel.next() },
                        onToggleBookmarked = { viewModel.toggleBookmarked(it) },
                        onToggleSuspended = { viewModel.toggleSuspended(it) },
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    if (showLeaveDialog) {
        KnowlyConfirmDialog(
            title = stringResource(R.string.w4s_leave_title),
            body = stringResource(R.string.w4s_leave_body),
            confirmText = stringResource(R.string.w4s_leave_confirm),
            dismissText = stringResource(R.string.w4s_leave_stay),
            onConfirm = {
                showLeaveDialog = false
                onBack()
            },
            onDismiss = { showLeaveDialog = false },
        )
    }
}

@Composable
private fun SummaryRow(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(vertical = 2.dp),
    )
}

@Composable
private fun SessionBody(
    snapshot: StudyUiSnapshot,
    presented: PresentedQuestion,
    isReview: Boolean,
    isDemo: Boolean,
    nextEnabled: Boolean,
    onDraftChange: (StudyDraft) -> Unit,
    onSubmit: (AnswerSubmission) -> Unit,
    onSkip: () -> Unit,
    onGrade: (SrsGrade) -> Unit,
    onNext: () -> Unit,
    onToggleBookmarked: (QuestionId) -> Unit,
    onToggleSuspended: (QuestionId) -> Unit,
) {
    val session = snapshot.session
    val draft = snapshot.draft
    val question = presented.question
    val total = session.questions.size
    val completed = session.answers.size
    val inFeedback = session.phase == SessionPhase.FEEDBACK
    val pending = draft.pending

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.w3s_xp, session.xpEarned),
            style = KnowlyMonoTextStyle,
        )
        Text(
            text = stringResource(R.string.w3s_combo, session.combo),
            style = KnowlyMonoTextStyle,
        )
        Text(
            text = snapshot.streak?.let { stringResource(R.string.w3s_streak, it) }
                ?: stringResource(R.string.w3s_streak_unknown),
            style = KnowlyMonoTextStyle,
        )
    }
    Spacer(Modifier.height(12.dp))
    Text(
        text = stringResource(
            R.string.w3s_question_of,
            (session.index + 1).coerceAtMost(total),
            total,
        ),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    KnowlyProgressIndicator(
        progress = { if (total == 0) 0f else completed.toFloat() / total.toFloat() },
        contentDescription = stringResource(
            R.string.w3s_question_of,
            (session.index + 1).coerceAtMost(total),
            total,
        ),
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = stringResource(
            R.string.w3s_progress_percent,
            if (total == 0) 0 else completed * 100 / total,
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(16.dp))

    // Focus lands on each new prompt (H12); feedback takes focus below.
    val promptFocus = remember { FocusRequester() }
    LaunchedEffect(session.index) {
        if (!inFeedback && pending == null) {
            runCatching { promptFocus.requestFocus() }
        }
    }
    // The question sits on paper: always light, even in dark chrome.
    PaperSurface(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = typeLabel(question.type),
                style = MaterialTheme.typography.labelMedium,
                color = KnowlyColors.PaperSheetForeground,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = question.question,
                style = MaterialTheme.typography.titleLarge,
                color = KnowlyColors.PaperSheetForeground,
                modifier = Modifier
                    .focusRequester(promptFocus)
                    .semantics { heading() },
            )
            question.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.w3s_concept, concept),
                    style = MaterialTheme.typography.bodySmall,
                    color = KnowlyColors.PaperSheetForeground,
                )
            }
        }
    }
    Spacer(Modifier.height(16.dp))

    // In-session bookmark/suspend (H12); off in demo with honest copy (H9).
    if (isDemo) {
        Text(
            text = stringResource(R.string.w4s_demo_flags_off),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
    } else {
        KnowlyOptionRow(
            text = stringResource(
                if (question.id in snapshot.bookmarkedIds) {
                    R.string.w4s_bookmarked
                } else {
                    R.string.w4s_bookmark
                },
            ),
            selected = question.id in snapshot.bookmarkedIds,
            checkbox = true,
            onClick = { onToggleBookmarked(question.id) },
        )
        Spacer(Modifier.height(12.dp))
        KnowlyOptionRow(
            text = stringResource(
                if (question.id in snapshot.suspendedIds) {
                    R.string.w4s_suspended
                } else {
                    R.string.w4s_suspend
                },
            ),
            selected = question.id in snapshot.suspendedIds,
            checkbox = true,
            onClick = { onToggleSuspended(question.id) },
        )
        Spacer(Modifier.height(16.dp))
    }

    // Hint before the answer controls, so traversal is
    // prompt -> hint -> answers (H12), never answers first.
    val hint = question.hint?.takeIf { it.isNotBlank() }
    if (hint != null && !inFeedback && pending == null) {
        if (draft.hintShown) {
            Text(
                text = stringResource(R.string.w3s_hint_label, hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else {
            KnowlySecondaryButton(
                text = stringResource(R.string.w3s_hint),
                onClick = { onDraftChange(draft.copy(hintShown = true)) },
            )
        }
        Spacer(Modifier.height(16.dp))
    }


    QuestionControls(
        presented = presented,
        draft = draft,
        isReview = isReview,
        enabled = !inFeedback && pending == null,
        onDraftChange = onDraftChange,
        onSubmit = onSubmit,
        onGrade = onGrade,
    )

    when {
        pending != null -> {
            // Review: answered, result shown, self-grade commits.
            Spacer(Modifier.height(16.dp))
            FeedbackCard(
                question = question,
                draft = draft,
                correct = grade(question, pending).correct,
                skipped = false,
                xpEarned = null,
                focusOnAppear = true,
            )
            Spacer(Modifier.height(16.dp))
            GradeRow(onGrade = onGrade)
        }

        inFeedback -> {
            val last = session.answers.lastOrNull()
            Spacer(Modifier.height(16.dp))
            FeedbackCard(
                question = question,
                draft = draft,
                correct = last?.correct == true,
                skipped = last?.skipped == true,
                xpEarned = last?.xpEarned,
                focusOnAppear = true,
            )
            Spacer(Modifier.height(16.dp))
            KnowlyPrimaryButton(
                text = stringResource(
                    if (session.index >= total - 1) R.string.w3s_finish else R.string.w3s_next,
                ),
                onClick = onNext,
                // A failed persist blocks advancing until retry succeeds;
                // the answer is kept, never lost (H10).
                enabled = nextEnabled,
            )
        }

        else -> {
            val flashcardRevealed =
                question.type == QuestionType.FLASHCARD && draft.revealed
            if (!flashcardRevealed) {
                Spacer(Modifier.height(12.dp))
                KnowlySecondaryButton(
                    text = stringResource(R.string.w3s_skip),
                    onClick = onSkip,
                )
            }
        }
    }
}

@Composable
private fun GradeRow(onGrade: (SrsGrade) -> Unit) {
    Text(
        text = stringResource(R.string.w3s_review_grade_prompt),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.semantics { heading() },
    )
    Spacer(Modifier.height(8.dp))
    val grades = listOf(
        SrsGrade.AGAIN to R.string.w3s_grade_again,
        SrsGrade.HARD to R.string.w3s_grade_hard,
        SrsGrade.GOOD to R.string.w3s_grade_good,
        SrsGrade.EASY to R.string.w3s_grade_easy,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        grades.chunked(2).forEach { rowGrades ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((grade, labelRes) in rowGrades) {
                    OutlinedButton(
                        onClick = { onGrade(grade) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(text = stringResource(labelRes))
                    }
                }
            }
        }
    }
}

@Composable
private fun typeLabel(type: QuestionType): String = stringResource(
    when (type) {
        QuestionType.MULTIPLE_CHOICE -> R.string.w3s_type_multiple_choice
        QuestionType.MULTIPLE_SELECT -> R.string.w3s_type_multiple_select
        QuestionType.TRUE_FALSE -> R.string.w3s_type_true_false
        QuestionType.FILL_BLANK -> R.string.w3s_type_fill_blank
        QuestionType.SHORT_ANSWER -> R.string.w3s_type_short_answer
        QuestionType.FLASHCARD -> R.string.w3s_type_flashcard
        QuestionType.MATCHING -> R.string.w3s_type_matching
        QuestionType.ORDERING -> R.string.w3s_type_ordering
        QuestionType.WORD_BANK -> R.string.w3s_type_word_bank
    },
)

@Composable
private fun QuestionControls(
    presented: PresentedQuestion,
    draft: StudyDraft,
    isReview: Boolean,
    enabled: Boolean,
    onDraftChange: (StudyDraft) -> Unit,
    onSubmit: (AnswerSubmission) -> Unit,
    onGrade: (SrsGrade) -> Unit,
) {
    val question = presented.question
    when (question.type) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> {
            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.w4s_select_one_check),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                presented.options.forEach { option ->
                    KnowlyOptionRow(
                        text = optionLabel(question, option),
                        selected = draft.selected == option,
                        enabled = enabled,
                        // Selecting never submits (H12): a TalkBack
                        // double-tap must not be irreversible.
                        onClick = { onDraftChange(draft.copy(selected = option)) },
                    )
                }
                if (enabled) {
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3s_check),
                        enabled = draft.selected != null,
                        onClick = {
                            draft.selected?.let {
                                onSubmit(AnswerSubmission.Text(it))
                            }
                        },
                    )
                }
            }
        }

        QuestionType.MULTIPLE_SELECT -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.w3s_select_all),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                presented.options.forEach { option ->
                    KnowlyOptionRow(
                        text = option,
                        selected = option in draft.multiSelected,
                        enabled = enabled,
                        checkbox = true,
                        onClick = {
                            onDraftChange(
                                draft.copy(
                                    multiSelected = toggleMultiSelected(
                                        draft.multiSelected,
                                        option,
                                    ),
                                ),
                            )
                        },
                    )
                }
                if (enabled) {
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3s_check),
                        enabled = draft.multiSelected.isNotEmpty(),
                        onClick = { onSubmit(AnswerSubmission.Selection(draft.multiSelected)) },
                    )
                }
            }
        }

        QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = draft.text,
                    onValueChange = { onDraftChange(draft.copy(text = it)) },
                    label = { Text(stringResource(R.string.w3s_answer_label)) },
                    enabled = enabled,
                    singleLine = question.type == QuestionType.FILL_BLANK,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                )
                if (enabled) {
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3s_check),
                        enabled = draft.text.isNotBlank(),
                        onClick = { onSubmit(AnswerSubmission.Text(draft.text.trim())) },
                    )
                }
            }
        }

        QuestionType.FLASHCARD -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!draft.revealed) {
                    val showAnswerLabel = stringResource(R.string.w3s_show_answer)
                    KnowlyCard(
                        onClick = if (enabled) {
                            { onDraftChange(draft.copy(revealed = true)) }
                        } else {
                            null
                        },
                        contentDescription = showAnswerLabel,
                    ) {
                        Text(
                            text = stringResource(R.string.w3s_tap_to_reveal),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3s_show_answer),
                        enabled = enabled,
                        onClick = { onDraftChange(draft.copy(revealed = true)) },
                    )
                } else {
                    KnowlyCard {
                        Text(
                            text = stringResource(R.string.w3s_flashcard_back),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = question.answer,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                    }
                    if (enabled) {
                        if (isReview) {
                            GradeRow(onGrade = onGrade)
                        } else {
                            KnowlyPrimaryButton(
                                text = stringResource(R.string.w3s_got_it),
                                onClick = {
                                    onSubmit(AnswerSubmission.SelfGrade(remembered = true))
                                },
                            )
                            KnowlySecondaryButton(
                                text = stringResource(R.string.w3s_missed_it),
                                onClick = {
                                    onSubmit(AnswerSubmission.SelfGrade(remembered = false))
                                },
                            )
                        }
                    }
                }
            }
        }

        QuestionType.ORDERING -> {
            val ordering = if (draft.ordering.size == presented.items.size) {
                draft.ordering
            } else {
                presented.items
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.w3s_ordering_instructions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ordering.forEachIndexed { index, item ->
                    val moveUpLabel = stringResource(R.string.w3s_move_up, item)
                    val moveDownLabel = stringResource(R.string.w3s_move_down, item)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                customActions = listOf(
                                    CustomAccessibilityAction(moveUpLabel) {
                                        if (enabled) {
                                            onDraftChange(
                                                draft.copy(
                                                    ordering = moveOrderingItem(
                                                        ordering,
                                                        index,
                                                        -1,
                                                    ),
                                                ),
                                            )
                                        }
                                        true
                                    },
                                    CustomAccessibilityAction(moveDownLabel) {
                                        if (enabled) {
                                            onDraftChange(
                                                draft.copy(
                                                    ordering = moveOrderingItem(
                                                        ordering,
                                                        index,
                                                        1,
                                                    ),
                                                ),
                                            )
                                        }
                                        true
                                    },
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.w3s_position, index + 1, item),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                onDraftChange(
                                    draft.copy(
                                        ordering = moveOrderingItem(ordering, index, -1),
                                    ),
                                )
                            },
                            enabled = enabled && index > 0,
                            modifier = Modifier
                                .heightIn(min = KnowlyMinTarget)
                                .semantics(mergeDescendants = true) { contentDescription = moveUpLabel },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                text = "↑ " + stringResource(R.string.w4s_move_up_short),
                                modifier = Modifier.clearAndSetSemantics { },
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        OutlinedButton(
                            onClick = {
                                onDraftChange(
                                    draft.copy(
                                        ordering = moveOrderingItem(ordering, index, 1),
                                    ),
                                )
                            },
                            enabled = enabled && index < ordering.lastIndex,
                            modifier = Modifier
                                .heightIn(min = KnowlyMinTarget)
                                .semantics(mergeDescendants = true) { contentDescription = moveDownLabel },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                text = "↓ " + stringResource(R.string.w4s_move_down_short),
                                modifier = Modifier.clearAndSetSemantics { },
                            )
                        }
                    }
                }
                if (enabled) {
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3s_check),
                        enabled = ordering.isNotEmpty(),
                        onClick = { onSubmit(AnswerSubmission.Sequence(ordering)) },
                    )
                }
            }
        }

        QuestionType.MATCHING -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.w3s_matching_instructions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                draft.matchSelectedLeft?.let { left ->
                    Text(
                        text = stringResource(R.string.w3s_matching_selected, left),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                }
                KnowlySectionHeader(stringResource(R.string.w3s_matching_lefts))
                Column(
                    modifier = Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                presented.matchingLefts.forEach { left ->
                    KnowlyOptionRow(
                        text = left,
                        selected = draft.matchSelectedLeft == left ||
                            draft.matchPairs.any { it.left == left },
                        enabled = enabled,
                        // Chosen vs already-paired are distinct states (M15).
                        stateDescription = when {
                            draft.matchSelectedLeft == left ->
                                stringResource(R.string.w4s_matching_chosen)
                            draft.matchPairs.any { it.left == left } ->
                                stringResource(R.string.w4s_matching_paired)
                            else -> null
                        },
                        onClick = { onDraftChange(matchingSelectLeft(draft, left)) },
                    )
                }
                }
                KnowlySectionHeader(stringResource(R.string.w3s_matching_rights))
                Column(
                    modifier = Modifier.selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                presented.matchingRights.forEach { right ->
                    KnowlyOptionRow(
                        text = right,
                        selected = draft.matchPairs.any { it.right == right },
                        enabled = enabled && draft.matchSelectedLeft != null,
                        onClick = { onDraftChange(matchingPairWithRight(draft, right)) },
                    )
                }
                }
                KnowlySectionHeader(stringResource(R.string.w3s_matching_pairs))
                if (draft.matchPairs.isEmpty()) {
                    Text(
                        text = stringResource(R.string.w3s_matching_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    draft.matchPairs.forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.w3s_matching_pair,
                                    pair.left,
                                    pair.right,
                                ),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f),
                            )
                            if (enabled) {
                                val clearLabel = stringResource(
                                    R.string.w3s_matching_clear_pair,
                                    pair.left,
                                )
                                OutlinedButton(
                                    onClick = {
                                        onDraftChange(matchingClearPair(draft, pair.left))
                                    },
                                    modifier = Modifier
                                        .heightIn(min = KnowlyMinTarget)
                                        .semantics(mergeDescendants = true) { contentDescription = clearLabel },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text(
                                        text = "✕",
                                        modifier = Modifier.clearAndSetSemantics { },
                                    )
                                }
                            }
                        }
                    }
                    if (enabled) {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w3s_matching_clear_all),
                            onClick = { onDraftChange(matchingClearAll(draft)) },
                        )
                    }
                }
                if (enabled) {
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3s_check),
                        enabled = question.pairs.isNotEmpty() &&
                            draft.matchPairs.size == question.pairs.size,
                        onClick = { onSubmit(AnswerSubmission.Pairs(draft.matchPairs)) },
                    )
                }
            }
        }

        QuestionType.WORD_BANK -> {
            val filled = if (draft.wordFilled.size == question.blanks.size) {
                draft.wordFilled
            } else {
                List(question.blanks.size) { null }
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.w3s_wordbank_instructions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KnowlySectionHeader(stringResource(R.string.w3s_wordbank_blanks))
                filled.forEachIndexed { index, word ->
                    val label = if (word == null) {
                        stringResource(R.string.w3s_wordbank_empty_blank, index + 1)
                    } else {
                        stringResource(R.string.w3s_wordbank_blank, index + 1, word)
                    }
                    val removeLabel = word?.let {
                        stringResource(R.string.w3s_wordbank_remove, it, index + 1)
                    }
                    OutlinedButton(
                        onClick = {
                            onDraftChange(
                                draft.copy(wordFilled = wordBankRemoveAt(filled, index)),
                            )
                        },
                        enabled = enabled && word != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = KnowlyMinTarget)
                            .semantics(mergeDescendants = true) {
                                contentDescription = removeLabel ?: label
                            },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(text = label)
                    }
                }
                KnowlySectionHeader(stringResource(R.string.w3s_wordbank_pool))
                wordBankAvailable(presented.wordBankPool, filled).forEach { word ->
                    val addLabel = stringResource(R.string.w3s_wordbank_add, word)
                    KnowlySecondaryButton(
                        text = word,
                        enabled = enabled && filled.any { it == null },
                        modifier = Modifier.semantics(mergeDescendants = true) {
                            contentDescription = addLabel
                        },
                        onClick = {
                            onDraftChange(
                                draft.copy(wordFilled = wordBankFillNext(filled, word)),
                            )
                        },
                    )
                }
                if (enabled) {
                    KnowlyPrimaryButton(
                        text = stringResource(R.string.w3s_check),
                        enabled = filled.isNotEmpty() && filled.all { it != null },
                        onClick = {
                            onSubmit(
                                AnswerSubmission.Sequence(filled.filterNotNull()),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedbackCard(
    question: Question,
    draft: StudyDraft,
    correct: Boolean,
    skipped: Boolean,
    xpEarned: Int?,
    focusOnAppear: Boolean = false,
) {
    // No merged live-region node swallowing the heading (H12): the result
    // heading itself is the polite live region and takes focus; the
    // explanation stays separately traversable.
    val resultFocus = remember { FocusRequester() }
    LaunchedEffect(focusOnAppear) {
        if (focusOnAppear) runCatching { resultFocus.requestFocus() }
    }
    Column {
        KnowlyCard {
            // Word + glyph carry the result; colour is never the only signal.
            Text(
                text = when {
                    skipped -> "↷ " + stringResource(R.string.w3s_skipped_feedback)
                    correct -> "✓ " + stringResource(R.string.w3s_correct)
                    else -> "✕ " + stringResource(R.string.w3s_incorrect)
                },
                style = MaterialTheme.typography.titleMedium,
                // Correct is success green, never grape (secondary/accent
                // is a brand voice, not a verdict); incorrect is
                // destructive, skipped stays muted.
                color = when {
                    correct && !skipped -> LocalKnowlyPalette.current.success
                    skipped -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.error
                },
                modifier = Modifier
                    .focusRequester(resultFocus)
                    .semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
            )
            if (xpEarned != null && xpEarned > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.w3s_xp_earned, xpEarned),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            yourAnswerText(question, draft)?.let { yours ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.w3s_your_answer, yours),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(
                    R.string.w3s_correct_answer,
                    correctAnswerText(question),
                ),
                style = MaterialTheme.typography.bodyLarge,
            )

            val explanation = question.explanation?.takeIf { it.isNotBlank() }
            val whyCorrect = question.tutor?.whyCorrect
                ?.takeIf { it.isNotBlank() && it != explanation }
            val incorrectExplanation = question.incorrectExplanation
                ?.takeIf { it.isNotBlank() && it != explanation }
            if (explanation != null) {
                ExplanationBlock(R.string.w3s_explanation, explanation)
            }
            if (correct && whyCorrect != null) {
                ExplanationBlock(R.string.w3s_why_correct, whyCorrect)
            }
            if (!correct && !skipped && incorrectExplanation != null) {
                ExplanationBlock(R.string.w3s_explanation, incorrectExplanation)
            }
            val chosen = chosenOptions(draft)
            question.tutor?.whyWrong
                ?.filter { it.option in chosen && it.why.isNotBlank() }
                ?.forEach { whyWrong ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.w3s_why_wrong, whyWrong.option),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = whyWrong.why,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
        }
    }
}

@Composable
private fun ExplanationBlock(labelRes: Int, body: String) {
    Spacer(Modifier.height(8.dp))
    Text(
        text = stringResource(labelRes),
        style = MaterialTheme.typography.titleSmall,
    )
    Text(
        text = body,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun chosenOptions(draft: StudyDraft): List<String> =
    listOfNotNull(draft.selected) + draft.multiSelected

@Composable
private fun optionLabel(question: Question, option: String): String =
    if (question.type == QuestionType.TRUE_FALSE) {
        when (option.lowercase()) {
            "true" -> stringResource(R.string.w3s_true)
            "false" -> stringResource(R.string.w3s_false)
            else -> option
        }
    } else {
        option
    }

/** Human-readable correct answer from structured fields (never re-parsed). */
@Composable
private fun correctAnswerText(question: Question): String = when (question.type) {
    QuestionType.TRUE_FALSE -> optionLabel(question, question.answer)
    QuestionType.MULTIPLE_SELECT ->
        question.correctOptions.joinToString(", ").ifBlank { question.answer }
    QuestionType.ORDERING ->
        question.items.joinToString(" → ").ifBlank { question.answer }
    QuestionType.MATCHING ->
        question.pairs.joinToString("\n") { "${it.left} → ${it.right}" }
            .ifBlank { question.answer }
    QuestionType.WORD_BANK ->
        question.blanks.joinToString(", ").ifBlank { question.answer }
    else -> question.answer
}

@Composable
private fun yourAnswerText(question: Question, draft: StudyDraft): String? =
    when (question.type) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE ->
            draft.selected?.let { optionLabel(question, it) }
        QuestionType.MULTIPLE_SELECT ->
            draft.multiSelected.joinToString(", ").ifBlank { null }
        QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER ->
            draft.text.trim().ifBlank { null }
        QuestionType.ORDERING ->
            draft.ordering.joinToString(" → ").ifBlank { null }
        QuestionType.MATCHING ->
            draft.matchPairs.joinToString("\n") { "${it.left} → ${it.right}" }
                .ifBlank { null }
        QuestionType.WORD_BANK ->
            draft.wordFilled.filterNotNull().joinToString(", ").ifBlank { null }
        QuestionType.FLASHCARD -> null
    }
