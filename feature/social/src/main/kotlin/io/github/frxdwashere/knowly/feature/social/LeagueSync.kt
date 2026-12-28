package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Weekly league XP sync + finished live-room XP (Track Y), web
 * parity with `src/lib/social/league-logic.ts`, `leagues.ts`
 * (`syncWeeklyXp`) and `src/components/live/live-room.tsx` /
 * `live-room-logic.ts` (Item 65):
 *
 * - A league week starts Monday, local calendar; the row is one
 *   `league_entries(user_id, week_start)` upsert per user/week.
 * - Weekly XP is computed client-side from local session history
 *   (the server never sees raw history, only the weekly total),
 *   preferring the never-truncated per-week accumulator
 *   (`leagueXpByWeek`) when it has an entry for the week.
 * - Max-wins: the stored row is read first and the upsert never
 *   lowers it, so a second device with a smaller local total
 *   cannot overwrite the real one.
 * - Privacy opt-in: without [PrivacySettings.leagueVisible] no
 *   XP leaves the device — sync reads back the existing row (if
 *   any) and writes nothing (web `joinLeagues` opt-out).
 * - A finished live room pays the solo quiz base rate per correct
 *   answer (10 XP, no combo/difficulty/speed bonus), recorded as
 *   a real quiz session plus one `live_room` activity event,
 *   once per room+player. Players who answered nothing earn and
 *   record nothing.
 */

/** One local history entry: when a session ended + its XP. */
data class LeagueHistoryEntry(
    val dateEpochMs: Long,
    val xpEarned: Int,
)

/**
 * Local history + accumulator as the app layer supplies them
 * (web `state.history` + `state.leagueXpByWeek`).
 */
data class LeagueHistorySnapshot(
    val history: List<LeagueHistoryEntry> = emptyList(),
    val leagueXpByWeek: Map<String, Int> = emptyMap(),
)

/** True when [date] falls in the Monday week starting [weekStart]. */
fun isInLeagueWeek(date: LocalDate, weekStart: String): Boolean {
    val start = runCatching { LocalDate.parse(weekStart) }.getOrNull()
        ?: return false
    return !date.isBefore(start) && date.isBefore(start.plusDays(7))
}

/**
 * Total XP from sessions inside one Monday week (web
 * `aggregateWeeklyXp`): non-positive XP is ignored, week bounds
 * are local-calendar [zoneId] midnights.
 */
fun aggregateWeeklyXp(
    history: List<LeagueHistoryEntry>,
    weekStart: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): Int {
    var total = 0L
    for (session in history) {
        if (session.xpEarned <= 0) continue
        val date = Instant.ofEpochMilli(session.dateEpochMs)
            .atZone(zoneId).toLocalDate()
        if (isInLeagueWeek(date, weekStart)) {
            total += session.xpEarned
        }
    }
    return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

/**
 * A week's league XP (web `resolveWeeklyXp`): the accumulator
 * wins when it has a non-negative entry for the week (it counts
 * every session, truncated history or not); otherwise aggregate
 * the history still held.
 */
fun resolveWeeklyXp(
    accumulator: Map<String, Int>?,
    history: List<LeagueHistoryEntry>,
    weekStart: String,
    zoneId: ZoneId = ZoneId.systemDefault(),
): Int {
    val entry = accumulator?.get(weekStart)
    if (entry != null && entry >= 0) return entry
    return aggregateWeeklyXp(history, weekStart, zoneId)
}

/** Outcome of [SocialRepository.syncWeeklyXp]. */
sealed interface LeagueSyncResult {
    /** Opted in: the max-wins row now stored server-side. */
    data class Synced(val entry: LeagueEntry) : LeagueSyncResult

    /**
     * League privacy is off: nothing was written. [existing] is
     * the row already stored (from an earlier opt-in or another
     * device), so standings can still render honestly.
     */
    data class OptedOut(val existing: LeagueEntry?) : LeagueSyncResult
}

/**
 * One activity-feed event to log (web `NewActivityEvent` /
 * `activity_events` insert). Only the fields the live-room award
 * and session sync use; nulls are omitted on the wire.
 */
data class NewActivityEvent(
    /** Wire `action_type`, e.g. `live_room`, `quiz_completed`. */
    val actionType: String,
    val deckTitle: String? = null,
    val score: Int? = null,
    val percentage: Int? = null,
    val xpEarned: Int? = null,
    /** Wire `duel_id` for `duel_completed` / `duel_won` (web). */
    val duelId: String? = null,
)

/** Solo quiz base rate per correct answer (web XP_PER_ANSWER + XP_PER_CORRECT). */
const val LIVE_ROOM_XP_PER_CORRECT: Int = 10

/** XP a finished-room player earns (web `liveRoomXp`). */
fun liveRoomXp(correctCount: Int): Int =
    correctCount.coerceAtLeast(0) * LIVE_ROOM_XP_PER_CORRECT

/**
 * The finished-room award for one player: everything the app
 * layer needs to record the session (web `recordSession` input)
 * and everything social needs for the `live_room` activity
 * event. [sessionId] is deterministic per room+player so the
 * data layer's replay guard makes recording once-only even
 * across process death; [awardKey] is the web localStorage key
 * shape for the app-side guard store.
 */
data class LiveRoomXpAward(
    val roomId: String,
    val userId: AccountId,
    val deckTitle: String,
    val answeredCount: Int,
    val correctCount: Int,
    /** Questions never answered (web: questionCount − answered). */
    val skippedCount: Int,
    /** Room points (speed bonus included) — activity score only. */
    val score: Int,
    val totalTimeMs: Long,
    val xpEarned: Int,
) {
    val sessionId: String get() = "live-room:$roomId:${userId.value}"
    val awardKey: String
        get() = "knowly:live-room-xp:$roomId:${userId.value}"

    /** Data-layer XP grant source (Track AA `grantXp`). */
    val grantSource: String get() = "live_room"

    /** Data-layer XP grant idempotency key: once per room+player. */
    val grantKey: String get() = sessionId

    /** Activity percentage: correct over answered (web Item 65). */
    val percentage: Int
        get() = if (answeredCount > 0) {
            (correctCount * 100.0 / answeredCount).roundToInt()
        } else {
            0
        }

    fun activityEvent(): NewActivityEvent = NewActivityEvent(
        actionType = "live_room",
        deckTitle = deckTitle,
        score = score,
        percentage = percentage,
        xpEarned = xpEarned,
    )
}

/**
 * The award owed to [me] in [room], or null when nothing is owed:
 * room not finished, I am not a player, or I answered nothing
 * (web: earn nothing, record nothing). Totals re-derive from my
 * stored answers so they never disagree with the server record.
 */
fun liveRoomXpAward(
    room: LiveRoom,
    players: List<LiveRoomPlayer>,
    me: AccountId?,
): LiveRoomXpAward? {
    if (room.status != LiveRoomStatus.FINISHED || me == null) return null
    val mine = players.firstOrNull { it.userId == me } ?: return null
    val answered = mine.answers.size
    if (answered <= 0) return null
    val correct = mine.answers.count { it.correct }
    return LiveRoomXpAward(
        roomId = room.id,
        userId = me,
        deckTitle = room.deckTitle,
        answeredCount = answered,
        correctCount = correct,
        skippedCount = (room.questionCount - answered).coerceAtLeast(0),
        score = mine.score,
        totalTimeMs = mine.answers.sumOf {
            it.timeMs.coerceAtLeast(0).toLong()
        },
        xpEarned = liveRoomXp(correct),
    )
}

/**
 * App-layer session recording callback (web `recordSession`):
 * records [LiveRoomXpAward] as a local quiz session and folds
 * its XP into lifetime progress through the data layer's
 * once-only grant API ([LiveRoomXpAward.grantSource] /
 * [LiveRoomXpAward.grantKey]), returning true only when this
 * call granted it. The social layer logs the `live_room`
 * activity event only on a true return, so a revisit/replay
 * can neither double-pay XP nor double-post the feed event.
 * Null (demo/signed-out/no local library) means no award is
 * attempted at all.
 */
typealias LiveRoomSessionRecorder =
    suspend (LiveRoomXpAward) -> Boolean
