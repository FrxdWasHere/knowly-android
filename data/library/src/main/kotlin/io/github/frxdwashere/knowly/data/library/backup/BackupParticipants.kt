package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import io.github.frxdwashere.knowly.data.library.mapping.toJsonText
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Persistence integration for backup sections whose canonical store
 * lives outside the Room generations: productivity (daily goal +
 * journal, currently a per-profile file in feature/create) and
 * notebooks/media (per-profile files in feature/notebooks).
 *
 * The data layer cannot depend on feature modules, so the
 * composition root registers one [BackupParticipant] per section
 * with `RoomKnowlyRepository(..., backupParticipants = listOf(...))`.
 * Payloads are the canonical JSON shapes from [BackupSections]:
 *
 * - [BackupSection.PRODUCTIVITY]: `{dailyGoal, journal:[…]}`
 *   (web `settings.dailyGoal` + `state.journal`).
 * - [BackupSection.NOTEBOOKS]: the web `notes` envelope
 *   `{notebooks:[…], pages:[…]}` with media inlined as `data:` URLs.
 *   Returning `media:<id>` references is a contract violation; they
 *   are sanitized out on restore and the element is lost.
 *
 * Profile/demo isolation: the repository only ever calls
 * participants for [AppProfile.LOCAL] export/restore. Demo export
 * returns null and demo import is refused before any participant is
 * touched, so demo productivity/notebooks can never merge into a
 * real backup. Implementations must still key their store by the
 * supplied profile and refuse to cross profiles.
 *
 * Restore is prepare/commit/rollback so file stores can stage the
 * replacement beside the live data: [prepareReplace] validates and
 * stages without changing visible state, [PreparedBackupReplace
 * .commit] swaps it in after the library generation swap succeeds,
 * and [PreparedBackupReplace.rollback] discards staging (or undoes
 * a partial commit). Both must be safe to call once; rollback after
 * a successful commit must restore the pre-restore payload.
 */
enum class BackupSection { PRODUCTIVITY, NOTEBOOKS }

interface PreparedBackupReplace {
    suspend fun commit()
    suspend fun rollback()
}

interface BackupParticipant {
    val section: BackupSection

    /**
     * Current payload for [profile], or null when the section has
     * never been initialized on this device (export then falls back
     * to any preserved opaque blob, restore leaves the store alone
     * only when no participant is registered at all).
     */
    suspend fun exportPayload(profile: AppProfile): JsonElement?

    /**
     * Validate + stage replacing [profile]'s section with [payload]
     * (already tolerant-normalized by the data layer). Must not
     * change visible state until commit.
     */
    suspend fun prepareReplace(
        profile: AppProfile,
        payload: JsonElement,
    ): PreparedBackupReplace
}

/**
 * Adapter for stores whose replace is a single atomic-ish write
 * (e.g. one JSON document via tmp-file + rename): prepare captures
 * the current payload as the recovery copy, commit writes the new
 * payload, rollback writes the recovery copy back. Notebook stores
 * with a media directory should implement [BackupParticipant]
 * directly with a staged directory swap instead.
 */
class SnapshotBackupParticipant(
    override val section: BackupSection,
    private val export: suspend (AppProfile) -> JsonElement?,
    private val replace: suspend (AppProfile, JsonElement) -> Unit,
) : BackupParticipant {

    override suspend fun exportPayload(profile: AppProfile): JsonElement? =
        export(profile)

    override suspend fun prepareReplace(
        profile: AppProfile,
        payload: JsonElement,
    ): PreparedBackupReplace {
        val recovery = export(profile)
        var committed = false
        return object : PreparedBackupReplace {
            override suspend fun commit() {
                replace(profile, payload)
                committed = true
            }

            override suspend fun rollback() {
                if (!committed) return
                committed = false
                // Null recovery = section was uninitialized; restoring
                // the empty payload is the closest honest undo.
                replace(profile, recovery ?: emptyPayload(section))
            }
        }
    }

    companion object {
        fun emptyPayload(section: BackupSection): JsonObject = when (section) {
            BackupSection.PRODUCTIVITY -> ProductivityBackup().toJson()
            BackupSection.NOTEBOOKS -> NotebooksBackup().notes
        }
    }
}

/**
 * Pre-restore snapshot of everything outside the generations,
 * stored against the recovery generation so restoring that
 * generation also reverts study-systems history and participant
 * sections. A null participant payload means the participant was
 * not registered (or uninitialized) at capture time: restoring the
 * snapshot leaves that section untouched rather than guessing.
 */
data class ExternalBackupSnapshot(
    val studySystems: StudySystemsBackup = StudySystemsBackup(),
    val productivity: JsonElement? = null,
    val notebooks: JsonElement? = null,
    /**
     * Proper Exam papers + attempts at capture time. Null only for
     * snapshots written before carriage landed: restoring one leaves
     * papers untouched rather than guessing they were empty.
     */
    val properExams: ProperExamsBackup? = null,
) {
    fun payloadFor(section: BackupSection): JsonElement? = when (section) {
        BackupSection.PRODUCTIVITY -> productivity
        BackupSection.NOTEBOOKS -> notebooks
    }

    fun toJson(): JsonObject = JsonObject(
        linkedMapOf<String, JsonElement>(
            "version" to JsonPrimitive(SNAPSHOT_VERSION),
            "studySystems" to studySystems.toJson(),
            "productivity" to (productivity ?: JsonNull),
            "notebooks" to (notebooks ?: JsonNull),
            "properExams" to (properExams?.toJson() ?: JsonNull),
        ),
    )

    fun toJsonText(): String = toJson().toJsonText()

    companion object {
        const val SNAPSHOT_VERSION: Int = 1

        /** Tolerant: damaged snapshot reads as null (no revert). */
        fun fromJsonText(text: String?): ExternalBackupSnapshot? {
            val root = parseJsonObjectOrNull(text) ?: return null
            if (root.stringOrNull("version") != null) return null
            val version = (root["version"] as? JsonPrimitive)
                ?.content?.toIntOrNull() ?: return null
            if (version > SNAPSHOT_VERSION) return null
            val (study, _) = parseStudySystemsBackup(root["studySystems"])
            return ExternalBackupSnapshot(
                studySystems = study,
                productivity = root["productivity"]?.takeIf { it !is JsonNull },
                notebooks = root["notebooks"]?.takeIf { it !is JsonNull },
                properExams = root["properExams"]
                    ?.takeIf { it !is JsonNull }
                    ?.let { properExamsFromSnapshotPayload(it) },
            )
        }
    }
}
