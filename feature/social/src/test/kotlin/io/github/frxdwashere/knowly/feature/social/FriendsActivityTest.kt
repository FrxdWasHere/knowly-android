package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track AE: friends/activity depth vs web
 * friendships/profiles/activity. Fake + captured wire only —
 * no live backend is touched or claimed.
 */
class FriendsActivityTest {

    private val me = AccountId("acct-me")
    private val ana = AccountId("acct-ana")
    private val ben = AccountId("acct-ben")
    private var now = 1_700_000_000_000L
    private val transport = FakeSocialTransport(clock = { now })

    private fun repository() = SocialRepository(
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

    private fun seedProfiles() {
        transport.seedProfile(
            SocialProfile(me, "Me", "me_handle", inviteCode = "ME2345"),
        )
        transport.seedProfile(
            SocialProfile(
                ana, "Ana", "ana_10", inviteCode = "ANA234",
                totalXp = 900, currentStreak = 5,
            ),
        )
        transport.seedProfile(SocialProfile(ben, "Ben", "ben_10"))
    }

    // -- Pure validation (web usernames/invite-codes) --

    @Test
    fun `username normalization and validation match web`() {
        assertEquals("jade_10", validatedUsername(" @Jade-10 "))
        assertEquals("fred_de", validatedUsername("Fred De"))
        assertNull(validatedUsername("ab"))
        assertNull(validatedUsername("1abc"))
        assertNull(validatedUsername("a".repeat(21)))
        assertNull(validatedUsername(""))
        assertNull(validatedUsername("me@example.com".take(2)))
    }

    @Test
    fun `invite code normalization and validation match web`() {
        assertEquals("ABCDEF", validatedInviteCode(" abc-def "))
        assertEquals("ABC-DEF", formatInviteCode("abcdef"))
        assertNull(validatedInviteCode("ABCDE1"))
        assertNull(validatedInviteCode("ABCDEL"))
        assertNull(validatedInviteCode("ABCDE"))
        assertNull(validatedInviteCode("ABCDEO"))
        val generated = generateInviteCode { 0 }
        assertEquals("AAAAAA", generated)
        assertTrue(validatedInviteCode(generated) != null)
    }

    @Test
    fun `decline cooldown only binds the declined requester`() {
        val declinedAt = now
        assertTrue(
            isDeclineCooldownActive(declinedAt, true, now + 1000),
        )
        assertFalse(
            isDeclineCooldownActive(
                declinedAt, true, now + DECLINE_COOLDOWN_MS,
            ),
        )
        // I declined them: re-asking is allowed at once.
        assertFalse(
            isDeclineCooldownActive(declinedAt, false, now + 1000),
        )
        assertFalse(isDeclineCooldownActive(null, true, now))
    }

    @Test
    fun `sections split and declined renders nowhere`() {
        val all = listOf(
            Friend(SocialProfile(ana, "Ana", "ana"), FriendshipState.PENDING_INCOMING),
            Friend(SocialProfile(ben, "Ben", "ben"), FriendshipState.PENDING_OUTGOING),
            Friend(SocialProfile(me, "Me", "me"), FriendshipState.ACCEPTED),
            Friend(SocialProfile(ana, "Ana", "ana"), FriendshipState.BLOCKED),
            Friend(SocialProfile(ben, "Ben", "ben"), FriendshipState.DECLINED),
        )
        val sections = splitFriendSections(all)
        assertEquals(1, sections.incoming.size)
        assertEquals(1, sections.outgoing.size)
        assertEquals(1, sections.friends.size)
        assertEquals(1, sections.blocked.size)
        assertEquals(2, sections.requestCount)
    }

    @Test
    fun `add friend block reasons match web`() {
        fun friend(state: FriendshipState) =
            Friend(SocialProfile(ana, "Ana", "ana"), state)
        assertEquals(
            FriendLookupError.SELF,
            addFriendBlockReason(null, targetIsMe = true),
        )
        assertNull(addFriendBlockReason(null, targetIsMe = false))
        assertEquals(
            FriendLookupError.ALREADY_FRIENDS,
            addFriendBlockReason(
                friend(FriendshipState.ACCEPTED), false,
            ),
        )
        assertEquals(
            FriendLookupError.BLOCKED,
            addFriendBlockReason(
                friend(FriendshipState.BLOCKED), false,
            ),
        )
        val declinedMine = friend(FriendshipState.DECLINED).copy(
            declinedAtEpochMs = now, declinedMyRequest = true,
        )
        assertEquals(
            FriendLookupError.DECLINE_COOLDOWN,
            addFriendBlockReason(declinedMine, false, now + 1000),
        )
        assertNull(
            addFriendBlockReason(
                declinedMine, false, now + DECLINE_COOLDOWN_MS,
            ),
        )
    }

    @Test
    fun `activity filters match exact action types`() {
        fun item(action: String) = ActivityItem(
            id = action, actor = SocialProfile(ana, "Ana", "ana"),
            kind = activityKindFor(action), summary = "",
            atEpochMs = 0, actionType = action,
        )
        assertTrue(ActivityFilter.STUDY.matches(item("quiz_completed")))
        assertTrue(ActivityFilter.STUDY.matches(item("study_room_recap")))
        assertFalse(ActivityFilter.STUDY.matches(item("duel_won")))
        assertTrue(ActivityFilter.DUELS.matches(item("duel_won")))
        assertTrue(ActivityFilter.MILESTONES.matches(item("level_up")))
        assertTrue(
            ActivityFilter.PUBLISHED.matches(item("deck_published")),
        )
        assertTrue(ActivityFilter.ALL.matches(item("anything")))
    }

    // -- Fake transport flows --

    @Test
    fun `lookup is exact match only and hides invite codes`() =
        runBlocking {
            seedProfiles()
            val repo = repository()
            val found = repo.lookupFriend(
                FriendLookupKind.USERNAME, "@ANA_10",
            )
            assertEquals(ana, found?.accountId)
            assertNull(found?.inviteCode)
            // Prefix of a real handle finds nobody.
            assertNull(
                repo.lookupFriend(
                    FriendLookupKind.USERNAME, "ana_1",
                ),
            )
            val byCode = repo.lookupFriend(
                FriendLookupKind.INVITE_CODE, "ana-234",
            )
            assertEquals(ana, byCode?.accountId)
            assertNull(byCode?.inviteCode)
            // Invalid input never reaches the transport.
            val before = transport.requestCount
            try {
                repo.lookupFriend(FriendLookupKind.USERNAME, "x")
                fail("invalid username must throw")
            } catch (e: SocialException) {
                assertEquals(
                    SocialFailure.INVALID_USERNAME, e.failure,
                )
            }
            assertEquals(before, transport.requestCount)
        }

    @Test
    fun `decline keeps row, cooldown binds, then revive works`() =
        runBlocking {
            seedProfiles()
            val repo = repository()
            repo.sendFriendRequest(ana)
            // Ana declines (simulate her side on the fake).
            transport.respondFriendRequest(
                ana, me, accept = false, accessToken = "x",
            )
            val declined = repo.friends()
                .first { it.profile.accountId == ana }
            assertEquals(FriendshipState.DECLINED, declined.state)
            assertTrue(declined.declinedMyRequest)
            // Re-asking inside 30 days is refused.
            try {
                repo.sendFriendRequest(ana)
                fail("cooldown must refuse")
            } catch (e: SocialException) {
                assertEquals(
                    SocialFailure.DECLINE_COOLDOWN, e.failure,
                )
            }
            // After the cooldown the row revives to pending.
            now += DECLINE_COOLDOWN_MS + 1
            repo.sendFriendRequest(ana)
            assertEquals(
                FriendshipState.PENDING_OUTGOING,
                repo.friends()
                    .first { it.profile.accountId == ana }.state,
            )
            // Duplicate send conflicts instead of duplicating.
            try {
                repo.sendFriendRequest(ana)
                fail("duplicate must conflict")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.CONFLICT, e.failure)
            }
        }

    @Test
    fun `remove friend and cancel outgoing delete the pair`() =
        runBlocking {
            seedProfiles()
            transport.seedFriendship(
                me, ana, FriendshipState.ACCEPTED,
            )
            val repo = repository()
            repo.removeFriend(ana)
            assertTrue(
                repo.friends().none { it.profile.accountId == ana },
            )
            repo.sendFriendRequest(ben)
            repo.cancelOutgoingRequest(ben)
            assertTrue(
                repo.friends().none { it.profile.accountId == ben },
            )
            try {
                repo.removeFriend(ben)
                fail("removing a stranger must fail")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.UNKNOWN, e.failure)
            }
        }

    @Test
    fun `blocked list distinguishes my block from theirs`() =
        runBlocking {
            seedProfiles()
            transport.seedFriendship(
                me, ana, FriendshipState.ACCEPTED,
            )
            val repo = repository()
            repo.block(ana)
            val mine = repo.friends()
                .first { it.profile.accountId == ana }
            assertEquals(FriendshipState.BLOCKED, mine.state)
            assertTrue(mine.canUnblock)
            // Remove must not double as unblock.
            try {
                repo.removeFriend(ana)
                fail("remove on blocked must refuse")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.BLOCKED, e.failure)
            }
            repo.unblock(ana)
            assertTrue(
                repo.friends().none { it.profile.accountId == ana },
            )
            // Ben blocks me: listed, but not liftable by me.
            transport.block(ben, me, "x")
            val theirs = repo.friends()
                .first { it.profile.accountId == ben }
            assertEquals(FriendshipState.BLOCKED, theirs.state)
            assertFalse(theirs.canUnblock)
            try {
                repo.unblock(ben)
                fail("lifting their block must refuse")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.BLOCKED, e.failure)
            }
        }

    @Test
    fun `ensure invite code is stable and unique`() = runBlocking {
        seedProfiles()
        val repo = repository()
        assertEquals("ME2345", repo.ensureInviteCode())
        // Ben has a profile but no code yet.
        val code = transport.ensureInviteCode(ben, "x")
        assertTrue(validatedInviteCode(code) != null)
        assertEquals(
            code, transport.ensureInviteCode(ben, "x"),
        )
    }

    @Test
    fun `activity pages newest first and delete is own only`() =
        runBlocking {
            seedProfiles()
            transport.seedFriendship(
                me, ana, FriendshipState.ACCEPTED,
            )
            fun item(id: String, actor: AccountId, at: Long) =
                ActivityItem(
                    id = id,
                    actor = SocialProfile(actor, "X", "x"),
                    kind = ActivityKind.STUDIED,
                    summary = "studied",
                    atEpochMs = at,
                    actionType = "quiz_completed",
                )
            transport.seedActivity(
                listOf(
                    item("a1", ana, 100),
                    item("a2", me, 300),
                    item("a3", ana, 200),
                    item("a4", ben, 400), // not a friend: hidden
                ),
            )
            val repo = repository()
            val page1 = repo.activityPage(limit = 2)
            assertEquals(listOf("a2", "a3"), page1.map { it.id })
            assertTrue(page1.first().isMe)
            val page2 = repo.activityPage(
                limit = 2, beforeEpochMs = page1.last().atEpochMs,
            )
            assertEquals(listOf("a1"), page2.map { it.id })
            // Deleting Ana's entry is refused, mine works.
            try {
                repo.deleteActivityEvent("a1")
                fail("deleting another's entry must fail")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.UNKNOWN, e.failure)
            }
            repo.deleteActivityEvent("a2")
            assertEquals(
                listOf("a3", "a1"),
                repo.activityPage().map { it.id },
            )
        }

    // -- Supabase wire shape --

    private fun supabase(
        seen: MutableList<HttpRequest>,
        respond: (HttpRequest) -> HttpResponse,
    ) = SupabaseSocialTransport(
        CloudConfig("https://example.supabase.co", "sb_publishable_test"),
        FeatureGates.live(),
        object : HttpExecutor {
            override suspend fun execute(
                request: HttpRequest,
            ): HttpResponse {
                seen += request
                return respond(request)
            }
        },
    )

    @Test
    fun `supabase lookup uses exact rpcs`() = runBlocking {
        val seen = mutableListOf<HttpRequest>()
        val transport = supabase(seen) { request ->
            when {
                request.url.contains("lookup_profile_by_username") ->
                    HttpResponse(
                        200,
                        """[{"id":"acct-ana","display_name":"Ana","username":"ana_10","avatar_emoji":"🦉","is_verified":false,"total_xp":900,"current_streak":5,"longest_streak":9,"grade_level":"Grade 10","school":""}]""",
                    )
                request.url.contains("lookup_profile_by_invite_code") ->
                    HttpResponse(200, "[]")
                else -> HttpResponse(200, "[]")
            }
        }
        val found = transport.lookupByUsername(me, "@Ana_10", "t")
        assertEquals(ana, found?.accountId)
        assertTrue(
            seen.last().body!!.contains("\"p_username\":\"ana_10\""),
        )
        assertNull(transport.lookupByInviteCode(me, "zzz-999", "t"))
        assertTrue(
            seen.last().body!!.contains("\"p_code\":\"ZZZ999\""),
        )
        // Invalid handles never hit the wire.
        val count = seen.size
        try {
            transport.lookupByUsername(me, "x", "t")
            fail("invalid must throw")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.INVALID_USERNAME, e.failure)
        }
        assertEquals(count, seen.size)
    }

    @Test
    fun `supabase friends maps declined and blocked honestly`() =
        runBlocking {
            val seen = mutableListOf<HttpRequest>()
            val transport = supabase(seen) { request ->
                when {
                    request.url.contains("/friendships?") ->
                        HttpResponse(
                            200,
                            """[
                            {"id":"f1","requester_id":"acct-me","addressee_id":"acct-ana","status":"declined","blocked_by":null,"updated_at":"2026-12-20T00:00:00Z"},
                            {"id":"f2","requester_id":"acct-ben","addressee_id":"acct-me","status":"blocked","blocked_by":"acct-ben","updated_at":"2026-12-21T00:00:00Z"},
                            {"id":"f3","requester_id":"acct-me","addressee_id":"acct-cid","status":"blocked","blocked_by":null,"updated_at":"2026-12-22T00:00:00Z"}
                            ]""",
                        )
                    request.url.contains("/profiles?") ->
                        HttpResponse(200, "[]")
                    else -> HttpResponse(200, "[]")
                }
            }
            val friends = transport.friends(me, "t")
            val declined = friends.first {
                it.profile.accountId == ana
            }
            assertEquals(FriendshipState.DECLINED, declined.state)
            assertTrue(declined.declinedMyRequest)
            assertTrue((declined.declinedAtEpochMs ?: 0) > 0)
            val theirBlock = friends.first {
                it.profile.accountId == ben
            }
            assertEquals(FriendshipState.BLOCKED, theirBlock.state)
            assertFalse(theirBlock.canUnblock)
            val webBlock = friends.first {
                it.profile.accountId == AccountId("acct-cid")
            }
            assertTrue(webBlock.canUnblock)
        }

    @Test
    fun `supabase decline patches and send revives declined`() =
        runBlocking {
            val seen = mutableListOf<HttpRequest>()
            val transport = supabase(seen) { request ->
                when {
                    request.method == "GET" &&
                        request.url.contains("/friendships?") ->
                        HttpResponse(
                            200,
                            """[{"id":"f1","requester_id":"acct-ana","addressee_id":"acct-me","status":"declined","blocked_by":null,"updated_at":"2020-01-01T00:00:00Z"}]""",
                        )
                    else -> HttpResponse(200, "[]")
                }
            }
            transport.respondFriendRequest(me, ana, false, "t")
            val patch = seen.single()
            assertEquals("PATCH", patch.method)
            assertTrue(patch.url, patch.url.contains("status=eq.pending"))
            assertTrue(patch.body!!.contains("\"declined\""))
            assertFalse(seen.any { it.method == "DELETE" })

            seen.clear()
            transport.sendFriendRequest(me, ana, "t")
            val revive = seen.last()
            assertEquals("PATCH", revive.method)
            assertTrue(revive.url, revive.url.contains("id=eq.f1"))
            assertTrue(revive.body!!.contains("\"pending\""))
        }

    @Test
    fun `supabase activity scopes to friends and pages`() =
        runBlocking {
            val seen = mutableListOf<HttpRequest>()
            val transport = supabase(seen) { request ->
                when {
                    request.url.contains("/friendships?") ->
                        HttpResponse(
                            200,
                            """[{"requester_id":"acct-me","addressee_id":"acct-ana"}]""",
                        )
                    request.url.contains("/activity_events?") ->
                        HttpResponse(
                            200,
                            """[{"id":"e1","user_id":"acct-ana","action_type":"duel_won","deck_title":"Bio","score":8,"percentage":null,"xp_earned":40,"duel_id":"d1","created_at":"2026-12-28T00:00:00Z"}]""",
                        )
                    request.url.contains("/profiles?") ->
                        HttpResponse(200, "[]")
                    else -> HttpResponse(200, "[]")
                }
            }
            val page = transport.activityPage(
                me, "t", limit = 50, beforeEpochMs = 1_700_000_000_000L,
            )
            assertEquals(1, page.size)
            assertEquals("duel_won", page.single().actionType)
            assertEquals(40, page.single().xpEarned)
            assertFalse(page.single().isMe)
            val feedUrl = seen.map { it.url }
                .first { it.contains("/activity_events?") }
            assertTrue(feedUrl, feedUrl.contains("user_id=in."))
            assertTrue(feedUrl, feedUrl.contains("acct-ana"))
            assertTrue(feedUrl, feedUrl.contains("created_at=lt."))
            assertTrue(feedUrl, feedUrl.contains("limit=50"))

            seen.clear()
            transport.deleteActivityEvent(me, "e1", "t")
            val delete = seen.single()
            assertEquals("DELETE", delete.method)
            assertTrue(
                delete.url,
                delete.url.contains("user_id=eq.acct-me"),
            )
        }
}
