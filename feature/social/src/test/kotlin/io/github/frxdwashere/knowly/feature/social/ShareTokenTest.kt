package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ShareTokenTest {

    // 43-char base64url token, the web share_token shape.
    private val token = "a".repeat(43)

    @Test
    fun `parses bare token slug web url and deep link`() {
        assertEquals(token, ShareTokenParser.parse(token))
        assertEquals(token, ShareTokenParser.parse("  $token  "))
        assertEquals("bio-review-10", ShareTokenParser.parse("bio-review-10"))
        assertEquals(
            token,
            ShareTokenParser.parse(
                "https://sols-knowly.vercel.app/share/$token",
            ),
        )
        assertEquals(
            "bio-review-10",
            ShareTokenParser.parse(
                "https://sols-knowly.vercel.app/share/bio-review-10?x=1#top",
            ),
        )
        assertEquals(token, ShareTokenParser.parse("knowly://share/$token"))
        assertEquals(
            "bio-review-10",
            ShareTokenParser.parse("knowly://share/bio-review-10/"),
        )
    }

    @Test
    fun `rejects auth links and junk`() {
        assertNull(ShareTokenParser.parse(null))
        assertNull(ShareTokenParser.parse(""))
        assertNull(ShareTokenParser.parse("knowly://auth/callback?code=x"))
        assertNull(ShareTokenParser.parse("https://example.com/decks/$token"))
        assertNull(ShareTokenParser.parse("not a link!!"))
        assertNull(ShareTokenParser.parse("ab")) // slug too short
        assertNull(ShareTokenParser.parse("-leading-hyphen"))
    }

    @Test
    fun `rpc payload parses preview and rejects mismatched type`() {
        val body = """
            {"title":"Biology 10","resourceType":"deck","payload":{
              "resourceType":"deck","subject":"Biology",
              "questions":[{"id":"q1"},{"id":"q2"},{"id":"q3"}]}}
        """.trimIndent()
        val resource = SharedResource.fromRpcJson(token, body)!!
        assertEquals("Biology 10", resource.title)
        assertEquals("Biology", resource.subject)
        assertEquals(3, resource.questionCount)
        assertEquals(true, resource.isDeck)

        assertNull(SharedResource.fromRpcJson(token, "null"))
        assertNull(SharedResource.fromRpcJson(token, "{}"))
        assertNull(
            SharedResource.fromRpcJson(
                token,
                """{"title":"X","resourceType":"deck","payload":{"resourceType":"module"}}""",
            ),
        )
    }

    private fun repository(transport: FakeSocialTransport) =
        SocialRepository(
            transport = transport,
            gates = FeatureGates.closed(),
            config = null,
            profileProvider = { ProfileKind.ACCOUNT },
            sessionProvider = {
                Session(
                    accountId = AccountId("acct-me"),
                    email = "me@example.com",
                    accessToken = "fake-access",
                    refreshToken = "fake-refresh",
                    expiresAtEpochMs = Long.MAX_VALUE / 2,
                    authenticatedAtEpochMs = 0L,
                )
            },
            allowFakeTransportWithoutEvidence = true,
        )

    @Test
    fun `open shared link resolves and errors honestly`() = runBlocking {
        val transport = FakeSocialTransport()
        transport.seedSharedResource(
            SharedResource(token, "Biology 10", "deck", "{}", "Biology", 3),
        )
        val repo = repository(transport)
        assertEquals(
            "Biology 10",
            repo.openSharedLink("knowly://share/$token").title,
        )
        val before = transport.requestCount
        try {
            repo.openSharedLink("junk!!")
            fail("malformed link must fail locally")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.INVALID_SHARE_LINK, e.failure)
        }
        assertEquals(before, transport.requestCount)
        try {
            repo.openSharedLink("unknown-slug")
            fail("unknown link must be not-found, not fake data")
        } catch (e: SocialException) {
            assertEquals(SocialFailure.SHARE_NOT_FOUND, e.failure)
        }
    }

    @Test
    fun `supabase transport reads via rpc with p_token`() = runBlocking {
        var seen: HttpRequest? = null
        val transport = SupabaseSocialTransport(
            CloudConfig("https://example.supabase.co", "sb_publishable_test"),
            FeatureGates.live(),
            object : HttpExecutor {
                override suspend fun execute(request: HttpRequest): HttpResponse {
                    seen = request
                    return HttpResponse(
                        200,
                        """{"title":"Bio","resourceType":"deck","payload":{"resourceType":"deck","questions":[{}]}}""",
                    )
                }
            },
        )
        val resource = transport.sharedResource(token, "access")!!
        assertEquals("Bio", resource.title)
        assertEquals(1, resource.questionCount)
        assertEquals(
            "https://example.supabase.co/rest/v1/rpc/read_shared_resource",
            seen!!.url,
        )
        assertEquals(true, seen!!.body!!.contains("\"p_token\":\"$token\""))
    }

    @Test
    fun `league week key is monday and ranking is competition style`() {
        // 2026-12-28 is a Monday; the Sunday after stays in its week.
        assertEquals("2026-12-28", leagueWeekStartKey(LocalDate.of(2026, 12, 28)))
        assertEquals("2026-12-28", leagueWeekStartKey(LocalDate.of(2027, 1, 3)))
        assertEquals("2026-12-21", leagueWeekStartKey(LocalDate.of(2026, 12, 27)))

        fun entry(name: String, xp: Int) = LeagueEntry(
            SocialProfile(AccountId("acct-$name"), name, name.lowercase()),
            xp = xp,
            rank = 0,
        )
        val ranked = rankLeagueEntries(
            listOf(entry("Cora", 50), entry("Ana", 100), entry("Ben", 100)),
        )
        assertEquals(listOf("Ana", "Ben", "Cora"), ranked.map { it.profile.displayName })
        assertEquals(listOf(1, 1, 3), ranked.map { it.rank })
    }

    @Test
    fun `shared deck import json strips snapshot envelope only`() {
        val resource = SharedResource(
            identifier = token,
            title = "Biology 10",
            resourceType = "deck",
            payloadJson = """{"version":1,"resourceType":"deck",""" +
                """"title":"Biology 10","subject":"Biology",""" +
                """"color":"#123456","questions":[{"id":"q1"}]}""",
        )
        val json = sharedDeckImportJson(resource)!!
        // Envelope fields the deck importer rejects are gone;
        // deck content passes through verbatim.
        assertTrue(json, !json.contains("version"))
        assertTrue(json, !json.contains("resourceType"))
        assertTrue(json, !json.contains("color"))
        assertTrue(json, json.contains("Biology 10"))
        assertTrue(json, json.contains("questions"))
        // Non-deck / malformed payloads never become a deck.
        assertNull(
            sharedDeckImportJson(
                resource.copy(resourceType = "module"),
            ),
        )
        assertNull(
            sharedDeckImportJson(resource.copy(payloadJson = "{}")),
        )
        assertNull(
            sharedDeckImportJson(resource.copy(payloadJson = "junk")),
        )
    }
}
