package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.BackupDeckDto
import io.github.frxdwashere.knowly.core.contracts.DeckDto
import io.github.frxdwashere.knowly.core.contracts.ParsedBackup
import io.github.frxdwashere.knowly.core.contracts.QuestionDto
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.backup.BackupSectionMarkers
import io.github.frxdwashere.knowly.data.library.backup.PRESERVED_QUESTIONS_KEY
import io.github.frxdwashere.knowly.data.library.backup.AchievementUnlockBackup
import io.github.frxdwashere.knowly.data.library.backup.normalizePreservedEntries
import io.github.frxdwashere.knowly.data.library.backup.parseBackupSections
import io.github.frxdwashere.knowly.data.library.backup.progressPayloadWithAchievements
import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.generation.ProfileKind
import io.github.frxdwashere.knowly.data.library.generation.ProfileIds
import io.github.frxdwashere.knowly.data.library.importing.StagedAnswerHistory
import io.github.frxdwashere.knowly.data.library.importing.StagedDeck
import io.github.frxdwashere.knowly.data.library.importing.StagedImport
import io.github.frxdwashere.knowly.data.library.importing.StagedOpaqueBlob
import io.github.frxdwashere.knowly.data.library.importing.StagedProgress
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestion
import io.github.frxdwashere.knowly.data.library.importing.StagedSessionSummary
import io.github.frxdwashere.knowly.data.library.importing.StagedSrsCard
import io.github.frxdwashere.knowly.data.library.importing.dedupeIds
import io.github.frxdwashere.knowly.data.library.importing.resolveChildIds
import java.security.MessageDigest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure contracts-DTO -> staged-import mapping (Wave 3 slice A).
 *
 * Identity policy (strict deck JSON carries no deck id) — Wave 4 C1:
 * - a strict deck import gets `deck-<slug>-<content-hash>`: the slug is
 *   only a readable prefix, identity is the SHA-256 of the canonical
 *   deck content. Re-importing identical content replaces the same-id
 *   deck (study state preserved); a same-title deck with different
 *   content gets a different id and is kept alongside, never silently
 *   replacing the existing deck. Titles differing only in punctuation
 *   or after the slug truncation point cannot collide.
 * - question ids are the authored ids when present, else
 *   `<deckId>-q<index+1>` in authored order; duplicates and generated
 *   collisions are suffixed deterministically (see resolveChildIds).
 * - backup deck/question ids are preserved verbatim; a missing deck id
 *   gets `deck-restored-<index+1>` (suffixed until unique), a missing
 *   question id gets the same `<deckId>-q<index+1>` scheme.
 *
 * Opaque preservation keys (see ExportMapping for the inverse):
 * - `state:<field>` for every AppState field the blob-promotion
 *   registry still classifies OPAQUE (results, labels, unknown fields,
 *   …). Modelled fields never stage a blob: decks/progress/settings/
 *   history map to their tables, and courses/courseProgress/modules/
 *   moduleProgress/cheatSheets promote to the v3 structured tables.
 *   A `meta:structured-promoted` marker records the promotion so
 *   export never falls back to a stale blob.
 * - `localContent`: the whole repaired envelope.
 * - `envelope:<field>` for unknown top-level backup fields, except
 *   the modelled additive sections (`answerHistory`, `studySystems`).
 * - `avatar`, `wallpaper`: top-level media strings (JSON string values).
 *
 * Backup sections outside the generations (Wave 3) are staged as
 * [io.github.frxdwashere.knowly.data.library.backup.ParsedBackupSections],
 * never as blobs: `state:journal`, `notes` and
 * `envelope:studySystems` blobs are not staged, and
 * `meta:*-promoted` markers record that the participant/study
 * tables are canonical so a stale blob can never resurrect on a
 * later export. The repository re-adds a fallback blob only when
 * no participant is registered for that section at confirm time.
 */

// ------------------------------------------------------------ identity

fun deckSlug(title: String): String {
    val slug = title.lowercase()
        .map { ch -> if (ch.isLetterOrDigit()) ch else '-' }
        .joinToString("")
        .replace(Regex("-+"), "-")
        .trim('-')
        .take(64)
        .trim('-')
    return slug.ifBlank { "untitled" }
}

/** Short stable content hash (FNV-1a 32-bit, hex) for generic pack ids. */
fun contentHash(text: String): String {
    var hash = -375076303 // 0x811c9dc5 as signed
    for (byte in text.toByteArray(Charsets.UTF_8)) {
        hash = hash xor (byte.toInt() and 0xff)
        hash *= 16777619 // 0x01000193
    }
    return (hash.toLong() and 0xffffffffL).toString(16).padStart(8, '0')
}

/** Canonical content fingerprint for strict-deck identity (C1). Every
 *  authored field participates, length-prefixed so field boundaries
 *  cannot be smuggled across values. */
fun strictDeckFingerprint(dto: DeckDto): String {
    val out = StringBuilder()
    fun field(value: String?) {
        if (value == null) {
            out.append("-1:")
        } else {
            out.append(value.length).append(':').append(value)
        }
        out.append('\n')
    }
    fun fields(values: List<String>) {
        out.append(values.size).append('\n')
        values.forEach { field(it) }
    }
    field(dto.title)
    field(dto.subject)
    field(dto.description)
    fields(dto.tags)
    field(dto.isSTEM?.toString())
    field(dto.needsEquations?.toString())
    field(dto.needsGraphs?.toString())
    field(dto.learningPathRaw?.toString())
    field(dto.lengthPreset)
    out.append(dto.questions.size).append('\n')
    for (q in dto.questions) {
        field(q.id)
        field(q.type.wireName)
        field(q.question)
        field(q.answer)
        field(q.difficulty)
        fields(q.options)
        fields(q.correctOptions)
        field(q.explanation)
        field(q.incorrectExplanation)
        field(q.concept)
        field(q.hint)
        fields(q.tags)
        fields(q.items)
        out.append(q.pairs.size).append('\n')
        for (pair in q.pairs) {
            field(pair.left)
            field(pair.right)
        }
        fields(q.blanks)
        fields(q.wordBank)
        field(q.tutor?.simple)
        field(q.tutor?.whyCorrect)
        field(q.tutor?.mnemonic)
        field(q.tutor?.example)
        val whyWrong = q.tutor?.whyWrong.orEmpty()
        out.append(whyWrong.size).append('\n')
        for (entry in whyWrong) {
            field(entry.option)
            field(entry.why)
        }
    }
    // Exam-grade questions are authored deck content too (29-type
    // unification): without them, two decks differing only in their
    // preserved pool minted the same content id and the second
    // import silently replaced the first. Appended only when
    // present, so native-only deck ids are unchanged. Raw JSON
    // text participates length-prefixed, like learningPathRaw.
    if (dto.preservedExamQuestions.isNotEmpty()) {
        out.append(dto.preservedExamQuestions.size).append('\n')
        for (raw in dto.preservedExamQuestions) {
            field(raw.toString())
        }
    }
    return out.toString()
}

/** SHA-256 hex (first 16 chars) of [text]; collision-safe identity. */
fun strongContentHash(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { byte ->
        (byte.toInt() and 0xff).toString(16).padStart(2, '0')
    }.take(16)
}

fun strictDeckId(dto: DeckDto): String =
    "deck-" + deckSlug(dto.title) + "-" + strongContentHash(strictDeckFingerprint(dto))

fun stagedQuestionId(deckId: String, dto: QuestionDto, index: Int): String =
    dto.id?.takeIf { it.isNotBlank() } ?: "$deckId-q${index + 1}"

// ------------------------------------------------------------ staged rows

fun questionDtoToStaged(
    deckId: String,
    dto: QuestionDto,
    index: Int,
    rawPayload: JsonObject? = null,
    resolvedQuestionId: String? = null,
): StagedQuestion {
    val questionId = resolvedQuestionId ?: stagedQuestionId(deckId, dto, index)
    // Backup restore passes the repaired raw question object so unknown
    // question fields survive; strict import rebuilds from the DTO.
    // Either way the stored payload carries the resolved id, and a
    // device-local potatoMode key never enters stored payloads (M1).
    val payload = stripPotatoModeFromObject(
        if (rawPayload != null) {
            rawPayload.overlay(mapOf("id" to JsonPrimitive(questionId)))
        } else {
            questionDtoToJson(dto, questionId)
        },
    )
    return StagedQuestion(
        deckId = deckId,
        questionId = questionId,
        type = dto.type.wireName,
        difficulty = dto.difficulty,
        concept = dto.concept,
        sortIndex = index,
        promptText = dto.question,
        answerText = dto.answer,
        payloadJson = payload.toJsonText(),
        searchBodyText = questionSearchBodyText(dto),
    )
}

fun progressToStaged(progress: Progress, payloadJson: String?): StagedProgress =
    StagedProgress(
        xp = progress.xp,
        lifetimeXp = progress.lifetimeXp,
        totalAnswered = progress.totalAnswered.toLong(),
        totalCorrect = progress.totalCorrect.toLong(),
        totalIncorrect = progress.totalIncorrect.toLong(),
        totalSkipped = progress.totalSkipped.toLong(),
        studyTimeMs = progress.studyTimeMs,
        streak = progress.streak,
        longestStreak = progress.longestStreak,
        lastStudyDay = progress.lastStudyDay,
        nightOwl = progress.nightOwl,
        earlyBird = progress.earlyBird,
        perfectQuizzes = progress.perfectQuizzes,
        quizzesCompleted = progress.quizzesCompleted,
        bestAccuracy = progress.bestAccuracy,
        bestCombo = progress.bestCombo,
        payloadJson = payloadJson,
    )

/** Deck study-state keys that live in srs_cards, not in deck payload_json. */
val deckStudyStateKeys: Set<String> = setOf(
    "questions", "srs", "masteredIds", "bookmarks", "suspended", "notes",
)

/** Deck payload_json: deck JSON minus questions and minus study state. */
fun deckPayloadJson(rawDeck: JsonObject): String =
    stripPotatoModeFromObject(rawDeck.withoutKeys(deckStudyStateKeys)).toJsonText()

// ------------------------------------------------------------ strict deck

/**
 * Strict deck / question-pack -> staged import for
 * applyDecksIntoActiveGeneration. Progress/settings/opaque untouched.
 */
fun deckDtoToStagedImport(
    dto: DeckDto,
    profileId: String = ProfileIds.LOCAL,
    nowMs: Long = 0L,
): StagedImport {
    val deckId = strictDeckId(dto)
    val payloadFields = LinkedHashMap<String, JsonElement>()
    payloadFields["title"] = JsonPrimitive(dto.title)
    payloadFields["subject"] = JsonPrimitive(dto.subject)
    dto.description?.let { payloadFields["description"] = JsonPrimitive(it) }
    if (dto.tags.isNotEmpty()) payloadFields["tags"] = stringArrayJson(dto.tags)
    dto.isSTEM?.let { payloadFields["isSTEM"] = JsonPrimitive(it) }
    dto.needsEquations?.let { payloadFields["needsEquations"] = JsonPrimitive(it) }
    dto.needsGraphs?.let { payloadFields["needsGraphs"] = JsonPrimitive(it) }
    dto.learningPathRaw?.let { payloadFields["learningPath"] = it }
    dto.lengthPreset?.let { payloadFields["lengthPreset"] = JsonPrimitive(it) }

    val deck = StagedDeck(
        deckId = deckId,
        title = dto.title,
        subject = dto.subject,
        description = dto.description,
        tags = dto.tags,
        isStem = dto.isSTEM,
        needsEquations = dto.needsEquations,
        needsGraphs = dto.needsGraphs,
        createdAtMs = nowMs,
        sortIndex = 0,
        payloadJson = JsonObject(payloadFields).toJsonText(),
    )
    return StagedImport(
        profileId = profileId,
        profileKind = ProfileKind.LOCAL,
        source = GenerationSource.DECK_IMPORT,
        decks = listOf(deck),
        opaqueBlobs = if (dto.preservedExamQuestions.isEmpty()) {
            emptyList()
        } else {
            listOf(
                StagedOpaqueBlob(
                    "state:$PRESERVED_QUESTIONS_KEY",
                    JsonArray(
                        preservedEntriesFor(
                            "deck", deckId, dto.preservedExamQuestions,
                        ),
                    ).toJsonText(),
                ),
            )
        },
        questions = run {
            val resolvedIds = resolveChildIds(deckId, dto.questions.map { it.id })
            dto.questions.mapIndexed { index, question ->
                questionDtoToStaged(
                    deckId, question, index,
                    resolvedQuestionId = resolvedIds[index],
                )
            }
        },
    )
}

// ------------------------------------------------------------ backup

/**
 * SRS/flag rows for one backup deck, from its raw `srs` map plus
 * masteredIds/bookmarks/suspended/notes. Rows are created for the union
 * of those keys, including orphans whose question was removed by a deck
 * update (C1/N2: preservation survives backup/restore).
 * A flag-only row (never reviewed) carries reps=0; the repository reads
 * reps==0 as "new" and export omits such rows from the `srs` map.
 */
fun backupDeckSrsCards(
    deckId: String,
    raw: JsonObject,
): List<StagedSrsCard> {
    val srsMap = raw["srs"] as? JsonObject
    val mastered = raw.stringList("masteredIds").toSet()
    val bookmarks = raw.stringList("bookmarks").toSet()
    val suspended = raw.stringList("suspended").toSet()
    val notes = (raw["notes"] as? JsonObject)?.entries
        ?.mapNotNull { (id, value) -> value.asStringOrNull()?.let { id to it } }
        ?.toMap() ?: emptyMap()

    val ids = LinkedHashSet<String>()
    srsMap?.keys?.let { ids += it }
    ids += mastered
    ids += bookmarks
    ids += suspended
    ids += notes.keys

    val knownSrsKeys = setOf(
        "ease", "interval", "due", "reps", "lapses", "lastReviewed", "streak",
    )
    return ids.map { questionId ->
        val card = srsMap?.get(questionId) as? JsonObject
        // Unknown SRS-card fields are preserved opaquely (M2), with any
        // device-local potatoMode stripped (M1).
        val unknown = card?.withoutKeys(knownSrsKeys)
            ?.let { stripPotatoModeFromObject(it) }
            ?.takeIf { it.isNotEmpty() }
        StagedSrsCard(
            deckId = deckId,
            questionId = questionId,
            // Corrupt-state repair (web #122): ease clamps to the
            // scheduler's [1.3, 3.0] band; an ease of 100 (or 0.1)
            // would poison every later interval computation.
            ease = card?.doubleOrNull("ease")
                ?.takeIf { it.isFinite() }?.coerceIn(1.3, 3.0) ?: 2.5,
            intervalDays = card?.doubleOrNull("interval")
                ?.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
            dueAtMs = (card?.longOrNull("due") ?: 0L).coerceAtLeast(0L),
            reps = (card?.longOrNull("reps") ?: 0L)
                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
            lapses = (card?.longOrNull("lapses") ?: 0L)
                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
            lastReviewedAtMs = (card?.longOrNull("lastReviewed") ?: 0L)
                .coerceAtLeast(0L),
            streak = (card?.longOrNull("streak") ?: 0L)
                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
            suspended = questionId in suspended,
            bookmarked = questionId in bookmarks,
            mastered = questionId in mastered,
            note = notes[questionId],
            payloadJson = unknown?.toJsonText(),
        )
    }
}

private fun backupDeckToStaged(
    dto: BackupDeckDto,
    deckId: String,
    sortIndex: Int,
): Pair<StagedDeck, List<StagedQuestion>> {
    val raw = dto.raw
    val deck = StagedDeck(
        deckId = deckId,
        title = dto.title,
        subject = dto.subject,
        description = raw.stringOrNull("description"),
        colorToken = raw.stringOrNull("color"),
        tags = raw.stringList("tags"),
        favorite = raw.boolOrNull("favorite") ?: false,
        isStem = raw.boolOrNull("isSTEM"),
        needsEquations = raw.boolOrNull("needsEquations"),
        needsGraphs = raw.boolOrNull("needsGraphs"),
        createdAtMs = raw.longOrNull("createdAt") ?: 0L,
        lastStudiedAtMs = raw.longOrNull("lastStudiedAt"),
        sortIndex = sortIndex,
        payloadJson = deckPayloadJson(raw),
    )
    // Raw question objects align with DTOs (parser drops from both);
    // zip only when sizes match, else rebuild from DTOs.
    val rawQuestions = (raw["questions"] as? JsonArray)
        ?.map { it as? JsonObject }
        ?.takeIf { it.size == dto.questions.size }
    val resolvedIds = resolveChildIds(deckId, dto.questions.map { it.id })
    val questions = dto.questions.mapIndexed { index, question ->
        questionDtoToStaged(
            deckId, question, index, rawQuestions?.get(index),
            resolvedQuestionId = resolvedIds[index],
        )
    }
    return deck to questions
}

/** state.history entries -> session summaries (payload kept verbatim). */
fun historyToStagedSessions(history: JsonElement?): List<StagedSessionSummary> {
    val entries = history as? JsonArray ?: return emptyList()
    // Authored ids reserved up front, as in dedupeIds: a minted
    // or suffixed id must never steal a later entry's authored id.
    val reserved = entries.mapNotNull { el ->
        (el as? JsonObject)?.stringOrNull("id")
            ?.takeIf { it.isNotBlank() }
    }.toSet()
    val seen = HashSet<String>()
    val seenAuthored = HashSet<String>()
    return entries.mapIndexedNotNull { index, el ->
        val entry = el as? JsonObject ?: return@mapIndexedNotNull null
        val authoredId = entry.stringOrNull("id")
            ?.takeIf { it.isNotBlank() }
        val sessionId = if (
            authoredId != null && seenAuthored.add(authoredId)
        ) {
            seen += authoredId
            authoredId
        } else {
            val base = authoredId ?: "history-${index + 1}"
            var candidate = base
            var suffix = 2
            while (candidate in seen || candidate in reserved) {
                candidate = "$base-$suffix"
                suffix++
            }
            seen += candidate
            candidate
        }
        val createdAt = entry.longOrNull("createdAt") ?: 0L
        val durationMs = entry.longOrNull("durationMs") ?: 0L
        val answered = (entry.longOrNull("answered") ?: 0L)
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val skipped = (entry.longOrNull("skipped") ?: 0L)
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val correctCount = (entry.longOrNull("correct") ?: 0L)
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        StagedSessionSummary(
            sessionId = sessionId,
            deckId = entry.stringOrNull("deckId"),
            mode = entry.stringOrNull("mode") ?: "study",
            startedAtMs = entry.longOrNull("startedAt")
                ?: (createdAt - durationMs).coerceAtLeast(0L),
            endedAtMs = entry.longOrNull("endedAt") ?: createdAt,
            total = maxOf(
                (entry.longOrNull("total") ?: (answered + skipped).toLong())
                    .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                correctCount,
            ),
            correct = correctCount,
            xpAwarded = (entry.longOrNull("xpEarned")
                ?: entry.longOrNull("xpAwarded") ?: 0L)
                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
            payloadJson = stripPotatoModeFromObject(entry).toJsonText(),
        )
    }
}

/**
 * Additive envelope `answerHistory` array -> staged events (H3).
 * Tolerant: non-array / non-object entries are skipped, duplicate
 * event ids are suffixed deterministically, out-of-range numbers are
 * clamped. Old backups have no such field and restore empty history;
 * old Android builds preserve the field opaquely as an unknown
 * envelope field, so nothing is lost in either direction.
 */
fun answerHistoryFromJson(element: JsonElement?): List<StagedAnswerHistory> {
    val entries = (element as? JsonArray)
        ?.mapNotNull { it as? JsonObject }
        ?: return emptyList()
    val resolvedIds = dedupeIds(
        entries.map { it.stringOrNull("eventId") },
        fallbackPrefix = "answer-event",
    )
    return entries.mapIndexedNotNull { index, entry ->
        val deckId = entry.stringOrNull("deckId")?.takeIf { it.isNotBlank() }
            ?: return@mapIndexedNotNull null
        val questionId = entry.stringOrNull("questionId")
            ?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
        val payload = when {
            entry["payload"] is JsonObject ->
                stripPotatoModeFromObject(entry["payload"] as JsonObject).toJsonText()
            entry.stringOrNull("payloadJson") != null -> entry.stringOrNull("payloadJson")
            else -> null
        }
        StagedAnswerHistory(
            eventId = resolvedIds[index],
            deckId = deckId,
            questionId = questionId,
            sessionId = entry.stringOrNull("sessionId"),
            answeredAtMs = (entry.longOrNull("answeredAtMs") ?: 0L).coerceAtLeast(0L),
            correct = entry.boolOrNull("correct"),
            grade = entry.stringOrNull("grade"),
            responseMs = entry.longOrNull("responseMs")?.coerceAtLeast(0L),
            xpAwarded = (entry.longOrNull("xpAwarded") ?: 0L)
                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
            payloadJson = payload,
        )
    }
}

/**
 * Parsed backup -> staged import for applyAsNewGeneration.
 * Settings JSON is stored with potatoMode stripped (again — the parser
 * already stripped it); opaque blobs preserve everything 0.1 does not
 * model so export can restore it.
 */
fun parsedBackupToStagedImport(
    backup: ParsedBackup,
    profileId: String = ProfileIds.LOCAL,
): StagedImport {
    val decks = mutableListOf<StagedDeck>()
    val questions = mutableListOf<StagedQuestion>()
    val srsCards = mutableListOf<StagedSrsCard>()
    val usedDeckIds = HashSet<String>()
    // Mirrors BackupParser: authored deck ids are reserved up
    // front so a minted/suffixed id never steals a later deck's.
    val reservedDeckIds = backup.decks.mapNotNull { dto ->
        dto.id?.takeIf { it.isNotBlank() }
    }.toSet()
    val seenAuthoredDeckIds = HashSet<String>()

    backup.decks.forEachIndexed { index, dto ->
        val authoredDeckId = dto.id?.takeIf { it.isNotBlank() }
        val deckId = if (
            authoredDeckId != null &&
            seenAuthoredDeckIds.add(authoredDeckId)
        ) {
            usedDeckIds += authoredDeckId
            authoredDeckId
        } else {
            val base = authoredDeckId
                ?: "deck-restored-${index + 1}"
            var candidate = base
            var suffix = 2
            while (candidate in usedDeckIds ||
                candidate in reservedDeckIds
            ) {
                candidate = "$base-$suffix"
                suffix++
            }
            usedDeckIds += candidate
            candidate
        }
        val (deck, deckQuestions) = backupDeckToStaged(dto, deckId, index)
        decks += deck
        questions += deckQuestions
        srsCards += backupDeckSrsCards(
            deckId = deckId,
            raw = dto.raw,
        )
    }

    val state = backup.state
    // Sections outside the generations: study-systems history,
    // productivity goal/journal, notebooks/media. Tolerant parse;
    // absent sections restore empty/default (whole-library replace).
    val parsedSections = parseBackupSections(
        state = state,
        notes = backup.notes,
        studySystemsElement = backup.unknownEnvelopeFields["studySystems"],
    )
    // Web backups carry unlocks only as progress ids (no
    // timestamps): union them into the unlock table with the
    // unknown-timestamp sentinel so achievements survive restore
    // on both surfaces. Study-section timestamps win when present.
    val progressUnlockIds = (state["progress"] as? JsonObject)
        ?.stringList("unlockedAchievements").orEmpty()
    val knownUnlockIds = parsedSections.studySystems.achievementUnlocks
        .map { it.id }.toSet()
    val backupSections = if (progressUnlockIds.any { it !in knownUnlockIds }) {
        parsedSections.copy(
            studySystems = parsedSections.studySystems.copy(
                achievementUnlocks = (
                    parsedSections.studySystems.achievementUnlocks +
                        progressUnlockIds
                            .filter { it.isNotBlank() && it !in knownUnlockIds }
                            .distinct()
                            .map { AchievementUnlockBackup(it, 0L) }
                    ).sortedBy { it.id },
            ),
        )
    } else {
        parsedSections
    }
    val progressObj = state["progress"] as? JsonObject
    val progress = progressToStaged(
        progress = progressFromJson(progressObj),
        payloadJson = progressPayloadWithAchievements(
            progressObj?.let { stripPotatoModeFromObject(it) },
            backupSections.studySystems.achievementUnlocks.map { it.id },
        )?.toJsonText(),
    )
    val settingsObj = (state["settings"] as? JsonObject) ?: JsonObject(emptyMap())
    // Daily goal normalized (clamped/defaulted) into the settings
    // mirror so web parity holds even for damaged backups.
    val settingsJson = stripPotatoModeFromObject(settingsObj)
        .overlay(
            mapOf(
                "dailyGoal" to JsonPrimitive(
                    backupSections.productivity.dailyGoal,
                ),
            ),
        ).toJsonText()

    // Answer history (H3): modelled from the additive envelope field
    // (or a state field of the same name from another producer), never
    // left as an opaque blob, so it lands in answer_history rows.
    val answerHistory = (
        answerHistoryFromJson(backup.unknownEnvelopeFields["answerHistory"]) +
            answerHistoryFromJson(state["answerHistory"])
        ).let { events ->
            val ids = dedupeIds(events.map { it.eventId }, "answer-event")
            events.mapIndexed { index, event -> event.copy(eventId = ids[index]) }
        }

    // Structured promotion (v3): courses/modules/cheat sheets and
    // their progress become modelled rows, never opaque blobs.
    val structuredImport = structuredFromBackupState(state)

    val opaque = mutableListOf<StagedOpaqueBlob>()
    // Exam-grade questions preserved from decks (BackupParser) and
    // checkpoints (structured import) share one side-channel blob;
    // export emits it so web can restore them. Normalization is
    // the identity rule: exact duplicates arriving via both the
    // stored blob and the extracted pool collapse to one (keeping
    // any authored position), while distinct blank-id questions
    // are minted stable ids instead of collapsing on a null key.
    val existingPreserved = (state[PRESERVED_QUESTIONS_KEY] as? JsonArray)
        ?.mapNotNull { it as? JsonObject }.orEmpty()
    if (existingPreserved.isNotEmpty() ||
        structuredImport.preservedExamQuestions.isNotEmpty()
    ) {
        opaque += StagedOpaqueBlob(
            "state:$PRESERVED_QUESTIONS_KEY",
            JsonArray(
                normalizePreservedEntries(
                    existingPreserved +
                        structuredImport.preservedExamQuestions,
                ),
            ).toJsonText(),
        )
    }
    for ((key, value) in state) {
        if (key in setOf(
                "decks", "progress", "settings", "version", "history",
                "answerHistory", "journal",
            ) || key in BlobPromotionRegistry.structuredFields ||
            key in BlobPromotionRegistry.examFields ||
            (key == PRESERVED_QUESTIONS_KEY &&
                (existingPreserved.isNotEmpty() ||
                    structuredImport.preservedExamQuestions.isNotEmpty()))
        ) {
            continue
        }
        opaque += StagedOpaqueBlob(
            "state:$key",
            stripPotatoMode(value).toJsonText(),
        )
    }
    // notes/journal are participant-modelled sections, not blobs.
    opaque += StagedOpaqueBlob(
        BackupSectionMarkers.PRODUCTIVITY_PROMOTED,
        JsonPrimitive(true).toJsonText(),
    )
    opaque += StagedOpaqueBlob(
        BackupSectionMarkers.NOTEBOOKS_PROMOTED,
        JsonPrimitive(true).toJsonText(),
    )
    opaque += StagedOpaqueBlob(
        "localContent",
        stripPotatoMode(backup.localContent).toJsonText(),
    )
    for ((key, value) in backup.unknownEnvelopeFields) {
        if (key == "answerHistory" || key == "studySystems") continue
        opaque += StagedOpaqueBlob(
            "envelope:$key",
            stripPotatoMode(value).toJsonText(),
        )
    }
    backup.avatar?.let { opaque += StagedOpaqueBlob("avatar", JsonPrimitive(it).toJsonText()) }
    backup.wallpaper?.let {
        opaque += StagedOpaqueBlob("wallpaper", JsonPrimitive(it).toJsonText())
    }

    opaque += StagedOpaqueBlob(
        BlobPromotionRegistry.PROMOTED_MARKER_KEY,
        stringArrayJson(BlobPromotionRegistry.structuredFields.sorted())
            .toJsonText(),
    )

    return StagedImport(
        profileId = profileId,
        profileKind = ProfileKind.LOCAL,
        source = GenerationSource.BACKUP_RESTORE,
        decks = decks,
        questions = questions + structuredImport.questions,
        srsCards = srsCards,
        progress = progress,
        sessionSummaries = historyToStagedSessions(state["history"]),
        answerHistory = answerHistory,
        settingsJson = settingsJson,
        opaqueBlobs = opaque,
        structured = structuredImport.structured,
        structuredDroppedEntries = structuredImport.droppedEntries,
        backupSections = backupSections,
        // State v10 carriage: papers + attempts replace whole with
        // the library (absent section = empty, never keep-current).
        properExams = backupSections.properExams.exams,
        properExamAttempts = backupSections.properExams.attempts,
    )
}

// ------------------------------------------------------------ demo seed

/**
 * Bundled demo seed (`{decks:[{id,title,subject,description,questions}]}`)
 * -> staged import for the DEMO profile. Tolerant: malformed decks or
 * questions are skipped, duplicate question ids are suffixed
 * deterministically (content is kept, H1). Demo content
 * is seeded once into its own generations and never exported/merged.
 */
fun demoSeedToStagedImport(seedJson: String): StagedImport {
    val root = parseJsonObjectOrNull(seedJson)
    val rawDecks = root?.get("decks") as? JsonArray ?: JsonArray(emptyList())
    val decks = mutableListOf<StagedDeck>()
    val questions = mutableListOf<StagedQuestion>()
    val usedDeckIds = HashSet<String>()

    rawDecks.forEachIndexed { deckIndex, el ->
        val raw = el as? JsonObject ?: return@forEachIndexed
        val deckId = raw.stringOrNull("id")?.takeIf { it.isNotBlank() }
            ?: return@forEachIndexed
        if (!usedDeckIds.add(deckId)) return@forEachIndexed
        val rawQuestions = raw["questions"] as? JsonArray ?: JsonArray(emptyList())
        val parsedQuestions = rawQuestions.mapIndexedNotNull { questionIndex, questionEl ->
            val questionObj = questionEl as? JsonObject
                ?: return@mapIndexedNotNull null
            val dto = questionJsonToDto(questionObj) ?: return@mapIndexedNotNull null
            Triple(questionIndex, dto, questionObj)
        }
        val resolvedIds = resolveChildIds(
            deckId,
            parsedQuestions.map { it.second.id },
        )
        val deckQuestions = parsedQuestions.mapIndexed { position, (index, dto, obj) ->
            questionDtoToStaged(
                deckId, dto, index, obj,
                resolvedQuestionId = resolvedIds[position],
            )
        }
        decks += StagedDeck(
            deckId = deckId,
            title = raw.stringOrNull("title") ?: "Demo deck",
            subject = raw.stringOrNull("subject") ?: "",
            description = raw.stringOrNull("description"),
            colorToken = raw.stringOrNull("color"),
            tags = raw.stringList("tags"),
            favorite = raw.boolOrNull("favorite") ?: false,
            isStem = raw.boolOrNull("isSTEM"),
            needsEquations = raw.boolOrNull("needsEquations"),
            needsGraphs = raw.boolOrNull("needsGraphs"),
            createdAtMs = raw.longOrNull("createdAt") ?: 0L,
            sortIndex = deckIndex,
            payloadJson = deckPayloadJson(raw),
        )
        questions += deckQuestions
    }

    return StagedImport(
        profileId = ProfileIds.DEMO,
        profileKind = ProfileKind.DEMO,
        source = GenerationSource.SEED,
        decks = decks,
        questions = questions,
        progress = StagedProgress(),
        settingsJson = JsonObject(emptyMap()).toJsonText(),
    )
}

/** True when a stored srs row is only a flag carrier (never reviewed). */
fun isFlagOnlySrs(reps: Int, lastReviewedAtMs: Long, intervalDays: Double): Boolean =
    reps == 0 && lastReviewedAtMs == 0L && intervalDays == 0.0

