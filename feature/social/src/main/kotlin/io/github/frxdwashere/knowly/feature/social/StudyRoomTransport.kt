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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Study-room REST transport (Track AB). Separate interface from
 * [SocialTransport] so the study-room surface owns its contract;
 * [SupabaseSocialTransport] and [FakeSocialTransport] delegate
 * here, exactly like live rooms (Track R).
 *
 * Joining is the `join_study_room_by_code` RPC — the one join RPC
 * Android may call: its identity check was verified by the
 * 2026-12-27 anon probe (anon/mismatched `p_user_id` raises
 * "cannot join a room as another user"), and Android only ever
 * sends its own session id. Everything else is plain table writes
 * mirroring web `study-rooms.ts`, guarded client-side by the
 * study-room-logic rules and server-side by RLS + guarded PATCH
 * filters. Conflicts throw [SocialFailure.CONFLICT] /
 * [SocialFailure.ROOM_LOCKED], non-members
 * [SocialFailure.NOT_MEMBER]; nothing is faked.
 */
interface StudyRoomTransport {
    /** Open rooms, newest first (web `listOpenRooms`; RLS browse). */
    suspend fun openStudyRooms(
        me: AccountId, accessToken: String,
    ): List<StudyRoom>

    /** One room by id; throws NOT_MEMBER when RLS hides it/absent. */
    suspend fun studyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoom

    /** Members in join order (web `listStudyRoomMembers`). */
    suspend fun studyRoomMembers(
        me: AccountId, roomId: String, accessToken: String,
    ): List<StudyRoomMember>

    /**
     * Create a room as host (web `createStudyRoom`): insert the
     * room row, retrying the 6-char code on collision, then the
     * host's member row. No focus block runs until [startStudyFocus].
     */
    suspend fun createStudyRoom(
        me: AccountId,
        title: String,
        focusMinutes: Int,
        displayName: String,
        accessToken: String,
    ): StudyRoom

    /**
     * Join by 6-char code via the RPC (web `joinStudyRoomByCode`;
     * idempotent re-join). Unknown code = INVALID_INVITE, a full
     * room (30) = CONFLICT.
     */
    suspend fun joinStudyRoomByCode(
        me: AccountId,
        code: String,
        displayName: String,
        accessToken: String,
    ): StudyRoom

    /**
     * Leave (web `leaveStudyRoom`): delete my member row; a leaving
     * host hands hosting to the longest-present remaining member,
     * and the room only closes when the last member leaves — that
     * close carries a [StudyRoomRecap] for the activity feed.
     */
    suspend fun leaveStudyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoomExit

    /** Host closes the room (web `closeStudyRoom`); recap attached. */
    suspend fun closeStudyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoomExit

    /**
     * Take over hosting from an away/crashed host (web
     * `claimStudyRoomHost`, Item 75). Only the longest-present
     * member still here may claim, and only while the host's
     * heartbeat is stale (or the host has no member row).
     */
    suspend fun claimStudyRoomHost(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoom

    /**
     * Host starts/restarts the shared focus cycles (web
     * `startFocus`): stamps `focus_started_at = now`; every member
     * derives the same countdown from it.
     */
    suspend fun startStudyFocus(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoom

    /** Refresh my `last_seen` while inside the room (60s cadence). */
    suspend fun heartbeatStudyRoom(
        me: AccountId, roomId: String, accessToken: String,
    )

    /**
     * Set what I am studying (web `updateMyStudying`, ≤ 200 chars);
     * also refreshes my heartbeat so I do not look away.
     */
    suspend fun updateMyStudying(
        me: AccountId,
        roomId: String,
        studying: String,
        accessToken: String,
    ): StudyRoomMember
}

/**
 * Outcome of leaving/closing: the room as it now stands, plus the
 * recap when this exit closed the room (null otherwise). The
 * repository logs the recap to the activity feed best-effort,
 * subject to the activity privacy opt-in (web parity).
 */
data class StudyRoomExit(
    val room: StudyRoom,
    val recap: StudyRoomRecap? = null,
)

/** Display-name fallback web uses when no name is set. */
internal fun studyDisplayName(displayName: String): String =
    displayName.trim().ifEmpty { "Player" }

/** In-memory study rooms for tests/previews; mirrors RLS scoping. */
class FakeStudyRoomTransport(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val codeGenerator: () -> String = { LiveRoomCodes.generate() },
) : StudyRoomTransport {

    var requestCount: Int = 0
        private set

    private val roomMap = linkedMapOf<String, StudyRoom>()
    private val memberMap = linkedMapOf<String, MutableList<StudyRoomMember>>()
    private var sequence = 0

    fun seedStudyRoom(room: StudyRoom, members: List<StudyRoomMember>) {
        roomMap[room.id] = room.copy(
            memberIds = members.map { it.userId },
        )
        memberMap[room.id] = members.toMutableList()
    }

    private fun roomOrThrow(roomId: String): StudyRoom =
        roomMap[roomId] ?: throw SocialException(SocialFailure.NOT_MEMBER)

    private fun membersOf(roomId: String): List<StudyRoomMember> =
        memberMap[roomId].orEmpty().sortedBy { it.joinedAtEpochMs }

    private fun requireMember(me: AccountId, roomId: String) {
        if (membersOf(roomId).none { it.userId == me }) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
    }

    private fun syncMemberIds(roomId: String): StudyRoom {
        val room = roomOrThrow(roomId).copy(
            memberIds = membersOf(roomId).map { it.userId },
        )
        roomMap[roomId] = room
        return room
    }

    override suspend fun openStudyRooms(
        me: AccountId, accessToken: String,
    ): List<StudyRoom> {
        requestCount++
        return sortOpenStudyRooms(
            roomMap.values.filter { it.isOpen },
        )
    }

    override suspend fun studyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoom {
        requestCount++
        return roomOrThrow(roomId)
    }

    override suspend fun studyRoomMembers(
        me: AccountId, roomId: String, accessToken: String,
    ): List<StudyRoomMember> {
        requestCount++
        roomOrThrow(roomId)
        requireMember(me, roomId)
        return membersOf(roomId)
    }

    override suspend fun createStudyRoom(
        me: AccountId,
        title: String,
        focusMinutes: Int,
        displayName: String,
        accessToken: String,
    ): StudyRoom {
        requestCount++
        val validTitle = validateStudyRoomTitle(title)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        val validFocus = validateFocusMinutes(focusMinutes)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        repeat(MAX_CODE_ATTEMPTS) {
            val code = codeGenerator()
            if (roomMap.values.any { it.code == code }) return@repeat
            sequence++
            val now = clock()
            val room = StudyRoom(
                id = "fake-study-room-$sequence",
                title = validTitle,
                kind = RoomKind.STUDY,
                hostId = me,
                memberIds = listOf(me),
                code = code,
                focusMinutes = validFocus,
                status = StudyRoomStatus.OPEN,
                statusWire = "open",
                createdAtEpochMs = now,
            )
            roomMap[room.id] = room
            memberMap[room.id] = mutableListOf(
                StudyRoomMember(
                    roomId = room.id,
                    userId = me,
                    displayName = studyDisplayName(displayName),
                    joinedAtEpochMs = now,
                    lastSeenEpochMs = now,
                ),
            )
            return room
        }
        throw SocialException(SocialFailure.UNKNOWN)
    }

    override suspend fun joinStudyRoomByCode(
        me: AccountId,
        code: String,
        displayName: String,
        accessToken: String,
    ): StudyRoom {
        requestCount++
        val normalized = LiveRoomCodes.normalize(code)
        val room = roomMap.values.firstOrNull {
            it.code == normalized && it.isOpen
        } ?: throw SocialException(SocialFailure.INVALID_INVITE)
        val members = memberMap.getOrPut(room.id) { mutableListOf() }
        if (members.none { it.userId == me }) {
            if (members.size >= STUDY_ROOM_MEMBER_CAP) {
                throw SocialException(SocialFailure.CONFLICT)
            }
            val now = clock()
            members += StudyRoomMember(
                roomId = room.id,
                userId = me,
                displayName = studyDisplayName(displayName),
                joinedAtEpochMs = now,
                lastSeenEpochMs = now,
            )
        }
        return syncMemberIds(room.id)
    }

    override suspend fun leaveStudyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoomExit {
        requestCount++
        val room = roomOrThrow(roomId)
        requireMember(me, roomId)
        val before = membersOf(roomId)
        memberMap[roomId] =
            before.filter { it.userId != me }.toMutableList()
        if (!room.isOpen) return StudyRoomExit(syncMemberIds(roomId))
        val remaining = membersOf(roomId)
        if (room.hostId != me) {
            return StudyRoomExit(syncMemberIds(roomId))
        }
        val nextHost = pickNextStudyHost(remaining, me, clock())
        if (nextHost == null) {
            // Last member out: close + recap (web parity).
            val closed = room.copy(
                status = StudyRoomStatus.CLOSED,
                statusWire = "closed",
                memberIds = emptyList(),
            )
            roomMap[roomId] = closed
            return StudyRoomExit(
                room = closed,
                recap = buildStudyRoomRecap(room, remaining, clock()),
            )
        }
        roomMap[roomId] = room.copy(hostId = nextHost.userId)
        return StudyRoomExit(syncMemberIds(roomId))
    }

    override suspend fun closeStudyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoomExit {
        requestCount++
        val room = roomOrThrow(roomId)
        if (room.hostId != me) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        val members = membersOf(roomId)
        val closed = room.copy(
            status = StudyRoomStatus.CLOSED,
            statusWire = "closed",
        )
        roomMap[roomId] = closed
        return StudyRoomExit(
            room = syncMemberIds(roomId),
            recap = buildStudyRoomRecap(room, members, clock()),
        )
    }

    override suspend fun claimStudyRoomHost(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoom {
        requestCount++
        val room = roomOrThrow(roomId)
        if (!room.isOpen) throw SocialException(SocialFailure.CONFLICT)
        if (room.hostId == me) return room
        requireMember(me, roomId)
        val members = membersOf(roomId)
        val hostRow = members.firstOrNull { it.userId == room.hostId }
        if (hostRow != null && !hostRow.isAway(clock())) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        if (pickClaimableStudyHost(members, room.hostId, clock()) != me) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        val claimed = room.copy(hostId = me)
        roomMap[roomId] = claimed
        return syncMemberIds(roomId)
    }

    override suspend fun startStudyFocus(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoom {
        requestCount++
        val room = roomOrThrow(roomId)
        if (room.hostId != me) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        if (!room.isOpen) throw SocialException(SocialFailure.CONFLICT)
        val started = room.copy(focusStartedAtEpochMs = clock())
        roomMap[roomId] = started
        return syncMemberIds(roomId)
    }

    override suspend fun heartbeatStudyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ) {
        requestCount++
        roomOrThrow(roomId)
        val members = memberMap[roomId]
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        val index = members.indexOfFirst { it.userId == me }
        if (index < 0) throw SocialException(SocialFailure.NOT_MEMBER)
        members[index] = members[index].copy(lastSeenEpochMs = clock())
    }

    override suspend fun updateMyStudying(
        me: AccountId,
        roomId: String,
        studying: String,
        accessToken: String,
    ): StudyRoomMember {
        requestCount++
        val valid = validateStudyingText(studying)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        roomOrThrow(roomId)
        val members = memberMap[roomId]
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        val index = members.indexOfFirst { it.userId == me }
        if (index < 0) throw SocialException(SocialFailure.NOT_MEMBER)
        val updated = members[index].copy(
            studying = valid,
            lastSeenEpochMs = clock(),
        )
        members[index] = updated
        return updated
    }

    companion object {
        const val MAX_CODE_ATTEMPTS: Int = 5
    }
}

/**
 * Real Supabase PostgREST study-room transport. Column names from
 * web `1f31f7c` types (`study_rooms`: id/code/host_id/title/
 * focus_minutes/focus_started_at/status/created_at/updated_at;
 * `study_room_members`: room_id/user_id/display_name/studying/
 * joined_at/last_seen), matching the 2026-12-27 anon-probe subset
 * (study_rooms id/title/host_id/code/status + study_room_members).
 * Errors throw [SocialException]; nothing is faked or swallowed.
 */
class SupabaseStudyRoomTransport(
    private val config: CloudConfig,
    gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
    private val codeGenerator: () -> String = { LiveRoomCodes.generate() },
    private val clock: () -> Long = { System.currentTimeMillis() },
) : StudyRoomTransport {

    init {
        // SOCIAL, not ROOMS: constructed inside
        // SupabaseSocialTransport (see SupabaseLiveRoomTransport).
        NetworkPolicy.requireConstructable(CloudFeature.SOCIAL, gates, config)
    }

    private val base = config.projectUrl.trimEnd('/')

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun fail(status: Int, body: String = ""): Nothing =
        throw SocialException(
            when {
                status == 401 || status == 403 -> SocialFailure.BLOCKED
                status == 429 -> SocialFailure.RATE_LIMITED
                // Unique-violation on the room code: caller retries.
                body.contains("23505") -> SocialFailure.INVALID_INVITE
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
        if (!response.isSuccess) fail(response.status, response.body)
        return Json.parseToJsonElement(response.body) as? JsonArray
            ?: JsonArray(emptyList())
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
        if (!response.isSuccess) fail(response.status, response.body)
        return response.body
    }

    private suspend fun patch(
        path: String,
        body: String,
        accessToken: String,
    ): JsonArray {
        val response = http.execute(
            HttpRequest(
                method = "PATCH",
                url = "$base$path",
                headers = supabaseHeaders(
                    config, accessToken,
                    mapOf("Prefer" to "return=representation"),
                ),
                body = body,
            ),
        )
        if (!response.isSuccess) fail(response.status, response.body)
        return Json.parseToJsonElement(response.body) as? JsonArray
            ?: JsonArray(emptyList())
    }

    private suspend fun delete(path: String, accessToken: String) {
        val response = http.execute(
            HttpRequest(
                method = "DELETE",
                url = "$base$path",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!response.isSuccess) fail(response.status, response.body)
    }

    private fun nowIso(): String =
        java.time.Instant.ofEpochMilli(clock()).toString()

    private fun str(row: JsonObject, key: String): String? =
        (row[key] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull }
            ?.content

    private fun epochMs(value: String?): Long = value?.let {
        runCatching {
            java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()
        }.getOrNull() ?: runCatching {
            java.time.Instant.parse(it).toEpochMilli()
        }.getOrNull()
    } ?: 0L

    internal fun roomFromRow(
        row: JsonObject,
        memberIds: List<AccountId> = emptyList(),
    ): StudyRoom {
        val statusWire = str(row, "status").orEmpty()
        return StudyRoom(
            id = str(row, "id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
            title = str(row, "title").orEmpty(),
            kind = RoomKind.STUDY,
            hostId = AccountId(
                str(row, "host_id")
                    ?: throw SocialException(SocialFailure.UNKNOWN),
            ),
            memberIds = memberIds,
            // Web rooms are browse-open, not invite-only; the code
            // is a join shortcut, not a secrecy boundary.
            inviteOnly = false,
            locked = statusWire == "closed",
            code = str(row, "code").orEmpty(),
            focusMinutes = str(row, "focus_minutes")?.toIntOrNull() ?: 25,
            focusStartedAtEpochMs =
                epochMs(str(row, "focus_started_at")).takeIf { it > 0 },
            status = StudyRoomStatus.fromWire(statusWire),
            statusWire = statusWire,
            createdAtEpochMs = epochMs(str(row, "created_at")),
        )
    }

    private fun memberFromRow(row: JsonObject): StudyRoomMember =
        StudyRoomMember(
            roomId = str(row, "room_id").orEmpty(),
            userId = AccountId(
                str(row, "user_id")
                    ?: throw SocialException(SocialFailure.UNKNOWN),
            ),
            displayName = str(row, "display_name").orEmpty(),
            studying = str(row, "studying").orEmpty(),
            joinedAtEpochMs = epochMs(str(row, "joined_at")),
            lastSeenEpochMs = epochMs(str(row, "last_seen")),
        )

    override suspend fun openStudyRooms(
        me: AccountId, accessToken: String,
    ): List<StudyRoom> {
        val rooms = get(
            "/rest/v1/study_rooms?select=*&status=eq.open" +
                "&order=created_at.desc",
            accessToken,
        ).map { roomFromRow(it.jsonObject) }
        return sortOpenStudyRooms(rooms)
    }

    override suspend fun studyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoom {
        val rows = get(
            "/rest/v1/study_rooms?select=*&id=eq.${enc(roomId)}",
            accessToken,
        )
        // Empty = absent or RLS-hidden; indistinguishable by design.
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        return roomFromRow(row)
    }

    override suspend fun studyRoomMembers(
        me: AccountId, roomId: String, accessToken: String,
    ): List<StudyRoomMember> =
        get(
            "/rest/v1/study_room_members?select=*&room_id=eq." +
                "${enc(roomId)}&order=joined_at.asc",
            accessToken,
        ).map { memberFromRow(it.jsonObject) }

    override suspend fun createStudyRoom(
        me: AccountId,
        title: String,
        focusMinutes: Int,
        displayName: String,
        accessToken: String,
    ): StudyRoom {
        val validTitle = validateStudyRoomTitle(title)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        val validFocus = validateFocusMinutes(focusMinutes)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        var lastCollision: SocialException? = null
        repeat(FakeStudyRoomTransport.MAX_CODE_ATTEMPTS) {
            val code = codeGenerator()
            val room = try {
                val body = post(
                    "/rest/v1/study_rooms",
                    buildJsonObject {
                        put("code", code)
                        put("host_id", me.value)
                        put("title", validTitle)
                        put("focus_minutes", validFocus)
                    }.toString(),
                    accessToken,
                )
                val row = (Json.parseToJsonElement(body) as? JsonArray)
                    ?.firstOrNull()?.jsonObject
                    ?: throw SocialException(SocialFailure.UNKNOWN)
                roomFromRow(row, memberIds = listOf(me))
            } catch (collision: SocialException) {
                if (collision.failure != SocialFailure.INVALID_INVITE) {
                    throw collision
                }
                lastCollision = collision
                return@repeat // code collision — retry (web parity)
            }
            // Host is the first member row (web createStudyRoom).
            // If this fails the room exists but the host is not in
            // it; surface it, never report a clean creation.
            post(
                "/rest/v1/study_room_members",
                buildJsonObject {
                    put("room_id", room.id)
                    put("user_id", me.value)
                    put("display_name", studyDisplayName(displayName))
                }.toString(),
                accessToken,
            )
            return room
        }
        throw lastCollision ?: SocialException(SocialFailure.UNKNOWN)
    }

    override suspend fun joinStudyRoomByCode(
        me: AccountId,
        code: String,
        displayName: String,
        accessToken: String,
    ): StudyRoom {
        // Live RPC signature (probed 2026-12-27):
        // join_study_room_by_code(p_code, p_display_name, p_user_id).
        // The server rejects joining as another user, so sending
        // our own session id is safe; identity comes from the JWT.
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base/rest/v1/rpc/join_study_room_by_code",
                headers = supabaseHeaders(config, accessToken),
                body = buildJsonObject {
                    put("p_code", LiveRoomCodes.normalize(code))
                    put("p_display_name", studyDisplayName(displayName))
                    put("p_user_id", me.value)
                }.toString(),
            ),
        )
        if (!response.isSuccess) {
            // Web error mapping: not-found and full are distinct,
            // honest answers; everything else stays generic.
            val message = response.body.lowercase()
            throw SocialException(
                when {
                    message.contains("room not found") ->
                        SocialFailure.INVALID_INVITE
                    message.contains("full") -> SocialFailure.CONFLICT
                    response.status == 401 || response.status == 403 ->
                        SocialFailure.BLOCKED
                    response.status == 429 -> SocialFailure.RATE_LIMITED
                    else -> SocialFailure.UNKNOWN
                },
            )
        }
        val element = Json.parseToJsonElement(response.body)
        val row = (element as? JsonArray)?.firstOrNull()?.jsonObject
            ?: element as? JsonObject
            ?: throw SocialException(SocialFailure.INVALID_INVITE)
        return roomFromRow(row, memberIds = listOf(me))
    }

    // -- Guarded PATCHes mirroring web study-rooms.ts. Filters pin
    // host/status so a stale client cannot double-close or steal
    // hosting; an empty representation means the guard failed
    // (conflict or RLS) and is surfaced, never reported as success.

    private suspend fun patchRoom(
        roomId: String,
        guard: String,
        body: JsonObject,
        accessToken: String,
    ): StudyRoom {
        val rows = patch(
            "/rest/v1/study_rooms?id=eq.${enc(roomId)}$guard",
            body.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.ROOM_LOCKED)
        return roomFromRow(row)
    }

    override suspend fun leaveStudyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoomExit {
        val room = studyRoom(me, roomId, accessToken)
        val members = studyRoomMembers(me, roomId, accessToken)
        delete(
            "/rest/v1/study_room_members?room_id=eq.${enc(roomId)}" +
                "&user_id=eq.${enc(me.value)}",
            accessToken,
        )
        if (!room.isOpen) return StudyRoomExit(room)
        val remaining = members.filter { it.userId != me }
        if (room.hostId != me) return StudyRoomExit(room)
        val nextHost = pickNextStudyHost(remaining, me, clock())
        if (nextHost == null) {
            // Last member out: close + recap. I have already left;
            // if the close patch fails the error surfaces honestly
            // (web parity: two writes, no client transaction).
            val closed = patchRoom(
                roomId,
                "&host_id=eq.${enc(me.value)}&status=eq.open",
                buildJsonObject { put("status", "closed") },
                accessToken,
            )
            return StudyRoomExit(
                room = closed,
                recap = buildStudyRoomRecap(room, remaining, clock()),
            )
        }
        val handed = patchRoom(
            roomId,
            "&host_id=eq.${enc(me.value)}&status=eq.open",
            buildJsonObject { put("host_id", nextHost.userId.value) },
            accessToken,
        )
        return StudyRoomExit(handed)
    }

    override suspend fun closeStudyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoomExit {
        val room = studyRoom(me, roomId, accessToken)
        if (room.hostId != me) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        val members = runCatching {
            studyRoomMembers(me, roomId, accessToken)
        }.getOrDefault(emptyList())
        val closed = patchRoom(
            roomId,
            "&host_id=eq.${enc(me.value)}",
            buildJsonObject { put("status", "closed") },
            accessToken,
        )
        return StudyRoomExit(
            room = closed,
            recap = buildStudyRoomRecap(room, members, clock()),
        )
    }

    override suspend fun claimStudyRoomHost(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoom {
        val room = studyRoom(me, roomId, accessToken)
        if (!room.isOpen) throw SocialException(SocialFailure.CONFLICT)
        if (room.hostId == me) return room
        val members = studyRoomMembers(me, roomId, accessToken)
        val hostRow = members.firstOrNull { it.userId == room.hostId }
        if (hostRow != null && !hostRow.isAway(clock())) {
            throw SocialException(SocialFailure.CONFLICT)
        }
        if (pickClaimableStudyHost(members, room.hostId, clock()) != me) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        // Guarded on the old host id: two claimants cannot both
        // win. The loser gets ROOM_LOCKED and re-reads the room.
        return patchRoom(
            roomId,
            "&host_id=eq.${enc(room.hostId.value)}&status=eq.open",
            buildJsonObject { put("host_id", me.value) },
            accessToken,
        )
    }

    override suspend fun startStudyFocus(
        me: AccountId, roomId: String, accessToken: String,
    ): StudyRoom {
        val room = studyRoom(me, roomId, accessToken)
        if (room.hostId != me) {
            throw SocialException(SocialFailure.BLOCKED)
        }
        if (!room.isOpen) throw SocialException(SocialFailure.CONFLICT)
        return patchRoom(
            roomId,
            "&host_id=eq.${enc(me.value)}&status=eq.open",
            buildJsonObject { put("focus_started_at", nowIso()) },
            accessToken,
        )
    }

    override suspend fun heartbeatStudyRoom(
        me: AccountId, roomId: String, accessToken: String,
    ) {
        val rows = patch(
            "/rest/v1/study_room_members?room_id=eq.${enc(roomId)}" +
                "&user_id=eq.${enc(me.value)}",
            buildJsonObject { put("last_seen", nowIso()) }.toString(),
            accessToken,
        )
        if (rows.isEmpty()) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
    }

    override suspend fun updateMyStudying(
        me: AccountId,
        roomId: String,
        studying: String,
        accessToken: String,
    ): StudyRoomMember {
        val valid = validateStudyingText(studying)
            ?: throw SocialException(SocialFailure.UNKNOWN)
        val rows = patch(
            "/rest/v1/study_room_members?room_id=eq.${enc(roomId)}" +
                "&user_id=eq.${enc(me.value)}",
            buildJsonObject {
                put("studying", valid)
                put("last_seen", nowIso())
            }.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        return memberFromRow(row)
    }
}
