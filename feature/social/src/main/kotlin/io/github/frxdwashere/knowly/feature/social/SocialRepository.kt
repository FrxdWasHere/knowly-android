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
import java.util.UUID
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

    suspend fun createShareLink(
        resourceType: String,
        resourceId: String,
        title: String? = null,
    ): ShareLink {
        val session = requireAccess(CloudFeature.SHARE_WRITE)
        return transport.createShareLink(
            session.accountId, resourceType, resourceId, title,
            session.accessToken,
        )
    }

    suspend fun shareLink(token: String): ShareLink? {
        val session = requireAccess(CloudFeature.SHARE_READ)
        return transport.shareLink(token, session.accessToken)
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
