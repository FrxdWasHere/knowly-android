package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import java.security.SecureRandom

/**
 * Live-room domain (Track R, wave 4), mirroring web `1f31f7c`
 * (`src/lib/social/types.ts` LiveRoom/LiveRoomPlayer,
 * `src/lib/social/rooms.ts`, `src/components/live/`): lifecycle
 * lobby → active → finished, host drives transitions, players join
 * by 6-char code. Android deliberately does NOT call
 * `join_live_room_by_code` — its identity-check ordering is
 * unverified (docs/BACKEND-CONTRACT-GAPS.md §4) — so these models
 * only cover rooms the signed-in user already hosts or plays in
 * (RLS participant-only reads), plus host-side creation.
 */
enum class LiveRoomStatus {
    LOBBY,
    ACTIVE,
    FINISHED,

    /** Server sent a status this client does not know; shown as-is. */
    UNKNOWN,
    ;

    companion object {
        fun fromWire(value: String?): LiveRoomStatus = when (value) {
            "lobby" -> LOBBY
            "active" -> ACTIVE
            "finished" -> FINISHED
            else -> UNKNOWN
        }
    }
}

data class LiveRoom(
    val id: String,
    /** 6-char join code, unambiguous alphabet (no 0/O, 1/I/L). */
    val code: String,
    val hostId: AccountId,
    val deckTitle: String,
    val questionCount: Int,
    val currentQuestionIndex: Int,
    val status: LiveRoomStatus,
    /** Raw server status, kept so UNKNOWN can still be displayed. */
    val statusWire: String = "",
    val createdAtEpochMs: Long = 0L,
    val finishedAtEpochMs: Long? = null,
    /** Share-link token holding the deck snapshot (web live-snapshot.ts). */
    val deckSnapshotId: String = "",
    /** Seed deriving the shared question order on every client. */
    val seed: String = "",
) {
    fun isHost(me: AccountId?): Boolean = me != null && hostId == me
}

data class LiveRoomPlayer(
    val id: String,
    val roomId: String,
    val userId: AccountId,
    val displayName: String,
    val score: Int = 0,
    val correctCount: Int = 0,
    /** Answers recorded so far (length of the server answers array). */
    val answeredCount: Int = 0,
    val joinedAtEpochMs: Long = 0L,
    val leftAtEpochMs: Long? = null,
    /** Stored answers (server JSONB array); the answer-once record. */
    val answers: List<LiveRoomAnswer> = emptyList(),
) {
    val hasLeft: Boolean get() = leftAtEpochMs != null

    fun hasAnswered(questionIndex: Int): Boolean =
        answers.any { it.questionIndex == questionIndex }

    fun answerFor(questionIndex: Int): LiveRoomAnswer? =
        answers.firstOrNull { it.questionIndex == questionIndex }
}

/**
 * Presence as the UI may honestly show it. [UNKNOWN] is the state
 * whenever realtime is not joined: a player absent from a presence
 * set we never received is not "away", and labelling them so would
 * be inventing data. Web `buildLeaderboard` assumes a live presence
 * set; Android only gets one when the private channel joins.
 */
enum class LivePlayerPresence { ONLINE, AWAY, LEFT, UNKNOWN }

data class LiveLeaderboardRow(
    val player: LiveRoomPlayer,
    val rank: Int,
    val presence: LivePlayerPresence,
)

/**
 * Ranked players: score desc, correct desc, earliest join first
 * (web `rankRoomPlayers` rule — one ranking for every client).
 * [presentUserIds] null means presence is unknown (realtime not
 * joined); non-null is the live presence set.
 */
fun liveLeaderboard(
    players: List<LiveRoomPlayer>,
    presentUserIds: Set<String>?,
): List<LiveLeaderboardRow> = players
    .sortedWith(
        compareByDescending<LiveRoomPlayer> { it.score }
            .thenByDescending { it.correctCount }
            .thenBy { it.joinedAtEpochMs }
            .thenBy { it.userId.value },
    )
    .mapIndexed { index, player ->
        LiveLeaderboardRow(
            player = player,
            rank = index + 1,
            presence = when {
                player.hasLeft -> LivePlayerPresence.LEFT
                presentUserIds == null -> LivePlayerPresence.UNKNOWN
                player.userId.value in presentUserIds ->
                    LivePlayerPresence.ONLINE
                else -> LivePlayerPresence.AWAY
            },
        )
    }

/**
 * Which question number (1-based) to display, or null outside an
 * active room. The DB row is truth; the host's `question` broadcast
 * is only a nudge (web live-room.tsx), so a broadcast ahead of the
 * row shows as "starting" via [liveBroadcastAhead] rather than
 * silently replacing the row's index.
 */
fun liveDisplayQuestionNumber(room: LiveRoom): Int? {
    if (room.status != LiveRoomStatus.ACTIVE || room.questionCount <= 0) {
        return null
    }
    return (room.currentQuestionIndex + 1).coerceIn(1, room.questionCount)
}

/** Broadcast index (0-based) strictly ahead of the DB row, if any. */
fun liveBroadcastAhead(room: LiveRoom, broadcastIndex: Int?): Int? {
    if (broadcastIndex == null) return null
    if (room.status != LiveRoomStatus.ACTIVE) return null
    if (broadcastIndex <= room.currentQuestionIndex) return null
    if (broadcastIndex >= room.questionCount) return null
    return broadcastIndex
}

/**
 * Invite/live-room codes (web `invite-codes.ts`): 6 characters from
 * an unambiguous alphabet — no 0, O, 1, I, L — matching the DB rule
 * `^[A-HJ-NP-Z2-9]{6}$` on `live_rooms.code`.
 */
object LiveRoomCodes {
    const val LENGTH: Int = 6
    const val ALPHABET: String = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

    private val pattern = Regex("^[A-HJ-NP-Z2-9]{6}$")
    private val secureRandom = SecureRandom()

    /** [nextInt] is injectable for tests; production is SecureRandom. */
    fun generate(nextInt: (Int) -> Int = { secureRandom.nextInt(it) }): String =
        buildString(LENGTH) {
            repeat(LENGTH) { append(ALPHABET[nextInt(ALPHABET.length)]) }
        }

    /** Trim, strip spaces/hyphens, uppercase. Look-alikes NOT remapped. */
    fun normalize(raw: String): String =
        raw.trim().replace(Regex("[\\s-]"), "").uppercase()

    fun isValid(value: String): Boolean = pattern.matches(value)

    /** Display form XXX-XXX so the code reads aloud cleanly. */
    fun format(code: String): String {
        val normalized = normalize(code)
        return if (normalized.length == LENGTH) {
            "${normalized.take(3)}-${normalized.drop(3)}"
        } else {
            normalized
        }
    }
}
