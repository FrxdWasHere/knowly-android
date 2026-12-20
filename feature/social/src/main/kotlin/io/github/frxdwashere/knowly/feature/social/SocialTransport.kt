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
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Adapter boundary for social data. [FakeSocialTransport] enforces
 * the server-side rules the client depends on (block total across
 * surfaces, friends-only DMs, hidden reporter, invite-only rooms) so
 * UI and repository logic are tested against honest behaviour — but a
 * fake proving rules is not the live server proving them; the SOCIAL/
 * CHAT/RT/ROOM/COMP/MOD harness cases are the gate.
 * [SupabaseSocialTransport] is real REST code, unconstructable until
 * the SOCIAL gate opens.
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

    suspend fun threads(me: AccountId, accessToken: String): List<ChatThread>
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
    ): ChatMessage

    suspend fun rooms(me: AccountId, accessToken: String): List<StudyRoom>
    suspend fun joinRoomByCode(
        me: AccountId,
        code: String,
        accessToken: String,
    ): StudyRoom

    suspend fun duels(me: AccountId, accessToken: String): List<Duel>
    suspend fun league(me: AccountId, accessToken: String): List<LeagueEntry>
    suspend fun activity(me: AccountId, accessToken: String): List<ActivityItem>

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
}

/**
 * In-memory social graph for tests/previews. Seeded explicitly by the
 * caller; the shipped demo never uses a fictional social graph
 * (standing ruling) — demo shows the gated/local state instead.
 */
class FakeSocialTransport(
    private val clock: () -> Long = { System.currentTimeMillis() },
) : SocialTransport {

    var requestCount: Int = 0
        private set

    private val profiles = mutableMapOf<AccountId, SocialProfile>()
    private val friendships = mutableMapOf<Pair<AccountId, AccountId>, FriendshipState>()
    private val blocks = mutableSetOf<Pair<AccountId, AccountId>>()
    private val threadMap = mutableMapOf<String, ChatThread>()
    private val messageMap = mutableMapOf<String, MutableList<ChatMessage>>()
    private val roomMap = mutableMapOf<String, StudyRoom>()
    private val roomCodes = mutableMapOf<String, String>() // code -> roomId
    private val duelList = mutableListOf<Duel>()
    private val leagueList = mutableListOf<LeagueEntry>()
    private val activityList = mutableListOf<ActivityItem>()
    private val reports = mutableListOf<Pair<AccountId, Report>>()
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
        threadMap[thread.id] = thread
        messageMap[thread.id] = messages.toMutableList()
    }

    fun seedRoom(room: StudyRoom, inviteCode: String? = null) {
        roomMap[room.id] = room
        if (inviteCode != null) roomCodes[inviteCode] = room.id
    }

    fun seedDuel(duel: Duel) {
        duelList += duel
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
        return friendships.entries
            .filter { (pair, _) -> pair.first == me }
            .filter { (pair, _) -> !isBlockedEitherWay(me, pair.second) }
            .map { (pair, state) -> Friend(profileOf(pair.second), state) }
    }

    override suspend fun sendFriendRequest(
        me: AccountId,
        target: AccountId,
        accessToken: String,
    ) {
        gate()
        if (me == target) throw SocialException(SocialFailure.SELF_ACTION)
        if (isBlockedEitherWay(me, target)) throw SocialException(SocialFailure.BLOCKED)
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
            friendships.remove(me to requester)
            friendships.remove(requester to me)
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
        blocks.remove(me to target)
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
        return messageMap[threadId].orEmpty()
    }

    override suspend fun sendMessage(
        me: AccountId,
        threadId: String,
        body: String,
        clientMutationId: String,
        accessToken: String,
    ): ChatMessage {
        gate()
        val thread = threadMap[threadId]
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        if (me !in thread.participantIds) throw SocialException(SocialFailure.NOT_MEMBER)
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
        )
        messageMap.getOrPut(threadId) { mutableListOf() } += message
        return message
    }

    override suspend fun rooms(me: AccountId, accessToken: String): List<StudyRoom> {
        gate()
        return roomMap.values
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
        // p_user_id (audit: join-by-code spoofing is a named unknown).
        val roomId = roomCodes[code.trim().uppercase()]
            ?: throw SocialException(SocialFailure.INVALID_INVITE)
        val room = roomMap[roomId] ?: throw SocialException(SocialFailure.INVALID_INVITE)
        if (room.locked) throw SocialException(SocialFailure.ROOM_LOCKED)
        if (room.memberIds.any { it != me && isBlockedEitherWay(me, it) }) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        val joined = room.copy(memberIds = (room.memberIds + me).distinct())
        roomMap[roomId] = joined
        return joined
    }

    override suspend fun duels(me: AccountId, accessToken: String): List<Duel> {
        gate()
        return duelList.filter { !isBlockedEitherWay(me, it.opponent.accountId) }
    }

    override suspend fun league(me: AccountId, accessToken: String): List<LeagueEntry> {
        gate()
        return leagueList
            .filter { it.isMe || !isBlockedEitherWay(me, it.profile.accountId) }
            .sortedBy { it.rank }
    }

    override suspend fun activity(me: AccountId, accessToken: String): List<ActivityItem> {
        gate()
        return activityList.filter { item ->
            item.actor.accountId == me ||
                (!isBlockedEitherWay(me, item.actor.accountId) &&
                    friendships[me to item.actor.accountId] == FriendshipState.ACCEPTED)
        }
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
}

/**
 * Real Supabase PostgREST social transport. Unconstructable until the
 * SOCIAL gate opens with recorded harness evidence (SOCIAL-21/22,
 * CHAT-23…25, MOD-01…08). Endpoint/table names follow the web contract
 * inventory; live RLS/RPC bodies are unproven until the harness
 * passes — the gate encodes exactly that. Realtime joining is NOT
 * implemented here: it needs the REALTIME gate, server-side
 * `realtime.messages` policies, and the supabase-kt spike decision;
 * [channelDescriptor] only vends private-only descriptors.
 */
class SupabaseSocialTransport(
    private val config: CloudConfig,
    gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
) : SocialTransport {

    init {
        NetworkPolicy.requireConstructable(CloudFeature.SOCIAL, gates, config)
    }

    private val base = config.projectUrl.trimEnd('/')

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** Private-only descriptor; joining is a separate gated step. */
    fun channelDescriptor(topic: String): RealtimeChannel = RealtimeChannel(topic)

    private suspend fun get(path: String, accessToken: String): JsonArray {
        val response = http.execute(
            HttpRequest(
                method = "GET",
                url = "$base$path",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!response.isSuccess) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        return Json.parseToJsonElement(response.body) as? JsonArray ?: JsonArray(emptyList())
    }

    private suspend fun post(
        path: String,
        body: String,
        accessToken: String,
    ): String {
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base$path",
                headers = supabaseHeaders(
                    config, accessToken,
                    mapOf("Prefer" to "return=representation"),
                ),
                body = body,
            ),
        )
        when {
            response.isSuccess -> return response.body
            response.status == 429 -> throw SocialException(SocialFailure.RATE_LIMITED)
            response.status == 403 -> throw SocialException(SocialFailure.BLOCKED)
            else -> throw SocialException(SocialFailure.UNKNOWN)
        }
    }

    private fun profileFromRow(row: kotlinx.serialization.json.JsonObject): SocialProfile =
        SocialProfile(
            accountId = AccountId(
                row["id"]?.jsonPrimitive?.content
                    ?: row["user_id"]?.jsonPrimitive?.content
                    ?: throw SocialException(SocialFailure.UNKNOWN),
            ),
            displayName = row["display_name"]?.jsonPrimitive?.content.orEmpty(),
            username = row["username"]?.jsonPrimitive?.content.orEmpty(),
            isPublic = row["is_public"]?.jsonPrimitive?.content?.toBoolean() ?: false,
        )

    override suspend fun friends(me: AccountId, accessToken: String): List<Friend> {
        val rows = get(
            "/rest/v1/friendships?select=*&or=(requester_id.eq.${enc(me.value)}," +
                "addressee_id.eq.${enc(me.value)})",
            accessToken,
        )
        return rows.map { element ->
            val row = element.jsonObject
            val requester = row["requester_id"]?.jsonPrimitive?.content
            val otherId = if (requester == me.value) {
                row["addressee_id"]?.jsonPrimitive?.content
            } else {
                requester
            } ?: throw SocialException(SocialFailure.UNKNOWN)
            val status = row["status"]?.jsonPrimitive?.content
            val state = when {
                status == "accepted" -> FriendshipState.ACCEPTED
                requester == me.value -> FriendshipState.PENDING_OUTGOING
                else -> FriendshipState.PENDING_INCOMING
            }
            Friend(
                profile = SocialProfile(
                    AccountId(otherId),
                    displayName = row["display_name"]?.jsonPrimitive?.content.orEmpty(),
                    username = row["username"]?.jsonPrimitive?.content.orEmpty(),
                ),
                state = state,
            )
        }
    }

    override suspend fun sendFriendRequest(
        me: AccountId,
        target: AccountId,
        accessToken: String,
    ) {
        if (me == target) throw SocialException(SocialFailure.SELF_ACTION)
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
        val response = http.execute(
            HttpRequest(
                method = if (accept) "PATCH" else "DELETE",
                url = "$base/rest/v1/friendships" +
                    "?requester_id=eq.${enc(requester.value)}" +
                    "&addressee_id=eq.${enc(me.value)}",
                headers = supabaseHeaders(config, accessToken),
                body = if (accept) {
                    buildJsonObject { put("status", "accepted") }.toString()
                } else {
                    null
                },
            ),
        )
        if (!response.isSuccess) throw SocialException(SocialFailure.UNKNOWN)
    }

    override suspend fun block(me: AccountId, target: AccountId, accessToken: String) {
        if (me == target) throw SocialException(SocialFailure.SELF_ACTION)
        post(
            "/rest/v1/blocks",
            buildJsonObject {
                put("blocker_id", me.value)
                put("blocked_id", target.value)
            }.toString(),
            accessToken,
        )
    }

    override suspend fun unblock(me: AccountId, target: AccountId, accessToken: String) {
        val response = http.execute(
            HttpRequest(
                method = "DELETE",
                url = "$base/rest/v1/blocks?blocker_id=eq.${enc(me.value)}" +
                    "&blocked_id=eq.${enc(target.value)}",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!response.isSuccess) throw SocialException(SocialFailure.UNKNOWN)
    }

    override suspend fun blockedIds(me: AccountId, accessToken: String): Set<AccountId> {
        val rows = get(
            "/rest/v1/blocks?select=blocked_id&blocker_id=eq.${enc(me.value)}",
            accessToken,
        )
        return rows.mapNotNull {
            it.jsonObject["blocked_id"]?.jsonPrimitive?.content?.let(::AccountId)
        }.toSet()
    }

    override suspend fun threads(me: AccountId, accessToken: String): List<ChatThread> {
        val rows = get("/rest/v1/chat_threads?select=*", accessToken)
        return rows.map { element ->
            val row = element.jsonObject
            ChatThread(
                id = row["id"]?.jsonPrimitive?.content
                    ?: throw SocialException(SocialFailure.UNKNOWN),
                title = row["title"]?.jsonPrimitive?.content.orEmpty(),
                participantIds = emptyList(),
                isGroup = row["is_group"]?.jsonPrimitive?.content?.toBoolean() ?: false,
            )
        }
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
        return rows.map { element ->
            val row = element.jsonObject
            ChatMessage(
                id = row["id"]?.jsonPrimitive?.content
                    ?: throw SocialException(SocialFailure.UNKNOWN),
                threadId = threadId,
                authorId = AccountId(
                    row["author_id"]?.jsonPrimitive?.content
                        ?: throw SocialException(SocialFailure.UNKNOWN),
                ),
                body = row["body"]?.jsonPrimitive?.content.orEmpty(),
                sentAtEpochMs = row["created_at"]?.jsonPrimitive?.content
                    ?.let {
                        runCatching {
                            java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()
                        }.getOrNull()
                    } ?: 0L,
                clientMutationId = row["client_mutation_id"]?.jsonPrimitive?.content,
            )
        }
    }

    override suspend fun sendMessage(
        me: AccountId,
        threadId: String,
        body: String,
        clientMutationId: String,
        accessToken: String,
    ): ChatMessage {
        val responseBody = post(
            "/rest/v1/chat_messages",
            buildJsonObject {
                put("thread_id", threadId)
                put("author_id", me.value)
                put("body", body)
                put("client_mutation_id", clientMutationId)
            }.toString(),
            accessToken,
        )
        val rows = Json.parseToJsonElement(responseBody) as? JsonArray
        val row = rows?.firstOrNull()?.jsonObject
        return ChatMessage(
            id = row?.get("id")?.jsonPrimitive?.content ?: clientMutationId,
            threadId = threadId,
            authorId = me,
            body = body,
            sentAtEpochMs = System.currentTimeMillis(),
            clientMutationId = clientMutationId,
        )
    }

    override suspend fun rooms(me: AccountId, accessToken: String): List<StudyRoom> {
        val rows = get("/rest/v1/study_rooms?select=*", accessToken)
        return rows.map { element ->
            val row = element.jsonObject
            StudyRoom(
                id = row["id"]?.jsonPrimitive?.content
                    ?: throw SocialException(SocialFailure.UNKNOWN),
                title = row["title"]?.jsonPrimitive?.content.orEmpty(),
                kind = RoomKind.STUDY,
                hostId = AccountId(
                    row["host_id"]?.jsonPrimitive?.content ?: me.value,
                ),
                memberIds = emptyList(),
                inviteOnly = row["invite_only"]?.jsonPrimitive?.content
                    ?.toBoolean() ?: true,
                locked = row["locked"]?.jsonPrimitive?.content?.toBoolean() ?: false,
            )
        }
    }

    override suspend fun joinRoomByCode(
        me: AccountId,
        code: String,
        accessToken: String,
    ): StudyRoom {
        // Identity from the JWT only. The web RPC's client-supplied
        // p_user_id is a named spoofing unknown (audit §2.2); Android
        // must not send it — if the live RPC requires it, the harness
        // must prove the server checks it against auth.uid() first.
        val body = post(
            "/rest/v1/rpc/join_study_room_by_code",
            buildJsonObject { put("p_code", code.trim()) }.toString(),
            accessToken,
        )
        val row = (Json.parseToJsonElement(body) as? JsonArray)
            ?.firstOrNull()?.jsonObject
            ?: Json.parseToJsonElement(body).jsonObject
        return StudyRoom(
            id = row["id"]?.jsonPrimitive?.content
                ?: throw SocialException(SocialFailure.INVALID_INVITE),
            title = row["title"]?.jsonPrimitive?.content.orEmpty(),
            kind = RoomKind.STUDY,
            hostId = AccountId(row["host_id"]?.jsonPrimitive?.content ?: me.value),
            memberIds = listOf(me),
        )
    }

    override suspend fun duels(me: AccountId, accessToken: String): List<Duel> {
        val rows = get("/rest/v1/duels?select=*", accessToken)
        return rows.map { element ->
            val row = element.jsonObject
            Duel(
                id = row["id"]?.jsonPrimitive?.content
                    ?: throw SocialException(SocialFailure.UNKNOWN),
                opponent = SocialProfile(
                    AccountId(
                        row["opponent_id"]?.jsonPrimitive?.content
                            ?: throw SocialException(SocialFailure.UNKNOWN),
                    ),
                    displayName = row["opponent_name"]?.jsonPrimitive?.content.orEmpty(),
                    username = "",
                ),
                state = DuelState.ACTIVE,
                casual = true,
                serverVerified = false,
            )
        }
    }

    override suspend fun league(me: AccountId, accessToken: String): List<LeagueEntry> {
        val rows = get("/rest/v1/league_entries?select=*&order=xp.desc", accessToken)
        return rows.mapIndexed { index, element ->
            val row = element.jsonObject
            val profile = profileFromRow(row)
            LeagueEntry(
                profile = profile,
                xp = row["xp"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                rank = index + 1,
                isMe = profile.accountId == me,
            )
        }
    }

    override suspend fun activity(me: AccountId, accessToken: String): List<ActivityItem> {
        val rows = get(
            "/rest/v1/activity_feed?select=*&order=created_at.desc&limit=50",
            accessToken,
        )
        return rows.map { element ->
            val row = element.jsonObject
            ActivityItem(
                id = row["id"]?.jsonPrimitive?.content
                    ?: throw SocialException(SocialFailure.UNKNOWN),
                actor = SocialProfile(
                    AccountId(
                        row["actor_id"]?.jsonPrimitive?.content
                            ?: throw SocialException(SocialFailure.UNKNOWN),
                    ),
                    displayName = row["actor_name"]?.jsonPrimitive?.content.orEmpty(),
                    username = "",
                ),
                kind = ActivityKind.STUDIED,
                summary = row["summary"]?.jsonPrimitive?.content.orEmpty(),
                atEpochMs = 0L,
            )
        }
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
            "/rest/v1/reports",
            buildJsonObject {
                put("reporter_id", me.value)
                put("target_kind", targetKind.name.lowercase())
                put("target_id", targetId)
                put("reason", reason.name.lowercase())
                if (details != null) put("details", details)
            }.toString(),
            accessToken,
        )
        val row = (Json.parseToJsonElement(body) as? JsonArray)
            ?.firstOrNull()?.jsonObject
        return Report(
            id = row?.get("id")?.jsonPrimitive?.content ?: "submitted",
            targetKind = targetKind,
            targetId = targetId,
            reason = reason,
        )
    }

    override suspend fun myReports(me: AccountId, accessToken: String): List<Report> {
        val rows = get(
            "/rest/v1/reports?select=*&reporter_id=eq.${enc(me.value)}",
            accessToken,
        )
        return rows.map { element ->
            val row = element.jsonObject
            Report(
                id = row["id"]?.jsonPrimitive?.content.orEmpty(),
                targetKind = ReportTargetKind.USER,
                targetId = row["target_id"]?.jsonPrimitive?.content.orEmpty(),
                reason = ReportReason.OTHER,
                status = when (row["status"]?.jsonPrimitive?.content) {
                    "in_review" -> ReportStatus.IN_REVIEW
                    "actioned" -> ReportStatus.ACTIONED
                    "dismissed" -> ReportStatus.DISMISSED
                    else -> ReportStatus.RECEIVED
                },
            )
        }
    }

    override suspend fun updatePrivacy(
        me: AccountId,
        settings: PrivacySettings,
        accessToken: String,
    ) {
        val response = http.execute(
            HttpRequest(
                method = "PATCH",
                url = "$base/rest/v1/profiles?id=eq.${enc(me.value)}",
                headers = supabaseHeaders(config, accessToken),
                body = buildJsonObject {
                    put("is_public", settings.profilePublic)
                    put("activity_visible", settings.activityVisibleToFriends)
                    put("presence_visible", settings.presenceVisible)
                }.toString(),
            ),
        )
        if (!response.isSuccess) throw SocialException(SocialFailure.UNKNOWN)
    }

    companion object {
        fun createOrNull(
            config: CloudConfig?,
            gates: FeatureGates,
            http: HttpExecutor = UrlConnectionHttpExecutor(),
        ): SupabaseSocialTransport? {
            if (config == null) return null
            return runCatching { SupabaseSocialTransport(config, gates, http) }.getOrNull()
        }
    }
}
