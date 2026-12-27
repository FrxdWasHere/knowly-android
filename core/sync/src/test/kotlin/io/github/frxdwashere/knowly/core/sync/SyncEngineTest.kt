package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.GateClosedException
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SyncEngineTest {

    private var now = 1_700_000_000_000L
    private var profile = ProfileKind.ACCOUNT
    private var session: Session? = Session(
        accountId = AccountId("acct-1"),
        email = "learner@example.com",
        accessToken = "fake-access",
        refreshToken = "fake-refresh",
        expiresAtEpochMs = now + 3_600_000,
        authenticatedAtEpochMs = now,
    )
    private val transport = FakeSyncTransport(clock = { now })
    private val recovery = InMemoryRecoveryStore()
    private var generationCounter = 0

    private fun engine() = SyncEngine(
        transport = transport,
        recoveryStore = recovery,
        gates = FeatureGates.closed(),
        config = null,
        profileProvider = { profile },
        sessionProvider = { session },
        clock = { now },
        generationId = { "gen-${++generationCounter}" },
        allowFakeTransportWithoutEvidence = true,
    )

    private val libraryV1 = """{"decks":[{"title":"Biology","cards":[1,2,3]}]}"""
    private val libraryV2 = """{"decks":[{"title":"Biology","cards":[1,2,3,4]}]}"""

    @Test
    fun `push then pull round-trips with recovery snapshot`() = runBlocking {
        val engine = engine()
        val pushed = engine.push(libraryV1, expectedRevision = null)
        assertTrue(pushed is SyncResult.Pushed)
        var applied: String? = null
        val pulled = engine.pull(
            currentLocalJson = { """{"decks":[]}""" },
            apply = { applied = it },
        )
        assertTrue(pulled is SyncResult.Pulled)
        assertEquals(libraryV1, applied)
        assertEquals(
            """{"decks":[]}""",
            recovery.latest(AccountId("acct-1")),
        )
    }

    @Test
    fun `demo profile records zero transport requests`() = runBlocking {
        profile = ProfileKind.DEMO
        try {
            engine().push(libraryV1, expectedRevision = null)
            fail("demo push must be gated")
        } catch (expected: GateClosedException) {
            // expected
        }
        assertEquals(0, transport.requestCount)
    }

    @Test
    fun `signed out records zero transport requests`() = runBlocking {
        session = null
        try {
            engine().push(libraryV1, expectedRevision = null)
            fail("signed-out push must be gated")
        } catch (expected: GateClosedException) {
            // expected
        }
        assertEquals(0, transport.requestCount)
    }

    @Test
    fun `lost CAS is a conflict and discards staged generation`() = runBlocking {
        val engine = engine()
        val first = engine.push(libraryV1, expectedRevision = null) as SyncResult.Pushed
        now += 1_000
        // Another device flips first.
        val second = engine.push(libraryV2, expectedRevision = first.revision)
        assertTrue(second is SyncResult.Pushed)
        now += 1_000
        // This device still holds the stale revision.
        val conflict = engine.push(libraryV1, expectedRevision = first.revision)
        assertTrue(conflict is SyncResult.Conflict)
        assertEquals(
            (second as SyncResult.Pushed).revision,
            (conflict as SyncResult.Conflict).remoteRevision,
        )
        // Remote still holds v2; staged conflict generation discarded.
        var applied: String? = null
        engine.pull(currentLocalJson = { "{}" }, apply = { applied = it })
        assertEquals(libraryV2, applied)
        assertEquals(1, transport.generationsFor(AccountId("acct-1")).size)
    }

    @Test
    fun `ambiguous flip keeps generation and reconciles`() = runBlocking {
        val engine = engine()
        transport.fault = FakeSyncTransport.Fault.AMBIGUOUS_NEXT_FLIP
        val result = engine.push(libraryV1, expectedRevision = null)
        assertTrue(result is SyncResult.Ambiguous)
        val generation = (result as SyncResult.Ambiguous).generation
        assertTrue(generation in transport.generationsFor(AccountId("acct-1")))
        // The flip actually landed; pull sees the library.
        var applied: String? = null
        engine.pull(currentLocalJson = { "{}" }, apply = { applied = it })
        assertEquals(libraryV1, applied)
    }

    @Test
    fun `chunk upload failure resumes without re-uploading staged chunks`() = runBlocking {
        val engine = engine()
        transport.fault = FakeSyncTransport.Fault.FAIL_NEXT_CHUNK_UPLOAD
        try {
            engine.push(libraryV1, expectedRevision = null)
            fail("injected failure must surface")
        } catch (expected: SyncTransportException) {
            // expected
        }
        val resumed = engine.push(
            libraryV1,
            expectedRevision = null,
            options = SyncEngine.PushOptions(resumeGeneration = "gen-1"),
        )
        assertTrue(resumed is SyncResult.Pushed)
    }

    @Test
    fun `empty local push is guard-refused before transport`() = runBlocking {
        try {
            engine().push("{}", expectedRevision = null)
            fail("empty push must be refused")
        } catch (e: SyncGuardException) {
            assertTrue(GuardViolation.EMPTY_LOCAL in e.violations)
        }
        assertEquals(0, transport.requestCount)
    }

    @Test
    fun `conflict resolution keep-local force binds revision`() = runBlocking {
        val engine = engine()
        val first = engine.push(libraryV1, null) as SyncResult.Pushed
        now += 1_000
        engine.push(libraryV2, first.revision)
        // Force with the wrong (stale) revision binding must fail.
        try {
            engine.resolveConflict(
                ConflictChoice.KEEP_LOCAL_FORCE, libraryV1,
                remoteRevision = first.revision,
            )
            fail("stale revision binding must fail")
        } catch (expected: SyncTransportException) {
            // expected
        }
        val remote = transport.fetchSnapshot(AccountId("acct-1"), "fake-access")
        val remoteRevision = (remote as RemoteSnapshot.Chunked).revision
        now += 1_000
        val forced = engine.resolveConflict(
            ConflictChoice.KEEP_LOCAL_FORCE, libraryV1,
            remoteRevision = remoteRevision,
        )
        assertTrue(forced is SyncResult.Pushed)
        var applied: String? = null
        engine.pull(currentLocalJson = { "{}" }, apply = { applied = it })
        assertEquals(libraryV1, applied)
    }

    @Test
    fun `keep both merges pushes merge then applies it`() = runBlocking {
        val engine = engine()
        engine.push(libraryV2, null)
        var exported: String? = null
        var applied: String? = null
        val merged =
            """{"decks":[{"title":"Biology","cards":[1,2,3,4]},""" +
                """{"title":"Biology (from other device)","cards":[1,2,3]}]}"""
        val result = engine.resolveConflict(
            ConflictChoice.KEEP_BOTH, libraryV1,
            remoteRevision = null,
            exportLocalAside = { exported = it },
            applyRemote = { applied = it },
            mergeKeepBoth = { mine, theirs ->
                assertEquals(libraryV1, mine)
                assertEquals(libraryV2, theirs)
                merged
            },
        )
        assertTrue(result is SyncResult.Pushed)
        assertEquals(libraryV1, exported)
        assertEquals(merged, applied)
        assertEquals(libraryV1, recovery.latest(AccountId("acct-1")))
        // The merge is what the cloud now holds.
        var pulled: String? = null
        engine.pull(currentLocalJson = { "{}" }, apply = { pulled = it })
        assertEquals(merged, pulled)
    }

    @Test
    fun `keep both without merger fails closed`() = runBlocking {
        val engine = engine()
        engine.push(libraryV2, null)
        var applied: String? = null
        try {
            engine.resolveConflict(
                ConflictChoice.KEEP_BOTH, libraryV1,
                remoteRevision = null,
                applyRemote = { applied = it },
            )
            fail("keep-both without merger must fail closed")
        } catch (expected: SyncTransportException) {
            // expected
        }
        assertNull(applied)
        // Cloud still holds v2, untouched.
        var pulled: String? = null
        engine.pull(currentLocalJson = { "{}" }, apply = { pulled = it })
        assertEquals(libraryV2, pulled)
    }

    @Test
    fun `keep both with stale seen revision re-conflicts`() = runBlocking {
        val engine = engine()
        val first = engine.push(libraryV1, null) as SyncResult.Pushed
        now += 1_000
        engine.push(libraryV2, first.revision)
        var applied: String? = null
        val result = engine.resolveConflict(
            ConflictChoice.KEEP_BOTH, libraryV1,
            remoteRevision = first.revision,
            applyRemote = { applied = it },
            mergeKeepBoth = { _, _ -> libraryV1 },
        )
        assertTrue(result is SyncResult.Conflict)
        assertNull(applied)
    }

    @Test
    fun `erase must be proven`() = runBlocking {
        val engine = engine()
        engine.push(libraryV1, null)
        transport.eraseUnprovable = true
        try {
            engine.eraseCloud(expected = null)
            fail("unproven erase must throw")
        } catch (expected: SyncTransportException) {
            // expected
        }
        transport.eraseUnprovable = false
        engine.eraseCloud(expected = null)
        assertEquals(
            RemoteSnapshot.Empty,
            transport.fetchSnapshot(AccountId("acct-1"), "fake-access"),
        )
        assertNull(recovery.latest(AccountId("acct-1")))
    }

    @Test
    fun `settings potatoMode never reaches the cloud copy`() = runBlocking {
        val engine = engine()
        val withPotato = """{"version":10,"decks":[{"title":"Bio"}],""" +
            """"settings":{"potatoMode":true,"theme":"dark"}}"""
        engine.push(withPotato, null)
        var applied: String? = null
        engine.pull(currentLocalJson = { "{}" }, apply = { applied = it })
        assertEquals(
            """{"version":10,"decks":[{"title":"Bio"}],"settings":{"theme":"dark"}}""",
            applied,
        )
    }

    @Test
    fun `backup envelope push is refused before any request`() = runBlocking {
        try {
            engine().push(
                """{"kind":"knowly-backup","version":2,"state":{"decks":[]}}""",
                null,
            )
            fail("backup envelope push must be refused")
        } catch (expected: SyncGuardException) {
            assertTrue(GuardViolation.BACKUP_ENVELOPE in expected.violations)
        }
        assertEquals(0, transport.requestCount)
    }

    @Test
    fun `future version remote is refused on fetch and pull`() = runBlocking {
        val engine = engine()
        // Seed a plain future-version snapshot directly at the
        // transport (a newer Knowly wrote it); engine guards would
        // refuse to push it, and fetch must refuse to apply it.
        transport.flipManifest(
            AccountId("acct-1"),
            "{\"version\":11,\"decks\":[{\"id\":\"d1\"}]}",
            formatVersion = 1,
            expected = null,
            newRevision = Revision(now),
            accessToken = "fake-access",
        )
        val fetched = engine.fetchRemote()
        assertTrue(fetched is SyncEngine.RemoteFetch.Refused)
        var applied: String? = null
        val pulled = engine.pull(
            currentLocalJson = { "{\"decks\":[]}" },
            apply = { applied = it },
        )
        assertTrue(pulled is SyncResult.Refused)
        assertNull(applied)
    }
}
