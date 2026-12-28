package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.HttpResponse
import io.github.frxdwashere.knowly.core.identity.ProfileKind
import io.github.frxdwashere.knowly.core.identity.Session
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.TutorNotes
import io.github.frxdwashere.knowly.core.model.WhyWrong
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track U: deck-snapshot prep + live-room create enable. Pins the
 * web `1f31f7c` snapshot format (`live-snapshot.ts` /
 * `share-content.ts` / `share-links.ts`): eligible-only pool,
 * ShareSnapshot v1 payload, scoped `live-room:<random>` resource
 * id, anyone visibility, 7-day expiry, 43-char client token in
 * `share_token`, and the upsert wire shape. Fixture/fake only —
 * no live backend is touched or claimed.
 */
class LiveRoomSnapshotTest {

    private val me = AccountId("acct-me")

    private fun question(
        id: String,
        type: QuestionType,
        answer: String = "A",
    ) = Question(
        id = QuestionId(id),
        type = type,
        question = "Q $id?",
        answer = answer,
        difficulty = Difficulty.EASY,
        options = if (
            type == QuestionType.MULTIPLE_CHOICE ||
            type == QuestionType.MULTIPLE_SELECT
        ) {
            listOf("A", "B")
        } else {
            emptyList()
        },
        correctOptions = if (type == QuestionType.MULTIPLE_SELECT) {
            listOf("A")
        } else {
            emptyList()
        },
        items = if (type == QuestionType.ORDERING) {
            listOf("first", "second")
        } else {
            emptyList()
        },
        pairs = if (type == QuestionType.MATCHING) {
            listOf(MatchPair("L", "R"))
        } else {
            emptyList()
        },
        blanks = if (type == QuestionType.WORD_BANK) {
            listOf("A")
        } else {
            emptyList()
        },
        wordBank = if (type == QuestionType.WORD_BANK) {
            listOf("A", "B")
        } else {
            emptyList()
        },
    )

    private fun deck(
        questions: List<Question>,
        color: String = "var(--deck-1)",
    ) = Deck(
        id = DeckId("deck-1"),
        title = "Biology",
        subject = "Science",
        description = "Cells",
        color = color,
        tags = listOf("bio"),
        isSTEM = true,
        questions = questions,
    )

    private fun mixedDeck() = deck(
        listOf(
            question("q-mc", QuestionType.MULTIPLE_CHOICE),
            question("q-card", QuestionType.FLASHCARD),
            question("q-tf", QuestionType.TRUE_FALSE, answer = "True"),
            question("q-ms", QuestionType.MULTIPLE_SELECT),
            question("q-ord", QuestionType.ORDERING),
            question("q-match", QuestionType.MATCHING),
            question("q-wb", QuestionType.WORD_BANK),
            question("q-fill", QuestionType.FILL_BLANK),
            question("q-short", QuestionType.SHORT_ANSWER),
        ),
    )

    private fun repository(
        transport: SocialTransport = FakeSocialTransport(
            clock = { 1_700_000_000_000L },
        ),
    ) = SocialRepository(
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

    // -- eligible pool + snapshot payload --

    @Test
    fun `eligible pool is the eight raceable types, no flashcards`() {
        val eligible = liveRoomEligibleQuestions(mixedDeck())
        assertEquals(8, eligible.size)
        assertFalse(eligible.any { it.type == QuestionType.FLASHCARD })
        assertEquals(
            LIVE_ROOM_QUESTION_TYPES,
            eligible.map { it.type }.toSet(),
        )
        val option = mixedDeck().toLiveRoomDeckOption()
        assertEquals(8, option.eligibleCount)
        assertEquals(9, option.totalCount)
        assertTrue(option.canHost)
    }

    @Test
    fun `snapshot payload mirrors web ShareSnapshot v1 deck shape`() {
        val snapshot = buildLiveRoomDeckSnapshot(mixedDeck())
        assertEquals(1, snapshot["version"]?.jsonPrimitive?.content?.toInt())
        assertEquals(
            "deck",
            snapshot["resourceType"]?.jsonPrimitive?.content,
        )
        assertEquals("Biology", snapshot["title"]?.jsonPrimitive?.content)
        assertEquals("Science", snapshot["subject"]?.jsonPrimitive?.content)
        assertEquals("Cells", snapshot["description"]?.jsonPrimitive?.content)
        // Non-hex colour token omitted (reader would drop it).
        assertNull(snapshot["color"])
        assertEquals(
            listOf("bio"),
            snapshot["tags"]?.jsonArray?.map { it.jsonPrimitive.content },
        )
        assertEquals("true", snapshot["isSTEM"]?.jsonPrimitive?.content)
        // No learning path / stages in a live snapshot, ever.
        assertNull(snapshot["learningPath"])
        assertNull(snapshot["stages"])

        val questions = snapshot["questions"]!!.jsonArray
            .map { it.jsonObject }
        assertEquals(8, questions.size)
        assertFalse(
            questions.any {
                it["type"]?.jsonPrimitive?.content == "flashcard"
            },
        )
        val mc = questions.first {
            it["id"]?.jsonPrimitive?.content == "q-mc"
        }
        assertEquals("multiple-choice", mc["type"]?.jsonPrimitive?.content)
        assertEquals("easy", mc["difficulty"]?.jsonPrimitive?.content)
        assertEquals("A", mc["answer"]?.jsonPrimitive?.content)
        assertEquals(
            listOf("A", "B"),
            mc["options"]?.jsonArray?.map { it.jsonPrimitive.content },
        )
        val matching = questions.first {
            it["id"]?.jsonPrimitive?.content == "q-match"
        }
        val pair = matching["pairs"]!!.jsonArray[0].jsonObject
        assertEquals("L", pair["left"]?.jsonPrimitive?.content)
        assertEquals("R", pair["right"]?.jsonPrimitive?.content)
        val ordering = questions.first {
            it["id"]?.jsonPrimitive?.content == "q-ord"
        }
        assertEquals(
            listOf("first", "second"),
            ordering["items"]?.jsonArray?.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `snapshot keeps hex colour and tutor notes`() {
        val withTutor = question("q1", QuestionType.MULTIPLE_CHOICE).copy(
            explanation = "Because",
            hint = "Think cells",
            incorrectExplanation = "Not B",
            concept = "cells",
            tags = listOf("unit-1"),
            tutor = TutorNotes(
                simple = "Simple",
                whyCorrect = "Why",
                whyWrong = listOf(WhyWrong("B", "Nope")),
            ),
        )
        val snapshot = buildLiveRoomDeckSnapshot(
            deck(listOf(withTutor), color = "#5477e8"),
        )
        assertEquals("#5477e8", snapshot["color"]?.jsonPrimitive?.content)
        val q = snapshot["questions"]!!.jsonArray[0].jsonObject
        assertEquals("Because", q["explanation"]?.jsonPrimitive?.content)
        assertEquals("Think cells", q["hint"]?.jsonPrimitive?.content)
        assertEquals(
            "Not B",
            q["incorrectExplanation"]?.jsonPrimitive?.content,
        )
        assertEquals("cells", q["concept"]?.jsonPrimitive?.content)
        val tutor = q["tutor"]!!.jsonObject
        assertEquals("Simple", tutor["simple"]?.jsonPrimitive?.content)
        assertEquals("Why", tutor["whyCorrect"]?.jsonPrimitive?.content)
        val whyWrong = tutor["whyWrong"]!!.jsonArray[0].jsonObject
        assertEquals("B", whyWrong["option"]?.jsonPrimitive?.content)
        assertEquals("Nope", whyWrong["why"]?.jsonPrimitive?.content)
    }

    @Test
    fun `share tokens match the db 43-char base64url rule`() {
        repeat(100) {
            val token = ShareTokens.generate()
            assertEquals(43, token.length)
            assertTrue(token, ShareTokens.isValid(token))
        }
        assertEquals(
            "A".repeat(43),
            ShareTokens.generate { bytes -> bytes.fill(0) },
        )
        assertFalse(ShareTokens.isValid("share-1"))
        assertFalse(ShareTokens.isValid("A".repeat(42)))
    }

    // -- host flow through the fake --

    @Test
    fun `hostLiveRoom snapshots scoped then creates clamped room`() =
        runBlocking {
            val repo = repository()
            val before = System.currentTimeMillis()
            val room = repo.hostLiveRoom(
                deck = mixedDeck(),
                questionCount = 20,
                seed = "seed-1",
                displayName = "Me",
            )
            // Clamped to the eligible pool (8), never the raw 20.
            assertEquals(8, room.questionCount)
            assertEquals("Biology", room.deckTitle)
            assertTrue(room.isHost(me))
            assertTrue(ShareTokens.isValid(room.deckSnapshotId))

            val link = repo.shareLink(room.deckSnapshotId)
            assertNotNull(link)
            link!!
            assertEquals("deck", link.resourceType)
            // Scoped one-off id, never the deck's own id (SEC-08).
            assertTrue(
                link.resourceId,
                link.resourceId.startsWith("live-room:"),
            )
            assertFalse(link.resourceId == "deck-1")
            assertEquals("anyone", link.visibility)
            assertEquals("Biology", link.title)
            val expires = link.expiresAtEpochMs!!
            assertTrue(expires >= before + LIVE_ROOM_SNAPSHOT_TTL_MS - 5_000)
            assertTrue(
                expires <= System.currentTimeMillis() +
                    LIVE_ROOM_SNAPSHOT_TTL_MS + 5_000,
            )
            val payload = Json.parseToJsonElement(link.payloadJson!!)
                .jsonObject
            assertEquals(
                8,
                payload["questions"]!!.jsonArray.size,
            )
            // The room is listable/openable as host afterwards.
            assertEquals(room.id, repo.liveRoom(room.id).id)
        }

    @Test
    fun `hostLiveRoom refuses flashcard-only deck before network`() =
        runBlocking {
            val transport = FakeSocialTransport(clock = { 1_000L })
            val repo = repository(transport)
            val cardsOnly = deck(
                listOf(question("c1", QuestionType.FLASHCARD)),
            )
            assertFalse(cardsOnly.toLiveRoomDeckOption().canHost)
            try {
                repo.hostLiveRoom(cardsOnly, 5, "seed", "Me")
                fail("no raceable questions must be refused")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
            assertEquals(0, transport.requestCount)
            assertTrue(repo.liveRooms().isEmpty())
        }

    @Test
    fun `snapshot failure is typed and creates no room`() = runBlocking {
        val fake = FakeSocialTransport(clock = { 1_000L })
        val failing = object : SocialTransport by fake {
            override suspend fun createShareLink(
                me: AccountId,
                resourceType: String,
                resourceId: String,
                title: String?,
                accessToken: String,
                payloadJson: String?,
                visibility: String,
                expiresAtEpochMs: Long?,
                allowedEmails: List<String>,
            ): ShareLink = throw SocialException(SocialFailure.UNKNOWN)
        }
        // LiveRoomTransport delegation: repository reaches rooms
        // through the transport cast, so wrap both interfaces.
        val transport = object : SocialTransport by failing,
            LiveRoomTransport by fake {}
        val repo = repository(transport)
        try {
            repo.hostLiveRoom(mixedDeck(), 10, "seed", "Me")
            fail("snapshot failure must throw")
        } catch (expected: LiveRoomSnapshotException) {
            assertTrue(expected.cause is SocialException)
        }
        assertTrue(repo.liveRooms().isEmpty())
    }

    @Test
    fun `share link requires payload and rotates on upsert`() =
        runBlocking {
            val repo = repository()
            try {
                repo.createShareLink("deck", "deck-1", "Biology")
                fail("payload-less share link must be refused")
            } catch (expected: IllegalArgumentException) {
                // expected: payload is NOT NULL in the schema
            }
            val payload = buildLiveRoomDeckSnapshot(mixedDeck()).toString()
            val first = repo.createShareLink(
                "deck", "deck-1", "Biology", payloadJson = payload,
            )
            assertTrue(ShareTokens.isValid(first.token))
            val second = repo.createShareLink(
                "deck", "deck-1", "Biology", payloadJson = payload,
            )
            assertFalse(first.token == second.token)
            assertNull(repo.shareLink(first.token))
            assertEquals(second, repo.shareLink(second.token))
        }

    // -- Supabase wire shape (captured, not live) --

    @Test
    fun `supabase createShareLink sends web saveShareLink body`() =
        runBlocking {
            val requests = mutableListOf<HttpRequest>()
            val http = object : HttpExecutor {
                override suspend fun execute(
                    request: HttpRequest,
                ): HttpResponse {
                    requests += request
                    return HttpResponse(
                    status = 201,
                    body = """
                        [{
                          "id": "row-uuid",
                          "share_token": "${"T".repeat(43)}",
                          "owner_id": "acct-me",
                          "resource_type": "deck",
                          "resource_id": "live-room:abc",
                          "title": "Biology",
                          "visibility": "anyone",
                          "allowed_emails": [],
                          "expires_at": "2027-01-04T00:00:00Z",
                          "payload": {"version": 1, "resourceType": "deck",
                                      "title": "Biology", "questions": []}
                        }]
                    """.trimIndent(),
                    )
                }
            }
            val transport = SupabaseSocialTransport(
                config = CloudConfig(
                    projectUrl = "https://example.supabase.co",
                    publishableKey = "sb_publishable_test",
                ),
                gates = FeatureGates.live(),
                http = http,
            )
            val payload = buildLiveRoomDeckSnapshot(mixedDeck()).toString()
            val link = transport.createShareLink(
                me = me,
                resourceType = "deck",
                resourceId = "live-room:abc",
                title = "Biology",
                accessToken = "token",
                payloadJson = payload,
                visibility = "anyone",
                expiresAtEpochMs = 1_798_761_600_000L,
            )
            // Token comes from share_token, never the row id.
            assertEquals("T".repeat(43), link.token)
            assertEquals("anyone", link.visibility)
            assertNotNull(link.expiresAtEpochMs)
            assertNotNull(link.payloadJson)

            val request = requests.single()
            assertEquals("POST", request.method)
            assertTrue(
                request.url,
                request.url.contains(
                    "/rest/v1/share_links" +
                        "?on_conflict=owner_id,resource_type,resource_id",
                ),
            )
            assertEquals(
                "resolution=merge-duplicates,return=representation",
                request.headers["Prefer"],
            )
            val body = Json.parseToJsonElement(request.body!!).jsonObject
            assertEquals("acct-me", body["owner_id"]?.jsonPrimitive?.content)
            assertEquals("deck", body["resource_type"]?.jsonPrimitive?.content)
            assertEquals(
                "live-room:abc",
                body["resource_id"]?.jsonPrimitive?.content,
            )
            assertEquals("Biology", body["title"]?.jsonPrimitive?.content)
            assertEquals("anyone", body["visibility"]?.jsonPrimitive?.content)
            assertEquals(0, body["allowed_emails"]!!.jsonArray.size)
            assertTrue(body["custom_slug"].toString() == "null")
            assertNotNull(body["expires_at"])
            assertNotNull(body["updated_at"])
            val sentToken = body["share_token"]?.jsonPrimitive?.content!!
            assertTrue(sentToken, ShareTokens.isValid(sentToken))
            // Payload travels as a JSON object, not a string.
            val sentPayload = body["payload"]!!.jsonObject
            assertEquals(
                8,
                sentPayload["questions"]!!.jsonArray.size,
            )
        }

    @Test
    fun `supabase shareLink reads by share_token column`() = runBlocking {
        val requests = mutableListOf<HttpRequest>()
        val http = object : HttpExecutor {
            override suspend fun execute(
                request: HttpRequest,
            ): HttpResponse {
                requests += request
                return HttpResponse(status = 200, body = "[]")
            }
        }
        val transport = SupabaseSocialTransport(
            config = CloudConfig(
                projectUrl = "https://example.supabase.co",
                publishableKey = "sb_publishable_test",
            ),
            gates = FeatureGates.live(),
            http = http,
        )
        assertNull(transport.shareLink("T".repeat(43), "token"))
        assertTrue(
            requests.single().url,
            requests.single().url.contains("share_token=eq."),
        )
    }
}
