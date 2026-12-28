package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.GateClosedException
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track R: live-room models/transport/repository. Pins the web
 * `1f31f7c` wire shapes (live_rooms/live_room_players columns,
 * createRoom insert + host player row, code-collision retry) and
 * the hard rule that Android never calls join_live_room_by_code
 * (docs/BACKEND-CONTRACT-GAPS.md §4).
 */
class LiveRoomTest {

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")
    private val stranger = AccountId("acct-stranger")

    private fun room(
        id: String = "room-1",
        status: LiveRoomStatus = LiveRoomStatus.LOBBY,
        host: AccountId = me,
        questionCount: Int = 10,
        index: Int = 0,
        created: Long = 100L,
    ) = LiveRoom(
        id = id,
        code = "K7M2Q9",
        hostId = host,
        deckTitle = "Biology",
        questionCount = questionCount,
        currentQuestionIndex = index,
        status = status,
        statusWire = status.name.lowercase(),
        createdAtEpochMs = created,
    )

    private fun player(
        user: AccountId,
        score: Int = 0,
        correct: Int = 0,
        joined: Long = 0L,
        left: Long? = null,
    ) = LiveRoomPlayer(
        id = "player-${user.value}",
        roomId = "room-1",
        userId = user,
        displayName = user.value,
        score = score,
        correctCount = correct,
        joinedAtEpochMs = joined,
        leftAtEpochMs = left,
    )

    // -- codes (web invite-codes.ts) --

    @Test
    fun `generated codes match the db alphabet rule`() {
        repeat(200) {
            val code = LiveRoomCodes.generate()
            assertTrue(code, LiveRoomCodes.isValid(code))
            assertFalse(code.any { it in "0O1IL" })
        }
        assertEquals("AAAAAA", LiveRoomCodes.generate { 0 })
        assertEquals("999999", LiveRoomCodes.generate { it - 1 })
    }

    @Test
    fun `code normalize and format mirror web`() {
        assertEquals("K7M2Q9", LiveRoomCodes.normalize(" k7m-2q9 "))
        assertEquals("K7M-2Q9", LiveRoomCodes.format("k7m2q9"))
        assertEquals("K7M", LiveRoomCodes.format("k7m"))
        // Look-alikes are rejected, never silently remapped.
        assertFalse(LiveRoomCodes.isValid("K7M2Q0"))
        assertFalse(LiveRoomCodes.isValid("K7M2QI"))
        assertFalse(LiveRoomCodes.isValid("K7M2Q"))
    }

    // -- ranking / presence honesty --

    @Test
    fun `leaderboard ranks score then correct then earliest join`() {
        val rows = liveLeaderboard(
            listOf(
                player(friend, score = 30, correct = 2, joined = 5L),
                player(me, score = 30, correct = 3, joined = 9L),
                player(stranger, score = 45, correct = 3, joined = 1L),
            ),
            presentUserIds = setOf(me.value),
        )
        assertEquals(
            listOf(stranger, me, friend),
            rows.map { it.player.userId },
        )
        assertEquals(listOf(1, 2, 3), rows.map { it.rank })
        assertEquals(LivePlayerPresence.AWAY, rows[0].presence)
        assertEquals(LivePlayerPresence.ONLINE, rows[1].presence)
    }

    @Test
    fun `presence is unknown without a joined realtime set`() {
        val rows = liveLeaderboard(
            listOf(
                player(me),
                player(friend, left = 50L),
            ),
            presentUserIds = null,
        )
        // Not "away": we never received a presence set. (Tie-break
        // puts acct-friend first.)
        assertEquals(LivePlayerPresence.LEFT, rows[0].presence)
        assertEquals(LivePlayerPresence.UNKNOWN, rows[1].presence)
    }

    @Test
    fun `question display clamps and broadcast only nudges ahead`() {
        val active = room(status = LiveRoomStatus.ACTIVE, index = 2)
        assertEquals(3, liveDisplayQuestionNumber(active))
        assertNull(liveDisplayQuestionNumber(room()))
        assertEquals(
            10,
            liveDisplayQuestionNumber(
                room(status = LiveRoomStatus.ACTIVE, index = 99),
            ),
        )
        assertEquals(3, liveBroadcastAhead(active, 3))
        assertNull(liveBroadcastAhead(active, 2)) // same as DB row
        assertNull(liveBroadcastAhead(active, 1)) // stale
        assertNull(liveBroadcastAhead(active, 10)) // past the end
        assertNull(liveBroadcastAhead(active, null))
        assertNull(liveBroadcastAhead(room(), 1)) // lobby
    }

    @Test
    fun `unknown server status is kept not invented`() {
        assertEquals(
            LiveRoomStatus.UNKNOWN,
            LiveRoomStatus.fromWire("paused"),
        )
        assertEquals(LiveRoomStatus.LOBBY, LiveRoomStatus.fromWire("lobby"))
    }

    // -- fake transport rules (RLS mirror) --

    @Test
    fun `fake lists only rooms I belong to newest first`() = runBlocking {
        val fake = FakeLiveRoomTransport(clock = { 1_000L })
        fake.seedLiveRoom(room(id = "old", created = 10L), listOf(player(me)))
        fake.seedLiveRoom(
            room(id = "new", host = friend, created = 20L),
            listOf(player(friend), player(me)),
        )
        fake.seedLiveRoom(
            room(id = "theirs", host = stranger, created = 30L),
            listOf(player(stranger)),
        )
        assertEquals(
            listOf("new", "old"),
            fake.liveRooms(me, "token").map { it.id },
        )
        try {
            fake.liveRoom(me, "theirs", "token")
            fail("non-participant detail must be hidden")
        } catch (expected: SocialException) {
            assertEquals(SocialFailure.NOT_MEMBER, expected.failure)
        }
    }

    @Test
    fun `fake create inserts host player and retries code collisions`() =
        runBlocking {
            val codes = ArrayDeque(listOf("K7M2Q9", "K7M2Q9", "ABC234"))
            val fake = FakeLiveRoomTransport(
                clock = { 5_000L },
                codeGenerator = { codes.removeFirst() },
            )
            fake.seedLiveRoom(room(id = "existing"), listOf(player(me)))
            val created = fake.createLiveRoom(
                me = me,
                deckSnapshotId = "snapshot-1",
                deckTitle = "Chemistry",
                questionCount = 5,
                seed = "seed-1",
                displayName = "Me",
                accessToken = "token",
            )
            assertEquals("ABC234", created.code)
            assertEquals(LiveRoomStatus.LOBBY, created.status)
            val players = fake.liveRoomPlayers(me, created.id, "token")
            assertEquals(listOf(me), players.map { it.userId })
            assertEquals("Me", players.single().displayName)
        }

    @Test
    fun `create refuses blank snapshot and zero questions`() = runBlocking {
        val fake = FakeLiveRoomTransport()
        for ((snapshot, count) in listOf("" to 5, "snap" to 0)) {
            try {
                fake.createLiveRoom(
                    me, snapshot, "Bio", count, "seed", "Me", "token",
                )
                fail("unplayable room must be refused")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
        assertTrue(fake.liveRooms(me, "token").isEmpty())
    }

    // -- Supabase wire shape --

    private class RecordingExecutor(
        private val respond: (HttpRequest) -> HttpResponse,
    ) : HttpExecutor {
        val requests = mutableListOf<HttpRequest>()
        override suspend fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return respond(request)
        }
    }

    private val config = CloudConfig(
        projectUrl = "https://example.supabase.co",
        publishableKey = "sb_publishable_testkey",
    )

    private fun supabase(
        http: HttpExecutor,
        codes: ArrayDeque<String> = ArrayDeque(listOf("K7M2Q9")),
    ) = SupabaseLiveRoomTransport(
        config, FeatureGates.live(), http,
        codeGenerator = { codes.removeFirst() },
    )

    @Test
    fun `supabase list and players parse web columns`() = runBlocking {
        val http = RecordingExecutor { request ->
            when {
                request.url.contains("live_room_players") -> HttpResponse(
                    200,
                    """[{"id":"p1","room_id":"r1","user_id":"acct-me",
                        "display_name":"Me","score":25,"correct_count":2,
                        "answers":[{"questionIndex":0},{"questionIndex":1}],
                        "joined_at":"2026-12-28T00:00:00Z",
                        "left_at":null}]""",
                )
                else -> HttpResponse(
                    200,
                    """[{"id":"r1","code":"K7M2Q9","host_id":"acct-me",
                        "deck_snapshot_id":"snap","deck_title":"Biology",
                        "question_count":10,"seed":"s","status":"active",
                        "current_question_index":2,
                        "created_at":"2026-12-28T00:00:00Z",
                        "finished_at":null}]""",
                )
            }
        }
        val transport = supabase(http)
        val rooms = transport.liveRooms(me, "token")
        assertEquals(1, rooms.size)
        assertEquals(LiveRoomStatus.ACTIVE, rooms.single().status)
        assertEquals(2, rooms.single().currentQuestionIndex)
        assertTrue(
            http.requests[0].url.contains(
                "/rest/v1/live_rooms?select=*&order=created_at.desc",
            ),
        )
        val players = transport.liveRoomPlayers(me, "r1", "token")
        assertEquals(25, players.single().score)
        assertEquals(2, players.single().answeredCount)
        assertNull(players.single().leftAtEpochMs)
        assertTrue(
            http.requests[1].url.contains("order=joined_at.asc"),
        )
    }

    @Test
    fun `supabase detail empty result is not member`() = runBlocking {
        val http = RecordingExecutor { HttpResponse(200, "[]") }
        try {
            supabase(http).liveRoom(me, "missing", "token")
            fail("RLS-hidden room must not render")
        } catch (expected: SocialException) {
            assertEquals(SocialFailure.NOT_MEMBER, expected.failure)
        }
    }

    @Test
    fun `supabase create posts room then host player`() = runBlocking {
        val http = RecordingExecutor { request ->
            when {
                request.url.endsWith("/rest/v1/live_rooms") -> HttpResponse(
                    201,
                    """[{"id":"r9","code":"K7M2Q9","host_id":"acct-me",
                        "deck_title":"Biology","question_count":10,
                        "status":"lobby","current_question_index":0}]""",
                )
                else -> HttpResponse(201, """[{"id":"p9"}]""")
            }
        }
        val created = supabase(http).createLiveRoom(
            me, "snap-1", "Biology", 10, "seed-1", "Me", "token",
        )
        assertEquals("r9", created.id)
        assertEquals(2, http.requests.size)
        val roomBody = Json.parseToJsonElement(
            http.requests[0].body!!,
        ).jsonObject
        assertEquals(
            setOf(
                "code", "host_id", "deck_snapshot_id", "deck_title",
                "question_count", "seed",
            ),
            roomBody.keys,
        )
        assertEquals(
            "K7M2Q9",
            roomBody["code"]!!.jsonPrimitive.content,
        )
        val playerBody = Json.parseToJsonElement(
            http.requests[1].body!!,
        ).jsonObject
        assertEquals(
            setOf("room_id", "user_id", "display_name"),
            playerBody.keys,
        )
        assertTrue(
            http.requests.none { it.url.contains("join_live_room") },
        )
    }

    @Test
    fun `supabase create retries only code collisions`() = runBlocking {
        var roomPosts = 0
        val http = RecordingExecutor { request ->
            when {
                request.url.endsWith("/rest/v1/live_rooms") -> {
                    roomPosts++
                    if (roomPosts == 1) {
                        HttpResponse(
                            409,
                            """{"code":"23505","message":"duplicate"}""",
                        )
                    } else {
                        HttpResponse(
                            201,
                            """[{"id":"r9","code":"ABC234",
                                "host_id":"acct-me","deck_title":"Bio",
                                "question_count":5,"status":"lobby",
                                "current_question_index":0}]""",
                        )
                    }
                }
                else -> HttpResponse(201, """[{"id":"p9"}]""")
            }
        }
        val created = supabase(
            http,
            ArrayDeque(listOf("K7M2Q9", "ABC234")),
        ).createLiveRoom(me, "snap", "Bio", 5, "seed", "Me", "token")
        assertEquals("ABC234", created.code)
        assertEquals(2, roomPosts)

        // A non-collision failure is surfaced, not retried.
        val denied = RecordingExecutor {
            HttpResponse(403, """{"code":"42501"}""")
        }
        try {
            supabase(denied).createLiveRoom(
                me, "snap", "Bio", 5, "seed", "Me", "token",
            )
            fail("RLS denial must surface")
        } catch (expected: SocialException) {
            assertEquals(SocialFailure.BLOCKED, expected.failure)
        }
        assertEquals(1, denied.requests.size)
    }

    // -- repository gating --

    @Test
    fun `repository live rooms are gated for demo`() = runBlocking {
        val transport = FakeSocialTransport(clock = { 1_000L })
        transport.seedLiveRoom(room(), listOf(player(me)))
        val session = Session(
            accountId = me,
            email = "me@example.com",
            accessToken = "fake-access",
            refreshToken = "fake-refresh",
            expiresAtEpochMs = Long.MAX_VALUE / 2,
            authenticatedAtEpochMs = 0L,
        )
        val demo = SocialRepository(
            transport = transport,
            gates = FeatureGates.closed(),
            config = null,
            profileProvider = { ProfileKind.DEMO },
            sessionProvider = { session },
            allowFakeTransportWithoutEvidence = true,
        )
        try {
            demo.liveRooms()
            fail("demo must not reach live rooms")
        } catch (expected: GateClosedException) {
            // expected: zero transport calls from demo
        }
        val account = SocialRepository(
            transport = transport,
            gates = FeatureGates.closed(),
            config = null,
            profileProvider = { ProfileKind.ACCOUNT },
            sessionProvider = { session },
            allowFakeTransportWithoutEvidence = true,
        )
        assertEquals(1, account.liveRooms().size)
        assertEquals("room-1", account.liveRoom("room-1").id)
        assertEquals(1, account.liveRoomPlayers("room-1").size)
        try {
            account.createLiveRoom("", "Bio", 5, "seed", "Me")
            fail("blank snapshot must be refused")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }
}
