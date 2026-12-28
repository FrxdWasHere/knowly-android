package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.Session
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialRealtimeTest {

    private val me = AccountId("acct-me")
    private val sockets = Collections.synchronizedList(mutableListOf<FakeRealtimeSocket>())
    private val now = AtomicLong(1_700_000_000_000L)

    private fun socialRealtime(fallbackPollMs: Long = 50): SocialRealtime {
        val client = RealtimeClient(
            config = CloudConfig(
                "https://example.supabase.co", "sb_publishable_testkey",
            ),
            sessionProvider = {
                Session(
                    accountId = me,
                    email = "me@example.com",
                    accessToken = "user-jwt",
                    refreshToken = "refresh",
                    expiresAtEpochMs = Long.MAX_VALUE / 2,
                    authenticatedAtEpochMs = 0L,
                )
            },
            socketFactory = { FakeRealtimeSocket().also { sockets += it } },
            retryBaseMs = 60,
            retryCapMs = 240,
        )
        return SocialRealtime(
            client,
            fallbackPollMs = fallbackPollMs,
            clock = { now.get() },
        )
    }

    private fun joinOk(socket: FakeRealtimeSocket, topic: String) {
        val join = socket.joins().last {
            it["topic"]?.jsonPrimitive?.contentOrNull == topic
        }
        socket.inject(
            buildJsonObject {
                put("topic", topic)
                put("event", "phx_reply")
                put("ref", join["ref"]!!.jsonPrimitive.contentOrNull!!)
                put("payload", buildJsonObject {
                    put("status", "ok")
                    put("response", buildJsonObject { })
                })
            }.toString(),
        )
    }

    private fun typingBroadcasts(socket: FakeRealtimeSocket) =
        socket.sentJson().filter {
            it["event"]?.jsonPrimitive?.contentOrNull == "broadcast" &&
                it["payload"]!!.jsonObject["event"]?.jsonPrimitive
                    ?.contentOrNull == "typing"
        }

    @Test
    fun `chat typing presence and join-gap refresh`() {
        val realtime = socialRealtime()
        val refreshes = AtomicInteger(0)
        val typing = Collections.synchronizedList(mutableListOf<List<TypingUser>>())
        val presence = Collections.synchronizedList(
            mutableListOf<List<RealtimePresenceEntry>>(),
        )
        val handle = realtime.chatThread(
            threadId = "thread-1",
            me = me,
            displayName = "Me",
            privacy = PrivacySettings(
                presenceVisible = true, typingIndicators = true,
            ),
            onPresence = { presence += it },
            onTyping = { typing += it },
            onRefresh = { refreshes.incrementAndGet() },
        )
        awaitCondition { sockets.isNotEmpty() && sockets[0].joins().isNotEmpty() }
        val socket = sockets[0]
        // Presence/typing ride the thread channel; the banned
        // chat-presence prefix never appears on the wire.
        assertTrue(socket.sent.none { it.contains("chat-presence") })
        joinOk(socket, "chat-thread:thread-1")
        awaitCondition { handle.status == RealtimeStatus.JOINED }
        // Join-gap REST refresh + own presence track.
        awaitCondition { refreshes.get() >= 1 }
        awaitCondition {
            socket.sentJson().any {
                it["event"]?.jsonPrimitive?.contentOrNull == "presence"
            }
        }

        // Typing: transition broadcasts at once, steady typing is
        // rate-limited to one refresh per 2s, stop broadcasts at once.
        handle.setTyping(true)
        handle.setTyping(true)
        assertEquals(1, typingBroadcasts(socket).size)
        now.addAndGet(2_500)
        handle.setTyping(true)
        assertEquals(2, typingBroadcasts(socket).size)
        handle.setTyping(false)
        assertEquals(3, typingBroadcasts(socket).size)

        // Incoming typing broadcast + presence merge.
        socket.inject(
            """{"topic":"chat-thread:thread-1","event":"broadcast","payload":{"type":"broadcast","event":"typing","payload":{"user_id":"acct-friend","display_name":"Friend","typing":true}}}""",
        )
        awaitCondition { typing.isNotEmpty() && typing.last().isNotEmpty() }
        assertEquals("Friend", typing.last().single().displayName)
        socket.inject(
            """{"topic":"chat-thread:thread-1","event":"presence_state","payload":{"acct-friend":[{"user_id":"acct-friend","display_name":"Friend","typing":false,"phx_ref":"a"}]}}""",
        )
        awaitCondition { presence.isNotEmpty() && typing.last().isEmpty() }

        handle.close()
        assertTrue(
            socket.sentJson().any {
                it["event"]?.jsonPrimitive?.contentOrNull == "phx_leave"
            },
        )
        realtime.close()
    }

    @Test
    fun `privacy opt-out never tracks or broadcasts typing`() {
        val realtime = socialRealtime()
        val handle = realtime.chatThread(
            threadId = "thread-2",
            me = me,
            displayName = "Me",
            privacy = PrivacySettings.PrivateByDefault,
        )
        awaitCondition { sockets.isNotEmpty() && sockets[0].joins().isNotEmpty() }
        joinOk(sockets[0], "chat-thread:thread-2")
        awaitCondition { handle.status == RealtimeStatus.JOINED }
        handle.setTyping(true)
        Thread.sleep(100)
        assertTrue(typingBroadcasts(sockets[0]).isEmpty())
        assertTrue(
            sockets[0].sentJson().none {
                it["event"]?.jsonPrimitive?.contentOrNull == "presence" &&
                    it["payload"]!!.jsonObject["event"]?.jsonPrimitive
                        ?.contentOrNull == "track"
            },
        )
        handle.close()
        realtime.close()
    }

    @Test
    fun `join failure falls back to rest refresh poll`() {
        val realtime = socialRealtime(fallbackPollMs = 50)
        val refreshes = AtomicInteger(0)
        val handle = realtime.notifications(
            me = me,
            onRefresh = { refreshes.incrementAndGet() },
        )
        awaitCondition { sockets.isNotEmpty() && sockets[0].joins().isNotEmpty() }
        val socket = sockets[0]
        val join = socket.joins().single()
        socket.inject(
            """{"topic":"chat-notifications:acct-me","event":"phx_reply","ref":"${join["ref"]!!.jsonPrimitive.contentOrNull}","payload":{"status":"error","response":{"reason":"unauthorized"}}}""",
        )
        awaitCondition { handle.status == RealtimeStatus.UNAVAILABLE }
        // Immediate refresh, then polling while unavailable.
        awaitCondition { refreshes.get() >= 3 }
        handle.close()
        val settled = refreshes.get()
        Thread.sleep(160)
        assertEquals("poll stops on close", settled, refreshes.get())
        realtime.close()
    }

    @Test
    fun `room and study room bindings match web`() {
        val realtime = socialRealtime()
        val room = realtime.room("room-1", me, "Me")
        val study = realtime.studyRoom("study-1", me, "Me")
        awaitCondition { sockets.isNotEmpty() && sockets[0].joins().size >= 2 }
        val topics = sockets[0].joins().map {
            it["topic"]!!.jsonPrimitive.contentOrNull
        }
        assertTrue(topics.containsAll(listOf("room:room-1", "study-room:study-1")))
        val tables = sockets[0].joins().flatMap { join ->
            join["payload"]!!.jsonObject["config"]!!.jsonObject["postgres_changes"]!!
                .let { it as kotlinx.serialization.json.JsonArray }
                .map { it.jsonObject["table"]!!.jsonPrimitive.contentOrNull }
        }
        assertEquals(
            setOf("live_rooms", "live_room_players", "study_rooms", "study_room_members"),
            tables.toSet(),
        )
        room.close()
        study.close()
        realtime.close()
    }
}
