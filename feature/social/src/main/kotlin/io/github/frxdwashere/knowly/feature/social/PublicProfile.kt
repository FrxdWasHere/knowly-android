package io.github.frxdwashere.knowly.feature.social

import io.github.frxdwashere.knowly.core.identity.AccountId
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Other-user public profile + public library (Track Z), mirroring
 * web `1f31f7c`: ProfileCard (XP / streaks / activity / member
 * since), `published_decks` as the public-by-design library, and
 * remix = a local copy with fresh question ids + attribution
 * (web library.ts / library-logic.ts).
 *
 * Privacy is structural, not cosmetic: `profiles` rows are
 * RLS-readable only by self + accepted friends + pending-request
 * counterparts (+ group-chat co-members); strangers resolve only
 * through the exact-match lookup RPCs, which Android does not call
 * for browsing. A profile the server will not show is
 * [SocialFailure.PROFILE_NOT_AVAILABLE] — never a fabricated card,
 * never fake zeroes. Published decks are the one public surface:
 * any signed-in user may list/read them (authenticated SELECT),
 * which is exactly why publishing is an explicit owner action.
 */

/** One `published_decks` row. [payloadJson] only on single fetch. */
data class PublishedDeck(
    val id: String,
    val ownerId: AccountId,
    val title: String,
    val subject: String? = null,
    val description: String? = null,
    val tags: List<String> = emptyList(),
    val questionCount: Int = 0,
    val remixCount: Int = 0,
    val remixedFromId: String? = null,
    val createdAtEpochMs: Long? = null,
    /** Frozen share snapshot; null in list rows (web list parity). */
    val payloadJson: String? = null,
)

/** Why a profile/deck load failed, for honest UI copy. */
enum class PublicProfileError {
    /** RLS hid it / blocked / no such profile. Indistinguishable. */
    NOT_AVAILABLE,
    /** Network / server / auth failure; retry may work. */
    FAILED,
}

/**
 * State for the viewed other-user (or own) profile panel.
 * [profile] is the already-known card data (from friends/league/
 * activity) so the tap renders instantly; the shell replaces it
 * with the freshly fetched row + decks via
 * SocialRepository.loadPublicProfile. [decks] null = not loaded
 * yet (or no loader wired — [decksUnavailable]); empty = loaded,
 * genuinely no published decks. The two are never conflated.
 */
data class PublicProfileUiState(
    val profile: SocialProfile,
    val decks: List<PublishedDeck>? = null,
    val loading: Boolean = false,
    val error: PublicProfileError? = null,
    val decksError: Boolean = false,
    val decksUnavailable: Boolean = false,
    /** Latest genuinely-known feed event for this user, if any. */
    val recentActivity: ActivityItem? = null,
    val remixingDeckId: String? = null,
    val remixedDeckIds: Set<String> = emptySet(),
    val remixErrorDeckId: String? = null,
)

/** Repository result: profile + decks + recent activity. */
data class PublicProfileBundle(
    val profile: SocialProfile,
    /** Null when the deck list failed; profile still stands. */
    val decks: List<PublishedDeck>?,
    val decksFailed: Boolean = false,
    val recentActivity: ActivityItem? = null,
)

/** Web `ownerLabelForRemix`: @username, else display name, else null. */
fun remixOwnerLabel(profile: SocialProfile?): String? {
    if (profile == null) return null
    if (profile.username.isNotBlank()) return "@${profile.username}"
    return profile.displayName.trim().takeIf { it.isNotEmpty() }
}

/** Web `buildRemixTitle`. */
fun buildRemixTitle(originalTitle: String, ownerLabel: String?): String =
    if (ownerLabel != null) {
        "$originalTitle (remix of $ownerLabel)"
    } else {
        "$originalTitle (remix)"
    }

/** Web `buildRemixDescription`. */
fun buildRemixDescription(
    originalTitle: String,
    originalDescription: String?,
    ownerLabel: String?,
): String {
    val attribution = if (ownerLabel != null) {
        "Remixed from \"$originalTitle\" by $ownerLabel."
    } else {
        "Remixed from \"$originalTitle\"."
    }
    val body = originalDescription?.trim().orEmpty()
    return if (body.isNotEmpty()) "$attribution $body" else attribution
}

/**
 * Build the importable remix copy of a published deck as a
 * [SharedResource], so the shell's existing shared-deck importer
 * (preview → validate → confirm) takes it unchanged. Mirrors web
 * `remixDeck`: attribution title/description, `remix` tag, fresh
 * question ids (edits never touch the original; re-importing a
 * remix cannot collide with the source deck's questions).
 *
 * Returns null when the payload is missing/damaged (not a deck
 * snapshot object with a questions array) — the caller surfaces
 * [SocialFailure.DECK_DAMAGED], never a partial deck.
 */
fun buildRemixResource(
    deck: PublishedDeck,
    ownerLabel: String?,
    newQuestionId: () -> String = { UUID.randomUUID().toString() },
): SharedResource? {
    val payload = deck.payloadJson?.let {
        runCatching { Json.parseToJsonElement(it) }.getOrNull()
    } as? JsonObject ?: return null
    val payloadType = (payload["resourceType"] as? JsonPrimitive)?.content
    if (payloadType != null && payloadType != "deck") return null
    val questions = payload["questions"] as? JsonArray ?: return null
    if (questions.isEmpty()) return null

    val title = buildRemixTitle(deck.title, ownerLabel)
    val description = buildRemixDescription(
        deck.title, deck.description, ownerLabel,
    )
    val existingTags = (payload["tags"] as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.content }
        ?: deck.tags
    val tags = (existingTags + "remix").distinct()

    val freshQuestions = JsonArray(questions.map { element ->
        val question = element as? JsonObject
            ?: return null
        JsonObject(question + ("id" to JsonPrimitive(newQuestionId())))
    })

    val copy = JsonObject(
        payload + mapOf(
            "title" to JsonPrimitive(title),
            "description" to JsonPrimitive(description),
            "tags" to JsonArray(tags.map(::JsonPrimitive)),
            "questions" to freshQuestions,
        ),
    )
    return SharedResource(
        identifier = deck.id,
        title = title,
        resourceType = "deck",
        payloadJson = copy.toString(),
        subject = deck.subject,
        questionCount = questions.size,
    )
}

/**
 * Preview teaser prompts (web `samplePublishedQuestions`): first
 * [count] question texts from a fetched payload, prompts only.
 * Empty when the payload is absent/damaged — the UI says so.
 */
fun samplePublishedQuestions(
    deck: PublishedDeck,
    count: Int = 3,
): List<String> {
    val payload = deck.payloadJson?.let {
        runCatching { Json.parseToJsonElement(it) }.getOrNull()
    } as? JsonObject ?: return emptyList()
    val questions = payload["questions"] as? JsonArray
        ?: return emptyList()
    return questions.take(count).mapNotNull { element ->
        (element as? JsonObject)?.get("question")
            ?.let { it as? JsonPrimitive }?.content
            ?.takeIf { it.isNotBlank() }
    }
}
