package io.github.frxdwashere.knowly.core.sync

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Track J (2026-12-28): prune RPC contract pinned to web main
 * 1f31f7c — `prune_user_app_state_chunks(p_grace_seconds integer,
 * p_expected_user uuid, p_expected_updated_at timestamptz default
 * null)`, EXECUTE for `authenticated` only (migration
 * 20261217110000_unlimited_sync_chunks.sql). The live anon-probe
 * 404 PGRST202 is the expected anon view of that grant, not a
 * parameter-name mismatch; these tests pin the exact wire body so
 * a future rename breaks loudly here instead of live.
 */
class SyncPruneRpcTest {

    private val me = AccountId("00000000-0000-4000-8000-000000000001")
    private val config = CloudConfig(
        projectUrl = "https://example.supabase.co",
        publishableKey = "sb_publishable_testkey",
    )

    private class RecordingExecutor(
        private val respond: (HttpRequest) -> HttpResponse,
    ) : HttpExecutor {
        val requests = mutableListOf<HttpRequest>()
        override suspend fun execute(request: HttpRequest): HttpResponse {
            requests += request
            return respond(request)
        }
    }

    private fun transport(http: HttpExecutor) =
        SupabaseSyncTransport(config, FeatureGates.live(), http)

    @Test
    fun `routine prune sends exact verified parameter names`() = runBlocking {
        val http = RecordingExecutor { HttpResponse(200, "0") }
        transport(http).prune(me, "token")
        val request = http.requests.single()
        assertEquals("POST", request.method)
        assertTrue(
            request.url.endsWith("/rest/v1/rpc/prune_user_app_state_chunks"),
        )
        val body = Json.parseToJsonElement(request.body!!).jsonObject
        assertEquals(setOf("p_grace_seconds", "p_expected_user"), body.keys)
        // Web grace is 15 minutes (CHUNK_RECLAIM_GRACE_MS / 1000).
        assertEquals("900", body["p_grace_seconds"]!!.jsonPrimitive.content)
        assertEquals(me.value, body["p_expected_user"]!!.jsonPrimitive.content)
    }

    @Test
    fun `routine prune defers every failure silently like web`() = runBlocking {
        // 404 PGRST202 (anon-hidden / migration missing), 500, and a
        // transport-level IOException all defer to the next sync;
        // none may fail the sync that triggered the reclaim.
        for (status in listOf(404, 500)) {
            val http = RecordingExecutor {
                HttpResponse(status, """{"code":"PGRST202"}""")
            }
            transport(http).prune(me, "token") // must not throw
            assertEquals(1, http.requests.size)
        }
        val offline = RecordingExecutor { throw java.io.IOException("offline") }
        transport(offline).prune(me, "token") // must not throw
    }

    @Test
    fun `erase prune binds zero grace and expected revision`() = runBlocking {
        val http = RecordingExecutor { request ->
            when {
                request.url.contains("/rpc/prune_user_app_state_chunks") ->
                    HttpResponse(200, "3")
                request.method == "DELETE" -> HttpResponse(204, "")
                else -> HttpResponse(200, "[]") // absence re-read
            }
        }
        val erased = transport(http).eraseAll(
            me, Revision(1_700_000_000_000L), "token",
        )
        assertTrue(erased)
        val body = Json.parseToJsonElement(http.requests[0].body!!).jsonObject
        assertEquals(
            setOf("p_grace_seconds", "p_expected_user", "p_expected_updated_at"),
            body.keys,
        )
        assertEquals("0", body["p_grace_seconds"]!!.jsonPrimitive.content)
        assertEquals(me.value, body["p_expected_user"]!!.jsonPrimitive.content)
        assertEquals(
            "2023-11-14T22:13:20Z",
            body["p_expected_updated_at"]!!.jsonPrimitive.content,
        )
        assertEquals(listOf("POST", "DELETE", "GET"), http.requests.map { it.method })
    }

    @Test
    fun `erase prune 404 proves nothing and deletes nothing`() = runBlocking {
        val http = RecordingExecutor {
            HttpResponse(404, """{"code":"PGRST202"}""")
        }
        val erased = transport(http).eraseAll(
            me, Revision(1_700_000_000_000L), "token",
        )
        assertFalse(erased)
        // The user_app_state DELETE must never run behind a failed
        // prune — that would strand chunks with no manifest row.
        assertEquals(1, http.requests.size)
        assertEquals("POST", http.requests.single().method)
    }
}
