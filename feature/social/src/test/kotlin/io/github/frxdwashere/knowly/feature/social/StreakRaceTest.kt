package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track AG: streak races. Pins web `e12f1dc`
 * (`streak-races.ts`, `streak-race-logic.ts`, route load +
 * `social-sync.ts`): friend-checked create (7/14/30), player-B
 * accept starts the clock, decline/withdraw/cancel all land
 * cancelled, daily rows upsert idempotently, backfill from
 * local studyDays, first-miss-loses / same-day-draw /
 * both-finish-draw evaluation, and the server guard's
 * recompute-the-winner rule. Fixture/fake/recording-executor
 * only — no live backend is touched or claimed.
 */
class StreakRaceTest {

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")
    private val stranger = AccountId("acct-stranger")
    private val zone: ZoneId = ZoneId.of("Asia/Manila")
    // Fixed "today": 2026-12-29 (Tue) in Manila.
    private val today: LocalDate = LocalDate.of(2026, 12, 29)
    private val now: Long = today.atTime(10, 0).atZone(zone)
        .toInstant().toEpochMilli()

    private fun profile(id: AccountId) = SocialProfile(
        id,
        displayName = when (id) {
            me -> "Me"
            friend -> "Ana"
            else -> "Stranger"
        },
        username = id.value,
    )

    private fun fake(
        friends: Set<Pair<AccountId, AccountId>> =
            setOf(me to friend, friend to me),
    ) = FakeStreakRaceTransport(
        clock = { now },
        zone = zone,
        areFriends = { a, b -> (a to b) in friends },
        profileOf = ::profile,
    )

    private fun repository(
        transport: StreakRaceTransport,
        profile: ProfileKind = ProfileKind.ACCOUNT,
        signedIn: Boolean = true,
    ) = StreakRaceRepository(
        transport = transport,
        gates = FeatureGates.closed(),
        config = null,
        profileProvider = { profile },
        sessionProvider = {
            if (!signedIn) {
                null
            } else {
                Session(
                    accountId = me,
                    email = "me@example.com",
                    accessToken = "fake-access",
                    refreshToken = "fake-refresh",
                    expiresAtEpochMs = Long.MAX_VALUE / 2,
                    authenticatedAtEpochMs = 0L,
                )
            }
        },
        allowFakeTransportWithoutEvidence = true,
        todayProvider = { today },
        zone = zone,
    )

    private fun race(
        id: String = "race-1",
        a: AccountId = me,
        b: AccountId = friend,
        status: StreakRaceStatus = StreakRaceStatus.ACTIVE,
        duration: Int = 7,
        start: LocalDate = today.minusDays(2),
        winner: AccountId? = null,
        createdAt: Long = now,
    ): StreakRace {
        val started = if (status == StreakRaceStatus.PENDING) {
            null
        } else {
            start.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        }
        return StreakRace(
            id = id,
            playerAId = a,
            playerBId = b,
            durationDays = duration,
            status = status,
            startedAtEpochMs = started,
            endsAtEpochMs = started?.let {
                start.plusDays((duration - 1).toLong()).atTime(9, 0)
                    .atZone(zone).toInstant().toEpochMilli()
            },
            winnerId = winner,
            createdAtEpochMs = createdAt,
            updatedAtEpochMs = createdAt,
            opponent = profile(if (a == me) b else a),
        )
    }

    private fun day(
        raceId: String,
        user: AccountId,
        date: LocalDate,
        completed: Boolean = true,
    ) = StreakRaceDay(
        id = "day-$raceId-${user.value}-$date",
        raceId = raceId,
        userId = user,
        day = date.toString(),
        completed = completed,
        completedAtEpochMs = now,
    )

    private fun assertFailure(
        expected: SocialFailure,
        block: suspend () -> Unit,
    ) {
        try {
            runBlocking { block() }
            fail("expected SocialException $expected")
        } catch (e: SocialException) {
            assertEquals(expected, e.failure)
        }
    }

    // -- pure logic (web streak-race-logic.ts) --

    @Test
    fun evaluateFirstMissLosesBothMissDrawsFutureNeverJudged() {
        val start = "2026-12-27"
        val both = setOf("2026-12-27", "2026-12-28", "2026-12-29")
        assertEquals(
            StreakRaceOutcome.Ongoing,
            evaluateStreakRace(7, start, both, both, today),
        )
        // A misses day 2 while B studied: B wins, missed day named.
        assertEquals(
            StreakRaceOutcome.BWon("2026-12-28"),
            evaluateStreakRace(
                7, start,
                setOf("2026-12-27", "2026-12-29"), both, today,
            ),
        )
        assertEquals(
            StreakRaceOutcome.AWon("2026-12-28"),
            evaluateStreakRace(
                7, start, both,
                setOf("2026-12-27", "2026-12-29"), today,
            ),
        )
        // Both miss the same day: draw.
        assertEquals(
            StreakRaceOutcome.Draw("2026-12-28"),
            evaluateStreakRace(
                7, start,
                setOf("2026-12-27"), setOf("2026-12-27"), today,
            ),
        )
        // Missing TODAY already decides locally (web rule); the
        // server may still refuse completion until UTC passes.
        assertEquals(
            StreakRaceOutcome.BWon("2026-12-29"),
            evaluateStreakRace(
                7, start,
                setOf("2026-12-27", "2026-12-28"), both, today,
            ),
        )
        // Future days are never judged: race starting tomorrow.
        assertEquals(
            StreakRaceOutcome.Ongoing,
            evaluateStreakRace(7, "2026-12-30", emptySet(), emptySet(), today),
        )
        // Both complete every day through the final day: draw.
        val week = raceDayKeys(7, "2026-12-23").toSet()
        assertEquals(
            StreakRaceOutcome.Draw(null),
            evaluateStreakRace(7, "2026-12-23", week, week, today),
        )
        assertEquals("2027-01-02", raceEndKey(7, "2026-12-27"))
        assertEquals(30, raceDayKeys(30, "2026-12-27").size)
    }

    @Test
    fun backfillKeysStayInsideWindowAndNotFuture() {
        val studyDays = mapOf(
            "2026-12-26" to 5, // before window
            "2026-12-27" to 3,
            "2026-12-28" to 0, // no study
            "2026-12-29" to 1,
            "2026-12-30" to 9, // future
        )
        assertEquals(
            listOf("2026-12-27", "2026-12-29"),
            raceDaysToBackfill(7, "2026-12-27", studyDays, today),
        )
    }

    @Test
    fun summaryCountsOnlyWindowDaysAndSplitsSections() {
        val active = race()
        val summary = summarizeStreakRaceDays(
            active,
            listOf(
                day(active.id, me, today.minusDays(2)),
                day(active.id, me, today.minusDays(1)),
                day(active.id, me, today.minusDays(5)), // outside
                day(active.id, friend, today.minusDays(2)),
                day(active.id, friend, today, completed = false),
            ),
            today,
            zone,
        )!!
        assertEquals(2, summary.aCount)
        assertEquals(1, summary.bCount)
        assertEquals(3, summary.daysPlayed)
        assertEquals(false, summary.studiedTodayA)
        assertEquals(false, summary.studiedTodayB)
        assertEquals(
            StreakRaceOutcome.AWon(today.minusDays(1).toString()),
            summary.outcome,
        )
        assertNull(
            summarizeStreakRaceDays(
                race(status = StreakRaceStatus.PENDING),
                emptyList(), today, zone,
            ),
        )

        val incoming = race(
            id = "in", a = friend, b = me,
            status = StreakRaceStatus.PENDING,
        )
        val waiting = race(id = "wait", status = StreakRaceStatus.PENDING)
        val done = race(
            id = "done", status = StreakRaceStatus.COMPLETED,
            winner = me,
        )
        val cancelled = race(
            id = "cx", status = StreakRaceStatus.CANCELLED,
        )
        val sections = splitStreakRaceSections(
            listOf(incoming, waiting, active, done, cancelled), me,
        )
        assertEquals(listOf("in"), sections.incoming.map { it.id })
        assertEquals(listOf("wait"), sections.waiting.map { it.id })
        assertEquals(listOf(active.id), sections.active.map { it.id })
        assertEquals(
            listOf("done", "cx"), sections.finished.map { it.id },
        )
    }

    // -- fake transport rules --

    @Test
    fun createChecksSelfDurationAndFriendship() = runBlocking {
        val transport = fake()
        val created = transport.createStreakRace(me, friend, 14, "t")
        assertEquals(StreakRaceStatus.PENDING, created.status)
        assertEquals(me, created.playerAId)
        assertEquals(friend, created.playerBId)
        assertEquals(14, created.durationDays)
        assertNull(created.startedAtEpochMs)
        assertEquals("Ana", created.opponent.displayName)

        assertFailure(SocialFailure.SELF_ACTION) {
            transport.createStreakRace(me, me, 7, "t")
        }
        assertFailure(SocialFailure.NOT_FRIENDS) {
            transport.createStreakRace(me, stranger, 7, "t")
        }
        try {
            transport.createStreakRace(me, friend, 10, "t")
            fail("duration 10 must be refused")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("7, 14 or 30"))
        }
    }

    @Test
    fun acceptIsPlayerBOnlyAndStartsClock() = runBlocking {
        val transport = fake()
        val created = transport.createStreakRace(me, friend, 7, "t")
        // Player A cannot accept their own challenge.
        assertFailure(SocialFailure.CONFLICT) {
            transport.acceptStreakRace(me, created.id, "t")
        }
        val accepted = transport.acceptStreakRace(friend, created.id, "t")
        assertEquals(StreakRaceStatus.ACTIVE, accepted.status)
        assertEquals(now, accepted.startedAtEpochMs)
        // ends_at = start + duration − 1 day (web setDate rule).
        assertEquals(
            today.plusDays(6).toString(),
            accepted.endDayKey(zone),
        )
        assertEquals(today.toString(), accepted.startDayKey(zone))
        // Second accept conflicts; stranger cannot even read it.
        assertFailure(SocialFailure.CONFLICT) {
            transport.acceptStreakRace(friend, created.id, "t")
        }
        assertFailure(SocialFailure.NOT_MEMBER) {
            transport.streakRace(stranger, created.id, "t")
        }
        assertFailure(SocialFailure.NOT_MEMBER) {
            transport.streakRace(me, "missing", "t")
        }
    }

    @Test
    fun cancelCoversDeclineWithdrawAndActiveButNotTerminal() =
        runBlocking {
            val transport = fake()
            // Decline: player B on pending.
            val declined = transport.createStreakRace(me, friend, 7, "t")
            assertEquals(
                StreakRaceStatus.CANCELLED,
                transport.cancelStreakRace(friend, declined.id, "t").status,
            )
            // Withdraw: player A on pending.
            val withdrawn = transport.createStreakRace(me, friend, 7, "t")
            assertEquals(
                StreakRaceStatus.CANCELLED,
                transport.cancelStreakRace(me, withdrawn.id, "t").status,
            )
            // Cancel active: either player.
            val active = transport.createStreakRace(me, friend, 30, "t")
            transport.acceptStreakRace(friend, active.id, "t")
            assertEquals(
                StreakRaceStatus.CANCELLED,
                transport.cancelStreakRace(me, active.id, "t").status,
            )
            // Terminal rows refuse further transitions.
            assertFailure(SocialFailure.CONFLICT) {
                transport.cancelStreakRace(me, active.id, "t")
            }
            assertFailure(SocialFailure.CONFLICT) {
                transport.acceptStreakRace(friend, declined.id, "t")
            }
        }

    @Test
    fun dayRowsUpsertIdempotentlyAndStayInWindow() = runBlocking {
        val transport = fake()
        val created = transport.createStreakRace(me, friend, 7, "t")
        // Pending race: no day rows yet.
        assertFailure(SocialFailure.CONFLICT) {
            transport.markRaceDayStudied(
                me, created.id, today.toString(), "t",
            )
        }
        transport.acceptStreakRace(friend, created.id, "t")
        val first = transport.markRaceDayStudied(
            me, created.id, today.toString(), "t",
        )
        val again = transport.markRaceDayStudied(
            me, created.id, today.toString(), "t",
        )
        assertEquals(first.id, again.id)
        assertEquals(
            1, transport.streakRaceDays(me, created.id, "t").size,
        )
        // Far outside the window / far future: refused.
        assertFailure(SocialFailure.CONFLICT) {
            transport.markRaceDayStudied(
                me, created.id, today.minusDays(10).toString(), "t",
            )
        }
        assertFailure(SocialFailure.CONFLICT) {
            transport.markRaceDayStudied(
                me, created.id, today.plusDays(10).toString(), "t",
            )
        }
        assertFailure(SocialFailure.NOT_MEMBER) {
            transport.markRaceDayStudied(
                stranger, created.id, today.toString(), "t",
            )
        }
    }

    @Test
    fun completionRecomputesWinnerAndRefusesUndecided() = runBlocking {
        val transport = fake()
        val active = race()
        transport.seedRace(active)
        // I studied all 3 judged days; Ana missed yesterday.
        for (offset in 2 downTo 0) {
            transport.seedDay(day(active.id, me, today.minusDays(offset.toLong())))
        }
        transport.seedDay(day(active.id, friend, today.minusDays(2)))
        transport.seedDay(day(active.id, friend, today))
        // Caller claims Ana won; the guard recomputes: I won.
        val completed = transport.completeStreakRace(
            me, active.id, friend, "t",
        )
        assertEquals(StreakRaceStatus.COMPLETED, completed.status)
        assertEquals(me, completed.winnerId)

        // Undecided race: completion is refused, stays active.
        val ongoing = race(id = "race-2")
        transport.seedRace(ongoing)
        for (offset in 2 downTo 0) {
            transport.seedDay(
                day(ongoing.id, me, today.minusDays(offset.toLong())),
            )
            transport.seedDay(
                day(ongoing.id, friend, today.minusDays(offset.toLong())),
            )
        }
        assertFailure(SocialFailure.CONFLICT) {
            transport.completeStreakRace(me, ongoing.id, me, "t")
        }
        assertEquals(
            StreakRaceStatus.ACTIVE,
            transport.streakRace(me, ongoing.id, "t").status,
        )
    }

    @Test
    fun listIsMineNewestFirstWithStatusFilter() = runBlocking {
        val transport = fake()
        transport.seedRace(
            race(id = "old", createdAt = now - 10_000),
        )
        transport.seedRace(
            race(
                id = "new", a = friend, b = me,
                status = StreakRaceStatus.PENDING,
                createdAt = now,
            ),
        )
        transport.seedRace(
            race(id = "theirs", a = friend, b = stranger),
        )
        assertEquals(
            listOf("new", "old"),
            transport.myStreakRaces(me, null, "t").map { it.id },
        )
        assertEquals(
            listOf("new"),
            transport.myStreakRaces(me, StreakRaceStatus.PENDING, "t")
                .map { it.id },
        )
    }

    // -- repository orchestration --

    @Test
    fun routeLoadBackfillsThenEvaluatesAndRefetches() = runBlocking {
        val transport = fake()
        val active = race()
        transport.seedRace(active)
        // Ana studied every judged day; I studied offline on the
        // first two (only in local studyDays) and missed today.
        for (offset in 2 downTo 0) {
            transport.seedDay(
                day(active.id, friend, today.minusDays(offset.toLong())),
            )
        }
        val studyDays = mapOf(
            today.minusDays(2).toString() to 4,
            today.minusDays(1).toString() to 2,
        )
        val listed = repository(transport).races(studyDays)
        val judged = listed.single()
        // Backfill wrote my two offline days, then evaluation
        // closed the race: Ana wins on my missed today.
        assertEquals(StreakRaceStatus.COMPLETED, judged.status)
        assertEquals(friend, judged.winnerId)
        val rows = transport.streakRaceDays(me, active.id, "t")
        assertEquals(
            2, rows.count { it.userId == me && it.completed },
        )
    }

    @Test
    fun routeLoadKeepsOngoingRaceActiveAfterBackfill() = runBlocking {
        val transport = fake()
        val active = race()
        transport.seedRace(active)
        for (offset in 2 downTo 0) {
            transport.seedDay(
                day(active.id, friend, today.minusDays(offset.toLong())),
            )
        }
        val studyDays = (2 downTo 0).associate {
            today.minusDays(it.toLong()).toString() to 3
        }
        val listed = repository(transport).races(studyDays)
        assertEquals(StreakRaceStatus.ACTIVE, listed.single().status)
        assertEquals(
            3,
            transport.streakRaceDays(me, active.id, "t")
                .count { it.userId == me },
        )
    }

    @Test
    fun syncAfterSessionMarksTodayAndNeverThrows() = runBlocking {
        val transport = fake()
        val active = race()
        transport.seedRace(active)
        for (offset in 2 downTo 1) {
            transport.seedDay(
                day(active.id, me, today.minusDays(offset.toLong())),
            )
            transport.seedDay(
                day(active.id, friend, today.minusDays(offset.toLong())),
            )
        }
        transport.seedDay(day(active.id, friend, today))
        val repo = repository(transport)
        assertEquals(
            1,
            repo.syncAfterSession(mapOf(today.toString() to 5)),
        )
        assertTrue(
            transport.streakRaceDays(me, active.id, "t")
                .any { it.userId == me && it.day == today.toString() },
        )
        // Signed out / demo: zero requests, zero synced.
        val before = transport.requestCount
        assertEquals(
            0,
            repository(transport, signedIn = false)
                .syncAfterSession(mapOf(today.toString() to 5)),
        )
        assertEquals(
            0,
            repository(transport, profile = ProfileKind.DEMO)
                .syncAfterSession(mapOf(today.toString() to 5)),
        )
        assertEquals(before, transport.requestCount)
    }

    @Test
    fun repositoryGatesDemoLocalAndSignedOut() {
        val transport = fake()
        for (repo in listOf(
            repository(transport, profile = ProfileKind.DEMO),
            repository(transport, profile = ProfileKind.LOCAL),
            repository(transport, signedIn = false),
        )) {
            try {
                runBlocking { repo.races() }
                fail("gated repository must refuse")
            } catch (e: Exception) {
                assertEquals(
                    "GateClosedException", e.javaClass.simpleName,
                )
            }
        }
        assertEquals(0, transport.requestCount)
    }

    // -- Supabase wire shape (recording executor) --

    private class RecordingHttp(
        private val handler: (HttpRequest) -> HttpResponse,
    ) : HttpExecutor {
        val requests = mutableListOf<HttpRequest>()
        override suspend fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return handler(request)
        }
    }

    private fun raceRowJson(
        status: String = "pending",
        startedAt: String? = null,
        endsAt: String? = null,
        winner: String? = null,
    ): String = """
        [{"id":"race-9","player_a_id":"acct-me",
          "player_b_id":"acct-friend","duration_days":7,
          "status":"$status",
          "started_at":${startedAt?.let { "\"$it\"" } ?: "null"},
          "ends_at":${endsAt?.let { "\"$it\"" } ?: "null"},
          "winner_id":${winner?.let { "\"$it\"" } ?: "null"},
          "created_at":"2026-12-27T01:00:00Z",
          "updated_at":"2026-12-27T01:00:00Z"}]
    """.trimIndent()

    private fun supabase(http: HttpExecutor) = SupabaseStreakRaceTransport(
        config = CloudConfig(
            projectUrl = "https://example.supabase.co",
            publishableKey = "sb_publishable_test",
        ),
        gates = FeatureGates.live(),
        http = http,
        clock = { now },
        zone = zone,
    )

    @Test
    fun supabaseCreateChecksFriendshipThenInserts() = runBlocking {
        val http = RecordingHttp { request ->
            when {
                request.url.contains("/friendships") -> HttpResponse(
                    200, """[{"status":"accepted","blocked_by":null}]""",
                )
                request.method == "POST" &&
                    request.url.endsWith("/rest/v1/streak_races") ->
                    HttpResponse(201, raceRowJson())
                request.url.contains("/profiles") -> HttpResponse(
                    200,
                    """[{"id":"acct-friend","display_name":"Ana",
                        "username":"ana_10"}]""",
                )
                else -> HttpResponse(404, "{}")
            }
        }
        val created = supabase(http).createStreakRace(me, friend, 7, "tok")
        assertEquals("race-9", created.id)
        assertEquals("Ana", created.opponent.displayName)
        val insert = http.requests.first { it.method == "POST" }
        val body = Json.parseToJsonElement(insert.body!!).jsonObject
        assertEquals(
            "acct-me", body["player_a_id"]!!.jsonPrimitive.content,
        )
        assertEquals(
            "acct-friend", body["player_b_id"]!!.jsonPrimitive.content,
        )
        assertEquals("7", body["duration_days"]!!.jsonPrimitive.content)
        // No status/clock/winner on insert: guard requires pending.
        assertNull(body["status"])
        assertNull(body["started_at"])
        assertNull(body["winner_id"])

        // Not friends: refused before any insert.
        val http2 = RecordingHttp { request ->
            if (request.url.contains("/friendships")) {
                HttpResponse(200, "[]")
            } else {
                HttpResponse(201, raceRowJson())
            }
        }
        assertFailure(SocialFailure.NOT_FRIENDS) {
            supabase(http2).createStreakRace(me, stranger, 7, "tok")
        }
        assertTrue(http2.requests.none { it.method == "POST" })
    }

    @Test
    fun supabaseAcceptPatchesGuardedAndMarkDayUpserts() = runBlocking {
        val http = RecordingHttp { request ->
            when {
                request.method == "GET" &&
                    request.url.contains("streak_races?") ->
                    HttpResponse(200, raceRowJson(status = "pending"))
                request.method == "PATCH" -> HttpResponse(
                    200,
                    raceRowJson(
                        status = "active",
                        startedAt = "2026-12-29T02:00:00Z",
                        endsAt = "2027-01-04T02:00:00Z",
                    ),
                )
                request.url.contains("/profiles") ->
                    HttpResponse(200, "[]")
                else -> HttpResponse(404, "{}")
            }
        }
        // I am player A here, so accept must refuse before PATCH.
        assertFailure(SocialFailure.CONFLICT) {
            supabase(http).acceptStreakRace(me, "race-9", "tok")
        }
        assertTrue(http.requests.none { it.method == "PATCH" })

        val http2 = RecordingHttp { request ->
            when {
                request.method == "GET" &&
                    request.url.contains("streak_races?") ->
                    HttpResponse(
                        200,
                        raceRowJson(
                            status = "active",
                            startedAt = "2026-12-27T01:00:00Z",
                            endsAt = "2027-01-02T01:00:00Z",
                        ),
                    )
                request.method == "POST" &&
                    request.url.contains("streak_race_days") ->
                    HttpResponse(
                        201,
                        """[{"id":"day-1","race_id":"race-9",
                            "user_id":"acct-me","day":"2026-12-29",
                            "completed":true,
                            "completed_at":"2026-12-29T02:00:00Z"}]""",
                    )
                else -> HttpResponse(404, "{}")
            }
        }
        val marked = supabase(http2).markRaceDayStudied(
            me, "race-9", "2026-12-29", "tok",
        )
        assertTrue(marked.completed)
        val upsert = http2.requests.first { it.method == "POST" }
        assertTrue(
            upsert.url.contains("on_conflict=race_id,user_id,day"),
        )
        assertEquals(
            "resolution=merge-duplicates,return=representation",
            upsert.headers["Prefer"],
        )
    }

    @Test
    fun supabaseListFiltersAndErrorsAreHonest() = runBlocking {
        val http = RecordingHttp { request ->
            when {
                request.url.contains("streak_races?") ->
                    HttpResponse(200, raceRowJson(status = "active"))
                request.url.contains("/profiles") ->
                    HttpResponse(200, "[]")
                else -> HttpResponse(404, "{}")
            }
        }
        val listed = supabase(http).myStreakRaces(
            me, StreakRaceStatus.ACTIVE, "tok",
        )
        assertEquals(1, listed.size)
        val listUrl = http.requests.first().url
        assertTrue(listUrl.contains("player_a_id.eq.acct-me"))
        assertTrue(listUrl.contains("player_b_id.eq.acct-me"))
        assertTrue(listUrl.contains("order=created_at.desc"))
        assertTrue(listUrl.contains("status=eq.active"))

        // Server rejection (guard: not decided yet) surfaces as an
        // error, never a fabricated completion.
        val rejecting = RecordingHttp { request ->
            when {
                request.method == "GET" ->
                    HttpResponse(
                        200,
                        raceRowJson(
                            status = "active",
                            startedAt = "2026-12-27T01:00:00Z",
                            endsAt = "2027-01-02T01:00:00Z",
                        ),
                    )
                request.method == "PATCH" ->
                    HttpResponse(400, """{"message":"not decided"}""")
                else -> HttpResponse(404, "{}")
            }
        }
        assertFailure(SocialFailure.UNKNOWN) {
            supabase(rejecting).completeStreakRace(me, "race-9", me, "tok")
        }
        val patch = rejecting.requests.first { it.method == "PATCH" }
        assertTrue(patch.url.contains("status=eq.active"))
    }
}
