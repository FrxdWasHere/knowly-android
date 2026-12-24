package io.github.frxdwashere.knowly.backup

import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.backup.BackupParticipant
import io.github.frxdwashere.knowly.data.library.backup.BackupSection
import io.github.frxdwashere.knowly.data.library.backup.PreparedBackupReplace
import io.github.frxdwashere.knowly.feature.notebooks.data.FileNotebookStore
import io.github.frxdwashere.knowly.feature.notebooks.data.NotebookBundleCodec
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Composition-root backup participants (Wave 3 integration): the two
 * sections whose canonical store is a per-profile file tree outside
 * Room — productivity (`create-local/productivity.json`, written by
 * feature/create's FileProductivityStore) and notebooks
 * (`notebooks-local/`, written by feature/notebooks'
 * FileNotebookStore). Registered in AppModule; the repository only
 * calls them for [AppProfile.LOCAL], and both refuse DEMO outright
 * so demo data can never merge into a real backup.
 *
 * Restore is stage-swap: [BackupParticipant.prepareReplace] builds
 * the replacement beside the live data, commit renames it into
 * place (keeping the previous tree as the rollback copy), rollback
 * renames the previous tree back. The participant contract has no
 * "finalize" callback, so the rollback copy of a successful commit
 * is cleaned up at the next export/prepare instead of leaking one
 * generation per restore.
 *
 * Identity: journal, notebook, page, section and element ids are
 * preserved verbatim. Media ids are regenerated on restore (data:
 * URLs are extracted into fresh media files and references
 * rewritten), which is safe because nothing outside the notebook
 * references a media id.
 */

private val backupJson = Json { ignoreUnknownKeys = true }

private fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.content?.toLongOrNull()

/**
 * Productivity read ceiling, matching feature/create's store cap:
 * a journal is years of short entries, so anything larger is
 * corrupt or planted. Export fails closed (like a damaged file)
 * instead of materialising it whole or backing up an empty journal.
 */
private const val MAX_PRODUCTIVITY_BYTES: Int = 64 * 1024 * 1024

/** File text, or null the moment the file exceeds [maxBytes]. */
private fun readTextCapped(file: File, maxBytes: Int): String? {
    if (file.length() > maxBytes) return null
    val bytes = file.inputStream().use { input ->
        val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        out.toByteArray()
    }
    return bytes.toString(Charsets.UTF_8)
}

/** Rename [from] onto [to], replacing [to]; same-directory renames only. */
private fun renameReplacing(from: File, to: File) {
    if (to.exists() && !to.deleteRecursively()) {
        error("Could not clear ${to.name} for backup swap")
    }
    if (!from.renameTo(to)) {
        // Same-filesystem rename should not fail; copy+delete is the
        // honest fallback, and a failure here must surface.
        if (from.isDirectory) {
            from.copyRecursively(to, overwrite = true)
        } else {
            from.copyTo(to, overwrite = true)
        }
        from.deleteRecursively()
    }
}

// ------------------------------------------------------------ productivity

/**
 * Daily goal + journal. On disk the journal uses `createdAtMs` /
 * `updatedAtMs` (JournalEntryDraft); the backup payload uses the web
 * `createdAt` / `updatedAt`. Both directions preserve unknown entry
 * fields verbatim.
 */
class ProductivityBackupParticipant(
    private val filesDir: File,
) : BackupParticipant {
    override val section: BackupSection = BackupSection.PRODUCTIVITY

    private val mutex = Mutex()
    private val profileDir: File get() = File(filesDir, "create-local")
    private val liveFile: File get() = File(profileDir, "productivity.json")

    override suspend fun exportPayload(profile: AppProfile): JsonElement? {
        if (profile != AppProfile.LOCAL) return null
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                cleanStaleSiblings()
                val file = liveFile
                // Never initialized: null lets the repository fall
                // back to any preserved opaque blob.
                if (!file.isFile) return@withLock null
                // A damaged file must fail the export, not silently
                // back up an empty journal over a complete backup.
                val text = readTextCapped(file, MAX_PRODUCTIVITY_BYTES)
                    ?: error("productivity.json exceeds the backup read cap")
                val root = backupJson.parseToJsonElement(text)
                    .asObject() ?: error("productivity.json is not an object")
                val journal = (root["journal"] as? JsonArray).orEmpty()
                    .map { entry ->
                        val obj = entry.asObject()
                            ?: error("productivity journal entry is not an object")
                        JsonObject(
                            obj.filterKeys {
                                it != "createdAtMs" && it != "updatedAtMs"
                            } + mapOf(
                                "createdAt" to JsonPrimitive(
                                    obj.long("createdAtMs")
                                        ?: obj.long("createdAt") ?: 0L,
                                ),
                                "updatedAt" to JsonPrimitive(
                                    obj.long("updatedAtMs")
                                        ?: obj.long("updatedAt")
                                        ?: obj.long("createdAtMs")
                                        ?: obj.long("createdAt") ?: 0L,
                                ),
                            ),
                        )
                    }
                buildJsonObject {
                    put(
                        "dailyGoal",
                        (root["dailyGoal"] as? JsonPrimitive)
                            ?.content?.toIntOrNull() ?: DEFAULT_DAILY_GOAL,
                    )
                    putJsonArray("journal") { journal.forEach { add(it) } }
                }
            }
        }
    }

    override suspend fun prepareReplace(
        profile: AppProfile,
        payload: JsonElement,
    ): PreparedBackupReplace {
        check(profile == AppProfile.LOCAL) {
            "Productivity backup restore is local-profile only"
        }
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                cleanStaleSiblings()
                val root = payload.asObject()
                    ?: error("Productivity payload is not an object")
                val journal = (root["journal"] as? JsonArray).orEmpty()
                    .map { entry ->
                        val obj = entry.asObject()
                            ?: error("Journal entry is not an object")
                        // Keep web fields (unknown ones included) and
                        // add the on-disk *Ms twins the store reads.
                        JsonObject(
                            obj + mapOf(
                                "createdAtMs" to JsonPrimitive(
                                    obj.long("createdAt") ?: 0L,
                                ),
                                "updatedAtMs" to JsonPrimitive(
                                    obj.long("updatedAt")
                                        ?: obj.long("createdAt") ?: 0L,
                                ),
                            ),
                        )
                    }
                val document = buildJsonObject {
                    put(
                        "dailyGoal",
                        (root["dailyGoal"] as? JsonPrimitive)
                            ?.content?.toIntOrNull()?.coerceIn(1, 500)
                            ?: DEFAULT_DAILY_GOAL,
                    )
                    putJsonArray("journal") { journal.forEach { add(it) } }
                }
                profileDir.mkdirs()
                val stage = File(
                    profileDir,
                    "productivity.json.stage-" + UUID.randomUUID(),
                )
                stage.writeText(document.toString())
                StagedFileReplace(liveFile, stage)
            }
        }
    }

    private fun cleanStaleSiblings() {
        profileDir.listFiles()?.forEach { file ->
            if (file.name.startsWith("productivity.json.stage-") ||
                file.name.startsWith("productivity.json.old-")
            ) {
                file.deleteRecursively()
            }
        }
    }

    private companion object {
        const val DEFAULT_DAILY_GOAL: Int = 20
    }
}

/** Stage-swap for a single JSON document, with rollback copy. */
private class StagedFileReplace(
    private val live: File,
    private val stage: File,
) : PreparedBackupReplace {
    private var state = State.STAGED
    private var recovery: File? = null

    private enum class State { STAGED, COMMITTED, ROLLED_BACK }

    override suspend fun commit() = withContext(Dispatchers.IO) {
        check(state == State.STAGED) { "Backup replace already settled" }
        val old = File(
            live.parentFile,
            live.name + ".old-" + UUID.randomUUID(),
        )
        try {
            if (live.isFile) {
                renameReplacing(live, old)
                recovery = old
            }
            renameReplacing(stage, live)
            state = State.COMMITTED
        } catch (error: Exception) {
            // Put the pre-restore file back before surfacing.
            if (!live.isFile && old.isFile) {
                runCatching { renameReplacing(old, live) }
                recovery = null
            }
            throw error
        }
    }

    override suspend fun rollback() = withContext(Dispatchers.IO) {
        when (state) {
            State.STAGED -> stage.delete()
            State.COMMITTED -> {
                val old = recovery
                if (old != null && old.isFile) {
                    renameReplacing(old, live)
                } else {
                    // Section was uninitialized before the restore.
                    live.delete()
                }
                recovery = null
            }
            State.ROLLED_BACK -> Unit
        }
        state = State.ROLLED_BACK
    }
}

// ------------------------------------------------------------ notebooks

/**
 * Notebooks + media. Export inlines media as `data:` URLs via the
 * bundle codec; a media file that is missing on disk drops its
 * element (or page background) instead of exporting a dangling
 * `media:<id>` reference. Restore extracts data URLs into a staged
 * media directory and swaps the whole tree.
 */
class NotebooksBackupParticipant(
    private val filesDir: File,
) : BackupParticipant {
    override val section: BackupSection = BackupSection.NOTEBOOKS

    private val mutex = Mutex()
    private val liveRoot: File get() = File(filesDir, "notebooks-local")

    override suspend fun exportPayload(profile: AppProfile): JsonElement? {
        if (profile != AppProfile.LOCAL) return null
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                cleanStaleSiblings()
                // Never opened notebooks: null (opaque-blob fallback).
                // An existing-but-empty tree exports empty, so a
                // delete-all is not resurrected from a stale blob.
                if (!liveRoot.isDirectory) return@withLock null
                val store = FileNotebookStore(liveRoot)
                val notebookFiles = File(liveRoot, "notebooks")
                    .listFiles { file -> file.extension == "json" }
                    .orEmpty()
                val metas = store.list()
                check(metas.size == notebookFiles.size) {
                    "A notebook file is damaged; refusing an incomplete backup"
                }
                val notebooks = mutableListOf<JsonObject>()
                val pages = mutableListOf<JsonObject>()
                for (meta in metas) {
                    val notebook = store.load(meta.id)
                        ?: error("Notebook ${meta.id} could not be read")
                    val bundle = backupJson.parseToJsonElement(
                        NotebookBundleCodec.exportJson(notebook, store.media),
                    ).asObject() ?: error("Notebook bundle is not an object")
                    val metaJson = bundle["notebook"].asObject()
                        ?: error("Notebook bundle has no metadata")
                    notebooks += metaJson
                    (bundle["pages"] as? JsonArray).orEmpty().forEach { page ->
                        pages += sanitizeExportedPage(
                            page.asObject()
                                ?: error("Notebook page is not an object"),
                        )
                    }
                }
                buildJsonObject {
                    putJsonArray("notebooks") { notebooks.forEach { add(it) } }
                    putJsonArray("pages") { pages.forEach { add(it) } }
                }
            }
        }
    }

    override suspend fun prepareReplace(
        profile: AppProfile,
        payload: JsonElement,
    ): PreparedBackupReplace {
        check(profile == AppProfile.LOCAL) {
            "Notebooks backup restore is local-profile only"
        }
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                cleanStaleSiblings()
                val root = payload.asObject()
                    ?: error("Notebooks payload is not an object")
                val metas = (root["notebooks"] as? JsonArray).orEmpty()
                    .map {
                        it.asObject()
                            ?: error("Notebook metadata is not an object")
                    }
                val pagesByNotebook = (root["pages"] as? JsonArray).orEmpty()
                    .map {
                        it.asObject() ?: error("Notebook page is not an object")
                    }
                    .groupBy { it.string("notebookId") }
                val stageRoot = File(
                    filesDir,
                    "notebooks-local.stage-" + UUID.randomUUID(),
                )
                try {
                    val staged = FileNotebookStore(stageRoot)
                    for (meta in metas) {
                        val id = meta.string("id")?.takeIf { it.isNotBlank() }
                            ?: error("Notebook metadata has no id")
                        val bundle = buildJsonObject {
                            put("format", NotebookBundleCodec.FORMAT)
                            put("version", NotebookBundleCodec.VERSION)
                            put("notebook", meta)
                            putJsonArray("pages") {
                                pagesByNotebook[id].orEmpty()
                                    .forEach { add(it) }
                            }
                        }
                        // remapIds = false: ids survive the restore;
                        // data: media is extracted to fresh media
                        // files with references rewritten.
                        val imported = NotebookBundleCodec.importJson(
                            bundle.toString(),
                            media = staged.media,
                            remapIds = false,
                        )
                        check(imported.notebook.meta.id == id) {
                            "Notebook id changed during restore staging"
                        }
                        staged.save(imported.notebook)
                    }
                } catch (error: Exception) {
                    stageRoot.deleteRecursively()
                    throw error
                }
                StagedTreeReplace(liveRoot, stageRoot)
            }
        }
    }

    /** Drop elements/backgrounds still pointing at device-local media. */
    private fun sanitizeExportedPage(page: JsonObject): JsonObject {
        var result = page
        val background = page.string("background")
        if (background != null && background.startsWith("media:")) {
            result = JsonObject(result - "background")
        }
        val elements = result["elements"] as? JsonArray ?: return result
        val kept = elements.filter { element ->
            val src = element.asObject()?.string("src")
            src == null || !src.startsWith("media:")
        }
        if (kept.size != elements.size) {
            result = JsonObject(
                result + ("elements" to JsonArray(kept)),
            )
        }
        return result
    }

    private fun cleanStaleSiblings() {
        filesDir.listFiles()?.forEach { file ->
            if (file.name.startsWith("notebooks-local.stage-") ||
                file.name.startsWith("notebooks-local.old-")
            ) {
                file.deleteRecursively()
            }
        }
    }
}

/** Stage-swap for a directory tree, with rollback copy. */
private class StagedTreeReplace(
    private val live: File,
    private val stage: File,
) : PreparedBackupReplace {
    private var state = State.STAGED
    private var recovery: File? = null

    private enum class State { STAGED, COMMITTED, ROLLED_BACK }

    override suspend fun commit() = withContext(Dispatchers.IO) {
        check(state == State.STAGED) { "Backup replace already settled" }
        val old = File(
            live.parentFile,
            live.name + ".old-" + UUID.randomUUID(),
        )
        try {
            if (live.exists()) {
                renameReplacing(live, old)
                recovery = old
            }
            renameReplacing(stage, live)
            state = State.COMMITTED
        } catch (error: Exception) {
            if (!live.exists() && old.exists()) {
                runCatching { renameReplacing(old, live) }
                recovery = null
            }
            throw error
        }
    }

    override suspend fun rollback() = withContext(Dispatchers.IO) {
        when (state) {
            State.STAGED -> stage.deleteRecursively()
            State.COMMITTED -> {
                val old = recovery
                if (old != null && old.exists()) {
                    renameReplacing(old, live)
                } else {
                    live.deleteRecursively()
                }
                recovery = null
            }
            State.ROLLED_BACK -> Unit
        }
        state = State.ROLLED_BACK
    }
}
