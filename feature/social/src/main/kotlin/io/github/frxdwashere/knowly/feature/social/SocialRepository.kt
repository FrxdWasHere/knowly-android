package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.DenyReason
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.GateClosedException
import io.github.frxdwashere.knowly.core.identity.NetworkPolicy
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import io.github.frxdwashere.knowly.core.model.Deck
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * Social repository, LIVE per owner ruling 2026-12-27 ("Remove
 * gates"): production wiring passes [FeatureGates.live], so signed-in
 * account users reach the real backend. Entry points still check
 * profile/session/config before touching the transport, so
 * demo/local/signed-out records zero requests. Client checks are UX
 * only — server RLS enforces the same rules against direct-API
 * callers (anon writes probed RLS-denied 2026-12-27).
 */
class SocialRepository(
    private val transport: SocialTransport,
    private val gates: FeatureGates,
    private val config: CloudConfig?,
    private val profileProvider: () -> ProfileKind,
    private val sessionProvider: () -> Session?,
    /** True only with [FakeSocialTransport]; see IdentityRepository. */
    private val allowFakeTransportWithoutEvidence: Boolean = false,
) {

    /** UI state: is a feature even offerable right now? */
    fun decision(feature: CloudFeature) = NetworkPolicy.decide(
        profile = profileProvider(),
        signedIn = sessionProvider() != null,
        feature = feature,
        gates = gates,
        config = config,
    )

    private fun requireAccess(feature: CloudFeature): Session {
        val session = sessionProvider()
        if (allowFakeTransportWithoutEvidence) {
            when (profileProvider()) {
                ProfileKind.DEMO -> throw GateClosedException(
                    feature, listOf(DenyReason.DEMO_PROFILE),
                )
                ProfileKind.LOCAL -> throw GateClosedException(
                    feature, listOf(DenyReason.LOCAL_ONLY_PROFILE),
                )
                ProfileKind.ACCOUNT -> Unit
            }
            return session ?: throw GateClosedException(
                feature, listOf(DenyReason.SIGNED_OUT),
            )
        }
        val decision = decision(feature)
        if (!decision.allowed || session == null) {
            throw GateClosedException(feature, decision.reasons)
        }
        return session
    }

    suspend fun friends(): List<Friend> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.friends(session.accountId, session.accessToken)
    }

    suspend fun sendFriendRequest(target: AccountId) {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (target == session.accountId) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        transport.sendFriendRequest(session.accountId, target, session.accessToken)
    }

    suspend fun respondFriendRequest(requester: AccountId, accept: Boolean) {
        val session = requireAccess(CloudFeature.SOCIAL)
        transport.respondFriendRequest(
            session.accountId, requester, accept, session.accessToken,
        )
    }

    /** Block is total: DM/group/room/duel/profile/activity/notifications. */
    suspend fun block(target: AccountId) {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (target == session.accountId) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        transport.block(session.accountId, target, session.accessToken)
    }

    suspend fun unblock(target: AccountId) {
        val session = requireAccess(CloudFeature.SOCIAL)
        transport.unblock(session.accountId, target, session.accessToken)
    }

    suspend fun blockedIds(): Set<AccountId> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.blockedIds(session.accountId, session.accessToken)
    }

    /**
     * Notification/badge counts from REST truth: incoming friend
     * requests plus per-thread unread messages newer than the
     * device last-seen watermark [unreadSinceEpochMs]. Same gate as
     * every social call — demo/local/signed-out throw before any
     * transport request, so their badge stays structurally zero.
     * Realtime (`chat-notifications` / `friendships:incoming`) only
     * signals when to re-run this; it never increments a count
     * locally, so a missed or duplicated event cannot drift the
     * badge from the server.
     */
    suspend fun notificationCounts(
        unreadSinceEpochMs: Long,
    ): SocialNotificationCounts {
        val session = requireAccess(CloudFeature.SOCIAL)
        val friends = transport.friends(
            session.accountId, session.accessToken,
        )
        val unread = transport.unreadMessageCounts(
            session.accountId, session.accessToken, unreadSinceEpochMs,
        )
        return SocialNotificationCounts.from(friends, unread)
    }

    suspend fun threads(): List<ChatThread> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.threads(session.accountId, session.accessToken)
    }

    suspend fun messages(threadId: String): List<ChatMessage> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.messages(session.accountId, threadId, session.accessToken)
    }

    /**
     * In-flight sends keyed by (account, thread, body) — or by the
     * caller-supplied mutation id when one is given. There is NO
     * server dedupe column (web main 1f31f7c: `chat_messages` has no
     * `client_mutation_id`, and the web send path in
     * src/lib/social/chat.ts inserts {thread_id, sender_id, body}
     * with no idempotency key), so a double-tap or a UI retry while
     * the first send is still in flight must coalesce here or it
     * posts twice. Only CONCURRENT identical sends coalesce: once a
     * send settles, sending the same text again is a new message.
     */
    private val inFlightSends = mutableMapOf<String, CompletableDeferred<ChatMessage>>()

    suspend fun sendMessage(
        threadId: String,
        body: String,
        clientMutationId: String? = null,
    ): ChatMessage {
        val session = requireAccess(CloudFeature.SOCIAL)
        val trimmed = body.trim()
        require(trimmed.isNotEmpty()) { "message must not be blank" }
        // Client mutation id: generated per logical send; an outbox
        // retry MUST pass the same id back in so the transport can
        // dedupe it (see SupabaseSocialTransport.sendMessage). The
        // backend does not honour it yet (CHAT-24), so dedupe is
        // client-side only and dies with the process — never claim
        // server-side exactly-once in copy.
        val mutationId = clientMutationId ?: UUID.randomUUID().toString()
        val key = if (clientMutationId != null) {
            "mutation:${session.accountId.value}:$mutationId"
        } else {
            "send:${session.accountId.value}:$threadId:$trimmed"
        }
        val (deferred, owner) = synchronized(inFlightSends) {
            val existing = inFlightSends[key]
            if (existing != null) {
                existing to false
            } else {
                val created = CompletableDeferred<ChatMessage>()
                inFlightSends[key] = created
                created to true
            }
        }
        if (!owner) return deferred.await()
        try {
            val sent = transport.sendMessage(
                me = session.accountId,
                threadId = threadId,
                body = trimmed,
                clientMutationId = mutationId,
                accessToken = session.accessToken,
            )
            deferred.complete(sent)
            return sent
        } catch (failure: Throwable) {
            deferred.completeExceptionally(failure)
            throw failure
        } finally {
            synchronized(inFlightSends) { inFlightSends.remove(key) }
        }
    }

    suspend fun rooms(): List<StudyRoom> {
        val session = requireAccess(CloudFeature.ROOMS)
        return transport.rooms(session.accountId, session.accessToken)
    }

    suspend fun joinRoomByCode(code: String): StudyRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        return transport.joinRoomByCode(session.accountId, code, session.accessToken)
    }

    // -- Live rooms (Track R). No join-by-code: the
    // join_live_room_by_code identity-check ordering is unverified
    // (docs/BACKEND-CONTRACT-GAPS.md §4), so Android only lists,
    // opens and creates rooms the user already belongs to. --

    private fun liveTransport(): LiveRoomTransport =
        transport as? LiveRoomTransport
            ?: throw SocialException(SocialFailure.UNKNOWN)

    suspend fun liveRooms(): List<LiveRoom> {
        val session = requireAccess(CloudFeature.ROOMS)
        return liveTransport().liveRooms(session.accountId, session.accessToken)
    }

    suspend fun liveRoom(roomId: String): LiveRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        return liveTransport().liveRoom(
            session.accountId, roomId, session.accessToken,
        )
    }

    suspend fun liveRoomPlayers(roomId: String): List<LiveRoomPlayer> {
        val session = requireAccess(CloudFeature.ROOMS)
        return liveTransport().liveRoomPlayers(
            session.accountId, roomId, session.accessToken,
        )
    }

    /**
     * Host-side creation. [deckSnapshotId] must be a real deck
     * snapshot token (web live-snapshot.ts); blank is refused here
     * so the UI can never create an unplayable room.
     */
    suspend fun createLiveRoom(
        deckSnapshotId: String,
        deckTitle: String,
        questionCount: Int,
        seed: String,
        displayName: String,
    ): LiveRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        require(deckSnapshotId.isNotBlank()) { "deck snapshot required" }
        require(questionCount > 0) { "a room needs at least one question" }
        return liveTransport().createLiveRoom(
            me = session.accountId,
            deckSnapshotId = deckSnapshotId,
            deckTitle = deckTitle,
            questionCount = questionCount,
            seed = seed,
            displayName = displayName,
            accessToken = session.accessToken,
        )
    }

    /**
     * Host a room from a local [deck] (Track U): prepare the
     * deck snapshot exactly as web `createRoomSnapshot` does —
     * eligible questions only, scoped `live-room:<random>`
     * resource id (never the deck id, SEC-08), anyone-with-token
     * visibility, 7-day expiry — then create the room with the
     * snapshot token as `deck_snapshot_id`.
     *
     * The effective question count is clamped to the eligible
     * pool (web `selectRoomQuestions(...).length`), so the room
     * never promises more questions than any player can derive.
     * A deck with no raceable questions is refused before any
     * network call. Snapshot-stage failures throw
     * [LiveRoomSnapshotException] and no room is created;
     * room-stage failures propagate as-is (the scoped snapshot
     * then expires unused, as on web).
     */
    suspend fun hostLiveRoom(
        deck: Deck,
        questionCount: Int,
        seed: String,
        displayName: String,
    ): LiveRoom {
        val eligible = liveRoomEligibleQuestions(deck)
        require(eligible.isNotEmpty()) {
            "deck has no questions that can be raced"
        }
        require(questionCount > 0) { "a room needs at least one question" }
        val payloadJson = buildLiveRoomDeckSnapshot(deck).toString()
        val link = try {
            createShareLink(
                resourceType = "deck",
                resourceId = "live-room:${UUID.randomUUID()}",
                title = deck.title,
                payloadJson = payloadJson,
                visibility = "anyone",
                expiresAtEpochMs = System.currentTimeMillis() +
                    LIVE_ROOM_SNAPSHOT_TTL_MS,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw LiveRoomSnapshotException(e)
        }
        return createLiveRoom(
            deckSnapshotId = link.token,
            deckTitle = deck.title,
            questionCount = minOf(questionCount, eligible.size),
            seed = seed,
            displayName = displayName,
        )
    }

    // -- Live-room gameplay (Track V): participants already in
    // the room only; host drives start/advance/finish, each
    // player answers once per question. Still no join-by-code. --

    suspend fun startLiveRoom(roomId: String): LiveRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        return liveTransport().startLiveRoom(
            session.accountId, roomId, session.accessToken,
        )
    }

    suspend fun advanceLiveRoom(roomId: String): LiveRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        return liveTransport().advanceLiveRoom(
            session.accountId, roomId, session.accessToken,
        )
    }

    suspend fun finishLiveRoom(roomId: String): LiveRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        return liveTransport().finishLiveRoom(
            session.accountId, roomId, session.accessToken,
        )
    }

    suspend fun leaveLiveRoom(roomId: String): LiveRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        return liveTransport().leaveLiveRoom(
            session.accountId, roomId, session.accessToken,
        )
    }

    suspend fun heartbeatLiveRoom(roomId: String) {
        val session = requireAccess(CloudFeature.ROOMS)
        liveTransport().heartbeatLiveRoom(
            session.accountId, roomId, session.accessToken,
        )
    }

    suspend fun submitLiveRoomAnswer(
        roomId: String,
        answer: LiveRoomAnswer,
        questionTimeLimitMs: Int = LIVE_QUESTION_TIME_LIMIT_MS,
    ): LiveRoomPlayer {
        val session = requireAccess(CloudFeature.ROOMS)
        require(answer.questionIndex >= 0) { "question index required" }
        return liveTransport().submitLiveRoomAnswer(
            me = session.accountId,
            roomId = roomId,
            answer = answer.copy(
                timeMs = answer.timeMs.coerceIn(0, questionTimeLimitMs),
            ),
            questionTimeLimitMs = questionTimeLimitMs,
            accessToken = session.accessToken,
        )
    }

    suspend fun liveRoomQuestions(room: LiveRoom):
        List<io.github.frxdwashere.knowly.core.model.Question> {
        val session = requireAccess(CloudFeature.ROOMS)
        return liveTransport().liveRoomQuestions(
            session.accountId, room, session.accessToken,
        )
    }

    suspend fun duels(): List<Duel> {
        val session = requireAccess(CloudFeature.COMPETITION)
        return transport.duels(session.accountId, session.accessToken)
    }

    suspend fun league(): List<LeagueEntry> {
        val session = requireAccess(CloudFeature.COMPETITION)
        return transport.league(session.accountId, session.accessToken)
    }

    suspend fun activity(): List<ActivityItem> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.activity(session.accountId, session.accessToken)
    }

    /**
     * Report flow: reporter identity is never exposed to the reported
     * user. This client call proves nothing about moderation staffing
     * or review time; UI copy must not promise either.
     */
    suspend fun report(
        targetKind: ReportTargetKind,
        targetId: String,
        reason: ReportReason,
        details: String? = null,
    ): Report {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.report(
            me = session.accountId,
            targetKind = targetKind,
            targetId = targetId,
            reason = reason,
            details = details?.trim()?.takeIf { it.isNotEmpty() },
            accessToken = session.accessToken,
        )
    }

    suspend fun myReports(): List<Report> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.myReports(session.accountId, session.accessToken)
    }

    suspend fun updatePrivacy(settings: PrivacySettings) {
        val session = requireAccess(CloudFeature.SOCIAL)
        transport.updatePrivacy(session.accountId, settings, session.accessToken)
    }

    /**
     * Private-only realtime descriptor for a topic. Returns the
     * descriptor the integration layer hands to the realtime client;
     * constructing it grants no access by itself. Web channels are
     * still public incl. `chat-presence:global` until Fred merges
     * the private-channel patch — flagged, not re-gated.
     */
    suspend fun myProfile(): SocialProfile? {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.myProfile(session.accountId, session.accessToken)
    }

    /**
     * Upsert a share link with its snapshot [payloadJson] (web
     * `saveShareLink`). The payload is required: `share_links
     * .payload` is NOT NULL, so the old payload-less call could
     * never succeed live.
     */
    suspend fun createShareLink(
        resourceType: String,
        resourceId: String,
        title: String? = null,
        payloadJson: String? = null,
        visibility: String = "anyone",
        expiresAtEpochMs: Long? = null,
    ): ShareLink {
        val session = requireAccess(CloudFeature.SHARE_WRITE)
        return transport.createShareLink(
            session.accountId, resourceType, resourceId, title,
            session.accessToken,
            payloadJson = payloadJson,
            visibility = visibility,
            expiresAtEpochMs = expiresAtEpochMs,
        )
    }

    suspend fun shareLink(token: String): ShareLink? {
        val session = requireAccess(CloudFeature.SHARE_READ)
        return transport.shareLink(token, session.accessToken)
    }

    /**
     * Open a shared deck/resource from a pasted link, a bare
     * token/slug, or a `knowly://share/<id>` deep link. A malformed
     * link fails locally ([SocialFailure.INVALID_SHARE_LINK]) with
     * zero transport requests; an unknown/expired/restricted link
     * is [SocialFailure.SHARE_NOT_FOUND]; network/RLS failures
     * propagate from the transport. Nothing is imported here — the
     * caller previews the resource and imports its payload into the
     * library only on the user's explicit action.
     */
    suspend fun openSharedLink(input: String): SharedResource {
        val identifier = ShareTokenParser.parse(input)
            ?: throw SocialException(SocialFailure.INVALID_SHARE_LINK)
        val session = requireAccess(CloudFeature.SHARE_READ)
        return transport.sharedResource(identifier, session.accessToken)
            ?: throw SocialException(SocialFailure.SHARE_NOT_FOUND)
    }

    fun realtimeChannel(topic: String): RealtimeChannel {
        requireAccess(CloudFeature.REALTIME)
        return RealtimeChannel(topic)
    }

    /**
     * Live private-channel realtime for the social surfaces, or null
     * when realtime is not offerable (demo/local/signed-out/no valid
     * config) — null means zero sockets and the REST-refresh path
     * alone. Construction opens no socket; joining happens per
     * surface subscription and is authorized server-side by the
     * `realtime.messages` policies. Until those policies are live,
     * joins are rejected and [SocialRealtime] falls back to REST
     * refresh — presence/typing stay hidden, never faked. The caller
     * owns the returned instance and must [SocialRealtime.close] it
     * (one per signed-in account surface).
     */
    fun realtime(
        socketFactory: () -> RealtimeSocket = { TlsWebSocket() },
    ): SocialRealtime? {
        val cfg = config ?: return null
        if (allowFakeTransportWithoutEvidence) return null
        if (!decision(CloudFeature.REALTIME).allowed) return null
        return SocialRealtime(
            RealtimeClient(
                config = cfg,
                sessionProvider = sessionProvider,
                socketFactory = socketFactory,
            ),
        )
    }
}
