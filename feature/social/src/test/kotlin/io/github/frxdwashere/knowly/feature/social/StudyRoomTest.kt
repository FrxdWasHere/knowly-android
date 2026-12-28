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
 * Track AB: study-room logic/transport/repository. Pins the web
 * `1f31f7c` contracts (study_rooms/study_room_members columns,
 * create + host member row, join_study_room_by_code with own
 * session id only, Pomodoro cycles from one timestamp, heartbeat
 * away rule, host handover/claim, leave/close recap) — and that
 * there is no in-room chat surface to wire.
 */
class StudyRoomTest {

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")
    private val stranger = AccountId("acct-stranger")
    private var now = 1_700_000_000_000L

    private fun room(
        id: String = "room-1",
        host: AccountId = me,
        focusMinutes: Int = 25,
        focusStartedAt: Long? = null,
        status: StudyRoomStatus = StudyRoomStatus.OPEN,
        created: Long = 100L,
    ) = StudyRoom(
        id = id,
        title = "Bio review",
        kind = RoomKind.STUDY,
        hostId = host,
        memberIds = listOf(host),
        code = "K7M2Q9",
        focusMinutes = focusMinutes,
        focusStartedAtEpochMs = focusStartedAt,
        status = status,
        statusWire = status.name.lowercase(),
        createdAtEpochMs = created,
    )

    private fun member(
        user: AccountId,
        joined: Long = 0L,
        lastSeen: Long = now,
        studying: String = "",
    ) = StudyRoomMember(
        roomId = "room-1",
        userId = user,
        displayName = user.value,
        studying = studying,
        joinedAtEpochMs = joined,
        lastSeenEpochMs = lastSeen,
    )

    // -- validation (web study-room-logic) --

    @Test
    fun `title focus and studying validation mirror web`() {
        assertEquals("Bio", validateStudyRoomTitle("  Bio  "))
        assertNull(validateStudyRoomTitle("   "))
        assertNull(validateStudyRoomTitle("x".repeat(101)))
        assertEquals("x".repeat(100), validateStudyRoomTitle("x".repeat(100)))
        assertEquals(5, validateFocusMinutes(5))
        assertEquals(120, validateFocusMinutes(120))
        assertNull(validateFocusMinutes(4))
        assertNull(validateFocusMinutes(121))
        assertEquals("", validateStudyingText("  "))
        assertNull(validateStudyingText("x".repeat(201)))
    }

    // -- shared timer (web focusCycleState) --

    @Test
    fun `focus cycles run focus break focus from one timestamp`() {
        val start = 1_000_000L
        val r = room(focusMinutes = 25, focusStartedAt = start)
        assertNull(focusCycleState(room(), start))

        val atStart = focusCycleState(r, start)!!
        assertEquals(FocusCyclePhase.FOCUS, atStart.phase)
        assertEquals(0, atStart.cycleIndex)
        assertEquals(25 * 60_000L, atStart.remainingMs)

        val midFocus = focusCycleState(r, start + 10 * 60_000L)!!
        assertEquals(15 * 60_000L, midFocus.remainingMs)
        assertEquals("15:00", formatFocusRemaining(midFocus.remainingMs))

        // Exactly at the focus end the break begins.
        val breakStart = focusCycleState(r, start + 25 * 60_000L)!!
        assertEquals(FocusCyclePhase.BREAK, breakStart.phase)
        assertEquals(0, breakStart.cycleIndex)
        assertEquals(5 * 60_000L, breakStart.remainingMs)

        // After focus+break, cycle 2 focus runs on its own.
        val second = focusCycleState(r, start + 31 * 60_000L)!!
        assertEquals(FocusCyclePhase.FOCUS, second.phase)
        assertEquals(1, second.cycleIndex)
        assertEquals(24 * 60_000L, second.remainingMs)

        // Clock skew: a future start clamps to a full block.
        val skewed = focusCycleState(r, start - 60_000L)!!
        assertEquals(FocusCyclePhase.FOCUS, skewed.phase)
        assertEquals(26 * 60_000L, skewed.remainingMs)
        assertEquals(0f, skewed.progress)

        assertEquals("24:59", formatFocusRemaining(24 * 60_000L + 58_500L))
        assertEquals("0:00", formatFocusRemaining(0L))
    }

    // -- presence + host rules --

    @Test
    fun `away rule and member sort mirror web`() {
        assertFalse(isStudyMemberAway(now - STUDY_AWAY_AFTER_MS, now))
        assertTrue(isStudyMemberAway(now - STUDY_AWAY_AFTER_MS - 1, now))
        assertTrue(isStudyMemberAway(0L, now))
        val sorted = sortStudyRoomMembers(
            listOf(
                member(stranger, joined = 1L, lastSeen = 0L),
                member(friend, joined = 5L),
                member(me, joined = 3L),
            ),
            now,
        )
        // Here first in join order, away last.
        assertEquals(listOf(me, friend, stranger), sorted.map { it.userId })
    }

    @Test
    fun `host handover falls back to away but claim does not`() {
        val members = listOf(
            member(me, joined = 0L),
            member(friend, joined = 2L, lastSeen = 0L),
            member(stranger, joined = 1L, lastSeen = 0L),
        )
        // Clean leave: earliest joiner overall when all away.
        assertEquals(stranger, pickNextStudyHost(members, me, now)?.userId)
        // Claim: nobody present, nobody may claim.
        assertNull(pickClaimableStudyHost(members, me, now))
        val present = members.map {
            if (it.userId == friend) it.copy(lastSeenEpochMs = now) else it
        }
        assertEquals(friend, pickNextStudyHost(present, me, now)?.userId)
        assertEquals(friend, pickClaimableStudyHost(present, me, now))
        assertNull(pickNextStudyHost(listOf(member(me)), me, now))
    }

    @Test
    fun `recap counts focus minutes only never breaks`() {
        val start = now
        val r = room(focusMinutes = 25, focusStartedAt = start)
        val members = listOf(
            member(me, lastSeen = start + 40 * 60_000L),
            member(friend, lastSeen = 0L),
        )
        // 25 focus + 5 break + 10 into block 2 = 35 focus minutes.
        val recap = buildStudyRoomRecap(
            r, members, start + 40 * 60_000L,
        )
        assertEquals(35, recap.totalFocusMinutes)
        assertEquals(listOf(me.value), recap.focusedNames)
        assertEquals(1, recap.presentCount)
        assertEquals(2, recap.memberCount)
        val event = recap.activityEvent()
        assertEquals("study_room_recap", event.actionType)
        assertEquals(35, event.score)
        assertEquals(0, buildStudyRoomRecap(room(), members, now)
            .totalFocusMinutes)
    }

    // -- fake transport lifecycle --

    @Test
    fun `fake create join timer studying heartbeat leave handover`() =
        runBlocking {
            val fake = FakeStudyRoomTransport(clock = { now })
            val created = fake.createStudyRoom(
                me, "  Bio review ", 25, "Me", "token",
            )
            assertEquals("Bio review", created.title)
            assertTrue(LiveRoomCodes.isValid(created.code))
            assertEquals(listOf(me), created.memberIds)
            assertNull(created.focusStartedAtEpochMs)

            // Join by code is idempotent; unknown code is honest.
            val joined = fake.joinStudyRoomByCode(
                friend, created.code.lowercase(), "Friend", "token",
            )
            assertEquals(setOf(me, friend), joined.memberIds.toSet())
            val rejoined = fake.joinStudyRoomByCode(
                friend, created.code, "Friend", "token",
            )
            assertEquals(2, rejoined.memberIds.size)
            try {
                fake.joinStudyRoomByCode(stranger, "ZZZ999", "S", "token")
                fail("unknown code must fail")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.INVALID_INVITE, e.failure)
            }

            // Only the host starts the timer.
            try {
                fake.startStudyFocus(friend, created.id, "token")
                fail("non-host must not start focus")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.BLOCKED, e.failure)
            }
            val started = fake.startStudyFocus(me, created.id, "token")
            assertEquals(now, started.focusStartedAtEpochMs)

            val studying = fake.updateMyStudying(
                friend, created.id, " Chapter 4 ", "token",
            )
            assertEquals("Chapter 4", studying.studying)
            assertEquals(now, studying.lastSeenEpochMs)

            now += STUDY_AWAY_AFTER_MS + 1
            fake.heartbeatStudyRoom(friend, created.id, "token")
            val members = fake.studyRoomMembers(me, created.id, "token")
            assertTrue(members.first { it.userId == me }.isAway(now))
            assertFalse(members.first { it.userId == friend }.isAway(now))

            // Host leaves: hosting hands to the member still here,
            // room stays open, no recap yet.
            val exit = fake.leaveStudyRoom(me, created.id, "token")
            assertEquals(friend, exit.room.hostId)
            assertTrue(exit.room.isOpen)
            assertNull(exit.recap)

            // Last member leaves: room closes with a recap.
            val closed = fake.leaveStudyRoom(friend, created.id, "token")
            assertEquals(StudyRoomStatus.CLOSED, closed.room.status)
            assertTrue(closed.recap != null)
            assertTrue(fake.openStudyRooms(me, "token").isEmpty())
        }

    @Test
    fun `fake claim host and close rules`() = runBlocking {
        val fake = FakeStudyRoomTransport(clock = { now })
        fake.seedStudyRoom(
            room(host = friend),
            listOf(
                member(friend, joined = 0L, lastSeen = 0L),
                member(me, joined = 1L),
                member(stranger, joined = 2L),
            ),
        )
        // Longest-present member claims from the away host.
        try {
            fake.claimStudyRoomHost(stranger, "room-1", "token")
            fail("later joiner must not claim")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.BLOCKED, e.failure)
        }
        val claimed = fake.claimStudyRoomHost(me, "room-1", "token")
        assertEquals(me, claimed.hostId)
        // Host present now: nobody else can claim.
        try {
            fake.claimStudyRoomHost(stranger, "room-1", "token")
            fail("present host cannot be claimed from")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.CONFLICT, e.failure)
        }
        // Only the host closes; close carries the recap.
        try {
            fake.closeStudyRoom(stranger, "room-1", "token")
            fail("non-host must not close")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.BLOCKED, e.failure)
        }
        val exit = fake.closeStudyRoom(me, "room-1", "token")
        assertEquals(StudyRoomStatus.CLOSED, exit.room.status)
        assertEquals(3, exit.recap?.memberCount)
    }

    @Test
    fun `fake join refuses a full room`() = runBlocking {
        val fake = FakeStudyRoomTransport(clock = { now })
        val members = (0 until STUDY_ROOM_MEMBER_CAP).map { index ->
            member(AccountId("acct-$index"), joined = index.toLong())
        }
        fake.seedStudyRoom(room(host = members.first().userId), members)
        try {
            fake.joinStudyRoomByCode(stranger, "K7M2Q9", "S", "token")
            fail("full room must refuse")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.CONFLICT, e.failure)
        }
    }

    // -- repository gating + recap privacy --

    private fun session() = Session(
        accountId = me,
        email = "me@example.com",
        accessToken = "fake-access",
        refreshToken = "fake-refresh",
        expiresAtEpochMs = Long.MAX_VALUE / 2,
        authenticatedAtEpochMs = 0L,
    )

    private fun repository(
        transport: FakeSocialTransport,
        profile: ProfileKind = ProfileKind.ACCOUNT,
    ) = SocialRepository(
        transport = transport,
        gates = FeatureGates.closed(),
        config = null,
        profileProvider = { profile },
        sessionProvider = { session() },
        allowFakeTransportWithoutEvidence = true,
    )

    @Test
    fun `repository study rooms gated and codes validated locally`() =
        runBlocking {
            val transport = FakeSocialTransport(clock = { now })
            val demo = repository(transport, ProfileKind.DEMO)
            try {
                demo.openStudyRooms()
                fail("demo must not reach study rooms")
            } catch (expected: GateClosedException) {
                // zero transport calls from demo
            }
            assertEquals(0, transport.requestCount)

            val repo = repository(transport)
            // Look-alike codes fail locally (web validateInviteCode).
            for (bad in listOf("K7M2Q0", "K7M2QI", "short", "")) {
                try {
                    repo.joinStudyRoomByCode(bad, "Me")
                    fail("code $bad must be refused locally")
                } catch (e: SocialException) {
                    assertEquals(SocialFailure.INVALID_INVITE, e.failure)
                }
            }
            try {
                repo.createStudyRoom("  ", 25, "Me")
                fail("blank title must be refused")
            } catch (expected: SocialException) {
                // shape refused before transport
            }
            try {
                repo.createStudyRoom("Bio", 3, "Me")
                fail("focus under 5 must be refused")
            } catch (expected: SocialException) {
                // shape refused before transport
            }
            val created = repo.createStudyRoom("Bio review", 25, "Me")
            assertEquals(1, repo.openStudyRooms().size)
            assertEquals(created.id, repo.studyRoom(created.id).id)
            assertEquals(1, repo.studyRoomMembers(created.id).size)
        }

    @Test
    fun `closing recap logs only with activity opt in`() = runBlocking {
        val transport = FakeSocialTransport(clock = { now })
        val repo = repository(transport)
        val room = repo.createStudyRoom("Bio review", 25, "Me")
        repo.startStudyFocus(room.id)
        now += 10 * 60_000L
        // Private by default: close writes no activity event.
        repo.closeStudyRoom(room.id)
        assertTrue(transport.loggedActivityEvents.isEmpty())

        val room2 = repo.createStudyRoom("Chem", 25, "Me")
        repo.startStudyFocus(room2.id)
        now += 10 * 60_000L
        repo.closeStudyRoom(
            room2.id,
            PrivacySettings(activityVisibleToFriends = true),
        )
        val logged = transport.loggedActivityEvents.single().second
        assertEquals("study_room_recap", logged.actionType)
        assertEquals("Chem", logged.deckTitle)
        assertEquals(10, logged.score)
    }

    // -- supabase wire shapes --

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
    ) = SupabaseStudyRoomTransport(
        config, FeatureGates.live(), http,
        codeGenerator = { codes.removeFirst() },
        clock = { now },
    )

    private val roomRow = """{"id":"r1","code":"K7M2Q9",
        "host_id":"acct-me","title":"Bio review","focus_minutes":25,
        "focus_started_at":null,"status":"open",
        "created_at":"2026-12-28T00:00:00Z",
        "updated_at":"2026-12-28T00:00:00Z"}"""

    @Test
    fun `supabase create posts room then host member`() = runBlocking {
        val http = RecordingExecutor { request ->
            when {
                request.url.endsWith("/rest/v1/study_rooms") ->
                    HttpResponse(201, "[$roomRow]")
                else -> HttpResponse(201, """[{"room_id":"r1"}]""")
            }
        }
        val created = supabase(http).createStudyRoom(
            me, "Bio review", 25, "Me", "token",
        )
        assertEquals("r1", created.id)
        assertEquals("K7M2Q9", created.code)
        assertEquals(25, created.focusMinutes)
        assertNull(created.focusStartedAtEpochMs)
        assertEquals(2, http.requests.size)
        val roomBody = Json.parseToJsonElement(
            http.requests[0].body!!,
        ).jsonObject
        assertEquals(
            setOf("code", "host_id", "title", "focus_minutes"),
            roomBody.keys,
        )
        val memberBody = Json.parseToJsonElement(
            http.requests[1].body!!,
        ).jsonObject
        assertEquals(
            setOf("room_id", "user_id", "display_name"),
            memberBody.keys,
        )
        assertEquals(
            "acct-me",
            memberBody["user_id"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `supabase join sends own session id and maps errors`() =
        runBlocking {
            val http = RecordingExecutor {
                HttpResponse(200, "[$roomRow]")
            }
            val joined = supabase(http).joinStudyRoomByCode(
                me, "k7m-2q9", "", "token",
            )
            assertEquals("r1", joined.id)
            val body = Json.parseToJsonElement(
                http.requests.single().body!!,
            ).jsonObject
            assertEquals(
                setOf("p_code", "p_display_name", "p_user_id"),
                body.keys,
            )
            assertEquals("K7M2Q9", body["p_code"]!!.jsonPrimitive.content)
            // Blank display name falls back like web ("Player").
            assertEquals(
                "Player", body["p_display_name"]!!.jsonPrimitive.content,
            )
            assertEquals(
                "acct-me", body["p_user_id"]!!.jsonPrimitive.content,
            )
            assertTrue(
                http.requests.single().url
                    .endsWith("/rest/v1/rpc/join_study_room_by_code"),
            )

            val notFound = RecordingExecutor {
                HttpResponse(
                    400,
                    """{"message":"room not found"}""",
                )
            }
            try {
                supabase(notFound).joinStudyRoomByCode(
                    me, "ZZZ999", "Me", "token",
                )
                fail("unknown code must surface")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.INVALID_INVITE, e.failure)
            }
            val full = RecordingExecutor {
                HttpResponse(400, """{"message":"room is full"}""")
            }
            try {
                supabase(full).joinStudyRoomByCode(
                    me, "K7M2Q9", "Me", "token",
                )
                fail("full room must surface")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.CONFLICT, e.failure)
            }
        }

    @Test
    fun `supabase members parse and timer patch is host guarded`() =
        runBlocking {
            val http = RecordingExecutor { request ->
                when {
                    request.url.contains("study_room_members") &&
                        request.method == "GET" -> HttpResponse(
                        200,
                        """[{"room_id":"r1","user_id":"acct-me",
                            "display_name":"Me","studying":"Chapter 4",
                            "joined_at":"2026-12-28T00:00:00Z",
                            "last_seen":"2026-12-28T00:01:00Z"}]""",
                    )
                    request.method == "PATCH" -> HttpResponse(
                        200,
                        """[{"id":"r1","code":"K7M2Q9",
                            "host_id":"acct-me","title":"Bio review",
                            "focus_minutes":25,
                            "focus_started_at":"2026-12-28T00:02:00Z",
                            "status":"open",
                            "created_at":"2026-12-28T00:00:00Z"}]""",
                    )
                    else -> HttpResponse(200, "[$roomRow]")
                }
            }
            val transport = supabase(http)
            val members = transport.studyRoomMembers(me, "r1", "token")
            assertEquals("Chapter 4", members.single().studying)
            assertTrue(members.single().lastSeenEpochMs > 0)

            val started = transport.startStudyFocus(me, "r1", "token")
            assertTrue(started.focusStartedAtEpochMs != null)
            val patch = http.requests.last { it.method == "PATCH" }
            assertTrue(patch.url.contains("host_id=eq.acct-me"))
            assertTrue(patch.url.contains("status=eq.open"))
            val patchBody = Json.parseToJsonElement(patch.body!!).jsonObject
            assertEquals(setOf("focus_started_at"), patchBody.keys)

            // Non-host start is refused before any PATCH.
            val before = http.requests.size
            try {
                transport.startStudyFocus(friend, "r1", "token")
                fail("non-host must not start focus")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.BLOCKED, e.failure)
            }
            assertTrue(
                http.requests.drop(before).none { it.method == "PATCH" },
            )
        }

    @Test
    fun `supabase leave hands over with guarded patch`() = runBlocking {
        val http = RecordingExecutor { request ->
            when {
                request.method == "DELETE" -> HttpResponse(204, "")
                request.method == "PATCH" -> HttpResponse(
                    200,
                    """[{"id":"r1","code":"K7M2Q9",
                        "host_id":"acct-friend","title":"Bio review",
                        "focus_minutes":25,"focus_started_at":null,
                        "status":"open",
                        "created_at":"2026-12-28T00:00:00Z"}]""",
                )
                request.url.contains("study_room_members") ->
                    HttpResponse(
                        200,
                        """[{"room_id":"r1","user_id":"acct-me",
                            "display_name":"Me","studying":"",
                            "joined_at":"2026-12-28T00:00:00Z",
                            "last_seen":"2999-01-01T00:00:00Z"},
                           {"room_id":"r1","user_id":"acct-friend",
                            "display_name":"Friend","studying":"",
                            "joined_at":"2026-12-28T00:01:00Z",
                            "last_seen":"2999-01-01T00:00:00Z"}]""",
                    )
                else -> HttpResponse(200, "[$roomRow]")
            }
        }
        val exit = supabase(http).leaveStudyRoom(me, "r1", "token")
        assertEquals(friend, exit.room.hostId)
        assertNull(exit.recap)
        val delete = http.requests.single { it.method == "DELETE" }
        assertTrue(delete.url.contains("user_id=eq.acct-me"))
        val patch = http.requests.single { it.method == "PATCH" }
        assertTrue(patch.url.contains("host_id=eq.acct-me"))
        val patchBody = Json.parseToJsonElement(patch.body!!).jsonObject
        assertEquals(
            "acct-friend", patchBody["host_id"]!!.jsonPrimitive.content,
        )
    }
}
