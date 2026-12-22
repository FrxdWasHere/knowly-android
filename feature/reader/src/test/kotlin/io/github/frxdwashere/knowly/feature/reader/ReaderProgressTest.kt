package io.github.frxdwashere.knowly.feature.reader

import io.github.frxdwashere.knowly.core.domain.completed
import io.github.frxdwashere.knowly.core.domain.courseCompletion
import io.github.frxdwashere.knowly.core.domain.lesson
import io.github.frxdwashere.knowly.core.domain.moduleCompletion
import io.github.frxdwashere.knowly.core.domain.opened
import io.github.frxdwashere.knowly.core.domain.readTo
import io.github.frxdwashere.knowly.core.domain.recordCheckpoint
import io.github.frxdwashere.knowly.core.domain.withBookmark
import io.github.frxdwashere.knowly.core.domain.withLesson
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.CourseModule
import io.github.frxdwashere.knowly.core.model.CourseModuleId
import io.github.frxdwashere.knowly.core.model.CourseProgress
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ModuleProgress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.ReadingStatus
import io.github.frxdwashere.knowly.core.model.StudyModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The progress transitions the reader ViewModels persist: opening,
 * monotone read fraction, bookmarks, completion and checkpoint stats.
 */
class ReaderProgressTest {

    private val courseId = CourseId("c1")
    private val lessonId = LessonId("l1")

    @Test
    fun lessonOpenReadBookmarkComplete() {
        var progress = CourseProgress(courseId)
        progress = progress.withLesson(lessonId, nowMs = 100) { it.opened(100) }
        assertEquals(
            ReadingStatus.IN_PROGRESS, progress.lesson(lessonId).status,
        )
        assertEquals(100L, progress.lesson(lessonId).openedAtMs)

        progress = progress.withLesson(lessonId, nowMs = 200) {
            it.readTo(0.6, 200)
        }
        assertEquals(0.6, progress.lesson(lessonId).readFraction!!, 0.001)
        // Read fraction never goes backwards when scrolling up.
        progress = progress.withLesson(lessonId, nowMs = 300) {
            it.readTo(0.2, 300)
        }
        assertEquals(0.6, progress.lesson(lessonId).readFraction!!, 0.001)

        progress = progress.withLesson(lessonId, nowMs = 400) {
            it.withBookmark("b1", true).withBookmark("b1", true)
        }
        assertEquals(listOf("b1"), progress.lesson(lessonId).bookmarks)
        progress = progress.withLesson(lessonId, nowMs = 500) {
            it.withBookmark("b1", false)
        }
        assertTrue(progress.lesson(lessonId).bookmarks.isEmpty())

        progress = progress.withLesson(lessonId, nowMs = 600) {
            it.completed(600)
        }
        assertEquals(
            ReadingStatus.COMPLETED, progress.lesson(lessonId).status,
        )
        assertEquals(1.0, progress.lesson(lessonId).readFraction!!, 0.001)
        // Reopening a completed lesson does not un-complete it.
        progress = progress.withLesson(lessonId, nowMs = 700) { it.opened(700) }
        assertEquals(
            ReadingStatus.COMPLETED, progress.lesson(lessonId).status,
        )
    }

    @Test
    fun readFractionQuantizesToWholePercentSteps() {
        assertEquals(0.0, quantizeReadFraction(0.0), 0.0)
        assertEquals(0.0, quantizeReadFraction(0.009), 0.0)
        assertEquals(0.42, quantizeReadFraction(0.4237), 1e-9)
        assertEquals(0.99, quantizeReadFraction(0.999), 1e-9)
        // Completion stays exact so the last step still lands.
        assertEquals(1.0, quantizeReadFraction(1.0), 0.0)
        assertEquals(1.0, quantizeReadFraction(1.5), 0.0)
        assertEquals(0.0, quantizeReadFraction(-0.2), 0.0)
        assertEquals(0.0, quantizeReadFraction(Double.NaN), 0.0)
        assertEquals(0.0, quantizeReadFraction(Double.POSITIVE_INFINITY), 0.0)
        // A full scroll emits at most 101 distinct values.
        val emitted = (0..10_000).map { quantizeReadFraction(it / 10_000.0) }
            .distinct()
        assertEquals(101, emitted.size)
    }

    @Test
    fun checkpointStatsAccumulate() {
        var progress = CourseProgress(courseId)
        val questionId = QuestionId("q1")
        progress = progress.recordCheckpoint(
            lessonId, questionId, correct = true, updatedSrs = null, nowMs = 100,
        )
        progress = progress.recordCheckpoint(
            lessonId, questionId, correct = false, updatedSrs = null, nowMs = 200,
        )
        val stat = progress.questionStats.getValue(questionId)
        assertEquals(2, stat.attempts)
        assertEquals(1, stat.correct)
        assertEquals(200L, stat.lastAnsweredAtMs)
    }

    @Test
    fun courseAndModuleCompletion() {
        val course = Course(
            id = courseId,
            title = "Course",
            modules = listOf(
                CourseModule(
                    id = CourseModuleId("m1"),
                    title = "Module",
                    lessons = listOf(
                        Lesson(id = LessonId("l1"), title = "One"),
                        Lesson(id = LessonId("l2"), title = "Two"),
                    ),
                ),
            ),
        )
        var progress = CourseProgress(courseId)
        progress = progress.withLesson(LessonId("l1"), nowMs = 100) {
            it.completed(100)
        }
        progress = progress.withLesson(LessonId("l2"), nowMs = 100) {
            it.readTo(0.5, 100)
        }
        assertEquals(0.75, courseCompletion(course, progress), 0.001)
        assertEquals(0.0, courseCompletion(course, null), 0.001)

        val module = StudyModule(id = ModuleId("mod1"), title = "Module")
        val moduleProgress = ModuleProgress(ModuleId("mod1"))
            .readTo(0.25, nowMs = 100)
            .withBookmark("b1", true)
            .recordCheckpoint(QuestionId("q1"), correct = true, nowMs = 200)
        assertEquals(0.25, moduleCompletion(module, moduleProgress), 0.001)
        assertEquals(listOf("b1"), moduleProgress.bookmarks)
        assertEquals(
            1, moduleProgress.questionStats.getValue(QuestionId("q1")).correct,
        )
        assertEquals(
            1.0,
            moduleCompletion(
                module, moduleProgress.completed(nowMs = 300),
            ),
            0.001,
        )
    }
}
