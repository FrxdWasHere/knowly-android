package io.github.frxdwashere.knowly.feature.create

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Editor validation debounce: initial draft validates immediately,
 * a burst of edits coalesces into one validation of the latest
 * draft (the UI cancels the previous LaunchedEffect on each
 * keystroke), and validateNow (save) flushes without a second
 * validation from the still-pending quiet period.
 */
class ValidationDebounceTest {

    @Test
    fun `initial draft is validated immediately and not again`() =
        runBlocking {
            val validated = mutableListOf<String>()
            val debouncer = ValidationDebouncer("a") { draft ->
                validated += draft
                listOf(draft)
            }

            assertEquals(listOf("a"), debouncer.result)
            assertEquals(listOf("a"), validated)
            assertFalse(debouncer.needsValidation("a"))
            assertTrue(debouncer.needsValidation("ab"))
            // Quiet period for the already-validated draft is a no-op.
            assertNull(debouncer.validateAfterQuietPeriod("a", delayMs = 1))
            assertEquals(listOf("a"), validated)
        }

    @Test
    fun `burst of edits coalesces into one validation of latest draft`() =
        runBlocking {
            val validated = mutableListOf<String>()
            val debouncer = ValidationDebouncer("") { draft ->
                validated += draft
                listOf(draft)
            }

            // Simulate LaunchedEffect(draft) restarting per keystroke:
            // each new draft cancels the previous pending validation.
            var pending = launch {
                debouncer.validateAfterQuietPeriod("a", delayMs = 60)
            }
            delay(10)
            pending.cancel()
            pending = launch {
                debouncer.validateAfterQuietPeriod("ab", delayMs = 60)
            }
            delay(10)
            pending.cancel()
            val result = debouncer.validateAfterQuietPeriod("abc", delayMs = 60)

            assertEquals(listOf("abc"), result)
            // Initial + latest only; superseded drafts never validated.
            assertEquals(listOf("", "abc"), validated)
            assertFalse(debouncer.needsValidation("abc"))
        }

    @Test
    fun `validateNow flushes immediately and pending period does not revalidate`() =
        runBlocking {
            val validated = mutableListOf<String>()
            val debouncer = ValidationDebouncer("a") { draft ->
                validated += draft
                listOf(draft)
            }

            var quietResult: List<String>? = listOf("not-run")
            val pending = launch {
                quietResult =
                    debouncer.validateAfterQuietPeriod("ab", delayMs = 60)
            }
            delay(10)
            // Save path: immediate, no waiting for the quiet period.
            assertEquals(listOf("ab"), debouncer.validateNow("ab"))
            pending.join()

            assertNull(quietResult)
            assertEquals(listOf("a", "ab"), validated)
            assertEquals(listOf("ab"), debouncer.result)
        }

    @Test
    fun `default debounce is about 300ms`() {
        assertEquals(300L, VALIDATION_DEBOUNCE_MS)
    }
}
