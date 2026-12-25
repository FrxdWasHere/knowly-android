package io.github.frxdwashere.knowly.feature.reader

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.domain.exactMarks
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.domain.gradeExamQuestionFraction
import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.CheatSection
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.data.library.StructuredSearchHit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure reader logic: navigation destinations, checkpoint drafts,
 * assessment scoring, chart geometry and scroll progress. Everything
 * here is deterministic and unit-tested; Compose screens only render it
 * and ViewModels only persist its outcomes through the repository.
 */

// ------------------------------------------------------------ destinations

/** Where a reader navigation action lands. Ids are opaque wire ids. */
sealed interface ReaderDestination {
    data object Library : ReaderDestination
    data class CourseDetail(val courseId: String) : ReaderDestination
    data class Lesson(
        val courseId: String,
        val lessonId: String,
        val focusBlockId: String? = null,
    ) : ReaderDestination

    data class Module(
        val moduleId: String,
        val focusBlockId: String? = null,
    ) : ReaderDestination

    data class CheatSheet(val sheetId: String) : ReaderDestination
    data class Assessment(val courseId: String, val assessmentId: String) :
        ReaderDestination
}

/**
 * Route a structured search hit. Block hits are ambiguous in the hit
 * itself (the entity id is a course *or* module id and no lesson id is
 * carried), so they return null here and must be resolved against the
 * loaded course/module via [blockDestination].
 */
fun destinationForHit(hit: StructuredSearchHit): ReaderDestination? =
    when (hit.entityKind) {
        "course" -> ReaderDestination.CourseDetail(hit.entityId)
        "module" -> ReaderDestination.Module(hit.entityId)
        "lesson" -> hit.childId?.let {
            ReaderDestination.Lesson(hit.entityId, it)
        }
        "cheat-sheet" -> ReaderDestination.CheatSheet(hit.entityId)
        else -> null
    }

/**
 * Resolve a block search hit once the owning course/module is loaded:
 * the lesson containing the block (focused on it), or the module reader.
 */
fun blockDestination(
    course: Course?,
    module: StudyModule?,
    blockId: String,
): ReaderDestination? {
    if (course != null) {
        val lesson = course.lessons.firstOrNull { lesson ->
            lesson.blocks.any { it.id.value == blockId }
        }
        return if (lesson != null) {
            ReaderDestination.Lesson(course.id.value, lesson.id.value, blockId)
        } else {
            ReaderDestination.CourseDetail(course.id.value)
        }
    }
    if (module != null) return ReaderDestination.Module(module.id.value, blockId)
    return null
}

// ------------------------------------------------------------ checkpoints

/**
 * In-progress answer for one question, shared by inline checkpoints and
 * assessments. Only the fields relevant to the question type are used.
 */
data class AnswerDraft(
    val text: String = "",
    val selected: Set<String> = emptySet(),
    /** Ordering: current order. Word-bank: chosen word per blank ("" = empty). */
    val sequence: List<String> = emptyList(),
    /** Matching: left -> chosen right. */
    val pairs: Map<String, String> = emptyMap(),
    /** Flashcard: answer revealed. */
    val revealed: Boolean = false,
    /** Flashcard self-grade once chosen. */
    val selfGrade: Boolean? = null,
)

/** Fresh draft for a presented question (ordering starts as presented). */
fun draftFor(presented: PresentedQuestion): AnswerDraft =
    when (presented.question.type) {
        QuestionType.ORDERING -> AnswerDraft(sequence = presented.items)
        QuestionType.WORD_BANK -> AnswerDraft(
            sequence = List(presented.question.blanks.size) { "" },
        )
        else -> AnswerDraft()
    }

/** Whether the draft is complete enough to check/submit. */
fun AnswerDraft.isReady(question: Question): Boolean = when (question.type) {
    QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE,
    QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER,
    -> text.isNotBlank()
    QuestionType.MULTIPLE_SELECT -> selected.isNotEmpty()
    QuestionType.ORDERING -> sequence.size == question.items.size &&
        sequence.isNotEmpty()
    QuestionType.WORD_BANK -> sequence.size == question.blanks.size &&
        sequence.all { it.isNotBlank() }
    QuestionType.MATCHING -> question.pairs.isNotEmpty() &&
        question.pairs.all { pairs[it.left]?.isNotBlank() == true }
    QuestionType.FLASHCARD -> selfGrade != null
}

/** Structured submission for grading; null when the draft is incomplete. */
fun AnswerDraft.submission(question: Question): AnswerSubmission? {
    if (!isReady(question)) return null
    return when (question.type) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE,
        QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER,
        -> AnswerSubmission.Text(text.trim())
        QuestionType.MULTIPLE_SELECT ->
            AnswerSubmission.Selection(selected.toList())
        QuestionType.ORDERING, QuestionType.WORD_BANK ->
            AnswerSubmission.Sequence(sequence)
        QuestionType.MATCHING -> AnswerSubmission.Pairs(
            question.pairs.map { MatchPair(it.left, pairs.getValue(it.left)) },
        )
        QuestionType.FLASHCARD ->
            AnswerSubmission.SelfGrade(selfGrade == true)
    }
}

/**
 * Human-readable correct answer for feedback/review (never
 * re-parsed). True/false reads the caller's localized
 * [trueLabel]/[falseLabel], never the lowercase wire values
 * `true`/`false` (QA SS-D3 residual on the reader surface).
 */
fun correctAnswerText(
    question: Question, trueLabel: String, falseLabel: String,
): String = when (question.type) {
    QuestionType.TRUE_FALSE -> when (question.answer.trim().lowercase()) {
        "true" -> trueLabel
        "false" -> falseLabel
        else -> question.answer
    }
    QuestionType.MULTIPLE_SELECT -> question.correctOptions.joinToString(", ")
    QuestionType.ORDERING -> question.items.joinToString(" → ")
    QuestionType.WORD_BANK -> question.blanks.joinToString(", ")
    QuestionType.MATCHING -> question.pairs.joinToString("; ") {
        "${it.left} → ${it.right}"
    }
    else -> question.answer
}

/** Human-readable form of what the learner answered (assessment review). */
fun draftAnswerText(
    question: Question, draft: AnswerDraft,
    trueLabel: String, falseLabel: String,
): String? =
    when (question.type) {
        QuestionType.TRUE_FALSE -> when (draft.text.trim().lowercase()) {
            "true" -> trueLabel
            "false" -> falseLabel
            else -> draft.text.trim().takeIf { it.isNotEmpty() }
        }
        QuestionType.MULTIPLE_CHOICE,
        QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER,
        -> draft.text.trim().takeIf { it.isNotEmpty() }
        QuestionType.MULTIPLE_SELECT ->
            draft.selected.joinToString(", ").takeIf { it.isNotEmpty() }
        QuestionType.ORDERING ->
            draft.sequence.joinToString(" → ").takeIf { it.isNotEmpty() }
        QuestionType.WORD_BANK -> draft.sequence
            .joinToString(", ") { it.ifBlank { "…" } }
            .takeIf { draft.sequence.any { word -> word.isNotBlank() } }
        QuestionType.MATCHING -> question.pairs.mapNotNull { pair ->
            draft.pairs[pair.left]?.takeIf { it.isNotBlank() }
                ?.let { "${pair.left} → $it" }
        }.joinToString("; ").takeIf { it.isNotEmpty() }
        QuestionType.FLASHCARD -> when (draft.selfGrade) {
            true -> "✓"
            false -> "✗"
            null -> null
        }
    }

/** Move the item at [index] by [delta] (ordering controls). */
fun List<String>.moved(index: Int, delta: Int): List<String> {
    val target = index + delta
    if (index !in indices || target !in indices) return this
    val copy = toMutableList()
    val item = copy.removeAt(index)
    copy.add(target, item)
    return copy
}

// ------------------------------------------------------------ assessment

/** Outcome of a submitted assessment attempt. */
data class AssessmentOutcome(
    /** Items at/above half marks (legacy count for display/tests). */
    val score: Int,
    /** Total items sat (regular + exam-grade). */
    val total: Int,
    val percentage: Double,
    val passed: Boolean,
    /** Per-question correctness (>= half marks), in sitting order. */
    val correctByIndex: List<Boolean>,
    /** Weighted marks earned (regular = 1, exam-grade = its points). */
    val earnedMarks: Double = score.toDouble(),
    val possibleMarks: Double = total.toDouble(),
    /** Earned fraction 0-1 per item, in sitting order. */
    val fractionByIndex: List<Double> = correctByIndex.map {
        if (it) 1.0 else 0.0
    },
)

/**
 * Whether an exam-grade item needs an honest self-mark after submit
 * before it can be graded. Flashcard self-grades inline (got/missed)
 * and a practical checklist auto-grades from ticked steps; short
 * response / essay (and a checklist-less practical) never auto-pass.
 */
fun examQuestionNeedsSelfMark(question: ExamQuestion): Boolean =
    when (question.type) {
        ExamQuestionType.SHORT_RESPONSE, ExamQuestionType.ESSAY -> true
        ExamQuestionType.PRACTICAL_TASK -> question.checklist.isEmpty()
        else -> false
    }

/** Earned fraction for one exam-grade assessment answer. */
fun gradeAssessmentExamQuestion(
    question: ExamQuestion,
    given: String,
    selfMarkFraction: Double? = null,
): Double {
    if (given.isBlank()) return 0.0
    if (question.type == ExamQuestionType.FLASHCARD) {
        return when (given.trim().lowercase()) {
            "got-it" -> 1.0
            else -> 0.0
        }
    }
    return gradeExamQuestionFraction(question, given, selfMarkFraction)
        .coerceIn(0.0, 1.0)
}

/**
 * Grade a whole assessment sitting: the regular nine-type questions
 * first (1 mark each, no partial credit), then the assessment's
 * preserved exam-grade pool sat directly (weighted by each item's
 * points, partial credit from the Proper Exam grader, self-marked
 * types only via [selfMarks]). Unanswered/incomplete drafts grade
 * wrong (fail-closed). Percentage/pass use weighted marks.
 */
fun gradeAssessment(
    assessment: Assessment,
    drafts: List<AnswerDraft>,
    examQuestions: List<ExamQuestion> = emptyList(),
    examAnswers: Map<String, String> = emptyMap(),
    selfMarks: Map<String, Double> = emptyMap(),
): AssessmentOutcome {
    val regularFractions = assessment.questions.mapIndexed { index, question ->
        val submission = drafts.getOrNull(index)?.submission(question)
        if (submission != null && grade(question, submission).correct) {
            1.0
        } else {
            0.0
        }
    }
    val examFractions = examQuestions.map { question ->
        gradeAssessmentExamQuestion(
            question,
            examAnswers[question.id] ?: "",
            selfMarks[question.id],
        )
    }
    val fractions = regularFractions + examFractions
    val earned = exactMarks(
        regularFractions.sum() + examQuestions.indices.sumOf { i ->
            examFractions[i] * examQuestions[i].points.coerceAtLeast(0.0)
        },
    )
    val possible = exactMarks(
        assessment.questions.size.toDouble() +
            examQuestions.sumOf { it.points.coerceAtLeast(0.0) },
    )
    val percentage = if (possible <= 0.0) 0.0 else earned * 100.0 / possible
    val correct = fractions.map { it >= 0.5 }
    return AssessmentOutcome(
        score = correct.count { it },
        total = fractions.size,
        percentage = percentage,
        passed = possible > 0.0 && percentage >= assessment.passingScore,
        correctByIndex = correct,
        earnedMarks = earned,
        possibleMarks = possible,
        fractionByIndex = fractions,
    )
}

/** Questions with no complete draft (submit-confirmation count). */
fun unansweredCount(
    assessment: Assessment,
    drafts: List<AnswerDraft>,
    examQuestions: List<ExamQuestion> = emptyList(),
    examAnswers: Map<String, String> = emptyMap(),
): Int =
    assessment.questions.indices.count { index ->
        drafts.getOrNull(index)?.isReady(assessment.questions[index]) != true
    } + examQuestions.count { examAnswers[it.id].isNullOrBlank() }

/** Remaining time for a timed assessment; null when untimed. */
fun remainingMs(
    timeLimitMinutes: Double?,
    startedAtMs: Long,
    nowMs: Long,
): Long? {
    val limit = timeLimitMinutes?.takeIf { it.isFinite() && it > 0 }
        ?: return null
    val deadline = startedAtMs + (limit * 60_000).toLong()
    return (deadline - nowMs).coerceAtLeast(0L)
}

/**
 * Sleep until the displayed countdown second next changes (or the
 * deadline itself, whichever is sooner), so the timer wakes once
 * per visible second instead of polling 4x/s. [formatCountdown]
 * rounds up, so the display flips when remaining crosses a whole
 * second boundary from above.
 */
fun countdownTickDelayMs(remainingMs: Long): Long {
    if (remainingMs <= 0L) return 0L
    val toNextDisplayedSecond = (remainingMs - 1L) % 1_000L + 1L
    return minOf(toNextDisplayedSecond, remainingMs)
}

/**
 * Cheat-sheet filter: a section whose title matches keeps all its
 * points; otherwise only matching points survive and empty sections
 * drop. Blank query returns [sections] itself (stable identity for
 * the lazy list). Pure so the screen can remember it per keystroke
 * instead of lowercasing every point on every recomposition.
 */
fun filterCheatSections(
    sections: List<CheatSection>,
    query: String,
): List<CheatSection> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return sections
    return sections.mapNotNull { section ->
        when {
            section.title.lowercase().contains(needle) -> section
            else -> section.copy(
                points = section.points.filter {
                    it.text.lowercase().contains(needle)
                },
            ).takeIf { it.points.isNotEmpty() }
        }
    }
}

/** `m:ss` / `h:mm:ss` countdown text. */
fun formatCountdown(remainingMs: Long): String {
    val totalSeconds = (remainingMs.coerceAtLeast(0L) + 999) / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

// ------------------------------------------------------------ progress

/**
 * Read fraction from a lazy list's scroll position: 0 at the top, 1 when
 * the last item is fully reachable. Content shorter than the viewport
 * counts as fully read.
 */
fun scrollReadFraction(
    firstVisibleIndex: Int,
    firstVisibleOffsetPx: Int,
    firstVisibleSizePx: Int,
    totalItems: Int,
    visibleItems: Int,
): Double {
    if (totalItems <= 0) return 0.0
    val maxFirst = totalItems - visibleItems.coerceAtLeast(1)
    if (maxFirst <= 0) return 1.0
    val within = if (firstVisibleSizePx > 0) {
        (firstVisibleOffsetPx.toDouble() / firstVisibleSizePx)
            .coerceIn(0.0, 1.0)
    } else {
        0.0
    }
    return ((firstVisibleIndex + within) / maxFirst).coerceIn(0.0, 1.0)
}

/**
 * Scroll read fraction snapped down to whole-percent steps (1.0 kept
 * exact). The raw fraction changes on every scroll pixel, and each
 * change used to write ViewModel progress state and recompose the
 * whole reader screen — visible blocks included — at scroll frame
 * rate. Display is whole-percent ([percentOf]), so finer steps buy
 * nothing visible; snapping caps a full-lesson scroll at ~100 state
 * writes instead of ~1000. NaN/non-finite reads as 0.
 */
fun quantizeReadFraction(fraction: Double): Double {
    if (!fraction.isFinite()) return 0.0
    val clamped = fraction.coerceIn(0.0, 1.0)
    if (clamped >= 1.0) return 1.0
    return (clamped * 100).toInt() / 100.0
}

/** Percent for display: rounded, clamped 0–100, NaN-safe. */
fun percentOf(fraction: Double): Int =
    if (!fraction.isFinite()) {
        0
    } else {
        (fraction.coerceIn(0.0, 1.0) * 100).roundToInt()
    }

// ------------------------------------------------------------ charts

/** One chart datum with its share of the largest absolute value. */
data class ChartDatum(
    val label: String,
    val value: Double,
    /** |value| / max|value| in 0–1 (bar length / line height). */
    val fractionOfMax: Double,
    /** value / sum of positive values in 0–1 (pie share). */
    val shareOfTotal: Double,
)

/**
 * Normalise authored chart labels/values. Mismatched lengths pair up to
 * the shorter side (extra values keep a generated label only when labels
 * are absent entirely); non-finite values are dropped, never drawn.
 */
fun chartData(labels: List<String>, values: List<Double>): List<ChartDatum> {
    val finite = values.filter { it.isFinite() }
    if (finite.isEmpty()) return emptyList()
    val maxAbs = finite.maxOf { abs(it) }
    val positiveTotal = finite.filter { it > 0 }.sum()
    return finite.mapIndexed { index, value ->
        ChartDatum(
            label = labels.getOrNull(index)?.takeIf { it.isNotBlank() }
                ?: (index + 1).toString(),
            value = value,
            fractionOfMax = if (maxAbs == 0.0) 0.0 else abs(value) / maxAbs,
            shareOfTotal = if (positiveTotal == 0.0 || value <= 0) {
                0.0
            } else {
                value / positiveTotal
            },
        )
    }
}

/** Compact value text: integers without decimals, unit appended. */
fun formatChartValue(value: Double, unit: String?): String {
    val number = if (value == value.roundToInt().toDouble() &&
        abs(value) < 1_000_000
    ) {
        value.roundToInt().toString()
    } else {
        "%.2f".format(value).trimEnd('0').trimEnd('.')
    }
    return if (unit.isNullOrBlank()) number else "$number $unit"
}

// ------------------------------------------------------------ blocks

/**
 * Whether a block has anything displayable. Empty/damaged blocks render
 * an honest labelled note (raw content preserved on export) instead of
 * a blank gap or invented content.
 */
fun ContentBlock.hasDisplayableContent(): Boolean = when (type) {
    null -> true // unknown blocks always render their labelled fallback
    BlockType.DIVIDER -> true
    BlockType.MARKDOWN, BlockType.CALLOUT, BlockType.EXAMPLE ->
        !markdown.isNullOrBlank() || !title.isNullOrBlank()
    BlockType.IMAGE -> !url.isNullOrBlank()
    BlockType.CHECKPOINT -> questionId != null
    BlockType.ACTIVITY -> deckId != null || !markdown.isNullOrBlank()
    else -> data != null
}

/** Estimated minutes as a whole number for display, or null. */
fun wholeMinutes(minutes: Double?): Int? =
    minutes?.takeIf { it.isFinite() && it > 0 }?.roundToInt()?.coerceAtLeast(1)

/**
 * Per-pool-slot availability for word-bank chips: a slot is usable
 * while fewer copies of its word are placed than the pool holds.
 * One counting pass each for pool/placed — the chip loop previously
 * ran two count{} scans per chip (O(pool x (pool + sequence)) on
 * every recomposition, i.e. every tap).
 */
fun wordBankAvailability(
    pool: List<String>,
    placed: List<String>,
): List<Boolean> {
    val poolCounts = pool.groupingBy { it }.eachCount()
    val placedCounts = placed.groupingBy { it }.eachCount()
    return pool.map { word ->
        (placedCounts[word] ?: 0) < (poolCounts[word] ?: 0)
    }
}
