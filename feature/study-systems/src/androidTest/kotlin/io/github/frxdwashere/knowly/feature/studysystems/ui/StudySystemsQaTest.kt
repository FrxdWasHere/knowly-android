package io.github.frxdwashere.knowly.feature.studysystems.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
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
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.feature.studysystems.AchievementState
import io.github.frxdwashere.knowly.feature.studysystems.ExamGradeCardRef
import io.github.frxdwashere.knowly.feature.studysystems.LearningPath
import io.github.frxdwashere.knowly.feature.studysystems.PathNode
import io.github.frxdwashere.knowly.feature.studysystems.PathNodeState
import io.github.frxdwashere.knowly.feature.studysystems.SittingConfig
import io.github.frxdwashere.knowly.feature.studysystems.SittingMode
import io.github.frxdwashere.knowly.feature.studysystems.SittingPhase
import io.github.frxdwashere.knowly.feature.studysystems.StudyLibrary
import io.github.frxdwashere.knowly.feature.studysystems.StudyStrings
import io.github.frxdwashere.knowly.feature.studysystems.answerCurrent
import io.github.frxdwashere.knowly.feature.studysystems.answerDrill
import io.github.frxdwashere.knowly.feature.studysystems.finishDrillEarly
import io.github.frxdwashere.knowly.feature.studysystems.goToDrill
import io.github.frxdwashere.knowly.feature.studysystems.recordDrillDraft
import io.github.frxdwashere.knowly.feature.studysystems.submitDrillExam
import io.github.frxdwashere.knowly.feature.studysystems.toggleDrillFlag
import io.github.frxdwashere.knowly.feature.studysystems.nextDrill
import io.github.frxdwashere.knowly.feature.studysystems.questionBankEntries
import io.github.frxdwashere.knowly.feature.studysystems.selfMarkDrill
import io.github.frxdwashere.knowly.feature.studysystems.startDrillSitting
import io.github.frxdwashere.knowly.feature.studysystems.evaluateAchievements
import io.github.frxdwashere.knowly.feature.studysystems.finishEarly
import io.github.frxdwashere.knowly.feature.studysystems.resumeFromBreak
import io.github.frxdwashere.knowly.feature.studysystems.goTo
import io.github.frxdwashere.knowly.feature.studysystems.libraryStats
import io.github.frxdwashere.knowly.feature.studysystems.next
import io.github.frxdwashere.knowly.feature.studysystems.recordDraft
import io.github.frxdwashere.knowly.feature.studysystems.skipCurrent
import io.github.frxdwashere.knowly.feature.studysystems.startSitting
import io.github.frxdwashere.knowly.feature.studysystems.submitExam
import io.github.frxdwashere.knowly.feature.studysystems.toggleFlag
import io.github.frxdwashere.knowly.feature.studysystems.toStudyCards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Wave 3 click-every-button coverage for study systems: hub (all 13
 * surfaces), every list screen + its chips/search/row actions, and the
 * sitting Check path for all nine question types in a non-exam mode,
 * plus exam flag/jump/prev/next/submit/results, skip, finish-early,
 * break and empty states. Back navigation is shell-owned (Wave2BackBar
 * in :app) and is driven by the CI real-app crawl, not here.
 */
class StudySystemsQaTest {

    @get:Rule
    val rule = createComposeRule()

    private val now = 1_700_000_000_000L
    private val en = StudyStrings.EN

    // -- fixtures -------------------------------------------------------

    private fun q(
        id: String,
        type: QuestionType,
        question: String = "Question $id?",
        answer: String = "Answer $id",
        options: List<String> = emptyList(),
        correctOptions: List<String> = emptyList(),
        items: List<String> = emptyList(),
        pairs: List<MatchPair> = emptyList(),
        blanks: List<String> = emptyList(),
        wordBank: List<String> = emptyList(),
        concept: String? = "Cells",
        tags: List<String> = listOf("bio"),
    ) = Question(
        id = QuestionId(id), type = type, question = question, answer = answer,
        options = options, correctOptions = correctOptions, items = items,
        pairs = pairs, blanks = blanks, wordBank = wordBank,
        concept = concept, tags = tags, explanation = "Because $id.",
    )

    private fun allTypeQuestions() = listOf(
        q("mc", QuestionType.MULTIPLE_CHOICE, "Pick Beta", "Beta",
            options = listOf("Alpha", "Beta", "Gamma")),
        q("ms", QuestionType.MULTIPLE_SELECT, "Pick colours", "",
            options = listOf("Red", "Blue", "Green"),
            correctOptions = listOf("Red", "Green")),
        q("tf", QuestionType.TRUE_FALSE, "Sky is blue", "true"),
        q("fill", QuestionType.FILL_BLANK, "Capital of France", "Paris"),
        q("short", QuestionType.SHORT_ANSWER, "Plant process", "Photosynthesis"),
        q("flash", QuestionType.FLASHCARD, "ATP maker", "Mitochondrion"),
        q("match", QuestionType.MATCHING, "Match animals", "",
            pairs = listOf(MatchPair("Cat", "Meow"), MatchPair("Dog", "Bark"))),
        q("order", QuestionType.ORDERING, "Order steps", "",
            items = listOf("First", "Second", "Third")),
        q("bank", QuestionType.WORD_BANK, "Fill sentence", "",
            blanks = listOf("Sun", "Moon"), wordBank = listOf("Star")),
    )

    private fun library(): StudyLibrary {
        val questions = allTypeQuestions()
        val deck = Deck(
            id = DeckId("bio"), title = "Cell Biology", subject = "Science",
            tags = listOf("bio"), questions = questions,
            bookmarks = setOf(QuestionId("mc")),
            suspended = setOf(QuestionId("tf")),
            masteredIds = setOf(QuestionId("short")),
            srs = mapOf(
                QuestionId("mc") to SrsCard(
                    ease = 1.8, reps = 6, lapses = 5, dueMs = 0L, streak = 0,
                ),
                QuestionId("ms") to SrsCard(
                    ease = 2.0, reps = 4, lapses = 1, dueMs = 0L, streak = 1,
                ),
            ),
        )
        return StudyLibrary(
            decks = listOf(deck),
            progress = Progress(
                xp = 500, lifetimeXp = 500, totalAnswered = 100,
                totalCorrect = 60, streak = 8, longestStreak = 12,
                conceptStats = mapOf(
                    "Cells" to ConceptStat(correct = 2, total = 10),
                    "Atoms" to ConceptStat(correct = 9, total = 10),
                ),
            ),
        )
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
        // A row scrolled to the viewport edge, or clipped by it, can
        // have touch injection land on a dialog scrim / neighbouring
        // row without throwing (notebook dialog fix 69c8072). Fire
        // the semantics action directly for anything not fully
        // visible, walking to parents for merged rows.
        val bounds = runCatching {
            node.fetchSemanticsNode().boundsInRoot
        }.getOrNull()
        val rootBounds = runCatching {
            rule.onRoot().fetchSemanticsNode().boundsInRoot
        }.getOrNull()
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
        clickNode(node)
    }

    private fun assertShown(text: String) {
        rule.scrollToText(text)
        rule.onAllNodes(hasText(text)).onFirst().assertExists()
    }

    private fun assertAbsent(text: String) {
        assertTrue(
            "expected '$text' to be absent",
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty(),
        )
    }

    // -- hub ------------------------------------------------------------

    @Test
    fun hub_everySurfaceCard_opensItsSurface() {
        val opened = mutableListOf<StudySurface>()
        rule.setContent {
            KnowlyTheme {
                StudySystemsHub(library(), en, now, onOpen = { opened += it })
            }
        }
        assertShown("Study systems")
        val cards = listOf(
            "Exam sitting" to StudySurface.EXAM,
            "Cram" to StudySurface.CRAM,
            "Arena" to StudySurface.ARENA,
            "Focus" to StudySurface.FOCUS,
            "Repair queue" to StudySurface.REPAIR,
            "Leeches" to StudySurface.LEECHES,
            "Weak spots" to StudySurface.WEAK_SPOTS,
            "Learning path" to StudySurface.LEARNING_PATH,
            "Tag explorer" to StudySurface.TAGS,
            "Question bank" to StudySurface.QUESTION_BANK,
            "Card browser" to StudySurface.CARD_BROWSER,
            "Achievements" to StudySurface.ACHIEVEMENTS,
            "Stats" to StudySurface.STATS,
        )
        cards.forEach { (label, _) -> click(label) }
        assertEquals(cards.map { it.second }, opened)
    }

    @Test
    fun hub_emptyLibrary_showsEmptyStateAndNoCards() {
        rule.setContent {
            KnowlyTheme {
                StudySystemsHub(
                    StudyLibrary(emptyList(), Progress()), en, now, onOpen = {},
                )
            }
        }
        assertShown("No decks yet")
        assertAbsent("Exam sitting")
    }

    @Test
    fun hub_filipinoDarkPotato200Percent_composesAndCaptures() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                KnowlyTheme(darkTheme = true, potato = true, reducedMotion = true) {
                    StudySystemsHub(library(), StudyStrings.FIL, now, onOpen = {})
                }
            }
        }
        assertShown("Sistema ng pag-aaral")
        assertShown("Pagsusulit")
        captureNonBlank()
    }

    @OptIn(ExperimentalTestApi::class)
    private fun captureNonBlank() {
        val image = rule.onRoot().captureToImage()
        assertTrue(image.width > 0 && image.height > 0)
    }

    // -- list screens ---------------------------------------------------

    @Test
    fun leeches_drillAndSuspend_controlsFire() {
        var drilled = -1
        var suspended = ""
        rule.setContent {
            KnowlyTheme {
                LeechesScreen(
                    library(), en, now,
                    onDrill = { drilled = it.size },
                    onToggleSuspended = { suspended = it.questionId.value },
                )
            }
        }
        assertShown("Pick Beta")
        click("Start · Repair queue")
        assertTrue(drilled >= 1)
        click("Pause card")
        assertEquals("mc", suspended)
    }

    @Test
    fun leeches_examGrade_listedAndPausable() {
        var suspended = ""
        val base = library()
        val withExam = base.copy(
            decks = base.decks.map {
                it.copy(
                    srs = it.srs + (QuestionId("eq1") to SrsCard(
                        ease = 1.6, reps = 8, lapses = 7,
                        dueMs = 0L, streak = 0,
                    )),
                )
            },
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("bio"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.ESSAY,
                        question = "Discuss cell respiration.",
                    ),
                    position = 9,
                ),
            ),
        )
        rule.setContent {
            KnowlyTheme {
                LeechesScreen(
                    withExam, en, now,
                    onDrill = {},
                    onToggleSuspended = { suspended = it.questionId.value },
                )
            }
        }
        // Worst leech first: the exam-grade essay leads the list.
        assertShown("Discuss cell respiration.")
        click("Pause card")
        assertEquals("eq1", suspended)
    }

    @Test
    fun weakSpots_conceptCard_drillsConcept() {
        var concept = ""
        rule.setContent {
            KnowlyTheme {
                WeakSpotsScreen(library(), en, now, onDrillConcept = { concept = it })
            }
        }
        click("Cells")
        assertEquals("Cells", concept)
    }

    @Test
    fun tagExplorer_tagCard_opensTag() {
        var tag = ""
        rule.setContent {
            KnowlyTheme {
                TagExplorerScreen(library(), en, now, onOpenTag = { tag = it })
            }
        }
        click("bio")
        assertEquals("bio", tag)
    }

    @Test
    fun tagExplorer_examGradeTag_countedAndDrills() {
        var tag = ""
        val withExam = library().copy(
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("bio"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.COMPUTATION,
                        question = "Speed over 180 km in 2.5 h?",
                        answer = "72 km/h",
                        tags = listOf("motion"),
                    ),
                    position = 9,
                ),
            ),
        )
        rule.setContent {
            KnowlyTheme {
                TagExplorerScreen(withExam, en, now, onOpenTag = { tag = it })
            }
        }
        // Exam-only tag surfaces beside the native/deck tag, whose
        // count now spans both pools (9 native + 1 exam-grade).
        assertShown("motion")
        rule.onNodeWithText("10 cards", substring = true).assertExists()
        // The drill spans the whole pool, so the exam-only tag
        // opens its drill like the native tag beside it.
        click("motion")
        assertEquals("motion", tag)
        click("bio")
        assertEquals("bio", tag)
    }

    @Test
    fun weakSpots_measuredOnlyConcept_inertNativeStillDrills() {
        var concept = ""
        val base = library()
        val withMotion = base.copy(
            progress = base.progress.copy(
                conceptStats = base.progress.conceptStats +
                    ("Motion" to ConceptStat(correct = 1, total = 10)),
            ),
        )
        rule.setContent {
            KnowlyTheme {
                WeakSpotsScreen(withMotion, en, now, onDrillConcept = { concept = it })
            }
        }
        // Measured concept with no card in either pool: listed,
        // inert (never an empty sitting). Native concept drills.
        assertShown("Motion")
        click("Motion")
        assertEquals("", concept)
        click("Cells")
        assertEquals("Cells", concept)
    }

    @Test
    fun tagAndWeak_trimmedNativeRows_stillDrill() {
        // Counts/grouping trim (" bio " counts as "bio", " Cells "
        // groups as "Cells"), so the rows must stay drillable and
        // report the trimmed label.
        var opened = ""
        var showTags by mutableStateOf(true)
        val deck = Deck(
            id = DeckId("pad"), title = "Padded", subject = "Science",
            tags = emptyList(),
            questions = listOf(
                q(
                    "pad1", QuestionType.MULTIPLE_CHOICE,
                    concept = " Cells ", tags = listOf(" bio "),
                ),
            ),
            srs = mapOf(
                QuestionId("pad1") to SrsCard(
                    ease = 1.8, reps = 6, lapses = 5, dueMs = 0L, streak = 0,
                ),
            ),
        )
        val padded = StudyLibrary(
            decks = listOf(deck),
            progress = Progress(
                conceptStats = mapOf(
                    "Cells" to ConceptStat(correct = 2, total = 10),
                ),
            ),
        )
        rule.setContent {
            KnowlyTheme {
                if (showTags) {
                    TagExplorerScreen(padded, en, now, onOpenTag = { opened = it })
                } else {
                    WeakSpotsScreen(padded, en, now, onDrillConcept = { opened = it })
                }
            }
        }
        click("bio")
        assertEquals("bio", opened)
        opened = ""
        showTags = false
        rule.waitForIdle()
        click("Cells")
        assertEquals("Cells", opened)
    }

    @Test
    fun questionBank_searchAndEveryTypeChip_filter() {
        var bookmarked = ""
        var suspended = ""
        rule.setContent {
            KnowlyTheme {
                QuestionBankScreen(
                    library(), en, now,
                    onToggleBookmark = { bookmarked = it.questionId.value },
                    onToggleSuspended = { suspended = it.questionId.value },
                )
            }
        }
        // Search form narrows to the matching card.
        rule.onNode(hasSetTextAction()).performTextInput("Beta")
        rule.waitForIdle()
        assertShown("Pick Beta")
        // Row actions on the surviving card.
        click("Bookmark")
        assertEquals("mc", bookmarked)
        click("Pause card")
        assertEquals("mc", suspended)
        // Every type chip is tappable (learner labels, QA SS-D5 fixed).
        QuestionType.entries.forEach { type -> click(en.typeLabel(type.wireName)) }
        // Back to "all" via the count chip (0 survive the Beta search
        // under the last type filter).
        click("0 cards")
    }

    @Test
    fun questionBank_examGrade_listedSearchableFilterable() {
        var bookmarked = ""
        val base = library()
        val withExam = base.copy(
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("bio"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.COMPUTATION,
                        question = "Speed over 180 km in 2.5 h?",
                        answer = "72 km/h",
                        stimulus = "A jeepney travels the expressway.",
                    ),
                    position = 9,
                ),
            ),
        )
        rule.setContent {
            KnowlyTheme {
                QuestionBankScreen(
                    withExam, en, now,
                    onToggleBookmark = { bookmarked = it.questionId.value },
                    onToggleSuspended = {},
                )
            }
        }
        // Exam-grade row is listed beside the native pool and its
        // type chip filters to it.
        click(en.typeLabel("computation"))
        assertShown("Speed over 180 km in 2.5 h?")
        click("Bookmark")
        assertEquals("eq1", bookmarked)
        // Stimulus text is searchable, not just the prompt.
        rule.onNode(hasSetTextAction()).performTextInput("jeepney")
        rule.waitForIdle()
        assertShown("Speed over 180 km in 2.5 h?")
    }

    @Test
    fun cardBrowser_everyFlagAndSortChip_tappable() {
        rule.setContent {
            KnowlyTheme {
                CardBrowserScreen(
                    library(), en, now,
                    onToggleBookmark = {}, onToggleSuspended = {},
                )
            }
        }
        listOf(
            "All", "Bookmarked", "Paused", "Mastered", "Due", "New",
            "Weak", "Leech",
        ).forEach { click(it) }
        listOf(
            "Authored order", "Weakest first", "Most lapsed", "Due soonest",
            "Hardest first", "Recently seen",
        ).forEach { click(it) }
        assertShown("Card browser")
    }

    @Test
    fun cardBrowser_examGrade_listedAndFlagFilterable() {
        var bookmarked = ""
        val base = library()
        val withExam = base.copy(
            // Exam-grade card is the only bookmarked one, so the
            // Bookmarked flag isolates its row.
            decks = base.decks.map {
                it.copy(bookmarks = setOf(QuestionId("eq1")))
            },
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("bio"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.COMPUTATION,
                        question = "Speed over 180 km in 2.5 h?",
                        answer = "72 km/h",
                    ),
                    position = 9,
                ),
            ),
        )
        rule.setContent {
            KnowlyTheme {
                CardBrowserScreen(
                    withExam, en, now,
                    onToggleBookmark = { bookmarked = it.questionId.value },
                    onToggleSuspended = {},
                )
            }
        }
        click("Bookmarked")
        assertShown("Speed over 180 km in 2.5 h?")
        click("Bookmark")
        assertEquals("eq1", bookmarked)
    }

    @Test
    fun repairQueue_start_firesWithQueue() {
        var started = -1
        rule.setContent {
            KnowlyTheme {
                RepairQueueScreen(library(), en, now, onStart = { started = it.size })
            }
        }
        click("Start")
        assertTrue(started >= 1)
    }

    @Test
    fun examCramArenaFocusQueues_listPoolAndStartWholePool() {
        // Whole-pool queue preview: the exam-grade question is
        // listed beside native cards, Start fires with the whole
        // pool. One setContent, mode switched by state:
        // setContent may only be called once per test.
        val withExam = library().copy(
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("bio"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.COMPUTATION,
                        question = "Speed over 180 km in 2.5 h?",
                        answer = "72 km/h",
                    ),
                    position = 9,
                ),
            ),
        )
        var started = -1
        var mode by mutableStateOf("cram")
        rule.setContent {
            KnowlyTheme {
                when (mode) {
                    "exam" -> ExamQueueScreen(
                        withExam, en, now, seed = 42,
                        onStart = { started = it.size },
                    )
                    "arena" -> ArenaQueueScreen(
                        withExam, en, now, seed = 42,
                        onStart = { started = it.size },
                    )
                    "focus" -> FocusQueueScreen(
                        withExam, en, now,
                        onStart = { entries, _ -> started = entries.size },
                    )
                    else -> CramQueueScreen(
                        withExam, en, now, seed = 42,
                        onStart = { started = it.size },
                    )
                }
            }
        }
        // 9 native questions, one suspended (tf): 8 native + 1
        // exam-grade sit, whichever mode selected the queue.
        for (next in listOf("exam", "cram", "arena", "focus")) {
            mode = next
            rule.waitForIdle()
            started = -1
            assertShown("Speed over 180 km in 2.5 h?")
            click("Start")
            assertEquals(next, 9, started)
        }
    }

    @Test
    fun examAndCramQueues_examGradeOnly_listedWithStart() {
        val examOnly = StudyLibrary(
            decks = listOf(
                Deck(
                    id = DeckId("bio"), title = "Cell Biology",
                    subject = "Science", questions = emptyList(),
                ),
            ),
            progress = Progress(),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("bio"), QuestionId("eq1"),
                    question = ExamQuestion(
                        id = "eq1", type = ExamQuestionType.COMPUTATION,
                        question = "Speed over 180 km in 2.5 h?",
                        answer = "72 km/h",
                    ),
                    position = 0,
                ),
            ),
        )
        var started = -1
        var mode by mutableStateOf("exam")
        rule.setContent {
            KnowlyTheme {
                if (mode == "exam") {
                    ExamQueueScreen(
                        examOnly, en, now, seed = 42,
                        onStart = { started = it.size },
                    )
                } else {
                    CramQueueScreen(
                        examOnly, en, now, seed = 42,
                        onStart = { started = it.size },
                    )
                }
            }
        }
        for (next in listOf("exam", "cram")) {
            mode = next
            rule.waitForIdle()
            started = -1
            assertShown("Speed over 180 km in 2.5 h?")
            click("Start")
            assertEquals(next, 1, started)
        }
    }

    @Test
    fun learningPath_examGradeOnlyNode_inert() {
        var started: List<String>? = null
        val path = LearningPath(
            id = "p1", deckId = "library", title = "Learning path",
            nodes = listOf(
                PathNode(
                    "n1", "Exam stage", listOf("bio\u0001eq1"),
                    PathNodeState.AVAILABLE,
                    doneCards = 0, weakCards = 1, estimatedMinutes = 1,
                ),
            ),
        )
        rule.setContent {
            KnowlyTheme {
                LearningPathScreen(
                    path, en,
                    onStartNode = { started = it },
                    canStartNode = { false },
                )
            }
        }
        assertShown("Exam stage")
        click("Exam stage")
        assertEquals(null, started)
    }

    @Test
    fun learningPath_availableNode_starts_lockedNodeInert() {
        var started: List<String>? = null
        val path = LearningPath(
            id = "p1", deckId = "bio", title = "Cell Biology path",
            nodes = listOf(
                PathNode(
                    "n1", "Stage one", listOf("k1"), PathNodeState.AVAILABLE,
                    doneCards = 1, weakCards = 2, estimatedMinutes = 5,
                ),
                PathNode(
                    "n2", "Stage two", listOf("k2"), PathNodeState.LOCKED,
                    doneCards = 0, weakCards = 0, estimatedMinutes = 5,
                ),
            ),
        )
        // PathNode.totalCards is derived from cardKeys in production code;
        // if that changes this fixture still compiles via named args only
        // when the constructor matches — see QA doc.
        rule.setContent {
            KnowlyTheme {
                LearningPathScreen(path, en, onStartNode = { started = it })
            }
        }
        click("Stage two")
        assertEquals(null, started)
        click("Stage one")
        assertEquals(listOf("k1"), started)
    }

    @Test
    fun achievementsAndStats_renderUnlockedAndLocked() {
        rule.setContent {
            KnowlyTheme {
                AchievementsScreen(
                    listOf(
                        AchievementState("first-deck", 1, 1, unlocked = true),
                        AchievementState("hundred", 40, 100, unlocked = false),
                    ),
                    en,
                )
            }
        }
        assertShown("First deck")
        assertShown("100 answered")
    }

    @Test
    fun stats_rendersKpisForecastAndSubjects() {
        val lib = library()
        rule.setContent {
            KnowlyTheme {
                StatsScreen(libraryStats(lib.decks, lib.progress, now), en)
            }
        }
        assertShown("Stats")
        assertShown("Science")
        captureNonBlank()
    }

    @Test
    fun evaluateAchievements_fixtureSanity() {
        val lib = library()
        val states = evaluateAchievements(lib.progress, lib.decks)
        assertTrue(states.isNotEmpty())
    }

    // -- sitting harness ------------------------------------------------

    private fun setSitting(
        questions: List<Question>,
        mode: SittingMode = SittingMode.CRAM,
        strings: StudyStrings = en,
        dark: Boolean = false,
        potato: Boolean = false,
        fontScale: Float = 1f,
        phase: SittingPhase? = null,
        onDone: () -> Unit = {},
    ) {
        val cards = Deck(
            id = DeckId("bio"), title = "Cell Biology", questions = questions,
        ).toStudyCards()
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = fontScale),
            ) {
                KnowlyTheme(darkTheme = dark, potato = potato) {
                    var state by remember {
                        mutableStateOf(
                            startSitting(
                                "qa-session", SittingConfig(mode = mode, seed = 7),
                                cards, now,
                            ).let { if (phase == null) it else it.copy(phase = phase) },
                        )
                    }
                    var events by remember { mutableStateOf(0) }
                    SittingScreen(
                        state = state, strings = strings, nowMsProvider = { now },
                        onDraft = { state = state.recordDraft(it) },
                        onAnswer = {
                            state = state.answerCurrent(it, now, "ev-${events++}")
                        },
                        onSkip = { state = state.skipCurrent(now, "ev-${events++}") },
                        onNext = { state = state.next(now) },
                        onFlag = { state = state.toggleFlag() },
                        onGoTo = { state = state.goTo(it, now) },
                        onSubmitExam = { state = state.submitExam(now) },
                        onFinishEarly = { state = state.finishEarly(now) },
                        onResume = { state = state.resumeFromBreak(now) },
                        onDone = onDone,
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun checkAndExpectFeedback() {
        click("Check")
        assertShown("Correct")
    }

    private fun nextToResults() {
        click("Next")
        assertShown("Results")
    }

    // -- sitting: Check for all nine types ------------------------------

    @Test
    fun drill_mixedNativeExamSelfMark_checkFeedbackResults() {
        // Heterogeneous drill: native MC, then exam-grade
        // computation, then a self-marked essay, in one queue.
        val lib = library().copy(
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("bio"), QuestionId("eq-comp"),
                    question = ExamQuestion(
                        id = "eq-comp",
                        type = ExamQuestionType.COMPUTATION,
                        question = "3/4 of 80?", answer = "60",
                    ),
                    position = 9,
                ),
                ExamGradeCardRef(
                    DeckId("bio"), QuestionId("eq-essay"),
                    question = ExamQuestion(
                        id = "eq-essay", type = ExamQuestionType.ESSAY,
                        question = "Discuss cell respiration.",
                        answer = "It releases energy from glucose.",
                    ),
                    position = 10,
                ),
            ),
        )
        val entries = lib.questionBankEntries(includeSearchHaystack = false)
        val queue = listOf("mc", "eq-comp", "eq-essay").map { id ->
            entries.single { it.questionId.value == id }
        }
        var done = false
        rule.setContent {
            KnowlyTheme {
                var state by remember {
                    mutableStateOf(
                        startDrillSitting("qa-drill", seed = 7, queue, now),
                    )
                }
                var events by remember { mutableStateOf(0) }
                DrillSittingScreen(
                    state = state, strings = en,
                    onAnswer = {
                        state = state.answerDrill(it, now, "ev-${events++}")
                    },
                    onSkip = {
                        state = state.answerDrill(
                            io.github.frxdwashere.knowly.feature
                                .studysystems.DrillSubmission.Skipped,
                            now, "ev-${events++}",
                        )
                    },
                    onSelfMark = {
                        state = state.selfMarkDrill(it, now, "ev-${events++}")
                    },
                    onNext = { state = state.nextDrill(now) },
                    onFinishEarly = { state = state.finishDrillEarly(now) },
                    onDone = { done = true },
                )
            }
        }
        rule.waitForIdle()
        // Native MC.
        assertShown("Pick Beta")
        click("Beta")
        checkAndExpectFeedback()
        click("Next")
        // Exam-grade computation.
        assertShown("3/4 of 80?")
        rule.onNode(hasSetTextAction()).performTextInput("60")
        rule.waitForIdle()
        checkAndExpectFeedback()
        click("Next")
        // Self-marked essay: Check reveals the key, honest mark.
        assertShown("Discuss cell respiration.")
        rule.onNode(hasSetTextAction())
            .performTextInput("It releases energy.")
        rule.waitForIdle()
        click("Check")
        assertShown("Answer key")
        click("Got it")
        assertShown("Correct")
        click("Next")
        assertShown("Results")
        assertShown("3/3")
        click("Next")
        assertTrue(done)
    }

    @Test
    fun examMode_mixedPool_draftFlagSubmitSelfMarkResults() {
        // Heterogeneous Exam: native MC + exam-grade essay in one
        // paper; draft, flag, submit, self-mark, results.
        val lib = library().copy(
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("bio"), QuestionId("eq-essay"),
                    question = ExamQuestion(
                        id = "eq-essay", type = ExamQuestionType.ESSAY,
                        question = "Discuss cell respiration.",
                        answer = "It releases energy from glucose.",
                    ),
                    position = 10,
                ),
            ),
        )
        val entries = lib.questionBankEntries(includeSearchHaystack = false)
        val queue = listOf("mc", "eq-essay").map { id ->
            entries.single { it.questionId.value == id }
        }
        var done = false
        rule.setContent {
            KnowlyTheme {
                var state by remember {
                    mutableStateOf(
                        startDrillSitting(
                            "qa-exam", seed = 7, queue, now,
                            mode = SittingMode.EXAM,
                            timeLimitMs = 30L * 60_000L,
                        ),
                    )
                }
                var events by remember { mutableStateOf(0) }
                DrillSittingScreen(
                    state = state, strings = en,
                    onAnswer = {
                        state = state.answerDrill(it, now, "ev-${events++}")
                    },
                    onSkip = {
                        state = state.answerDrill(
                            io.github.frxdwashere.knowly.feature
                                .studysystems.DrillSubmission.Skipped,
                            now, "ev-${events++}",
                        )
                    },
                    onSelfMark = {
                        state = state.selfMarkDrill(it, now, "ev-${events++}")
                    },
                    onNext = { state = state.nextDrill(now) },
                    onFinishEarly = { state = state.finishDrillEarly(now) },
                    onDone = { done = true },
                    onDraft = { state = state.recordDrillDraft(it) },
                    onFlag = { state = state.toggleDrillFlag() },
                    onGoTo = { state = state.goToDrill(it, now) },
                    onSubmitExam = { state = state.submitDrillExam(now) },
                    nowMsProvider = { now },
                )
            }
        }
        rule.waitForIdle()
        assertShown("Exam sitting")
        assertShown("Pick Beta")
        click("Beta")
        click("Flag")
        assertShown("Flagged")
        click("Next")
        assertShown("Discuss cell respiration.")
        rule.onNode(hasSetTextAction())
            .performTextInput("It releases energy.")
        rule.waitForIdle()
        click("Submit exam")
        assertShown("Answer key")
        click("Got it")
        assertShown("Correct")
        click("Next")
        assertShown("Results")
        assertShown("2/2")
        assertShown("Passed")
        click("Next")
        assertTrue(done)
    }

    @Test
    fun sitting_multipleChoice_checkFeedbackNextResults() {
        var done = false
        setSitting(listOf(allTypeQuestions()[0]), onDone = { done = true })
        rule.scrollToText("Check").assertIsNotEnabled()
        click("Beta")
        rule.scrollToText("Check").assertIsEnabled()
        checkAndExpectFeedback()
        nextToResults()
        click("Next")
        assertTrue(done)
    }

    @Test
    fun sitting_multipleSelect_check() {
        setSitting(listOf(allTypeQuestions()[1]))
        click("Red")
        click("Green")
        checkAndExpectFeedback()
    }

    @Test
    fun sitting_trueFalse_check() {
        setSitting(listOf(allTypeQuestions()[2]))
        click("True")
        checkAndExpectFeedback()
    }

    @Test
    fun sitting_fillBlank_check() {
        setSitting(listOf(allTypeQuestions()[3]))
        rule.onNode(hasSetTextAction()).performTextInput("Paris")
        rule.waitForIdle()
        checkAndExpectFeedback()
    }

    @Test
    fun sitting_shortAnswer_check() {
        setSitting(listOf(allTypeQuestions()[4]))
        rule.onNode(hasSetTextAction()).performTextInput("Photosynthesis")
        rule.waitForIdle()
        checkAndExpectFeedback()
    }

    @Test
    fun sitting_flashcard_revealGotItCheck() {
        setSitting(listOf(allTypeQuestions()[5]))
        click("Reveal answer")
        assertShown("Mitochondrion")
        click("Got it")
        checkAndExpectFeedback()
    }

    @Test
    fun sitting_flashcard_missedItGradesWrong() {
        setSitting(listOf(allTypeQuestions()[5]))
        click("Reveal answer")
        click("Missed it")
        click("Check")
        assertShown("Not quite")
    }

    @Test
    fun sitting_matching_check() {
        setSitting(listOf(allTypeQuestions()[6]))
        click("Cat")
        click("Meow")
        rule.scrollToText("Check").assertIsNotEnabled()
        click("Dog")
        click("Bark")
        checkAndExpectFeedback()
    }

    @Test
    fun sitting_ordering_check() {
        setSitting(listOf(allTypeQuestions()[7]))
        click("First")
        click("Second")
        rule.scrollToText("Check").assertIsNotEnabled()
        click("Third")
        checkAndExpectFeedback()
    }

    @Test
    fun sitting_wordBank_checkAndUndo() {
        setSitting(listOf(allTypeQuestions()[8]))
        click("Star")
        click("Undo")
        click("Sun")
        click("Moon")
        checkAndExpectFeedback()
    }

    @Test
    fun sitting_wrongAnswer_showsNotQuiteAndCanonical() {
        setSitting(listOf(allTypeQuestions()[0]))
        click("Alpha")
        click("Check")
        assertShown("Not quite")
        assertShown("Beta")
    }

    @Test
    fun sitting_skipAndFinishEarly_paths() {
        setSitting(listOf(allTypeQuestions()[0], allTypeQuestions()[2]))
        click("Skipped")
        assertShown("Skipped")
        click("Next")
        click("Finish early")
        assertShown("Results")
    }

    @Test
    fun sitting_emptyQueue_showsEmptyState() {
        // startSitting completes an empty queue immediately
        // (phase COMPLETE), so the sitting shows Results 0/0, not
        // the no-cards empty state used by queue-building screens.
        var done = false
        setSitting(emptyList(), onDone = { done = true })
        assertShown("Results")
        assertShown("0/0")
        click("Next")
        assertTrue(done)
    }

    @Test
    fun sitting_break_showsBreakAndFinishEarly() {
        setSitting(
            listOf(allTypeQuestions()[0]),
            mode = SittingMode.FOCUS, phase = SittingPhase.BREAK,
        )
        assertShown("Break")
        // Resume ends the break and returns to the question (SS-D2).
        click("Resume")
        assertShown("Question 1 of 1")
        click("Finish early")
        assertShown("Results")
    }

    @Test
    fun sitting_arena_showsLivesComboScore() {
        setSitting(listOf(allTypeQuestions()[0]), mode = SittingMode.ARENA)
        assertShown("Arena")
        rule.onNodeWithText("Score", substring = true).assertExists()
    }

    // -- exam mode --------------------------------------------------------

    @Test
    fun exam_flagJumpPrevNextDraftSubmitResults() {
        setSitting(
            listOf(allTypeQuestions()[0], allTypeQuestions()[2]),
            mode = SittingMode.EXAM,
        )
        assertShown("Question 1 of 2")
        rule.scrollToText("Previous").assertIsNotEnabled()
        // Draft an answer, flag it, jump via grid + Next/Previous.
        click("Beta")
        click("Flag")
        assertShown("Flagged")
        click("2")
        assertShown("Question 2 of 2")
        click("True")
        click("Previous")
        assertShown("Question 1 of 2")
        click("Next")
        assertShown("Question 2 of 2")
        click("Submit exam")
        assertShown("Results")
        assertShown("Passed")
        assertShown("Review answers")
    }

    @Test
    fun exam_unansweredSubmit_showsNotPassed() {
        setSitting(listOf(allTypeQuestions()[0]), mode = SittingMode.EXAM)
        click("Submit exam")
        assertShown("Results")
        assertShown("Not passed yet")
    }

    // -- variants ---------------------------------------------------------

    /**
     * Separate single-variant captures for the pending baseline
     * frames study-systems-dark / -potato / -filipino / -200pct
     * (PENDING_VARIANT_FRAMES in scripts/qa/
     * check_variant_coverage.py). Filipino is capturable here
     * because the hub takes a StudyStrings catalogue, unlike
     * the string-resource surfaces.
     */
    @Test
    fun hub_separateDarkPotatoFilipino200Percent_capturesEach() {
        var variant by mutableStateOf("dark")
        val lib = library()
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
                    StudySystemsHub(
                        lib,
                        if (variant == "filipino") {
                            StudyStrings.FIL
                        } else {
                            en
                        },
                        now,
                        onOpen = {},
                    )
                }
            }
        }
        assertShown("Study systems")
        val darkColors = captureVariantColors()
        rule.runOnIdle { variant = "potato" }
        assertShown("Study systems")
        val potatoColors = captureVariantColors()
        assertTrue(
            "dark and Potato captures are identical",
            darkColors != potatoColors,
        )
        rule.runOnIdle { variant = "filipino" }
        assertShown("Sistema ng pag-aaral")
        captureVariantColors()
        rule.runOnIdle { variant = "200pct" }
        assertShown("Study systems")
        captureVariantColors()
    }

    @Test
    fun sitting_darkPotatoFilipino200Percent_checkStillWorks() {
        setSitting(
            listOf(allTypeQuestions()[0]),
            strings = StudyStrings.FIL, dark = true, potato = true,
            fontScale = 2f,
        )
        click("Beta")
        click("Suriin")
        assertShown("Tama")
        captureNonBlank()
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
