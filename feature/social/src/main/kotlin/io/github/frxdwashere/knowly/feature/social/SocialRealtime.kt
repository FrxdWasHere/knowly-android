package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Social-surface realtime wiring over [RealtimeClient], mirroring
 * web `1f31f7c` (`chat.ts`, `chat-presence.ts`, `rooms.ts`,
 * `study-rooms.ts`, `friendships.ts`) with the private-channel
 * topic names from [RealtimeTopics]:
 *
 * - chat thread: `chat-thread:<id>` — postgres_changes on
 *   `chat_messages` (`thread_id=eq.<id>`) + `chat_threads`
 *   (`id=eq.<id>`), presence, and `typing` broadcast. Web splits
 *   presence/typing onto `chat-presence:<threadId>`; that prefix is
 *   banned on Android (audit §3), so presence/typing ride the thread
 *   channel itself — the web private-channel patch must align.
 * - live room: `room:<id>` — postgres_changes on `live_rooms` +
 *   `live_room_players`, presence, `question` broadcast.
 * - study room: `study-room:<id>` — postgres_changes on
 *   `study_rooms` + `study_room_members`, presence.
 * - notifications: `chat-notifications:<uid>` — INSERTs on
 *   `chat_messages` (RLS scopes delivery to my threads).
 * - friendships: `friendships:incoming:<uid>` — changes on
 *   `friendships` (RLS scopes delivery to rows I am part of).
 *
 * Fallback contract (mandatory): realtime is an enhancement, never
 * the only path. On join failure/timeout/disconnect — including the
 * expected "policies not live yet" rejection — the surface gets
 * [RealtimeStatus.UNAVAILABLE], presence/typing clear (never stale,
 * never faked), and `onRefresh` (REST reload) runs immediately and
 * then on a poll cadence until the channel joins. On join, `onRefresh`
 * also runs once to close the fetch/subscribe gap (web Item 76).
 */
class SocialRealtime(
    private val client: RealtimeClient,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val fallbackPollMs: Long = 30_000,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    fun chatThread(
        threadId: String,
        me: AccountId,
        displayName: String,
        privacy: PrivacySettings,
        onMessagesChanged: () -> Unit = {},
        onThreadChanged: () -> Unit = {},
        onPresence: (List<RealtimePresenceEntry>) -> Unit = {},
        onTyping: (List<TypingUser>) -> Unit = {},
        onRefresh: () -> Unit = {},
    ): ChatRealtimeHandle {
        val topic = RealtimeTopics.chatThread(threadId).topic
        val handle = ChatRealtimeHandle(
            client = client,
            topic = topic,
            me = me,
            displayName = displayName,
            privacy = privacy,
            onTyping = onTyping,
            clock = clock,
            scope = scope,
        )
        val fallback = FallbackRefresher(scope, fallbackPollMs, onRefresh)
        handle.bindFallback(fallback)
        handle.attach(
            client.subscribe(
                channel = RealtimeTopics.chatThread(threadId),
                postgresChanges = listOf(
                    PostgresChangeBinding(
                        event = "*",
                        table = "chat_messages",
                        filter = "thread_id=eq.$threadId",
                    ),
                    PostgresChangeBinding(
                        event = "*",
                        table = "chat_threads",
                        filter = "id=eq.$threadId",
                    ),
                ),
                presence = true,
                onStatus = { status ->
                    handle.onStatus(status)
                    fallback.onStatus(status)
                },
                onPostgresChange = { change ->
                    when (change.binding.table) {
                        "chat_messages" -> onMessagesChanged()
                        "chat_threads" -> onThreadChanged()
                    }
                },
                onPresence = { entries ->
                    handle.onPresence(entries)
                    onPresence(entries)
                },
                onBroadcast = { event, payload ->
                    if (event == TYPING_EVENT) handle.onTypingBroadcast(payload)
                },
            ),
        )
        return handle
    }

    fun room(
        roomId: String,
        me: AccountId,
        displayName: String,
        onChanged: () -> Unit = {},
        onPresence: (List<RealtimePresenceEntry>) -> Unit = {},
        onQuestion: (index: Int) -> Unit = {},
        onRefresh: () -> Unit = {},
        onStatus: (RealtimeStatus) -> Unit = {},
    ): RoomRealtimeHandle {
        val topic = RealtimeTopics.room(roomId).topic
        val fallback = FallbackRefresher(scope, fallbackPollMs, onRefresh)
        val subscription = client.subscribe(
            channel = RealtimeTopics.room(roomId),
            postgresChanges = listOf(
                PostgresChangeBinding("*", "live_rooms", filter = "id=eq.$roomId"),
                PostgresChangeBinding(
                    "*", "live_room_players", filter = "room_id=eq.$roomId",
                ),
            ),
            presence = true,
            onStatus = { status ->
                if (status == RealtimeStatus.JOINED) {
                    client.track(topic, presencePayload(me, displayName, typing = false))
                }
                fallback.onStatus(status)
                onStatus(status)
            },
            onPostgresChange = { onChanged() },
            onPresence = onPresence,
            onBroadcast = { event, payload ->
                if (event == "question") {
                    payload["index"]?.jsonPrimitive?.contentOrNull
                        ?.toIntOrNull()?.let(onQuestion)
                }
            },
        )
        return RoomRealtimeHandle(client, topic, subscription, fallback)
    }

    fun studyRoom(
        roomId: String,
        me: AccountId,
        displayName: String,
        onChanged: () -> Unit = {},
        onPresence: (List<RealtimePresenceEntry>) -> Unit = {},
        onRefresh: () -> Unit = {},
        onStatus: (RealtimeStatus) -> Unit = {},
    ): RealtimeHandle {
        val topic = RealtimeTopics.studyRoom(roomId).topic
        val fallback = FallbackRefresher(scope, fallbackPollMs, onRefresh)
        val subscription = client.subscribe(
            channel = RealtimeTopics.studyRoom(roomId),
            postgresChanges = listOf(
                PostgresChangeBinding("*", "study_rooms", filter = "id=eq.$roomId"),
                PostgresChangeBinding(
                    "*", "study_room_members", filter = "room_id=eq.$roomId",
                ),
            ),
            presence = true,
            onStatus = { status ->
                if (status == RealtimeStatus.JOINED) {
                    client.track(topic, presencePayload(me, displayName, typing = false))
                }
                fallback.onStatus(status)
                // Track AB: the room screen clears presence the
                // moment the channel is not joined (never stale).
                onStatus(status)
            },
            onPostgresChange = { onChanged() },
            onPresence = onPresence,
        )
        return RealtimeHandle(subscription, fallback)
    }

    /** New-message INSERTs across my threads (notification surface). */
    fun notifications(
        me: AccountId,
        onNewMessage: (record: JsonObject) -> Unit = {},
        onRefresh: () -> Unit = {},
    ): RealtimeHandle {
        val fallback = FallbackRefresher(scope, fallbackPollMs, onRefresh)
        val subscription = client.subscribe(
            channel = RealtimeTopics.notifications(me),
            postgresChanges = listOf(
                PostgresChangeBinding(event = "INSERT", table = "chat_messages"),
            ),
            onStatus = fallback::onStatus,
            onPostgresChange = { change ->
                change.record?.let(onNewMessage)
            },
        )
        return RealtimeHandle(subscription, fallback)
    }

    fun friendships(
        me: AccountId,
        onChanged: () -> Unit = {},
        onRefresh: () -> Unit = {},
    ): RealtimeHandle {
        val fallback = FallbackRefresher(scope, fallbackPollMs, onRefresh)
        val subscription = client.subscribe(
            channel = RealtimeTopics.friendshipsIncoming(me),
            postgresChanges = listOf(
                PostgresChangeBinding(event = "*", table = "friendships"),
            ),
            onStatus = fallback::onStatus,
            onPostgresChange = { onChanged() },
        )
        return RealtimeHandle(subscription, fallback)
    }

    /**
     * Push a rotated access token to joined channels (call
     * periodically / on session change); sign-out or account switch
     * closes the client.
     */
    fun refreshAuth() = client.refreshAuth()

    /** Close every channel and the socket; cancels fallback polls. */
    fun close() {
        client.close()
        scope.cancel()
    }

    private fun presencePayload(
        me: AccountId,
        displayName: String,
        typing: Boolean,
    ): JsonObject = buildJsonObject {
        put("user_id", me.value)
        put("display_name", displayName)
        put("typing", typing)
        put("online_at", Instant.ofEpochMilli(clock()).toString())
    }

    companion object {
        const val TYPING_EVENT: String = "typing"
        const val TYPING_IDLE_MS: Long = 5_000
        const val TYPING_BROADCAST_MIN_INTERVAL_MS: Long = 2_000
    }
}

data class TypingUser(val userId: String, val displayName: String)

/** Lifecycle handle for one surface subscription. */
open class RealtimeHandle internal constructor(
    private val subscription: RealtimeSubscription,
    private val fallback: FallbackRefresher,
) {
    val status: RealtimeStatus get() = subscription.status

    open fun close() {
        fallback.stop()
        subscription.close()
    }
}

class RoomRealtimeHandle internal constructor(
    private val client: RealtimeClient,
    private val topic: String,
    subscription: RealtimeSubscription,
    fallback: FallbackRefresher,
) : RealtimeHandle(subscription, fallback) {

    /** Host question advance (instant; the DB row stays truth). */
    fun broadcastQuestion(index: Int): Boolean = client.broadcast(
        topic, "question", buildJsonObject { put("index", index) },
    )
}

/**
 * Chat presence + typing for one open thread. Typing broadcasts are
 * rate-limited exactly like web: transitions immediately, steady
 * typing at most every [SocialRealtime.TYPING_BROADCAST_MIN_INTERVAL_MS],
 * entries expire [SocialRealtime.TYPING_IDLE_MS] after their last
 * refresh. Privacy opt-outs are honoured live: presence tracking
 * only when [PrivacySettings.presenceVisible], typing broadcasts
 * only when [PrivacySettings.typingIndicators].
 */
class ChatRealtimeHandle internal constructor(
    private val client: RealtimeClient,
    private val topic: String,
    private val me: AccountId,
    private val displayName: String,
    privacy: PrivacySettings,
    private val onTyping: (List<TypingUser>) -> Unit,
    private val clock: () -> Long,
    private val scope: CoroutineScope,
) {
    @Volatile
    private var privacy: PrivacySettings = privacy
    private var subscription: RealtimeSubscription? = null
    private var fallback: FallbackRefresher? = null
    private var sweepJob: Job? = null

    private val lock = Any()
    private var myTyping = false
    private var lastSentAt: Long? = null
    private var lastSentTyping = false
    private val typing = LinkedHashMap<String, TypingEntry>()

    private data class TypingEntry(
        val userId: String,
        val displayName: String,
        val at: Long,
    )

    val status: RealtimeStatus
        get() = subscription?.status ?: RealtimeStatus.JOINING

    internal fun attach(subscription: RealtimeSubscription) {
        this.subscription = subscription
        sweepJob = scope.launch {
            while (true) {
                delay(1_000)
                pruneTyping()
            }
        }
    }

    internal fun bindFallback(fallback: FallbackRefresher) {
        this.fallback = fallback
    }

    internal fun onStatus(status: RealtimeStatus) {
        when (status) {
            RealtimeStatus.JOINED -> reconcileTracking()
            RealtimeStatus.UNAVAILABLE, RealtimeStatus.CLOSED -> {
                // No stale typing/presence when realtime is down.
                val hadTyping = synchronized(lock) {
                    val had = typing.isNotEmpty()
                    typing.clear()
                    had
                }
                if (hadTyping) onTyping(emptyList())
            }
            RealtimeStatus.JOINING -> Unit
        }
    }

    internal fun onPresence(entries: List<RealtimePresenceEntry>) {
        val now = clock()
        var changed = false
        synchronized(lock) {
            entries.forEach { entry ->
                if (entry.userId == me.value) return@forEach
                if (entry.typing) {
                    typing[entry.userId] = TypingEntry(
                        entry.userId, entry.displayName ?: "Someone", now,
                    )
                    changed = true
                } else if (typing.remove(entry.userId) != null) {
                    changed = true
                }
            }
        }
        if (changed) emitTyping()
    }

    internal fun onTypingBroadcast(payload: JsonObject) {
        val userId = payload["user_id"]?.jsonPrimitive?.contentOrNull ?: return
        if (userId == me.value) return
        when (payload["typing"]?.jsonPrimitive?.booleanOrNull) {
            true -> synchronized(lock) {
                typing[userId] = TypingEntry(
                    userId,
                    payload["display_name"]?.jsonPrimitive?.contentOrNull
                        ?: "Someone",
                    clock(),
                )
            }
            false -> synchronized(lock) { typing.remove(userId) }
            null -> return
        }
        emitTyping()
    }

    /** Report my typing state; safe on every keystroke. */
    fun setTyping(isTyping: Boolean) {
        if (!privacy.typingIndicators) return
        val now = clock()
        val transition: Boolean
        synchronized(lock) {
            val last = lastSentAt
            val due = when {
                last == null -> true
                isTyping != lastSentTyping -> true
                isTyping -> now - last >=
                    SocialRealtime.TYPING_BROADCAST_MIN_INTERVAL_MS
                else -> false
            }
            if (!due) return
            transition = myTyping != isTyping
            myTyping = isTyping
            lastSentAt = now
            lastSentTyping = isTyping
        }
        client.broadcast(topic, SocialRealtime.TYPING_EVENT, buildJsonObject {
            put("user_id", me.value)
            put("display_name", displayName)
            put("typing", isTyping)
            put("at", now)
        })
        if (transition) reconcileTracking()
    }

    /** Apply new privacy settings without reconnecting. */
    fun setPrivacy(settings: PrivacySettings) {
        privacy = settings
        reconcileTracking()
    }

    private fun reconcileTracking() {
        if (privacy.presenceVisible) {
            client.track(topic, buildJsonObject {
                put("user_id", me.value)
                put("display_name", displayName)
                put("typing", synchronized(lock) { myTyping })
                put("online_at", Instant.ofEpochMilli(clock()).toString())
            })
        } else {
            client.untrack(topic)
        }
    }

    private fun pruneTyping() {
        val now = clock()
        val changed = synchronized(lock) {
            val expired = typing.values
                .filter { now - it.at > SocialRealtime.TYPING_IDLE_MS }
                .map { it.userId }
            expired.forEach { typing.remove(it) }
            expired.isNotEmpty()
        }
        if (changed) emitTyping()
    }

    private fun emitTyping() {
        val users = synchronized(lock) {
            typing.values
                .map { TypingUser(it.userId, it.displayName) }
                .sortedBy { it.userId }
        }
        onTyping(users)
    }

    fun close() {
        sweepJob?.cancel()
        fallback?.stop()
        if (synchronized(lock) { myTyping }) {
            client.broadcast(topic, SocialRealtime.TYPING_EVENT, buildJsonObject {
                put("user_id", me.value)
                put("display_name", displayName)
                put("typing", false)
                put("at", clock())
            })
        }
        subscription?.close()
    }
}

/**
 * REST-refresh fallback: refresh once on join (gap close) and once
 * on becoming unavailable, then poll while unavailable. Polling
 * stops the moment the channel joins or the handle closes — REST is
 * the fallback, not a second live path running forever.
 */
internal class FallbackRefresher(
    private val scope: CoroutineScope,
    private val pollMs: Long,
    private val refresh: () -> Unit,
) {
    private val lock = Any()
    private var pollJob: Job? = null
    private var stopped = false

    fun onStatus(status: RealtimeStatus) {
        when (status) {
            RealtimeStatus.JOINED -> {
                stopPoll()
                refresh()
            }
            RealtimeStatus.UNAVAILABLE -> {
                refresh()
                startPoll()
            }
            RealtimeStatus.CLOSED -> stop()
            RealtimeStatus.JOINING -> Unit
        }
    }

    private fun startPoll() {
        synchronized(lock) {
            if (stopped || pollJob?.isActive == true) return
            pollJob = scope.launch {
                while (true) {
                    delay(pollMs)
                    refresh()
                }
            }
        }
    }

    private fun stopPoll() {
        synchronized(lock) {
            pollJob?.cancel()
            pollJob = null
        }
    }

    fun stop() {
        synchronized(lock) { stopped = true }
        stopPoll()
    }
}
