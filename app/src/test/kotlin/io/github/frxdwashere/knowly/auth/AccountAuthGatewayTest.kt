package io.github.frxdwashere.knowly.auth

import io.github.frxdwashere.knowly.core.identity.AesGcmSessionCodec
import io.github.frxdwashere.knowly.core.identity.AuthException
import io.github.frxdwashere.knowly.core.identity.AuthFailure
import io.github.frxdwashere.knowly.core.identity.AuthProbeResult
import io.github.frxdwashere.knowly.core.identity.AuthState
import io.github.frxdwashere.knowly.core.identity.CallbackResult
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.FakeAuthTransport
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.LiveProofOutcome
import io.github.frxdwashere.knowly.core.identity.InMemoryPendingAuthStore
import io.github.frxdwashere.knowly.core.identity.InMemorySessionStore
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.SessionKeyProvider
import io.github.frxdwashere.knowly.core.sync.SyncBlocker
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AccountAuthGatewayTest {

    private class TestKeyProvider : SessionKeyProvider {
        private val key: SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun key(): SecretKey = key
        override fun destroy() = Unit
    }

    private class RecordingHttp : HttpExecutor {
        val requests = mutableListOf<HttpRequest>()
        override suspend fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return HttpResponse(status = 200, body = "{}")
        }
    }

    private val config = CloudConfig(
        projectUrl = "https://example.supabase.co",
        publishableKey = "sb_publishable_testkey",
    )

    private fun gateway(
        config: CloudConfig?,
        fake: FakeAuthTransport?,
        http: RecordingHttp = RecordingHttp(),
    ) = AccountAuthGateway.forTest(
        config = config,
        transport = fake,
        sessionStore = InMemorySessionStore(AesGcmSessionCodec(TestKeyProvider())),
        pendingAuthStore = InMemoryPendingAuthStore(),
        http = http,
    )

    @Test
    fun `absent config is fail-closed with zero requests`() = runBlocking {
        val http = RecordingHttp()
        val gateway = gateway(config = null, fake = null, http = http)
        assertFalse(gateway.isConfigured)
        assertEquals(AuthState.SignedOut, gateway.state.value)
        assertFalse(gateway.beginAccountFlow(ProfileKind.LOCAL))
        assertEquals(AuthProbeResult.NotConfigured, gateway.probeAuthEndpoint())
        try {
            gateway.signIn("learner@example.com", "password-123")
            fail("unconfigured sign-in must be gated")
        } catch (expected: AuthException) {
            assertEquals(AuthFailure.GATE_CLOSED, expected.failure)
        }
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun `gates removed - every feature live with config, closed without`() {
        // Owner ruling 2026-12-27 ("Remove gates").
        val open = AccountAuthGateway.liveGates(config)
        for (feature in CloudFeature.entries) {
            assertTrue("$feature must be live", open.isOpen(feature))
        }
        val closed = AccountAuthGateway.liveGates(null)
        for (feature in CloudFeature.entries) {
            assertFalse("$feature must stay closed", closed.isOpen(feature))
        }
    }

    @Test
    fun `live social and sync wiring constructable only with config`() {
        val http = RecordingHttp()
        val gateway = gateway(config, FakeAuthTransport(), http)
        assertTrue(gateway.socialRepository() != null)
        assertTrue(gateway.streakRaceRepository() != null)
        assertTrue(gateway.syncEngine() != null)
        assertTrue(gateway.syncCoordinator(appVersion = "test") != null)
        // Construction alone makes no network request.
        assertTrue(http.requests.isEmpty())
        val closed = gateway(config = null, fake = null, http = RecordingHttp())
        assertEquals(null, closed.socialRepository())
        assertEquals(null, closed.streakRaceRepository())
        assertEquals(null, closed.syncEngine())
        assertEquals(null, closed.syncCoordinator(appVersion = "test"))
    }

    @Test
    fun `demo can never begin the account flow`() = runBlocking {
        val fake = FakeAuthTransport()
        val gateway = gateway(config, fake)
        assertTrue(gateway.isConfigured)
        assertFalse(gateway.beginAccountFlow(ProfileKind.DEMO))
        try {
            gateway.signIn("learner@example.com", "password-123")
            fail("demo sign-in must be gated")
        } catch (expected: Exception) {
            // GateClosedException from the repository policy.
            assertTrue(expected.javaClass.simpleName.contains("GateClosed"))
        }
        assertEquals(0, fake.requestCount)
    }

    @Test
    fun `local user can sign in through the gateway`() = runBlocking {
        val fake = FakeAuthTransport(confirmationRequired = false)
        val gateway = gateway(config, fake)
        assertTrue(gateway.beginAccountFlow(ProfileKind.LOCAL))
        gateway.signUp("learner@example.com", "password-123", "password-123")
        assertTrue(gateway.state.value is AuthState.SignedIn)
        gateway.signOut()
        assertEquals(AuthState.SignedOut, gateway.state.value)
        gateway.beginAccountFlow(ProfileKind.LOCAL)
        gateway.signIn("learner@example.com", "password-123")
        assertTrue(gateway.state.value is AuthState.SignedIn)
        assertEquals("learner@example.com", gateway.currentSession?.email)
    }

    @Test
    fun `deep links route by flow and hostile links change nothing`() = runBlocking {
        val fake = FakeAuthTransport()
        val gateway = gateway(config, fake)
        // Non-auth links are not ours.
        assertNull(gateway.handleDeepLink("knowly://deck/123"))
        assertNull(gateway.handleDeepLink(null))
        // Auth link before beginAccountFlow is refused, zero requests.
        try {
            gateway.handleDeepLink("knowly://auth/callback?code=x&state=y")
            fail("auth link without account flow must be gated")
        } catch (expected: AuthException) {
            assertEquals(AuthFailure.GATE_CLOSED, expected.failure)
        }
        assertEquals(0, fake.requestCount)
        // Inside the flow, a hostile state is rejected without a session.
        gateway.beginAccountFlow(ProfileKind.LOCAL)
        val rejected = gateway.handleDeepLink(
            "knowly://auth/reset-password?code=x&state=guessed",
        )
        assertTrue(rejected is CallbackResult.Rejected)
        assertEquals(AuthState.SignedOut, gateway.state.value)
    }

    @Test
    fun `change password is gated unconfigured and works signed in`() =
        runBlocking {
            val closed = gateway(config = null, fake = null)
            try {
                closed.changePassword("new-password-123", "new-password-123")
                fail("unconfigured changePassword must be gated")
            } catch (expected: AuthException) {
                assertEquals(AuthFailure.GATE_CLOSED, expected.failure)
            }
            val fake = FakeAuthTransport(confirmationRequired = false)
            val gateway = gateway(config, fake)
            gateway.beginAccountFlow(ProfileKind.LOCAL)
            gateway.signUp("learner@example.com", "password-123", "password-123")
            assertTrue(gateway.state.value is AuthState.SignedIn)
            gateway.changePassword("new-password-123", "new-password-123")
        }

    @Test
    fun `probe through gateway is anonymous`() = runBlocking {
        val http = RecordingHttp()
        val gateway = gateway(config, FakeAuthTransport(), http)
        assertEquals(AuthProbeResult.Reachable(200), gateway.probeAuthEndpoint())
        assertEquals(
            "https://example.supabase.co/auth/v1/health",
            http.requests.single().url,
        )
    }

    @Test
    fun `diagnostics are boolean-only and every gate reports live`() =
        runBlocking {
            val http = RecordingHttp()
            val gateway = gateway(config, FakeAuthTransport(), http)
            val diagnostics = gateway.diagnostics()
            assertTrue(diagnostics.configPresent)
            assertTrue(diagnostics.configValid)
            assertTrue(diagnostics.accountGateOpen)
            assertTrue(diagnostics.syncGateOpen)
            assertTrue(diagnostics.socialGateOpen)
            assertTrue(diagnostics.realtimeGateOpen)
            assertFalse(diagnostics.signedIn)
            assertFalse(
                diagnostics.summaryLine().contains("sb_publishable_testkey"),
            )
            val readiness = gateway.syncReadiness()
            // Gates removed: only profile/session block sync now.
            assertFalse(readiness.ready)
            assertFalse(SyncBlocker.MISSING_EVIDENCE in readiness.blockers)
            assertFalse(SyncBlocker.FEATURE_DISABLED in readiness.blockers)
            assertTrue(readiness.featureEnabled)
            assertTrue(readiness.evidenceRecorded)
            // Diagnostics/readiness make no network requests.
            assertTrue(http.requests.isEmpty())

            val closedHttp = RecordingHttp()
            val closed = gateway(config = null, fake = null, http = closedHttp)
            assertFalse(closed.diagnostics().configPresent)
            val proof = closed.runLiveProof()
            assertEquals(LiveProofOutcome.FAIL, proof.steps.first().outcome)
            assertEquals("config_missing", proof.firstFailureCode)
            assertTrue(closedHttp.requests.isEmpty())
        }
}
