package io.github.frxdwashere.knowly.core.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Snapshot codec: JSON → UTF-8 → gzip → 512 KiB chunks → base64.
 * SHA-256 is over the raw JSON bytes. The reader validates manifest
 * integer fields, chunk-count/compressed-size consistency, exact
 * compressed length, exact raw length, and hash before anything is
 * parsed or applied — corruption refuses with local data untouched.
 */
object SyncCodec {

    data class Encoded(
        val manifest: SyncManifest,
        /** Raw compressed chunks (base64 applied at transport edge). */
        val chunks: List<ByteArray>,
    )

    fun encode(
        rawJson: ByteArray,
        generation: String,
        storage: SyncManifest.Storage = SyncManifest.Storage.CHUNKS,
    ): Encoded {
        require(rawJson.size.toLong() <= SyncLimits.MAX_RAW_BYTES) {
            "snapshot exceeds ${SyncLimits.MAX_RAW_BYTES} byte ceiling"
        }
        val compressed = gzip(rawJson)
        val chunks = if (compressed.isEmpty()) {
            listOf(ByteArray(0))
        } else {
            (0 until compressed.size step SyncLimits.CHUNK_BYTES).map { start ->
                compressed.copyOfRange(
                    start,
                    minOf(start + SyncLimits.CHUNK_BYTES, compressed.size),
                )
            }
        }
        val manifest = SyncManifest(
            generation = generation,
            chunkCount = chunks.size,
            compressedBytes = compressed.size.toLong(),
            rawBytes = rawJson.size.toLong(),
            sha256 = sha256Hex(rawJson),
            storage = storage,
        )
        return Encoded(manifest, chunks)
    }

    /** Validates everything, then returns the raw JSON bytes. */
    fun decode(manifest: SyncManifest, chunks: List<ByteArray>): ByteArray {
        if (manifest.rawBytes > SyncLimits.MAX_RAW_BYTES) {
            throw SyncCorruptionException("manifest raw size exceeds ceiling")
        }
        if (chunks.size != manifest.chunkCount) {
            throw SyncCorruptionException(
                "chunk count mismatch: manifest ${manifest.chunkCount}, got ${chunks.size}",
            )
        }
        chunks.forEachIndexed { index, chunk ->
            val isLast = index == chunks.size - 1
            if (!isLast && chunk.size != SyncLimits.CHUNK_BYTES) {
                throw SyncCorruptionException("chunk $index is not full-size")
            }
            if (chunk.size > SyncLimits.CHUNK_BYTES) {
                throw SyncCorruptionException("chunk $index exceeds chunk size")
            }
        }
        val compressed = ByteArrayOutputStream().also { out ->
            chunks.forEach { out.write(it) }
        }.toByteArray()
        if (compressed.size.toLong() != manifest.compressedBytes) {
            throw SyncCorruptionException("compressed length mismatch")
        }
        val raw = gunzip(compressed, manifest.rawBytes)
        if (raw.size.toLong() != manifest.rawBytes) {
            throw SyncCorruptionException("raw length mismatch")
        }
        if (sha256Hex(raw) != manifest.sha256) {
            throw SyncCorruptionException("sha256 mismatch")
        }
        return raw
    }

    fun base64(chunk: ByteArray): String = Base64.getEncoder().encodeToString(chunk)

    fun fromBase64(data: String): ByteArray = try {
        Base64.getDecoder().decode(data)
    } catch (e: IllegalArgumentException) {
        throw SyncCorruptionException("chunk is not valid base64")
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun gzip(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(raw) }
        return out.toByteArray()
    }

    private fun gunzip(compressed: ByteArray, expectedRawBytes: Long): ByteArray {
        // Streaming with a hard cap: a zip bomb stops at ceiling+1.
        val cap = minOf(expectedRawBytes, SyncLimits.MAX_RAW_BYTES) + 1
        val out = ByteArrayOutputStream()
        try {
            GZIPInputStream(ByteArrayInputStream(compressed)).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > cap) {
                        throw SyncCorruptionException("decompressed size exceeds manifest")
                    }
                }
            }
        } catch (e: SyncCorruptionException) {
            throw e
        } catch (e: Exception) {
            throw SyncCorruptionException("gzip stream is corrupt: ${e.javaClass.simpleName}")
        }
        return out.toByteArray()
    }

    // ---- Manifest payload (the `user_app_state.payload` value) ----

    /** Format 2/3 wrapper: `["__knowly_sync", manifest]`. */
    fun manifestPayload(manifest: SyncManifest, inlineChunks: List<String>? = null): String {
        val manifestJson = buildJsonObject {
            put("__knowly_sync", 2)
            put("storage", if (manifest.storage == SyncManifest.Storage.CHUNKS) "chunks" else "inline")
            put("generation", manifest.generation)
            put("chunkCount", manifest.chunkCount)
            put("compressedBytes", manifest.compressedBytes)
            put("rawBytes", manifest.rawBytes)
            put("sha256", manifest.sha256)
            if (inlineChunks != null) {
                put("data", buildJsonArray { inlineChunks.forEach { add(JsonPrimitive(it)) } })
            }
        }
        return buildJsonArray {
            add(JsonPrimitive("__knowly_sync"))
            add(manifestJson)
        }.toString()
    }

    /**
     * Parses a stored payload into a [RemoteSnapshot]. A bare-object
     * manifest (first unlimited-sync build) is read but never written.
     * Anything unrecognised becomes [RemoteSnapshot.Unknown] — refused,
     * never guessed at.
     */
    fun parsePayload(payloadJson: String, revision: Revision): RemoteSnapshot {
        val root = runCatching { Json.parseToJsonElement(payloadJson) }.getOrNull()
            ?: return RemoteSnapshot.Unknown("payload is not JSON", revision)
        val manifestObject: JsonObject? = when {
            root is JsonArray && root.size == 2 &&
                (root[0] as? JsonPrimitive)?.content == "__knowly_sync" ->
                root[1] as? JsonObject
            root is JsonObject && root.containsKey("__knowly_sync") -> root
            root is JsonObject -> null // format 1 plain snapshot
            else -> return RemoteSnapshot.Unknown("payload shape not recognised", revision)
        }
        if (manifestObject == null) {
            return RemoteSnapshot.Plain(payloadJson, revision)
        }
        val version = manifestObject["__knowly_sync"]?.jsonPrimitive?.content?.toIntOrNull()
        if (version != 2) {
            return RemoteSnapshot.Unknown("sync envelope version $version", revision)
        }
        val manifest = runCatching { manifestFromJson(manifestObject) }.getOrNull()
            ?: return RemoteSnapshot.Unknown("manifest fields invalid", revision)
        return when (manifest.storage) {
            SyncManifest.Storage.CHUNKS -> RemoteSnapshot.Chunked(manifest, revision)
            SyncManifest.Storage.INLINE -> {
                val data = manifestObject["data"] as? JsonArray
                    ?: return RemoteSnapshot.Unknown("inline manifest missing data", revision)
                val chunks = data.map {
                    (it as? JsonPrimitive)?.content
                        ?: return RemoteSnapshot.Unknown("inline chunk not a string", revision)
                }
                RemoteSnapshot.Inline(manifest, chunks, revision)
            }
        }
    }

    private fun manifestFromJson(obj: JsonObject): SyncManifest {
        fun longField(name: String): Long =
            obj[name]?.jsonPrimitive?.content?.toLongOrNull()
                ?: throw IllegalArgumentException("manifest $name missing")
        val storage = when (obj["storage"]?.jsonPrimitive?.content) {
            "chunks" -> SyncManifest.Storage.CHUNKS
            "inline" -> SyncManifest.Storage.INLINE
            else -> throw IllegalArgumentException("manifest storage unknown")
        }
        return SyncManifest(
            generation = obj["generation"]?.jsonPrimitive?.content
                ?: throw IllegalArgumentException("manifest generation missing"),
            chunkCount = longField("chunkCount").toInt(),
            compressedBytes = longField("compressedBytes"),
            rawBytes = longField("rawBytes"),
            sha256 = obj["sha256"]?.jsonPrimitive?.content
                ?: throw IllegalArgumentException("manifest sha256 missing"),
            storage = storage,
        )
    }
}

/**
 * Client-side guards web keeps in callers, re-implemented here because
 * they are not server-enforced (P0-06 §3). A guard refusal is a stop,
 * not a warning: the user resolves it explicitly.
 */
object SyncGuards {

    /**
     * Strips device-local settings exactly as web does
     * (`withoutDeviceLocalSettings` + restore-point stripping):
     * only `settings.potatoMode` at the snapshot top level and
     * inside each restore point's `data.settings`. The previous
     * recursive key strip also deleted user content that happened
     * to contain e.g. a `deviceId`/`potatoMode` key deep in a deck
     * or question, and made the pushed bytes differ from the local
     * snapshot the baseline hash was computed over.
     */
    fun stripDeviceLocal(json: String): String {
        val root = runCatching { Json.parseToJsonElement(json) }.getOrNull()
            as? JsonObject ?: return json
        val fields = LinkedHashMap<String, JsonElement>(root)
        fields["settings"]?.let {
            fields["settings"] = CloudSnapshotCodec.stripPotatoSettings(it)
        }
        (fields["restorePoints"] as? JsonArray)?.let {
            fields["restorePoints"] = CloudSnapshotCodec.stripRestorePointPotato(it)
        }
        return JsonObject(fields).toString()
    }

    /**
     * Push guards. [remoteRawBytes] is the last known remote size
     * (null when unknown/first sync). Shrink threshold: local below
     * 25% of remote with a non-trivial remote is treated as probable
     * data loss until the user explicitly allows it.
     */
    fun checkPush(
        localJson: String,
        localAccountId: String?,
        sessionAccountId: String,
        remoteRawBytes: Long?,
        allowEmpty: Boolean = false,
        allowShrink: Boolean = false,
    ): List<GuardViolation> {
        val violations = mutableListOf<GuardViolation>()
        val localBytes = localJson.toByteArray(Charsets.UTF_8).size.toLong()
        if (localBytes > SyncLimits.MAX_RAW_BYTES) {
            violations += GuardViolation.TOO_LARGE
        }
        val trimmed = localJson.trim()
        val looksEmpty = trimmed.isEmpty() || trimmed == "{}" || trimmed == "[]" ||
            trimmed == "null"
        if (looksEmpty && !allowEmpty) {
            violations += GuardViolation.EMPTY_LOCAL
        }
        if (localAccountId != null && localAccountId != sessionAccountId) {
            violations += GuardViolation.ACCOUNT_MISMATCH
        }
        if (!allowShrink && remoteRawBytes != null && remoteRawBytes > 64 * 1024 &&
            localBytes < remoteRawBytes / 4
        ) {
            violations += GuardViolation.SUSPICIOUS_SHRINK
        }
        // Shape guards: a backup envelope pushed as the snapshot
        // reads as an empty library on web and corrupts the cloud
        // copy; a future state version must never be downgraded by
        // overwriting it. Both are hard refusals, not warnings.
        val root = runCatching { Json.parseToJsonElement(localJson) }.getOrNull()
            as? JsonObject
        if (root != null) {
            if (root.stringOrNull("kind") == "knowly-backup") {
                violations += GuardViolation.BACKUP_ENVELOPE
            }
            val version = (root["version"] as? JsonPrimitive)
                ?.content?.toDoubleOrNull()
            if (version != null && version > CloudSnapshotCodec.STATE_VERSION) {
                violations += GuardViolation.FUTURE_VERSION
            }
        }
        return violations
    }
}
