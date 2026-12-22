package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.AssessmentId
import io.github.frxdwashere.knowly.core.model.AssessmentResult
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.CourseModule
import io.github.frxdwashere.knowly.core.model.CourseModuleId
import io.github.frxdwashere.knowly.core.model.CourseProgress
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.LessonProgress
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ModuleProgress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.ReadingStatus
import io.github.frxdwashere.knowly.core.model.SrsGrade
import io.github.frxdwashere.knowly.core.model.StudyModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuredProgressTest {

    @Test fun lessonTransitionsAreMonotone() {
        val opened = LessonProgress().opened(100L)
        assertEquals(ReadingStatus.IN_PROGRESS, opened.status)
        assertEquals(100L, opened.openedAtMs)
        val read = opened.readTo(0.5, 200L).readTo(0.25, 300L)
        assertEquals(0.5, read.readFraction!!, 0.0)
        val done = read.completed(400L)
        assertEquals(ReadingStatus.COMPLETED, done.status)
        assertEquals(1.0, done.readFraction!!, 0.0)
        // Reopening never un-completes.
        assertEquals(ReadingStatus.COMPLETED, done.opened(500L).status)
        assertEquals(400L, done.opened(500L).completedAtMs)
    }

    @Test fun courseCheckpointRecordsStatAndSrs() {
        val progress = CourseProgress(courseId = CourseId("c1"))
            .recordCheckpoint(
                lessonId = LessonId("l1"),
                questionId = QuestionId("q1"),
                correct = true,
                updatedSrs = schedule(null, SrsGrade.GOOD, 1_000L),
                nowMs = 1_000L,
            )
            .recordCheckpoint(
                lessonId = LessonId("l1"),
                questionId = QuestionId("q1"),
                correct = false,
                updatedSrs = schedule(null, SrsGrade.AGAIN, 2_000L),
                nowMs = 2_000L,
            )
        val stat = progress.questionStats.getValue(QuestionId("q1"))
        assertEquals(2, stat.attempts)
        assertEquals(1, stat.correct)
        assertEquals(2_000L, stat.lastAnsweredAtMs)
        val card = progress.lessons.getValue(LessonId("l1"))
            .srs.getValue(QuestionId("q1"))
        assertEquals(1, card.lapses)
        assertEquals(1_000L, progress.startedAtMs)
        assertEquals(2_000L, progress.lastStudiedAtMs)
    }

    @Test fun assessmentResultsAppendAndBestPercentage() {
        val progress = CourseProgress(courseId = CourseId("c1"))
            .withAssessmentResult(
                AssessmentResult(
                    id = "a1#0",
                    assessmentId = AssessmentId("a1"),
                    createdAtMs = 100L,
                    score = 3.0,
                    total = 5.0,
                    percentage = 60.0,
                ),
            )
            .withAssessmentResult(
                AssessmentResult(
                    id = "a1#1",
                    assessmentId = AssessmentId("a1"),
                    createdAtMs = 200L,
                    score = 5.0,
                    total = 5.0,
                    percentage = 100.0,
                    passed = true,
                ),
            )
        assertEquals(2, progress.assessments.getValue(AssessmentId("a1")).size)
        assertEquals(100.0, progress.bestPercentage(AssessmentId("a1"))!!, 0.0)
    }

    @Test fun completionFractions() {
        val course = Course(
            id = CourseId("c1"),
            title = "C",
            modules = listOf(
                CourseModule(
                    id = CourseModuleId("m1"),
                    title = "M",
                    lessons = listOf(
                        Lesson(id = LessonId("l1"), title = "L1"),
                        Lesson(id = LessonId("l2"), title = "L2"),
                    ),
                ),
            ),
        )
        val progress = CourseProgress(
            courseId = CourseId("c1"),
            lessons = mapOf(
                LessonId("l1") to LessonProgress().completed(1L),
                LessonId("l2") to LessonProgress().readTo(0.5, 1L),
            ),
        )
        assertEquals(0.75, courseCompletion(course, progress), 0.0)
        assertEquals(0.0, courseCompletion(course, null), 0.0)

        val module = StudyModule(id = ModuleId("mod1"), title = "Mod")
        assertEquals(
            0.5,
            moduleCompletion(
                module,
                ModuleProgress(moduleId = ModuleId("mod1")).readTo(0.5, 1L),
            ),
            0.0,
        )
        assertTrue(
            ModuleProgress(moduleId = ModuleId("mod1"))
                .recordCheckpoint(QuestionId("q1"), true, 10L)
                .questionStats.getValue(QuestionId("q1")).attempts == 1,
        )
    }

    @Test fun moduleCheckpointCommitsSrs() {
        val card = schedule(null, SrsGrade.GOOD, 1_000L)
        val progress = ModuleProgress(moduleId = ModuleId("mod1"))
            .recordCheckpoint(
                questionId = QuestionId("eq1"),
                correct = true,
                nowMs = 1_000L,
                updatedSrs = card,
            )
        assertEquals(card, progress.srs.getValue(QuestionId("eq1")))
        // A stat-only record never wipes the card.
        val again = progress.recordCheckpoint(
            QuestionId("eq1"), false, 2_000L,
        )
        assertEquals(card, again.srs.getValue(QuestionId("eq1")))
        assertEquals(
            2,
            again.questionStats.getValue(QuestionId("eq1")).attempts,
        )
    }
}
