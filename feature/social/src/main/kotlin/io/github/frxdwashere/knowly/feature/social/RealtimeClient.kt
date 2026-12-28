package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.Session
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Supabase Realtime client: Phoenix channels protocol (vsn 1.0.0,
 * JSON text frames) over [RealtimeSocket].
 *
 * Private channels only. The topic type ([RealtimeChannel]) already
 * forbids public/global topics at construction; this client
 * additionally hard-codes `"private": true` in every join config, so
 * there is no code path that joins a public channel. Joining a
 * private channel is authorized server-side by `realtime.messages`
 * RLS policies against the user JWT sent as `access_token` in the
 * join payload (the publishable key rides in the socket URL as
 * `apikey`, exactly like supabase-js). Until those policies are live
 * (Fred's SQL pack migration 02) joins are rejected — that is an
 * expected state, handled as [RealtimeStatus.UNAVAILABLE] with
 * backoff retry, and callers fall back to REST refresh. Presence is
 * never faked: the presence map is populated only from server
 * `presence_state` / `presence_diff` and cleared on any disconnect.
 *
 * One socket multiplexes every channel. Lifecycle: [subscribe]
 * registers a channel and connects lazily; the returned handle's
 * [RealtimeSubscription.close] leaves that channel; [close] leaves
 * everything, closes the socket, and cancels heartbeat/retry. A
 * session change to a different account (or sign-out) closes the
 * client — the UI recreates it per account — while a same-account
 * token rotation is pushed to joined channels as `access_token`,
 * like supabase-js `setAuth`.
 */
enum class RealtimeStatus { JOINING, JOINED, UNAVAILABLE, CLOSED }

/** One `postgres_changes` binding requested at join (web parity). */
data class PostgresChangeBinding(
    /** INSERT / UPDATE / DELETE / * */
    val event: String,
    val table: String,
    val schema: String = "public",
    /** PostgREST-style filter, e.g. `thread_id=eq.<id>`. */
    val filter: String? = null,
)

/** A delivered `postgres_changes` event, matched to its binding. */
data class PostgresChangeEvent(
    val binding: PostgresChangeBinding,
    /** INSERT / UPDATE / DELETE as reported by the server. */
    val eventType: String,
    val record: JsonObject?,
    val oldRecord: JsonObject?,
)

/** One tracked presence entry (web `PresenceEntry` shape). */
data class RealtimePresenceEntry(
    val userId: String,
    val displayName: String? = null,
    val typing: Boolean = false,
)

class RealtimeSubscription internal constructor(
    val topic: String,
    private val onClose: () -> Unit,
) {
    @Volatile
    var status: RealtimeStatus = RealtimeStatus.JOINING
        internal set

    fun close() = onClose()
}

class RealtimeClient(
    private val config: CloudConfig,
    private val sessionProvider: () -> Session?,
    private val socketFactory: () -> RealtimeSocket = { TlsWebSocket() },
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val heartbeatMs: Long = 25_000,
    private val joinTimeoutMs: Long = 10_000,
    private val retryBaseMs: Long = 5_000,
    private val retryCapMs: Long = 60_000,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val lock = Any()
    private val refs = AtomicLong(0)
    private val channels = LinkedHashMap<String, ChannelState>()
    private var socket: RealtimeSocket? = null
    private var connecting = false
    private var closed = false
    private var connectedAccountId: String? = null
    private var lastAccessToken: String? = null
    private var retryAttempt = 0
    private var retryJob: Job? = null
    private var heartbeatJob: Job? = null

    private inner class ChannelState(
        val channel: RealtimeChannel,
        val bindings: List<PostgresChangeBinding>,
        val presence: Boolean,
        val onStatus: (RealtimeStatus) -> Unit,
        val onPostgresChange: (PostgresChangeEvent) -> Unit,
        val onPresence: (List<RealtimePresenceEntry>) -> Unit,
        val onBroadcast: (event: String, payload: JsonObject) -> Unit,
    ) {
        var status: RealtimeStatus = RealtimeStatus.JOINING
        var joinRef: String? = null
        var bindingIds: List<Long?> = bindings.map { null }
        var presenceState: Map<String, List<JsonObject>> = emptyMap()
        /** Desired own presence payload; (re)sent on every join. */
        var desiredTrack: JsonObject? = null
        var joinTimeoutJob: Job? = null
        lateinit var subscription: RealtimeSubscription
    }

    /**
     * Join [channel] (private, always) with the given bindings.
     * Callbacks may fire on any thread. Re-subscribing a live topic
     * replaces the previous subscription.
     */
    fun subscribe(
        channel: RealtimeChannel,
        postgresChanges: List<PostgresChangeBinding> = emptyList(),
        presence: Boolean = false,
        onStatus: (RealtimeStatus) -> Unit = {},
        onPostgresChange: (PostgresChangeEvent) -> Unit = {},
        onPresence: (List<RealtimePresenceEntry>) -> Unit = {},
        onBroadcast: (event: String, payload: JsonObject) -> Unit = { _, _ -> },
    ): RealtimeSubscription {
        val state = ChannelState(
            channel, postgresChanges, presence,
            onStatus, onPostgresChange, onPresence, onBroadcast,
        )
        state.subscription = RealtimeSubscription(channel.topic) {
            unsubscribe(channel.topic)
        }
        val replaced: ChannelState?
        synchronized(lock) {
            if (closed) {
                // Lifecycle race (effect re-running during teardown)
                // must degrade to a closed handle, never crash UI.
                state.subscription.status = RealtimeStatus.CLOSED
                return state.subscription
            }
            replaced = channels.put(channel.topic, state)
        }
        replaced?.let { leave(it) }
        ensureConnectedOrJoin(state)
        return state.subscription
    }

    /** Track own presence on [topic]; queued until the channel joins. */
    fun track(topic: String, payload: JsonObject) {
        val state = synchronized(lock) {
            channels[topic]?.also { it.desiredTrack = payload }
        } ?: return
        if (state.status == RealtimeStatus.JOINED) sendTrack(state, payload)
    }

    fun untrack(topic: String) {
        val state = synchronized(lock) {
            channels[topic]?.also { it.desiredTrack = null }
        } ?: return
        if (state.status == RealtimeStatus.JOINED) {
            push(state, "presence", buildJsonObject {
                put("type", "presence")
                put("event", "untrack")
            })
        }
    }

    /**
     * Send a broadcast on a joined channel. Ephemeral by design:
     * returns false (dropped) when not joined — typing/question
     * signals are never queued for later delivery.
     */
    fun broadcast(topic: String, event: String, payload: JsonObject): Boolean {
        val state = synchronized(lock) { channels[topic] } ?: return false
        if (state.status != RealtimeStatus.JOINED) return false
        return push(state, "broadcast", buildJsonObject {
            put("type", "broadcast")
            put("event", event)
            put("payload", payload)
            put("private", true)
        })
    }

    /**
     * Re-read the session: same account + rotated token pushes
     * `access_token` to joined channels; sign-out or an account
     * switch closes the client (topics embed the old uid).
     */
    fun refreshAuth() {
        val session = sessionProvider()
        val accountId = synchronized(lock) { connectedAccountId }
        when {
            session == null -> if (accountId != null) close()
            accountId != null && session.accountId.value != accountId -> close()
            session.accessToken != synchronized(lock) { lastAccessToken } -> {
                synchronized(lock) { lastAccessToken = session.accessToken }
                val joined = synchronized(lock) {
                    channels.values.filter { it.status == RealtimeStatus.JOINED }
                }
                joined.forEach { state ->
                    push(state, "access_token", buildJsonObject {
                        put("access_token", session.accessToken)
                    })
                }
            }
        }
    }

    fun close() {
        val states: List<ChannelState>
        val sock: RealtimeSocket?
        synchronized(lock) {
            if (closed) return
            closed = true
            states = channels.values.toList()
            channels.clear()
            sock = socket
            socket = null
        }
        states.forEach { state ->
            state.joinTimeoutJob?.cancel()
            if (state.status == RealtimeStatus.JOINED ||
                state.status == RealtimeStatus.JOINING
            ) {
                pushRaw(sock, state.channel.topic, "phx_leave", JsonObject(emptyMap()), state.joinRef)
            }
            setStatus(state, RealtimeStatus.CLOSED)
        }
        sock?.close()
        scope.cancel()
    }

    // -- connection management ----------------------------------------

    private fun ensureConnectedOrJoin(state: ChannelState) {
        val sock = synchronized(lock) { socket }
        if (sock != null) {
            join(state)
        } else {
            ensureConnected()
        }
    }

    private fun ensureConnected() {
        synchronized(lock) {
            if (closed || socket != null || connecting || channels.isEmpty()) return
            connecting = true
        }
        scope.launch {
            val session = sessionProvider()
            if (session == null) {
                // Signed out: no socket, no fake presence. Retry on
                // the backoff cadence in case a session appears; the
                // UI normally closes the client on sign-out anyway.
                synchronized(lock) { connecting = false }
                markAllUnavailable()
                scheduleRetry()
                return@launch
            }
            val candidate = socketFactory()
            try {
                candidate.connect(
                    url = socketUrl(),
                    onText = { text -> onMessage(candidate, text) },
                    onClosed = { onSocketClosed(candidate) },
                )
            } catch (failure: Throwable) {
                synchronized(lock) { connecting = false }
                markAllUnavailable()
                scheduleRetry()
                return@launch
            }
            val states: List<ChannelState>
            synchronized(lock) {
                connecting = false
                if (closed) {
                    candidate.close()
                    return@launch
                }
                socket = candidate
                connectedAccountId = session.accountId.value
                lastAccessToken = session.accessToken
                states = channels.values.toList()
            }
            startHeartbeat(candidate)
            states.forEach { join(it) }
        }
    }

    private fun socketUrl(): String {
        val host = URI(config.projectUrl).host
        val apikey = URLEncoder.encode(config.publishableKey, "UTF-8")
        return "wss://$host/realtime/v1/websocket?apikey=$apikey&vsn=1.0.0"
    }

    private fun startHeartbeat(sock: RealtimeSocket) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (true) {
                delay(heartbeatMs)
                val sent = sock.send(
                    phoenixMessage("phoenix", "heartbeat", JsonObject(emptyMap()), nextRef(), null),
                )
                if (!sent) {
                    sock.close()
                    break
                }
            }
        }
    }

    private fun onSocketClosed(sock: RealtimeSocket) {
        val isCurrent = synchronized(lock) {
            if (socket === sock) {
                socket = null
                true
            } else {
                false
            }
        }
        if (!isCurrent) return
        heartbeatJob?.cancel()
        markAllUnavailable()
        scheduleRetry()
    }

    private fun markAllUnavailable() {
        val states = synchronized(lock) { channels.values.toList() }
        states.forEach { state ->
            state.joinTimeoutJob?.cancel()
            state.joinRef = null
            state.bindingIds = state.bindings.map { null }
            if (state.presenceState.isNotEmpty()) {
                state.presenceState = emptyMap()
                state.onPresence(emptyList())
            }
            if (state.status != RealtimeStatus.CLOSED) {
                setStatus(state, RealtimeStatus.UNAVAILABLE)
            }
        }
    }

    private fun scheduleRetry() {
        synchronized(lock) {
            if (closed || channels.isEmpty() || retryJob?.isActive == true) return
            val shift = retryAttempt.coerceAtMost(6)
            val wait = minOf(retryCapMs, retryBaseMs shl shift)
            retryAttempt++
            retryJob = scope.launch {
                delay(wait)
                synchronized(lock) { retryJob = null }
                val sock = synchronized(lock) { socket }
                if (sock != null) {
                    val pending = synchronized(lock) {
                        channels.values.filter {
                            it.status == RealtimeStatus.UNAVAILABLE
                        }
                    }
                    pending.forEach { join(it) }
                } else {
                    ensureConnected()
                }
            }
        }
    }

    // -- channel join / leave -----------------------------------------

    private fun join(state: ChannelState) {
        val session = sessionProvider()
        if (session == null) {
            setStatus(state, RealtimeStatus.UNAVAILABLE)
            scheduleRetry()
            return
        }
        val ref = nextRef()
        synchronized(lock) {
            if (closed || channels[state.channel.topic] !== state) return
            state.joinRef = ref
        }
        setStatus(state, RealtimeStatus.JOINING)
        val payload = buildJsonObject {
            putJsonObject("config") {
                putJsonObject("broadcast") {
                    put("ack", false)
                    put("self", false)
                }
                putJsonObject("presence") {
                    put("key", session.accountId.value)
                }
                putJsonArray("postgres_changes") {
                    state.bindings.forEach { binding ->
                        add(buildJsonObject {
                            put("event", binding.event)
                            put("schema", binding.schema)
                            put("table", binding.table)
                            binding.filter?.let { put("filter", it) }
                        })
                    }
                }
                // Private-only, hard-coded: no public join path exists.
                put("private", true)
            }
            put("access_token", session.accessToken)
        }
        val sock = synchronized(lock) { socket }
        val sent = sock?.send(
            phoenixMessage(state.channel.topic, "phx_join", payload, ref, ref),
        ) ?: false
        if (!sent) {
            setStatus(state, RealtimeStatus.UNAVAILABLE)
            scheduleRetry()
            return
        }
        state.joinTimeoutJob?.cancel()
        state.joinTimeoutJob = scope.launch {
            delay(joinTimeoutMs)
            val stillJoining = synchronized(lock) {
                channels[state.channel.topic] === state &&
                    state.status == RealtimeStatus.JOINING &&
                    state.joinRef == ref
            }
            if (stillJoining) {
                // Join never answered (e.g. policies not live and the
                // server drops it): leave so a late reply cannot
                // resurrect the channel, then retry with backoff.
                push(state, "phx_leave", JsonObject(emptyMap()))
                synchronized(lock) { state.joinRef = null }
                setStatus(state, RealtimeStatus.UNAVAILABLE)
                scheduleRetry()
            }
        }
    }

    private fun unsubscribe(topic: String) {
        val state = synchronized(lock) { channels.remove(topic) } ?: return
        leave(state)
        setStatus(state, RealtimeStatus.CLOSED)
    }

    private fun leave(state: ChannelState) {
        state.joinTimeoutJob?.cancel()
        if (state.status == RealtimeStatus.JOINED ||
            state.status == RealtimeStatus.JOINING
        ) {
            push(state, "phx_leave", JsonObject(emptyMap()))
        }
        if (state.presenceState.isNotEmpty()) {
            state.presenceState = emptyMap()
            state.onPresence(emptyList())
        }
    }

    private fun setStatus(state: ChannelState, status: RealtimeStatus) {
        val changed = synchronized(lock) {
            if (state.status == status) {
                false
            } else {
                state.status = status
                state.subscription.status = status
                true
            }
        }
        if (changed) state.onStatus(status)
    }

    // -- inbound -------------------------------------------------------

    private fun onMessage(sock: RealtimeSocket, text: String) {
        if (synchronized(lock) { socket !== sock }) return
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }
            .getOrNull() ?: return
        val topic = root["topic"]?.jsonPrimitive?.contentOrNull ?: return
        val event = root["event"]?.jsonPrimitive?.contentOrNull ?: return
        val payload = root["payload"] as? JsonObject ?: JsonObject(emptyMap())
        val ref = root["ref"]?.jsonPrimitive?.contentOrNull
        if (topic == "phoenix") return // heartbeat replies
        val state = synchronized(lock) { channels[topic] } ?: return
        when (event) {
            "phx_reply" -> onReply(state, ref, payload)
            "phx_error", "phx_close" -> {
                if (state.status != RealtimeStatus.CLOSED) {
                    state.joinTimeoutJob?.cancel()
                    synchronized(lock) { state.joinRef = null }
                    if (state.presenceState.isNotEmpty()) {
                        state.presenceState = emptyMap()
                        state.onPresence(emptyList())
                    }
                    setStatus(state, RealtimeStatus.UNAVAILABLE)
                    scheduleRetry()
                }
            }
            "system" -> {
                // postgres_changes subscription failure surfaces here.
                if (payload["status"]?.jsonPrimitive?.contentOrNull == "error" &&
                    state.status == RealtimeStatus.JOINED
                ) {
                    push(state, "phx_leave", JsonObject(emptyMap()))
                    synchronized(lock) { state.joinRef = null }
                    setStatus(state, RealtimeStatus.UNAVAILABLE)
                    scheduleRetry()
                }
            }
            "postgres_changes" -> onPostgresChanges(state, payload)
            "presence_state" -> {
                state.presenceState = parsePresenceMap(payload)
                state.onPresence(presenceEntries(state.presenceState))
            }
            "presence_diff" -> {
                val joins = parsePresenceMap(payload["joins"] as? JsonObject)
                val leaves = parsePresenceMap(payload["leaves"] as? JsonObject)
                val next = state.presenceState.toMutableMap()
                joins.forEach { (key, metas) -> next[key] = metas }
                leaves.forEach { (key, _) -> next.remove(key) }
                state.presenceState = next
                state.onPresence(presenceEntries(next))
            }
            "broadcast" -> {
                val name = payload["event"]?.jsonPrimitive?.contentOrNull ?: return
                val body = payload["payload"] as? JsonObject ?: JsonObject(emptyMap())
                state.onBroadcast(name, body)
            }
        }
    }

    private fun onReply(state: ChannelState, ref: String?, payload: JsonObject) {
        val isJoinReply = synchronized(lock) {
            ref != null && ref == state.joinRef &&
                state.status == RealtimeStatus.JOINING
        }
        if (!isJoinReply) return
        state.joinTimeoutJob?.cancel()
        when (payload["status"]?.jsonPrimitive?.contentOrNull) {
            "ok" -> {
                val changes = (payload["response"] as? JsonObject)
                    ?.get("postgres_changes") as? JsonArray
                synchronized(lock) {
                    state.bindingIds = state.bindings.mapIndexed { index, _ ->
                        (changes?.getOrNull(index) as? JsonObject)
                            ?.get("id")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                    }
                    retryAttempt = 0
                }
                setStatus(state, RealtimeStatus.JOINED)
                state.desiredTrack?.let { sendTrack(state, it) }
            }
            else -> {
                // Join rejected — the expected state until the
                // realtime.messages policies are live. Fall back
                // (callers REST-refresh on UNAVAILABLE) and retry
                // with backoff; never retry as a public channel.
                synchronized(lock) { state.joinRef = null }
                setStatus(state, RealtimeStatus.UNAVAILABLE)
                scheduleRetry()
            }
        }
    }

    private fun onPostgresChanges(state: ChannelState, payload: JsonObject) {
        val data = payload["data"] as? JsonObject ?: return
        val eventType = data["type"]?.jsonPrimitive?.contentOrNull ?: return
        val table = data["table"]?.jsonPrimitive?.contentOrNull
        val ids = (payload["ids"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull?.toLongOrNull() }
            .orEmpty()
        val matched = state.bindings.filterIndexed { index, binding ->
            val id = state.bindingIds.getOrNull(index)
            if (ids.isNotEmpty() && id != null) {
                id in ids
            } else {
                binding.table == table &&
                    (binding.event == "*" || binding.event == eventType)
            }
        }
        matched.forEach { binding ->
            state.onPostgresChange(
                PostgresChangeEvent(
                    binding = binding,
                    eventType = eventType,
                    record = data["record"] as? JsonObject,
                    oldRecord = data["old_record"] as? JsonObject,
                ),
            )
        }
    }

    private fun parsePresenceMap(obj: JsonObject?): Map<String, List<JsonObject>> {
        if (obj == null) return emptyMap()
        return obj.mapValues { (_, value) ->
            (value as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        }.filterValues { it.isNotEmpty() }
    }

    private fun presenceEntries(
        state: Map<String, List<JsonObject>>,
    ): List<RealtimePresenceEntry> {
        // Last entry per user wins (web parsePresenceState parity);
        // entries without a user_id are dropped, never invented.
        val byUser = LinkedHashMap<String, RealtimePresenceEntry>()
        state.values.flatten().forEach { meta ->
            val userId = meta["user_id"]?.jsonPrimitive?.contentOrNull
                ?: return@forEach
            byUser[userId] = RealtimePresenceEntry(
                userId = userId,
                displayName = meta["display_name"]?.jsonPrimitive?.contentOrNull,
                typing = meta["typing"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }
        return byUser.values.toList()
    }

    // -- outbound helpers ----------------------------------------------

    private fun sendTrack(state: ChannelState, payload: JsonObject) {
        push(state, "presence", buildJsonObject {
            put("type", "presence")
            put("event", "track")
            put("payload", payload)
        })
    }

    private fun push(state: ChannelState, event: String, payload: JsonObject): Boolean {
        val sock = synchronized(lock) { socket } ?: return false
        return pushRaw(sock, state.channel.topic, event, payload, state.joinRef)
    }

    private fun pushRaw(
        sock: RealtimeSocket?,
        topic: String,
        event: String,
        payload: JsonObject,
        joinRef: String?,
    ): Boolean = sock?.send(
        phoenixMessage(topic, event, payload, nextRef(), joinRef),
    ) ?: false

    private fun phoenixMessage(
        topic: String,
        event: String,
        payload: JsonObject,
        ref: String,
        joinRef: String?,
    ): String = buildJsonObject {
        put("topic", topic)
        put("event", event)
        put("payload", payload)
        put("ref", ref)
        joinRef?.let { put("join_ref", it) }
    }.toString()

    private fun nextRef(): String = refs.incrementAndGet().toString()
}
