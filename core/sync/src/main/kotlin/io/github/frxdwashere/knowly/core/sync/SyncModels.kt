package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.AccountId

/**
 * Chunked whole-snapshot sync contract, byte-compatible with web
 * (P0-06 §3 / audit §2.1):
 * - format 1: payload is the snapshot JSON object (≤10 MiB);
 * - format 2: payload is `["__knowly_sync", manifest]` with
 *   storage="chunks", data in `user_app_state_chunks` rows;
 * - format 3: same wrapper, storage="inline", base64 data in manifest.
 * Array-wrapping is deliberate: legacy clients reject arrays instead
 * of mistaking a manifest for an empty library and uploading over it.
 * Unknown envelopes are refused with local data untouched.
 *
 * Sync is NOT end-to-end encrypted; UI copy must say so.
 */

object SyncLimits {
    /** 512 KiB raw-compressed chunks, base64 per chunk. */
    const val CHUNK_BYTES: Int = 512 * 1024

    /** Raw JSON ceiling, enforced by writer and reader (zip-bomb guard). */
    const val MAX_RAW_BYTES: Long = 256L * 1024 * 1024

    /** Inline/plain payload ceiling. */
    const val MAX_INLINE_BYTES: Long = 10L * 1024 * 1024

    /** Chunk upload batch (rows per request, ~2.7 MB base64). */
    const val UPLOAD_BATCH: Int = 4

    /**
     * Chunk download page size, ordered by chunk_index. Sized so a
     * full page fits the HTTP response cap: 16 rows × (512 KiB
     * base64 ≈ 699k chars + row overhead) ≈ 11.2 MB, under
     * IdentityLimits.MAX_HTTP_RESPONSE_BYTES (16 MiB). The old
     * 200-row page could return ~136 MB in one body.
     */
    const val DOWNLOAD_PAGE: Int = 16

    /** Routine prune grace window (server time). */
    const val PRUNE_GRACE_SECONDS: Int = 900
}

data class SyncManifest(
    val generation: String,
    val chunkCount: Int,
    val compressedBytes: Long,
    val rawBytes: Long,
    /** Hex SHA-256 over the raw JSON bytes. */
    val sha256: String,
    val storage: Storage,
) {
    enum class Storage { CHUNKS, INLINE }

    init {
        require(generation.isNotBlank()) { "generation required" }
        require(chunkCount >= 0) { "chunkCount must be >= 0" }
        require(compressedBytes >= 0 && rawBytes >= 0) { "sizes must be >= 0" }
        require(sha256.matches(Regex("[0-9a-f]{64}"))) { "sha256 must be lowercase hex" }
    }
}

/** CAS token: the `updated_at` the client last observed. */
data class Revision(val updatedAtEpochMs: Long)

sealed interface RemoteSnapshot {
    /** No row yet for this account. */
    data object Empty : RemoteSnapshot

    /** Format 1 plain snapshot JSON. */
    data class Plain(val json: String, val revision: Revision) : RemoteSnapshot

    /** Format 2 chunk manifest; chunk rows fetched separately. */
    data class Chunked(val manifest: SyncManifest, val revision: Revision) : RemoteSnapshot

    /** Format 3 inline envelope; base64 chunks ride in the manifest. */
    data class Inline(
        val manifest: SyncManifest,
        val base64Chunks: List<String>,
        val revision: Revision,
    ) : RemoteSnapshot

    /** Marker present but version/storage not understood. Refuse. */
    data class Unknown(val detail: String, val revision: Revision?) : RemoteSnapshot
}

enum class GuardViolation {
    /** Local snapshot is empty; uploading would erase the cloud copy. */
    EMPTY_LOCAL,

    /** Local snapshot shrank drastically vs remote; likely data loss. */
    SUSPICIOUS_SHRINK,

    /** Snapshot belongs to a different account than the session. */
    ACCOUNT_MISMATCH,

    /** Snapshot exceeds the 256 MiB raw ceiling. */
    TOO_LARGE,

    /** Local payload is a backup envelope, not a cloud snapshot. */
    BACKUP_ENVELOPE,

    /** Local snapshot state version is newer than this build. */
    FUTURE_VERSION,
}

class SyncGuardException(val violations: List<GuardViolation>) :
    Exception("Sync guards refused: $violations")

class SyncCorruptionException(message: String) : Exception(message)

sealed interface SyncResult {
    data class Pushed(val revision: Revision, val manifest: SyncManifest) : SyncResult
    data class Pulled(val revision: Revision, val rawBytes: Long) : SyncResult
    data object AlreadyCurrent : SyncResult

    /**
     * CAS lost: someone else flipped first. Nothing was overwritten;
     * the staged generation was discarded. UI must offer explicit
     * resolution — never auto-retry with force.
     */
    data class Conflict(val remoteRevision: Revision?) : SyncResult

    /**
     * The manifest flip outcome is unknown (network died mid-flip).
     * The staged generation is deliberately NOT discarded — it may be
     * live. Next sync reconciles by re-reading the manifest.
     */
    data class Ambiguous(val generation: String) : SyncResult

    /** Unknown/corrupt remote envelope; local data untouched. */
    data class Refused(val reason: String) : SyncResult
}

enum class ConflictChoice {
    /** Force local over remote (explicit intent + revision binding). */
    KEEP_LOCAL_FORCE,

    /** Take remote; a recovery snapshot of local is kept first. */
    TAKE_REMOTE,

    /** Export local aside, then take remote. Nothing is lost. */
    KEEP_BOTH,
}

/**
 * Recovery snapshot taken before any destructive apply, so a bad pull
 * or conflict resolution is always undoable locally.
 */
interface RecoveryStore {
    fun save(accountId: AccountId, json: String, savedAtEpochMs: Long)
    fun latest(accountId: AccountId): String?
    fun clear(accountId: AccountId)
}

class InMemoryRecoveryStore : RecoveryStore {
    private val snapshots = mutableMapOf<AccountId, String>()

    override fun save(accountId: AccountId, json: String, savedAtEpochMs: Long) {
        snapshots[accountId] = json
    }

    override fun latest(accountId: AccountId): String? = snapshots[accountId]

    override fun clear(accountId: AccountId) {
        snapshots.remove(accountId)
    }
}
