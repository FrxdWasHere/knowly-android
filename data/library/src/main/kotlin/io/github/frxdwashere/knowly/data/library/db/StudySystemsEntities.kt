package io.github.frxdwashere.knowly.data.library.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Wave 2 study-systems persistence (schema v4, backup coverage v5).
 * Profile-scoped ('LOCAL' | 'DEMO'); demo rows are never exported.
 * Snapshot is device-local restore state and is never backed up;
 * exam attempts / paths / unlocks / focus blocks are history that
 * backup export/restore carries in the additive `studySystems`
 * envelope section (see backup/BackupSections.kt).
 */
@Entity(tableName = "study_sitting_snapshot")
data class StudySittingSnapshotEntity(
    @PrimaryKey @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "snapshot") val snapshot: String,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
)

@Entity(
    tableName = "exam_attempt",
    // v5: composite PK. The v4 session-only PK let a demo attempt
    // with the same session id block (IGNORE) the local attempt.
    primaryKeys = ["profile", "session_id"],
    indices = [Index(value = ["profile", "finished_at_ms"])],
)
data class ExamAttemptEntity(
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "deck_ids_json") val deckIdsJson: String,
    @ColumnInfo(name = "total") val total: Int,
    @ColumnInfo(name = "correct") val correct: Int,
    @ColumnInfo(name = "accuracy_percent") val accuracyPercent: Double,
    @ColumnInfo(name = "passed") val passed: Boolean,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "finished_at_ms") val finishedAtMs: Long,
)

@Entity(
    tableName = "learning_path",
    primaryKeys = ["profile", "path_id"],
)
data class LearningPathEntity(
    @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "path_id") val pathId: String,
    @ColumnInfo(name = "deck_id") val deckId: String,
    @ColumnInfo(name = "title") val title: String,
    /** JSON array of {id,title,cardKeys[]} — state is derived, never stored. */
    @ColumnInfo(name = "nodes_json") val nodesJson: String,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
)

@Entity(
    tableName = "achievement_unlock",
    primaryKeys = ["profile", "achievement_id"],
)
data class AchievementUnlockEntity(
    @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "achievement_id") val achievementId: String,
    @ColumnInfo(name = "unlocked_at_ms") val unlockedAtMs: Long,
)

@Entity(
    tableName = "focus_block",
    indices = [
        Index(value = ["profile", "finished_at_ms"]),
        Index(value = ["profile", "block_id"], unique = true),
    ],
)
data class FocusBlockEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "work_ms") val workMs: Long,
    @ColumnInfo(name = "finished_at_ms") val finishedAtMs: Long,
    /**
     * Stable backup identity (v5). Null for rows recorded before
     * v5 / by stores that do not mint one; export derives a
     * deterministic id and restore persists it, so the id is stable
     * from the first round-trip on. SQLite unique index permits
     * multiple NULLs.
     */
    @ColumnInfo(name = "block_id") val blockId: String? = null,
)

/**
 * Pre-restore snapshot of state outside the generations
 * (study-systems history + productivity/notebook participant
 * payloads), keyed by the recovery generation it belongs to.
 * Restoring that generation reverts the external state too;
 * pruning the generation deletes its snapshot. Profile-scoped so
 * a local snapshot can never revert demo state or vice versa.
 */
@Entity(
    tableName = "backup_recovery_snapshot",
    primaryKeys = ["profile", "generation_id"],
)
data class BackupRecoverySnapshotEntity(
    @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "generation_id") val generationId: String,
    /** ExternalBackupSnapshot JSON (version 1). */
    @ColumnInfo(name = "payload_json") val payloadJson: String,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
)
