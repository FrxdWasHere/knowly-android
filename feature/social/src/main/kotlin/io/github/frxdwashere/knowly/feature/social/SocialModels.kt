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

enum class FriendshipState { PENDING_OUTGOING, PENDING_INCOMING, ACCEPTED, BLOCKED }

data class Friend(
    val profile: SocialProfile,
    val state: FriendshipState,
    val online: Boolean = false,
)

data class ChatThread(
    val id: String,
    val title: String,
    val participantIds: List<AccountId>,
    val isGroup: Boolean,
    val unreadCount: Int = 0,
    val lastMessagePreview: String? = null,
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
)

enum class DuelState { INVITED, ACTIVE, FINISHED, DECLINED }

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
)

enum class ReportTargetKind { MESSAGE, USER, GROUP, ROOM, DECK, PROFILE, ATTACHMENT }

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
    ROOM_LOCKED,
    INVALID_INVITE,
    INVALID_SHARE_LINK,
    SHARE_NOT_FOUND,
    RATE_LIMITED,
    GATE_CLOSED,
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
