package io.github.frxdwashere.knowly.feature.home.study

import androidx.activity.compose.BackHandler

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.frxdwashere.knowly.core.designsystem.KnowlyBanner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyButtonVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyConfirmDialog
import io.github.frxdwashere.knowly.core.designsystem.KnowlyControlSize
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEyebrow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIcons
import io.github.frxdwashere.knowly.core.designsystem.KnowlyIconTile
import io.github.frxdwashere.knowly.core.designsystem.KnowlyKpi
import io.github.frxdwashere.knowly.core.designsystem.KnowlyLoadingSpinner
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.knowlyOptionKeyLabel
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlyProgressIndicator
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.designsystem.KnowlyStatus
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextField
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTextStyles
import io.github.frxdwashere.knowly.core.designsystem.LocalKnowlyPalette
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
 * note API in the repository yet, so no note control is shown (saved
 * notes are displayed read-only on deck detail). Bound Edition reskin:
 * page header with eyebrow/rule, paper prompt, success/destructive
 * revealed option rows, icon feedback — no glyph icons anywhere.
 * Only STUDY and REVIEW are UI modes in 0.1; QUIZ is treated as STUDY.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    // Hash the question list once per list instance, not on every
    // recomposition (this screen recomposes on every keystroke).
    val questionHashCache = remember { QuestionListHashCache() }
    val viewModel: StudySessionViewModel = viewModel(
        key = "study:${profile.name}:${deckId ?: "mixed"}:${effectiveMode.name}:" +
            "$seed:${questionHashCache.hashFor(questions)}",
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
    // Draft saves are coalesced in the ViewModel; flush on ON_PAUSE,
    // which precedes saved-state capture on every API level, so the
    // draft restored after background process death is the latest one.
    // Committed/pending answers never wait for this: they save
    // synchronously in the ViewModel.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(viewModel, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                viewModel.flushPendingSnapshotSave()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.flushPendingSnapshotSave()
        }
    }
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
    val palette = LocalKnowlyPalette.current
    val presented = if (questions.isNotEmpty() && !session.isComplete) {
        session.currentPresentation()
    } else {
        null
    }
    // Calm study surface (Fred 2026-12-23 redesign): a quiet pinned
    // header (back + title + progress), one question in the scroll
    // area, and the primary action pinned in a bottom bar with safe
    // insets — Check/Next never scroll away or crowd the options.
    Column(
        modifier = Modifier.fillMaxSize().background(palette.background),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 840.dp).fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = KnowlySpacing.Sm,
                        end = KnowlySpacing.GutterCompact,
                        top = KnowlySpacing.Sm,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KnowlyButton(
                    text = stringResource(R.string.w3s_back),
                    onClick = { requestBack() },
                    variant = KnowlyButtonVariant.Ghost,
                    size = KnowlyControlSize.Small,
                    leadingIcon = KnowlyIcons.ChevronLeft,
                )
                Spacer(Modifier.width(KnowlySpacing.Xs))
                Column(modifier = Modifier.weight(1f)) {
                    KnowlyEyebrow(
                        text = stringResource(
                            if (effectiveMode == SessionMode.REVIEW) {
                                R.string.w5_review_session_eyebrow
                            } else {
                                R.string.w5_study_eyebrow
                            },
                        ),
                    )
                    Text(
                        text = title,
                        style = KnowlyTextStyles.CardTitle,
                        color = palette.foreground,
                        modifier = Modifier.semantics { heading() },
                    )
                }
            }
            Column(
                modifier = Modifier.padding(
                    horizontal = KnowlySpacing.GutterCompact,
                ),
            ) {
                if (demo) {
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    DemoBanner()
                }
            if (viewModel.persistQueue.hasFailure) {
                KnowlyBanner(
                    title = stringResource(R.string.w3s_save_failed),
                    status = KnowlyStatus.Destructive,
                    icon = KnowlyIcons.CircleX,
                    actionText = stringResource(R.string.w4s_retry_save),
                    onAction = { viewModel.retryPersist() },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
            } else if (viewModel.persistQueue.hasUnpersisted) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                    },
                ) {
                    KnowlyLoadingSpinner()
                    Spacer(Modifier.width(KnowlySpacing.Sm))
                    Text(
                        text = stringResource(R.string.w4s_saving),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.mutedForeground,
                    )
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
            }

            if (viewModel.amendFailed) {
                KnowlyBanner(
                    title = stringResource(R.string.w6_amend_failed),
                    status = KnowlyStatus.Destructive,
                    icon = KnowlyIcons.CircleX,
                    actionText = stringResource(R.string.w4s_retry_save),
                    onAction = { viewModel.retryPersist() },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
            }

            if (viewModel.finishFailed) {
                KnowlyBanner(
                    title = stringResource(R.string.w4s_finish_failed),
                    status = KnowlyStatus.Destructive,
                    icon = KnowlyIcons.CircleX,
                    actionText = stringResource(R.string.w4s_retry_finish),
                    onAction = { viewModel.finishIfComplete() },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
            }

            if (viewModel.flagFailed) {
                KnowlyBanner(
                    title = stringResource(R.string.w4s_flag_failed),
                    status = KnowlyStatus.Warning,
                    icon = KnowlyIcons.TriangleAlert,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Spacer(Modifier.height(KnowlySpacing.Sm))
            }

            }
            if (presented != null) {
                SessionProgress(snapshot = snapshot)
            }
        }
        Column(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scrollState)
                .padding(
                    start = KnowlySpacing.GutterCompact,
                    end = KnowlySpacing.GutterCompact,
                    top = KnowlySpacing.Lg,
                    bottom = KnowlySpacing.Xxxl,
                ),
        ) {
            when {
                questions.isEmpty() -> {
                    Spacer(Modifier.height(KnowlySpacing.Xxl))
                    KnowlyEmptyState(
                        title = stringResource(R.string.w3s_empty_title),
                        body = stringResource(R.string.w3s_empty_body),
                        icon = KnowlyIcons.BookOpen,
                        actionText = stringResource(R.string.w3s_back),
                        onAction = { requestBack() },
                    )
                }

                session.isComplete -> {
                    val summary = session.summary()
                    val summaryFocus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { summaryFocus.requestFocus() } }
                    KnowlyCard(contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            KnowlyIconTile(
                                icon = KnowlyIcons.Trophy,
                                size = 48.dp,
                            )
                            Spacer(Modifier.width(KnowlySpacing.Md))
                            Text(
                                text = stringResource(R.string.w3s_complete_title),
                                style = KnowlyTextStyles.SectionTitle,
                                color = palette.foreground,
                                modifier = Modifier
                                    .focusRequester(summaryFocus)
                                    .semantics {
                                        heading()
                                        liveRegion = LiveRegionMode.Polite
                                    },
                            )
                        }
                        Spacer(Modifier.height(KnowlySpacing.Lg))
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
                                value = summary.correct.toString(),
                                label = stringResource(R.string.w5_correct_state),
                                valueColor = palette.success,
                                icon = KnowlyIcons.CircleCheck,
                            )
                            KnowlyKpi(
                                value = "${summary.accuracyPercent.toInt()}%",
                                label = stringResource(R.string.w5_accuracy_label),
                                icon = KnowlyIcons.Target,
                            )
                            KnowlyKpi(
                                value = summary.xpEarned.toString(),
                                label = stringResource(R.string.w5_xp_label),
                                icon = KnowlyIcons.Zap,
                            )
                            KnowlyKpi(
                                value = summary.bestCombo.toString(),
                                label = stringResource(R.string.w5_best_combo_label),
                                icon = KnowlyIcons.Flame,
                            )
                        }
                        Spacer(Modifier.height(KnowlySpacing.Lg))
                        SummaryRow(
                            stringResource(R.string.w3s_summary_correct, summary.correct),
                        )
                        SummaryRow(
                            stringResource(
                                R.string.w3s_summary_answered,
                                summary.answered,
                                summary.total,
                            ),
                        )
                        SummaryRow(
                            stringResource(R.string.w3s_summary_skipped, summary.skipped),
                        )
                        SummaryRow(
                            stringResource(
                                R.string.w3s_summary_accuracy,
                                summary.accuracyPercent.toInt(),
                            ),
                        )
                        SummaryRow(
                            stringResource(R.string.w3s_summary_xp, summary.xpEarned),
                        )
                        SummaryRow(
                            stringResource(
                                R.string.w3s_summary_best_combo,
                                summary.bestCombo,
                            ),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Lg))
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
                    if (presented != null) {
                        SessionBody(
                            snapshot = snapshot,
                            presented = presented,
                            isReview = effectiveMode == SessionMode.REVIEW,
                            isDemo = demo,
                            onDraftChange = { draft -> viewModel.onDraftChange(draft) },
                            onSubmit = { submission -> viewModel.submit(submission) },
                            onGrade = { grade -> viewModel.gradeRow(grade) },
                            onAmend = { viewModel.amendLast() },
                            onToggleBookmarked = { viewModel.toggleBookmarked(it) },
                            onToggleSuspended = { viewModel.toggleSuspended(it) },
                        )
                    }
                }
            }
        }
        if (presented != null) {
            SessionActionBar(
                snapshot = snapshot,
                presented = presented,
                isReview = effectiveMode == SessionMode.REVIEW,
                nextEnabled = !viewModel.persistQueue.hasFailure,
                onDraftChange = { draft -> viewModel.onDraftChange(draft) },
                onSubmit = { submission -> viewModel.submit(submission) },
                onSkip = { viewModel.skip() },
                onNext = { viewModel.next() },
            )
        }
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
            closeContentDescription = stringResource(R.string.w5_close),
        )
    }
}

@Composable
private fun SummaryRow(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(vertical = KnowlySpacing.Xxs),
    )
}

/** Quiet pinned progress: count, percent, slim bar, one XP meta line. */
@Composable
private fun SessionProgress(snapshot: StudyUiSnapshot) {
    val session = snapshot.session
    val total = session.questions.size
    val completed = session.answers.size
    val palette = LocalKnowlyPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = KnowlySpacing.GutterCompact,
                end = KnowlySpacing.GutterCompact,
                top = KnowlySpacing.Md,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KnowlyEyebrow(
                text = stringResource(
                    R.string.w3s_question_of,
                    (session.index + 1).coerceAtMost(total),
                    total,
                ),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(
                    R.string.w3s_progress_percent,
                    if (total == 0) 0 else completed * 100 / total,
                ),
                style = KnowlyTextStyles.Meta,
                color = palette.mutedForeground,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Xs))
        KnowlyProgressIndicator(
            progress = { if (total == 0) 0f else completed.toFloat() / total.toFloat() },
            contentDescription = stringResource(
                R.string.w3s_question_of,
                (session.index + 1).coerceAtMost(total),
                total,
            ),
        )
        Spacer(Modifier.height(KnowlySpacing.Xs))
        // Gamification as one quiet line, not three competing chips.
        Text(
            text = listOf(
                stringResource(R.string.w3s_xp, session.xpEarned),
                stringResource(R.string.w3s_combo, session.combo),
                snapshot.streak?.let { stringResource(R.string.w3s_streak, it) }
                    ?: stringResource(R.string.w3s_streak_unknown),
            ).joinToString("  ·  "),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
    }
}

/**
 * Pinned primary action (Check / Next / Show answer / Got it) with
 * Skip beside it, clear of the navigation bar and keyboard. Grade
 * rows (review self-grade) stay in the scroll area — four buttons
 * pinned would crowd the question at large text.
 */
@Composable
private fun SessionActionBar(
    snapshot: StudyUiSnapshot,
    presented: PresentedQuestion,
    isReview: Boolean,
    nextEnabled: Boolean,
    onDraftChange: (StudyDraft) -> Unit,
    onSubmit: (AnswerSubmission) -> Unit,
    onSkip: () -> Unit,
    onNext: () -> Unit,
) {
    val session = snapshot.session
    val draft = snapshot.draft
    val question = presented.question
    val total = session.questions.size
    val inFeedback = session.phase == SessionPhase.FEEDBACK
    val pending = draft.pending
    val flashcardRevealed =
        question.type == QuestionType.FLASHCARD && draft.revealed
    // Review flashcards grade from the scroll-area GradeRow, so the
    // bar stays out of the way until grading lands in FEEDBACK;
    // draft.revealed stays true after that, and hiding the bar then
    // would strand the learner with no Next/Finish (CI d9fedb1:
    // both review-flashcard tests found no Finish node).
    if (pending != null ||
        (flashcardRevealed && isReview && !inFeedback)
    ) return

    val palette = LocalKnowlyPalette.current
    Column(
        modifier = Modifier
            .widthIn(max = 840.dp)
            .fillMaxWidth()
            .background(palette.background)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.border),
        )
        Column(
            modifier = Modifier.padding(
                start = KnowlySpacing.GutterCompact,
                end = KnowlySpacing.GutterCompact,
                top = KnowlySpacing.Sm,
                bottom = KnowlySpacing.Md,
            ),
        ) {
            if (inFeedback) {
                KnowlyPrimaryButton(
                    text = stringResource(
                        if (session.index >= total - 1) {
                            R.string.w3s_finish
                        } else {
                            R.string.w3s_next
                        },
                    ),
                    onClick = onNext,
                    // A failed persist blocks advancing until retry
                    // succeeds; the answer is kept, never lost (H10).
                    enabled = nextEnabled,
                )
            } else {
                val primaryText: String
                val primaryEnabled: Boolean
                val primaryAction: () -> Unit
                when (question.type) {
                    QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> {
                        primaryText = stringResource(R.string.w3s_check)
                        primaryEnabled = draft.selected != null
                        primaryAction = {
                            draft.selected?.let { onSubmit(AnswerSubmission.Text(it)) }
                        }
                    }
                    QuestionType.MULTIPLE_SELECT -> {
                        primaryText = stringResource(R.string.w3s_check)
                        primaryEnabled = draft.multiSelected.isNotEmpty()
                        primaryAction = {
                            onSubmit(AnswerSubmission.Selection(draft.multiSelected))
                        }
                    }
                    QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER -> {
                        primaryText = stringResource(R.string.w3s_check)
                        primaryEnabled = draft.text.isNotBlank()
                        primaryAction = {
                            onSubmit(AnswerSubmission.Text(draft.text.trim()))
                        }
                    }
                    QuestionType.FLASHCARD -> {
                        if (draft.revealed) {
                            primaryText = stringResource(R.string.w3s_got_it)
                            primaryEnabled = true
                            primaryAction = {
                                onSubmit(AnswerSubmission.SelfGrade(remembered = true))
                            }
                        } else {
                            primaryText = stringResource(R.string.w3s_show_answer)
                            primaryEnabled = true
                            primaryAction = {
                                onDraftChange(draft.copy(revealed = true))
                            }
                        }
                    }
                    QuestionType.ORDERING -> {
                        val ordering = if (draft.ordering.size == presented.items.size) {
                            draft.ordering
                        } else {
                            presented.items
                        }
                        primaryText = stringResource(R.string.w3s_check)
                        primaryEnabled = ordering.isNotEmpty()
                        primaryAction = { onSubmit(AnswerSubmission.Sequence(ordering)) }
                    }
                    QuestionType.MATCHING -> {
                        primaryText = stringResource(R.string.w3s_check)
                        primaryEnabled = question.pairs.isNotEmpty() &&
                            draft.matchPairs.size == question.pairs.size
                        primaryAction = { onSubmit(AnswerSubmission.Pairs(draft.matchPairs)) }
                    }
                    QuestionType.WORD_BANK -> {
                        val filled = if (draft.wordFilled.size == question.blanks.size) {
                            draft.wordFilled
                        } else {
                            List(question.blanks.size) { null }
                        }
                        primaryText = stringResource(R.string.w3s_check)
                        primaryEnabled = filled.isNotEmpty() && filled.all { it != null }
                        primaryAction = {
                            onSubmit(AnswerSubmission.Sequence(filled.filterNotNull()))
                        }
                    }
                }
                val secondaryText = if (flashcardRevealed) {
                    stringResource(R.string.w3s_missed_it)
                } else {
                    stringResource(R.string.w3s_skip)
                }
                val secondaryAction: () -> Unit = if (flashcardRevealed) {
                    { onSubmit(AnswerSubmission.SelfGrade(remembered = false)) }
                } else {
                    onSkip
                }
                // Side by side normally; stacked at large text so
                // neither label squeezes (200% gate).
                if (LocalDensity.current.fontScale > 1.3f) {
                    Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
                        KnowlyPrimaryButton(
                            text = primaryText,
                            enabled = primaryEnabled,
                            onClick = primaryAction,
                        )
                        KnowlyButton(
                            text = secondaryText,
                            onClick = secondaryAction,
                            variant = KnowlyButtonVariant.Ghost,
                            fillWidth = true,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KnowlyButton(
                            text = secondaryText,
                            onClick = secondaryAction,
                            variant = KnowlyButtonVariant.Ghost,
                        )
                        KnowlyPrimaryButton(
                            text = primaryText,
                            enabled = primaryEnabled,
                            onClick = primaryAction,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionBody(
    snapshot: StudyUiSnapshot,
    presented: PresentedQuestion,
    isReview: Boolean,
    isDemo: Boolean,
    onDraftChange: (StudyDraft) -> Unit,
    onSubmit: (AnswerSubmission) -> Unit,
    onGrade: (SrsGrade) -> Unit,
    onAmend: () -> Unit = {},
    onToggleBookmarked: (QuestionId) -> Unit,
    onToggleSuspended: (QuestionId) -> Unit,
) {
    val session = snapshot.session
    val draft = snapshot.draft
    val question = presented.question
    val inFeedback = session.phase == SessionPhase.FEEDBACK
    val pending = draft.pending
    val palette = LocalKnowlyPalette.current

    // Focus lands on each new prompt (H12); feedback takes focus below.
    val promptFocus = remember { FocusRequester() }
    LaunchedEffect(session.index) {
        if (!inFeedback && pending == null) {
            runCatching { promptFocus.requestFocus() }
        }
    }
    // The question sits on paper: always light, even in dark chrome.
    // One generous stem block — nothing else competes with it.
    PaperSurface(modifier = Modifier.fillMaxWidth()) {
        // Inside PaperSurface the palette local is the paper set, so
        // eyebrow/foreground/muted below are paper colours in both modes.
        val paper = LocalKnowlyPalette.current
        Column(
            modifier = Modifier.padding(
                horizontal = KnowlySpacing.CardPaddingRoomy,
                vertical = KnowlySpacing.Xl,
            ),
        ) {
            KnowlyEyebrow(text = typeLabel(question.type))
            Spacer(Modifier.height(KnowlySpacing.Md))
            Text(
                text = question.question,
                style = KnowlyTextStyles.SectionTitle,
                color = paper.foreground,
                modifier = Modifier
                    .focusRequester(promptFocus)
                    .semantics { heading() },
            )
            question.concept?.takeIf { it.isNotBlank() }?.let { concept ->
                Spacer(Modifier.height(KnowlySpacing.Md))
                Text(
                    text = stringResource(R.string.w3s_concept, concept),
                    style = KnowlyTextStyles.Meta,
                    color = paper.mutedForeground,
                )
            }
        }
    }
    Spacer(Modifier.height(KnowlySpacing.SectionGap))

    // Hint before the answer controls, so traversal is
    // prompt -> hint -> answers (H12), never answers first.
    val hint = question.hint?.takeIf { it.isNotBlank() }
    if (hint != null && !inFeedback && pending == null) {
        if (draft.hintShown) {
            KnowlyBanner(
                title = stringResource(R.string.w3s_hint_label, hint),
                status = KnowlyStatus.Info,
                icon = KnowlyIcons.Sparkles,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else {
            KnowlySecondaryButton(
                text = stringResource(R.string.w3s_hint),
                onClick = { onDraftChange(draft.copy(hintShown = true)) },
                leadingIcon = KnowlyIcons.Sparkles,
                fillWidth = false,
            )
        }
        Spacer(Modifier.height(KnowlySpacing.Lg))
    }

    QuestionControls(
        presented = presented,
        draft = draft,
        isReview = isReview,
        enabled = !inFeedback && pending == null,
        revealed = inFeedback || pending != null,
        onDraftChange = onDraftChange,
        onSubmit = onSubmit,
        onGrade = onGrade,
    )

    // Bookmark/suspend are secondary: below the answers, not between
    // the stem and the options. Off in demo with honest copy (H9).
    Spacer(Modifier.height(KnowlySpacing.Lg))
    if (isDemo) {
        Text(
            text = stringResource(R.string.w4s_demo_flags_off),
            style = KnowlyTextStyles.Meta,
            color = palette.mutedForeground,
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
            modifier = Modifier.fillMaxWidth(),
        ) {
            KnowlyChip(
                text = stringResource(
                    if (question.id in snapshot.bookmarkedIds) {
                        R.string.w4s_bookmarked
                    } else {
                        R.string.w4s_bookmark
                    },
                ),
                icon = KnowlyIcons.Bookmark,
                selected = question.id in snapshot.bookmarkedIds,
                onClick = { onToggleBookmarked(question.id) },
            )
            KnowlyChip(
                text = stringResource(
                    if (question.id in snapshot.suspendedIds) {
                        R.string.w4s_suspended
                    } else {
                        R.string.w4s_suspend
                    },
                ),
                icon = KnowlyIcons.EyeOff,
                selected = question.id in snapshot.suspendedIds,
                onClick = { onToggleSuspended(question.id) },
            )
        }
    }

    when {
        pending != null -> {
            // Review: answered, result shown, self-grade commits.
            Spacer(Modifier.height(KnowlySpacing.SectionGap))
            FeedbackCard(
                question = question,
                draft = draft,
                correct = grade(question, pending).correct,
                skipped = false,
                xpEarned = null,
                focusOnAppear = true,
            )
            Spacer(Modifier.height(KnowlySpacing.Lg))
            GradeRow(onGrade = onGrade)
        }

        inFeedback -> {
            val last = session.answers.lastOrNull()
            Spacer(Modifier.height(KnowlySpacing.SectionGap))
            FeedbackCard(
                question = question,
                draft = draft,
                correct = last?.correct == true,
                skipped = last?.skipped == true,
                xpEarned = last?.xpEarned,
                focusOnAppear = true,
            )
            // "I was actually right" (web Feature 125): correct the
            // miss in place; SRS is restored, never stacked. Hidden in
            // demo (read-only) and once amended.
            if (!isDemo && last != null && last.firstAttempt &&
                !last.correct && !last.skipped && !last.amended &&
                last.srsGrade == SrsGrade.AGAIN
            ) {
                Spacer(Modifier.height(KnowlySpacing.Lg))
                KnowlySecondaryButton(
                    text = stringResource(R.string.w6_amend_right),
                    onClick = onAmend,
                    modifier = Modifier.testTag("amend-actually-right"),
                )
            }
            if (last?.amended == true) {
                Spacer(Modifier.height(KnowlySpacing.Lg))
                Text(
                    text = stringResource(R.string.w6_amend_done),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.mutedForeground,
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                )
            }
            // Next/Finish lives in the pinned action bar.
        }

        else -> Unit
    }
}

@Composable
private fun GradeRow(onGrade: (SrsGrade) -> Unit) {
    KnowlySectionHeader(
        stringResource(R.string.w3s_review_grade_prompt),
    )
    Spacer(Modifier.height(KnowlySpacing.Md))
    val grades = listOf(
        Triple(SrsGrade.AGAIN, R.string.w3s_grade_again, KnowlyButtonVariant.Destructive),
        Triple(SrsGrade.HARD, R.string.w3s_grade_hard, KnowlyButtonVariant.Secondary),
        Triple(SrsGrade.GOOD, R.string.w3s_grade_good, KnowlyButtonVariant.Outline),
        Triple(SrsGrade.EASY, R.string.w3s_grade_easy, KnowlyButtonVariant.Primary),
    )
    // Two-by-two at normal text; one column at large text (200% gate)
    // so grade labels never squeeze.
    if (LocalDensity.current.fontScale > 1.3f) {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            grades.forEach { (grade, labelRes, variant) ->
                KnowlyButton(
                    text = stringResource(labelRes),
                    onClick = { onGrade(grade) },
                    variant = variant,
                    fillWidth = true,
                )
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs)) {
            grades.chunked(2).forEach { rowGrades ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    for ((grade, labelRes, variant) in rowGrades) {
                        KnowlyButton(
                            text = stringResource(labelRes),
                            onClick = { onGrade(grade) },
                            variant = variant,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionControls(
    presented: PresentedQuestion,
    draft: StudyDraft,
    isReview: Boolean,
    enabled: Boolean,
    revealed: Boolean = false,
    onDraftChange: (StudyDraft) -> Unit,
    onSubmit: (AnswerSubmission) -> Unit,
    onGrade: (SrsGrade) -> Unit,
) {
    val question = presented.question
    when (question.type) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE -> {
            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
            ) {
                Text(
                    text = stringResource(R.string.w4s_select_one_check),
                    style = KnowlyTextStyles.Meta,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
                presented.options.forEachIndexed { index, option ->
                    val isCorrect = option.equals(question.answer, ignoreCase = true)
                    KnowlyOptionRow(
                        keyLabel = knowlyOptionKeyLabel(index),
                        text = optionLabel(question, option),
                        selected = draft.selected == option,
                        enabled = enabled,
                        // Revealed verdict on the row itself (web):
                        // success wash for the correct option,
                        // destructive for a wrong pick, never grape.
                        revealedState = when {
                            !revealed -> KnowlyOptionState.Default
                            isCorrect -> KnowlyOptionState.Correct
                            draft.selected == option -> KnowlyOptionState.Incorrect
                            else -> KnowlyOptionState.Default
                        },
                        stateDescription = when {
                            revealed && isCorrect ->
                                stringResource(R.string.w5_correct_state)
                            revealed && draft.selected == option ->
                                stringResource(R.string.w5_incorrect_state)
                            else -> null
                        },
                        // Selecting never submits (H12): a TalkBack
                        // double-tap must not be irreversible.
                        onClick = { onDraftChange(draft.copy(selected = option)) },
                    )
                }
            }
        }

        QuestionType.MULTIPLE_SELECT -> {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                Text(
                    text = stringResource(R.string.w3s_select_all),
                    style = KnowlyTextStyles.Meta,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
                presented.options.forEachIndexed { index, option ->
                    val isCorrect = option in question.correctOptions
                    KnowlyOptionRow(
                        keyLabel = knowlyOptionKeyLabel(index),
                        text = option,
                        selected = option in draft.multiSelected,
                        enabled = enabled,
                        checkbox = true,
                        revealedState = when {
                            !revealed -> KnowlyOptionState.Default
                            isCorrect -> KnowlyOptionState.Correct
                            option in draft.multiSelected ->
                                KnowlyOptionState.Incorrect
                            else -> KnowlyOptionState.Default
                        },
                        stateDescription = when {
                            revealed && isCorrect ->
                                stringResource(R.string.w5_correct_state)
                            revealed && option in draft.multiSelected ->
                                stringResource(R.string.w5_incorrect_state)
                            else -> null
                        },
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
            }
        }

        QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER -> {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                KnowlyTextField(
                    value = draft.text,
                    onValueChange = { onDraftChange(draft.copy(text = it)) },
                    label = stringResource(R.string.w3s_answer_label),
                    enabled = enabled,
                    singleLine = question.type == QuestionType.FILL_BLANK,
                    minLines = if (question.type == QuestionType.FILL_BLANK) 1 else 3,
                )
            }
        }

        QuestionType.FLASHCARD -> {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                if (!draft.revealed) {
                    val showAnswerLabel = stringResource(R.string.w3s_show_answer)
                    KnowlyCard(
                        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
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
                            color = LocalKnowlyPalette.current.mutedForeground,
                        )
                    }
                } else {
                    KnowlyCard(
                        variant = KnowlyCardVariant.Quiet,
                        contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy),
                    ) {
                        KnowlyEyebrow(
                            text = stringResource(R.string.w3s_flashcard_back),
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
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
                        }
                        // Got it / Missed it live in the pinned action bar.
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
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                Text(
                    text = stringResource(R.string.w3s_ordering_instructions),
                    style = KnowlyTextStyles.Meta,
                    color = LocalKnowlyPalette.current.mutedForeground,
                )
                ordering.forEachIndexed { index, item ->
                    val moveUpLabel = stringResource(R.string.w3s_move_up, item)
                    val moveDownLabel = stringResource(R.string.w3s_move_down, item)
                    Column(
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
                        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Xs),
                    ) {
                        Text(
                            text = stringResource(R.string.w3s_position, index + 1, item),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Sm),
                        ) {
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w4s_move_up_short),
                            onClick = {
                                onDraftChange(
                                    draft.copy(
                                        ordering = moveOrderingItem(ordering, index, -1),
                                    ),
                                )
                            },
                            enabled = enabled && index > 0,
                            fillWidth = false,
                            modifier = Modifier.semantics(mergeDescendants = true) {
                                contentDescription = moveUpLabel
                            },
                        )
                        KnowlySecondaryButton(
                            text = stringResource(R.string.w4s_move_down_short),
                            onClick = {
                                onDraftChange(
                                    draft.copy(
                                        ordering = moveOrderingItem(ordering, index, 1),
                                    ),
                                )
                            },
                            enabled = enabled && index < ordering.lastIndex,
                            fillWidth = false,
                            modifier = Modifier.semantics(mergeDescendants = true) {
                                contentDescription = moveDownLabel
                            },
                        )
                        }
                    }
                }
            }
        }

        QuestionType.MATCHING -> {
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                Text(
                    text = stringResource(R.string.w3s_matching_instructions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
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
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                // Paired sides as sets once, not an any{} scan of
                // matchPairs per row (twice for lefts) per recomposition.
                val pairedLefts = remember(draft.matchPairs) {
                    draft.matchPairs.mapTo(HashSet()) { it.left }
                }
                val pairedRights = remember(draft.matchPairs) {
                    draft.matchPairs.mapTo(HashSet()) { it.right }
                }
                presented.matchingLefts.forEach { left ->
                    KnowlyOptionRow(
                        text = left,
                        selected = draft.matchSelectedLeft == left ||
                            left in pairedLefts,
                        enabled = enabled,
                        // Chosen vs already-paired are distinct states (M15).
                        stateDescription = when {
                            draft.matchSelectedLeft == left ->
                                stringResource(R.string.w4s_matching_chosen)
                            left in pairedLefts ->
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
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md),
                ) {
                presented.matchingRights.forEach { right ->
                    KnowlyOptionRow(
                        text = right,
                        selected = right in pairedRights,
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
                        color = LocalKnowlyPalette.current.mutedForeground,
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
                                KnowlyIconButton(
                                    icon = KnowlyIcons.X,
                                    contentDescription = clearLabel,
                                    onClick = {
                                        onDraftChange(matchingClearPair(draft, pair.left))
                                    },
                                )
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
            }
        }

        QuestionType.WORD_BANK -> {
            val filled = if (draft.wordFilled.size == question.blanks.size) {
                draft.wordFilled
            } else {
                List(question.blanks.size) { null }
            }
            Column(verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Md)) {
                Text(
                    text = stringResource(R.string.w3s_wordbank_instructions),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalKnowlyPalette.current.mutedForeground,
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
                    KnowlyButton(
                        text = label,
                        onClick = {
                            onDraftChange(
                                draft.copy(wordFilled = wordBankRemoveAt(filled, index)),
                            )
                        },
                        variant = if (word != null) {
                            KnowlyButtonVariant.Secondary
                        } else {
                            KnowlyButtonVariant.Outline
                        },
                        enabled = enabled && word != null,
                        fillWidth = true,
                        modifier = Modifier.semantics(mergeDescendants = true) {
                            contentDescription = removeLabel ?: label
                        },
                    )
                }
                KnowlySectionHeader(stringResource(R.string.w3s_wordbank_pool))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    wordBankAvailable(presented.wordBankPool, filled).forEach { word ->
                        val addLabel = stringResource(R.string.w3s_wordbank_add, word)
                        KnowlySecondaryButton(
                            text = word,
                            enabled = enabled && filled.any { it == null },
                            fillWidth = false,
                            modifier = Modifier.semantics(mergeDescendants = true) {
                                contentDescription = addLabel
                            },
                            onClick = {
                                onDraftChange(
                                    draft.copy(
                                        wordFilled = wordBankFillNext(filled, word),
                                    ),
                                )
                            },
                        )
                    }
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
    val palette = LocalKnowlyPalette.current
    // Correct is success green, never grape (secondary/accent is a brand
    // voice, not a verdict); incorrect is destructive, skipped muted.
    // Icon tile + word carry the result; colour is never the only signal.
    val statusColor = when {
        correct && !skipped -> palette.success
        skipped -> palette.mutedForeground
        else -> palette.destructive
    }
    Column {
        KnowlyCard(contentPadding = PaddingValues(KnowlySpacing.CardPaddingRoomy)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KnowlyIconTile(
                    icon = when {
                        skipped -> KnowlyIcons.RotateCcw
                        correct -> KnowlyIcons.CircleCheck
                        else -> KnowlyIcons.CircleX
                    },
                    tint = statusColor,
                    // containerFill, not the raw dark *Container
                    // grey box; skipped stays surface2 (the
                    // background in dark — a muted wash is grey).
                    containerColor = when {
                        correct && !skipped -> palette.containerFill(
                            palette.success, palette.successContainer,
                        )
                        skipped -> palette.surface2
                        else -> palette.containerFill(
                            palette.destructive,
                            palette.destructiveContainer,
                        )
                    },
                    size = 56.dp,
                )
                Spacer(Modifier.width(KnowlySpacing.Lg))
                Text(
                    text = when {
                        skipped -> stringResource(R.string.w3s_skipped_feedback)
                        correct -> stringResource(R.string.w3s_correct)
                        else -> stringResource(R.string.w3s_incorrect)
                    },
                    style = KnowlyTextStyles.SectionTitle,
                    color = statusColor,
                    modifier = Modifier
                        .focusRequester(resultFocus)
                        .semantics {
                            heading()
                            liveRegion = LiveRegionMode.Polite
                        },
                )
            }
            if (xpEarned != null && xpEarned > 0) {
                Spacer(Modifier.height(KnowlySpacing.Lg))
                KnowlyChip(
                    text = stringResource(R.string.w3s_xp_earned, xpEarned),
                    icon = KnowlyIcons.Zap,
                    selected = true,
                )
            }
            yourAnswerText(question, draft)?.let { yours ->
                Spacer(Modifier.height(KnowlySpacing.Lg))
                Text(
                    text = stringResource(R.string.w3s_your_answer, yours),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Spacer(Modifier.height(KnowlySpacing.Md))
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
                    Spacer(Modifier.height(KnowlySpacing.Lg))
                    KnowlyEyebrow(
                        text = stringResource(R.string.w3s_why_wrong, whyWrong.option),
                    )
                    Text(
                        text = whyWrong.why,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalKnowlyPalette.current.mutedForeground,
                    )
                }
        }
    }
}

@Composable
private fun ExplanationBlock(labelRes: Int, body: String) {
    Spacer(Modifier.height(KnowlySpacing.Lg))
    KnowlyEyebrow(text = stringResource(labelRes))
    Spacer(Modifier.height(KnowlySpacing.Xs))
    Text(
        text = body,
        style = MaterialTheme.typography.bodyLarge,
        color = LocalKnowlyPalette.current.mutedForeground,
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
        question.items.joinToString(", ").ifBlank { question.answer }
    QuestionType.MATCHING ->
        question.pairs.joinToString("\n") { "${it.left} — ${it.right}" }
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
            draft.ordering.joinToString(", ").ifBlank { null }
        QuestionType.MATCHING ->
            draft.matchPairs.joinToString("\n") { "${it.left} — ${it.right}" }
                .ifBlank { null }
        QuestionType.WORD_BANK ->
            draft.wordFilled.filterNotNull().joinToString(", ").ifBlank { null }
        QuestionType.FLASHCARD -> null
    }
