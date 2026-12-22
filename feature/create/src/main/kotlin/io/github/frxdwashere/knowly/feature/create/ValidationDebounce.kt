package io.github.frxdwashere.knowly.feature.create

import kotlinx.coroutines.delay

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
 */
internal class ValidationDebouncer<T, R>(
    initialDraft: T,
    private val validate: (T) -> R,
) {
    /** Draft [result] was computed from. */
    var validatedDraft: T = initialDraft
        private set

    /** Latest validation result, starting with the initial draft. */
    var result: R = validate(initialDraft)
        private set

    fun needsValidation(draft: T): Boolean = draft != validatedDraft

    /** Validate [draft] right now, superseding any pending debounce. */
    fun validateNow(draft: T): R {
        validatedDraft = draft
        result = validate(draft)
        return result
    }

    /**
     * Wait [delayMs], then validate [draft] unless it was already
     * validated meanwhile (e.g. flushed by a save). Returns the new
     * result, or null when no validation was needed. Cancellation
     * during the wait — the next keystroke restarting the effect —
     * means [validate] is never called for the superseded draft.
     */
    suspend fun validateAfterQuietPeriod(
        draft: T,
        delayMs: Long = VALIDATION_DEBOUNCE_MS,
    ): R? {
        if (!needsValidation(draft)) return null
        delay(delayMs)
        if (!needsValidation(draft)) return null
        return validateNow(draft)
    }
}
