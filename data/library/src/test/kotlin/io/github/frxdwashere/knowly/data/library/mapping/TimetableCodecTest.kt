package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.model.TimetableSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableCodecTest {
    @Test fun roundTripsWebShapeOmittingAbsentOptionals() {
        val slots = listOf(
            TimetableSlot(
                id = "s1", day = 1, start = "09:00", end = "10:00",
                title = "Math", room = "204", deckId = "d1",
                color = "var(--deck-1)",
            ),
            TimetableSlot(
                id = "s2", day = 3, start = "13:00", end = "14:30",
                title = "Science",
            ),
        )
        val json = TimetableCodec.encode(slots)
        assertTrue(json.contains("\"room\":\"204\""))
        // Absent optionals are omitted, never null/empty (web shape).
        assertTrue(!json.contains("teacher"))
        assertEquals(slots, TimetableCodec.decode(json))
    }

    @Test fun corruptEntriesDropRestSurvive() {
        val json = """
            [
              {"id":"ok","day":0,"start":"09:00","end":"10:00","title":"Math"},
              {"id":"bad-day","day":9,"start":"09:00","end":"10:00","title":"X"},
              {"day":0,"start":"09:00","end":"10:00","title":"No id"},
              "not an object",
              {"id":"no-title","day":0,"start":"09:00","end":"10:00"}
            ]
        """.trimIndent()
        val decoded = TimetableCodec.decode(json)
        assertEquals(listOf("ok"), decoded.map { it.id })
    }

    @Test fun duplicateIdsAreSuffixedAndBothSurvive() {
        val json = """
            [
              {"id":"s1","day":0,"start":"09:00","end":"10:00","title":"Math"},
              {"id":"s1-2","day":1,"start":"09:00","end":"10:00","title":"Authored"},
              {"id":"s1","day":2,"start":"11:00","end":"12:00","title":"Science"}
            ]
        """.trimIndent()
        val decoded = TimetableCodec.decode(json)
        assertEquals(listOf("s1", "s1-2", "s1-3"), decoded.map { it.id })
        assertEquals(listOf("Math", "Authored", "Science"), decoded.map { it.title })
        assertEquals(decoded, TimetableCodec.decode(TimetableCodec.encode(decoded)))
    }

    @Test fun blankAndGarbageDecodeEmpty() {
        assertEquals(emptyList<TimetableSlot>(), TimetableCodec.decode(null))
        assertEquals(emptyList<TimetableSlot>(), TimetableCodec.decode(""))
        assertEquals(emptyList<TimetableSlot>(), TimetableCodec.decode("{nope"))
        assertEquals(emptyList<TimetableSlot>(), TimetableCodec.decode("{}"))
    }
}
