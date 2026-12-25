package io.github.frxdwashere.knowly.data.library.importing

/**
 * Single-use, state-bound staged-import previews (Wave 4 slice A, C2).
 *
 * A preview is bound to the exact library state it was computed
 * against: profile, active generation id, and a monotonic library
 * version that every mutating write increments. Confirming consumes
 * the entry atomically — the repository calls [consume] inside its
 * write mutex, before applying — so:
 * - a double tap / concurrent confirm finds the entry gone and applies
 *   at most once;
 * - a preview staged before later study or another import is rejected
 *   as stale instead of overwriting newer data;
 * - a failed or unknown-outcome confirm cannot be retried with the
 *   same preview id (the entry is already consumed); the user
 *   re-previews, which recomputes duplicates/preservation counts.
 *
 * Not thread-safe by itself: callers serialize access (repository write
 * mutex). Pure and unit-tested.
 */
class StagedImportRegistry<H>(
    private val maxStaged: Int = 8,
) {
    /** Library state a preview was computed against. */
    data class Binding(
        val profileId: String,
        val generationId: String?,
        val libraryVersion: Long,
    )

    sealed interface ConsumeResult<out H> {
        data class Ready<H>(val holder: H) : ConsumeResult<H>
        data object Missing : ConsumeResult<Nothing>
        data object Stale : ConsumeResult<Nothing>
    }

    private data class Entry<H>(val holder: H, val binding: Binding)

    private val entries = LinkedHashMap<String, Entry<H>>()

    val size: Int get() = entries.size

    /** Stage [holder] under [previewId], evicting the oldest previews
     *  beyond [maxStaged] instead of clearing everything. */
    fun stage(previewId: String, holder: H, binding: Binding) {
        entries.remove(previewId)
        entries[previewId] = Entry(holder, binding)
        while (entries.size > maxStaged.coerceAtLeast(1)) {
            entries.remove(entries.keys.first())
        }
    }

    /**
     * Atomically remove and return the holder iff the current library
     * state still matches the binding. The entry is removed in every
     * outcome (ready, stale), which is what makes confirm single-use.
     */
    fun consume(
        previewId: String,
        currentProfileId: String,
        currentGenerationId: String?,
        currentLibraryVersion: Long,
    ): ConsumeResult<H> {
        val entry = entries.remove(previewId) ?: return ConsumeResult.Missing
        val binding = entry.binding
        val matches = binding.profileId == currentProfileId &&
            binding.generationId == currentGenerationId &&
            binding.libraryVersion == currentLibraryVersion
        return if (matches) ConsumeResult.Ready(entry.holder) else ConsumeResult.Stale
    }

    /** Binding of a staged preview without consuming it. Callers use
     *  this inside the same lock to learn which profile's current
     *  generation/version to compare against in [consume]. */
    fun bindingOf(previewId: String): Binding? = entries[previewId]?.binding

    fun cancel(previewId: String) {
        entries.remove(previewId)
    }

    fun clear() {
        entries.clear()
    }

    /**
     * Drop only [profileId]'s previews (device erase): a staged
     * preview holds a full copy of incoming content and must not
     * survive its profile's erase, but another profile's preview
     * is not the erase's to discard.
     */
    fun clearProfile(profileId: String) {
        entries.values.removeAll { it.binding.profileId == profileId }
    }
}
