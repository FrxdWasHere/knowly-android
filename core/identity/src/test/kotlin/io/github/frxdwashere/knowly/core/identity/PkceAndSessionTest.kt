package io.github.frxdwashere.knowly.core.identity

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PkceAndSessionTest {

    @Test
    fun `pkce challenge is s256 of verifier`() {
        // RFC 7636 appendix B test vector.
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challengeS256(verifier),
        )
        val generated = Pkce.newVerifier()
        assertEquals(64, generated.length)
        assertTrue(generated.all { it.isLetterOrDigit() || it in "-._~" })
    }

    private fun pendingStore(flow: AuthFlow = AuthFlow.CALLBACK): Pair<InMemoryPendingAuthStore, PendingAuth> {
        val store = InMemoryPendingAuthStore()
        val pending = PendingAuth(flow, Pkce.newVerifier(), Pkce.newState(), 1_000L)
        store.save(pending)
        return store to pending
    }

    @Test
    fun `valid callback link is accepted exactly once`() {
        val (store, pending) = pendingStore()
        val link = "knowly://auth/callback?code=abc123&state=${pending.state}"
        val first = AuthCallbackParser.parse(link, AuthFlow.CALLBACK, store, 2_000L)
        assertTrue(first is CallbackResult.Accepted)
        assertEquals(pending.verifier, (first as CallbackResult.Accepted).callback.verifier)
        val replay = AuthCallbackParser.parse(link, AuthFlow.CALLBACK, store, 2_000L)
        assertEquals(
            CallbackResult.Rejected(CallbackRejection.STATE_MISMATCH_OR_REUSED),
            replay,
        )
    }

    @Test
    fun `wrong flow expired and fragment token links are rejected`() {
        val (store, pending) = pendingStore(AuthFlow.RESET_PASSWORD)
        val wrongFlow = AuthCallbackParser.parse(
            "knowly://auth/reset-password?code=x&state=${pending.state}",
            AuthFlow.CALLBACK, store, 2_000L,
        )
        assertTrue(wrongFlow is CallbackResult.Rejected)

        val (store2, pending2) = pendingStore()
        val expired = AuthCallbackParser.parse(
            "knowly://auth/callback?code=x&state=${pending2.state}",
            AuthFlow.CALLBACK, store2, 1_000L + AuthCallbackParser.DEFAULT_TTL_MS + 1,
        )
        assertEquals(CallbackResult.Rejected(CallbackRejection.EXPIRED), expired)

        val (store3, pending3) = pendingStore()
        val fragment = AuthCallbackParser.parse(
            "knowly://auth/callback?code=x&state=${pending3.state}#access_token=leak",
            AuthFlow.CALLBACK, store3, 2_000L,
        )
        assertEquals(
            CallbackResult.Rejected(CallbackRejection.FRAGMENT_TOKEN_PRESENT),
            fragment,
        )
    }

    @Test
    fun `hostile state guess does not burn the legitimate flow`() {
        val (store, pending) = pendingStore()
        val hostile = AuthCallbackParser.parse(
            "knowly://auth/callback?code=evil&state=guessed",
            AuthFlow.CALLBACK, store, 2_000L,
        )
        assertTrue(hostile is CallbackResult.Rejected)
        val legit = AuthCallbackParser.parse(
            "knowly://auth/callback?code=real&state=${pending.state}",
            AuthFlow.CALLBACK, store, 2_000L,
        )
        assertTrue(legit is CallbackResult.Accepted)
    }

    @Test
    fun `real GoTrue code-only link is accepted and replay rejected`() {
        // GoTrue email PKCE redirects carry only ?code= — no state is
        // sent at signup/recover and none comes back. The pending
        // flow + verifier are the binding.
        val (store, pending) = pendingStore()
        val link = "knowly://auth/callback?code=abc123"
        val first = AuthCallbackParser.parse(link, AuthFlow.CALLBACK, store, 2_000L)
        assertTrue(first is CallbackResult.Accepted)
        assertEquals(pending.verifier, (first as CallbackResult.Accepted).callback.verifier)
        val replay = AuthCallbackParser.parse(link, AuthFlow.CALLBACK, store, 2_000L)
        assertEquals(
            CallbackResult.Rejected(CallbackRejection.STATE_MISMATCH_OR_REUSED),
            replay,
        )
    }

    @Test
    fun `code-only link with no pending flow is rejected`() {
        val store = InMemoryPendingAuthStore()
        val result = AuthCallbackParser.parse(
            "knowly://auth/callback?code=abc123", AuthFlow.CALLBACK, store, 2_000L,
        )
        assertEquals(
            CallbackResult.Rejected(CallbackRejection.STATE_MISMATCH_OR_REUSED),
            result,
        )
    }

    @Test
    fun `wrong-route link does not burn the pending flow`() {
        val (store, pending) = pendingStore(AuthFlow.RESET_PASSWORD)
        val wrongRoute = AuthCallbackParser.parse(
            "knowly://auth/callback?code=x", AuthFlow.RESET_PASSWORD, store, 2_000L,
        )
        assertEquals(
            CallbackResult.Rejected(CallbackRejection.WRONG_FLOW), wrongRoute,
        )
        val legit = AuthCallbackParser.parse(
            "knowly://auth/reset-password?code=real",
            AuthFlow.RESET_PASSWORD, store, 2_000L,
        )
        assertTrue(legit is CallbackResult.Accepted)
        assertEquals(
            pending.verifier, (legit as CallbackResult.Accepted).callback.verifier,
        )
    }

    @Test
    fun `pending flow survives an hours-later email click`() {
        val (store, _) = pendingStore()
        val twoHoursLater = 1_000L + 2 * 60 * 60_000
        val result = AuthCallbackParser.parse(
            "knowly://auth/callback?code=abc123",
            AuthFlow.CALLBACK, store, twoHoursLater,
        )
        assertTrue(result is CallbackResult.Accepted)
    }

    @Test
    fun `server error links are rejected in query and fragment shapes`() {
        val (store, _) = pendingStore()
        val queryError = AuthCallbackParser.parse(
            "knowly://auth/callback?error=access_denied" +
                "&error_code=otp_expired&error_description=expired&sb=",
            AuthFlow.CALLBACK, store, 2_000L,
        )
        assertEquals(
            CallbackResult.Rejected(CallbackRejection.SERVER_ERROR), queryError,
        )
        val fragmentError = AuthCallbackParser.parse(
            "knowly://auth/callback#error=access_denied" +
                "&error_code=otp_expired&sb=",
            AuthFlow.CALLBACK, store, 2_000L,
        )
        assertEquals(
            CallbackResult.Rejected(CallbackRejection.SERVER_ERROR), fragmentError,
        )
        // Neither error burned the pending flow.
        val legit = AuthCallbackParser.parse(
            "knowly://auth/callback?code=real", AuthFlow.CALLBACK, store, 2_000L,
        )
        assertTrue(legit is CallbackResult.Accepted)
    }

    private class TestKeyProvider : SessionKeyProvider {
        private var key: SecretKey? = null
        override fun key(): SecretKey {
            if (key == null) {
                key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            }
            return key!!
        }
        override fun destroy() {
            key = null
        }
    }

    private fun session() = Session(
        accountId = AccountId("account-1"),
        email = "learner@example.com",
        accessToken = "access-secret-value",
        refreshToken = "refresh-secret-value",
        expiresAtEpochMs = 9_999_999L,
        authenticatedAtEpochMs = 1_000L,
    )

    @Test
    fun `session codec round-trips and stores only ciphertext`() {
        val codec = AesGcmSessionCodec(TestKeyProvider())
        val store = InMemorySessionStore(codec)
        store.save(session())
        assertEquals(session(), store.load())
        val raw = String(store.rawBytesForTest()!!, Charsets.ISO_8859_1)
        assertFalse(raw.contains("refresh-secret-value"))
        assertFalse(raw.contains("access-secret-value"))
        assertFalse(raw.contains("learner@example.com"))
    }

    @Test
    fun `tampered ciphertext and wrong key fail as corrupt`() {
        val provider = TestKeyProvider()
        val codec = AesGcmSessionCodec(provider)
        val bytes = codec.encrypt(session())
        val tampered = bytes.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        try {
            codec.decrypt(tampered)
            fail("tamper must be detected")
        } catch (expected: SessionCorruptException) {
            // expected
        }
        provider.destroy() // simulates Keystore invalidation
        try {
            codec.decrypt(bytes)
            fail("invalidated key must fail cleanly")
        } catch (expected: SessionCorruptException) {
            // expected
        }
    }

    @Test
    fun `session toString is redacted`() {
        val text = session().toString()
        assertFalse(text.contains("refresh-secret-value"))
        assertFalse(text.contains("learner@example.com"))
    }
}
