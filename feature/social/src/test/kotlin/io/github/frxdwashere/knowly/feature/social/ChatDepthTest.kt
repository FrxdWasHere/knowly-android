package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatDepthTest {
    private val me = AccountId("me")
    private val friend = AccountId("friend")
    private val other = AccountId("other")
    private var now = 1_000_000L
    private fun fake(): FakeSocialTransport {
        val fake = FakeSocialTransport(clock = { now })
        fake.seedProfile(SocialProfile(me, "Me", "me"))
        fake.seedProfile(SocialProfile(friend, "Friend", "friend"))
        fake.seedProfile(SocialProfile(other, "Other", "other"))
        fake.seedFriendship(me, friend, FriendshipState.ACCEPTED)
        fake.seedFriendship(me, other, FriendshipState.ACCEPTED)
        fake.seedThread(
            ChatThread("t1", "Friend", listOf(me, friend), isGroup = false),
        )
        return fake
    }

    @Test fun replyQuoteAndEditedFlag() = runBlocking {
        val fake = fake()
        val first = fake.sendMessage(me, "t1", "hello   world", "m1", "tok")
        val reply = fake.sendMessage(
            friend, "t1", "hi", "m2", "tok", replyToMessageId = first.id,
        )
        assertEquals(first.id, reply.replyToMessageId)
        assertEquals("hello world", quoteExcerpt(first.body))
        val edited = fake.editMessage(me, first.id, "hello again", "tok")
        assertEquals("hello again", edited.body)
        assertTrue(edited.editedAtEpochMs != null)
        // Non-author edit refused.
        assertThrows(SocialException::class.java) {
            runBlocking { fake.editMessage(friend, first.id, "nope", "tok") }
        }
        Unit
    }

    @Test fun reactionsToggleAndGroup() = runBlocking {
        val fake = fake()
        val msg = fake.sendMessage(me, "t1", "hi", "m1", "tok")
        fake.toggleReaction(friend, msg.id, "🔥", "tok")
        var rows = fake.toggleReaction(me, msg.id, "🔥", "tok")
        assertEquals(2, rows.size)
        assertEquals(
            listOf(GroupedReaction("🔥", 2, reactedByMe = true)),
            groupReactions(rows, msg.id, me),
        )
        rows = fake.toggleReaction(me, msg.id, "🔥", "tok")
        assertEquals(1, rows.size)
        // Non-member cannot react.
        assertThrows(SocialException::class.java) {
            runBlocking { fake.toggleReaction(other, msg.id, "👍", "tok") }
        }
        Unit
    }

    @Test fun deleteForMeHidesOnlyForMeAndUnsendWindow() = runBlocking {
        val fake = fake()
        val msg = fake.sendMessage(friend, "t1", "secret", "m1", "tok")
        fake.deleteMessageForMe(me, msg.id, "tok")
        assertTrue(fake.messages(me, "t1", "tok").isEmpty())
        assertEquals(1, fake.messages(friend, "t1", "tok").size)
        val mine = fake.sendMessage(me, "t1", "oops", "m2", "tok")
        assertTrue(canUnsend(mine, me, now))
        now += CHAT_UNSEND_WINDOW_MS + 1
        assertFalse(canUnsend(mine, me, now))
        assertThrows(SocialException::class.java) {
            runBlocking { fake.unsendMessage(me, mine.id, "tok") }
        }
        Unit
    }

    @Test fun searchScopedAndEscaped() = runBlocking {
        val fake = fake()
        fake.sendMessage(me, "t1", "Biology notes 100%_done", "m1", "tok")
        fake.seedThread(
            ChatThread("t2", "Other", listOf(friend, other), isGroup = false),
            listOf(ChatMessage("x", "t2", friend, "biology secret", now)),
        )
        val hits = fake.searchMessages(me, "biology", "tok")
        assertEquals(1, hits.size)
        assertEquals("100\\%\\_done", escapeIlikePattern("100%_done"))
        Unit
    }

    @Test fun groupCreateAddMutePin() = runBlocking {
        val fake = fake()
        val group = fake.createGroup(me, "Study", listOf(friend), "tok")
        assertTrue(group.isGroup)
        fake.addGroupMember(me, group.id, other, "tok")
        assertEquals(
            3,
            fake.threads(me, "tok").first { it.id == group.id }
                .participantIds.size,
        )
        fake.setThreadMuted(me, group.id, muted = true, accessToken = "tok")
        assertTrue(fake.threads(me, "tok").first { it.id == group.id }.muted)
        val msg = fake.sendMessage(me, group.id, "pin me", "m1", "tok")
        assertTrue(fake.setMessagePin(friend, msg.id, true, "tok")
            .pinnedAtEpochMs != null)
        // Stranger group member refused (not my friend).
        assertThrows(SocialException::class.java) {
            runBlocking {
                fake.createGroup(me, "Bad", listOf(AccountId("stranger")), "tok")
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateGroupMemberIds(
                (1..CHAT_GROUP_MEMBER_CAP).map { AccountId("u$it") }, me,
            )
        }
        Unit
    }
}
