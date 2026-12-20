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
 * - policy first: demo/local/signed-out/gate-closed records zero
 *   transport requests;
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
        val remote = transport.fetchSnapshot(session.accountId, session.accessToken)
        checkIdentity(session.accountId)
        val json: String
        val revision: Revision
        when (remote) {
            RemoteSnapshot.Empty -> return SyncResult.Refused("no cloud snapshot yet")
            is RemoteSnapshot.Unknown ->
                return SyncResult.Refused("unknown sync envelope: ${remote.detail}")
            is RemoteSnapshot.Plain -> {
                json = remote.json
                revision = remote.revision
            }
            is RemoteSnapshot.Inline -> {
                val chunks = remote.base64Chunks.map { SyncCodec.fromBase64(it) }
                json = decodeOrRefuse(remote.manifest, chunks)
                    ?: return SyncResult.Refused("inline snapshot failed validation")
                revision = remote.revision
            }
            is RemoteSnapshot.Chunked -> {
                var chunks = transport.downloadChunks(
                    session.accountId, remote.manifest.generation, session.accessToken,
                )
                checkIdentity(session.accountId)
                var decoded = decodeOrRefuse(remote.manifest, chunks)
                if (decoded == null) {
                    // One re-read retry: a concurrent flip+prune race can
                    // change the generation mid-download (web contract).
                    val reread = transport.fetchSnapshot(
                        session.accountId, session.accessToken,
                    )
                    if (reread is RemoteSnapshot.Chunked &&
                        reread.manifest.generation != remote.manifest.generation
                    ) {
                        chunks = transport.downloadChunks(
                            session.accountId,
                            reread.manifest.generation,
                            session.accessToken,
                        )
                        decoded = decodeOrRefuse(reread.manifest, chunks)
                        if (decoded != null) {
                            return applyPulled(session, decoded, reread.revision,
                                currentLocalJson, apply)
                        }
                    }
                    return SyncResult.Refused("chunked snapshot failed validation")
                }
                json = decoded
                revision = remote.revision
            }
        }
        return applyPulled(session, json, revision, currentLocalJson, apply)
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
     * snapshot; keep-both exports local aside first.
     */
    suspend fun resolveConflict(
        choice: ConflictChoice,
        localJson: String,
        remoteRevision: Revision?,
        exportLocalAside: (String) -> Unit = {},
        applyRemote: (String) -> Unit = {},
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
            exportLocalAside(localJson)
            pull(currentLocalJson = { localJson }, apply = applyRemote)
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
