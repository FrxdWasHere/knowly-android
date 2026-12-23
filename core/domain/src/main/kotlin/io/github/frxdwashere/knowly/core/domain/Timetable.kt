package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.TimetableSlot
import java.util.Locale
import kotlin.math.floor

/**
 * Weekly timetable logic, ported 1:1 from web `src/lib/timetable.ts`
 * (merged through web #124) so overlap/current-slot semantics match:
 * back-to-back classes are fine, invalid times are the save guard's
 * job, and "next" wraps around the week.
 */
object TimetableLogic {
    val DAY_NAMES = listOf(
        "Monday", "Tuesday", "Wednesday", "Thursday",
        "Friday", "Saturday", "Sunday",
    )
    val DAY_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    private val TIME = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

    /** Java Calendar DAY_OF_WEEK (1 = Sunday) → Monday-first index. */
    fun mondayIndex(calendarDayOfWeek: Int): Int = (calendarDayOfWeek + 5) % 7

    fun isValidTime(value: String): Boolean = TIME.matches(value)

    /** "09:30" → 570. Invalid inputs fall back to 0 (web parity). */
    fun toMinutes(value: String): Int {
        val match = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$").matchEntire(value)
            ?: return 0
        return match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt()
    }

    /** 570 → "09:30", clamped into the day. */
    fun fromMinutes(total: Int): String {
        val clamped = total.coerceIn(0, 24 * 60 - 1)
        // Locale.US: HH:MM is machine-read back by toMinutes/isValidTime,
        // so digits must never localise (e.g. Arabic-Indic numerals).
        return "%02d:%02d".format(Locale.US, clamped / 60, clamped % 60)
    }

    /** Friendly "2:30 pm" rendering; invalid values pass through. */
    fun prettyTime(value: String): String {
        val minutes = toMinutes(value)
        if (minutes == 0 && value != "00:00") return value
        val h24 = minutes / 60
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        val suffix = if (h24 < 12) "am" else "pm"
        return "$h12:${(minutes % 60).toString().padStart(2, '0')} $suffix"
    }

    fun slotMinutes(slot: TimetableSlot): Int =
        maxOf(0, toMinutes(slot.end) - toMinutes(slot.start))

    fun sortSlots(slots: List<TimetableSlot>): List<TimetableSlot> =
        slots.sortedWith(compareBy({ it.day }, { toMinutes(it.start) }))

    /**
     * First same-day slot overlapping [candidate] (start < other.end
     * and other.start < end). [excludeId] is the slot being edited.
     * Null when no clash or either time is invalid.
     */
    fun findOverlappingSlot(
        slots: List<TimetableSlot>,
        day: Int,
        start: String,
        end: String,
        excludeId: String? = null,
    ): TimetableSlot? {
        if (!isValidTime(start) || !isValidTime(end)) return null
        val startMin = toMinutes(start)
        val endMin = toMinutes(end)
        return slots.firstOrNull { slot ->
            slot.id != excludeId && slot.day == day &&
                startMin < toMinutes(slot.end) && toMinutes(slot.start) < endMin
        }
    }

    fun slotsForDay(slots: List<TimetableSlot>, day: Int): List<TimetableSlot> =
        sortSlots(slots.filter { it.day == day })

    enum class CurrentKind { NOW, NEXT }
    data class CurrentSlot(val slot: TimetableSlot, val kind: CurrentKind)

    /** The class happening now, or the next one (wraps the week). */
    fun currentSlot(
        slots: List<TimetableSlot>,
        day: Int,
        minutes: Int,
    ): CurrentSlot? {
        val today = slotsForDay(slots, day)
        today.firstOrNull {
            toMinutes(it.start) <= minutes && toMinutes(it.end) > minutes
        }?.let { return CurrentSlot(it, CurrentKind.NOW) }
        today.firstOrNull { toMinutes(it.start) > minutes }
            ?.let { return CurrentSlot(it, CurrentKind.NEXT) }
        for (offset in 1..7) {
            val first = slotsForDay(slots, (day + offset) % 7).firstOrNull()
            if (first != null) return CurrentSlot(first, CurrentKind.NEXT)
        }
        return null
    }

    /**
     * Hours of class a week, one decimal (web parity). Half-up like
     * JS `Math.round`: 135 min is 2.25 h and must read 2.3, whereas
     * Kotlin `round` ties to even and would give 2.2.
     */
    fun totalHours(slots: List<TimetableSlot>): Double {
        val minutes = slots.sumOf { slotMinutes(it) }
        return floor(minutes / 60.0 * 10 + 0.5) / 10
    }

    /** Save-guard verdicts, mirroring the web form's checks in order. */
    enum class SlotError { TITLE, TIME_FORMAT, END_NOT_AFTER_START, OVERLAP }

    fun validate(
        slots: List<TimetableSlot>,
        draft: TimetableSlot,
    ): SlotError? = when {
        draft.title.isBlank() -> SlotError.TITLE
        !isValidTime(draft.start) || !isValidTime(draft.end) ->
            SlotError.TIME_FORMAT
        toMinutes(draft.end) <= toMinutes(draft.start) ->
            SlotError.END_NOT_AFTER_START
        findOverlappingSlot(
            slots, draft.day, draft.start, draft.end,
            excludeId = draft.id.takeIf { it.isNotEmpty() },
        ) != null -> SlotError.OVERLAP
        else -> null
    }
}
