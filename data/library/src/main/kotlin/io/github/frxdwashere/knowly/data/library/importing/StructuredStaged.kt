package io.github.frxdwashere.knowly.data.library.importing

/**
 * Staged structured-content rows: the parsed candidate courses/modules/
 * cheat sheets/progress handed to [ImportApplier], mirroring the v3 Room
 * tables without generation ids. `payloadJson` carries unknown/future
 * wire fields of each stored object (modelled fields and children
 * stripped) for lossless backup export. Lists are JSON string arrays
 * already encoded, matching the entity columns.
 *
 * Checkpoint/assessment questions ride in [StagedImport.questions] with
 * [StagedQuestion.ownerKind] != "deck"; their `deckId` is the owner
 * scope key from [structuredQuestionScope] so the questions-table PK
 * stays unique when different owners reuse a question id.
 */

object StructuredOwnerKind {
    const val DECK = "deck"
    const val LESSON = "lesson"
    const val MODULE = "module"
    const val ASSESSMENT = "assessment"
    const val COURSE = "course"
    const val COURSE_MODULE = "course_module"
}

private fun String.codePointLength(): Int = codePointCount(0, length)

/**
 * Length-prefixed scope key stored in `questions.deck_id` for non-deck
 * owners. Injective for arbitrary ids (colons included), like search
 * docIds: lesson `a:b` in course `c` never collides with lesson `b`
 * in course `c:a`.
 */
fun structuredQuestionScope(ownerKind: String, courseId: String?, ownerId: String): String =
    when (ownerKind) {
        StructuredOwnerKind.MODULE ->
            "module:${ownerId.codePointLength()}:$ownerId"
        else -> {
            val course = courseId.orEmpty()
            "$ownerKind:${course.codePointLength()}:$course:" +
                "${ownerId.codePointLength()}:$ownerId"
        }
    }

/** Search docId for a structured entity; injective for arbitrary ids. */
fun structuredSearchDocId(entityKind: String, entityId: String, childId: String? = null): String =
    if (childId == null) {
        "$entityKind:${entityId.codePointLength()}:$entityId"
    } else {
        "$entityKind:${entityId.codePointLength()}:$entityId:" +
            "${childId.codePointLength()}:$childId"
    }

data class StagedCourse(
    val courseId: String,
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    val level: String? = null,
    val colorToken: String? = null,
    val emoji: String? = null,
    val tags: List<String> = emptyList(),
    val isStem: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val labelIds: List<String> = emptyList(),
    val favorite: Boolean = false,
    val objectives: List<String> = emptyList(),
    val estimatedMinutes: Double? = null,
    val linkedDeckIds: List<String> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val archived: Boolean = false,
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedCourseSource(
    val courseId: String,
    val sourceId: String,
    val title: String = "Reference",
    val content: String = "",
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedCourseModule(
    val courseId: String,
    val courseModuleId: String,
    val title: String,
    val summary: String? = null,
    val objectives: List<String> = emptyList(),
    val linkedDeckIds: List<String> = emptyList(),
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedLesson(
    val courseId: String,
    val courseModuleId: String,
    val lessonId: String,
    val title: String,
    val summary: String? = null,
    val objectives: List<String> = emptyList(),
    val estimatedMinutes: Double? = null,
    val linkedDeckIds: List<String> = emptyList(),
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedAssessment(
    val courseId: String,
    val assessmentId: String,
    /** course_module | course */
    val ownerKind: String,
    val courseModuleId: String = "",
    val title: String = "Assessment",
    val passingScore: Double = 80.0,
    val timeLimitMinutes: Double? = null,
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedModule(
    val moduleId: String,
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    val colorToken: String? = null,
    val emoji: String? = null,
    val tags: List<String> = emptyList(),
    val isStem: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val objectives: List<String> = emptyList(),
    val linkedDeckIds: List<String> = emptyList(),
    val estimatedMinutes: Double = 15.0,
    val difficulty: Int = 2,
    val notes: String? = null,
    val notebookId: String? = null,
    val labelIds: List<String> = emptyList(),
    val favorite: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val archived: Boolean = false,
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedBlock(
    /** lesson | module */
    val ownerKind: String,
    /** Course id for lesson blocks, "" for module blocks. */
    val courseId: String = "",
    val ownerId: String,
    val blockId: String,
    /** Verbatim wire type name (unknown future types preserved). */
    val type: String,
    val markdown: String? = null,
    val highlightedText: List<String> = emptyList(),
    val tone: String? = null,
    val title: String? = null,
    val url: String? = null,
    val alt: String? = null,
    val caption: String? = null,
    val questionId: String? = null,
    val deckId: String? = null,
    /** Verbatim structured `content` object JSON, when present. */
    val contentJson: String? = null,
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
    /** Plain text folded into the search body. */
    val searchBodyText: String = "",
)

data class StagedCheatSheet(
    val sheetId: String,
    val title: String,
    val subject: String = "",
    val colorToken: String? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedCheatSection(
    val sheetId: String,
    val sectionId: String,
    val title: String,
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedCheatPoint(
    val sheetId: String,
    val sectionId: String,
    val pointId: String,
    val text: String,
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedCourseProgress(
    val courseId: String,
    val startedAtMs: Long = 0L,
    val lastStudiedAtMs: Long? = null,
    val payloadJson: String? = null,
)

data class StagedLessonProgress(
    val courseId: String,
    val lessonId: String,
    val status: String = "not-started",
    val openedAtMs: Long? = null,
    val completedAtMs: Long? = null,
    val readFraction: Double? = null,
    val notes: String? = null,
    val bookmarks: List<String> = emptyList(),
    val payloadJson: String? = null,
)

data class StagedModuleProgress(
    val moduleId: String,
    val status: String = "not-started",
    val openedAtMs: Long = 0L,
    val completedAtMs: Long? = null,
    val readFraction: Double? = null,
    val notes: String? = null,
    val bookmarks: List<String> = emptyList(),
    val payloadJson: String? = null,
)

data class StagedQuestionStat(
    /** course | module */
    val ownerKind: String,
    val ownerId: String,
    val questionId: String,
    val attempts: Int = 0,
    val correct: Int = 0,
    val lastAnsweredAtMs: Long = 0L,
    val payloadJson: String? = null,
)

data class StagedAssessmentResult(
    val courseId: String,
    val assessmentId: String,
    val resultId: String,
    val createdAtMs: Long = 0L,
    val score: Double = 0.0,
    val total: Double = 0.0,
    val percentage: Double = 0.0,
    val passed: Boolean = false,
    val durationMs: Long = 0L,
    val sortIndex: Int = 0,
    val payloadJson: String? = null,
)

data class StagedCheckpointSrs(
    val courseId: String,
    val lessonId: String,
    val questionId: String,
    val ease: Double = 2.5,
    val intervalDays: Double = 0.0,
    val dueAtMs: Long = 0L,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAtMs: Long = 0L,
    val streak: Int = 0,
    val payloadJson: String? = null,
)

/** All structured rows of one staged import. Empty = deck-only import. */
data class StagedStructuredContent(
    val courses: List<StagedCourse> = emptyList(),
    val courseSources: List<StagedCourseSource> = emptyList(),
    val courseModules: List<StagedCourseModule> = emptyList(),
    val lessons: List<StagedLesson> = emptyList(),
    val assessments: List<StagedAssessment> = emptyList(),
    val modules: List<StagedModule> = emptyList(),
    val blocks: List<StagedBlock> = emptyList(),
    val cheatSheets: List<StagedCheatSheet> = emptyList(),
    val cheatSections: List<StagedCheatSection> = emptyList(),
    val cheatPoints: List<StagedCheatPoint> = emptyList(),
    val courseProgress: List<StagedCourseProgress> = emptyList(),
    val lessonProgress: List<StagedLessonProgress> = emptyList(),
    val moduleProgress: List<StagedModuleProgress> = emptyList(),
    val questionStats: List<StagedQuestionStat> = emptyList(),
    val assessmentResults: List<StagedAssessmentResult> = emptyList(),
    val checkpointSrs: List<StagedCheckpointSrs> = emptyList(),
) {
    val isEmpty: Boolean
        get() = courses.isEmpty() && modules.isEmpty() && cheatSheets.isEmpty() &&
            courseProgress.isEmpty() && moduleProgress.isEmpty()

    val hasProgress: Boolean
        get() = courseProgress.isNotEmpty() || lessonProgress.isNotEmpty() ||
            moduleProgress.isNotEmpty() || questionStats.isNotEmpty() ||
            assessmentResults.isNotEmpty() || checkpointSrs.isNotEmpty()
}

/**
 * Structural integrity for staged structured rows, run before any write
 * (part of [validateStagedImport]). Content rows must reference staged
 * parents; progress rows may be orphans (progress for a since-deleted
 * course/module is preserved, as on web). Checkpoint blocks must
 * resolve to a staged question in their owner's pool — a dangling
 * checkpoint must never reach storage.
 */
fun validateStagedStructured(
    structured: StagedStructuredContent,
    questions: List<StagedQuestion>,
): List<String> {
    val problems = mutableListOf<String>()

    fun <T> checkUnique(rows: List<T>, what: String, key: (T) -> String) {
        val seen = HashSet<String>()
        for (row in rows) {
            val id = key(row)
            // Composite keys join components with "||"; a blank
            // component that is legitimately empty (module blocks have
            // no course id) must not read as a blank id.
            if (id.isBlank()) {
                problems += "$what with blank id"
            }
            if (!seen.add(id)) problems += "duplicate $what id: $id"
        }
    }

    checkUnique(structured.courses, "course") { it.courseId }
    checkUnique(structured.modules, "module") { it.moduleId }
    checkUnique(structured.cheatSheets, "cheat sheet") { it.sheetId }
    checkUnique(structured.courseModules, "course module") {
        "${it.courseId}||${it.courseModuleId}"
    }
    checkUnique(structured.lessons, "lesson") { "${it.courseId}||${it.lessonId}" }
    checkUnique(structured.assessments, "assessment") {
        "${it.courseId}||${it.assessmentId}"
    }
    checkUnique(structured.blocks, "block") {
        "${it.ownerKind}||${it.courseId}||${it.ownerId}||${it.blockId}"
    }
    checkUnique(structured.cheatSections, "cheat section") {
        "${it.sheetId}||${it.sectionId}"
    }
    checkUnique(structured.cheatPoints, "cheat point") {
        "${it.sheetId}||${it.sectionId}||${it.pointId}"
    }
    checkUnique(structured.courseProgress, "course progress") { it.courseId }
    checkUnique(structured.lessonProgress, "lesson progress") {
        "${it.courseId}||${it.lessonId}"
    }
    checkUnique(structured.moduleProgress, "module progress") { it.moduleId }
    checkUnique(structured.questionStats, "question stat") {
        "${it.ownerKind}||${it.ownerId}||${it.questionId}"
    }
    checkUnique(structured.assessmentResults, "assessment result") {
        "${it.courseId}||${it.assessmentId}||${it.resultId}"
    }
    checkUnique(structured.checkpointSrs, "checkpoint SRS") {
        "${it.courseId}||${it.lessonId}||${it.questionId}"
    }

    // Child ids themselves must never be blank (composite keys above
    // cannot distinguish that from a legitimately empty component).
    for (row in structured.courseModules) {
        if (row.courseModuleId.isBlank()) problems += "course module with blank id"
    }
    for (row in structured.lessons) {
        if (row.lessonId.isBlank()) problems += "lesson with blank id"
    }
    for (row in structured.assessments) {
        if (row.assessmentId.isBlank()) problems += "assessment with blank id"
    }
    for (row in structured.blocks) {
        if (row.blockId.isBlank() || row.ownerId.isBlank()) {
            problems += "block with blank id"
        }
    }
    for (row in structured.cheatSections) {
        if (row.sectionId.isBlank()) problems += "cheat section with blank id"
    }
    for (row in structured.cheatPoints) {
        if (row.pointId.isBlank()) problems += "cheat point with blank id"
    }

    val courseIds = structured.courses.map { it.courseId }.toSet()
    val moduleIds = structured.modules.map { it.moduleId }.toSet()
    val sheetIds = structured.cheatSheets.map { it.sheetId }.toSet()
    val courseModuleKeys = structured.courseModules
        .map { it.courseId to it.courseModuleId }.toSet()
    val lessonKeys = structured.lessons.map { it.courseId to it.lessonId }.toSet()
    val sectionKeys = structured.cheatSections
        .map { it.sheetId to it.sectionId }.toSet()

    for (source in structured.courseSources) {
        if (source.courseId !in courseIds) {
            problems += "course source ${source.sourceId} references unknown course ${source.courseId}"
        }
    }
    for (module in structured.courseModules) {
        if (module.courseId !in courseIds) {
            problems += "course module ${module.courseModuleId} references unknown course ${module.courseId}"
        }
    }
    for (lesson in structured.lessons) {
        if ((lesson.courseId to lesson.courseModuleId) !in courseModuleKeys) {
            problems += "lesson ${lesson.lessonId} references unknown course module " +
                "${lesson.courseId}/${lesson.courseModuleId}"
        }
    }
    for (assessment in structured.assessments) {
        if (assessment.courseId !in courseIds) {
            problems += "assessment ${assessment.assessmentId} references unknown course ${assessment.courseId}"
        }
        if (assessment.ownerKind == StructuredOwnerKind.COURSE_MODULE &&
            (assessment.courseId to assessment.courseModuleId) !in courseModuleKeys
        ) {
            problems += "assessment ${assessment.assessmentId} references unknown course module"
        }
        if (!assessment.passingScore.isFinite() ||
            assessment.passingScore !in 0.0..100.0
        ) {
            problems += "assessment ${assessment.assessmentId} has out-of-range passing score"
        }
    }
    for (module in structured.modules) {
        if (module.difficulty !in 1..3) {
            problems += "module ${module.moduleId} has difficulty outside 1..3"
        }
        if (!module.estimatedMinutes.isFinite() || module.estimatedMinutes < 0.0) {
            problems += "module ${module.moduleId} has out-of-range estimated minutes"
        }
    }

    // Checkpoint resolution against the staged question pools.
    val poolKeys = questions
        .filter { it.ownerKind != StructuredOwnerKind.DECK }
        .map { Triple(it.ownerKind, it.courseId.orEmpty(), it.ownerId) to it.questionId }
        .toSet()
    for (block in structured.blocks) {
        when (block.ownerKind) {
            StructuredOwnerKind.LESSON -> {
                if ((block.courseId to block.ownerId) !in lessonKeys) {
                    problems += "block ${block.blockId} references unknown lesson " +
                        "${block.courseId}/${block.ownerId}"
                }
            }
            StructuredOwnerKind.MODULE -> {
                if (block.ownerId !in moduleIds) {
                    problems += "block ${block.blockId} references unknown module ${block.ownerId}"
                }
            }
            else -> problems += "block ${block.blockId} has unknown owner kind ${block.ownerKind}"
        }
        if (block.type == "checkpoint") {
            val questionId = block.questionId
            if (questionId.isNullOrBlank()) {
                problems += "checkpoint block ${block.blockId} has no question id"
            } else if (
                (Triple(block.ownerKind, block.courseId, block.ownerId) to questionId) !in poolKeys
            ) {
                problems += "checkpoint block ${block.blockId} references question " +
                    "$questionId outside its owner pool"
            }
        }
        // highlightedText must be a list of exact substrings (asserted at
        // import; re-checked here so no writer can bypass it).
        val markdown = block.markdown
        for (highlight in block.highlightedText) {
            if (markdown == null || highlight.isEmpty() || highlight !in markdown) {
                problems += "block ${block.blockId} highlight is not a verbatim substring"
                break
            }
        }
    }

    for (section in structured.cheatSections) {
        if (section.sheetId !in sheetIds) {
            problems += "cheat section ${section.sectionId} references unknown sheet ${section.sheetId}"
        }
    }
    for (point in structured.cheatPoints) {
        if ((point.sheetId to point.sectionId) !in sectionKeys) {
            problems += "cheat point ${point.pointId} references unknown section"
        }
    }
    for (progress in structured.lessonProgress) {
        val fraction = progress.readFraction
        if (fraction != null && (!fraction.isFinite() || fraction !in 0.0..1.0)) {
            problems += "lesson progress ${progress.lessonId} has out-of-range read fraction"
        }
    }
    for (progress in structured.moduleProgress) {
        val fraction = progress.readFraction
        if (fraction != null && (!fraction.isFinite() || fraction !in 0.0..1.0)) {
            problems += "module progress ${progress.moduleId} has out-of-range read fraction"
        }
    }
    for (stat in structured.questionStats) {
        if (stat.attempts < 0 || stat.correct < 0 || stat.correct > stat.attempts) {
            problems += "question stat ${stat.questionId} has out-of-range tallies"
        }
    }
    for (card in structured.checkpointSrs) {
        if (!card.ease.isFinite() || !card.intervalDays.isFinite() ||
            card.ease <= 0.0 || card.intervalDays < 0.0 || card.reps < 0
        ) {
            problems += "checkpoint SRS ${card.questionId} has out-of-range values"
        }
    }
    return problems
}
