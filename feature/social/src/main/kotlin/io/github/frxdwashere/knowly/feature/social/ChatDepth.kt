package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId

/**
 * Chat depth (Track AC), mirroring web chat-actions.ts /
 * chat-organize.ts / chat-express.ts. Pure helpers only; writes go
 * through [SocialTransport] so RLS/RPC rules stay server-side:
 * edit/delete-for-me/pin/mute/group ops are SECURITY DEFINER RPCs
 * (no direct UPDATE on chat_messages/chat_thread_members — an
 * own-row update policy would let a client rewrite role/sender),
 * reactions insert/delete only own rows, unsend deletes only own
 * row (sender_id filter + RLS), search is scoped to my thread ids.
 * Archive does not exist on web (no archived column/UI) — not
 * invented here. Media send needs storage upload + picker wiring
 * outside feature/social; kind/attachment are parsed and rendered
 * as a labelled placeholder, never a fake image.
 */
const val CHAT_UNSEND_WINDOW_MS: Long = 60 * 60 * 1000L
const val CHAT_REPLY_QUOTE_MAX = 120
const val CHAT_MESSAGE_MAX = 2000
const val CHAT_GROUP_TITLE_MAX = 100
const val CHAT_GROUP_MEMBER_CAP = 20
const val CHAT_SEARCH_LIMIT = 50

val CHAT_REACTION_EMOJIS = listOf("❤️", "😂", "👍", "🔥", "😮", "😢", "🎉", "👏")

fun canUnsend(message: ChatMessage, me: AccountId?, nowEpochMs: Long): Boolean =
    me != null && message.authorId == me &&
        nowEpochMs - message.sentAtEpochMs <= CHAT_UNSEND_WINDOW_MS

fun quoteExcerpt(body: String, maxLength: Int = CHAT_REPLY_QUOTE_MAX): String {
    val flat = body.replace(Regex("\\s+"), " ").trim()
    return if (flat.length <= maxLength) flat
    else flat.take(maxLength).trimEnd() + "…"
}

fun filterDeletedForMe(
    messages: List<ChatMessage>,
    me: AccountId,
): List<ChatMessage> = messages.filter { me !in it.deletedFor }

fun groupReactions(
    reactions: List<ChatReaction>,
    messageId: String,
    me: AccountId?,
): List<GroupedReaction> = reactions
    .filter { it.messageId == messageId }
    .groupBy { it.emoji }
    .map { (emoji, rows) ->
        GroupedReaction(emoji, rows.size, rows.any { it.userId == me })
    }
    .sortedWith(compareByDescending<GroupedReaction> { it.count }.thenBy { it.emoji })

/** Escape a raw query for a PostgREST ilike pattern (web parity). */
fun escapeIlikePattern(raw: String): String =
    raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

fun searchChatMessagesLocal(
    messages: List<ChatMessage>,
    query: String,
    limit: Int = CHAT_SEARCH_LIMIT,
): List<ChatMessage> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    return messages
        .filter { it.body.lowercase().contains(q) }
        .sortedByDescending { it.sentAtEpochMs }
        .take(limit)
}

/** Validated group picks: distinct, not me, cap incl. creator. */
fun validateGroupMemberIds(
    selected: List<AccountId>,
    me: AccountId,
): List<AccountId> {
    val ids = selected.distinct().filter { it != me }
    require(ids.isNotEmpty()) { "pick at least one friend" }
    require(ids.size + 1 <= CHAT_GROUP_MEMBER_CAP) {
        "groups hold at most $CHAT_GROUP_MEMBER_CAP people"
    }
    return ids
}

fun validateChatBody(raw: String): String {
    val body = raw.trim()
    require(body.isNotEmpty()) { "message must not be blank" }
    require(body.length <= CHAT_MESSAGE_MAX) { "message too long" }
    return body
}

fun validateGroupTitle(raw: String): String {
    val title = raw.trim()
    require(title.isNotEmpty()) { "group title must not be blank" }
    require(title.length <= CHAT_GROUP_TITLE_MAX) { "group title too long" }
    return title
}
