package io.github.frxdwashere.knowly.core.model

/**
 * One weekly class slot (web `TimetableSlot`, src/lib/timetable.ts).
 * Classes repeat every week — no dates, just a day slot. [day] is
 * Monday-first (0 = Monday … 6 = Sunday); [start]/[end] are 24-hour
 * "HH:MM". Optional fields stay null when absent so the backup wire
 * shape round-trips without inventing empty strings.
 */
data class TimetableSlot(
    val id: String,
    val day: Int,
    val start: String,
    val end: String,
    val title: String,
    val subject: String? = null,
    val room: String? = null,
    val teacher: String? = null,
    val deckId: String? = null,
    val courseId: String? = null,
    /** Deck colour token (e.g. `var(--deck-1)`) matching linked material. */
    val color: String? = null,
)
