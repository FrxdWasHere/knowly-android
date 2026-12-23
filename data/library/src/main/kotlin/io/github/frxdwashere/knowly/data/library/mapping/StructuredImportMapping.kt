package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.BlockDto
import io.github.frxdwashere.knowly.core.contracts.CheatSheetDto
import io.github.frxdwashere.knowly.core.contracts.CourseDto
import io.github.frxdwashere.knowly.core.contracts.ModuleDto
import io.github.frxdwashere.knowly.core.contracts.QuestionDto
import io.github.frxdwashere.knowly.core.model.DeckWireRoute
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.data.library.backup.PRESERVED_POSITION_KEY
import io.github.frxdwashere.knowly.data.library.backup.normalizePreservedEntries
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
import io.github.frxdwashere.knowly.data.library.importing.StructuredOwnerKind
import io.github.frxdwashere.knowly.data.library.importing.dedupeIds
import io.github.frxdwashere.knowly.data.library.importing.resolveChildIds
import io.github.frxdwashere.knowly.data.library.importing.structuredQuestionScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Structured-content import mapping: authored DTOs (strict/lenient
 * regime, already validated) and tolerant backup AppState JSON both land
 * in the same staged rows. Identity policy matches decks: an authored/
 * stored id is preserved verbatim; a missing top-level id gets
 * `<kind>-<slug>-<content-hash>` so re-importing identical content
 * replaces itself and edited content is kept alongside. Child ids
 * (blocks, lessons, points, questions) are authored-or-generated and
 * duplicate-suffixed deterministically; checkpoint block references are
 * remapped through the same resolver so they never dangle.
 */
data class StructuredStagedImport(
    val structured: StagedStructuredContent = StagedStructuredContent(),
    val questions: List<StagedQuestion> = emptyList(),
    /** Tolerant-regime entries dropped/repaired beyond backup-parser counts. */
    val droppedEntries: Int = 0,
    /**
     * Exam-grade checkpoint/assessment questions preserved verbatim
     * (web `__knowlyPreservedExamQuestions` entries) instead of
     * dropped: the nine-type question model cannot sit them yet,
     * but a backup round-trip must not lose them.
     */
    val preservedExamQuestions: List<JsonObject> = emptyList(),
)

fun structuredContentId(kind: String, title: String, fingerprint: String): String =
    "$kind-" + deckSlug(title) + "-" + strongContentHash(fingerprint)

/**
 * One preserved side-channel entry for [raw] exam-grade question.
 * [position] is the authored index in the full (native +
 * exam-grade) pool when the import path saw the interleaving;
 * null when the pool arrived already split by regime.
 */
internal fun preservedEntry(
    container: String,
    containerId: String,
    raw: JsonObject,
    position: Int? = null,
): JsonObject {
    val fields = LinkedHashMap<String, JsonElement>()
    fields["container"] = JsonPrimitive(container)
    fields["containerId"] = JsonPrimitive(containerId)
    if (position != null) {
        fields[PRESERVED_POSITION_KEY] = JsonPrimitive(position)
    }
    fields["question"] = stripPotatoModeFromObject(raw)
    return JsonObject(fields)
}

/**
 * Preserved entries for one container's exam-grade pool,
 * normalized so blank/duplicate ids cannot collapse distinct
 * questions (see normalizePreservedEntries).
 */
internal fun preservedEntriesFor(
    container: String,
    containerId: String,
    raws: List<JsonObject>,
): List<JsonObject> = normalizePreservedEntries(
    raws.map { raw -> preservedEntry(container, containerId, raw) },
)

// ------------------------------------------------------------ helpers

/** Unknown fields of a stored object, for payload preservation. */
internal fun unknownPayloadJson(obj: JsonObject, knownKeys: Set<String>): String? =
    stripPotatoModeFromObject(obj.withoutKeys(knownKeys))
        .takeIf { it.isNotEmpty() }
        ?.toJsonText()

/** All string values in a JSON tree, for search body text. */
internal fun jsonSearchText(element: JsonElement?): String {
    if (element == null) return ""
    val out = mutableListOf<String>()
    val stack = ArrayDeque<JsonElement>()
    stack.addLast(element)
    var budget = 10_000
    while (stack.isNotEmpty() && budget-- > 0) {
        when (val node = stack.removeLast()) {
            is JsonObject -> node.values.forEach { stack.addLast(it) }
            is JsonArray -> node.forEach { stack.addLast(it) }
            is JsonPrimitive -> if (node.isString) out += node.content
            else -> Unit
        }
    }
    return out.joinToString(" ")
}

internal fun blockSearchText(
    title: String?,
    markdown: String?,
    caption: String?,
    alt: String?,
    contentJson: String?,
): String = listOfNotNull(
    title, markdown, caption, alt,
    contentJson?.let { jsonSearchText(parseJsonOrNull(it)) },
).filter { it.isNotBlank() }.joinToString(" ")

/**
 * Stage one question pool under a structured owner. Returns the staged
 * questions plus the authored-id -> resolved-id remap for checkpoint
 * blocks (first occurrence wins, matching resolveChildIds).
 */
internal fun stageQuestionPool(
    ownerKind: String,
    courseId: String?,
    ownerId: String,
    dtos: List<QuestionDto>,
    rawPayloads: List<JsonObject?> = List(dtos.size) { null },
    // Authored index of each DTO in the full pool when exam-grade
    // questions were interleaved with it; null = native-only index.
    sortIndices: List<Int>? = null,
): Pair<List<StagedQuestion>, Map<String, String>> {
    val scope = structuredQuestionScope(ownerKind, courseId, ownerId)
    val resolvedIds = resolveChildIds(scope, dtos.map { it.id })
    val remap = LinkedHashMap<String, String>()
    dtos.forEachIndexed { index, dto ->
        val authored = dto.id?.takeIf { it.isNotBlank() }
        if (authored != null && authored !in remap) {
            remap[authored] = resolvedIds[index]
        }
    }
    val questions = dtos.mapIndexed { index, dto ->
        questionDtoToStaged(
            deckId = scope,
            dto = dto,
            index = sortIndices?.getOrNull(index) ?: index,
            rawPayload = rawPayloads.getOrNull(index),
            resolvedQuestionId = resolvedIds[index],
        ).copy(
            ownerKind = ownerKind,
            ownerId = ownerId,
            courseId = courseId,
        )
    }
    return questions to remap
}

internal fun stageBlocksDto(
    ownerKind: String,
    courseId: String,
    ownerId: String,
    blocks: List<BlockDto>,
    questionRemap: Map<String, String>,
): List<StagedBlock> {
    val blockIds = dedupeIds(blocks.map { it.id }, fallbackPrefix = "$ownerId-b")
    return blocks.mapIndexed { index, block ->
        val contentJson = block.content?.toJsonText()
        StagedBlock(
            ownerKind = ownerKind,
            courseId = courseId,
            ownerId = ownerId,
            blockId = blockIds[index],
            type = block.type,
            markdown = block.markdown,
            highlightedText = block.highlightedText,
            tone = block.tone,
            title = block.title,
            url = block.url,
            alt = block.alt,
            caption = block.caption,
            questionId = block.questionId?.let { questionRemap[it] ?: it },
            deckId = block.deckId,
            contentJson = contentJson,
            sortIndex = index,
            searchBodyText = blockSearchText(
                block.title, block.markdown, block.caption, block.alt, contentJson,
            ),
        )
    }
}

// ------------------------------------------------------------ DTO import

fun moduleDtoToStructuredImport(
    dto: ModuleDto,
    nowMs: Long,
    sortIndex: Int = 0,
): StructuredStagedImport {
    val moduleId = dto.id?.takeIf { it.isNotBlank() }
        ?: structuredContentId("module", dto.title, dto.toString())
    val (questions, remap) = stageQuestionPool(
        StructuredOwnerKind.MODULE, null, moduleId, dto.questions,
    )
    val created = dto.createdAt ?: nowMs
    return StructuredStagedImport(
        structured = StagedStructuredContent(
            modules = listOf(
                StagedModule(
                    moduleId = moduleId,
                    title = dto.title,
                    subject = dto.subject,
                    description = dto.description,
                    colorToken = dto.color,
                    emoji = dto.emoji,
                    tags = dto.tags,
                    isStem = dto.isSTEM,
                    needsEquations = dto.needsEquations,
                    needsGraphs = dto.needsGraphs,
                    objectives = dto.objectives,
                    linkedDeckIds = dto.linkedDeckIds,
                    estimatedMinutes = dto.estimatedMinutes ?: 15.0,
                    difficulty = dto.difficulty,
                    notes = dto.notes,
                    notebookId = dto.notebookId,
                    labelIds = dto.labelIds,
                    favorite = dto.favorite,
                    createdAtMs = created,
                    updatedAtMs = dto.updatedAt ?: created,
                    archived = dto.archived,
                    sortIndex = sortIndex,
                ),
            ),
            blocks = stageBlocksDto(
                StructuredOwnerKind.MODULE, "", moduleId, dto.blocks, remap,
            ),
        ),
        questions = questions,
        preservedExamQuestions = preservedEntriesFor(
            StructuredOwnerKind.MODULE, moduleId,
            dto.preservedExamQuestions,
        ),
    )
}

fun courseDtoToStructuredImport(
    dto: CourseDto,
    nowMs: Long,
    sortIndex: Int = 0,
): StructuredStagedImport {
    val courseId = dto.id?.takeIf { it.isNotBlank() }
        ?: structuredContentId("course", dto.title, dto.toString())
    val created = dto.createdAt ?: nowMs

    val sources = mutableListOf<StagedCourseSource>()
    val sourceIds = dedupeIds(dto.sources.map { it.id }, fallbackPrefix = "$courseId-src")
    dto.sources.forEachIndexed { index, source ->
        sources += StagedCourseSource(
            courseId = courseId,
            sourceId = sourceIds[index],
            title = source.title,
            content = source.content,
            sortIndex = index,
        )
    }

    val courseModules = mutableListOf<StagedCourseModule>()
    val lessons = mutableListOf<StagedLesson>()
    val assessments = mutableListOf<StagedAssessment>()
    val blocks = mutableListOf<StagedBlock>()
    val questions = mutableListOf<StagedQuestion>()
    val preserved = mutableListOf<JsonObject>()

    val moduleIds = dedupeIds(dto.modules.map { it.id }, fallbackPrefix = "$courseId-m")
    // Lesson/assessment ids are unique within the course (progress keys).
    val allLessonIds = dedupeIds(
        dto.modules.flatMap { module -> module.lessons.map { it.id } },
        fallbackPrefix = "$courseId-l",
    ).iterator()
    val assessmentIds = dedupeIds(
        dto.modules.mapNotNull { it.quiz }.map { it.id } +
            listOfNotNull(dto.finalExam).map { it.id },
        fallbackPrefix = "$courseId-a",
    ).iterator()
    fun nextAssessmentId(): String = assessmentIds.next()

    dto.modules.forEachIndexed { moduleIndex, module ->
        val courseModuleId = moduleIds[moduleIndex]
        courseModules += StagedCourseModule(
            courseId = courseId,
            courseModuleId = courseModuleId,
            title = module.title,
            summary = module.summary,
            objectives = module.objectives,
            linkedDeckIds = module.linkedDeckIds,
            sortIndex = moduleIndex,
        )
        module.lessons.forEachIndexed { lessonIndex, lesson ->
            val lessonId = allLessonIds.next()
            lessons += StagedLesson(
                courseId = courseId,
                courseModuleId = courseModuleId,
                lessonId = lessonId,
                title = lesson.title,
                summary = lesson.summary,
                objectives = lesson.objectives,
                estimatedMinutes = lesson.estimatedMinutes,
                linkedDeckIds = lesson.linkedDeckIds,
                sortIndex = lessonIndex,
            )
            val (pool, remap) = stageQuestionPool(
                StructuredOwnerKind.LESSON, courseId, lessonId, lesson.questions,
            )
            questions += pool
            preserved += preservedEntriesFor(
                StructuredOwnerKind.LESSON, lessonId,
                lesson.preservedExamQuestions,
            )
            blocks += stageBlocksDto(
                StructuredOwnerKind.LESSON, courseId, lessonId, lesson.blocks, remap,
            )
        }
        module.quiz?.let { quiz ->
            val assessmentId = nextAssessmentId()
            assessments += StagedAssessment(
                courseId = courseId,
                assessmentId = assessmentId,
                ownerKind = StructuredOwnerKind.COURSE_MODULE,
                courseModuleId = courseModuleId,
                title = quiz.title,
                passingScore = quiz.passingScore,
                timeLimitMinutes = quiz.timeLimitMinutes,
                sortIndex = moduleIndex,
            )
            questions += stageQuestionPool(
                StructuredOwnerKind.ASSESSMENT, courseId, assessmentId, quiz.questions,
            ).first
            preserved += preservedEntriesFor(
                StructuredOwnerKind.ASSESSMENT, assessmentId,
                quiz.preservedExamQuestions,
            )
        }
    }
    dto.finalExam?.let { exam ->
        val assessmentId = nextAssessmentId()
        assessments += StagedAssessment(
            courseId = courseId,
            assessmentId = assessmentId,
            ownerKind = StructuredOwnerKind.COURSE,
            courseModuleId = "",
            title = exam.title,
            passingScore = exam.passingScore,
            timeLimitMinutes = exam.timeLimitMinutes,
            sortIndex = dto.modules.size,
        )
        questions += stageQuestionPool(
            StructuredOwnerKind.ASSESSMENT, courseId, assessmentId, exam.questions,
        ).first
        preserved += preservedEntriesFor(
            StructuredOwnerKind.ASSESSMENT, assessmentId,
            exam.preservedExamQuestions,
        )
    }

    return StructuredStagedImport(
        structured = StagedStructuredContent(
            courses = listOf(
                StagedCourse(
                    courseId = courseId,
                    title = dto.title,
                    subject = dto.subject,
                    description = dto.description,
                    level = dto.level,
                    colorToken = dto.color,
                    emoji = dto.emoji,
                    tags = dto.tags,
                    isStem = dto.isSTEM,
                    needsEquations = dto.needsEquations,
                    needsGraphs = dto.needsGraphs,
                    labelIds = dto.labelIds,
                    favorite = dto.favorite,
                    objectives = dto.objectives,
                    estimatedMinutes = dto.estimatedMinutes,
                    linkedDeckIds = dto.linkedDeckIds,
                    createdAtMs = created,
                    updatedAtMs = dto.updatedAt ?: created,
                    archived = dto.archived,
                    sortIndex = sortIndex,
                ),
            ),
            courseSources = sources,
            courseModules = courseModules,
            lessons = lessons,
            assessments = assessments,
            blocks = blocks,
        ),
        questions = questions,
        preservedExamQuestions = preserved,
    )
}

fun cheatSheetDtoToStructuredImport(
    dto: CheatSheetDto,
    nowMs: Long,
    sortIndex: Int = 0,
): StructuredStagedImport {
    val sheetId = dto.id?.takeIf { it.isNotBlank() }
        ?: structuredContentId("cheat", dto.title, dto.toString())
    val created = dto.createdAt ?: nowMs
    val sectionIds = dedupeIds(dto.sections.map { it.id }, fallbackPrefix = "$sheetId-s")
    val sections = mutableListOf<StagedCheatSection>()
    val points = mutableListOf<StagedCheatPoint>()
    // Point ids are unique across the sheet; mint deterministic ids for
    // authored string points so re-importing the same file is stable.
    val pointIds = dedupeIds(
        dto.sections.flatMap { section -> section.points.map { it.id } },
        fallbackPrefix = "$sheetId-p",
    ).iterator()
    dto.sections.forEachIndexed { sectionIndex, section ->
        val sectionId = sectionIds[sectionIndex]
        sections += StagedCheatSection(
            sheetId = sheetId,
            sectionId = sectionId,
            title = section.title,
            sortIndex = sectionIndex,
        )
        section.points.forEachIndexed { pointIndex, point ->
            points += StagedCheatPoint(
                sheetId = sheetId,
                sectionId = sectionId,
                pointId = pointIds.next(),
                text = point.text,
                sortIndex = pointIndex,
            )
        }
    }
    return StructuredStagedImport(
        structured = StagedStructuredContent(
            cheatSheets = listOf(
                StagedCheatSheet(
                    sheetId = sheetId,
                    title = dto.title,
                    subject = dto.subject,
                    colorToken = dto.color,
                    createdAtMs = created,
                    updatedAtMs = dto.updatedAt ?: created,
                    sortIndex = sortIndex,
                ),
            ),
            cheatSections = sections,
            cheatPoints = points,
        ),
    )
}

// ------------------------------------------------------------ backup state

private val courseKnownKeys = setOf(
    "id", "title", "subject", "description", "level", "color", "emoji",
    "tags", "isSTEM", "needsEquations", "needsGraphs", "labelIds",
    "favorite", "objectives", "estimatedMinutes", "sources", "modules",
    "finalExam", "linkedDeckIds", "createdAt", "updatedAt", "archived",
    "lessons",
)
private val courseModuleKnownKeys = setOf(
    "id", "title", "summary", "objectives", "lessons", "quiz", "linkedDeckIds",
)
private val lessonKnownKeys = setOf(
    "id", "title", "summary", "objectives", "estimatedMinutes", "blocks",
    "questions", "linkedDeckIds",
)
private val assessmentKnownKeys = setOf(
    "id", "title", "questions", "passingScore", "timeLimitMinutes",
)
private val moduleKnownKeys = setOf(
    "id", "title", "subject", "description", "color", "emoji", "tags",
    "isSTEM", "needsEquations", "needsGraphs", "objectives", "blocks",
    "questions", "linkedDeckIds", "estimatedMinutes", "difficulty",
    "notes", "notebookId", "labelIds", "favorite", "createdAt",
    "updatedAt", "archived",
)
private val blockKnownKeys = setOf(
    "id", "type", "markdown", "highlightedText", "tone", "title", "url",
    "alt", "caption", "questionId", "deckId", "content",
)
private val cheatSheetKnownKeys = setOf(
    "id", "title", "subject", "color", "sections", "createdAt", "updatedAt",
)

private fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()

private fun JsonObject.longMs(key: String): Long =
    (longOrNull(key) ?: 0L).coerceAtLeast(0L)

private class StructuredBackupBuilder {
    val courses = mutableListOf<StagedCourse>()
    val courseSources = mutableListOf<StagedCourseSource>()
    val courseModules = mutableListOf<StagedCourseModule>()
    val lessons = mutableListOf<StagedLesson>()
    val assessments = mutableListOf<StagedAssessment>()
    val modules = mutableListOf<StagedModule>()
    val blocks = mutableListOf<StagedBlock>()
    val cheatSheets = mutableListOf<StagedCheatSheet>()
    val cheatSections = mutableListOf<StagedCheatSection>()
    val cheatPoints = mutableListOf<StagedCheatPoint>()
    val courseProgress = mutableListOf<StagedCourseProgress>()
    val lessonProgress = mutableListOf<StagedLessonProgress>()
    val moduleProgress = mutableListOf<StagedModuleProgress>()
    val questionStats = mutableListOf<StagedQuestionStat>()
    val assessmentResults = mutableListOf<StagedAssessmentResult>()
    val checkpointSrs = mutableListOf<StagedCheckpointSrs>()
    val questions = mutableListOf<StagedQuestion>()
    val preservedExamQuestions = mutableListOf<JsonObject>()
    var dropped = 0

    fun build(): StructuredStagedImport = StructuredStagedImport(
        structured = StagedStructuredContent(
            courses = courses,
            courseSources = courseSources,
            courseModules = courseModules,
            lessons = lessons,
            assessments = assessments,
            modules = modules,
            blocks = blocks,
            cheatSheets = cheatSheets,
            cheatSections = cheatSections,
            cheatPoints = cheatPoints,
            courseProgress = courseProgress,
            lessonProgress = lessonProgress,
            moduleProgress = moduleProgress,
            questionStats = questionStats,
            assessmentResults = assessmentResults,
            checkpointSrs = checkpointSrs,
        ),
        questions = questions,
        droppedEntries = dropped,
        preservedExamQuestions = normalizePreservedEntries(
            preservedExamQuestions,
        ),
    )

    /**
     * Tolerant question pool from raw JSON; unusable questions
     * dropped. Exam-grade questions are preserved with their
     * authored index in the full pool (native sort indices share
     * that axis), so export can reproduce the interleaving.
     * Blank-id exam-grade questions are minted a deterministic
     * id instead of dropped; an exam-grade id colliding with a
     * native or earlier exam-grade id is suffixed, first copy
     * keeping the authored id checkpoint blocks reference.
     */
    fun questionPool(
        ownerKind: String,
        courseId: String?,
        ownerId: String,
        raw: JsonElement?,
    ): Map<String, String> {
        val entries = (raw as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?: return emptyMap()
        // Reserve every authored id up front so minted/suffixed
        // exam-grade ids never steal a native question's id.
        val classified = entries.map { it to questionJsonToDto(it) }
        val reserved = entries.mapNotNull {
            it.stringOrNull("id")?.takeIf { id -> id.isNotBlank() }
        }.toMutableSet()
        val nativeIds = classified.mapNotNull { (entry, dto) ->
            if (dto == null) {
                null
            } else {
                entry.stringOrNull("id")?.takeIf { it.isNotBlank() }
            }
        }.toSet()
        val usedExamIds = mutableSetOf<String>()
        val dtos = mutableListOf<QuestionDto>()
        val raws = mutableListOf<JsonObject?>()
        val sortIndices = mutableListOf<Int>()
        val examRemap = LinkedHashMap<String, String>()
        classified.forEachIndexed { index, (entry, dto) ->
            if (dto == null) {
                val examType = entry.stringOrNull("type")
                    ?.let { QuestionTypeRegistry.fromWireName(it) }
                if (examType != null &&
                    examType.deckWireRoute ==
                    DeckWireRoute.PRESERVED_EXAM_GRADE &&
                    ownerId.isNotBlank()
                ) {
                    val authoredId = entry.stringOrNull("id")
                        ?.takeIf { it.isNotBlank() }
                    val resolvedId = when {
                        // First exam-grade use keeps the authored
                        // id, unless a native question authored it
                        // too — then the exam-grade copy suffixes.
                        authoredId != null &&
                            authoredId !in nativeIds &&
                            usedExamIds.add(authoredId) -> authoredId
                        else -> {
                            val base = authoredId
                                ?: "$ownerId-exam-${index + 1}"
                            var candidate = base
                            var suffix = 2
                            while (candidate in usedExamIds ||
                                candidate in reserved
                            ) {
                                candidate = "$base-$suffix"
                                suffix++
                            }
                            usedExamIds += candidate
                            candidate
                        }
                    }
                    if (authoredId != null && authoredId !in examRemap) {
                        examRemap[authoredId] = resolvedId
                    }
                    preservedExamQuestions += preservedEntry(
                        ownerKind,
                        ownerId,
                        entry.overlay(
                            mapOf("id" to JsonPrimitive(resolvedId)),
                        ),
                        position = index,
                    )
                } else {
                    dropped++
                }
            } else {
                dtos += dto
                raws += entry
                sortIndices += index
            }
        }
        val (pool, remap) = stageQuestionPool(
            ownerKind, courseId, ownerId, dtos, raws, sortIndices,
        )
        questions += pool
        return remap + examRemap
    }

    fun blocks(
        ownerKind: String,
        courseId: String,
        ownerId: String,
        raw: JsonElement?,
        questionRemap: Map<String, String>,
    ) {
        val entries = (raw as? JsonArray) ?: return
        val objects = entries.mapNotNull { it as? JsonObject }
        dropped += entries.size - objects.size
        val blockIds = dedupeIds(
            objects.map { it.stringOrNull("id") },
            fallbackPrefix = "$ownerId-b",
        )
        objects.forEachIndexed { index, block ->
            val type = block.stringOrNull("type")?.takeIf { it.isNotBlank() }
            if (type == null) {
                dropped++
                return@forEachIndexed
            }
            val markdown = block.stringOrNull("markdown")
            // highlightedText: assert list first, keep verbatim substrings.
            val rawHighlights = block["highlightedText"]
            val highlights = if (rawHighlights is JsonArray) {
                rawHighlights.mapNotNull { it.asStringOrNull() }
                    .filter { it.isNotEmpty() && markdown != null && it in markdown }
                    .distinct()
            } else {
                if (rawHighlights != null) dropped++
                emptyList()
            }
            val authoredQuestionId = block.stringOrNull("questionId")
            val questionId = authoredQuestionId?.let { questionRemap[it] }
            if (type == "checkpoint" && questionId == null) {
                // Dangling checkpoint (question dropped/missing): drop
                // the block rather than store a broken reference.
                dropped++
                return@forEachIndexed
            }
            val content = block["content"] as? JsonObject
            val contentJson = content?.let { stripPotatoMode(it).toJsonText() }
            val knownType = type in knownBlockTypes
            blocks += StagedBlock(
                ownerKind = ownerKind,
                courseId = courseId,
                ownerId = ownerId,
                blockId = blockIds[index],
                type = type,
                markdown = markdown,
                highlightedText = highlights,
                tone = block.stringOrNull("tone"),
                title = block.stringOrNull("title"),
                url = block.stringOrNull("url"),
                alt = block.stringOrNull("alt"),
                caption = block.stringOrNull("caption"),
                questionId = questionId ?: authoredQuestionId
                    ?.takeIf { type != "checkpoint" },
                deckId = block.stringOrNull("deckId"),
                contentJson = contentJson,
                sortIndex = index,
                // Unknown types keep their whole object; known types
                // keep only unknown fields.
                payloadJson = if (knownType) {
                    unknownPayloadJson(block, blockKnownKeys)
                } else {
                    stripPotatoModeFromObject(block).toJsonText()
                },
                searchBodyText = blockSearchText(
                    block.stringOrNull("title"), markdown,
                    block.stringOrNull("caption"), block.stringOrNull("alt"),
                    contentJson,
                ),
            )
        }
    }

    fun assessment(
        courseId: String,
        ownerKind: String,
        courseModuleId: String,
        raw: JsonObject,
        sortIndex: Int,
        assessmentId: String,
    ) {
        assessments += StagedAssessment(
            courseId = courseId,
            assessmentId = assessmentId,
            ownerKind = ownerKind,
            courseModuleId = courseModuleId,
            title = raw.stringOrNull("title") ?: "Assessment",
            passingScore = (raw.doubleOrNull("passingScore") ?: 80.0)
                .takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 80.0,
            timeLimitMinutes = raw.doubleOrNull("timeLimitMinutes")
                ?.takeIf { it.isFinite() && it > 0.0 },
            sortIndex = sortIndex,
            payloadJson = unknownPayloadJson(raw, assessmentKnownKeys),
        )
        questionPool(
            StructuredOwnerKind.ASSESSMENT, courseId, assessmentId, raw["questions"],
        )
    }
}

private val knownBlockTypes = setOf(
    "markdown", "callout", "example", "image", "checkpoint", "divider",
    "activity", "timeline", "worked-problem", "comparison-table",
    "flowchart", "chart", "reading-passage", "vocabulary", "formula",
    "mind-map", "scenario",
)

/**
 * Promote the structured AppState fields of a parsed backup (or of
 * legacy opaque blobs) to staged rows. Tolerant: damaged sub-entries
 * are dropped/repaired and counted in
 * [StructuredStagedImport.droppedEntries]; ids, favorite, labelIds,
 * timestamps and cheat point ids are preserved verbatim.
 */
fun structuredFromBackupState(state: JsonObject): StructuredStagedImport {
    val builder = StructuredBackupBuilder()

    // ---- courses
    val rawCourses = state.objects("courses")
    val courseIds = dedupeIds(
        rawCourses.map { it.stringOrNull("id") },
        fallbackPrefix = "course-restored",
    )
    rawCourses.forEachIndexed { courseIndex, raw ->
        val courseId = courseIds[courseIndex]
        builder.courses += StagedCourse(
            courseId = courseId,
            title = raw.stringOrNull("title") ?: "Untitled course",
            subject = raw.stringOrNull("subject") ?: "General",
            description = raw.stringOrNull("description"),
            level = raw.stringOrNull("level"),
            colorToken = raw.stringOrNull("color"),
            emoji = raw.stringOrNull("emoji"),
            tags = raw.stringList("tags"),
            isStem = raw.boolOrNull("isSTEM"),
            needsEquations = raw.boolOrNull("needsEquations"),
            needsGraphs = raw.boolOrNull("needsGraphs"),
            labelIds = raw.stringList("labelIds"),
            favorite = raw.boolOrNull("favorite") ?: false,
            objectives = raw.stringList("objectives"),
            estimatedMinutes = raw.doubleOrNull("estimatedMinutes")
                ?.takeIf { it.isFinite() && it >= 0.0 },
            linkedDeckIds = raw.stringList("linkedDeckIds"),
            createdAtMs = raw.longMs("createdAt"),
            updatedAtMs = raw.longMs("updatedAt"),
            archived = raw.boolOrNull("archived") ?: false,
            sortIndex = courseIndex,
            payloadJson = unknownPayloadJson(raw, courseKnownKeys),
        )
        val rawSources = raw.objects("sources")
        val sourceIds = dedupeIds(
            rawSources.map { it.stringOrNull("id") },
            fallbackPrefix = "$courseId-src",
        )
        rawSources.forEachIndexed { index, source ->
            builder.courseSources += StagedCourseSource(
                courseId = courseId,
                sourceId = sourceIds[index],
                title = source.stringOrNull("title") ?: "Reference",
                content = source.stringOrNull("content") ?: "",
                sortIndex = index,
                payloadJson = unknownPayloadJson(
                    source, setOf("id", "title", "content"),
                ),
            )
        }

        var rawModules = raw.objects("modules")
        if (rawModules.isEmpty()) {
            // Legacy/synthetic shape: lessons directly on the course.
            val rawLessons = raw.objects("lessons")
            if (rawLessons.isNotEmpty()) {
                rawModules = listOf(
                    JsonObject(
                        mapOf(
                            "id" to JsonPrimitive("$courseId-m1"),
                            "title" to JsonPrimitive("Module 1"),
                            "lessons" to JsonArray(rawLessons),
                        ),
                    ),
                )
            }
        }
        val moduleIds = dedupeIds(
            rawModules.map { it.stringOrNull("id") },
            fallbackPrefix = "$courseId-m",
        )
        val lessonIds = dedupeIds(
            rawModules.flatMap { module ->
                module.objects("lessons").map { it.stringOrNull("id") }
            },
            fallbackPrefix = "$courseId-l",
        ).iterator()
        val assessmentIds = dedupeIds(
            rawModules.mapNotNull { it["quiz"] as? JsonObject }
                .map { it.stringOrNull("id") } +
                listOfNotNull(raw["finalExam"] as? JsonObject)
                    .map { it.stringOrNull("id") },
            fallbackPrefix = "$courseId-a",
        ).iterator()

        rawModules.forEachIndexed { moduleIndex, rawModule ->
            val courseModuleId = moduleIds[moduleIndex]
            builder.courseModules += StagedCourseModule(
                courseId = courseId,
                courseModuleId = courseModuleId,
                title = rawModule.stringOrNull("title") ?: "Untitled module",
                summary = rawModule.stringOrNull("summary"),
                objectives = rawModule.stringList("objectives"),
                linkedDeckIds = rawModule.stringList("linkedDeckIds"),
                sortIndex = moduleIndex,
                payloadJson = unknownPayloadJson(rawModule, courseModuleKnownKeys),
            )
            rawModule.objects("lessons").forEachIndexed { lessonIndex, rawLesson ->
                val lessonId = lessonIds.next()
                builder.lessons += StagedLesson(
                    courseId = courseId,
                    courseModuleId = courseModuleId,
                    lessonId = lessonId,
                    title = rawLesson.stringOrNull("title") ?: "Untitled lesson",
                    summary = rawLesson.stringOrNull("summary"),
                    objectives = rawLesson.stringList("objectives"),
                    estimatedMinutes = rawLesson.doubleOrNull("estimatedMinutes")
                        ?.takeIf { it.isFinite() && it >= 0.0 },
                    linkedDeckIds = rawLesson.stringList("linkedDeckIds"),
                    sortIndex = lessonIndex,
                    payloadJson = unknownPayloadJson(rawLesson, lessonKnownKeys),
                )
                val remap = builder.questionPool(
                    StructuredOwnerKind.LESSON, courseId, lessonId,
                    rawLesson["questions"],
                )
                builder.blocks(
                    StructuredOwnerKind.LESSON, courseId, lessonId,
                    rawLesson["blocks"], remap,
                )
            }
            (rawModule["quiz"] as? JsonObject)?.let { quiz ->
                builder.assessment(
                    courseId, StructuredOwnerKind.COURSE_MODULE,
                    courseModuleId, quiz, moduleIndex, assessmentIds.next(),
                )
            }
        }
        (raw["finalExam"] as? JsonObject)?.let { exam ->
            builder.assessment(
                courseId, StructuredOwnerKind.COURSE, "", exam,
                rawModules.size, assessmentIds.next(),
            )
        }
    }

    // ---- standalone modules
    val rawModules = state.objects("modules")
    val moduleIds = dedupeIds(
        rawModules.map { it.stringOrNull("id") },
        fallbackPrefix = "module-restored",
    )
    rawModules.forEachIndexed { index, raw ->
        val moduleId = moduleIds[index]
        builder.modules += StagedModule(
            moduleId = moduleId,
            title = raw.stringOrNull("title") ?: "Untitled module",
            subject = raw.stringOrNull("subject") ?: "General",
            description = raw.stringOrNull("description"),
            colorToken = raw.stringOrNull("color"),
            emoji = raw.stringOrNull("emoji"),
            tags = raw.stringList("tags"),
            isStem = raw.boolOrNull("isSTEM"),
            needsEquations = raw.boolOrNull("needsEquations"),
            needsGraphs = raw.boolOrNull("needsGraphs"),
            objectives = raw.stringList("objectives"),
            linkedDeckIds = raw.stringList("linkedDeckIds"),
            estimatedMinutes = raw.doubleOrNull("estimatedMinutes")
                ?.takeIf { it.isFinite() && it >= 0.0 } ?: 15.0,
            difficulty = (raw.longOrNull("difficulty") ?: 2L)
                .coerceIn(1L, 3L).toInt(),
            notes = raw.stringOrNull("notes"),
            notebookId = raw.stringOrNull("notebookId"),
            labelIds = raw.stringList("labelIds"),
            favorite = raw.boolOrNull("favorite") ?: false,
            createdAtMs = raw.longMs("createdAt"),
            updatedAtMs = raw.longMs("updatedAt"),
            archived = raw.boolOrNull("archived") ?: false,
            sortIndex = index,
            payloadJson = unknownPayloadJson(raw, moduleKnownKeys),
        )
        val remap = builder.questionPool(
            StructuredOwnerKind.MODULE, null, moduleId, raw["questions"],
        )
        builder.blocks(
            StructuredOwnerKind.MODULE, "", moduleId, raw["blocks"], remap,
        )
    }

    // ---- cheat sheets
    val rawSheets = state.objects("cheatSheets")
    val sheetIds = dedupeIds(
        rawSheets.map { it.stringOrNull("id") },
        fallbackPrefix = "cheat-restored",
    )
    rawSheets.forEachIndexed { index, raw ->
        val sheetId = sheetIds[index]
        builder.cheatSheets += StagedCheatSheet(
            sheetId = sheetId,
            title = raw.stringOrNull("title") ?: "Untitled cheat sheet",
            subject = raw.stringOrNull("subject") ?: "",
            colorToken = raw.stringOrNull("color"),
            createdAtMs = raw.longMs("createdAt"),
            updatedAtMs = raw.longMs("updatedAt"),
            sortIndex = index,
            payloadJson = unknownPayloadJson(raw, cheatSheetKnownKeys),
        )
        val rawSections = raw.objects("sections")
        val sectionIds = dedupeIds(
            rawSections.map { it.stringOrNull("id") },
            fallbackPrefix = "$sheetId-s",
        )
        val pointIds = dedupeIds(
            rawSections.flatMap { section ->
                (section["points"] as? JsonArray)?.map { point ->
                    (point as? JsonObject)?.stringOrNull("id")
                } ?: emptyList()
            },
            fallbackPrefix = "$sheetId-p",
        ).iterator()
        rawSections.forEachIndexed { sectionIndex, rawSection ->
            val sectionId = sectionIds[sectionIndex]
            builder.cheatSections += StagedCheatSection(
                sheetId = sheetId,
                sectionId = sectionId,
                title = rawSection.stringOrNull("title") ?: "",
                sortIndex = sectionIndex,
                payloadJson = unknownPayloadJson(
                    rawSection, setOf("id", "title", "points"),
                ),
            )
            val rawPoints = rawSection["points"] as? JsonArray
            rawPoints?.forEachIndexed { pointIndex, point ->
                val text = point.asStringOrNull()
                    ?: (point as? JsonObject)?.stringOrNull("text")
                // Consume the minted id slot either way to stay aligned.
                val pointId = pointIds.next()
                if (text == null) {
                    builder.dropped++
                } else {
                    builder.cheatPoints += StagedCheatPoint(
                        sheetId = sheetId,
                        sectionId = sectionId,
                        pointId = pointId,
                        text = text,
                        sortIndex = pointIndex,
                        payloadJson = (point as? JsonObject)?.let {
                            unknownPayloadJson(it, setOf("id", "text"))
                        },
                    )
                }
            }
        }
    }

    // ---- progress
    parseCourseProgress(state["courseProgress"] as? JsonObject, builder)
    parseModuleProgress(state["moduleProgress"] as? JsonObject, builder)

    return builder.build()
}

private fun parseQuestionStats(
    raw: JsonElement?,
    ownerKind: String,
    ownerId: String,
    builder: StructuredBackupBuilder,
) {
    val stats = raw as? JsonObject ?: return
    for ((questionId, value) in stats) {
        val stat = value as? JsonObject ?: continue
        val attempts = (stat.longOrNull("attempts") ?: 0L)
            .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        val correct = (stat.longOrNull("correct") ?: 0L)
            .coerceIn(0L, attempts.toLong()).toInt()
        builder.questionStats += StagedQuestionStat(
            ownerKind = ownerKind,
            ownerId = ownerId,
            questionId = questionId,
            attempts = attempts,
            correct = correct,
            lastAnsweredAtMs = maxOf(
                stat.longMs("lastSeen"), stat.longMs("lastAnsweredAt"),
            ),
            payloadJson = unknownPayloadJson(
                stat, setOf("attempts", "correct", "lastSeen", "lastAnsweredAt"),
            ),
        )
    }
}

private fun parseCourseProgress(
    raw: JsonObject?,
    builder: StructuredBackupBuilder,
) {
    if (raw == null) return
    for ((courseId, value) in raw) {
        val progress = value as? JsonObject ?: continue
        builder.courseProgress += StagedCourseProgress(
            courseId = courseId,
            startedAtMs = progress.longMs("startedAt"),
            lastStudiedAtMs = progress.longOrNull("lastStudiedAt")
                ?.coerceAtLeast(0L),
            payloadJson = unknownPayloadJson(
                progress,
                setOf(
                    "courseId", "startedAt", "lastStudiedAt", "lessons",
                    "questionStats", "assessments",
                ),
            ),
        )
        val lessons = progress["lessons"] as? JsonObject
        if (lessons != null) {
            for ((lessonId, lessonValue) in lessons) {
                val lesson = lessonValue as? JsonObject ?: continue
                builder.lessonProgress += StagedLessonProgress(
                    courseId = courseId,
                    lessonId = lessonId,
                    status = lesson.stringOrNull("status")
                        ?.takeIf { it in readingStatuses } ?: "not-started",
                    openedAtMs = lesson.longOrNull("openedAt")?.coerceAtLeast(0L),
                    completedAtMs = lesson.longOrNull("completedAt")
                        ?.coerceAtLeast(0L),
                    readFraction = lesson.doubleOrNull("readFraction")
                        ?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0),
                    notes = lesson.stringOrNull("notes"),
                    bookmarks = lesson.stringList("bookmarks"),
                    payloadJson = unknownPayloadJson(
                        lesson,
                        setOf(
                            "status", "openedAt", "completedAt", "readFraction",
                            "srs", "notes", "bookmarks",
                        ),
                    ),
                )
                val srs = lesson["srs"] as? JsonObject
                if (srs != null) {
                    for ((questionId, cardValue) in srs) {
                        val card = cardValue as? JsonObject ?: continue
                        builder.checkpointSrs += StagedCheckpointSrs(
                            courseId = courseId,
                            lessonId = lessonId,
                            questionId = questionId,
                            ease = card.doubleOrNull("ease")
                                ?.takeIf { it.isFinite() && it > 0.0 } ?: 2.5,
                            intervalDays = card.doubleOrNull("interval")
                                ?.takeIf { it.isFinite() }?.coerceAtLeast(0.0)
                                ?: 0.0,
                            dueAtMs = card.longMs("due"),
                            reps = (card.longOrNull("reps") ?: 0L)
                                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                            lapses = (card.longOrNull("lapses") ?: 0L)
                                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                            lastReviewedAtMs = card.longMs("lastReviewed"),
                            streak = (card.longOrNull("streak") ?: 0L)
                                .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                            payloadJson = unknownPayloadJson(
                                card,
                                setOf(
                                    "ease", "interval", "due", "reps", "lapses",
                                    "lastReviewed", "streak",
                                ),
                            ),
                        )
                    }
                }
            }
        }
        parseQuestionStats(
            progress["questionStats"], StructuredOwnerKind.COURSE, courseId, builder,
        )
        val assessments = progress["assessments"] as? JsonObject
        if (assessments != null) {
            for ((assessmentId, resultsValue) in assessments) {
                val results = (resultsValue as? JsonArray)
                    ?.mapNotNull { it as? JsonObject } ?: continue
                val resultIds = dedupeIds(
                    results.map { it.stringOrNull("id") },
                    fallbackPrefix = "$assessmentId-r",
                )
                results.forEachIndexed { index, result ->
                    val total = result.doubleOrNull("total")
                        ?.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
                    val score = result.doubleOrNull("score")
                        ?.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0
                    builder.assessmentResults += StagedAssessmentResult(
                        courseId = courseId,
                        assessmentId = assessmentId,
                        resultId = resultIds[index],
                        createdAtMs = result.longMs("createdAt"),
                        score = score,
                        total = total,
                        percentage = result.doubleOrNull("percentage")
                            ?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
                            ?: if (total > 0.0) score / total * 100.0 else 0.0,
                        passed = result.boolOrNull("passed") ?: false,
                        durationMs = result.longMs("durationMs"),
                        sortIndex = index,
                        payloadJson = unknownPayloadJson(
                            result,
                            setOf(
                                "id", "assessmentId", "createdAt", "score",
                                "total", "percentage", "passed", "durationMs",
                            ),
                        ),
                    )
                }
            }
        }
    }
}

private val readingStatuses = setOf("not-started", "in-progress", "completed")

private fun parseModuleProgress(
    raw: JsonObject?,
    builder: StructuredBackupBuilder,
) {
    if (raw == null) return
    for ((moduleId, value) in raw) {
        val progress = value as? JsonObject ?: continue
        builder.moduleProgress += StagedModuleProgress(
            moduleId = moduleId,
            status = progress.stringOrNull("status")
                ?.takeIf { it in readingStatuses } ?: "not-started",
            openedAtMs = progress.longMs("openedAt"),
            completedAtMs = progress.longOrNull("completedAt")?.coerceAtLeast(0L),
            readFraction = progress.doubleOrNull("readFraction")
                ?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0),
            notes = progress.stringOrNull("notes"),
            bookmarks = progress.stringList("bookmarks"),
            payloadJson = unknownPayloadJson(
                progress,
                setOf(
                    "moduleId", "status", "openedAt", "completedAt",
                    "readFraction", "questionStats", "srs", "notes",
                    "bookmarks",
                ),
            ),
        )
        parseQuestionStats(
            progress["questionStats"], StructuredOwnerKind.MODULE, moduleId, builder,
        )
        // Additive module checkpoint SRS (see MODULE_CHECKPOINT_SRS_PREFIX).
        val srs = progress["srs"] as? JsonObject
        if (srs != null) {
            for ((questionId, cardValue) in srs) {
                val card = cardValue as? JsonObject ?: continue
                builder.checkpointSrs += StagedCheckpointSrs(
                    courseId = MODULE_CHECKPOINT_SRS_PREFIX + moduleId,
                    lessonId = "",
                    questionId = questionId,
                    ease = card.doubleOrNull("ease")
                        ?.takeIf { it.isFinite() && it > 0.0 } ?: 2.5,
                    intervalDays = card.doubleOrNull("interval")
                        ?.takeIf { it.isFinite() }?.coerceAtLeast(0.0)
                        ?: 0.0,
                    dueAtMs = card.longMs("due"),
                    reps = (card.longOrNull("reps") ?: 0L)
                        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                    lapses = (card.longOrNull("lapses") ?: 0L)
                        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                    lastReviewedAtMs = card.longMs("lastReviewed"),
                    streak = (card.longOrNull("streak") ?: 0L)
                        .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                    payloadJson = unknownPayloadJson(
                        card,
                        setOf(
                            "ease", "interval", "due", "reps", "lapses",
                            "lastReviewed", "streak",
                        ),
                    ),
                )
            }
        }
    }
}
