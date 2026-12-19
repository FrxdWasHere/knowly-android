package io.github.frxdwashere.knowly.data.library.importing

import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.generation.ProfileKind

/**
 * Staged import model: the parsed, validated candidate content handed to the
 * data layer for transactional apply (blueprint section 7). Parsing and
 * strict/tolerant validation regimes live upstream in contracts; this layer
 * re-checks structural integrity ([validateStagedImport]) before any write
 * and then applies all-or-nothing. Pure DTOs + validation, unit-tested.
 */

data class StagedDeck(
    val deckId: String,
    val title: String,
    val subject: String = "",
    val description: String? = null,
    val colorToken: String? = null,
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    val isStem: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val createdAtMs: Long = 0,
    val lastStudiedAtMs: Long? = null,
    val sortIndex: Int = 0,
    /** Deck JSON minus questions (learning path, unknown fields). */
    val payloadJson: String? = null,
)

data class StagedQuestion(
    val deckId: String,
    val questionId: String,
    /** QuestionType wire name. */
    val type: String,
    val difficulty: String = "medium",
    val concept: String? = null,
    val sortIndex: Int = 0,
    val promptText: String = "",
    val answerText: String? = null,
    /** Complete structured question JSON, verbatim. */
    val payloadJson: String,
    /** Extra plain text for search (tags, explanation, options text). */
    val searchBodyText: String = "",
)

data class StagedSrsCard(
    val deckId: String,
    val questionId: String,
    val ease: Double = 2.5,
    val intervalDays: Double = 0.0,
    val dueAtMs: Long = 0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAtMs: Long = 0,
    val streak: Int = 0,
    val suspended: Boolean = false,
    val bookmarked: Boolean = false,
    val mastered: Boolean = false,
    val note: String? = null,
)

data class StagedProgress(
    val xp: Long = 0,
    val lifetimeXp: Long = 0,
    val totalAnswered: Long = 0,
    val totalCorrect: Long = 0,
    val totalIncorrect: Long = 0,
    val totalSkipped: Long = 0,
    val studyTimeMs: Long = 0,
    val streak: Int = 0,
    val longestStreak: Int = 0,
    val lastStudyDay: String? = null,
    val nightOwl: Boolean = false,
    val earlyBird: Boolean = false,
    val perfectQuizzes: Int = 0,
    val quizzesCompleted: Int = 0,
    val bestAccuracy: Double = 0.0,
    val bestCombo: Int = 0,
    val payloadJson: String? = null,
)

data class StagedSessionSummary(
    val sessionId: String,
    val deckId: String? = null,
    val mode: String = "study",
    val startedAtMs: Long = 0,
    val endedAtMs: Long = 0,
    val total: Int = 0,
    val correct: Int = 0,
    val xpAwarded: Int = 0,
    val payloadJson: String? = null,
)

data class StagedOpaqueBlob(
    val blobKey: String,
    val blobJson: String,
)

data class StagedImport(
    val profileId: String,
    val profileKind: ProfileKind = ProfileKind.LOCAL,
    val source: GenerationSource = GenerationSource.BACKUP_RESTORE,
    val decks: List<StagedDeck> = emptyList(),
    val questions: List<StagedQuestion> = emptyList(),
    val srsCards: List<StagedSrsCard> = emptyList(),
    val progress: StagedProgress? = null,
    val sessionSummaries: List<StagedSessionSummary> = emptyList(),
    /** Settings JSON with device/Potato fields already stripped upstream. */
    val settingsJson: String? = null,
    val opaqueBlobs: List<StagedOpaqueBlob> = emptyList(),
)

/**
 * Exact outcome of an apply attempt (blueprint section 7, stage REPORTED).
 * On failure [libraryUnchanged] is true and all counts are zero: the prior
 * generation is intact, never partially applied.
 */
data class ImportApplyReport(
    val generationId: String?,
    val previousGenerationId: String?,
    val addedDecks: Int = 0,
    val replacedDecks: Int = 0,
    val addedQuestions: Int = 0,
    val skippedDecks: Int = 0,
    val failedItems: Int = 0,
    val libraryUnchanged: Boolean = false,
    val problems: List<String> = emptyList(),
)

sealed interface ImportApplyResult {
    val report: ImportApplyReport

    data class Success(override val report: ImportApplyReport) : ImportApplyResult
    data class Failure(override val report: ImportApplyReport) : ImportApplyResult
}

/**
 * Structural integrity check run before any write. Returns problem strings
 * (empty = safe to apply). Content-level strictness (answer shapes, option
 * uniqueness, whyWrong coverage) is the contracts layer's job, upstream.
 */
fun validateStagedImport(staged: StagedImport): List<String> {
    val problems = mutableListOf<String>()
    if (staged.profileId.isBlank()) problems += "profile id is blank"

    val deckIds = HashSet<String>()
    for (deck in staged.decks) {
        if (deck.deckId.isBlank()) problems += "deck with blank id"
        if (!deckIds.add(deck.deckId)) problems += "duplicate deck id: ${deck.deckId}"
    }

    val questionKeys = HashSet<Pair<String, String>>()
    for (question in staged.questions) {
        if (question.questionId.isBlank()) {
            problems += "question with blank id in deck ${question.deckId}"
        }
        if (question.deckId !in deckIds) {
            problems += "question ${question.questionId} references unknown deck ${question.deckId}"
        }
        if (!questionKeys.add(question.deckId to question.questionId)) {
            problems += "duplicate question id ${question.questionId} in deck ${question.deckId}"
        }
        if (QuestionType.fromWireName(question.type) == null) {
            problems += "question ${question.questionId} has unknown type: ${question.type}"
        }
        if (question.payloadJson.isBlank()) {
            problems += "question ${question.questionId} has blank payload"
        }
    }

    val srsKeys = HashSet<Pair<String, String>>()
    for (card in staged.srsCards) {
        if (!srsKeys.add(card.deckId to card.questionId)) {
            problems += "duplicate SRS card for ${card.deckId}/${card.questionId}"
        }
        if ((card.deckId to card.questionId) !in questionKeys) {
            problems += "SRS card references unknown question ${card.deckId}/${card.questionId}"
        }
        if (!card.ease.isFinite() || !card.intervalDays.isFinite()) {
            problems += "SRS card ${card.deckId}/${card.questionId} has non-finite ease/interval"
        }
    }

    val sessionIds = HashSet<String>()
    for (session in staged.sessionSummaries) {
        if (session.sessionId.isBlank()) problems += "session summary with blank id"
        if (!sessionIds.add(session.sessionId)) {
            problems += "duplicate session id: ${session.sessionId}"
        }
    }

    val blobKeys = HashSet<String>()
    for (blob in staged.opaqueBlobs) {
        if (blob.blobKey.isBlank()) problems += "opaque blob with blank key"
        if (!blobKeys.add(blob.blobKey)) problems += "duplicate opaque blob key: ${blob.blobKey}"
    }

    return problems
}

/** Minimal JSON string-array encoding for tag storage (no JSON dep needed). */
fun jsonStringArray(values: List<String>): String =
    values.joinToString(prefix = "[", postfix = "]", separator = ",") { value ->
        buildString {
            append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch < ' ') {
                        append("\\u")
                        append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
                }
            }
            append('"')
        }
    }
