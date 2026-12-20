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
}
