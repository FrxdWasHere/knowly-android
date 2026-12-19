package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.BackupDeckDto
import io.github.frxdwashere.knowly.core.contracts.DeckDto
import io.github.frxdwashere.knowly.core.contracts.ParsedBackup
import io.github.frxdwashere.knowly.core.contracts.QuestionDto
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.generation.ProfileKind
import io.github.frxdwashere.knowly.data.library.generation.ProfileIds
import io.github.frxdwashere.knowly.data.library.importing.StagedDeck
import io.github.frxdwashere.knowly.data.library.importing.StagedImport
import io.github.frxdwashere.knowly.data.library.importing.StagedOpaqueBlob
import io.github.frxdwashere.knowly.data.library.importing.StagedProgress
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestion
import io.github.frxdwashere.knowly.data.library.importing.StagedSessionSummary
import io.github.frxdwashere.knowly.data.library.importing.StagedSrsCard
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure contracts-DTO -> staged-import mapping (Wave 3 slice A).
 *
 * Identity policy (strict deck JSON carries no deck id):
 * - a strict deck import gets a deterministic id from its title slug
 *   (`deck-<slug>`), so re-importing the same titled deck replaces the
 *   same-id deck in the active generation (preview lists it as a
 *   duplicate first). The generic question-pack title "Imported Deck"
 *   also mixes in a short content hash so unrelated packs do not
 *   replace each other, while an exact re-import still replaces.
 * - question ids are the authored ids when present, else
 *   `<deckId>-q<index+1>` in authored order.
 * - backup deck/question ids are preserved verbatim; a missing deck id
 *   gets `deck-restored-<index+1>` (suffixed until unique), a missing
 *   question id gets the same `<deckId>-q<index+1>` scheme.
 *
 * Opaque preservation keys (see ExportMapping for the inverse):
 * - `state:<field>` for every AppState field other than
 *   decks/progress/settings/version (courses, modules, cheatSheets,
 *   results, labels, unknown fields, …). `state:history` is NOT opaque:
 *   it maps to session_summaries rows so finishSession appends merge
 *   into the exported history.
 * - `notes`, `localContent`: the whole repaired envelopes.
 * - `envelope:<field>` for unknown top-level backup fields.
 * - `avatar`, `wallpaper`: top-level media strings (JSON string values).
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

fun strictDeckId(dto: DeckDto): String {
    val base = "deck-" + deckSlug(dto.title)
    return if (dto.title == "Imported Deck") {
        val fingerprint = dto.questions.joinToString("\n") {
            "${it.type.wireName}|${it.question}|${it.answer}"
        }
        "$base-${contentHash(fingerprint)}"
    } else {
        base
    }
}

fun stagedQuestionId(deckId: String, dto: QuestionDto, index: Int): String =
    dto.id?.takeIf { it.isNotBlank() } ?: "$deckId-q${index + 1}"

// ------------------------------------------------------------ staged rows

fun questionDtoToStaged(
    deckId: String,
    dto: QuestionDto,
    index: Int,
    rawPayload: JsonObject? = null,
): StagedQuestion {
    val questionId = stagedQuestionId(deckId, dto, index)
    // Backup restore passes the repaired raw question object so unknown
    // question fields survive; strict import rebuilds from the DTO.
    // Either way the stored payload carries the resolved id.
    val payload = if (rawPayload != null) {
        rawPayload.overlay(mapOf("id" to JsonPrimitive(questionId)))
    } else {
        questionDtoToJson(dto, questionId)
    }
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
    rawDeck.withoutKeys(deckStudyStateKeys).toJsonText()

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
        questions = dto.questions.mapIndexed { index, question ->
            questionDtoToStaged(deckId, question, index)
        },
    )
}

// ------------------------------------------------------------ backup

/**
 * SRS/flag rows for one backup deck, from its raw `srs` map plus
 * masteredIds/bookmarks/suspended/notes. Rows are created for the union
 * of those keys, pruned to questions that actually exist in the deck.
 * A flag-only row (never reviewed) carries reps=0; the repository reads
 * reps==0 as "new" and export omits such rows from the `srs` map.
 */
fun backupDeckSrsCards(
    deckId: String,
    raw: JsonObject,
    questionIds: Set<String>,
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

    return ids.filter { it in questionIds }.map { questionId ->
        val card = srsMap?.get(questionId) as? JsonObject
        StagedSrsCard(
            deckId = deckId,
            questionId = questionId,
            ease = card?.doubleOrNull("ease")?.takeIf { it.isFinite() } ?: 2.5,
            intervalDays = card?.doubleOrNull("interval")?.takeIf { it.isFinite() } ?: 0.0,
            dueAtMs = card?.longOrNull("due") ?: 0L,
            reps = card?.longOrNull("reps")?.toInt() ?: 0,
            lapses = card?.longOrNull("lapses")?.toInt() ?: 0,
            lastReviewedAtMs = card?.longOrNull("lastReviewed") ?: 0L,
            streak = card?.longOrNull("streak")?.toInt() ?: 0,
            suspended = questionId in suspended,
            bookmarked = questionId in bookmarks,
            mastered = questionId in mastered,
            note = notes[questionId],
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
    val questions = dto.questions.mapIndexed { index, question ->
        questionDtoToStaged(deckId, question, index, rawQuestions?.get(index))
    }
    return deck to questions
}

/** state.history entries -> session summaries (payload kept verbatim). */
fun historyToStagedSessions(history: JsonElement?): List<StagedSessionSummary> {
    val entries = history as? JsonArray ?: return emptyList()
    val seen = HashSet<String>()
    return entries.mapIndexedNotNull { index, el ->
        val entry = el as? JsonObject ?: return@mapIndexedNotNull null
        var sessionId = entry.stringOrNull("id")?.takeIf { it.isNotBlank() }
            ?: "history-${index + 1}"
        if (!seen.add(sessionId)) {
            var suffix = 2
            while (!seen.add("$sessionId-$suffix")) suffix++
            sessionId = "$sessionId-$suffix"
        }
        val createdAt = entry.longOrNull("createdAt") ?: 0L
        val durationMs = entry.longOrNull("durationMs") ?: 0L
        val answered = entry.longOrNull("answered")?.toInt() ?: 0
        val skipped = entry.longOrNull("skipped")?.toInt() ?: 0
        StagedSessionSummary(
            sessionId = sessionId,
            deckId = entry.stringOrNull("deckId"),
            mode = entry.stringOrNull("mode") ?: "study",
            startedAtMs = entry.longOrNull("startedAt")
                ?: (createdAt - durationMs).coerceAtLeast(0L),
            endedAtMs = entry.longOrNull("endedAt") ?: createdAt,
            total = entry.longOrNull("total")?.toInt() ?: (answered + skipped),
            correct = entry.longOrNull("correct")?.toInt() ?: 0,
            xpAwarded = entry.longOrNull("xpEarned")?.toInt()
                ?: entry.longOrNull("xpAwarded")?.toInt() ?: 0,
            payloadJson = entry.toJsonText(),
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

    backup.decks.forEachIndexed { index, dto ->
        var deckId = dto.id?.takeIf { it.isNotBlank() } ?: "deck-restored-${index + 1}"
        if (!usedDeckIds.add(deckId)) {
            var suffix = 2
            while (!usedDeckIds.add("$deckId-$suffix")) suffix++
            deckId = "$deckId-$suffix"
        }
        val (deck, deckQuestions) = backupDeckToStaged(dto, deckId, index)
        decks += deck
        questions += deckQuestions
        srsCards += backupDeckSrsCards(
            deckId = deckId,
            raw = dto.raw,
            questionIds = deckQuestions.map { it.questionId }.toSet(),
        )
    }

    val state = backup.state
    val progressObj = state["progress"] as? JsonObject
    val progress = progressToStaged(
        progress = progressFromJson(progressObj),
        payloadJson = progressObj?.toJsonText(),
    )
    val settingsObj = (state["settings"] as? JsonObject) ?: JsonObject(emptyMap())
    val settingsJson = stripPotatoModeFromObject(settingsObj).toJsonText()

    val opaque = mutableListOf<StagedOpaqueBlob>()
    for ((key, value) in state) {
        if (key in setOf("decks", "progress", "settings", "version", "history")) continue
        opaque += StagedOpaqueBlob("state:$key", value.toJsonText())
    }
    opaque += StagedOpaqueBlob("notes", backup.notes.toJsonText())
    opaque += StagedOpaqueBlob(
        "localContent",
        stripPotatoMode(backup.localContent).toJsonText(),
    )
    for ((key, value) in backup.unknownEnvelopeFields) {
        opaque += StagedOpaqueBlob("envelope:$key", value.toJsonText())
    }
    backup.avatar?.let { opaque += StagedOpaqueBlob("avatar", JsonPrimitive(it).toJsonText()) }
    backup.wallpaper?.let {
        opaque += StagedOpaqueBlob("wallpaper", JsonPrimitive(it).toJsonText())
    }

    return StagedImport(
        profileId = profileId,
        profileKind = ProfileKind.LOCAL,
        source = GenerationSource.BACKUP_RESTORE,
        decks = decks,
        questions = questions,
        srsCards = srsCards,
        progress = progress,
        sessionSummaries = historyToStagedSessions(state["history"]),
        settingsJson = settingsJson,
        opaqueBlobs = opaque,
    )
}

// ------------------------------------------------------------ demo seed

/**
 * Bundled demo seed (`{decks:[{id,title,subject,description,questions}]}`)
 * -> staged import for the DEMO profile. Tolerant: malformed decks or
 * questions are skipped, duplicate ids keep the first copy. Demo content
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
        val usedQuestionIds = HashSet<String>()
        val deckQuestions = mutableListOf<StagedQuestion>()
        rawQuestions.forEachIndexed { questionIndex, questionEl ->
            val questionObj = questionEl as? JsonObject ?: return@forEachIndexed
            val dto = questionJsonToDto(questionObj) ?: return@forEachIndexed
            val staged = questionDtoToStaged(deckId, dto, questionIndex, questionObj)
            if (usedQuestionIds.add(staged.questionId)) deckQuestions += staged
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

