package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.data.library.db.AssessmentEntity
import io.github.frxdwashere.knowly.data.library.db.AssessmentResultEntity
import io.github.frxdwashere.knowly.data.library.db.CheatPointEntity
import io.github.frxdwashere.knowly.data.library.db.CheatSectionEntity
import io.github.frxdwashere.knowly.data.library.db.CheatSheetEntity
import io.github.frxdwashere.knowly.data.library.db.CheckpointQuestionStatEntity
import io.github.frxdwashere.knowly.data.library.db.CheckpointSrsEntity
import io.github.frxdwashere.knowly.data.library.db.ContentBlockEntity
import io.github.frxdwashere.knowly.data.library.db.CourseEntity
import io.github.frxdwashere.knowly.data.library.db.CourseModuleEntity
import io.github.frxdwashere.knowly.data.library.db.CourseProgressEntity
import io.github.frxdwashere.knowly.data.library.db.CourseSourceEntity
import io.github.frxdwashere.knowly.data.library.db.LessonEntity
import io.github.frxdwashere.knowly.data.library.db.LessonProgressEntity
import io.github.frxdwashere.knowly.data.library.db.ModuleEntity
import io.github.frxdwashere.knowly.data.library.db.ModuleProgressEntity
import io.github.frxdwashere.knowly.data.library.db.QuestionEntity
import io.github.frxdwashere.knowly.data.library.importing.StagedAssessment
import io.github.frxdwashere.knowly.data.library.importing.StagedAssessmentResult
import io.github.frxdwashere.knowly.data.library.importing.StagedBlock
import io.github.frxdwashere.knowly.data.library.importing.StagedCheatPoint
import io.github.frxdwashere.knowly.data.library.importing.StagedCheatSection
import io.github.frxdwashere.knowly.data.library.importing.StagedCheatSheet
import io.github.frxdwashere.knowly.data.library.importing.StagedCheckpointSrs
import io.github.frxdwashere.knowly.data.library.importing.StagedCourse
import io.github.frxdwashere.knowly.data.library.importing.StagedCourseModule
import io.github.frxdwashere.knowly.data.library.importing.StagedCourseProgress
import io.github.frxdwashere.knowly.data.library.importing.StagedCourseSource
import io.github.frxdwashere.knowly.data.library.importing.StagedLesson
import io.github.frxdwashere.knowly.data.library.importing.StagedLessonProgress
import io.github.frxdwashere.knowly.data.library.importing.StagedModule
import io.github.frxdwashere.knowly.data.library.importing.StagedModuleProgress
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestion
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestionStat
import io.github.frxdwashere.knowly.data.library.importing.StagedStructuredContent
import io.github.frxdwashere.knowly.data.library.importing.jsonStringArray

/** Staged structured rows <-> Room entities (generation id applied here). */

private fun parseStringListJson(json: String): List<String> =
    parseJsonObjectOrNull("""{"v":$json}""")?.stringList("v") ?: emptyList()

fun StagedCourse.toEntity(generationId: String) = CourseEntity(
    generationId = generationId,
    courseId = courseId,
    title = title,
    subject = subject,
    description = description,
    level = level,
    colorToken = colorToken,
    emoji = emoji,
    tagsJson = jsonStringArray(tags),
    isStem = isStem,
    needsEquations = needsEquations,
    needsGraphs = needsGraphs,
    labelIdsJson = jsonStringArray(labelIds),
    favorite = favorite,
    objectivesJson = jsonStringArray(objectives),
    estimatedMinutes = estimatedMinutes,
    linkedDeckIdsJson = jsonStringArray(linkedDeckIds),
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
    archived = archived,
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

fun CourseEntity.toStaged() = StagedCourse(
    courseId = courseId,
    title = title,
    subject = subject,
    description = description,
    level = level,
    colorToken = colorToken,
    emoji = emoji,
    tags = parseStringListJson(tagsJson),
    isStem = isStem,
    needsEquations = needsEquations,
    needsGraphs = needsGraphs,
    labelIds = parseStringListJson(labelIdsJson),
    favorite = favorite,
    objectives = parseStringListJson(objectivesJson),
    estimatedMinutes = estimatedMinutes,
    linkedDeckIds = parseStringListJson(linkedDeckIdsJson),
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
    archived = archived,
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

fun StagedCourseSource.toEntity(generationId: String) = CourseSourceEntity(
    generationId, courseId, sourceId, title, content, sortIndex, payloadJson,
)

fun CourseSourceEntity.toStaged() = StagedCourseSource(
    courseId, sourceId, title, content, sortIndex, payloadJson,
)

fun StagedCourseModule.toEntity(generationId: String) = CourseModuleEntity(
    generationId = generationId,
    courseId = courseId,
    courseModuleId = courseModuleId,
    title = title,
    summary = summary,
    objectivesJson = jsonStringArray(objectives),
    linkedDeckIdsJson = jsonStringArray(linkedDeckIds),
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

fun CourseModuleEntity.toStaged() = StagedCourseModule(
    courseId = courseId,
    courseModuleId = courseModuleId,
    title = title,
    summary = summary,
    objectives = parseStringListJson(objectivesJson),
    linkedDeckIds = parseStringListJson(linkedDeckIdsJson),
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

fun StagedLesson.toEntity(generationId: String) = LessonEntity(
    generationId = generationId,
    courseId = courseId,
    courseModuleId = courseModuleId,
    lessonId = lessonId,
    title = title,
    summary = summary,
    objectivesJson = jsonStringArray(objectives),
    estimatedMinutes = estimatedMinutes,
    linkedDeckIdsJson = jsonStringArray(linkedDeckIds),
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

fun LessonEntity.toStaged() = StagedLesson(
    courseId = courseId,
    courseModuleId = courseModuleId,
    lessonId = lessonId,
    title = title,
    summary = summary,
    objectives = parseStringListJson(objectivesJson),
    estimatedMinutes = estimatedMinutes,
    linkedDeckIds = parseStringListJson(linkedDeckIdsJson),
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

fun StagedAssessment.toEntity(generationId: String) = AssessmentEntity(
    generationId, courseId, assessmentId, ownerKind, courseModuleId,
    title, passingScore, timeLimitMinutes, sortIndex, payloadJson,
)

fun AssessmentEntity.toStaged() = StagedAssessment(
    courseId, assessmentId, ownerKind, courseModuleId,
    title, passingScore, timeLimitMinutes, sortIndex, payloadJson,
)

fun StagedModule.toEntity(generationId: String) = ModuleEntity(
    generationId = generationId,
    moduleId = moduleId,
    title = title,
    subject = subject,
    description = description,
    colorToken = colorToken,
    emoji = emoji,
    tagsJson = jsonStringArray(tags),
    isStem = isStem,
    needsEquations = needsEquations,
    needsGraphs = needsGraphs,
    objectivesJson = jsonStringArray(objectives),
    linkedDeckIdsJson = jsonStringArray(linkedDeckIds),
    estimatedMinutes = estimatedMinutes,
    difficulty = difficulty,
    notes = notes,
    notebookId = notebookId,
    labelIdsJson = jsonStringArray(labelIds),
    favorite = favorite,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
    archived = archived,
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

fun ModuleEntity.toStaged() = StagedModule(
    moduleId = moduleId,
    title = title,
    subject = subject,
    description = description,
    colorToken = colorToken,
    emoji = emoji,
    tags = parseStringListJson(tagsJson),
    isStem = isStem,
    needsEquations = needsEquations,
    needsGraphs = needsGraphs,
    objectives = parseStringListJson(objectivesJson),
    linkedDeckIds = parseStringListJson(linkedDeckIdsJson),
    estimatedMinutes = estimatedMinutes,
    difficulty = difficulty,
    notes = notes,
    notebookId = notebookId,
    labelIds = parseStringListJson(labelIdsJson),
    favorite = favorite,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs,
    archived = archived,
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

fun StagedBlock.toEntity(generationId: String) = ContentBlockEntity(
    generationId = generationId,
    ownerKind = ownerKind,
    courseId = courseId,
    ownerId = ownerId,
    blockId = blockId,
    type = type,
    markdown = markdown,
    highlightedTextJson = jsonStringArray(highlightedText),
    tone = tone,
    title = title,
    url = url,
    alt = alt,
    caption = caption,
    questionId = questionId,
    deckId = deckId,
    contentJson = contentJson,
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

fun ContentBlockEntity.toStaged() = StagedBlock(
    ownerKind = ownerKind,
    courseId = courseId,
    ownerId = ownerId,
    blockId = blockId,
    type = type,
    markdown = markdown,
    highlightedText = parseStringListJson(highlightedTextJson),
    tone = tone,
    title = title,
    url = url,
    alt = alt,
    caption = caption,
    questionId = questionId,
    deckId = deckId,
    contentJson = contentJson,
    sortIndex = sortIndex,
    payloadJson = payloadJson,
    searchBodyText = blockSearchText(title, markdown, caption, alt, contentJson),
)

fun StagedCheatSheet.toEntity(generationId: String) = CheatSheetEntity(
    generationId, sheetId, title, subject, colorToken,
    createdAtMs, updatedAtMs, sortIndex, payloadJson,
)

fun CheatSheetEntity.toStaged() = StagedCheatSheet(
    sheetId, title, subject, colorToken,
    createdAtMs, updatedAtMs, sortIndex, payloadJson,
)

fun StagedCheatSection.toEntity(generationId: String) = CheatSectionEntity(
    generationId, sheetId, sectionId, title, sortIndex, payloadJson,
)

fun CheatSectionEntity.toStaged() = StagedCheatSection(
    sheetId, sectionId, title, sortIndex, payloadJson,
)

fun StagedCheatPoint.toEntity(generationId: String) = CheatPointEntity(
    generationId, sheetId, sectionId, pointId, text, sortIndex, payloadJson,
)

fun CheatPointEntity.toStaged() = StagedCheatPoint(
    sheetId, sectionId, pointId, text, sortIndex, payloadJson,
)

fun StagedCourseProgress.toEntity(generationId: String) = CourseProgressEntity(
    generationId, courseId, startedAtMs, lastStudiedAtMs, payloadJson,
)

fun CourseProgressEntity.toStaged() = StagedCourseProgress(
    courseId, startedAtMs, lastStudiedAtMs, payloadJson,
)

fun StagedLessonProgress.toEntity(generationId: String) = LessonProgressEntity(
    generationId = generationId,
    courseId = courseId,
    lessonId = lessonId,
    status = status,
    openedAtMs = openedAtMs,
    completedAtMs = completedAtMs,
    readFraction = readFraction,
    notes = notes,
    bookmarksJson = jsonStringArray(bookmarks),
    payloadJson = payloadJson,
)

fun LessonProgressEntity.toStaged() = StagedLessonProgress(
    courseId = courseId,
    lessonId = lessonId,
    status = status,
    openedAtMs = openedAtMs,
    completedAtMs = completedAtMs,
    readFraction = readFraction,
    notes = notes,
    bookmarks = parseStringListJson(bookmarksJson),
    payloadJson = payloadJson,
)

fun StagedModuleProgress.toEntity(generationId: String) = ModuleProgressEntity(
    generationId = generationId,
    moduleId = moduleId,
    status = status,
    openedAtMs = openedAtMs,
    completedAtMs = completedAtMs,
    readFraction = readFraction,
    notes = notes,
    bookmarksJson = jsonStringArray(bookmarks),
    payloadJson = payloadJson,
)

fun ModuleProgressEntity.toStaged() = StagedModuleProgress(
    moduleId = moduleId,
    status = status,
    openedAtMs = openedAtMs,
    completedAtMs = completedAtMs,
    readFraction = readFraction,
    notes = notes,
    bookmarks = parseStringListJson(bookmarksJson),
    payloadJson = payloadJson,
)

fun StagedQuestionStat.toEntity(generationId: String) =
    CheckpointQuestionStatEntity(
        generationId, ownerKind, ownerId, questionId,
        attempts, correct, lastAnsweredAtMs, payloadJson,
    )

fun CheckpointQuestionStatEntity.toStaged() = StagedQuestionStat(
    ownerKind, ownerId, questionId, attempts, correct,
    lastAnsweredAtMs, payloadJson,
)

fun StagedAssessmentResult.toEntity(generationId: String) =
    AssessmentResultEntity(
        generationId, courseId, assessmentId, resultId, createdAtMs,
        score, total, percentage, passed, durationMs, sortIndex, payloadJson,
    )

fun AssessmentResultEntity.toStaged() = StagedAssessmentResult(
    courseId, assessmentId, resultId, createdAtMs,
    score, total, percentage, passed, durationMs, sortIndex, payloadJson,
)

fun StagedCheckpointSrs.toEntity(generationId: String) = CheckpointSrsEntity(
    generationId, courseId, lessonId, questionId, ease, intervalDays,
    dueAtMs, reps, lapses, lastReviewedAtMs, streak, payloadJson,
)

fun CheckpointSrsEntity.toStaged() = StagedCheckpointSrs(
    courseId, lessonId, questionId, ease, intervalDays,
    dueAtMs, reps, lapses, lastReviewedAtMs, streak, payloadJson,
)

/** Structured question row -> staged (deckId holds the owner scope key). */
fun QuestionEntity.toStagedStructured() = StagedQuestion(
    deckId = deckId,
    questionId = questionId,
    type = type,
    difficulty = difficulty,
    concept = concept,
    sortIndex = sortIndex,
    promptText = promptText,
    answerText = answerText,
    payloadJson = payloadJson,
    ownerKind = ownerKind,
    ownerId = ownerId,
    courseId = courseId,
)
