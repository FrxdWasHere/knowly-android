package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.contracts.ValidationError
import io.github.frxdwashere.knowly.core.model.CheatSheetId
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckUpdateResult
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.StructuredLibraryState
import kotlinx.coroutines.flow.first

/**
 * The slice's write/read port.
 *
 * Deck edits save through the repository `updateDeck` API, which
 * preserves colour/labels/linked modules/favourite/learning path and
 * all study state losslessly. New decks and module/course/cheat-sheet
 * drafts save through the real import pipeline: serialize the draft
 * to authored JSON, `previewImport` (parse + validate, writes
 * nothing), then confirm; their drafts carry their id in the JSON so
 * a re-save replaces the same row. A save is only reported
 * successful when the repository outcome says so — never
 * optimistically.
 */

sealed interface SaveResult {
    data class Saved(val outcome: ImportOutcome) : SaveResult

    /** Deck edit applied via `updateDeck` (preserved counts inside). */
    data class UpdatedDeck(val result: DeckUpdateResult.Updated) : SaveResult

    /** Exam paper upserted via `saveExam` (same id, attempts kept). */
    data object SavedExam : SaveResult
    /** Draft-level validation failed; nothing was sent to import. */
    data class InvalidDraft(val issues: List<DraftIssue>) : SaveResult
    /** Repository validation refused the authored JSON. */
    data class InvalidImport(val errors: List<ValidationError>) : SaveResult
    /**
     * Confirm ran but did not apply (stale preview, demo, ...).
     * [failure] is a gateway-owned reason the UI localises (EN/FIL);
     * [problems] are repository-owned messages passed through
     * verbatim (their wording belongs to the data layer).
     */
    data class Failed(
        val problems: List<String> = emptyList(),
        val stale: Boolean = false,
        val failure: SaveFailure? = null,
    ) : SaveResult
}

/** Gateway-owned save failures; the UI maps each to EN/FIL text. */
enum class SaveFailure {
    EXAM_EDITING_UNAVAILABLE,
    SAVE_DECK_FIRST,
    DEMO_CANNOT_SAVE,
    DECK_EXAM_QUESTION_NOT_SAVED,
    DECK_NOT_FOUND,
    MODULE_EXAM_QUESTION_NOT_SAVED,
    COURSE_EXAM_QUESTION_NOT_SAVED,
    EXAM_PAPER_NOT_SAVED,
    /** Unexpected exception during save (detail stays in logs). */
    SAVE_FAILED,
}

/** True only when the repository confirmed the save applied. */
val SaveResult.isSavedSuccess: Boolean
    get() = this is SaveResult.Saved || this is SaveResult.UpdatedDeck ||
        this is SaveResult.SavedExam

interface CreateGateway {
    suspend fun library(profile: AppProfile): LibraryState
    suspend fun structuredLibrary(profile: AppProfile): StructuredLibraryState

    suspend fun loadDeckDraft(profile: AppProfile, deckId: String): DeckDraft?
    suspend fun loadModuleDraft(profile: AppProfile, moduleId: String): ModuleDraft?
    suspend fun loadCourseDraft(profile: AppProfile, courseId: String): CourseDraft?
    suspend fun loadCheatSheetDraft(profile: AppProfile, sheetId: String): CheatSheetDraft?

    suspend fun saveDeck(profile: AppProfile, draft: DeckDraft): SaveResult
    suspend fun saveModule(profile: AppProfile, draft: ModuleDraft, nowMs: Long): SaveResult
    suspend fun saveCourse(profile: AppProfile, draft: CourseDraft, nowMs: Long): SaveResult
    suspend fun saveCheatSheet(
        profile: AppProfile,
        draft: CheatSheetDraft,
        nowMs: Long,
    ): SaveResult

    /**
     * Proper Exam papers for the hub's edit list. Default empty so
     * test doubles stay honest; the repository gateway reads the
     * real papers.
     */
    suspend fun exams(
        profile: AppProfile,
    ): List<io.github.frxdwashere.knowly.core.model.Exam> = emptyList()

    suspend fun loadExamDraft(
        profile: AppProfile,
        examId: String,
    ): ExamPaperDraft? = null

    /**
     * Upsert a paper by its draft id (never the import pipeline,
     * which mints a fresh id and would orphan attempts). Editing
     * grading-relevant fields changes the paper fingerprint, so
     * earlier attempts stop counting toward best score — the
     * paper-bound attempt rule, not data loss.
     */
    suspend fun saveExam(
        profile: AppProfile,
        draft: ExamPaperDraft,
        nowMs: Long,
    ): SaveResult = SaveResult.Failed(
        failure = SaveFailure.EXAM_EDITING_UNAVAILABLE,
    )

    /** Forge import handoff: stage a preview the user reviews. */
    suspend fun previewForgeImport(
        profile: AppProfile,
        fileName: String,
        jsonText: String,
    ): ImportPreview

    suspend fun confirmForgeImport(
        previewId: String,
        replaceDeckId: String? = null,
    ): ImportOutcome

    suspend fun cancelForgeImport(previewId: String)

    /**
     * Forge source picker (#98): deck/module/course/cheat-sheet rows
     * from summaries. Default empty so test doubles stay honest;
     * notebooks arrive via [ForgeNotebookSources] instead.
     */
    suspend fun forgeSources(profile: AppProfile): List<ForgeSourceOption> =
        emptyList()

    /** Extract one picked source's text; null when it no longer exists. */
    suspend fun loadForgeSource(
        profile: AppProfile,
        option: ForgeSourceOption,
    ): ForgeSourceMaterial? = null

    /** Decks where every question is mastered (achievement input). */
    suspend fun masteredDeckCount(profile: AppProfile, library: LibraryState): Int

    /**
     * Recorded sessions for the Gradebook / Progress Report rollups
     * (web `/gradebook`, `/report`). Default empty so test doubles
     * stay honest; the repository gateway reads real history.
     */
    suspend fun sessionGrades(profile: AppProfile): List<SessionGrade> =
        emptyList()

    /** Per-course assessment attempts + lesson completion (gradebook). */
    suspend fun courseGradeInputs(
        profile: AppProfile,
        structured: StructuredLibraryState,
    ): List<CourseGradeInput> = emptyList()
}

class RepositoryCreateGateway(
    private val repository: KnowlyRepository,
) : CreateGateway {

    override suspend fun library(profile: AppProfile): LibraryState =
        repository.observeLibrary(profile).first()

    override suspend fun structuredLibrary(
        profile: AppProfile,
    ): StructuredLibraryState = repository.structuredLibrary(profile)

    override suspend fun loadDeckDraft(
        profile: AppProfile,
        deckId: String,
    ): DeckDraft? {
        // Wider deckPool() seam: deck metadata/native drafts and
        // each preserved question's verbatim rawJson come from
        // one snapshot, so save's overlay keeps unknown/future
        // fields and the halves cannot skew across a write.
        val pool = repository.deckPool(profile, deckId)
            ?: return null
        return pool.deck.toDraft().copy(
            examQuestions = pool.preserved.map { it.toDraft() },
            examQuestionsLoaded = true,
        )
    }

    override suspend fun loadModuleDraft(
        profile: AppProfile,
        moduleId: String,
    ): ModuleDraft? {
        val draft = repository.studyModule(profile, ModuleId(moduleId))
            ?.toDraft() ?: return null
        val exam = repository.preservedExamQuestions(
            profile, container = "module", containerId = moduleId,
        ).map { it.toDraft() }
        return draft.copy(examQuestions = exam, examQuestionsLoaded = true)
    }

    override suspend fun loadCourseDraft(
        profile: AppProfile,
        courseId: String,
    ): CourseDraft? {
        val draft = repository.course(profile, CourseId(courseId))
            ?.toDraft() ?: return null
        // One blob read for every lesson/assessment pool in the
        // course, grouped by container.
        val preserved = repository.preservedExamQuestions(profile)
            .groupBy { it.container to it.containerId }
        fun pool(container: String, id: String) =
            preserved[container to id].orEmpty().map { it.toDraft() }
        fun AssessmentDraft.withPool() = copy(
            examQuestions = pool("assessment", id),
            examQuestionsLoaded = true,
        )
        return draft.copy(
            modules = draft.modules.map { module ->
                module.copy(
                    lessons = module.lessons.map { lesson ->
                        lesson.copy(
                            examQuestions = pool("lesson", lesson.id),
                            examQuestionsLoaded = true,
                        )
                    },
                    quiz = module.quiz?.withPool(),
                )
            },
            finalExam = draft.finalExam?.withPool(),
        )
    }

    override suspend fun loadCheatSheetDraft(
        profile: AppProfile,
        sheetId: String,
    ): CheatSheetDraft? =
        repository.cheatSheet(profile, CheatSheetId(sheetId))?.toDraft()

    override suspend fun saveDeck(
        profile: AppProfile,
        draft: DeckDraft,
    ): SaveResult {
        val issues = validateDeck(draft)
        if (issues.errors().isNotEmpty()) return SaveResult.InvalidDraft(issues)
        val existingDeckId = draft.existingDeckId
        if (existingDeckId == null && draft.examQuestions.isNotEmpty()) {
            // Exam-grade questions attach to a saved deck; never
            // silently drop them on a new-deck save.
            return SaveResult.Failed(
                failure = SaveFailure.SAVE_DECK_FIRST,
            )
        }
        if (existingDeckId == null) {
            return importAuthored(
                profile = profile,
                kind = ArtifactKind.DECK,
                title = draft.title,
                json = draft.toAuthoredJson(),
                replaceDeckId = null,
            )
        }
        // Edit save: updateDeck preserves colour/labels/linked
        // modules/favourite/learning path/notes/study state from the
        // stored deck; the authored format could not carry them.
        if (profile == AppProfile.DEMO) {
            return SaveResult.Failed(
                failure = SaveFailure.DEMO_CANNOT_SAVE,
            )
        }
        return when (
            val result = repository.updateDeck(
                profile, existingDeckId, draft.toDeckContentUpdate(),
            )
        ) {
            is DeckUpdateResult.Updated -> {
                val examSaved = if (
                    !draft.examQuestionsLoaded &&
                    draft.examQuestions.isEmpty()
                ) {
                    // Recovered draft that never saw the stored pool:
                    // leave it untouched rather than clearing it.
                    true
                } else {
                    repository.replacePreservedExamQuestions(
                        profile,
                        container = "deck",
                        containerId = existingDeckId,
                        rawQuestions = draft.examQuestions
                            .map { it.toRawJson() },
                    )
                }
                if (examSaved) {
                    SaveResult.UpdatedDeck(result)
                } else {
                    SaveResult.Failed(
                        failure =
                            SaveFailure.DECK_EXAM_QUESTION_NOT_SAVED,
                    )
                }
            }
            is DeckUpdateResult.NotFound -> SaveResult.Failed(
                failure = SaveFailure.DECK_NOT_FOUND,
            )
            is DeckUpdateResult.DemoReadOnly -> SaveResult.Failed(
                failure = SaveFailure.DEMO_CANNOT_SAVE,
            )
            is DeckUpdateResult.Invalid -> SaveResult.Failed(result.problems)
            is DeckUpdateResult.Failed -> SaveResult.Failed(result.problems)
        }
    }

    override suspend fun saveModule(
        profile: AppProfile,
        draft: ModuleDraft,
        nowMs: Long,
    ): SaveResult {
        val issues = validateModule(draft)
        if (issues.errors().isNotEmpty()) return SaveResult.InvalidDraft(issues)
        val result = importAuthored(
            profile, ArtifactKind.MODULE, draft.title,
            draft.toAuthoredJson(nowMs), replaceDeckId = null,
        )
        if (!result.isSavedSuccess) return result
        // Authoritative exam-grade checkpoint pool replace, after
        // the module row exists. Skipped only for a recovered draft
        // that never loaded the stored pool (never clear unseen data).
        if (draft.examQuestionsLoaded || draft.examQuestions.isNotEmpty()) {
            val saved = repository.replacePreservedExamQuestions(
                profile, container = "module", containerId = draft.id,
                rawQuestions = draft.examQuestions.map { it.toRawJson() },
            )
            if (!saved) return examSaveFailed(
                SaveFailure.MODULE_EXAM_QUESTION_NOT_SAVED,
            )
        }
        return result
    }

    override suspend fun saveCourse(
        profile: AppProfile,
        draft: CourseDraft,
        nowMs: Long,
    ): SaveResult {
        val issues = validateCourse(draft)
        if (issues.errors().isNotEmpty()) return SaveResult.InvalidDraft(issues)
        // Containers present before the save but removed from the
        // draft: their preserved pools are cleared after a
        // successful import, never orphaned or resurrected.
        val existing = repository.course(profile, CourseId(draft.id))
        val oldContainers = existing?.let { course ->
            course.modules.flatMap { module ->
                module.lessons.map { "lesson" to it.id.value } +
                    listOfNotNull(
                        module.quiz?.let { "assessment" to it.id.value },
                    )
            } + listOfNotNull(
                course.finalExam?.let { "assessment" to it.id.value },
            )
        }.orEmpty()
        val result = importAuthored(
            profile, ArtifactKind.COURSE, draft.title,
            draft.toAuthoredJson(nowMs), replaceDeckId = null,
        )
        if (!result.isSavedSuccess) return result
        val pools = mutableListOf<Triple<String, String, List<String>>>()
        fun addPool(
            container: String,
            id: String,
            loaded: Boolean,
            exam: List<ExamQuestionDraft>,
        ) {
            if (loaded || exam.isNotEmpty()) {
                pools += Triple(container, id, exam.map { it.toRawJson() })
            }
        }
        draft.modules.forEach { module ->
            module.lessons.forEach { lesson ->
                addPool(
                    "lesson", lesson.id, lesson.examQuestionsLoaded,
                    lesson.examQuestions,
                )
            }
            module.quiz?.let { quiz ->
                addPool(
                    "assessment", quiz.id, quiz.examQuestionsLoaded,
                    quiz.examQuestions,
                )
            }
        }
        draft.finalExam?.let { exam ->
            addPool(
                "assessment", exam.id, exam.examQuestionsLoaded,
                exam.examQuestions,
            )
        }
        val liveContainers = pools.map { it.first to it.second }.toSet() +
            draft.modules.flatMap { module ->
                module.lessons.map { "lesson" to it.id } +
                    listOfNotNull(module.quiz?.let { "assessment" to it.id })
            } + listOfNotNull(
                draft.finalExam?.let { "assessment" to it.id },
            )
        oldContainers.filter { it !in liveContainers }.forEach { stale ->
            pools += Triple(stale.first, stale.second, emptyList())
        }
        for ((container, containerId, raw) in pools) {
            val saved = repository.replacePreservedExamQuestions(
                profile, container = container,
                containerId = containerId, rawQuestions = raw,
            )
            if (!saved) return examSaveFailed(
                SaveFailure.COURSE_EXAM_QUESTION_NOT_SAVED,
            )
        }
        return result
    }

    private fun examSaveFailed(failure: SaveFailure): SaveResult =
        SaveResult.Failed(failure = failure)

    override suspend fun saveCheatSheet(
        profile: AppProfile,
        draft: CheatSheetDraft,
        nowMs: Long,
    ): SaveResult {
        val issues = validateCheatSheet(draft)
        if (issues.errors().isNotEmpty()) return SaveResult.InvalidDraft(issues)
        return importAuthored(
            profile, ArtifactKind.CHEAT_SHEET, draft.title,
            draft.toAuthoredJson(nowMs), replaceDeckId = null,
        )
    }

    override suspend fun exams(
        profile: AppProfile,
    ): List<io.github.frxdwashere.knowly.core.model.Exam> =
        repository.exams(profile)

    override suspend fun loadExamDraft(
        profile: AppProfile,
        examId: String,
    ): ExamPaperDraft? = repository.exam(profile, examId)?.toPaperDraft()

    override suspend fun saveExam(
        profile: AppProfile,
        draft: ExamPaperDraft,
        nowMs: Long,
    ): SaveResult {
        val issues = validateExamPaper(draft)
        if (issues.errors().isNotEmpty()) {
            return SaveResult.InvalidDraft(issues)
        }
        if (profile == AppProfile.DEMO) {
            return SaveResult.Failed(
                failure = SaveFailure.DEMO_CANNOT_SAVE,
            )
        }
        // saveExam itself only refuses a blank id / empty paper;
        // draft validation above is the strict bar, so a false
        // here is a storage refusal, reported — never assumed.
        val saved = repository.saveExam(profile, draft.toExam(nowMs))
        return if (saved) {
            SaveResult.SavedExam
        } else {
            SaveResult.Failed(
                failure = SaveFailure.EXAM_PAPER_NOT_SAVED,
            )
        }
    }

    private suspend fun importAuthored(
        profile: AppProfile,
        kind: ArtifactKind,
        title: String,
        json: String,
        replaceDeckId: String?,
    ): SaveResult {
        if (profile == AppProfile.DEMO) {
            return SaveResult.Failed(
                failure = SaveFailure.DEMO_CANNOT_SAVE,
            )
        }
        val preview = repository.previewImport(
            profile, authoredFileName(kind, title), json,
        )
        if (!preview.canConfirm) {
            runCatching { repository.cancelImport(preview.id) }.getOrNull()
            return SaveResult.InvalidImport(preview.report.errors)
        }
        val outcome = if (replaceDeckId != null) {
            repository.confirmImportReplacing(preview.id, replaceDeckId)
        } else {
            repository.confirmImport(preview.id)
        }
        return if (outcome.success) {
            SaveResult.Saved(outcome)
        } else {
            SaveResult.Failed(outcome.problems, stale = outcome.stalePreview)
        }
    }

    override suspend fun previewForgeImport(
        profile: AppProfile,
        fileName: String,
        jsonText: String,
    ): ImportPreview = repository.previewImport(profile, fileName, jsonText)

    override suspend fun confirmForgeImport(
        previewId: String,
        replaceDeckId: String?,
    ): ImportOutcome =
        if (replaceDeckId != null) {
            repository.confirmImportReplacing(previewId, replaceDeckId)
        } else {
            repository.confirmImport(previewId)
        }

    override suspend fun cancelForgeImport(previewId: String) {
        repository.cancelImport(previewId)
    }

    override suspend fun forgeSources(
        profile: AppProfile,
    ): List<ForgeSourceOption> {
        val library = library(profile)
        val structured = structuredLibrary(profile)
        return library.decks.map { deck ->
            ForgeSourceOption(
                kind = ForgeSourceKind.DECK,
                id = deck.id.value,
                title = deck.title,
                subject = deck.subject,
                itemCount = deck.cardCount,
            )
        } + structured.modules.map { module ->
            ForgeSourceOption(
                kind = ForgeSourceKind.MODULE,
                id = module.id.value,
                title = module.title,
                subject = module.subject,
                itemCount = module.blockCount,
            )
        } + structured.courses.map { course ->
            ForgeSourceOption(
                kind = ForgeSourceKind.COURSE,
                id = course.id.value,
                title = course.title,
                subject = course.subject,
                itemCount = course.lessonCount,
            )
        } + structured.cheatSheets.map { sheet ->
            ForgeSourceOption(
                kind = ForgeSourceKind.CHEAT_SHEET,
                id = sheet.id.value,
                title = sheet.title,
                subject = sheet.subject,
                itemCount = sheet.pointCount,
            )
        }
    }

    override suspend fun loadForgeSource(
        profile: AppProfile,
        option: ForgeSourceOption,
    ): ForgeSourceMaterial? = when (option.kind) {
        // The preserved exam-grade pool rides along: a picked
        // source carries its whole authored pool, matching the
        // picker counts (deck cardCount already spans it). The
        // wider deckPool() seam supplies metadata and pool from
        // one snapshot; the halves split back out for
        // toForgeMaterial so the rendered format (native block,
        // then exam block, one numbering) is unchanged. Null
        // means no deck: report no source rather than grounding
        // the prompt in an empty deck.
        ForgeSourceKind.DECK ->
            repository.deckPool(profile, option.id)?.let { pool ->
                pool.deck.copy(
                    questions = pool.questions
                        .mapNotNull { it.native },
                ).toForgeMaterial(
                    pool.questions.mapNotNull { it.preserved },
                )
            }
        ForgeSourceKind.MODULE ->
            repository.studyModule(profile, ModuleId(option.id))
                ?.toForgeMaterial(
                    repository.preservedExamQuestions(
                        profile, container = "module",
                        containerId = option.id,
                    ).map { it.question },
                )
        ForgeSourceKind.COURSE ->
            repository.course(profile, CourseId(option.id))?.let { course ->
                val lessonIds = course.modules.flatMap { it.lessons }
                    .mapTo(HashSet()) { it.id.value }
                val assessmentIds = (
                    course.modules.mapNotNull { it.quiz } +
                        listOfNotNull(course.finalExam)
                    ).mapTo(HashSet()) { it.id.value }
                val pool = repository.preservedExamQuestions(profile)
                    .filter { entry ->
                        (entry.container == "lesson" &&
                            entry.containerId in lessonIds) ||
                            (entry.container == "assessment" &&
                                entry.containerId in assessmentIds)
                    }
                    .groupBy({ it.containerId }, { it.question })
                course.toForgeMaterial(pool)
            }
        ForgeSourceKind.CHEAT_SHEET ->
            repository.cheatSheet(profile, CheatSheetId(option.id))
                ?.toForgeMaterial()
        // Notebooks are not repository content; the composition
        // root's ForgeNotebookSources port owns them.
        ForgeSourceKind.NOTEBOOK -> null
    }

    override suspend fun masteredDeckCount(
        profile: AppProfile,
        library: LibraryState,
    ): Int {
        // The gate is every question in the deck mastered —
        // native plus the preserved exam-grade pool, whose
        // mastered flag rides in the deck's mastered set by
        // question id. Summary cardCount already includes the
        // pool, so it stays the cheap skip. The batch
        // deckPools() seam reads every candidate deck (metadata,
        // mastered state, pool ids) from one snapshot instead
        // of 1 preserved read + N deck reads that could skew.
        val candidateIds = library.decks
            .filter { it.cardCount > 0 }
            .map { it.id.value }
        val pools = repository.deckPools(profile, candidateIds)
        var mastered = 0
        for (deckId in candidateIds) {
            val pool = pools[deckId] ?: continue
            val ids = pool.questions.mapTo(HashSet()) { it.id }
            if (ids.isNotEmpty() &&
                ids.all { QuestionId(it) in pool.deck.masteredIds }
            ) {
                mastered++
            }
        }
        return mastered
    }

    override suspend fun sessionGrades(
        profile: AppProfile,
    ): List<SessionGrade> = repository.sessionHistory(profile).map { entry ->
        SessionGrade(
            sessionId = entry.sessionId,
            deckId = entry.deckId,
            mode = entry.mode,
            startedAtMs = entry.startedAtMs,
            endedAtMs = entry.endedAtMs,
            total = entry.total,
            answered = entry.answered,
            correct = entry.correct,
            xpEarned = entry.xpEarned,
            durationMs = entry.durationMs,
            percentage = entry.percentage,
            passingScore = entry.passingScore,
        )
    }

    override suspend fun courseGradeInputs(
        profile: AppProfile,
        structured: StructuredLibraryState,
    ): List<CourseGradeInput> = structured.courses.map { summary ->
        val course = repository.course(profile, summary.id)
        val progress = repository.courseProgress(profile, summary.id)
        val titleOf = { assessmentId: String ->
            course?.finalExam?.takeIf { it.id.value == assessmentId }?.title
                ?: course?.modules?.firstNotNullOfOrNull { module ->
                    module.quiz?.takeIf { it.id.value == assessmentId }?.title
                }
                ?: "Assessment"
        }
        CourseGradeInput(
            courseId = summary.id.value,
            title = summary.title,
            subject = summary.subject,
            lessonsCompleted = progress?.lessons?.values?.count {
                it.status ==
                    io.github.frxdwashere.knowly.core.model
                        .ReadingStatus.COMPLETED
            } ?: 0,
            lessonsTotal = course?.modules?.sumOf { it.lessons.size }
                ?: summary.lessonCount,
            assessments = progress?.assessments?.entries?.map {
                (assessmentId, attempts) ->
                AssessmentGradeInput(
                    assessmentId = assessmentId.value,
                    title = titleOf(assessmentId.value),
                    attempts = attempts.map { attempt ->
                        AssessmentAttemptGrade(
                            createdAtMs = attempt.createdAtMs,
                            score = attempt.score,
                            total = attempt.total,
                            percentage = attempt.percentage,
                        )
                    },
                )
            } ?: emptyList(),
        )
    }
}
