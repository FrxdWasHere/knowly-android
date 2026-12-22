package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.AssessmentId
import io.github.frxdwashere.knowly.core.model.AssessmentResult
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseProgress
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.LessonProgress
import io.github.frxdwashere.knowly.core.model.ModuleProgress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionStat
import io.github.frxdwashere.knowly.core.model.ReadingStatus
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.StudyModule

/**
 * Pure reading/checkpoint progress transitions for courses and standalone
 * modules. The repository persists the returned value; nothing here reads
 * a clock — callers pass [nowMs]. Transitions are monotone where the web
 * model is: readFraction only grows, completed never un-completes by
 * reopening, question stats only accumulate.
 */

private fun clampFraction(value: Double?): Double? =
    value?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)

private fun grownFraction(current: Double?, next: Double?): Double? {
    val clamped = clampFraction(next) ?: return current
    return maxOf(current ?: 0.0, clamped)
}

fun LessonProgress.opened(nowMs: Long): LessonProgress = copy(
    status = if (status == ReadingStatus.COMPLETED) status else ReadingStatus.IN_PROGRESS,
    openedAtMs = openedAtMs ?: nowMs,
)

fun LessonProgress.readTo(fraction: Double, nowMs: Long): LessonProgress =
    opened(nowMs).copy(readFraction = grownFraction(readFraction, fraction))

fun LessonProgress.completed(nowMs: Long): LessonProgress = copy(
    status = ReadingStatus.COMPLETED,
    openedAtMs = openedAtMs ?: nowMs,
    completedAtMs = completedAtMs ?: nowMs,
    readFraction = 1.0,
)

fun LessonProgress.withBookmark(blockId: String, bookmarked: Boolean): LessonProgress =
    copy(
        bookmarks = if (bookmarked) {
            if (blockId in bookmarks) bookmarks else bookmarks + blockId
        } else {
            bookmarks - blockId
        },
    )

private fun QuestionStat.recorded(correct: Boolean, nowMs: Long): QuestionStat = copy(
    attempts = attempts + 1,
    correct = this.correct + if (correct) 1 else 0,
    lastAnsweredAtMs = maxOf(lastAnsweredAtMs, nowMs),
)

fun CourseProgress.lesson(lessonId: LessonId): LessonProgress =
    lessons[lessonId] ?: LessonProgress()

fun CourseProgress.withLesson(
    lessonId: LessonId,
    nowMs: Long,
    update: (LessonProgress) -> LessonProgress,
): CourseProgress = copy(
    startedAtMs = if (startedAtMs > 0L) startedAtMs else nowMs,
    lastStudiedAtMs = maxOf(lastStudiedAtMs ?: 0L, nowMs),
    lessons = lessons + (lessonId to update(lesson(lessonId))),
)

/**
 * Record one checkpoint answer inside a lesson: question stat plus the
 * checkpoint SRS card the scheduler produced ([updatedSrs] null leaves
 * any existing card untouched).
 */
fun CourseProgress.recordCheckpoint(
    lessonId: LessonId,
    questionId: QuestionId,
    correct: Boolean,
    updatedSrs: SrsCard?,
    nowMs: Long,
): CourseProgress {
    val withStat = copy(
        questionStats = questionStats + (
            questionId to (questionStats[questionId] ?: QuestionStat())
                .recorded(correct, nowMs)
            ),
    )
    return withStat.withLesson(lessonId, nowMs) { lesson ->
        val opened = lesson.opened(nowMs)
        if (updatedSrs == null) {
            opened
        } else {
            opened.copy(srs = opened.srs + (questionId to updatedSrs))
        }
    }
}

/** Record an assessment-question answer (stat only; no lesson SRS). */
fun CourseProgress.recordAssessmentAnswer(
    questionId: QuestionId,
    correct: Boolean,
    nowMs: Long,
): CourseProgress = copy(
    startedAtMs = if (startedAtMs > 0L) startedAtMs else nowMs,
    lastStudiedAtMs = maxOf(lastStudiedAtMs ?: 0L, nowMs),
    questionStats = questionStats + (
        questionId to (questionStats[questionId] ?: QuestionStat())
            .recorded(correct, nowMs)
        ),
)

fun CourseProgress.withAssessmentResult(result: AssessmentResult): CourseProgress = copy(
    lastStudiedAtMs = maxOf(lastStudiedAtMs ?: 0L, result.createdAtMs),
    assessments = assessments + (
        result.assessmentId to (assessments[result.assessmentId].orEmpty() + result)
        ),
)

/** Best percentage recorded for [assessmentId], or null if never taken. */
fun CourseProgress.bestPercentage(assessmentId: AssessmentId): Double? =
    assessments[assessmentId]?.maxOfOrNull { it.percentage }

/**
 * Course completion 0–1: completed lessons count whole, in-progress
 * lessons count their readFraction (web courseStats rule).
 */
fun courseCompletion(course: Course, progress: CourseProgress?): Double {
    val lessons = course.lessons
    if (lessons.isEmpty()) return 0.0
    val earned = lessons.sumOf { lesson ->
        val state = progress?.lessons?.get(lesson.id)
        when (state?.status) {
            ReadingStatus.COMPLETED -> 1.0
            ReadingStatus.IN_PROGRESS -> clampFraction(state.readFraction) ?: 0.0
            else -> 0.0
        }
    }
    return (earned / lessons.size).coerceIn(0.0, 1.0)
}

fun ModuleProgress.opened(nowMs: Long): ModuleProgress = copy(
    status = if (status == ReadingStatus.COMPLETED) status else ReadingStatus.IN_PROGRESS,
    openedAtMs = if (openedAtMs > 0L) openedAtMs else nowMs,
)

fun ModuleProgress.readTo(fraction: Double, nowMs: Long): ModuleProgress =
    opened(nowMs).copy(readFraction = grownFraction(readFraction, fraction))

fun ModuleProgress.completed(nowMs: Long): ModuleProgress = copy(
    status = ReadingStatus.COMPLETED,
    openedAtMs = if (openedAtMs > 0L) openedAtMs else nowMs,
    completedAtMs = completedAtMs ?: nowMs,
    readFraction = 1.0,
)

fun ModuleProgress.withBookmark(blockId: String, bookmarked: Boolean): ModuleProgress =
    copy(
        bookmarks = if (bookmarked) {
            if (blockId in bookmarks) bookmarks else bookmarks + blockId
        } else {
            bookmarks - blockId
        },
    )

/**
 * Record one module checkpoint answer: question stat plus the
 * checkpoint SRS card the scheduler produced ([updatedSrs] null
 * leaves any existing card untouched). Exam-grade checkpoint
 * questions commit through here exactly like the original nine.
 */
fun ModuleProgress.recordCheckpoint(
    questionId: QuestionId,
    correct: Boolean,
    nowMs: Long,
    updatedSrs: SrsCard? = null,
): ModuleProgress = opened(nowMs).copy(
    questionStats = questionStats + (
        questionId to (questionStats[questionId] ?: QuestionStat())
            .recorded(correct, nowMs)
        ),
    srs = if (updatedSrs == null) {
        srs
    } else {
        srs + (questionId to updatedSrs)
    },
)

/** Module completion 0–1 (completed = 1, else readFraction). */
fun moduleCompletion(module: StudyModule, progress: ModuleProgress?): Double {
    if (progress == null) return 0.0
    return when (progress.status) {
        ReadingStatus.COMPLETED -> 1.0
        ReadingStatus.IN_PROGRESS -> clampFraction(progress.readFraction) ?: 0.0
        ReadingStatus.NOT_STARTED -> 0.0
    }
}
