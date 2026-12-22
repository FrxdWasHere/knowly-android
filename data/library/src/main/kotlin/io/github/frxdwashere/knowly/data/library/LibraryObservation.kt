package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.data.library.db.ProfilePointerEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Active generation ids from pointer emissions, deduplicated.
 *
 * The pointer row changes on every mutating write (library-version
 * bump, updated-at), so observing it raw makes `flatMapLatest`
 * cancel and resubscribe every content flow — re-querying decks,
 * questions, and cards — even though the generation never changed.
 * Content changes already re-emit through the generation-scoped
 * table flows, and no observed state carries pointer fields
 * (version/previous/updated-at), so collapsing pointer emissions to
 * generation changes preserves emission semantics exactly while
 * resubscribing only on a real generation swap (or first
 * creation/removal of the pointer).
 */
internal fun Flow<ProfilePointerEntity?>.distinctActiveGenerationIds():
    Flow<String?> =
    map { it?.activeGenerationId }.distinctUntilChanged()

/**
 * Generations already proven to need no legacy structured-blob
 * promotion (promotion marker present, promotion just performed, or
 * no promoted `state:*` blobs present).
 *
 * `ensureProfile`/promotion checks run on nearly every repository
 * operation under the write mutex; without this gate each one paid
 * a database round-trip (previously: loading every opaque blob).
 * Keying by generation id is safe because legacy blobs can only
 * arrive via import/copy, which always lands in a brand-new
 * generation id — a checked generation cannot gain promoted blobs
 * afterwards. A generation whose blobs exist but fail to
 * parse/promote is deliberately NOT marked, preserving the previous
 * retry-on-next-call behaviour for corrupt data.
 *
 * Not thread-safe: callers hold the repository write mutex.
 * Bounded: when full the set clears and generations simply recheck
 * with one EXISTS query.
 */
internal class LegacyPromotionGate(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private val checkedGenerationIds = LinkedHashSet<String>()

    fun isChecked(generationId: String): Boolean =
        generationId in checkedGenerationIds

    fun markChecked(generationId: String) {
        if (generationId in checkedGenerationIds) return
        if (checkedGenerationIds.size >= maxEntries) {
            checkedGenerationIds.clear()
        }
        checkedGenerationIds += generationId
    }

    private companion object {
        const val DEFAULT_MAX_ENTRIES: Int = 16
    }
}
