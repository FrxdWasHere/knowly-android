package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.AchievementUnlockEntity
import io.github.frxdwashere.knowly.data.library.db.ExamAttemptEntity
import io.github.frxdwashere.knowly.data.library.db.FocusBlockEntity
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import io.github.frxdwashere.knowly.data.library.db.LearningPathEntity
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonOrNull
import io.github.frxdwashere.knowly.data.library.mapping.stringArrayJson
import io.github.frxdwashere.knowly.data.library.mapping.toJsonText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * Room rows <-> [StudySystemsBackup] for one profile.
 *
 * Read is tolerant: damaged `deck_ids_json` / `nodes_json` columns
 * degrade to empty lists instead of failing the whole export.
 * Replace is delete+insert for exactly one profile; callers run it
 * inside the generation-swap transaction so history and library
 * change atomically, and the device-local sitting snapshot is
 * cleared (it references the pre-restore library).
 */
/**
 * Study-systems rows are keyed by AppProfile name ('LOCAL'/'DEMO',
 * as written by the app's RoomStudySystemsStore), while generations
 * use profile ids ('local'/'demo'). Map explicitly; never mix them.
 */
fun studySystemsProfileKey(generationProfileId: String): String =
    when (generationProfileId) {
        "local" -> "LOCAL"
        "demo" -> "DEMO"
        else -> generationProfileId
    }

suspend fun KnowlyDatabase.readStudySystemsBackup(
    profile: String,
): StudySystemsBackup {
    val dao = studySystemsDao()
    val focusRows = dao.focusBlocks(profile)
    return StudySystemsBackup(
        examAttempts = dao.examAttempts(profile).map { row ->
            ExamAttemptBackup(
                sessionId = row.sessionId,
                deckIds = (parseJsonOrNull(row.deckIdsJson) as? JsonArray)
                    ?.mapNotNull {
                        (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content
                    } ?: emptyList(),
                total = row.total,
                correct = row.correct,
                accuracyPercent = row.accuracyPercent,
                passed = row.passed,
                durationMs = row.durationMs,
                finishedAtMs = row.finishedAtMs,
            )
        },
        learningPaths = dao.paths(profile).map { row ->
            LearningPathBackup(
                id = row.pathId,
                deckId = row.deckId,
                title = row.title,
                nodes = parseJsonOrNull(row.nodesJson) as? JsonArray
                    ?: JsonArray(emptyList()),
                updatedAtMs = row.updatedAtMs,
            )
        },
        achievementUnlocks = dao.unlocks(profile)
            .map { AchievementUnlockBackup(it.achievementId, it.unlockedAtMs) }
            .sortedBy { it.id },
        focusBlocks = focusRows.mapIndexed { index, row ->
            FocusBlockBackup(
                id = row.blockId?.takeIf { it.isNotBlank() }
                    ?: derivedFocusBlockId(row.finishedAtMs, row.workMs, index),
                workMs = row.workMs,
                finishedAtMs = row.finishedAtMs,
            )
        },
    )
}

/**
 * Replace [profile]'s study-systems history with [backup] whole.
 * Other profiles (demo) are untouched. Must be called inside a
 * transaction by the applier/repository.
 */
suspend fun KnowlyDatabase.replaceStudySystemsBackup(
    profile: String,
    backup: StudySystemsBackup,
) {
    val dao = studySystemsDao()
    dao.deleteExamAttempts(profile)
    dao.deletePaths(profile)
    dao.deleteUnlocks(profile)
    dao.deleteFocusBlocks(profile)
    // Device-local sitting state references the old library.
    dao.clearSnapshot(profile)
    if (backup.examAttempts.isNotEmpty()) {
        dao.insertExamAttempts(backup.examAttempts.map { attempt ->
            ExamAttemptEntity(
                sessionId = attempt.sessionId,
                profile = profile,
                deckIdsJson = stringArrayJson(attempt.deckIds).toJsonText(),
                total = attempt.total,
                correct = attempt.correct,
                accuracyPercent = attempt.accuracyPercent,
                passed = attempt.passed,
                durationMs = attempt.durationMs,
                finishedAtMs = attempt.finishedAtMs,
            )
        })
    }
    if (backup.learningPaths.isNotEmpty()) {
        dao.upsertPaths(backup.learningPaths.map { path ->
            LearningPathEntity(
                profile = profile,
                pathId = path.id,
                deckId = path.deckId,
                title = path.title,
                nodesJson = path.nodes.toJsonText(),
                updatedAtMs = path.updatedAtMs,
            )
        })
    }
    if (backup.achievementUnlocks.isNotEmpty()) {
        dao.insertUnlocks(backup.achievementUnlocks.map { unlock ->
            AchievementUnlockEntity(profile, unlock.id, unlock.unlockedAtMs)
        })
    }
    if (backup.focusBlocks.isNotEmpty()) {
        dao.insertFocusBlocks(backup.focusBlocks.map { block ->
            FocusBlockEntity(
                profile = profile,
                workMs = block.workMs,
                finishedAtMs = block.finishedAtMs,
                blockId = block.id,
            )
        })
    }
}
