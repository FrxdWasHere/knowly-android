package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.TimetableSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimetableLogicTest {
    private fun slot(
        id: String = "a",
        day: Int = 0,
        start: String = "09:00",
        end: String = "10:00",
        title: String = "Math",
    ) = TimetableSlot(id, day, start, end, title)

    @Test fun mondayIndexMapsCalendarDays() {
        // Calendar: 1=Sunday … 7=Saturday; Monday-first: Mon=0 … Sun=6.
        assertEquals(0, TimetableLogic.mondayIndex(2))
        assertEquals(6, TimetableLogic.mondayIndex(1))
        assertEquals(5, TimetableLogic.mondayIndex(7))
    }

    @Test fun prettyTimeAndMinutes() {
        assertEquals(570, TimetableLogic.toMinutes("09:30"))
        assertEquals(0, TimetableLogic.toMinutes("bogus"))
        assertEquals("2:30 pm", TimetableLogic.prettyTime("14:30"))
        assertEquals("12:00 am", TimetableLogic.prettyTime("00:00"))
        assertEquals("bogus", TimetableLogic.prettyTime("bogus"))
        assertEquals("09:30", TimetableLogic.fromMinutes(570))
    }

    @Test fun backToBackIsNotOverlapButClashIs() {
        val slots = listOf(slot())
        assertNull(
            TimetableLogic.findOverlappingSlot(slots, 0, "10:00", "11:00"),
        )
        assertEquals(
            "a",
            TimetableLogic.findOverlappingSlot(slots, 0, "09:30", "10:30")?.id,
        )
        assertNull(
            TimetableLogic.findOverlappingSlot(slots, 1, "09:30", "10:30"),
        )
        // Editing itself never self-clashes; invalid times defer to guard.
        assertNull(
            TimetableLogic.findOverlappingSlot(
                slots, 0, "09:00", "10:00", excludeId = "a",
            ),
        )
        assertNull(
            TimetableLogic.findOverlappingSlot(slots, 0, "9am", "10:00"),
        )
    }

    @Test fun currentSlotNowNextAndWeekWrap() {
        val slots = listOf(
            slot("mon", 0, "09:00", "10:00"),
            slot("wed", 2, "08:00", "09:00"),
        )
        assertEquals(
            TimetableLogic.CurrentKind.NOW,
            TimetableLogic.currentSlot(slots, 0, 570)?.kind,
        )
        assertEquals(
            "wed",
            TimetableLogic.currentSlot(slots, 0, 660)?.slot?.id,
        )
        // Sunday evening wraps to Monday.
        assertEquals(
            "mon",
            TimetableLogic.currentSlot(slots, 6, 1200)?.slot?.id,
        )
        assertNull(TimetableLogic.currentSlot(emptyList(), 0, 0))
    }

    @Test fun validateMirrorsWebGuardOrder() {
        val slots = listOf(slot())
        assertEquals(
            TimetableLogic.SlotError.TITLE,
            TimetableLogic.validate(slots, slot("b", title = " ")),
        )
        assertEquals(
            TimetableLogic.SlotError.TIME_FORMAT,
            TimetableLogic.validate(slots, slot("b", start = "9:00")),
        )
        assertEquals(
            TimetableLogic.SlotError.END_NOT_AFTER_START,
            TimetableLogic.validate(
                slots, slot("b", start = "11:00", end = "11:00"),
            ),
        )
        assertEquals(
            TimetableLogic.SlotError.OVERLAP,
            TimetableLogic.validate(slots, slot("b", start = "09:30")),
        )
        assertNull(
            TimetableLogic.validate(
                slots, slot("b", start = "10:00", end = "11:00"),
            ),
        )
    }

    @Test fun totalHoursOneDecimal() {
        // 90 + 45 = 135 min = 2.25 h: the .05 tie rounds half-up
        // (web JS Math.round) to 2.3, not ties-to-even 2.2.
        val slots = listOf(
            slot("a", end = "10:30"),
            slot("b", day = 1, start = "09:00", end = "09:45"),
        )
        assertEquals(2.3, TimetableLogic.totalHours(slots), 0.001)
    }
}
