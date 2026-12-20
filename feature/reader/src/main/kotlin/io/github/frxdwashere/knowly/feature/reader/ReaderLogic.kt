package io.github.frxdwashere.knowly.feature.reader

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.Course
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

/** Human-readable correct answer for feedback/review (never re-parsed). */
fun correctAnswerText(question: Question): String = when (question.type) {
    QuestionType.MULTIPLE_SELECT -> question.correctOptions.joinToString(", ")
    QuestionType.ORDERING -> question.items.joinToString(" → ")
    QuestionType.WORD_BANK -> question.blanks.joinToString(", ")
    QuestionType.MATCHING -> question.pairs.joinToString("; ") {
        "${it.left} → ${it.right}"
    }
    else -> question.answer
}

/** Human-readable form of what the learner answered (assessment review). */
fun draftAnswerText(question: Question, draft: AnswerDraft): String? =
    when (question.type) {
        QuestionType.MULTIPLE_CHOICE, QuestionType.TRUE_FALSE,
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
    val score: Int,
    val total: Int,
    val percentage: Double,
    val passed: Boolean,
    /** Per-question correctness, in assessment order. */
    val correctByIndex: List<Boolean>,
)

/**
 * Grade a whole assessment. Unanswered/incomplete drafts grade wrong
 * (fail-closed, matching domain grading); there is no partial credit.
 */
fun gradeAssessment(
    assessment: Assessment,
    drafts: List<AnswerDraft>,
): AssessmentOutcome {
    val correct = assessment.questions.mapIndexed { index, question ->
        val submission = drafts.getOrNull(index)?.submission(question)
        submission != null && grade(question, submission).correct
    }
    val score = correct.count { it }
    val total = assessment.questions.size
    val percentage = if (total == 0) 0.0 else score * 100.0 / total
    return AssessmentOutcome(
        score = score,
        total = total,
        percentage = percentage,
        passed = total > 0 && percentage >= assessment.passingScore,
        correctByIndex = correct,
    )
}

/** Questions with no complete draft (submit-confirmation count). */
fun unansweredCount(assessment: Assessment, drafts: List<AnswerDraft>): Int =
    assessment.questions.indices.count { index ->
        drafts.getOrNull(index)?.isReady(assessment.questions[index]) != true
    }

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
