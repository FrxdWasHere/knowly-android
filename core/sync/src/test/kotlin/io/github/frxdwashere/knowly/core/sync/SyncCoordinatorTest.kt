package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncCoordinatorTest {

    private var now = 1_700_000_000_000L
    private val account = AccountId("acct-1")
    private var profile = ProfileKind.ACCOUNT
    private var session: Session? = Session(
        accountId = account,
        email = "learner@example.com",
        accessToken = "fake-access",
        refreshToken = "fake-refresh",
        expiresAtEpochMs = now + 3_600_000,
        authenticatedAtEpochMs = now,
    )
    private val transport = FakeSyncTransport(clock = { now })
    private val recovery = InMemoryRecoveryStore()
    private val stateStore = InMemorySyncStateStore()
    private var generationCounter = 0

    private fun coordinator(
        recoveryStore: RecoveryStore = recovery,
        store: SyncStateStore = stateStore,
    ): SyncCoordinator {
        now += 1_000
        val engine = SyncEngine(
            transport = transport,
            recoveryStore = recoveryStore,
            gates = FeatureGates.closed(),
            config = null,
            profileProvider = { profile },
            sessionProvider = { session },
            clock = { now },
            generationId = { "gen-${++generationCounter}" },
            allowFakeTransportWithoutEvidence = true,
        )
        return SyncCoordinator(
            engine = engine,
            recoveryStore = recoveryStore,
            stateStore = store,
            appVersion = "0.1-test",
            clock = { now },
        )
    }

    private fun backup(deckIds: List<String>, extraState: String = ""): String {
        val decks = deckIds.joinToString(",") { id ->
            """{"id":"$id","title":"Deck $id","questions":[{"id":"q-$id"}]}"""
        }
        return """
            {"kind":"knowly-backup","version":2,"manifest":{},
             "state":{"version":10,"decks":[$decks],"courses":[],"modules":[],
                      "settings":{"displayName":"Fred"},"progress":{},
                      "history":[],"exams":[],"examAttempts":[]$extraState},
             "notes":{"notebooks":[],"pages":[]},
             "localContent":{"restorePoints":[],"modulePrintPages":{}},
             "avatar":null,"wallpaper":null}
        """.trimIndent()
    }

    private fun obj(text: String): JsonObject =
        Json.parseToJsonElement(text).jsonObject

    /** Seed the cloud with a snapshot derived from [backupText]. */
    private fun seedCloud(backupText: String) = runBlocking {
        val cloud = CloudSnapshotCodec.backupToCloud(backupText)
        val engine = SyncEngine(
            transport = transport,
            recoveryStore = recovery,
            gates = FeatureGates.closed(),
            config = null,
            profileProvider = { ProfileKind.ACCOUNT },
            sessionProvider = { session },
            clock = { now },
            generationId = { "seed-${++generationCounter}" },
            allowFakeTransportWithoutEvidence = true,
        )
        val current = engine.fetchRemote()
        val expected = (current as? SyncEngine.RemoteFetch.Present)?.revision
        now += 1_000
        val result = engine.push(cloud, expectedRevision = expected)
        assertTrue(result is SyncResult.Pushed)
        (result as SyncResult.Pushed).revision
    }

    @Test
    fun `first sync pushes cloud snapshot not backup blob`() = runBlocking {
        var applied: String? = null
        val outcome = coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1")) },
            applyBackup = { applied = it; true },
        )
        assertTrue(outcome is SyncCoordinator.Outcome.Pushed)
        assertNull(applied)
        // What landed in the cloud is the web snapshot shape.
        val fetched = coordinator().let {
            // Read back through a fresh engine fetch via coordinator
            // conflict path is overkill; use transport directly.
            transport.fetchSnapshot(account, "fake-access")
        }
        assertTrue(fetched is RemoteSnapshot.Chunked)
        val chunks = transport.downloadChunks(
            account,
            (fetched as RemoteSnapshot.Chunked).manifest.generation,
            "fake-access",
        )
        val cloudText = String(
            SyncCodec.decode(fetched.manifest, chunks),
            Charsets.UTF_8,
        )
        val cloud = obj(cloudText)
        assertFalse(cloud.containsKey("kind"))
        assertEquals(1, (cloud["decks"] as JsonArray).size)
        // Recovery copy persisted before the push.
        assertEquals(backup(listOf("d1")), recovery.latest(account))
        // Baseline recorded; second sync is already-current.
        val again = coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1")) },
            applyBackup = { true },
        )
        assertEquals(SyncCoordinator.Outcome.AlreadyCurrent, again)
    }

    @Test
    fun `only local changed pushes, only remote changed pulls`() = runBlocking {
        coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1")) },
            applyBackup = { true },
        )
        val pushed = coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1", "d2")) },
            applyBackup = { true },
        )
        assertTrue(pushed is SyncCoordinator.Outcome.Pushed)

        // Another device changes the cloud; local unchanged -> pull.
        seedCloud(backup(listOf("d1", "d2", "d3")))
        var appliedBackup: String? = null
        val pulled = coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1", "d2")) },
            applyBackup = { appliedBackup = it; true },
        )
        assertTrue(pulled is SyncCoordinator.Outcome.Pulled)
        val applied = obj(appliedBackup!!)
        assertEquals(
            3,
            ((applied["state"] as JsonObject)["decks"] as JsonArray).size,
        )
        // Recovery holds the pre-pull local library.
        assertEquals(backup(listOf("d1", "d2")), recovery.latest(account))
    }

    @Test
    fun `both changed conflicts and keep both merges decks`() = runBlocking {
        coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1")) },
            applyBackup = { true },
        )
        seedCloud(backup(listOf("d1", "remote-deck")))
        val outcome = coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1", "mine-deck")) },
            applyBackup = { true },
        )
        assertTrue(outcome is SyncCoordinator.Outcome.Conflict)
        val conflict = outcome as SyncCoordinator.Outcome.Conflict
        assertEquals(
            SyncCoordinator.Outcome.Reason.BOTH_CHANGED,
            conflict.reason,
        )

        var appliedBackup: String? = null
        val resolved = coordinator().resolveConflict(
            choice = ConflictChoice.KEEP_BOTH,
            remoteRevision = conflict.remoteRevision,
            exportLocalBackup = { backup(listOf("d1", "mine-deck")) },
            applyBackup = { appliedBackup = it; true },
        )
        assertTrue(resolved is SyncCoordinator.Outcome.Pushed)
        val decks = (obj(appliedBackup!!)["state"] as JsonObject)["decks"]
            as JsonArray
        // mine (d1, mine-deck) + copied remote-deck.
        assertEquals(3, decks.size)
        val titles = decks.map {
            (it as JsonObject)["title"].toString()
        }
        assertTrue(titles.any { it.contains("from other device") })
    }

    @Test
    fun `no baseline differing libraries conflict, empty local pulls`() =
        runBlocking {
            seedCloud(backup(listOf("cloud-deck")))
            val outcome = coordinator().syncNow(
                exportLocalBackup = { backup(listOf("local-deck")) },
                applyBackup = { true },
            )
            assertTrue(outcome is SyncCoordinator.Outcome.Conflict)
            assertEquals(
                SyncCoordinator.Outcome.Reason.NO_BASELINE,
                (outcome as SyncCoordinator.Outcome.Conflict).reason,
            )
            // Fresh device: empty local adopts the cloud library.
            var appliedBackup: String? = null
            val pulled = coordinator().syncNow(
                exportLocalBackup = { backup(emptyList()) },
                applyBackup = { appliedBackup = it; true },
            )
            assertTrue(pulled is SyncCoordinator.Outcome.Pulled)
            assertEquals(
                1,
                ((obj(appliedBackup!!)["state"] as JsonObject)["decks"]
                    as JsonArray).size,
            )
        }

    @Test
    fun `suspicious shrink conflicts instead of pushing`() = runBlocking {
        coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1", "d2", "d3", "d4")) },
            applyBackup = { true },
        )
        val outcome = coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1")) },
            applyBackup = { true },
        )
        assertTrue(outcome is SyncCoordinator.Outcome.Conflict)
        assertEquals(
            SyncCoordinator.Outcome.Reason.SUSPICIOUS_SHRINK,
            (outcome as SyncCoordinator.Outcome.Conflict).reason,
        )
        // Explicit keep-mine still works, CAS-bound.
        val resolved = coordinator().resolveConflict(
            choice = ConflictChoice.KEEP_LOCAL_FORCE,
            remoteRevision = outcome.remoteRevision,
            exportLocalBackup = { backup(listOf("d1")) },
            applyBackup = { true },
        )
        assertTrue(resolved is SyncCoordinator.Outcome.Pushed)
    }

    @Test
    fun `take cloud applies remote and moved remote re-conflicts`() =
        runBlocking {
            coordinator().syncNow(
                exportLocalBackup = { backup(listOf("d1")) },
                applyBackup = { true },
            )
            seedCloud(backup(listOf("d1", "d2")))
            val conflict = coordinator().syncNow(
                exportLocalBackup = { backup(listOf("d1", "mine")) },
                applyBackup = { true },
            ) as SyncCoordinator.Outcome.Conflict

            // Remote moves again before the user chooses.
            seedCloud(backup(listOf("d1", "d2", "d3")))
            var applied = false
            val moved = coordinator().resolveConflict(
                choice = ConflictChoice.TAKE_REMOTE,
                remoteRevision = conflict.remoteRevision,
                exportLocalBackup = { backup(listOf("d1", "mine")) },
                applyBackup = { applied = true; true },
            )
            assertTrue(moved is SyncCoordinator.Outcome.Conflict)
            assertEquals(
                SyncCoordinator.Outcome.Reason.REMOTE_MOVED,
                (moved as SyncCoordinator.Outcome.Conflict).reason,
            )
            assertFalse(applied)

            val taken = coordinator().resolveConflict(
                choice = ConflictChoice.TAKE_REMOTE,
                remoteRevision = moved.remoteRevision,
                exportLocalBackup = { backup(listOf("d1", "mine")) },
                applyBackup = { applied = true; true },
            )
            assertTrue(taken is SyncCoordinator.Outcome.Pulled)
            assertTrue(applied)
        }

    @Test
    fun `demo profile and failed recovery save change nothing`() = runBlocking {
        profile = ProfileKind.DEMO
        val demoOutcome = coordinator().syncNow(
            exportLocalBackup = { backup(listOf("d1")) },
            applyBackup = { true },
        )
        assertTrue(demoOutcome is SyncCoordinator.Outcome.Refused)
        assertEquals(0, transport.requestCount)
        profile = ProfileKind.ACCOUNT

        val failingRecovery = object : RecoveryStore {
            override fun save(
                accountId: AccountId,
                json: String,
                savedAtEpochMs: Long,
            ): Unit = throw IllegalStateException("disk full")
            override fun latest(accountId: AccountId): String? = null
            override fun clear(accountId: AccountId) = Unit
        }
        val outcome = coordinator(recoveryStore = failingRecovery).syncNow(
            exportLocalBackup = { backup(listOf("d1")) },
            applyBackup = { true },
        )
        assertTrue(outcome is SyncCoordinator.Outcome.Refused)
        // Only the read-only remote fetch happened; no upload.
        assertEquals(1, transport.requestCount)
        assertTrue(transport.generationsFor(account).isEmpty())
    }

    @Test
    fun `apply failure on pull leaves baseline unchanged`() = runBlocking {
        seedCloud(backup(listOf("cloud-deck")))
        val outcome = coordinator().syncNow(
            exportLocalBackup = { backup(emptyList()) },
            applyBackup = { false },
        )
        assertTrue(outcome is SyncCoordinator.Outcome.Refused)
        assertNull(stateStore.load(account))
        // Recovery copy of the displaced local library exists.
        assertEquals(backup(emptyList()), recovery.latest(account))
    }

    @Test
    fun `persistent stores survive new instances and reject corruption`() {
        val dir = Files.createTempDirectory("sync-stores").toFile()
        try {
            val recoveryStore = FileRecoveryStore(dir)
            recoveryStore.save(account, backup(listOf("d1")), now)
            assertEquals(
                backup(listOf("d1")),
                FileRecoveryStore(dir).latest(account),
            )
            assertNull(FileRecoveryStore(dir).latest(AccountId("other")))

            val store = FileSyncStateStore(dir)
            val baseline = SyncBaseline(
                accountId = account,
                revision = Revision(123_456),
                snapshotHash = "a".repeat(64),
                rawBytes = 999,
                savedAtEpochMs = now,
            )
            store.save(baseline)
            assertEquals(baseline, FileSyncStateStore(dir).load(account))

            // Corrupt every file: reads degrade to null, not crash.
            dir.listFiles()?.forEach { it.writeText("not json") }
            assertNull(FileRecoveryStore(dir).latest(account))
            assertNull(FileSyncStateStore(dir).load(account))
            // No temp files left behind by atomic writes.
            assertFalse(
                dir.listFiles()?.any { it.name.endsWith(".tmp") } == true,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `merge copies remote exams and unseen attempts`() {
        val mine = CloudSnapshotCodec.backupToCloud(
            backup(
                listOf("d1"),
                extraState = ""","exams":[{"id":"e1","title":"Mine"}],
                    "examAttempts":[{"id":"a1","examId":"e1"}]""",
            ),
        )
        // backup() already emits exams/examAttempts keys; build the
        // remote snapshot directly instead to avoid duplicate keys.
        val theirs = """
            {"version":10,"decks":[{"id":"d1","title":"Deck d1","questions":[]}],
             "settings":{},"history":[],
             "exams":[{"id":"e1","title":"Mine"},{"id":"e2","title":"Theirs"}],
             "examAttempts":[{"id":"a1","examId":"e1"},{"id":"a2","examId":"e2"}],
             "notes":{"notebooks":[],"pages":[]},
             "restorePoints":[],"modulePrintPages":{}}
        """.trimIndent()
        val merged = obj(SyncMerge.mergeKeepBoth(mine, theirs, now))
        assertEquals(2, (merged["exams"] as JsonArray).size)
        assertEquals(2, (merged["examAttempts"] as JsonArray).size)
        assertEquals(1, (merged["decks"] as JsonArray).size)
    }
}
