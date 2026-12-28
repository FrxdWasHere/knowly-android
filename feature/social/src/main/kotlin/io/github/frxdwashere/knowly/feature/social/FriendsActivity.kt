package io.github.frxdwashere.knowly.feature.social

import java.security.SecureRandom

/**
 * Friends/activity depth (Track AE), ported from web
 * `src/lib/social/{friendships,profiles,activity}.ts`,
 * `src/lib/friends-ui.ts`, `src/lib/social/usernames.ts` and
 * `src/lib/social/invite-codes.ts`.
 *
 * Privacy shape is web's, kept honest: finding a stranger is
 * exact-match only (username or invite code through a
 * SECURITY DEFINER RPC) — there is no substring search, no
 * browse, and NO email lookup on web or here. Email addresses
 * are never a friend-finding key.
 */

enum class FriendLookupKind { USERNAME, INVITE_CODE }

/** Why a lookup/send cannot proceed; UI maps each to copy. */
enum class FriendLookupError {
    INVALID_USERNAME,
    INVALID_INVITE_CODE,
    NOT_FOUND,
    SELF,
    ALREADY_FRIENDS,
    REQUEST_SENT,
    REQUEST_INCOMING,
    BLOCKED,
    DECLINE_COOLDOWN,
    FAILED,
}

// -- Usernames (web usernames.ts: ^[a-z][a-z0-9_]{2,19}$) --

const val USERNAME_MIN_LENGTH: Int = 3
const val USERNAME_MAX_LENGTH: Int = 20

private val USERNAME_PATTERN = Regex("^[a-z][a-z0-9_]{2,19}$")

/** Forgiving normalisation: trim, strip leading @, lowercase,
 * spaces/hyphens to underscores, drop the rest. */
fun normalizeUsername(raw: String): String = raw.trim()
    .trimStart('@')
    .lowercase()
    .replace(Regex("[\\s-]+"), "_")
    .replace(Regex("[^a-z0-9_]"), "")

/** Strict check; returns the normalized handle or null. */
fun validatedUsername(raw: String): String? {
    val normalized = normalizeUsername(raw)
    return normalized.takeIf { USERNAME_PATTERN.matches(it) }
}

// -- Invite codes (web invite-codes.ts) --

const val INVITE_CODE_LENGTH: Int = 6

/** Unambiguous alphabet: no 0, O, 1, I, L. */
const val INVITE_CODE_ALPHABET: String =
    "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

private val INVITE_CODE_PATTERN = Regex("^[A-HJKMNP-Z2-9]{6}$")

/** Trim, strip spaces/hyphens, uppercase. Look-alikes are NOT
 * remapped — guessing would friend the wrong person. */
fun normalizeInviteCode(raw: String): String =
    raw.trim().replace(Regex("[\\s-]"), "").uppercase()

/** Strict check; returns the normalized code or null. */
fun validatedInviteCode(raw: String): String? {
    val normalized = normalizeInviteCode(raw)
    return normalized.takeIf { INVITE_CODE_PATTERN.matches(it) }
}

/** Display form XXX-XXX so it reads aloud cleanly. */
fun formatInviteCode(code: String): String {
    val normalized = normalizeInviteCode(code)
    if (normalized.length != INVITE_CODE_LENGTH) return normalized
    return "${normalized.take(3)}-${normalized.drop(3)}"
}

fun generateInviteCode(
    nextInt: (Int) -> Int = { bound -> SecureRandom().nextInt(bound) },
): String = buildString {
    repeat(INVITE_CODE_LENGTH) {
        append(INVITE_CODE_ALPHABET[nextInt(INVITE_CODE_ALPHABET.length)])
    }
}

// -- Decline cooldown (web friendships.ts Item 22) --

/** Days a declined request must rest before re-asking. */
const val DECLINE_COOLDOWN_DAYS: Long = 30
const val DECLINE_COOLDOWN_MS: Long =
    DECLINE_COOLDOWN_DAYS * 24 * 60 * 60 * 1000

/**
 * True when re-sending would nag someone who already said no:
 * the row is declined, I was the requester, and the decline is
 * younger than the cooldown. If I declined them and changed my
 * mind, re-asking is allowed immediately.
 */
fun isDeclineCooldownActive(
    declinedAtEpochMs: Long?,
    iWasRequester: Boolean,
    nowEpochMs: Long,
): Boolean {
    if (!iWasRequester || declinedAtEpochMs == null) return false
    if (declinedAtEpochMs <= 0) return false
    return nowEpochMs - declinedAtEpochMs < DECLINE_COOLDOWN_MS
}

/**
 * Why a looked-up profile cannot receive a friend request, or
 * null when it can (web `addFriendBlockReason`, plus the
 * cooldown the web send path enforces server-side of the UI).
 * A declined row outside cooldown can be revived to pending.
 */
fun addFriendBlockReason(
    existing: Friend?,
    targetIsMe: Boolean,
    nowEpochMs: Long = System.currentTimeMillis(),
): FriendLookupError? {
    if (targetIsMe) return FriendLookupError.SELF
    return when (existing?.state) {
        null -> null
        FriendshipState.ACCEPTED -> FriendLookupError.ALREADY_FRIENDS
        FriendshipState.PENDING_OUTGOING ->
            FriendLookupError.REQUEST_SENT
        FriendshipState.PENDING_INCOMING ->
            FriendLookupError.REQUEST_INCOMING
        FriendshipState.BLOCKED -> FriendLookupError.BLOCKED
        FriendshipState.DECLINED -> if (
            isDeclineCooldownActive(
                existing.declinedAtEpochMs,
                existing.declinedMyRequest,
                nowEpochMs,
            )
        ) {
            FriendLookupError.DECLINE_COOLDOWN
        } else {
            null
        }
    }
}

// -- Friends page sections (web friends.tsx) --

data class FriendSections(
    val incoming: List<Friend> = emptyList(),
    val outgoing: List<Friend> = emptyList(),
    val friends: List<Friend> = emptyList(),
    val blocked: List<Friend> = emptyList(),
) {
    val requestCount: Int get() = incoming.size + outgoing.size
}

/**
 * Split the mixed friendship list into the sections the Friends
 * tab renders. Declined rows are intentionally in no section
 * (web `splitFriendshipRows`): a decline is not displayed back
 * at either side, it only gates re-asking via the cooldown.
 */
fun splitFriendSections(all: List<Friend>): FriendSections =
    FriendSections(
        incoming = all.filter {
            it.state == FriendshipState.PENDING_INCOMING
        },
        outgoing = all.filter {
            it.state == FriendshipState.PENDING_OUTGOING
        },
        friends = all.filter { it.state == FriendshipState.ACCEPTED },
        blocked = all.filter { it.state == FriendshipState.BLOCKED },
    )

// -- Activity feed (web activity.ts / activity-feed.tsx) --

/** Web activity page size; `before` pages older events. */
const val ACTIVITY_PAGE_SIZE: Int = 50

/**
 * Local feed filters. Web has no feed filter or reactions —
 * these only narrow the already-loaded friends-only page on
 * device; nothing extra is fetched or shared.
 */
enum class ActivityFilter {
    ALL, STUDY, DUELS, MILESTONES, PUBLISHED;

    fun matches(item: ActivityItem): Boolean = when (this) {
        ALL -> true
        STUDY -> item.actionType in STUDY_ACTIONS ||
            (item.actionType.isEmpty() &&
                item.kind == ActivityKind.STUDIED)
        DUELS -> item.actionType in DUEL_ACTIONS ||
            (item.actionType.isEmpty() &&
                item.kind == ActivityKind.DUEL_FINISHED)
        MILESTONES -> item.actionType in MILESTONE_ACTIONS ||
            (item.actionType.isEmpty() &&
                (item.kind == ActivityKind.STREAK ||
                    item.kind == ActivityKind.ACHIEVEMENT))
        PUBLISHED -> item.actionType == "deck_published" ||
            (item.actionType.isEmpty() &&
                item.kind == ActivityKind.DECK_PUBLISHED)
    }

    private companion object {
        val STUDY_ACTIONS = setOf(
            "quiz_completed", "deck_finished",
            "live_room", "study_room_recap",
        )
        val DUEL_ACTIONS = setOf(
            "duel_completed", "duel_won", "rivalry_season_ended",
        )
        val MILESTONE_ACTIONS = setOf(
            "streak_milestone", "level_up",
        )
    }
}

/** Exact web `ActivityActionType` to the coarse Android kind. */
fun activityKindFor(actionType: String): ActivityKind =
    when (actionType) {
        "duel_completed", "duel_won", "rivalry_season_ended" ->
            ActivityKind.DUEL_FINISHED
        "deck_published" -> ActivityKind.DECK_PUBLISHED
        "streak_milestone" -> ActivityKind.STREAK
        "level_up" -> ActivityKind.ACHIEVEMENT
        else -> ActivityKind.STUDIED
    }
