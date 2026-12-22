package io.github.frxdwashere.knowly

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.examBestPercentage
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.feature.studysystems.ExamSittingState
import io.github.frxdwashere.knowly.feature.studysystems.buildExamFromDeck
import io.github.frxdwashere.knowly.feature.studysystems.buildSampleExam
import io.github.frxdwashere.knowly.feature.studysystems.ui.ExamPaperScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.ExamPaperStrings
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Proper Exams shell surface (web PR #94/#95): the Library → Exams
 * list and the sitting host. Papers and attempts persist through
 * [KnowlyRepository] (Room v6, profile-scoped); the demo profile is
 * seeded with the sample paper exactly once and can sit it, but
 * never imports, exports, or deletes.
 */

private data class ExamRow(
    val exam: Exam,
    val attempts: List<ExamAttempt>,
)

@Composable
internal fun ExamsListScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    isDemo: Boolean,
    onOpenExam: (String) -> Unit,
    onImport: () -> Unit,
    onPrint: (String) -> Unit = {},
    onForge: () -> Unit = {},
    onMessage: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var rows by remember(profile) { mutableStateOf<List<ExamRow>?>(null) }
    var reload by remember(profile) { mutableStateOf(0) }
    var confirmDeleteId by remember(profile) { mutableStateOf<String?>(null) }
    var deckChoices by remember(profile) {
        mutableStateOf<List<Pair<String, String>>>(emptyList())
    }

    LaunchedEffect(profile, reload) {
        try {
            var exams = repository.exams(profile)
            if (isDemo && exams.isEmpty()) {
                // Seed the sample paper once; attempts then bind to it
                // like any stored paper.
                repository.saveExam(
                    profile,
                    buildSampleExam(System.currentTimeMillis()),
                )
                exams = repository.exams(profile)
            }
            // One attempts query for the whole list (was N+1).
            val attemptsByExam = repository.allExamAttempts(profile)
                .groupBy { it.examId }
            rows = exams.filterNot { it.archived }.map { exam ->
                ExamRow(exam, attemptsByExam[exam.id].orEmpty())
            }
            if (!isDemo) {
                deckChoices = repository.observeLibrary(profile)
                    .first().decks
                    .filter { it.activeQuestions.isNotEmpty() }
                    .map { it.id.value to it.title }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            rows = emptyList()
            onMessage(false)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize()
            .padding(KnowlySpacing.GutterCompact),
        verticalArrangement = Arrangement.spacedBy(KnowlySpacing.Sm),
    ) {
        item {
            KnowlyPageHeader(
                title = stringResource(R.string.exams_title),
                eyebrow = stringResource(R.string.exams_eyebrow),
                description = stringResource(R.string.exams_description),
            )
            Spacer(Modifier.height(KnowlySpacing.Sm))
            if (!isDemo) {
                Row(
                    horizontalArrangement =
                        Arrangement.spacedBy(KnowlySpacing.Xs),
                ) {
                    KnowlySecondaryButton(
                        text = stringResource(R.string.exams_import),
                        onClick = onImport,
                        fillWidth = false,
                    )
                    KnowlySecondaryButton(
                        text = stringResource(R.string.exams_forge),
                        onClick = onForge,
                        fillWidth = false,
                    )
                }
                if (deckChoices.isNotEmpty()) {
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Text(
                        stringResource(R.string.exams_build_from_deck),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    deckChoices.take(6).forEach { (deckId, title) ->
                        KnowlySecondaryButton(
                            text = stringResource(
                                R.string.exams_build_deck,
                                title,
                            ),
                            onClick = {
                                scope.launch {
                                    val ok = try {
                                        val deck = repository.deck(
                                            profile,
                                            deckId,
                                        )
                                        val now =
                                            System.currentTimeMillis()
                                        val built = deck?.let {
                                            buildExamFromDeck(
                                                deck = it,
                                                count = 20,
                                                seed = (now and
                                                    0x7fffffff).toInt(),
                                                examId = "exam-" +
                                                    UUID.randomUUID(),
                                                nowMs = now,
                                            )
                                        }
                                        built != null &&
                                            repository.saveExam(
                                                profile,
                                                built,
                                            )
                                    } catch (
                                        e: CancellationException
                                    ) {
                                        throw e
                                    } catch (e: Exception) {
                                        false
                                    }
                                    onMessage(ok)
                                    if (ok) reload++
                                }
                            },
                            fillWidth = false,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                    }
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
            }
        }
        val loaded = rows
        when {
            loaded == null -> item {
                Text(
                    stringResource(R.string.shell_loading),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            loaded.isEmpty() -> item {
                KnowlyEmptyState(
                    title = stringResource(R.string.exams_empty_title),
                    body = stringResource(R.string.exams_empty_body),
                    actionText = if (isDemo) {
                        null
                    } else {
                        stringResource(R.string.exams_import)
                    },
                    onAction = if (isDemo) null else onImport,
                )
            }
            else -> items(loaded, key = { it.exam.id }) { row ->
                val exam = row.exam
                val best = examBestPercentage(exam, row.attempts)
                KnowlyCard {
                    Column {
                        Text(
                            exam.title,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(
                                R.string.exams_meta,
                                exam.subject,
                                exam.questions.size,
                                exam.sections.size,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                        ) {
                            exam.timeLimitMinutes?.let { minutes ->
                                KnowlyChip(
                                    stringResource(
                                        R.string.exams_minutes,
                                        minutes.roundToInt(),
                                    ),
                                )
                            }
                            KnowlyChip(
                                stringResource(
                                    R.string.exams_attempts,
                                    row.attempts.size,
                                ),
                            )
                            if (best != null) {
                                KnowlyChip(
                                    stringResource(
                                        R.string.exams_best,
                                        best.roundToInt(),
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.height(KnowlySpacing.Sm))
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                        ) {
                            KnowlyPrimaryButton(
                                text = stringResource(R.string.exams_sit),
                                onClick = { onOpenExam(exam.id) },
                                fillWidth = false,
                            )
                            KnowlySecondaryButton(
                                text = stringResource(R.string.exams_print),
                                onClick = { onPrint(exam.id) },
                                fillWidth = false,
                            )
                            if (!isDemo) {
                                if (confirmDeleteId == exam.id) {
                                    KnowlySecondaryButton(
                                        text = stringResource(
                                            R.string.exams_delete_confirm,
                                        ),
                                        onClick = {
                                            scope.launch {
                                                val ok = try {
                                                    repository.deleteExam(
                                                        profile,
                                                        exam.id,
                                                    )
                                                } catch (
                                                    e: CancellationException
                                                ) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    false
                                                }
                                                confirmDeleteId = null
                                                onMessage(ok)
                                                if (ok) reload++
                                            }
                                        },
                                        fillWidth = false,
                                    )
                                } else {
                                    KnowlySecondaryButton(
                                        text = stringResource(
                                            R.string.exams_delete,
                                        ),
                                        onClick = {
                                            confirmDeleteId = exam.id
                                        },
                                        fillWidth = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One sitting: owns [ExamSittingState] and the 1s clock tick, and
 * persists the attempt on submit and on every rubric self-mark
 * (upsert by attempt id, fingerprint-checked by the repository).
 */
@Composable
internal fun ExamPaperHostScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    examId: String,
    languageTag: String,
    onDone: () -> Unit,
    onMessage: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var sitting by remember(profile, examId) {
        mutableStateOf<ExamSittingState?>(null)
    }
    var missing by remember(profile, examId) { mutableStateOf(false) }
    var nowMs by remember(profile, examId) {
        mutableLongStateOf(System.currentTimeMillis())
    }

    LaunchedEffect(profile, examId) {
        try {
            val exam = repository.exam(profile, examId)
            if (exam == null) {
                missing = true
            } else {
                val now = System.currentTimeMillis()
                nowMs = now
                sitting = ExamSittingState(
                    exam = exam,
                    seed = (now and 0x7fffffff).toInt(),
                    startedAt = now,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            missing = true
        }
    }
    LaunchedEffect(profile, examId) {
        while (true) {
            delay(1_000)
            nowMs = System.currentTimeMillis()
        }
    }

    fun persist(state: ExamSittingState) {
        val attempt = state.submitted ?: return
        scope.launch {
            val ok = try {
                repository.recordExamAttempt(profile, attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (!ok) onMessage(false)
        }
    }

    val state = sitting
    when {
        missing -> Column(
            Modifier.fillMaxSize().padding(KnowlySpacing.GutterCompact),
        ) {
            KnowlyEmptyState(
                title = stringResource(R.string.exams_missing_title),
                body = stringResource(R.string.exams_missing_body),
                actionText = stringResource(R.string.exams_back),
                onAction = onDone,
            )
        }
        state == null -> Column(
            Modifier.fillMaxSize().padding(KnowlySpacing.GutterCompact),
        ) {
            Text(
                stringResource(R.string.shell_loading),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        else -> ExamPaperScreen(
            state = state,
            nowMs = nowMs,
            onAnswer = { questionId, given ->
                sitting = state.answer(questionId, given)
            },
            onFlag = { questionId ->
                sitting = state.toggleFlag(questionId)
            },
            onSubmit = {
                val next = state.submit(
                    System.currentTimeMillis(),
                    "attempt-${UUID.randomUUID()}",
                )
                sitting = next
                persist(next)
            },
            onSelfMark = { questionId, fraction ->
                val next = state.selfMark(questionId, fraction)
                sitting = next
                if (!next.reviewStale) persist(next)
            },
            onRetake = {
                val now = System.currentTimeMillis()
                nowMs = now
                sitting = state.retake(now, (now and 0x7fffffff).toInt())
            },
            onDone = onDone,
            strings = if (languageTag.startsWith("fil")) {
                ExamPaperStrings.Filipino
            } else {
                ExamPaperStrings.English
            },
        )
    }
}
