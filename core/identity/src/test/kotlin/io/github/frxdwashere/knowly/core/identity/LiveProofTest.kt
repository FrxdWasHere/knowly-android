package io.github.frxdwashere.knowly.core.identity

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveProofTest {

    private val config = CloudConfig(
        projectUrl = "https://example.supabase.co",
        publishableKey = "sb_publishable_testkey",
    )

    private fun session(id: String, token: String) = Session(
        accountId = AccountId(id),
        email = "$id@example.com",
        accessToken = token,
        refreshToken = "refresh-$token",
        expiresAtEpochMs = Long.MAX_VALUE / 2,
        authenticatedAtEpochMs = 0L,
    )

    private val owner = session("owner-1", "owner-token")
    private val stranger = session("stranger-2", "stranger-token")

    /** Routes by path + bearer token; records every request. */
    private class FakeBackend(
        var ownerRowPresent: Boolean = true,
        var anonExposed: Boolean = false,
        var strangerExposed: Boolean = false,
        var sessionIdOverride: String? = null,
        var anonStatus: Int = 200,
    ) : HttpExecutor {
        val requests = mutableListOf<HttpRequest>()

        override suspend fun execute(request: HttpRequest): HttpResponse {
            requests += request
            assertEquals("proof must be read-only", "GET", request.method)
            val auth = request.headers["Authorization"].orEmpty()
            val url = request.url
            return when {
                url.endsWith("/auth/v1/health") ->
                    HttpResponse(200, """{"version":"x"}""")
                url.endsWith("/auth/v1/user") -> {
                    val id = sessionIdOverride ?: when {
                        auth.contains("owner-token") -> "owner-1"
                        auth.contains("stranger-token") -> "stranger-2"
                        else -> "nobody"
                    }
                    HttpResponse(200, """{"id":"$id","email":"x@example.com"}""")
                }
                url.contains("/rest/v1/user_app_state") -> when {
                    auth.contains("owner-token") -> HttpResponse(
                        200,
                        if (ownerRowPresent) """[{"user_id":"owner-1"}]""" else "[]",
                    )
                    auth.contains("stranger-token") -> HttpResponse(
                        200,
                        if (strangerExposed) """[{"user_id":"owner-1"}]""" else "[]",
                    )
                    anonStatus != 200 -> HttpResponse(anonStatus, "{}")
                    else -> HttpResponse(
                        200,
                        if (anonExposed) """[{"user_id":"owner-1"}]""" else "[]",
                    )
                }
                else -> HttpResponse(404, "{}")
            }
        }
    }

    private fun runner(backend: FakeBackend, cfg: CloudConfig? = config) =
        LiveProofRunner(cfg, FeatureGates.closed(), backend) { 1_700_000_000_000L }

    private fun LiveProofReport.step(id: String): LiveProofStep =
        steps.single { it.id == id }

    @Test
    fun `no config means fail step and zero requests`() = runBlocking {
        val backend = FakeBackend()
        val report = runner(backend, cfg = null).run(owner, stranger)
        assertTrue(backend.requests.isEmpty())
        assertEquals(LiveProofOutcome.FAIL, report.step("config").outcome)
        assertEquals("config_missing", report.firstFailureCode)
        assertFalse(report.diagnostics.configPresent)
        assertTrue(
            report.steps.drop(1).all { it.outcome == LiveProofOutcome.SKIPPED },
        )
    }

    @Test
    fun `seeded owner row makes anon and stranger empty a pass`() = runBlocking {
        val backend = FakeBackend(ownerRowPresent = true)
        val report = runner(backend).run(owner, stranger)
        assertEquals(LiveProofOutcome.PASS, report.step("auth_health").outcome)
        assertEquals("session_proven", report.step("session_proof").detail)
        assertEquals("owner_row_present", report.step("owner_sync_read").detail)
        assertEquals(
            "anon_empty_owner_row_known", report.step("anon_sync_read").detail,
        )
        assertEquals(LiveProofOutcome.PASS, report.step("anon_sync_read").outcome)
        assertEquals(
            "stranger_empty_owner_row_known",
            report.step("stranger_sync_read").detail,
        )
        assertFalse(report.anyFail)
        assertNull(report.firstFailureCode)
        // Diagnostics stay honest: login proof opens no data gate.
        assertTrue(report.diagnostics.configPresent)
        assertFalse(report.diagnostics.syncGateOpen)
        assertFalse(report.diagnostics.socialGateOpen)
        assertFalse(report.diagnostics.realtimeGateOpen)
        assertTrue(report.diagnostics.signedIn)
    }

    @Test
    fun `unseeded empty reads are inconclusive, never pass`() = runBlocking {
        val backend = FakeBackend(ownerRowPresent = false)
        val report = runner(backend).run(owner, stranger)
        assertEquals("owner_row_absent", report.step("owner_sync_read").detail)
        assertEquals(
            LiveProofOutcome.INCONCLUSIVE, report.step("anon_sync_read").outcome,
        )
        assertEquals("anon_empty_unseeded", report.step("anon_sync_read").detail)
        assertEquals(
            LiveProofOutcome.INCONCLUSIVE,
            report.step("stranger_sync_read").outcome,
        )
        assertFalse(report.anyFail)
    }

    @Test
    fun `anonymous exposure is a hard fail`() = runBlocking {
        val backend = FakeBackend(anonExposed = true)
        val report = runner(backend).run(owner, stranger)
        assertEquals(LiveProofOutcome.FAIL, report.step("anon_sync_read").outcome)
        assertEquals("anon_exposed", report.firstFailureCode)
    }

    @Test
    fun `stranger exposure is a hard fail`() = runBlocking {
        val backend = FakeBackend(strangerExposed = true)
        val report = runner(backend).run(owner, stranger)
        assertEquals(
            LiveProofOutcome.FAIL, report.step("stranger_sync_read").outcome,
        )
        assertEquals("stranger_exposed", report.step("stranger_sync_read").detail)
    }

    @Test
    fun `denied anonymous reads pass without a seeded row`() = runBlocking {
        val backend = FakeBackend(ownerRowPresent = false, anonStatus = 401)
        val report = runner(backend).run(owner, stranger = null)
        assertEquals(LiveProofOutcome.PASS, report.step("anon_sync_read").outcome)
        assertEquals("anon_denied", report.step("anon_sync_read").detail)
        // No stranger session supplied (the in-app case): skipped, not faked.
        assertEquals(
            LiveProofOutcome.SKIPPED, report.step("stranger_sync_read").outcome,
        )
        assertEquals(
            "no_stranger_session", report.step("stranger_sync_read").detail,
        )
    }

    @Test
    fun `session identity mismatch fails`() = runBlocking {
        val backend = FakeBackend(sessionIdOverride = "someone-else")
        val report = runner(backend).run(owner, stranger)
        assertEquals(LiveProofOutcome.FAIL, report.step("session_proof").outcome)
        assertEquals("identity_mismatch", report.step("session_proof").detail)
    }

    @Test
    fun `signed out skips session steps but still probes anonymously`() =
        runBlocking {
            val backend = FakeBackend()
            val report = runner(backend).run(owner = null)
            assertEquals(
                LiveProofOutcome.SKIPPED, report.step("session_proof").outcome,
            )
            assertEquals(
                LiveProofOutcome.SKIPPED, report.step("owner_sync_read").outcome,
            )
            assertEquals(LiveProofOutcome.PASS, report.step("auth_health").outcome)
            assertFalse(report.diagnostics.signedIn)
            // Anonymous requests carry only the publishable key.
            assertTrue(
                backend.requests.all {
                    it.headers["Authorization"] == "Bearer sb_publishable_testkey"
                },
            )
        }

    @Test
    fun `summary lines carry no secrets or identifiers`() = runBlocking {
        val backend = FakeBackend()
        val report = runner(backend).run(owner, stranger)
        val summary = report.summaryLines().joinToString("\n")
        for (secret in listOf(
            "sb_publishable_testkey",
            "owner-token",
            "stranger-token",
            "refresh-owner-token",
            "owner-1",
            "stranger-2",
            "example.com",
            "supabase.co",
        )) {
            assertFalse("summary leaked $secret", summary.contains(secret))
        }
        assertTrue(summary.contains("configPresent=true"))
        assertTrue(summary.contains("syncGateOpen=false"))
    }
}
