package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track X: duel create/play/submit. Pins web `1f31f7c`
 * (`duels.ts`, `duel-scoring.ts`, `social-helpers.ts`,
 * `duel-snapshot.ts`): friend-checked create with a
 * `share:<token>` snapshot, seeded selection over the full
 * native pool (flashcards included), score → time → hints with
 * the re-read race fix + stuck repair, decline/cancel/expire/
 * rematch/head-to-head. Fixture/fake/recording-executor only —
 * no live backend is touched or claimed.
 */
class DuelTest {

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")
    private val stranger = AccountId("acct-stranger")
    // Real clock: repository turn/expiry checks read wall time.
    private val now = System.currentTimeMillis()

    private fun question(
        id: String,
        type: QuestionType = QuestionType.MULTIPLE_CHOICE,
        answer: String = "A",
    ) = Question(
        id = QuestionId(id),
        type = type,
        question = "Q $id?",
        answer = answer,
        options = if (type == QuestionType.MULTIPLE_CHOICE) {
            listOf("A", "B", "C")
        } else {
            emptyList()
        },
        hint = "hint $id",
    )

    private fun deck(
        title: String = "Biology",
        questions: List<Question> = (1..12).map { question("q$it") } +
            question("q-card", QuestionType.FLASHCARD),
    ) = Deck(
        id = DeckId("deck-1"),
        title = title,
        subject = "Science",
        questions = questions,
    )

    private fun fakeGraph(): FakeSocialTransport {
        val transport = FakeSocialTransport(clock = { now })
        transport.seedProfile(SocialProfile(me, "Me", "me"))
        transport.seedProfile(SocialProfile(friend, "Friend", "friend"))
        transport.seedProfile(SocialProfile(stranger, "Stranger", "stranger"))
        transport.seedFriendship(me, friend, FriendshipState.ACCEPTED)
        return transport
    }

    private fun repository(
        transport: SocialTransport,
    ) = SocialRepository(
        transport = transport,
        gates = FeatureGates.closed(),
        config = null,
        profileProvider = { ProfileKind.ACCOUNT },
        sessionProvider = {
            Session(
                accountId = me,
                email = "me@example.com",
                accessToken = "fake-access",
                refreshToken = "fake-refresh",
                expiresAtEpochMs = Long.MAX_VALUE / 2,
                authenticatedAtEpochMs = 0L,
            )
        },
        allowFakeTransportWithoutEvidence = true,
    )

    private fun result(
        score: Int,
        timeMs: Long = 60_000,
        hints: Int = 0,
        total: Int = 10,
    ) = DuelResult(score, total, timeMs, hints)

    // -- scoring (web duel-scoring.ts) --

    @Test
    fun `winner is score then time then hints, dead tie draws`() {
        assertEquals(
            DuelOutcome.CHALLENGER,
            decideDuelWinner(result(8), result(7, timeMs = 1)),
        )
        assertEquals(
            DuelOutcome.CHALLENGED,
            decideDuelWinner(result(8, timeMs = 90_000), result(8)),
        )
        assertEquals(
            DuelOutcome.CHALLENGER,
            decideDuelWinner(result(8, hints = 1), result(8, hints = 3)),
        )
        assertEquals(
            DuelOutcome.DRAW,
            decideDuelWinner(result(8, hints = 2), result(8, hints = 2)),
        )
        assertEquals(
            DuelOutcome.INCOMPLETE,
            decideDuelWinner(result(8), null),
        )
        assertEquals(
            DuelOutcome.INCOMPLETE,
            decideDuelWinner(null, result(8)),
        )
    }

    @Test
    fun `seed, rematch seed, expiry and time format mirror web`() {
        val seed = createDuelSeed { bytes ->
            bytes.indices.forEach { bytes[it] = it.toByte() }
        }
        assertEquals("duel-0001020304050607", seed)
        assertTrue(rematchSeed("duel-x", now).startsWith("duel-x-rematch-"))
        assertTrue(isDuelExpired(now, now))
        assertFalse(isDuelExpired(now + 1, now))
        assertFalse(isDuelExpired(0, now))
        assertEquals("83s".let { "1:23" }, formatDuelTime(83_000))
        assertEquals("45s", formatDuelTime(45_000))
    }

    @Test
    fun `snapshot id encoding mirrors web`() {
        assertEquals(
            DuelSnapshotRef.Share("tok"),
            parseDuelSnapshotId("share: tok "),
        )
        assertEquals(
            DuelSnapshotRef.Local("deck-1"),
            parseDuelSnapshotId("local:deck-1"),
        )
        assertEquals(
            DuelSnapshotRef.Local("bare"),
            parseDuelSnapshotId("bare"),
        )
        assertNull(parseDuelSnapshotId("  "))
        assertNull(parseDuelSnapshotId("share:"))
        assertEquals("share:tok", encodeShareSnapshotId(" tok "))
        assertEquals("local:deck-1", encodeLocalSnapshotId("deck-1"))
    }

    // -- pool / selection / snapshot --

    @Test
    fun `duel pool includes flashcards, selection is seeded`() {
        val pool = duelPlayableQuestions(deck())
        assertEquals(13, pool.size)
        assertTrue(pool.any { it.type == QuestionType.FLASHCARD })
        val a = selectDuelQuestions(pool, "duel-seed", 10)
        val b = selectDuelQuestions(pool, "duel-seed", 10)
        assertEquals(a.map { it.id }, b.map { it.id })
        assertEquals(10, a.size)
        assertTrue(selectDuelQuestions(pool, "duel-seed", 0).isEmpty())
        // Same shuffle primitive as live rooms / web seededShuffle.
        assertEquals(
            liveSeededShuffle(pool, "duel-seed").take(10).map { it.id },
            a.map { it.id },
        )
    }

    @Test
    fun `duel snapshot round-trips flashcards`() {
        val snapshot = buildDuelDeckSnapshot(deck())
        val rows = snapshot["questions"]!!.jsonArray
        assertEquals(13, rows.size)
        val parsed = parseDuelSnapshotQuestions(snapshot)
        assertEquals(13, parsed.size)
        assertTrue(parsed.any { it.type == QuestionType.FLASHCARD })
        // Live-room parse still drops the flashcard.
        assertEquals(12, parseLiveSnapshotQuestions(snapshot).size)
    }

    // -- fake transport flow --

    @Test
    fun `create is friend-checked and self-checked`() = runBlocking {
        val transport = fakeGraph()
        val repo = repository(transport)
        try {
            repo.createDuel(stranger, deck(), 10)
            fail("non-friend duel must be refused")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.NOT_FRIENDS, e.failure)
        }
        try {
            repo.createDuel(me, deck(), 10)
            fail("self duel must be refused")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.SELF_ACTION, e.failure)
        }
        // Blocked friend is refused too.
        repo.block(friend)
        try {
            repo.createDuel(friend, deck(), 10)
            fail("blocked duel must be refused")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.NOT_FRIENDS, e.failure)
        }
    }

    @Test
    fun `create publishes share snapshot and clamps count`() = runBlocking {
        val transport = fakeGraph()
        val repo = repository(transport)
        val created = repo.createDuel(friend, deck(), 20, seed = "duel-s1")
        assertTrue(created.publishedSnapshot)
        assertTrue(created.duel.deckSnapshotId.startsWith("share:"))
        assertEquals(13, created.duel.questionCount)
        assertEquals("duel-s1", created.duel.seed)
        assertEquals(DuelState.INVITED, created.duel.state)
        assertEquals(me, created.duel.challengerId)
        assertEquals(friend, created.duel.challengedId)
        assertTrue(created.duel.expiresAtEpochMs > now)
        assertTrue(created.duel.casual)
        assertFalse(created.duel.serverVerified)
        // The snapshot link resolves and carries the duel pool.
        val token = created.duel.deckSnapshotId.removePrefix("share:")
        val link = transport.shareLink(token, "fake-access")
        assertEquals("anyone", link?.visibility)
        assertTrue(link!!.resourceId.startsWith("duel:"))
        val payload = Json.parseToJsonElement(link.payloadJson!!).jsonObject
        assertEquals(13, parseDuelSnapshotQuestions(payload).size)
    }

    @Test
    fun `create falls back to local snapshot when publish fails`() =
        runBlocking {
            val transport = fakeGraph()
            val repo = repository(transport)
            // Blank title fails the share-link title guard, exactly
            // the publish-failure path web falls back on.
            val created = repo.createDuel(friend, deck(title = ""), 5)
            assertFalse(created.publishedSnapshot)
            assertEquals("local:deck-1", created.duel.deckSnapshotId)
            assertEquals(5, created.duel.questionCount)
        }

    @Test
    fun `both submits complete with tie-break winner`() = runBlocking {
        val transport = fakeGraph()
        val repo = repository(transport)
        val created = repo.createDuel(friend, deck(), 10).duel
        // Challenged plays first (transport-level, as friend).
        val afterFriend = transport.submitDuelResult(
            friend, created.id, result(8, timeMs = 50_000), "t",
        )
        assertEquals(DuelState.ACTIVE, afterFriend.state)
        assertNull(afterFriend.winnerId)
        // Same score, slower: friend wins on time.
        val done = repo.submitDuelResult(
            created.id, result(8, timeMs = 70_000),
        )
        assertEquals(DuelState.FINISHED, done.state)
        assertEquals(friend, done.winnerId)
        assertEquals(8, done.myScore)
        assertEquals(8, done.opponentScore)
        // A third submit conflicts; the result cannot be overwritten.
        try {
            repo.submitDuelResult(created.id, result(10))
            fail("double submit must conflict")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.CONFLICT, e.failure)
        }
    }

    @Test
    fun `decline and cancel are side and pending guarded`() = runBlocking {
        val transport = fakeGraph()
        val repo = repository(transport)
        val first = repo.createDuel(friend, deck(), 5).duel
        // Challenger cannot decline own challenge.
        try {
            repo.declineDuel(first.id)
            fail("challenger decline must conflict")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.CONFLICT, e.failure)
        }
        val declined = transport.declineDuel(friend, first.id, "t")
        assertEquals(DuelState.DECLINED, declined.state)

        val second = repo.createDuel(friend, deck(), 5).duel
        val cancelled = repo.cancelDuel(second.id)
        assertEquals(DuelState.DECLINED, cancelled.state)
        // No longer pending: cancel again conflicts.
        try {
            repo.cancelDuel(second.id)
            fail("re-cancel must conflict")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.CONFLICT, e.failure)
        }
    }

    @Test
    fun `expired duel cannot be played or submitted`() = runBlocking {
        val transport = fakeGraph()
        val repo = repository(transport)
        val created = repo.createDuel(friend, deck(), 5).duel
        transport.seedDuel(
            created.copy(expiresAtEpochMs = now - 1),
        )
        // List sweep marks it expired.
        val listed = repo.duels().single { it.id == created.id }
        assertEquals(DuelState.EXPIRED, listed.state)
        assertFalse(listed.isMyTurn(me, now))
        try {
            repo.submitDuelResult(created.id, result(5, total = 5))
            fail("expired submit must conflict")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.CONFLICT, e.failure)
        }
        try {
            repo.duelQuestions(listed, listOf(deck()))
            fail("expired play must conflict")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.CONFLICT, e.failure)
        }
    }

    @Test
    fun `stuck active duel is repaired on read and list`() = runBlocking {
        val transport = fakeGraph()
        val repo = repository(transport)
        val created = repo.createDuel(friend, deck(), 10).duel
        // Both scores posted, still active: the two-submit wedge.
        transport.seedDuel(
            created.copy(
                state = DuelState.ACTIVE,
                statusWire = "active",
                challengerResult = result(9),
                challengedResult = result(7),
            ),
        )
        val repaired = repo.duel(created.id)
        assertEquals(DuelState.FINISHED, repaired.state)
        assertEquals(me, repaired.winnerId)
    }

    @Test
    fun `rematch reuses snapshot with fresh seed, head-to-head counts`() =
        runBlocking {
            val transport = fakeGraph()
            val repo = repository(transport)
            val created = repo.createDuel(friend, deck(), 10, seed = "duel-a").duel
            transport.submitDuelResult(friend, created.id, result(6), "t")
            val done = repo.submitDuelResult(created.id, result(9))
            val rematch = repo.createRematch(done)
            assertEquals(done.deckSnapshotId, rematch.deckSnapshotId)
            assertTrue(rematch.seed.startsWith("duel-a-rematch-"))
            assertEquals(friend, rematch.challengedId)
            assertEquals(DuelState.INVITED, rematch.state)

            val h2h = repo.headToHead(friend)
            assertEquals(1, h2h.wins)
            assertEquals(0, h2h.losses)
            assertEquals(1, h2h.total)
            val stats = headToHeadStats(repo.duels(), me, friend)
            assertEquals(90, stats.bestPercentage)
            assertEquals(1, stats.currentWinStreak)
        }

    @Test
    fun `duel questions resolve local and seeded share pools`() =
        runBlocking {
            val transport = fakeGraph()
            val repo = repository(transport)
            // Local fallback duel: questions from the local deck.
            val local = repo.createDuel(friend, deck(title = ""), 5).duel
            val fromLocal = repo.duelQuestions(local, listOf(deck()))
            assertEquals(5, fromLocal.size)
            assertEquals(
                selectDuelQuestions(
                    duelPlayableQuestions(deck()), local.seed, 5,
                ).map { it.id },
                fromLocal.map { it.id },
            )
            // Share duel: seeded snapshot pool in the fake.
            val shared = repo.createDuel(friend, deck(), 5).duel
            transport.seedDuelQuestions(
                shared.deckSnapshotId,
                duelPlayableQuestions(deck()),
            )
            val fromShare = repo.duelQuestions(shared, emptyList())
            assertEquals(5, fromShare.size)
            // Already played: no second attempt.
            repo.submitDuelResult(shared.id, result(5, total = 5))
            val played = repo.duel(shared.id)
            try {
                repo.duelQuestions(played, emptyList())
                fail("played duel must not replay")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.CONFLICT, e.failure)
            }
        }

    // -- Supabase wire shapes --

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
        SupabaseDuelTransport(config, FeatureGates.live(), http, clock = { now })

    private fun duelRow(
        status: String = "pending",
        challengerScore: String = "null",
        challengedScore: String = "null",
        challengerTime: String = "null",
        challengedTime: String = "null",
        winner: String = "null",
    ) = """[{"id":"duel-1","challenger_id":"acct-me",
        "challenged_id":"acct-friend","deck_snapshot_id":"share:tok123",
        "deck_title":"Biology","question_count":10,"seed":"duel-s1",
        "status":"$status","challenger_score":$challengerScore,
        "challenger_time_ms":$challengerTime,"challenger_hints_used":1,
        "challenged_score":$challengedScore,
        "challenged_time_ms":$challengedTime,"challenged_hints_used":0,
        "winner_id":$winner,"expires_at":"2027-01-04T00:00:00Z",
        "created_at":"2026-12-28T00:00:00Z"}]"""

    @Test
    fun `supabase create checks friendship then inserts duel`() = runBlocking {
        val http = RecordingExecutor { request ->
            when {
                request.url.contains("/friendships") -> HttpResponse(
                    200, """[{"status":"accepted","blocked_by":null}]""",
                )
                request.url.contains("/profiles") -> HttpResponse(
                    200,
                    """[{"id":"acct-friend","display_name":"Friend",
                        "username":"friend"}]""",
                )
                else -> HttpResponse(201, duelRow())
            }
        }
        val duel = supabase(http).createDuel(
            me, friend, "share:tok123", "Biology", 10, "duel-s1", "token",
        )
        assertEquals("Friend", duel.opponent.displayName)
        assertEquals(DuelState.INVITED, duel.state)
        val insert = http.requests.first { it.method == "POST" }
        assertTrue(insert.url.contains("/rest/v1/duels"))
        val body = Json.parseToJsonElement(insert.body!!).jsonObject
        assertEquals(
            "acct-me",
            body["challenger_id"]!!.jsonPrimitive.content,
        )
        assertEquals(
            "share:tok123",
            body["deck_snapshot_id"]!!.jsonPrimitive.content,
        )
        assertEquals(
            "10", body["question_count"]!!.jsonPrimitive.content,
        )
        assertEquals("duel-s1", body["seed"]!!.jsonPrimitive.content)
    }

    @Test
    fun `supabase create refuses non-friend before insert`() = runBlocking {
        val http = RecordingExecutor {
            HttpResponse(200, """[{"status":"pending","blocked_by":null}]""")
        }
        try {
            supabase(http).createDuel(
                me, stranger, "share:tok", "Biology", 10, "s", "token",
            )
            fail("non-friend create must be refused")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.NOT_FRIENDS, e.failure)
        }
        assertTrue(http.requests.none { it.method == "POST" })
    }

    @Test
    fun `supabase submit re-reads and completes on opponent result`() =
        runBlocking {
            var reads = 0
            val http = RecordingExecutor { request ->
                when {
                    request.method == "PATCH" -> HttpResponse(
                        200,
                        duelRow(
                            status = "completed",
                            challengerScore = "8",
                            challengedScore = "8",
                            challengerTime = "70000",
                            challengedTime = "50000",
                            winner = "\"acct-friend\"",
                        ),
                    )
                    request.url.contains("/profiles") -> HttpResponse(
                        200,
                        """[{"id":"acct-friend","display_name":"Friend",
                            "username":"friend"}]""",
                    )
                    else -> {
                        reads++
                        // First read: opponent not in yet. Re-read:
                        // opponent submitted meanwhile (race fix).
                        if (reads == 1) {
                            HttpResponse(200, duelRow(status = "active"))
                        } else {
                            HttpResponse(
                                200,
                                duelRow(
                                    status = "active",
                                    challengedScore = "8",
                                    challengedTime = "50000",
                                ),
                            )
                        }
                    }
                }
            }
            val done = supabase(http).submitDuelResult(
                me, "duel-1", result(8, timeMs = 70_000, hints = 1), "token",
            )
            assertEquals(DuelState.FINISHED, done.state)
            assertEquals(friend, done.winnerId)
            assertEquals(2, reads)
            val patch = http.requests.first { it.method == "PATCH" }
            assertTrue(patch.url.contains("status=in.(pending,active)"))
            assertTrue(patch.url.contains("challenger_score=is.null"))
            val body = Json.parseToJsonElement(patch.body!!).jsonObject
            assertEquals(
                "completed", body["status"]!!.jsonPrimitive.content,
            )
            assertEquals(
                "acct-friend", body["winner_id"]!!.jsonPrimitive.content,
            )
            assertEquals(
                "8", body["challenger_score"]!!.jsonPrimitive.content,
            )
            assertEquals(
                "70000", body["challenger_time_ms"]!!.jsonPrimitive.content,
            )
            assertEquals(
                "1", body["challenger_hints_used"]!!.jsonPrimitive.content,
            )
        }

    @Test
    fun `supabase decline cancel expire guards and head-to-head`() =
        runBlocking {
            val http = RecordingExecutor { request ->
                when {
                    request.url.contains("winner_id") -> HttpResponse(
                        200,
                        """[{"winner_id":"acct-me"},{"winner_id":null},
                            {"winner_id":"acct-friend"}]""",
                    )
                    request.url.contains("/profiles") -> HttpResponse(
                        200,
                        """[{"id":"acct-friend","display_name":"Friend",
                            "username":"friend"}]""",
                    )
                    else -> HttpResponse(
                        200, duelRow(status = "declined"),
                    )
                }
            }
            val transport = supabase(http)
            transport.declineDuel(me, "duel-1", "token")
            transport.cancelDuel(me, "duel-1", "token")
            transport.markDuelExpired(me, "duel-1", "token")
            val patches = http.requests.filter { it.method == "PATCH" }
            assertTrue(
                patches[0].url.contains(
                    "challenged_id=eq.acct-me&status=eq.pending",
                ),
            )
            assertTrue(
                patches[1].url.contains(
                    "challenger_id=eq.acct-me&status=eq.pending",
                ),
            )
            assertTrue(
                patches[2].url.contains("status=in.(pending,active)"),
            )
            val h2h = transport.headToHead(me, friend, "token")
            assertEquals(1, h2h.wins)
            assertEquals(1, h2h.losses)
            assertEquals(1, h2h.draws)
            assertEquals(3, h2h.total)
        }

    @Test
    fun `supabase duel questions read share snapshot rpc`() = runBlocking {
        val payload = buildDuelDeckSnapshot(deck())
        val http = RecordingExecutor { request ->
            when {
                request.url.contains("read_shared_resource") -> HttpResponse(
                    200,
                    """{"resourceType":"deck","payload":$payload}""",
                )
                else -> HttpResponse(200, duelRow())
            }
        }
        val duel = Duel(
            id = "duel-1",
            opponent = SocialProfile(friend, "Friend", "friend"),
            state = DuelState.INVITED,
            challengerId = me,
            challengedId = friend,
            deckSnapshotId = "share:tok123",
            deckTitle = "Biology",
            questionCount = 10,
            seed = "duel-s1",
        )
        val questions = supabase(http).duelQuestions(
            me, duel, emptyList(), "token",
        )
        assertEquals(10, questions.size)
        assertEquals(
            selectDuelQuestions(
                parseDuelSnapshotQuestions(payload), "duel-s1", 10,
            ).map { it.id },
            questions.map { it.id },
        )
        val rpc = http.requests.first {
            it.url.contains("read_shared_resource")
        }
        assertTrue(rpc.body!!.contains("tok123"))
    }
}
