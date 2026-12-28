package io.github.frxdwashere.knowly

import android.content.Context
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.XpGrantResult
import io.github.frxdwashere.knowly.feature.social.DuelWinBonusAward
import io.github.frxdwashere.knowly.feature.social.LeagueHistoryEntry
import io.github.frxdwashere.knowly.feature.social.LeagueHistorySnapshot
import io.github.frxdwashere.knowly.feature.social.LiveRoomXpAward
import io.github.frxdwashere.knowly.feature.social.PrivacySettings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * App-layer hooks for Track Y (league sync, finished-room XP,
 * share-create) and Track AA (lifetime XP grants, duel win
 * bonus). The social feature owns the rules; this file owns the
 * device-local pieces only the shell can provide: per-account
 * privacy preferences, local session history, and session
 * recording + XP granting into the library.
 *
 * Privacy: web stores these toggles per-device in localStorage
 * (`knowly.privacy.v1`) — there are no server privacy columns
 * (docs/BACKEND-CONTRACT-GAPS.md §2). Android mirrors that with
 * private SharedPreferences, keyed per account, private by
 * default. The toggles gate what this client sends (league XP,
 * activity events, presence/typing); they are not claimed to
 * bind a direct-API caller.
 */
internal class SocialPrivacyStore(context: Context) {
    private val prefs = context.getSharedPreferences(
        PREFS_NAME, Context.MODE_PRIVATE,
    )

    fun load(accountId: AccountId): PrivacySettings {
        val prefix = "privacy_${accountId.value}_"
        fun flag(name: String): Boolean =
            prefs.getBoolean(prefix + name, false)
        return PrivacySettings(
            profilePublic = flag("profile_public"),
            activityVisibleToFriends = flag("activity_visible"),
            presenceVisible = flag("presence_visible"),
            typingIndicators = flag("typing_indicators"),
            readReceipts = flag("read_receipts"),
            leagueVisible = flag("league_visible"),
            notificationPreviews = flag("notification_previews"),
        )
    }

    fun save(accountId: AccountId, settings: PrivacySettings) {
        val prefix = "privacy_${accountId.value}_"
        prefs.edit()
            .putBoolean(prefix + "profile_public", settings.profilePublic)
            .putBoolean(
                prefix + "activity_visible",
                settings.activityVisibleToFriends,
            )
            .putBoolean(
                prefix + "presence_visible", settings.presenceVisible,
            )
            .putBoolean(
                prefix + "typing_indicators", settings.typingIndicators,
            )
            .putBoolean(prefix + "read_receipts", settings.readReceipts)
            .putBoolean(prefix + "league_visible", settings.leagueVisible)
            .putBoolean(
                prefix + "notification_previews",
                settings.notificationPreviews,
            )
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "social_privacy"
    }
}

/**
 * Record a finished live room (web `recordSession`): the local
 * quiz session (history + quiz counters + league XP, replay-
 * guarded by the deterministic session id) and the lifetime XP
 * fold through the data layer's once-only grant API (Track AA).
 * Returns true only when this call granted the XP, which gates
 * the one `live_room` activity event.
 *
 * Order matters: session first, grant second. Either step
 * failing leaves the other safely replayable — a retry re-runs
 * both, the session replay is a no-op, and the grant ledger
 * pays exactly once. (The old SharedPreferences claim-first
 * guard is gone: it could claim-then-fail and lose the award,
 * and rooms awarded before lifetime grants existed now collect
 * their missing lifetime XP on next open instead of being
 * guard-blocked forever.)
 */
internal suspend fun recordLiveRoomSession(
    repository: KnowlyRepository,
    profile: AppProfile,
    award: LiveRoomXpAward,
    nowEpochMs: Long = System.currentTimeMillis(),
): Boolean {
    if (profile == AppProfile.DEMO) return false
    val total = award.answeredCount + award.skippedCount
    repository.finishSession(
        profile = profile,
        sessionId = award.sessionId,
        mode = SessionMode.QUIZ,
        deckId = null,
        summary = SessionSummary(
            total = total,
            answered = award.answeredCount,
            correct = award.correctCount,
            incorrect = award.answeredCount - award.correctCount,
            skipped = award.skippedCount,
            xpEarned = award.xpEarned,
            bestCombo = 0,
            // Session score over every question asked (#109).
            accuracyPercent = if (total > 0) {
                award.correctCount * 100.0 / total
            } else {
                0.0
            },
            durationMs = award.totalTimeMs,
        ),
        startedAtMs = (nowEpochMs - award.totalTimeMs).coerceAtLeast(0L),
        endedAtMs = nowEpochMs,
    )
    return repository.grantXp(
        profile = profile,
        amount = award.xpEarned,
        source = award.grantSource,
        idempotencyKey = award.grantKey,
        nowMs = nowEpochMs,
    ) is XpGrantResult.Granted
}

/**
 * Record a duel win bonus (web `maybeAwardDuelWinBonus`, Track
 * AA): a real local session (mode quiz, 0 answered, +25 XP —
 * history/league, no quiz counters) plus the lifetime XP fold
 * through the once-only grant API. Returns true only when this
 * call granted it. Session-first ordering keeps every failure
 * replayable, as in [recordLiveRoomSession].
 */
internal suspend fun recordDuelWinBonus(
    repository: KnowlyRepository,
    profile: AppProfile,
    award: DuelWinBonusAward,
    nowEpochMs: Long = System.currentTimeMillis(),
): Boolean {
    if (profile == AppProfile.DEMO) return false
    repository.finishSession(
        profile = profile,
        sessionId = award.sessionId,
        mode = SessionMode.QUIZ,
        deckId = null,
        summary = SessionSummary(
            total = 0,
            answered = 0,
            correct = 0,
            incorrect = 0,
            skipped = 0,
            xpEarned = award.xpEarned,
            bestCombo = 0,
            accuracyPercent = 0.0,
            durationMs = 0L,
        ),
        startedAtMs = nowEpochMs,
        endedAtMs = nowEpochMs,
    )
    return repository.grantXp(
        profile = profile,
        amount = award.xpEarned,
        source = award.grantSource,
        idempotencyKey = award.grantKey,
        nowMs = nowEpochMs,
    ) is XpGrantResult.Granted
}

/**
 * Local league history from a backup-v2 export: `state.history`
 * entries (date from `date`/`createdAt`/`endedAt`, XP from
 * `xpEarned`) plus the `state.leagueXpByWeek` accumulator.
 * Interim source until the data layer exposes session summaries
 * directly; tolerant parsing — malformed entries are skipped,
 * never invented. Only called when league privacy is opted in.
 */
internal fun parseLeagueHistorySnapshot(
    backupJsonText: String?,
): LeagueHistorySnapshot {
    if (backupJsonText.isNullOrBlank()) return LeagueHistorySnapshot()
    val root = runCatching {
        Json.parseToJsonElement(backupJsonText) as? JsonObject
    }.getOrNull() ?: return LeagueHistorySnapshot()
    val state = root["state"] as? JsonObject ?: root
    val history = (state["history"] as? JsonArray).orEmpty()
        .mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val date = entry.longOrNull("date")
                ?: entry.longOrNull("createdAt")
                ?: entry.longOrNull("endedAt")
                ?: return@mapNotNull null
            val xp = entry.longOrNull("xpEarned")
                ?: entry.longOrNull("xpAwarded")
                ?: return@mapNotNull null
            LeagueHistoryEntry(
                dateEpochMs = date,
                xpEarned = xp.coerceIn(
                    Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong(),
                ).toInt(),
            )
        }
    val accumulator = (state["leagueXpByWeek"] as? JsonObject)
        ?.entries
        ?.mapNotNull { (week, value) ->
            val xp = (value as? JsonPrimitive)?.content?.toLongOrNull()
                ?: return@mapNotNull null
            week to xp.coerceIn(
                Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong(),
            ).toInt()
        }
        ?.toMap()
        .orEmpty()
    return LeagueHistorySnapshot(
        history = history,
        leagueXpByWeek = accumulator,
    )
}

private fun JsonObject.longOrNull(key: String): Long? =
    (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
