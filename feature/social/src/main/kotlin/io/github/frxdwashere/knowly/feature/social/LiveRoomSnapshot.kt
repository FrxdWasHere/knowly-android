package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionType
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Live-room deck snapshot prep (Track U), mirroring web `1f31f7c`
 * `src/components/live/live-snapshot.ts` +
 * `src/lib/share-content.ts` (`buildDeckShareSnapshot`) +
 * `src/lib/share-links.ts` (`saveShareLink`):
 *
 * - There is no `deck_snapshots` table. A room's
 *   `deck_snapshot_id` IS a share-link token: the full deck
 *   snapshot JSON lives in `share_links.payload`, read back by
 *   every player through the `read_shared_resource` RPC, and each
 *   client derives the same question sequence from snapshot +
 *   room seed + count.
 * - The snapshot is stripped to the live-room eligible pool
 *   (web `liveRoomEligibleQuestions`): the eight raceable types.
 *   Flashcards (self-graded) and exam-grade types never enter it,
 *   so every client version derives the identical sequence. The
 *   learning path is omitted for the same reason (web strips it:
 *   it references question ids that may have been stripped).
 * - The share row uses a scoped one-off resource id
 *   (`live-room:<random>`, never the deck's own id — SEC-08:
 *   `saveShareLink` upserts on owner/type/id, so reusing the deck
 *   id would downgrade the host's existing restricted share link
 *   to anyone-with-token), visibility `anyone`, and a 7-day
 *   expiry. The token is only visible to room participants (the
 *   room row is RLS participant-only).
 */

/** Web `LIVE_ROOM_QUESTION_TYPES`: every native type but flashcard. */
val LIVE_ROOM_QUESTION_TYPES: Set<QuestionType> = setOf(
    QuestionType.MULTIPLE_CHOICE,
    QuestionType.MULTIPLE_SELECT,
    QuestionType.TRUE_FALSE,
    QuestionType.FILL_BLANK,
    QuestionType.SHORT_ANSWER,
    QuestionType.ORDERING,
    QuestionType.MATCHING,
    QuestionType.WORD_BANK,
)

/** Questions a live room may ask from [deck], in authored order. */
fun liveRoomEligibleQuestions(deck: Deck): List<Question> =
    deck.questions.filter { it.type in LIVE_ROOM_QUESTION_TYPES }

/** Deck-picker row: what the create form shows before hosting. */
data class LiveRoomDeckOption(
    val deckId: String,
    val title: String,
    /** Raceable questions in the deck (the snapshot pool size). */
    val eligibleCount: Int,
    val totalCount: Int,
) {
    val canHost: Boolean get() = eligibleCount > 0
}

fun Deck.toLiveRoomDeckOption(): LiveRoomDeckOption = LiveRoomDeckOption(
    deckId = id.value,
    title = title,
    eligibleCount = liveRoomEligibleQuestions(this).size,
    totalCount = questions.size,
)

/**
 * The snapshot stage of hosting failed (share-link write), as
 * opposed to the room insert itself. The UI says which step
 * failed; no room exists when this is thrown. When the room
 * insert fails after a snapshot was saved, the scoped snapshot
 * row simply expires unused after 7 days (web behaves the same).
 */
class LiveRoomSnapshotException(
    cause: Throwable? = null,
) : Exception("live-room deck snapshot could not be saved", cause)

/** Web SEC-32 client mirror of the database payload cap. */
const val SHARE_SNAPSHOT_MAX_CHARS: Int = 10 * 1024 * 1024

/** Scoped snapshot links expire after the event (web: 7 days). */
const val LIVE_ROOM_SNAPSHOT_TTL_MS: Long = 7L * 24 * 60 * 60 * 1000

private val HEX_COLOR = Regex("^#[0-9a-fA-F]{6}$")

/**
 * `buildDeckShareSnapshot` for the eligible pool only, as the
 * JSON object stored in `share_links.payload` (web
 * `ShareSnapshot` v1, `resourceType: "deck"`). Field-for-field
 * with web `publicQuestion`: answers are included (players grade
 * locally against the snapshot), empty structured fields are
 * omitted (the reader treats absent and empty the same), and a
 * non-hex colour token (`var(--deck-1)`) is omitted instead of
 * shipped for the reader to drop (web `parseShareSnapshot`
 * SEC-35). No learning path / stages, ever.
 */
fun buildLiveRoomDeckSnapshot(
    deck: Deck,
    eligible: List<Question> = liveRoomEligibleQuestions(deck),
): JsonObject {
    return buildJsonObject {
        put("version", 1)
        put("resourceType", "deck")
        put("title", deck.title)
        put("subject", deck.subject)
        deck.description?.let { put("description", it) }
        if (HEX_COLOR.matches(deck.color)) put("color", deck.color)
        putJsonArray("tags") { deck.tags.forEach { add(JsonPrimitive(it)) } }
        deck.isSTEM?.let { put("isSTEM", it) }
        deck.needsEquations?.let { put("needsEquations", it) }
        deck.needsGraphs?.let { put("needsGraphs", it) }
        putJsonArray("questions") {
            eligible.forEach { add(publicQuestion(it)) }
        }
    }
}

private fun stringArray(values: List<String>): JsonArray =
    buildJsonArray { values.forEach { add(JsonPrimitive(it)) } }

internal fun publicQuestion(question: Question): JsonObject =
    buildJsonObject {
        put("id", question.id.value)
        put("type", question.type.wireName)
        put("question", question.question)
        put("difficulty", question.difficulty.wireName)
        question.concept?.let { put("concept", it) }
        if (question.tags.isNotEmpty()) put("tags", stringArray(question.tags))
        if (question.options.isNotEmpty()) {
            put("options", stringArray(question.options))
        }
        if (question.items.isNotEmpty()) {
            put("items", stringArray(question.items))
        }
        if (question.pairs.isNotEmpty()) {
            putJsonArray("pairs") {
                question.pairs.forEach { pair ->
                    add(
                        buildJsonObject {
                            put("left", pair.left)
                            put("right", pair.right)
                        },
                    )
                }
            }
        }
        if (question.wordBank.isNotEmpty()) {
            put("wordBank", stringArray(question.wordBank))
        }
        // Flat wire answer re-derived from the structured fields
        // (web stores `question.answer`; Android's canonical form
        // is the same string, derived rather than cached).
        put("answer", question.canonicalAnswer())
        if (question.correctOptions.isNotEmpty()) {
            put("correctOptions", stringArray(question.correctOptions))
        }
        if (question.blanks.isNotEmpty()) {
            put("blanks", stringArray(question.blanks))
        }
        question.explanation?.let { put("explanation", it) }
        question.hint?.let { put("hint", it) }
        question.incorrectExplanation?.let {
            put("incorrectExplanation", it)
        }
        question.tutor?.let { tutor ->
            putJsonObject("tutor") {
                tutor.simple?.let { put("simple", it) }
                tutor.whyCorrect?.let { put("whyCorrect", it) }
                tutor.mnemonic?.let { put("mnemonic", it) }
                tutor.example?.let { put("example", it) }
                if (tutor.whyWrong.isNotEmpty()) {
                    putJsonArray("whyWrong") {
                        tutor.whyWrong.forEach { entry ->
                            add(
                                buildJsonObject {
                                    put("option", entry.option)
                                    put("why", entry.why)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

/**
 * Share-link tokens (web `createShareToken`): 32 random bytes,
 * base64url without padding — exactly 43 chars, matching the DB
 * check `^[A-Za-z0-9_-]{43}$` on `share_links.share_token`. The
 * token is client-generated; the row id is a separate uuid.
 */
object ShareTokens {
    const val LENGTH: Int = 43

    private val pattern = Regex("^[A-Za-z0-9_-]{43}$")
    private val secureRandom = SecureRandom()

    /** [nextBytes] is injectable for tests; production is SecureRandom. */
    fun generate(
        nextBytes: (ByteArray) -> Unit = { secureRandom.nextBytes(it) },
    ): String {
        val bytes = ByteArray(32)
        nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString(bytes)
    }

    fun isValid(token: String): Boolean = pattern.matches(token)
}

/**
 * `buildDeckShareSnapshot` for an ordinary deck share link (web
 * share-content.ts): the WHOLE deck — every question, flashcards
 * included — frozen into `share_links.payload`. Unlike the
 * live-room snapshot nothing is stripped to a raceable pool; the
 * reader/importer validates the snapshot on open. Learning-path
 * data is not modelled on Android [Deck] (backup preservation
 * only), so it is omitted rather than invented.
 */
fun buildDeckShareSnapshot(deck: Deck): JsonObject = buildJsonObject {
    put("version", 1)
    put("resourceType", "deck")
    put("title", deck.title)
    put("subject", deck.subject)
    deck.description?.let { put("description", it) }
    if (HEX_COLOR.matches(deck.color)) put("color", deck.color)
    putJsonArray("tags") { deck.tags.forEach { add(JsonPrimitive(it)) } }
    deck.isSTEM?.let { put("isSTEM", it) }
    deck.needsEquations?.let { put("needsEquations", it) }
    deck.needsGraphs?.let { put("needsGraphs", it) }
    putJsonArray("questions") {
        deck.questions.forEach { add(publicQuestion(it)) }
    }
}

/** Copyable app link for a share token: `knowly://share/<token>`. */
fun shareDeepLink(token: String): String = "knowly://share/$token"
