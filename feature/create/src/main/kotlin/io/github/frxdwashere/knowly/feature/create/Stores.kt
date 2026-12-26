package io.github.frxdwashere.knowly.feature.create

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Local-state ports for the Create slice.
 *
 * The repository has no draft, daily-goal or journal API yet, so the
 * slice defines the interfaces it needs and ships real file-backed
 * implementations (atomic write via temp file + rename, in an
 * app-private directory the composition root supplies). Integration
 * can later swap these for data-layer implementations without
 * touching the UI. Nothing is kept only in memory in production:
 * autosave + draft recovery and journal/goal persistence survive
 * process death.
 */

@Serializable
data class DraftEnvelope(
    /** Stable draft slot: "<kind>:<existingId|new-uuid>". */
    val draftId: String,
    val kind: String,
    val title: String,
    val updatedAtMs: Long,
    /** Serialised draft (DeckDraft / ModuleDraft / ...). */
    val payloadJson: String,
)

interface DraftStore {
    suspend fun list(): List<DraftEnvelope>
    suspend fun load(draftId: String): DraftEnvelope?
    suspend fun save(envelope: DraftEnvelope)
    suspend fun delete(draftId: String)
}

interface ProductivityStore {
    val state: Flow<ProductivityState>
    suspend fun current(): ProductivityState
    suspend fun setDailyGoal(goal: Int)
    suspend fun upsertJournal(entry: JournalEntryDraft)
    suspend fun deleteJournal(entryId: String)
}

private val storeJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}


/**
 * Hard caps for create-store reads. A draft payload is bounded by
 * the 50 MB import cap plus JSON escaping of the envelope, and a
 * journal is years of short entries; anything past these ceilings
 * is corrupt or planted, not ours. Reads refuse oversized files
 * instead of materialising them whole first (the same fail-closed
 * class as the identity and notebook-bundle capped reads): list
 * skips the draft, load returns null, productivity falls back to
 * defaults — exactly the existing damaged-file behaviour.
 */
internal object CreateStoreLimits {
    const val MAX_DRAFT_BYTES: Int = 128 * 1024 * 1024
    const val MAX_PRODUCTIVITY_BYTES: Int = 64 * 1024 * 1024
}

/** File text, or null the moment the file exceeds [maxBytes]. */
internal fun File.readTextCapped(maxBytes: Int): String? {
    if (length() > maxBytes) return null
    val bytes = inputStream().use { input ->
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

/** Draft slot id for an editor session. */
fun draftSlotId(kind: ArtifactKind, existingId: String?, sessionId: String): String =
    "${kind.name.lowercase()}:${existingId ?: sessionId}"

/**
 * File-backed [DraftStore]: one JSON file per draft in [directory].
 * File names are the SHA-256 of the draft id so arbitrary imported
 * ids can never escape the directory — and, unlike the previous
 * 32-bit `hashCode()` names, colliding ids (`deck:Aa` / `deck:BB`)
 * can never overwrite or delete each other's autosaved draft.
 * Legacy hash-named files stay readable (id-guarded) and migrate
 * on the owning draft's next save; a legacy file holding the
 * colliding sibling is never touched by the other draft.
 */
class FileDraftStore(private val directory: File) : DraftStore {
    private val mutex = Mutex()

    private fun fileFor(draftId: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(draftId.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return File(directory, "draft-$hex.json")
    }

    private fun legacyFileFor(draftId: String): File =
        File(directory, "draft-${draftId.hashCode().toUInt().toString(16)}.json")

    private fun readEnvelope(file: File): DraftEnvelope? {
        if (!file.isFile) return null
        return runCatching {
            storeJson.decodeFromString<DraftEnvelope>(
                file.readTextCapped(CreateStoreLimits.MAX_DRAFT_BYTES)
                    ?: error("draft file exceeds cap"),
            )
        }.getOrNull()
    }

    private fun readIfIdMatches(file: File, draftId: String): DraftEnvelope? =
        readEnvelope(file)?.takeIf { it.draftId == draftId }

    override suspend fun list(): List<DraftEnvelope> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val files = directory.listFiles { file ->
                file.isFile && file.name.startsWith("draft-") &&
                    file.name.endsWith(".json")
            } ?: return@withLock emptyList()
            // Dedupe by draftId (newest wins): during migration a
            // draft can exist under both its legacy and SHA-256
            // names and must list once.
            files.mapNotNull { readEnvelope(it) }
                .groupBy { it.draftId }
                .values.map { copies -> copies.maxByOrNull { it.updatedAtMs }!! }
                .sortedByDescending { it.updatedAtMs }
        }
    }

    override suspend fun load(draftId: String): DraftEnvelope? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                readIfIdMatches(fileFor(draftId), draftId)
                    ?: readIfIdMatches(legacyFileFor(draftId), draftId)
            }
        }

    override suspend fun save(envelope: DraftEnvelope) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                directory.mkdirs()
                val target = fileFor(envelope.draftId)
                val temp = File(directory, target.name + ".tmp")
                temp.writeText(storeJson.encodeToString(envelope))
                if (!temp.renameTo(target)) {
                    // Same-directory rename should not fail; fall back
                    // to a direct write rather than losing the draft.
                    target.writeText(storeJson.encodeToString(envelope))
                    temp.delete()
                }
                // Migrate: drop the legacy file only when it holds
                // this draft; a colliding sibling's legacy draft
                // stays untouched and loadable via the fallback.
                val legacy = legacyFileFor(envelope.draftId)
                if (legacy != target &&
                    readIfIdMatches(legacy, envelope.draftId) != null
                ) {
                    legacy.delete()
                }
            }
        }
    }

    override suspend fun delete(draftId: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                fileFor(draftId).delete()
                val legacy = legacyFileFor(draftId)
                if (readIfIdMatches(legacy, draftId) != null) {
                    legacy.delete()
                }
            }
        }
    }
}

/** In-memory [DraftStore] for tests and previews. */
class InMemoryDraftStore : DraftStore {
    private val drafts = LinkedHashMap<String, DraftEnvelope>()
    override suspend fun list(): List<DraftEnvelope> =
        drafts.values.sortedByDescending { it.updatedAtMs }
    override suspend fun load(draftId: String): DraftEnvelope? = drafts[draftId]
    override suspend fun save(envelope: DraftEnvelope) {
        drafts[envelope.draftId] = envelope
    }
    override suspend fun delete(draftId: String) {
        drafts.remove(draftId)
    }
}

/** File-backed [ProductivityStore] (single JSON document). */
class FileProductivityStore(private val file: File) : ProductivityStore {
    private val mutex = Mutex()
    private val flow = MutableStateFlow(loadFromDisk())
    override val state: Flow<ProductivityState> = flow.asStateFlow()

    private fun loadFromDisk(): ProductivityState =
        if (file.isFile) {
            runCatching {
                storeJson.decodeFromString<ProductivityState>(
                    file.readTextCapped(
                        CreateStoreLimits.MAX_PRODUCTIVITY_BYTES,
                    ) ?: error("productivity file exceeds cap"),
                )
            }.getOrNull() ?: ProductivityState()
        } else {
            ProductivityState()
        }

    override suspend fun current(): ProductivityState = flow.value

    private suspend fun update(transform: (ProductivityState) -> ProductivityState) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val next = transform(flow.value)
                file.parentFile?.mkdirs()
                val temp = File(file.parentFile, file.name + ".tmp")
                temp.writeText(storeJson.encodeToString(next))
                if (!temp.renameTo(file)) {
                    file.writeText(storeJson.encodeToString(next))
                    temp.delete()
                }
                flow.value = next
            }
        }
    }

    override suspend fun setDailyGoal(goal: Int) =
        update { it.copy(dailyGoal = goal.coerceIn(1, 500)) }

    override suspend fun upsertJournal(entry: JournalEntryDraft) = update { state ->
        val existing = state.journal.indexOfFirst { it.id == entry.id }
        val journal = if (existing >= 0) {
            state.journal.toMutableList().also { it[existing] = entry }
        } else {
            listOf(entry) + state.journal
        }
        state.copy(journal = journal.sortedByDescending { it.createdAtMs })
    }

    override suspend fun deleteJournal(entryId: String) = update { state ->
        state.copy(journal = state.journal.filterNot { it.id == entryId })
    }
}

/** In-memory [ProductivityStore] for tests and previews. */
class InMemoryProductivityStore(
    initial: ProductivityState = ProductivityState(),
) : ProductivityStore {
    private val flow = MutableStateFlow(initial)
    override val state: Flow<ProductivityState> = flow.asStateFlow()
    override suspend fun current(): ProductivityState = flow.value
    override suspend fun setDailyGoal(goal: Int) {
        flow.value = flow.value.copy(dailyGoal = goal.coerceIn(1, 500))
    }
    override suspend fun upsertJournal(entry: JournalEntryDraft) {
        val existing = flow.value.journal.indexOfFirst { it.id == entry.id }
        val journal = if (existing >= 0) {
            flow.value.journal.toMutableList().also { it[existing] = entry }
        } else {
            listOf(entry) + flow.value.journal
        }
        flow.value = flow.value.copy(
            journal = journal.sortedByDescending { it.createdAtMs },
        )
    }
    override suspend fun deleteJournal(entryId: String) {
        flow.value = flow.value.copy(
            journal = flow.value.journal.filterNot { it.id == entryId },
        )
    }
}

// ------------------------------------------------------- draft codecs

fun DeckDraft.toEnvelope(draftId: String, nowMs: Long): DraftEnvelope =
    DraftEnvelope(draftId, ArtifactKind.DECK.name, title, nowMs, storeJson.encodeToString(this))

fun ModuleDraft.toEnvelope(draftId: String, nowMs: Long): DraftEnvelope =
    DraftEnvelope(draftId, ArtifactKind.MODULE.name, title, nowMs, storeJson.encodeToString(this))

fun CourseDraft.toEnvelope(draftId: String, nowMs: Long): DraftEnvelope =
    DraftEnvelope(draftId, ArtifactKind.COURSE.name, title, nowMs, storeJson.encodeToString(this))

fun CheatSheetDraft.toEnvelope(draftId: String, nowMs: Long): DraftEnvelope =
    DraftEnvelope(draftId, ArtifactKind.CHEAT_SHEET.name, title, nowMs, storeJson.encodeToString(this))

fun ExamPaperDraft.toEnvelope(draftId: String, nowMs: Long): DraftEnvelope =
    DraftEnvelope(draftId, ArtifactKind.EXAM.name, title, nowMs, storeJson.encodeToString(this))

// Kind-gated: lenient JSON decoding would otherwise turn a module
// payload into a default-valued deck instead of failing.
fun DraftEnvelope.decodeDeck(): DeckDraft? =
    if (artifactKind() != ArtifactKind.DECK) null
    else runCatching { storeJson.decodeFromString<DeckDraft>(payloadJson) }.getOrNull()

fun DraftEnvelope.decodeModule(): ModuleDraft? =
    if (artifactKind() != ArtifactKind.MODULE) null
    else runCatching { storeJson.decodeFromString<ModuleDraft>(payloadJson) }.getOrNull()

fun DraftEnvelope.decodeCourse(): CourseDraft? =
    if (artifactKind() != ArtifactKind.COURSE) null
    else runCatching { storeJson.decodeFromString<CourseDraft>(payloadJson) }.getOrNull()

fun DraftEnvelope.decodeCheatSheet(): CheatSheetDraft? =
    if (artifactKind() != ArtifactKind.CHEAT_SHEET) null
    else runCatching { storeJson.decodeFromString<CheatSheetDraft>(payloadJson) }.getOrNull()

fun DraftEnvelope.decodeExamPaper(): ExamPaperDraft? =
    if (artifactKind() != ArtifactKind.EXAM) null
    else runCatching { storeJson.decodeFromString<ExamPaperDraft>(payloadJson) }.getOrNull()

fun DraftEnvelope.artifactKind(): ArtifactKind? =
    ArtifactKind.entries.firstOrNull { it.name == kind }
