package io.github.frxdwashere.knowly.backup

import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.feature.notebooks.data.FileNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookLibrary
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Wave 3 integration proof for the app backup participants:
 * productivity journal/goal and notebooks/media round-trip through
 * the payload shapes, ids survive, media travels as data: URLs,
 * stage-swap rollback restores the pre-restore tree, and the demo
 * profile is refused.
 */
class AppBackupParticipantsTest {

    private fun tempDir(): File =
        Files.createTempDirectory("knowly-backup-test").toFile()

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.content

    // ------------------------------------------------------ productivity

    @Test
    fun productivity_exportConvertsMsFieldsAndPreservesUnknown() = runBlocking {
        val filesDir = tempDir()
        val dir = File(filesDir, "create-local").apply { mkdirs() }
        File(dir, "productivity.json").writeText(
            """{"dailyGoal":35,"journal":[{"id":"j1","createdAtMs":100,"updatedAtMs":200,""" +
                """"title":"T","body":"B","mood":"good","tags":["x"],"sessionId":"s9"}]}""",
        )
        val participant = ProductivityBackupParticipant(filesDir)
        val payload = participant.exportPayload(AppProfile.LOCAL) as JsonObject
        assertEquals("35", payload.string("dailyGoal"))
        val entry = (payload["journal"] as JsonArray)[0] as JsonObject
        assertEquals("j1", entry.string("id"))
        assertEquals("100", entry.string("createdAt"))
        assertEquals("200", entry.string("updatedAt"))
        assertEquals("s9", entry.string("sessionId"))
        assertFalse(entry.containsKey("createdAtMs"))
        assertNull(participant.exportPayload(AppProfile.DEMO))
    }

    @Test
    fun productivity_uninitializedExportsNullAndDamagedFails() = runBlocking {
        val filesDir = tempDir()
        val participant = ProductivityBackupParticipant(filesDir)
        assertNull(participant.exportPayload(AppProfile.LOCAL))
        val dir = File(filesDir, "create-local").apply { mkdirs() }
        File(dir, "productivity.json").writeText("{not json")
        try {
            participant.exportPayload(AppProfile.LOCAL)
            fail("damaged productivity file must fail the export")
        } catch (expected: Exception) {
            // Honest failure: repository turns this into no backup.
        }
    }

    @Test
    fun productivity_restoreCommitsAndRollbackRestores() = runBlocking {
        val filesDir = tempDir()
        val dir = File(filesDir, "create-local").apply { mkdirs() }
        val live = File(dir, "productivity.json")
        live.writeText("""{"dailyGoal":20,"journal":[]}""")
        val participant = ProductivityBackupParticipant(filesDir)
        val payload = buildJsonObject {
            put("dailyGoal", 50)
            putJsonArray("journal") {
                add(
                    buildJsonObject {
                        put("id", "j-restored")
                        put("createdAt", 123L)
                        put("updatedAt", 456L)
                        put("title", "Restored")
                        put("body", "Body")
                        put("mood", "great")
                        putJsonArray("tags") {}
                    },
                )
            }
        }
        val prepared = participant.prepareReplace(AppProfile.LOCAL, payload)
        // Staged, not visible yet.
        assertTrue(live.readText().contains("\"dailyGoal\":20"))
        prepared.commit()
        val written = Json.parseToJsonElement(live.readText()) as JsonObject
        assertEquals("50", written.string("dailyGoal"))
        val entry = (written["journal"] as JsonArray)[0] as JsonObject
        assertEquals("j-restored", entry.string("id"))
        assertEquals("123", entry.string("createdAtMs"))
        // Rollback after commit restores the pre-restore document.
        prepared.rollback()
        assertTrue(live.readText().contains("\"dailyGoal\":20"))
    }

    @Test
    fun productivity_restoreRefusesDemo() = runBlocking {
        val participant = ProductivityBackupParticipant(tempDir())
        try {
            participant.prepareReplace(AppProfile.DEMO, buildJsonObject {})
            fail("demo restore must be refused")
        } catch (expected: IllegalStateException) {
            // Expected.
        }
    }

    // ------------------------------------------------------ notebooks

    private suspend fun seedNotebook(filesDir: File): String {
        val root = File(filesDir, "notebooks-local")
        val store = FileNotebookStore(root)
        val library = NotebookLibrary(store)
        val notebook = library.create(title = "Biology", nowMs = 1_000L)
        // Attach media through the store so the page references
        // media:<id> on disk, exactly like an imported image.
        val mediaId = store.media.write(byteArrayOf(1, 2, 3, 4), "image/png")
        val page = notebook.pages.first()
        val withImage = page.copy(
            elements = page.elements + io.github.frxdwashere.knowly
                .feature.notebooks.model.NoteElement.ImageBox(
                    id = "el_img",
                    x = 0.0, y = 0.0, width = 100.0, height = 80.0,
                    src = "media:$mediaId",
                ),
        )
        store.save(notebook.copy(pages = listOf(withImage)))
        return notebook.meta.id
    }

    @Test
    fun notebooks_exportInlinesMediaAndKeepsIds() = runBlocking {
        val filesDir = tempDir()
        val notebookId = seedNotebook(filesDir)
        val participant = NotebooksBackupParticipant(filesDir)
        val payload = participant.exportPayload(AppProfile.LOCAL) as JsonObject
        val metas = payload["notebooks"] as JsonArray
        assertEquals(1, metas.size)
        assertEquals(notebookId, (metas[0] as JsonObject).string("id"))
        val text = payload.toString()
        assertTrue("media must travel as a data: URL", text.contains("data:image/png;base64,"))
        assertFalse("no device-local media refs", text.contains("media:"))
        assertNull(participant.exportPayload(AppProfile.DEMO))
    }

    @Test
    fun notebooks_restoreRoundTripAndRollback() = runBlocking {
        val source = tempDir()
        val notebookId = seedNotebook(source)
        val payload = NotebooksBackupParticipant(source)
            .exportPayload(AppProfile.LOCAL)!!

        val target = tempDir()
        // Pre-existing different notebook that rollback must restore.
        val targetRoot = File(target, "notebooks-local")
        val existing = NotebookLibrary(FileNotebookStore(targetRoot))
            .create(title = "Old", nowMs = 500L)
        val participant = NotebooksBackupParticipant(target)
        val prepared = participant.prepareReplace(AppProfile.LOCAL, payload)
        // Staged only: live tree still holds the old notebook.
        assertEquals(
            listOf(existing.meta.id),
            FileNotebookStore(targetRoot).list().map { it.id },
        )
        prepared.commit()
        val restoredStore = FileNotebookStore(targetRoot)
        assertEquals(listOf(notebookId), restoredStore.list().map { it.id })
        val restored = restoredStore.load(notebookId)!!
        val image = restored.pages.first().elements
            .filterIsInstance<io.github.frxdwashere.knowly.feature
                .notebooks.model.NoteElement.ImageBox>()
            .single()
        assertEquals("el_img", image.id)
        assertTrue(
            "media extracted to a fresh device-local ref",
            image.src.startsWith("media:"),
        )
        val mediaId = image.src.removePrefix("media:")
        assertTrue(restoredStore.media.read(mediaId) != null)

        prepared.rollback()
        assertEquals(
            listOf(existing.meta.id),
            FileNotebookStore(targetRoot).list().map { it.id },
        )
    }

    @Test
    fun notebooks_uninitializedNullEmptyTreeExportsEmpty() = runBlocking {
        val filesDir = tempDir()
        val participant = NotebooksBackupParticipant(filesDir)
        assertNull(participant.exportPayload(AppProfile.LOCAL))
        File(filesDir, "notebooks-local").mkdirs()
        val payload = participant.exportPayload(AppProfile.LOCAL) as JsonObject
        assertEquals(0, (payload["notebooks"] as JsonArray).size)
        assertEquals(0, (payload["pages"] as JsonArray).size)
    }
}
