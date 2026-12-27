package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.GateClosedException
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SocialRepositoryTest {

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")
    private val stranger = AccountId("acct-stranger")
    private var profile = ProfileKind.ACCOUNT
    private var session: Session? = Session(
        accountId = me,
        email = "me@example.com",
        accessToken = "fake-access",
        refreshToken = "fake-refresh",
        expiresAtEpochMs = Long.MAX_VALUE / 2,
        authenticatedAtEpochMs = 0L,
    )
    private val transport = FakeSocialTransport(clock = { 1_700_000_000_000L })

    private fun repository(allowFake: Boolean = true) = SocialRepository(
        transport = transport,
        gates = FeatureGates.closed(),
        config = null,
        profileProvider = { profile },
        sessionProvider = { session },
        allowFakeTransportWithoutEvidence = allowFake,
    )

    private fun seedGraph() {
        transport.seedProfile(SocialProfile(me, "Me", "me"))
        transport.seedProfile(SocialProfile(friend, "Friend", "friend"))
        transport.seedProfile(SocialProfile(stranger, "Stranger", "stranger"))
        transport.seedFriendship(me, friend, FriendshipState.ACCEPTED)
        transport.seedThread(
            ChatThread("dm-1", "Friend", listOf(me, friend), isGroup = false),
        )
        transport.seedThread(
            ChatThread("dm-2", "Stranger", listOf(me, stranger), isGroup = false),
        )
        transport.seedRoom(
            StudyRoom("room-1", "Bio review", RoomKind.STUDY, friend, listOf(friend, me)),
            inviteCode = "BIO123",
        )
        transport.seedDuel(
            Duel("duel-1", SocialProfile(friend, "Friend", "friend"), DuelState.ACTIVE),
        )
        transport.seedActivity(
            listOf(
                ActivityItem(
                    "act-1", SocialProfile(friend, "Friend", "friend"),
                    ActivityKind.STUDIED, "studied Biology", 1L,
                ),
                ActivityItem(
                    "act-2", SocialProfile(stranger, "Stranger", "stranger"),
                    ActivityKind.STUDIED, "studied Chemistry", 2L,
                ),
            ),
        )
    }

    @Test
    fun `demo records zero transport requests`() = runBlocking {
        profile = ProfileKind.DEMO
        try {
            repository().friends()
            fail("demo social must be gated")
        } catch (expected: GateClosedException) {
            // expected
        }
        assertEquals(0, transport.requestCount)
    }

    @Test
    fun `live wiring without evidence records zero requests`() = runBlocking {
        try {
            repository(allowFake = false).friends()
            fail("closed gate must deny")
        } catch (expected: GateClosedException) {
            // expected
        }
        assertEquals(0, transport.requestCount)
    }

    @Test
    fun `dm only between accepted friends`() = runBlocking {
        seedGraph()
        val repo = repository()
        val sent = repo.sendMessage("dm-1", "hello")
        assertEquals("hello", sent.body)
        try {
            repo.sendMessage("dm-2", "hi stranger")
            fail("stranger DM must be refused")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.NOT_FRIENDS, e.failure)
        }
    }

    @Test
    fun `block is total across surfaces`() = runBlocking {
        seedGraph()
        val repo = repository()
        repo.block(friend)
        assertTrue(repo.friends().none { it.profile.accountId == friend })
        assertTrue(repo.threads().none { it.id == "dm-1" })
        assertTrue(repo.rooms().isEmpty())
        assertTrue(repo.duels().isEmpty())
        assertTrue(repo.activity().none { it.actor.accountId == friend })
        try {
            repo.sendMessage("dm-1", "still there?")
            fail("blocked DM must be refused")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.BLOCKED, e.failure)
        }
        assertEquals(setOf(friend), repo.blockedIds())
        repo.unblock(friend)
        assertTrue(repo.blockedIds().isEmpty())
    }

    @Test
    fun `self friend request and self block are refused`() = runBlocking {
        seedGraph()
        val repo = repository()
        try {
            repo.sendFriendRequest(me)
            fail("self request must fail")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.SELF_ACTION, e.failure)
        }
        try {
            repo.block(me)
            fail("self block must fail")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.SELF_ACTION, e.failure)
        }
    }

    @Test
    fun `friend request lifecycle`() = runBlocking {
        seedGraph()
        val repo = repository()
        repo.sendFriendRequest(stranger)
        val outgoing = repo.friends().first { it.profile.accountId == stranger }
        assertEquals(FriendshipState.PENDING_OUTGOING, outgoing.state)
        // Accepting own outgoing request is impossible.
        try {
            repo.respondFriendRequest(stranger, accept = true)
            fail("self-accept must fail")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.UNKNOWN, e.failure)
        }
    }

    @Test
    fun `report hides reporter and is visible only to reporter`() = runBlocking {
        seedGraph()
        val repo = repository()
        val report = repo.report(
            ReportTargetKind.MESSAGE, "msg-1", ReportReason.HARASSMENT, "details",
        )
        assertFalse(report.reporterVisibleToReported)
        assertEquals(listOf(report.id), repo.myReports().map { it.id })
    }

    @Test
    fun `room join by code uses session identity`() = runBlocking {
        seedGraph()
        val repo = repository()
        try {
            repo.joinRoomByCode("WRONG1")
            fail("wrong code must fail")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.INVALID_INVITE, e.failure)
        }
        val joined = repo.joinRoomByCode("bio123")
        assertTrue(me in joined.memberIds)
        assertTrue(joined.inviteOnly)
    }

    @Test
    fun `duels are labelled casual and unverified`() = runBlocking {
        seedGraph()
        val duel = repository().duels().single()
        assertTrue(duel.casual)
        assertFalse(duel.serverVerified)
    }

    @Test
    fun `privacy defaults are fully private`() {
        val defaults = PrivacySettings.PrivateByDefault
        assertFalse(defaults.profilePublic)
        assertFalse(defaults.activityVisibleToFriends)
        assertFalse(defaults.presenceVisible)
        assertFalse(defaults.typingIndicators)
        assertFalse(defaults.readReceipts)
        assertFalse(defaults.notificationPreviews)
    }

    @Test
    fun `realtime channels are private only and never global`() {
        assertTrue(RealtimeTopics.chatThread("t1").private)
        assertTrue(RealtimeTopics.room("r1").private)
        for (topic in listOf("chat-presence:global", "chat-presence:t1", "presence:global")) {
            try {
                RealtimeChannel(topic)
                fail("topic $topic must be forbidden")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
        try {
            RealtimeChannel("room:r1", private = false)
            fail("public channel must be forbidden")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `supabase social transport unconstructable while gate closed`() {
        val config = io.github.frxdwashere.knowly.core.identity.CloudConfig(
            "https://example.supabase.co", "sb_publishable_test",
        )
        assertEquals(
            null,
            SupabaseSocialTransport.createOrNull(config, FeatureGates.closed()),
        )
    }

    @Test
    fun `supabase social transport live with removed gates`() {
        val config = io.github.frxdwashere.knowly.core.identity.CloudConfig(
            "https://example.supabase.co", "sb_publishable_test",
        )
        assertTrue(
            SupabaseSocialTransport.createOrNull(
                config, FeatureGates.live(),
            ) != null,
        )
    }

    @Test
    fun `live transport surfaces RLS and network errors, never fake data`() =
        runBlocking {
            val config =
                io.github.frxdwashere.knowly.core.identity.CloudConfig(
                    "https://example.supabase.co", "sb_publishable_test",
                )
            val denied = SupabaseSocialTransport(
                config,
                FeatureGates.live(),
                object :
                    io.github.frxdwashere.knowly.core.identity.HttpExecutor {
                    override suspend fun execute(
                        request:
                        io.github.frxdwashere.knowly.core.identity.HttpRequest,
                    ) = io.github.frxdwashere.knowly.core.identity
                        .HttpResponse(403, "{\"code\":\"42501\"}")
                },
            )
            try {
                denied.friends(me, "token")
                fail("RLS denial must throw, not return fake friends")
            } catch (expected: SocialException) {
                assertEquals(SocialFailure.BLOCKED, expected.failure)
            }
            val rateLimited = SupabaseSocialTransport(
                config,
                FeatureGates.live(),
                object :
                    io.github.frxdwashere.knowly.core.identity.HttpExecutor {
                    override suspend fun execute(
                        request:
                        io.github.frxdwashere.knowly.core.identity.HttpRequest,
                    ) = io.github.frxdwashere.knowly.core.identity
                        .HttpResponse(429, "{}")
                },
            )
            try {
                rateLimited.activity(me, "token")
                fail("429 must throw")
            } catch (expected: SocialException) {
                assertEquals(SocialFailure.RATE_LIMITED, expected.failure)
            }
            // Privacy has no live columns: saving must fail honestly.
            try {
                denied.updatePrivacy(me, PrivacySettings(), "token")
                fail("privacy save must not pretend to persist")
            } catch (expected: SocialException) {
                assertEquals(SocialFailure.UNKNOWN, expected.failure)
            }
        }

    @Test
    fun `share link round-trips through repository`() = runBlocking {
        val repo = repository()
        val link = repo.createShareLink("deck", "deck-1", "Biology")
        assertEquals("deck-1", link.resourceId)
        assertEquals(link, repo.shareLink(link.token))
        assertEquals(null, repo.shareLink("no-such-token"))
    }
}
