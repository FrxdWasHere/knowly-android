package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track V gameplay: web `1f31f7c` rooms.ts/room-logic rules —
 * host start/advance/finish, leave host-migration, heartbeat,
 * answer-once scoring, snapshot question selection. No
 * join_live_room_by_code anywhere.
 */
class LiveRoomGameplayTest {

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")
    private val third = AccountId("acct-third")

    private fun room(
        status: LiveRoomStatus = LiveRoomStatus.LOBBY,
        host: AccountId = me,
        index: Int = 0,
        count: Int = 2,
    ) = LiveRoom(
        id = "room-1", code = "K7M2Q9", hostId = host,
        deckTitle = "Biology", questionCount = count,
        currentQuestionIndex = index, status = status,
        statusWire = status.name.lowercase(), createdAtEpochMs = 100L,
        deckSnapshotId = "snap-1", seed = "seed-1",
    )

    private fun player(
        user: AccountId,
        joined: Long = 0L,
        left: Long? = null,
        answers: List<LiveRoomAnswer> = emptyList(),
        score: Int = 0,
        correct: Int = 0,
    ) = LiveRoomPlayer(
        id = "player-${user.value}", roomId = "room-1", userId = user,
        displayName = user.value, score = score, correctCount = correct,
        answeredCount = answers.size, joinedAtEpochMs = joined,
        leftAtEpochMs = left, answers = answers,
    )

    private fun question(id: String, type: QuestionType = QuestionType.MULTIPLE_CHOICE) =
        Question(
            id = QuestionId(id), type = type,
            question = "Q $id?", answer = "A",
            options = listOf("A", "B"),
        )

    private suspend fun expectConflict(block: suspend () -> Unit) {
        try {
            block(); fail("expected conflict")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.ROOM_LOCKED, e.failure)
        }
    }

    // -- pure rules --

    @Test fun `score mirrors web scoreLiveAnswer`() {
        assertEquals(0, liveScoreAnswer(false, 0))
        assertEquals(15, liveScoreAnswer(true, 0))
        assertEquals(10, liveScoreAnswer(true, 30_000))
        assertEquals(10, liveScoreAnswer(true, 60_000))
        // 5 * (1 - 15000/30000) = 2.5 -> rounds to 3 (JS Math.round)
        assertEquals(13, liveScoreAnswer(true, 15_000))
    }

    @Test fun `seeded shuffle matches web FNV mulberry32 golden`() {
        assertEquals(
            listOf(3, 7, 5, 1, 0, 2, 6, 9, 4, 8),
            liveSeededShuffle((0..9).toList(), "seed-1"),
        )
        assertEquals(
            listOf("b", "d", "c", "e", "a"),
            liveSeededShuffle(listOf("a", "b", "c", "d", "e"), "room-seed"),
        )
        // Display shuffle never returns stored order for 2+ items.
        val items = listOf("a", "b", "c")
        assertFalse(liveDisplayShuffle(items, "any") == items &&
            liveSeededShuffle(items, "any") == items)
    }

    @Test fun `snapshot parse drops ineligible and ungradeable rows`() {
        val payload = Json.parseToJsonElement(
            """
            {"resourceType":"deck","questions":[
              {"id":"q1","type":"multiple-choice","question":"One?",
               "answer":"A","options":["A","B"],"difficulty":"easy"},
              {"id":"q2","type":"flashcard","question":"Card",
               "answer":"Back","difficulty":"easy"},
              {"id":"q3","type":"exam-thing","question":"Nope",
               "answer":"A","difficulty":"easy"},
              {"id":"q4","type":"multiple-choice","question":"Broken?",
               "options":["A"],"difficulty":"easy"},
              {"id":"q5","type":"ordering","question":"Order",
               "items":["x","y"],"difficulty":"hard"}
            ]}
            """.trimIndent(),
        ).jsonObject
        val parsed = parseLiveSnapshotQuestions(payload)
        assertEquals(listOf("q1", "q5"), parsed.map { it.id.value })
        val selected = selectLiveRoomQuestions(parsed, "seed-1", 5)
        assertEquals(2, selected.size)
    }

    @Test fun `grading uses structured domain grader`() {
        val q = question("q1")
        assertTrue(liveGradeAnswer(q, AnswerSubmission.Text("A")))
        assertFalse(liveGradeAnswer(q, AnswerSubmission.Text("B")))
        assertFalse(liveGradeAnswer(q, AnswerSubmission.Skipped))
    }

    // -- fake transport state machine --

    @Test fun `fake start requires host lobby and two players`() = runBlocking {
        val fake = FakeLiveRoomTransport(clock = { 1_000L })
        fake.seedLiveRoom(room(), listOf(player(me, joined = 1)))
        expectConflict { fake.startLiveRoom(me, "room-1", "t") }
        fake.seedLiveRoom(
            room(), listOf(player(me, joined = 1), player(friend, joined = 2)),
        )
        expectConflict { fake.startLiveRoom(friend, "room-1", "t") }
        val started = fake.startLiveRoom(me, "room-1", "t")
        assertEquals(LiveRoomStatus.ACTIVE, started.status)
        assertEquals(0, started.currentQuestionIndex)
        expectConflict { fake.startLiveRoom(me, "room-1", "t") }
    }

    @Test fun `fake advance finishes past last and finish is host only`() =
        runBlocking {
            val fake = FakeLiveRoomTransport(clock = { 2_000L })
            fake.seedLiveRoom(
                room(status = LiveRoomStatus.ACTIVE, index = 0),
                listOf(player(me, joined = 1), player(friend, joined = 2)),
            )
            expectConflict { fake.advanceLiveRoom(friend, "room-1", "t") }
            expectConflict { fake.finishLiveRoom(friend, "room-1", "t") }
            assertEquals(1, fake.advanceLiveRoom(me, "room-1", "t")
                .currentQuestionIndex)
            val finished = fake.advanceLiveRoom(me, "room-1", "t")
            assertEquals(LiveRoomStatus.FINISHED, finished.status)
            assertEquals(2_000L, finished.finishedAtEpochMs)
            expectConflict { fake.advanceLiveRoom(me, "room-1", "t") }
        }

    @Test fun `fake answer scores once and rejects stale index`() =
        runBlocking {
            val fake = FakeLiveRoomTransport(clock = { 3_000L })
            fake.seedLiveRoom(
                room(status = LiveRoomStatus.ACTIVE, index = 0),
                listOf(player(me, joined = 1), player(friend, joined = 2)),
            )
            val updated = fake.submitLiveRoomAnswer(
                friend, "room-1",
                LiveRoomAnswer(0, correct = true, timeMs = 0),
                LIVE_QUESTION_TIME_LIMIT_MS, "t",
            )
            assertEquals(15, updated.score)
            assertEquals(1, updated.correctCount)
            assertEquals(1, updated.answers.size)
            // Second answer same index: conflict, no double score.
            expectConflict {
                fake.submitLiveRoomAnswer(
                    friend, "room-1",
                    LiveRoomAnswer(0, correct = true, timeMs = 0),
                    LIVE_QUESTION_TIME_LIMIT_MS, "t",
                )
            }
            // Wrong index (host has not advanced there).
            expectConflict {
                fake.submitLiveRoomAnswer(
                    me, "room-1",
                    LiveRoomAnswer(1, correct = true, timeMs = 0),
                    LIVE_QUESTION_TIME_LIMIT_MS, "t",
                )
            }
            val players = fake.liveRoomPlayers(me, "room-1", "t")
            assertEquals(15, players.first { it.userId == friend }.score)
        }

    @Test fun `fake leave migrates host and finishes empty active room`() =
        runBlocking {
            val fake = FakeLiveRoomTransport(clock = { 4_000L })
            fake.seedLiveRoom(
                room(status = LiveRoomStatus.ACTIVE),
                listOf(
                    player(me, joined = 1),
                    player(third, joined = 3),
                    player(friend, joined = 2),
                ),
            )
            val migrated = fake.leaveLiveRoom(me, "room-1", "t")
            assertEquals(friend, migrated.hostId)
            assertEquals(LiveRoomStatus.ACTIVE, migrated.status)
            // Non-host leave keeps host; last host leave finishes.
            fake.leaveLiveRoom(third, "room-1", "t")
            val finished = fake.leaveLiveRoom(friend, "room-1", "t")
            assertEquals(LiveRoomStatus.FINISHED, finished.status)
            try {
                fake.leaveLiveRoom(me, "room-1", "t")
                fail("already left")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.NOT_MEMBER, e.failure)
            }
        }

    @Test fun `fake questions derive from snapshot seed and heartbeat checks member`() =
        runBlocking {
            val fake = FakeLiveRoomTransport(clock = { 5_000L })
            val r = room(count = 2)
            fake.seedLiveRoom(
                r, listOf(player(me, joined = 1), player(friend, joined = 2)),
            )
            fake.seedLiveRoomQuestions(
                "snap-1",
                (0..4).map { question("q$it") } +
                    question("card", QuestionType.FLASHCARD),
            )
            val questions = fake.liveRoomQuestions(me, r, "t")
            assertEquals(2, questions.size)
            assertEquals(
                questions.map { it.id },
                fake.liveRoomQuestions(friend, r, "t").map { it.id },
            )
            fake.heartbeatLiveRoom(me, "room-1", "t")
            try {
                fake.heartbeatLiveRoom(third, "room-1", "t")
                fail("non-participant heartbeat")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.NOT_MEMBER, e.failure)
            }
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

    private fun supabase(http: HttpExecutor) =
        SupabaseLiveRoomTransport(config, FeatureGates.live(), http)

    private fun roomRow(status: String, index: Int = 0) =
        """[{"id":"room-1","code":"K7M2Q9","host_id":"acct-me",
            "deck_snapshot_id":"snap-1","deck_title":"Biology",
            "question_count":2,"seed":"seed-1","status":"$status",
            "current_question_index":$index,
            "created_at":"2026-12-28T00:00:00Z","finished_at":null}]"""

    private fun playerRows() =
        """[{"id":"p-me","room_id":"room-1","user_id":"acct-me",
            "display_name":"Me","score":0,"correct_count":0,"answers":[],
            "joined_at":"2026-12-28T00:00:00Z","left_at":null},
           {"id":"p-friend","room_id":"room-1","user_id":"acct-friend",
            "display_name":"Friend","score":0,"correct_count":0,
            "answers":[],"joined_at":"2026-12-28T00:01:00Z",
            "left_at":null}]"""

    @Test fun `supabase start patches guarded room row only`() = runBlocking {
        val http = RecordingExecutor { request ->
            when {
                request.method == "PATCH" ->
                    HttpResponse(200, roomRow("active"))
                request.url.contains("live_room_players") ->
                    HttpResponse(200, playerRows())
                else -> HttpResponse(200, roomRow("lobby"))
            }
        }
        val started = supabase(http).startLiveRoom(me, "room-1", "token")
        assertEquals(LiveRoomStatus.ACTIVE, started.status)
        assertEquals("snap-1", started.deckSnapshotId)
        assertEquals("seed-1", started.seed)
        val patch = http.requests.single { it.method == "PATCH" }
        assertTrue(patch.url.contains("host_id=eq.acct-me"))
        assertTrue(patch.url.contains("status=eq.lobby"))
        val body = Json.parseToJsonElement(patch.body!!).jsonObject
        assertEquals("active", body["status"]!!.jsonPrimitive.content)
        assertTrue(http.requests.none { it.url.contains("join_live_room") })
    }

    @Test fun `supabase advance guard failure is conflict not success`() =
        runBlocking {
            val http = RecordingExecutor { request ->
                if (request.method == "PATCH") {
                    HttpResponse(200, "[]")
                } else {
                    HttpResponse(200, roomRow("active", index = 0))
                }
            }
            expectConflict {
                supabase(http).advanceLiveRoom(me, "room-1", "token")
            }
            val patch = http.requests.single { it.method == "PATCH" }
            assertTrue(patch.url.contains("current_question_index=eq.0"))
        }

    @Test fun `supabase answer appends and scores with guard`() = runBlocking {
        val http = RecordingExecutor { request ->
            when {
                request.method == "PATCH" -> HttpResponse(
                    200,
                    """[{"id":"p-me","room_id":"room-1",
                        "user_id":"acct-me","display_name":"Me",
                        "score":25,"correct_count":2,
                        "answers":[
                          {"questionIndex":0,"correct":true,
                           "timeMs":1000,"extra":"kept"},
                          {"questionIndex":1,"correct":true,
                           "timeMs":0}],
                        "joined_at":"2026-12-28T00:00:00Z",
                        "left_at":null}]""",
                )
                request.url.contains("live_room_players") -> HttpResponse(
                    200,
                    """[{"id":"p-me","room_id":"room-1",
                        "user_id":"acct-me","display_name":"Me",
                        "score":10,"correct_count":1,
                        "answers":[{"questionIndex":0,"correct":true,
                                    "timeMs":1000,"extra":"kept"}],
                        "joined_at":"2026-12-28T00:00:00Z",
                        "left_at":null}]""",
                )
                else -> HttpResponse(200, roomRow("active", index = 1))
            }
        }
        val updated = supabase(http).submitLiveRoomAnswer(
            me, "room-1", LiveRoomAnswer(1, correct = true, timeMs = 0),
            LIVE_QUESTION_TIME_LIMIT_MS, "token",
        )
        assertEquals(25, updated.score)
        assertEquals(2, updated.answers.size)
        val patch = http.requests.single { it.method == "PATCH" }
        assertTrue(patch.url.contains("score=eq.10"))
        val body = Json.parseToJsonElement(patch.body!!).jsonObject
        val answers = body["answers"]!!.jsonArray
        assertEquals(2, answers.size)
        // Stored answer preserved verbatim, unknown fields included.
        assertEquals(
            "kept",
            answers[0].jsonObject["extra"]!!.jsonPrimitive.content,
        )
        assertEquals(
            "1",
            answers[1].jsonObject["questionIndex"]!!.jsonPrimitive.content,
        )
    }

    @Test fun `supabase duplicate answer never patches`() = runBlocking {
        val http = RecordingExecutor { request ->
            when {
                request.url.contains("live_room_players") -> HttpResponse(
                    200,
                    """[{"id":"p-me","room_id":"room-1",
                        "user_id":"acct-me","display_name":"Me",
                        "score":15,"correct_count":1,
                        "answers":[{"questionIndex":0,"correct":true,
                                    "timeMs":0}],
                        "joined_at":"2026-12-28T00:00:00Z",
                        "left_at":null}]""",
                )
                else -> HttpResponse(200, roomRow("active", index = 0))
            }
        }
        expectConflict {
            supabase(http).submitLiveRoomAnswer(
                me, "room-1", LiveRoomAnswer(0, true, 0),
                LIVE_QUESTION_TIME_LIMIT_MS, "token",
            )
        }
        assertTrue(http.requests.none { it.method == "PATCH" })
    }

    @Test fun `supabase questions read snapshot rpc with room token`() =
        runBlocking {
            val http = RecordingExecutor { request ->
                when {
                    request.url.contains("read_shared_resource") ->
                        HttpResponse(
                            200,
                            """{"title":"Biology","resourceType":"deck",
                                "payload":{"version":1,
                                  "resourceType":"deck","title":"Biology",
                                  "questions":[
                                    {"id":"q1","type":"multiple-choice",
                                     "question":"One?","answer":"A",
                                     "options":["A","B"],
                                     "difficulty":"easy"},
                                    {"id":"q2","type":"true-false",
                                     "question":"Two?","answer":"True",
                                     "difficulty":"easy"},
                                    {"id":"q3","type":"flashcard",
                                     "question":"Card","answer":"Back",
                                     "difficulty":"easy"}]}}""",
                        )
                    else -> HttpResponse(200, roomRow("lobby"))
                }
            }
            val questions = supabase(http)
                .liveRoomQuestions(me, room(), "token")
            assertEquals(2, questions.size)
            val rpc = http.requests.single {
                it.url.contains("read_shared_resource")
            }
            assertEquals("POST", rpc.method)
            val body = Json.parseToJsonElement(rpc.body!!).jsonObject
            assertEquals("snap-1", body["p_token"]!!.jsonPrimitive.content)
            assertTrue(
                http.requests.none { it.url.contains("join_live_room") },
            )
        }

    @Test fun `supabase leave marks player then migrates host`() = runBlocking {
        var patches = 0
        val http = RecordingExecutor { request ->
            when {
                request.method == "PATCH" &&
                    request.url.contains("live_room_players") -> {
                    patches++
                    HttpResponse(200, """[{"id":"p-me"}]""")
                }
                request.method == "PATCH" -> {
                    patches++
                    HttpResponse(
                        200,
                        roomRow("active").replace(
                            "\"host_id\":\"acct-me\"",
                            "\"host_id\":\"acct-friend\"",
                        ),
                    )
                }
                request.url.contains("live_room_players") ->
                    HttpResponse(200, playerRows())
                else -> HttpResponse(200, roomRow("active"))
            }
        }
        val left = supabase(http).leaveLiveRoom(me, "room-1", "token")
        assertEquals(friend, left.hostId)
        assertEquals(2, patches)
        val roomPatch = http.requests.last { it.method == "PATCH" }
        val body = Json.parseToJsonElement(roomPatch.body!!).jsonObject
        assertEquals(
            "acct-friend", body["host_id"]!!.jsonPrimitive.content,
        )
    }
}
