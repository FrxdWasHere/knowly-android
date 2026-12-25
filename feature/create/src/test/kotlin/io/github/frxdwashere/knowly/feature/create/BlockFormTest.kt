package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.contracts.StrictImportParser
import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.ContentBlockData
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun assertNoNulls(element: JsonElement, path: String = "$") {
    when (element) {
        is JsonNull -> throw AssertionError("JSON null at $path")
        is JsonObject -> element.forEach { (k, v) -> assertNoNulls(v, "$path.$k") }
        is JsonArray -> element.forEachIndexed { i, v ->
            assertNoNulls(v, "$path[$i]")
        }
        is JsonPrimitive -> Unit
    }
}

private fun checkpointQuestion() = QuestionDraft(
    id = "q-check-1",
    type = "multiple-choice",
    question = "What do plants absorb?",
    answer = "Carbon dioxide",
    options = listOf("Carbon dioxide", "Nitrogen", "Helium"),
    tutorWhyCorrect = "Photosynthesis uses CO2.",
    tutorWhyWrong = listOf(
        WhyWrongDraft("Nitrogen", "Not absorbed directly."),
        WhyWrongDraft("Helium", "Inert gas."),
    ),
)

class BlockFormRoundTripTest {

    @Test
    fun allSeventeenBlockTypesRoundTripThroughNativeForms() {
        assertEquals(17, ALL_BLOCK_TYPES.size)
        val blocks = listOf(
            BlockDraft(
                type = "markdown",
                markdown = "Plants absorb carbon dioxide from the air.",
                highlightedText = listOf("carbon dioxide"),
            ),
            BlockDraft(
                type = "callout", tone = "tip",
                markdown = "Remember the equation.",
            ),
            BlockDraft(
                type = "example",
                markdown = "A leaf in sunlight makes glucose.",
            ),
            BlockDraft(
                type = "image",
                url = "https://example.org/leaf.png",
                alt = "A green leaf",
                caption = "Figure 1",
            ),
            BlockDraft(type = "checkpoint", questionId = "q-check-1"),
            BlockDraft(type = "divider"),
            BlockDraft(
                type = "activity",
                markdown = "Try the linked deck.",
            ),
        ) + STRUCTURED_BLOCK_TYPES.map { type ->
            BlockDraft(type = type, content = defaultBlockContent(type))
        }
        assertEquals(
            ALL_BLOCK_TYPES.toSet(), blocks.map { it.type }.toSet(),
        )
        val module = ModuleDraft(
            title = "All blocks",
            subject = "Science",
            difficulty = 2,
            blocks = blocks,
            questions = listOf(checkpointQuestion()),
        )
        assertTrue(
            "draft errors: ${validateModule(module).errors()}",
            validateModule(module).errors().isEmpty(),
        )
        val json = module.toAuthoredJson(nowMs = 1_000L)
        assertNoNulls(Json.parseToJsonElement(json))
        val result = StrictImportParser.parse(json)
        assertTrue("strict errors: ${result.report.errors}", result.isValid)
        val parsedTypes = result.module!!.blocks.map { it.type }
        assertEquals(blocks.map { it.type }, parsedTypes)
    }

    @Test
    fun templateSeedsAreFormValidAndReemitTemplateContent() {
        STRUCTURED_BLOCK_TYPES.forEach { type ->
            val seed = defaultBlockContent(type)
            assertNotNull("$type seed", seed)
            val issues = validateBlockContent(
                type, seed!!, IssueLocator(LocatorKind.BLOCK, 1),
            )
            assertTrue(
                "$type seed issues: $issues",
                issues.errors().isEmpty(),
            )
            val emitted = seed.toContentJson(type)
            val template = Json.parseToJsonElement(
                structuredBlockTemplate(type),
            )
            assertEquals("$type re-emitted content", template, emitted)
            assertNoNulls(emitted)
        }
    }

    @Test
    fun storedStructuredBlocksOpenAsTypedForms() {
        val dataByType: List<Pair<BlockType, ContentBlockData>> = listOf(
            BlockType.TIMELINE to ContentBlockData.Timeline(
                listOf(
                    ContentBlockData.Timeline.Event("2026", "Start", "Go"),
                    ContentBlockData.Timeline.Event("2027", "End"),
                ),
            ),
            BlockType.WORKED_PROBLEM to ContentBlockData.WorkedProblem(
                problem = "2+2?", hint = "Count",
                steps = listOf(
                    ContentBlockData.WorkedProblem.Step("Add", "2+2=4"),
                ),
                answer = "4",
            ),
            BlockType.COMPARISON_TABLE to ContentBlockData.ComparisonTable(
                columns = listOf("A", "B"),
                rows = listOf(
                    ContentBlockData.ComparisonTable.Row(
                        "Row", listOf("1"),
                    ),
                ),
            ),
            BlockType.FLOWCHART to ContentBlockData.Flowchart(
                listOf(
                    ContentBlockData.Flowchart.Step(
                        "Decide", kind = "decision", branch = "Yes/No",
                    ),
                ),
            ),
            BlockType.CHART to ContentBlockData.Chart(
                chartType = "pie",
                labels = listOf("A", "B"),
                values = listOf(2.0, 2.5),
                unit = "%",
            ),
            BlockType.READING_PASSAGE to ContentBlockData.ReadingPassage(
                passage = "Line one.\nLine two.",
                lineOffset = 4,
            ),
            BlockType.VOCABULARY to ContentBlockData.Vocabulary(
                listOf(
                    ContentBlockData.Vocabulary.Entry(
                        "cell", "/sel/", "Unit of life", "A cell divides.",
                    ),
                ),
            ),
            BlockType.FORMULA to ContentBlockData.Formula(
                latex = "a^2+b^2=c^2",
                variables = listOf(
                    ContentBlockData.Formula.Variable("a", "leg"),
                ),
                example = "3-4-5",
            ),
            BlockType.MIND_MAP to ContentBlockData.MindMap(
                center = "Cells",
                branches = listOf(
                    ContentBlockData.MindMap.Branch(
                        "Parts", listOf("Nucleus"),
                    ),
                ),
            ),
            BlockType.SCENARIO to ContentBlockData.Scenario(
                situation = "A choice.",
                choices = listOf(
                    ContentBlockData.Scenario.Choice(
                        "Good", "Works", "best",
                    ),
                    ContentBlockData.Scenario.Choice(
                        "Bad", "Fails", "poor",
                    ),
                ),
            ),
        )
        assertEquals(10, dataByType.size)
        val blocks = dataByType.mapIndexed { index, (type, data) ->
            ContentBlock(
                id = BlockId("b$index"), type = type, data = data,
            ).toDraft()
        }
        blocks.forEach { block ->
            assertNotNull("${block.type} typed content", block.content)
            assertEquals(
                "${block.type} carries no JSON editing payload",
                "", block.contentJson,
            )
        }
        // Short table row padded to column count for the form grid.
        val table = blocks.first { it.type == "comparison-table" }
        assertEquals(listOf("1", ""), table.content!!.tableRows[0].cells)
        // Chart values formatted for decimal typing.
        val chart = blocks.first { it.type == "chart" }
        assertEquals(
            listOf("2", "2.5"),
            chart.content!!.chartPoints.map { it.value },
        )
        val module = ModuleDraft(
            title = "Stored", subject = "Science", difficulty = 2,
            blocks = blocks,
        )
        val json = module.toAuthoredJson(nowMs = 2_000L)
        assertNoNulls(Json.parseToJsonElement(json))
        val result = StrictImportParser.parse(json)
        assertTrue("strict errors: ${result.report.errors}", result.isValid)
        assertTrue(json.contains("Unit of life"))
        assertTrue(json.contains("a^2+b^2=c^2"))
    }

    @Test
    fun unknownBlockPayloadIsPreservedNotEdited() {
        val raw = """{"futureField":{"nested":true}}"""
        val draft = ContentBlock(
            id = BlockId("b1"), type = null, typeName = "hologram",
            data = ContentBlockData.Unknown(raw),
        ).toDraft()
        assertEquals("hologram", draft.type)
        assertNull(draft.content)
        assertEquals(raw, draft.contentJson)
        val issues = validateModule(
            ModuleDraft(title = "M", blocks = listOf(draft)),
        )
        assertTrue(
            issues.any { it.code == DraftIssueCode.UNKNOWN_BLOCK_TYPE },
        )
    }

    @Test
    fun legacyJsonDraftMigratesIntoFormModel() {
        val legacy = BlockDraft(
            type = "vocabulary",
            content = null,
            contentJson = """
                {"entries":[{"word":"atom","definition":"Smallest unit"}]}
            """.trimIndent(),
        )
        val effective = legacy.effectiveContent()
        assertNotNull(effective)
        assertEquals("atom", effective!!.vocabEntries[0].word)
        val module = ModuleDraft(title = "M", blocks = listOf(legacy))
        assertTrue(validateModule(module).errors().isEmpty())
        assertTrue(
            StrictImportParser.parse(module.toAuthoredJson(0L)).isValid,
        )
        // First form edit writes typed content and clears legacy JSON.
        val edited = legacy.withContent(
            effective.copy(
                vocabEntries = listOf(
                    VocabEntryDraft(word = "ion", definition = "Charged atom"),
                ),
            ),
        )
        assertEquals("", edited.contentJson)
        assertEquals("ion", edited.content!!.vocabEntries[0].word)
    }

    @Test
    fun invalidOrMissingLegacyContentIsAnErrorNotSilentTemplate() {
        val invalid = ModuleDraft(
            title = "M",
            blocks = listOf(
                BlockDraft(type = "chart", contentJson = "{not json"),
            ),
        )
        assertTrue(
            validateModule(invalid).any {
                it.code == DraftIssueCode.CONTENT_JSON_INVALID && it.isError
            },
        )
        val missing = ModuleDraft(
            title = "M",
            blocks = listOf(BlockDraft(type = "chart")),
        )
        assertTrue(
            validateModule(missing).any {
                it.code == DraftIssueCode.CONTENT_MISSING && it.isError
            },
        )
    }

    @Test
    fun typedContentSurvivesDraftEnvelopeAndOldPayloadDecodes() {
        val module = ModuleDraft(
            title = "M",
            blocks = listOf(
                BlockDraft(
                    type = "timeline",
                    content = defaultBlockContent("timeline"),
                ),
            ),
        )
        val decoded = module.toEnvelope("module:${module.id}", 1L)
            .decodeModule()
        assertNotNull(decoded)
        assertEquals(
            module.blocks[0].content, decoded!!.blocks[0].content,
        )
        // Pre-form autosave: boolean STEM flags, removed deck fields and
        // contentJson-only blocks still decode (unknown keys ignored).
        val oldDeck = DeckDraft(title = "Old").toEnvelope("deck:x", 1L)
        val payload = """
            {"existingDeckId":"deck-1","title":"Old","isSTEM":true,
             "learningPathJson":"{}","hasUncarriedFields":true,
             "questions":[]}
        """.trimIndent()
        val recovered = oldDeck.copy(payloadJson = payload).decodeDeck()
        assertNotNull(recovered)
        assertEquals(true, recovered!!.isSTEM)
        assertEquals("deck-1", recovered.existingDeckId)
    }

    @Test
    fun switchingStructuredTypesSeedsWithoutDestroying() {
        val timeline = defaultBlockContent("timeline")!!
        val chart = timeline.seededFor("chart")
        assertEquals(timeline.timelineEvents, chart.timelineEvents)
        assertEquals(2, chart.chartPoints.size)
        val back = chart.seededFor("timeline")
        assertEquals(timeline.timelineEvents, back.timelineEvents)
        assertEquals(chart.chartPoints, back.chartPoints)
    }
}

class BlockFormValidationTest {

    private fun codes(type: String, content: BlockContentDraft) =
        validateBlockContent(
            type, content, IssueLocator(LocatorKind.BLOCK, 1),
        )

    @Test
    fun everyStructuredTypeRejectsBlankRequiredContent() {
        STRUCTURED_BLOCK_TYPES.forEach { type ->
            val issues = codes(type, BlockContentDraft())
            assertTrue(
                "$type blank content must error: $issues",
                issues.errors().isNotEmpty(),
            )
        }
    }

    @Test
    fun chartRules() {
        val pieNegative = BlockContentDraft(
            chartType = "pie",
            chartPoints = listOf(
                ChartPointDraft("A", "-1"), ChartPointDraft("B", "2"),
            ),
        )
        assertTrue(
            codes("chart", pieNegative).any {
                it.code == DraftIssueCode.CONTENT_VALUE_INVALID
            },
        )
        val pieZero = pieNegative.copy(
            chartPoints = listOf(
                ChartPointDraft("A", "0"), ChartPointDraft("B", "0"),
            ),
        )
        assertTrue(codes("chart", pieZero).errors().isNotEmpty())
        val notNumeric = pieNegative.copy(
            chartType = "bar",
            chartPoints = listOf(
                ChartPointDraft("A", "many"), ChartPointDraft("B", "2"),
            ),
        )
        assertTrue(codes("chart", notNumeric).errors().isNotEmpty())
        val duplicateLabels = notNumeric.copy(
            chartPoints = listOf(
                ChartPointDraft("A", "1"), ChartPointDraft(" a ", "2"),
            ),
        )
        assertTrue(
            codes("chart", duplicateLabels).any {
                it.code == DraftIssueCode.CONTENT_DUPLICATE
            },
        )
        val badAnswer = BlockContentDraft(
            chartType = "bar",
            chartPoints = listOf(
                ChartPointDraft("A", "1"), ChartPointDraft("B", "2"),
            ),
            chartQuestions = listOf(
                ChoiceQuestionDraft(
                    question = "Bigger?",
                    options = listOf("A", "B"),
                    answer = "C",
                ),
            ),
        )
        assertTrue(
            codes("chart", badAnswer).any {
                it.code == DraftIssueCode.CONTENT_ANSWER_NOT_IN_OPTIONS
            },
        )
    }

    @Test
    fun readingPassageLineRules() {
        val outOfRange = BlockContentDraft(
            passage = "One.\nTwo.",
            passageQuestions = listOf(
                ChoiceQuestionDraft(
                    question = "Q?",
                    options = listOf("A", "B"),
                    answer = "A",
                    lineStart = "2",
                    lineEnd = "9",
                ),
            ),
        )
        assertTrue(
            codes("reading-passage", outOfRange).any {
                it.code == DraftIssueCode.CONTENT_VALUE_INVALID
            },
        )
        val reversed = outOfRange.copy(
            passageQuestions = listOf(
                outOfRange.passageQuestions[0].copy(
                    lineStart = "2", lineEnd = "1",
                ),
            ),
        )
        assertTrue(codes("reading-passage", reversed).errors().isNotEmpty())
        val badOffset = BlockContentDraft(
            passage = "Text.", lineOffset = "-3",
        )
        assertTrue(codes("reading-passage", badOffset).errors().isNotEmpty())
    }

    @Test
    fun comparisonTableRules() {
        val oneColumn = BlockContentDraft(
            tableColumns = listOf("Only"),
            tableRows = listOf(TableRowDraft("Row", listOf("x"))),
        )
        assertTrue(
            codes("comparison-table", oneColumn).errors().isNotEmpty(),
        )
        val duplicateColumns = BlockContentDraft(
            tableColumns = listOf("A", "a"),
            tableRows = listOf(TableRowDraft("", listOf("x", "y"))),
        )
        val issues = codes("comparison-table", duplicateColumns)
        assertTrue(issues.any { it.code == DraftIssueCode.CONTENT_DUPLICATE })
        assertTrue(
            issues.any { it.code == DraftIssueCode.CONTENT_FIELD_BLANK },
        )
    }

    @Test
    fun warningsStayWarnings() {
        val scenario = BlockContentDraft(
            scenarioSituation = "S",
            scenarioChoices = listOf(
                ScenarioChoiceDraft("A", "ok", "okay"),
                ScenarioChoiceDraft("B", "bad", "poor"),
            ),
        )
        val scenarioIssues = codes("scenario", scenario)
        assertTrue(scenarioIssues.errors().isEmpty())
        assertTrue(
            scenarioIssues.any { it.code == DraftIssueCode.CONTENT_NO_BEST },
        )
        val flowchart = BlockContentDraft(
            flowSteps = listOf(
                FlowStepDraft(label = "Decide?", kind = "decision"),
            ),
        )
        assertTrue(
            codes("flowchart", flowchart).any {
                it.code == DraftIssueCode.CONTENT_BRANCH_MISSING &&
                    !it.isError
            },
        )
        val formula = BlockContentDraft(latex = "\$a+b\$")
        assertTrue(
            codes("formula", formula).any {
                it.code == DraftIssueCode.CONTENT_FORMULA_DELIMITERS &&
                    !it.isError
            },
        )
        val vocab = BlockContentDraft(
            vocabEntries = listOf(
                VocabEntryDraft(word = "cell", definition = "unit"),
                VocabEntryDraft(word = "Cell", definition = "room"),
            ),
        )
        assertTrue(
            codes("vocabulary", vocab).any {
                it.code == DraftIssueCode.CONTENT_DUPLICATE_WORD &&
                    !it.isError
            },
        )
    }
}

class DeckUpdateMappingDraftTest {

    @Test
    fun deckDraftCarriesPreservedFieldsAndNullableFlags() {
        val deck = Deck(
            id = DeckId("deck-1"),
            title = "Bio",
            subject = "Science",
            description = "Cells",
            color = "var(--deck-2)",
            tags = listOf("cells"),
            favorite = true,
            isSTEM = true,
            needsEquations = null,
            needsGraphs = false,
            labelIds = listOf("label-1"),
            linkedModuleIds = listOf("module-1"),
            questions = listOf(
                Question(
                    id = QuestionId("q1"),
                    type = QuestionType.MULTIPLE_CHOICE,
                    question = "Unit of life?",
                    answer = "Cell",
                    options = listOf("Cell", "Atom"),
                ),
            ),
        )
        val draft = deck.toDraft()
        assertEquals("deck-1", draft.existingDeckId)
        assertEquals("var(--deck-2)", draft.color)
        assertEquals(listOf("label-1"), draft.labelIds)
        assertEquals(listOf("module-1"), draft.linkedModuleIds)
        assertTrue(draft.favorite)
        assertTrue(draft.hasPreservedFields)
        assertEquals(true, draft.isSTEM)
        assertNull(draft.needsEquations)
        assertEquals(false, draft.needsGraphs)
        // No-op edit maps back to the same editable content.
        val update = draft.toDeckContentUpdate()
        assertEquals("Bio", update.title)
        assertEquals("Science", update.subject)
        assertEquals("Cells", update.description)
        assertEquals(listOf("cells"), update.tags)
        assertEquals(true, update.isSTEM)
        assertNull(update.needsEquations)
        assertEquals(false, update.needsGraphs)
        assertEquals(listOf("q1"), update.questions.map { it.id.value })
        assertEquals("Cell", update.questions[0].answer)
    }

    @Test
    fun questionModelMappingKeepsTypeOwnedFieldsAndTutorScope() {
        val flashcard = QuestionDraft(
            id = "q1", type = "flashcard",
            question = "Front", answer = "Back",
            options = listOf("stale"),
            tutorWhyCorrect = "dropped",
            tutorWhyWrong = listOf(WhyWrongDraft("x", "y")),
        ).toModel()
        assertTrue(flashcard.options.isEmpty())
        assertNull(flashcard.tutor?.whyCorrect)
        assertTrue(flashcard.tutor?.whyWrong.isNullOrEmpty())

        val trueFalse = QuestionDraft(
            id = "q2", type = "true-false",
            question = "Sky is blue.", answer = "TRUE",
            tutorWhyCorrect = "Scattering.",
        ).toModel()
        assertEquals(listOf("true", "false"), trueFalse.options)
        assertEquals("true", trueFalse.answer)
        assertEquals("Scattering.", trueFalse.tutor?.whyCorrect)
        assertFalse(trueFalse.answer.contains("null"))
    }
}
