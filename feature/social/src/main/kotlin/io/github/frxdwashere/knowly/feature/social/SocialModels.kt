package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import java.time.Instant
import java.time.ZoneId

/**
 * Social domain (audit §5.5). Privacy defaults are structural:
 * profile/XP/streak/activity private by default, presence/typing/
 * receipts opt-in, DMs only between accepted friends, rooms
 * invite-only by default. Competition scores are client-computed and
 * therefore labelled casual — never gated rewards, never claimed
 * verified.
 */

data class SocialProfile(
    val accountId: AccountId,
    val displayName: String,
    val username: String,
    /** Optional, never required, never in pre-acceptance lookup. */
    val school: String? = null,
    val gradeLevel: String? = null,
    val isPublic: Boolean = false,
    // Web ProfileCard showcase (profiles row). Nullable on purpose:
    // a placeholder/missing row must render "unknown", never fake
    // zeroes (web PublicProfileSummary.statsUnknown, item 80).
    val avatarEmoji: String? = null,
    val bio: String? = null,
    val isVerified: Boolean = false,
    val totalXp: Int? = null,
    val currentStreak: Int? = null,
    val longestStreak: Int? = null,
    /** profiles.created_at; null when the row did not carry it. */
    val memberSinceEpochMs: Long? = null,
    /**
     * profiles.invite_code. Own profile only: transports strip
     * it from every other user's row so a friend's code is
     * never surfaced (anyone holding a code can find that
     * profile by exact lookup).
     */
    val inviteCode: String? = null,
)

data class PrivacySettings(
    val profilePublic: Boolean = false,
    val activityVisibleToFriends: Boolean = false,
    val presenceVisible: Boolean = false,
    val typingIndicators: Boolean = false,
    val readReceipts: Boolean = false,
    val leagueVisible: Boolean = false,
    /** Generic notification text unless the user opts into previews. */
    val notificationPreviews: Boolean = false,
) {
    companion object {
        /** New/minor accounts start fully private (SY-06). */
        val PrivateByDefault = PrivacySettings()
    }
}

enum class FriendshipState {
    PENDING_OUTGOING, PENDING_INCOMING, ACCEPTED, BLOCKED,

    /** Web status `declined`: the row stays (unique pair
     * index), shown in no list, gates re-asking for 30 days
     * when I was the requester. Never rendered as pending. */
    DECLINED,
}

data class Friend(
    val profile: SocialProfile,
    val state: FriendshipState,
    val online: Boolean = false,
    /**
     * BLOCKED rows only: true when I may lift this block (I
     * blocked them, or the row carries no blocked_by marker —
     * web-created blocks). False when they blocked me: their
     * boundary is not mine to remove, so no Unblock control.
     */
    val canUnblock: Boolean = false,
    /** DECLINED rows: when the decline landed (updated_at). */
    val declinedAtEpochMs: Long? = null,
    /** DECLINED rows: true when my request was declined. */
    val declinedMyRequest: Boolean = false,
    /** friendships.updated_at; 0 when the row did not carry it. */
    val updatedAtEpochMs: Long = 0L,
)

data class ChatThread(
    val id: String,
    val title: String,
    val participantIds: List<AccountId>,
    val isGroup: Boolean,
    val unreadCount: Int = 0,
    val lastMessagePreview: String? = null,
    /** My member-row mute (web chat-organize set_thread_muted). */
    val muted: Boolean = false,
    /**
     * Member roles by account (web chat_thread_members.role,
     * Track AH). Empty when the row set did not carry roles —
     * unknown is never rendered as admin. Participant order is
     * join order (earliest first), which is also the order an
     * admin handover follows when an admin leaves.
     */
    val memberRoles: Map<AccountId, GroupMemberRole> = emptyMap(),
    /** Group icon image URL (web icon_image); null = initial tile. */
    val iconImage: String? = null,
    /** Thread creator (web created_by); null when not carried. */
    val createdBy: AccountId? = null,
)

data class ChatMessage(
    val id: String,
    val threadId: String,
    val authorId: AccountId,
    val body: String,
    val sentAtEpochMs: Long,
    /** Client mutation id for outbox dedupe; null on legacy messages. */
    val clientMutationId: String? = null,
    val attachmentId: String? = null,
    /** Quoted reply target (web reply_to_message_id). */
    val replyToMessageId: String? = null,
    val editedAtEpochMs: Long? = null,
    /** Accounts that hid this for themselves (web deleted_for). */
    val deletedFor: Set<AccountId> = emptySet(),
    /** Web kind: text/image/video/file/voice/sticker/gif. */
    val kind: String = "text",
    val pinnedAtEpochMs: Long? = null,
    val pinnedBy: AccountId? = null,
    /** Web attachment_meta jsonb; null on text/legacy rows. */
    val attachmentMeta: ChatAttachmentMeta? = null,
    /** Web forwarded_from jsonb; set on forwarded copies. */
    val forwardedFrom: ChatForwardedFrom? = null,
)

data class ChatReaction(
    val messageId: String,
    val userId: AccountId,
    val emoji: String,
    val createdAtEpochMs: Long = 0L,
)

data class GroupedReaction(
    val emoji: String,
    val count: Int,
    val reactedByMe: Boolean,
)

/**
 * Web `1f31f7c` chat flow: every author shares one left-aligned
 * message flow — no right-aligned own-message bubbles. A new run
 * (author header + time) starts when the author changes, the local
 * day changes, or more than seven minutes separate two messages.
 * Returns one flag per message, in list order.
 */
fun chatRunStarts(
    messages: List<ChatMessage>,
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<Boolean> = messages.mapIndexed { index, message ->
    val previous = messages.getOrNull(index - 1) ?: return@mapIndexed true
    val dayChanged = Instant.ofEpochMilli(previous.sentAtEpochMs).atZone(zoneId).toLocalDate() !=
        Instant.ofEpochMilli(message.sentAtEpochMs).atZone(zoneId).toLocalDate()
    dayChanged ||
        previous.authorId != message.authorId ||
        message.sentAtEpochMs - previous.sentAtEpochMs > CHAT_RUN_GAP_MS
}

const val CHAT_RUN_GAP_MS: Long = 7 * 60 * 1000L

enum class RoomKind { STUDY, LIVE_QUIZ }

data class StudyRoom(
    val id: String,
    val title: String,
    val kind: RoomKind,
    val hostId: AccountId,
    val memberIds: List<AccountId>,
    val inviteOnly: Boolean = true,
    val locked: Boolean = false,
    // Web `study_rooms` row (Track AB). Defaulted so summary-only
    // constructions (tests, the legacy rooms list) stay valid; a
    // blank [code] means the row did not carry one, never a code
    // to share. [focusStartedAtEpochMs] null = no block running.
    /** 6-char join code, unambiguous alphabet (no 0/O, 1/I/L). */
    val code: String = "",
    /** Shared focus block length, 5–120 minutes. */
    val focusMinutes: Int = 25,
    /** When the host started the focus cycles; null until then. */
    val focusStartedAtEpochMs: Long? = null,
    val status: StudyRoomStatus = StudyRoomStatus.OPEN,
    /** Raw server status, kept so UNKNOWN can still be displayed. */
    val statusWire: String = "",
    val createdAtEpochMs: Long = 0L,
) {
    fun isHost(me: AccountId?): Boolean = me != null && hostId == me
    val isOpen: Boolean get() = status == StudyRoomStatus.OPEN
}

/**
 * Web `DuelStatus`: pending/active/completed/declined/expired.
 * [INVITED] is the pending state (challenge sent, nobody has
 * necessarily played); [FINISHED] is completed.
 */
enum class DuelState { INVITED, ACTIVE, FINISHED, DECLINED, EXPIRED }

/**
 * One `duels` row as seen by the signed-in player (Track X).
 * [opponent]/[myScore]/[opponentScore] are the viewer-relative
 * summary the list has always rendered; the full row fields below
 * (ids, snapshot, seed, per-side results, winner, expiry) drive
 * create/play/submit. They default so summary-only constructions
 * (tests, previews) stay valid — a duel with blank [seed] /
 * [deckSnapshotId] is not playable and the play path says so
 * instead of inventing questions.
 */
data class Duel(
    val id: String,
    val opponent: SocialProfile,
    val state: DuelState,
    val myScore: Int? = null,
    val opponentScore: Int? = null,
    /**
     * Scores are client-computed; guard triggers cannot prove they
     * were earned. Always casual, always labelled (audit §2.2).
     */
    val casual: Boolean = true,
    val serverVerified: Boolean = false,
    val challengerId: AccountId? = null,
    val challengedId: AccountId? = null,
    /** `share:<token>` primary, `local:<deckId>` fallback (web). */
    val deckSnapshotId: String = "",
    val deckTitle: String = "",
    val questionCount: Int = 0,
    /** Seed both sides shuffle the snapshot pool with. */
    val seed: String = "",
    /** Raw server status (`pending`, `completed`, …); "" if unknown. */
    val statusWire: String = "",
    val challengerResult: DuelResult? = null,
    val challengedResult: DuelResult? = null,
    /** Null while undecided and on a dead tie (web). */
    val winnerId: AccountId? = null,
    /** Duels expire 7 days after creation (DB default). */
    val expiresAtEpochMs: Long = 0L,
    val createdAtEpochMs: Long = 0L,
)

data class LeagueEntry(
    val profile: SocialProfile,
    val xp: Int,
    val rank: Int,
    val isMe: Boolean = false,
    /** Monday week key (YYYY-MM-DD) this entry belongs to. */
    val weekStart: String? = null,
)

enum class ActivityKind { STUDIED, DECK_PUBLISHED, DUEL_FINISHED, STREAK, ACHIEVEMENT }

data class ActivityItem(
    val id: String,
    val actor: SocialProfile,
    val kind: ActivityKind,
    val summary: String,
    val atEpochMs: Long,
    // Web activity_events row (Track AE). [summary] stays for
    // legacy constructions; the feed UI localizes from
    // [actionType] instead of rendering raw wire English.
    /** Wire `action_type`; empty on legacy/local items. */
    val actionType: String = "",
    val deckTitle: String? = null,
    val score: Int? = null,
    val percentage: Int? = null,
    val xpEarned: Int? = null,
    val duelId: String? = null,
    /** True for my own events (web FeedItem.is_me). */
    val isMe: Boolean = false,
)

enum class ReportTargetKind {
    MESSAGE, USER, GROUP, ROOM, DECK, PROFILE, ATTACHMENT,

    /**
     * A bulletin-board post (Track AH). `chat_reports` has no
     * bulletin column, so the row names the post's author and
     * the post id rides in the reason details.
     */
    BULLETIN_POST,
}

enum class ReportReason {
    HARASSMENT,
    HATE,
    SEXUAL_CONTENT,
    VIOLENCE_OR_THREATS,
    SELF_HARM,
    SPAM_OR_SCAM,
    PRIVACY,
    OTHER,
}

enum class ReportStatus { RECEIVED, IN_REVIEW, ACTIONED, DISMISSED }

data class Report(
    val id: String,
    val targetKind: ReportTargetKind,
    val targetId: String,
    val reason: ReportReason,
    val status: ReportStatus = ReportStatus.RECEIVED,
    /** Reporter identity is never exposed to the reported user. */
    val reporterVisibleToReported: Boolean = false,
)

/**
 * Share-token link (`share_links` row). The token is the
 * client-generated `share_token` column (43-char base64url, web
 * `share-links.ts`) — NOT the row id, which is a separate uuid.
 * `payload` is the snapshot JSON object readers resolve through
 * the `read_shared_resource` RPC; it is NOT NULL in the schema,
 * so a link without a payload cannot exist.
 */
data class ShareLink(
    val token: String,
    val ownerId: AccountId,
    val resourceType: String,
    val resourceId: String,
    val title: String? = null,
    val visibility: String? = null,
    val allowedEmails: List<String> = emptyList(),
    val expiresAtEpochMs: Long? = null,
    val payloadJson: String? = null,
)

class SocialException(val failure: SocialFailure) : Exception(failure.name)

enum class SocialFailure {
    NOT_FRIENDS,
    BLOCKED,
    SELF_ACTION,
    NOT_MEMBER,

    /** Group-admin-only action attempted by a non-admin (Track AH). */
    NOT_ADMIN,
    ROOM_LOCKED,
    INVALID_INVITE,
    INVALID_SHARE_LINK,
    SHARE_NOT_FOUND,
    /** Duel already terminal/expired, or result already posted. */
    CONFLICT,
    PROFILE_NOT_AVAILABLE,
    INVALID_USERNAME,
    INVALID_INVITE_CODE,
    /** Declined within the 30-day re-ask cooldown. */
    DECLINE_COOLDOWN,
    PUBLISHED_DECK_NOT_FOUND,
    DECK_DAMAGED,
    RATE_LIMITED,
    GATE_CLOSED,
    /** Picked file over the web cap for its kind (5/50/25/10 MB). */
    ATTACHMENT_TOO_LARGE,
    /** Executable/script/web-content file refused (web SEC-09). */
    ATTACHMENT_BLOCKED_TYPE,
    /** Empty/unreadable pick, or a sticker that does not exist. */
    ATTACHMENT_INVALID,
    /** Chat-upload bucket/migration not set up on the backend. */
    ATTACHMENT_UNAVAILABLE,
    UNKNOWN,
}

/**
 * Realtime channel descriptor. Private-only is a type invariant:
 * constructing a public channel, or any global presence topic, throws.
 * Android must never reintroduce `chat-presence:global` (audit §3).
 * Joining additionally requires the REALTIME gate + server-side
 * `realtime.messages` policies; the descriptor alone grants nothing.
 */
data class RealtimeChannel(
    val topic: String,
    val private: Boolean = true,
) {
    init {
        require(private) { "realtime channels must be private" }
        require(topic.isNotBlank()) { "topic required" }
        require(!topic.contains("global", ignoreCase = true)) {
            "global presence topics are forbidden"
        }
        require(!topic.startsWith("chat-presence:")) {
            "presence is friend-scoped or none; legacy presence topics are forbidden"
        }
    }
}

object RealtimeTopics {
    fun chatThread(threadId: String) = RealtimeChannel("chat-thread:$threadId")
    fun room(roomId: String) = RealtimeChannel("room:$roomId")
    fun studyRoom(roomId: String) = RealtimeChannel("study-room:$roomId")
    fun friendshipsIncoming(accountId: AccountId) =
        RealtimeChannel("friendships:incoming:${accountId.value}")
    fun notifications(accountId: AccountId) =
        RealtimeChannel("chat-notifications:${accountId.value}")
}
