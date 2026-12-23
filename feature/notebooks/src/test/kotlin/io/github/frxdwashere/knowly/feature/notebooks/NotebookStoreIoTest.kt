package io.github.frxdwashere.knowly.feature.notebooks

import io.github.frxdwashere.knowly.feature.notebooks.data.FileBundleMediaStore
import io.github.frxdwashere.knowly.feature.notebooks.data.FileNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookBundleCodec
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookLibrary
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePage
import io.github.frxdwashere.knowly.feature.notebooks.model.Notebook
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookMeta
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun libraryImportExportDuplicateSearchHopToIoDispatcher() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("knowly-library-io-test").toFile()
        val executor = Executors.newSingleThreadExecutor()
        try {
            // Counting dispatcher on the library only; the store keeps
            // its own IO, so each dispatch counted here is codec /
            // media-store / scan work leaving the caller's thread.
            val io = CountingDispatcher(executor.asCoroutineDispatcher())
            val store = FileNotebookStore(dir)
            val library = NotebookLibrary(store, ioDispatcher = io)
            val source = Notebook(
                NotebookMeta(id = "nb1", title = "Biology", pageIds = listOf("pg1")),
                listOf(
                    NotePage(
                        id = "pg1",
                        notebookId = "nb1",
                        elements = listOf(
                            NoteElement.ImageBox(
                                id = "el1", x = 0.0, y = 0.0,
                                width = 100.0, height = 80.0,
                                src = "data:image/png;base64,iVBORw0KGgo=",
                            ),
                        ),
                    ),
                ),
            )
            val bundle = NotebookBundleCodec.exportJson(source)

            val imported = library.importBundle(
                bundle.toByteArray(Charsets.UTF_8), isZip = false,
            )
            assertTrue("import codec must leave the caller thread", io.dispatches.get() >= 1)
            assertEquals(1, imported.extractedMedia)
            val image = imported.notebook.pages.single().elements.single()
                as NoteElement.ImageBox
            assertTrue(image.src.startsWith("media:"))
            val mediaFile = (store.media as FileBundleMediaStore)
                .fileFor(image.src.removePrefix("media:"))
            assertNotNull("extracted media must be written to the media store", mediaFile)

            var before = io.dispatches.get()
            val exported = library.exportJson(imported.notebook.meta.id)
            assertTrue("export codec must leave the caller thread", io.dispatches.get() > before)
            assertTrue(exported!!.contains("data:image/png;base64,"))

            before = io.dispatches.get()
            assertNotNull(library.exportZip(imported.notebook.meta.id))
            assertTrue("zip export must leave the caller thread", io.dispatches.get() > before)

            before = io.dispatches.get()
            val copy = library.duplicate(imported.notebook.meta.id)
            assertTrue("duplicate remap must leave the caller thread", io.dispatches.get() > before)
            assertEquals("Biology copy", copy!!.meta.title)

            before = io.dispatches.get()
            assertEquals(2, library.search("biology").size)
            assertTrue("search scan must leave the caller thread", io.dispatches.get() > before)
        } finally {
            executor.shutdownNow()
            dir.deleteRecursively()
        }
    }

    @Test
    fun constructionDoesNoIoAndReadsTolerateMissingDirectories() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("knowly-store-lazy-test").toFile()
        try {
            // Hosts build the store/media store inside remember {} on
            // Main: construction must not mkdir, and reads against a
            // never-written tree must be empty, not crash.
            val root = File(dir, "nested/root")
            val store = FileNotebookStore(root)
            val media = FileBundleMediaStore(File(root, "media"))
            assertFalse(root.exists())
            assertEquals(0, store.list().size)
            assertNull(store.load("missing"))
            store.delete("missing")
            assertNull(media.read("missing"))
            assertNull(media.fileFor("missing"))
            assertFalse("reads must not create the tree", root.exists())

            // First writes create the directories lazily.
            val notebook = NotebookLibrary(store).create("Physics", "Science")
            assertEquals(1, store.list().size)
            assertNotNull(store.load(notebook.meta.id))
            val mediaId = media.write(byteArrayOf(1, 2, 3), "image/png")
            assertNotNull(media.fileFor(mediaId))
            assertEquals(3, media.read(mediaId)!!.first.size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
