package io.github.frxdwashere.knowly.feature.create

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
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
                debouncer.validateAfterQuietPeriod("a", delayMs = 600)
            }
            delay(10)
            pending.cancel()
            pending = launch {
                debouncer.validateAfterQuietPeriod("ab", delayMs = 600)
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
                    debouncer.validateAfterQuietPeriod("ab", delayMs = 600)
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
    fun `quiet period validation runs on the injected dispatcher`() =
        runBlocking {
            val executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "validation-worker")
            }
            try {
                val threads = mutableListOf<String>()
                val debouncer = ValidationDebouncer(
                    "a",
                    dispatcher = executor.asCoroutineDispatcher(),
                ) { draft: String ->
                    synchronized(threads) {
                        threads += Thread.currentThread().name
                    }
                    listOf(draft)
                }
                // Initial validation is synchronous on the caller,
                // not the worker. (Exact caller thread name is not
                // asserted: runBlocking renames its thread with the
                // coroutine id under debug probes in Gradle tests.)
                assertEquals(
                    1,
                    synchronized(threads) { threads.size },
                )
                assertTrue(
                    synchronized(threads) { threads.single() } !=
                        "validation-worker",
                )
                val result =
                    debouncer.validateAfterQuietPeriod("ab", delayMs = 1)
                assertEquals(listOf("ab"), result)
                // Prefix, not equality: debug probes append
                // " @coroutine#n" to the worker thread name too.
                assertTrue(
                    synchronized(threads) { threads.last() }
                        .startsWith("validation-worker"),
                )
                assertEquals(listOf("ab"), debouncer.result)
            } finally {
                executor.shutdownNow()
            }
        }

    @Test
    fun `save flush during quiet compute discards the stale result`() =
        runBlocking {
            val computeStarted = CountDownLatch(1)
            val releaseCompute = CountDownLatch(1)
            val debouncer = ValidationDebouncer("a") { draft: String ->
                if (draft == "ab") {
                    computeStarted.countDown()
                    // Hold the quiet-period compute open so the save
                    // flush below lands while it is still running.
                    releaseCompute.await(5, TimeUnit.SECONDS)
                }
                listOf(draft)
            }
            // Off the runBlocking thread: the latch wait below blocks
            // it, and the quiet period must still be able to start.
            val quiet = async(Dispatchers.Default) {
                debouncer.validateAfterQuietPeriod("ab", delayMs = 1)
            }
            assertTrue(computeStarted.await(5, TimeUnit.SECONDS))
            // Save path flushes a newer draft synchronously.
            assertEquals(listOf("abc"), debouncer.validateNow("abc"))
            releaseCompute.countDown()

            // The stale quiet-period result must not overwrite it.
            assertNull(quiet.await())
            assertEquals(listOf("abc"), debouncer.result)
            assertFalse(debouncer.needsValidation("abc"))
            assertTrue(debouncer.needsValidation("ab"))
        }

    @Test
    fun `default debounce is about 300ms`() {
        assertEquals(300L, VALIDATION_DEBOUNCE_MS)
    }
}
