package io.github.frxdwashere.knowly.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StructuredContentTest {

    @Test fun allSeventeenBlockTypesHaveStableWireNames() {
        assertEquals(17, BlockType.entries.size)
        assertEquals(
            setOf(
                "markdown", "callout", "example", "image", "checkpoint",
                "divider", "activity", "timeline", "worked-problem",
                "comparison-table", "flowchart", "chart", "reading-passage",
                "vocabulary", "formula", "mind-map", "scenario",
            ),
            BlockType.entries.map { it.wireName }.toSet(),
        )
        assertEquals(10, BlockType.entries.count { it.isStructured })
        for (type in BlockType.entries) {
            assertEquals(type, BlockType.fromWireName(type.wireName))
        }
        assertNull(BlockType.fromWireName("hologram"))
    }

    @Test fun readingStatusWireNames() {
        assertEquals("not-started", ReadingStatus.NOT_STARTED.wireName)
        assertEquals("in-progress", ReadingStatus.IN_PROGRESS.wireName)
        assertEquals("completed", ReadingStatus.COMPLETED.wireName)
        assertEquals(
            ReadingStatus.IN_PROGRESS,
            ReadingStatus.fromWireName("in-progress"),
        )
        assertNull(ReadingStatus.fromWireName("done"))
    }

    @Test fun courseLessonsFlattenModules() {
        val lesson = Lesson(id = LessonId("l1"), title = "L1")
        val course = Course(
            id = CourseId("c1"),
            title = "C",
            modules = listOf(
                CourseModule(
                    id = CourseModuleId("m1"),
                    title = "M1",
                    lessons = listOf(lesson),
                ),
            ),
        )
        assertEquals(listOf(lesson), course.lessons)
        assertTrue(course.favorite.not())
    }
}
