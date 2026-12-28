package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.Session
import java.util.Collections
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Fake socket: records outbound frames, injects inbound ones. */
internal class FakeRealtimeSocket : RealtimeSocket {
    val sent: MutableList<String> = Collections.synchronizedList(mutableListOf())
    @Volatile var url: String? = null
    @Volatile var closed: Boolean = false
    var failConnect: Boolean = false
    private var onText: ((String) -> Unit)? = null
    private var onClosed: ((Throwable?) -> Unit)? = null

    override fun connect(
        url: String,
        onText: (String) -> Unit,
        onClosed: (Throwable?) -> Unit,
    ) {
        if (failConnect) throw RuntimeException("connect refused")
        this.url = url
        this.onText = onText
        this.onClosed = onClosed
    }

    override fun send(text: String): Boolean {
        if (closed) return false
        sent += text
        return true
    }

    override fun close() {
        if (closed) return
        closed = true
        onClosed?.invoke(null)
    }

    fun inject(text: String) = onText?.invoke(text)

    fun serverDrop() {
        closed = true
        onClosed?.invoke(RuntimeException("socket dropped"))
    }

    fun sentJson(): List<JsonObject> = synchronized(sent) {
        sent.map { Json.parseToJsonElement(it).jsonObject }
    }

    fun joins(): List<JsonObject> =
        sentJson().filter { it["event"]?.jsonPrimitive?.contentOrNull == "phx_join" }
}

internal fun awaitCondition(timeoutMs: Long = 3_000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (condition()) return
        Thread.sleep(5)
    }
    fail("condition not met within ${timeoutMs}ms")
}

class RealtimeClientTest {

    private val me = AccountId("acct-me")
    private val config = CloudConfig(
        "https://example.supabase.co", "sb_publishable_testkey",
    )
    private var session: Session? = Session(
        accountId = me,
        email = "me@example.com",
        accessToken = "user-jwt",
        refreshToken = "refresh",
        expiresAtEpochMs = Long.MAX_VALUE / 2,
        authenticatedAtEpochMs = 0L,
    )
    private val sockets = Collections.synchronizedList(mutableListOf<FakeRealtimeSocket>())

    private fun client(
        heartbeatMs: Long = 25_000,
        joinTimeoutMs: Long = 10_000,
        retryBaseMs: Long = 60,
    ) = RealtimeClient(
        config = config,
        sessionProvider = { session },
        socketFactory = { FakeRealtimeSocket().also { sockets += it } },
        heartbeatMs = heartbeatMs,
        joinTimeoutMs = joinTimeoutMs,
        retryBaseMs = retryBaseMs,
        retryCapMs = 240,
    )

    private fun replyOk(socket: FakeRealtimeSocket, join: JsonObject, ids: List<Long> = listOf(7L)) {
        val ref = join["ref"]!!.jsonPrimitive.contentOrNull
        socket.inject(
            buildJsonObject {
                put("topic", join["topic"]!!.jsonPrimitive.contentOrNull!!)
                put("event", "phx_reply")
                put("ref", ref!!)
                put("payload", buildJsonObject {
                    put("status", "ok")
                    put("response", buildJsonObject {
                        put("postgres_changes", kotlinx.serialization.json.buildJsonArray {
                            ids.forEach { id ->
                                add(buildJsonObject { put("id", id) })
                            }
                        })
                    })
                })
            }.toString(),
        )
    }

    @Test
    fun `join is private with jwt bindings and presence key`() {
        val client = client()
        val statuses = Collections.synchronizedList(mutableListOf<RealtimeStatus>())
        val changes = Collections.synchronizedList(mutableListOf<PostgresChangeEvent>())
        val presence = Collections.synchronizedList(mutableListOf<List<RealtimePresenceEntry>>())
        val broadcasts = Collections.synchronizedList(mutableListOf<Pair<String, JsonObject>>())
        val sub = client.subscribe(
            channel = RealtimeTopics.chatThread("thread-1"),
            postgresChanges = listOf(
                PostgresChangeBinding("*", "chat_messages", filter = "thread_id=eq.thread-1"),
            ),
            presence = true,
            onStatus = { statuses += it },
            onPostgresChange = { changes += it },
            onPresence = { presence += it },
            onBroadcast = { event, payload -> broadcasts += event to payload },
        )
        awaitCondition { sockets.isNotEmpty() && sockets[0].joins().isNotEmpty() }
        val socket = sockets[0]
        assertTrue(socket.url!!.startsWith("wss://example.supabase.co/realtime/v1/websocket?"))
        assertTrue(socket.url!!.contains("apikey=sb_publishable_testkey"))
        assertTrue(socket.url!!.contains("vsn=1.0.0"))
        val join = socket.joins().single()
        assertEquals("chat-thread:thread-1", join["topic"]!!.jsonPrimitive.contentOrNull)
        val payload = join["payload"]!!.jsonObject
        assertEquals("user-jwt", payload["access_token"]!!.jsonPrimitive.contentOrNull)
        val joinConfig = payload["config"]!!.jsonObject
        assertEquals(true, joinConfig["private"]!!.jsonPrimitive.booleanOrNull)
        assertEquals(
            "acct-me",
            joinConfig["presence"]!!.jsonObject["key"]!!.jsonPrimitive.contentOrNull,
        )
        val binding = joinConfig["postgres_changes"]!!.jsonArray.single().jsonObject
        assertEquals("chat_messages", binding["table"]!!.jsonPrimitive.contentOrNull)
        assertEquals(
            "thread_id=eq.thread-1",
            binding["filter"]!!.jsonPrimitive.contentOrNull,
        )

        replyOk(socket, join)
        awaitCondition { sub.status == RealtimeStatus.JOINED }

        // postgres_changes matched by server binding id.
        socket.inject(
            """{"topic":"chat-thread:thread-1","event":"postgres_changes","payload":{"ids":[7],"data":{"type":"INSERT","schema":"public","table":"chat_messages","record":{"id":"m1","body":"hi"},"old_record":{}}}}""",
        )
        awaitCondition { changes.isNotEmpty() }
        assertEquals("INSERT", changes.single().eventType)
        assertEquals(
            "hi",
            changes.single().record!!["body"]!!.jsonPrimitive.contentOrNull,
        )

        // Presence only ever from the server.
        socket.inject(
            """{"topic":"chat-thread:thread-1","event":"presence_state","payload":{"acct-friend":[{"user_id":"acct-friend","display_name":"Friend","typing":true,"phx_ref":"a"}]}}""",
        )
        awaitCondition { presence.isNotEmpty() }
        assertEquals("acct-friend", presence.last().single().userId)
        assertTrue(presence.last().single().typing)
        socket.inject(
            """{"topic":"chat-thread:thread-1","event":"presence_diff","payload":{"joins":{},"leaves":{"acct-friend":[{"user_id":"acct-friend","phx_ref":"a"}]}}}""",
        )
        awaitCondition { presence.last().isEmpty() }

        // Broadcast in + out (private flag on the wire).
        socket.inject(
            """{"topic":"chat-thread:thread-1","event":"broadcast","payload":{"type":"broadcast","event":"typing","payload":{"user_id":"acct-friend","typing":true}}}""",
        )
        awaitCondition { broadcasts.isNotEmpty() }
        assertEquals("typing", broadcasts.single().first)
        assertTrue(
            client.broadcast(
                "chat-thread:thread-1", "typing",
                buildJsonObject { put("user_id", "acct-me") },
            ),
        )
        val outbound = socket.sentJson().last {
            it["event"]?.jsonPrimitive?.contentOrNull == "broadcast"
        }
        assertEquals(
            true,
            outbound["payload"]!!.jsonObject["private"]!!.jsonPrimitive.booleanOrNull,
        )

        // Track + untrack.
        client.track(
            "chat-thread:thread-1",
            buildJsonObject { put("user_id", "acct-me") },
        )
        awaitCondition {
            socket.sentJson().any {
                it["event"]?.jsonPrimitive?.contentOrNull == "presence" &&
                    it["payload"]!!.jsonObject["event"]?.jsonPrimitive
                        ?.contentOrNull == "track"
            }
        }
        sub.close()
        assertEquals(RealtimeStatus.CLOSED, sub.status)
        assertTrue(
            socket.sentJson().any {
                it["event"]?.jsonPrimitive?.contentOrNull == "phx_leave"
            },
        )
        client.close()
    }

    @Test
    fun `join rejection falls back and retries private never public`() {
        val client = client()
        val statuses = Collections.synchronizedList(mutableListOf<RealtimeStatus>())
        val sub = client.subscribe(
            channel = RealtimeTopics.notifications(me),
            postgresChanges = listOf(
                PostgresChangeBinding("INSERT", "chat_messages"),
            ),
            onStatus = { statuses += it },
        )
        awaitCondition { sockets.isNotEmpty() && sockets[0].joins().isNotEmpty() }
        val socket = sockets[0]
        val join = socket.joins().single()
        assertEquals(
            "chat-notifications:acct-me",
            join["topic"]!!.jsonPrimitive.contentOrNull,
        )
        // Policies not live yet: server rejects the private join.
        socket.inject(
            """{"topic":"chat-notifications:acct-me","event":"phx_reply","ref":"${join["ref"]!!.jsonPrimitive.contentOrNull}","payload":{"status":"error","response":{"reason":"unauthorized"}}}""",
        )
        awaitCondition { sub.status == RealtimeStatus.UNAVAILABLE }
        // Backoff retry re-joins the same private topic.
        awaitCondition { socket.joins().size >= 2 }
        val retry = socket.joins()[1]
        assertEquals(
            true,
            retry["payload"]!!.jsonObject["config"]!!.jsonObject["private"]!!
                .jsonPrimitive.booleanOrNull,
        )
        replyOk(socket, retry)
        awaitCondition { sub.status == RealtimeStatus.JOINED }
        assertTrue(statuses.contains(RealtimeStatus.UNAVAILABLE))
        client.close()
    }

    @Test
    fun `socket drop clears presence and reconnects`() {
        val client = client()
        val presence = Collections.synchronizedList(mutableListOf<List<RealtimePresenceEntry>>())
        val sub = client.subscribe(
            channel = RealtimeTopics.studyRoom("room-1"),
            presence = true,
            onPresence = { presence += it },
        )
        awaitCondition { sockets.isNotEmpty() && sockets[0].joins().isNotEmpty() }
        replyOk(sockets[0], sockets[0].joins().single(), ids = emptyList())
        awaitCondition { sub.status == RealtimeStatus.JOINED }
        sockets[0].inject(
            """{"topic":"study-room:room-1","event":"presence_state","payload":{"acct-friend":[{"user_id":"acct-friend","phx_ref":"a"}]}}""",
        )
        awaitCondition { presence.isNotEmpty() && presence.last().isNotEmpty() }

        sockets[0].serverDrop()
        awaitCondition { sub.status == RealtimeStatus.UNAVAILABLE }
        assertTrue("presence must clear, never go stale", presence.last().isEmpty())
        // Reconnect on a fresh socket and rejoin.
        awaitCondition { sockets.size >= 2 && sockets[1].joins().isNotEmpty() }
        replyOk(sockets[1], sockets[1].joins().single(), ids = emptyList())
        awaitCondition { sub.status == RealtimeStatus.JOINED }
        client.close()
        assertTrue(sockets[1].closed)
    }

    @Test
    fun `join timeout leaves and marks unavailable`() {
        val client = client(joinTimeoutMs = 60)
        val sub = client.subscribe(channel = RealtimeTopics.room("room-9"))
        awaitCondition { sockets.isNotEmpty() && sockets[0].joins().isNotEmpty() }
        awaitCondition { sub.status == RealtimeStatus.UNAVAILABLE }
        assertTrue(
            sockets[0].sentJson().any {
                it["event"]?.jsonPrimitive?.contentOrNull == "phx_leave"
            },
        )
        client.close()
    }

    @Test
    fun `heartbeat runs and banned topics cannot be constructed`() {
        val client = client(heartbeatMs = 40)
        client.subscribe(channel = RealtimeTopics.friendshipsIncoming(me))
        awaitCondition { sockets.isNotEmpty() && sockets[0].joins().isNotEmpty() }
        assertEquals(
            "friendships:incoming:acct-me",
            sockets[0].joins().single()["topic"]!!.jsonPrimitive.contentOrNull,
        )
        awaitCondition {
            sockets[0].sentJson().any {
                it["topic"]?.jsonPrimitive?.contentOrNull == "phoenix" &&
                    it["event"]?.jsonPrimitive?.contentOrNull == "heartbeat"
            }
        }
        client.close()
        for (banned in listOf("chat-presence:global", "chat-presence:thread-1", "room:global")) {
            try {
                RealtimeChannel(banned)
                fail("banned topic must throw: $banned")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
        try {
            RealtimeChannel("chat-thread:1", private = false)
            fail("public channel must throw")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `signed out opens no socket`() {
        session = null
        val client = client()
        val sub = client.subscribe(channel = RealtimeTopics.chatThread("t"))
        awaitCondition { sub.status == RealtimeStatus.UNAVAILABLE }
        assertTrue(sockets.isEmpty())
        client.close()
    }

    @Test
    fun `websocket frame codec and accept vector`() {
        // RFC 6455 §1.3 example.
        assertEquals(
            "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
            webSocketAccept("dGhlIHNhbXBsZSBub25jZQ=="),
        )
        val mask = byteArrayOf(1, 2, 3, 4)
        for (size in listOf(0, 5, 125, 126, 1_000, 70_000)) {
            val payload = ByteArray(size) { (it % 251).toByte() }
            val encoded = encodeClientFrame(WsOpcode.TEXT, payload, mask)
            assertTrue("client frames are masked", encoded[1].toInt() and 0x80 != 0)
            val decoder = WsFrameDecoder()
            // Feed in odd chunks to prove streaming decode.
            val frames = mutableListOf<WsFrame>()
            var offset = 0
            while (offset < encoded.size) {
                val chunk = minOf(7, encoded.size - offset)
                frames += decoder.feed(encoded.copyOfRange(offset, offset + chunk))
                offset += chunk
            }
            assertEquals(1, frames.size)
            assertTrue(frames.single().fin)
            assertEquals(WsOpcode.TEXT, frames.single().opcode)
            assertTrue(payload.contentEquals(frames.single().payload))
        }
        assertFalse(
            WsFrameDecoder().feed(byteArrayOf(0x81.toByte())).isNotEmpty(),
        )
    }
}
