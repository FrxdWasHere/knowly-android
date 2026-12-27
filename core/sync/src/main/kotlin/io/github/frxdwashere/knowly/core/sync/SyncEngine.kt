package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.DenyReason
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.GateClosedException
import io.github.frxdwashere.knowly.core.identity.NetworkPolicy
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import java.util.UUID

/**
 * Chunked CAS sync engine (audit §5.4). Foreground and cancellable;
 * no WorkManager/background sync until separately ruled.
 *
 * Invariants:
 * - policy first: demo/local/signed-out/unconfigured records zero
 *   transport requests (feature gates removed 2026-12-27; signed-in
 *   account users sync live);
 * - identity re-checked after every await (account switch mid-sync
 *   discards the completion);
 * - chunks land before the manifest flip; the flip is the commit;
 * - lost CAS is a conflict for the user, never a silent overwrite;
 * - ambiguous flip keeps the staged generation (it may be live);
 * - pull validates hash/lengths, saves a recovery snapshot, and only
 *   then applies; unknown envelopes leave local data untouched;
 * - device-local fields (Potato/demo) are stripped before encoding.
 */
class SyncEngine(
    private val transport: SyncTransport,
    private val recoveryStore: RecoveryStore,
    private val gates: FeatureGates,
    private val config: CloudConfig?,
    private val profileProvider: () -> ProfileKind,
    private val sessionProvider: () -> Session?,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val generationId: () -> String = { UUID.randomUUID().toString() },
    /** True only with [FakeSyncTransport]; see IdentityRepository. */
    private val allowFakeTransportWithoutEvidence: Boolean = false,
) {

    data class PushOptions(
        val allowEmpty: Boolean = false,
        val allowShrink: Boolean = false,
        /** Account the local snapshot claims to belong to, if recorded. */
        val localAccountId: String? = null,
        /** Last known remote raw size for the shrink guard. */
        val remoteRawBytes: Long? = null,
        /** Resume a previously staged generation instead of starting over. */
        val resumeGeneration: String? = null,
    )

    private fun requireSyncAccess(): Session {
        val session = sessionProvider()
        if (allowFakeTransportWithoutEvidence) {
            when (profileProvider()) {
                ProfileKind.DEMO, ProfileKind.LOCAL -> throw GateClosedException(
                    CloudFeature.SYNC,
                    listOf(
                        if (profileProvider() == ProfileKind.DEMO) {
                            DenyReason.DEMO_PROFILE
                        } else {
                            DenyReason.LOCAL_ONLY_PROFILE
                        },
                    ),
                )
                ProfileKind.ACCOUNT -> Unit
            }
            return session ?: throw GateClosedException(
                CloudFeature.SYNC,
                listOf(DenyReason.SIGNED_OUT),
            )
        }
        val decision = NetworkPolicy.decide(
            profile = profileProvider(),
            signedIn = session != null,
            feature = CloudFeature.SYNC,
            gates = gates,
            config = config,
        )
        if (!decision.allowed || session == null) {
            throw GateClosedException(CloudFeature.SYNC, decision.reasons)
        }
        return session
    }

    private fun checkIdentity(expected: AccountId) {
        val current = sessionProvider()?.accountId
        if (current != expected || profileProvider() != ProfileKind.ACCOUNT) {
            throw SyncTransportException("account changed mid-sync; completion discarded")
        }
    }

    /**
     * Push [localJson] over the remote state last seen at
     * [expectedRevision] (null = first sync / create).
     */
    suspend fun push(
        localJson: String,
        expectedRevision: Revision?,
        options: PushOptions = PushOptions(),
    ): SyncResult {
        val session = requireSyncAccess()
        val stripped = SyncGuards.stripDeviceLocal(localJson)
        val violations = SyncGuards.checkPush(
            localJson = stripped,
            localAccountId = options.localAccountId,
            sessionAccountId = session.accountId.value,
            remoteRawBytes = options.remoteRawBytes,
            allowEmpty = options.allowEmpty,
            allowShrink = options.allowShrink,
        )
        if (violations.isNotEmpty()) throw SyncGuardException(violations)

        val raw = stripped.toByteArray(Charsets.UTF_8)
        val generation = options.resumeGeneration ?: generationId()
        val encoded = SyncCodec.encode(raw, generation)
        val manifest = encoded.manifest

        // Resume: skip chunks the server already holds for this
        // generation (write-once upsert makes re-upload harmless, but
        // skipping saves metered data).
        val staged = transport.stagedChunkIndexes(
            session.accountId, generation, session.accessToken,
        )
        checkIdentity(session.accountId)
        val missing = encoded.chunks.withIndex()
            .filter { (index, _) -> index !in staged }
            .map { (index, chunk) -> index to SyncCodec.base64(chunk) }
        for (batch in missing.chunked(SyncLimits.UPLOAD_BATCH)) {
            transport.uploadChunks(session.accountId, generation, batch, session.accessToken)
            checkIdentity(session.accountId)
        }

        val newRevision = Revision(
            maxOf(clock(), (expectedRevision?.updatedAtEpochMs ?: 0) + 1),
        )
        val payload = SyncCodec.manifestPayload(manifest)
        val flipped = try {
            transport.flipManifest(
                accountId = session.accountId,
                payloadJson = payload,
                formatVersion = 2,
                expected = expectedRevision,
                newRevision = newRevision,
                accessToken = session.accessToken,
            )
        } catch (e: SyncAmbiguousException) {
            // May be live: keep the generation, reconcile on next sync.
            return SyncResult.Ambiguous(generation)
        }
        checkIdentity(session.accountId)
        if (flipped == null) {
            // Lost CAS: staged generation is known-uncommitted, discard.
            runCatching {
                transport.discardGeneration(session.accountId, generation, session.accessToken)
            }
            val remote = transport.fetchSnapshot(session.accountId, session.accessToken)
            return SyncResult.Conflict(remote.revisionOrNull())
        }
        runCatching { transport.prune(session.accountId, session.accessToken) }
        return SyncResult.Pushed(flipped, manifest)
    }

    /**
     * Pull the remote snapshot and hand the validated JSON to [apply].
     * [currentLocalJson] is saved as a recovery snapshot before apply.
     * Corrupt/unknown remotes return [SyncResult.Refused] and [apply]
     * is never called.
     */
    suspend fun pull(
        currentLocalJson: () -> String,
        apply: (String) -> Unit,
    ): SyncResult {
        val session = requireSyncAccess()
        return when (val fetched = fetchValidatedRemote(session)) {
            is FetchedRemote.Refused -> SyncResult.Refused(fetched.reason)
            is FetchedRemote.Valid -> applyPulled(
                session, fetched.json, fetched.revision,
                currentLocalJson, apply,
            )
        }
    }

    /** Account the current session belongs to, if signed in. */
    fun currentAccountId(): AccountId? = sessionProvider()?.accountId

    /** Validated remote snapshot, for the sync coordinator. */
    sealed interface RemoteFetch {
        data object Empty : RemoteFetch
        data class Present(val json: String, val revision: Revision) : RemoteFetch
        data class Refused(val reason: String) : RemoteFetch
    }

    /**
     * Fetch + validate the remote snapshot without applying or
     * uploading anything. Validation includes the snapshot shape
     * guard ([CloudSnapshotCodec.validateCloudSnapshot]): a backup
     * envelope in the cloud row, a future state version, or a
     * decks-less object is refused, never handed to an apply path.
     * Throws on network/auth/RLS failure and on policy denial.
     */
    suspend fun fetchRemote(): RemoteFetch {
        val session = requireSyncAccess()
        return when (val fetched = fetchValidatedRemote(session)) {
            is FetchedRemote.Valid -> RemoteFetch.Present(fetched.json, fetched.revision)
            is FetchedRemote.Refused ->
                if (fetched.reason == "no cloud snapshot yet") {
                    RemoteFetch.Empty
                } else {
                    RemoteFetch.Refused(fetched.reason)
                }
        }
    }

    /** Outcome of a read-only cloud-state check ([probeRemote]). */
    enum class RemoteProbe { EMPTY, PRESENT, UNREADABLE }

    /**
     * Read-only live check: fetch + validate the remote snapshot
     * without applying or uploading anything. Lets the account page
     * prove sync reachability honestly before the data layer wires
     * snapshot push/pull. Throws on network/auth/RLS failure.
     */
    suspend fun probeRemote(): RemoteProbe {
        val session = requireSyncAccess()
        return when (val fetched = fetchValidatedRemote(session)) {
            is FetchedRemote.Valid -> RemoteProbe.PRESENT
            is FetchedRemote.Refused ->
                if (fetched.reason == "no cloud snapshot yet") {
                    RemoteProbe.EMPTY
                } else {
                    RemoteProbe.UNREADABLE
                }
        }
    }

    private sealed interface FetchedRemote {
        data class Valid(val json: String, val revision: Revision) :
            FetchedRemote
        data class Refused(val reason: String) : FetchedRemote
    }

    /**
     * Fetch + validate the remote snapshot without applying it.
     * Corrupt/unknown remotes refuse; local data is never touched.
     */
    private suspend fun fetchValidatedRemote(
        session: Session,
    ): FetchedRemote {
        val remote = transport.fetchSnapshot(
            session.accountId, session.accessToken,
        )
        checkIdentity(session.accountId)
        return when (remote) {
            RemoteSnapshot.Empty ->
                FetchedRemote.Refused("no cloud snapshot yet")
            is RemoteSnapshot.Unknown -> FetchedRemote.Refused(
                "unknown sync envelope: ${remote.detail}",
            )
            is RemoteSnapshot.Plain ->
                validOrRefused(remote.json, remote.revision)
            is RemoteSnapshot.Inline -> {
                val chunks = remote.base64Chunks.map {
                    SyncCodec.fromBase64(it)
                }
                val json = decodeOrRefuse(remote.manifest, chunks)
                    ?: return FetchedRemote.Refused(
                        "inline snapshot failed validation",
                    )
                validOrRefused(json, remote.revision)
            }
            is RemoteSnapshot.Chunked -> {
                var chunks = transport.downloadChunks(
                    session.accountId, remote.manifest.generation,
                    session.accessToken,
                )
                checkIdentity(session.accountId)
                var decoded = decodeOrRefuse(remote.manifest, chunks)
                if (decoded == null) {
                    // One re-read retry: a concurrent flip+prune race
                    // can change the generation mid-download.
                    val reread = transport.fetchSnapshot(
                        session.accountId, session.accessToken,
                    )
                    if (reread is RemoteSnapshot.Chunked &&
                        reread.manifest.generation !=
                        remote.manifest.generation
                    ) {
                        chunks = transport.downloadChunks(
                            session.accountId,
                            reread.manifest.generation,
                            session.accessToken,
                        )
                        checkIdentity(session.accountId)
                        decoded = decodeOrRefuse(reread.manifest, chunks)
                        if (decoded != null) {
                            return validOrRefused(decoded, reread.revision)
                        }
                    }
                    return FetchedRemote.Refused(
                        "chunked snapshot failed validation",
                    )
                }
                validOrRefused(decoded, remote.revision)
            }
        }
    }

    /**
     * Shape/version guard on every fetched snapshot (plain, inline
     * and chunked alike): backup envelopes, future state versions
     * and decks-less objects refuse with local data untouched.
     */
    private fun validOrRefused(json: String, revision: Revision): FetchedRemote =
        try {
            CloudSnapshotCodec.parseAndValidateCloud(json)
            FetchedRemote.Valid(json, revision)
        } catch (e: CloudSnapshotCodec.SnapshotException) {
            FetchedRemote.Refused(e.message ?: "cloud snapshot refused")
        }

    private fun applyPulled(
        session: Session,
        json: String,
        revision: Revision,
        currentLocalJson: () -> String,
        apply: (String) -> Unit,
    ): SyncResult {
        checkIdentity(session.accountId)
        // Recovery first: a destructive apply is always undoable.
        recoveryStore.save(session.accountId, currentLocalJson(), clock())
        apply(json)
        return SyncResult.Pulled(
            revision = revision,
            rawBytes = json.toByteArray(Charsets.UTF_8).size.toLong(),
        )
    }

    private fun decodeOrRefuse(manifest: SyncManifest, chunks: List<ByteArray>): String? =
        runCatching { String(SyncCodec.decode(manifest, chunks), Charsets.UTF_8) }
            .getOrNull()

    /**
     * Explicit conflict resolution. Force paths require the exact
     * remote revision the user saw; take-remote keeps a recovery
     * snapshot. Keep-both merges both libraries through
     * [mergeKeepBoth] (mine, theirs) -> merged, pushes the merge
     * bound to the fetched remote revision, and only then applies
     * it locally; a lost CAS returns Conflict with local untouched.
     * Without a merger keep-both fails closed — it never silently
     * degrades to export-aside + take-remote.
     */
    suspend fun resolveConflict(
        choice: ConflictChoice,
        localJson: String,
        remoteRevision: Revision?,
        exportLocalAside: (String) -> Unit = {},
        applyRemote: (String) -> Unit = {},
        mergeKeepBoth: ((mine: String, theirs: String) -> String)? = null,
    ): SyncResult = when (choice) {
        ConflictChoice.KEEP_LOCAL_FORCE -> {
            val session = requireSyncAccess()
            val stripped = SyncGuards.stripDeviceLocal(localJson)
            val violations = SyncGuards.checkPush(
                localJson = stripped,
                localAccountId = null,
                sessionAccountId = session.accountId.value,
                remoteRawBytes = null,
                allowEmpty = false,
                allowShrink = true, // user explicitly chose local
            )
            if (violations.isNotEmpty()) throw SyncGuardException(violations)
            val generation = generationId()
            val encoded = SyncCodec.encode(
                stripped.toByteArray(Charsets.UTF_8), generation,
            )
            val batches = encoded.chunks.withIndex()
                .map { (index, chunk) -> index to SyncCodec.base64(chunk) }
                .chunked(SyncLimits.UPLOAD_BATCH)
            for (batch in batches) {
                transport.uploadChunks(
                    session.accountId, generation, batch, session.accessToken,
                )
                checkIdentity(session.accountId)
            }
            val newRevision = Revision(
                maxOf(clock(), (remoteRevision?.updatedAtEpochMs ?: 0) + 1),
            )
            val revision = transport.forceOverwrite(
                accountId = session.accountId,
                payloadJson = SyncCodec.manifestPayload(encoded.manifest),
                formatVersion = 2,
                expected = remoteRevision,
                newRevision = newRevision,
                accessToken = session.accessToken,
            )
            checkIdentity(session.accountId)
            runCatching { transport.prune(session.accountId, session.accessToken) }
            SyncResult.Pushed(revision, encoded.manifest)
        }
        ConflictChoice.TAKE_REMOTE ->
            pull(currentLocalJson = { localJson }, apply = applyRemote)
        ConflictChoice.KEEP_BOTH -> {
            val merger = mergeKeepBoth ?: throw SyncTransportException(
                "keep-both merger not configured; refusing to " +
                    "degrade to export-aside + take-remote",
            )
            val session = requireSyncAccess()
            when (val fetched = fetchValidatedRemote(session)) {
                is FetchedRemote.Refused ->
                    SyncResult.Refused(fetched.reason)
                is FetchedRemote.Valid -> {
                    if (remoteRevision != null &&
                        fetched.revision != remoteRevision
                    ) {
                        // Remote moved since the user saw it: show
                        // the conflict again, merge nothing.
                        SyncResult.Conflict(fetched.revision)
                    } else {
                        exportLocalAside(localJson)
                        recoveryStore.save(
                            session.accountId, localJson, clock(),
                        )
                        val merged = merger(
                            SyncGuards.stripDeviceLocal(localJson),
                            fetched.json,
                        )
                        val pushed = push(
                            merged,
                            expectedRevision = fetched.revision,
                            options = PushOptions(
                                // User explicitly chose keep-both.
                                allowShrink = true,
                            ),
                        )
                        if (pushed is SyncResult.Pushed) {
                            checkIdentity(session.accountId)
                            applyRemote(merged)
                        }
                        pushed
                    }
                }
            }
        }
    }

    /**
     * Erase cloud sync state. Throws unless absence is proven —
     * erasure is never reported on an unproven outcome.
     */
    suspend fun eraseCloud(expected: Revision?) {
        val session = requireSyncAccess()
        val proven = transport.eraseAll(session.accountId, expected, session.accessToken)
        checkIdentity(session.accountId)
        if (!proven) {
            throw SyncTransportException("cloud erase could not be proven")
        }
    }

    private fun RemoteSnapshot.revisionOrNull(): Revision? = when (this) {
        RemoteSnapshot.Empty -> null
        is RemoteSnapshot.Plain -> revision
        is RemoteSnapshot.Chunked -> revision
        is RemoteSnapshot.Inline -> revision
        is RemoteSnapshot.Unknown -> revision
    }
}
