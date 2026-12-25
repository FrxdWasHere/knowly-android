package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.data.library.backup.interleaveByAuthoredPosition
import io.github.frxdwashere.knowly.data.library.backup.normalizePreservedEntries
import io.github.frxdwashere.knowly.data.library.backup.preservedEntryPosition
import io.github.frxdwashere.knowly.data.library.backup.stripPreservedPositionMirror
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The one deck-wire pool serializer (question-type unification
 * step 3, docs/QUESTION-TYPE-UNIFICATION.md): native nine-type
 * question objects plus preserved exam-grade side-channel entries
 * become the single authored-order `questions` array every
 * single-file export emits — strict deck export
 * ([deckToStrictJson]) and structured course/module/assessment
 * export share this path instead of each re-deriving it.
 *
 * Lossless by construction, matching the two paths it replaces:
 * - preserved entries are normalized first (blank ids minted
 *   deterministically, exact duplicates dropped, distinct
 *   duplicate ids suffixed — see [normalizePreservedEntries]);
 * - the internal authored-position mirror never leaks: it is
 *   stripped from every emitted question, and positioned entries
 *   interleave at their authored index while unpositioned
 *   (legacy) entries append in order;
 * - a preserved id colliding with a native id (or with an id
 *   already handed out) is suffixed `-2`, `-3`, … avoiding every
 *   other preserved authored id too, so the emitted pool never
 *   carries a duplicate id that would fail re-import. (The
 *   structured-export copy of this logic only avoided native
 *   ids, so native `x` + preserved `x` + preserved `x-2`
 *   exported two `x-2`s; the unified path cannot.)
 * - unknown/future preserved types are emitted verbatim (minus
 *   the mirror): classification routes known types, it never
 *   drops a payload this build cannot model.
 *
 * [native] holds the native pool in authored order, with null
 * placeholders for questions an export filter dropped, so
 * authored positions still count them. [nativeIds] is every
 * native question id in the pool, including dropped ones, for
 * collision resolution. [preservedEntries] are side-channel
 * entries (`{container, containerId, question}`) already scoped
 * to this pool by the caller.
 *
 * Backup export deliberately does not use this: the backup wire
 * keeps native questions in the deck and exam-grade questions in
 * the `__knowlyPreservedExamQuestions` side-channel blob,
 * matching the web stored shape.
 */
internal fun unifiedQuestionPoolJson(
    native: List<JsonObject?>,
    nativeIds: Set<String>,
    preservedEntries: List<JsonObject>,
): List<JsonObject> {
    val normalized = normalizePreservedEntries(preservedEntries)
    // Suffixing a preserved id that collides with a native one
    // must also avoid every other preserved authored id (and ids
    // already handed out), or the export itself carries a
    // duplicate id and fails re-import.
    val preservedAuthoredIds = normalized.mapNotNull { entry ->
        (entry["question"] as? JsonObject)?.stringOrNull("id")
    }.toSet()
    val usedPreservedIds = HashSet<String>()
    val preserved = normalized.mapNotNull { entry ->
        val question = entry["question"] as? JsonObject
            ?: return@mapNotNull null
        val clean = stripPotatoModeFromObject(
            stripPreservedPositionMirror(question),
        )
        val id = clean.stringOrNull("id")
        val resolved = if (id != null &&
            (id in nativeIds || id in usedPreservedIds)
        ) {
            var candidate = "$id-2"
            var suffix = 3
            while (candidate in nativeIds ||
                candidate in preservedAuthoredIds ||
                candidate in usedPreservedIds
            ) {
                candidate = "$id-$suffix"
                suffix++
            }
            usedPreservedIds += candidate
            clean.overlay(mapOf("id" to JsonPrimitive(candidate)))
        } else {
            if (id != null) usedPreservedIds += id
            clean
        }
        preservedEntryPosition(entry) to resolved
    }
    return interleaveByAuthoredPosition(native, preserved)
}
