package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.mapping.progressToJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Lifetime XP grants (Track AA): XP earned outside per-answer
 * commits — a finished live room, a duel win bonus — folded into
 * [Progress.xp] / [Progress.lifetimeXp] exactly once.
 *
 * Per-answer commits are orphan-guarded to local deck/question
 * ids, so snapshot-based social play cannot use them; web pays
 * these awards through `recordSession`, which folds XP into
 * progress directly. [KnowlyRepository.grantXp] is the Android
 * equivalent of that fold, without fabricating answered/correct
 * totals, streak, or study days the grant alone does not prove
 * (web's `xpOnly` recordSession path folds XP and stops, too).
 *
 * Once-only ledger: granted `source:idempotencyKey` entries live
 * in the progress row's payload JSON under [XP_GRANT_LEDGER_KEY],
 * beside `appliedSessionIds`. That placement is deliberate:
 * every progress writer preserves unknown payload fields
 * (`progressToJson`), the generation copy carries the whole
 * progress row, and backup export/import round-trips the payload
 * verbatim — so the ledger follows the XP it guards through
 * generation swaps and restores, with no schema migration. The
 * ledger is bounded ([XP_GRANT_LEDGER_CAP], most recent last,
 * like `appliedSessionIds`); an evicted key could in principle
 * re-grant if its award were replayed after that many newer
 * grants, the same accepted bound as session replay.
 */

/** Payload-JSON key holding granted `source:key` entries. */
internal const val XP_GRANT_LEDGER_KEY: String = "appliedXpGrantKeys"

/** Most recent grants remembered; older keys evict (see above). */
internal const val XP_GRANT_LEDGER_CAP: Int = 2048

/** Longest accepted source / idempotency key (payload hygiene). */
internal const val XP_GRANT_MAX_PART_LENGTH: Int = 200

private val XP_GRANT_SOURCE_PATTERN = Regex("[a-z0-9][a-z0-9_.-]*")

/** Outcome of [KnowlyRepository.grantXp]. */
sealed interface XpGrantResult {
    /** Progress after the call (unchanged unless [Granted]). */
    val progress: Progress

    /** This call folded [amount] into progress. */
    data class Granted(
        override val progress: Progress,
        val amount: Int,
    ) : XpGrantResult

    /** Same source+key already granted; nothing changed. */
    data class AlreadyGranted(
        override val progress: Progress,
    ) : XpGrantResult

    /**
     * Refused before any write: demo profile, negative amount,
     * blank/oversized/malformed source or key, or no active
     * generation to grant into. [progress] is the stored
     * progress when known, else empty.
     */
    data class Rejected(
        override val progress: Progress,
    ) : XpGrantResult
}

/**
 * Pure grant transition over one progress row: validates the
 * request, checks the ledger in [payload], and returns the
 * progress + payload to persist. The repository wraps this in
 * the write mutex + a Room transaction and only writes on
 * [XpGrantResult.Granted], so the check-and-fold is atomic
 * against every other progress writer.
 *
 * A zero amount still records its key and reports
 * [XpGrantResult.Granted]: callers use that first-grant signal
 * to log their one activity event even when the award itself
 * paid 0 XP (a finished room with no correct answers).
 */
internal data class XpGrantTransition(
    val result: XpGrantResult,
    /** Payload JSON to store; non-null only when granted. */
    val payloadJson: String?,
)

internal fun applyXpGrant(
    progress: Progress,
    payload: JsonObject?,
    amount: Int,
    source: String,
    idempotencyKey: String,
): XpGrantTransition {
    val cleanSource = source.trim()
    val cleanKey = idempotencyKey.trim()
    if (amount < 0 ||
        cleanSource.length !in 1..XP_GRANT_MAX_PART_LENGTH ||
        !XP_GRANT_SOURCE_PATTERN.matches(cleanSource) ||
        cleanKey.length !in 1..XP_GRANT_MAX_PART_LENGTH
    ) {
        return XpGrantTransition(
            XpGrantResult.Rejected(progress),
            payloadJson = null,
        )
    }
    val ledger = xpGrantLedger(payload)
    val entry = "$cleanSource:$cleanKey"
    if (entry in ledger) {
        return XpGrantTransition(
            XpGrantResult.AlreadyGranted(progress),
            payloadJson = null,
        )
    }
    val after = progress.copy(
        xp = saturatedAdd(progress.xp, amount),
        lifetimeXp = saturatedAdd(progress.lifetimeXp, amount),
    )
    val fields = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
    payload?.forEach { (key, value) -> fields[key] = value }
    fields[XP_GRANT_LEDGER_KEY] = JsonArray(
        (ledger + entry).takeLast(XP_GRANT_LEDGER_CAP)
            .map { JsonPrimitive(it) },
    )
    return XpGrantTransition(
        XpGrantResult.Granted(after, amount),
        // progressToJson overlays the live projection on the
        // payload, preserving the ledger and every unknown field.
        payloadJson = progressToJson(after, JsonObject(fields)).toString(),
    )
}

/** Granted entries from a progress payload; corrupt rows read empty. */
internal fun xpGrantLedger(payload: JsonObject?): List<String> {
    val array = payload?.get(XP_GRANT_LEDGER_KEY) as? JsonArray
        ?: return emptyList()
    return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        .filter { it.isNotBlank() }
        .distinct()
        .takeLast(XP_GRANT_LEDGER_CAP)
}

private fun saturatedAdd(value: Long, amount: Int): Long =
    if (value > Long.MAX_VALUE - amount) {
        Long.MAX_VALUE
    } else {
        (value + amount).coerceAtLeast(0L)
    }
