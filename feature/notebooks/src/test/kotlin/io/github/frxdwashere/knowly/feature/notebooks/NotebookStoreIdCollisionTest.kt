package io.github.frxdwashere.knowly.feature.notebooks

import io.github.frxdwashere.knowly.feature.notebooks.data.FileBundleMediaStore
import io.github.frxdwashere.knowly.feature.notebooks.data.FileNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookBundleCodec
import io.github.frxdwashere.knowly.feature.notebooks.model.NotePage
import io.github.frxdwashere.knowly.feature.notebooks.model.Notebook
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookMeta
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression: FileNotebookStore used to name each file by replacing
 * every non-`[A-Za-z0-9_-]` id character with `_`. Backup restore
 * keeps authored notebook ids verbatim, so ids `a/b` and `a_b`
 * shared `a_b.json` and restoring a backup holding both silently
 * overwrote one notebook; an id longer than the filename limit
 * made save throw outright.
 */
class NotebookStoreIdCollisionTest {

    private fun notebook(id: String, title: String): Notebook = Notebook(
        NotebookMeta(id = id, title = title, pageIds = listOf("pg1")),
        listOf(NotePage(id = "pg1", notebookId = id)),
    )

    private fun withStore(block: suspend (File, FileNotebookStore) -> Unit) =
        runBlocking {
            val dir = java.nio.file.Files
                .createTempDirectory("knowly-notebooks-id-test").toFile()
            try {
                block(dir, FileNotebookStore(dir))
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun idsThatSanitisedToTheSameNameCoexist() = withStore { _, store ->
        store.save(notebook("a/b", "Slash"))
        store.save(notebook("a_b", "Underscore"))
        store.save(notebook("a:b", "Colon"))

        assertEquals(
            setOf("Slash", "Underscore", "Colon"),
            store.list().map { it.title }.toSet(),
        )
        assertEquals("Slash", store.load("a/b")!!.meta.title)
        assertEquals("Underscore", store.load("a_b")!!.meta.title)
        assertEquals("Colon", store.load("a:b")!!.meta.title)

        // Deleting one colliding id leaves its siblings intact.
        store.delete("a/b")
        assertNull(store.load("a/b"))
        assertEquals("Underscore", store.load("a_b")!!.meta.title)
        assertEquals(2, store.list().size)
    }

    @Test
    fun unsafeMediaIdsNeverBindToASiblingFile() {
        val dir = java.nio.file.Files
            .createTempDirectory("knowly-media-id-test").toFile()
        try {
            File(dir, "a_b.png").writeBytes(byteArrayOf(1, 2, 3))
            val media = FileBundleMediaStore(dir)
            assertTrue(media.read("a_b") != null)
            // Authored refs that sanitised onto a_b.png are missing,
            // never the sibling's bytes.
            assertNull(media.read("a/b"))
            assertNull(media.read("a:b"))
            assertNull(media.read("../a_b"))
            assertNull(media.read("x".repeat(200)))
            assertNull(media.fileFor("a/b"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun overlongIdSavesAndLoads() = withStore { _, store ->
        val longId = "nb-" + "x".repeat(400)
        store.save(notebook(longId, "Long"))

        assertEquals("Long", store.load(longId)!!.meta.title)
        assertEquals(1, store.list().size)
        store.delete(longId)
        assertNull(store.load(longId))
    }

    @Test
    fun plainIdsKeepTheirPlainFileName() = withStore { dir, store ->
        store.save(notebook("nb_0123456789abcdef", "Plain"))
        assertTrue(
            File(dir, "notebooks/nb_0123456789abcdef.json").isFile,
        )
        assertEquals("Plain", store.load("nb_0123456789abcdef")!!.meta.title)
    }

    @Test
    fun legacyFileLoadsMigratesAndNeverServesASibling() =
        withStore { dir, store ->
            // A notebook stored by the old mapping: id `a/b` in a_b.json.
            val notebooksDir = File(dir, "notebooks").apply { mkdirs() }
            File(notebooksDir, "a_b.json").writeText(
                NotebookBundleCodec.exportJson(notebook("a/b", "Legacy")),
                Charsets.UTF_8,
            )

            // It loads under its real id, and is not served as `a_b`.
            assertEquals("Legacy", store.load("a/b")!!.meta.title)
            assertNull(store.load("a_b"))

            // Saving migrates it: one file, one listing afterwards.
            store.save(notebook("a/b", "Legacy edited"))
            assertEquals(1, store.list().size)
            assertEquals("Legacy edited", store.load("a/b")!!.meta.title)
            assertEquals(
                1,
                notebooksDir.listFiles { file -> file.extension == "json" }!!.size,
            )
        }

    @Test
    fun savingSiblingDoesNotDeleteLegacyNotebook() =
        withStore { dir, store ->
            val notebooksDir = File(dir, "notebooks").apply { mkdirs() }
            File(notebooksDir, "a_b.json").writeText(
                NotebookBundleCodec.exportJson(notebook("a/b", "Legacy")),
                Charsets.UTF_8,
            )

            // Deleting the (absent) sibling must not remove the
            // legacy file that actually holds `a/b`.
            store.delete("a_b")
            assertEquals("Legacy", store.load("a/b")!!.meta.title)

            // Saving the sibling migrates the legacy notebook to
            // its own file instead of overwriting it.
            store.save(notebook("a_b", "Sibling"))
            assertEquals("Legacy", store.load("a/b")!!.meta.title)
            assertEquals("Sibling", store.load("a_b")!!.meta.title)
            assertEquals(2, store.list().size)
        }
}
