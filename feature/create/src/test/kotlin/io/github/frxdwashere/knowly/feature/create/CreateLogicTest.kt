package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.contracts.LenientImportParser
import io.github.frxdwashere.knowly.core.contracts.StrictImportParser
import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.feature.create.ui.examGradeTypeLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DraftValidationTest {

    private fun mc(
        question: String = "2 + 2?",
        answer: String = "4",
        options: List<String> = listOf("3", "4", "5"),
        whyCorrect: String = "Two plus two is four.",
        whyWrong: List<WhyWrongDraft> = listOf(
            WhyWrongDraft("3", "Too small."),
            WhyWrongDraft("5", "Too big."),
        ),
    ) = QuestionDraft(
        type = "multiple-choice",
        question = question,
        answer = answer,
        options = options,
        tutorWhyCorrect = whyCorrect,
        tutorWhyWrong = whyWrong,
    )

    @Test
    fun validDeckHasNoIssues() {
        val deck = DeckDraft(title = "Math", questions = listOf(mc()))
        assertTrue(validateDeck(deck).isEmpty())
    }

    @Test
    fun blankTitleAndNoQuestionsAreErrors() {
        val issues = validateDeck(DeckDraft(title = " ", questions = emptyList()))
        assertTrue(issues.any { it.code == DraftIssueCode.TITLE_BLANK && it.isError })
        assertTrue(issues.any { it.code == DraftIssueCode.NO_QUESTIONS && it.isError })
    }

    @Test
    fun answerMustBeAnOption() {
        val deck = DeckDraft(
            title = "Math",
            questions = listOf(mc(answer = "6")),
        )
        assertTrue(
            validateDeck(deck).any {
                it.code == DraftIssueCode.ANSWER_NOT_IN_OPTIONS
            },
        )
    }

    @Test
    fun duplicateOptionsAndQuestionsAreErrors() {
        val deck = DeckDraft(
            title = "Math",
            questions = listOf(
                mc(options = listOf("4", "4", "5")),
                mc(),
            ),
        )
        val codes = validateDeck(deck).map { it.code }
        assertTrue(DraftIssueCode.OPTION_DUPLICATE in codes)
        assertTrue(DraftIssueCode.DUPLICATE_QUESTION in codes)
    }

    @Test
    fun tutorCoverageIsWarningNotError() {
        val deck = DeckDraft(
            title = "Math",
            questions = listOf(mc(whyCorrect = "", whyWrong = emptyList())),
        )
        val issues = validateDeck(deck)
        assertTrue(issues.errors().isEmpty())
        assertTrue(issues.any { it.code == DraftIssueCode.WHY_CORRECT_MISSING })
        assertTrue(issues.any { it.code == DraftIssueCode.WHY_WRONG_MISSING })
    }

    @Test
    fun multipleSelectRules() {
        val q = QuestionDraft(
            type = "multiple-select",
            question = "Pick primes",
            options = listOf("2", "3", "4"),
            correctOptions = listOf("2", "3", "4"),
            tutorWhyCorrect = "2 and 3 are prime.",
        )
        val issues = validateQuestions(listOf(q))
        assertTrue(issues.any { it.code == DraftIssueCode.CORRECT_ALL_OPTIONS })
    }

    @Test
    fun wordBankPlaceholderAndDistractors() {
        val q = QuestionDraft(
            type = "word-bank",
            question = "The ___ sat on the ___.",
            blanks = listOf("cat"),
            wordBank = listOf("cat", "dog"),
        )
        val codes = validateQuestions(listOf(q)).map { it.code }
        assertTrue(DraftIssueCode.PLACEHOLDER_MISMATCH in codes)
        assertTrue(DraftIssueCode.WORDBANK_DISTRACTORS in codes)
    }

    @Test
    fun fillBlankNeedsPlaceholder() {
        val q = QuestionDraft(
            type = "fill-blank", question = "Capital of France?",
            answer = "Paris",
        )
        assertTrue(
            validateQuestions(listOf(q))
                .any { it.code == DraftIssueCode.FILL_NO_PLACEHOLDER },
        )
    }

    @Test
    fun highlightMustBeExactSubstringOfOwnBlock() {
        val module = ModuleDraft(
            title = "Bio",
            blocks = listOf(
                BlockDraft(
                    type = "markdown",
                    markdown = "Plants make **food** via photosynthesis.",
                    highlightedText = listOf("Photosynthesis", "**food**"),
                ),
            ),
        )
        val codes = validateModule(module).map { it.code }
        // Case mismatch is not a substring; markup is forbidden.
        assertTrue(DraftIssueCode.HIGHLIGHT_NOT_SUBSTRING in codes)
        assertTrue(DraftIssueCode.HIGHLIGHT_MARKUP in codes)
    }

    @Test
    fun checkpointMustResolveInPool() {
        val module = ModuleDraft(
            title = "Bio",
            blocks = listOf(
                BlockDraft(type = "checkpoint", questionId = "missing"),
            ),
            questions = listOf(mc()),
        )
        assertTrue(
            validateModule(module)
                .any { it.code == DraftIssueCode.CHECKPOINT_UNRESOLVED },
        )
    }

    @Test
    fun cheatSheetCaps() {
        val sheet = CheatSheetDraft(
            title = "Chem",
            sections = (1..21).map {
                CheatSectionDraft(
                    title = "S$it",
                    points = (1..16).map { p -> CheatPointDraft(text = "p$p") },
                )
            },
        )
        val codes = validateCheatSheet(sheet).map { it.code }
        assertTrue(DraftIssueCode.TOO_MANY_SECTIONS in codes)
        assertTrue(DraftIssueCode.TOO_MANY_POINTS in codes)
    }

    @Test
    fun courseNeedsModulesAndLessons() {
        val course = CourseDraft(
            title = "X",
            modules = listOf(CourseModuleDraft(title = "M", lessons = emptyList())),
        )
        assertTrue(
            validateCourse(course).any { it.code == DraftIssueCode.NO_LESSONS },
        )
    }
}

class DraftMappingTest {

    @Test
    fun deckJsonPassesStrictImport() {
        val deck = DeckDraft(
            title = "Math Basics",
            subject = "Math",
            questions = listOf(
                QuestionDraft(
                    type = "multiple-choice",
                    question = "2 + 2?",
                    answer = "4",
                    options = listOf("3", "4", "5", "6"),
                    tutorWhyCorrect = "Two plus two is four.",
                    tutorWhyWrong = listOf(
                        WhyWrongDraft("3", "Too small."),
                        WhyWrongDraft("5", "Too big."),
                        WhyWrongDraft("6", "Way too big."),
                    ),
                ),
                QuestionDraft(
                    type = "true-false",
                    question = "The sky is blue.",
                    answer = "true",
                    tutorWhyCorrect = "Rayleigh scattering.",
                    tutorWhyWrong = listOf(
                        WhyWrongDraft("false", "It is blue on a clear day."),
                    ),
                ),
                QuestionDraft(
                    type = "word-bank",
                    question = "The ___ sat.",
                    blanks = listOf("cat"),
                    wordBank = listOf("cat", "dog", "fish"),
                ),
            ),
        )
        val result = StrictImportParser.parse(deck.toAuthoredJson())
        assertTrue(
            "strict errors: ${result.report.errors}",
            result.isValid,
        )
        assertEquals(3, result.deck?.questions?.size)
    }

    @Test
    fun deckJsonNeverEmitsNullsOrCrossTypeFields() {
        val deck = DeckDraft(
            title = "T",
            questions = listOf(
                QuestionDraft(
                    type = "flashcard",
                    question = "Front",
                    answer = "Back",
                    tutorWhyCorrect = "should be dropped",
                    tutorWhyWrong = listOf(WhyWrongDraft("x", "y")),
                ),
            ),
        )
        val json = deck.toAuthoredJson()
        assertFalse(json.contains("null"))
        assertFalse(json.contains("whyCorrect"))
        assertFalse(json.contains("whyWrong"))
        assertFalse(json.contains("\"options\""))
        assertTrue(StrictImportParser.parse(json).isValid)
    }

    @Test
    fun moduleJsonPassesStrictImportWithCheckpoint() {
        val question = QuestionDraft(
            id = "q-check-1",
            type = "multiple-choice",
            question = "What do plants absorb?",
            answer = "Carbon dioxide",
            options = listOf("Carbon dioxide", "Nitrogen", "Helium"),
            tutorWhyCorrect = "Photosynthesis uses CO2.",
            tutorWhyWrong = listOf(
                WhyWrongDraft("Nitrogen", "Plants do not absorb it directly."),
                WhyWrongDraft("Helium", "Inert gas."),
            ),
        )
        val module = ModuleDraft(
            title = "Photosynthesis",
            subject = "Science",
            difficulty = 2,
            blocks = listOf(
                BlockDraft(
                    type = "markdown",
                    markdown = "Plants absorb carbon dioxide from the air.",
                    highlightedText = listOf("carbon dioxide"),
                ),
                BlockDraft(type = "checkpoint", questionId = "q-check-1"),
                BlockDraft(
                    type = "vocabulary",
                    content = defaultBlockContent("vocabulary"),
                ),
            ),
            questions = listOf(question),
        )
        val result = StrictImportParser.parse(module.toAuthoredJson(nowMs = 1_000L))
        assertTrue("strict errors: ${result.report.errors}", result.isValid)
        assertEquals(module.id, result.module?.id)
    }

    @Test
    fun moduleExamCheckpointJsonPassesStrictImport() {
        val module = ModuleDraft(
            title = "Motion",
            subject = "Science",
            difficulty = 2,
            blocks = listOf(
                BlockDraft(type = "checkpoint", questionId = "eq1"),
            ),
            examQuestions = listOf(
                ExamQuestionDraft(
                    id = "eq1",
                    type = "computation",
                    question = "180 km in 2.5 h. Speed?",
                    answer = "72 km/h",
                    rawJson = """{"numeric":{"value":72,""" +
                        """"tolerance":0.5,"unit":"km/h"},"points":2}""",
                ),
            ),
            examQuestionsLoaded = true,
        )
        val result = StrictImportParser.parse(
            module.toAuthoredJson(nowMs = 1_000L),
        )
        assertTrue("strict errors: ${result.report.errors}", result.isValid)
        assertEquals(1, result.module!!.preservedExamQuestions.size)
    }

    @Test
    fun courseJsonPassesStrictImport() {
        val course = CourseDraft(
            title = "Science 10",
            subject = "Science",
            modules = listOf(
                CourseModuleDraft(
                    title = "Life",
                    lessons = listOf(
                        LessonDraft(
                            title = "Cells",
                            blocks = listOf(
                                BlockDraft(
                                    type = "markdown",
                                    markdown = "Cells are the unit of life.",
                                ),
                            ),
                        ),
                    ),
                    quiz = AssessmentDraft(
                        title = "Quiz",
                        questions = listOf(
                            QuestionDraft(
                                type = "short-answer",
                                question = "Unit of life?",
                                answer = "Cell",
                            ),
                        ),
                    ),
                ),
            ),
            finalExam = AssessmentDraft(
                title = "Final",
                questions = listOf(
                    QuestionDraft(
                        type = "short-answer",
                        question = "Unit of life?",
                        answer = "Cell",
                    ),
                ),
            ),
        )
        val result = StrictImportParser.parse(course.toAuthoredJson(nowMs = 2_000L))
        assertTrue("strict errors: ${result.report.errors}", result.isValid)
        assertEquals(course.id, result.course?.id)
    }

    @Test
    fun cheatSheetJsonPassesStrictImport() {
        val sheet = CheatSheetDraft(
            title = "Chem",
            subject = "Science",
            sections = listOf(
                CheatSectionDraft(
                    title = "Acids",
                    points = listOf(
                        CheatPointDraft(text = "pH < 7 is acidic"),
                        CheatPointDraft(text = "pH > 7 is basic"),
                    ),
                ),
            ),
        )
        val result = StrictImportParser.parse(sheet.toAuthoredJson(nowMs = 3_000L))
        assertTrue("strict errors: ${result.report.errors}", result.isValid)
        assertEquals(sheet.id, result.cheatSheet?.id)
    }

    @Test
    fun structuredTemplatesAreValidJsonObjects() {
        STRUCTURED_BLOCK_TYPES.forEach { type ->
            val module = ModuleDraft(
                title = "M",
                blocks = listOf(
                    BlockDraft(
                        type = type,
                        contentJson = structuredBlockTemplate(type),
                    ),
                ),
            )
            val result = StrictImportParser.parse(module.toAuthoredJson(0L))
            assertTrue(
                "$type template strict errors: ${result.report.errors}",
                result.isValid,
            )
        }
    }

    @Test
    fun authoredFileNameSlugs() {
        assertEquals(
            "deck-photosynthesis-grade-10.json",
            authoredFileName(ArtifactKind.DECK, "Photosynthesis: Grade 10!"),
        )
        assertEquals(
            "cheat-sheet-untitled.json",
            authoredFileName(ArtifactKind.CHEAT_SHEET, "!!!"),
        )
    }
}

class ForgePromptTest {

    @Test
    fun deckPromptCarriesContract() {
        val prompt = ForgePromptBuilder.build(
            ForgeRequest(
                kind = ArtifactKind.DECK,
                topic = "Photosynthesis",
                subject = "Science",
                gradeLevel = "Grade 10",
                targetCount = 30,
                sourceMaterial = "Lesson text here.",
            ),
        )
        assertTrue(prompt.contains("Photosynthesis"))
        assertTrue(prompt.contains("Exactly 30 questions"))
        assertTrue(prompt.contains("NEVER use JSON null"))
        assertTrue(prompt.contains("whyCorrect"))
        assertTrue(prompt.contains("FORBIDDEN"))
        assertTrue(prompt.contains("Distribute multiple-choice correct answers"))
        // Web 1f31f7c completeness rules ride every Forge prompt.
        assertTrue(prompt.contains("COMPLETE question object"))
        assertTrue(prompt.contains("complete optional fields"))
        assertTrue(prompt.contains("audit the output against the requested"))
        assertTrue(prompt.contains("<<<SOURCE"))
        assertTrue(prompt.contains("Lesson text here."))
        assertTrue(prompt.contains("JSON object only"))
    }

    @Test
    fun filipinoContentLanguage() {
        val prompt = ForgePromptBuilder.build(
            ForgeRequest(kind = ArtifactKind.MODULE, contentLanguage = "fil"),
        )
        assertTrue(prompt.contains("in Filipino"))
        assertTrue(prompt.contains("highlightedText"))
        assertTrue(prompt.contains("ALWAYS a JSON array"))
        assertTrue(prompt.contains("checkpoint"))
    }

    @Test
    fun everyKindHasSchema() {
        ArtifactKind.entries.forEach { kind ->
            val prompt = ForgePromptBuilder.build(ForgeRequest(kind = kind))
            assertTrue(kind.name, prompt.contains("\"title\""))
            assertTrue(kind.name, prompt.contains("STRICT FORMAT RULES"))
        }
        val cheat = ForgePromptBuilder.build(
            ForgeRequest(kind = ArtifactKind.CHEAT_SHEET, targetCount = 8),
        )
        assertTrue(cheat.contains("Exactly 8 sections"))
        assertTrue(cheat.contains("at most 15 points"))
    }

    @Test
    fun examPromptCarriesAll29Types() {
        val prompt = ForgePromptBuilder.build(
            ForgeRequest(
                kind = ArtifactKind.EXAM,
                topic = "Cell biology",
                targetCount = 30,
            ),
        )
        assertTrue(prompt.contains("Proper Exam"))
        assertTrue(prompt.contains("Exactly 30 questions"))
        assertTrue(prompt.contains("EXAM OBJECT"))
        assertTrue(prompt.contains("\"sections\""))
        assertTrue(prompt.contains("\"timeLimitMinutes\""))
        for (type in listOf(
            "passage-set", "cloze-passage", "table-interpretation",
            "chart-reading", "multi-part", "computation",
            "error-spotting", "sentence-correction", "assertion-reason",
            "case-set", "source-analysis", "diagram-labelling",
            "odd-one-out", "ranking", "two-tier", "confidence-mc",
            "grid-selection", "short-response", "essay",
            "practical-task",
        )) {
            assertTrue(type, prompt.contains(type))
        }
        assertTrue(prompt.contains("rubric"))
        assertTrue(prompt.contains("NEVER use JSON null"))
    }

    @Test
    fun learningPathOnlyWhenRequested() {
        val with = ForgePromptBuilder.build(
            ForgeRequest(kind = ArtifactKind.DECK, includeLearningPath = true),
        )
        val without = ForgePromptBuilder.build(
            ForgeRequest(kind = ArtifactKind.DECK, includeLearningPath = false),
        )
        assertTrue(with.contains("LEARNING PATH"))
        assertFalse(without.contains("LEARNING PATH (include"))
    }
}

class ForgeReturnTest {

    private val validDeck = """
        {"title":"Math","subject":"Math","questions":[
          {"type":"multiple-choice","question":"2+2?","answer":"4",
           "options":["3","4"],"difficulty":"easy",
           "tutor":{"whyCorrect":"Two plus two.",
                    "whyWrong":[{"option":"3","why":"Too small."}]}}
        ]}
    """.trimIndent()

    @Test
    fun extractsCleanJson() {
        val extracted = ForgeReturnParser.extract(validDeck)
        assertNotNull(extracted)
        assertFalse(extracted!!.hadFence)
        assertFalse(extracted.hadProse)
    }

    @Test
    fun extractsFencedJsonWithProse() {
        val reply = "Here is your deck!\n```json\n$validDeck\n```\nHope it helps."
        val extracted = ForgeReturnParser.extract(reply)
        assertNotNull(extracted)
        assertTrue(extracted!!.hadFence)
        assertTrue(extracted.hadProse)
        assertTrue(StrictImportParser.parse(extracted.jsonText).isValid)
    }

    @Test
    fun extractsJsonBuriedInProse() {
        val reply = "Sure! $validDeck Let me know if you want more."
        val analysis = ForgeAnalyzer.analyze(reply)
        assertEquals(DetectedKind.DECK, analysis.preview?.detected)
        assertTrue(analysis.meetsStrictContract)
        assertTrue(analysis.canImport)
        assertEquals(1, analysis.preview?.questionCount)
    }

    @Test
    fun previewCountsPreservedExamGradePool() {
        // Exam-grade questions stage through the preserved side
        // channel, not the DTO question list; the preview counts
        // the whole pool the import will land.
        val computation = """
            {"id":"eq1","type":"computation",
             "question":"180 km in 2.5 h. Speed?",
             "numeric":{"value":72,"tolerance":0.5,"unit":"km/h"},
             "points":2}
        """.trimIndent()
        val deck = ForgeAnalyzer.analyze(
            """
            {"title":"Math","subject":"Math","questions":[
              {"type":"multiple-choice","question":"2+2?","answer":"4",
               "options":["3","4"],"difficulty":"easy",
               "tutor":{"whyCorrect":"Two plus two.",
                        "whyWrong":[{"option":"3","why":"Too small."}]}},
              $computation
            ]}
            """.trimIndent(),
        )
        assertTrue(deck.canImport)
        assertEquals(2, deck.preview?.questionCount)
        assertEquals(
            mapOf("multiple-choice" to 1, "computation" to 1),
            deck.preview?.questionTypes,
        )

        val module = ForgeAnalyzer.analyze(
            """
            {"title":"M","difficulty":2,
             "blocks":[{"type":"checkpoint","questionId":"eq1"}],
             "questions":[$computation]}
            """.trimIndent(),
        )
        assertEquals(1, module.preview?.questionCount)
        assertEquals(
            mapOf("computation" to 1), module.preview?.questionTypes,
        )

        val course = ForgeAnalyzer.analyze(
            """
            {"title":"C","modules":[
              {"title":"Mod","lessons":[
                {"title":"L",
                 "blocks":[{"type":"checkpoint","questionId":"eq1"}],
                 "questions":[$computation]}],
               "quiz":{"title":"Quiz","questions":[$computation]}}],
             "finalExam":{"title":"Final","questions":[$computation]}}
            """.trimIndent(),
        )
        assertEquals(3, course.preview?.questionCount)
        assertEquals(
            mapOf("computation" to 3), course.preview?.questionTypes,
        )
        // The breakdown labels span the preserved pool too: every
        // exam-grade wire gets its registry label (EN/FIL), native
        // and unknown wires keep the resource-label path.
        assertEquals(
            "Computation", examGradeTypeLabel("computation", false),
        )
        assertEquals(
            "Pagkukuwenta", examGradeTypeLabel("computation", true),
        )
        assertEquals(
            "Diagram Labelling",
            examGradeTypeLabel("diagram-labelling", false),
        )
        assertNull(examGradeTypeLabel("multiple-choice", false))
        assertNull(examGradeTypeLabel("hologram", false))
    }

    @Test
    fun noJsonIsHonest() {
        val analysis = ForgeAnalyzer.analyze("I cannot do that.")
        assertNull(analysis.extracted)
        assertFalse(analysis.canImport)
    }

    @Test
    fun lenientPassStrictFailIsDistinguished() {
        // Missing whyCorrect: strict generator contract fails,
        // lenient import accepts with warnings.
        val json = """
            {"title":"Math","questions":[
              {"type":"multiple-choice","question":"2+2?","answer":"4",
               "options":["3","4"]}
            ]}
        """.trimIndent()
        val analysis = ForgeAnalyzer.analyze(json)
        assertFalse(analysis.meetsStrictContract)
        assertTrue(analysis.canImport)
        assertTrue(
            analysis.strictReport!!.errors.any { it.code == "WHYCORRECT_MISSING" },
        )
        assertTrue(LenientImportParser.parse(json).isValid)
    }

    @Test
    fun nullWhyCorrectIsStrictError() {
        val json = """
            {"title":"Math","questions":[
              {"type":"fill-blank","question":"2+___=4","answer":"2",
               "tutor":{"whyCorrect":null}}
            ]}
        """.trimIndent()
        val analysis = ForgeAnalyzer.analyze(json)
        assertFalse(analysis.meetsStrictContract)
        assertTrue(
            analysis.strictReport!!.errors.any { it.code == "NULL_VALUE" },
        )
    }

    @Test
    fun detectsModuleCourseCheatSheet() {
        val module = ForgeAnalyzer.analyze(
            """{"title":"M","difficulty":2,"blocks":[
                {"type":"markdown","markdown":"Hello."}],"questions":[]}""",
        )
        assertEquals(DetectedKind.MODULE, module.preview?.detected)
        assertEquals(1, module.preview?.blockCount)

        val course = ForgeAnalyzer.analyze(
            """{"title":"C","modules":[{"title":"Mod","lessons":[
                {"title":"L","blocks":[
                  {"type":"markdown","markdown":"Hi."}]}]}]}""",
        )
        assertEquals(DetectedKind.COURSE, course.preview?.detected)
        assertEquals(1, course.preview?.lessonCount)

        val cheat = ForgeAnalyzer.analyze(
            """{"title":"S","sections":[{"title":"A","points":[
                {"text":"one"},{"text":"two"}]}]}""",
        )
        assertEquals(DetectedKind.CHEAT_SHEET, cheat.preview?.detected)
        assertEquals(2, cheat.preview?.pointCount)
    }

    @Test
    fun detectsBackup() {
        val analysis = ForgeAnalyzer.analyze(
            """{"kind":"knowly-backup","version":2,"state":{}}""",
        )
        assertTrue(analysis.isBackup)
        assertEquals(DetectedKind.BACKUP, analysis.preview?.detected)
    }

    @Test
    fun balancedSpanIgnoresBracesInStrings() {
        val reply = """prefix {"title":"a } brace","questions":[
            {"type":"flashcard","question":"f","answer":"b"}]} suffix"""
        val analysis = ForgeAnalyzer.analyze(reply)
        assertEquals(DetectedKind.DECK, analysis.preview?.detected)
        assertTrue(analysis.canImport)
    }
}

class ProductivityLogicTest {

    @Test
    fun levelCurveMatchesWeb() {
        assertEquals(1, levelFromXp(0).level)
        assertEquals(1, levelFromXp(99).level)
        val level2 = levelFromXp(100)
        assertEquals(2, level2.level)
        assertEquals(0L, level2.intoLevelXp)
        // Level 2 needs round(100 * 2^1.35) = 255.
        assertEquals(255L, level2.neededXp)
        // Web #122: absurd imported XP saturates, never hangs.
        assertEquals(1, levelFromXp(-100).level)
        assertEquals(
            levelFromXp(1_000_000_000_000_000L).level,
            levelFromXp(Long.MAX_VALUE).level,
        )
    }

    @Test
    fun achievementsFromRealProgress() {
        val progress = Progress(
            totalAnswered = 150,
            totalCorrect = 140,
            longestStreak = 7,
            bestCombo = 12,
            perfectQuizzes = 1,
        )
        val states = evaluateAchievements(
            AchievementInputs(progress, deckCount = 2, masteredDeckCount = 0),
        ).associateBy { it.def.id }
        assertTrue(states.getValue("first-deck").earned)
        assertTrue(states.getValue("hundred").earned)
        assertFalse(states.getValue("thousand").earned)
        assertTrue(states.getValue("streak-7").earned)
        assertTrue(states.getValue("combo-10").earned)
        assertTrue(states.getValue("perfect").earned)
        assertFalse(states.getValue("deck-master").earned)
        // Stored unlocks count even if live check regresses.
        val stored = evaluateAchievements(
            AchievementInputs(
                Progress(unlockedAchievements = listOf("night-owl")),
                deckCount = 0,
            ),
        ).first { it.def.id == "night-owl" }
        assertTrue(stored.earned)
    }

    @Test
    fun statsSummaryGoalAndConcepts() {
        val progress = Progress(
            lifetimeXp = 100,
            totalAnswered = 50,
            totalCorrect = 40,
            studyTimeMs = 3_600_000,
            studyDays = mapOf("2026-12-20" to 25, "2026-12-19" to 10),
            conceptStats = mapOf(
                " Cells " to ConceptStat(correct = 4, total = 5),
                "Cells" to ConceptStat(correct = 5, total = 5),
                "Forces" to ConceptStat(correct = 2, total = 10),
                "Tiny" to ConceptStat(correct = 1, total = 1),
            ),
        )
        val stats = summarizeStats(
            progress,
            dailyGoal = 20,
            todayKey = "2026-12-20",
            recentDayKeys = listOf("2026-12-19", "2026-12-20"),
        )
        assertEquals(25, stats.answeredToday)
        assertTrue(stats.goalMet)
        assertEquals(0.8f, stats.accuracy!!, 0.001f)
        assertEquals(60L, stats.studyMinutes)
        assertEquals("Cells", stats.strengths.first().concept)
        // Padded + unpadded keys merge into one 9/10 line.
        assertEquals(9, stats.strengths.first().correct)
        assertEquals(10, stats.strengths.first().total)
        assertEquals(1, stats.strengths.count { it.concept == "Cells" })
        assertEquals("Forces", stats.focusAreas.first().concept)
        assertEquals(2, stats.recentDays.size)
    }

    @Test
    fun heatLevels() {
        assertEquals(0, goalHeatLevel(0, 20))
        assertEquals(1, goalHeatLevel(5, 20))
        assertEquals(2, goalHeatLevel(10, 20))
        assertEquals(3, goalHeatLevel(20, 20))
        assertEquals(4, goalHeatLevel(40, 20))
    }
}


class ExamQuestionDraftTest {

    @Test
    fun rawOverlayPreservesStructuredPayload() {
        val draft = ExamQuestionDraft(
            id = "eq1",
            type = "computation",
            question = "6 * 8?",
            answer = "48",
            rawJson = """{"id":"eq1","type":"computation","question":"6*7?",
                "answer":"42","numeric":{"value":42,"tolerance":0.5},
                "futureField":{"keep":true}}""",
        )
        val raw = draft.toRawJson()
        assertTrue(raw.contains("\"question\":\"6 * 8?\""))
        assertTrue(raw.contains("\"numeric\""))
        assertTrue(raw.contains("\"futureField\""))
        // Blank optional fields never emit null/empty.
        assertFalse(raw.contains("\"explanation\""))
        assertFalse(raw.contains("null"))
    }

    @Test
    fun validateDeckFlagsBlankExamQuestion() {
        val deck = DeckDraft(
            title = "Math",
            questions = listOf(
                QuestionDraft(
                    type = "flashcard", question = "Q", answer = "A",
                ),
            ),
            examQuestions = listOf(ExamQuestionDraft(question = " ")),
        )
        assertTrue(
            validateDeck(deck).any {
                it.code == DraftIssueCode.QUESTION_BLANK &&
                    it.path.kind == LocatorKind.EXAM_QUESTION
            },
        )
    }
    @Test
    fun moduleCheckpointBlockResolvesToExamPool() {
        val exam = ExamQuestionDraft(
            id = "eq-1", type = "computation",
            question = "6 * 8?", answer = "48",
        )
        val module = ModuleDraft(
            title = "Bio",
            blocks = listOf(
                BlockDraft(type = "checkpoint", questionId = "eq-1"),
            ),
            examQuestions = listOf(exam),
            examQuestionsLoaded = true,
        )
        assertTrue(
            validateModule(module).errors().isEmpty(),
        )
        // Deleting the exam question leaves the block unresolved:
        // the author is told, never silently repointed.
        val orphaned = module.copy(examQuestions = emptyList())
        assertTrue(
            validateModule(orphaned).any {
                it.code == DraftIssueCode.CHECKPOINT_UNRESOLVED
            },
        )
    }

    @Test
    fun courseLessonAndAssessmentExamPoolsValidate() {
        val lesson = LessonDraft(
            title = "Cells",
            blocks = listOf(
                BlockDraft(type = "checkpoint", questionId = "eq-l"),
            ),
            examQuestions = listOf(
                ExamQuestionDraft(
                    id = "eq-l", type = "odd-one-out",
                    question = "Odd one?", answer = "Rock",
                ),
            ),
            examQuestionsLoaded = true,
        )
        val course = CourseDraft(
            title = "Science",
            modules = listOf(
                CourseModuleDraft(
                    title = "Unit 1",
                    lessons = listOf(lesson),
                    quiz = AssessmentDraft(
                        title = "Quiz",
                        examQuestions = listOf(
                            ExamQuestionDraft(
                                id = "eq-a", type = "essay",
                                question = " ",
                            ),
                        ),
                        examQuestionsLoaded = true,
                    ),
                ),
            ),
        )
        val issues = validateCourse(course)
        assertTrue(
            issues.any {
                it.code == DraftIssueCode.QUESTION_BLANK &&
                    it.path.kind == LocatorKind.EXAM_CHECKPOINT
            },
        )
        assertTrue(
            issues.none {
                it.code == DraftIssueCode.CHECKPOINT_UNRESOLVED
            },
        )
    }

    @Test
    fun examIdDuplicatingCheckpointIdIsAnError() {
        val module = ModuleDraft(
            title = "Bio",
            questions = listOf(
                QuestionDraft(
                    id = "same", type = "flashcard",
                    question = "Q", answer = "A",
                ),
            ),
            examQuestions = listOf(
                ExamQuestionDraft(
                    id = "same", type = "computation",
                    question = "1+1?", answer = "2",
                ),
            ),
            examQuestionsLoaded = true,
        )
        assertTrue(
            validateModule(module).any {
                it.code == DraftIssueCode.DUPLICATE_QUESTION_ID
            },
        )
    }

    @Test
    fun assessmentPoolOffersOnlyTheTwentyExamGradeTypes() {
        // The preserved side channel rejects the nine native
        // types on save, so the assessment add flow (like every
        // pool) offers exactly the 20 exam-grade wires; the
        // native nine are authored in the regular pool above it.
        assertEquals(20, EXAM_GRADE_TYPE_WIRES.size)
        assertEquals(20, EXAM_GRADE_TYPE_WIRES.distinct().size)
        val native = listOf(
            "multiple-choice", "multiple-select", "true-false",
            "fill-blank", "short-answer", "flashcard", "matching",
            "ordering", "word-bank",
        )
        assertTrue(EXAM_GRADE_TYPE_WIRES.none { it in native })
        // Every offered type seeds an editable payload form.
        EXAM_GRADE_TYPE_WIRES.forEach { wire ->
            val seeded = ExamQuestionDraft(payloadLoaded = true)
                .seededExamPayload(wire)
            assertEquals(wire, seeded.type)
            assertTrue(seeded.payloadLoaded)
        }
    }

    @Test
    fun newlyAuthoredAssessmentExamQuestionValidatesAndSerializes() {
        // Exactly what the assessment editor's add button creates,
        // then filled in through the payload form.
        val authored = ExamQuestionDraft(payloadLoaded = true)
            .seededExamPayload("odd-one-out")
            .copy(
                id = "eq-new",
                question = "Which is the odd one out?",
                options = listOf("Apple", "Banana", "Rock", "Mango"),
                answer = "Rock",
                points = "2.5",
            )
        val course = CourseDraft(
            title = "Science",
            modules = listOf(
                CourseModuleDraft(
                    title = "Unit 1",
                    lessons = listOf(
                        LessonDraft(
                            title = "Cells",
                            blocks = listOf(
                                BlockDraft(
                                    type = "markdown",
                                    markdown = "Hi.",
                                ),
                            ),
                        ),
                    ),
                    quiz = AssessmentDraft(
                        title = "Quiz",
                        examQuestions = listOf(authored),
                        examQuestionsLoaded = true,
                    ),
                ),
            ),
            finalExam = AssessmentDraft(
                title = "Final exam",
                examQuestions = listOf(
                    authored.copy(id = "eq-final"),
                ),
                examQuestionsLoaded = true,
            ),
        )
        assertTrue(validateCourse(course).errors().isEmpty())
        val raw = authored.toRawJson()
        assertTrue(raw.contains("\"type\":\"odd-one-out\""))
        assertTrue(raw.contains("\"answer\":\"Rock\""))
        assertTrue(raw.contains("\"points\":2.5"))
        assertTrue(raw.contains("\"options\""))
        // Blank optional fields never emit null/empty.
        assertFalse(raw.contains("null"))
    }

    @Test
    fun assessmentExamQuestionStrictValidation() {
        fun courseWith(exam: ExamQuestionDraft) = CourseDraft(
            title = "Science",
            modules = listOf(
                CourseModuleDraft(
                    title = "Unit 1",
                    lessons = listOf(
                        LessonDraft(
                            title = "Cells",
                            blocks = listOf(
                                BlockDraft(
                                    type = "markdown",
                                    markdown = "Hi.",
                                ),
                            ),
                        ),
                    ),
                    quiz = AssessmentDraft(
                        title = "Quiz",
                        questions = listOf(
                            QuestionDraft(
                                id = "native-1",
                                type = "flashcard",
                                question = "Q?",
                                answer = "A",
                            ),
                        ),
                        examQuestions = listOf(exam),
                        examQuestionsLoaded = true,
                    ),
                ),
            ),
        )
        // A native nine type can never enter the preserved pool.
        val native = ExamQuestionDraft(
            id = "eq-native", type = "multiple-choice",
            question = "2 + 2?", answer = "4",
            options = listOf("3", "4"), payloadLoaded = true,
        )
        assertTrue(
            validateCourse(courseWith(native)).any {
                it.code == DraftIssueCode.CONTENT_VALUE_INVALID &&
                    it.path.kind == LocatorKind.EXAM_CHECKPOINT
            },
        )
        // A freshly seeded but unfilled payload is refused, not
        // silently saved blank.
        val unfilled = ExamQuestionDraft(payloadLoaded = true)
            .seededExamPayload("grid-selection")
            .copy(question = "Pick the cells.")
        assertTrue(
            validateCourse(courseWith(unfilled)).errors()
                .isNotEmpty(),
        )
        // Ids stay unique across the native + exam-grade pools.
        val duplicate = ExamQuestionDraft(
            id = "native-1", type = "computation",
            question = "1 + 1?", answer = "2",
            numericValue = "2", payloadLoaded = true,
        )
        assertTrue(
            validateCourse(courseWith(duplicate)).any {
                it.code == DraftIssueCode.DUPLICATE_QUESTION_ID
            },
        )
    }
}
