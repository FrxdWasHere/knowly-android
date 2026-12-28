package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.GateClosedException
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track S notification counts: derivation is exact, unread honours
 * the watermark / own-message / blocked rules, and demo records
 * zero transport requests (badge structurally zero).
 */
class SocialNotificationsTest {

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")
    private val requester = AccountId("acct-requester")
    private val blocked = AccountId("acct-blocked")
    private var profile = ProfileKind.ACCOUNT
    private val transport = FakeSocialTransport(clock = { 10_000L })

    private fun repository() = SocialRepository(
        transport = transport,
        gates = FeatureGates.closed(),
        config = null,
        profileProvider = { profile },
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

    private fun message(
        id: String,
        threadId: String,
        author: AccountId,
        at: Long,
    ) = ChatMessage(id, threadId, author, "body-$id", at)

    private fun seed() {
        listOf(me, friend, requester, blocked).forEach {
            transport.seedProfile(SocialProfile(it, it.value, it.value))
        }
        transport.seedFriendship(me, friend, FriendshipState.ACCEPTED)
        // Seeded from the requester's side: incoming for me.
        transport.seedFriendship(
            requester, me, FriendshipState.PENDING_OUTGOING,
        )
        transport.seedThread(
            ChatThread("dm-1", "Friend", listOf(me, friend), false),
            listOf(
                message("m-old", "dm-1", friend, at = 100L),
                message("m-new-1", "dm-1", friend, at = 2_000L),
                message("m-new-2", "dm-1", friend, at = 3_000L),
                message("m-mine", "dm-1", me, at = 4_000L),
                message("m-edge", "dm-1", friend, at = 1_000L),
            ),
        )
        transport.seedThread(
            ChatThread("dm-blocked", "Blocked", listOf(me, blocked), false),
            listOf(message("m-blocked", "dm-blocked", blocked, at = 5_000L)),
        )
        transport.seedThread(
            ChatThread("dm-not-mine", "Others", listOf(friend, requester), false),
            listOf(message("m-other", "dm-not-mine", friend, at = 5_000L)),
        )
    }

    @Test
    fun `counts are exact against the watermark`() = runBlocking {
        seed()
        // Block after seeding so the blocked thread exists but its
        // unread must not count.
        repository().block(blocked)
        val counts = repository().notificationCounts(unreadSinceEpochMs = 1_000L)
        // m-new-1 + m-new-2 only: old, at-watermark, mine, blocked,
        // and not-my-thread messages are all excluded.
        assertEquals(2, counts.unreadMessages)
        assertEquals(mapOf("dm-1" to 2), counts.unreadByThread)
        assertEquals(1, counts.incomingFriendRequests)
        assertEquals(3, counts.total)
    }

    @Test
    fun `marked seen clears unread and keeps friend requests`() {
        val counts = SocialNotificationCounts(
            unreadMessages = 4,
            incomingFriendRequests = 2,
            unreadByThread = mapOf("dm-1" to 4),
        )
        val seen = counts.markedSeen()
        assertEquals(0, seen.unreadMessages)
        assertEquals(emptyMap<String, Int>(), seen.unreadByThread)
        assertEquals(2, seen.incomingFriendRequests)
        assertEquals(2, seen.total)
    }

    @Test
    fun `derivation drops non-positive threads and sums the rest`() {
        val counts = SocialNotificationCounts.from(
            friends = listOf(
                Friend(
                    SocialProfile(requester, "R", "r"),
                    FriendshipState.PENDING_INCOMING,
                ),
                Friend(
                    SocialProfile(friend, "F", "f"),
                    FriendshipState.PENDING_OUTGOING,
                ),
                Friend(
                    SocialProfile(blocked, "B", "b"),
                    FriendshipState.BLOCKED,
                ),
            ),
            unreadByThread = mapOf("a" to 3, "b" to 0, "c" to 2),
        )
        assertEquals(5, counts.unreadMessages)
        assertEquals(mapOf("a" to 3, "c" to 2), counts.unreadByThread)
        assertEquals(1, counts.incomingFriendRequests)
        assertEquals(6, counts.total)
        assertEquals(0, SocialNotificationCounts.Zero.total)
    }

    @Test
    fun `demo records zero transport requests`() = runBlocking {
        seed()
        profile = ProfileKind.DEMO
        val before = transport.requestCount
        try {
            repository().notificationCounts(unreadSinceEpochMs = 0L)
            fail("demo notification counts must be gated")
        } catch (expected: GateClosedException) {
            // expected
        }
        assertEquals(before, transport.requestCount)
    }
}
