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
import java.time.LocalDate
import java.time.ZoneId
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
 * Track Y: league syncWeeklyXp (Monday week, local-history XP,
 * max-wins upsert, privacy opt-in), finished live-room XP award
 * computation, and deck share-create (snapshot payload,
 * visibility/emails, expiry, deep link). Fake/captured wire
 * only — no live backend is touched or claimed.
 */
class LeagueShareTest {

    private val me = AccountId("acct-me")
    private val zone: ZoneId = ZoneId.of("Asia/Manila")

    // Monday 2026-12-28 .. Sunday 2027-01-03.
    private val week = "2026-12-28"

    private fun at(date: LocalDate, hour: Int = 12): Long =
        date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun repository(
        transport: SocialTransport = FakeSocialTransport(
            clock = { 1_700_000_000_000L },
        ),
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

    private val optedIn = PrivacySettings(
        leagueVisible = true,
        activityVisibleToFriends = true,
    )

    // -- Weekly aggregation (web league-logic) --

    @Test
    fun `aggregate counts only the monday week and positive xp`() {
        val history = listOf(
            LeagueHistoryEntry(at(LocalDate.of(2026, 12, 28), 0), 50),
            LeagueHistoryEntry(at(LocalDate.of(2026, 12, 30)), 30),
            LeagueHistoryEntry(at(LocalDate.of(2027, 1, 3), 23), 20),
            LeagueHistoryEntry(at(LocalDate.of(2027, 1, 4), 0), 999),
            LeagueHistoryEntry(at(LocalDate.of(2026, 12, 27), 23), 999),
            LeagueHistoryEntry(at(LocalDate.of(2026, 12, 29)), 0),
            LeagueHistoryEntry(at(LocalDate.of(2026, 12, 29)), -40),
        )
        assertEquals(100, aggregateWeeklyXp(history, week, zone))
        assertTrue(isInLeagueWeek(LocalDate.of(2027, 1, 3), week))
        assertFalse(isInLeagueWeek(LocalDate.of(2027, 1, 4), week))
        assertFalse(isInLeagueWeek(LocalDate.of(2026, 12, 27), week))
    }

    @Test
    fun `accumulator wins over truncated history`() {
        val history = listOf(
            LeagueHistoryEntry(at(LocalDate.of(2026, 12, 29)), 10),
        )
        assertEquals(
            500,
            resolveWeeklyXp(mapOf(week to 500), history, week, zone),
        )
        assertEquals(
            10,
            resolveWeeklyXp(mapOf("2026-12-21" to 500), history, week, zone),
        )
        assertEquals(10, resolveWeeklyXp(null, history, week, zone))
    }

    // -- syncWeeklyXp (web leagues.ts) --

    @Test
    fun `sync upserts weekly total and max-wins never lowers`() =
        runBlocking {
            val repo = repository()
            val history = listOf(
                LeagueHistoryEntry(
                    System.currentTimeMillis(), 120,
                ),
            )
            val first = repo.syncWeeklyXp(
                history = history,
                weekStart = leagueWeekStartKey(),
                privacy = optedIn,
            )
            assertTrue(first is LeagueSyncResult.Synced)
            assertEquals(120, (first as LeagueSyncResult.Synced).entry.xp)

            // A second device with a smaller local total must not
            // lower the stored row.
            val second = repo.syncWeeklyXp(
                history = listOf(
                    LeagueHistoryEntry(System.currentTimeMillis(), 80),
                ),
                weekStart = leagueWeekStartKey(),
                privacy = optedIn,
            )
            assertEquals(120, (second as LeagueSyncResult.Synced).entry.xp)

            // Accumulator above the stored row raises it.
            val third = repo.syncWeeklyXp(
                history = emptyList(),
                weekStart = leagueWeekStartKey(),
                accumulator = mapOf(leagueWeekStartKey() to 300),
                privacy = optedIn,
            )
            assertEquals(300, (third as LeagueSyncResult.Synced).entry.xp)
            // And the synced row joins the standings.
            assertTrue(repo.league().any { it.isMe && it.xp == 300 })
        }

    @Test
    fun `privacy opt-out writes nothing and returns existing row`() =
        runBlocking {
            val transport = FakeSocialTransport(clock = { 1_000L })
            val repo = repository(transport)
            val history = listOf(
                LeagueHistoryEntry(System.currentTimeMillis(), 999),
            )
            // Private by default: no opt-in, no row written.
            val optedOut = repo.syncWeeklyXp(
                history = history,
                weekStart = leagueWeekStartKey(),
            )
            assertTrue(optedOut is LeagueSyncResult.OptedOut)
            assertNull((optedOut as LeagueSyncResult.OptedOut).existing)
            assertTrue(repo.league().none { it.isMe })

            // Opt in, sync, opt back out: the stored row is read
            // back, the bigger local total is NOT written.
            repo.syncWeeklyXp(
                history = listOf(
                    LeagueHistoryEntry(System.currentTimeMillis(), 50),
                ),
                weekStart = leagueWeekStartKey(),
                privacy = optedIn,
            )
            val afterOptOut = repo.syncWeeklyXp(
                history = history,
                weekStart = leagueWeekStartKey(),
                privacy = PrivacySettings.PrivateByDefault,
            )
            assertEquals(
                50,
                (afterOptOut as LeagueSyncResult.OptedOut).existing?.xp,
            )
        }

    @Test
    fun `supabase sync reads then upserts league_entries max-wins`() =
        runBlocking {
            val requests = mutableListOf<HttpRequest>()
            val http = object : HttpExecutor {
                override suspend fun execute(
                    request: HttpRequest,
                ): HttpResponse {
                    requests += request
                    return if (request.method == "GET") {
                        HttpResponse(
                            status = 200,
                            body = """[{"user_id":"acct-me","xp":200,""" +
                                """"week_start":"$week"}]""",
                        )
                    } else {
                        HttpResponse(
                            status = 201,
                            body = """[{"user_id":"acct-me","xp":200,""" +
                                """"week_start":"$week"}]""",
                        )
                    }
                }
            }
            val transport = SupabaseSocialTransport(
                config = CloudConfig(
                    projectUrl = "https://example.supabase.co",
                    publishableKey = "sb_publishable_test",
                ),
                gates = FeatureGates.live(),
                http = http,
            )
            val repo = SocialRepository(
                transport = transport,
                gates = FeatureGates.live(),
                config = CloudConfig(
                    projectUrl = "https://example.supabase.co",
                    publishableKey = "sb_publishable_test",
                ),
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
            )
            // Local total 120 < stored 200: upsert carries 200.
            val result = repo.syncWeeklyXp(
                history = listOf(
                    LeagueHistoryEntry(at(LocalDate.of(2026, 12, 29)), 120),
                ),
                weekStart = week,
                privacy = optedIn,
            )
            assertEquals(200, (result as LeagueSyncResult.Synced).entry.xp)
            assertEquals(2, requests.size)
            assertTrue(
                requests[0].url.contains(
                    "/rest/v1/league_entries?select=user_id,xp,week_start",
                ),
            )
            assertTrue(requests[0].url.contains("week_start=eq.$week"))
            val upsert = requests[1]
            assertEquals("POST", upsert.method)
            assertTrue(
                upsert.url.contains(
                    "/rest/v1/league_entries" +
                        "?on_conflict=user_id,week_start",
                ),
            )
            assertEquals(
                "resolution=merge-duplicates,return=representation",
                upsert.headers["Prefer"],
            )
            val body = Json.parseToJsonElement(upsert.body!!).jsonObject
            assertEquals("acct-me", body["user_id"]?.jsonPrimitive?.content)
            assertEquals(week, body["week_start"]?.jsonPrimitive?.content)
            assertEquals("200", body["xp"]?.jsonPrimitive?.content)
        }

    // -- Finished live-room XP (web Item 65) --

    private fun finishedRoom(questionCount: Int = 5) = LiveRoom(
        id = "room-1",
        code = "ABC234",
        hostId = AccountId("acct-host"),
        deckTitle = "Biology",
        questionCount = questionCount,
        currentQuestionIndex = questionCount - 1,
        status = LiveRoomStatus.FINISHED,
        statusWire = "finished",
    )

    private fun player(
        userId: AccountId,
        answers: List<LiveRoomAnswer>,
        score: Int = 0,
    ) = LiveRoomPlayer(
        id = "player-${userId.value}",
        roomId = "room-1",
        userId = userId,
        displayName = userId.value,
        score = score,
        correctCount = answers.count { it.correct },
        answeredCount = answers.size,
        answers = answers,
    )

    @Test
    fun `finished room award is 10 xp per correct once-keyed`() {
        val mine = player(
            me,
            listOf(
                LiveRoomAnswer(0, correct = true, timeMs = 1_000),
                LiveRoomAnswer(1, correct = true, timeMs = 2_000),
                LiveRoomAnswer(2, correct = false, timeMs = 3_000),
            ),
            score = 27,
        )
        val award = liveRoomXpAward(finishedRoom(), listOf(mine), me)!!
        assertEquals(20, award.xpEarned)
        assertEquals(3, award.answeredCount)
        assertEquals(2, award.correctCount)
        assertEquals(2, award.skippedCount)
        assertEquals(6_000L, award.totalTimeMs)
        assertEquals(67, award.percentage)
        assertEquals("live-room:room-1:acct-me", award.sessionId)
        assertEquals(
            "knowly:live-room-xp:room-1:acct-me",
            award.awardKey,
        )
        // Track AA lifetime grant: once per room+player.
        assertEquals("live_room", award.grantSource)
        assertEquals("live-room:room-1:acct-me", award.grantKey)
        val event = award.activityEvent()
        assertEquals("live_room", event.actionType)
        assertEquals("Biology", event.deckTitle)
        assertEquals(27, event.score)
        assertEquals(67, event.percentage)
        assertEquals(20, event.xpEarned)
    }

    @Test
    fun `no award when unfinished not a player or answered nothing`() {
        val mine = player(me, listOf(LiveRoomAnswer(0, true, 100)))
        val active = finishedRoom().copy(status = LiveRoomStatus.ACTIVE)
        assertNull(liveRoomXpAward(active, listOf(mine), me))
        assertNull(liveRoomXpAward(finishedRoom(), listOf(mine), null))
        assertNull(
            liveRoomXpAward(
                finishedRoom(),
                listOf(mine),
                AccountId("acct-other"),
            ),
        )
        assertNull(
            liveRoomXpAward(
                finishedRoom(),
                listOf(player(me, emptyList())),
                me,
            ),
        )
        assertEquals(0, liveRoomXp(0))
        assertEquals(0, liveRoomXp(-3))
        assertEquals(30, liveRoomXp(3))
    }

    @Test
    fun `activity log respects opt-in and writes live_room event`() =
        runBlocking {
            val transport = FakeSocialTransport(clock = { 1_000L })
            val repo = repository(transport)
            val event = NewActivityEvent(
                actionType = "live_room",
                deckTitle = "Biology",
                score = 27,
                percentage = 67,
                xpEarned = 20,
            )
            // Private by default: nothing leaves the device.
            assertFalse(repo.logActivityEvent(event))
            assertTrue(transport.loggedActivityEvents.isEmpty())
            assertTrue(repo.logActivityEvent(event, optedIn))
            assertEquals(
                listOf(me to event),
                transport.loggedActivityEvents,
            )
        }

    // -- Deck share-create --

    private fun deck() = Deck(
        id = DeckId("deck-1"),
        title = "Biology",
        subject = "Science",
        questions = listOf(
            Question(
                id = QuestionId("q1"),
                type = QuestionType.MULTIPLE_CHOICE,
                question = "Powerhouse?",
                answer = "Mitochondria",
                options = listOf("Mitochondria", "Nucleus"),
            ),
            Question(
                id = QuestionId("q2"),
                type = QuestionType.FLASHCARD,
                question = "Define osmosis",
                answer = "Water diffusion",
            ),
        ),
    )

    @Test
    fun `deck snapshot freezes every question including flashcards`() {
        val snapshot = buildDeckShareSnapshot(deck())
        assertEquals(
            "deck",
            snapshot["resourceType"]?.jsonPrimitive?.content,
        )
        assertEquals(2, snapshot["questions"]!!.jsonArray.size)
        assertEquals(
            "knowly://share/abc",
            shareDeepLink("abc"),
        )
        // The frozen snapshot opens back through the share parser.
        val resource = SharedResource.fromRpc(
            "token",
            Json.parseToJsonElement(
                """{"title":"Biology","resourceType":"deck",""" +
                    """"payload":$snapshot}""",
            ).jsonObject,
        )!!
        assertEquals(2, resource.questionCount)
        assertTrue(sharedDeckImportJson(resource)!!.contains("q2"))
    }

    @Test
    fun `create deck share link anyone restricted expiry emails`() =
        runBlocking {
            val repo = repository()
            val anyone = repo.createDeckShareLink(deck())
            assertEquals("deck", anyone.resourceType)
            assertEquals("deck-1", anyone.resourceId)
            assertEquals("anyone", anyone.visibility)
            assertTrue(anyone.allowedEmails.isEmpty())
            assertNull(anyone.expiresAtEpochMs)
            assertTrue(ShareTokens.isValid(anyone.token))
            assertEquals(
                anyone.token,
                ShareTokenParser.parse(shareDeepLink(anyone.token)),
            )

            val expiry = 1_800_000_000_000L
            val restricted = repo.createDeckShareLink(
                deck(),
                visibility = "restricted",
                allowedEmails = listOf(
                    " Friend@Example.com ", "friend@example.com",
                    "other@example.com",
                ),
                expiresAtEpochMs = expiry,
            )
            // Upsert on the deck rotates the token.
            assertFalse(anyone.token == restricted.token)
            assertNull(repo.shareLink(anyone.token))
            assertEquals(
                listOf("friend@example.com", "other@example.com"),
                restricted.allowedEmails,
            )
            assertEquals(expiry, restricted.expiresAtEpochMs)
        }

    @Test
    fun `restricted share without valid emails is refused`() =
        runBlocking {
            val repo = repository()
            for (emails in listOf(
                emptyList(),
                listOf("not-an-email"),
                (1..51).map { "user$it@example.com" },
            )) {
                try {
                    repo.createDeckShareLink(
                        deck(),
                        visibility = "restricted",
                        allowedEmails = emails,
                    )
                    fail("restricted link must refuse $emails")
                } catch (expected: IllegalArgumentException) {
                    // expected
                }
            }
        }

    @Test
    fun `share create form helpers parse emails and expiry`() {
        assertEquals(
            listOf("a@example.com", "b@example.com"),
            parseShareEmailsInput(
                " A@Example.com, b@example.com; a@example.com ",
            ),
        )
        assertEquals(emptyList<String>(), parseShareEmailsInput("  "))
        assertNull(ShareExpiry.NEVER.expiresAtEpochMs(1_000L))
        assertEquals(
            1_000L + 7L * 24 * 60 * 60 * 1000,
            ShareExpiry.SEVEN_DAYS.expiresAtEpochMs(1_000L),
        )
        assertEquals(
            1_000L + 30L * 24 * 60 * 60 * 1000,
            ShareExpiry.THIRTY_DAYS.expiresAtEpochMs(1_000L),
        )
    }
}
