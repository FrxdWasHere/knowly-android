package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.GateClosedException
import java.time.Instant

/**
 * Whole-library sync orchestration behind the explicit "Sync now"
 * user action. No background/automatic sync: every transfer starts
 * from the user tapping Sync now (or a conflict choice), a recovery
 * copy of the local backup is persisted before anything is pushed
 * or applied, and the snapshot that travels is the web cloud
 * snapshot ([CloudSnapshotCodec]), never the Android backup blob.
 *
 * Decision table (local hash / remote revision vs the persisted
 * [SyncBaseline] from the last successful sync):
 * - remote empty -> push (create). Nothing exists to erase.
 * - local == remote (canonical hash) -> already current.
 * - no baseline, local effectively empty, remote present -> pull
 *   (fresh device adopting its cloud library, as web does).
 * - no baseline, both non-empty and different -> conflict. First
 *   sync on a device never guesses which library wins.
 * - only local changed -> push, CAS-bound to the remote revision,
 *   unless the local library shrank suspiciously vs the cloud copy
 *   (items/questions under half, or bytes under a quarter — web
 *   shrink guard), which becomes a conflict for explicit choice.
 * - only remote changed -> pull, unless the remote is effectively
 *   empty while local is not (an erase from another device must be
 *   accepted explicitly, not applied by a routine sync).
 * - both changed -> conflict (Keep mine / Use cloud / Keep both).
 *
 * Conflict resolution re-exports local and re-fetches remote, and
 * refuses to act when the remote revision moved since the user saw
 * the conflict. Keep mine pushes CAS-bound to that revision (not a
 * blind force-overwrite); Keep both pushes the merged snapshot
 * first and only then applies it locally, so a lost CAS leaves
 * local untouched.
 *
 * The local library seam is two suspend lambdas owned by the app
 * shell over the data-layer repository: export the backup-v2
 * envelope text, and apply a backup-v2 envelope text as a
 * whole-library replace (preview + confirm). This class never
 * touches Room/blob storage directly.
 */
class SyncCoordinator(
    private val engine: SyncEngine,
    private val recoveryStore: RecoveryStore,
    private val stateStore: SyncStateStore,
    private val appVersion: String,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    sealed interface Outcome {
        data class Pushed(val revision: Revision) : Outcome
        data class Pulled(val revision: Revision) : Outcome
        data object AlreadyCurrent : Outcome
        data class Conflict(
            val remoteRevision: Revision,
            val mine: CloudSnapshotCodec.SnapshotCounts,
            val theirs: CloudSnapshotCodec.SnapshotCounts,
            val reason: Reason,
        ) : Outcome

        /** Nothing was changed on either side. */
        data class Refused(val reason: String) : Outcome

        /** Push outcome unknown; next sync reconciles. */
        data class Ambiguous(val generation: String) : Outcome

        enum class Reason {
            BOTH_CHANGED,
            NO_BASELINE,
            SUSPICIOUS_SHRINK,
            REMOTE_EMPTIED,
            CAS_LOST,
            REMOTE_MOVED,
        }
    }

    private class LocalSnapshot(
        val backupText: String,
        val cloudText: String,
        val cloud: kotlinx.serialization.json.JsonObject,
        val hash: String,
        val counts: CloudSnapshotCodec.SnapshotCounts,
    )

    suspend fun syncNow(
        exportLocalBackup: suspend () -> String?,
        applyBackup: suspend (String) -> Boolean,
    ): Outcome {
        val accountId = engine.currentAccountId()
            ?: return Outcome.Refused("not signed in")
        // Policy/fetch first: demo/local/signed-out and unreadable
        // remotes refuse before the local library is even exported.
        val remote = try {
            engine.fetchRemote()
        } catch (e: GateClosedException) {
            return Outcome.Refused("sync is not available for this profile")
        }
        if (remote is SyncEngine.RemoteFetch.Refused) {
            return Outcome.Refused(remote.reason)
        }
        val local = prepareLocal(accountId, exportLocalBackup)
            ?: return Outcome.Refused(
                "local library could not be exported for sync; nothing was changed",
            )
        return when (remote) {
            SyncEngine.RemoteFetch.Empty ->
                pushLocal(accountId, local, expected = null, remoteRawBytes = null)
            is SyncEngine.RemoteFetch.Refused -> Outcome.Refused(remote.reason)
            is SyncEngine.RemoteFetch.Present ->
                syncAgainstRemote(accountId, local, remote, applyBackup)
        }
    }

    suspend fun resolveConflict(
        choice: ConflictChoice,
        remoteRevision: Revision,
        exportLocalBackup: suspend () -> String?,
        applyBackup: suspend (String) -> Boolean,
    ): Outcome {
        val accountId = engine.currentAccountId()
            ?: return Outcome.Refused("not signed in")
        val remote = try {
            engine.fetchRemote()
        } catch (e: GateClosedException) {
            return Outcome.Refused("sync is not available for this profile")
        }
        if (remote is SyncEngine.RemoteFetch.Refused) {
            return Outcome.Refused(remote.reason)
        }
        val local = prepareLocal(accountId, exportLocalBackup)
            ?: return Outcome.Refused(
                "local library could not be exported for sync; nothing was changed",
            )
        return when (remote) {
            SyncEngine.RemoteFetch.Empty -> when (choice) {
                ConflictChoice.TAKE_REMOTE ->
                    Outcome.Refused("there is no cloud library to use")
                else -> pushLocal(
                    accountId, local, expected = null,
                    remoteRawBytes = null, allowShrink = true,
                )
            }
            is SyncEngine.RemoteFetch.Refused -> Outcome.Refused(remote.reason)
            is SyncEngine.RemoteFetch.Present -> {
                if (remote.revision != remoteRevision) {
                    // Remote moved since the user saw the conflict:
                    // show it again, change nothing.
                    return conflictOutcome(
                        local, remote, Outcome.Reason.REMOTE_MOVED,
                    )
                }
                when (choice) {
                    ConflictChoice.KEEP_LOCAL_FORCE -> pushLocal(
                        accountId, local, expected = remote.revision,
                        remoteRawBytes = remoteRawBytes(remote),
                        allowShrink = true,
                    )
                    ConflictChoice.TAKE_REMOTE ->
                        pullRemote(accountId, local, remote, applyBackup)
                    ConflictChoice.KEEP_BOTH ->
                        keepBoth(accountId, local, remote, applyBackup)
                }
            }
        }
    }

    // ------------------------------------------------------------ decision

    private suspend fun syncAgainstRemote(
        accountId: AccountId,
        local: LocalSnapshot,
        remote: SyncEngine.RemoteFetch.Present,
        applyBackup: suspend (String) -> Boolean,
    ): Outcome {
        val remoteCloud = CloudSnapshotCodec.parseAndValidateCloud(remote.json)
        val remoteHash = CloudSnapshotCodec.canonicalHash(remote.json)
        if (remoteHash == local.hash) {
            saveBaseline(accountId, remote.revision, local.hash, local.cloudText)
            return Outcome.AlreadyCurrent
        }
        val baseline = stateStore.load(accountId)
        val localEmpty = CloudSnapshotCodec.isEffectivelyEmpty(local.cloud)
        val remoteEmpty = CloudSnapshotCodec.isEffectivelyEmpty(remoteCloud)
        if (baseline == null) {
            return when {
                localEmpty && !remoteEmpty ->
                    pullRemote(accountId, local, remote, applyBackup)
                else -> conflictOutcome(local, remote, Outcome.Reason.NO_BASELINE)
            }
        }
        val localChanged = baseline.snapshotHash != local.hash
        val remoteChanged = baseline.revision != remote.revision ||
            baseline.snapshotHash != remoteHash
        return when {
            !localChanged && !remoteChanged -> {
                // Hashes differ from each other but both match the
                // baseline is impossible; reaching here means the
                // baseline hash matches neither side's content while
                // revisions agree — treat as both changed.
                conflictOutcome(local, remote, Outcome.Reason.BOTH_CHANGED)
            }
            localChanged && !remoteChanged -> {
                if (isSuspiciousShrink(local, remoteCloud, remote)) {
                    conflictOutcome(
                        local, remote, Outcome.Reason.SUSPICIOUS_SHRINK,
                    )
                } else {
                    pushLocal(
                        accountId, local, expected = remote.revision,
                        remoteRawBytes = remoteRawBytes(remote),
                    )
                }
            }
            !localChanged && remoteChanged -> {
                if (remoteEmpty && !localEmpty) {
                    conflictOutcome(local, remote, Outcome.Reason.REMOTE_EMPTIED)
                } else {
                    pullRemote(accountId, local, remote, applyBackup)
                }
            }
            else -> conflictOutcome(local, remote, Outcome.Reason.BOTH_CHANGED)
        }
    }

    private fun isSuspiciousShrink(
        local: LocalSnapshot,
        remoteCloud: kotlinx.serialization.json.JsonObject,
        remote: SyncEngine.RemoteFetch.Present,
    ): Boolean {
        val theirs = CloudSnapshotCodec.countsOf(remoteCloud)
        val itemsShrank = theirs.items > 0 && local.counts.items * 2 < theirs.items
        val questionsShrank = theirs.questions > 0 &&
            local.counts.questions * 2 < theirs.questions
        val remoteBytes = remoteRawBytes(remote)
        val localBytes = local.cloudText.toByteArray(Charsets.UTF_8).size.toLong()
        val bytesShrank = remoteBytes > 64 * 1024 && localBytes < remoteBytes / 4
        return itemsShrank || questionsShrank || bytesShrank
    }

    // ------------------------------------------------------------ transfers

    private suspend fun pushLocal(
        accountId: AccountId,
        local: LocalSnapshot,
        expected: Revision?,
        remoteRawBytes: Long?,
        allowShrink: Boolean = false,
    ): Outcome {
        val result = try {
            engine.push(
                local.cloudText,
                expectedRevision = expected,
                options = SyncEngine.PushOptions(
                    allowShrink = allowShrink,
                    remoteRawBytes = remoteRawBytes,
                ),
            )
        } catch (e: SyncGuardException) {
            return Outcome.Refused(
                "sync guards refused the upload (${e.violations}); " +
                    "nothing was changed",
            )
        } catch (e: GateClosedException) {
            return Outcome.Refused("sync is not available for this profile")
        }
        return when (result) {
            is SyncResult.Pushed -> {
                saveBaseline(accountId, result.revision, local.hash, local.cloudText)
                Outcome.Pushed(result.revision)
            }
            is SyncResult.Conflict -> {
                // Someone flipped first. Re-fetch to describe the
                // conflict the user is actually choosing between.
                when (val remote = engine.fetchRemote()) {
                    is SyncEngine.RemoteFetch.Present -> conflictOutcome(
                        local, remote, Outcome.Reason.CAS_LOST,
                    )
                    SyncEngine.RemoteFetch.Empty -> Outcome.Refused(
                        "cloud library changed during sync; try again",
                    )
                    is SyncEngine.RemoteFetch.Refused ->
                        Outcome.Refused(remote.reason)
                }
            }
            is SyncResult.Ambiguous -> Outcome.Ambiguous(result.generation)
            is SyncResult.Refused -> Outcome.Refused(result.reason)
            is SyncResult.Pulled, SyncResult.AlreadyCurrent ->
                Outcome.Refused("unexpected sync result; nothing was changed")
        }
    }

    private suspend fun pullRemote(
        accountId: AccountId,
        local: LocalSnapshot,
        remote: SyncEngine.RemoteFetch.Present,
        applyBackup: suspend (String) -> Boolean,
    ): Outcome {
        val backupText = try {
            CloudSnapshotCodec.cloudToBackup(
                cloudText = remote.json,
                localBackupText = local.backupText,
                appVersion = appVersion,
                createdAtIso = Instant.ofEpochMilli(clock()).toString(),
            )
        } catch (e: CloudSnapshotCodec.SnapshotException) {
            return Outcome.Refused(e.message ?: "cloud snapshot refused")
        }
        // Recovery copy was persisted in prepareLocal before any
        // transfer; apply is the destructive step.
        val applied = runCatching { applyBackup(backupText) }
            .getOrDefault(false)
        if (!applied) {
            return Outcome.Refused(
                "cloud library could not be applied on this device; " +
                    "your local library and its recovery copy are unchanged",
            )
        }
        saveBaseline(
            accountId, remote.revision,
            CloudSnapshotCodec.canonicalHash(remote.json), remote.json,
        )
        return Outcome.Pulled(remote.revision)
    }

    private suspend fun keepBoth(
        accountId: AccountId,
        local: LocalSnapshot,
        remote: SyncEngine.RemoteFetch.Present,
        applyBackup: suspend (String) -> Boolean,
    ): Outcome {
        val mergedText = try {
            SyncMerge.mergeKeepBoth(local.cloudText, remote.json, clock())
        } catch (e: CloudSnapshotCodec.SnapshotException) {
            return Outcome.Refused(e.message ?: "libraries could not be merged")
        }
        // Push first, CAS-bound: a lost race leaves local untouched.
        val pushed = try {
            engine.push(
                mergedText,
                expectedRevision = remote.revision,
                options = SyncEngine.PushOptions(allowShrink = true),
            )
        } catch (e: SyncGuardException) {
            return Outcome.Refused(
                "sync guards refused the merged upload (${e.violations}); " +
                    "nothing was changed",
            )
        } catch (e: GateClosedException) {
            return Outcome.Refused("sync is not available for this profile")
        }
        return when (pushed) {
            is SyncResult.Pushed -> {
                val backupText = CloudSnapshotCodec.cloudToBackup(
                    cloudText = mergedText,
                    localBackupText = local.backupText,
                    appVersion = appVersion,
                    createdAtIso = Instant.ofEpochMilli(clock()).toString(),
                )
                val applied = runCatching { applyBackup(backupText) }
                    .getOrDefault(false)
                if (!applied) {
                    // Cloud holds the merge, local still holds mine,
                    // baseline unchanged: next sync surfaces the
                    // conflict again and "Use cloud" completes it.
                    Outcome.Refused(
                        "merged library was uploaded but could not be " +
                            "applied on this device; sync again and " +
                            "choose the cloud library to finish",
                    )
                } else {
                    saveBaseline(
                        accountId, pushed.revision,
                        CloudSnapshotCodec.canonicalHash(mergedText),
                        mergedText,
                    )
                    Outcome.Pushed(pushed.revision)
                }
            }
            is SyncResult.Conflict -> when (val fresh = engine.fetchRemote()) {
                is SyncEngine.RemoteFetch.Present -> conflictOutcome(
                    local, fresh, Outcome.Reason.CAS_LOST,
                )
                else -> Outcome.Refused(
                    "cloud library changed during sync; try again",
                )
            }
            is SyncResult.Ambiguous -> Outcome.Ambiguous(pushed.generation)
            is SyncResult.Refused -> Outcome.Refused(pushed.reason)
            is SyncResult.Pulled, SyncResult.AlreadyCurrent ->
                Outcome.Refused("unexpected sync result; nothing was changed")
        }
    }

    // ------------------------------------------------------------ helpers

    /**
     * Export + convert + persist the pre-sync recovery copy. Null
     * (export unavailable, conversion refused, recovery save
     * unproven) aborts the whole sync before any network write or
     * local apply.
     */
    private suspend fun prepareLocal(
        accountId: AccountId,
        exportLocalBackup: suspend () -> String?,
    ): LocalSnapshot? {
        val backupText = runCatching { exportLocalBackup() }.getOrNull()
            ?: return null
        val cloudText = try {
            CloudSnapshotCodec.backupToCloud(backupText)
        } catch (e: CloudSnapshotCodec.SnapshotException) {
            return null
        }
        try {
            recoveryStore.save(accountId, backupText, clock())
        } catch (e: Exception) {
            return null
        }
        val cloud = CloudSnapshotCodec.parseAndValidateCloud(cloudText)
        return LocalSnapshot(
            backupText = backupText,
            cloudText = cloudText,
            cloud = cloud,
            hash = CloudSnapshotCodec.canonicalHash(cloudText),
            counts = CloudSnapshotCodec.countsOf(cloud),
        )
    }

    private fun conflictOutcome(
        local: LocalSnapshot,
        remote: SyncEngine.RemoteFetch.Present,
        reason: Outcome.Reason,
    ): Outcome.Conflict = Outcome.Conflict(
        remoteRevision = remote.revision,
        mine = local.counts,
        theirs = CloudSnapshotCodec.countsOf(
            CloudSnapshotCodec.parseAndValidateCloud(remote.json),
        ),
        reason = reason,
    )

    private fun remoteRawBytes(remote: SyncEngine.RemoteFetch.Present): Long =
        remote.json.toByteArray(Charsets.UTF_8).size.toLong()

    private fun saveBaseline(
        accountId: AccountId,
        revision: Revision,
        hash: String,
        snapshotText: String,
    ) {
        // A baseline save failure after a successful transfer must
        // not report the transfer as failed; the next sync degrades
        // to a conflict prompt instead of a silent overwrite.
        runCatching {
            stateStore.save(
                SyncBaseline(
                    accountId = accountId,
                    revision = revision,
                    snapshotHash = hash,
                    rawBytes = snapshotText
                        .toByteArray(Charsets.UTF_8).size.toLong(),
                    savedAtEpochMs = clock(),
                ),
            )
        }
    }
}
