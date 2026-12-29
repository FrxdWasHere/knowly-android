package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.NetworkPolicy
import io.github.frxdwashere.knowly.core.identity.UrlConnectionHttpExecutor
import io.github.frxdwashere.knowly.core.identity.supabaseHeaders
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Adapter boundary for social data. [FakeSocialTransport] enforces
 * the server-side rules the client depends on (block total across
 * surfaces, friends-only DMs, hidden reporter, invite-only rooms) so
 * UI and repository logic are tested against honest behaviour — but a
 * fake proving rules is not the live server proving them.
 * [SupabaseSocialTransport] is the live REST transport (owner ruling
 * 2026-12-27: gates removed).
 */
interface SocialTransport {
    suspend fun friends(me: AccountId, accessToken: String): List<Friend>
    suspend fun sendFriendRequest(me: AccountId, target: AccountId, accessToken: String)
    suspend fun respondFriendRequest(
        me: AccountId,
        requester: AccountId,
        accept: Boolean,
        accessToken: String,
    )

    suspend fun block(me: AccountId, target: AccountId, accessToken: String)
    suspend fun unblock(me: AccountId, target: AccountId, accessToken: String)
    suspend fun blockedIds(me: AccountId, accessToken: String): Set<AccountId>

    // -- Friends depth (Track AE; web friendships/profiles) --

    /**
     * Exact-match stranger lookup by username (web
     * `lookup_profile_by_username` RPC — the only way to find
     * someone; no substring search, no email lookup). Null =
     * nobody has that username. Invalid handles throw
     * [SocialFailure.INVALID_USERNAME] before any request.
     * The returned profile never carries an invite code.
     */
    suspend fun lookupByUsername(
        me: AccountId, username: String, accessToken: String,
    ): SocialProfile?

    /** Exact-match lookup by invite code (web RPC). */
    suspend fun lookupByInviteCode(
        me: AccountId, code: String, accessToken: String,
    ): SocialProfile?

    /**
     * Remove an accepted friend, or withdraw my outgoing
     * pending request (web `removeFriendship` deletes the
     * pair row). Refuses on a blocked row — that is unblock's
     * job, and lifting someone else's block is never allowed.
     */
    suspend fun removeFriend(
        me: AccountId, target: AccountId, accessToken: String,
    )

    /**
     * My invite code, generating and saving one when the
     * profile row has none (web `ensureInviteCode`). Throws
     * [SocialFailure.PROFILE_NOT_AVAILABLE] with no profile
     * row to attach a code to.
     */
    suspend fun ensureInviteCode(
        me: AccountId, accessToken: String,
    ): String

    suspend fun threads(me: AccountId, accessToken: String): List<ChatThread>

    /**
     * Per-thread count of messages from other people newer than
     * [sinceEpochMs] (the device last-seen watermark; there is no
     * server read-state column). Only threads [me] belongs to, only
     * positive counts. See SocialNotificationCounts.
     */
    suspend fun unreadMessageCounts(
        me: AccountId,
        accessToken: String,
        sinceEpochMs: Long,
    ): Map<String, Int>
    suspend fun messages(
        me: AccountId,
        threadId: String,
        accessToken: String,
    ): List<ChatMessage>

    suspend fun sendMessage(
        me: AccountId,
        threadId: String,
        body: String,
        clientMutationId: String,
        accessToken: String,
        replyToMessageId: String? = null,
        // Chat media (Track AD; web SendMessageOptions). Absent =
        // plain text; attachmentUrl is a chat-attachment:// marker,
        // sticker://<id>, or an https GIF/legacy URL.
        kind: String = "text",
        attachmentUrl: String? = null,
        attachmentMeta: ChatAttachmentMeta? = null,
        forwardedFrom: ChatForwardedFrom? = null,
    ): ChatMessage

    // -- Chat media (Track AD). Defaults refuse honestly; the fake
    // and Supabase transports override. Uploads land in the
    // private chat-attachments bucket at
    // <thread-id>/<uploader-id>/<uuid>.<ext> (web parity).
    suspend fun uploadChatAttachment(
        me: AccountId,
        threadId: String,
        source: ChatUploadSource,
        accessToken: String,
    ): UploadedChatAttachment =
        throw SocialException(SocialFailure.ATTACHMENT_UNAVAILABLE)

    /** Marker -> signed URL; legacy/https pass through; else null. */
    suspend fun resolveChatAttachmentUrl(
        me: AccountId,
        attachmentUrl: String?,
        accessToken: String,
    ): String? = null

    /** Attachment bytes for thumbnails, capped; null = unavailable. */
    suspend fun fetchChatAttachmentBytes(
        me: AccountId,
        attachmentUrl: String?,
        maxBytes: Int,
        accessToken: String,
    ): ByteArray? = null

    /**
     * Copy a private attachment into the destination thread for a
     * forward, returning the new marker. Legacy/external values
     * pass through unchanged (web copyChatAttachmentForForward).
     */
    suspend fun copyChatAttachmentForForward(
        me: AccountId,
        attachmentUrl: String,
        destThreadId: String,
        accessToken: String,
    ): String = attachmentUrl

    /**
     * Delete an attachment object (unsend / forward cleanup).
     * True only when verified gone or nothing of ours to delete.
     */
    suspend fun deleteChatAttachmentFile(
        me: AccountId,
        attachmentUrl: String?,
        accessToken: String,
    ): Boolean = attachmentUrl == null

    // -- Chat depth (Track AC; web chat-actions/organize/express).
    // Writes are RPC/own-row only, never direct table UPDATE.
    suspend fun reactions(
        me: AccountId, messageIds: List<String>, accessToken: String,
    ): List<ChatReaction>
    suspend fun toggleReaction(
        me: AccountId, messageId: String, emoji: String, accessToken: String,
    ): List<ChatReaction>
    suspend fun editMessage(
        me: AccountId, messageId: String, body: String, accessToken: String,
    ): ChatMessage
    suspend fun deleteMessageForMe(
        me: AccountId, messageId: String, accessToken: String,
    )
    /** Unsend for everyone: delete own row (60-min UI window). */
    suspend fun unsendMessage(
        me: AccountId, messageId: String, accessToken: String,
    )
    suspend fun setMessagePin(
        me: AccountId, messageId: String, pinned: Boolean, accessToken: String,
    ): ChatMessage
    suspend fun searchMessages(
        me: AccountId, query: String, accessToken: String,
    ): List<ChatMessage>
    suspend fun createDm(
        me: AccountId, friendId: AccountId, accessToken: String,
    ): ChatThread
    suspend fun createGroup(
        me: AccountId, title: String, memberIds: List<AccountId>,
        accessToken: String,
    ): ChatThread
    suspend fun addGroupMember(
        me: AccountId, threadId: String, userId: AccountId, accessToken: String,
    )
    suspend fun setThreadMuted(
        me: AccountId, threadId: String, muted: Boolean, accessToken: String,
    )

    suspend fun rooms(me: AccountId, accessToken: String): List<StudyRoom>
    suspend fun joinRoomByCode(
        me: AccountId,
        code: String,
        accessToken: String,
    ): StudyRoom

    suspend fun duels(me: AccountId, accessToken: String): List<Duel>
    suspend fun league(me: AccountId, accessToken: String): List<LeagueEntry>

    /** My league row for one Monday week; null when never synced. */
    suspend fun myLeagueEntry(
        me: AccountId,
        weekStart: String,
        accessToken: String,
    ): LeagueEntry?

    /**
     * Upsert my league row on (user_id, week_start) — web
     * `syncWeeklyXp` write. Callers apply the max-wins guard
     * ([SocialRepository.syncWeeklyXp]); this writes [xp] as given.
     */
    suspend fun upsertLeagueEntry(
        me: AccountId,
        weekStart: String,
        xp: Int,
        accessToken: String,
    ): LeagueEntry

    suspend fun activity(me: AccountId, accessToken: String): List<ActivityItem>

    /**
     * One friends-only feed page, newest first (web
     * `getFriendsFeed`): my events + accepted friends' only,
     * scoped explicitly by user id, never RLS alone.
     * [beforeEpochMs] pages strictly older events.
     */
    suspend fun activityPage(
        me: AccountId,
        accessToken: String,
        limit: Int = ACTIVITY_PAGE_SIZE,
        beforeEpochMs: Long? = null,
    ): List<ActivityItem>

    /** Delete one of my own feed entries (web
     * `deleteActivityEvent`); others' entries are untouched. */
    suspend fun deleteActivityEvent(
        me: AccountId, eventId: String, accessToken: String,
    )

    /**
     * Append one activity-feed event for me (web
     * `logActivityEvent`). Privacy opt-in is the repository's
     * call; this always writes when reached.
     */
    suspend fun logActivityEvent(
        me: AccountId,
        event: NewActivityEvent,
        accessToken: String,
    )

    suspend fun report(
        me: AccountId,
        targetKind: ReportTargetKind,
        targetId: String,
        reason: ReportReason,
        details: String?,
        accessToken: String,
    ): Report

    /** Own reports only; reported users never see reporter or report. */
    suspend fun myReports(me: AccountId, accessToken: String): List<Report>

    suspend fun updatePrivacy(
        me: AccountId,
        settings: PrivacySettings,
        accessToken: String,
    )

    /** Own social profile row; null when the account has none yet. */
    suspend fun myProfile(me: AccountId, accessToken: String): SocialProfile?

    /**
     * Another user's profile row, or null when the server will not
     * show it (RLS: self + friends + pending counterparts + group
     * co-members only; blocked either way = hidden). Null is the
     * honest private/not-found answer — never a placeholder card.
     */
    suspend fun profileById(
        me: AccountId,
        target: AccountId,
        accessToken: String,
    ): SocialProfile?

    /**
     * A user's published decks, newest first, metadata only (web
     * listPublishedDecks parity: payloads are not shipped in
     * lists). Published decks are public to signed-in users by
     * design; a blocked owner's decks stay hidden.
     */
    suspend fun publishedDecks(
        me: AccountId,
        owner: AccountId,
        accessToken: String,
    ): List<PublishedDeck>

    /** One published deck with payload; null when unpublished/gone. */
    suspend fun publishedDeck(
        me: AccountId,
        publishedId: String,
        accessToken: String,
    ): PublishedDeck?

    /**
     * Best-effort remix counter bump (web `increment_remix_count`
     * RPC). Callers must not fail a landed remix on this.
     */
    suspend fun incrementRemixCount(
        publishedId: String,
        accessToken: String,
    )

    /**
     * Create (upsert) a share-token link, web `saveShareLink`
     * shape: [payloadJson] is the snapshot JSON object stored in
     * `share_links.payload` (NOT NULL — a payload-less link cannot
     * exist, so blank/non-object payloads are refused), the token
     * is client-generated into `share_token`, and the row upserts
     * on (owner, resource_type, resource_id). [visibility] is
     * `anyone` or `restricted`; scoped snapshot links (live
     * rooms) pass [expiresAtEpochMs] so they stop working after
     * the event.
     */
    suspend fun createShareLink(
        me: AccountId,
        resourceType: String,
        resourceId: String,
        title: String?,
        accessToken: String,
        payloadJson: String? = null,
        visibility: String = "anyone",
        expiresAtEpochMs: Long? = null,
        allowedEmails: List<String> = emptyList(),
    ): ShareLink

    /**
     * Resolve one of my own share tokens; null when
     * unknown/expired. Direct table reads are owner-only (RLS);
     * resolving someone else's token goes through the
     * `read_shared_resource` RPC ([sharedResource]).
     */
    suspend fun shareLink(token: String, accessToken: String): ShareLink?

    /**
     * Open someone's shared resource by token/slug via the
     * `read_shared_resource` RPC (web share-links.ts). Null when the
     * link is unknown, expired, revoked, or restricted to other
     * people — the RPC decides; errors throw, never fake a deck.
     */
    suspend fun sharedResource(
        identifier: String,
        accessToken: String,
    ): SharedResource?
}

/**
 * In-memory social graph for tests/previews. Seeded explicitly by the
 * caller; the shipped demo never uses a fictional social graph
 * (standing ruling) — demo shows the gated/local state instead.
 */
class FakeSocialTransport(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val liveRoomsFake: FakeLiveRoomTransport =
        FakeLiveRoomTransport(clock),
    private val studyRoomsFake: FakeStudyRoomTransport =
        FakeStudyRoomTransport(clock),
) : SocialTransport, LiveRoomTransport by liveRoomsFake,
    StudyRoomTransport by studyRoomsFake, DuelTransport,
    GroupBulletinTransport {

    var requestCount: Int = 0
        private set

    private val profiles = mutableMapOf<AccountId, SocialProfile>()
    private val friendships = mutableMapOf<Pair<AccountId, AccountId>, FriendshipState>()
    private val blocks = mutableSetOf<Pair<AccountId, AccountId>>()
    /** Declined pair -> (requester, declinedAtEpochMs). */
    private val declinedMeta =
        mutableMapOf<Pair<AccountId, AccountId>, Pair<AccountId, Long>>()
    private val threadMap = mutableMapOf<String, ChatThread>()
    private val messageMap = mutableMapOf<String, MutableList<ChatMessage>>()
    // Duels (Track X) share this fake graph: friendship/block/
    // profile lookups read the same maps every other surface uses.
    private val duelsFake = FakeDuelTransport(
        clock = clock,
        areFriends = { a, b ->
            friendships[a to b] == FriendshipState.ACCEPTED
        },
        isBlocked = { a, b -> isBlockedEitherWay(a, b) },
        profileOf = { id -> profileOf(id) },
    )
    private val leagueList = mutableListOf<LeagueEntry>()
    /** Synced rows keyed by (user, weekStart) — the upsert table. */
    private val leagueRows = mutableMapOf<Pair<AccountId, String>, Int>()
    private val activityList = mutableListOf<ActivityItem>()
    /** Events logged through [logActivityEvent], in order (tests). */
    val loggedActivityEvents = mutableListOf<Pair<AccountId, NewActivityEvent>>()
    private val reactionRows = mutableListOf<ChatReaction>()
    /** Fake bucket objects by path (Track AD tests/previews). */
    private val attachmentObjects = mutableMapOf<String, ByteArray>()
    private val reports = mutableListOf<Pair<AccountId, Report>>()
    /** Bulletin posts (Track AH); visibility filtered per reader. */
    private val bulletinList = mutableListOf<BulletinPost>()
    private val privacy = mutableMapOf<AccountId, PrivacySettings>()
    private var sequence = 0

    private fun gate() {
        requestCount++
    }

    // -- seeding (tests/previews only) --
    fun seedProfile(profile: SocialProfile) {
        profiles[profile.accountId] = profile
    }

    fun seedFriendship(a: AccountId, b: AccountId, state: FriendshipState) {
        friendships[a to b] = state
        friendships[b to a] = when (state) {
            FriendshipState.PENDING_OUTGOING -> FriendshipState.PENDING_INCOMING
            FriendshipState.PENDING_INCOMING -> FriendshipState.PENDING_OUTGOING
            else -> state
        }
    }

    fun seedThread(thread: ChatThread, messages: List<ChatMessage> = emptyList()) {
        // Track AH: a seeded group with no explicit roles mirrors
        // the server shape — participant order is join order and
        // the earliest member (the creator) is admin.
        val normalized = if (thread.isGroup &&
            thread.memberRoles.isEmpty() &&
            thread.participantIds.isNotEmpty()
        ) {
            thread.copy(
                memberRoles = thread.participantIds.mapIndexed {
                    index, id ->
                    id to if (index == 0) {
                        GroupMemberRole.ADMIN
                    } else {
                        GroupMemberRole.MEMBER
                    }
                }.toMap(),
                createdBy = thread.createdBy
                    ?: thread.participantIds.first(),
            )
        } else {
            thread
        }
        threadMap[normalized.id] = normalized
        messageMap[normalized.id] = messages.toMutableList()
    }

    /** Seed one bulletin post (tests/previews only, Track AH). */
    fun seedBulletinPost(post: BulletinPost) {
        bulletinList += post
    }

    fun seedRoom(room: StudyRoom, inviteCode: String? = null) {
        // Track AB: seeded rooms live on the study-room fake so the
        // legacy list/join and the study-room surface share one
        // graph. Member rows derive from memberIds (join order =
        // list order, heartbeat fresh at seed time).
        val now = clock()
        studyRoomsFake.seedStudyRoom(
            room.copy(
                code = inviteCode?.let { LiveRoomCodes.normalize(it) }
                    ?: room.code,
            ),
            room.memberIds.mapIndexed { index, userId ->
                StudyRoomMember(
                    roomId = room.id,
                    userId = userId,
                    displayName = profileOf(userId).displayName,
                    joinedAtEpochMs = now + index,
                    lastSeenEpochMs = now,
                )
            },
        )
    }

    /** Seed a study room with full member rows (Track AB). */
    fun seedStudyRoom(room: StudyRoom, members: List<StudyRoomMember>) {
        studyRoomsFake.seedStudyRoom(room, members)
    }

    /** Seed a live room on the delegated fake (tests/previews). */
    fun seedLiveRoom(room: LiveRoom, players: List<LiveRoomPlayer>) {
        liveRoomsFake.seedLiveRoom(room, players)
    }

    /** Seed a live room's snapshot question pool (Track V). */
    fun seedLiveRoomQuestions(
        snapshotId: String,
        questions: List<io.github.frxdwashere.knowly.core.model.Question>,
    ) {
        liveRoomsFake.seedLiveRoomQuestions(snapshotId, questions)
    }

    fun seedDuel(duel: Duel) {
        duelsFake.seedDuel(duel)
    }

    /** Seed a duel snapshot question pool (Track X). */
    fun seedDuelQuestions(
        snapshotId: String,
        questions: List<io.github.frxdwashere.knowly.core.model.Question>,
    ) {
        duelsFake.seedDuelQuestions(snapshotId, questions)
    }

    fun seedLeague(entries: List<LeagueEntry>) {
        leagueList += entries
    }

    fun seedActivity(items: List<ActivityItem>) {
        activityList += items
    }

    private fun isBlockedEitherWay(a: AccountId, b: AccountId): Boolean =
        (a to b) in blocks || (b to a) in blocks

    private fun profileOf(id: AccountId): SocialProfile =
        profiles[id] ?: SocialProfile(id, displayName = "Learner", username = "learner")

    override suspend fun friends(me: AccountId, accessToken: String): List<Friend> {
        gate()
        // Blocked rows ARE listed (state BLOCKED) so the
        // Blocked section can offer unblock; every other
        // surface still treats the pair as cut off. A block
        // removes the friendship entry, so synthesize its row
        // from the blocks set.
        val rows = friendships.entries
            .filter { (pair, _) -> pair.first == me }
            .map { (pair, state) ->
                val other = pair.second
                val meta = declinedMeta[me to other]
                    ?: declinedMeta[other to me]
                Friend(
                    profile = profileOf(other)
                        .copy(inviteCode = null),
                    state = state,
                    // Seeded BLOCKED with no directional block
                    // row mirrors a web block (no blocked_by
                    // marker): liftable. A directional block
                    // by them is not mine to lift.
                    canUnblock = state == FriendshipState.BLOCKED &&
                        (me to other) !in blocks &&
                        (other to me) !in blocks ||
                        (me to other) in blocks,
                    declinedAtEpochMs = meta?.second,
                    declinedMyRequest = meta?.first == me,
                )
            }
        val listed = rows.map { it.profile.accountId }.toSet()
        val blockRows = blocks
            .filter { it.first == me || it.second == me }
            .map { if (it.first == me) it.second else it.first }
            .filter { it !in listed }
            .distinct()
            .map { other ->
                Friend(
                    profile = profileOf(other)
                        .copy(inviteCode = null),
                    state = FriendshipState.BLOCKED,
                    canUnblock = (me to other) in blocks,
                )
            }
        return rows + blockRows
    }

    override suspend fun lookupByUsername(
        me: AccountId, username: String, accessToken: String,
    ): SocialProfile? {
        val normalized = validatedUsername(username)
            ?: throw SocialException(SocialFailure.INVALID_USERNAME)
        gate()
        // Exact match only — a prefix of a real handle finds
        // nobody, same as the RPC.
        return profiles.values
            .firstOrNull { normalizeUsername(it.username) == normalized }
            ?.copy(inviteCode = null)
    }

    override suspend fun lookupByInviteCode(
        me: AccountId, code: String, accessToken: String,
    ): SocialProfile? {
        val normalized = validatedInviteCode(code)
            ?: throw SocialException(
                SocialFailure.INVALID_INVITE_CODE,
            )
        gate()
        return profiles.values
            .firstOrNull {
                it.inviteCode?.let(::normalizeInviteCode) == normalized
            }
            ?.copy(inviteCode = null)
    }

    override suspend fun removeFriend(
        me: AccountId, target: AccountId, accessToken: String,
    ) {
        gate()
        if (isBlockedEitherWay(me, target) ||
            friendships[me to target] == FriendshipState.BLOCKED
        ) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        if (friendships.remove(me to target) == null) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        friendships.remove(target to me)
        declinedMeta.remove(me to target)
        declinedMeta.remove(target to me)
    }

    override suspend fun ensureInviteCode(
        me: AccountId, accessToken: String,
    ): String {
        gate()
        val mine = profiles[me]
            ?: throw SocialException(
                SocialFailure.PROFILE_NOT_AVAILABLE,
            )
        mine.inviteCode?.let { return it }
        var code = generateInviteCode()
        while (profiles.values.any { it.inviteCode == code }) {
            code = generateInviteCode()
        }
        profiles[me] = mine.copy(inviteCode = code)
        return code
    }

    override suspend fun sendFriendRequest(
        me: AccountId,
        target: AccountId,
        accessToken: String,
    ) {
        gate()
        if (me == target) throw SocialException(SocialFailure.SELF_ACTION)
        if (isBlockedEitherWay(me, target) ||
            friendships[me to target] == FriendshipState.BLOCKED
        ) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        when (friendships[me to target]) {
            FriendshipState.ACCEPTED,
            FriendshipState.PENDING_OUTGOING,
            FriendshipState.PENDING_INCOMING ->
                throw SocialException(SocialFailure.CONFLICT)
            FriendshipState.DECLINED -> {
                val meta = declinedMeta[me to target]
                    ?: declinedMeta[target to me]
                if (isDeclineCooldownActive(
                        meta?.second, meta?.first == me, clock(),
                    )
                ) {
                    throw SocialException(
                        SocialFailure.DECLINE_COOLDOWN,
                    )
                }
                // Revive the declined row to pending (web
                // Item 12) instead of bricking the pair.
                declinedMeta.remove(me to target)
                declinedMeta.remove(target to me)
            }
            else -> Unit
        }
        seedFriendship(me, target, FriendshipState.PENDING_OUTGOING)
    }

    override suspend fun respondFriendRequest(
        me: AccountId,
        requester: AccountId,
        accept: Boolean,
        accessToken: String,
    ) {
        gate()
        if (me == requester) throw SocialException(SocialFailure.SELF_ACTION)
        if (friendships[me to requester] != FriendshipState.PENDING_INCOMING) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        if (accept) {
            seedFriendship(me, requester, FriendshipState.ACCEPTED)
        } else {
            // Decline keeps the row as DECLINED (web), so the
            // 30-day re-ask cooldown has something to read.
            seedFriendship(me, requester, FriendshipState.DECLINED)
            declinedMeta[me to requester] = requester to clock()
            declinedMeta[requester to me] = requester to clock()
        }
    }

    override suspend fun block(me: AccountId, target: AccountId, accessToken: String) {
        gate()
        if (me == target) throw SocialException(SocialFailure.SELF_ACTION)
        blocks += me to target
        friendships.remove(me to target)
        friendships.remove(target to me)
    }

    override suspend fun unblock(me: AccountId, target: AccountId, accessToken: String) {
        gate()
        when {
            blocks.remove(me to target) -> Unit
            // Seeded/web-shaped blocked row, no marker: liftable.
            friendships[me to target] ==
                FriendshipState.BLOCKED &&
                !isBlockedEitherWay(me, target) -> {
                friendships.remove(me to target)
                friendships.remove(target to me)
            }
            // They blocked me: not mine to lift.
            (target to me) in blocks ->
                throw SocialException(SocialFailure.BLOCKED)
            else -> throw SocialException(SocialFailure.UNKNOWN)
        }
    }

    override suspend fun blockedIds(me: AccountId, accessToken: String): Set<AccountId> {
        gate()
        return blocks.filter { it.first == me }.map { it.second }.toSet()
    }

    override suspend fun threads(me: AccountId, accessToken: String): List<ChatThread> {
        gate()
        return threadMap.values
            .filter { me in it.participantIds }
            .filter { thread ->
                thread.participantIds.none { other ->
                    other != me && isBlockedEitherWay(me, other)
                }
            }
    }

    override suspend fun unreadMessageCounts(
        me: AccountId,
        accessToken: String,
        sinceEpochMs: Long,
    ): Map<String, Int> {
        gate()
        return threadMap.values
            .filter { me in it.participantIds }
            .filter { thread ->
                thread.participantIds.none { other ->
                    other != me && isBlockedEitherWay(me, other)
                }
            }
            .mapNotNull { thread ->
                val count = messageMap[thread.id].orEmpty().count {
                    it.authorId != me && it.sentAtEpochMs > sinceEpochMs
                }
                if (count > 0) thread.id to count else null
            }
            .toMap()
    }

    override suspend fun messages(
        me: AccountId,
        threadId: String,
        accessToken: String,
    ): List<ChatMessage> {
        gate()
        val thread = threadMap[threadId]
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        if (me !in thread.participantIds) throw SocialException(SocialFailure.NOT_MEMBER)
        if (thread.participantIds.any { it != me && isBlockedEitherWay(me, it) }) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        return filterDeletedForMe(messageMap[threadId].orEmpty(), me)
    }

    /** Membership/block/friend rules shared by send + upload. */
    private fun requireCanSend(me: AccountId, threadId: String): ChatThread {
        val thread = threadMap[threadId]
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        if (me !in thread.participantIds) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
        val others = thread.participantIds.filter { it != me }
        if (others.any { isBlockedEitherWay(me, it) }) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        if (!thread.isGroup) {
            // DMs only between accepted friends.
            val other = others.singleOrNull()
            if (other == null ||
                friendships[me to other] != FriendshipState.ACCEPTED
            ) {
                throw SocialException(SocialFailure.NOT_FRIENDS)
            }
        }
        return thread
    }

    override suspend fun sendMessage(
        me: AccountId,
        threadId: String,
        body: String,
        clientMutationId: String,
        accessToken: String,
        replyToMessageId: String?,
        kind: String,
        attachmentUrl: String?,
        attachmentMeta: ChatAttachmentMeta?,
        forwardedFrom: ChatForwardedFrom?,
    ): ChatMessage {
        gate()
        requireCanSend(me, threadId)
        val existing = messageMap[threadId].orEmpty()
            .firstOrNull { it.clientMutationId == clientMutationId }
        if (existing != null) return existing // outbox dedupe
        sequence++
        val message = ChatMessage(
            id = "fake-message-$sequence",
            threadId = threadId,
            authorId = me,
            body = body,
            sentAtEpochMs = clock(),
            clientMutationId = clientMutationId,
            attachmentId = attachmentUrl,
            replyToMessageId = replyToMessageId?.takeIf { parent ->
                messageMap[threadId].orEmpty().any { it.id == parent }
            },
            kind = kind,
            attachmentMeta = attachmentMeta,
            forwardedFrom = forwardedFrom,
        )
        messageMap.getOrPut(threadId) { mutableListOf() } += message
        return message
    }

    // -- Chat media (Track AD fake bucket). Paths mirror the real
    // <thread>/<uploader>/<uuid>.<ext> layout; fake ids need not be
    // UUIDs, so marker handling here checks the prefix only. A
    // marker with no stored object resolves/copies as a failure,
    // never as a fabricated file.
    override suspend fun uploadChatAttachment(
        me: AccountId,
        threadId: String,
        source: ChatUploadSource,
        accessToken: String,
    ): UploadedChatAttachment {
        gate()
        requireCanSend(me, threadId)
        val kind = validateChatFile(source.name, source.mime, source.sizeBytes)
        // Capped read: validateChatFile capped the DECLARED
        // size; a stream that lies about it must not allocate
        // unboundedly before the size check below refuses it.
        val bytes = source.open().use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                total += read
                if (total > source.sizeBytes) {
                    throw SocialException(
                        SocialFailure.ATTACHMENT_INVALID,
                    )
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        if (bytes.size.toLong() != source.sizeBytes) {
            throw SocialException(SocialFailure.ATTACHMENT_INVALID)
        }
        val ext = chatStorageExtension(source.name, source.mime)
        val path = "$threadId/${me.value}/" +
            "${java.util.UUID.randomUUID()}.$ext"
        attachmentObjects[path] = bytes
        return UploadedChatAttachment(
            marker = chatAttachmentMarker(path),
            kind = kind,
            meta = ChatAttachmentMeta(
                name = source.name,
                sizeBytes = source.sizeBytes,
                mime = source.mime.substringBefore(';').trim(),
                durationMs = source.durationMs,
                width = source.width,
                height = source.height,
            ),
        )
    }

    private fun fakeMarkerPath(value: String?): String? =
        value?.takeIf { it.startsWith(CHAT_ATTACHMENT_MARKER) }
            ?.removePrefix(CHAT_ATTACHMENT_MARKER)
            ?.substringBefore('?')
            ?.takeIf { it.split('/').size == 3 }

    override suspend fun resolveChatAttachmentUrl(
        me: AccountId,
        attachmentUrl: String?,
        accessToken: String,
    ): String? {
        gate()
        if (attachmentUrl == null) return null
        val path = fakeMarkerPath(attachmentUrl)
            ?: return attachmentUrl.takeIf(::isSafeChatHttpsUrl)
        // Member-read rule, like the bucket policy.
        val threadId = path.substringBefore('/')
        if (me !in (threadMap[threadId]?.participantIds ?: emptyList())) {
            return null
        }
        if (path !in attachmentObjects) return null
        return "https://fake.invalid/$CHAT_ATTACHMENT_BUCKET/$path"
    }

    override suspend fun fetchChatAttachmentBytes(
        me: AccountId,
        attachmentUrl: String?,
        maxBytes: Int,
        accessToken: String,
    ): ByteArray? {
        gate()
        val path = fakeMarkerPath(attachmentUrl) ?: return null
        val threadId = path.substringBefore('/')
        if (me !in (threadMap[threadId]?.participantIds ?: emptyList())) {
            return null
        }
        val bytes = attachmentObjects[path] ?: return null
        return bytes.takeIf { it.size <= maxBytes }
    }

    override suspend fun copyChatAttachmentForForward(
        me: AccountId,
        attachmentUrl: String,
        destThreadId: String,
        accessToken: String,
    ): String {
        gate()
        val path = fakeMarkerPath(attachmentUrl) ?: return attachmentUrl
        requireCanSend(me, destThreadId)
        val bytes = attachmentObjects[path]
            ?: throw SocialException(SocialFailure.UNKNOWN)
        val fileName = path.substringAfterLast('/')
        val ext = fileName.substringAfterLast('.', "bin")
        val destPath = "$destThreadId/${me.value}/" +
            "${java.util.UUID.randomUUID()}.$ext"
        attachmentObjects[destPath] = bytes
        return chatAttachmentMarker(destPath)
    }

    override suspend fun deleteChatAttachmentFile(
        me: AccountId,
        attachmentUrl: String?,
        accessToken: String,
    ): Boolean {
        gate()
        if (attachmentUrl == null) return true
        val path = fakeMarkerPath(attachmentUrl)
            ?: legacyChatAttachmentPath(attachmentUrl)
            ?: return true // external/sticker: nothing of ours
        // Uploader-only delete, like the bucket policy: the
        // uploader segment must be me (legacy paths carry the
        // thread there instead, member delete per web).
        val segments = path.split('/')
        val allowed = if (path.startsWith("chat-attachments/")) {
            me in (threadMap[segments.getOrNull(1)]
                ?.participantIds ?: emptyList())
        } else {
            segments.getOrNull(1) == me.value
        }
        if (!allowed) return false
        attachmentObjects.remove(path)
        return path !in attachmentObjects
    }

    private fun findMessage(messageId: String): Pair<String, ChatMessage>? =
        messageMap.entries.firstNotNullOfOrNull { (tid, msgs) ->
            msgs.firstOrNull { it.id == messageId }?.let { tid to it }
        }

    private fun requireMember(me: AccountId, threadId: String): ChatThread {
        val thread = threadMap[threadId]
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        if (me !in thread.participantIds) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
        return thread
    }

    private fun replaceMessage(updated: ChatMessage) {
        val list = messageMap[updated.threadId] ?: return
        val i = list.indexOfFirst { it.id == updated.id }
        if (i >= 0) list[i] = updated
    }

    override suspend fun reactions(
        me: AccountId, messageIds: List<String>, accessToken: String,
    ): List<ChatReaction> {
        gate()
        val visible = messageIds.filter { id ->
            findMessage(id)?.let { (tid, _) ->
                me in (threadMap[tid]?.participantIds ?: emptyList())
            } == true
        }.toSet()
        return reactionRows.filter { it.messageId in visible }
    }

    override suspend fun toggleReaction(
        me: AccountId, messageId: String, emoji: String, accessToken: String,
    ): List<ChatReaction> {
        gate()
        val trimmed = emoji.trim()
        require(trimmed.isNotEmpty() && trimmed.length <= 12) { "pick an emoji" }
        val (tid, _) = findMessage(messageId)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        requireMember(me, tid)
        val existing = reactionRows.firstOrNull {
            it.messageId == messageId && it.userId == me && it.emoji == trimmed
        }
        if (existing != null) reactionRows.remove(existing) else {
            reactionRows += ChatReaction(messageId, me, trimmed, clock())
        }
        return reactionRows.filter { it.messageId == messageId }
    }

    override suspend fun editMessage(
        me: AccountId, messageId: String, body: String, accessToken: String,
    ): ChatMessage {
        gate()
        val (_, message) = findMessage(messageId)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        if (message.authorId != me) throw SocialException(SocialFailure.BLOCKED)
        val updated = message.copy(
            body = validateChatBody(body), editedAtEpochMs = clock(),
        )
        replaceMessage(updated)
        return updated
    }

    override suspend fun deleteMessageForMe(
        me: AccountId, messageId: String, accessToken: String,
    ) {
        gate()
        val (tid, message) = findMessage(messageId)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        requireMember(me, tid)
        replaceMessage(message.copy(deletedFor = message.deletedFor + me))
    }

    override suspend fun unsendMessage(
        me: AccountId, messageId: String, accessToken: String,
    ) {
        gate()
        val (tid, message) = findMessage(messageId)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        if (message.authorId != me) throw SocialException(SocialFailure.BLOCKED)
        if (!canUnsend(message, me, clock())) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        messageMap[tid]?.removeAll { it.id == messageId }
        reactionRows.removeAll { it.messageId == messageId }
    }

    override suspend fun setMessagePin(
        me: AccountId, messageId: String, pinned: Boolean, accessToken: String,
    ): ChatMessage {
        gate()
        val (tid, message) = findMessage(messageId)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        requireMember(me, tid)
        val updated = if (pinned) {
            message.copy(pinnedAtEpochMs = clock(), pinnedBy = me)
        } else {
            message.copy(pinnedAtEpochMs = null, pinnedBy = null)
        }
        replaceMessage(updated)
        return updated
    }

    override suspend fun searchMessages(
        me: AccountId, query: String, accessToken: String,
    ): List<ChatMessage> {
        gate()
        val mine = threadMap.values
            .filter { me in it.participantIds }
            .flatMap { filterDeletedForMe(messageMap[it.id].orEmpty(), me) }
        return searchChatMessagesLocal(mine, query)
    }

    override suspend fun createDm(
        me: AccountId, friendId: AccountId, accessToken: String,
    ): ChatThread {
        gate()
        if (me == friendId) throw SocialException(SocialFailure.SELF_ACTION)
        if (friendships[me to friendId] != FriendshipState.ACCEPTED) {
            throw SocialException(SocialFailure.NOT_FRIENDS)
        }
        threadMap.values.firstOrNull {
            !it.isGroup && it.participantIds.toSet() == setOf(me, friendId)
        }?.let { return it }
        sequence++
        val thread = ChatThread(
            id = "fake-thread-$sequence",
            title = profileOf(friendId).displayName,
            participantIds = listOf(me, friendId), isGroup = false,
        )
        seedThread(thread)
        return thread
    }

    override suspend fun createGroup(
        me: AccountId, title: String, memberIds: List<AccountId>,
        accessToken: String,
    ): ChatThread {
        gate()
        val ids = validateGroupMemberIds(memberIds, me)
        if (ids.any { friendships[me to it] != FriendshipState.ACCEPTED }) {
            throw SocialException(SocialFailure.NOT_FRIENDS)
        }
        sequence++
        val thread = ChatThread(
            id = "fake-thread-$sequence", title = validateGroupTitle(title),
            participantIds = listOf(me) + ids, isGroup = true,
            // Creator is admin (web create_group_thread RPC).
            memberRoles = (listOf(me) + ids).associateWith {
                if (it == me) {
                    GroupMemberRole.ADMIN
                } else {
                    GroupMemberRole.MEMBER
                }
            },
            createdBy = me,
        )
        seedThread(thread)
        return thread
    }

    override suspend fun addGroupMember(
        me: AccountId, threadId: String, userId: AccountId, accessToken: String,
    ) {
        gate()
        val thread = requireMember(me, threadId)
        if (!thread.isGroup) throw SocialException(SocialFailure.UNKNOWN)
        if (userId in thread.participantIds) return
        if (friendships[me to userId] != FriendshipState.ACCEPTED) {
            throw SocialException(SocialFailure.NOT_FRIENDS)
        }
        if (thread.participantIds.size >= CHAT_GROUP_MEMBER_CAP) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        threadMap[threadId] = thread.copy(
            participantIds = thread.participantIds + userId,
            memberRoles = thread.memberRoles +
                (userId to GroupMemberRole.MEMBER),
        )
    }

    override suspend fun setThreadMuted(
        me: AccountId, threadId: String, muted: Boolean, accessToken: String,
    ) {
        gate()
        val thread = requireMember(me, threadId)
        threadMap[threadId] = thread.copy(muted = muted)
    }

    // -- Bulletin + group admin (Track AH; web chat.ts Item 67).
    // The fake enforces the same rules the RPCs/RLS enforce:
    // friends-only bulletin, own-post delete, admin-only
    // rename/remove/delete/icon, leave with admin handover. --

    override suspend fun bulletinPosts(
        me: AccountId, accessToken: String,
    ): List<BulletinPost> {
        gate()
        return bulletinList
            .filter { post ->
                post.authorId == me ||
                    (friendships[me to post.authorId] ==
                        FriendshipState.ACCEPTED &&
                        !isBlockedEitherWay(me, post.authorId))
            }
            .sortedByDescending { it.createdAtEpochMs }
            .take(BULLETIN_HISTORY_LIMIT)
            .map { post ->
                post.copy(
                    authorName = post.authorName
                        ?: profiles[post.authorId]?.displayName
                            ?.takeIf { it.isNotBlank() },
                )
            }
    }

    override suspend fun postBulletin(
        me: AccountId, body: String, accessToken: String,
    ): BulletinPost {
        gate()
        sequence++
        val now = clock()
        val post = BulletinPost(
            id = "fake-bulletin-$sequence",
            authorId = me,
            body = validateBulletinBody(body),
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            authorName = profiles[me]?.displayName
                ?.takeIf { it.isNotBlank() },
        )
        bulletinList += post
        return post
    }

    override suspend fun deleteBulletinPost(
        me: AccountId, postId: String, accessToken: String,
    ) {
        gate()
        val post = bulletinList.firstOrNull { it.id == postId }
            ?: throw SocialException(SocialFailure.UNKNOWN)
        if (post.authorId != me) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        bulletinList.remove(post)
    }

    /** Group thread I belong to, or the honest refusal. */
    private fun requireGroupMember(
        me: AccountId, threadId: String,
    ): ChatThread {
        val thread = requireMember(me, threadId)
        if (!thread.isGroup) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        return thread
    }

    private fun requireGroupAdmin(
        me: AccountId, threadId: String,
    ): ChatThread {
        val thread = requireGroupMember(me, threadId)
        if (!thread.isGroupAdmin(me)) {
            throw SocialException(SocialFailure.NOT_ADMIN)
        }
        return thread
    }

    override suspend fun leaveGroup(
        me: AccountId, threadId: String, accessToken: String,
    ) {
        gate()
        val thread = requireGroupMember(me, threadId)
        val remaining = thread.participantIds.filter { it != me }
        if (remaining.isEmpty()) {
            // Last member out deletes the thread + its messages.
            threadMap.remove(threadId)
            messageMap.remove(threadId)
            return
        }
        var roles = thread.memberRoles - me
        if (thread.isGroupAdmin(me) &&
            roles.values.none { it == GroupMemberRole.ADMIN }
        ) {
            // Admin handover: earliest-joined remaining member
            // (participant order is join order).
            roles = roles + (remaining.first() to GroupMemberRole.ADMIN)
        }
        threadMap[threadId] = thread.copy(
            participantIds = remaining,
            memberRoles = roles,
        )
    }

    override suspend fun removeGroupMember(
        me: AccountId,
        threadId: String,
        userId: AccountId,
        accessToken: String,
    ) {
        gate()
        if (userId == me) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        val thread = requireGroupAdmin(me, threadId)
        if (userId !in thread.participantIds) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
        if (thread.memberRoles[userId] == GroupMemberRole.ADMIN) {
            // Web demo rule: another admin cannot be removed.
            throw SocialException(SocialFailure.NOT_ADMIN)
        }
        threadMap[threadId] = thread.copy(
            participantIds = thread.participantIds.filter {
                it != userId
            },
            memberRoles = thread.memberRoles - userId,
        )
    }

    override suspend fun renameGroup(
        me: AccountId,
        threadId: String,
        title: String,
        accessToken: String,
    ): ChatThread {
        gate()
        val thread = requireGroupAdmin(me, threadId)
        val updated = thread.copy(title = validateGroupTitle(title))
        threadMap[threadId] = updated
        return updated
    }

    override suspend fun deleteGroup(
        me: AccountId, threadId: String, accessToken: String,
    ) {
        gate()
        requireGroupAdmin(me, threadId)
        threadMap.remove(threadId)
        messageMap.remove(threadId)
    }

    override suspend fun setGroupIcon(
        me: AccountId,
        threadId: String,
        iconImage: String?,
        accessToken: String,
    ): ChatThread {
        gate()
        val thread = requireGroupAdmin(me, threadId)
        val updated = thread.copy(
            iconImage = iconImage?.takeIf { it.isNotBlank() },
        )
        threadMap[threadId] = updated
        return updated
    }

    override suspend fun rooms(me: AccountId, accessToken: String): List<StudyRoom> {
        gate()
        // Legacy summary list: open study rooms I am in (Track AB
        // hub uses openStudyRooms + join for the full surface).
        return studyRoomsFake.openStudyRooms(me, accessToken)
            .filter { me in it.memberIds }
            .filter { room ->
                room.memberIds.none { other ->
                    other != me && isBlockedEitherWay(me, other)
                }
            }
    }

    override suspend fun joinRoomByCode(
        me: AccountId,
        code: String,
        accessToken: String,
    ): StudyRoom {
        gate()
        // Identity comes from the session, never a client-supplied
        // p_user_id. Block stays total: a room with a blocked
        // member cannot be joined through the legacy path either.
        val normalized = LiveRoomCodes.normalize(code)
        val target = studyRoomsFake.openStudyRooms(me, accessToken)
            .firstOrNull { it.code == normalized }
        if (target != null &&
            target.memberIds.any { it != me && isBlockedEitherWay(me, it) }
        ) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        return studyRoomsFake.joinStudyRoomByCode(
            me, normalized, profileOf(me).displayName, accessToken,
        )
    }

    override suspend fun duels(me: AccountId, accessToken: String): List<Duel> {
        gate()
        return duelsFake.list(me)
    }

    // -- Duels (Track X): delegate to the shared fake graph. --
    override suspend fun createDuel(
        me: AccountId,
        challengedId: AccountId,
        deckSnapshotId: String,
        deckTitle: String,
        questionCount: Int,
        seed: String,
        accessToken: String,
    ): Duel {
        gate()
        return duelsFake.createDuel(
            me, challengedId, deckSnapshotId, deckTitle,
            questionCount, seed, accessToken,
        )
    }

    override suspend fun duel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        gate()
        return duelsFake.duel(me, duelId, accessToken)
    }

    override suspend fun submitDuelResult(
        me: AccountId,
        duelId: String,
        result: DuelResult,
        accessToken: String,
    ): Duel {
        gate()
        return duelsFake.submitDuelResult(me, duelId, result, accessToken)
    }

    override suspend fun declineDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        gate()
        return duelsFake.declineDuel(me, duelId, accessToken)
    }

    override suspend fun cancelDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        gate()
        return duelsFake.cancelDuel(me, duelId, accessToken)
    }

    override suspend fun markDuelExpired(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel {
        gate()
        return duelsFake.markDuelExpired(me, duelId, accessToken)
    }

    override suspend fun headToHead(
        me: AccountId,
        friendId: AccountId,
        accessToken: String,
    ): HeadToHeadStats {
        gate()
        return duelsFake.headToHead(me, friendId, accessToken)
    }

    override suspend fun duelQuestions(
        me: AccountId,
        duel: Duel,
        localDecks: List<io.github.frxdwashere.knowly.core.model.Deck>,
        accessToken: String,
    ): List<io.github.frxdwashere.knowly.core.model.Question> {
        gate()
        return duelsFake.duelQuestions(me, duel, localDecks, accessToken)
    }

    override suspend fun league(me: AccountId, accessToken: String): List<LeagueEntry> {
        gate()
        val seeded = leagueList
            .filter { it.isMe || !isBlockedEitherWay(me, it.profile.accountId) }
        // Synced rows for the current week join the board (a seeded
        // row for the same user wins, as test fixtures intend).
        val weekStart = leagueWeekStartKey()
        val seededIds = seeded.map { it.profile.accountId }.toSet()
        val synced = leagueRows.entries
            .filter { (key, _) -> key.second == weekStart }
            .filter { (key, _) -> key.first !in seededIds }
            .filter { (key, _) ->
                key.first == me || !isBlockedEitherWay(me, key.first)
            }
            .map { (key, xp) ->
                LeagueEntry(
                    profile = profileOf(key.first),
                    xp = xp,
                    rank = 0,
                    isMe = key.first == me,
                    weekStart = weekStart,
                )
            }
        return rankLeagueEntries(seeded + synced)
    }

    override suspend fun myLeagueEntry(
        me: AccountId,
        weekStart: String,
        accessToken: String,
    ): LeagueEntry? {
        gate()
        val xp = leagueRows[me to weekStart] ?: return null
        return LeagueEntry(
            profile = profileOf(me),
            xp = xp,
            rank = 0,
            isMe = true,
            weekStart = weekStart,
        )
    }

    override suspend fun upsertLeagueEntry(
        me: AccountId,
        weekStart: String,
        xp: Int,
        accessToken: String,
    ): LeagueEntry {
        gate()
        leagueRows[me to weekStart] = xp.coerceAtLeast(0)
        return LeagueEntry(
            profile = profileOf(me),
            xp = leagueRows.getValue(me to weekStart),
            rank = 0,
            isMe = true,
            weekStart = weekStart,
        )
    }

    override suspend fun logActivityEvent(
        me: AccountId,
        event: NewActivityEvent,
        accessToken: String,
    ) {
        gate()
        loggedActivityEvents += me to event
        sequence++
        activityList += ActivityItem(
            id = "fake-activity-$sequence",
            actor = profileOf(me),
            kind = activityKindFor(event.actionType),
            summary = listOfNotNull(
                event.actionType.replace('_', ' '),
                event.deckTitle?.takeIf { it.isNotBlank() },
                event.xpEarned?.takeIf { it > 0 }?.let { "+$it XP" },
            ).joinToString(" · "),
            atEpochMs = clock(),
            actionType = event.actionType,
            deckTitle = event.deckTitle,
            score = event.score,
            percentage = event.percentage,
            xpEarned = event.xpEarned,
            duelId = event.duelId,
            isMe = true,
        )
    }

    override suspend fun activity(me: AccountId, accessToken: String): List<ActivityItem> =
        activityPage(me, accessToken)

    override suspend fun activityPage(
        me: AccountId,
        accessToken: String,
        limit: Int,
        beforeEpochMs: Long?,
    ): List<ActivityItem> {
        gate()
        return activityList
            .filter { item ->
                item.actor.accountId == me ||
                    (!isBlockedEitherWay(me, item.actor.accountId) &&
                        friendships[me to item.actor.accountId] ==
                        FriendshipState.ACCEPTED)
            }
            .filter { beforeEpochMs == null || it.atEpochMs < beforeEpochMs }
            .sortedByDescending { it.atEpochMs }
            .take(limit.coerceAtLeast(0))
            .map { it.copy(isMe = it.actor.accountId == me) }
    }

    override suspend fun deleteActivityEvent(
        me: AccountId, eventId: String, accessToken: String,
    ) {
        gate()
        // Own entries only; someone else's id is
        // indistinguishable from a missing one.
        val removed = activityList.removeAll {
            it.id == eventId && it.actor.accountId == me
        }
        if (!removed) throw SocialException(SocialFailure.UNKNOWN)
    }

    override suspend fun report(
        me: AccountId,
        targetKind: ReportTargetKind,
        targetId: String,
        reason: ReportReason,
        details: String?,
        accessToken: String,
    ): Report {
        gate()
        sequence++
        val report = Report(
            id = "fake-report-$sequence",
            targetKind = targetKind,
            targetId = targetId,
            reason = reason,
        )
        reports += me to report
        return report
    }

    override suspend fun myReports(me: AccountId, accessToken: String): List<Report> {
        gate()
        return reports.filter { it.first == me }.map { it.second }
    }

    override suspend fun updatePrivacy(
        me: AccountId,
        settings: PrivacySettings,
        accessToken: String,
    ) {
        gate()
        privacy[me] = settings
    }

    override suspend fun myProfile(
        me: AccountId,
        accessToken: String,
    ): SocialProfile? {
        gate()
        return profiles[me]
    }

    private val publishedDeckMap = mutableMapOf<String, PublishedDeck>()

    fun seedPublishedDeck(deck: PublishedDeck) {
        publishedDeckMap[deck.id] = deck
    }

    override suspend fun profileById(
        me: AccountId,
        target: AccountId,
        accessToken: String,
    ): SocialProfile? {
        gate()
        if (isBlockedEitherWay(me, target)) return null
        val profile = profiles[target] ?: return null
        // RLS mirror: self, any non-blocked friendship row
        // (accepted or pending either way), or explicitly public.
        val related = me == target ||
            friendships[me to target] != null || profile.isPublic
        return if (related) profile else null
    }

    override suspend fun publishedDecks(
        me: AccountId,
        owner: AccountId,
        accessToken: String,
    ): List<PublishedDeck> {
        gate()
        if (isBlockedEitherWay(me, owner)) return emptyList()
        return publishedDeckMap.values
            .filter { it.ownerId == owner }
            .sortedByDescending { it.createdAtEpochMs ?: 0L }
            .map { it.copy(payloadJson = null) }
    }

    override suspend fun publishedDeck(
        me: AccountId,
        publishedId: String,
        accessToken: String,
    ): PublishedDeck? {
        gate()
        val deck = publishedDeckMap[publishedId] ?: return null
        if (isBlockedEitherWay(me, deck.ownerId)) return null
        return deck
    }

    override suspend fun incrementRemixCount(
        publishedId: String,
        accessToken: String,
    ) {
        gate()
        publishedDeckMap[publishedId]?.let { deck ->
            publishedDeckMap[publishedId] =
                deck.copy(remixCount = deck.remixCount + 1)
        }
    }

    private val shareLinks = mutableMapOf<String, ShareLink>()

    override suspend fun createShareLink(
        me: AccountId,
        resourceType: String,
        resourceId: String,
        title: String?,
        accessToken: String,
        payloadJson: String?,
        visibility: String,
        expiresAtEpochMs: Long?,
        allowedEmails: List<String>,
    ): ShareLink {
        gate()
        // Mirror the schema: payload/title NOT NULL, visibility
        // checked, upsert on (owner, resource_type, resource_id)
        // rotates the token (web saveShareLink default).
        requireSharePayload(payloadJson)
        val cleanTitle = requireShareTitle(title)
        requireShareVisibility(visibility)
        val cleanEmails = requireShareEmails(visibility, allowedEmails)
        shareLinks.values.removeAll {
            it.ownerId == me && it.resourceType == resourceType &&
                it.resourceId == resourceId
        }
        val link = ShareLink(
            token = ShareTokens.generate(),
            ownerId = me,
            resourceType = resourceType,
            resourceId = resourceId,
            title = cleanTitle,
            visibility = visibility,
            allowedEmails = cleanEmails,
            expiresAtEpochMs = expiresAtEpochMs,
            payloadJson = payloadJson,
        )
        shareLinks[link.token] = link
        return link
    }

    override suspend fun shareLink(
        token: String,
        accessToken: String,
    ): ShareLink? {
        gate()
        val link = shareLinks[token] ?: return null
        val expires = link.expiresAtEpochMs
        if (expires != null && expires <= clock()) return null
        return link
    }

    private val sharedResources = mutableMapOf<String, SharedResource>()

    fun seedSharedResource(resource: SharedResource) {
        sharedResources[resource.identifier] = resource
    }

    override suspend fun sharedResource(
        identifier: String,
        accessToken: String,
    ): SharedResource? {
        gate()
        return sharedResources[identifier]
    }
}

/**
 * Real Supabase PostgREST social transport, LIVE per owner ruling
 * 2026-12-27 ("Remove gates"). Table/column names verified against
 * the live schema by anon probes 2026-12-27: friendships
 * (requester_id/addressee_id/status/blocked_by — blocks live here,
 * there is no `blocks` table), profiles (id/display_name/username/
 * bio/school/grade_level/invite_code; no privacy columns exist —
 * re-verified against web main 1f31f7c 2026-12-28: the generated
 * `profiles` Row in src/integrations/supabase/types.ts has 24
 * columns, none privacy-shaped under any name, and web privacy
 * toggles are per-device localStorage only,
 * src/lib/social/privacy-preferences.ts),
 * chat_threads (id/title/created_by/kind), chat_thread_members,
 * chat_messages (thread_id/sender_id/body/kind/attachment_url — no
 * client_mutation_id column in web types or send path either, so
 * outbox dedupe is client-side only; see sendMessage),
 * study_rooms (id/title/host_id/code/status) + study_room_members,
 * live_rooms (id/host_id/code/status/question_count), duels
 * (challenger_id/challenged_id/status/challenger_score/challenged_score/deck_title/winner_id),
 * league_entries (user_id/xp/week_start), activity_events
 * (user_id/action_type/deck_title/xp_earned), chat_reports
 * (reporter_id/reported_user_id/message_id/thread_id/reason),
 * share_links (share_token/custom_slug/owner_id/resource_type/resource_id/title/
 * visibility/expires_at/payload; anon has no grant — token reads
 * need a session). Anon writes are RLS-denied on every table probed.
 * Errors throw [SocialException]; nothing is faked or swallowed.
 * Realtime joining is not implemented here; [channelDescriptor] only
 * vends private-only descriptors (web still uses public channels
 * incl. `chat-presence:global` — see
 * knowly-android-plan/phase0/WEB-realtime-private-channels.patch).
 */
class SupabaseSocialTransport(
    private val config: CloudConfig,
    gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
    private val storageHttp: ChatStorageHttp =
        UrlConnectionChatStorageHttp(),
    private val studyRoomsImpl: SupabaseStudyRoomTransport =
        SupabaseStudyRoomTransport(config, gates, http),
) : SocialTransport, DuelTransport,
    LiveRoomTransport by SupabaseLiveRoomTransport(config, gates, http),
    StudyRoomTransport by studyRoomsImpl,
    GroupBulletinTransport by SupabaseGroupBulletinTransport(
        config, gates, http,
    ) {

    private val duelsImpl = SupabaseDuelTransport(config, gates, http)

    init {
        NetworkPolicy.requireConstructable(CloudFeature.SOCIAL, gates, config)
    }

    private val base = config.projectUrl.trimEnd('/')

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** Private-only descriptor; joining is a separate step. */
    fun channelDescriptor(topic: String): RealtimeChannel = RealtimeChannel(topic)

    private fun fail(status: Int): Nothing = throw SocialException(
        when (status) {
            401, 403 -> SocialFailure.BLOCKED
            409 -> SocialFailure.CONFLICT
            429 -> SocialFailure.RATE_LIMITED
            else -> SocialFailure.UNKNOWN
        },
    )

    private suspend fun get(path: String, accessToken: String): JsonArray {
        val response = http.execute(
            HttpRequest(
                method = "GET",
                url = "$base$path",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!response.isSuccess) fail(response.status)
        return Json.parseToJsonElement(response.body) as? JsonArray
            ?: JsonArray(emptyList())
    }

    private suspend fun post(
        path: String,
        body: String,
        accessToken: String,
        prefer: String = "return=representation",
    ): String {
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base$path",
                headers = supabaseHeaders(
                    config, accessToken, mapOf("Prefer" to prefer),
                ),
                body = body,
            ),
        )
        if (!response.isSuccess) fail(response.status)
        return response.body
    }

    private suspend fun mutate(
        method: String,
        path: String,
        body: String?,
        accessToken: String,
    ) {
        val response = http.execute(
            HttpRequest(
                method = method,
                url = "$base$path",
                headers = supabaseHeaders(config, accessToken),
                body = body,
            ),
        )
        if (!response.isSuccess) fail(response.status)
    }

    private fun str(
        row: kotlinx.serialization.json.JsonObject,
        key: String,
    ): String? = (row[key] as? kotlinx.serialization.json.JsonPrimitive)
        ?.takeIf { it !is kotlinx.serialization.json.JsonNull }
        ?.content

    private fun epochMs(value: String?): Long = value?.let {
        runCatching {
            java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()
        }.getOrNull()
    } ?: 0L

    private fun profileFromRow(
        row: kotlinx.serialization.json.JsonObject,
    ): SocialProfile = SocialProfile(
        accountId = AccountId(
            str(row, "id") ?: str(row, "user_id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
        ),
        displayName = str(row, "display_name").orEmpty(),
        username = str(row, "username").orEmpty(),
        school = str(row, "school")?.takeIf { it.isNotBlank() },
        gradeLevel = str(row, "grade_level")
            ?.takeIf { it.isNotBlank() },
        // Web ProfileCard showcase columns. Absent/null stays
        // null (unknown), never a fabricated zero.
        avatarEmoji = str(row, "avatar_emoji")
            ?.takeIf { it.isNotBlank() },
        bio = str(row, "bio")?.takeIf { it.isNotBlank() },
        isVerified = str(row, "is_verified") == "true",
        totalXp = str(row, "total_xp")?.toIntOrNull(),
        currentStreak = str(row, "current_streak")?.toIntOrNull(),
        longestStreak = str(row, "longest_streak")?.toIntOrNull(),
        memberSinceEpochMs = epochMs(str(row, "created_at"))
            .takeIf { it > 0 },
        inviteCode = str(row, "invite_code")
            ?.takeIf { it.isNotBlank() },
    )

    private fun publishedDeckFromRow(
        row: kotlinx.serialization.json.JsonObject,
        withPayload: Boolean,
    ): PublishedDeck = PublishedDeck(
        id = str(row, "id")
            ?: throw SocialException(SocialFailure.UNKNOWN),
        ownerId = AccountId(
            str(row, "owner_id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
        ),
        title = str(row, "title").orEmpty(),
        subject = str(row, "subject")?.takeIf { it.isNotBlank() },
        description = str(row, "description")
            ?.takeIf { it.isNotBlank() },
        tags = (row["tags"] as? JsonArray)?.mapNotNull {
            (it as? kotlinx.serialization.json.JsonPrimitive)?.content
        } ?: emptyList(),
        questionCount = str(row, "question_count")?.toIntOrNull() ?: 0,
        remixCount = str(row, "remix_count")?.toIntOrNull() ?: 0,
        remixedFromId = str(row, "remixed_from"),
        createdAtEpochMs = epochMs(str(row, "created_at"))
            .takeIf { it > 0 },
        payloadJson = if (withPayload) {
            row["payload"]?.takeIf {
                it !is kotlinx.serialization.json.JsonNull
            }?.toString()
        } else {
            null
        },
    )

    /** Profile lookup for display names; missing rows stay absent. */
    private suspend fun profilesById(
        ids: Collection<AccountId>,
        accessToken: String,
    ): Map<AccountId, SocialProfile> {
        val wanted = ids.map { it.value }.distinct()
        if (wanted.isEmpty()) return emptyMap()
        val rows = get(
            "/rest/v1/profiles?select=*&id=in.(${wanted.joinToString(",") { enc(it) }})",
            accessToken,
        )
        return rows.mapNotNull {
            runCatching { profileFromRow(it.jsonObject) }.getOrNull()
        }.associateBy { it.accountId }
    }

    private fun placeholderProfile(id: AccountId) =
        SocialProfile(id, displayName = "", username = "")

    /**
     * The one friendships row for a pair, either direction
     * (web `getFriendshipWith`). The DB unique index is on
     * LEAST/GREATEST(requester,addressee), so direction must
     * never be assumed — the old block upsert on
     * (requester_id,addressee_id) conflicted whenever the
     * existing row pointed the other way.
     */
    private suspend fun friendshipRow(
        me: AccountId, target: AccountId, accessToken: String,
    ): kotlinx.serialization.json.JsonObject? {
        val rows = get(
            "/rest/v1/friendships?select=*&or=(" +
                "and(requester_id.eq.${enc(me.value)}," +
                "addressee_id.eq.${enc(target.value)})," +
                "and(requester_id.eq.${enc(target.value)}," +
                "addressee_id.eq.${enc(me.value)}))&limit=1",
            accessToken,
        )
        return rows.firstOrNull()?.jsonObject
    }

    override suspend fun friends(me: AccountId, accessToken: String): List<Friend> {
        val rows = get(
            "/rest/v1/friendships?select=*&or=(requester_id.eq.${enc(me.value)}," +
                "addressee_id.eq.${enc(me.value)})" +
                "&order=updated_at.desc",
            accessToken,
        )
        val parsed = rows.mapNotNull { element ->
            val row = element.jsonObject
            val requester = str(row, "requester_id")
            val otherId = if (requester == me.value) {
                str(row, "addressee_id")
            } else {
                requester
            } ?: return@mapNotNull null
            val status = str(row, "status")
            val blockedBy = str(row, "blocked_by")
            val updatedAt = epochMs(str(row, "updated_at"))
            val friend = when {
                status == "blocked" || blockedBy != null -> Friend(
                    profile = placeholderProfile(AccountId(otherId)),
                    state = FriendshipState.BLOCKED,
                    // No marker (web-created block) or my own
                    // block: liftable. Their block: not mine.
                    canUnblock = blockedBy == null ||
                        blockedBy == me.value,
                    updatedAtEpochMs = updatedAt,
                )
                status == "accepted" -> Friend(
                    profile = placeholderProfile(AccountId(otherId)),
                    state = FriendshipState.ACCEPTED,
                    updatedAtEpochMs = updatedAt,
                )
                status == "declined" -> Friend(
                    profile = placeholderProfile(AccountId(otherId)),
                    state = FriendshipState.DECLINED,
                    declinedAtEpochMs = updatedAt.takeIf { it > 0 },
                    declinedMyRequest = requester == me.value,
                    updatedAtEpochMs = updatedAt,
                )
                status == "pending" -> Friend(
                    profile = placeholderProfile(AccountId(otherId)),
                    state = if (requester == me.value) {
                        FriendshipState.PENDING_OUTGOING
                    } else {
                        FriendshipState.PENDING_INCOMING
                    },
                    updatedAtEpochMs = updatedAt,
                )
                // Unknown status: no honest rendering exists;
                // web's split drops it from every list too.
                else -> return@mapNotNull null
            }
            AccountId(otherId) to friend
        }
        val profiles = profilesById(parsed.map { it.first }, accessToken)
        return parsed.map { (id, friend) ->
            friend.copy(
                profile = (profiles[id] ?: placeholderProfile(id))
                    .copy(inviteCode = null),
            )
        }
    }

    override suspend fun lookupByUsername(
        me: AccountId, username: String, accessToken: String,
    ): SocialProfile? {
        val normalized = validatedUsername(username)
            ?: throw SocialException(SocialFailure.INVALID_USERNAME)
        val body = post(
            "/rest/v1/rpc/lookup_profile_by_username",
            buildJsonObject { put("p_username", normalized) }
                .toString(),
            accessToken,
        )
        val row = (Json.parseToJsonElement(body) as? JsonArray)
            ?.firstOrNull()?.jsonObject ?: return null
        return profileFromRow(row).copy(inviteCode = null)
    }

    override suspend fun lookupByInviteCode(
        me: AccountId, code: String, accessToken: String,
    ): SocialProfile? {
        val normalized = validatedInviteCode(code)
            ?: throw SocialException(
                SocialFailure.INVALID_INVITE_CODE,
            )
        val body = post(
            "/rest/v1/rpc/lookup_profile_by_invite_code",
            buildJsonObject { put("p_code", normalized) }
                .toString(),
            accessToken,
        )
        val row = (Json.parseToJsonElement(body) as? JsonArray)
            ?.firstOrNull()?.jsonObject ?: return null
        return profileFromRow(row).copy(inviteCode = null)
    }

    override suspend fun sendFriendRequest(
        me: AccountId,
        target: AccountId,
        accessToken: String,
    ) {
        if (me == target) throw SocialException(SocialFailure.SELF_ACTION)
        // Web sendFriendRequest: a declined row is revived to
        // pending (the unique pair index would reject a fresh
        // insert and brick the pair), subject to the 30-day
        // cooldown when they declined me.
        val existing = friendshipRow(me, target, accessToken)
        if (existing != null) {
            val status = str(existing, "status")
            val blockedBy = str(existing, "blocked_by")
            when {
                status == "blocked" || blockedBy != null ->
                    throw SocialException(SocialFailure.BLOCKED)
                status == "declined" -> {
                    val iWasRequester =
                        str(existing, "requester_id") == me.value
                    if (isDeclineCooldownActive(
                            epochMs(str(existing, "updated_at"))
                                .takeIf { it > 0 },
                            iWasRequester,
                            System.currentTimeMillis(),
                        )
                    ) {
                        throw SocialException(
                            SocialFailure.DECLINE_COOLDOWN,
                        )
                    }
                    val id = str(existing, "id")
                        ?: throw SocialException(
                            SocialFailure.UNKNOWN,
                        )
                    mutate(
                        method = "PATCH",
                        path = "/rest/v1/friendships" +
                            "?id=eq.${enc(id)}&status=eq.declined",
                        body = buildJsonObject {
                            put("status", "pending")
                        }.toString(),
                        accessToken = accessToken,
                    )
                    return
                }
                else -> throw SocialException(
                    SocialFailure.CONFLICT,
                )
            }
        }
        post(
            "/rest/v1/friendships",
            buildJsonObject {
                put("requester_id", me.value)
                put("addressee_id", target.value)
                put("status", "pending")
            }.toString(),
            accessToken,
        )
    }

    override suspend fun respondFriendRequest(
        me: AccountId,
        requester: AccountId,
        accept: Boolean,
        accessToken: String,
    ) {
        if (me == requester) throw SocialException(SocialFailure.SELF_ACTION)
        // Decline PATCHes to `declined` (web), never DELETE:
        // deleting erased the cooldown record and let a
        // declined requester re-ask immediately. The pending
        // filter keeps a stale tap from flipping a settled row.
        mutate(
            method = "PATCH",
            path = "/rest/v1/friendships" +
                "?requester_id=eq.${enc(requester.value)}" +
                "&addressee_id=eq.${enc(me.value)}" +
                "&status=eq.pending",
            body = buildJsonObject {
                put("status", if (accept) "accepted" else "declined")
            }.toString(),
            accessToken = accessToken,
        )
    }

    override suspend fun removeFriend(
        me: AccountId, target: AccountId, accessToken: String,
    ) {
        val row = friendshipRow(me, target, accessToken)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        if (str(row, "status") == "blocked" ||
            str(row, "blocked_by") != null
        ) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        val id = str(row, "id")
            ?: throw SocialException(SocialFailure.UNKNOWN)
        mutate(
            method = "DELETE",
            path = "/rest/v1/friendships?id=eq.${enc(id)}",
            body = null,
            accessToken = accessToken,
        )
    }

    override suspend fun ensureInviteCode(
        me: AccountId, accessToken: String,
    ): String {
        val rows = get(
            "/rest/v1/profiles?select=invite_code" +
                "&id=eq.${enc(me.value)}",
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(
                SocialFailure.PROFILE_NOT_AVAILABLE,
            )
        str(row, "invite_code")?.takeIf { it.isNotBlank() }
            ?.let { return it }
        // Generate + claim; a unique-index collision (409)
        // retries with a fresh code, and the is.null filter
        // keeps a racing device from overwriting a code that
        // landed first.
        repeat(5) {
            val code = generateInviteCode()
            try {
                mutate(
                    method = "PATCH",
                    path = "/rest/v1/profiles" +
                        "?id=eq.${enc(me.value)}" +
                        "&invite_code=is.null",
                    body = buildJsonObject {
                        put("invite_code", code)
                    }.toString(),
                    accessToken = accessToken,
                )
                val check = get(
                    "/rest/v1/profiles?select=invite_code" +
                        "&id=eq.${enc(me.value)}",
                    accessToken,
                )
                val landed = check.firstOrNull()?.jsonObject
                    ?.let { str(it, "invite_code") }
                if (!landed.isNullOrBlank()) return landed
            } catch (e: SocialException) {
                if (e.failure != SocialFailure.CONFLICT) throw e
            }
        }
        throw SocialException(SocialFailure.CONFLICT)
    }

    override suspend fun block(me: AccountId, target: AccountId, accessToken: String) {
        if (me == target) throw SocialException(SocialFailure.SELF_ACTION)
        // Blocks live on the friendship row (blocked_by).
        // PATCH the existing pair row by id whichever way it
        // points; insert only when no row exists.
        val existing = friendshipRow(me, target, accessToken)
        if (existing != null) {
            val id = str(existing, "id")
                ?: throw SocialException(SocialFailure.UNKNOWN)
            mutate(
                method = "PATCH",
                path = "/rest/v1/friendships?id=eq.${enc(id)}",
                body = buildJsonObject {
                    put("status", "blocked")
                    put("blocked_by", me.value)
                }.toString(),
                accessToken = accessToken,
            )
            return
        }
        post(
            "/rest/v1/friendships",
            buildJsonObject {
                put("requester_id", me.value)
                put("addressee_id", target.value)
                put("status", "blocked")
                put("blocked_by", me.value)
            }.toString(),
            accessToken,
            prefer = "return=minimal",
        )
    }

    override suspend fun unblock(me: AccountId, target: AccountId, accessToken: String) {
        val row = friendshipRow(me, target, accessToken)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        val blockedBy = str(row, "blocked_by")
        if (str(row, "status") != "blocked" && blockedBy == null) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        // Their block is not mine to lift (web deletes the row
        // either way; Android keeps the stricter boundary).
        if (blockedBy != null && blockedBy != me.value) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        val id = str(row, "id")
            ?: throw SocialException(SocialFailure.UNKNOWN)
        mutate(
            method = "DELETE",
            path = "/rest/v1/friendships?id=eq.${enc(id)}",
            body = null,
            accessToken = accessToken,
        )
    }

    override suspend fun blockedIds(me: AccountId, accessToken: String): Set<AccountId> {
        val rows = get(
            "/rest/v1/friendships?select=addressee_id,requester_id" +
                "&blocked_by=eq.${enc(me.value)}",
            accessToken,
        )
        return rows.mapNotNull { element ->
            val row = element.jsonObject
            val other = if (str(row, "requester_id") == me.value) {
                str(row, "addressee_id")
            } else {
                str(row, "requester_id")
            }
            other?.let(::AccountId)
        }.toSet()
    }

    override suspend fun threads(me: AccountId, accessToken: String): List<ChatThread> {
        // Track AH: roles + join order ride the same member query
        // (web listThreadMembers orders by joined_at); group-admin
        // controls key off these rows, never off created_by.
        val memberRows = get(
            "/rest/v1/chat_thread_members" +
                "?select=thread_id,user_id,role,joined_at" +
                "&order=joined_at.asc",
            accessToken,
        )
        val participants = memberRows.groupBy(
            { str(it.jsonObject, "thread_id").orEmpty() },
            { str(it.jsonObject, "user_id").orEmpty() },
        )
        val roles = memberRows.groupBy(
            { str(it.jsonObject, "thread_id").orEmpty() },
        ).mapValues { (_, rows) ->
            rows.mapNotNull { element ->
                val row = element.jsonObject
                val userId = str(row, "user_id")
                    ?: return@mapNotNull null
                AccountId(userId) to
                    groupMemberRoleFromWire(str(row, "role"))
            }.toMap()
        }
        val mutedIds = runCatching {
            get(
                "/rest/v1/chat_thread_members?select=thread_id" +
                    "&user_id=eq.${enc(me.value)}&muted=eq.true",
                accessToken,
            ).mapNotNull { str(it.jsonObject, "thread_id") }.toSet()
        }.getOrDefault(emptySet())
        val rows = get(
            "/rest/v1/chat_threads?select=*&order=updated_at.desc",
            accessToken,
        )
        return rows.map { element ->
            val row = element.jsonObject
            val id = str(row, "id")
                ?: throw SocialException(SocialFailure.UNKNOWN)
            val memberIds = participants[id].orEmpty()
                .filter { it.isNotEmpty() }.map(::AccountId)
            ChatThread(
                id = id,
                title = str(row, "title").orEmpty(),
                participantIds = memberIds,
                isGroup = str(row, "kind") == "group" || memberIds.size > 2,
                muted = id in mutedIds,
                memberRoles = roles[id].orEmpty(),
                iconImage = str(row, "icon_image")
                    ?.takeIf { it.isNotBlank() },
                createdBy = str(row, "created_by")?.let(::AccountId),
            )
        }
    }

    override suspend fun unreadMessageCounts(
        me: AccountId,
        accessToken: String,
        sinceEpochMs: Long,
    ): Map<String, Int> {
        // Membership first, then one id-only message query scoped to
        // my threads: the count never relies on RLS alone to keep
        // other people's threads out, and no message body is fetched
        // just to badge a tab. Exact count — no limit; a response
        // past the HTTP size ceiling fails the call and the caller
        // keeps its last honest counts instead of a capped guess.
        val memberRows = get(
            "/rest/v1/chat_thread_members?select=thread_id" +
                "&user_id=eq.${enc(me.value)}",
            accessToken,
        )
        val threadIds = memberRows
            .mapNotNull { str(it.jsonObject, "thread_id") }
            .filter { it.isNotEmpty() }
            .distinct()
        if (threadIds.isEmpty()) return emptyMap()
        val since = java.time.Instant.ofEpochMilli(sinceEpochMs).toString()
        val rows = get(
            "/rest/v1/chat_messages?select=thread_id" +
                "&sender_id=neq.${enc(me.value)}" +
                "&created_at=gt.${enc(since)}" +
                "&thread_id=in.(${threadIds.joinToString(",") { enc(it) }})",
            accessToken,
        )
        val mine = threadIds.toSet()
        return rows
            .mapNotNull { str(it.jsonObject, "thread_id") }
            .filter { it in mine }
            .groupingBy { it }
            .eachCount()
    }

    private fun messageFromRow(
        row: kotlinx.serialization.json.JsonObject,
    ): ChatMessage = ChatMessage(
        id = str(row, "id") ?: throw SocialException(SocialFailure.UNKNOWN),
        threadId = str(row, "thread_id").orEmpty(),
        authorId = AccountId(
            str(row, "sender_id") ?: throw SocialException(SocialFailure.UNKNOWN),
        ),
        body = str(row, "body").orEmpty(),
        sentAtEpochMs = epochMs(str(row, "created_at")),
        attachmentId = str(row, "attachment_url"),
        replyToMessageId = str(row, "reply_to_message_id"),
        editedAtEpochMs = epochMs(str(row, "edited_at")).takeIf { it > 0 },
        deletedFor = (row["deleted_for"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.map(::AccountId)?.toSet() ?: emptySet(),
        kind = str(row, "kind") ?: "text",
        pinnedAtEpochMs = epochMs(str(row, "pinned_at")).takeIf { it > 0 },
        pinnedBy = str(row, "pinned_by")?.let(::AccountId),
        attachmentMeta = attachmentMetaFromRow(row),
        forwardedFrom = forwardedFromRow(row),
    )

    private fun attachmentMetaFromRow(
        row: kotlinx.serialization.json.JsonObject,
    ): ChatAttachmentMeta? {
        val meta = row["attachment_meta"] as?
            kotlinx.serialization.json.JsonObject ?: return null
        if (meta.isEmpty()) return null
        return ChatAttachmentMeta(
            name = str(meta, "name"),
            sizeBytes = str(meta, "size_bytes")?.toLongOrNull(),
            mime = str(meta, "mime"),
            durationMs = str(meta, "duration_ms")?.toLongOrNull(),
            width = str(meta, "width")?.toIntOrNull(),
            height = str(meta, "height")?.toIntOrNull(),
        )
    }

    private fun forwardedFromRow(
        row: kotlinx.serialization.json.JsonObject,
    ): ChatForwardedFrom? {
        val fwd = row["forwarded_from"] as?
            kotlinx.serialization.json.JsonObject ?: return null
        val sender = str(fwd, "sender_id") ?: return null
        val thread = str(fwd, "thread_id") ?: return null
        val message = str(fwd, "message_id") ?: return null
        return ChatForwardedFrom(AccountId(sender), thread, message)
    }

    override suspend fun messages(
        me: AccountId,
        threadId: String,
        accessToken: String,
    ): List<ChatMessage> {
        val rows = get(
            "/rest/v1/chat_messages?select=*&thread_id=eq.${enc(threadId)}" +
                "&order=created_at.asc",
            accessToken,
        )
        return filterDeletedForMe(
            rows.map { messageFromRow(it.jsonObject) }, me,
        )
    }

    /**
     * Client-side send dedupe (Track J, 2026-12-28). Web main
     * 1f31f7c has no `client_mutation_id` column on `chat_messages`
     * and no idempotency key in its send path, so the server will
     * happily store a retried insert twice. Until the column +
     * unique index in docs/BACKEND-CONTRACT-GAPS.md land:
     *  - a mutation id that already succeeded returns the cached
     *    message without re-POSTing;
     *  - a mutation id whose outcome is UNKNOWN (transport threw —
     *    the insert may have committed and only the response was
     *    lost) reconciles against the thread before re-POSTing;
     *  - a definite HTTP refusal (SocialException) clears the way
     *    for a plain retry.
     * The cache is process-local and bounded; it is NOT server
     * exactly-once and copy must not claim otherwise.
     */
    private data class SendAttempt(
        val threadId: String,
        val body: String,
        val kind: String = "text",
        val attachmentUrl: String? = null,
        val startedAtEpochMs: Long,
        val settled: ChatMessage? = null,
        val outcomeUnknown: Boolean = false,
    )

    private val sendAttempts = LinkedHashMap<String, SendAttempt>()

    private fun rememberAttempt(mutationId: String, attempt: SendAttempt) {
        synchronized(sendAttempts) {
            sendAttempts[mutationId] = attempt
            while (sendAttempts.size > MAX_REMEMBERED_SENDS) {
                sendAttempts.remove(sendAttempts.keys.first())
            }
        }
    }

    override suspend fun sendMessage(
        me: AccountId,
        threadId: String,
        body: String,
        clientMutationId: String,
        accessToken: String,
        replyToMessageId: String?,
        kind: String,
        attachmentUrl: String?,
        attachmentMeta: ChatAttachmentMeta?,
        forwardedFrom: ChatForwardedFrom?,
    ): ChatMessage {
        val prior = synchronized(sendAttempts) { sendAttempts[clientMutationId] }
        if (prior != null && prior.threadId == threadId &&
            prior.body == body && prior.kind == kind &&
            prior.attachmentUrl == attachmentUrl
        ) {
            prior.settled?.let { return it }
            if (prior.outcomeUnknown) {
                // The first insert may have landed. Look for our own
                // identical message at/after the attempt start
                // (small skew allowance) before posting a second copy.
                val landed = runCatching {
                    messages(me, threadId, accessToken)
                        .filter {
                            it.authorId == me && it.body == body &&
                                it.kind == kind &&
                                it.attachmentId == attachmentUrl &&
                                it.sentAtEpochMs >=
                                prior.startedAtEpochMs - SEND_RECONCILE_SKEW_MS
                        }
                        .maxByOrNull { it.sentAtEpochMs }
                }.getOrNull()
                if (landed != null) {
                    val reconciled = landed.copy(
                        clientMutationId = clientMutationId,
                    )
                    rememberAttempt(
                        clientMutationId,
                        prior.copy(settled = reconciled, outcomeUnknown = false),
                    )
                    return reconciled
                }
            }
        }
        val attempt = SendAttempt(
            threadId, body, kind, attachmentUrl,
            System.currentTimeMillis(),
        )
        rememberAttempt(clientMutationId, attempt)
        val responseBody = try {
            post(
                "/rest/v1/chat_messages",
                buildJsonObject {
                    put("thread_id", threadId)
                    put("sender_id", me.value)
                    put("body", body)
                    // RLS validates membership; a reply target in
                    // another thread is the server's to reject.
                    replyToMessageId?.let { put("reply_to_message_id", it) }
                    // Chat media columns (web sendMessage): kind
                    // only when non-text, marker/URL + meta as-is.
                    if (kind != "text") put("kind", kind)
                    attachmentUrl?.let { put("attachment_url", it) }
                    attachmentMeta?.let { meta ->
                        put(
                            "attachment_meta",
                            buildJsonObject {
                                meta.name?.let { put("name", it) }
                                meta.sizeBytes?.let {
                                    put("size_bytes", it)
                                }
                                meta.mime?.let { put("mime", it) }
                                meta.durationMs?.let {
                                    put("duration_ms", it)
                                }
                                meta.width?.let { put("width", it) }
                                meta.height?.let { put("height", it) }
                            },
                        )
                    }
                    forwardedFrom?.let { fwd ->
                        put(
                            "forwarded_from",
                            buildJsonObject {
                                put("sender_id", fwd.senderId.value)
                                put("thread_id", fwd.threadId)
                                put("message_id", fwd.messageId)
                            },
                        )
                    }
                }.toString(),
                accessToken,
            )
        } catch (refused: SocialException) {
            // Definite server refusal: nothing was stored, a retry
            // with the same mutation id may POST again.
            synchronized(sendAttempts) { sendAttempts.remove(clientMutationId) }
            throw refused
        } catch (unknown: Throwable) {
            if (unknown is kotlin.coroutines.cancellation.CancellationException) {
                // Cancelled mid-flight is also outcome-unknown.
                rememberAttempt(
                    clientMutationId, attempt.copy(outcomeUnknown = true),
                )
                throw unknown
            }
            rememberAttempt(
                clientMutationId, attempt.copy(outcomeUnknown = true),
            )
            throw unknown
        }
        val row = (Json.parseToJsonElement(responseBody) as? JsonArray)
            ?.firstOrNull()?.jsonObject
        val sent = ChatMessage(
            id = row?.let { str(it, "id") } ?: clientMutationId,
            threadId = threadId,
            authorId = me,
            body = body,
            sentAtEpochMs = row?.let { epochMs(str(it, "created_at")) }
                ?.takeIf { it > 0 } ?: System.currentTimeMillis(),
            clientMutationId = clientMutationId,
            attachmentId = attachmentUrl,
            replyToMessageId = replyToMessageId,
            kind = kind,
            attachmentMeta = attachmentMeta,
            forwardedFrom = forwardedFrom,
        )
        rememberAttempt(clientMutationId, attempt.copy(settled = sent))
        return sent
    }


    // -- Chat media (Track AD). Storage REST against the private
    // chat-attachments bucket; policies enforce member-read /
    // own-folder upload / uploader-delete server-side. The
    // message row stores the marker, never a signed URL.
    private fun storageHeaders(
        accessToken: String,
        extra: Map<String, String> = emptyMap(),
    ): Map<String, String> = supabaseHeaders(config, accessToken, extra)

    private fun storageFail(status: Int, body: String): Nothing =
        throw SocialException(
            when {
                status == 413 -> SocialFailure.ATTACHMENT_TOO_LARGE
                body.contains("bucket not found", ignoreCase = true) ||
                    (status == 404 &&
                        body.contains("bucket", ignoreCase = true)) ->
                    SocialFailure.ATTACHMENT_UNAVAILABLE
                status == 401 || status == 403 ->
                    SocialFailure.BLOCKED
                status == 429 -> SocialFailure.RATE_LIMITED
                else -> SocialFailure.UNKNOWN
            },
        )

    override suspend fun uploadChatAttachment(
        me: AccountId,
        threadId: String,
        source: ChatUploadSource,
        accessToken: String,
    ): UploadedChatAttachment {
        val kind = validateChatFile(source.name, source.mime, source.sizeBytes)
        // Bucket policy path shape: real thread/user UUIDs only.
        if (!isChatUuid(threadId) || !isChatUuid(me.value)) {
            throw SocialException(SocialFailure.ATTACHMENT_INVALID)
        }
        val ext = chatStorageExtension(source.name, source.mime)
        val path = "$threadId/${me.value}/" +
            "${java.util.UUID.randomUUID()}.$ext"
        val response = storageHttp.execute(
            method = "POST",
            url = "$base/storage/v1/object/$CHAT_ATTACHMENT_BUCKET/$path",
            headers = storageHeaders(
                accessToken,
                mapOf(
                    "Content-Type" to
                        chatStoredContentType(kind, source.mime),
                    "x-upsert" to "false",
                    "cache-control" to "3600",
                ),
            ),
            body = source.open(),
            contentLength = source.sizeBytes,
            maxResponseBytes = 64 * 1024,
        )
        if (!response.isSuccess) {
            storageFail(response.status, response.bodyText)
        }
        return UploadedChatAttachment(
            marker = chatAttachmentMarker(path),
            kind = kind,
            meta = ChatAttachmentMeta(
                name = source.name,
                sizeBytes = source.sizeBytes,
                mime = source.mime.substringBefore(';').trim(),
                durationMs = source.durationMs,
                width = source.width,
                height = source.height,
            ),
        )
    }

    /** Signed-URL cache: 1 h TTL, refresh 5 min early (web). */
    private data class CachedSignedUrl(
        val url: String,
        val expiresAtEpochMs: Long,
    )

    private val signedUrlCache = mutableMapOf<String, CachedSignedUrl>()

    override suspend fun resolveChatAttachmentUrl(
        me: AccountId,
        attachmentUrl: String?,
        accessToken: String,
    ): String? {
        if (attachmentUrl == null) return null
        val path = parseChatAttachmentMarker(attachmentUrl)
            ?: return attachmentUrl.takeIf(::isSafeChatHttpsUrl)
        val now = System.currentTimeMillis()
        synchronized(signedUrlCache) {
            signedUrlCache[path]?.takeIf {
                it.expiresAtEpochMs - now > 5 * 60 * 1000L
            }?.let { return it.url }
        }
        val response = try {
            storageHttp.execute(
                method = "POST",
                url = "$base/storage/v1/object/sign/" +
                    "$CHAT_ATTACHMENT_BUCKET/$path",
                headers = storageHeaders(
                    accessToken,
                    mapOf("Content-Type" to "application/json"),
                ),
                body = buildJsonObject {
                    put("expiresIn", CHAT_SIGNED_URL_TTL_SECONDS)
                }.toString().byteInputStream(),
                contentLength = null,
                maxResponseBytes = 64 * 1024,
            )
        } catch (e: Exception) {
            if (e is kotlin.coroutines.cancellation
                    .CancellationException
            ) {
                throw e
            }
            return null
        }
        if (!response.isSuccess) return null
        val row = runCatching {
            Json.parseToJsonElement(response.bodyText).jsonObject
        }.getOrNull() ?: return null
        val signed = str(row, "signedURL") ?: str(row, "signedUrl")
            ?: return null
        val url = when {
            signed.startsWith("https://") -> signed
            signed.startsWith("/storage/v1/") -> base + signed
            signed.startsWith("/") -> "$base/storage/v1$signed"
            else -> return null
        }
        if (!isSafeChatHttpsUrl(url)) return null
        synchronized(signedUrlCache) {
            signedUrlCache[path] = CachedSignedUrl(
                url, now + CHAT_SIGNED_URL_TTL_SECONDS * 1000L,
            )
        }
        return url
    }

    override suspend fun fetchChatAttachmentBytes(
        me: AccountId,
        attachmentUrl: String?,
        maxBytes: Int,
        accessToken: String,
    ): ByteArray? {
        val url = resolveChatAttachmentUrl(me, attachmentUrl, accessToken)
            ?: return null
        // Session headers only to our own project host: an
        // external GIF URL must never receive the bearer token.
        val sameHost = runCatching {
            java.net.URI(url).host == java.net.URI(base).host
        }.getOrDefault(false)
        val response = try {
            storageHttp.execute(
                method = "GET",
                url = url,
                headers = if (sameHost) {
                    storageHeaders(accessToken)
                } else {
                    emptyMap()
                },
                body = null,
                contentLength = null,
                maxResponseBytes = maxBytes,
            )
        } catch (e: Exception) {
            if (e is kotlin.coroutines.cancellation
                    .CancellationException
            ) {
                throw e
            }
            return null
        }
        return response.body.takeIf { response.isSuccess }
    }

    override suspend fun copyChatAttachmentForForward(
        me: AccountId,
        attachmentUrl: String,
        destThreadId: String,
        accessToken: String,
    ): String {
        val path = parseChatAttachmentMarker(attachmentUrl)
            ?: return attachmentUrl
        if (!isChatUuid(destThreadId) || !isChatUuid(me.value)) {
            throw SocialException(SocialFailure.ATTACHMENT_INVALID)
        }
        val fileName = path.substringAfterLast('/')
        val ext = fileName.substringAfterLast('.', "bin")
        val destPath = "$destThreadId/${me.value}/" +
            "${java.util.UUID.randomUUID()}.$ext"
        val response = storageHttp.execute(
            method = "POST",
            url = "$base/storage/v1/object/copy",
            headers = storageHeaders(
                accessToken,
                mapOf("Content-Type" to "application/json"),
            ),
            body = buildJsonObject {
                put("bucketId", CHAT_ATTACHMENT_BUCKET)
                put("sourceKey", path)
                put("destinationKey", destPath)
                put("destinationBucket", CHAT_ATTACHMENT_BUCKET)
            }.toString().byteInputStream(),
            contentLength = null,
            maxResponseBytes = 64 * 1024,
        )
        if (!response.isSuccess) {
            storageFail(response.status, response.bodyText)
        }
        return chatAttachmentMarker(destPath)
    }

    override suspend fun deleteChatAttachmentFile(
        me: AccountId,
        attachmentUrl: String?,
        accessToken: String,
    ): Boolean {
        if (attachmentUrl == null) return true
        val privatePath = parseChatAttachmentMarker(attachmentUrl)
        val legacyPath = if (privatePath == null) {
            legacyChatAttachmentPath(attachmentUrl)
        } else {
            null
        }
        if (privatePath == null && legacyPath == null) return true
        val bucket = if (privatePath != null) {
            CHAT_ATTACHMENT_BUCKET
        } else {
            "knowly-images"
        }
        val path = privatePath ?: legacyPath!!
        return try {
            val response = storageHttp.execute(
                method = "DELETE",
                url = "$base/storage/v1/object/$bucket",
                headers = storageHeaders(
                    accessToken,
                    mapOf("Content-Type" to "application/json"),
                ),
                body = buildJsonObject {
                    put(
                        "prefixes",
                        JsonArray(listOf(JsonPrimitive(path))),
                    )
                }.toString().byteInputStream(),
                contentLength = null,
                maxResponseBytes = 256 * 1024,
            )
            if (!response.isSuccess) return false
            if (privatePath != null) {
                synchronized(signedUrlCache) {
                    signedUrlCache.remove(privatePath)
                }
            }
            val removed = runCatching {
                Json.parseToJsonElement(response.bodyText) as? JsonArray
            }.getOrNull()
            if (!removed.isNullOrEmpty()) return true
            // Empty result is ambiguous (already gone vs RLS
            // silently refusing): verify absence by listing the
            // parent folder before claiming erasure (web SEC-15).
            val folder = path.substringBeforeLast('/', "")
            val fileName = path.substringAfterLast('/')
            val listed = storageHttp.execute(
                method = "POST",
                url = "$base/storage/v1/object/list/$bucket",
                headers = storageHeaders(
                    accessToken,
                    mapOf("Content-Type" to "application/json"),
                ),
                body = buildJsonObject {
                    put("prefix", folder)
                    put("search", fileName)
                    put("limit", 100)
                }.toString().byteInputStream(),
                contentLength = null,
                maxResponseBytes = 256 * 1024,
            )
            if (!listed.isSuccess) return false
            val entries = runCatching {
                Json.parseToJsonElement(listed.bodyText) as? JsonArray
            }.getOrNull() ?: return false
            entries.none {
                str(it.jsonObject, "name") == fileName
            }
        } catch (e: Exception) {
            if (e is kotlin.coroutines.cancellation
                    .CancellationException
            ) {
                throw e
            }
            false
        }
    }

// -- Chat depth (Track AC). RPCs are SECURITY DEFINER and
    // validate membership/ownership server-side (web parity);
    // reactions/unsend touch only own rows (user_id/sender_id=me
    // filter plus RLS). Missing-migration RPCs surface as errors,
    // never faked success.
    private suspend fun rpc(
        name: String, body: String, accessToken: String,
    ): String = post("/rest/v1/rpc/$name", body, accessToken, prefer = "return=representation")

    private fun firstRow(body: String) =
        (Json.parseToJsonElement(body) as? JsonArray)?.firstOrNull()?.jsonObject
            ?: (Json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject)

    override suspend fun reactions(
        me: AccountId, messageIds: List<String>, accessToken: String,
    ): List<ChatReaction> {
        if (messageIds.isEmpty()) return emptyList()
        val rows = runCatching {
            get(
                "/rest/v1/chat_message_reactions?select=*" +
                    "&message_id=in.(${messageIds.joinToString(",") { enc(it) }})" +
                    "&order=created_at.asc",
                accessToken,
            )
        }.getOrElse { if (it is SocialException) return emptyList() else throw it }
        return rows.mapNotNull { element ->
            val row = element.jsonObject
            val mid = str(row, "message_id") ?: return@mapNotNull null
            val uid = str(row, "user_id") ?: return@mapNotNull null
            val emoji = str(row, "emoji") ?: return@mapNotNull null
            ChatReaction(mid, AccountId(uid), emoji, epochMs(str(row, "created_at")))
        }
    }

    override suspend fun toggleReaction(
        me: AccountId, messageId: String, emoji: String, accessToken: String,
    ): List<ChatReaction> {
        val trimmed = emoji.trim()
        require(trimmed.isNotEmpty() && trimmed.length <= 12) { "pick an emoji" }
        val mine = reactions(me, listOf(messageId), accessToken)
            .any { it.userId == me && it.emoji == trimmed }
        if (mine) {
            mutate(
                "DELETE",
                "/rest/v1/chat_message_reactions?message_id=eq.${enc(messageId)}" +
                    "&user_id=eq.${enc(me.value)}&emoji=eq.${enc(trimmed)}",
                null, accessToken,
            )
        } else {
            post(
                "/rest/v1/chat_message_reactions",
                buildJsonObject {
                    put("message_id", messageId)
                    put("user_id", me.value)
                    put("emoji", trimmed)
                }.toString(),
                accessToken, prefer = "return=minimal",
            )
        }
        return reactions(me, listOf(messageId), accessToken)
    }

    override suspend fun editMessage(
        me: AccountId, messageId: String, body: String, accessToken: String,
    ): ChatMessage {
        val response = rpc(
            "edit_message",
            buildJsonObject {
                put("p_message_id", messageId)
                put("p_body", validateChatBody(body))
            }.toString(), accessToken,
        )
        return firstRow(response)?.let(::messageFromRow)
            ?: throw SocialException(SocialFailure.UNKNOWN)
    }

    override suspend fun deleteMessageForMe(
        me: AccountId, messageId: String, accessToken: String,
    ) {
        rpc(
            "delete_message_for_me",
            buildJsonObject { put("p_message_id", messageId) }.toString(),
            accessToken,
        )
    }

    override suspend fun unsendMessage(
        me: AccountId, messageId: String, accessToken: String,
    ) {
        // Own row only; RLS is the enforcement, sender filter is
        // belt-and-braces so a bug cannot target another sender.
        mutate(
            "DELETE",
            "/rest/v1/chat_messages?id=eq.${enc(messageId)}" +
                "&sender_id=eq.${enc(me.value)}",
            null, accessToken,
        )
    }

    override suspend fun setMessagePin(
        me: AccountId, messageId: String, pinned: Boolean, accessToken: String,
    ): ChatMessage {
        val response = rpc(
            "set_message_pin",
            buildJsonObject {
                put("p_message_id", messageId)
                put("p_pinned", pinned)
            }.toString(), accessToken,
        )
        return firstRow(response)?.let(::messageFromRow)
            ?: throw SocialException(SocialFailure.UNKNOWN)
    }

    override suspend fun searchMessages(
        me: AccountId, query: String, accessToken: String,
    ): List<ChatMessage> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        // Scope to my threads first (web SEC pattern), then ilike
        // with escaped wildcards so %/_ in the query stay literal.
        val memberRows = get(
            "/rest/v1/chat_thread_members?select=thread_id" +
                "&user_id=eq.${enc(me.value)}",
            accessToken,
        )
        val threadIds = memberRows
            .mapNotNull { str(it.jsonObject, "thread_id") }
            .filter { it.isNotEmpty() }.distinct()
        if (threadIds.isEmpty()) return emptyList()
        val pattern = enc("%${escapeIlikePattern(q)}%")
        val rows = get(
            "/rest/v1/chat_messages?select=*" +
                "&thread_id=in.(${threadIds.joinToString(",") { enc(it) }})" +
                "&body=ilike.$pattern&order=created_at.desc" +
                "&limit=$CHAT_SEARCH_LIMIT",
            accessToken,
        )
        return filterDeletedForMe(rows.map { messageFromRow(it.jsonObject) }, me)
    }

    private suspend fun threadById(
        me: AccountId, threadId: String, accessToken: String,
    ): ChatThread = threads(me, accessToken).firstOrNull { it.id == threadId }
        ?: throw SocialException(SocialFailure.NOT_MEMBER)

    private fun rpcThreadId(response: String): String =
        (Json.parseToJsonElement(response) as? JsonPrimitive)?.content
            ?: firstRow(response)?.let { str(it, "id") }
            ?: throw SocialException(SocialFailure.UNKNOWN)

    override suspend fun createDm(
        me: AccountId, friendId: AccountId, accessToken: String,
    ): ChatThread {
        if (me == friendId) throw SocialException(SocialFailure.SELF_ACTION)
        val response = rpc(
            "create_dm_thread",
            buildJsonObject { put("p_friend_id", friendId.value) }.toString(),
            accessToken,
        )
        return threadById(me, rpcThreadId(response), accessToken)
    }

    override suspend fun createGroup(
        me: AccountId, title: String, memberIds: List<AccountId>,
        accessToken: String,
    ): ChatThread {
        val ids = validateGroupMemberIds(memberIds, me)
        val response = rpc(
            "create_group_thread",
            buildJsonObject {
                put("p_title", validateGroupTitle(title))
                put("p_member_ids", JsonArray(ids.map { JsonPrimitive(it.value) }))
            }.toString(), accessToken,
        )
        return threadById(me, rpcThreadId(response), accessToken)
    }

    override suspend fun addGroupMember(
        me: AccountId, threadId: String, userId: AccountId, accessToken: String,
    ) {
        rpc(
            "add_group_member",
            buildJsonObject {
                put("p_thread_id", threadId)
                put("p_user_id", userId.value)
            }.toString(), accessToken,
        )
    }

    override suspend fun setThreadMuted(
        me: AccountId, threadId: String, muted: Boolean, accessToken: String,
    ) {
        rpc(
            "set_thread_muted",
            buildJsonObject {
                put("p_thread_id", threadId)
                put("p_muted", muted)
            }.toString(), accessToken,
        )
    }

    override suspend fun rooms(me: AccountId, accessToken: String): List<StudyRoom> {
        val memberRows = get(
            "/rest/v1/study_room_members?select=room_id,user_id",
            accessToken,
        )
        val members = memberRows.groupBy(
            { str(it.jsonObject, "room_id").orEmpty() },
            { str(it.jsonObject, "user_id").orEmpty() },
        )
        val study = get("/rest/v1/study_rooms?select=*", accessToken)
            .map { element ->
                val row = element.jsonObject
                val id = str(row, "id")
                    ?: throw SocialException(SocialFailure.UNKNOWN)
                // Full web row (code/focus/status), Track AB.
                studyRoomsImpl.roomFromRow(
                    row,
                    memberIds = members[id].orEmpty()
                        .filter { it.isNotEmpty() }.map(::AccountId),
                )
            }
        val live = get("/rest/v1/live_rooms?select=*", accessToken)
            .map { element ->
                val row = element.jsonObject
                StudyRoom(
                    id = str(row, "id")
                        ?: throw SocialException(SocialFailure.UNKNOWN),
                    title = str(row, "code")?.let { "Live room $it" }.orEmpty(),
                    kind = RoomKind.LIVE_QUIZ,
                    hostId = AccountId(str(row, "host_id") ?: me.value),
                    memberIds = emptyList(),
                    locked = str(row, "status") == "locked",
                )
            }
        return study + live
    }

    override suspend fun joinRoomByCode(
        me: AccountId,
        code: String,
        accessToken: String,
    ): StudyRoom {
        // Track AB: delegate to the study-room transport (code
        // normalization, "Player" display-name fallback, web
        // not-found/full error mapping). NOTE: Android still has
        // no join_live_room_by_code call — its identity-check
        // ordering is a server-side flag, see
        // docs/BACKEND-CONTRACT-GAPS.md §4 before wiring it.
        val profile = runCatching { myProfile(me, accessToken) }.getOrNull()
        return studyRoomsImpl.joinStudyRoomByCode(
            me, code, profile?.displayName.orEmpty(), accessToken,
        )
    }

    override suspend fun duels(me: AccountId, accessToken: String): List<Duel> =
        duelsImpl.list(me, accessToken)

    // -- Duels (Track X): delegate to SupabaseDuelTransport. --
    override suspend fun createDuel(
        me: AccountId,
        challengedId: AccountId,
        deckSnapshotId: String,
        deckTitle: String,
        questionCount: Int,
        seed: String,
        accessToken: String,
    ): Duel = duelsImpl.createDuel(
        me, challengedId, deckSnapshotId, deckTitle,
        questionCount, seed, accessToken,
    )

    override suspend fun duel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel = duelsImpl.duel(me, duelId, accessToken)

    override suspend fun submitDuelResult(
        me: AccountId,
        duelId: String,
        result: DuelResult,
        accessToken: String,
    ): Duel = duelsImpl.submitDuelResult(me, duelId, result, accessToken)

    override suspend fun declineDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel = duelsImpl.declineDuel(me, duelId, accessToken)

    override suspend fun cancelDuel(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel = duelsImpl.cancelDuel(me, duelId, accessToken)

    override suspend fun markDuelExpired(
        me: AccountId,
        duelId: String,
        accessToken: String,
    ): Duel = duelsImpl.markDuelExpired(me, duelId, accessToken)

    override suspend fun headToHead(
        me: AccountId,
        friendId: AccountId,
        accessToken: String,
    ): HeadToHeadStats = duelsImpl.headToHead(me, friendId, accessToken)

    override suspend fun duelQuestions(
        me: AccountId,
        duel: Duel,
        localDecks: List<io.github.frxdwashere.knowly.core.model.Deck>,
        accessToken: String,
    ): List<io.github.frxdwashere.knowly.core.model.Question> =
        duelsImpl.duelQuestions(me, duel, localDecks, accessToken)

    override suspend fun league(me: AccountId, accessToken: String): List<LeagueEntry> {
        // Web leagues.ts: friends-only standings for the current
        // Monday week. The previous query took the top 100 rows
        // across all users and all weeks, which mixed strangers and
        // stale weeks into the board.
        val weekStart = leagueWeekStartKey()
        val friendIds = friends(me, accessToken)
            .filter { it.state == FriendshipState.ACCEPTED }
            .map { it.profile.accountId }
        val userIds = (listOf(me) + friendIds).distinct()
        val rows = get(
            "/rest/v1/league_entries?select=user_id,xp,week_start" +
                "&week_start=eq.${enc(weekStart)}" +
                "&user_id=in.(${userIds.joinToString(",") { enc(it.value) }})",
            accessToken,
        )
        val parsed = rows.map { element ->
            val row = element.jsonObject
            val userId = AccountId(
                str(row, "user_id")
                    ?: throw SocialException(SocialFailure.UNKNOWN),
            )
            userId to (str(row, "xp")?.toIntOrNull() ?: 0)
        }
        val profiles = profilesById(parsed.map { it.first }, accessToken)
        return rankLeagueEntries(
            parsed.map { (userId, xp) ->
                LeagueEntry(
                    profile = profiles[userId] ?: placeholderProfile(userId),
                    xp = xp,
                    rank = 0,
                    isMe = userId == me,
                    weekStart = weekStart,
                )
            },
        )
    }

    override suspend fun myLeagueEntry(
        me: AccountId,
        weekStart: String,
        accessToken: String,
    ): LeagueEntry? {
        // Web getMyWeeklyEntry: own row for the week, maybeSingle.
        val rows = get(
            "/rest/v1/league_entries?select=user_id,xp,week_start" +
                "&user_id=eq.${enc(me.value)}" +
                "&week_start=eq.${enc(weekStart)}",
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject ?: return null
        return LeagueEntry(
            profile = placeholderProfile(me),
            xp = str(row, "xp")?.toIntOrNull() ?: 0,
            rank = 0,
            isMe = true,
            weekStart = str(row, "week_start") ?: weekStart,
        )
    }

    override suspend fun upsertLeagueEntry(
        me: AccountId,
        weekStart: String,
        xp: Int,
        accessToken: String,
    ): LeagueEntry {
        // Web syncWeeklyXp write: upsert on (user_id, week_start).
        val body = post(
            "/rest/v1/league_entries?on_conflict=user_id,week_start",
            buildJsonObject {
                put("user_id", me.value)
                put("week_start", weekStart)
                put("xp", xp.coerceAtLeast(0))
            }.toString(),
            accessToken,
            prefer = "resolution=merge-duplicates,return=representation",
        )
        val row = (Json.parseToJsonElement(body) as? JsonArray)
            ?.firstOrNull()?.jsonObject
        return LeagueEntry(
            profile = placeholderProfile(me),
            xp = row?.let { str(it, "xp")?.toIntOrNull() }
                ?: xp.coerceAtLeast(0),
            rank = 0,
            isMe = true,
            weekStart = row?.let { str(it, "week_start") } ?: weekStart,
        )
    }

    override suspend fun logActivityEvent(
        me: AccountId,
        event: NewActivityEvent,
        accessToken: String,
    ) {
        // Web logActivityEvent: insert {user_id, ...event}; null
        // fields are omitted, never sent as explicit nulls.
        post(
            "/rest/v1/activity_events",
            buildJsonObject {
                put("user_id", me.value)
                put("action_type", event.actionType)
                event.deckTitle?.let { put("deck_title", it) }
                event.duelId?.let { put("duel_id", it) }
                event.score?.let { put("score", it) }
                event.percentage?.let { put("percentage", it) }
                event.xpEarned?.let { put("xp_earned", it) }
            }.toString(),
            accessToken,
            prefer = "return=minimal",
        )
    }

    override suspend fun activity(me: AccountId, accessToken: String): List<ActivityItem> =
        activityPage(me, accessToken)

    override suspend fun activityPage(
        me: AccountId,
        accessToken: String,
        limit: Int,
        beforeEpochMs: Long?,
    ): List<ActivityItem> {
        // Web getFriendsFeed scopes explicitly to me +
        // accepted friends; the old query relied on RLS
        // alone, which is exactly the unverified layer.
        val friendRows = get(
            "/rest/v1/friendships" +
                "?select=requester_id,addressee_id" +
                "&status=eq.accepted" +
                "&or=(requester_id.eq.${enc(me.value)}," +
                "addressee_id.eq.${enc(me.value)})",
            accessToken,
        )
        val userIds = buildList {
            add(me.value)
            for (element in friendRows) {
                val row = element.jsonObject
                val other = if (
                    str(row, "requester_id") == me.value
                ) {
                    str(row, "addressee_id")
                } else {
                    str(row, "requester_id")
                }
                other?.let { add(it) }
            }
        }.distinct()
        val before = beforeEpochMs?.let {
            "&created_at=lt." + enc(
                java.time.Instant.ofEpochMilli(it).toString(),
            )
        }.orEmpty()
        val rows = get(
            "/rest/v1/activity_events?select=*" +
                "&user_id=in.(${userIds.joinToString(",") { enc(it) }})" +
                "&order=created_at.desc" +
                "&limit=${limit.coerceIn(1, ACTIVITY_PAGE_SIZE)}" +
                before,
            accessToken,
        )
        val parsed = rows.map { element ->
            val row = element.jsonObject
            val actorId = AccountId(
                str(row, "user_id")
                    ?: throw SocialException(SocialFailure.UNKNOWN),
            )
            row to actorId
        }
        val profiles = profilesById(parsed.map { it.second }, accessToken)
        return parsed.map { (row, actorId) ->
            val action = str(row, "action_type").orEmpty()
            val deckTitle = str(row, "deck_title")
                ?.takeIf { it.isNotBlank() }
            val xp = str(row, "xp_earned")?.toIntOrNull()
            ActivityItem(
                id = str(row, "id")
                    ?: throw SocialException(SocialFailure.UNKNOWN),
                actor = (profiles[actorId]
                    ?: placeholderProfile(actorId))
                    .copy(inviteCode = null),
                kind = activityKindFor(action),
                summary = listOfNotNull(
                    action.replace('_', ' ').takeIf { it.isNotBlank() },
                    deckTitle,
                    xp?.takeIf { it > 0 }?.let { "+$it XP" },
                ).joinToString(" · "),
                atEpochMs = epochMs(str(row, "created_at")),
                actionType = action,
                deckTitle = deckTitle,
                score = str(row, "score")?.toIntOrNull(),
                percentage = str(row, "percentage")?.toIntOrNull(),
                xpEarned = xp,
                duelId = str(row, "duel_id")
                    ?.takeIf { it.isNotBlank() },
                isMe = actorId == me,
            )
        }
    }

    override suspend fun deleteActivityEvent(
        me: AccountId, eventId: String, accessToken: String,
    ) {
        // Own rows only, scoped in the query itself.
        mutate(
            method = "DELETE",
            path = "/rest/v1/activity_events" +
                "?id=eq.${enc(eventId)}" +
                "&user_id=eq.${enc(me.value)}",
            body = null,
            accessToken = accessToken,
        )
    }

    override suspend fun report(
        me: AccountId,
        targetKind: ReportTargetKind,
        targetId: String,
        reason: ReportReason,
        details: String?,
        accessToken: String,
    ): Report {
        val body = post(
            "/rest/v1/chat_reports",
            buildJsonObject {
                put("reporter_id", me.value)
                when (targetKind) {
                    ReportTargetKind.USER, ReportTargetKind.PROFILE ->
                        put("reported_user_id", targetId)
                    ReportTargetKind.MESSAGE -> put("message_id", targetId)
                    ReportTargetKind.GROUP, ReportTargetKind.ROOM ->
                        put("thread_id", targetId)
                    else -> put("reported_user_id", targetId)
                }
                put(
                    "reason",
                    listOfNotNull(
                        reason.name.lowercase(),
                        targetKind.name.lowercase().takeIf {
                            targetKind == ReportTargetKind.DECK ||
                                targetKind ==
                                ReportTargetKind.BULLETIN_POST
                        },
                        details,
                    ).joinToString(": "),
                )
            }.toString(),
            accessToken,
        )
        val row = (Json.parseToJsonElement(body) as? JsonArray)
            ?.firstOrNull()?.jsonObject
        return Report(
            id = row?.let { str(it, "id") } ?: "submitted",
            targetKind = targetKind,
            targetId = targetId,
            reason = reason,
        )
    }

    override suspend fun myReports(me: AccountId, accessToken: String): List<Report> {
        val rows = get(
            "/rest/v1/chat_reports?select=*&reporter_id=eq.${enc(me.value)}",
            accessToken,
        )
        return rows.map { element ->
            val row = element.jsonObject
            Report(
                id = str(row, "id").orEmpty(),
                targetKind = when {
                    str(row, "message_id") != null -> ReportTargetKind.MESSAGE
                    str(row, "thread_id") != null -> ReportTargetKind.GROUP
                    else -> ReportTargetKind.USER
                },
                targetId = str(row, "reported_user_id")
                    ?: str(row, "message_id")
                    ?: str(row, "thread_id").orEmpty(),
                reason = ReportReason.entries.firstOrNull {
                    str(row, "reason")?.startsWith(it.name.lowercase()) == true
                } ?: ReportReason.OTHER,
                status = ReportStatus.RECEIVED,
            )
        }
    }

    override suspend fun updatePrivacy(
        me: AccountId,
        settings: PrivacySettings,
        accessToken: String,
    ) {
        // Live `profiles` has no privacy columns (probed 2026-12-27;
        // web main 1f31f7c re-checked 2026-12-28 — no privacy
        // columns under other names, web toggles are localStorage
        // per-device with opposite defaults). There is nowhere
        // server-side to persist these toggles yet, so surface that
        // honestly instead of pretending they saved. The SQL that
        // would add the columns (Fred-run, leak-fix pack style) is
        // in docs/BACKEND-CONTRACT-GAPS.md §2; wire this method to
        // a profiles PATCH only after that migration is verified.
        throw SocialException(SocialFailure.UNKNOWN)
    }

    override suspend fun myProfile(
        me: AccountId,
        accessToken: String,
    ): SocialProfile? {
        val rows = get(
            "/rest/v1/profiles?select=*&id=eq.${enc(me.value)}",
            accessToken,
        )
        return rows.firstOrNull()?.let { profileFromRow(it.jsonObject) }
    }

    override suspend fun profileById(
        me: AccountId,
        target: AccountId,
        accessToken: String,
    ): SocialProfile? {
        // Direct row read; RLS decides visibility (self/friends/
        // pending/group). Empty = private, blocked, or no such
        // profile — indistinguishable, reported as such. No
        // lookup-RPC browsing: strangers are not enumerable.
        if (me != target && target in blockedIds(me, accessToken)) {
            return null
        }
        val rows = get(
            "/rest/v1/profiles?select=*&id=eq.${enc(target.value)}",
            accessToken,
        )
        return rows.firstOrNull()?.let { profileFromRow(it.jsonObject) }
    }

    override suspend fun publishedDecks(
        me: AccountId,
        owner: AccountId,
        accessToken: String,
    ): List<PublishedDeck> {
        if (me != owner && owner in blockedIds(me, accessToken)) {
            return emptyList()
        }
        // Web list parity: metadata columns only, newest first,
        // one page of 20. Payloads ship only on remix/preview.
        val rows = get(
            "/rest/v1/published_decks?select=id,owner_id,title," +
                "subject,description,tags,question_count," +
                "remixed_from,remix_count,created_at,updated_at" +
                "&owner_id=eq.${enc(owner.value)}" +
                "&order=created_at.desc&limit=20",
            accessToken,
        )
        return rows.map {
            publishedDeckFromRow(it.jsonObject, withPayload = false)
        }
    }

    override suspend fun publishedDeck(
        me: AccountId,
        publishedId: String,
        accessToken: String,
    ): PublishedDeck? {
        val rows = get(
            "/rest/v1/published_decks?select=*" +
                "&id=eq.${enc(publishedId)}",
            accessToken,
        )
        val deck = rows.firstOrNull()?.let {
            publishedDeckFromRow(it.jsonObject, withPayload = true)
        } ?: return null
        if (me != deck.ownerId &&
            deck.ownerId in blockedIds(me, accessToken)
        ) {
            return null
        }
        return deck
    }

    override suspend fun incrementRemixCount(
        publishedId: String,
        accessToken: String,
    ) {
        post(
            "/rest/v1/rpc/increment_remix_count",
            buildJsonObject {
                put("p_published_id", publishedId)
            }.toString(),
            accessToken,
            prefer = "return=minimal",
        )
    }

    override suspend fun createShareLink(
        me: AccountId,
        resourceType: String,
        resourceId: String,
        title: String?,
        accessToken: String,
        payloadJson: String?,
        visibility: String,
        expiresAtEpochMs: Long?,
        allowedEmails: List<String>,
    ): ShareLink {
        // Web saveShareLink wire shape. The previous body omitted
        // payload/share_token/visibility — all NOT NULL or
        // pattern-checked — so every live insert was rejected.
        val payload = requireSharePayload(payloadJson)
        val cleanTitle = requireShareTitle(title)
        requireShareVisibility(visibility)
        val cleanEmails = requireShareEmails(visibility, allowedEmails)
        val body = post(
            "/rest/v1/share_links" +
                "?on_conflict=owner_id,resource_type,resource_id",
            buildJsonObject {
                put("owner_id", me.value)
                put("resource_type", resourceType)
                put("resource_id", resourceId)
                put("title", cleanTitle)
                put("payload", payload)
                put("visibility", visibility)
                put(
                    "allowed_emails",
                    kotlinx.serialization.json.JsonArray(
                        cleanEmails.map {
                            kotlinx.serialization.json.JsonPrimitive(it)
                        },
                    ),
                )
                put(
                    "custom_slug",
                    kotlinx.serialization.json.JsonNull,
                )
                if (expiresAtEpochMs != null) {
                    put(
                        "expires_at",
                        java.time.Instant.ofEpochMilli(expiresAtEpochMs)
                            .toString(),
                    )
                }
                put("share_token", ShareTokens.generate())
                put("updated_at", java.time.Instant.now().toString())
            }.toString(),
            accessToken,
            prefer = "resolution=merge-duplicates,return=representation",
        )
        val row = (Json.parseToJsonElement(body) as? JsonArray)
            ?.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.UNKNOWN)
        return shareLinkFromRow(row)
    }

    override suspend fun shareLink(
        token: String,
        accessToken: String,
    ): ShareLink? {
        val rows = get(
            "/rest/v1/share_links?select=*&share_token=eq.${enc(token.trim())}",
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject ?: return null
        val link = shareLinkFromRow(row)
        val expires = link.expiresAtEpochMs
        if (expires != null && expires > 0 &&
            expires < System.currentTimeMillis()
        ) {
            return null
        }
        return link
    }

    override suspend fun sharedResource(
        identifier: String,
        accessToken: String,
    ): SharedResource? {
        // Canonical web read path (share-links.ts readSharedResource):
        // the RPC enforces visibility/allowed-emails/expiry and
        // resolves both share_token and custom_slug. Querying
        // share_links by id=eq.<token> never matched — id is the row
        // uuid, the token lives in share_token.
        val body = post(
            "/rest/v1/rpc/read_shared_resource",
            buildJsonObject { put("p_token", identifier) }.toString(),
            accessToken,
            prefer = "return=representation",
        )
        if (body.isBlank() || body.trim() == "null") return null
        return SharedResource.fromRpcJson(identifier, body)
    }

    private fun shareLinkFromRow(
        row: kotlinx.serialization.json.JsonObject,
    ): ShareLink = ShareLink(
        token = str(row, "share_token")
            ?: throw SocialException(SocialFailure.UNKNOWN),
        ownerId = AccountId(
            str(row, "owner_id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
        ),
        resourceType = str(row, "resource_type").orEmpty(),
        resourceId = str(row, "resource_id").orEmpty(),
        title = str(row, "title"),
        visibility = str(row, "visibility"),
        allowedEmails = (row["allowed_emails"] as? JsonArray)
            ?.mapNotNull {
                (it as? kotlinx.serialization.json.JsonPrimitive)?.content
            }
            ?: emptyList(),
        expiresAtEpochMs = epochMs(str(row, "expires_at")).takeIf { it > 0 },
        payloadJson = row["payload"]?.toString(),
    )

    companion object {
        /** Bounded send-dedupe memory; oldest mutation ids evict first. */
        const val MAX_REMEMBERED_SENDS: Int = 128

        /** Clock-skew allowance when reconciling an unknown-outcome send. */
        const val SEND_RECONCILE_SKEW_MS: Long = 5_000L

        fun createOrNull(
            config: CloudConfig?,
            gates: FeatureGates,
            http: HttpExecutor = UrlConnectionHttpExecutor(),
        ): SupabaseSocialTransport? {
            if (config == null) return null
            return runCatching {
                SupabaseSocialTransport(config, gates, http)
            }.getOrNull()
        }
    }
}

/**
 * Share-link write guards mirroring the schema + web
 * `saveShareLink`: payload is a NOT NULL JSON object capped at
 * 10 MB (SEC-32), title is 1–200 chars, visibility is checked.
 * Refusing locally keeps a doomed insert off the wire and the
 * error honest instead of a bare constraint violation.
 */
internal fun requireSharePayload(
    payloadJson: String?,
): kotlinx.serialization.json.JsonObject {
    require(!payloadJson.isNullOrBlank()) {
        "share payload required"
    }
    require(payloadJson.length <= SHARE_SNAPSHOT_MAX_CHARS) {
        "share payload too large (10 MB max)"
    }
    val parsed = runCatching {
        Json.parseToJsonElement(payloadJson)
    }.getOrNull()
    require(parsed is kotlinx.serialization.json.JsonObject) {
        "share payload must be a JSON object"
    }
    return parsed
}

internal fun requireShareTitle(title: String?): String {
    val clean = title?.trim()?.take(200).orEmpty()
    require(clean.isNotEmpty()) { "share title required" }
    return clean
}

internal fun requireShareVisibility(visibility: String) {
    require(visibility == "anyone" || visibility == "restricted") {
        "unsupported share visibility"
    }
}

/**
 * Invite-email guards mirroring web `saveShareLink` +
 * `normalizeInviteEmails`: restricted links need 1–50 valid
 * addresses (lowercased, deduped); anyone links carry none —
 * stale invites must not silently re-restrict a public link.
 */
internal fun normalizeShareEmails(emails: List<String>): List<String> =
    emails.map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .distinct()

private val SHARE_EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

internal fun requireShareEmails(
    visibility: String,
    allowedEmails: List<String>,
): List<String> {
    if (visibility != "restricted") return emptyList()
    val clean = normalizeShareEmails(allowedEmails)
    require(clean.isNotEmpty()) {
        "restricted share link needs at least one invited email"
    }
    require(clean.size <= 50) {
        "a share link can be restricted to at most 50 people"
    }
    require(clean.all { SHARE_EMAIL.matches(it) }) {
        "one or more invited email addresses are invalid"
    }
    return clean
}
