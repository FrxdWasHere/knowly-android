package io.github.frxdwashere.knowly.feature.social

import java.net.URLDecoder
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Share-link opening (web `1f31f7c` src/lib/share-links.ts +
 * share-url.ts). The identifier in a `/share/<identifier>` URL is
 * either a 43-char base64url token (32 random bytes, stored in
 * `share_links.share_token`) or a custom slug (`custom_slug`); the
 * row `id` is NOT the token. Reading goes through the
 * `read_shared_resource(p_token)` RPC, which enforces visibility /
 * allowed-emails / expiry server-side — the client never reads the
 * `share_links` table directly for someone else's link.
 */
object ShareTokenParser {
    private val TOKEN = Regex("^[A-Za-z0-9_-]{43}$")
    private val SLUG = Regex("^[a-z0-9](?:[a-z0-9-]{1,38}[a-z0-9])$")

    fun isValidIdentifier(value: String): Boolean =
        TOKEN.matches(value) || SLUG.matches(value)

    /**
     * Extract the share identifier from whatever the user pasted or
     * the OS delivered: a bare token/slug, a web
     * `https://…/share/<id>` URL, or the app deep link
     * `knowly://share/<id>`. Returns null for anything else
     * (including `knowly://auth/…` callbacks, which are not shares).
     */
    fun parse(input: String?): String? {
        val raw = input?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (isValidIdentifier(raw)) return raw
        val withoutQuery = raw.substringBefore('?').substringBefore('#')
            .trimEnd('/')
        val segment = when {
            withoutQuery.startsWith("knowly://share/", ignoreCase = true) ->
                withoutQuery.substringAfter("://").substringAfter('/')
            withoutQuery.contains("://") -> {
                val path = withoutQuery.substringAfter("://")
                    .substringAfter('/', "")
                val parts = path.split('/').filter { it.isNotEmpty() }
                val shareIndex = parts.indexOf("share")
                if (shareIndex < 0 || shareIndex + 1 >= parts.size) {
                    return null
                }
                parts[shareIndex + 1]
            }
            else -> return null
        }
        val decoded = runCatching {
            URLDecoder.decode(segment, "UTF-8")
        }.getOrDefault(segment)
        return decoded.takeIf { isValidIdentifier(it) }
    }
}

/**
 * A shared resource as returned by `read_shared_resource`:
 * `{title, resourceType, payload}` where payload is the frozen
 * share snapshot (web share-content.ts). [payloadJson] is kept
 * verbatim for the library importer; the preview fields are parsed
 * out of it and stay null when absent — never invented.
 */
data class SharedResource(
    val identifier: String,
    val title: String,
    val resourceType: String,
    val payloadJson: String,
    val subject: String? = null,
    val questionCount: Int? = null,
) {
    val isDeck: Boolean get() = resourceType == "deck"

    companion object {
        /** Parse an RPC row; null when it is not a readable resource. */
        fun fromRpc(identifier: String, row: JsonObject?): SharedResource? {
            if (row == null) return null
            val title = row["title"]?.jsonPrimitive?.content
                ?.takeIf { it.isNotBlank() } ?: return null
            val resourceType = row["resourceType"]?.jsonPrimitive?.content
                ?.takeIf { it.isNotBlank() } ?: return null
            val payload = row["payload"] as? JsonObject ?: return null
            // Web rejects a snapshot whose type disagrees with the row.
            val payloadType = payload["resourceType"]
                ?.jsonPrimitive?.content
            if (payloadType != null && payloadType != resourceType) {
                return null
            }
            return SharedResource(
                identifier = identifier,
                title = title,
                resourceType = resourceType,
                payloadJson = payload.toString(),
                subject = payload["subject"]?.jsonPrimitive?.content
                    ?.takeIf { it.isNotBlank() },
                questionCount = (payload["questions"] as? JsonArray)?.size,
            )
        }

        fun fromRpcJson(identifier: String, body: String): SharedResource? {
            val element = runCatching {
                Json.parseToJsonElement(body)
            }.getOrNull()
            return fromRpc(identifier, element as? JsonObject)
        }
    }
}

/**
 * Deck-import JSON for a shared deck snapshot: the snapshot
 * envelope fields (`version`, `resourceType`, `color`) are not
 * deck-import fields (the importer rejects unknown fields), so
 * they are stripped and everything else — title, subject, tags,
 * questions — passes through verbatim for the library importer's
 * own validation. Null when the payload is not a deck snapshot
 * object with a questions array; the importer still decides
 * validity, this never fabricates a deck.
 */
fun sharedDeckImportJson(resource: SharedResource): String? {
    if (!resource.isDeck) return null
    val payload = runCatching {
        Json.parseToJsonElement(resource.payloadJson)
    }.getOrNull() as? JsonObject ?: return null
    if (payload["questions"] !is JsonArray) return null
    val fields = payload.filterKeys {
        it !in setOf("version", "resourceType", "color")
    }
    return JsonObject(fields).toString()
}

/** Why opening a pasted/deep-linked share failed, for honest UI copy. */
enum class ShareOpenError { INVALID_LINK, NOT_FOUND, FAILED }

/**
 * League week key: Monday of the local week containing [date], as
 * YYYY-MM-DD (web league-logic.ts `weekStartKey`). Standings are
 * scoped to exactly this `week_start`; other weeks never mix in.
 */
fun leagueWeekStartKey(date: LocalDate = LocalDate.now()): String =
    date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()

/**
 * Competition ranking ("1224", web `rankLeague`): XP desc, equal XP
 * shares a rank, ties ordered by display name for a stable board.
 */
fun rankLeagueEntries(entries: List<LeagueEntry>): List<LeagueEntry> {
    val sorted = entries.sortedWith(
        compareByDescending<LeagueEntry> { it.xp }
            .thenBy { it.profile.displayName.ifBlank { it.profile.accountId.value } },
    )
    var rank = 0
    var previousXp: Int? = null
    return sorted.mapIndexed { index, entry ->
        if (previousXp == null || entry.xp != previousXp) {
            rank = index + 1
            previousXp = entry.xp
        }
        entry.copy(rank = rank)
    }
}
