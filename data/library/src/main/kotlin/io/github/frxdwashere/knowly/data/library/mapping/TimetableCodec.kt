package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.model.TimetableSlot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Web wire codec for the `state:timetable` blob: a JSON array of
 * slot objects with optional fields omitted when absent. Decoding
 * is fail-soft per entry (web corrupt-state repair parity): an
 * entry missing id/title, with a day outside 0..6, or with
 * non-string times is dropped, the rest survive.
 */
object TimetableCodec {
    const val BLOB_KEY: String = "state:timetable"

    fun decode(blobJson: String?): List<TimetableSlot> {
        if (blobJson.isNullOrBlank()) return emptyList()
        val root = runCatching { Json.parseToJsonElement(blobJson) }
            .getOrNull() as? JsonArray ?: return emptyList()
        val slots = root.mapNotNull { element ->
            val obj = runCatching { element.jsonObject }.getOrNull()
                ?: return@mapNotNull null
            fun str(key: String): String? =
                (obj[key] as? JsonPrimitive)?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
            val id = str("id") ?: return@mapNotNull null
            val title = str("title") ?: return@mapNotNull null
            val day = (obj["day"] as? JsonPrimitive)?.intOrNull
                ?.takeIf { it in 0..6 } ?: return@mapNotNull null
            val start = str("start") ?: return@mapNotNull null
            val end = str("end") ?: return@mapNotNull null
            TimetableSlot(
                id = id,
                day = day,
                start = start,
                end = end,
                title = title,
                subject = str("subject"),
                room = str("room"),
                teacher = str("teacher"),
                deckId = str("deckId"),
                courseId = str("courseId"),
                color = str("color"),
            )
        }
        // Duplicate authored ids: edit/delete/overlap-exclusion all
        // key on id, so twins would be hit together. Suffix later
        // copies deterministically (skipping authored suffixes),
        // preserving both classes; encode->decode stays stable.
        val authored = slots.map { it.id }.toMutableSet()
        val seen = mutableSetOf<String>()
        return slots.map { slot ->
            if (seen.add(slot.id)) {
                slot
            } else {
                var n = 2
                var candidate = "${slot.id}-$n"
                while (candidate in authored || candidate in seen) {
                    n++
                    candidate = "${slot.id}-$n"
                }
                seen.add(candidate)
                slot.copy(id = candidate)
            }
        }
    }

    fun encode(slots: List<TimetableSlot>): String = buildJsonArray {
        slots.forEach { slot ->
            add(
                buildJsonObject {
                    put("id", slot.id)
                    put("day", slot.day)
                    put("start", slot.start)
                    put("end", slot.end)
                    put("title", slot.title)
                    slot.subject?.let { put("subject", it) }
                    slot.room?.let { put("room", it) }
                    slot.teacher?.let { put("teacher", it) }
                    slot.deckId?.let { put("deckId", it) }
                    slot.courseId?.let { put("courseId", it) }
                    slot.color?.let { put("color", it) }
                },
            )
        }
    }.toString()
}
