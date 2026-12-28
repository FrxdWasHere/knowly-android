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
import io.github.frxdwashere.knowly.core.model.Question
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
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

    // -- Gameplay (Track V). No RPC: plain table writes exactly
    // like web rooms.ts, guarded client-side by the room-logic
    // state machine and server-side by RLS + guarded PATCH
    // filters. Conflicts throw ROOM_LOCKED, non-participants
    // NOT_MEMBER; nothing is faked. --

    /** Host starts lobby -> active (needs >= 2 active players). */
    suspend fun startLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom

    /** Host advances; past the last question finishes the room. */
    suspend fun advanceLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom

    /** Host finishes an active room early. */
    suspend fun finishLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom

    /** Leave; host migrates / room finishes per room-logic. */
    suspend fun leaveLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom

    /** Refresh my last_seen_at while inside the room. */
    suspend fun heartbeatLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    )

    /**
     * Submit my answer for the current question, once. Appends to
     * my answers array and updates score/correct_count with
     * [liveScoreAnswer]; a second answer for the same index is a
     * conflict, never a double score.
     */
    suspend fun submitLiveRoomAnswer(
        me: AccountId,
        roomId: String,
        answer: LiveRoomAnswer,
        questionTimeLimitMs: Int,
        accessToken: String,
    ): LiveRoomPlayer

    /**
     * The room's questions from its deck snapshot
     * (`read_shared_resource` on the participant-visible token),
     * selected with the room seed — identical on every client.
     */
    suspend fun liveRoomQuestions(
        me: AccountId, room: LiveRoom, accessToken: String,
    ): List<Question>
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
    private val snapshotQuestions = linkedMapOf<String, List<Question>>()
    private var sequence = 0

    fun seedLiveRoom(room: LiveRoom, players: List<LiveRoomPlayer>) {
        roomMap[room.id] = room
        playerMap[room.id] = players.toMutableList()
    }

    /** Seed the snapshot pool a room's questions derive from. */
    fun seedLiveRoomQuestions(snapshotId: String, questions: List<Question>) {
        snapshotQuestions[snapshotId] = questions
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
                deckSnapshotId = deckSnapshotId,
                seed = seed,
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

    override suspend fun startLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom {
        requestCount++
        val room = liveRoom(me, roomId, accessToken)
        requireLiveStart(room, playerMap[roomId].orEmpty(), me)
        val started = room.copy(
            status = LiveRoomStatus.ACTIVE, statusWire = "active",
            currentQuestionIndex = 0,
        )
        roomMap[roomId] = started
        return started
    }

    override suspend fun advanceLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom {
        requestCount++
        val room = liveRoom(me, roomId, accessToken)
        var target = liveAdvanceTarget(room, me)
        if (target.status == LiveRoomStatus.FINISHED) {
            target = target.copy(finishedAtEpochMs = clock())
        }
        roomMap[roomId] = target
        return target
    }

    override suspend fun finishLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom {
        requestCount++
        val room = liveRoom(me, roomId, accessToken)
        requireLiveFinish(room, me)
        val finished = room.copy(
            status = LiveRoomStatus.FINISHED, statusWire = "finished",
            finishedAtEpochMs = clock(),
        )
        roomMap[roomId] = finished
        return finished
    }

    override suspend fun leaveLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom {
        requestCount++
        val room = liveRoom(me, roomId, accessToken)
        val players = playerMap[roomId].orEmpty()
        var target = liveLeaveTarget(room, players, me)
        playerMap[roomId] = players.map {
            if (it.userId == me) it.copy(leftAtEpochMs = clock()) else it
        }.toMutableList()
        if (target.status == LiveRoomStatus.FINISHED &&
            room.status != LiveRoomStatus.FINISHED
        ) {
            target = target.copy(finishedAtEpochMs = clock())
        }
        roomMap[roomId] = target
        return target
    }

    override suspend fun heartbeatLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ) {
        requestCount++
        liveRoom(me, roomId, accessToken)
        if (playerMap[roomId].orEmpty().none { it.userId == me }) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
    }

    override suspend fun submitLiveRoomAnswer(
        me: AccountId,
        roomId: String,
        answer: LiveRoomAnswer,
        questionTimeLimitMs: Int,
        accessToken: String,
    ): LiveRoomPlayer {
        requestCount++
        val room = liveRoom(me, roomId, accessToken)
        val players = playerMap[roomId].orEmpty()
        val mine = players.firstOrNull { it.userId == me }
        requireLiveAnswer(room, mine, answer)
        val points = liveScoreAnswer(
            answer.correct, answer.timeMs, questionTimeLimitMs,
        )
        val updated = mine!!.copy(
            score = mine.score + points,
            correctCount = mine.correctCount +
                if (answer.correct) 1 else 0,
            answeredCount = mine.answers.size + 1,
            answers = mine.answers + answer,
        )
        playerMap[roomId] = players.map {
            if (it.userId == me) updated else it
        }.toMutableList()
        return updated
    }

    override suspend fun liveRoomQuestions(
        me: AccountId, room: LiveRoom, accessToken: String,
    ): List<Question> {
        requestCount++
        liveRoom(me, room.id, accessToken)
        val pool = snapshotQuestions[room.deckSnapshotId]
            ?: throw SocialException(SocialFailure.UNKNOWN)
        val selected = selectLiveRoomQuestions(
            pool, room.seed, room.questionCount,
        )
        if (selected.isEmpty()) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        return selected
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

    private fun nowIso(): String =
        java.time.Instant.now().toString()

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
        deckSnapshotId = str(row, "deck_snapshot_id").orEmpty(),
        seed = str(row, "seed").orEmpty(),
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
            // Count every recorded answer entry, including a bare
            // {questionIndex} with no correctness yet: it was
            // answered, but parseLiveAnswers drops it from the
            // graded list rather than fabricating correct=false.
            answeredCount = (row["answers"] as? JsonArray)?.size
                ?: parseLiveAnswers(row["answers"]).size,
            answers = parseLiveAnswers(row["answers"]),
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

    // -- Gameplay writes (Track V): guarded PATCHes mirroring web
    // rooms.ts. Filters pin host/status/index so a stale client
    // cannot double-advance or start twice; an empty
    // representation means the guard failed (conflict or RLS) and
    // is surfaced, never reported as success. --

    private suspend fun patchRoom(
        roomId: String,
        guard: String,
        body: JsonObject,
        accessToken: String,
    ): LiveRoom {
        val rows = patch(
            "/rest/v1/live_rooms?id=eq.${enc(roomId)}$guard",
            body.toString(),
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.ROOM_LOCKED)
        return roomFromRow(row)
    }

    override suspend fun startLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom {
        val room = liveRoom(me, roomId, accessToken)
        val players = liveRoomPlayers(me, roomId, accessToken)
        requireLiveStart(room, players, me)
        return patchRoom(
            roomId,
            "&host_id=eq.${enc(me.value)}&status=eq.lobby",
            buildJsonObject {
                put("status", "active")
                put("current_question_index", 0)
            },
            accessToken,
        )
    }

    override suspend fun advanceLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom {
        val room = liveRoom(me, roomId, accessToken)
        val target = liveAdvanceTarget(room, me)
        val body = if (target.status == LiveRoomStatus.FINISHED) {
            buildJsonObject {
                put("status", "finished")
                put("finished_at", nowIso())
            }
        } else {
            buildJsonObject {
                put("current_question_index", target.currentQuestionIndex)
            }
        }
        return patchRoom(
            roomId,
            "&host_id=eq.${enc(me.value)}&status=eq.active" +
                "&current_question_index=eq.${room.currentQuestionIndex}",
            body,
            accessToken,
        )
    }

    override suspend fun finishLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom {
        val room = liveRoom(me, roomId, accessToken)
        requireLiveFinish(room, me)
        return patchRoom(
            roomId,
            "&host_id=eq.${enc(me.value)}&status=eq.active",
            buildJsonObject {
                put("status", "finished")
                put("finished_at", nowIso())
            },
            accessToken,
        )
    }

    override suspend fun leaveLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ): LiveRoom {
        val room = liveRoom(me, roomId, accessToken)
        val players = liveRoomPlayers(me, roomId, accessToken)
        val target = liveLeaveTarget(room, players, me)
        val marked = patch(
            "/rest/v1/live_room_players?room_id=eq.${enc(roomId)}" +
                "&user_id=eq.${enc(me.value)}&left_at=is.null",
            buildJsonObject { put("left_at", nowIso()) }.toString(),
            accessToken,
        )
        if (marked.isEmpty()) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
        if (target.hostId == room.hostId && target.status == room.status) {
            return room
        }
        // I have left; if this patch fails the room keeps the old
        // host/status and the error surfaces honestly (web parity:
        // two writes, no transaction available client-side).
        return patchRoom(
            roomId,
            "&host_id=eq.${enc(room.hostId.value)}",
            buildJsonObject {
                if (target.hostId != room.hostId) {
                    put("host_id", target.hostId.value)
                }
                if (target.status != room.status) {
                    put("status", target.statusWire)
                    if (target.status == LiveRoomStatus.FINISHED) {
                        put("finished_at", nowIso())
                    }
                }
            },
            accessToken,
        )
    }

    override suspend fun heartbeatLiveRoom(
        me: AccountId, roomId: String, accessToken: String,
    ) {
        val rows = patch(
            "/rest/v1/live_room_players?room_id=eq.${enc(roomId)}" +
                "&user_id=eq.${enc(me.value)}",
            buildJsonObject { put("last_seen_at", nowIso()) }.toString(),
            accessToken,
        )
        if (rows.isEmpty()) {
            throw SocialException(SocialFailure.NOT_MEMBER)
        }
    }

    override suspend fun submitLiveRoomAnswer(
        me: AccountId,
        roomId: String,
        answer: LiveRoomAnswer,
        questionTimeLimitMs: Int,
        accessToken: String,
    ): LiveRoomPlayer {
        val room = liveRoom(me, roomId, accessToken)
        val rows = get(
            "/rest/v1/live_room_players?select=*&room_id=eq." +
                "${enc(roomId)}&user_id=eq.${enc(me.value)}",
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        val mine = playerFromRow(row)
        requireLiveAnswer(room, mine, answer)
        val points = liveScoreAnswer(
            answer.correct, answer.timeMs, questionTimeLimitMs,
        )
        // Preserve the stored answers verbatim (unknown fields
        // included) and append; score guard makes a concurrent
        // double-submit lose instead of double-scoring.
        val stored = (row["answers"] as? JsonArray).orEmpty()
        val answersJson = buildJsonArray {
            stored.forEach { add(it) }
            add(
                buildJsonObject {
                    put("questionIndex", answer.questionIndex)
                    put("correct", JsonPrimitive(answer.correct))
                    put("timeMs", answer.timeMs)
                },
            )
        }
        val updated = patch(
            "/rest/v1/live_room_players?id=eq.${enc(mine.id)}" +
                "&user_id=eq.${enc(me.value)}&score=eq.${mine.score}" +
                "&correct_count=eq.${mine.correctCount}",
            buildJsonObject {
                put("answers", answersJson)
                put("score", mine.score + points)
                put(
                    "correct_count",
                    mine.correctCount + if (answer.correct) 1 else 0,
                )
                put("last_seen_at", nowIso())
            }.toString(),
            accessToken,
        )
        val updatedRow = updated.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.ROOM_LOCKED)
        return playerFromRow(updatedRow)
    }

    override suspend fun liveRoomQuestions(
        me: AccountId, room: LiveRoom, accessToken: String,
    ): List<Question> {
        // Re-read the room so the snapshot token/seed/count are
        // the server's, and RLS proves participation first.
        val fresh = liveRoom(me, room.id, accessToken)
        if (fresh.deckSnapshotId.isBlank()) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        val body = post(
            "/rest/v1/rpc/read_shared_resource",
            buildJsonObject {
                put("p_token", fresh.deckSnapshotId)
            }.toString(),
            accessToken,
        )
        val result = runCatching {
            Json.parseToJsonElement(body).jsonObject
        }.getOrNull() ?: throw SocialException(SocialFailure.UNKNOWN)
        val payload = result["payload"] as? JsonObject
            ?: throw SocialException(SocialFailure.UNKNOWN)
        // Web rejects a snapshot whose type disagrees with the row.
        if (str(result, "resourceType") != "deck" ||
            str(payload, "resourceType") != "deck"
        ) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        val selected = selectLiveRoomQuestions(
            parseLiveSnapshotQuestions(payload),
            fresh.seed,
            fresh.questionCount,
        )
        if (selected.isEmpty()) {
            throw SocialException(SocialFailure.UNKNOWN)
        }
        return selected
    }
}
