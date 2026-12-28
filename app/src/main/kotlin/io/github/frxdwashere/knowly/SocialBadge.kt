package io.github.frxdwashere.knowly

import android.content.Context
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.feature.social.SocialNotificationCounts

/**
 * Shell badge wiring for in-app social notifications (Track S).
 * Counts themselves come from
 * [io.github.frxdwashere.knowly.feature.social.SocialRepository
 * .notificationCounts] (REST truth, refreshed on
 * `chat-notifications:<uid>` / `friendships:incoming:<uid>`
 * realtime events and their REST-poll fallback). This file owns
 * only the two shell-side decisions: when a badge may exist at
 * all, and the device last-seen watermark unread is measured
 * against (the backend has no server read-state column).
 *
 * No push/FCM: nothing here registers a token or a service; the
 * badge lives and dies with the signed-in app process.
 */

/**
 * A badge may exist only for a signed-in account on a non-demo
 * profile with a configured backend. Demo, signed-out, and
 * unconfigured are structurally zero — the shell does not even
 * fetch, so there is no count to fake.
 */
internal fun socialBadgeLive(
    profile: AppProfile,
    accountId: AccountId?,
    configured: Boolean,
): Boolean = profile != AppProfile.DEMO && accountId != null && configured

/** Counts to render: [SocialNotificationCounts.Zero] unless live. */
internal fun socialBadgeCounts(
    live: Boolean,
    counts: SocialNotificationCounts,
): SocialNotificationCounts =
    if (live) counts else SocialNotificationCounts.Zero

/**
 * Resolve the unread watermark for an account. First sight on this
 * device starts at [nowEpochMs] (and must be persisted): history
 * that predates this device is not dressed up as unread. A stored
 * watermark in the future (clock moved backwards) is clamped to
 * now rather than suppressing new messages until the clock catches
 * up.
 */
internal fun resolveSeenWatermark(
    storedEpochMs: Long?,
    nowEpochMs: Long,
): Long = when {
    storedEpochMs == null -> nowEpochMs
    storedEpochMs > nowEpochMs -> nowEpochMs
    storedEpochMs < 0L -> nowEpochMs
    else -> storedEpochMs
}

/**
 * Per-account last-seen watermark in private SharedPreferences.
 * Only the timestamp is stored, keyed by account id; no message
 * content, no friend data. Marking seen happens when the user
 * leaves the Social surface, which clears the unread half of the
 * badge (incoming friend requests stay until acted on).
 */
internal class SocialSeenStore(context: Context) {
    private val prefs = context.getSharedPreferences(
        PREFS_NAME, Context.MODE_PRIVATE,
    )

    /** Watermark for [accountId], initialising+persisting on first sight. */
    fun watermark(accountId: AccountId, nowEpochMs: Long): Long {
        val key = key(accountId)
        val stored = if (prefs.contains(key)) {
            prefs.getLong(key, nowEpochMs)
        } else {
            null
        }
        val resolved = resolveSeenWatermark(stored, nowEpochMs)
        if (resolved != stored) {
            prefs.edit().putLong(key, resolved).apply()
        }
        return resolved
    }

    fun markSeen(accountId: AccountId, nowEpochMs: Long) {
        prefs.edit().putLong(key(accountId), nowEpochMs).apply()
    }

    private fun key(accountId: AccountId) = "seen_${accountId.value}"

    private companion object {
        const val PREFS_NAME = "social_notifications"
    }
}
