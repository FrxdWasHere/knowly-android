package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.AccountId
import java.io.File
import java.io.FileOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Persistent sync stores. The in-memory recovery store the gateway
 * used to vend meant a process death between "recovery saved" and
 * "apply finished" lost the only copy of the displaced library —
 * pull-apply must not ship on that. These file stores live in the
 * app's no-backup files dir (wired by AccountAuthGateway), are
 * keyed per account (filename is the SHA-256 of the account id, so
 * no account id appears in a directory listing), and write
 * atomically (temp file + fsync + rename): a crash mid-write leaves
 * either the old complete file or the new one, never a torn one.
 *
 * Writes throw on failure. That is deliberate: the coordinator
 * saves the recovery snapshot before any push/pull and must abort
 * the transfer when the save cannot be proven, not proceed on a
 * hope. Reads of a corrupt/mismatched file return null (treated as
 * "no baseline / no recovery"), which degrades to a conflict
 * prompt, never to a silent overwrite.
 *
 * The [RecoveryStore] interface is synchronous; callers run sync
 * work off the main thread (the shell uses an IO dispatcher).
 */

internal fun writeFileAtomically(file: File, text: String) {
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    FileOutputStream(tmp).use { out ->
        out.write(text.toByteArray(Charsets.UTF_8))
        out.flush()
        out.channel.force(true)
    }
    if (!tmp.renameTo(file)) {
        // Same-directory rename can still fail on some filesystems
        // when the target exists; fall back to replace-by-copy and
        // verify by length, then remove the temp.
        tmp.copyTo(file, overwrite = true)
        check(file.length() == tmp.length()) { "atomic write verification failed" }
        tmp.delete()
    }
}

private fun accountFile(dir: File, prefix: String, accountId: AccountId): File =
    File(
        dir,
        prefix + "-" +
            SyncCodec.sha256Hex(accountId.value.toByteArray(Charsets.UTF_8)) +
            ".json",
    )

class FileRecoveryStore(private val dir: File) : RecoveryStore {

    override fun save(accountId: AccountId, json: String, savedAtEpochMs: Long) {
        val envelope = buildJsonObject {
            put("accountId", accountId.value)
            put("savedAtEpochMs", savedAtEpochMs)
            put("json", json)
        }
        writeFileAtomically(accountFile(dir, "recovery", accountId), envelope.toString())
    }

    override fun latest(accountId: AccountId): String? {
        val file = accountFile(dir, "recovery", accountId)
        if (!file.isFile) return null
        val envelope = runCatching {
            Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
        }.getOrNull() ?: return null
        if (envelope["accountId"]?.jsonPrimitive?.content != accountId.value) {
            return null
        }
        return (envelope["json"] as? JsonPrimitive)
            ?.takeIf { it.isString }?.content
    }

    override fun clear(accountId: AccountId) {
        accountFile(dir, "recovery", accountId).delete()
    }
}

/**
 * Last-synced baseline for one account: the remote revision and
 * canonical hash of the snapshot both sides agreed on at the last
 * successful push/pull. This is what turns "local and cloud differ"
 * into a decision (only-local-changed -> push, only-remote-changed
 * -> pull, both -> conflict) instead of a prompt on every sync.
 * No baseline (first sync on this device) with differing non-empty
 * copies is always a conflict — never a guess.
 */
data class SyncBaseline(
    val accountId: AccountId,
    val revision: Revision,
    val snapshotHash: String,
    val rawBytes: Long,
    val savedAtEpochMs: Long,
)

interface SyncStateStore {
    fun load(accountId: AccountId): SyncBaseline?
    fun save(baseline: SyncBaseline)
    fun clear(accountId: AccountId)
}

class InMemorySyncStateStore : SyncStateStore {
    private val baselines = mutableMapOf<AccountId, SyncBaseline>()
    override fun load(accountId: AccountId): SyncBaseline? = baselines[accountId]
    override fun save(baseline: SyncBaseline) {
        baselines[baseline.accountId] = baseline
    }
    override fun clear(accountId: AccountId) {
        baselines.remove(accountId)
    }
}

class FileSyncStateStore(private val dir: File) : SyncStateStore {

    override fun load(accountId: AccountId): SyncBaseline? {
        val file = accountFile(dir, "baseline", accountId)
        if (!file.isFile) return null
        val obj: JsonObject = runCatching {
            Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
        }.getOrNull() ?: return null
        if (obj["accountId"]?.jsonPrimitive?.content != accountId.value) return null
        val revisionMs = obj["revisionEpochMs"]?.jsonPrimitive?.longOrNull
            ?: return null
        val hash = (obj["snapshotHash"] as? JsonPrimitive)
            ?.takeIf { it.isString }?.content ?: return null
        if (!hash.matches(Regex("[0-9a-f]{64}"))) return null
        return SyncBaseline(
            accountId = accountId,
            revision = Revision(revisionMs),
            snapshotHash = hash,
            rawBytes = obj["rawBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
            savedAtEpochMs = obj["savedAtEpochMs"]?.jsonPrimitive?.longOrNull ?: 0L,
        )
    }

    override fun save(baseline: SyncBaseline) {
        val obj = buildJsonObject {
            put("accountId", baseline.accountId.value)
            put("revisionEpochMs", baseline.revision.updatedAtEpochMs)
            put("snapshotHash", baseline.snapshotHash)
            put("rawBytes", baseline.rawBytes)
            put("savedAtEpochMs", baseline.savedAtEpochMs)
        }
        writeFileAtomically(
            accountFile(dir, "baseline", baseline.accountId),
            obj.toString(),
        )
    }

    override fun clear(accountId: AccountId) {
        accountFile(dir, "baseline", accountId).delete()
    }
}
