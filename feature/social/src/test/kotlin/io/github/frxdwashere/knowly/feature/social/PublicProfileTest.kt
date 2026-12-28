package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PublicProfileTest {

    private val me = AccountId("acct-me")
    private val friend = AccountId("acct-friend")
    private val stranger = AccountId("acct-stranger")

    private fun ana() = SocialProfile(
        accountId = friend,
        displayName = "Ana",
        username = "ana",
        school = "La Salette",
        gradeLevel = "Grade 10",
        avatarEmoji = "🦉",
        bio = "Bio reviewer",
        isVerified = true,
        totalXp = 1234,
        currentStreak = 5,
        longestStreak = 21,
        memberSinceEpochMs = 1_700_000_000_000L,
    )

    private fun deck(payload: String? = PAYLOAD) = PublishedDeck(
        id = "pub-1",
        ownerId = friend,
        title = "Biology 10",
        subject = "Biology",
        description = "Cells and systems.",
        tags = listOf("bio"),
        questionCount = 2,
        remixCount = 3,
        createdAtEpochMs = 1_710_000_000_000L,
        payloadJson = payload,
    )

    private fun repository(transport: FakeSocialTransport) =
        SocialRepository(
            transport = transport,
            gates = FeatureGates.closed(),
            config = null,
            profileProvider = { ProfileKind.ACCOUNT },
            sessionProvider = {
                Session(
                    accountId = me,
                    email = "me@example.com",
                    accessToken = "fake-access",
                    refreshToken = "fake-refresh",
                    expiresAtEpochMs = Long.MAX_VALUE / 2,
                    authenticatedAtEpochMs = 0L,
                )
            },
            allowFakeTransportWithoutEvidence = true,
        )

    private fun seeded(): FakeSocialTransport {
        val transport = FakeSocialTransport()
        transport.seedProfile(SocialProfile(me, "Me", "me"))
        transport.seedProfile(ana())
        transport.seedProfile(
            SocialProfile(stranger, "Stranger", "stranger"),
        )
        transport.seedFriendship(
            me, friend, FriendshipState.ACCEPTED,
        )
        transport.seedPublishedDeck(deck())
        transport.seedActivity(
            listOf(
                ActivityItem(
                    "act-1", ana(), ActivityKind.STUDIED,
                    "studied · Biology 10 · +20 XP", 2000L,
                ),
                ActivityItem(
                    "act-0", ana(), ActivityKind.STREAK,
                    "streak", 1000L,
                ),
            ),
        )
        return transport
    }

    @Test
    fun `friend profile loads with showcase decks and activity`() =
        runBlocking {
            val bundle = repository(seeded()).loadPublicProfile(friend)
            assertEquals(1234, bundle.profile.totalXp)
            assertEquals(5, bundle.profile.currentStreak)
            assertEquals(21, bundle.profile.longestStreak)
            assertEquals(1_700_000_000_000L, bundle.profile.memberSinceEpochMs)
            assertEquals(listOf("pub-1"), bundle.decks!!.map { it.id })
            // List rows never ship payloads (web parity).
            assertNull(bundle.decks!!.single().payloadJson)
            assertEquals("act-1", bundle.recentActivity!!.id)
            assertFalse(bundle.decksFailed)
        }

    @Test
    fun `stranger and blocked profiles are honestly unavailable`() =
        runBlocking {
            val transport = seeded()
            val repo = repository(transport)
            try {
                repo.publicProfile(stranger)
                fail("stranger profile must not resolve")
            } catch (e: SocialException) {
                assertEquals(
                    SocialFailure.PROFILE_NOT_AVAILABLE, e.failure,
                )
            }
            repo.block(friend)
            try {
                repo.publicProfile(friend)
                fail("blocked profile must not resolve")
            } catch (e: SocialException) {
                assertEquals(
                    SocialFailure.PROFILE_NOT_AVAILABLE, e.failure,
                )
            }
            // Block is total: their published decks hide too.
            assertTrue(repo.profileDecks(friend).isEmpty())
            try {
                repo.remixPublishedDeck("pub-1")
                fail("blocked owner's deck must not remix")
            } catch (e: SocialException) {
                assertEquals(
                    SocialFailure.PUBLISHED_DECK_NOT_FOUND, e.failure,
                )
            }
        }

    @Test
    fun `remix copy carries attribution fresh ids and remix tag`() =
        runBlocking {
            val transport = seeded()
            var next = 0
            val resource = buildRemixResource(
                deck(), remixOwnerLabel(ana()),
            ) { "fresh-${++next}" }!!
            assertEquals(
                "Biology 10 (remix of @ana)", resource.title,
            )
            assertEquals(2, resource.questionCount)
            val json = sharedDeckImportJson(resource)!!
            assertTrue(json, json.contains("remix of @ana"))
            assertTrue(json, json.contains("Remixed from"))
            assertTrue(json, json.contains("\"remix\""))
            assertTrue(json, json.contains("fresh-1"))
            assertTrue(json, json.contains("fresh-2"))
            assertFalse(json, json.contains("\"q1\""))
            // Original payload untouched.
            assertTrue(deck().payloadJson!!.contains("\"q1\""))

            // Repository remix bumps the counter best-effort.
            val repo = repository(transport)
            val copied = repo.remixPublishedDeck("pub-1", ana())
            assertEquals(resource.title, copied.title)
            assertEquals(
                4, transport.publishedDeck(me, "pub-1", "t")!!.remixCount,
            )
        }

    @Test
    fun `damaged or missing published deck fails honestly`() =
        runBlocking {
            val transport = seeded()
            transport.seedPublishedDeck(
                deck(payload = """{"resourceType":"deck"}""")
                    .copy(id = "pub-bad"),
            )
            val repo = repository(transport)
            try {
                repo.remixPublishedDeck("pub-bad")
                fail("damaged payload must not remix")
            } catch (e: SocialException) {
                assertEquals(SocialFailure.DECK_DAMAGED, e.failure)
            }
            try {
                repo.remixPublishedDeck("pub-gone")
                fail("missing deck must not remix")
            } catch (e: SocialException) {
                assertEquals(
                    SocialFailure.PUBLISHED_DECK_NOT_FOUND, e.failure,
                )
            }
            assertNull(buildRemixResource(deck(payload = null), null))
            assertNull(buildRemixResource(deck(payload = "junk"), null))
            assertEquals(
                "Biology 10 (remix)",
                buildRemixTitle("Biology 10", null),
            )
            assertEquals(
                listOf("What is a cell?", "Name the powerhouse."),
                samplePublishedQuestions(deck()),
            )
        }

    @Test
    fun `supabase profile and published decks use web tables`() =
        runBlocking {
            val seen = mutableListOf<HttpRequest>()
            val transport = SupabaseSocialTransport(
                CloudConfig(
                    "https://example.supabase.co",
                    "sb_publishable_test",
                ),
                FeatureGates.live(),
                object : HttpExecutor {
                    override suspend fun execute(
                        request: HttpRequest,
                    ): HttpResponse {
                        seen += request
                        return when {
                            request.url.contains("/profiles?") ->
                                HttpResponse(200, PROFILE_ROW)
                            request.url.contains(
                                "increment_remix_count",
                            ) -> HttpResponse(204, "")
                            request.url.contains("published_decks") &&
                                request.url.contains("select=*") ->
                                HttpResponse(200, "[$DECK_ROW]")
                            request.url.contains("published_decks") ->
                                HttpResponse(200, "[$DECK_ROW]")
                            request.url.contains("friendships") ->
                                HttpResponse(200, "[]")
                            else -> HttpResponse(200, "[]")
                        }
                    }
                },
            )
            val profile = transport.profileById(me, friend, "access")!!
            assertEquals("Ana", profile.displayName)
            assertEquals(1234, profile.totalXp)
            assertEquals(5, profile.currentStreak)
            assertTrue(profile.isVerified)
            assertTrue(profile.memberSinceEpochMs!! > 0)

            val decks = transport.publishedDecks(me, friend, "access")
            assertEquals(1, decks.size)
            assertEquals(3, decks.single().remixCount)
            assertNull(decks.single().payloadJson)
            val listUrl = seen.map { it.url }
                .first { it.contains("published_decks") }
            assertTrue(listUrl, listUrl.contains("owner_id=eq.acct-friend"))
            assertFalse(listUrl, listUrl.contains("payload"))

            val full = transport.publishedDeck(me, "pub-1", "access")!!
            assertTrue(full.payloadJson!!.contains("questions"))

            transport.incrementRemixCount("pub-1", "access")
            val rpc = seen.last()
            assertTrue(rpc.url.endsWith("/rpc/increment_remix_count"))
            assertTrue(rpc.body!!.contains("\"p_published_id\":\"pub-1\""))
        }

    private companion object {
        const val PAYLOAD =
            """{"version":1,"resourceType":"deck","title":"Biology 10",""" +
                """"subject":"Biology","description":"Cells and systems.",""" +
                """"tags":["bio"],"questions":[""" +
                """{"id":"q1","question":"What is a cell?"},""" +
                """{"id":"q2","question":"Name the powerhouse."}]}"""
        const val PROFILE_ROW =
            """[{"id":"acct-friend","display_name":"Ana","username":"ana",""" +
                """"school":"La Salette","grade_level":"Grade 10",""" +
                """"avatar_emoji":"🦉","bio":"Bio reviewer",""" +
                """"is_verified":true,"total_xp":1234,""" +
                """"current_streak":5,"longest_streak":21,""" +
                """"created_at":"2023-11-14T22:13:20Z"}]"""
        const val DECK_ROW =
            """{"id":"pub-1","owner_id":"acct-friend","title":"Biology 10",""" +
                """"subject":"Biology","description":"Cells and systems.",""" +
                """"tags":["bio"],"question_count":2,"remix_count":3,""" +
                """"remixed_from":null,""" +
                """"created_at":"2024-03-09T16:00:00Z",""" +
                """"payload":{"resourceType":"deck","questions":[{}]}}"""
    }
}
