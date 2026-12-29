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
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Track AH: bulletin board + group-admin depth. Fake rules
 * mirror web demo-social/chat.ts; wire tests pin the REST/RPC
 * shapes so a rename on either side fails here first.
 */
class GroupBulletinTest {
    private val me = AccountId("me")
    private val friend = AccountId("friend")
    private val other = AccountId("other")
    private val stranger = AccountId("stranger")
    private var now = 1_700_000_000_000L

    private fun fake(): FakeSocialTransport {
        val fake = FakeSocialTransport(clock = { now })
        for ((id, name) in listOf(
            me to "Me", friend to "Friend",
            other to "Other", stranger to "Stranger",
        )) {
            fake.seedProfile(SocialProfile(id, name, name.lowercase()))
        }
        fake.seedFriendship(me, friend, FriendshipState.ACCEPTED)
        fake.seedFriendship(me, other, FriendshipState.ACCEPTED)
        return fake
    }

    private fun repository(fake: FakeSocialTransport) =
        SocialRepository(
            transport = fake,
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

    private fun failureOf(block: suspend () -> Unit): SocialFailure {
        try {
            runBlocking { block() }
        } catch (expected: SocialException) {
            return expected.failure
        }
        fail("expected SocialException")
        throw AssertionError("unreachable")
    }

    // -- Bulletin validation + fake visibility --

    @Test fun bulletinBodyValidationMirrorsWeb() {
        assertEquals("hi", validateBulletinBody("  hi  "))
        assertEquals(
            BULLETIN_MAX_LENGTH,
            validateBulletinBody("x".repeat(BULLETIN_MAX_LENGTH)).length,
        )
        assertThrows(IllegalArgumentException::class.java) {
            validateBulletinBody("   ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateBulletinBody("x".repeat(BULLETIN_MAX_LENGTH + 1))
        }
    }

    @Test fun bulletinIsFriendsOnlyNewestFirstCapped() = runBlocking {
        val fake = fake()
        fake.seedBulletinPost(
            BulletinPost("p-stranger", stranger, "stranger", now),
        )
        fake.seedBulletinPost(
            BulletinPost("p-old", friend, "old", now - 2000),
        )
        fake.seedBulletinPost(
            BulletinPost("p-mine", me, "mine", now - 1000),
        )
        val posts = fake.bulletinPosts(me, "tok")
        assertEquals(listOf("p-mine", "p-old"), posts.map { it.id })
        assertEquals("Friend", posts[1].authorName)
        // Cap: latest 50 only.
        repeat(BULLETIN_HISTORY_LIMIT + 5) { i ->
            fake.seedBulletinPost(
                BulletinPost("p-$i", friend, "post $i", now + i),
            )
        }
        assertEquals(
            BULLETIN_HISTORY_LIMIT,
            fake.bulletinPosts(me, "tok").size,
        )
        Unit
    }

    @Test fun bulletinPostAndDeleteOwnOnly() = runBlocking {
        val fake = fake()
        val mine = fake.postBulletin(me, "  hello board  ", "tok")
        assertEquals("hello board", mine.body)
        assertEquals("Me", mine.authorName)
        val theirs = fake.postBulletin(friend, "friend post", "tok")
        // Deleting someone else's post is refused, post survives.
        assertEquals(
            SocialFailure.BLOCKED,
            failureOf { fake.deleteBulletinPost(me, theirs.id, "tok") },
        )
        assertTrue(
            fake.bulletinPosts(me, "tok").any { it.id == theirs.id },
        )
        fake.deleteBulletinPost(me, mine.id, "tok")
        assertFalse(
            fake.bulletinPosts(me, "tok").any { it.id == mine.id },
        )
        assertEquals(
            SocialFailure.UNKNOWN,
            failureOf { fake.deleteBulletinPost(me, "gone", "tok") },
        )
        Unit
    }

    @Test fun repositoryDropsBlockedAuthorsAndReportsPost() =
        runBlocking {
            val fake = fake()
            val repo = repository(fake)
            val friendPost = fake.postBulletin(friend, "hi", "tok")
            val otherPost = fake.postBulletin(other, "spammy", "tok")
            fake.block(me, other, "tok")
            val visible = repo.bulletinPosts()
            assertEquals(listOf(friendPost.id), visible.map { it.id })
            // Report names the author, post id in details.
            val report = repo.reportBulletinPost(
                friendPost, ReportReason.SPAM_OR_SCAM, "repeated",
            )
            assertEquals(ReportTargetKind.BULLETIN_POST, report.targetKind)
            assertEquals(friend.value, report.targetId)
            assertEquals(
                listOf(report.id),
                repo.myReports().map { it.id },
            )
            // Own post cannot be reported; zero extra reports.
            val own = repo.postBulletin("my post")
            assertEquals(
                SocialFailure.SELF_ACTION,
                failureOf {
                    repo.reportBulletinPost(own, ReportReason.OTHER)
                },
            )
            assertEquals(1, repo.myReports().size)
            assertTrue(otherPost.id.isNotEmpty())
            Unit
        }

    // -- Group admin fake rules --

    @Test fun creatorIsAdminAndAdminOpsWork() = runBlocking {
        val fake = fake()
        val group = fake.createGroup(
            me, "Study crew", listOf(friend, other), "tok",
        )
        assertTrue(group.isGroupAdmin(me))
        assertFalse(group.isGroupAdmin(friend))
        assertEquals(GroupMemberRole.MEMBER, group.roleOf(friend))
        val renamed = fake.renameGroup(me, group.id, "Bio crew", "tok")
        assertEquals("Bio crew", renamed.title)
        val iconed = fake.setGroupIcon(
            me, group.id, "https://example.com/i.png", "tok",
        )
        assertEquals("https://example.com/i.png", iconed.iconImage)
        assertNull(fake.setGroupIcon(me, group.id, null, "tok").iconImage)
        fake.removeGroupMember(me, group.id, other, "tok")
        val after = fake.threads(me, "tok").single { it.id == group.id }
        assertEquals(listOf(me, friend), after.participantIds)
        assertFalse(other in after.memberRoles)
        Unit
    }

    @Test fun nonAdminCannotAdminister() = runBlocking {
        val fake = fake()
        val group = fake.createGroup(
            me, "Crew", listOf(friend, other), "tok",
        )
        assertEquals(
            SocialFailure.NOT_ADMIN,
            failureOf { fake.renameGroup(friend, group.id, "X", "tok") },
        )
        assertEquals(
            SocialFailure.NOT_ADMIN,
            failureOf {
                fake.removeGroupMember(friend, group.id, other, "tok")
            },
        )
        assertEquals(
            SocialFailure.NOT_ADMIN,
            failureOf { fake.deleteGroup(friend, group.id, "tok") },
        )
        assertEquals(
            SocialFailure.NOT_ADMIN,
            failureOf {
                fake.setGroupIcon(friend, group.id, "https://x", "tok")
            },
        )
        // Self-removal is Leave, not Remove.
        assertEquals(
            SocialFailure.SELF_ACTION,
            failureOf {
                fake.removeGroupMember(me, group.id, me, "tok")
            },
        )
        // Non-member target.
        assertEquals(
            SocialFailure.NOT_MEMBER,
            failureOf {
                fake.removeGroupMember(me, group.id, stranger, "tok")
            },
        )
        Unit
    }

    @Test fun cannotRemoveAnotherAdmin() = runBlocking {
        val fake = fake()
        fake.seedThread(
            ChatThread(
                id = "g1", title = "Crew",
                participantIds = listOf(me, friend, other),
                isGroup = true,
                memberRoles = mapOf(
                    me to GroupMemberRole.ADMIN,
                    friend to GroupMemberRole.ADMIN,
                    other to GroupMemberRole.MEMBER,
                ),
            ),
        )
        assertFalse(
            fake.threads(me, "tok").single().canRemoveMember(me, friend),
        )
        assertEquals(
            SocialFailure.NOT_ADMIN,
            failureOf { fake.removeGroupMember(me, "g1", friend, "tok") },
        )
        Unit
    }

    @Test fun leaveHandsAdminToEarliestRemaining() = runBlocking {
        val fake = fake()
        val group = fake.createGroup(
            me, "Crew", listOf(friend, other), "tok",
        )
        fake.leaveGroup(me, group.id, "tok")
        assertTrue(fake.threads(me, "tok").none { it.id == group.id })
        val remaining = fake.threads(friend, "tok")
            .single { it.id == group.id }
        assertEquals(listOf(friend, other), remaining.participantIds)
        assertTrue(remaining.isGroupAdmin(friend))
        // Member leaving keeps the admin where they are.
        fake.leaveGroup(other, group.id, "tok")
        val last = fake.threads(friend, "tok").single()
        assertEquals(listOf(friend), last.participantIds)
        assertTrue(last.isGroupAdmin(friend))
        // Last member out deletes the thread.
        fake.leaveGroup(friend, group.id, "tok")
        assertTrue(fake.threads(friend, "tok").isEmpty())
        Unit
    }

    @Test fun deleteGroupAndDmRefusals() = runBlocking {
        val fake = fake()
        val group = fake.createGroup(me, "Crew", listOf(friend), "tok")
        fake.deleteGroup(me, group.id, "tok")
        assertTrue(fake.threads(me, "tok").isEmpty())
        assertTrue(fake.threads(friend, "tok").isEmpty())
        // DMs have no admin surface.
        fake.seedThread(
            ChatThread("dm", "Friend", listOf(me, friend), isGroup = false),
        )
        assertEquals(
            SocialFailure.UNKNOWN,
            failureOf { fake.leaveGroup(me, "dm", "tok") },
        )
        assertEquals(
            SocialFailure.UNKNOWN,
            failureOf { fake.renameGroup(me, "dm", "X", "tok") },
        )
        assertEquals(
            SocialFailure.NOT_MEMBER,
            failureOf { fake.leaveGroup(stranger, "dm", "tok") },
        )
        Unit
    }

    @Test fun seededGroupRolesNormalizeToCreatorAdmin() = runBlocking {
        val fake = fake()
        fake.seedThread(
            ChatThread(
                "g", "Crew", listOf(friend, me, other), isGroup = true,
            ),
        )
        val thread = fake.threads(me, "tok").single()
        assertTrue(thread.isGroupAdmin(friend))
        assertEquals(GroupMemberRole.MEMBER, thread.roleOf(me))
        assertEquals(friend, thread.createdBy)
        Unit
    }

    // -- Supabase wire shapes --

    private class RecordingHttp(
        val handler: (HttpRequest) -> HttpResponse,
    ) : HttpExecutor {
        val requests = mutableListOf<HttpRequest>()
        override suspend fun execute(
            request: HttpRequest,
        ): HttpResponse {
            requests += request
            return handler(request)
        }
    }

    private fun supabase(http: HttpExecutor) = SupabaseSocialTransport(
        CloudConfig("https://example.supabase.co", "sb_publishable_test"),
        FeatureGates.live(),
        http,
    )

    @Test fun bulletinWireShapes() = runBlocking {
        val http = RecordingHttp { request ->
            when {
                request.url.contains("/profiles") -> HttpResponse(
                    200,
                    """[{"id":"friend","display_name":"Friend"}]""",
                )
                request.method == "GET" -> HttpResponse(
                    200,
                    """[{"id":"p1","author_id":"friend","body":"hi",""" +
                        """"created_at":"2026-12-28T00:00:00Z",""" +
                        """"updated_at":"2026-12-28T00:00:00Z"}]""",
                )
                request.method == "POST" -> HttpResponse(
                    201,
                    """[{"id":"p2","author_id":"me","body":"hello",""" +
                        """"created_at":"2026-12-28T01:00:00Z",""" +
                        """"updated_at":"2026-12-28T01:00:00Z"}]""",
                )
                else -> HttpResponse(204, "")
            }
        }
        val transport = supabase(http)
        val posts = transport.bulletinPosts(me, "tok")
        assertEquals(1, posts.size)
        assertEquals("Friend", posts.single().authorName)
        assertTrue(
            http.requests.first().url.contains(
                "/rest/v1/bulletin_posts?select=*" +
                    "&order=created_at.desc&limit=50",
            ),
        )
        val posted = transport.postBulletin(me, "  hello  ", "tok")
        assertEquals("p2", posted.id)
        val insert = http.requests.first { it.method == "POST" }
        assertTrue(insert.url.endsWith("/rest/v1/bulletin_posts"))
        assertTrue(insert.body!!.contains("\"author_id\":\"me\""))
        assertTrue(insert.body!!.contains("\"body\":\"hello\""))
        transport.deleteBulletinPost(me, "p2", "tok")
        val delete = http.requests.first { it.method == "DELETE" }
        assertTrue(delete.url.contains("id=eq.p2"))
        assertTrue(delete.url.contains("author_id=eq.me"))
        Unit
    }

    @Test fun groupAdminRpcWireShapesAndErrorMapping() = runBlocking {
        val http = RecordingHttp { request ->
            when {
                request.url.contains("/rpc/rename_group_thread") &&
                    request.body!!.contains("Nope") -> HttpResponse(
                    400,
                    """{"message":"only a group admin can rename"}""",
                )
                request.url.contains("/chat_threads") -> HttpResponse(
                    200,
                    """[{"id":"g1","kind":"group","title":"New name",""" +
                        """"icon_image":null,"created_by":"me"}]""",
                )
                request.url.contains("/chat_thread_members") ->
                    HttpResponse(
                        200,
                        """[{"user_id":"me","role":"admin",""" +
                            """"joined_at":"2026-12-01T00:00:00Z",""" +
                            """"muted":false},""" +
                            """{"user_id":"friend","role":"member",""" +
                            """"joined_at":"2026-12-02T00:00:00Z",""" +
                            """"muted":true}]""",
                    )
                else -> HttpResponse(200, "null")
            }
        }
        val transport = supabase(http)
        val renamed = transport.renameGroup(me, "g1", "New name", "tok")
        assertEquals("New name", renamed.title)
        assertTrue(renamed.isGroupAdmin(me))
        assertEquals(GroupMemberRole.MEMBER, renamed.roleOf(friend))
        val renameCall = http.requests.first {
            it.url.contains("/rpc/rename_group_thread")
        }
        assertTrue(renameCall.body!!.contains("\"p_thread_id\":\"g1\""))
        assertTrue(renameCall.body!!.contains("\"p_title\":\"New name\""))

        transport.leaveGroup(me, "g1", "tok")
        assertTrue(
            http.requests.any {
                it.url.endsWith("/rpc/leave_group_thread")
            },
        )
        transport.removeGroupMember(me, "g1", friend, "tok")
        val removeCall = http.requests.first {
            it.url.contains("/rpc/remove_group_member")
        }
        assertTrue(removeCall.body!!.contains("\"p_user_id\":\"friend\""))
        transport.deleteGroup(me, "g1", "tok")
        assertTrue(
            http.requests.any {
                it.url.endsWith("/rpc/delete_group_thread")
            },
        )
        val cleared = transport.setGroupIcon(me, "g1", null, "tok")
        assertNull(cleared.iconImage)
        val iconCall = http.requests.first {
            it.url.contains("/rpc/set_group_icon")
        }
        assertTrue(iconCall.body!!.contains("\"p_icon_image\":null"))

        // Server refusal message maps to NOT_ADMIN (web parity).
        assertEquals(
            SocialFailure.NOT_ADMIN,
            failureOf { transport.renameGroup(me, "g1", "Nope", "tok") },
        )
        Unit
    }

    @Test fun threadsWireCarriesRolesAndIcon() = runBlocking {
        val http = RecordingHttp { request ->
            when {
                request.url.contains("muted=eq.true") ->
                    HttpResponse(200, "[]")
                request.url.contains("/chat_thread_members") ->
                    HttpResponse(
                        200,
                        """[{"thread_id":"g1","user_id":"me",""" +
                            """"role":"admin",""" +
                            """"joined_at":"2026-12-01T00:00:00Z"},""" +
                            """{"thread_id":"g1","user_id":"friend",""" +
                            """"role":"member",""" +
                            """"joined_at":"2026-12-02T00:00:00Z"}]""",
                    )
                else -> HttpResponse(
                    200,
                    """[{"id":"g1","kind":"group","title":"Crew",""" +
                        """"icon_image":"https://example.com/i.png",""" +
                        """"created_by":"me",""" +
                        """"updated_at":"2026-12-28T00:00:00Z"}]""",
                )
            }
        }
        val thread = supabase(http).threads(me, "tok").single()
        assertTrue(thread.isGroupAdmin(me))
        assertEquals(listOf(me, friend), thread.participantIds)
        assertEquals("https://example.com/i.png", thread.iconImage)
        assertEquals(me, thread.createdBy)
        Unit
    }
}
