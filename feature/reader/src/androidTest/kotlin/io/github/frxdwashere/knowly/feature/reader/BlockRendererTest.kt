package io.github.frxdwashere.knowly.feature.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import io.github.frxdwashere.knowly.core.designsystem.KnowlyTheme
import io.github.frxdwashere.knowly.core.model.BlockChoiceQuestion
import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.CalloutTone
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.ContentBlockData
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * Compose coverage for the 17 block types, the unknown fallback,
 * checkpoint answering and 200% font scale. Every block must compose
 * and expose its content; a renderer crash fails here, not on device.
 */
/** LazyColumn items below the fold are not composed, so
 *  onNodeWithText().performScrollTo() cannot find them; scroll the
 *  container to the node instead. Falls back to the plain node when
 *  there is no scrollable container (already-visible content). */
private fun ComposeContentTestRule.scrollToText(
    text: String,
    substring: Boolean = false,
): androidx.compose.ui.test.SemanticsNodeInteraction {
    val scrollables = onAllNodes(hasScrollAction())
    for (index in scrollables.fetchSemanticsNodes().indices) {
        runCatching {
            scrollables[index].performScrollToNode(hasText(text, substring = substring))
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

class BlockRendererTest {

    @get:Rule
    val rule = createComposeRule()

    private val checkpoint = Question(
        id = QuestionId("q1"),
        type = QuestionType.MULTIPLE_CHOICE,
        question = "Which organelle makes energy?",
        answer = "Mitochondrion",
        options = listOf("Nucleus", "Mitochondrion", "Ribosome"),
        explanation = "Mitochondria produce ATP.",
    )

    private fun block(
        id: String,
        type: BlockType?,
        markdown: String? = null,
        data: ContentBlockData? = null,
        title: String? = null,
        questionId: QuestionId? = null,
    ) = ContentBlock(
        id = BlockId(id),
        type = type,
        typeName = type?.wireName ?: "future-hologram",
        markdown = markdown,
        title = title,
        data = data,
        questionId = questionId,
    )

    private fun allBlocks(): List<ContentBlock> = listOf(
        block(
            "b-md", BlockType.MARKDOWN,
            markdown = "# Heading\n\nText with **bold** and \$x^2\$ math.",
        ),
        block(
            "b-callout", BlockType.CALLOUT, markdown = "Remember this.",
        ).copy(tone = CalloutTone.TIP),
        block("b-example", BlockType.EXAMPLE, markdown = "For example, 2 + 2."),
        block(
            "b-image", BlockType.IMAGE,
        ).copy(
            url = "https://invalid.example/pic.png",
            alt = "A diagram",
            caption = "Figure 1",
        ),
        block("b-check", BlockType.CHECKPOINT)
            .copy(questionId = QuestionId("q1")),
        block("b-divider", BlockType.DIVIDER),
        block(
            "b-activity", BlockType.ACTIVITY, markdown = "Practice now.",
        ).copy(deckId = DeckId("deck-1")),
        block(
            "b-timeline", BlockType.TIMELINE,
            data = ContentBlockData.Timeline(
                events = listOf(
                    ContentBlockData.Timeline.Event(
                        "1898", "Independence", "Declared in Kawit.",
                    ),
                ),
            ),
        ),
        block(
            "b-worked", BlockType.WORKED_PROBLEM,
            data = ContentBlockData.WorkedProblem(
                problem = "Solve \$2x = 8\$",
                hint = "Divide both sides.",
                steps = listOf(
                    ContentBlockData.WorkedProblem.Step("Divide", "\$x = 4\$"),
                ),
                answer = "\$x = 4\$",
            ),
        ),
        block(
            "b-table", BlockType.COMPARISON_TABLE,
            data = ContentBlockData.ComparisonTable(
                columns = listOf("Acid", "Base"),
                rows = listOf(
                    ContentBlockData.ComparisonTable.Row(
                        "pH", listOf("< 7", "> 7"),
                    ),
                ),
            ),
        ),
        block(
            "b-flow", BlockType.FLOWCHART,
            data = ContentBlockData.Flowchart(
                steps = listOf(
                    ContentBlockData.Flowchart.Step("Start here", "start"),
                    ContentBlockData.Flowchart.Step(
                        "Is it raining?", "decision",
                        branch = "Yes: bring an umbrella.",
                    ),
                    ContentBlockData.Flowchart.Step("Done", "end"),
                ),
            ),
        ),
        block(
            "b-chart", BlockType.CHART,
            data = ContentBlockData.Chart(
                chartType = "bar",
                labels = listOf("Jan", "Feb"),
                values = listOf(10.0, 25.0),
                unit = "mm",
                questions = listOf(
                    BlockChoiceQuestion(
                        question = "Which month had more rain?",
                        options = listOf("Jan", "Feb"),
                        answer = "Feb",
                    ),
                ),
            ),
        ),
        block(
            "b-passage", BlockType.READING_PASSAGE,
            data = ContentBlockData.ReadingPassage(
                passage = "Line one of the passage.\nLine two follows.",
                questions = listOf(
                    BlockChoiceQuestion(
                        question = "What follows line one?",
                        options = listOf("Line two", "Nothing"),
                        answer = "Line two",
                        lineStart = 1,
                        lineEnd = 2,
                    ),
                ),
            ),
        ),
        block(
            "b-vocab", BlockType.VOCABULARY,
            data = ContentBlockData.Vocabulary(
                entries = listOf(
                    ContentBlockData.Vocabulary.Entry(
                        word = "photosynthesis",
                        pronunciation = "/ˌfoʊtəˈsɪnθəsɪs/",
                        definition = "How plants make food.",
                        example = "Photosynthesis needs sunlight.",
                    ),
                ),
            ),
        ),
        block(
            "b-formula", BlockType.FORMULA,
            data = ContentBlockData.Formula(
                latex = "E = mc^2",
                variables = listOf(
                    ContentBlockData.Formula.Variable("E", "energy"),
                    ContentBlockData.Formula.Variable("c", "speed of light"),
                ),
                example = "A tiny mass holds much energy.",
            ),
        ),
        block(
            "b-mind", BlockType.MIND_MAP,
            data = ContentBlockData.MindMap(
                center = "Water cycle",
                branches = listOf(
                    ContentBlockData.MindMap.Branch(
                        "Evaporation", listOf("sun heats water"),
                    ),
                ),
            ),
        ),
        block(
            "b-scenario", BlockType.SCENARIO,
            data = ContentBlockData.Scenario(
                situation = "Your classmate copied your homework.",
                choices = listOf(
                    ContentBlockData.Scenario.Choice(
                        "Tell the teacher honestly",
                        "The issue is resolved fairly.",
                        verdict = "best",
                    ),
                    ContentBlockData.Scenario.Choice(
                        "Say nothing",
                        "It happens again.",
                        verdict = "poor",
                    ),
                ),
            ),
        ),
        block(
            "b-unknown", null,
            data = ContentBlockData.Unknown("""{"hologram":"spin"}"""),
        ),
    )

    @Test
    fun allBlockTypesComposeAndExposeContent() {
        val answered = mutableListOf<Boolean>()
        rule.setContent {
            KnowlyTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    allBlocks().forEach { block ->
                        ContentBlockView(
                            block = block,
                            context = BlockRenderContext(
                                questionFor = { id ->
                                    checkpoint.takeIf { it.id == id }
                                },
                                onCheckpointAnswered = { _, correct ->
                                    answered += correct
                                },
                                onOpenDeck = {},
                                seedBase = 7,
                            ),
                            bookmarked = false,
                            onToggleBookmark = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithText("Heading").assertIsDisplayed()
        rule.scrollToText("Remember this.")
            .assertIsDisplayed()
        rule.scrollToText("Which organelle makes energy?").assertIsDisplayed()
        rule.scrollToText("Mitochondrion").performClick()
        rule.scrollToText("Check answer").performClick()
        rule.scrollToText("Correct").assertIsDisplayed()
        assertEquals(listOf(true), answered)
        rule.scrollToText("1898").assertIsDisplayed()
        rule.scrollToText("Jan: 10 mm").assertIsDisplayed()
        rule.scrollToText("photosynthesis")
            .assertIsDisplayed()
        rule.scrollToText("Water cycle").assertIsDisplayed()
        // Unknown blocks are labelled, never blank.
        rule.scrollToText("Unsupported block: future-hologram").assertIsDisplayed()
        rule.scrollToText("Show original data")
            .performClick()
        rule.onAllNodes(androidx.compose.ui.test.hasText("hologram", substring = true)).onFirst().assertExists()
    }

    @Test
    fun examGradeCheckpointSitsInlineAndGrades() {
        val fractions = mutableListOf<Double>()
        val computation = ExamQuestion(
            id = "q-comp",
            type = ExamQuestionType.COMPUTATION,
            question = "What is 6 x 7?",
            answer = "42",
            numeric = NumericAnswer(42.0, tolerance = 0.5),
        )
        rule.setContent {
            KnowlyTheme {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState()),
                ) {
                    ContentBlockView(
                        block = block(
                            "b-exam-check", BlockType.CHECKPOINT,
                            questionId = QuestionId("q-comp"),
                        ),
                        context = BlockRenderContext(
                            questionFor = { null },
                            onCheckpointAnswered = { _, _ -> },
                            onOpenDeck = {},
                            examQuestionFor = { id ->
                                computation.takeIf { it.id == id }
                            },
                            onExamCheckpointAnswered = { _, fraction ->
                                fractions += fraction
                            },
                        ),
                    )
                }
            }
        }
        rule.onNodeWithText("What is 6 x 7?").assertIsDisplayed()
        rule.onNode(androidx.compose.ui.test.hasSetTextAction())
            .performScrollTo().performTextInput("42")
        rule.onNodeWithText("Check answer")
            .performScrollTo().performClick()
        rule.scrollToText("Correct").assertIsDisplayed()
        assertEquals(listOf(1.0), fractions)
    }

    @Test
    fun rendersAt200PercentFontScale() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = density.density,
                    fontScale = 2f,
                ),
            ) {
                KnowlyTheme {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState()),
                    ) {
                        ContentBlockView(
                            block = block(
                                "b-md", BlockType.MARKDOWN,
                                markdown = "Large text reading passage " +
                                    "that must reflow without clipping.",
                            ),
                            context = BlockRenderContext(
                                questionFor = { null },
                                onCheckpointAnswered = { _, _ -> },
                                onOpenDeck = {},
                            ),
                            onToggleBookmark = {},
                        )
                        CheckpointQuestionView(
                            question = checkpoint,
                            seed = 3,
                            onAnswered = {},
                        )
                    }
                }
            }
        }
        rule.onNodeWithText(
            "Large text reading passage that must reflow without clipping.",
        ).assertIsDisplayed()
        rule.scrollToText("Which organelle makes energy?").assertIsDisplayed()
        rule.onNodeWithContentDescription("Bookmark this block")
            .assertIsDisplayed()
    }
}
