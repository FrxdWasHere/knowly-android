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

    suspend fun sendMessage(threadId: String, body: String): ChatMessage {
        val session = requireAccess(CloudFeature.SOCIAL)
        val trimmed = body.trim()
        require(trimmed.isNotEmpty()) { "message must not be blank" }
        // Client mutation id: outbox retries dedupe server-side once
        // the backend honours it (CHAT-24); until then duplicate risk
        // is explicit in copy, never silently claimed solved.
        return transport.sendMessage(
            me = session.accountId,
            threadId = threadId,
            body = trimmed,
            clientMutationId = UUID.randomUUID().toString(),
            accessToken = session.accessToken,
        )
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
     * constructing it grants no access by itself. Joining is not yet
     * implemented on Android (no realtime client wired); REST refresh
     * is the live path. Web channels are still public incl.
     * `chat-presence:global` until Fred merges the private-channel
     * patch — flagged, not re-gated.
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
}
