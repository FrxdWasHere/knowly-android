package io.github.frxdwashere.knowly.core.identity

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class IdentityRepositoryTest {

    private class TestKeyProvider : SessionKeyProvider {
        private val key: SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun key(): SecretKey = key
        override fun destroy() = Unit
    }

    private var now = 1_700_000_000_000L
    private val fake = FakeAuthTransport(clock = { now })
    private val store = InMemorySessionStore(AesGcmSessionCodec(TestKeyProvider()))
    private var profile = ProfileKind.ACCOUNT

    private fun repository(
        gates: FeatureGates = FeatureGates.closed(),
        config: CloudConfig? = null,
        allowFake: Boolean = true,
        pendingAuthStore: PendingAuthStore = InMemoryPendingAuthStore(),
    ) = IdentityRepository(
        transport = fake,
        sessionStore = store,
        pendingAuthStore = pendingAuthStore,
        gates = gates,
        config = config,
        profileProvider = { profile },
        clock = { now },
        allowFakeTransportWithoutEvidence = allowFake,
    )

    private suspend fun signedInRepository(): IdentityRepository {
        val repo = repository()
        repo.signUp("learner@example.com", "password-123", "password-123")
        assertTrue(repo.state.value is AuthState.AwaitingConfirmation)
        fake.confirmEmail("learner@example.com")
        repo.signIn("learner@example.com", "password-123")
        assertTrue(repo.state.value is AuthState.SignedIn)
        return repo
    }

    @Test
    fun `demo profile records zero transport requests`() = runBlocking {
        profile = ProfileKind.DEMO
        val repo = repository()
        try {
            repo.signIn("learner@example.com", "password-123")
            fail("demo sign-in must be gated")
        } catch (expected: GateClosedException) {
            assertEquals(listOf(DenyReason.DEMO_PROFILE), expected.reasons)
        }
        assertEquals(0, fake.requestCount)
    }

    @Test
    fun `live wiring without evidence records zero requests`() = runBlocking {
        val repo = repository(allowFake = false)
        try {
            repo.signIn("learner@example.com", "password-123")
            fail("closed gate must deny")
        } catch (expected: GateClosedException) {
            assertTrue(DenyReason.MISSING_EVIDENCE in expected.reasons)
        }
        assertEquals(0, fake.requestCount)
    }

    @Test
    fun `enumeration-safe sign-in failures`() = runBlocking {
        val repo = repository()
        repo.signUp("learner@example.com", "password-123", "password-123")
        // Unconfirmed, wrong password, unknown email: identical failure.
        for ((email, password) in listOf(
            "learner@example.com" to "password-123",
            "learner@example.com" to "wrong-password",
            "nobody@example.com" to "password-123",
        )) {
            try {
                repo.signIn(email, password)
                fail("sign-in must fail for $email")
            } catch (e: AuthException) {
                assertEquals(AuthFailure.INVALID_CREDENTIALS_OR_UNCONFIRMED, e.failure)
            }
        }
    }

    @Test
    fun `refresh rotates and reuse revokes the family`() = runBlocking {
        val repo = signedInRepository()
        val first = repo.currentSession!!
        now += 2 * 60 * 60_000 // access token expired
        val refreshed = repo.refreshIfNeeded()
        assertTrue(refreshed.refreshToken != first.refreshToken)
        // Replaying the rotated token revokes everything.
        try {
            fake.refresh(first.refreshToken)
            fail("reuse must be detected")
        } catch (e: AuthException) {
            assertEquals(AuthFailure.SESSION_EXPIRED, e.failure)
        }
        try {
            repo.refreshIfNeeded(force = true)
            fail("revoked family must end cloud work")
        } catch (e: AuthException) {
            assertEquals(AuthFailure.SESSION_EXPIRED, e.failure)
        }
        assertTrue(repo.state.value is AuthState.ReauthRequired)
        assertNull(store.load())
    }

    @Test
    fun `sign-out clears local session even when network fails`() = runBlocking {
        val repo = signedInRepository()
        fake.failNextWithNetwork = true
        try {
            repo.signOut()
            fail("network failure should surface")
        } catch (e: AuthException) {
            assertEquals(AuthFailure.NETWORK, e.failure)
        }
        assertEquals(AuthState.SignedOut, repo.state.value)
        assertNull(store.load())
    }

    @Test
    fun `deletion requires recent auth phrase and server proof`() = runBlocking {
        val repo = signedInRepository()
        try {
            repo.deleteAccount("delete") // wrong phrase (case-sensitive)
            fail("phrase must match")
        } catch (e: AuthException) {
            assertEquals(AuthFailure.CONFIRMATION_MISMATCH, e.failure)
        }
        fake.deleteRpcPresent = false
        try {
            repo.deleteAccount(IdentityRepository.DELETE_CONFIRMATION_PHRASE)
            fail("missing RPC must not fake success")
        } catch (e: AuthException) {
            assertEquals(AuthFailure.DELETION_UNPROVEN, e.failure)
        }
        assertTrue("session intact after unproven deletion",
            repo.state.value is AuthState.SignedIn)

        fake.deleteRpcPresent = true
        repo.deleteAccount(IdentityRepository.DELETE_CONFIRMATION_PHRASE)
        assertEquals(AuthState.SignedOut, repo.state.value)
        assertNull(store.load())
    }

    @Test
    fun `stale auth cannot delete or change password`() = runBlocking {
        val repo = signedInRepository()
        now += 11 * 60_000 // beyond recent-auth window
        try {
            repo.deleteAccount(IdentityRepository.DELETE_CONFIRMATION_PHRASE)
            fail("stale auth must re-prove")
        } catch (e: AuthException) {
            assertEquals(AuthFailure.REAUTH_REQUIRED, e.failure)
        }
        try {
            repo.changePassword("new-password-123", "new-password-123")
            fail("stale auth must re-prove")
        } catch (e: AuthException) {
            assertEquals(AuthFailure.REAUTH_REQUIRED, e.failure)
        }
    }

    @Test
    fun `account switch clears previous session`() = runBlocking {
        val repo = signedInRepository()
        val firstAccount = repo.currentSession!!.accountId
        fake.confirmationRequired = false
        repo.signUp("second@example.com", "password-456", "password-456")
        repo.switchAccount("second@example.com", "password-456")
        assertTrue(repo.currentSession!!.accountId != firstAccount)
        assertEquals("second@example.com", repo.currentSession!!.email)
    }

    @Test
    fun `confirmation deep link completes sign-up end to end`() = runBlocking {
        val repo = repository()
        repo.signUp("learner@example.com", "password-123", "password-123")
        assertTrue(repo.state.value is AuthState.AwaitingConfirmation)
        // The email link GoTrue actually sends back: code only.
        val code = fake.issueCode("learner@example.com")
        val result = repo.handleAuthLink(
            "knowly://auth/callback?code=$code", AuthFlow.CALLBACK,
        )
        assertTrue(result is CallbackResult.Accepted)
        assertTrue(repo.state.value is AuthState.SignedIn)
        assertEquals("learner@example.com", repo.currentSession?.email)
    }

    @Test
    fun `resend creates a completable pending flow`() = runBlocking {
        val repo = repository()
        repo.signUp("learner@example.com", "password-123", "password-123")
        repo.resendConfirmation("learner@example.com")
        val code = fake.issueCode("learner@example.com")
        val result = repo.handleAuthLink(
            "knowly://auth/callback?code=$code", AuthFlow.CALLBACK,
        )
        assertTrue(result is CallbackResult.Accepted)
        assertTrue(repo.state.value is AuthState.SignedIn)
    }

    @Test
    fun `sign-up network failure keeps pending flow for the sent email`() =
        runBlocking {
            val pending = InMemoryPendingAuthStore()
            val repo = repository(pendingAuthStore = pending)
            fake.failNextWithNetwork = true
            try {
                repo.signUp("learner@example.com", "password-123", "password-123")
                fail("network failure should surface")
            } catch (e: AuthException) {
                assertEquals(AuthFailure.NETWORK, e.failure)
            }
            // The confirmation email may already be in flight; its
            // link must still find the pending verifier.
            assertTrue(
                pending.consumeForFlow(AuthFlow.CALLBACK, null) != null,
            )
        }

    @Test
    fun `corrupt stored session restores to reauth not crash`() {
        val corruptStore = object : SessionStore {
            override fun load(): Session = throw SessionCorruptException("bad")
            override fun save(session: Session) = Unit
            override fun clear() = Unit
        }
        val repo = IdentityRepository(
            transport = fake,
            sessionStore = corruptStore,
            pendingAuthStore = InMemoryPendingAuthStore(),
            gates = FeatureGates.closed(),
            config = null,
            profileProvider = { ProfileKind.ACCOUNT },
            allowFakeTransportWithoutEvidence = true,
        )
        repo.restore()
        assertEquals(
            AuthState.ReauthRequired(ReauthReason.CORRUPT_STORE),
            repo.state.value,
        )
    }
}
