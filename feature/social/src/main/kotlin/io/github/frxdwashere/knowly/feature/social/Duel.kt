package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionType
import java.security.SecureRandom
import kotlinx.serialization.json.JsonObject

/**
 * Duel rules (Track X), mirroring web `1f31f7c`
 * `src/lib/social/duel-scoring.ts` + `src/lib/social-helpers.ts` +
 * `src/lib/duel-snapshot.ts`:
 *
 * - Async 1v1: challenger creates (deck snapshot + seed), each
 *   side plays the same seeded questions solo and posts a result;
 *   the second submit completes the duel. Winner: higher score →
 *   lower total time → fewer hints; identical on all three is a
 *   dead tie (`winner_id` stays null).
 * - `deck_snapshot_id` is `share:<token>` (primary: the frozen
 *   deck snapshot in `share_links.payload`, read through
 *   `read_shared_resource`) or `local:<deckId>` (fallback when
 *   publishing failed — both sides must already hold that deck).
 *   A bare id is a local deck id first, then a share token.
 * - The duel pool is every native question type. Web excludes
 *   only self-marked exam types (short-response / essay /
 *   practical-task), which Android deck questions cannot be;
 *   flashcards ARE playable (self-graded), unlike live rooms.
 *   Selection is the web `seededShuffle` ([liveSeededShuffle])
 *   over the pool in snapshot order, capped at `question_count`,
 *   so both sides — and web — derive the identical set/order.
 * - Duels expire 7 days after creation (DB default); the scoped
 *   snapshot share link lives 14 days (web CreateDuelForm), so it
 *   outlives the duel it serves.
 */

/** One side's posted result (web `DuelResult`). */
data class DuelResult(
    val score: Int,
    /** Total questions played; normally the duel's question_count. */
    val total: Int,
    /** Total attempt time, ms. Tie-break: lower wins. */
    val timeMs: Long,
    /** Hints used. Final tie-break: fewer wins. */
    val hintsUsed: Int,
)

enum class DuelSide { CHALLENGER, CHALLENGED }

enum class DuelOutcome { CHALLENGER, CHALLENGED, DRAW, INCOMPLETE }

/** Winner's XP bonus (web `DUEL_WIN_BONUS_XP`, Track AA). */
const val DUEL_WIN_BONUS_XP: Int = 25

/**
 * The +25 win bonus owed to [me] for a completed duel I won
 * (web `maybeAwardDuelWinBonus`), or null when nothing is owed:
 * duel not completed, a draw, or the opponent won. Payable at
 * two moments, exactly as on web: right after my submit
 * completes the duel, and when I next open a duel the opponent
 * completed after my earlier submit (the first submitter's win
 * is only payable then). Once-only is the data layer's grant
 * ledger ([grantSource] + [grantKey]), not a device flag, so
 * the two moments — and process death between them — can never
 * pay twice into the same library.
 */
data class DuelWinBonusAward(
    val duelId: String,
    val userId: AccountId,
    val deckTitle: String,
    val xpEarned: Int = DUEL_WIN_BONUS_XP,
) {
    /** Deterministic session id (web: bonus recorded as a session). */
    val sessionId: String get() = "duel-win-bonus:$duelId:${userId.value}"

    /** Data-layer XP grant source (Track AA `grantXp`). */
    val grantSource: String get() = "duel_win_bonus"

    /** Data-layer XP grant idempotency key: once per duel+winner. */
    val grantKey: String get() = sessionId
}

fun duelWinBonusAward(duel: Duel, me: AccountId?): DuelWinBonusAward? {
    if (me == null || duel.state != DuelState.FINISHED ||
        duel.winnerId != me
    ) {
        return null
    }
    return DuelWinBonusAward(
        duelId = duel.id,
        userId = me,
        deckTitle = duel.deckTitle,
    )
}

/**
 * Activity events for my successful submit (web duel play
 * route): always one `duel_completed`, plus one `duel_won`
 * when this submit completed the duel and I won it. The first
 * submitter never logs `duel_won` on web either — their win
 * surfaces through the bonus award on next open, not the feed.
 *
 * `xp_earned` reports XP Android actually granted: duel answers
 * earn no base quiz XP on Android yet (snapshot questions are
 * not local deck rows and no duel session is recorded), so
 * `duel_completed` carries 0 and `duel_won` carries the +25
 * bonus — web carries its quiz-engine attempt XP (+25 on a
 * win). The feed must not claim XP that was never paid.
 */
fun duelSubmitActivityEvents(
    finished: Duel,
    me: AccountId,
    attempt: DuelResult,
): List<NewActivityEvent> {
    val percentage = if (attempt.total > 0) {
        (attempt.score * 100.0 / attempt.total).let {
            kotlin.math.round(it).toInt()
        }
    } else {
        0
    }
    val completed = NewActivityEvent(
        actionType = "duel_completed",
        deckTitle = finished.deckTitle,
        score = attempt.score,
        percentage = percentage,
        xpEarned = 0,
        duelId = finished.id,
    )
    val won = duelWinBonusAward(finished, me)?.let { award ->
        NewActivityEvent(
            actionType = "duel_won",
            deckTitle = finished.deckTitle,
            score = attempt.score,
            percentage = percentage,
            xpEarned = award.xpEarned,
            duelId = finished.id,
        )
    }
    return listOfNotNull(completed, won)
}

/**
 * App-layer win-bonus recording callback (web `recordSession`
 * via `maybeAwardDuelWinBonus`): records the bonus as a local
 * session and folds +25 into lifetime progress through the
 * data layer's once-only grant API, returning true only when
 * this call granted it. Null (demo/signed-out/no local
 * library) means no award is attempted at all.
 */
typealias DuelWinBonusRecorder = suspend (DuelWinBonusAward) -> Boolean

/** Scoped duel snapshot links expire after the duel (web: 14d). */
const val DUEL_SNAPSHOT_TTL_MS: Long = 14L * 24 * 60 * 60 * 1000

/** Web `compareDuelResults`: 1 = a wins, -1 = b wins, 0 = tie. */
fun compareDuelResults(a: DuelResult, b: DuelResult): Int = when {
    a.score != b.score -> if (a.score > b.score) 1 else -1
    a.timeMs != b.timeMs -> if (a.timeMs < b.timeMs) 1 else -1
    a.hintsUsed != b.hintsUsed -> if (a.hintsUsed < b.hintsUsed) 1 else -1
    else -> 0
}

/** Web `decideDuelWinner`; either side null = not played yet. */
fun decideDuelWinner(
    challenger: DuelResult?,
    challenged: DuelResult?,
): DuelOutcome {
    if (challenger == null || challenged == null) {
        return DuelOutcome.INCOMPLETE
    }
    return when (compareDuelResults(challenger, challenged)) {
        1 -> DuelOutcome.CHALLENGER
        -1 -> DuelOutcome.CHALLENGED
        else -> DuelOutcome.DRAW
    }
}

/** True when the duel's expiry has passed (web `isDuelExpired`). */
fun isDuelExpired(
    expiresAtEpochMs: Long,
    nowEpochMs: Long = System.currentTimeMillis(),
): Boolean = expiresAtEpochMs > 0 && nowEpochMs >= expiresAtEpochMs

/** Rematch seed: same deck + players, fresh shuffle (web). */
fun rematchSeed(
    previousSeed: String,
    nowEpochMs: Long = System.currentTimeMillis(),
): String = "$previousSeed-rematch-${nowEpochMs.toString(36)}"

private val duelSecureRandom = SecureRandom()

/**
 * Web `createDuelSeed`: `duel-` + 8 random bytes as hex.
 * [nextBytes] is injectable for tests.
 */
fun createDuelSeed(
    nextBytes: (ByteArray) -> Unit = { duelSecureRandom.nextBytes(it) },
): String {
    val bytes = ByteArray(8)
    nextBytes(bytes)
    return "duel-" + bytes.joinToString("") { "%02x".format(it) }
}

// -- Snapshot id encoding (web social-helpers) --

sealed interface DuelSnapshotRef {
    data class Share(val token: String) : DuelSnapshotRef
    data class Local(val deckId: String) : DuelSnapshotRef
}

fun encodeShareSnapshotId(token: String): String = "share:${token.trim()}"

fun encodeLocalSnapshotId(deckId: String): String = "local:$deckId"

/** Parse `deck_snapshot_id`; null for empty ids (web). */
fun parseDuelSnapshotId(snapshotId: String): DuelSnapshotRef? {
    val trimmed = snapshotId.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("share:")) {
        val token = trimmed.removePrefix("share:").trim()
        return if (token.isEmpty()) null else DuelSnapshotRef.Share(token)
    }
    if (trimmed.startsWith("local:")) {
        val deckId = trimmed.removePrefix("local:").trim()
        return if (deckId.isEmpty()) null else DuelSnapshotRef.Local(deckId)
    }
    return DuelSnapshotRef.Local(trimmed)
}

// -- Question pool / selection --

/** Every native type can be dueled (see file doc). */
val DUEL_QUESTION_TYPES: Set<QuestionType> = QuestionType.entries.toSet()

/** Questions a duel may ask from [deck], in authored order. */
fun duelPlayableQuestions(deck: Deck): List<Question> =
    deck.questions.filter { it.type in DUEL_QUESTION_TYPES }

/**
 * Web `selectDuelQuestions`: seeded shuffle of the playable pool,
 * capped at [questionCount]. Deterministic for snapshot + seed.
 */
fun selectDuelQuestions(
    questions: List<Question>,
    seed: String,
    questionCount: Int,
): List<Question> {
    if (questionCount <= 0 || questions.isEmpty()) return emptyList()
    val playable = questions.filter { it.type in DUEL_QUESTION_TYPES }
    return liveSeededShuffle(playable, seed).take(questionCount)
}

/**
 * Duel snapshot payload: the live-room snapshot prep
 * ([buildLiveRoomDeckSnapshot]) over the wider duel pool, so a
 * web challenger's snapshot (full deck) and an Android one carry
 * the same playable questions in the same order.
 */
fun buildDuelDeckSnapshot(deck: Deck): JsonObject =
    buildLiveRoomDeckSnapshot(deck, duelPlayableQuestions(deck))

/** Parse a duel snapshot payload, flashcards included. */
fun parseDuelSnapshotQuestions(payload: JsonObject): List<Question> =
    parseLiveSnapshotQuestions(payload, DUEL_QUESTION_TYPES)

/** Deck-picker row for the create form. */
data class DuelDeckOption(
    val deckId: String,
    val title: String,
    /** Playable questions in the deck (the snapshot pool size). */
    val playableCount: Int,
    val totalCount: Int,
) {
    val canDuel: Boolean get() = playableCount > 0
}

fun Deck.toDuelDeckOption(): DuelDeckOption = DuelDeckOption(
    deckId = id.value,
    title = title,
    playableCount = duelPlayableQuestions(this).size,
    totalCount = questions.size,
)

// -- Viewer-relative duel helpers (web social-helpers) --

/** Which side [me] is on, or null when not a player. */
fun Duel.sideOf(me: AccountId): DuelSide? = when (me) {
    challengerId -> DuelSide.CHALLENGER
    challengedId -> DuelSide.CHALLENGED
    else -> null
}

fun Duel.myResult(me: AccountId): DuelResult? = when (sideOf(me)) {
    DuelSide.CHALLENGER -> challengerResult
    DuelSide.CHALLENGED -> challengedResult
    null -> null
}

fun Duel.opponentResult(me: AccountId): DuelResult? = when (sideOf(me)) {
    DuelSide.CHALLENGER -> challengedResult
    DuelSide.CHALLENGED -> challengerResult
    null -> null
}

/** True when I have already posted a result (web `hasPlayedDuel`). */
fun Duel.hasPlayed(me: AccountId): Boolean = myResult(me) != null

/**
 * True when it is my turn: duel open, I have not played, and not
 * expired (web `isMyTurnToPlay`, Item 63 — an expired duel never
 * looks playable, so nobody wastes an attempt on a dead duel).
 */
fun Duel.isMyTurn(
    me: AccountId,
    nowEpochMs: Long = System.currentTimeMillis(),
): Boolean =
    (state == DuelState.INVITED || state == DuelState.ACTIVE) &&
        sideOf(me) != null &&
        !hasPlayed(me) &&
        !isDuelExpired(expiresAtEpochMs, nowEpochMs)

/**
 * Both results posted but still active — the wedge left by the
 * two-submit race (web `isStuckDuel`, Item 11). The winner is
 * fully determined by the stored results, so reads repair it.
 */
fun Duel.isStuck(): Boolean =
    state == DuelState.ACTIVE &&
        challengerResult != null && challengedResult != null

/** Outcome from the stored results (web `duelOutcome`). */
fun Duel.outcome(): DuelOutcome =
    decideDuelWinner(challengerResult, challengedResult)

/** "1:23" / "83s" style duration (web `formatDuelTime`). */
fun formatDuelTime(timeMs: Long): String {
    val totalSeconds = maxOf(0L, (timeMs + 500) / 1000)
    if (totalSeconds < 60) return "${totalSeconds}s"
    val minutes = totalSeconds / 60
    val seconds = (totalSeconds % 60).toString().padStart(2, '0')
    return "$minutes:$seconds"
}

// -- Head-to-head (web social-helpers) --

data class HeadToHeadStats(
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
    /** Completed duels against this friend. */
    val total: Int = 0,
    /** My best score as a percentage (null = none yet). */
    val bestPercentage: Int? = null,
    /** Consecutive wins, newest first (draw/loss breaks it). */
    val currentWinStreak: Int = 0,
    /** Rivalry marker: 10+ completed duels against each other. */
    val isRivalry: Boolean = false,
)

/**
 * Head-to-head record against [friendId] from completed duels.
 * [duels] should be newest-first (as list returns them); the win
 * streak walks newest → oldest and stops at the first non-win.
 */
fun headToHeadStats(
    duels: List<Duel>,
    me: AccountId,
    friendId: AccountId,
): HeadToHeadStats {
    var wins = 0
    var losses = 0
    var draws = 0
    var total = 0
    var bestPercentage: Int? = null
    var streak = 0
    var streakOpen = true
    for (duel in duels) {
        if (duel.state != DuelState.FINISHED) continue
        val opponentId = when (duel.sideOf(me)) {
            DuelSide.CHALLENGER -> duel.challengedId
            DuelSide.CHALLENGED -> duel.challengerId
            null -> null
        }
        if (opponentId != friendId) continue
        total++
        when (duel.winnerId) {
            null -> {
                draws++
                streakOpen = false
            }
            me -> {
                wins++
                if (streakOpen) streak++
            }
            else -> {
                losses++
                streakOpen = false
            }
        }
        val mine = duel.myResult(me)
        if (mine != null && mine.total > 0) {
            val pct = (mine.score * 100 + mine.total / 2) / mine.total
            if (bestPercentage == null || pct > bestPercentage) {
                bestPercentage = pct
            }
        }
    }
    return HeadToHeadStats(
        wins = wins,
        losses = losses,
        draws = draws,
        total = total,
        bestPercentage = bestPercentage,
        currentWinStreak = streak,
        isRivalry = total >= 10,
    )
}

/** Per-opponent head-to-head records, rivalries first (web). */
fun headToHeadByOpponent(
    duels: List<Duel>,
    me: AccountId,
): List<Pair<AccountId, HeadToHeadStats>> {
    val friendIds = duels.mapNotNull { duel ->
        when (duel.sideOf(me)) {
            DuelSide.CHALLENGER -> duel.challengedId
            DuelSide.CHALLENGED -> duel.challengerId
            null -> null
        }
    }.distinct()
    return friendIds
        .map { it to headToHeadStats(duels, me, it) }
        .filter { it.second.total > 0 }
        .sortedWith(
            compareByDescending<Pair<AccountId, HeadToHeadStats>> {
                it.second.isRivalry
            }.thenByDescending { it.second.total },
        )
}

/**
 * The submit transition, shared by fake + Supabase transports so
 * the race rule lives once: terminal/expired duels conflict, a
 * side that already posted cannot post again, and the outcome is
 * decided from [duel] (the freshest read) + my [result]. Callers
 * re-read before planning when the first read would leave the
 * duel active (web Item 11); a still-active result is repaired
 * on later reads via [Duel.isStuck].
 */
data class DuelSubmitPlan(
    val side: DuelSide,
    /** True when this submit completes the duel. */
    val completes: Boolean,
    /** Winner when [completes]; null on a dead tie. */
    val winnerId: AccountId?,
)

fun planDuelSubmit(
    duel: Duel,
    me: AccountId,
    result: DuelResult,
    nowEpochMs: Long = System.currentTimeMillis(),
): DuelSubmitPlan {
    if (duel.state == DuelState.FINISHED ||
        duel.state == DuelState.DECLINED ||
        duel.state == DuelState.EXPIRED
    ) {
        throw SocialException(SocialFailure.CONFLICT)
    }
    if (isDuelExpired(duel.expiresAtEpochMs, nowEpochMs)) {
        throw SocialException(SocialFailure.CONFLICT)
    }
    val side = duel.sideOf(me)
        ?: throw SocialException(SocialFailure.NOT_MEMBER)
    if (duel.hasPlayed(me)) {
        throw SocialException(SocialFailure.CONFLICT)
    }
    require(result.score in 0..maxOf(result.total, duel.questionCount)) {
        "duel score out of range"
    }
    require(result.timeMs >= 0 && result.hintsUsed >= 0) {
        "duel result must not be negative"
    }
    val challenger = if (side == DuelSide.CHALLENGER) {
        result
    } else {
        duel.challengerResult
    }
    val challenged = if (side == DuelSide.CHALLENGED) {
        result
    } else {
        duel.challengedResult
    }
    return when (decideDuelWinner(challenger, challenged)) {
        DuelOutcome.INCOMPLETE -> DuelSubmitPlan(side, false, null)
        DuelOutcome.CHALLENGER ->
            DuelSubmitPlan(side, true, duel.challengerId)
        DuelOutcome.CHALLENGED ->
            DuelSubmitPlan(side, true, duel.challengedId)
        DuelOutcome.DRAW -> DuelSubmitPlan(side, true, null)
    }
}
