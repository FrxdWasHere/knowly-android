package io.github.frxdwashere.knowly.feature.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.core.model.AssessmentId
import io.github.frxdwashere.knowly.core.model.BlockChoiceQuestion
import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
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
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ModuleProgress
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.CheatSheetSummary
import io.github.frxdwashere.knowly.data.library.CourseSummary
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.ModuleSummary
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.data.library.SearchResult
import io.github.frxdwashere.knowly.data.library.StructuredLibraryState
import io.github.frxdwashere.knowly.data.library.StructuredSearchHit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Wave 3 click-every-button coverage for Reader: library tabs/search,
 * course detail (favourite/export/delete dialog/lesson/quiz rows),
 * lesson + module reading (bookmark, notes form, mark complete,
 * prev/next), cheat-sheet filter, assessment start/prev/next/submit
 * confirm/results/retake/leave dialog, and checkpoint Check-answer
 * for all nine question types plus block-choice. Export goes to a
 * fake share callback, never the system share sheet.
 */
class ReaderQaTest {

    @get:Rule
    val rule = createComposeRule()

    // -- fixtures -------------------------------------------------------

    private fun q(
        id: String,
        type: QuestionType,
        question: String,
        answer: String,
        options: List<String> = emptyList(),
        correctOptions: List<String> = emptyList(),
        items: List<String> = emptyList(),
        pairs: List<MatchPair> = emptyList(),
        blanks: List<String> = emptyList(),
        wordBank: List<String> = emptyList(),
    ) = Question(
        id = QuestionId(id), type = type, question = question, answer = answer,
        options = options, correctOptions = correctOptions, items = items,
        pairs = pairs, blanks = blanks, wordBank = wordBank,
        hint = "Think cells.", explanation = "Because biology.",
    )

    private fun mc() = q(
        "mc", QuestionType.MULTIPLE_CHOICE, "Pick Beta", "Beta",
        options = listOf("Alpha", "Beta", "Gamma"),
    )

    private fun course() = Course(
        id = CourseId("course-1"), title = "Biology Course", subject = "Science",
        labelIds = listOf("l1"),
        objectives = listOf("Name organelles"),
        modules = listOf(
            CourseModule(
                id = CourseModuleId("cm-1"), title = "Cells unit",
                lessons = listOf(
                    Lesson(
                        id = LessonId("lesson-1"), title = "Cell basics",
                        objectives = listOf("Label a cell"),
                        blocks = listOf(
                            ContentBlock(
                                id = BlockId("b1"), type = BlockType.MARKDOWN,
                                markdown = "Cells are the unit of life.",
                            ),
                            ContentBlock(
                                id = BlockId("b2"), type = BlockType.CHECKPOINT,
                                questionId = QuestionId("mc"),
                            ),
                        ),
                        questions = listOf(mc()),
                        linkedDeckIds = listOf(DeckId("deck-1")),
                    ),
                    Lesson(
                        id = LessonId("lesson-2"), title = "Cell energy",
                        blocks = listOf(
                            ContentBlock(
                                id = BlockId("b3"), type = BlockType.MARKDOWN,
                                markdown = "Mitochondria make ATP.",
                            ),
                        ),
                    ),
                ),
                quiz = Assessment(
                    id = AssessmentId("quiz-1"), title = "Cells quiz",
                    questions = listOf(
                        mc(),
                        q(
                            "tf", QuestionType.TRUE_FALSE,
                            "Sky is blue", "true",
                        ),
                    ),
                    passingScore = 50.0,
                ),
            ),
        ),
        finalExam = Assessment(
            id = AssessmentId("final-1"), title = "Final exam",
            questions = listOf(mc()), passingScore = 50.0,
        ),
        linkedDeckIds = listOf(DeckId("deck-1")),
    )

    private fun module() = StudyModule(
        id = ModuleId("module-1"), title = "Acids Module", subject = "Science",
        blocks = listOf(
            ContentBlock(
                id = BlockId("mb1"), type = BlockType.MARKDOWN,
                markdown = "Acids donate protons.",
            ),
            ContentBlock(
                id = BlockId("mb2"), type = BlockType.CHECKPOINT,
                questionId = QuestionId("mc"),
            ),
        ),
        questions = listOf(mc()),
        linkedDeckIds = listOf(DeckId("deck-1")),
    )

    private fun cheatSheet() = CheatSheet(
        id = CheatSheetId("sheet-1"), title = "Bio Cheat Sheet",
        subject = "Science",
        sections = listOf(
            CheatSection(
                id = CheatSectionId("s1"), title = "Cells",
                points = listOf(
                    CheatPoint(CheatPointId("p1"), "Mitochondria make ATP"),
                    CheatPoint(CheatPointId("p2"), "Nucleus stores DNA"),
                ),
            ),
            CheatSection(
                id = CheatSectionId("s2"), title = "Plants",
                points = listOf(
                    CheatPoint(CheatPointId("p3"), "Chlorophyll is green"),
                ),
            ),
        ),
    )

    private inner class FakeRepo : KnowlyRepository {
        var courseFavorite: Boolean? = null
        var deletedCourse = false
        var savedNotes: String? = null
        var checkpointAnswers = 0
        var assessmentResults = 0
        var lastAssessmentScore = -1.0
        var lastAssessmentTotal = -1.0
        var courseLabelIds: List<String>? = null
        var moduleLabelIds: List<String>? = null

        override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
            flowOf(LibraryState(profile, isDemo = false))
        override suspend fun ensureProfile(
            profile: AppProfile, demoSeedJson: String?,
        ) = Unit
        override suspend fun deck(profile: AppProfile, deckId: String): Deck? = null
        override fun observeDeck(
            profile: AppProfile, deckId: String,
        ): Flow<Deck?> = flowOf(null)
        override suspend fun reviewQueue(
            profile: AppProfile, nowMs: Long, newCap: Int,
        ): List<ReviewItem> = emptyList()
        override suspend fun search(
            profile: AppProfile, query: String,
        ): List<SearchResult> = emptyList()
        override suspend fun previewImport(
            profile: AppProfile, fileName: String, text: String,
        ): ImportPreview = ImportPreview(
            id = "p1", kind = ImportSourceKind.DECK_JSON, title = fileName,
        )
        override suspend fun confirmImport(previewId: String): ImportOutcome =
            ImportOutcome(success = true)
        override suspend fun cancelImport(previewId: String) = Unit
        override suspend fun exportBackup(
            profile: AppProfile,
        ): ExportPayload? = null
        override suspend fun exportDeck(
            profile: AppProfile, deckId: String,
        ): ExportPayload? = null
        override suspend fun commitAnswer(
            profile: AppProfile, deckId: String, answer: CommittedAnswer,
            updatedSrs: SrsCard?, nowMs: Long, todayKey: String,
            yesterdayKey: String,
        ): Progress = Progress()
        override suspend fun finishSession(
            profile: AppProfile, sessionId: String, mode: SessionMode,
            deckId: String?, summary: SessionSummary,
            startedAtMs: Long, endedAtMs: Long,
        ) = Unit
        override suspend fun setBookmarked(
            profile: AppProfile, deckId: String,
            questionId: QuestionId, bookmarked: Boolean,
        ) = Unit
        override suspend fun setSuspended(
            profile: AppProfile, deckId: String,
            questionId: QuestionId, suspended: Boolean,
        ) = Unit

        override fun observeStructuredLibrary(
            profile: AppProfile,
        ): Flow<StructuredLibraryState> = flowOf(
            StructuredLibraryState(
                courses = listOf(
                    CourseSummary(
                        id = CourseId("course-1"), title = "Biology Course",
                        subject = "Science", lessonCount = 2,
                        checkpointCount = 1, labelIds = listOf("l1"),
                    ),
                ),
                modules = listOf(
                    ModuleSummary(
                        id = ModuleId("module-1"), title = "Acids Module",
                        subject = "Science", blockCount = 2,
                        checkpointCount = 1,
                    ),
                ),
                cheatSheets = listOf(
                    CheatSheetSummary(
                        id = CheatSheetId("sheet-1"),
                        title = "Bio Cheat Sheet", subject = "Science",
                        sectionCount = 2, pointCount = 3,
                    ),
                ),
            ),
        )

        override suspend fun course(
            profile: AppProfile, courseId: CourseId,
        ): Course? = course()
        override suspend fun studyModule(
            profile: AppProfile, moduleId: ModuleId,
        ): StudyModule? = module()
        override suspend fun cheatSheet(
            profile: AppProfile, sheetId: CheatSheetId,
        ): CheatSheet? = cheatSheet()
        override suspend fun courseProgress(
            profile: AppProfile, courseId: CourseId,
        ): CourseProgress? = CourseProgress(courseId = courseId)
        override suspend fun moduleProgress(
            profile: AppProfile, moduleId: ModuleId,
        ): ModuleProgress? = ModuleProgress(moduleId = moduleId)
        override suspend fun saveCourseProgress(
            profile: AppProfile, progress: CourseProgress,
        ): Boolean {
            savedNotes = progress.lessons.values.firstOrNull()?.notes
            return true
        }
        override suspend fun saveModuleProgress(
            profile: AppProfile, progress: ModuleProgress,
        ): Boolean {
            savedNotes = progress.notes
            return true
        }
        override suspend fun recordCourseCheckpointAnswer(
            profile: AppProfile, courseId: CourseId, lessonId: LessonId,
            questionId: QuestionId, correct: Boolean,
            grade: io.github.frxdwashere.knowly.core.model.SrsGrade?,
        ): CourseProgress? {
            checkpointAnswers++
            return CourseProgress(courseId = courseId)
        }
        override suspend fun recordModuleCheckpointAnswer(
            profile: AppProfile, moduleId: ModuleId,
            questionId: QuestionId, correct: Boolean,
            grade: io.github.frxdwashere.knowly.core.model.SrsGrade?,
        ): ModuleProgress? {
            checkpointAnswers++
            return ModuleProgress(moduleId = moduleId)
        }
        override suspend fun preservedExamQuestions(
            profile: AppProfile, container: String?, containerId: String?,
        ): List<PreservedExamQuestion> =
            listOf(
                PreservedExamQuestion(
                    container = "assessment",
                    containerId = "quiz-1",
                    question = ExamQuestion(
                        id = "calc-1",
                        type = ExamQuestionType.COMPUTATION,
                        question = "6 x 12?",
                        answer = "72",
                        numeric = NumericAnswer(value = 72.0),
                        points = 2.0,
                    ),
                ),
                PreservedExamQuestion(
                    container = "assessment",
                    containerId = "quiz-1",
                    question = ExamQuestion(
                        id = "essay-1",
                        type = ExamQuestionType.ESSAY,
                        question = "Explain the powerhouse.",
                        answer = "Mitochondria make ATP.",
                        points = 2.0,
                    ),
                ),
                // Lesson pools: lesson-1 has one native
                // checkpoint plus these two; lesson-2 is
                // exam-grade only. Course-detail row counts
                // must span both pools (3 and 1).
                PreservedExamQuestion(
                    container = "lesson",
                    containerId = "lesson-1",
                    question = ExamQuestion(
                        id = "lesson-essay-1",
                        type = ExamQuestionType.ESSAY,
                        question = "Explain the cell.",
                        answer = "Unit of life.",
                        points = 2.0,
                    ),
                ),
                PreservedExamQuestion(
                    container = "lesson",
                    containerId = "lesson-1",
                    question = ExamQuestion(
                        id = "lesson-calc-1",
                        type = ExamQuestionType.COMPUTATION,
                        question = "2 x 3?",
                        answer = "6",
                        numeric = NumericAnswer(value = 6.0),
                        points = 1.0,
                    ),
                ),
                PreservedExamQuestion(
                    container = "lesson",
                    containerId = "lesson-2",
                    question = ExamQuestion(
                        id = "lesson-essay-2",
                        type = ExamQuestionType.ESSAY,
                        question = "Explain ATP.",
                        answer = "Energy currency.",
                        points = 2.0,
                    ),
                ),
            ).filter {
                (container == null || it.container == container) &&
                    (containerId == null ||
                        it.containerId == containerId)
            }

        override suspend fun recordAssessmentResult(
            profile: AppProfile, courseId: CourseId, assessmentId: String,
            score: Double, total: Double,
        ): CourseProgress? {
            assessmentResults++
            lastAssessmentScore = score
            lastAssessmentTotal = total
            return CourseProgress(courseId = courseId)
        }
        override suspend fun setCourseFavorite(
            profile: AppProfile, courseId: CourseId, favorite: Boolean,
        ): Boolean {
            courseFavorite = favorite
            return true
        }
        override suspend fun deleteCourse(
            profile: AppProfile, courseId: CourseId,
        ): Boolean {
            deletedCourse = true
            return true
        }
        override suspend fun exportCourse(
            profile: AppProfile, courseId: CourseId,
        ): ExportPayload? = ExportPayload(
            fileName = "biology-course.json", jsonText = "{}", deckCount = 0, questionCount = 0,
        )
        override suspend fun exportModule(
            profile: AppProfile, moduleId: ModuleId,
        ): ExportPayload? = ExportPayload(
            fileName = "acids-module.json", jsonText = "{}", deckCount = 0, questionCount = 0,
        )
        override suspend fun exportCheatSheet(
            profile: AppProfile, sheetId: CheatSheetId,
        ): ExportPayload? = ExportPayload(
            fileName = "bio-cheat-sheet.json", jsonText = "{}", deckCount = 0, questionCount = 0,
        )
        override suspend fun binderLabels(
            profile: AppProfile,
        ): List<BinderLabel> = listOf(
            BinderLabel("l1", "Term 1", "blue"),
            BinderLabel("l2", "Hard", "rose"),
        )
        override suspend fun setCourseLabelIds(
            profile: AppProfile, courseId: String,
            labelIds: List<String>,
        ): Boolean {
            courseLabelIds = labelIds
            return true
        }
        override suspend fun setModuleLabelIds(
            profile: AppProfile, moduleId: String,
            labelIds: List<String>,
        ): Boolean {
            moduleLabelIds = labelIds
            return true
        }
        override suspend fun searchStructured(
            profile: AppProfile, query: String,
        ): List<StructuredSearchHit> =
            if (query.contains("cell", ignoreCase = true)) {
                listOf(
                    StructuredSearchHit(
                        entityKind = "lesson", entityId = "course-1",
                        childId = "lesson-1", title = "Cell basics",
                        subtitle = "Biology Course",
                    ),
                )
            } else {
                emptyList()
            }
    }

    // -- helpers --------------------------------------------------------

    // -- robust semantics helpers --------------------------------------
    // Root cause of the Wave 3 dialog failures: the old helper scrolled
    // every scrollable searching for the target even when it was already
    // composed (e.g. inside a dialog, which is not in the underlying
    // Lazy list). That scrolled the list to its end, de-composing the
    // header/actions the next step needed, and clicks then landed on
    // scrim/keyboard coordinates or on a same-labelled node behind the
    // dialog. Rules now: never scroll when the target exists; prefer a
    // text-clickable node over a content-description one (dialog close
    // icons share the dismiss label); wait for async composition
    // (store/dialog) before asserting; fall back to the semantics
    // OnClick action (node, then parents) when touch injection cannot
    // reach the node.

    private fun targetExists(text: String, substring: Boolean = false): Boolean =
        rule.onAllNodes(hasText(text, substring = substring))
            .fetchSemanticsNodes().isNotEmpty() ||
            rule.onAllNodes(
                androidx.compose.ui.test.hasContentDescription(
                    text, substring = substring,
                ),
            ).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeContentTestRule.scrollToText(
        text: String,
        substring: Boolean = false,
    ): SemanticsNodeInteraction {
        if (!targetExists(text, substring)) {
            val matcher = hasText(text, substring = substring) or
                androidx.compose.ui.test.hasContentDescription(
                    text, substring = substring,
                )
            var index = 0
            while (index <
                onAllNodes(hasScrollAction()).fetchSemanticsNodes().size
            ) {
                // Skip small scrollables (text fields); only page-sized
                // containers can bring a Lazy item into composition.
                val node = onAllNodes(hasScrollAction())
                    .fetchSemanticsNodes()[index]
                if (node.boundsInRoot.height > 300f) {
                    runCatching {
                        onAllNodes(hasScrollAction())[index]
                            .performScrollToNode(matcher)
                    }
                    waitForIdle()
                    if (targetExists(text, substring)) break
                }
                index++
            }
        }
        if (!targetExists(text, substring)) {
            // Header controls (Back) scroll out of Lazy composition;
            // reset page-sized lists to the top and look again.
            var index = 0
            while (index <
                rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes().size
            ) {
                val node = rule.onAllNodes(hasScrollAction())
                    .fetchSemanticsNodes()[index]
                if (node.boundsInRoot.height > 300f) {
                    runCatching {
                        rule.onAllNodes(hasScrollAction())[index]
                            .performScrollToIndex(0)
                    }
                }
                index++
            }
            rule.waitForIdle()
        }
        val textClickable = onAllNodes(hasText(text, substring = substring) and hasClickAction())
        if (textClickable.fetchSemanticsNodes().isNotEmpty()) {
            return textClickable.onFirst()
        }
        val descClickable = onAllNodes(
            androidx.compose.ui.test.hasContentDescription(
                text, substring = substring,
            ) and hasClickAction(),
        )
        if (descClickable.fetchSemanticsNodes().isNotEmpty()) {
            return descClickable.onFirst()
        }
        val anyText = onAllNodes(hasText(text, substring = substring))
        return if (anyText.fetchSemanticsNodes().isNotEmpty()) {
            anyText.onFirst()
        } else {
            onNodeWithContentDescription(text, substring = substring)
        }
    }

    private fun clickNode(node: SemanticsNodeInteraction) {
        // Fail fast on a missing node: entering scroll/idle/touch
        // with no node burned ~10 minutes per test in CI d9fedb1
        // before throwing (StudySessionScreenTest guard).
        val exists = runCatching {
            rule.waitUntil(timeoutMillis = 5_000) {
                runCatching { node.fetchSemanticsNode() }.isSuccess
            }
        }.isSuccess
        if (!exists) node.fetchSemanticsNode() // throws with matcher
        runCatching { node.performScrollTo() }
        rule.waitForIdle()
        // A row scrolled to the viewport edge can have its centre
        // outside the window; touch injection then lands on whatever
        // is under that point (or nothing) without throwing. Fire
        // the semantics action directly in that case.
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val rootBounds = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        // Not just centre-outside: a node clipped by the viewport
        // edge can have its centre inside the root while the touch
        // point still lands on a dialog scrim / neighbouring row
        // (notebook dialog fix 69c8072). Fire the semantics action
        // for anything not fully visible.
        // Root bounds are not the viewport: a node clipped by its
        // scrollable ancestor (centre under a fixed page header /
        // bottom bar after scrolling) still sits inside the root,
        // so centre touch lands on the header and silently misses
        // (deck-detail favourite chip after the Index Edition
        // height shift). Centre outside any scrollable ancestor's
        // viewport -> semantics click instead.
        val clippedByScrollable = runCatching {
            val targetBounds = bounds ?: return@runCatching false
            val target = node.fetchSemanticsNode()
            val scrollables = rule
                .onAllNodes(androidx.compose.ui.test.hasScrollAction())
                .fetchSemanticsNodes()
                .associateBy { it.id }
            var ancestor = target.parent
            var clipped = false
            var hops = 0
            while (ancestor != null && !clipped && hops < 64) {
                hops++
                val viewport = scrollables[ancestor.id]?.boundsInRoot
                if (viewport != null) {
                    val centreX = (targetBounds.left + targetBounds.right) / 2f
                    val centreY = (targetBounds.top + targetBounds.bottom) / 2f
                    clipped = centreX < viewport.left - 1f ||
                        centreX > viewport.right + 1f ||
                        centreY < viewport.top - 1f ||
                        centreY > viewport.bottom + 1f
                }
                ancestor = ancestor.parent
            }
            clipped
        }.getOrDefault(false)
        val notFullyVisible = clippedByScrollable ||
            (bounds != null && rootBounds != null &&
            (bounds.left < rootBounds.left - 1f ||
                bounds.right > rootBounds.right + 1f ||
                bounds.top < rootBounds.top - 1f ||
                bounds.bottom > rootBounds.bottom + 1f))
        try {
            if (notFullyVisible) {
                throw AssertionError("not fully visible: $bounds")
            }
            node.performClick()
        } catch (e: AssertionError) {
            var current: SemanticsNodeInteraction? = node
            var fired = false
            // Cap the ancestor walk: onParent() never throws and
            // never returns null -- past the root it yields an empty
            // selector forever, so an uncapped walk spins infinitely
            // when no ancestor has OnClick (notebooks slider hang,
            // CI 51288345263). Stop at 32 hops or when the selector
            // no longer resolves to a node.
            var hops = 0
            while (current != null && !fired && hops < 32) {
                hops++
                if (runCatching { current!!.fetchSemanticsNode() }
                        .isFailure
                ) break
                fired = runCatching {
                    current!!.performSemanticsAction(
                        androidx.compose.ui.semantics.SemanticsActions.OnClick,
                    )
                }.isSuccess
                current = if (fired) {
                    null
                } else {
                    runCatching { current!!.onParent() }.getOrNull()
                }
            }
            if (!fired) throw e
        }
        rule.waitForIdle()
    }

    private fun click(text: String) {
        var node = rule.scrollToText(text)
        if (!targetExists(text)) {
            // Async composition (dialog/store) may lag the click that
            // triggered it; wait, then search once more.
            runCatching {
                rule.waitUntil(timeoutMillis = 5_000) { targetExists(text) }
            }
            node = rule.scrollToText(text)
        }
        clickNode(node)
    }

    private fun assertShown(text: String, substring: Boolean = false) {
        rule.scrollToText(text, substring)
        if (!targetExists(text, substring)) {
            runCatching {
                rule.waitUntil(timeoutMillis = 5_000) {
                    targetExists(text, substring)
                }
            }
            rule.scrollToText(text, substring)
        }
        rule.onAllNodes(hasText(text, substring = substring))
            .onFirst().assertExists()
    }

    private fun clickDesc(desc: String) {
        // Icon buttons may still be sliding in / below the fold when
        // their label first composes; wait + scroll + semantics
        // fallback instead of a bare touch injection.
        runCatching {
            rule.waitUntil(timeoutMillis = 5_000) { targetExists(desc) }
        }
        clickNode(rule.scrollToText(desc))
    }

    private fun clickTag(tag: String) {
        // A bare onNodeWithTag click assumes the node is composed.
        // The label filter row and the course-detail picker chip sit
        // in Lazy items near the top; waitShown() scroll-searching
        // for content further down ("Acids Module", "Cells unit")
        // de-composes them, so the bare click found no node at all
        // (CI 51379136388: library_labelFilterNarrows...,
        // courseDetail_labelPickerToggles; the module picker, still
        // composed near the top, passed). Scroll the page-sized
        // lists back to the top / to the tagged node, wait for the
        // async binder-label load, then click via clickNode.
        fun exists(): Boolean =
            rule.onAllNodes(hasTestTag(tag))
                .fetchSemanticsNodes().isNotEmpty()
        fun scrollLists(toNode: Boolean) {
            var index = 0
            while (index <
                rule.onAllNodes(hasScrollAction())
                    .fetchSemanticsNodes().size
            ) {
                val node = rule.onAllNodes(hasScrollAction())
                    .fetchSemanticsNodes()[index]
                if (node.boundsInRoot.height > 300f) {
                    runCatching {
                        val list =
                            rule.onAllNodes(hasScrollAction())[index]
                        if (toNode) {
                            list.performScrollToNode(hasTestTag(tag))
                        } else {
                            list.performScrollToIndex(0)
                        }
                    }
                    rule.waitForIdle()
                    if (exists()) return
                }
                index++
            }
        }
        if (!exists()) scrollLists(toNode = false)
        if (!exists()) {
            runCatching {
                rule.waitUntil(timeoutMillis = 5_000) { exists() }
            }
        }
        if (!exists()) scrollLists(toNode = true)
        clickNode(rule.onNodeWithTag(tag))
    }

    private fun waitShown(text: String, substring: Boolean = false) {
        // Scroll-search first: a Lazy item below the fold is not
        // composed, so waiting without scrolling times out even
        // though the content loaded (CI 51273882536:
        // library_tabsSearchClearAndRowNavigation, "Bio Cheat
        // Sheet" never composed within 10s after the spacious
        // redesign pushed the course grid down). Then wait for
        // async composition and scroll-search again via
        // assertShown.
        if (!targetExists(text, substring)) {
            rule.scrollToText(text, substring)
        }
        if (!targetExists(text, substring)) {
            runCatching {
                rule.waitUntil(timeoutMillis = 15_000) {
                    targetExists(text, substring)
                }
            }
        }
        assertShown(text, substring)
    }

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    private fun setRoot(
        repo: FakeRepo = FakeRepo(),
        initial: ReaderDestination = ReaderDestination.Library,
        dark: Boolean = false,
        potato: Boolean = false,
        fontScale: Float = 1f,
        onExit: () -> Unit = {},
        onOpenDeck: (String) -> Unit = {},
        onShareExport: (ExportPayload) -> Unit = {},
    ): FakeRepo {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
            ) {
                KnowlyTheme(darkTheme = dark, potato = potato) {
                    ReaderRoot(
                        repository = repo,
                        profile = AppProfile.LOCAL,
                        onExit = onExit,
                        onOpenDeck = onOpenDeck,
                        onShareExport = onShareExport,
                        initialDestination = initial,
                    )
                }
            }
        }
        rule.waitForIdle()
        return repo
    }

    // -- library / course -------------------------------------------------

    @Test
    fun library_tabsSearchClearAndRowNavigation() {
        setRoot()
        waitShown("Biology Course")
        // All tab shows courses grid + modules + cheat sheets sections.
        waitShown("Acids Module")
        waitShown("Bio Cheat Sheet")
        click("Reading")
        click("Saved")
        click("All")
        waitShown("Biology Course")
        // Search form: hit row, then clear, then no-results.
        // Scroll the field back into composition first: the
        // cheat-sheet check above left the list at the bottom.
        rule.scrollToText("Search reading material")
        rule.onNode(hasSetTextAction()).performTextInput("cell")
        waitShown("Cell basics")
        clickDesc("Clear search")
        rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("zzzz")
        waitShown("No matches")
        clickDesc("Clear search")
        waitShown("Biology Course")
        // Row opens course detail; Back returns to the library.
        click("Biology Course")
        waitShown("Cells unit")
        click("Back")
        waitShown("Biology Course")
    }

    @Test
    fun courseDetail_favouriteExportDeleteDialogLessonAndQuizRows() {
        var shared = ""
        var openedDeck = ""
        val repo = setRoot(
            initial = ReaderDestination.CourseDetail("course-1"),
            onOpenDeck = { openedDeck = it },
            onShareExport = { shared = it.fileName },
        )
        waitShown("Biology Course")
        // Module heading proves the detail body (actions row) loaded,
        // not just the scaffold title.
        waitShown("Cells unit")
        // Lesson-row checkpoint counts span the preserved pool:
        // lesson-1 = 1 native + 2 exam-grade, lesson-2 is
        // exam-grade only and still shows its count; the quiz
        // row counts 2 native + 2 exam-grade.
        assertShown("3 checkpoints", substring = true)
        assertShown("1 checkpoint", substring = true)
        assertShown("4 questions", substring = true)
        clickDesc("Add to favourites")
        rule.waitUntil(timeoutMillis = 5_000) { repo.courseFavorite == true }
        click("Export")
        rule.waitUntil(timeoutMillis = 5_000) { shared.isNotEmpty() }
        assertEquals("biology-course.json", shared)
        // Delete dialog: cancel keeps the course.
        clickDesc("Delete")
        waitShown("Delete “Biology Course”?", substring = true)
        click("Cancel")
        assertEquals(false, repo.deletedCourse)
        // Linked deck row leaves the reader via the host hook.
        click("Open deck · deck-1")
        assertEquals("deck-1", openedDeck)
        // Lesson row -> lesson reader -> Back.
        click("Cell basics")
        waitShown("Cells are the unit of life.", substring = true)
        click("Back")
        waitShown("Cells unit")
    }

    @Test
    fun lesson_checkpointBookmarkNotesMarkCompleteNextPrevious() {
        val repo = setRoot(
            initial = ReaderDestination.Lesson("course-1", "lesson-1"),
        )
        waitShown("Cell basics")
        // Checkpoint Check-answer inside the lesson.
        click("Beta")
        click("Check answer")
        waitShown("Correct")
        rule.waitUntil(timeoutMillis = 5_000) { repo.checkpointAnswers >= 1 }
        click("Try again")
        // Bookmark toggle on a block.
        clickNode(
            rule.onAllNodes(
                androidx.compose.ui.test.hasContentDescription("Bookmark this block"),
            ).onFirst(),
        )
        // Notes form + save. Compose the notes item first: it is
        // below the fold and no text field exists until scrolled to.
        assertShown("Save notes")
        val notes = rule.onAllNodes(hasSetTextAction())
        notes[notes.fetchSemanticsNodes().lastIndex]
            .performTextInput("Review ATP")
        rule.waitForIdle()
        click("Save notes")
        // Mark complete + next/previous lesson.
        click("Mark complete")
        click("Next lesson")
        waitShown("Cell energy")
        click("Previous lesson")
        waitShown("Cell basics")
    }

    @Test
    fun moduleReader_checkpointNotesAndBack() {
        var exited = false
        setRoot(
            initial = ReaderDestination.Module("module-1"),
            onExit = { exited = true },
        )
        waitShown("Acids Module")
        click("Beta")
        click("Check answer")
        waitShown("Correct")
        assertShown("Save notes")
        val notes = rule.onAllNodes(hasSetTextAction())
        notes[notes.fetchSemanticsNodes().lastIndex]
            .performTextInput("pH scale")
        rule.waitForIdle()
        click("Save notes")
        click("Back")
        waitShown("Biology Course")
        assertEquals(false, exited)
    }

    @Test
    fun cheatSheet_filterFormAndExportDeleteDialog() {
        var shared = ""
        setRoot(
            initial = ReaderDestination.CheatSheet("sheet-1"),
            onShareExport = { shared = it.fileName },
        )
        waitShown("Bio Cheat Sheet")
        assertShown("Mitochondria make ATP")
        rule.onNode(hasSetTextAction()).performTextInput("chlorophyll")
        waitShown("Chlorophyll is green")
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("zzzz")
        waitShown("No sections or points match your filter.")
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.waitForIdle()
        click("Export")
        rule.waitUntil(timeoutMillis = 5_000) { shared.isNotEmpty() }
        clickDesc("Delete")
        waitShown("Delete", substring = true)
        click("Cancel")
    }

    // -- assessment -------------------------------------------------------

    @Test
    fun assessment_startPrevNextSubmitConfirmResultsRetake() {
        val repo = setRoot(
            initial = ReaderDestination.Assessment("course-1", "quiz-1"),
        )
        waitShown("Cells quiz")
        click("Start")
        // 2 regular + 2 preserved exam-grade sat directly.
        waitShown("Question 1 of 4")
        click("Beta")
        click("Next")
        waitShown("Question 2 of 4")
        click("Previous")
        waitShown("Question 1 of 4")
        click("Next")
        click("True")
        click("Next")
        waitShown("Question 3 of 4")
        waitShown("6 x 12?")
        rule.onNode(hasSetTextAction()).performTextInput("72")
        click("Next")
        waitShown("Question 4 of 4")
        rule.onNode(hasSetTextAction())
            .performTextInput("Mitochondria make ATP.")
        click("Submit")
        // Essay is self-marked after submit, before saving.
        waitShown("Mark your written answers")
        click("Partly")
        click("Finish grading")
        // 1 + 1 + 2 (computation) + 1 (half essay) = 5 of 6 marks.
        waitShown("You scored 5 of 6 marks", substring = true)
        waitShown("Passed")
        rule.waitUntil(timeoutMillis = 5_000) { repo.assessmentResults >= 1 }
        assertEquals(5.0, repo.lastAssessmentScore, 0.001)
        assertEquals(6.0, repo.lastAssessmentTotal, 0.001)
        click("Retake")
        // Retake restarts answering immediately (viewModel.start),
        // it does not return to the intro Start screen.
        waitShown("Question 1 of 4")
    }

    @Test
    fun assessment_leaveDialog_cancelStaysConfirmLeaves() {
        setRoot(initial = ReaderDestination.Assessment("course-1", "quiz-1"))
        waitShown("Cells quiz")
        click("Start")
        waitShown("Question 1 of 4")
        click("Back")
        waitShown("Leave this assessment?")
        click("Cancel")
        waitShown("Question 1 of 4")
        click("Back")
        waitShown("Leave this assessment?")
        click("Leave")
        rule.waitForIdle()
        waitShown("Biology Course")
    }

    // -- checkpoint Check: all nine types ---------------------------------

    private fun setCheckpoint(question: Question) {
        rule.setContent {
            KnowlyTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CheckpointQuestionView(
                        question = question, seed = 7, onAnswered = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun checkCorrect() {
        click("Check answer")
        assertShown("Correct")
    }

    @Test
    fun checkpoint_multipleChoice_hintCheckTryAgain() {
        setCheckpoint(mc())
        rule.scrollToText("Check answer").assertIsNotEnabled()
        click("Show hint")
        assertShown("Think cells.", substring = true)
        click("Beta")
        checkCorrect()
        click("Try again")
        click("Alpha")
        click("Check answer")
        assertShown("Not quite")
    }

    @Test
    fun checkpoint_multipleSelect_check() {
        setCheckpoint(
            q(
                "ms", QuestionType.MULTIPLE_SELECT, "Pick colours", "",
                options = listOf("Red", "Blue", "Green"),
                correctOptions = listOf("Red", "Green"),
            ),
        )
        click("Red")
        click("Green")
        checkCorrect()
    }

    @Test
    fun checkpoint_trueFalse_check() {
        setCheckpoint(q("tf", QuestionType.TRUE_FALSE, "Sky is blue", "true"))
        click("True")
        checkCorrect()
    }

    @Test
    fun checkpoint_fillBlank_check() {
        setCheckpoint(q("fill", QuestionType.FILL_BLANK, "Capital", "Paris"))
        rule.onNode(hasSetTextAction()).performTextInput("Paris")
        rule.waitForIdle()
        checkCorrect()
    }

    @Test
    fun checkpoint_shortAnswer_check() {
        setCheckpoint(
            q("short", QuestionType.SHORT_ANSWER, "Plant process", "Photosynthesis"),
        )
        rule.onNode(hasSetTextAction()).performTextInput("Photosynthesis")
        rule.waitForIdle()
        checkCorrect()
    }

    @Test
    fun checkpoint_flashcard_showKnewCheck() {
        setCheckpoint(
            q("flash", QuestionType.FLASHCARD, "ATP maker", "Mitochondrion"),
        )
        click("Show answer")
        assertShown("Mitochondrion")
        click("I knew it")
        checkCorrect()
    }

    @Test
    fun checkpoint_matching_check() {
        setCheckpoint(
            q(
                "match", QuestionType.MATCHING, "Match animals", "",
                pairs = listOf(MatchPair("Cat", "Meow"), MatchPair("Dog", "Bark")),
            ),
        )
        // Lefts are shuffled (guaranteed not authored order), so row
        // order is Dog then Cat here; assuming Cat first inverts both
        // pairs. Read the presented row order from the row headings
        // and tap each right chip in its own row.
        val headings = rule.onAllNodesWithText("Match for", substring = true)
            .fetchSemanticsNodes()
            .map { node ->
                node.config[
                    androidx.compose.ui.semantics.SemanticsProperties.Text
                ].joinToString("") { it.text }
            }
        assertEquals(2, headings.size)
        listOf("Cat" to "Meow", "Dog" to "Bark").forEach { (left, right) ->
            val row = headings.indexOfFirst { it.contains(left) }
            assertTrue("headings=$headings", row >= 0)
            val chips = rule.onAllNodesWithText(right)
            clickNode(chips[row])
        }
        checkCorrect()
    }

    @Test
    fun checkpoint_ordering_moveButtonsCheck() {
        setCheckpoint(
            q(
                "order", QuestionType.ORDERING, "Order steps", "",
                items = listOf("First", "Second"),
            ),
        )
        // Presented order is a derangement of two: move First up.
        clickDesc("Move “First” up")
        checkCorrect()
    }

    @Test
    fun checkpoint_wordBank_fillClearCheck() {
        setCheckpoint(
            q(
                "bank", QuestionType.WORD_BANK, "Fill sentence", "",
                blanks = listOf("Sun", "Moon"), wordBank = listOf("Star"),
            ),
        )
        click("Star")
        // Tap the filled blank to clear it, then fill correctly.
        clickDesc("Blank 1: Star. Tap to clear.")
        click("Sun")
        click("Moon")
        checkCorrect()
    }

    @Test
    fun blockChoice_checkAndTryAgain() {
        rule.setContent {
            KnowlyTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BlockChoiceQuestionView(
                        question = BlockChoiceQuestion(
                            question = "Best organelle?",
                            options = listOf("Nucleus", "Mitochondrion"),
                            answer = "Mitochondrion",
                            explanation = "ATP.",
                        ),
                    )
                }
            }
        }
        click("Mitochondrion")
        click("Check answer")
        assertShown("Correct")
        click("Try again")
    }


    @Test
    fun library_labelFilterNarrowsCoursesModulesAndSheets() {
        setRoot()
        waitShown("Biology Course")
        waitShown("Acids Module")
        // Course carries l1; module and cheat sheet do not.
        clickTag("reader-labels-filter-l1")
        rule.waitForIdle()
        waitShown("Biology Course")
        rule.onNodeWithText("Acids Module").assertDoesNotExist()
        rule.onNodeWithText("Bio Cheat Sheet").assertDoesNotExist()
        clickTag("reader-labels-filter-all")
        rule.waitForIdle()
        waitShown("Acids Module")
    }

    @Test
    fun courseDetail_labelPickerToggles() {
        val repo = setRoot(
            initial = ReaderDestination.CourseDetail("course-1"),
        )
        waitShown("Cells unit")
        clickTag("course-labels-picker")
        rule.waitForIdle()
        waitShown("Binder labels")
        clickTag("labels-pick-l2")
        rule.waitForIdle()
        assertEquals(listOf("l1", "l2"), repo.courseLabelIds)
        click("Done")
    }

    @Test
    fun moduleReader_labelPickerToggles() {
        val repo = setRoot(
            initial = ReaderDestination.Module("module-1"),
        )
        waitShown("Acids donate protons.")
        clickTag("module-labels-picker")
        rule.waitForIdle()
        waitShown("Binder labels")
        clickTag("labels-pick-l1")
        rule.waitForIdle()
        assertEquals(listOf("l1"), repo.moduleLabelIds)
        click("Done")
    }

    @Test
    fun library_darkPotato200Percent_composesAndCaptures() {
        setRoot(dark = true, potato = true, fontScale = 2f)
        waitShown("Biology Course")
        captureNonBlank()
    }

    /**
     * Separate single-variant captures for the pending baseline
     * frames reader-dark / reader-potato / reader-200pct
     * (PENDING_VARIANT_FRAMES in scripts/qa/
     * check_variant_coverage.py): the combined test above cannot
     * prove any one variant, because dark+Potato+200% together
     * mask a broken single variant. Filipino is not captured
     * here: Reader copy is string resources, and swapping
     * LocalContext for a Filipino configuration context in a
     * fixture would hide the activity owners MainActivity
     * carries across explicitly; reader-filipino comes from the
     * real-app crawl's language switch instead.
     */
    @Test
    fun library_separateDarkPotato200Percent_capturesEach() {
        var variant by mutableStateOf("dark")
        val repo = FakeRepo()
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density.density,
                    fontScale = if (variant == "200pct") 2f else 1f,
                ),
            ) {
                KnowlyTheme(
                    darkTheme = variant == "dark",
                    potato = variant == "potato",
                    reducedMotion = true,
                ) {
                    ReaderRoot(
                        repository = repo,
                        profile = AppProfile.LOCAL,
                        onExit = {},
                        onOpenDeck = {},
                        onShareExport = {},
                        initialDestination =
                            ReaderDestination.Library,
                    )
                }
            }
        }
        waitShown("Biology Course")
        val darkColors = captureVariantColors()
        rule.runOnIdle { variant = "potato" }
        waitShown("Biology Course")
        val potatoColors = captureVariantColors()
        assertTrue(
            "dark and Potato captures are identical",
            darkColors != potatoColors,
        )
        rule.runOnIdle { variant = "200pct" }
        waitShown("Biology Course")
        captureVariantColors()
    }

    /**
     * Sampled colours of the current capture: proves the frame is
     * not blank (>= 4 distinct colours, as in
     * OnboardingScreensTest) and lets a variant test prove dark
     * and Potato actually rendered differently instead of
     * trusting the theme flags it passed in.
     */
    @OptIn(ExperimentalTestApi::class)
    private fun captureVariantColors(): Set<Int> {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val colors = mutableSetOf<Int>()
        val stepX = maxOf(1, bitmap.width / 64)
        val stepY = maxOf(1, bitmap.height / 64)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                colors += bitmap.getPixel(x, y)
                x += stepX
            }
            y += stepY
        }
        assertTrue(
            "variant capture looks blank: only ${colors.size} " +
                "distinct sampled colour(s)",
            colors.size >= 4,
        )
        return colors
    }
}
