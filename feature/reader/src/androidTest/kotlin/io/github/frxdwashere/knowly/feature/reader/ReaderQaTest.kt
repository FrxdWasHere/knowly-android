package io.github.frxdwashere.knowly.feature.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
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
                        checkpointCount = 1,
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
        ): ModuleProgress? {
            checkpointAnswers++
            return ModuleProgress(moduleId = moduleId)
        }
        override suspend fun recordAssessmentResult(
            profile: AppProfile, courseId: CourseId, assessmentId: String,
            score: Int, total: Int,
        ): CourseProgress? {
            assessmentResults++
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

    private fun ComposeContentTestRule.scrollToText(
        text: String,
        substring: Boolean = false,
    ): SemanticsNodeInteraction {
        val scrollables = onAllNodes(hasScrollAction())
        for (index in scrollables.fetchSemanticsNodes().indices) {
            runCatching {
                scrollables[index]
                    .performScrollToNode(hasText(text, substring = substring))
            }
            if (onAllNodes(hasText(text, substring = substring))
                    .fetchSemanticsNodes().isNotEmpty()
            ) break
        }
        val clickable = onAllNodes(hasText(text, substring = substring) and hasClickAction())
        return if (clickable.fetchSemanticsNodes().isNotEmpty()) {
            clickable.onFirst()
        } else {
            onNodeWithText(text, substring = substring)
        }
    }

    private fun click(text: String) {
        rule.scrollToText(text)
        // Header controls (Back) scroll out of Lazy composition;
        // reset lists to the top and look again.
        if (rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() &&
            rule.onAllNodes(
                androidx.compose.ui.test.hasContentDescription(text),
            ).fetchSemanticsNodes().isEmpty()
        ) {
            val scrollables = rule.onAllNodes(hasScrollAction())
            for (index in scrollables.fetchSemanticsNodes().indices) {
                runCatching {
                    scrollables[index]
                        .performScrollToIndex(0)
                }
            }
            rule.waitForIdle()
        }
        val exact = rule.onAllNodes(
            hasClickAction() and (
                hasText(text) or
                    androidx.compose.ui.test.hasContentDescription(text)
                ),
        )
        val node = when {
            exact.fetchSemanticsNodes().isNotEmpty() -> exact.onFirst()
            rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() ->
                rule.onAllNodes(hasText(text)).onFirst()
            else -> rule.onNodeWithContentDescription(text)
        }
        runCatching { node.performScrollTo() }
        try {
            node.performClick()
        } catch (e: AssertionError) {
            node.performSemanticsAction(
                androidx.compose.ui.semantics.SemanticsActions.OnClick,
            )
        }
        rule.waitForIdle()
    }

    private fun clickDesc(desc: String) {
        rule.onNodeWithContentDescription(desc).performClick()
        rule.waitForIdle()
    }

    private fun assertShown(text: String, substring: Boolean = false) {
        rule.scrollToText(text, substring)
        rule.onAllNodes(hasText(text, substring = substring)).onFirst().assertExists()
    }

    private fun waitShown(text: String, substring: Boolean = false) {
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodesWithText(text, substring = substring)
                .fetchSemanticsNodes().isNotEmpty()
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
        rule.scrollToText("Open deck", substring = true).performClick()
        rule.waitForIdle()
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
        rule.onAllNodes(
            androidx.compose.ui.test.hasContentDescription("Bookmark this block"),
        ).onFirst().performScrollTo().performClick()
        rule.waitForIdle()
        // Notes form + save.
        val notes = rule.onAllNodes(hasSetTextAction())
        notes[notes.fetchSemanticsNodes().lastIndex]
            .performScrollTo().performTextInput("Review ATP")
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
        val notes = rule.onAllNodes(hasSetTextAction())
        notes[notes.fetchSemanticsNodes().lastIndex]
            .performScrollTo().performTextInput("pH scale")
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
        waitShown("Question 1 of 2")
        click("Beta")
        click("Next")
        waitShown("Question 2 of 2")
        click("Previous")
        waitShown("Question 1 of 2")
        click("Next")
        // Submit with Q2 unanswered -> confirm dialog -> submit.
        click("Submit")
        waitShown("Submit your answers?")
        click("Cancel")
        click("True")
        click("Submit")
        waitShown("You scored 2 of 2", substring = true)
        waitShown("Passed")
        rule.waitUntil(timeoutMillis = 5_000) { repo.assessmentResults >= 1 }
        click("Retake")
        waitShown("Start")
    }

    @Test
    fun assessment_leaveDialog_cancelStaysConfirmLeaves() {
        setRoot(initial = ReaderDestination.Assessment("course-1", "quiz-1"))
        waitShown("Cells quiz")
        click("Start")
        waitShown("Question 1 of 2")
        click("Back")
        waitShown("Leave this assessment?")
        click("Cancel")
        waitShown("Question 1 of 2")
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
        // Rights repeat per left row: first Meow = Cat row,
        // second Bark = Dog row.
        rule.onAllNodesWithText("Meow").onFirst().performScrollTo().performClick()
        val barks = rule.onAllNodesWithText("Bark")
        barks[barks.fetchSemanticsNodes().lastIndex]
            .performScrollTo().performClick()
        rule.waitForIdle()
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
    fun library_darkPotato200Percent_composesAndCaptures() {
        setRoot(dark = true, potato = true, fontScale = 2f)
        waitShown("Biology Course")
        captureNonBlank()
    }
}
