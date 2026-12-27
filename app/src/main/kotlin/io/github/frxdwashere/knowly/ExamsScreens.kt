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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCard
import io.github.frxdwashere.knowly.core.designsystem.KnowlyCardVariant
import io.github.frxdwashere.knowly.core.designsystem.KnowlyChip
import io.github.frxdwashere.knowly.core.designsystem.KnowlyEmptyState
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPageHeader
import io.github.frxdwashere.knowly.core.designsystem.KnowlyPrimaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySecondaryButton
import io.github.frxdwashere.knowly.core.designsystem.KnowlySpacing
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.examBestPercentage
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.feature.studysystems.ExamSittingState
import io.github.frxdwashere.knowly.feature.studysystems.buildExamFromCourse
import io.github.frxdwashere.knowly.feature.studysystems.buildExamFromDeck
import io.github.frxdwashere.knowly.feature.studysystems.buildExamFromModule
import io.github.frxdwashere.knowly.feature.studysystems.buildSampleExam
import io.github.frxdwashere.knowly.feature.studysystems.buildSampleExamAttempts
import io.github.frxdwashere.knowly.feature.studysystems.buildSampleExams
import io.github.frxdwashere.knowly.feature.studysystems.ui.ExamPaperScreen
import io.github.frxdwashere.knowly.feature.studysystems.ui.ExamPaperStrings
import io.github.frxdwashere.knowly.feature.studysystems.ui.StudySurface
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
 * seeded exactly once with the sample paper plus one practice
 * exam per demo deck (web `1f31f7c` seeded sample exams, in
 * Android terms) and a few completed sittings, and can sit them,
 * but never imports, exports, or deletes.
 */

/**
 * Seed sites in this file, salted apart for the DEMO profile so
 * build / paper / practice / daily-review (and each retake) do
 * not all deal the same presentation shuffle of a shared pool.
 */
internal enum class ExamSeedSite {
    BUILD, PAPER, PAPER_RETAKE, PRACTICE, PRACTICE_RETAKE,
    DAILY_REVIEW, DAILY_REVIEW_RETAKE,
}

/**
 * Exam seed via [sittingSeed] (Wave2Screens): DEMO gets the fixed
 * DEMO_SITTING_SEED, salted per [site], so the crawl's
 * exam-paper frames deal identical option/matching order every
 * run. Those frames were already near-stable in qa-baselines
 * reports (never `changed`; <=0.14% diff, countdown digits), so
 * this pin is for uniformity with the Wave2 surfaces, not a
 * known-noisy fix. Real profiles are bit-identical to the old
 * sites: the masked wall clock is passed as `nowMs`, so
 * [sittingSeed]'s real branch returns exactly
 * `(nowMs and 0x7fffffff).toInt()` and no site salt applies.
 */
internal fun examSeed(
    profile: AppProfile,
    site: ExamSeedSite,
    nowMs: Long,
): Int {
    val base = sittingSeed(
        profile,
        StudySurface.EXAM,
        nowMs = nowMs and 0x7fffffff,
    )
    return if (profile == AppProfile.DEMO) {
        // Golden-ratio salt per site, as in sittingSeed itself.
        base xor (site.ordinal * -1640531527)
    } else {
        base
    }
}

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
    /** Forge an Exam prefilled from a course/module/deck source. */
    onForgeExam: (
        kind: String,
        id: String,
        title: String,
        subject: String,
    ) -> Unit = { _, _, _, _ -> },
    onMessage: (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var rows by remember(profile) { mutableStateOf<List<ExamRow>?>(null) }
    var reload by remember(profile) { mutableStateOf(0) }
    var confirmDeleteId by remember(profile) { mutableStateOf<String?>(null) }
    var deckChoices by remember(profile) {
        mutableStateOf<List<Triple<String, String, String>>>(emptyList())
    }
    var courseChoices by remember(profile) {
        mutableStateOf<List<Triple<String, String, String>>>(emptyList())
    }
    var moduleChoices by remember(profile) {
        mutableStateOf<List<Triple<String, String, String>>>(emptyList())
    }

    LaunchedEffect(profile, reload) {
        try {
            var exams = repository.exams(profile)
            if (isDemo && exams.none { it.id.startsWith("demo-exam-") }) {
                // Seed once: the sample paper (exam-grade types)
                // plus one practice exam per demo deck with a few
                // completed sittings (web seeded sample exams).
                // Existing demo installs with only the sample paper
                // gain the practice exams on next visit; attempts
                // bind by fingerprint like any stored paper.
                val now = System.currentTimeMillis()
                if (exams.isEmpty()) {
                    repository.saveExam(profile, buildSampleExam(now))
                }
                val demoDecks = repository.observeLibrary(profile)
                    .first().decks
                    .mapNotNull { repository.deck(profile, it.id.value) }
                val seeded = buildSampleExams(demoDecks, now)
                seeded.forEach { repository.saveExam(profile, it) }
                buildSampleExamAttempts(seeded, now).forEach {
                    repository.recordExamAttempt(profile, it)
                }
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
                    .filter { it.cardCount > 0 }
                    .map { Triple(it.id.value, it.title, it.subject) }
                val structured = repository.structuredLibrary(profile)
                courseChoices = structured.courses
                    .filterNot { it.archived }
                    .map { Triple(it.id.value, it.title, it.subject) }
                moduleChoices = structured.modules
                    .filterNot { it.archived }
                    .map { Triple(it.id.value, it.title, it.subject) }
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
        item(contentType = "header") {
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
                // Build-from entries (web Deck/Course/Module ->
                // Exam) with a Forge Exam button beside each:
                // build pools existing questions (incl. preserved
                // exam-grade), Forge prefills Prompt Forge with
                // this source selected.
                val buildSections = listOf(
                    Triple(
                        "deck",
                        R.string.exams_build_from_deck,
                        deckChoices,
                    ),
                    Triple(
                        "course",
                        R.string.exams_build_from_course,
                        courseChoices,
                    ),
                    Triple(
                        "module",
                        R.string.exams_build_from_module,
                        moduleChoices,
                    ),
                )
                for ((kind, headingRes, choices) in buildSections) {
                    if (choices.isEmpty()) continue
                    Spacer(Modifier.height(KnowlySpacing.Sm))
                    Text(
                        stringResource(headingRes),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Spacer(Modifier.height(KnowlySpacing.Xs))
                    choices.take(6).forEach { (sourceId, title, subject) ->
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(KnowlySpacing.Xs),
                        ) {
                            KnowlySecondaryButton(
                                text = stringResource(
                                    R.string.exams_build_deck,
                                    title,
                                ),
                                onClick = {
                                    scope.launch {
                                        val ok = try {
                                            buildAndSaveExamFrom(
                                                repository = repository,
                                                profile = profile,
                                                kind = kind,
                                                sourceId = sourceId,
                                            ) != null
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
                            KnowlySecondaryButton(
                                text = stringResource(
                                    R.string.exams_forge_exam,
                                ),
                                onClick = {
                                    onForgeExam(
                                        kind,
                                        sourceId,
                                        title,
                                        subject,
                                    )
                                },
                                fillWidth = false,
                            )
                        }
                        Spacer(Modifier.height(KnowlySpacing.Xs))
                    }
                }
                Spacer(Modifier.height(KnowlySpacing.Sm))
            }
        }
        val loaded = rows
        when {
            loaded == null -> item(contentType = "loading") {
                Text(
                    stringResource(R.string.shell_loading),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            loaded.isEmpty() -> item(contentType = "empty") {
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
            else -> items(
                loaded,
                key = { it.exam.id },
                contentType = { "exam-row" },
            ) { row ->
                val exam = row.exam
                val best = examBestPercentage(exam, row.attempts)
                // List row: Flat, no per-item shadow layer while scrolling.
                KnowlyCard(variant = KnowlyCardVariant.Flat) {
                    Column {
                        Text(
                            exam.title,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(
                                R.string.exams_meta,
                                exam.subject,
                                pluralStringResource(
                                    R.plurals.exams_count_questions,
                                    exam.questions.size, exam.questions.size,
                                ),
                                pluralStringResource(
                                    R.plurals.exams_count_sections,
                                    exam.sections.size, exam.sections.size,
                                ),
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
                                pluralStringResource(
                                    R.plurals.exams_attempts,
                                    row.attempts.size, row.attempts.size,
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
 * Build a Proper Exam from a deck/course/module and save it,
 * pooling preserved exam-grade questions alongside the nine-type
 * pool. Returns the new exam id, or null when the source is
 * missing/empty or the save was refused. Shared by the Exams list
 * and the reader course/module Exam buttons.
 */
internal suspend fun buildAndSaveExamFrom(
    repository: KnowlyRepository,
    profile: AppProfile,
    kind: String,
    sourceId: String,
): String? {
    val now = System.currentTimeMillis()
    val seed = examSeed(profile, ExamSeedSite.BUILD, now)
    val examId = "exam-" + UUID.randomUUID()
    val built = when (kind) {
        "deck" -> {
            // Wider deckPool() seam: title/subject, native pool,
            // and preserved half from one snapshot.
            val pool = repository.deckPool(profile, sourceId)
                ?: return null
            val deck = pool.deck
            val preserved = pool.questions
                .mapNotNull { it.preserved }
            buildExamFromDeck(
                deck = deck,
                count = 20,
                seed = seed,
                examId = examId,
                nowMs = now,
                examGradePool = preserved,
            )
        }
        "course" -> {
            val course = repository.course(
                profile,
                CourseId(sourceId),
            ) ?: return null
            val lessonIds = course.lessons.map { it.id.value }.toSet()
            val assessmentIds = course.assessments
                .map { it.id.value }.toSet()
            val preserved = repository.preservedExamQuestions(profile)
                .filter { entry ->
                    (entry.container == "lesson" &&
                        entry.containerId in lessonIds) ||
                        (entry.container == "assessment" &&
                            entry.containerId in assessmentIds)
                }
                .map { it.question }
            buildExamFromCourse(
                course = course,
                count = 30,
                seed = seed,
                examId = examId,
                nowMs = now,
                examGradePool = preserved,
            )
        }
        "module" -> {
            val module = repository.studyModule(
                profile,
                ModuleId(sourceId),
            ) ?: return null
            val preserved = repository.preservedExamQuestions(
                profile,
                container = "module",
                containerId = sourceId,
            ).map { it.question }
            buildExamFromModule(
                module = module,
                count = 20,
                seed = seed,
                examId = examId,
                nowMs = now,
                examGradePool = preserved,
            )
        }
        else -> null
    } ?: return null
    return if (repository.saveExam(profile, built)) built.id else null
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
    // Tick state is held, never read in this host's composition:
    // the paper reads it through the provider in its countdown /
    // expiry leaf composables only, so the 1s tick no longer
    // recomposes this host (and, via fresh lambdas, every visible
    // question item) each second.
    val nowMsState = remember(profile, examId) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    val nowMsProvider = remember(nowMsState) { { nowMsState.longValue } }

    LaunchedEffect(profile, examId) {
        try {
            val exam = repository.exam(profile, examId)
            if (exam == null) {
                missing = true
            } else {
                val now = System.currentTimeMillis()
                nowMsState.longValue = now
                sitting = ExamSittingState(
                    exam = exam,
                    seed = examSeed(profile, ExamSeedSite.PAPER, now),
                    startedAt = now,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            missing = true
        }
    }
    // Clock only ticks for a timed, unsubmitted paper: an untimed
    // sitting recomposing every second is pure battery/jank cost.
    val ticking = sitting?.let {
        it.exam.timeLimitMinutes != null && it.submitted == null
    } == true
    LaunchedEffect(profile, examId, ticking) {
        if (!ticking) return@LaunchedEffect
        while (true) {
            delay(1_000)
            nowMsState.longValue = System.currentTimeMillis()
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
            nowMsProvider = nowMsProvider,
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
                nowMsState.longValue = now
                sitting = state.retake(
                    now,
                    examSeed(profile, ExamSeedSite.PAPER_RETAKE, now),
                )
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

/**
 * Ephemeral exam-grade practice: preserved questions of one
 * container sat as a paper and graded in place. Nothing is saved
 * as a stored paper or attempt, so practice never pollutes the
 * Exams list or attempt history. Deck-container practice does
 * commit SRS/history/progress per question (29-type unification):
 * exam-grade cards are first-class study cards, not a side channel.
 */
@Composable
internal fun ExamPracticeHostScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    container: String,
    containerId: String,
    title: String,
    languageTag: String,
    onDone: () -> Unit,
) {
    var sitting by remember(profile, container, containerId) {
        mutableStateOf<ExamSittingState?>(null)
    }
    var missing by remember(profile, container, containerId) {
        mutableStateOf(false)
    }
    // Tick state is held, never read in this host's composition:
    // the paper reads it through the provider in its countdown /
    // expiry leaf composables only, so the 1s tick no longer
    // recomposes this host (and, via fresh lambdas, every visible
    // question item) each second.
    val nowMsState = remember(profile, container, containerId) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    val nowMsProvider = remember(nowMsState) { { nowMsState.longValue } }
    val scope = rememberCoroutineScope()
    // 29-type unification: deck practice commits SRS per question,
    // idempotent by attempt+question event id. Self-marked items
    // commit on their first self-mark only.
    val srsCommitted = remember(profile, container, containerId) {
        mutableSetOf<String>()
    }
    fun commitSrs(state: ExamSittingState, onlyQuestionId: String? = null) {
        if (container != "deck") return
        val attempt = state.submitted ?: return
        val questionsById = state.exam.questions.associateBy { it.id }
        scope.launch {
            val today = java.time.LocalDate.now()
            for (item in attempt.items) {
                if (onlyQuestionId != null && item.questionId != onlyQuestionId) {
                    continue
                }
                val question = questionsById[item.questionId] ?: continue
                if (item.given.isBlank()) continue // skip = blank, no SRS (#109)
                val isSelf = question.isSelfMarked
                if (onlyQuestionId == null && isSelf) continue
                val eventId = "exam-grade:${attempt.id}:${item.questionId}"
                if (!srsCommitted.add(eventId)) continue
                val correct = if (isSelf) {
                    item.possible > 0 && item.earned >= item.possible / 2
                } else {
                    item.correct
                }
                try {
                    repository.commitExamGradeAnswer(
                        profile = profile,
                        deckId = containerId,
                        question = question,
                        correct = correct,
                        grade = if (correct) {
                            io.github.frxdwashere.knowly.core.model.SrsGrade.GOOD
                        } else {
                            io.github.frxdwashere.knowly.core.model.SrsGrade.AGAIN
                        },
                        eventId = eventId,
                        nowMs = System.currentTimeMillis(),
                        todayKey = today.toString(),
                        yesterdayKey = today.minusDays(1).toString(),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    srsCommitted.remove(eventId)
                }
            }
        }
    }
    val practiceTitle = stringResource(R.string.exams_practice_title)
    val practiceInstructions =
        stringResource(R.string.exams_practice_instructions)

    LaunchedEffect(profile, container, containerId) {
        try {
            val preserved = repository.preservedExamQuestions(
                profile, container = container,
                containerId = containerId,
            ).map { it.question }
            if (preserved.isEmpty()) {
                missing = true
            } else {
                val now = System.currentTimeMillis()
                nowMsState.longValue = now
                // Direct paper, never buildExamFromQuestions: that
                // shuffles the pool and reassigns ids by position,
                // which would credit SRS to the wrong card.
                val exam = practiceExam(
                    title = title.ifBlank { practiceTitle },
                    subject = practiceTitle,
                    questions = preserved,
                    examId = "practice:$container:$containerId",
                    instructions = practiceInstructions,
                    nowMs = now,
                )
                sitting = ExamSittingState(
                    exam = exam,
                    seed = examSeed(profile, ExamSeedSite.PRACTICE, now),
                    startedAt = now,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            missing = true
        }
    }
    val ticking = sitting?.let {
        it.exam.timeLimitMinutes != null && it.submitted == null
    } == true
    LaunchedEffect(profile, container, containerId, ticking) {
        if (!ticking) return@LaunchedEffect
        while (true) {
            delay(1_000)
            nowMsState.longValue = System.currentTimeMillis()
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
            nowMsProvider = nowMsProvider,
            onAnswer = { questionId, given ->
                sitting = state.answer(questionId, given)
            },
            onFlag = { questionId ->
                sitting = state.toggleFlag(questionId)
            },
            onSubmit = {
                val next = state.submit(
                    System.currentTimeMillis(),
                    "practice-attempt-${UUID.randomUUID()}",
                )
                sitting = next
                commitSrs(next)
            },
            onSelfMark = { questionId, fraction ->
                val next = state.selfMark(questionId, fraction)
                sitting = next
                if (!next.reviewStale) commitSrs(next, questionId)
            },
            onRetake = {
                val now = System.currentTimeMillis()
                nowMsState.longValue = now
                sitting = state.retake(
                    now,
                    examSeed(profile, ExamSeedSite.PRACTICE_RETAKE, now),
                )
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


/** Ephemeral paper preserving question identity/order (SRS-safe). */
private fun practiceExam(
    title: String,
    subject: String,
    questions: List<ExamQuestion>,
    examId: String,
    instructions: String,
    nowMs: Long,
): Exam = Exam(
    id = examId,
    title = title.take(500),
    subject = subject.take(200),
    instructions = instructions,
    sections = listOf(
        ExamSection(id = "practice", title = "Section A", questions = questions),
    ),
    createdAt = nowMs,
    updatedAt = nowMs,
)

/**
 * Exam-grade half of a Daily Review sitting: the queue's preserved
 * deck questions (due + capped-new, across decks) sat as one paper,
 * each answer committing SRS/history/progress to its own deck.
 * Sitting ids are deck-scoped so identical question ids in two
 * decks cannot collide; the original question is what commits.
 */
@Composable
internal fun ExamReviewHostScreen(
    repository: KnowlyRepository,
    profile: AppProfile,
    items: List<ReviewItem>,
    title: String,
    languageTag: String,
    onDone: () -> Unit,
) {
    val examItems = remember(items) {
        items.filter { it.examQuestion != null }
    }
    val sittingIdToItem = remember(examItems) {
        examItems.associateBy { "${it.deckId}\u0000${it.questionId}" }
    }
    var sitting by remember(examItems) {
        val now = System.currentTimeMillis()
        mutableStateOf(
            ExamSittingState(
                exam = practiceExam(
                    title = title,
                    subject = title,
                    questions = examItems.map { item ->
                        item.examQuestion!!.copy(
                            id = "${item.deckId}\u0000${item.questionId}",
                        )
                    },
                    examId = "daily-review-exam-grade",
                    instructions = "",
                    nowMs = now,
                ),
                seed = examSeed(
                    profile, ExamSeedSite.DAILY_REVIEW, now,
                ),
                startedAt = now,
            ),
        )
    }
    // Tick state is held, never read in this host's composition:
    // the paper reads it through the provider in its countdown /
    // expiry leaf composables only, so the 1s tick no longer
    // recomposes this host (and, via fresh lambdas, every visible
    // question item) each second.
    val nowMsState = remember(examItems) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    val nowMsProvider = remember(nowMsState) { { nowMsState.longValue } }
    val scope = rememberCoroutineScope()
    val srsCommitted = remember(examItems) { mutableSetOf<String>() }
    fun commitSrs(state: ExamSittingState, onlyQuestionId: String? = null) {
        val attempt = state.submitted ?: return
        scope.launch {
            val today = java.time.LocalDate.now()
            for (item in attempt.items) {
                if (onlyQuestionId != null && item.questionId != onlyQuestionId) {
                    continue
                }
                val reviewItem = sittingIdToItem[item.questionId] ?: continue
                val question = reviewItem.examQuestion ?: continue
                if (item.given.isBlank()) continue // skip = blank (#109)
                val isSelf = question.isSelfMarked
                if (onlyQuestionId == null && isSelf) continue
                val eventId = "exam-grade:${attempt.id}:${item.questionId}"
                if (!srsCommitted.add(eventId)) continue
                val correct = if (isSelf) {
                    item.possible > 0 && item.earned >= item.possible / 2
                } else {
                    item.correct
                }
                try {
                    repository.commitExamGradeAnswer(
                        profile = profile,
                        deckId = reviewItem.deckId,
                        question = question,
                        correct = correct,
                        grade = if (correct) {
                            io.github.frxdwashere.knowly.core.model.SrsGrade.GOOD
                        } else {
                            io.github.frxdwashere.knowly.core.model.SrsGrade.AGAIN
                        },
                        eventId = eventId,
                        nowMs = System.currentTimeMillis(),
                        todayKey = today.toString(),
                        yesterdayKey = today.minusDays(1).toString(),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    srsCommitted.remove(eventId)
                }
            }
        }
    }
    val ticking = sitting.exam.timeLimitMinutes != null &&
        sitting.submitted == null
    LaunchedEffect(examItems, ticking) {
        if (!ticking) return@LaunchedEffect
        while (true) {
            delay(1_000)
            nowMsState.longValue = System.currentTimeMillis()
        }
    }
    val state = sitting
    ExamPaperScreen(
        state = state,
        nowMsProvider = nowMsProvider,
        onAnswer = { questionId, given ->
            sitting = state.answer(questionId, given)
        },
        onFlag = { questionId ->
            sitting = state.toggleFlag(questionId)
        },
        onSubmit = {
            val next = state.submit(
                System.currentTimeMillis(),
                "daily-review-attempt-${UUID.randomUUID()}",
            )
            sitting = next
            commitSrs(next)
        },
        onSelfMark = { questionId, fraction ->
            val next = state.selfMark(questionId, fraction)
            sitting = next
            if (!next.reviewStale) commitSrs(next, questionId)
        },
        onRetake = {
            val now = System.currentTimeMillis()
            nowMsState.longValue = now
            sitting = state.retake(
                now,
                examSeed(profile, ExamSeedSite.DAILY_REVIEW_RETAKE, now),
            )
        },
        onDone = onDone,
        strings = if (languageTag.startsWith("fil")) {
            ExamPaperStrings.Filipino
        } else {
            ExamPaperStrings.English
        },
    )
}
