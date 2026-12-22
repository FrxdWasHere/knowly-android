package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.LenientImportParser
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ModuleProgress
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabaseFactory
import io.github.frxdwashere.knowly.data.library.importing.StagedStructuredContent
import io.github.frxdwashere.knowly.data.library.importing.validateStagedStructured
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structured-content foundation (schema v3): DTO -> staged -> export
 * round-trips for module/course/cheat sheet, backup blob promotion
 * with stale-blob overlay protection, tolerant damaged-entry handling,
 * registry completeness, and migration statement shape. Pure JVM; the
 * migration SQL itself is executed against real SQLite in QA.
 */
class StructuredMappingTest {

    /** Module exercising all 17 block types + a checkpoint. */
    private val moduleJson = """
        {"id":"mod-science","title":"Science Module","subject":"Science",
         "difficulty":3,"favorite":true,"labelIds":["lbl-1"],
         "createdAt":1700000000000,"updatedAt":1700000005000,
         "blocks":[
           {"id":"b1","type":"markdown","markdown":"Ang tubig ay H2O.",
            "highlightedText":["H2O"]},
           {"id":"b2","type":"callout","tone":"tip","markdown":"Tandaan ito."},
           {"id":"b3","type":"example","markdown":"Halimbawa: yelo."},
           {"id":"b4","type":"image","url":"https://example.com/a.png",
            "alt":"Larawan"},
           {"id":"b5","type":"divider"},
           {"id":"b6","type":"activity","deckId":"deck-1"},
           {"id":"b7","type":"timeline","content":{"events":[
             {"date":"1900","label":"Simula"},{"date":"2000","label":"Wakas"}]}},
           {"id":"b8","type":"worked-problem","content":{
             "problem":"2+2?","steps":[{"title":"Add","body":"2+2=4"}],
             "answer":"4"}},
           {"id":"b9","type":"comparison-table","content":{
             "columns":["A","B"],
             "rows":[{"label":"Row","cells":["1","2"]}]}},
           {"id":"b10","type":"flowchart","content":{"steps":[
             {"label":"Start","kind":"start"},{"label":"End","kind":"end"}]}},
           {"id":"b11","type":"chart","content":{"chartType":"bar",
             "labels":["X","Y"],"values":[1,2]}},
           {"id":"b12","type":"reading-passage","content":{
             "passage":"Isang talata."}},
           {"id":"b13","type":"vocabulary","content":{"entries":[
             {"word":"tubig","definition":"water"}]}},
           {"id":"b14","type":"formula","content":{"latex":"E=mc^2",
             "variables":[{"symbol":"E","meaning":"energy"}]}},
           {"id":"b15","type":"mind-map","content":{"center":"Tubig",
             "branches":[{"label":"Anyo","children":["yelo","singaw"]}]}},
           {"id":"b16","type":"scenario","content":{"situation":"Uhaw ka.",
             "choices":[{"label":"Uminom","outcome":"Busog","verdict":"best"},
                        {"label":"Huwag","outcome":"Uhaw pa","verdict":"poor"}]}},
           {"id":"b17","type":"checkpoint","questionId":"q1"}],
         "questions":[
           {"id":"q1","type":"multiple-choice","question":"Formula ng tubig?",
            "answer":"H2O","options":["H2O","CO2"]}]}
    """.trimIndent()

    @Test fun moduleAllBlockTypesRoundTrip() {
        // Missing whyCorrect: lenient import accepts with warning.
        val parsed = LenientImportParser.parse(moduleJson)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val imported = moduleDtoToStructuredImport(parsed.module!!, nowMs = 999L)
        assertEquals(
            emptyList<String>(),
            validateStagedStructured(imported.structured, imported.questions),
        )
        assertEquals(17, imported.structured.blocks.size)
        assertEquals(
            17,
            imported.structured.blocks.map { it.type }.distinct().size,
        )
        val module = imported.structured.modules.single()
        assertEquals("mod-science", module.moduleId)
        assertTrue(module.favorite)
        assertEquals(listOf("lbl-1"), module.labelIds)
        assertEquals(1700000000000L, module.createdAtMs)
        assertEquals(1700000005000L, module.updatedAtMs)
        val checkpoint = imported.structured.blocks
            .single { it.type == "checkpoint" }
        assertEquals("q1", checkpoint.questionId)

        val exported = moduleToJson(
            module, imported.structured, imported.questions,
            includePayload = false,
        )
        val reparsed = LenientImportParser.parse(exported.toString())
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        assertEquals("mod-science", reparsed.module!!.id)
        assertEquals(17, reparsed.module!!.blocks.size)
        assertEquals(
            listOf("H2O"),
            reparsed.module!!.blocks.first().highlightedText,
        )

        // Model view carries typed structured payloads.
        val model = stagedToModule(
            module, imported.structured, imported.questions,
        )
        assertEquals(17, model.blocks.size)
        assertEquals(1, model.questions.size)
    }

    @Test fun courseAndCheatSheetRoundTripPreservingIds() {
        val courseJson = """
            {"id":"course-1","title":"Course","subject":"Science",
             "favorite":true,"labelIds":["lbl-9"],
             "createdAt":1700000000000,"updatedAt":1700000009000,
             "modules":[{"id":"cm-1","title":"Module 1","lessons":[
               {"id":"lesson-1","title":"Lesson 1","blocks":[
                 {"id":"cb1","type":"markdown","markdown":"Teksto."},
                 {"id":"cb2","type":"checkpoint","questionId":"cq1"}],
                "questions":[
                 {"id":"cq1","type":"true-false","question":"Bituin ang Araw.",
                  "answer":"true"}]}],
              "quiz":{"id":"quiz-1","title":"Quiz","questions":[
                {"id":"qq1","type":"flashcard","question":"Q?","answer":"A"}]}}],
             "finalExam":{"id":"final-1","title":"Final","questions":[
               {"id":"fq1","type":"flashcard","question":"Q2?","answer":"B"}]}}
        """.trimIndent()
        val parsedCourse = LenientImportParser.parse(courseJson)
        assertTrue(parsedCourse.report.errors.toString(), parsedCourse.isValid)
        val courseImport = courseDtoToStructuredImport(
            parsedCourse.course!!, nowMs = 999L,
        )
        assertEquals(
            emptyList<String>(),
            validateStagedStructured(
                courseImport.structured, courseImport.questions,
            ),
        )
        val course = courseImport.structured.courses.single()
        assertEquals("course-1", course.courseId)
        assertTrue(course.favorite)
        assertEquals(listOf("lbl-9"), course.labelIds)
        val exportedCourse = courseToJson(
            course, courseImport.structured, courseImport.questions,
            includePayload = false,
        )
        val reparsedCourse = LenientImportParser.parse(exportedCourse.toString())
        assertTrue(
            reparsedCourse.report.errors.toString(), reparsedCourse.isValid,
        )
        assertEquals("course-1", reparsedCourse.course!!.id)
        assertEquals(
            "lesson-1",
            reparsedCourse.course!!.modules[0].lessons[0].id,
        )

        val sheetJson = """
            {"id":"sheet-1","title":"Sheet","subject":"Science",
             "createdAt":1700000000000,"updatedAt":1700000003000,
             "sections":[{"id":"sec-1","title":"S1","points":[
               {"id":"pt-1","text":"Unang punto."},
               {"id":"pt-2","text":"Pangalawa."}]}]}
        """.trimIndent()
        val parsedSheet = LenientImportParser.parse(sheetJson)
        assertTrue(parsedSheet.report.errors.toString(), parsedSheet.isValid)
        val sheetImport = cheatSheetDtoToStructuredImport(
            parsedSheet.cheatSheet!!, nowMs = 999L,
        )
        assertEquals(
            listOf("pt-1", "pt-2"),
            sheetImport.structured.cheatPoints.map { it.pointId },
        )
        val exportedSheet = cheatSheetToJson(
            sheetImport.structured.cheatSheets.single(),
            sheetImport.structured,
            includePayload = false,
        )
        val reparsedSheet = LenientImportParser.parse(exportedSheet.toString())
        assertTrue(reparsedSheet.report.errors.toString(), reparsedSheet.isValid)
        assertEquals(
            listOf("pt-1", "pt-2"),
            reparsedSheet.cheatSheet!!.sections[0].points.map { it.id },
        )
    }

    @Test fun backupPromotionAndStaleBlobNeverResurrects() {
        val state = Json.parseToJsonElement(
            """
            {"version":9,"decks":[],
             "courses":[{"id":"course-1","title":"Course","favorite":true,
               "modules":[{"id":"cm-1","title":"M1","lessons":[
                 {"id":"lesson-1","title":"L1","blocks":[
                   {"id":"b1","type":"markdown","markdown":"Teksto."},
                   {"id":"b2","type":"checkpoint","questionId":"q1"}],
                  "questions":[{"id":"q1","type":"flashcard",
                    "question":"Q?","answer":"A"}]}]}],
               "futureCourseField":{"keep":1}}],
             "courseProgress":{"course-1":{"courseId":"course-1",
               "startedAt":1700000000000,"lastStudiedAt":1700000001000,
               "lessons":{"lesson-1":{"status":"in-progress",
                 "openedAt":1700000000000,"readFraction":0.5,
                 "srs":{"q1":{"ease":2.5,"interval":3,
                   "due":1700259200000,"reps":2,"lapses":0,
                   "lastReviewed":1700000000000,"streak":2}},
                 "notes":"tala","bookmarks":["b1"]}},
               "questionStats":{"q1":{"attempts":3,"correct":2,
                 "lastSeen":1700000001000}},
               "assessments":{}}},
             "modules":[],"moduleProgress":{},
             "cheatSheets":[{"id":"sheet-1","title":"Sheet","sections":[
               {"id":"sec-1","title":"S1","points":[
                 {"id":"pt-1","text":"Punto."}]}]}]}
            """.trimIndent(),
        ).jsonObject
        val imported = structuredFromBackupState(state)
        assertEquals(1, imported.structured.courses.size)
        assertEquals(1, imported.structured.cheatSheets.size)
        assertEquals(
            listOf("pt-1"),
            imported.structured.cheatPoints.map { it.pointId },
        )
        val progress = stagedToCourseProgress("course-1", imported.structured)
        assertEquals(0.5, progress!!.lessons.values.single().readFraction!!, 0.0)
        assertEquals(
            2,
            progress.lessons.values.single().srs.values.single().reps,
        )

        // Export with modelled rows + a stale blob: rows win, blob title
        // must not appear anywhere.
        val text = buildBackupExportText(
            BackupExportInput(
                decks = emptyList(),
                progress = Progress(),
                progressPayloadJson = null,
                settingsJson = null,
                opaqueBlobs = mapOf(
                    "state:courses" to
                        """[{"id":"course-1","title":"STALE BLOB TITLE"}]""",
                    BlobPromotionRegistry.PROMOTED_MARKER_KEY to "[]",
                ),
                historyEntryJson = emptyList(),
                structured = imported.structured,
                structuredQuestions = imported.questions,
                appVersion = "0.1.0-dev",
                createdAtIso = "2026-12-20T00:00:00Z",
            ),
        )
        assertFalse(text.contains("STALE BLOB TITLE"))
        assertTrue(text.contains("futureCourseField"))
        val exportedState = Json.parseToJsonElement(text).jsonObject
            .getValue("state").jsonObject
        assertEquals(
            "Course",
            exportedState.getValue("courses").jsonArray[0].jsonObject
                .getValue("title").jsonPrimitive.content,
        )
        assertEquals(
            1,
            exportedState.getValue("cheatSheets").jsonArray.size,
        )

        // Legacy pre-promotion export (structured = null): blob is the
        // only copy and must still be emitted, not lost.
        val legacyText = buildBackupExportText(
            BackupExportInput(
                decks = emptyList(),
                progress = Progress(),
                progressPayloadJson = null,
                settingsJson = null,
                opaqueBlobs = mapOf(
                    "state:courses" to
                        """[{"id":"course-9","title":"Legacy Course"}]""",
                ),
                historyEntryJson = emptyList(),
                structured = null,
                appVersion = "0.1.0-dev",
                createdAtIso = "2026-12-20T00:00:00Z",
            ),
        )
        assertTrue(legacyText.contains("Legacy Course"))

        // Promoted-but-empty (user deleted everything): empty rows win
        // over a stale blob.
        val emptyText = buildBackupExportText(
            BackupExportInput(
                decks = emptyList(),
                progress = Progress(),
                progressPayloadJson = null,
                settingsJson = null,
                opaqueBlobs = mapOf(
                    "state:courses" to
                        """[{"id":"course-1","title":"STALE BLOB TITLE"}]""",
                ),
                historyEntryJson = emptyList(),
                structured = StagedStructuredContent(),
                appVersion = "0.1.0-dev",
                createdAtIso = "2026-12-20T00:00:00Z",
            ),
        )
        assertFalse(emptyText.contains("STALE BLOB TITLE"))
    }

    @Test fun tolerantBackupDropsDamagedEntriesKeepsOrphanProgress() {
        val state = Json.parseToJsonElement(
            """
            {"modules":[{"id":"mod-1","title":"M","difficulty":2,"blocks":[
               {"id":"b1","type":"markdown","markdown":"Teksto dito.",
                "highlightedText":["wala ito","Teksto"]},
               {"id":"b2","type":"checkpoint","questionId":"q-missing"},
               {"id":"b3","type":"hologram","payload":{"x":1}}],
              "questions":[]}],
             "moduleProgress":{"ghost-module":{"status":"completed",
               "readFraction":1.0,"questionStats":{}}}}
            """.trimIndent(),
        ).jsonObject
        val imported = structuredFromBackupState(state)
        // Dangling checkpoint dropped + counted; unknown block type kept
        // verbatim; invalid highlight filtered, verbatim one kept.
        assertTrue(imported.droppedEntries >= 1)
        val types = imported.structured.blocks.map { it.type }
        assertFalse("checkpoint" in types)
        assertTrue("hologram" in types)
        assertEquals(
            listOf("Teksto"),
            imported.structured.blocks.first { it.type == "markdown" }
                .highlightedText,
        )
        // Orphan progress survives (content may return on re-import).
        assertEquals(
            listOf("ghost-module"),
            imported.structured.moduleProgress.map { it.moduleId },
        )
    }

    @Test fun registryClassifiesEveryAppStateFieldExactlyOnce() {
        assertEquals(
            BlobPromotionRegistry.appStateFields.toSet(),
            BlobPromotionRegistry.classification.keys,
        )
        assertEquals(
            BlobPromotionRegistry.appStateFields.size,
            BlobPromotionRegistry.appStateFields.distinct().size,
        )
        for (field in BlobPromotionRegistry.structuredFields) {
            assertTrue(field, BlobPromotionRegistry.isModelled(field))
            assertFalse(
                field,
                BlobPromotionRegistry.shouldEmitBlob(field, hasModelledValue = true),
            )
            assertTrue(
                field,
                BlobPromotionRegistry.shouldEmitBlob(field, hasModelledValue = false),
            )
        }
    }

    @Test fun migrationStatementsCoverStructuredTablesAndBackfill() {
        val statements = KnowlyDatabaseFactory.MIGRATION_2_3_STATEMENTS
        val joined = statements.joinToString("\n")
        for (table in listOf(
            "courses", "course_sources", "course_modules", "lessons",
            "assessments", "modules", "content_blocks", "cheat_sheets",
            "cheat_sections", "cheat_points", "course_progress",
            "lesson_progress", "module_progress",
            "checkpoint_question_stats", "assessment_results",
            "checkpoint_srs",
        )) {
            assertTrue(table, joined.contains("CREATE TABLE IF NOT EXISTS `$table`"))
        }
        assertTrue(joined.contains("ADD COLUMN owner_kind"))
        assertTrue(joined.contains("UPDATE questions SET owner_id = deck_id"))
        assertTrue(
            joined.contains(
                "index_questions_generation_id_owner_kind_owner_id",
            ),
        )
        // Additive only: no drops, no table rebuilds.
        assertFalse(joined.contains("DROP TABLE"))
    }

    @Test
    fun `module checkpoint srs round-trips staged and backup json`() {
        val card = SrsCard(
            ease = 2.6, intervalDays = 3.0, dueMs = 9_000L,
            reps = 2, lapses = 0, lastReviewedMs = 1_000L, streak = 2,
        )
        val progress = ModuleProgress(
            moduleId = ModuleId("mod-1"),
            srs = mapOf(QuestionId("eq1") to card),
        )
        val staged = moduleProgressToStaged(
            progress, StagedStructuredContent(),
        )
        assertEquals(1, staged.checkpointSrs.size)
        assertEquals("module:mod-1", staged.checkpointSrs[0].courseId)
        val back = stagedToModuleProgress("mod-1", staged)
        assertEquals(card, back!!.srs.getValue(QuestionId("eq1")))
        // Backup JSON carries the additive srs object.
        val json = moduleProgressToJson(staged).toString()
        assertTrue(json.contains("\"srs\""))
        assertTrue(json.contains("\"eq1\""))
        // A course with the same id never sees the module card.
        val course = stagedToCourseProgress("mod-1", staged)
        assertTrue(course == null || course.lessons.isEmpty())
    }

    @Test fun backupPoolAuthoredOrderAndBlankExamIdsRoundTrip() {
        // Interleaved native + exam-grade pool in a backup module,
        // one exam-grade question with no id at all.
        val state = Json.parseToJsonElement(
            """
            {"modules":[{"id":"mod-1","title":"M","difficulty":2,
              "blocks":[],
              "questions":[
                {"id":"n0","type":"flashcard","question":"Q0?","answer":"A0"},
                {"id":"e1","type":"computation","question":"6*7?",
                 "answer":"42","numeric":{"value":42}},
                {"id":"n2","type":"flashcard","question":"Q2?","answer":"A2"},
                {"type":"computation","question":"6*8?",
                 "answer":"48","numeric":{"value":48}},
                {"id":"n4","type":"flashcard","question":"Q4?","answer":"A4"}
              ]}],
             "moduleProgress":{},"courses":[],"cheatSheets":[]}
            """.trimIndent(),
        ).jsonObject
        val imported = structuredFromBackupState(state)
        // Native sort indices share the authored axis (gaps where
        // the exam-grade questions sit).
        assertEquals(
            listOf("n0" to 0, "n2" to 2, "n4" to 4),
            imported.questions.map { it.questionId to it.sortIndex },
        )
        assertEquals(2, imported.preservedExamQuestions.size)
        // Single-file export reproduces the authored interleaving;
        // the blank-id question exports with its minted stable id
        // and no internal position mirror.
        val module = imported.structured.modules.single()
        val exported = moduleToJson(
            module,
            imported.structured,
            imported.questions,
            includePayload = false,
            preserved = imported.preservedExamQuestions,
        )
        val exportedQuestions = exported.getValue("questions").jsonArray
            .map { it.jsonObject }
        assertEquals(
            listOf("n0", "e1", "n2", "mod-1-exam-4", "n4"),
            exportedQuestions.map {
                it.getValue("id").jsonPrimitive.content
            },
        )
        assertTrue(
            exportedQuestions.none {
                "__knowlyAuthoredPosition" in it
            },
        )
        // Re-importing the exported pool is idempotent: same ids,
        // same positions, no duplicates resurrect.
        val reimported = structuredFromBackupState(
            JsonObject(
                mapOf(
                    "modules" to JsonArray(listOf(exported)),
                ),
            ),
        )
        assertEquals(
            imported.preservedExamQuestions.toString(),
            reimported.preservedExamQuestions.toString(),
        )
        assertEquals(
            imported.questions.map { it.questionId to it.sortIndex },
            reimported.questions.map { it.questionId to it.sortIndex },
        )
    }
}
