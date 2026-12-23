package io.github.frxdwashere.knowly.feature.notebooks

import io.github.frxdwashere.knowly.feature.notebooks.data.FileNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookLibrary
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Perf regression: FileNotebookStore used to run whole-notebook JSON
 * serialise/parse + file IO on the caller's dispatcher, and its
 * callers (NotebookController's default scope, the library screen)
 * run on Main — debounced inking saves and library list() janked the
 * UI thread. The store must hop to its IO dispatcher itself.
 */
class NotebookStoreIoTest {

    /** Delegates to a real single-thread dispatcher, counting hops. */
    private class CountingDispatcher(
        private val delegate: CoroutineDispatcher,
    ) : CoroutineDispatcher() {
        val dispatches = AtomicInteger(0)

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatches.incrementAndGet()
            delegate.dispatch(context, block)
        }
    }

    @Test
    fun fileStoreHopsToIoDispatcherForEveryOperation() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("knowly-notebooks-io-test").toFile()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val io = CountingDispatcher(executor.asCoroutineDispatcher())
            val store = FileNotebookStore(dir, ioDispatcher = io)
            val notebook = NotebookLibrary(store).create("Physics", "Science")

            // create() already saved + refreshed (list) through the store.
            val afterCreate = io.dispatches.get()
            assertTrue("save/list must leave the caller thread", afterCreate >= 2)

            assertEquals(1, store.list().size)
            assertNotNull(store.load(notebook.meta.id))
            store.save(notebook)
            store.delete(notebook.meta.id)
            assertNull(store.load(notebook.meta.id))
            assertTrue(
                "list/load/save/delete must each hop to IO",
                io.dispatches.get() >= afterCreate + 5,
            )
        } finally {
            executor.shutdownNow()
            dir.deleteRecursively()
        }
    }

    @Test
    fun concurrentSavesOfSameNotebookDoNotCorruptTheFile() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("knowly-notebooks-race-test").toFile()
        try {
            val store = FileNotebookStore(dir)
            val notebook = NotebookLibrary(store).create("Chemistry", "Science")
            // Debounced-save shape: overlapping saves of the same id on
            // the IO pool must serialise, not race on the .tmp file.
            (1..16).map { n ->
                async {
                    store.save(
                        notebook.copy(
                            meta = notebook.meta.copy(title = "Chemistry $n"),
                        ),
                    )
                }
            }.awaitAll()
            val loaded = store.load(notebook.meta.id)
            assertNotNull(loaded)
            assertTrue(loaded!!.meta.title.startsWith("Chemistry "))
            assertEquals(1, store.list().size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
