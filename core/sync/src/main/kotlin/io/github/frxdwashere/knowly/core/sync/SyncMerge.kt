package io.github.frxdwashere.knowly.core.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * "Keep both" merge, mirroring web `mergeConflictSnapshots`
 * (src/lib/sync-conflict.ts at 1f31f7c) at the JSON level:
 *
 * - This device's snapshot is the base. Courses, history, settings,
 *   notes and restore points are NOT merged (web rule: merging
 *   progress from two devices would silently double-count it).
 * - Their decks this device does not hold (by id) are copied in
 *   under fresh `conflict-<base36>-<index>-<id>` ids with a
 *   " (from other device)" title suffix. Shared decks keep this
 *   device's copy.
 * - Preserved exam-grade questions (`__knowlyPreservedExamQuestions`)
 *   for copied decks are restored into the copy and carried across
 *   remapped; for a shared deck they are restored only when the
 *   question is also missing from their copy of that deck (the
 *   legacy-pruning signature — a question still present in their
 *   deck is the routine serialisation copy, not recovery evidence).
 * - Their Proper Exams this device does not hold are copied as-is;
 *   every attempt this device does not hold is kept when its exam
 *   exists in the merged library.
 *
 * Deliberate deviation from web, stated plainly: web additionally
 * fingerprints shared exams (grading-relevant paper hash) and only
 * copies a divergent shared exam when an attempt provably belongs
 * to their revision, reconciling shared attempts by paper stamp.
 * The fingerprint is defined over the normalised exam model, not
 * raw snapshot JSON, so reproducing it here from unvalidated JSON
 * risks a hash that disagrees with web's. Instead: a shared exam
 * whose JSON differs from this device's copy AND carries attempts
 * this device does not hold is copied under a fresh id and those
 * unseen attempts move to the copy. That can duplicate an exam
 * after a cosmetic edit (retitle) where web would not — annoying,
 * never lossy — and shared attempts keep this device's assignment
 * (a missing paper stamp is restored from their copy). Nothing is
 * dropped that web would keep.
 */
object SyncMerge {

    private const val PRESERVED_QUESTIONS_KEY = "__knowlyPreservedExamQuestions"
    private const val PRESERVED_STAMPS_KEY = "__knowlyPreservedAttemptPaperFingerprints"

    fun mergeKeepBoth(mineText: String, theirsText: String, nowEpochMs: Long): String {
        val mine = CloudSnapshotCodec.parseAndValidateCloud(mineText)
        val theirs = CloudSnapshotCodec.parseAndValidateCloud(theirsText)
        val stamp = nowEpochMs.toString(36)

        // ---- decks
        val myDecks = validEntries(mine["decks"])
        val theirDecks = validEntries(theirs["decks"])
        val myDeckIds = myDecks.map { it.stringOrNull("id")!! }.toSet()
        val copiedDecks = mutableListOf<JsonObject>()
        val copiedIdByOriginalId = mutableMapOf<String, String>()
        theirDecks.filter { it.stringOrNull("id") !in myDeckIds }
            .forEachIndexed { index, deck ->
                val originalId = deck.stringOrNull("id")!!
                val copyId = "conflict-$stamp-$index-$originalId"
                copiedIdByOriginalId[originalId] = copyId
                val title = deck.stringOrNull("title") ?: "Untitled deck"
                copiedDecks += JsonObject(
                    deck + mapOf(
                        "id" to JsonPrimitive(copyId),
                        "title" to JsonPrimitive("$title (from other device)"),
                    ),
                )
            }
        val theirQuestionIdsByDeckId = theirDecks.associate { deck ->
            deck.stringOrNull("id")!! to validEntries(deck["questions"])
                .mapNotNull { it.stringOrNull("id") }.toSet()
        }

        // ---- preserved exam-grade questions (deck containers)
        val restoredByDeckId = mutableMapOf<String, MutableList<JsonObject>>()
        val remappedTheirsEntries = mutableListOf<JsonObject>()
        for (entry in preservedEntries(theirs)) {
            if (entry.stringOrNull("container") != "deck") continue
            val containerId = entry.stringOrNull("containerId") ?: continue
            val question = entry["question"] as? JsonObject ?: continue
            val questionId = question.stringOrNull("id") ?: continue
            val copiedId = copiedIdByOriginalId[containerId]
            val sharedId = if (
                containerId in myDeckIds && containerId in theirQuestionIdsByDeckId
            ) {
                containerId
            } else {
                null
            }
            val targetId = copiedId ?: sharedId ?: continue
            if (copiedId == null &&
                theirQuestionIdsByDeckId[containerId]?.contains(questionId) == true
            ) {
                continue
            }
            remappedTheirsEntries += JsonObject(
                entry + ("containerId" to JsonPrimitive(targetId)),
            )
            val restored = restoredByDeckId.getOrPut(targetId) { mutableListOf() }
            if (restored.none { it.stringOrNull("id") == questionId }) {
                restored += question
            }
        }
        val mergedDecks = (myDecks + copiedDecks).map { deck ->
            val deckId = deck.stringOrNull("id")!!
            val existing = (deck["questions"] as? JsonArray)?.toList().orEmpty()
            val existingIds = existing.mapNotNull {
                (it as? JsonObject)?.stringOrNull("id")
            }.toSet()
            val restored = restoredByDeckId[deckId].orEmpty()
                .filter { it.stringOrNull("id") !in existingIds }
            if (restored.isEmpty()) {
                deck
            } else {
                JsonObject(
                    deck + ("questions" to JsonArray(existing + restored)),
                )
            }
        }
        val mergedContainerIds = mapOf(
            "deck" to mergedDecks.map { it.stringOrNull("id")!! }.toSet(),
            "module" to validEntries(mine["modules"])
                .map { it.stringOrNull("id")!! }.toSet(),
            "paper" to validEntries(mine["papers"])
                .map { it.stringOrNull("id")!! }.toSet(),
        )
        val mergedPreserved = mutableListOf<JsonObject>()
        val seenPreserved = mutableSetOf<String>()
        for (entry in preservedEntries(mine) + remappedTheirsEntries) {
            val container = entry.stringOrNull("container") ?: continue
            val containerId = entry.stringOrNull("containerId") ?: continue
            val questionId = (entry["question"] as? JsonObject)
                ?.stringOrNull("id") ?: continue
            if (containerId !in mergedContainerIds[container].orEmpty()) continue
            val key = "$container:$containerId:$questionId"
            if (!seenPreserved.add(key)) continue
            mergedPreserved += entry
        }

        // ---- exams + attempts
        val myExams = validEntries(mine["exams"])
        val myExamById = myExams.associateBy { it.stringOrNull("id")!! }
        val theirExams = validEntries(theirs["exams"])
        val myAttempts = validEntries(mine["examAttempts"])
        val myAttemptIds = myAttempts.map { it.stringOrNull("id")!! }.toSet()
        val theirAttempts = validEntries(theirs["examAttempts"])
        val theirAttemptById = theirAttempts.associateBy { it.stringOrNull("id")!! }
        val unseenAttempts = theirAttempts.filter {
            it.stringOrNull("id") !in myAttemptIds
        }

        // Shared exam, different JSON, unseen attempts: copy their
        // revision so those attempts keep the paper they were sat
        // against (see deviation note above).
        val divergentCopyIdByExamId = mutableMapOf<String, String>()
        val divergentCopies = mutableListOf<JsonObject>()
        for (exam in theirExams) {
            val examId = exam.stringOrNull("id")!!
            val local = myExamById[examId] ?: continue
            if (examId in divergentCopyIdByExamId) continue
            if (local == exam) continue
            if (unseenAttempts.none { it.stringOrNull("examId") == examId }) continue
            val copyId = "conflict-$stamp-exam-${divergentCopies.size}-$examId"
            divergentCopyIdByExamId[examId] = copyId
            val title = exam.stringOrNull("title") ?: "Untitled exam"
            divergentCopies += JsonObject(
                exam + mapOf(
                    "id" to JsonPrimitive(copyId),
                    "title" to JsonPrimitive("$title (from other device)"),
                ),
            )
        }
        val copiedExams = theirExams.filter { it.stringOrNull("id") !in myExamById }
        val mergedExams = myExams + copiedExams + divergentCopies
        val mergedExamIds = mergedExams.map { it.stringOrNull("id")!! }.toSet()

        val copiedAttempts = unseenAttempts.mapNotNull { attempt ->
            val examId = attempt.stringOrNull("examId") ?: return@mapNotNull null
            val destination = divergentCopyIdByExamId[examId] ?: examId
            if (destination !in mergedExamIds) return@mapNotNull null
            if (destination == examId) {
                attempt
            } else {
                JsonObject(attempt + ("examId" to JsonPrimitive(destination)))
            }
        }
        // Shared attempts: keep this device's copy; restore a paper
        // stamp only their copy still holds.
        val reconciledMyAttempts = myAttempts.map { attempt ->
            val counterpart = theirAttemptById[attempt.stringOrNull("id")]
            val theirStamp = counterpart?.stringOrNull("paperFingerprint")
            if (attempt.stringOrNull("paperFingerprint") == null &&
                theirStamp != null && isFingerprint(theirStamp)
            ) {
                JsonObject(
                    attempt + ("paperFingerprint" to JsonPrimitive(theirStamp)),
                )
            } else {
                attempt
            }
        }
        val mergedAttempts = reconciledMyAttempts + copiedAttempts

        // Preserved stamps for every surviving attempt that has one
        // (on the attempt, or only in either preserved field).
        val stampByAttemptId = mutableMapOf<String, String>()
        for (entry in preservedStamps(theirs) + preservedStamps(mine)) {
            val attemptId = entry.stringOrNull("attemptId") ?: continue
            val fingerprint = entry.stringOrNull("paperFingerprint") ?: continue
            if (isFingerprint(fingerprint)) {
                stampByAttemptId.putIfAbsent(attemptId, fingerprint)
            }
        }
        val mergedStamps = mutableListOf<JsonObject>()
        val seenStamps = mutableSetOf<String>()
        for (attempt in mergedAttempts) {
            val attemptId = attempt.stringOrNull("id")!!
            val fingerprint = attempt.stringOrNull("paperFingerprint")
                ?.takeIf { isFingerprint(it) }
                ?: stampByAttemptId[attemptId]
                ?: continue
            if (!seenStamps.add(attemptId)) continue
            mergedStamps += JsonObject(
                mapOf(
                    "attemptId" to JsonPrimitive(attemptId),
                    "paperFingerprint" to JsonPrimitive(fingerprint),
                ),
            )
        }

        val merged = LinkedHashMap<String, JsonElement>(mine)
        merged["decks"] = JsonArray(mergedDecks)
        merged["exams"] = JsonArray(mergedExams)
        merged["examAttempts"] = JsonArray(mergedAttempts)
        if (mergedPreserved.isNotEmpty()) {
            merged[PRESERVED_QUESTIONS_KEY] = JsonArray(mergedPreserved)
        } else {
            merged.remove(PRESERVED_QUESTIONS_KEY)
        }
        if (mergedStamps.isNotEmpty()) {
            merged[PRESERVED_STAMPS_KEY] = JsonArray(mergedStamps)
        } else {
            merged.remove(PRESERVED_STAMPS_KEY)
        }
        // Android-only sections: mine is the base, but never lose
        // the other device's when this device carries none.
        if (CloudSnapshotCodec.ANDROID_SECTIONS_KEY !in merged) {
            theirs[CloudSnapshotCodec.ANDROID_SECTIONS_KEY]?.let {
                merged[CloudSnapshotCodec.ANDROID_SECTIONS_KEY] = it
            }
        }
        return JsonObject(merged).toString()
    }

    private fun validEntries(value: JsonElement?): List<JsonObject> =
        (value as? JsonArray)?.mapNotNull { entry ->
            (entry as? JsonObject)?.takeIf { it.stringOrNull("id") != null }
        }.orEmpty()

    private fun preservedEntries(snapshot: JsonObject): List<JsonObject> =
        (snapshot[PRESERVED_QUESTIONS_KEY] as? JsonArray)?.mapNotNull { entry ->
            (entry as? JsonObject)?.takeIf {
                it.stringOrNull("container") != null &&
                    it.stringOrNull("containerId") != null &&
                    (it["question"] as? JsonObject)?.stringOrNull("id") != null
            }
        }.orEmpty()

    private fun preservedStamps(snapshot: JsonObject): List<JsonObject> =
        (snapshot[PRESERVED_STAMPS_KEY] as? JsonArray)?.mapNotNull {
            it as? JsonObject
        }.orEmpty()

    private fun isFingerprint(value: String): Boolean =
        value.length == 32 && value.all { it in '0'..'9' || it in 'a'..'f' }
}
