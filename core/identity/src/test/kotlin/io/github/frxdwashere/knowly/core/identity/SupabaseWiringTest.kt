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
