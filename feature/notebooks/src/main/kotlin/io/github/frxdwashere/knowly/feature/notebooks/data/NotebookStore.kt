package io.github.frxdwashere.knowly.feature.notebooks.data

import io.github.frxdwashere.knowly.feature.notebooks.model.NotePage
import io.github.frxdwashere.knowly.feature.notebooks.model.Notebook
import io.github.frxdwashere.knowly.feature.notebooks.model.NotebookMeta
import io.github.frxdwashere.knowly.feature.notebooks.model.PageTemplate
import io.github.frxdwashere.knowly.feature.notebooks.model.newNotebookId
import io.github.frxdwashere.knowly.feature.notebooks.model.textFromPage
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Notebook persistence boundary. The data layer (Room) can implement this
 * later without touching the feature; the shipped implementation is
 * file-backed so notebooks work fully offline today: one JSON bundle file
 * per notebook (media referenced, not inlined) plus a media directory.
 * Writes are atomic (tmp file + rename) so a crash mid-save cannot
 * truncate a notebook.
 */
interface NotebookStore {
    suspend fun list(): List<NotebookMeta>
    suspend fun load(notebookId: String): Notebook?
    suspend fun save(notebook: Notebook)
    suspend fun delete(notebookId: String)
    val media: BundleMediaStore
}

/**
 * File-backed store rooted at [rootDir] (app filesDir/notebooks).
 *
 * Every operation hops to [ioDispatcher] itself: callers run on Main
 * (NotebookController's default scope, the library screen's
 * rememberCoroutineScope), and these bodies are whole-notebook JSON
 * serialise/parse plus file IO — list() parses every stored notebook
 * just for its meta, save() re-serialises every page/stroke on each
 * debounced edit. Running that on the caller's thread janked inking
 * and library open on Potato hardware; export callers already had to
 * wrap the library in Dispatchers.IO by hand to avoid it.
 *
 * Construction does no IO either: hosts build the store inside
 * `remember {}` on Main, so the directories are created lazily by
 * the first write ([saveLocked] / media write) and every read
 * tolerates a missing directory.
 */
class FileNotebookStore(
    private val rootDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : NotebookStore {
    private val notebooksDir = File(rootDir, "notebooks")
    private val mediaDir = File(rootDir, "media")

    override val media: BundleMediaStore = FileBundleMediaStore(mediaDir)

    /**
     * Serialises saves: on Main a save ran to completion before the
     * next edit could cancel/reschedule it, but on the IO pool a
     * cancelled save's blocking write keeps running and would race
     * its successor on the same `.tmp` file.
     */
    private val saveMutex = Mutex()

    /**
     * The file a notebook id is stored in. Generated ids are short
     * `[A-Za-z0-9_-]` and keep their plain `<id>.json` name, but ids
     * also arrive authored: backup restore keeps them verbatim
     * (`remapIds = false`), so an id may contain path separators or
     * run past the 255-byte filename limit. The old mapping
     * replaced every unsafe character with `_`, which is many-to-one:
     * ids `a/b` and `a_b` shared `a_b.json`, so restoring a backup
     * holding both silently overwrote one notebook with the other,
     * and an overlong id made save throw. Unsafe/overlong ids now
     * map to `nb~enc~<sha256(id)>.json` — the `~` keeps that name
     * unreachable from the plain branch, so the mapping is injective
     * (up to the hash) and bounded.
     */
    private fun fileFor(notebookId: String): File {
        if (notebookId.length in 1..MAX_PLAIN_ID_LENGTH &&
            notebookId.all { it.isPlainIdChar() }
        ) {
            return File(notebooksDir, "$notebookId.json")
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(notebookId.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { byte ->
            "%02x".format(java.util.Locale.ROOT, byte)
        }
        return File(notebooksDir, "nb~enc~$hex.json")
    }

    /** Pre-fix filename, for notebooks already stored under it. */
    private fun legacyFileFor(notebookId: String): File {
        val safe = notebookId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(notebooksDir, "$safe.json")
    }

    /**
     * Parse [file] and return its notebook only when the stored id
     * is [notebookId]: a legacy filename may belong to a different
     * notebook whose id sanitised to the same name, and that sibling
     * must never be read, migrated, or deleted as this one.
     */
    private fun readIfIdMatches(file: File, notebookId: String): Notebook? {
        if (!file.isFile) return null
        return try {
            NotebookBundleCodec.importJson(file.readText(Charsets.UTF_8))
                .notebook
                .takeIf { it.meta.id == notebookId }
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun list(): List<NotebookMeta> = withContext(ioDispatcher) {
        val files = notebooksDir.listFiles { file -> file.extension == "json" }
            ?: return@withContext emptyList()
        files.mapNotNull { file ->
            try {
                NotebookBundleCodec.importJson(file.readText(Charsets.UTF_8)).notebook.meta
            } catch (_: Exception) {
                null // A damaged file must not take the whole library down.
            }
        }.sortedWith(
            compareByDescending<NotebookMeta> { it.favorite }
                .thenByDescending { it.lastOpenedAtMs }
                .thenByDescending { it.updatedAtMs },
        )
    }

    override suspend fun load(notebookId: String): Notebook? =
        withContext(ioDispatcher) {
            val file = fileFor(notebookId)
            readIfIdMatches(file, notebookId)
                ?: legacyFileFor(notebookId)
                    .takeIf { it != file }
                    ?.let { readIfIdMatches(it, notebookId) }
        }

    override suspend fun save(notebook: Notebook) {
        withContext(ioDispatcher) {
            saveMutex.withLock { saveLocked(notebook) }
        }
    }

    private fun saveLocked(notebook: Notebook) {
        notebooksDir.mkdirs()
        // The target name may still hold a pre-fix sibling whose id
        // sanitised onto it (legacy a/b in a_b.json, now saving a_b):
        // move that notebook to its own mapped file first, never
        // overwrite it.
        val existingTarget = fileFor(notebook.meta.id)
        if (existingTarget.isFile) {
            val occupant = try {
                NotebookBundleCodec.importJson(
                    existingTarget.readText(Charsets.UTF_8),
                ).notebook
            } catch (_: Exception) {
                null
            }
            if (occupant != null && occupant.meta.id != notebook.meta.id) {
                val occupantFile = fileFor(occupant.meta.id)
                if (occupantFile != existingTarget && !occupantFile.isFile) {
                    existingTarget.copyTo(occupantFile)
                }
            }
        }
        // Stored form keeps media: references (no media store passed, so
        // nothing is inlined); export is the path that inlines.
        val text = NotebookBundleCodec.exportJson(notebook)
        val target = fileFor(notebook.meta.id)
        val tmp = File(notebooksDir, target.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(text, Charsets.UTF_8)
            tmp.delete()
        }
        // Migrate a pre-fix file for this same notebook, or list()
        // would show it twice. A legacy file holding a different
        // notebook (the collision this mapping fixes) is left alone.
        val legacy = legacyFileFor(notebook.meta.id)
        if (legacy != target && readIfIdMatches(legacy, notebook.meta.id) != null) {
            legacy.delete()
        }
    }

    override suspend fun delete(notebookId: String) {
        withContext(ioDispatcher) {
            val file = fileFor(notebookId)
            // Guard the primary name too: for a plain id it equals
            // the legacy name, which may hold a colliding sibling.
            if (readIfIdMatches(file, notebookId) != null) file.delete()
            val legacy = legacyFileFor(notebookId)
            if (legacy != file && readIfIdMatches(legacy, notebookId) != null) {
                legacy.delete()
            }
        }
    }

    private companion object {
        /** Plain `<id>.json` names stay well under filename limits. */
        const val MAX_PLAIN_ID_LENGTH: Int = 128
    }
}

private fun Char.isPlainIdChar(): Boolean =
    this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9' ||
        this == '_' || this == '-'

/**
 * Media files named `<id>.<ext>`; mime is recovered from the extension.
 *
 * The [BundleMediaStore] interface is synchronous (the bundle codec
 * resolves/writes media inline while serialising), so these bodies
 * are file IO on the caller's thread by contract: every caller must
 * already be off Main — [NotebookLibrary] import/export, the image
 * and PDF importers, and backup all run them on Dispatchers.IO.
 * Construction does no IO (hosts build it in `remember {}` on Main);
 * [newMediaFile] creates the directory on first write and reads
 * tolerate it missing.
 */
class FileBundleMediaStore(private val mediaDir: File) : BundleMediaStore {

    fun fileFor(mediaId: String): File? {
        // Fail closed on authored ids: sanitising was many-to-one
        // (`a/b`, `a:b`, `a_b` shared one file), so a restored
        // `media:a/b` ref silently bound to an unrelated local
        // `a_b.*` and exported it. Legitimate ids are always plain
        // (`md_<hex>` from newMediaFile); anything else is missing.
        if (mediaId.isEmpty() || mediaId.length > 128 ||
            !mediaId.all { it.isPlainIdChar() }
        ) {
            return null
        }
        return mediaDir.listFiles { file -> file.nameWithoutExtension == mediaId }
            ?.firstOrNull()
    }

    /** Create (but do not write) the file a recorder/camera should write to. */
    fun newMediaFile(mimeType: String): Pair<String, File> {
        mediaDir.mkdirs()
        val id = newNotebookId("md")
        val ext = NotebookBundleCodec.extensionForMime(mimeType)
        return id to File(mediaDir, "$id.$ext")
    }

    override fun read(mediaId: String): Pair<ByteArray, String>? {
        val file = fileFor(mediaId) ?: return null
        if (!file.isFile || file.length() > BundleLimits.MAX_MEDIA_BYTES) return null
        return file.readBytes() to NotebookBundleCodec.mimeForExtension(file.name)
    }

    override fun write(bytes: ByteArray, mimeType: String): String {
        val (id, file) = newMediaFile(mimeType)
        file.writeBytes(bytes)
        return id
    }
}

/** In-memory store for tests, previews and demo data. */
class InMemoryNotebookStore : NotebookStore {
    private val notebooks = linkedMapOf<String, Notebook>()
    override val media: BundleMediaStore = InMemoryBundleMediaStore()

    override suspend fun list(): List<NotebookMeta> =
        notebooks.values.map { it.meta }.sortedByDescending { it.updatedAtMs }

    override suspend fun load(notebookId: String): Notebook? = notebooks[notebookId]

    override suspend fun save(notebook: Notebook) {
        notebooks[notebook.meta.id] = notebook
    }

    override suspend fun delete(notebookId: String) {
        notebooks.remove(notebookId)
    }
}

data class NotebookLibraryState(
    val notebooks: List<NotebookMeta> = emptyList(),
    val loading: Boolean = true,
    val query: String = "",
    val error: String? = null,
) {
    val visible: List<NotebookMeta>
        get() {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return notebooks
            return notebooks.filter {
                it.title.lowercase().contains(q) ||
                    it.subject.lowercase().contains(q) ||
                    it.tags.any { tag -> tag.lowercase().contains(q) }
            }
        }
}

/**
 * Library-level operations over a [NotebookStore]: create/rename/favourite/
 * delete/duplicate, bundle import/export, and full-text search across page
 * text (typed boxes, stickies, transcripts, PDF search text).
 *
 * The store hops to IO for its own file work, but the bundle codec
 * work between store calls — parsing/inflating a bundle of up to
 * [BundleLimits.MAX_BUNDLE_BYTES], base64 media extraction into the
 * media store, serialising with media inlined, id remapping, and the
 * full-text scan — used to run on the caller's thread. Callers are
 * the library screen's `rememberCoroutineScope` (Main), so import
 * froze the UI for the whole parse and export callers had to wrap
 * the library in Dispatchers.IO by hand. Those bodies hop to
 * [ioDispatcher] here instead.
 */
class NotebookLibrary(
    private val store: NotebookStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _state = MutableStateFlow(NotebookLibraryState())
    val state: StateFlow<NotebookLibraryState> = _state.asStateFlow()

    suspend fun refresh() {
        _state.value = _state.value.copy(loading = true, error = null)
        try {
            _state.value = _state.value.copy(notebooks = store.list(), loading = false)
        } catch (e: Exception) {
            _state.value = _state.value.copy(loading = false, error = e.message)
        }
    }

    fun setQuery(query: String) {
        _state.value = _state.value.copy(query = query)
    }

    suspend fun create(
        title: String,
        subject: String = "General",
        template: PageTemplate = PageTemplate.LINED,
        color: String = io.github.frxdwashere.knowly.feature.notebooks.model.NOTE_COLORS[0],
        nowMs: Long = System.currentTimeMillis(),
    ): Notebook {
        val meta = NotebookMeta(
            id = newNotebookId("nb"),
            title = title.ifBlank { "Untitled notebook" },
            subject = subject.ifBlank { "General" },
            color = color,
            createdAtMs = nowMs,
            updatedAtMs = nowMs,
            lastOpenedAtMs = nowMs,
            defaultTemplate = template,
        ).withDefaultSection()
        val page = NotePage.empty(
            notebookId = meta.id,
            template = template,
            width = meta.width,
            height = meta.height,
            sectionId = meta.sections.firstOrNull()?.id,
            nowMs = nowMs,
        )
        val notebook = Notebook(meta.copy(pageIds = listOf(page.id)), listOf(page))
        store.save(notebook)
        refresh()
        return notebook
    }

    suspend fun rename(notebookId: String, title: String) {
        mutate(notebookId) { it.copy(meta = it.meta.copy(title = title.ifBlank { it.meta.title })) }
    }

    suspend fun setFavorite(notebookId: String, favorite: Boolean) {
        mutate(notebookId) { it.copy(meta = it.meta.copy(favorite = favorite)) }
    }

    suspend fun delete(notebookId: String) {
        store.delete(notebookId)
        refresh()
    }

    /** Duplicate with fresh ids so the copy is independent. */
    suspend fun duplicate(notebookId: String, nowMs: Long = System.currentTimeMillis()): Notebook? {
        val original = store.load(notebookId) ?: return null
        // Remapping copies every page/element; keep it off Main.
        val copy = withContext(ioDispatcher) {
            NotebookBundleCodec.remapNotebookIds(original).let {
                it.copy(
                    meta = it.meta.copy(
                        title = it.meta.title + " copy",
                        createdAtMs = nowMs,
                        updatedAtMs = nowMs,
                        lastOpenedAtMs = nowMs,
                    ),
                )
            }
        }
        store.save(copy)
        refresh()
        return copy
    }

    suspend fun importBundle(bytes: ByteArray, isZip: Boolean): BundleImportResult {
        // Parse/inflate + media extraction (file writes via the media
        // store) on IO; only the save/refresh state updates return.
        val result = withContext(ioDispatcher) {
            if (isZip) {
                NotebookBundleCodec.importZip(bytes, store.media, remapIds = true)
            } else {
                NotebookBundleCodec.importJson(
                    bytes.toString(Charsets.UTF_8), store.media, remapIds = true,
                )
            }
        }
        store.save(result.notebook)
        refresh()
        return result
    }

    suspend fun exportJson(notebookId: String): String? {
        val notebook = store.load(notebookId) ?: return null
        // Serialising inlines media bytes read from the media store.
        return withContext(ioDispatcher) {
            NotebookBundleCodec.exportJson(notebook, store.media)
        }
    }

    suspend fun exportZip(notebookId: String): ByteArray? {
        val notebook = store.load(notebookId) ?: return null
        return withContext(ioDispatcher) {
            NotebookBundleCodec.exportZip(notebook, store.media)
        }
    }

    /** Notebooks whose title/subject/tags or any page text matches [query]. */
    suspend fun search(query: String): List<NotebookMeta> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return store.list()
        // Loads every notebook and scans its page text; off Main.
        return withContext(ioDispatcher) {
            store.list().filter { meta ->
                if (meta.title.lowercase().contains(q) ||
                    meta.subject.lowercase().contains(q) ||
                    meta.tags.any { it.lowercase().contains(q) }
                ) {
                    true
                } else {
                    val notebook = store.load(meta.id)
                    notebook?.pages?.any {
                        textFromPage(it).lowercase().contains(q)
                    } == true
                }
            }
        }
    }

    private suspend fun mutate(notebookId: String, change: (Notebook) -> Notebook) {
        val current = store.load(notebookId) ?: return
        val updated = change(current)
        store.save(
            updated.copy(
                meta = updated.meta.copy(updatedAtMs = System.currentTimeMillis()),
            ),
        )
        refresh()
    }
}
