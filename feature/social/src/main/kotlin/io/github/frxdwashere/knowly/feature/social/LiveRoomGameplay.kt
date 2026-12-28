package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Live-room gameplay rules (Track V, wave 5), mirroring web
 * `1f31f7c` `src/lib/social/rooms.ts` + `room-logic.ts` +
 * `src/components/live/live-room-logic.ts` / `live-snapshot.ts`.
 *
 * Verified against web source: there is NO gameplay RPC. Start /
 * advance / finish / leave / heartbeat / answer are plain
 * PostgREST table writes on `live_rooms` / `live_room_players`
 * (RLS participant-only; host drives the room row, each player
 * writes only their own player row), grading is client-side
 * (`checkAnswer`), and scoring is `scoreLiveAnswer`. The only
 * RPCs in the flow are `join_live_room_by_code` (deliberately NOT
 * called on Android — docs/BACKEND-CONTRACT-GAPS.md §4) and
 * `read_shared_resource(p_token)` for the deck snapshot, whose
 * token only participants can see on the RLS-scoped room row.
 */

/** Per-question time limit (web LIVE_QUESTION_TIME_LIMIT_MS). */
const val LIVE_QUESTION_TIME_LIMIT_MS: Int = 30_000

/** Heartbeat cadence while inside a room (web LIVE_HEARTBEAT_INTERVAL_MS). */
const val LIVE_HEARTBEAT_INTERVAL_MS: Long = 20_000L

/** One stored answer (`live_room_players.answers` JSONB element). */
data class LiveRoomAnswer(
    val questionIndex: Int,
    val correct: Boolean,
    val timeMs: Int,
)

/**
 * Web `scoreLiveAnswer`: 10 per correct answer plus a speed bonus
 * of up to 5 (faster = more); wrong answers score 0.
 */
fun liveScoreAnswer(
    correct: Boolean,
    timeMs: Int,
    questionTimeLimitMs: Int = LIVE_QUESTION_TIME_LIMIT_MS,
): Int {
    if (!correct) return 0
    val bonus = max(
        0,
        (5.0 * (1.0 - timeMs.toDouble() / max(1, questionTimeLimitMs)))
            .roundToInt(),
    )
    return 10 + bonus
}

/**
 * Web `seededShuffle` verbatim: FNV-1a hash of the seed string
 * (UTF-16 code units, matching JS `charCodeAt`) feeding mulberry32,
 * then Fisher–Yates. Every client with the same snapshot + seed
 * derives the identical question order; answers are submitted by
 * index, so this must never drift from web.
 */
fun <T> liveSeededShuffle(items: List<T>, seed: String): List<T> {
    val copy = items.toMutableList()
    var hash = 0x811c9dc5.toInt()
    for (ch in seed) {
        hash = hash xor ch.code
        hash *= 0x01000193
    }
    var state = hash
    fun random(): Double {
        state += 0x6d2b79f5
        var t = state
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + ((t xor (t ushr 7)) * (t or 61)))
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() /
            4294967296.0
    }
    for (i in copy.lastIndex downTo 1) {
        val j = (random() * (i + 1)).toInt().coerceIn(0, i)
        val tmp = copy[i]; copy[i] = copy[j]; copy[j] = tmp
    }
    return copy
}

/**
 * Display shuffle for one question's choices/items: seeded per
 * player+room+question so recomposition never reshuffles, and
 * never the stored order for 2+ items (stored order IS the answer
 * for ordering / word-bank pools).
 */
fun liveDisplayShuffle(items: List<String>, seed: String): List<String> {
    if (items.size < 2) return items
    val shuffled = liveSeededShuffle(items, seed)
    return if (shuffled == items) shuffled.reversed() else shuffled
}

/**
 * Web `selectRoomQuestions`: eligible pool, seeded shuffle, first
 * [count]. Fewer than [count] back means the snapshot cannot fill
 * the room — callers surface that, never pad or invent questions.
 */
fun selectLiveRoomQuestions(
    questions: List<Question>,
    seed: String,
    count: Int,
): List<Question> {
    val playable = questions.filter { it.type in LIVE_ROOM_QUESTION_TYPES }
    return liveSeededShuffle(playable, seed).take(max(0, count))
}

/** Grade one live answer with the shared domain grader (web checkAnswer). */
fun liveGradeAnswer(question: Question, submission: AnswerSubmission): Boolean =
    grade(question, submission).correct

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }

private fun JsonObject.strList(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty().mapNotNull {
        (it as? JsonPrimitive)?.content?.takeIf { v -> v.isNotBlank() }
    }

/**
 * Parse the `questions` array of a deck share snapshot (web
 * `share-content.ts` sharedQuestionSchema) into domain questions.
 * Ineligible types (flashcard / exam-grade / unknown) and
 * ungradeable rows are dropped, mirroring web's per-question
 * validation in `createViewerDeckCopy`; order is preserved so the
 * seeded selection matches every other client.
 */
fun parseLiveSnapshotQuestions(
    payload: JsonObject,
    types: Set<QuestionType> = LIVE_ROOM_QUESTION_TYPES,
): List<Question> {
    val rows = payload["questions"] as? JsonArray ?: return emptyList()
    return rows.mapNotNull { element ->
        val row = element as? JsonObject ?: return@mapNotNull null
        val type = row.str("type")?.let { QuestionType.fromWireName(it) }
            ?: return@mapNotNull null
        if (type !in types) return@mapNotNull null
        val prompt = row.str("question") ?: return@mapNotNull null
        val pairs = (row["pairs"] as? JsonArray).orEmpty().mapNotNull { p ->
            val pair = p as? JsonObject ?: return@mapNotNull null
            val left = pair.str("left") ?: return@mapNotNull null
            val right = pair.str("right") ?: return@mapNotNull null
            MatchPair(left, right)
        }.ifEmpty {
            val lefts = row.strList("matchingLeft")
            val rights = row.strList("matchingRight")
            if (lefts.size == rights.size) {
                lefts.zip(rights) { l, r -> MatchPair(l, r) }
            } else {
                emptyList()
            }
        }
        val question = Question(
            id = QuestionId(row.str("id") ?: prompt.hashCode().toString()),
            type = type,
            question = prompt,
            answer = row.str("answer").orEmpty(),
            difficulty = row.str("difficulty")
                ?.let { Difficulty.fromWireName(it) } ?: Difficulty.MEDIUM,
            options = row.strList("options"),
            correctOptions = row.strList("correctOptions"),
            items = row.strList("items"),
            pairs = pairs,
            blanks = row.strList("blanks"),
            wordBank = row.strList("wordBank"),
            explanation = row.str("explanation"),
            incorrectExplanation = row.str("incorrectExplanation"),
            concept = row.str("concept"),
            hint = row.str("hint"),
        )
        question.takeIf { isGradeableLiveQuestion(it) }
    }
}

private fun isGradeableLiveQuestion(q: Question): Boolean = when (q.type) {
    QuestionType.MULTIPLE_CHOICE ->
        q.options.size >= 2 && q.answer.isNotBlank()
    QuestionType.TRUE_FALSE -> q.answer.isNotBlank()
    QuestionType.MULTIPLE_SELECT ->
        q.options.size >= 2 && q.correctOptions.isNotEmpty()
    QuestionType.FILL_BLANK, QuestionType.SHORT_ANSWER ->
        q.answer.isNotBlank()
    QuestionType.ORDERING -> q.items.size >= 2
    QuestionType.MATCHING -> q.pairs.size >= 2
    QuestionType.WORD_BANK -> q.blanks.isNotEmpty() && q.wordBank.isNotEmpty()
    // Live rooms exclude flashcards via LIVE_ROOM_QUESTION_TYPES
    // before this check; duels include them (self-graded), so a
    // flashcard is gradeable when it carries an answer to reveal.
    QuestionType.FLASHCARD -> q.answer.isNotBlank()
}

/** Parse a stored `answers` JSONB array; malformed entries are skipped. */
fun parseLiveAnswers(element: kotlinx.serialization.json.JsonElement?): List<LiveRoomAnswer> {
    val array = element as? JsonArray ?: return emptyList()
    return array.mapNotNull { entry ->
        val obj = entry as? JsonObject ?: return@mapNotNull null
        val index = obj["questionIndex"]?.jsonPrimitive?.content
            ?.toIntOrNull() ?: return@mapNotNull null
        val correct = obj["correct"]?.jsonPrimitive?.content
            ?.toBooleanStrictOrNull() ?: return@mapNotNull null
        val timeMs = obj["timeMs"]?.jsonPrimitive?.content
            ?.toIntOrNull() ?: 0
        LiveRoomAnswer(index, correct, timeMs)
    }
}

// -- State machine (web room-logic.ts reduceRoomState) --

private fun conflict(): Nothing =
    throw SocialException(SocialFailure.ROOM_LOCKED)

/** Players still in the room (left_at null). */
fun liveActivePlayers(players: List<LiveRoomPlayer>): List<LiveRoomPlayer> =
    players.filter { !it.hasLeft }

/** Start guard: lobby, host only, at least 2 active players. */
fun requireLiveStart(room: LiveRoom, players: List<LiveRoomPlayer>, me: AccountId) {
    if (room.status != LiveRoomStatus.LOBBY) conflict()
    if (!room.isHost(me)) conflict()
    if (liveActivePlayers(players).size < 2) conflict()
}

/** Advance guard: active, host only. Returns the next room state. */
fun liveAdvanceTarget(room: LiveRoom, me: AccountId): LiveRoom {
    if (room.status != LiveRoomStatus.ACTIVE) conflict()
    if (!room.isHost(me)) conflict()
    val next = room.currentQuestionIndex + 1
    return if (next >= room.questionCount) {
        room.copy(
            status = LiveRoomStatus.FINISHED,
            statusWire = "finished",
            // Web advanceRoomQuestion patches only status +
            // finished_at; the DB index stays on the last question.
            currentQuestionIndex = room.currentQuestionIndex,
        )
    } else {
        room.copy(currentQuestionIndex = next)
    }
}

/** Finish guard: active, host only. */
fun requireLiveFinish(room: LiveRoom, me: AccountId) {
    if (room.status != LiveRoomStatus.ACTIVE) conflict()
    if (!room.isHost(me)) conflict()
}

/**
 * Leave transition (web room-logic leave): host migration to the
 * earliest-joined remaining player in lobby or active; the room
 * finishes when the host leaves an active room with nobody left.
 * Returns the room patch to persist (host/status may be unchanged).
 */
fun liveLeaveTarget(
    room: LiveRoom,
    players: List<LiveRoomPlayer>,
    me: AccountId,
): LiveRoom {
    val mine = players.firstOrNull { it.userId == me && !it.hasLeft }
        ?: throw SocialException(SocialFailure.NOT_MEMBER)
    val remaining = liveActivePlayers(players).filter { it.userId != mine.userId }
    if (!room.isHost(me)) return room
    return when {
        remaining.isNotEmpty() -> room.copy(
            hostId = remaining
                .sortedWith(
                    compareBy<LiveRoomPlayer> { it.joinedAtEpochMs }
                        .thenBy { it.userId.value },
                )
                .first().userId,
        )
        room.status == LiveRoomStatus.ACTIVE -> room.copy(
            status = LiveRoomStatus.FINISHED,
            statusWire = "finished",
        )
        else -> room
    }
}

/**
 * Answer guard: room active, answer is for the current question,
 * player still in the room, and no stored answer for that index
 * yet (answer-once; the stored array is the record, so a refresh
 * mid-question cannot score twice).
 */
fun requireLiveAnswer(
    room: LiveRoom,
    player: LiveRoomPlayer?,
    answer: LiveRoomAnswer,
) {
    if (player == null || player.hasLeft) {
        throw SocialException(SocialFailure.NOT_MEMBER)
    }
    if (room.status != LiveRoomStatus.ACTIVE) conflict()
    if (answer.questionIndex != room.currentQuestionIndex) conflict()
    if (player.hasAnswered(answer.questionIndex)) conflict()
}
