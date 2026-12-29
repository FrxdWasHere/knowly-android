package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import io.github.frxdwashere.knowly.core.identity.CloudConfig
import io.github.frxdwashere.knowly.core.identity.CloudFeature
import io.github.frxdwashere.knowly.core.identity.FeatureGates
import io.github.frxdwashere.knowly.core.identity.HttpExecutor
import io.github.frxdwashere.knowly.core.identity.HttpRequest
import io.github.frxdwashere.knowly.core.identity.NetworkPolicy
import io.github.frxdwashere.knowly.core.identity.UrlConnectionHttpExecutor
import io.github.frxdwashere.knowly.core.identity.supabaseHeaders
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Bulletin board + group-chat admin depth (Track AH), mirroring
 * web `chat.ts` (Knowly 5.2 / Item 67).
 *
 * Bulletin: web removed the board from the chat route in 5.2.4
 * but kept the data layer, and the table contract is fully
 * specified there, so Android implements the board against it:
 * `bulletin_posts` (id, author_id, body, created_at,
 * updated_at), text only, 1–1000 chars after trimming, latest
 * [BULLETIN_HISTORY_LIMIT] newest first, no replies and no edit
 * in v1. Visibility is friends-only by RLS — like web
 * `listBulletin`, the list query carries no client-side author
 * filter and lets RLS decide; the repository additionally drops
 * blocked authors so block stays total on this surface too.
 * Posting inserts `author_id = me`; deleting is scoped to
 * `id + author_id = me` in the query itself (own posts only).
 *
 * Moderation report: `chat_reports` has no bulletin-post
 * column (web `ChatReport`), so a bulletin report names the
 * post's author as `reported_user_id` and carries the post id
 * in the reason details (`bulletin_post:<id>`, see
 * [SocialRepository.reportBulletinPost]). That is a record for
 * a human moderator, exactly like web message/user reports —
 * there is no moderation queue UI on either platform.
 *
 * Group admin: member roles live on `chat_thread_members.role`
 * (`member` | `admin`; the group creator is admin). Rename,
 * remove-member, delete-group and set-icon are admin-only
 * SECURITY DEFINER RPCs (`rename_group_thread`,
 * `remove_group_member`, `delete_group_thread`,
 * `set_group_icon`); any member may leave
 * (`leave_group_thread` — an admin leaving hands admin to the
 * earliest-joined remaining member server-side, and the last
 * member out deletes the thread). DMs have no admin surface.
 * Client role checks only decide which controls render; the
 * RPCs re-check against direct-API callers.
 */

/** Web `BULLETIN_MAX_LENGTH`: a post is 1–1000 chars trimmed. */
const val BULLETIN_MAX_LENGTH = 1000

/** Web `BULLETIN_HISTORY_LIMIT`: latest 50 posts listed. */
const val BULLETIN_HISTORY_LIMIT = 50

/** Web `ChatThreadMember.role`. Unknown wire values stay member. */
enum class GroupMemberRole { MEMBER, ADMIN }

fun groupMemberRoleFromWire(raw: String?): GroupMemberRole =
    if (raw == "admin") GroupMemberRole.ADMIN else GroupMemberRole.MEMBER

/** My role in this thread; null when I am not a participant. */
fun ChatThread.roleOf(me: AccountId?): GroupMemberRole? {
    if (me == null || me !in participantIds) return null
    return memberRoles[me] ?: GroupMemberRole.MEMBER
}

/** True only for a group where the server row says I am admin. */
fun ChatThread.isGroupAdmin(me: AccountId?): Boolean =
    isGroup && roleOf(me) == GroupMemberRole.ADMIN

/**
 * Whether [me] may remove [target] from this group (web demo +
 * RPC rules): admin only, never myself (that is Leave), never
 * another admin, target must actually be a member.
 */
fun ChatThread.canRemoveMember(
    me: AccountId?,
    target: AccountId,
): Boolean = isGroupAdmin(me) && target != me &&
    target in participantIds &&
    memberRoles[target] != GroupMemberRole.ADMIN

/** One `bulletin_posts` row (web `BulletinPost`). */
data class BulletinPost(
    val id: String,
    val authorId: AccountId,
    val body: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long = 0L,
    /**
     * Author display name when the transport could resolve the
     * profile row; null renders the honest "Someone" fallback
     * (web chat-view rule), never an invented name.
     */
    val authorName: String? = null,
) {
    fun isMine(me: AccountId?): Boolean = me != null && authorId == me
}

/** Web `validateBulletinBody`: trimmed, 1–1000 chars. */
fun validateBulletinBody(raw: String): String {
    val body = raw.trim()
    require(body.isNotEmpty()) { "bulletin post must not be blank" }
    require(body.length <= BULLETIN_MAX_LENGTH) {
        "bulletin post too long"
    }
    return body
}

/**
 * Bulletin + group-admin transport. Separate interface from
 * [SocialTransport] so this surface owns its contract;
 * [SupabaseSocialTransport] delegates to
 * [SupabaseGroupBulletinTransport] and [FakeSocialTransport]
 * implements it against its own graph (threads/friendships/
 * blocks are shared state there), like study rooms (Track AB).
 */
interface GroupBulletinTransport {
    /** Latest posts from me + friends, newest first (RLS). */
    suspend fun bulletinPosts(
        me: AccountId, accessToken: String,
    ): List<BulletinPost>

    /** Post to the board; body already validated by caller. */
    suspend fun postBulletin(
        me: AccountId, body: String, accessToken: String,
    ): BulletinPost

    /** Delete one of my own posts; others' posts are refused. */
    suspend fun deleteBulletinPost(
        me: AccountId, postId: String, accessToken: String,
    )

    /** Leave a group (any member; last out deletes it). */
    suspend fun leaveGroup(
        me: AccountId, threadId: String, accessToken: String,
    )

    /** Remove a member (admin only, never self/another admin). */
    suspend fun removeGroupMember(
        me: AccountId,
        threadId: String,
        userId: AccountId,
        accessToken: String,
    )

    /** Rename a group (admin only); returns the updated thread. */
    suspend fun renameGroup(
        me: AccountId,
        threadId: String,
        title: String,
        accessToken: String,
    ): ChatThread

    /** Delete a group outright (admin only; cascade server-side). */
    suspend fun deleteGroup(
        me: AccountId, threadId: String, accessToken: String,
    )

    /**
     * Set/clear the group icon image URL (admin only; web
     * `setGroupIcon`). Null clears back to the initial tile.
     * Uploading the image itself is the shell's picker job,
     * exactly like chat attachments (Track AD).
     */
    suspend fun setGroupIcon(
        me: AccountId,
        threadId: String,
        iconImage: String?,
        accessToken: String,
    ): ChatThread
}

/**
 * Real Supabase PostgREST bulletin/group-admin transport.
 * Column/RPC names from web `chat.ts` + `types.ts`
 * (`bulletin_posts`, `chat_threads.icon_image/created_by`,
 * `chat_thread_members.role/joined_at`, the Item 67 RPCs).
 * RPC refusal messages map to the same failures web surfaces
 * ("only a group admin…", "not a member…", "not a group
 * chat…"); anything else throws UNKNOWN. Nothing is faked.
 */
class SupabaseGroupBulletinTransport(
    private val config: CloudConfig,
    gates: FeatureGates,
    private val http: HttpExecutor = UrlConnectionHttpExecutor(),
) : GroupBulletinTransport {

    init {
        // SOCIAL, not a bulletin feature: constructed inside
        // SupabaseSocialTransport (see SupabaseStudyRoomTransport).
        NetworkPolicy.requireConstructable(CloudFeature.SOCIAL, gates, config)
    }

    private val base = config.projectUrl.trimEnd('/')

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun fail(status: Int, body: String = ""): Nothing =
        throw SocialException(
            when {
                body.contains("only a group admin", ignoreCase = true) ->
                    SocialFailure.NOT_ADMIN
                body.contains("not a member", ignoreCase = true) ->
                    SocialFailure.NOT_MEMBER
                status == 401 || status == 403 ->
                    SocialFailure.BLOCKED
                status == 409 -> SocialFailure.CONFLICT
                status == 429 -> SocialFailure.RATE_LIMITED
                else -> SocialFailure.UNKNOWN
            },
        )

    private suspend fun get(
        path: String, accessToken: String,
    ): JsonArray {
        val response = http.execute(
            HttpRequest(
                method = "GET",
                url = "$base$path",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!response.isSuccess) fail(response.status, response.body)
        return Json.parseToJsonElement(response.body) as? JsonArray
            ?: JsonArray(emptyList())
    }

    private suspend fun post(
        path: String, body: String, accessToken: String,
    ): String {
        val response = http.execute(
            HttpRequest(
                method = "POST",
                url = "$base$path",
                headers = supabaseHeaders(
                    config, accessToken,
                    mapOf("Prefer" to "return=representation"),
                ),
                body = body,
            ),
        )
        if (!response.isSuccess) fail(response.status, response.body)
        return response.body
    }

    private suspend fun rpc(
        name: String, body: String, accessToken: String,
    ): String = post("/rest/v1/rpc/$name", body, accessToken)

    private fun str(row: JsonObject, key: String): String? =
        (row[key] as? JsonPrimitive)
            ?.takeIf { it !is JsonNull }
            ?.content

    private fun epochMs(value: String?): Long = value?.let {
        runCatching {
            java.time.OffsetDateTime.parse(it).toInstant()
                .toEpochMilli()
        }.getOrNull()
    } ?: 0L

    private fun postFromRow(row: JsonObject): BulletinPost =
        BulletinPost(
            id = str(row, "id")
                ?: throw SocialException(SocialFailure.UNKNOWN),
            authorId = AccountId(
                str(row, "author_id")
                    ?: throw SocialException(SocialFailure.UNKNOWN),
            ),
            body = str(row, "body").orEmpty(),
            createdAtEpochMs = epochMs(str(row, "created_at")),
            updatedAtEpochMs = epochMs(str(row, "updated_at")),
        )

    /** Display names for post authors; missing rows stay absent. */
    private suspend fun authorNames(
        ids: Collection<AccountId>, accessToken: String,
    ): Map<AccountId, String> {
        val wanted = ids.map { it.value }.distinct()
        if (wanted.isEmpty()) return emptyMap()
        val rows = runCatching {
            get(
                "/rest/v1/profiles?select=id,display_name" +
                    "&id=in.(${wanted.joinToString(",") { enc(it) }})",
                accessToken,
            )
        }.getOrDefault(JsonArray(emptyList()))
        return rows.mapNotNull { element ->
            val row = element.jsonObject
            val id = str(row, "id") ?: return@mapNotNull null
            val name = str(row, "display_name")
                ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            AccountId(id) to name
        }.toMap()
    }

    override suspend fun bulletinPosts(
        me: AccountId, accessToken: String,
    ): List<BulletinPost> {
        // Web listBulletin: no author filter, RLS is friends-only.
        val rows = get(
            "/rest/v1/bulletin_posts?select=*" +
                "&order=created_at.desc&limit=$BULLETIN_HISTORY_LIMIT",
            accessToken,
        )
        val posts = rows.map { postFromRow(it.jsonObject) }
        val names = authorNames(posts.map { it.authorId }, accessToken)
        return posts.map { it.copy(authorName = names[it.authorId]) }
    }

    override suspend fun postBulletin(
        me: AccountId, body: String, accessToken: String,
    ): BulletinPost {
        val response = post(
            "/rest/v1/bulletin_posts",
            buildJsonObject {
                put("author_id", me.value)
                put("body", validateBulletinBody(body))
            }.toString(),
            accessToken,
        )
        val row = (Json.parseToJsonElement(response) as? JsonArray)
            ?.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.UNKNOWN)
        val names = authorNames(listOf(me), accessToken)
        return postFromRow(row).copy(authorName = names[me])
    }

    override suspend fun deleteBulletinPost(
        me: AccountId, postId: String, accessToken: String,
    ) {
        // Own rows only, scoped in the query itself (web parity).
        val response = http.execute(
            HttpRequest(
                method = "DELETE",
                url = "$base/rest/v1/bulletin_posts" +
                    "?id=eq.${enc(postId)}" +
                    "&author_id=eq.${enc(me.value)}",
                headers = supabaseHeaders(config, accessToken),
            ),
        )
        if (!response.isSuccess) fail(response.status, response.body)
    }

    override suspend fun leaveGroup(
        me: AccountId, threadId: String, accessToken: String,
    ) {
        rpc(
            "leave_group_thread",
            buildJsonObject { put("p_thread_id", threadId) }
                .toString(),
            accessToken,
        )
    }

    override suspend fun removeGroupMember(
        me: AccountId,
        threadId: String,
        userId: AccountId,
        accessToken: String,
    ) {
        if (userId == me) {
            throw SocialException(SocialFailure.SELF_ACTION)
        }
        rpc(
            "remove_group_member",
            buildJsonObject {
                put("p_thread_id", threadId)
                put("p_user_id", userId.value)
            }.toString(),
            accessToken,
        )
    }

    override suspend fun renameGroup(
        me: AccountId,
        threadId: String,
        title: String,
        accessToken: String,
    ): ChatThread {
        rpc(
            "rename_group_thread",
            buildJsonObject {
                put("p_thread_id", threadId)
                put("p_title", validateGroupTitle(title))
            }.toString(),
            accessToken,
        )
        return threadById(me, threadId, accessToken)
    }

    override suspend fun deleteGroup(
        me: AccountId, threadId: String, accessToken: String,
    ) {
        rpc(
            "delete_group_thread",
            buildJsonObject { put("p_thread_id", threadId) }
                .toString(),
            accessToken,
        )
    }

    override suspend fun setGroupIcon(
        me: AccountId,
        threadId: String,
        iconImage: String?,
        accessToken: String,
    ): ChatThread {
        rpc(
            "set_group_icon",
            buildJsonObject {
                put("p_thread_id", threadId)
                if (iconImage == null) {
                    put("p_icon_image", JsonNull)
                } else {
                    put("p_icon_image", iconImage)
                }
            }.toString(),
            accessToken,
        )
        return threadById(me, threadId, accessToken)
    }

    /**
     * One thread with member roles/icon (web `getThread` +
     * `listThreadMembers`); NOT_MEMBER when RLS hides it.
     */
    private suspend fun threadById(
        me: AccountId, threadId: String, accessToken: String,
    ): ChatThread {
        val rows = get(
            "/rest/v1/chat_threads?select=*" +
                "&id=eq.${enc(threadId)}&limit=1",
            accessToken,
        )
        val row = rows.firstOrNull()?.jsonObject
            ?: throw SocialException(SocialFailure.NOT_MEMBER)
        val memberRows = get(
            "/rest/v1/chat_thread_members" +
                "?select=user_id,role,joined_at,muted" +
                "&thread_id=eq.${enc(threadId)}" +
                "&order=joined_at.asc",
            accessToken,
        )
        val participants = memberRows.mapNotNull {
            str(it.jsonObject, "user_id")?.let(::AccountId)
        }
        val roles = memberRows.mapNotNull { element ->
            val member = element.jsonObject
            val userId = str(member, "user_id")
                ?: return@mapNotNull null
            AccountId(userId) to
                groupMemberRoleFromWire(str(member, "role"))
        }.toMap()
        val muted = memberRows.any { element ->
            val member = element.jsonObject
            str(member, "user_id") == me.value &&
                str(member, "muted") == "true"
        }
        return ChatThread(
            id = threadId,
            title = str(row, "title").orEmpty(),
            participantIds = participants,
            isGroup = str(row, "kind") == "group" ||
                participants.size > 2,
            muted = muted,
            memberRoles = roles,
            iconImage = str(row, "icon_image")
                ?.takeIf { it.isNotBlank() },
            createdBy = str(row, "created_by")?.let(::AccountId),
        )
    }
}
