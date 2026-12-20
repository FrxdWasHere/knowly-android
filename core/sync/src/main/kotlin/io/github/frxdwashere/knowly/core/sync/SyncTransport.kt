package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.NetworkPolicy
import io.github.frxdwashere.knowly.core.identity.UrlConnectionHttpExecutor
import io.github.frxdwashere.knowly.core.identity.supabaseHeaders
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Adapter boundary for sync storage. The manifest flip is the atomic
 * commit point; chunks always land first. CAS replace returns null on
 * a lost race (zero rows updated) — never a silent overwrite.
 */
interface SyncTransport {
    suspend fun fetchSnapshot(accountId: AccountId, accessToken: String): RemoteSnapshot

    /** Indexes already staged for [generation] (resume support). */
    suspend fun stagedChunkIndexes(
        accountId: AccountId,
        generation: String,
        accessToken: String,
    ): Set<Int>

    /** Write-once chunk upsert, batched by the caller (4 rows). */
    suspend fun uploadChunks(
        accountId: AccountId,
        generation: String,
        chunks: List<Pair<Int, String>>,
        accessToken: String,
    )

    suspend fun downloadChunks(
        accountId: AccountId,
        generation: String,
        accessToken: String,
    ): List<ByteArray>

    /**
     * CAS manifest flip. [expected] null means create (plain insert).
     * Returns the new revision, or null when the CAS was lost.
     * Throws [SyncAmbiguousException] when the outcome is unknown.
     */
    suspend fun flipManifest(
        accountId: AccountId,
        payloadJson: String,
        formatVersion: Int,
        expected: Revision?,
        newRevision: Revision,
        accessToken: String,
    ): Revision?

    /**
     * Force overwrite with NO CAS. Only behind explicit user intent
     * bound to [expected] (the revision the user saw when confirming).
     */
    suspend fun forceOverwrite(
        accountId: AccountId,
        payloadJson: String,
        formatVersion: Int,
        expected: Revision?,
        newRevision: Revision,
        accessToken: String,
    ): Revision

    /** Discard a known-uncommitted staged generation. */
    suspend fun discardGeneration(
        accountId: AccountId,
        generation: String,
        accessToken: String,
    )

    /** Routine reclaim of old generations (grace window, server time). */
    suspend fun prune(accountId: AccountId, accessToken: String)

    /**
     * Erase all cloud sync state. Returns true only when absence is
     * proven; false means unproven and must not be reported as erased.
     */
    suspend fun eraseAll(
        accountId: AccountId,
        expected: Revision?,
        accessToken: String,
    ): Boolean
}

/** Flip outcome unknown; staged generation may be live. Do not discard. */
class SyncAmbiguousException(message: String) : Exception(message)

class SyncTransportException(message: String) : Exception(message)

/**
 * In-memory sync server for tests/demo. Models CAS, staged
 * generations, write-once chunks, prune, and fault injection at the
 * exact points the engine must survive (chunk upload, manifest flip).
 */
class FakeSyncTransport(
    private val clock: () -> Long = { System.currentTimeMillis() },
) : SyncTransport {

    var requestCount: Int = 0
        private set

    enum class Fault { NONE, FAIL_NEXT_CHUNK_UPLOAD, AMBIGUOUS_NEXT_FLIP, FAIL_NEXT_FLIP }

    var fault: Fault = Fault.NONE

    /** When true, erase cannot prove absence (returns false). */
    var eraseUnprovable: Boolean = false

    private data class Row(var payloadJson: String, var revision: Revision)

    private val rows = mutableMapOf<AccountId, Row>()
    private val chunks = mutableMapOf<Pair<AccountId, String>, MutableMap<Int, String>>()

    private fun gate() {
        requestCount++
    }

    override suspend fun fetchSnapshot(
        accountId: AccountId,
        accessToken: String,
    ): RemoteSnapshot {
        gate()
        val row = rows[accountId] ?: return RemoteSnapshot.Empty
        return SyncCodec.parsePayload(row.payloadJson, row.revision)
    }

    override suspend fun stagedChunkIndexes(
        accountId: AccountId,
        generation: String,
        accessToken: String,
    ): Set<Int> {
        gate()
        return chunks[accountId to generation]?.keys?.toSet().orEmpty()
    }

    override suspend fun uploadChunks(
        accountId: AccountId,
        generation: String,
        chunks: List<Pair<Int, String>>,
        accessToken: String,
    ) {
        gate()
        if (fault == Fault.FAIL_NEXT_CHUNK_UPLOAD) {
            fault = Fault.NONE
            throw SyncTransportException("injected chunk upload failure")
        }
        val staged = this.chunks.getOrPut(accountId to generation) { mutableMapOf() }
        for ((index, data) in chunks) {
            // Write-once: ignoreDuplicates semantics.
            staged.putIfAbsent(index, data)
        }
    }

    override suspend fun downloadChunks(
        accountId: AccountId,
        generation: String,
        accessToken: String,
    ): List<ByteArray> {
        gate()
        val staged = chunks[accountId to generation].orEmpty()
        return staged.entries.sortedBy { it.key }
            .map { SyncCodec.fromBase64(it.value) }
    }

    override suspend fun flipManifest(
        accountId: AccountId,
        payloadJson: String,
        formatVersion: Int,
        expected: Revision?,
        newRevision: Revision,
        accessToken: String,
    ): Revision? {
        gate()
        when (fault) {
            Fault.AMBIGUOUS_NEXT_FLIP -> {
                fault = Fault.NONE
                // The flip lands, but the client cannot know that.
                applyFlip(accountId, payloadJson, expected, newRevision)
                throw SyncAmbiguousException("injected ambiguous flip")
            }
            Fault.FAIL_NEXT_FLIP -> {
                fault = Fault.NONE
                throw SyncTransportException("injected flip failure")
            }
            else -> Unit
        }
        return applyFlip(accountId, payloadJson, expected, newRevision)
    }

    private fun applyFlip(
        accountId: AccountId,
        payloadJson: String,
        expected: Revision?,
        newRevision: Revision,
    ): Revision? {
        val current = rows[accountId]
        return when {
            expected == null && current == null -> {
                rows[accountId] = Row(payloadJson, newRevision)
                newRevision
            }
            expected != null && current?.revision == expected -> {
                rows[accountId] = Row(payloadJson, newRevision)
                newRevision
            }
            else -> null // lost CAS
        }
    }

    override suspend fun forceOverwrite(
        accountId: AccountId,
        payloadJson: String,
        formatVersion: Int,
        expected: Revision?,
        newRevision: Revision,
        accessToken: String,
    ): Revision {
        gate()
        val current = rows[accountId]
        if (expected != null && current?.revision != expected) {
            throw SyncTransportException("force overwrite revision binding mismatch")
        }
        rows[accountId] = Row(payloadJson, newRevision)
        return newRevision
    }

    override suspend fun discardGeneration(
        accountId: AccountId,
        generation: String,
        accessToken: String,
    ) {
        gate()
        // Server delete-guard analogue: never delete the live generation.
        val live = (fetchSnapshotQuiet(accountId) as? RemoteSnapshot.Chunked)
            ?.manifest?.generation
        if (live != generation) {
            chunks.remove(accountId to generation)
        }
    }

    private fun fetchSnapshotQuiet(accountId: AccountId): RemoteSnapshot {
        val row = rows[accountId] ?: return RemoteSnapshot.Empty
        return SyncCodec.parsePayload(row.payloadJson, row.revision)
    }

    override suspend fun prune(accountId: AccountId, accessToken: String) {
        gate()
        val live = (fetchSnapshotQuiet(accountId) as? RemoteSnapshot.Chunked)
            ?.manifest?.generation
        chunks.keys.removeAll { (owner, generation) ->
            owner == accountId && generation != live
        }
    }

    override suspend fun eraseAll(
        accountId: AccountId,
        expected: Revision?,
        accessToken: String,
    ): Boolean {
        gate()
        if (eraseUnprovable) return false
        val current = rows[accountId]
        if (expected != null && current != null && current.revision != expected) {
            return false
        }
        rows.remove(accountId)
        chunks.keys.removeAll { it.first == accountId }
        return rows[accountId] == null
    }

    /** Test hook: current staged generations for an account. */
    fun generationsFor(accountId: AccountId): Set<String> =
        chunks.keys.filter { it.first == accountId }.map { it.second }.toSet()
}

/**
 * Real Supabase PostgREST sync transport. Unconstructable until the
 * SYNC gate opens with recorded harness evidence (SYNC-12…19, ANON-01,
 * AND-01/08). Table/RPC names follow the web contract (P0-06 §3);
 * live RLS/grants are unproven until the harness passes — that is
 * what the gate encodes. No service-role key is ever used: requests
 * carry the publishable key + the user's own access token, and every
 * query is additionally scoped to the session account.
 */
class SupabaseSyncTransport(
    private val config: CloudConfig,
    gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
) : SyncTransport {

    init {
        NetworkPolicy.requireConstructable(CloudFeature.SYNC, gates, config)
    }

    private val base = config.projectUrl.trimEnd('/')

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    override suspend fun fetchSnapshot(
        accountId: AccountId,
        accessToken: String,
    ): RemoteSnapshot {
        val response = http.execute(
            HttpRequest(
                method = "GET",
                url = "$base/rest/v1/user_app_state" +
                    "?select=payload,updated_at,format_version" +
                    "&user_id=eq.${enc(accountId.value)}",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!response.isSuccess) {
            throw SyncTransportException("fetch snapshot failed: HTTP ${response.status}")
        }
        val rows = Json.parseToJsonElement(response.body) as? JsonArray
            ?: throw SyncTransportException("fetch snapshot: unexpected body")
        if (rows.isEmpty()) return RemoteSnapshot.Empty
        val row = rows[0].jsonObject
        val payload = row["payload"]?.toString()
            ?: throw SyncTransportException("fetch snapshot: payload missing")
        val updatedAt = row["updated_at"]?.jsonPrimitive?.content
            ?: throw SyncTransportException("fetch snapshot: updated_at missing")
        return SyncCodec.parsePayload(payload, Revision(parseTimestamp(updatedAt)))
    }

    override suspend fun stagedChunkIndexes(
        accountId: AccountId,
        generation: String,
        accessToken: String,
    ): Set<Int> {
        val response = http.execute(
            HttpRequest(
                method = "GET",
                url = "$base/rest/v1/user_app_state_chunks?select=chunk_index" +
                    "&user_id=eq.${enc(accountId.value)}" +
                    "&generation=eq.${enc(generation)}",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!response.isSuccess) {
            throw SyncTransportException("staged chunks failed: HTTP ${response.status}")
        }
        val rows = Json.parseToJsonElement(response.body) as? JsonArray ?: return emptySet()
        return rows.mapNotNull {
            it.jsonObject["chunk_index"]?.jsonPrimitive?.content?.toIntOrNull()
        }.toSet()
    }

    override suspend fun uploadChunks(
        accountId: AccountId,
        generation: String,
        chunks: List<Pair<Int, String>>,
        accessToken: String,
    ) {
        val body = buildJsonArray {
            for ((index, data) in chunks) {
                add(
                    buildJsonObject {
                        put("user_id", accountId.value)
                        put("generation", generation)
                        put("chunk_index", index)
                        put("data", data)
                    },
                )
            }
        }
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base/rest/v1/user_app_state_chunks" +
                    "?on_conflict=user_id,generation,chunk_index",
                headers = supabaseHeaders(
                    config, accessToken,
                    mapOf("Prefer" to "resolution=ignore-duplicates,return=minimal"),
                ),
                body = body.toString(),
            ),
        )
        if (!response.isSuccess) {
            throw SyncTransportException("chunk upload failed: HTTP ${response.status}")
        }
    }

    override suspend fun downloadChunks(
        accountId: AccountId,
        generation: String,
        accessToken: String,
    ): List<ByteArray> {
        val result = mutableListOf<ByteArray>()
        var offset = 0
        while (true) {
            val response = http.execute(
                HttpRequest(
                    method = "GET",
                    url = "$base/rest/v1/user_app_state_chunks" +
                        "?select=chunk_index,data" +
                        "&user_id=eq.${enc(accountId.value)}" +
                        "&generation=eq.${enc(generation)}" +
                        "&order=chunk_index.asc" +
                        "&limit=${SyncLimits.DOWNLOAD_PAGE}&offset=$offset",
                    headers = supabaseHeaders(config, accessToken),
                ),
            )
            if (!response.isSuccess) {
                throw SyncTransportException("chunk download failed: HTTP ${response.status}")
            }
            val rows = Json.parseToJsonElement(response.body) as? JsonArray
                ?: throw SyncTransportException("chunk download: unexpected body")
            for (row in rows) {
                val data = row.jsonObject["data"]?.jsonPrimitive?.content
                    ?: throw SyncTransportException("chunk download: data missing")
                result += SyncCodec.fromBase64(data)
            }
            if (rows.size < SyncLimits.DOWNLOAD_PAGE) break
            offset += rows.size
        }
        return result
    }

    override suspend fun flipManifest(
        accountId: AccountId,
        payloadJson: String,
        formatVersion: Int,
        expected: Revision?,
        newRevision: Revision,
        accessToken: String,
    ): Revision? {
        val body = buildJsonObject {
            put("user_id", accountId.value)
            put("payload", Json.parseToJsonElement(payloadJson))
            put("format_version", formatVersion)
            put("updated_at", formatTimestamp(newRevision.updatedAtEpochMs))
        }
        val response = try {
            if (expected == null) {
                http.execute(
                    HttpRequest(
                        method = "POST",
                        url = "$base/rest/v1/user_app_state",
                        headers = supabaseHeaders(
                            config, accessToken,
                            mapOf("Prefer" to "return=representation"),
                        ),
                        body = body.toString(),
                    ),
                )
            } else {
                http.execute(
                    HttpRequest(
                        method = "PATCH",
                        url = "$base/rest/v1/user_app_state" +
                            "?user_id=eq.${enc(accountId.value)}" +
                            "&updated_at=eq.${enc(formatTimestamp(expected.updatedAtEpochMs))}",
                        headers = supabaseHeaders(
                            config, accessToken,
                            mapOf("Prefer" to "return=representation"),
                        ),
                        body = body.toString(),
                    ),
                )
            }
        } catch (e: Exception) {
            // Network died mid-flip: the flip may have landed.
            throw SyncAmbiguousException("manifest flip outcome unknown: ${e.javaClass.simpleName}")
        }
        if (response.status == 409) return null // create race = lost CAS
        if (!response.isSuccess) {
            throw SyncTransportException("manifest flip failed: HTTP ${response.status}")
        }
        val rows = Json.parseToJsonElement(response.body) as? JsonArray
        if (rows == null || rows.isEmpty()) return null // zero rows = lost CAS
        return newRevision
    }

    override suspend fun forceOverwrite(
        accountId: AccountId,
        payloadJson: String,
        formatVersion: Int,
        expected: Revision?,
        newRevision: Revision,
        accessToken: String,
    ): Revision {
        // Revision binding is checked by re-reading first; the upsert
        // itself has no CAS, so it stays behind explicit user intent.
        val current = fetchSnapshot(accountId, accessToken)
        val currentRevision = when (current) {
            is RemoteSnapshot.Plain -> current.revision
            is RemoteSnapshot.Chunked -> current.revision
            is RemoteSnapshot.Inline -> current.revision
            is RemoteSnapshot.Unknown -> current.revision
            RemoteSnapshot.Empty -> null
        }
        if (expected != null && currentRevision != expected) {
            throw SyncTransportException("force overwrite revision binding mismatch")
        }
        val body = buildJsonObject {
            put("user_id", accountId.value)
            put("payload", Json.parseToJsonElement(payloadJson))
            put("format_version", formatVersion)
            put("updated_at", formatTimestamp(newRevision.updatedAtEpochMs))
        }
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base/rest/v1/user_app_state?on_conflict=user_id",
                headers = supabaseHeaders(
                    config, accessToken,
                    mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
                ),
                body = body.toString(),
            ),
        )
        if (!response.isSuccess) {
            throw SyncTransportException("force overwrite failed: HTTP ${response.status}")
        }
        return newRevision
    }

    override suspend fun discardGeneration(
        accountId: AccountId,
        generation: String,
        accessToken: String,
    ) {
        // No client-side fallback delete beyond the guarded RPC path:
        // routine prune reclaims with grace; the server delete-guard
        // protects the live generation (P0-06 §3).
        prune(accountId, accessToken)
    }

    override suspend fun prune(accountId: AccountId, accessToken: String) {
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base/rest/v1/rpc/prune_user_app_state_chunks",
                headers = supabaseHeaders(config, accessToken),
                body = buildJsonObject {
                    put("p_grace_seconds", SyncLimits.PRUNE_GRACE_SECONDS)
                    put("p_expected_user", accountId.value)
                }.toString(),
            ),
        )
        // Routine reclaim failure is deferred silently (web contract).
        if (!response.isSuccess && response.status != 404) {
            throw SyncTransportException("prune failed: HTTP ${response.status}")
        }
    }

    override suspend fun eraseAll(
        accountId: AccountId,
        expected: Revision?,
        accessToken: String,
    ): Boolean {
        // Forced erase: prune with zero grace bound to the exact
        // revision the user confirmed, then prove absence by re-read.
        // A schema-cache miss (PGRST205) does NOT confirm erase.
        val pruneResponse = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base/rest/v1/rpc/prune_user_app_state_chunks",
                headers = supabaseHeaders(config, accessToken),
                body = buildJsonObject {
                    put("p_grace_seconds", 0)
                    put("p_expected_user", accountId.value)
                    if (expected != null) {
                        put("p_expected_updated_at", formatTimestamp(expected.updatedAtEpochMs))
                    }
                }.toString(),
            ),
        )
        if (!pruneResponse.isSuccess) return false
        val deleteResponse = http.execute(
            HttpRequest(
                method = "DELETE",
                url = "$base/rest/v1/user_app_state?user_id=eq.${enc(accountId.value)}",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!deleteResponse.isSuccess) return false
        return fetchSnapshot(accountId, accessToken) is RemoteSnapshot.Empty
    }

    private fun formatTimestamp(epochMs: Long): String =
        java.time.Instant.ofEpochMilli(epochMs).toString()

    private fun parseTimestamp(value: String): Long =
        runCatching { java.time.Instant.parse(value).toEpochMilli() }
            .getOrElse {
                // PostgREST may emit +00:00 offsets.
                java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli()
            }

    companion object {
        fun createOrNull(
            config: CloudConfig?,
            gates: FeatureGates,
            http: HttpExecutor = UrlConnectionHttpExecutor(),
        ): SupabaseSyncTransport? {
            if (config == null) return null
            return runCatching { SupabaseSyncTransport(config, gates, http) }.getOrNull()
        }
    }
}
