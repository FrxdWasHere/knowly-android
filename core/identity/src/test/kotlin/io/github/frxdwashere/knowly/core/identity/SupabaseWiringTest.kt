package io.github.frxdwashere.knowly.core.identity

import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Build-time public config, anonymous probe, pending-auth persistence, routing. */
class SupabaseWiringTest {

    private val valid = CloudConfig(
        projectUrl = "https://example.supabase.co",
        publishableKey = "sb_publishable_testkey",
    )

    private class RecordingHttp(
        var status: Int = 200,
        var fail: Boolean = false,
    ) : HttpExecutor {
        val requests = mutableListOf<HttpRequest>()
        override suspend fun execute(request: HttpRequest): HttpResponse {
            requests += request
            if (fail) throw java.io.IOException("boom https://example.supabase.co")
            return HttpResponse(status = status, body = """{"version":"x"}""")
        }
    }

    @Test
    fun `public config from build values fails closed`() {
        assertEquals(
            valid,
            CloudConfig.fromPublicClientValues(
                " https://example.supabase.co ",
                " sb_publishable_testkey ",
            ),
        )
        // Absent / blank / half config boots local-only.
        assertNull(CloudConfig.fromPublicClientValues(null, null))
        assertNull(CloudConfig.fromPublicClientValues("", ""))
        assertNull(CloudConfig.fromPublicClientValues("https://example.supabase.co", ""))
        assertNull(CloudConfig.fromPublicClientValues("", "sb_publishable_testkey"))
        assertNull(CloudConfig.fromPublicClientValues("  ", "  "))
        // Privileged or malformed values are rejected, never wired in.
        assertNull(
            CloudConfig.fromPublicClientValues(
                "https://example.supabase.co", "sb_secret_nope",
            ),
        )
        assertNull(
            CloudConfig.fromPublicClientValues(
                "http://example.supabase.co", "sb_publishable_testkey",
            ),
        )
        assertNull(
            CloudConfig.fromPublicClientValues(
                "https://example.supabase.co", "not-a-key",
            ),
        )
    }

    @Test
    fun `config rejects path urls whitespace keys and privileged jwts`() {
        // A pasted endpoint path would break every appended call.
        assertNull(
            CloudConfig.fromPublicClientValues(
                "https://example.supabase.co/auth/v1", "sb_publishable_testkey",
            ),
        )
        assertEquals(
            valid.copy(projectUrl = "https://example.supabase.co/"),
            CloudConfig.fromPublicClientValues(
                "https://example.supabase.co/", "sb_publishable_testkey",
            ),
        )
        assertNull(
            CloudConfig.fromPublicClientValues(
                "https://example.supabase.co", "sb_publishable_test key",
            ),
        )
        // Legacy JWT keys (unpadded base64url): anon accepted,
        // service_role rejected at any segment length.
        assertTrue(
            CloudConfig.fromPublicClientValues(
                "https://example.supabase.co", "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiIsImlzcyI6InN1cGFiYXNlIn0.fakesig",
            ) != null,
        )
        assertNull(
            CloudConfig.fromPublicClientValues(
                "https://example.supabase.co", "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoic2VydmljZV9yb2xlIiwiaXNzIjoic3VwYWJhc2UifQ.fakesig",
            ),
        )
    }

    @Test
    fun `live transport request shapes carry pkce and redirects`() = runBlocking {
        val http = RecordingHttp(status = 200)
        val gates = FeatureGates(
            enabled = setOf(CloudFeature.ACCOUNT),
            evidence = mapOf(
                CloudFeature.ACCOUNT to GateEvidence(
                    CloudFeature.ACCOUNT, "test", "test", 1L,
                ),
            ),
        )
        val transport = SupabaseAuthTransport(valid, gates, http)
        transport.signUp(
            "learner@example.com", "password-123", "challenge-x",
            AuthRedirects.CALLBACK,
        )
        transport.resendConfirmation(
            "learner@example.com", "challenge-y", AuthRedirects.CALLBACK,
        )
        transport.requestPasswordReset(
            "learner@example.com", "challenge-z", AuthRedirects.RESET_PASSWORD,
        )
        val (signUp, resend, reset) = http.requests
        assertTrue(signUp.url.startsWith("https://example.supabase.co/auth/v1/signup?"))
        assertTrue(signUp.url.contains("redirect_to=knowly%3A%2F%2Fauth%2Fcallback"))
        assertTrue(signUp.body!!.contains("\"code_challenge\":\"challenge-x\""))
        assertTrue(signUp.body!!.contains("\"code_challenge_method\":\"s256\""))
        // Resend must return to the app as a PKCE code too, not fall
        // back to the Site URL / implicit fragment.
        assertTrue(resend.url.startsWith("https://example.supabase.co/auth/v1/resend?"))
        assertTrue(resend.url.contains("redirect_to=knowly%3A%2F%2Fauth%2Fcallback"))
        assertTrue(resend.body!!.contains("\"code_challenge\":\"challenge-y\""))
        assertTrue(reset.url.startsWith("https://example.supabase.co/auth/v1/recover?"))
        assertTrue(
            reset.url.contains("redirect_to=knowly%3A%2F%2Fauth%2Freset-password"),
        )
        assertTrue(reset.body!!.contains("\"code_challenge\":\"challenge-z\""))
        // Every request carries only the publishable key as apikey.
        assertTrue(http.requests.all { it.headers["apikey"] == "sb_publishable_testkey" })
    }

    @Test
    fun `probe without config makes zero requests`() = runBlocking {
        val http = RecordingHttp()
        assertEquals(
            AuthProbeResult.NotConfigured,
            SupabaseAuthProbe(null, http).probe(),
        )
        assertEquals(
            AuthProbeResult.NotConfigured,
            SupabaseAuthProbe(CloudConfig("", ""), http).probe(),
        )
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun `probe hits auth health anonymously and leaks nothing`() = runBlocking {
        val http = RecordingHttp(status = 200)
        val result = SupabaseAuthProbe(valid, http).probe()
        assertEquals(AuthProbeResult.Reachable(200), result)
        assertTrue((result as AuthProbeResult.Reachable).healthy)
        val request = http.requests.single()
        assertEquals("GET", request.method)
        assertEquals("https://example.supabase.co/auth/v1/health", request.url)
        assertEquals("sb_publishable_testkey", request.headers["apikey"])
        assertEquals(null, request.body)
        // Result is log-safe: no key, no body.
        assertFalse(result.toString().contains("sb_publishable"))
        assertFalse(result.toString().contains("version"))
    }

    @Test
    fun `probe failure reports class name only`() = runBlocking {
        val http = RecordingHttp(fail = true)
        val result = SupabaseAuthProbe(valid, http).probe()
        assertEquals(AuthProbeResult.Unreachable("IOException"), result)
        assertFalse(result.toString().contains("supabase.co"))
    }

    private class TestKeyProvider : SessionKeyProvider {
        private val key: SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun key(): SecretKey = key
        override fun destroy() = Unit
    }

    @Test
    fun `pending auth survives process death encrypted and consumes once`() {
        val dir = Files.createTempDirectory("pending-auth").toFile()
        val file = File(dir, "pending-auth.bin")
        val keyProvider = TestKeyProvider()
        val pending = PendingAuth(
            AuthFlow.RESET_PASSWORD, Pkce.newVerifier(), Pkce.newState(), 42L,
        )
        FilePendingAuthStore(file, keyProvider).save(pending)
        // Ciphertext only on disk: verifier/state never appear raw.
        val raw = String(file.readBytes(), Charsets.ISO_8859_1)
        assertFalse(raw.contains(pending.verifier))
        assertFalse(raw.contains(pending.state))

        // A fresh store instance (process death) still consumes it.
        val reopened = FilePendingAuthStore(file, keyProvider)
        assertNull(reopened.consume("hostile-guess"))
        assertTrue(file.exists()) // mismatch does not burn the flow
        assertEquals(pending, reopened.consume(pending.state))
        assertFalse(file.exists())
        assertNull(reopened.consume(pending.state)) // replay finds nothing
        dir.deleteRecursively()
    }

    @Test
    fun `corrupt pending auth is cleared not fatal`() {
        val dir = Files.createTempDirectory("pending-auth-corrupt").toFile()
        val file = File(dir, "pending-auth.bin")
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        val store = FilePendingAuthStore(file, TestKeyProvider())
        assertNull(store.consume("anything"))
        assertFalse(file.exists())
        dir.deleteRecursively()
    }

    @Test
    fun `deep link router classifies only auth routes`() {
        assertEquals(
            AuthFlow.CALLBACK,
            AuthDeepLinkRouter.flowFor("knowly://auth/callback?code=x&state=y"),
        )
        assertEquals(
            AuthFlow.RESET_PASSWORD,
            AuthDeepLinkRouter.flowFor("knowly://auth/reset-password?code=x&state=y"),
        )
        assertNull(AuthDeepLinkRouter.flowFor("knowly://auth/other?code=x"))
        assertNull(AuthDeepLinkRouter.flowFor("knowly://deck/123"))
        assertNull(AuthDeepLinkRouter.flowFor("https://evil.example/auth/callbackx"))
        assertNull(AuthDeepLinkRouter.flowFor(null))
        assertNull(AuthDeepLinkRouter.flowFor(""))
        assertNull(AuthDeepLinkRouter.flowFor("not a link"))
    }
}
