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

    // -- Friends depth (Track AE) --

    /**
     * Exact-match lookup by username or invite code (web
     * RPCs). Invalid input throws before any transport
     * request; null means nobody matches that exact handle.
     * There is deliberately no email lookup.
     */
    suspend fun lookupFriend(
        kind: FriendLookupKind, raw: String,
    ): SocialProfile? {
        val session = requireAccess(CloudFeature.SOCIAL)
        return when (kind) {
            FriendLookupKind.USERNAME -> {
                val normalized = validatedUsername(raw)
                    ?: throw SocialException(
                        SocialFailure.INVALID_USERNAME,
                    )
                transport.lookupByUsername(
                    session.accountId, normalized,
                    session.accessToken,
                )
            }
            FriendLookupKind.INVITE_CODE -> {
                val normalized = validatedInviteCode(raw)
                    ?: throw SocialException(
                        SocialFailure.INVALID_INVITE_CODE,
                    )
                transport.lookupByInviteCode(
                    session.accountId, normalized,
                    session.accessToken,
                )
            }
        }
    }

    /** Remove an accepted friend (web removeFriendship). */
    suspend fun removeFriend(target: AccountId) {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (target == session.accountId) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        transport.removeFriend(
            session.accountId, target, session.accessToken,
        )
    }

    /** Withdraw my outgoing pending request (same delete). */
    suspend fun cancelOutgoingRequest(target: AccountId) =
        removeFriend(target)

    /** My invite code, created on first ask (web). */
    suspend fun ensureInviteCode(): String {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.ensureInviteCode(
            session.accountId, session.accessToken,
        )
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
        replyToMessageId: String? = null,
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
            "send:${session.accountId.value}:$threadId:$trimmed:${replyToMessageId.orEmpty()}"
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
                replyToMessageId = replyToMessageId,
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

    // -- Chat depth (Track AC). Same gate as every social call;
    // ownership/membership/caps are server-enforced (RPC/RLS),
    // client checks only fail fast.
    suspend fun reactions(messageIds: List<String>): List<ChatReaction> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.reactions(session.accountId, messageIds, session.accessToken)
    }

    suspend fun toggleReaction(messageId: String, emoji: String) =
        requireAccess(CloudFeature.SOCIAL).let {
            transport.toggleReaction(it.accountId, messageId, emoji, it.accessToken)
        }

    suspend fun editMessage(messageId: String, body: String): ChatMessage {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.editMessage(
            session.accountId, messageId, validateChatBody(body), session.accessToken,
        )
    }

    suspend fun deleteMessageForMe(messageId: String) {
        val session = requireAccess(CloudFeature.SOCIAL)
        transport.deleteMessageForMe(session.accountId, messageId, session.accessToken)
    }

    suspend fun unsendMessage(message: ChatMessage) {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (!canUnsend(message, session.accountId, System.currentTimeMillis())) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        // Web SEC-15: delete the attachment FILE before the row.
        // If cleanup cannot verify the object is gone, keep the
        // message so the reference needed to retry survives.
        if (message.attachmentId != null &&
            !transport.deleteChatAttachmentFile(
                session.accountId, message.attachmentId,
                session.accessToken,
            )
        ) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        transport.unsendMessage(session.accountId, message.id, session.accessToken)
    }

    // -- Chat media (Track AD; web chat-express/chat-actions).
    // Upload first, then the message row carries kind + marker +
    // meta. If the insert is refused after the upload landed, the
    // object is removed again so it does not sit in the thread
    // folder readable by members with no message referencing it.
    suspend fun sendChatMedia(
        threadId: String,
        source: ChatUploadSource,
        caption: String? = null,
    ): ChatMessage {
        val session = requireAccess(CloudFeature.SOCIAL)
        validateChatFile(source.name, source.mime, source.sizeBytes)
        val uploaded = transport.uploadChatAttachment(
            session.accountId, threadId, source, session.accessToken,
        )
        val body = caption?.trim()?.takeIf { it.isNotEmpty() }
            ?: chatMediaDefaultBody(uploaded.kind, uploaded.meta)
        return try {
            transport.sendMessage(
                me = session.accountId,
                threadId = threadId,
                body = validateChatBody(body),
                clientMutationId = UUID.randomUUID().toString(),
                accessToken = session.accessToken,
                kind = uploaded.kind,
                attachmentUrl = uploaded.marker,
                attachmentMeta = uploaded.meta,
            )
        } catch (failure: Throwable) {
            if (failure !is CancellationException) {
                runCatching {
                    transport.deleteChatAttachmentFile(
                        session.accountId, uploaded.marker,
                        session.accessToken,
                    )
                }
            }
            throw failure
        }
    }

    /** Built-in sticker pack: kind=sticker, no upload (web). */
    suspend fun sendChatSticker(
        threadId: String,
        stickerId: String,
    ): ChatMessage {
        val session = requireAccess(CloudFeature.SOCIAL)
        val sticker = findChatSticker(stickerId)
            ?: throw SocialException(SocialFailure.ATTACHMENT_INVALID)
        val meta = ChatAttachmentMeta(
            name = sticker.label, mime = "text/emoji",
        )
        return transport.sendMessage(
            me = session.accountId,
            threadId = threadId,
            body = chatMediaDefaultBody("sticker", meta),
            clientMutationId = UUID.randomUUID().toString(),
            accessToken = session.accessToken,
            kind = "sticker",
            attachmentUrl = "sticker://${sticker.id}",
            attachmentMeta = meta,
        )
    }

    /**
     * Recorded voice note (AAC in MPEG-4 from MediaRecorder,
     * audio/mp4 — bucket-allowed and web-playable). Caps mirror
     * web: 10 MB, 5 minutes.
     */
    suspend fun sendVoiceNote(
        threadId: String,
        source: ChatUploadSource,
        durationMs: Long,
    ): ChatMessage {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (durationMs <= 0 || durationMs > CHAT_MAX_VOICE_DURATION_MS ||
            classifyChatFile(source.mime) != "voice"
        ) {
            throw SocialException(SocialFailure.ATTACHMENT_INVALID)
        }
        val withDuration = ChatUploadSource(
            name = source.name,
            mime = source.mime,
            sizeBytes = source.sizeBytes,
            durationMs = durationMs,
            open = source.open,
        )
        val uploaded = transport.uploadChatAttachment(
            session.accountId, threadId, withDuration,
            session.accessToken,
        )
        return try {
            transport.sendMessage(
                me = session.accountId,
                threadId = threadId,
                body = chatMediaDefaultBody("voice", uploaded.meta),
                clientMutationId = UUID.randomUUID().toString(),
                accessToken = session.accessToken,
                kind = "voice",
                attachmentUrl = uploaded.marker,
                attachmentMeta = uploaded.meta,
            )
        } catch (failure: Throwable) {
            if (failure !is CancellationException) {
                runCatching {
                    transport.deleteChatAttachmentFile(
                        session.accountId, uploaded.marker,
                        session.accessToken,
                    )
                }
            }
            throw failure
        }
    }

    /**
     * Forward into another conversation (web forwardMessage): a
     * private attachment is COPIED into the destination thread
     * first, so its members never need source-thread access; a
     * refused insert removes the copy again.
     */
    suspend fun forwardMessage(
        source: ChatMessage,
        destThreadId: String,
    ): ChatMessage {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (destThreadId.isBlank()) {
            throw SocialException(SocialFailure.ATTACHMENT_INVALID)
        }
        var attachmentUrl = source.attachmentId
        var copiedMarker: String? = null
        if (attachmentUrl != null) {
            val copied = transport.copyChatAttachmentForForward(
                session.accountId, attachmentUrl, destThreadId,
                session.accessToken,
            )
            if (copied != attachmentUrl &&
                copied.startsWith(CHAT_ATTACHMENT_MARKER)
            ) {
                copiedMarker = copied
            }
            attachmentUrl = copied
        }
        return try {
            transport.sendMessage(
                me = session.accountId,
                threadId = destThreadId,
                body = validateChatBody(source.body),
                clientMutationId = UUID.randomUUID().toString(),
                accessToken = session.accessToken,
                kind = source.kind,
                attachmentUrl = attachmentUrl,
                attachmentMeta = source.attachmentMeta,
                forwardedFrom = ChatForwardedFrom(
                    senderId = source.authorId,
                    threadId = source.threadId,
                    messageId = source.id,
                ),
            )
        } catch (failure: Throwable) {
            if (failure !is CancellationException &&
                copiedMarker != null
            ) {
                runCatching {
                    transport.deleteChatAttachmentFile(
                        session.accountId, copiedMarker,
                        session.accessToken,
                    )
                }
            }
            throw failure
        }
    }

    /** Viewable URL for an attachment (signed for markers). */
    suspend fun resolveAttachmentUrl(message: ChatMessage): String? {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.resolveChatAttachmentUrl(
            session.accountId, message.attachmentId,
            session.accessToken,
        )
    }

    /**
     * Thumbnail bytes for image/gif messages only, capped at the
     * image cap + slack. Other kinds render as cards; fetching a
     * 50 MB video to thumbnail it would be dishonest work.
     */
    suspend fun fetchAttachmentThumbnail(
        message: ChatMessage,
    ): ByteArray? {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (message.kind != "image" && message.kind != "gif") {
            return null
        }
        return transport.fetchChatAttachmentBytes(
            session.accountId, message.attachmentId,
            (CHAT_MAX_IMAGE_BYTES + 1024 * 1024).toInt(),
            session.accessToken,
        )
    }

    suspend fun setMessagePin(messageId: String, pinned: Boolean): ChatMessage {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.setMessagePin(
            session.accountId, messageId, pinned, session.accessToken,
        )
    }

    suspend fun searchMessages(query: String): List<ChatMessage> {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (query.isBlank()) return emptyList()
        return transport.searchMessages(session.accountId, query, session.accessToken)
    }

    suspend fun createDm(friendId: AccountId): ChatThread {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (friendId == session.accountId) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        return transport.createDm(session.accountId, friendId, session.accessToken)
    }

    suspend fun createGroup(title: String, memberIds: List<AccountId>): ChatThread {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.createGroup(
            session.accountId, validateGroupTitle(title),
            validateGroupMemberIds(memberIds, session.accountId),
            session.accessToken,
        )
    }

    suspend fun addGroupMember(threadId: String, userId: AccountId) {
        val session = requireAccess(CloudFeature.SOCIAL)
        transport.addGroupMember(session.accountId, threadId, userId, session.accessToken)
    }

    suspend fun setThreadMuted(threadId: String, muted: Boolean) {
        val session = requireAccess(CloudFeature.SOCIAL)
        transport.setThreadMuted(session.accountId, threadId, muted, session.accessToken)
    }

    // -- Bulletin + group admin (Track AH; web chat.ts). --

    private fun groupBulletinTransport(): GroupBulletinTransport =
        transport as? GroupBulletinTransport
            ?: throw SocialException(SocialFailure.UNKNOWN)

    /**
     * Bulletin board, newest first (web `listBulletin`: latest
     * 50, friends-only by RLS). Blocked authors are dropped
     * here as well so block stays total even if a post predates
     * the block or RLS lets it through.
     */
    suspend fun bulletinPosts(): List<BulletinPost> {
        val session = requireAccess(CloudFeature.SOCIAL)
        val posts = groupBulletinTransport().bulletinPosts(
            session.accountId, session.accessToken,
        )
        val blocked = transport.blockedIds(
            session.accountId, session.accessToken,
        )
        return posts.filter { it.authorId !in blocked }
    }

    /** Post to the bulletin board (1–1000 chars, web rule). */
    suspend fun postBulletin(body: String): BulletinPost {
        val session = requireAccess(CloudFeature.SOCIAL)
        return groupBulletinTransport().postBulletin(
            session.accountId, validateBulletinBody(body),
            session.accessToken,
        )
    }

    /** Delete one of my own bulletin posts. */
    suspend fun deleteBulletinPost(postId: String) {
        val session = requireAccess(CloudFeature.SOCIAL)
        groupBulletinTransport().deleteBulletinPost(
            session.accountId, postId, session.accessToken,
        )
    }

    /**
     * Report a bulletin post (moderation). `chat_reports` has
     * no bulletin column, so the report names the author and
     * the post id rides in the details for the moderator.
     * Reporting my own post is refused before any request.
     */
    suspend fun reportBulletinPost(
        post: BulletinPost,
        reason: ReportReason,
        details: String? = null,
    ): Report {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (post.authorId == session.accountId) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        return transport.report(
            me = session.accountId,
            targetKind = ReportTargetKind.BULLETIN_POST,
            targetId = post.authorId.value,
            reason = reason,
            details = listOfNotNull(
                "bulletin_post:${post.id}",
                details?.trim()?.takeIf { it.isNotEmpty() },
            ).joinToString(": "),
            accessToken = session.accessToken,
        )
    }

    /** Leave a group; admin handover/last-out is server-side. */
    suspend fun leaveGroup(threadId: String) {
        val session = requireAccess(CloudFeature.SOCIAL)
        groupBulletinTransport().leaveGroup(
            session.accountId, threadId, session.accessToken,
        )
    }

    /** Remove a group member (admin only; never myself). */
    suspend fun removeGroupMember(threadId: String, userId: AccountId) {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (userId == session.accountId) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        groupBulletinTransport().removeGroupMember(
            session.accountId, threadId, userId, session.accessToken,
        )
    }

    /** Rename a group (admin only, 1–100 chars). */
    suspend fun renameGroup(
        threadId: String, title: String,
    ): ChatThread {
        val session = requireAccess(CloudFeature.SOCIAL)
        return groupBulletinTransport().renameGroup(
            session.accountId, threadId, validateGroupTitle(title),
            session.accessToken,
        )
    }

    /** Delete a group outright (admin only). */
    suspend fun deleteGroup(threadId: String) {
        val session = requireAccess(CloudFeature.SOCIAL)
        groupBulletinTransport().deleteGroup(
            session.accountId, threadId, session.accessToken,
        )
    }

    /** Set/clear the group icon URL (admin only; null clears). */
    suspend fun setGroupIcon(
        threadId: String, iconImage: String?,
    ): ChatThread {
        val session = requireAccess(CloudFeature.SOCIAL)
        return groupBulletinTransport().setGroupIcon(
            session.accountId, threadId,
            iconImage?.trim()?.takeIf { it.isNotEmpty() },
            session.accessToken,
        )
    }

    suspend fun rooms(): List<StudyRoom> {
        val session = requireAccess(CloudFeature.ROOMS)
        return transport.rooms(session.accountId, session.accessToken)
    }

    suspend fun joinRoomByCode(code: String): StudyRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        // Web validateInviteCode: malformed codes (incl. the
        // 0/1/I/L look-alikes) fail locally, zero transport calls.
        val normalized = LiveRoomCodes.normalize(code)
        if (!LiveRoomCodes.isValid(normalized)) {
            throw SocialException(SocialFailure.INVALID_INVITE)
        }
        return transport.joinRoomByCode(
            session.accountId, normalized, session.accessToken,
        )
    }

    // -- Study rooms (Track AB): browse-open hub + room detail.
    // Join-by-code is the verified-identity RPC; create/timer/
    // members/presence/leave/close mirror web study-rooms.ts.
    // No in-room chat exists on web — chat stays DM/group. --

    private fun studyTransport(): StudyRoomTransport =
        transport as? StudyRoomTransport
            ?: throw SocialException(SocialFailure.UNKNOWN)

    /** Open study rooms, newest first (web hub list). */
    suspend fun openStudyRooms(): List<StudyRoom> {
        val session = requireAccess(CloudFeature.ROOMS)
        return studyTransport().openStudyRooms(
            session.accountId, session.accessToken,
        )
    }

    suspend fun studyRoom(roomId: String): StudyRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        return studyTransport().studyRoom(
            session.accountId, roomId, session.accessToken,
        )
    }

    suspend fun studyRoomMembers(roomId: String): List<StudyRoomMember> {
        val session = requireAccess(CloudFeature.ROOMS)
        return studyTransport().studyRoomMembers(
            session.accountId, roomId, session.accessToken,
        )
    }

    /**
     * Create a room as host. Title (1–100) and focus block
     * (5–120 min) are validated here so the UI can never send a
     * room the server would reject for shape alone.
     */
    suspend fun createStudyRoom(
        title: String,
        focusMinutes: Int,
        displayName: String,
    ): StudyRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        val validTitle = validateStudyRoomTitle(title)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        val validFocus = validateFocusMinutes(focusMinutes)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        return studyTransport().createStudyRoom(
            me = session.accountId,
            title = validTitle,
            focusMinutes = validFocus,
            displayName = displayName,
            accessToken = session.accessToken,
        )
    }

    /** Join by code (idempotent re-join, web hub/pane). */
    suspend fun joinStudyRoomByCode(
        code: String,
        displayName: String,
    ): StudyRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        val normalized = LiveRoomCodes.normalize(code)
        if (!LiveRoomCodes.isValid(normalized)) {
            throw SocialException(SocialFailure.INVALID_INVITE)
        }
        return studyTransport().joinStudyRoomByCode(
            session.accountId, normalized, displayName,
            session.accessToken,
        )
    }

    /**
     * Leave; host hands over, last member closes. A closing exit
     * logs its recap best-effort, subject to the activity privacy
     * opt-in (private by default writes nothing).
     */
    suspend fun leaveStudyRoom(
        roomId: String,
        privacy: PrivacySettings = PrivacySettings.PrivateByDefault,
    ): StudyRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        val exit = studyTransport().leaveStudyRoom(
            session.accountId, roomId, session.accessToken,
        )
        logStudyRoomRecap(exit, privacy)
        return exit.room
    }

    /** Host closes the room; recap logged like [leaveStudyRoom]. */
    suspend fun closeStudyRoom(
        roomId: String,
        privacy: PrivacySettings = PrivacySettings.PrivateByDefault,
    ): StudyRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        val exit = studyTransport().closeStudyRoom(
            session.accountId, roomId, session.accessToken,
        )
        logStudyRoomRecap(exit, privacy)
        return exit.room
    }

    private suspend fun logStudyRoomRecap(
        exit: StudyRoomExit,
        privacy: PrivacySettings,
    ) {
        val recap = exit.recap ?: return
        try {
            logActivityEvent(recap.activityEvent(), privacy)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort: the room is already closed (web parity).
        }
    }

    /** Claim hosting from an away host (Item 75). */
    suspend fun claimStudyRoomHost(roomId: String): StudyRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        return studyTransport().claimStudyRoomHost(
            session.accountId, roomId, session.accessToken,
        )
    }

    /** Host starts/restarts the shared focus cycles. */
    suspend fun startStudyFocus(roomId: String): StudyRoom {
        val session = requireAccess(CloudFeature.ROOMS)
        return studyTransport().startStudyFocus(
            session.accountId, roomId, session.accessToken,
        )
    }

    suspend fun heartbeatStudyRoom(roomId: String) {
        val session = requireAccess(CloudFeature.ROOMS)
        studyTransport().heartbeatStudyRoom(
            session.accountId, roomId, session.accessToken,
        )
    }

    suspend fun updateMyStudying(
        roomId: String,
        studying: String,
    ): StudyRoomMember {
        val session = requireAccess(CloudFeature.ROOMS)
        val valid = validateStudyingText(studying)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        return studyTransport().updateMyStudying(
            session.accountId, roomId, valid, session.accessToken,
        )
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

    // -- Duels (Track X): async 1v1 deck challenges. Create is
    // friend-checked in the transport (web Item 78); play reads
    // the frozen snapshot; submit decides score → time → hints
    // with the re-read race fix. Scores stay casual/unverified. --

    private fun duelTransport(): DuelTransport =
        transport as? DuelTransport
            ?: throw SocialException(SocialFailure.UNKNOWN)

    /**
     * My duels, newest first. Stale open duels are marked expired
     * and race-wedged rows (both scores, still active) repaired,
     * then the list is refetched — web Duels route load. Sweep
     * failures never fail the list; the raw rows still show.
     */
    suspend fun duels(): List<Duel> {
        val session = requireAccess(CloudFeature.COMPETITION)
        val listed = transport.duels(session.accountId, session.accessToken)
        val now = System.currentTimeMillis()
        val stale = listed.filter {
            (it.state == DuelState.INVITED ||
                it.state == DuelState.ACTIVE) &&
                isDuelExpired(it.expiresAtEpochMs, now)
        }
        val stuck = listed.filter { it.isStuck() }
        if (stale.isEmpty() && stuck.isEmpty()) return listed
        for (duel in stale) {
            runCatching {
                duelTransport().markDuelExpired(
                    session.accountId, duel.id, session.accessToken,
                )
            }
        }
        for (duel in stuck) {
            // duel() repairs stuck rows on read (web getDuel).
            runCatching {
                duelTransport().duel(
                    session.accountId, duel.id, session.accessToken,
                )
            }
        }
        return runCatching {
            transport.duels(session.accountId, session.accessToken)
        }.getOrDefault(listed)
    }

    /** One duel; stale open rows are expired on the way in (web). */
    suspend fun duel(duelId: String): Duel {
        val session = requireAccess(CloudFeature.COMPETITION)
        val duel = duelTransport().duel(
            session.accountId, duelId, session.accessToken,
        )
        if ((duel.state == DuelState.INVITED ||
                duel.state == DuelState.ACTIVE) &&
            isDuelExpired(duel.expiresAtEpochMs)
        ) {
            return runCatching {
                duelTransport().markDuelExpired(
                    session.accountId, duel.id, session.accessToken,
                )
            }.getOrDefault(duel)
        }
        return duel
    }

    /** Outcome of [createDuel]: the duel + whether the snapshot published. */
    data class DuelCreated(
        val duel: Duel,
        /**
         * False when publishing the share snapshot failed and the
         * duel fell back to `local:<deckId>` — the opponent then
         * needs the same deck locally (web warning toast).
         */
        val publishedSnapshot: Boolean,
    )

    /**
     * Challenge [challengedId] to [deck] (web CreateDuelForm):
     * publish the frozen deck snapshot as a scoped share link
     * (`duel:<random>` resource id, never the deck's own link —
     * SEC-13; anyone-with-token; 14-day expiry) and store
     * `share:<token>` on the duel, falling back to
     * `local:<deckId>` when publishing fails. The count clamps
     * to the playable pool; a deck with no playable questions and
     * a self-challenge are refused before any network call.
     * Friendship is enforced by the transport, not the picker.
     */
    suspend fun createDuel(
        challengedId: AccountId,
        deck: Deck,
        questionCount: Int,
        seed: String = createDuelSeed(),
    ): DuelCreated {
        val session = requireAccess(CloudFeature.COMPETITION)
        if (challengedId == session.accountId) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        val playable = duelPlayableQuestions(deck)
        require(playable.isNotEmpty()) {
            "deck has no questions that can be dueled"
        }
        require(questionCount > 0) { "a duel needs at least one question" }
        val count = minOf(questionCount, playable.size)
        var snapshotId = encodeLocalSnapshotId(deck.id.value)
        var published = false
        try {
            val link = createShareLink(
                resourceType = "deck",
                resourceId = "duel:${UUID.randomUUID()}",
                title = deck.title,
                payloadJson = buildDuelDeckSnapshot(deck).toString(),
                visibility = "anyone",
                expiresAtEpochMs = System.currentTimeMillis() +
                    DUEL_SNAPSHOT_TTL_MS,
            )
            snapshotId = encodeShareSnapshotId(link.token)
            published = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Web parity: fall back to the local deck id and say
            // so (publishedSnapshot=false), never fail the duel
            // for a snapshot-publish error alone.
        }
        val duel = duelTransport().createDuel(
            me = session.accountId,
            challengedId = challengedId,
            deckSnapshotId = snapshotId,
            deckTitle = deck.title,
            questionCount = count,
            seed = seed,
            accessToken = session.accessToken,
        )
        return DuelCreated(duel, published)
    }

    /** Post my result; second submit completes + sets winner. */
    suspend fun submitDuelResult(
        duelId: String,
        result: DuelResult,
    ): Duel {
        val session = requireAccess(CloudFeature.COMPETITION)
        return duelTransport().submitDuelResult(
            session.accountId, duelId, result, session.accessToken,
        )
    }

    /** Decline a pending challenge sent to me. */
    suspend fun declineDuel(duelId: String): Duel {
        val session = requireAccess(CloudFeature.COMPETITION)
        return duelTransport().declineDuel(
            session.accountId, duelId, session.accessToken,
        )
    }

    /** Withdraw a pending challenge I sent (lands as declined). */
    suspend fun cancelDuel(duelId: String): Duel {
        val session = requireAccess(CloudFeature.COMPETITION)
        return duelTransport().cancelDuel(
            session.accountId, duelId, session.accessToken,
        )
    }

    /** Rematch a finished duel: same deck + players, fresh seed. */
    suspend fun createRematch(finished: Duel): Duel {
        val session = requireAccess(CloudFeature.COMPETITION)
        val otherId = when (finished.sideOf(session.accountId)) {
            DuelSide.CHALLENGER -> finished.challengedId
            DuelSide.CHALLENGED -> finished.challengerId
            null -> null
        } ?: throw SocialException(SocialFailure.NOT_MEMBER)
        return duelTransport().createDuel(
            me = session.accountId,
            challengedId = otherId,
            deckSnapshotId = finished.deckSnapshotId,
            deckTitle = finished.deckTitle,
            questionCount = finished.questionCount,
            seed = rematchSeed(finished.seed),
            accessToken = session.accessToken,
        )
    }

    /** Server head-to-head count against one friend. */
    suspend fun headToHead(friendId: AccountId): HeadToHeadStats {
        val session = requireAccess(CloudFeature.COMPETITION)
        return duelTransport().headToHead(
            session.accountId, friendId, session.accessToken,
        )
    }

    /**
     * Questions for my turn, resolved from the duel snapshot
     * (share token or local deck) with the duel seed. Expired /
     * already-played / terminal duels are refused here too, so a
     * stale UI can never start a wasted attempt (web Item 63).
     */
    suspend fun duelQuestions(
        duel: Duel,
        localDecks: List<Deck>,
    ): List<io.github.frxdwashere.knowly.core.model.Question> {
        val session = requireAccess(CloudFeature.COMPETITION)
        if (!duel.isMyTurn(session.accountId)) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        return duelTransport().duelQuestions(
            session.accountId, duel, localDecks, session.accessToken,
        )
    }

    suspend fun league(): List<LeagueEntry> {
        val session = requireAccess(CloudFeature.COMPETITION)
        return transport.league(session.accountId, session.accessToken)
    }

    /**
     * Sync my weekly league XP (web `syncWeeklyXp`, Track Y):
     * compute this Monday week's total from local [history]
     * (preferring the [accumulator] entry when present), read
     * the stored row, and upsert the max — a device with a
     * smaller local total never lowers the stored row.
     *
     * Privacy opt-in is structural: without
     * [PrivacySettings.leagueVisible] nothing is written and the
     * existing row (if any) comes back as
     * [LeagueSyncResult.OptedOut], so standings render without
     * XP leaving the device. Demo/local/signed-out throw before
     * any transport request, like every social call.
     */
    suspend fun syncWeeklyXp(
        history: List<LeagueHistoryEntry>,
        weekStart: String = leagueWeekStartKey(),
        accumulator: Map<String, Int>? = null,
        privacy: PrivacySettings = PrivacySettings.PrivateByDefault,
    ): LeagueSyncResult {
        val session = requireAccess(CloudFeature.COMPETITION)
        val existing = transport.myLeagueEntry(
            session.accountId, weekStart, session.accessToken,
        )
        if (!privacy.leagueVisible) {
            return LeagueSyncResult.OptedOut(existing)
        }
        val localXp = resolveWeeklyXp(accumulator, history, weekStart)
        val best = maxOf(existing?.xp ?: 0, localXp)
        val entry = transport.upsertLeagueEntry(
            session.accountId, weekStart, best, session.accessToken,
        )
        return LeagueSyncResult.Synced(entry)
    }

    /**
     * Log one activity-feed event (web `logActivityEvent`).
     * Returns false without any transport request when activity
     * sharing is opted out ([PrivacySettings
     * .activityVisibleToFriends] off — the private default);
     * callers treat feed logging as non-fatal either way.
     */
    suspend fun logActivityEvent(
        event: NewActivityEvent,
        privacy: PrivacySettings = PrivacySettings.PrivateByDefault,
    ): Boolean {
        val session = requireAccess(CloudFeature.SOCIAL)
        if (!privacy.activityVisibleToFriends) return false
        transport.logActivityEvent(
            session.accountId, event, session.accessToken,
        )
        return true
    }

    suspend fun activity(): List<ActivityItem> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.activity(session.accountId, session.accessToken)
    }

    /** One feed page; pass the oldest loaded item's time as
     * [beforeEpochMs] for the next page (web load-more). */
    suspend fun activityPage(
        limit: Int = ACTIVITY_PAGE_SIZE,
        beforeEpochMs: Long? = null,
    ): List<ActivityItem> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.activityPage(
            session.accountId, session.accessToken,
            limit, beforeEpochMs,
        )
    }

    /** Delete one of my own feed entries. */
    suspend fun deleteActivityEvent(eventId: String) {
        val session = requireAccess(CloudFeature.SOCIAL)
        transport.deleteActivityEvent(
            session.accountId, eventId, session.accessToken,
        )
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

    // -- Public profile + library (Track Z) --

    /**
     * Another user's profile card data. Throws
     * [SocialFailure.PROFILE_NOT_AVAILABLE] when the server will
     * not show it (private/stranger/blocked/no row — RLS makes
     * these indistinguishable, and the UI copy says exactly
     * that). Never returns a placeholder.
     */
    suspend fun publicProfile(target: AccountId): SocialProfile {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.profileById(
            session.accountId, target, session.accessToken,
        ) ?: throw SocialException(
            SocialFailure.PROFILE_NOT_AVAILABLE,
        )
    }

    /** A user's published decks (metadata only, newest first). */
    suspend fun profileDecks(owner: AccountId): List<PublishedDeck> {
        val session = requireAccess(CloudFeature.SOCIAL)
        return transport.publishedDecks(
            session.accountId, owner, session.accessToken,
        )
    }

    /**
     * Everything the profile panel needs in one load: fresh
     * profile row, published decks, and the latest genuinely
     * known activity event for this user (from the friends feed;
     * null when none is visible — activity is never invented).
     * A deck-list or feed failure degrades that section only;
     * a hidden profile fails the whole load honestly.
     */
    suspend fun loadPublicProfile(
        target: AccountId,
    ): PublicProfileBundle {
        val session = requireAccess(CloudFeature.SOCIAL)
        val profile = transport.profileById(
            session.accountId, target, session.accessToken,
        ) ?: throw SocialException(
            SocialFailure.PROFILE_NOT_AVAILABLE,
        )
        val decks = try {
            transport.publishedDecks(
                session.accountId, target, session.accessToken,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val recent = try {
            transport.activity(session.accountId, session.accessToken)
                .filter { it.actor.accountId == target }
                .maxByOrNull { it.atEpochMs }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        return PublicProfileBundle(
            profile = profile,
            decks = decks,
            decksFailed = decks == null,
            recentActivity = recent,
        )
    }

    /**
     * Remix a published deck into an importable copy (web
     * `remixDeck`): fetch the payload row, build the attribution
     * copy with fresh question ids, and return it as a
     * [SharedResource] for the shell's existing shared-deck
     * importer — nothing is added to the library until that
     * importer confirms. The remix-count bump is best-effort and
     * never fails the copy. Unknown/unpublished =
     * [SocialFailure.PUBLISHED_DECK_NOT_FOUND]; unparseable
     * payload = [SocialFailure.DECK_DAMAGED].
     */
    suspend fun remixPublishedDeck(
        publishedId: String,
        owner: SocialProfile? = null,
    ): SharedResource {
        val session = requireAccess(CloudFeature.SOCIAL)
        val deck = transport.publishedDeck(
            session.accountId, publishedId, session.accessToken,
        ) ?: throw SocialException(
            SocialFailure.PUBLISHED_DECK_NOT_FOUND,
        )
        // Owner label: caller's known profile first, else a
        // best-effort row read (strangers are RLS-hidden, so a
        // missing label is normal — web falls back to "(remix)").
        val ownerProfile = owner?.takeIf {
            it.accountId == deck.ownerId
        } ?: try {
            transport.profileById(
                session.accountId, deck.ownerId, session.accessToken,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val resource = buildRemixResource(
            deck, remixOwnerLabel(ownerProfile),
        ) ?: throw SocialException(SocialFailure.DECK_DAMAGED)
        try {
            transport.incrementRemixCount(
                deck.id, session.accessToken,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort only: the copy already exists.
        }
        return resource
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
        allowedEmails: List<String> = emptyList(),
    ): ShareLink {
        val session = requireAccess(CloudFeature.SHARE_WRITE)
        return transport.createShareLink(
            session.accountId, resourceType, resourceId, title,
            session.accessToken,
            payloadJson = payloadJson,
            visibility = visibility,
            expiresAtEpochMs = expiresAtEpochMs,
            allowedEmails = allowedEmails,
        )
    }

    /**
     * Create (or rotate) the share link for a local [deck]
     * (Track Y share-create): the full deck snapshot
     * ([buildDeckShareSnapshot] — every question, flashcards
     * included) is frozen into the payload, upserting on the
     * deck's own resource id like web `saveShareLink`, so
     * re-sharing updates the same link row with a fresh token.
     * [visibility] `restricted` requires 1–50 [allowedEmails];
     * `anyone` clears them. [expiresAtEpochMs] null never
     * expires (web ordinary links); the UI offers 7/30 days.
     * The copyable link is `knowly://share/<token>`
     * ([shareDeepLink]).
     */
    suspend fun createDeckShareLink(
        deck: Deck,
        visibility: String = "anyone",
        allowedEmails: List<String> = emptyList(),
        expiresAtEpochMs: Long? = null,
    ): ShareLink = createShareLink(
        resourceType = "deck",
        resourceId = deck.id.value,
        title = deck.title,
        payloadJson = buildDeckShareSnapshot(deck).toString(),
        visibility = visibility,
        expiresAtEpochMs = expiresAtEpochMs,
        allowedEmails = allowedEmails,
    )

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
