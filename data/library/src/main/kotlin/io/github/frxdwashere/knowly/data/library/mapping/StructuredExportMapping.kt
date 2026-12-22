package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.contentBlockDataFromJson
import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.AssessmentId
import io.github.frxdwashere.knowly.core.model.AssessmentResult
import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.CalloutTone
import io.github.frxdwashere.knowly.core.model.CheatPoint
import io.github.frxdwashere.knowly.core.model.CheatPointId
import io.github.frxdwashere.knowly.core.model.CheatSection
import io.github.frxdwashere.knowly.core.model.CheatSectionId
import io.github.frxdwashere.knowly.core.model.CheatSheet
import io.github.frxdwashere.knowly.core.model.CheatSheetId
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.CourseModule
import io.github.frxdwashere.knowly.core.model.CourseModuleId
import io.github.frxdwashere.knowly.core.model.CourseProgress
import io.github.frxdwashere.knowly.core.model.CourseSource
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.LessonProgress
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ModuleProgress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionStat
import io.github.frxdwashere.knowly.core.model.ReadingStatus
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.data.library.backup.interleaveByAuthoredPosition
import io.github.frxdwashere.knowly.data.library.backup.normalizePreservedEntries
import io.github.frxdwashere.knowly.data.library.backup.preservedEntryPosition
import io.github.frxdwashere.knowly.data.library.backup.stripPreservedPositionMirror
import io.github.frxdwashere.knowly.data.library.importing.StagedAssessment
import io.github.frxdwashere.knowly.data.library.importing.StagedAssessmentResult
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestionStat
import io.github.frxdwashere.knowly.data.library.importing.StagedCheckpointSrs
import io.github.frxdwashere.knowly.data.library.importing.StagedCourseProgress
import io.github.frxdwashere.knowly.data.library.importing.StagedLessonProgress
import io.github.frxdwashere.knowly.data.library.importing.StagedModuleProgress
import io.github.frxdwashere.knowly.data.library.importing.StagedBlock
import io.github.frxdwashere.knowly.data.library.importing.StagedCheatSheet
import io.github.frxdwashere.knowly.data.library.importing.StagedCourse
import io.github.frxdwashere.knowly.data.library.importing.StagedModule
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestion
import io.github.frxdwashere.knowly.data.library.importing.StagedStructuredContent
import io.github.frxdwashere.knowly.data.library.importing.StructuredOwnerKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * checkpoint_srs rows for a standalone module carry
 * `course_id = "module:<moduleId>"`, `lesson_id = ""` so they can
 * never collide with a course whose id equals the module's.
 */
const val MODULE_CHECKPOINT_SRS_PREFIX: String = "module:"

/**
 * Structured-content export + model reconstruction from staged rows.
 *
 * Two export shapes share one builder:
 * - backup (web stored shape): unknown payload fields overlaid under
 *   modelled fields, progress included at AppState level;
 * - single-file (stored shape, strict-importable fields only): unknown
 *   payload omitted, questions filtered to strict-known fields. A file
 *   whose questions lack tutor.whyCorrect re-imports via the lenient
 *   path, not strict generator validation.
 */

private class Fields {
    val map = LinkedHashMap<String, JsonElement>()
    fun put(key: String, value: String?) {
        value?.let { map[key] = JsonPrimitive(it) }
    }
    fun put(key: String, value: Boolean?) {
        value?.let { map[key] = JsonPrimitive(it) }
    }
    fun put(key: String, value: Long) {
        map[key] = JsonPrimitive(value)
    }
    fun put(key: String, value: Double?) {
        value?.takeIf { it.isFinite() }?.let { map[key] = JsonPrimitive(it) }
    }
    fun put(key: String, value: Int) {
        map[key] = JsonPrimitive(value)
    }
    fun putList(key: String, values: List<String>) {
        map[key] = stringArrayJson(values)
    }
    fun putListIfNotEmpty(key: String, values: List<String>) {
        if (values.isNotEmpty()) putList(key, values)
    }
    fun putElement(key: String, value: JsonElement) {
        map[key] = value
    }
    fun build(): JsonObject = JsonObject(map)
}

private fun payloadFields(payloadJson: String?, includePayload: Boolean): Fields {
    val fields = Fields()
    if (includePayload) {
        parseJsonObjectOrNull(payloadJson)?.forEach { (key, value) ->
            if (key != "potatoMode") fields.map[key] = stripPotatoMode(value)
        }
    }
    return fields
}

private fun questionJson(
    question: StagedQuestion,
    includePayload: Boolean,
): JsonObject? {
    val payload = parseJsonObjectOrNull(question.payloadJson)
    if (includePayload) {
        val base = payload ?: JsonObject(
            mapOf(
                "type" to JsonPrimitive(question.type),
                "question" to JsonPrimitive(question.promptText),
                "answer" to JsonPrimitive(question.answerText ?: ""),
            ),
        )
        return stripPotatoModeFromObject(
            base.overlay(mapOf("id" to JsonPrimitive(question.questionId))),
        )
    }
    return payload?.let { strictQuestionJson(it, question.questionId) }
}

private fun questionsJson(
    questions: List<StagedQuestion>,
    includePayload: Boolean,
): JsonArray = JsonArray(
    questions.sortedBy { it.sortIndex }
        .mapNotNull { questionJson(it, includePayload) },
)

/**
 * Single-file export pool: nine-type questions plus preserved
 * exam-grade raw questions for this container, interleaved at
 * their authored positions (unpositioned legacy entries append),
 * so checkpoint blocks resolve and the file re-imports whole in
 * authored order. Backup export (includePayload) keeps
 * exam-grade only in the side-channel blob, matching web stored
 * shape.
 */
private fun questionsJson(
    questions: List<StagedQuestion>,
    includePayload: Boolean,
    preserved: List<JsonObject>,
    container: String,
    containerId: String,
): JsonArray {
    if (includePayload) return questionsJson(questions, includePayload)
    val native = questions.sortedBy { it.sortIndex }
    val nativeIds = native.map { it.questionId }.toSet()
    val exam = normalizePreservedEntries(
        preserved.filter { entry ->
            entry.stringOrNull("container") == container &&
                entry.stringOrNull("containerId") == containerId
        },
    ).mapNotNull { entry ->
        val question = entry["question"] as? JsonObject
            ?: return@mapNotNull null
        val clean = stripPotatoModeFromObject(
            stripPreservedPositionMirror(question),
        )
        val id = clean.stringOrNull("id")
        val resolved = if (id != null && id in nativeIds) {
            var candidate = "$id-2"
            var suffix = 3
            while (candidate in nativeIds) {
                candidate = "$id-$suffix"
                suffix++
            }
            clean.overlay(mapOf("id" to JsonPrimitive(candidate)))
        } else {
            clean
        }
        preservedEntryPosition(entry) to resolved
    }
    return JsonArray(
        interleaveByAuthoredPosition(
            native.map { questionJson(it, includePayload) },
            exam,
        ),
    )
}

private fun blockJson(block: StagedBlock, includePayload: Boolean): JsonObject {
    val knownType = BlockType.fromWireName(block.type) != null
    if (!knownType && includePayload) {
        // Unknown future type: emit the preserved object verbatim, with
        // the resolved id overlaid.
        val raw = parseJsonObjectOrNull(block.payloadJson)
        if (raw != null) {
            return stripPotatoModeFromObject(
                raw.overlay(mapOf("id" to JsonPrimitive(block.blockId))),
            )
        }
    }
    val fields = payloadFields(block.payloadJson, includePayload && knownType)
    fields.put("id", block.blockId)
    fields.put("type", block.type)
    fields.put("markdown", block.markdown)
    fields.putListIfNotEmpty("highlightedText", block.highlightedText)
    fields.put("tone", block.tone)
    fields.put("title", block.title)
    fields.put("url", block.url)
    fields.put("alt", block.alt)
    fields.put("caption", block.caption)
    fields.put("questionId", block.questionId)
    fields.put("deckId", block.deckId)
    block.contentJson?.let { content ->
        parseJsonObjectOrNull(content)?.let {
            fields.putElement("content", stripPotatoMode(it))
        }
    }
    return fields.build()
}

private fun blocksJson(
    blocks: List<StagedBlock>,
    includePayload: Boolean,
): JsonArray = JsonArray(
    blocks.sortedBy { it.sortIndex }.map { blockJson(it, includePayload) },
)

private fun assessmentJson(
    assessment: StagedAssessment,
    questions: List<StagedQuestion>,
    includePayload: Boolean,
    preserved: List<JsonObject> = emptyList(),
): JsonObject {
    val fields = payloadFields(assessment.payloadJson, includePayload)
    fields.put("id", assessment.assessmentId)
    fields.put("title", assessment.title)
    fields.putElement(
        "questions",
        questionsJson(
            questions, includePayload, preserved,
            "assessment", assessment.assessmentId,
        ),
    )
    fields.put("passingScore", assessment.passingScore)
    fields.put("timeLimitMinutes", assessment.timeLimitMinutes)
    return fields.build()
}

/** One course in web stored shape (backup) or single-file shape. */
fun courseToJson(
    course: StagedCourse,
    structured: StagedStructuredContent,
    questions: List<StagedQuestion>,
    includePayload: Boolean = true,
    preserved: List<JsonObject> = emptyList(),
): JsonObject {
    val fields = payloadFields(course.payloadJson, includePayload)
    fields.put("id", course.courseId)
    fields.put("title", course.title)
    fields.put("subject", course.subject)
    fields.put("description", course.description)
    fields.put("level", course.level)
    fields.put("color", course.colorToken ?: "")
    fields.put("emoji", course.emoji)
    fields.putList("tags", course.tags)
    fields.put("isSTEM", course.isStem)
    fields.put("needsEquations", course.needsEquations)
    fields.put("needsGraphs", course.needsGraphs)
    fields.putListIfNotEmpty("labelIds", course.labelIds)
    fields.put("favorite", course.favorite)
    fields.putList("objectives", course.objectives)
    fields.put("estimatedMinutes", course.estimatedMinutes)
    fields.putElement(
        "sources",
        JsonArray(
            structured.courseSources
                .filter { it.courseId == course.courseId }
                .sortedBy { it.sortIndex }
                .map { source ->
                    val sourceFields =
                        payloadFields(source.payloadJson, includePayload)
                    sourceFields.put("id", source.sourceId)
                    sourceFields.put("title", source.title)
                    sourceFields.put("content", source.content)
                    sourceFields.build()
                },
        ),
    )
    fields.putElement(
        "modules",
        JsonArray(
            structured.courseModules
                .filter { it.courseId == course.courseId }
                .sortedBy { it.sortIndex }
                .map { module ->
                    val moduleFields =
                        payloadFields(module.payloadJson, includePayload)
                    moduleFields.put("id", module.courseModuleId)
                    moduleFields.put("title", module.title)
                    moduleFields.put("summary", module.summary)
                    moduleFields.putList("objectives", module.objectives)
                    moduleFields.putElement(
                        "lessons",
                        JsonArray(
                            structured.lessons
                                .filter {
                                    it.courseId == course.courseId &&
                                        it.courseModuleId == module.courseModuleId
                                }
                                .sortedBy { it.sortIndex }
                                .map { lesson ->
                                    val lessonFields = payloadFields(
                                        lesson.payloadJson, includePayload,
                                    )
                                    lessonFields.put("id", lesson.lessonId)
                                    lessonFields.put("title", lesson.title)
                                    lessonFields.put("summary", lesson.summary)
                                    lessonFields.putList(
                                        "objectives", lesson.objectives,
                                    )
                                    lessonFields.put(
                                        "estimatedMinutes",
                                        lesson.estimatedMinutes,
                                    )
                                    lessonFields.putElement(
                                        "blocks",
                                        blocksJson(
                                            structured.blocks.filter {
                                                it.ownerKind ==
                                                    StructuredOwnerKind.LESSON &&
                                                    it.courseId == course.courseId &&
                                                    it.ownerId == lesson.lessonId
                                            },
                                            includePayload,
                                        ),
                                    )
                                    lessonFields.putElement(
                                        "questions",
                                        questionsJson(
                                            questions.filter {
                                                it.ownerKind ==
                                                    StructuredOwnerKind.LESSON &&
                                                    it.courseId == course.courseId &&
                                                    it.ownerId == lesson.lessonId
                                            },
                                            includePayload,
                                            preserved,
                                            "lesson",
                                            lesson.lessonId,
                                        ),
                                    )
                                    lessonFields.putList(
                                        "linkedDeckIds", lesson.linkedDeckIds,
                                    )
                                    lessonFields.build()
                                },
                        ),
                    )
                    structured.assessments
                        .firstOrNull {
                            it.courseId == course.courseId &&
                                it.ownerKind == StructuredOwnerKind.COURSE_MODULE &&
                                it.courseModuleId == module.courseModuleId
                        }
                        ?.let { quiz ->
                            moduleFields.putElement(
                                "quiz",
                                assessmentJson(
                                    quiz,
                                    questions.filter {
                                        it.ownerKind ==
                                            StructuredOwnerKind.ASSESSMENT &&
                                            it.courseId == course.courseId &&
                                            it.ownerId == quiz.assessmentId
                                    },
                                    includePayload,
                                    preserved,
                                ),
                            )
                        }
                    moduleFields.putList("linkedDeckIds", module.linkedDeckIds)
                    moduleFields.build()
                },
        ),
    )
    structured.assessments
        .firstOrNull {
            it.courseId == course.courseId &&
                it.ownerKind == StructuredOwnerKind.COURSE
        }
        ?.let { exam ->
            fields.putElement(
                "finalExam",
                assessmentJson(
                    exam,
                    questions.filter {
                        it.ownerKind == StructuredOwnerKind.ASSESSMENT &&
                            it.courseId == course.courseId &&
                            it.ownerId == exam.assessmentId
                    },
                    includePayload,
                    preserved,
                ),
            )
        }
    fields.putList("linkedDeckIds", course.linkedDeckIds)
    fields.put("createdAt", course.createdAtMs)
    fields.put("updatedAt", course.updatedAtMs)
    if (course.archived) fields.put("archived", true)
    return fields.build()
}

/** One standalone module in web stored shape or single-file shape. */
fun moduleToJson(
    module: StagedModule,
    structured: StagedStructuredContent,
    questions: List<StagedQuestion>,
    includePayload: Boolean = true,
    preserved: List<JsonObject> = emptyList(),
): JsonObject {
    val fields = payloadFields(module.payloadJson, includePayload)
    fields.put("id", module.moduleId)
    fields.put("title", module.title)
    fields.put("subject", module.subject)
    fields.put("description", module.description)
    fields.put("color", module.colorToken ?: "")
    fields.put("emoji", module.emoji ?: "")
    fields.putList("tags", module.tags)
    fields.put("isSTEM", module.isStem ?: false)
    fields.put("needsEquations", module.needsEquations ?: false)
    fields.put("needsGraphs", module.needsGraphs ?: false)
    fields.putList("objectives", module.objectives)
    fields.putElement(
        "blocks",
        blocksJson(
            structured.blocks.filter {
                it.ownerKind == StructuredOwnerKind.MODULE &&
                    it.ownerId == module.moduleId
            },
            includePayload,
        ),
    )
    fields.putElement(
        "questions",
        questionsJson(
            questions.filter {
                it.ownerKind == StructuredOwnerKind.MODULE &&
                    it.ownerId == module.moduleId
            },
            includePayload,
            preserved,
            "module",
            module.moduleId,
        ),
    )
    fields.putList("linkedDeckIds", module.linkedDeckIds)
    fields.put("estimatedMinutes", module.estimatedMinutes)
    fields.put("difficulty", module.difficulty)
    fields.put("notes", module.notes)
    fields.put("notebookId", module.notebookId)
    fields.putListIfNotEmpty("labelIds", module.labelIds)
    fields.put("favorite", module.favorite)
    fields.put("createdAt", module.createdAtMs)
    fields.put("updatedAt", module.updatedAtMs)
    if (module.archived) fields.put("archived", true)
    return fields.build()
}

/** One cheat sheet; points emit as {id, text} so point identity survives. */
fun cheatSheetToJson(
    sheet: StagedCheatSheet,
    structured: StagedStructuredContent,
    includePayload: Boolean = true,
): JsonObject {
    val fields = payloadFields(sheet.payloadJson, includePayload)
    fields.put("id", sheet.sheetId)
    fields.put("title", sheet.title)
    fields.put("subject", sheet.subject)
    fields.put("color", sheet.colorToken ?: "")
    fields.putElement(
        "sections",
        JsonArray(
            structured.cheatSections
                .filter { it.sheetId == sheet.sheetId }
                .sortedBy { it.sortIndex }
                .map { section ->
                    val sectionFields =
                        payloadFields(section.payloadJson, includePayload)
                    sectionFields.put("id", section.sectionId)
                    sectionFields.put("title", section.title)
                    sectionFields.putElement(
                        "points",
                        JsonArray(
                            structured.cheatPoints
                                .filter {
                                    it.sheetId == sheet.sheetId &&
                                        it.sectionId == section.sectionId
                                }
                                .sortedBy { it.sortIndex }
                                .map { point ->
                                    val pointFields = payloadFields(
                                        point.payloadJson, includePayload,
                                    )
                                    pointFields.put("id", point.pointId)
                                    pointFields.put("text", point.text)
                                    pointFields.build()
                                },
                        ),
                    )
                    sectionFields.build()
                },
        ),
    )
    fields.put("createdAt", sheet.createdAtMs)
    fields.put("updatedAt", sheet.updatedAtMs)
    return fields.build()
}

// ------------------------------------------------------------ progress JSON

private fun srsCardJson(
    ease: Double,
    intervalDays: Double,
    dueAtMs: Long,
    reps: Int,
    lapses: Int,
    lastReviewedAtMs: Long,
    streak: Int,
    payloadJson: String?,
): JsonObject {
    val fields = payloadFields(payloadJson, includePayload = true)
    fields.put("ease", ease)
    fields.put("interval", intervalDays)
    fields.put("due", dueAtMs)
    fields.put("reps", reps)
    fields.put("lapses", lapses)
    fields.put("lastReviewed", lastReviewedAtMs)
    fields.put("streak", streak)
    return fields.build()
}

/** AppState `courseProgress` object from staged progress rows. */
fun courseProgressToJson(structured: StagedStructuredContent): JsonObject {
    val courseIds = (
        structured.courseProgress.map { it.courseId } +
            structured.lessonProgress.map { it.courseId } +
            structured.questionStats
                .filter { it.ownerKind == StructuredOwnerKind.COURSE }
                .map { it.ownerId } +
            structured.assessmentResults.map { it.courseId }
        ).distinct()
    val out = LinkedHashMap<String, JsonElement>()
    for (courseId in courseIds) {
        val progress = structured.courseProgress
            .firstOrNull { it.courseId == courseId }
        val fields = payloadFields(progress?.payloadJson, includePayload = true)
        fields.put("courseId", courseId)
        fields.put("startedAt", progress?.startedAtMs ?: 0L)
        progress?.lastStudiedAtMs?.let { fields.put("lastStudiedAt", it) }
        val lessons = LinkedHashMap<String, JsonElement>()
        for (lesson in structured.lessonProgress.filter { it.courseId == courseId }) {
            val lessonFields = payloadFields(lesson.payloadJson, true)
            lessonFields.put("status", lesson.status)
            lesson.openedAtMs?.let { lessonFields.put("openedAt", it) }
            lesson.completedAtMs?.let { lessonFields.put("completedAt", it) }
            lessonFields.put("readFraction", lesson.readFraction)
            val srs = structured.checkpointSrs.filter {
                it.courseId == courseId && it.lessonId == lesson.lessonId
            }
            lessonFields.putElement(
                "srs",
                JsonObject(
                    srs.associate { card ->
                        card.questionId to srsCardJson(
                            card.ease, card.intervalDays, card.dueAtMs,
                            card.reps, card.lapses, card.lastReviewedAtMs,
                            card.streak, card.payloadJson,
                        )
                    },
                ),
            )
            lessonFields.put("notes", lesson.notes)
            lessonFields.putListIfNotEmpty("bookmarks", lesson.bookmarks)
            lessons[lesson.lessonId] = lessonFields.build()
        }
        // Lessons with checkpoint SRS but no progress row still export.
        for (card in structured.checkpointSrs.filter { it.courseId == courseId }) {
            if (card.lessonId in lessons) continue
            val srs = structured.checkpointSrs.filter {
                it.courseId == courseId && it.lessonId == card.lessonId
            }
            val lessonFields = Fields()
            lessonFields.put("status", "not-started")
            lessonFields.putElement(
                "srs",
                JsonObject(
                    srs.associate {
                        it.questionId to srsCardJson(
                            it.ease, it.intervalDays, it.dueAtMs, it.reps,
                            it.lapses, it.lastReviewedAtMs, it.streak,
                            it.payloadJson,
                        )
                    },
                ),
            )
            lessons[card.lessonId] = lessonFields.build()
        }
        fields.putElement("lessons", JsonObject(lessons))
        fields.putElement(
            "questionStats",
            JsonObject(
                structured.questionStats
                    .filter {
                        it.ownerKind == StructuredOwnerKind.COURSE &&
                            it.ownerId == courseId
                    }
                    .associate { stat ->
                        val statFields = payloadFields(stat.payloadJson, true)
                        statFields.put("attempts", stat.attempts)
                        statFields.put("correct", stat.correct)
                        statFields.put("lastSeen", stat.lastAnsweredAtMs)
                        stat.questionId to statFields.build()
                    },
            ),
        )
        val assessments = LinkedHashMap<String, JsonElement>()
        for ((assessmentId, results) in structured.assessmentResults
            .filter { it.courseId == courseId }
            .groupBy { it.assessmentId }) {
            assessments[assessmentId] = JsonArray(
                results.sortedBy { it.sortIndex }.map { result ->
                    val resultFields = payloadFields(result.payloadJson, true)
                    resultFields.put("id", result.resultId)
                    resultFields.put("assessmentId", result.assessmentId)
                    resultFields.put("createdAt", result.createdAtMs)
                    resultFields.put("score", result.score)
                    resultFields.put("total", result.total)
                    resultFields.put("percentage", result.percentage)
                    resultFields.put("passed", result.passed)
                    resultFields.put("durationMs", result.durationMs)
                    resultFields.build()
                },
            )
        }
        fields.putElement("assessments", JsonObject(assessments))
        out[courseId] = fields.build()
    }
    return JsonObject(out)
}

/** AppState `moduleProgress` object from staged progress rows. */
fun moduleProgressToJson(structured: StagedStructuredContent): JsonObject {
    val moduleIds = (
        structured.moduleProgress.map { it.moduleId } +
            structured.questionStats
                .filter { it.ownerKind == StructuredOwnerKind.MODULE }
                .map { it.ownerId } +
            structured.checkpointSrs
                .filter { it.courseId.startsWith(MODULE_CHECKPOINT_SRS_PREFIX) }
                .map { it.courseId.removePrefix(MODULE_CHECKPOINT_SRS_PREFIX) }
        ).distinct()
    val out = LinkedHashMap<String, JsonElement>()
    for (moduleId in moduleIds) {
        val progress = structured.moduleProgress
            .firstOrNull { it.moduleId == moduleId }
        val fields = payloadFields(progress?.payloadJson, includePayload = true)
        fields.put("moduleId", moduleId)
        fields.put("status", progress?.status ?: "not-started")
        fields.put("openedAt", progress?.openedAtMs ?: 0L)
        progress?.completedAtMs?.let { fields.put("completedAt", it) }
        fields.put("readFraction", progress?.readFraction)
        fields.putElement(
            "questionStats",
            JsonObject(
                structured.questionStats
                    .filter {
                        it.ownerKind == StructuredOwnerKind.MODULE &&
                            it.ownerId == moduleId
                    }
                    .associate { stat ->
                        val statFields = payloadFields(stat.payloadJson, true)
                        statFields.put("attempts", stat.attempts)
                        statFields.put("correct", stat.correct)
                        statFields.put("lastAnsweredAt", stat.lastAnsweredAtMs)
                        stat.questionId to statFields.build()
                    },
            ),
        )
        // Additive checkpoint SRS (web ModuleProgress has no srs
        // field yet; older clients ignore the unknown object).
        val srs = structured.checkpointSrs.filter {
            it.courseId == MODULE_CHECKPOINT_SRS_PREFIX + moduleId
        }
        if (srs.isNotEmpty()) {
            fields.putElement(
                "srs",
                JsonObject(
                    srs.associate { card ->
                        card.questionId to srsCardJson(
                            card.ease, card.intervalDays, card.dueAtMs,
                            card.reps, card.lapses, card.lastReviewedAtMs,
                            card.streak, card.payloadJson,
                        )
                    },
                ),
            )
        }
        fields.put("notes", progress?.notes)
        fields.putListIfNotEmpty("bookmarks", progress?.bookmarks ?: emptyList())
        out[moduleId] = fields.build()
    }
    return JsonObject(out)
}

// ------------------------------------------------------------ model views

private fun StagedBlock.toModel(): ContentBlock {
    val blockType = BlockType.fromWireName(type)
    return ContentBlock(
        id = BlockId(blockId),
        type = blockType,
        typeName = type,
        markdown = markdown,
        highlightedText = highlightedText,
        tone = tone?.let { CalloutTone.fromWireName(it) },
        title = title,
        url = url,
        alt = alt,
        caption = caption,
        questionId = questionId?.let { QuestionId(it) },
        deckId = deckId?.let { DeckId(it) },
        data = contentBlockDataFromJson(
            blockType,
            parseJsonObjectOrNull(contentJson),
        ),
    )
}

private fun List<StagedQuestion>.toModels(): List<Question> =
    sortedBy { it.sortIndex }.map { question ->
        questionPayloadToModel(
            payloadJson = question.payloadJson,
            questionId = question.questionId,
            typeWireName = question.type,
            promptText = question.promptText,
            answerText = question.answerText,
            difficultyWireName = question.difficulty,
            concept = question.concept,
        )
    }

fun stagedToCourse(
    course: StagedCourse,
    structured: StagedStructuredContent,
    questions: List<StagedQuestion>,
): Course = Course(
    id = CourseId(course.courseId),
    title = course.title,
    subject = course.subject,
    description = course.description,
    level = course.level,
    color = course.colorToken ?: "",
    emoji = course.emoji,
    tags = course.tags,
    isSTEM = course.isStem,
    needsEquations = course.needsEquations,
    needsGraphs = course.needsGraphs,
    labelIds = course.labelIds,
    favorite = course.favorite,
    objectives = course.objectives,
    estimatedMinutes = course.estimatedMinutes,
    sources = structured.courseSources
        .filter { it.courseId == course.courseId }
        .sortedBy { it.sortIndex }
        .map { CourseSource(it.sourceId, it.title, it.content) },
    modules = structured.courseModules
        .filter { it.courseId == course.courseId }
        .sortedBy { it.sortIndex }
        .map { module ->
            CourseModule(
                id = CourseModuleId(module.courseModuleId),
                title = module.title,
                summary = module.summary,
                objectives = module.objectives,
                lessons = structured.lessons
                    .filter {
                        it.courseId == course.courseId &&
                            it.courseModuleId == module.courseModuleId
                    }
                    .sortedBy { it.sortIndex }
                    .map { lesson ->
                        Lesson(
                            id = LessonId(lesson.lessonId),
                            title = lesson.title,
                            summary = lesson.summary,
                            objectives = lesson.objectives,
                            estimatedMinutes = lesson.estimatedMinutes,
                            blocks = structured.blocks
                                .filter {
                                    it.ownerKind == StructuredOwnerKind.LESSON &&
                                        it.courseId == course.courseId &&
                                        it.ownerId == lesson.lessonId
                                }
                                .sortedBy { it.sortIndex }
                                .map { it.toModel() },
                            questions = questions.filter {
                                it.ownerKind == StructuredOwnerKind.LESSON &&
                                    it.courseId == course.courseId &&
                                    it.ownerId == lesson.lessonId
                            }.toModels(),
                            linkedDeckIds = lesson.linkedDeckIds.map { DeckId(it) },
                        )
                    },
                quiz = structured.assessments
                    .firstOrNull {
                        it.courseId == course.courseId &&
                            it.ownerKind == StructuredOwnerKind.COURSE_MODULE &&
                            it.courseModuleId == module.courseModuleId
                    }
                    ?.let { stagedToAssessment(it, questions) },
                linkedDeckIds = module.linkedDeckIds.map { DeckId(it) },
            )
        },
    finalExam = structured.assessments
        .firstOrNull {
            it.courseId == course.courseId &&
                it.ownerKind == StructuredOwnerKind.COURSE
        }
        ?.let { stagedToAssessment(it, questions) },
    linkedDeckIds = course.linkedDeckIds.map { DeckId(it) },
    createdAtMs = course.createdAtMs,
    updatedAtMs = course.updatedAtMs,
    archived = course.archived,
)

private fun stagedToAssessment(
    assessment: StagedAssessment,
    questions: List<StagedQuestion>,
): Assessment = Assessment(
    id = AssessmentId(assessment.assessmentId),
    title = assessment.title,
    questions = questions.filter {
        it.ownerKind == StructuredOwnerKind.ASSESSMENT &&
            it.courseId == assessment.courseId &&
            it.ownerId == assessment.assessmentId
    }.toModels(),
    passingScore = assessment.passingScore,
    timeLimitMinutes = assessment.timeLimitMinutes,
)

fun stagedToModule(
    module: StagedModule,
    structured: StagedStructuredContent,
    questions: List<StagedQuestion>,
): StudyModule = StudyModule(
    id = ModuleId(module.moduleId),
    title = module.title,
    subject = module.subject,
    description = module.description,
    color = module.colorToken ?: "",
    emoji = module.emoji ?: "",
    tags = module.tags,
    isSTEM = module.isStem ?: false,
    needsEquations = module.needsEquations ?: false,
    needsGraphs = module.needsGraphs ?: false,
    objectives = module.objectives,
    blocks = structured.blocks
        .filter {
            it.ownerKind == StructuredOwnerKind.MODULE &&
                it.ownerId == module.moduleId
        }
        .sortedBy { it.sortIndex }
        .map { it.toModel() },
    questions = questions.filter {
        it.ownerKind == StructuredOwnerKind.MODULE &&
            it.ownerId == module.moduleId
    }.toModels(),
    linkedDeckIds = module.linkedDeckIds.map { DeckId(it) },
    estimatedMinutes = module.estimatedMinutes,
    difficulty = module.difficulty,
    notes = module.notes,
    notebookId = module.notebookId,
    labelIds = module.labelIds,
    favorite = module.favorite,
    createdAtMs = module.createdAtMs,
    updatedAtMs = module.updatedAtMs,
    archived = module.archived,
)

fun stagedToCheatSheet(
    sheet: StagedCheatSheet,
    structured: StagedStructuredContent,
): CheatSheet = CheatSheet(
    id = CheatSheetId(sheet.sheetId),
    title = sheet.title,
    subject = sheet.subject,
    color = sheet.colorToken ?: "",
    sections = structured.cheatSections
        .filter { it.sheetId == sheet.sheetId }
        .sortedBy { it.sortIndex }
        .map { section ->
            CheatSection(
                id = CheatSectionId(section.sectionId),
                title = section.title,
                points = structured.cheatPoints
                    .filter {
                        it.sheetId == sheet.sheetId &&
                            it.sectionId == section.sectionId
                    }
                    .sortedBy { it.sortIndex }
                    .map { CheatPoint(CheatPointId(it.pointId), it.text) },
            )
        },
    createdAtMs = sheet.createdAtMs,
    updatedAtMs = sheet.updatedAtMs,
)

fun stagedToCourseProgress(
    courseId: String,
    structured: StagedStructuredContent,
): CourseProgress? {
    val progress = structured.courseProgress.firstOrNull { it.courseId == courseId }
    val lessonRows = structured.lessonProgress.filter { it.courseId == courseId }
    val stats = structured.questionStats.filter {
        it.ownerKind == StructuredOwnerKind.COURSE && it.ownerId == courseId
    }
    val results = structured.assessmentResults.filter { it.courseId == courseId }
    val srs = structured.checkpointSrs.filter { it.courseId == courseId }
    if (progress == null && lessonRows.isEmpty() && stats.isEmpty() &&
        results.isEmpty() && srs.isEmpty()
    ) {
        return null
    }
    val lessons = LinkedHashMap<LessonId, LessonProgress>()
    for (row in lessonRows) {
        lessons[LessonId(row.lessonId)] = LessonProgress(
            status = ReadingStatus.fromWireName(row.status)
                ?: ReadingStatus.NOT_STARTED,
            openedAtMs = row.openedAtMs,
            completedAtMs = row.completedAtMs,
            readFraction = row.readFraction,
            srs = srs.filter { it.lessonId == row.lessonId }.associate { card ->
                QuestionId(card.questionId) to SrsCard(
                    ease = card.ease,
                    intervalDays = card.intervalDays,
                    dueMs = card.dueAtMs,
                    reps = card.reps,
                    lapses = card.lapses,
                    lastReviewedMs = card.lastReviewedAtMs,
                    streak = card.streak,
                )
            },
            notes = row.notes,
            bookmarks = row.bookmarks,
        )
    }
    for (card in srs) {
        val lessonId = LessonId(card.lessonId)
        if (lessonId !in lessons) {
            lessons[lessonId] = LessonProgress(
                srs = srs.filter { it.lessonId == card.lessonId }
                    .associate {
                        QuestionId(it.questionId) to SrsCard(
                            ease = it.ease,
                            intervalDays = it.intervalDays,
                            dueMs = it.dueAtMs,
                            reps = it.reps,
                            lapses = it.lapses,
                            lastReviewedMs = it.lastReviewedAtMs,
                            streak = it.streak,
                        )
                    },
            )
        }
    }
    return CourseProgress(
        courseId = CourseId(courseId),
        startedAtMs = progress?.startedAtMs ?: 0L,
        lastStudiedAtMs = progress?.lastStudiedAtMs,
        lessons = lessons,
        questionStats = stats.associate {
            QuestionId(it.questionId) to QuestionStat(
                attempts = it.attempts,
                correct = it.correct,
                lastAnsweredAtMs = it.lastAnsweredAtMs,
            )
        },
        assessments = results.groupBy { AssessmentId(it.assessmentId) }
            .mapValues { (_, rows) ->
                rows.sortedBy { it.sortIndex }.map { row ->
                    AssessmentResult(
                        id = row.resultId,
                        assessmentId = AssessmentId(row.assessmentId),
                        createdAtMs = row.createdAtMs,
                        score = row.score,
                        total = row.total,
                        percentage = row.percentage,
                        passed = row.passed,
                        durationMs = row.durationMs,
                    )
                }
            },
    )
}

fun stagedToModuleProgress(
    moduleId: String,
    structured: StagedStructuredContent,
): ModuleProgress? {
    val progress = structured.moduleProgress.firstOrNull { it.moduleId == moduleId }
    val stats = structured.questionStats.filter {
        it.ownerKind == StructuredOwnerKind.MODULE && it.ownerId == moduleId
    }
    val srsRows = structured.checkpointSrs.filter {
        it.courseId == MODULE_CHECKPOINT_SRS_PREFIX + moduleId
    }
    if (progress == null && stats.isEmpty() && srsRows.isEmpty()) return null
    return ModuleProgress(
        moduleId = ModuleId(moduleId),
        status = progress?.status?.let { ReadingStatus.fromWireName(it) }
            ?: ReadingStatus.NOT_STARTED,
        openedAtMs = progress?.openedAtMs ?: 0L,
        completedAtMs = progress?.completedAtMs,
        readFraction = progress?.readFraction,
        questionStats = stats.associate {
            QuestionId(it.questionId) to QuestionStat(
                attempts = it.attempts,
                correct = it.correct,
                lastAnsweredAtMs = it.lastAnsweredAtMs,
            )
        },
        srs = srsRows.associate { card ->
            QuestionId(card.questionId) to SrsCard(
                ease = card.ease,
                intervalDays = card.intervalDays,
                dueMs = card.dueAtMs,
                reps = card.reps,
                lapses = card.lapses,
                lastReviewedMs = card.lastReviewedAtMs,
                streak = card.streak,
            )
        },
        notes = progress?.notes,
        bookmarks = progress?.bookmarks ?: emptyList(),
    )
}

/**
 * Model progress -> staged rows for persistence, preserving unknown
 * payload fields from [existing] rows (reader writes must not strip
 * future web fields).
 */
fun courseProgressToStaged(
    progress: CourseProgress,
    existing: StagedStructuredContent,
): StagedStructuredContent {
    val courseId = progress.courseId.value
    val existingCourse = existing.courseProgress
        .firstOrNull { it.courseId == courseId }
    val lessonRows = progress.lessons.map { (lessonId, lesson) ->
        val prior = existing.lessonProgress.firstOrNull {
            it.courseId == courseId && it.lessonId == lessonId.value
        }
        StagedLessonProgress(
            courseId = courseId,
            lessonId = lessonId.value,
            status = lesson.status.wireName,
            openedAtMs = lesson.openedAtMs,
            completedAtMs = lesson.completedAtMs,
            readFraction = lesson.readFraction,
            notes = lesson.notes,
            bookmarks = lesson.bookmarks,
            payloadJson = prior?.payloadJson,
        )
    }
    val srsRows = progress.lessons.flatMap { (lessonId, lesson) ->
        lesson.srs.map { (questionId, card) ->
            val prior = existing.checkpointSrs.firstOrNull {
                it.courseId == courseId &&
                    it.lessonId == lessonId.value &&
                    it.questionId == questionId.value
            }
            StagedCheckpointSrs(
                courseId = courseId,
                lessonId = lessonId.value,
                questionId = questionId.value,
                ease = card.ease,
                intervalDays = card.intervalDays,
                dueAtMs = card.dueMs,
                reps = card.reps,
                lapses = card.lapses,
                lastReviewedAtMs = card.lastReviewedMs,
                streak = card.streak,
                payloadJson = prior?.payloadJson,
            )
        }
    }
    val statRows = progress.questionStats.map { (questionId, stat) ->
        val prior = existing.questionStats.firstOrNull {
            it.ownerKind == StructuredOwnerKind.COURSE &&
                it.ownerId == courseId &&
                it.questionId == questionId.value
        }
        StagedQuestionStat(
            ownerKind = StructuredOwnerKind.COURSE,
            ownerId = courseId,
            questionId = questionId.value,
            attempts = stat.attempts,
            correct = stat.correct,
            lastAnsweredAtMs = stat.lastAnsweredAtMs,
            payloadJson = prior?.payloadJson,
        )
    }
    val resultRows = progress.assessments.flatMap { (assessmentId, results) ->
        results.mapIndexed { index, result ->
            val prior = existing.assessmentResults.firstOrNull {
                it.courseId == courseId && it.resultId == result.id
            }
            StagedAssessmentResult(
                courseId = courseId,
                assessmentId = assessmentId.value,
                resultId = result.id,
                createdAtMs = result.createdAtMs,
                score = result.score,
                total = result.total,
                percentage = result.percentage,
                passed = result.passed,
                durationMs = result.durationMs,
                sortIndex = index,
                payloadJson = prior?.payloadJson,
            )
        }
    }
    return StagedStructuredContent(
        courseProgress = listOf(
            StagedCourseProgress(
                courseId = courseId,
                startedAtMs = progress.startedAtMs,
                lastStudiedAtMs = progress.lastStudiedAtMs,
                payloadJson = existingCourse?.payloadJson,
            ),
        ),
        lessonProgress = lessonRows,
        questionStats = statRows,
        assessmentResults = resultRows,
        checkpointSrs = srsRows,
    )
}

fun moduleProgressToStaged(
    progress: ModuleProgress,
    existing: StagedStructuredContent,
): StagedStructuredContent {
    val moduleId = progress.moduleId.value
    val prior = existing.moduleProgress.firstOrNull { it.moduleId == moduleId }
    val statRows = progress.questionStats.map { (questionId, stat) ->
        val priorStat = existing.questionStats.firstOrNull {
            it.ownerKind == StructuredOwnerKind.MODULE &&
                it.ownerId == moduleId &&
                it.questionId == questionId.value
        }
        StagedQuestionStat(
            ownerKind = StructuredOwnerKind.MODULE,
            ownerId = moduleId,
            questionId = questionId.value,
            attempts = stat.attempts,
            correct = stat.correct,
            lastAnsweredAtMs = stat.lastAnsweredAtMs,
            payloadJson = priorStat?.payloadJson,
        )
    }
    val srsRows = progress.srs.map { (questionId, card) ->
        val priorCard = existing.checkpointSrs.firstOrNull {
            it.courseId == MODULE_CHECKPOINT_SRS_PREFIX + moduleId &&
                it.questionId == questionId.value
        }
        StagedCheckpointSrs(
            courseId = MODULE_CHECKPOINT_SRS_PREFIX + moduleId,
            lessonId = "",
            questionId = questionId.value,
            ease = card.ease,
            intervalDays = card.intervalDays,
            dueAtMs = card.dueMs,
            reps = card.reps,
            lapses = card.lapses,
            lastReviewedAtMs = card.lastReviewedMs,
            streak = card.streak,
            payloadJson = priorCard?.payloadJson,
        )
    }
    return StagedStructuredContent(
        moduleProgress = listOf(
            StagedModuleProgress(
                moduleId = moduleId,
                status = progress.status.wireName,
                openedAtMs = progress.openedAtMs,
                completedAtMs = progress.completedAtMs,
                readFraction = progress.readFraction,
                notes = progress.notes,
                bookmarks = progress.bookmarks,
                payloadJson = prior?.payloadJson,
            ),
        ),
        questionStats = statRows,
        checkpointSrs = srsRows,
    )
}
