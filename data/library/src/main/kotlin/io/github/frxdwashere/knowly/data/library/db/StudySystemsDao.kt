package io.github.frxdwashere.knowly.data.library.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface StudySystemsDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(row: StudySittingSnapshotEntity)

    @Query("SELECT snapshot FROM study_sitting_snapshot WHERE profile = :profile")
    suspend fun snapshot(profile: String): String?

    @Query("DELETE FROM study_sitting_snapshot WHERE profile = :profile")
    suspend fun clearSnapshot(profile: String)

    /** IGNORE = sessionId idempotency for exam attempts. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExamAttempt(row: ExamAttemptEntity): Long

    @Query(
        "SELECT * FROM exam_attempt WHERE profile = :profile " +
            "ORDER BY finished_at_ms ASC",
    )
    suspend fun examAttempts(profile: String): List<ExamAttemptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPath(row: LearningPathEntity)

    @Query("SELECT * FROM learning_path WHERE profile = :profile ORDER BY updated_at_ms ASC")
    suspend fun paths(profile: String): List<LearningPathEntity>

    /** IGNORE = idempotent unlocks; rowId -1 means already recorded. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertUnlock(row: AchievementUnlockEntity): Long

    @Query("SELECT * FROM achievement_unlock WHERE profile = :profile")
    suspend fun unlocks(profile: String): List<AchievementUnlockEntity>

    @Insert
    suspend fun insertFocusBlock(row: FocusBlockEntity)

    @Query(
        "SELECT COALESCE(SUM(work_ms), 0) FROM focus_block WHERE profile = :profile",
    )
    suspend fun focusWorkMsTotal(profile: String): Long

    // -- backup export/restore (Wave 3) --------------------------------
    // Replace is delete+insert inside the caller's transaction, so a
    // restore never merges stale history into the restored library
    // and a failed restore leaves the prior history whole.

    @Query(
        "SELECT * FROM focus_block WHERE profile = :profile " +
            "ORDER BY finished_at_ms ASC, id ASC",
    )
    suspend fun focusBlocks(profile: String): List<FocusBlockEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExamAttempts(rows: List<ExamAttemptEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPaths(rows: List<LearningPathEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertUnlocks(rows: List<AchievementUnlockEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFocusBlocks(rows: List<FocusBlockEntity>)

    @Query("DELETE FROM exam_attempt WHERE profile = :profile")
    suspend fun deleteExamAttempts(profile: String)

    @Query("DELETE FROM learning_path WHERE profile = :profile")
    suspend fun deletePaths(profile: String)

    @Query("DELETE FROM achievement_unlock WHERE profile = :profile")
    suspend fun deleteUnlocks(profile: String)

    @Query("DELETE FROM focus_block WHERE profile = :profile")
    suspend fun deleteFocusBlocks(profile: String)

    // -- recovery snapshots ---------------------------------------------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoverySnapshot(row: BackupRecoverySnapshotEntity)

    @Query(
        "SELECT * FROM backup_recovery_snapshot " +
            "WHERE profile = :profile AND generation_id = :generationId",
    )
    suspend fun recoverySnapshot(
        profile: String,
        generationId: String,
    ): BackupRecoverySnapshotEntity?

    @Query(
        "DELETE FROM backup_recovery_snapshot " +
            "WHERE profile = :profile AND generation_id = :generationId",
    )
    suspend fun deleteRecoverySnapshot(profile: String, generationId: String)

    @Query(
        "DELETE FROM backup_recovery_snapshot WHERE generation_id IN (:generationIds)",
    )
    suspend fun deleteRecoverySnapshotsForGenerations(
        generationIds: List<String>,
    )
}
