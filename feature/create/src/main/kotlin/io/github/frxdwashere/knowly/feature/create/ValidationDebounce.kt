package io.github.frxdwashere.knowly.feature.create

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Quiet period before an editor revalidates the whole draft.
 * Typing updates the draft on every keystroke; validating a large
 * deck/module/course on each one is wasted work, so live validation
 * waits for a short pause. Saving always validates immediately via
 * [ValidationDebouncer.validateNow] (and the gateway revalidates).
 */
internal const val VALIDATION_DEBOUNCE_MS: Long = 300L

/**
 * Debounces whole-draft validation for one editor session.
 *
 * The initial draft is validated synchronously in the constructor so
 * the issue list and save-button state are correct on first frame,
 * exactly as before debouncing. Later drafts are validated by
 * [validateAfterQuietPeriod], which the UI drives from a
 * `LaunchedEffect(draft)`: each new keystroke cancels the previous
 * effect, so a burst of edits coalesces into one validation of the
 * latest draft. [validateNow] flushes immediately (save path); a
 * quiet-period call already sleeping for that same draft then
 * returns null instead of validating twice.
 *
 * The quiet-period validation itself runs on [dispatcher]
 * ([Dispatchers.Default] in the app): whole-draft validation walks
 * every question/block with regex checks, and on the main thread it
 * landed 300 ms after typing stopped — the same pause in which the
 * autosave encode also used to run — competing with the next
 * keystroke/scroll for the frame. [validateNow] stays synchronous
 * on the caller's thread because the save path needs its result
 * before it can proceed. A generation counter keeps the two from
 * racing: a save flush that lands while a quiet-period validation
 * is computing supersedes it, and the stale result is discarded
 * instead of overwriting the fresher one.
 */
internal class ValidationDebouncer<T, R>(
    initialDraft: T,
    // Before [validate] so existing trailing-lambda call sites keep
    // binding to the validator, not the dispatcher.
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val validate: (T) -> R,
) {
    /** Draft [result] was computed from. */
    var validatedDraft: T = initialDraft
        private set

    /** Latest validation result, starting with the initial draft. */
    var result: R = validate(initialDraft)
        private set

    /**
     * Bumped by every validation that publishes (or starts, for the
     * quiet-period path). A quiet-period result only publishes if
     * its generation is still current when the compute finishes.
     * Touched only on the caller's thread: the background compute
     * itself reads/writes no debouncer state.
     */
    private var generation: Int = 0

    fun needsValidation(draft: T): Boolean = draft != validatedDraft

    /** Validate [draft] right now, superseding any pending debounce. */
    fun validateNow(draft: T): R {
        generation++
        validatedDraft = draft
        result = validate(draft)
        return result
    }

    /**
     * Wait [delayMs], then validate [draft] on [dispatcher] unless
     * it was already validated meanwhile (e.g. flushed by a save).
     * Returns the new result, or null when no validation was needed
     * or a newer validation superseded this one while it computed.
     * Cancellation during the wait — the next keystroke restarting
     * the effect — means [validate] is never called for the
     * superseded draft; cancellation during the compute discards
     * its result the same way.
     */
    suspend fun validateAfterQuietPeriod(
        draft: T,
        delayMs: Long = VALIDATION_DEBOUNCE_MS,
    ): R? {
        if (!needsValidation(draft)) return null
        delay(delayMs)
        if (!needsValidation(draft)) return null
        val startedAt = ++generation
        val fresh = withContext(dispatcher) { validate(draft) }
        if (startedAt != generation) return null
        validatedDraft = draft
        result = fresh
        return fresh
    }
}
