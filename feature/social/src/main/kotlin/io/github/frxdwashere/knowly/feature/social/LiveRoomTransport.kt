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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Live-room REST transport (Track R). Separate interface from
 * [SocialTransport] so the live-room surface owns its contract;
 * [SupabaseSocialTransport] and [FakeSocialTransport] delegate here.
 *
 * HARD RULE: no `join_live_room_by_code` call anywhere in this file
 * (or Android at all) until the RPC's identity-check ordering is
 * verified server-side — docs/BACKEND-CONTRACT-GAPS.md §4. Reads are
 * participant-scoped by RLS (host + players); creation inserts the
 * room row plus the host's player row, exactly like web
 * `rooms.ts createRoom`, retrying the 6-char code on collision.
 */
interface LiveRoomTransport {
    /** Rooms I host or play in, newest first (RLS-scoped). */
    suspend fun liveRooms(me: AccountId, accessToken: String): List<LiveRoom>

    /** One room by id; throws NOT_MEMBER when RLS hides it/absent. */
    suspend fun liveRoom(
        me: AccountId,
        roomId: String,
        accessToken: String,
    ): LiveRoom

    /** Players in join order (web `listRoomPlayers`). */
    suspend fun liveRoomPlayers(
        me: AccountId,
        roomId: String,
        accessToken: String,
    ): List<LiveRoomPlayer>

    /**
     * Create a room as host. [deckSnapshotId] is the share-link
     * token holding the deck snapshot (web `live-snapshot.ts`); the
     * caller must supply a real snapshot — a room pointing at no
     * deck would be unplayable, so blank is refused, never faked.
     */
    suspend fun createLiveRoom(
        me: AccountId,
        deckSnapshotId: String,
        deckTitle: String,
        questionCount: Int,
        seed: String,
        displayName: String,
        accessToken: String,
    ): LiveRoom
}

/** In-memory live rooms for tests/previews; mirrors RLS scoping. */
class FakeLiveRoomTransport(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val codeGenerator: () -> String = { LiveRoomCodes.generate() },
) : LiveRoomTransport {

    var requestCount: Int = 0
        private set

    private val roomMap = linkedMapOf<String, LiveRoom>()
    private val playerMap = linkedMapOf<String, MutableList<LiveRoomPlayer>>()
    private var sequence = 0

    fun seedLiveRoom(room: LiveRoom, players: List<LiveRoomPlayer>) {
        roomMap[room.id] = room
        playerMap[room.id] = players.toMutableList()
    }

    private fun isParticipant(me: AccountId, room: LiveRoom): Boolean =
        room.hostId == me ||
            playerMap[room.id].orEmpty().any { it.userId == me }

    override suspend fun liveRooms(
        me: AccountId,
        accessToken: String,
    ): List<LiveRoom> {
        requestCount++
        return roomMap.values
            .filter { isParticipant(me, it) }
            .sortedByDescending { it.createdAtEpochMs }
    }

    override suspend fun liveRoom(
        me: AccountId,
        roomId: String,
        accessToken: String,
    ): LiveRoom {
        requestCount++
        val room = roomMap[roomId]
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        if (!isParticipant(me, room)) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
        return room
    }

    override suspend fun liveRoomPlayers(
        me: AccountId,
        roomId: String,
        accessToken: String,
    ): List<LiveRoomPlayer> {
        requestCount++
        liveRoom(me, roomId, accessToken) // participant check (RLS)
        return playerMap[roomId].orEmpty()
            .sortedBy { it.joinedAtEpochMs }
    }

    override suspend fun createLiveRoom(
        me: AccountId,
        deckSnapshotId: String,
        deckTitle: String,
        questionCount: Int,
        seed: String,
        displayName: String,
        accessToken: String,
    ): LiveRoom {
        requestCount++
        require(deckSnapshotId.isNotBlank()) { "deck snapshot required" }
        require(questionCount > 0) { "a room needs at least one question" }
        repeat(MAX_CODE_ATTEMPTS) {
            val code = codeGenerator()
            if (roomMap.values.any { it.code == code }) return@repeat
            sequence++
            val room = LiveRoom(
                id = "fake-live-room-$sequence",
                code = code,
                hostId = me,
                deckTitle = deckTitle,
                questionCount = questionCount,
                currentQuestionIndex = 0,
                status = LiveRoomStatus.LOBBY,
                statusWire = "lobby",
                createdAtEpochMs = clock(),
            )
            roomMap[room.id] = room
            playerMap[room.id] = mutableListOf(
                LiveRoomPlayer(
                    id = "fake-live-player-$sequence",
                    roomId = room.id,
                    userId = me,
                    displayName = displayName,
                    joinedAtEpochMs = clock(),
                ),
            )
            return room
        }
        throw SocialException(SocialFailure.UNKNOWN)
    }

    companion object {
        const val MAX_CODE_ATTEMPTS: Int = 5
    }
}

/**
 * Real Supabase PostgREST live-room transport. Column names from
 * web `1f31f7c` types (`live_rooms`: id/code/host_id/
 * deck_snapshot_id/deck_title/question_count/seed/status/
 * current_question_index/created_at/updated_at/finished_at;
 * `live_room_players`: id/room_id/user_id/display_name/score/
 * correct_count/answers/joined_at/last_seen_at/left_at), matching
 * the 2026-12-27 anon-probe-verified subset. Errors throw
 * [SocialException]; nothing is faked or swallowed.
 */
class SupabaseLiveRoomTransport(
    private val config: CloudConfig,
    gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
    private val codeGenerator: () -> String = { LiveRoomCodes.generate() },
) : LiveRoomTransport {

    init {
        // SOCIAL, not ROOMS: this transport is constructed inside
        // SupabaseSocialTransport, whose constructability contract is
        // SOCIAL — a SOCIAL-open/ROOMS-closed config must not lose
        // the whole social transport. Per-call ROOMS gating lives in
        // SocialRepository.liveRooms()/createLiveRoom().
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

    private fun str(row: JsonObject, key: String): String? =
        row[key]?.jsonPrimitive?.content

    private fun epochMs(value: String?): Long = value?.let {
        runCatching {
            java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli()
        }.getOrNull()
    } ?: 0L

    private fun roomFromRow(row: JsonObject): LiveRoom = LiveRoom(
        id = str(row, "id") ?: throw SocialException(SocialFailure.UNKNOWN),
        code = str(row, "code").orEmpty(),
        hostId = AccountId(
            str(row, "host_id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
        ),
        deckTitle = str(row, "deck_title").orEmpty(),
        questionCount = str(row, "question_count")?.toIntOrNull() ?: 0,
        currentQuestionIndex =
            str(row, "current_question_index")?.toIntOrNull() ?: 0,
        status = LiveRoomStatus.fromWire(str(row, "status")),
        statusWire = str(row, "status").orEmpty(),
        createdAtEpochMs = epochMs(str(row, "created_at")),
        finishedAtEpochMs = epochMs(str(row, "finished_at"))
            .takeIf { it > 0 },
    )

    private fun playerFromRow(row: JsonObject): LiveRoomPlayer =
        LiveRoomPlayer(
            id = str(row, "id").orEmpty(),
            roomId = str(row, "room_id").orEmpty(),
            userId = AccountId(
                str(row, "user_id")
                    ?: throw SocialException(SocialFailure.UNKNOWN),
            ),
            displayName = str(row, "display_name").orEmpty(),
            score = str(row, "score")?.toIntOrNull() ?: 0,
            correctCount = str(row, "correct_count")?.toIntOrNull() ?: 0,
            answeredCount = runCatching {
                row["answers"]?.jsonArray?.size ?: 0
            }.getOrDefault(0),
            joinedAtEpochMs = epochMs(str(row, "joined_at")),
            leftAtEpochMs = epochMs(str(row, "left_at")).takeIf { it > 0 },
        )

    override suspend fun liveRooms(
        me: AccountId,
        accessToken: String,
    ): List<LiveRoom> =
        get(
            "/rest/v1/live_rooms?select=*&order=created_at.desc",
            accessToken,
        ).map { roomFromRow(it.jsonObject) }

    override suspend fun liveRoom(
        me: AccountId,
        roomId: String,
        accessToken: String,
    ): LiveRoom {
        val rows = get(
            "/rest/v1/live_rooms?select=*&id=eq.${enc(roomId)}",
            accessToken,
        )
        // Empty = absent or RLS-hidden; the two are indistinguishable
        // by design, and the UI must not claim which.
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        return roomFromRow(row)
    }

    override suspend fun liveRoomPlayers(
        me: AccountId,
        roomId: String,
        accessToken: String,
    ): List<LiveRoomPlayer> =
        get(
            "/rest/v1/live_room_players?select=*&room_id=eq." +
                "${enc(roomId)}&order=joined_at.asc",
            accessToken,
        ).map { playerFromRow(it.jsonObject) }

    override suspend fun createLiveRoom(
        me: AccountId,
        deckSnapshotId: String,
        deckTitle: String,
        questionCount: Int,
        seed: String,
        displayName: String,
        accessToken: String,
    ): LiveRoom {
        require(deckSnapshotId.isNotBlank()) { "deck snapshot required" }
        require(questionCount > 0) { "a room needs at least one question" }
        var lastCollision: SocialException? = null
        repeat(FakeLiveRoomTransport.MAX_CODE_ATTEMPTS) {
            val code = codeGenerator()
            val room = try {
                val body = post(
                    "/rest/v1/live_rooms",
                    buildJsonObject {
                        put("code", code)
                        put("host_id", me.value)
                        put("deck_snapshot_id", deckSnapshotId)
                        put("deck_title", deckTitle)
                        put("question_count", questionCount)
                        put("seed", seed)
                    }.toString(),
                    accessToken,
                )
                val row = (Json.parseToJsonElement(body) as? JsonArray)
                    ?.firstOrNull()?.jsonObject
                    ?: throw SocialException(SocialFailure.UNKNOWN)
                roomFromRow(row)
            } catch (collision: SocialException) {
                if (collision.failure != SocialFailure.INVALID_INVITE) {
                    throw collision
                }
                lastCollision = collision
                return@repeat // code collision — retry (web parity)
            }
            // Host is the first player row (web createRoom). If this
            // fails the room exists but is unusable; surface it,
            // never report a clean creation.
            post(
                "/rest/v1/live_room_players",
                buildJsonObject {
                    put("room_id", room.id)
                    put("user_id", me.value)
                    put("display_name", displayName)
                }.toString(),
                accessToken,
            )
            return room
        }
        throw lastCollision ?: SocialException(SocialFailure.UNKNOWN)
    }
}
