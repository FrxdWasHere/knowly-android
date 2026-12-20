package io.github.frxdwashere.knowly.data.library.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Wave 2 study-systems persistence (schema v4). Profile-scoped
 * ('LOCAL' | 'DEMO'); demo rows are never exported. Snapshot is
 * device-local restore state; exam attempts / paths / unlocks /
 * focus blocks are additive history (see feature INTEGRATION.md).
 */
@Entity(tableName = "study_sitting_snapshot")
data class StudySittingSnapshotEntity(
    @PrimaryKey @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "snapshot") val snapshot: String,
    @ColumnInfo(name = "updated_at_ms") val updatedAtMs: Long,
)

@Entity(
    tableName = "exam_attempt",
    indices = [Index(value = ["profile", "finished_at_ms"])],
)
data class ExamAttemptEntity(
    @PrimaryKey @ColumnInfo(name = "session_id") val sessionId: String,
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
    indices = [Index(value = ["profile", "finished_at_ms"])],
)
data class FocusBlockEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "profile") val profile: String,
    @ColumnInfo(name = "work_ms") val workMs: Long,
    @ColumnInfo(name = "finished_at_ms") val finishedAtMs: Long,
)
