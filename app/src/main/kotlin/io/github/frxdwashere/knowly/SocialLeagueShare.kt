package io.github.frxdwashere.knowly

import android.content.Context
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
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
 * share-create). The social feature owns the rules; this file
 * owns the device-local pieces only the shell can provide:
 * per-account privacy preferences, the once-only award guard,
 * local session history, and session recording into the library.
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
 * Once-only guard for finished-room XP (web localStorage key
 * `knowly:live-room-xp:<room>:<user>`). [claim] is check-and-set
 * with a synchronous commit: if the guard cannot be stored the
 * award is refused — never pay twice (web parity).
 */
internal interface LiveRoomAwardGuard {
    /** True only for the first claim of [awardKey]. */
    fun claim(awardKey: String): Boolean
}

internal class LiveRoomAwardGuardStore(
    context: Context,
) : LiveRoomAwardGuard {
    private val prefs = context.getSharedPreferences(
        PREFS_NAME, Context.MODE_PRIVATE,
    )

    override fun claim(awardKey: String): Boolean {
        if (prefs.contains(awardKey)) return false
        return prefs.edit().putString(awardKey, "awarded").commit()
    }

    private companion object {
        const val PREFS_NAME = "live_room_xp_awards"
    }
}

/**
 * Record a finished live room as a local quiz session (web
 * `recordSession`): deterministic session id, so the data
 * layer's replay guard also refuses a second fold. Returns true
 * only when this call claimed the award and recorded it.
 *
 * Honest limit: [KnowlyRepository.finishSession] writes the
 * session summary (history + quiz counters, XP included for
 * league aggregation); per-answer commits are what fold XP into
 * lifetime progress, and they are orphan-guarded to local
 * deck/question ids a room snapshot may not have. A data-layer
 * XP-grant API is still needed for lifetime-progress parity —
 * this hook does not fake it.
 */
internal suspend fun recordLiveRoomSession(
    repository: KnowlyRepository,
    profile: AppProfile,
    guard: LiveRoomAwardGuard,
    award: LiveRoomXpAward,
    nowEpochMs: Long = System.currentTimeMillis(),
): Boolean {
    if (profile == AppProfile.DEMO) return false
    if (!guard.claim(award.awardKey)) return false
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
    return true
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
