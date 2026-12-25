package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.examPaperFingerprint
import io.github.frxdwashere.knowly.core.model.isExamPaperFingerprint
import io.github.frxdwashere.knowly.data.library.mapping.overlay
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Sync-conflict "Keep both" merge (web `mergeConflictSnapshots`,
 * PR #94/#95; the no-undo-transfer rule tracked from open web
 * PR #105, implemented here because Android sync carriage lands
 * with it — web main has not merged #105 yet).
 *
 * Mine stays the base. Their decks are copied under fresh ids with
 * " (from other device)" titles; decks both sides hold keep mine.
 * Their Proper Exams: an unseen paper copies across as-is so its
 * attempts keep pointing at it; a paper both sides hold under one
 * id keeps mine — unless the two copies are different papers
 * (grading-relevant fingerprint differs) and their copy carries
 * unseen attempts that do not belong to my revision. Each unseen
 * attempt is placed by its own paper stamp: one sat on my revision
 * stays here, attempts stamped for their revision (or unstamped
 * legacy attempts) move to a fresh-id copy of their paper instead
 * of counting toward mine.
 *
 * No-undo: an attempt both sides hold under different exam ids —
 * the residue of an earlier Keep both transfer this device never
 * saw — is reconciled to the assignment whose paper matches its
 * stamp, so a later Keep both cannot undo the transfer. Unstamped
 * attempts keep my assignment (no evidence to move them).
 *
 * Preserved exam-grade questions (`__knowlyPreservedExamQuestions`,
 * written by web for pre-exam-grade clients) follow their deck:
 * entries for a copied deck are remapped to the copy and restored
 * into it; for a shared deck a preserved question is restored only
 * when it is missing from both copies of the deck (the signature
 * of legacy pruning) and their deck still exists.
 *
 * Courses, history and settings are NOT merged — decks and exams
 * are the units that can be safely copied; merging progress from
 * two devices would silently double-count it. Pure and total:
 * malformed entries degrade to dropped, never throw.
 */
fun mergeKeepBothSnapshots(
    mine: JsonObject,
    theirs: JsonObject,
    nowMs: Long,
    idFactory: (String) -> String = { prefix -> "$prefix-${nowMs.toString(36)}" },
): JsonObject {
    val myDecks = validEntries(mine["decks"])
    val theirDecks = validEntries(theirs["decks"])
    val myDeckIds = myDecks.mapNotNull { it.stringOrNull("id") }.toSet()
    val copiedDecks = mutableListOf<JsonObject>()
    val copiedIdByOriginalId = HashMap<String, String>()
    // A copy id must never collide with a deck either side already
    // holds (a repeated merge at the same instant, or a deck that
    // literally authored the conflict id): duplicate deck ids would
    // make the merged state unimportable.
    val takenDeckIds = (myDeckIds +
        theirDecks.mapNotNull { it.stringOrNull("id") }).toMutableSet()
    theirDecks.forEachIndexed { index, deck ->
        val id = deck.stringOrNull("id")?.takeIf { it.isNotBlank() }
            ?: return@forEachIndexed
        if (id in myDeckIds) return@forEachIndexed
        val base = "conflict-${nowMs.toString(36)}-$index-$id"
        var newId = base
        var suffix = 2
        while (!takenDeckIds.add(newId)) {
            newId = "$base-$suffix"
            suffix++
        }
        // Duplicate ids on their side: the first copy owns the
        // preserved-question remap; later copies still land as decks.
        copiedIdByOriginalId.putIfAbsent(id, newId)
        val title = deck.stringOrNull("title") ?: "Untitled deck"
        copiedDecks += deck.overlay(
            mapOf(
                "id" to JsonPrimitive(newId),
                "title" to JsonPrimitive("$title (from other device)"),
            ),
        )
    }

    // Preserved exam-grade questions: restore + remap (see header).
    val theirDeckQuestionIds = theirDecks.associate { deck ->
        (deck.stringOrNull("id") ?: "") to questionIds(deck)
    }
    val myDeckQuestionIds = myDecks.associate { deck ->
        (deck.stringOrNull("id") ?: "") to questionIds(deck)
    }
    val restoredByDeckId =
        HashMap<String, MutableList<Pair<Int?, JsonObject>>>()
    val remappedEntries = mutableListOf<JsonObject>()
    for (entry in preservedEntries(theirs)) {
        if (entry.stringOrNull("container") != "deck") continue
        val containerId = entry.stringOrNull("containerId") ?: continue
        val question = entry["question"] as? JsonObject ?: continue
        val questionId = question.stringOrNull("id") ?: continue
        val copiedId = copiedIdByOriginalId[containerId]
        when {
            copiedId != null -> {
                if (questionId !in theirDeckQuestionIds[containerId].orEmpty()) {
                    restoredByDeckId.getOrPut(copiedId) { mutableListOf() } +=
                        preservedEntryPosition(entry) to
                        stripPreservedPositionMirror(question)
                }
                remappedEntries += entry.overlay(
                    mapOf("containerId" to JsonPrimitive(copiedId)),
                )
            }
            containerId in myDeckIds &&
                containerId in theirDeckQuestionIds &&
                questionId !in myDeckQuestionIds[containerId].orEmpty() &&
                questionId !in theirDeckQuestionIds[containerId].orEmpty() -> {
                restoredByDeckId.getOrPut(containerId) { mutableListOf() } +=
                    preservedEntryPosition(entry) to
                    stripPreservedPositionMirror(question)
                remappedEntries += entry
            }
            // Otherwise: routine v10 copy or a container that does
            // not survive the merge — dropped, never resurrected.
        }
    }
    fun withRestored(deck: JsonObject): JsonObject {
        val id = deck.stringOrNull("id") ?: return deck
        val restored = restoredByDeckId[id].orEmpty()
            .filter { it.second.stringOrNull("id") !in questionIds(deck) }
        if (restored.isEmpty()) return deck
        val existing = (deck["questions"] as? JsonArray)
            .orEmpty()
            .map { it as? JsonObject }
        return deck.overlay(
            mapOf(
                "questions" to JsonArray(
                    interleaveByAuthoredPosition(existing, restored),
                ),
            ),
        )
    }
    val mergedDecks = myDecks.map(::withRestored) +
        copiedDecks.map(::withRestored)
    // Normalize instead of distinctBy(container, containerId, id):
    // that key collapsed distinct blank-id questions into one.
    val mergedPreserved = normalizePreservedEntries(
        preservedEntries(mine) + remappedEntries,
    )

    val repairs = SectionRepairs()
    val mergedExams = mergeKeepBothExams(
        mine = parseProperExams(mine, repairs),
        theirs = parseProperExams(theirs, repairs),
        idFactory = idFactory,
    )

    val fields = LinkedHashMap<String, JsonElement>(mine)
    fields["decks"] = JsonArray(mergedDecks)
    fields["exams"] = mergedExams.toJson()["exams"]!!
    fields["examAttempts"] = mergedExams.toJson()["examAttempts"]!!
    if (mergedPreserved.isNotEmpty()) {
        fields[PRESERVED_QUESTIONS_KEY] = JsonArray(mergedPreserved)
    } else {
        fields.remove(PRESERVED_QUESTIONS_KEY)
    }
    val stamps = mergedExams.attempts.mapNotNull { attempt ->
        attempt.paperFingerprint?.takeIf(::isExamPaperFingerprint)?.let {
            JsonObject(
                mapOf(
                    "attemptId" to JsonPrimitive(attempt.id),
                    "paperFingerprint" to JsonPrimitive(it),
                ),
            )
        }
    }
    if (stamps.isNotEmpty()) {
        fields[PRESERVED_ATTEMPT_FINGERPRINTS_KEY] = JsonArray(stamps)
    } else {
        fields.remove(PRESERVED_ATTEMPT_FINGERPRINTS_KEY)
    }
    return JsonObject(fields)
}

/** Exam/attempt half of Keep both; see [mergeKeepBothSnapshots]. */
fun mergeKeepBothExams(
    mine: ProperExamsBackup,
    theirs: ProperExamsBackup,
    idFactory: (String) -> String,
): ProperExamsBackup {
    val resultExams = mine.exams.toMutableList()
    val resultAttempts = mine.attempts.toMutableList()
    val myExamById = mine.exams.associateBy { it.id }
    val attemptIndexById = resultAttempts
        .mapIndexed { index, attempt -> attempt.id to index }
        .toMap()
        .toMutableMap()
    val copyByTheirExamId = HashMap<String, Exam>()
    // The factory is not trusted to be unique (the snapshot default
    // is constant within one merge): two divergent papers must land
    // as two copies, never one id holding two papers with attempts
    // from both pointing at it.
    val takenExamIds = (mine.exams.map { it.id } +
        theirs.exams.map { it.id }).toMutableSet()

    fun copyOf(theirExam: Exam): Exam =
        copyByTheirExamId.getOrPut(theirExam.id) {
            val minted = idFactory("conflict-exam")
                .takeIf { it.isNotBlank() } ?: "conflict-exam"
            var newId = minted
            var suffix = 2
            while (!takenExamIds.add(newId)) {
                newId = "$minted-$suffix"
                suffix++
            }
            val copy = theirExam.copy(
                id = newId,
                title = "${theirExam.title} (from other device)",
            )
            resultExams += copy
            copy
        }

    fun addAttempt(attempt: ExamAttempt) {
        attemptIndexById[attempt.id] = resultAttempts.size
        resultAttempts += attempt
    }

    fun moveAttempt(attemptId: String, toExamId: String) {
        val index = attemptIndexById[attemptId] ?: return
        resultAttempts[index] =
            resultAttempts[index].copy(examId = toExamId)
    }

    val theirAttemptsByExam = theirs.attempts.groupBy { it.examId }
    for (theirExam in theirs.exams) {
        val myExam = myExamById[theirExam.id]
        val theirAttempts = theirAttemptsByExam[theirExam.id].orEmpty()
        if (myExam == null) {
            // Unseen paper copies as-is; attempts keep pointing at
            // it. A duplicate id on their side keeps the first copy
            // instead of landing two papers under one id.
            if (resultExams.none { it.id == theirExam.id }) {
                resultExams += theirExam
            }
            for (attempt in theirAttempts) {
                val existingIndex = attemptIndexById[attempt.id]
                if (existingIndex == null) {
                    addAttempt(attempt)
                } else {
                    reconcileSeenAttempt(
                        attempt = attempt,
                        theirExam = theirExam,
                        resultExams = resultExams,
                        resultAttempts = resultAttempts,
                        existingIndex = existingIndex,
                        copyOf = ::copyOf,
                        moveAttempt = ::moveAttempt,
                    )
                }
            }
            continue
        }
        val myFingerprint = examPaperFingerprint(myExam)
        val theirFingerprint = examPaperFingerprint(theirExam)
        for (attempt in theirAttempts) {
            val existingIndex = attemptIndexById[attempt.id]
            when {
                existingIndex != null -> reconcileSeenAttempt(
                    attempt = attempt,
                    theirExam = theirExam,
                    resultExams = resultExams,
                    resultAttempts = resultAttempts,
                    existingIndex = existingIndex,
                    copyOf = ::copyOf,
                    moveAttempt = ::moveAttempt,
                )
                myFingerprint == theirFingerprint ->
                    addAttempt(attempt)
                attempt.paperFingerprint == myFingerprint ->
                    // Sat on my revision before their paper diverged.
                    addAttempt(attempt)
                else ->
                    // Their revision, or unstamped legacy: moves to a
                    // fresh-id copy instead of counting toward mine.
                    addAttempt(attempt.copy(examId = copyOf(theirExam).id))
            }
        }
    }
    // Orphan their-attempts (paper absent on their side): kept as
    // history when unseen; seen ones keep my assignment.
    val theirExamIds = theirs.exams.map { it.id }.toSet()
    for (attempt in theirs.attempts) {
        if (attempt.examId !in theirExamIds &&
            attempt.id !in attemptIndexById
        ) {
            addAttempt(attempt)
        }
    }
    return ProperExamsBackup(
        exams = resultExams,
        attempts = resultAttempts.sortedBy { it.submittedAt },
    )
}

/**
 * An attempt both sides hold: reconcile to the assignment whose
 * paper matches its stamp. Only moves when the stamp proves their
 * assignment and disproves mine — a stamp matching my assignment
 * (e.g. an earlier transfer's copy) is never undone.
 */
private fun reconcileSeenAttempt(
    attempt: ExamAttempt,
    theirExam: Exam,
    resultExams: List<Exam>,
    resultAttempts: List<ExamAttempt>,
    existingIndex: Int,
    copyOf: (Exam) -> Exam,
    moveAttempt: (String, String) -> Unit,
) {
    val stamp = attempt.paperFingerprint
        ?.takeIf(::isExamPaperFingerprint) ?: return
    val mineAttempt = resultAttempts[existingIndex]
    if (mineAttempt.examId == attempt.examId) return
    val myAssignment = resultExams.firstOrNull { it.id == mineAttempt.examId }
    val myFingerprint = myAssignment?.let(::examPaperFingerprint)
    if (stamp == myFingerprint) return // transfer stands; no undo
    if (stamp == examPaperFingerprint(theirExam)) {
        // Their assignment is the paper this attempt was marked on.
        val target = if (resultExams.any { it.id == theirExam.id } &&
            resultExams.first { it.id == theirExam.id } == theirExam
        ) {
            theirExam
        } else {
            copyOf(theirExam)
        }
        moveAttempt(attempt.id, target.id)
    }
}

private fun validEntries(element: JsonElement?): List<JsonObject> =
    (element as? JsonArray)
        ?.mapNotNull { it as? JsonObject }
        ?.filter { it.stringOrNull("id") != null }
        ?: emptyList()

private fun questionIds(deck: JsonObject): Set<String> =
    (deck["questions"] as? JsonArray)
        ?.mapNotNull { (it as? JsonObject)?.stringOrNull("id") }
        ?.toSet()
        ?: emptySet()

private fun preservedEntries(state: JsonObject): List<JsonObject> =
    normalizePreservedEntries(
        (state[PRESERVED_QUESTIONS_KEY] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            ?.filter { entry ->
                !entry.stringOrNull("container").isNullOrBlank() &&
                    !entry.stringOrNull("containerId").isNullOrBlank() &&
                    entry["question"] is JsonObject
            }
            ?: emptyList(),
    )

private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
