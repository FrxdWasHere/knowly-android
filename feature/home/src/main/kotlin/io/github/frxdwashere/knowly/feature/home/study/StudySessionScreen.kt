package io.github.frxdwashere.knowly.feature.home.study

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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyColors
import io.github.frxdwashere.knowly.core.designsystem.KnowlyMinTarget
import io.github.frxdwashere.knowly.core.designsystem.KnowlyOptionRow
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySectionHeader
import io.github.frxdwashere.knowly.core.designsystem.PaperSurface
import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.domain.SessionEvent
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionPhase
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.domain.reduceSession
import io.github.frxdwashere.knowly.core.domain.startSession
import io.github.frxdwashere.knowly.core.domain.summary
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsGrade
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.feature.home.R
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Study / Daily Review session screen (Wave 3 Slice C).
 *
 * All grading, XP, combo and SRS scheduling go through the domain reducer
 * ([startSession] / [reduceSession]); presentation order comes from
 * [present] with the session seed (per-question seed = seed + index, as the
 * domain defines). Every commit is persisted through
 * [KnowlyRepository.commitAnswer] under the stable event id
 * `sessionId:index:questionId`, so replays are idempotent, and
 * [KnowlyRepository.finishSession] is sent once when the session completes.
 *
 * [deckId] is the deck for a single-deck session. For mixed review, pass
 * [questionDeckIds] so each answer commits against its own deck; a question
 * with no resolvable deck still counts in-session but is not persisted
 * (the coordinator contract is to always resolve one).
 *
 * Only STUDY and REVIEW are UI modes in 0.1; a QUIZ mode passed by mistake
 * is treated as STUDY (exam/Cram/paths are cut-line out).
 *
 * Process death: the full snapshot is encoded into `rememberSaveable`
 * (see StudySessionState.kt for the codec and restore rules). To start a
 * genuinely new session over the same questions, the coordinator should
 * key this composable by attempt or pass a new [seed].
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
) {
    val effectiveMode = if (mode == SessionMode.REVIEW) SessionMode.REVIEW else SessionMode.STUDY
    val scope = rememberCoroutineScope()

    var saved by rememberSaveable(title, deckId, effectiveMode, seed, questions.map { it.id.value }) {
        mutableStateOf<String?>(null)
    }
    var snapshot by remember(title, deckId, effectiveMode, seed, questions) {
        mutableStateOf(
            decodeStudySnapshot(
                encoded = saved,
                mode = effectiveMode,
                questions = questions,
                seed = seed,
                nowMs = System.currentTimeMillis(),
            ) ?: run {
                val now = System.currentTimeMillis()
                val session = startSession(
                    mode = effectiveMode,
                    questions = questions,
                    seed = seed,
                    srsCards = initialSrs,
                    nowMs = now,
                )
                StudyUiSnapshot(
                    sessionId = "study-$now-$seed",
                    session = session,
                    draft = session.currentPresentation()?.let(::draftFor) ?: StudyDraft(),
                    questionStartedAtMs = now,
                )
            },
        )
    }
    var persistFailed by remember { mutableStateOf(false) }

    fun apply(newSnapshot: StudyUiSnapshot) {
        snapshot = newSnapshot
        saved = encodeStudySnapshot(newSnapshot)
    }

    fun commit(submission: AnswerSubmission, selfGrade: SrsGrade?) {
        val question = snapshot.session.currentQuestion ?: return
        val now = System.currentTimeMillis()
        val eventId = studyEventId(snapshot.sessionId, snapshot.session.index, question.id)
        val timeMs = (now - snapshot.questionStartedAtMs).coerceAtLeast(0L)
        val event = if (submission is AnswerSubmission.Skipped) {
            SessionEvent.Skip(eventId = eventId, timeMs = timeMs)
        } else {
            SessionEvent.Answer(
                eventId = eventId,
                submission = submission,
                timeMs = timeMs,
                hintUsed = snapshot.draft.hintShown,
                selfGrade = selfGrade,
            )
        }
        val newSession = reduceSession(snapshot.session, event, now)
        if (newSession == snapshot.session) return
        val committed = newSession.answers.lastOrNull { it.eventId == eventId } ?: return
        apply(
            snapshot.copy(
                session = newSession,
                draft = snapshot.draft.copy(pending = null),
            ),
        )
        val resolvedDeckId = questionDeckIds[question.id] ?: deckId ?: return
        val updatedSrs = newSession.srsCards[question.id]
        scope.launch {
            try {
                val (todayKey, yesterdayKey) = studyDayKeys(LocalDate.now())
                val progress = repository.commitAnswer(
                    profile = profile,
                    deckId = resolvedDeckId,
                    answer = committed,
                    updatedSrs = updatedSrs,
                    nowMs = now,
                    todayKey = todayKey,
                    yesterdayKey = yesterdayKey,
                )
                apply(snapshot.copy(streak = progress.streak))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                persistFailed = true
            }
        }
    }

    /** Answer-first entry point; review (non-flashcard) waits for self-grade. */
    fun submit(submission: AnswerSubmission) {
        val question = snapshot.session.currentQuestion ?: return
        if (effectiveMode == SessionMode.REVIEW && question.type != QuestionType.FLASHCARD) {
            apply(snapshot.copy(draft = snapshot.draft.copy(pending = submission)))
        } else {
            commit(submission, selfGrade = null)
        }
    }

    fun gradeRow(grade: SrsGrade) {
        val question = snapshot.session.currentQuestion ?: return
        if (question.type == QuestionType.FLASHCARD) {
            commit(
                AnswerSubmission.SelfGrade(remembered = grade != SrsGrade.AGAIN),
                selfGrade = grade,
            )
        } else {
            val pending = snapshot.draft.pending ?: return
            commit(pending, selfGrade = grade)
        }
    }

    fun next() {
        val now = System.currentTimeMillis()
        val newSession = reduceSession(snapshot.session, SessionEvent.Next, now)
        if (newSession == snapshot.session) return
        apply(
            snapshot.copy(
                session = newSession,
                draft = newSession.currentPresentation()?.let(::draftFor) ?: StudyDraft(),
                questionStartedAtMs = now,
            ),
        )
    }

    // finishSession exactly once: the flag is set only after it succeeds,
    // so a process death mid-call retries on restore with the same id.
    LaunchedEffect(snapshot.session.isComplete, questions.isEmpty()) {
        if (questions.isNotEmpty() && snapshot.session.isComplete && !snapshot.finishSent) {
            try {
                repository.finishSession(
                    profile = profile,
                    sessionId = snapshot.sessionId,
                    mode = effectiveMode,
                    deckId = deckId,
                    summary = snapshot.session.summary(),
                    startedAtMs = snapshot.session.startedAtMs,
                    endedAtMs = snapshot.session.completedAtMs ?: System.currentTimeMillis(),
                )
                apply(snapshot.copy(finishSent = true))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                persistFailed = true
            }
        }
    }

    val session = snapshot.session
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = onBack,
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

        if (persistFailed) {
            Text(
                text = stringResource(R.string.w3s_save_failed),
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
                        onClick = onBack,
                    )
                }
            }

            session.isComplete -> {
                val summary = session.summary()
                KnowlyCard {
                    Text(
                        text = stringResource(R.string.w3s_complete_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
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
                        onClick = onFinished,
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
                        onDraftChange = { draft -> apply(snapshot.copy(draft = draft)) },
                        onSubmit = { submission -> submit(submission) },
                        onSkip = { commit(AnswerSubmission.Skipped, selfGrade = null) },
                        onGrade = { grade -> gradeRow(grade) },
                        onNext = { next() },
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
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
    onDraftChange: (StudyDraft) -> Unit,
    onSubmit: (AnswerSubmission) -> Unit,
    onSkip: () -> Unit,
    onGrade: (SrsGrade) -> Unit,
    onNext: () -> Unit,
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
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.w3s_combo, session.combo),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = snapshot.streak?.let { stringResource(R.string.w3s_streak, it) }
                ?: stringResource(R.string.w3s_streak_unknown),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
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
    LinearProgressIndicator(
        progress = { if (total == 0) 0f else completed.toFloat() / total.toFloat() },
        modifier = Modifier.fillMaxWidth(),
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
                modifier = Modifier.semantics { heading() },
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

    QuestionControls(
        presented = presented,
        draft = draft,
        isReview = isReview,
        enabled = !inFeedback && pending == null,
        onDraftChange = onDraftChange,
        onSubmit = onSubmit,
        onGrade = onGrade,
    )

    val hint = question.hint?.takeIf { it.isNotBlank() }
    if (hint != null && !inFeedback && pending == null) {
        Spacer(Modifier.height(12.dp))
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
    }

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
            )
            Spacer(Modifier.height(16.dp))
            KnowlyPrimaryButton(
                text = stringResource(
                    if (session.index >= total - 1) R.string.w3s_finish else R.string.w3s_next,
                ),
                onClick = onNext,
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val grades = listOf(
            SrsGrade.AGAIN to R.string.w3s_grade_again,
            SrsGrade.HARD to R.string.w3s_grade_hard,
            SrsGrade.GOOD to R.string.w3s_grade_good,
            SrsGrade.EASY to R.string.w3s_grade_easy,
        )
        for ((grade, labelRes) in grades) {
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
                    text = stringResource(R.string.w3s_select_one),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                presented.options.forEach { option ->
                    KnowlyOptionRow(
                        text = optionLabel(question, option),
                        selected = draft.selected == option,
                        enabled = enabled,
                        onClick = {
                            onDraftChange(draft.copy(selected = option))
                            onSubmit(AnswerSubmission.Text(option))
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
                                text = "↑",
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
                                text = "↓",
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
                presented.matchingLefts.forEach { left ->
                    KnowlyOptionRow(
                        text = left,
                        selected = draft.matchSelectedLeft == left ||
                            draft.matchPairs.any { it.left == left },
                        enabled = enabled,
                        onClick = { onDraftChange(matchingSelectLeft(draft, left)) },
                    )
                }
                KnowlySectionHeader(stringResource(R.string.w3s_matching_rights))
                presented.matchingRights.forEach { right ->
                    KnowlyOptionRow(
                        text = right,
                        selected = draft.matchPairs.any { it.right == right },
                        enabled = enabled && draft.matchSelectedLeft != null,
                        onClick = { onDraftChange(matchingPairWithRight(draft, right)) },
                    )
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
) {
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        },
    ) {
        KnowlyCard {
            // Word + glyph carry the result; colour is never the only signal.
            Text(
                text = when {
                    skipped -> "↷ " + stringResource(R.string.w3s_skipped_feedback)
                    correct -> "✓ " + stringResource(R.string.w3s_correct)
                    else -> "✕ " + stringResource(R.string.w3s_incorrect)
                },
                style = MaterialTheme.typography.titleMedium,
                color = if (correct && !skipped) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.semantics { heading() },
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
