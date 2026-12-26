package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.BackupParser
import io.github.frxdwashere.knowly.core.contracts.StrictImportParser
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.importing.validateStagedImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure mapping tests (Wave 3 slice A): DTO/backup/demo -> staged, and
 * export JSON re-parsed through the contracts parsers. No Android.
 */
class ImportExportMappingTest {

    private val strictDeckJson = """
        {
          "title": "Science 10 Essentials",
          "subject": "Science",
          "description": "Cells and forces.",
          "tags": ["science"],
          "isSTEM": true,
          "questions": [
            {
              "id": "q1", "type": "multiple-choice",
              "question": "A solution has a pH of 3. How is it classified?",
              "answer": "Acidic", "difficulty": "easy",
              "options": ["Acidic", "Neutral", "Basic"],
              "concept": "Acids and bases",
              "tutor": {
                "whyCorrect": "pH below 7 is acidic.",
                "whyWrong": [
                  {"option": "Neutral", "why": "Neutral is pH 7."},
                  {"option": "Basic", "why": "Basic is above 7."}
                ]
              }
            },
            {
              "type": "ordering",
              "question": "Order the steps.",
              "items": ["First", "Second", "Third"]
            },
            {
              "id": "q3", "type": "word-bank",
              "question": "The ___ is the powerhouse of the ___.",
              "blanks": ["mitochondrion", "cell"],
              "wordBank": ["mitochondrion", "cell", "nucleus", "ribosome"]
            }
          ]
        }
    """.trimIndent()

    private val backupJson = """
        {
          "kind": "knowly-backup",
          "version": 2,
          "manifest": {
            "version": 2, "appVersion": "5.3.0",
            "createdAt": "2026-12-19T00:00:00.000Z", "owner": "Synthetic Scholar",
            "counts": {"decks": 1, "cards": 2, "courses": 1, "modules": 1,
              "sessions": 1, "notebooks": 1, "notebookPages": 1,
              "restorePoints": 0, "modulePrintPages": 0},
            "byteSize": 1234
          },
          "state": {
            "version": 9,
            "onboardingComplete": true,
            "decks": [
              {
                "id": "deck-1", "title": "Agham", "subject": "Science",
                "description": "Synthetic.", "color": "var(--deck-1)",
                "tags": ["synthetic"], "createdAt": 1797638400000,
                "favorite": true,
                "questions": [
                  {"id": "q-mc", "type": "multiple-choice",
                   "question": "Kabisera?", "answer": "Maynila",
                   "options": ["Maynila", "Cebu"], "concept": "Heograpiya",
                   "customField": {"keep": "me"}},
                  {"id": "q-flash", "type": "flashcard",
                   "question": "Ano ang kabisera?", "answer": "Maynila"}
                ],
                "masteredIds": ["q-mc"],
                "bookmarks": ["q-flash"],
                "notes": {"q-mc": "Synthetic note"},
                "suspended": ["q-flash"],
                "srs": {"q-mc": {"ease": 2.5, "interval": 3,
                  "due": 1797897600000, "reps": 2, "lapses": 0,
                  "lastReviewed": 1797638400000, "streak": 2}},
                "learningPath": {"id": "path-1", "stages": []},
                "futureDeckField": 42
              }
            ],
            "courses": [{"id": "course-1", "title": "Course"}],
            "modules": [{"id": "module-1", "title": "Module"}],
            "settings": {"displayName": "Synthetic Scholar", "potatoMode": true,
              "theme": "dark"},
            "progress": {"xp": 355, "lifetimeXp": 355, "totalAnswered": 20,
              "totalCorrect": 15, "totalIncorrect": 4, "totalSkipped": 1,
              "studyTimeMs": 600000, "streak": 3, "longestStreak": 5,
              "lastStudyDay": "2026-12-19",
              "studyDays": {"2026-12-19": 10},
              "nightOwl": false, "earlyBird": true,
              "unlockedAchievements": ["first-deck"],
              "perfectQuizzes": 1, "quizzesCompleted": 2,
              "bestAccuracy": 90, "bestCombo": 6,
              "conceptStats": {"Kimika": {"correct": 4, "total": 5}},
              "futureProgressField": "keep"},
            "history": [{"id": "session-1", "deckId": "deck-1",
              "mode": "study", "answered": 10, "correct": 8, "skipped": 1,
              "durationMs": 300000, "xpEarned": 80, "percentage": 80,
              "createdAt": 1797638400000}],
            "futureStateField": {"nested": [1, 2, 3]}
          },
          "notes": {
            "notebooks": [{"id": "nb-1", "title": "Notebook"}],
            "pages": [{"id": "pg-1", "notebookId": "nb-1"}]
          },
          "localContent": {"restorePoints": [], "modulePrintPages": {}},
          "avatar": null,
          "wallpaper": null,
          "futureEnvelopeField": "keep-me"
        }
    """.trimIndent()

    // ------------------------------------------------------------ strict

    @Test fun strictDeckMapsToStagedWithDeterministicIds() {
        val parsed = StrictImportParser.parse(strictDeckJson)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = deckDtoToStagedImport(parsed.deck!!, nowMs = 1000L)

        assertEquals(emptyList<String>(), validateStagedImport(staged))
        assertEquals(1, staged.decks.size)
        // Identity is slug + content hash (C1), never slug alone.
        assertTrue(
            staged.decks[0].deckId,
            staged.decks[0].deckId.matches(
                Regex("deck-science-10-essentials-[0-9a-f]{16}"),
            ),
        )
        assertEquals("Science", staged.decks[0].subject)
        assertEquals(true, staged.decks[0].isStem)
        assertEquals(3, staged.questions.size)
        // Authored ids kept; missing id synthesized in authored order.
        assertEquals(
            listOf("q1", staged.decks[0].deckId + "-q2", "q3"),
            staged.questions.map { it.questionId },
        )
        // Payload is full structured JSON incl. tutor, answer canonical.
        val mc = parseJsonObjectOrNull(staged.questions[0].payloadJson)!!
        assertEquals("Acidic", mc.stringOrNull("answer"))
        assertNotNull(mc["tutor"])
        val ordering = parseJsonObjectOrNull(staged.questions[1].payloadJson)!!
        assertEquals("First | Second | Third", ordering.stringOrNull("answer"))
        assertTrue(staged.questions[0].searchBodyText.contains("Acids and bases"))
        // Re-import of the same titled deck replaces the same id.
        val again = deckDtoToStagedImport(parsed.deck!!, nowMs = 2000L)
        assertEquals(staged.decks[0].deckId, again.decks[0].deckId)
    }

    @Test fun examGradePoolParticipatesInDeckIdentity() {
        // 29-type unification: decks differing only in their
        // preserved exam-grade pool must not mint the same
        // content id (the second import would replace the first).
        fun deckJson(numeric: Int) = """
            {"title":"Mixed","subject":"Math","questions":[
              {"id":"q1","type":"flashcard","question":"2+2?","answer":"4"},
              {"id":"e1","type":"computation","question":"6*7?",
               "answer":"$numeric","numeric":{"value":$numeric}}
            ]}
        """.trimIndent()
        val a = StrictImportParser.parse(deckJson(42))
        val b = StrictImportParser.parse(deckJson(43))
        assertTrue(a.report.errors.toString(), a.isValid)
        assertTrue(b.report.errors.toString(), b.isValid)
        assertEquals(1, a.deck!!.preservedExamQuestions.size)
        val idA = deckDtoToStagedImport(a.deck!!).decks[0].deckId
        val idB = deckDtoToStagedImport(b.deck!!).decks[0].deckId
        assertTrue("$idA vs $idB", idA != idB)
        // Same file re-imports to the same id (replace, not dupe).
        assertEquals(
            idA,
            deckDtoToStagedImport(a.deck!!).decks[0].deckId,
        )
    }

    @Test fun questionPackIdIsContentDerived() {
        val pack = StrictImportParser.parse(
            """[{"type": "flashcard", "question": "Q?", "answer": "A"}]""",
        )
        assertTrue(pack.report.errors.toString(), pack.isValid)
        val packDeck = pack.deck!!
        val first = deckDtoToStagedImport(packDeck)
        val second = deckDtoToStagedImport(packDeck)
        assertEquals(first.decks[0].deckId, second.decks[0].deckId)
        assertTrue(first.decks[0].deckId.startsWith("deck-imported-deck-"))
    }

    // ------------------------------------------------------------ backup

    @Test fun backupMapsToStagedPreservingOpaqueAndStrippingPotato() {
        val parsed = BackupParser.parse(backupJson)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = parsedBackupToStagedImport(parsed.backup!!)

        assertEquals(emptyList<String>(), validateStagedImport(staged))
        assertEquals(listOf("deck-1"), staged.decks.map { it.deckId })
        assertEquals(2, staged.questions.size)
        // Unknown question/deck fields survive in payloads.
        assertTrue(staged.questions[0].payloadJson.contains("customField"))
        assertTrue(staged.decks[0].payloadJson!!.contains("futureDeckField"))
        assertTrue(staged.decks[0].payloadJson!!.contains("learningPath"))
        // Study state is not duplicated into deck payload.
        assertFalse(staged.decks[0].payloadJson!!.contains("\"srs\""))
        // SRS + flags union, pruned to real questions.
        assertEquals(2, staged.srsCards.size)
        val mc = staged.srsCards.first { it.questionId == "q-mc" }
        assertEquals(2, mc.reps)
        assertTrue(mc.mastered)
        assertEquals("Synthetic note", mc.note)
        val flash = staged.srsCards.first { it.questionId == "q-flash" }
        assertTrue(flash.bookmarked)
        assertTrue(flash.suspended)
        assertTrue(isFlagOnlySrs(flash.reps, flash.lastReviewedAtMs, flash.intervalDays))
        // Progress + history + settings (potato stripped).
        assertEquals(355L, staged.progress!!.xp)
        assertTrue(staged.progress.payloadJson!!.contains("futureProgressField"))
        assertEquals(1, staged.sessionSummaries.size)
        assertEquals("session-1", staged.sessionSummaries[0].sessionId)
        assertFalse(staged.settingsJson!!.contains("potatoMode"))
        // Structured content is modelled, not blobbed (v3 promotion):
        // courses/modules land in staged rows, promoted blobs are gone,
        // and the promotion marker records the one-way overlay.
        assertEquals(listOf("course-1"), staged.structured.courses.map { it.courseId })
        assertEquals(listOf("module-1"), staged.structured.modules.map { it.moduleId })
        val blobKeys = staged.opaqueBlobs.map { it.blobKey }.toSet()
        assertFalse("state:courses" in blobKeys)
        assertFalse("state:modules" in blobKeys)
        assertTrue(BlobPromotionRegistry.PROMOTED_MARKER_KEY in blobKeys)
        assertTrue("state:futureStateField" in blobKeys)
        assertTrue("state:onboardingComplete" in blobKeys)
        // Notebooks/journal are participant-modelled sections now:
        // staged as backupSections + promoted markers, never blobs.
        assertFalse("notes" in blobKeys)
        assertFalse("state:journal" in blobKeys)
        assertTrue(
            io.github.frxdwashere.knowly.data.library.backup
                .BackupSectionMarkers.NOTEBOOKS_PROMOTED in blobKeys,
        )
        assertEquals(1, staged.backupSections!!.notebooks.notebookCount)
        assertTrue("localContent" in blobKeys)
        assertTrue("envelope:futureEnvelopeField" in blobKeys)
        assertFalse("state:history" in blobKeys)
        assertFalse("state:decks" in blobKeys)
    }

    @Test fun backupExportReparsesLosslesslyWithTrueByteSize() {
        val parsed = BackupParser.parse(backupJson)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        val progress = progressFromJson(
            parseJsonObjectOrNull(staged.progress!!.payloadJson),
        )
        val input = BackupExportInput(
            decks = staged.decks.map { deck ->
                ExportDeckInput(
                    deckId = deck.deckId,
                    title = deck.title,
                    subject = deck.subject,
                    description = deck.description,
                    colorToken = deck.colorToken,
                    tags = deck.tags,
                    favorite = deck.favorite,
                    isStem = deck.isStem,
                    needsEquations = deck.needsEquations,
                    needsGraphs = deck.needsGraphs,
                    createdAtMs = deck.createdAtMs,
                    lastStudiedAtMs = deck.lastStudiedAtMs,
                    payloadJson = deck.payloadJson,
                    questions = staged.questions
                        .filter { it.deckId == deck.deckId }
                        .map { ExportQuestionInput(it.questionId, it.payloadJson) },
                    srs = staged.srsCards
                        .filter { it.deckId == deck.deckId }
                        .map { card ->
                            ExportSrsInput(
                                questionId = card.questionId,
                                ease = card.ease,
                                intervalDays = card.intervalDays,
                                dueAtMs = card.dueAtMs,
                                reps = card.reps,
                                lapses = card.lapses,
                                lastReviewedAtMs = card.lastReviewedAtMs,
                                streak = card.streak,
                                suspended = card.suspended,
                                bookmarked = card.bookmarked,
                                mastered = card.mastered,
                                note = card.note,
                            )
                        },
                )
            },
            progress = progress,
            progressPayloadJson = staged.progress.payloadJson,
            settingsJson = staged.settingsJson,
            opaqueBlobs = staged.opaqueBlobs.associate { it.blobKey to it.blobJson },
            historyEntryJson = staged.sessionSummaries.map { it.payloadJson!! },
            appVersion = "0.1.0-dev",
            createdAtIso = "2026-12-19T12:00:00Z",
            structured = staged.structured,
            structuredQuestions = staged.questions.filter {
                it.ownerKind != "deck"
            },
            studySystems = staged.backupSections!!.studySystems,
            productivity = staged.backupSections.productivity,
            notebooks = staged.backupSections.notebooks.notes,
        )
        val text = buildBackupExportText(input)

        assertFalse(text.contains("potatoMode"))
        val reparsed = BackupParser.parse(text)
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        val backup = reparsed.backup!!
        assertEquals(1, backup.preview.counts.decks)
        assertEquals(2, backup.preview.counts.cards)
        assertEquals(1, backup.preview.counts.courses)
        assertEquals(1, backup.preview.counts.modules)
        assertEquals(1, backup.preview.counts.sessions)
        assertEquals(1, backup.preview.counts.notebooks)
        assertEquals("Synthetic Scholar", backup.preview.owner)
        assertFalse(backup.preview.manifestMismatch)
        // Manifest byteSize is the true UTF-8 length of the final text.
        val manifest = parseJsonObjectOrNull(text)!!["manifest"] as
            kotlinx.serialization.json.JsonObject
        assertEquals(
            text.toByteArray(Charsets.UTF_8).size.toLong(),
            manifest.longOrNull("byteSize"),
        )
        // Unknown fields round-trip; flag-only card stays out of srs map
        // but its bookmark/suspend flags survive.
        assertTrue(text.contains("futureStateField"))
        assertTrue(text.contains("futureEnvelopeField"))
        assertTrue(text.contains("futureDeckField"))
        assertTrue(text.contains("customField"))
        val deckRaw = backup.decks[0].raw
        val srs = deckRaw["srs"] as kotlinx.serialization.json.JsonObject
        assertTrue("q-mc" in srs)
        assertFalse("q-flash" in srs)
        assertEquals(listOf("q-flash"), deckRaw.stringList("bookmarks"))
        assertEquals(listOf("q-flash"), deckRaw.stringList("suspended"))
        assertEquals(listOf("q-mc"), deckRaw.stringList("masteredIds"))
    }

    @Test fun emptyBackupExportReparses() {
        val text = buildBackupExportText(
            BackupExportInput(
                decks = emptyList(),
                progress = Progress(),
                progressPayloadJson = null,
                settingsJson = null,
                opaqueBlobs = emptyMap(),
                historyEntryJson = emptyList(),
                appVersion = "0.1.0-dev",
                createdAtIso = "2026-12-19T12:00:00Z",
            ),
        )
        val reparsed = BackupParser.parse(text)
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        assertEquals(0, reparsed.backup!!.preview.counts.decks)
        assertFalse(reparsed.backup!!.preview.manifestMismatch)
    }

    // ------------------------------------------------------------ deck export

    @Test fun strictDeckExportReimports() {
        val parsed = StrictImportParser.parse(strictDeckJson)
        val staged = deckDtoToStagedImport(parsed.deck!!)
        val deck = staged.decks[0]
        val json = deckToStrictJson(
            ExportDeckInput(
                deckId = deck.deckId,
                title = deck.title,
                subject = deck.subject,
                description = deck.description,
                colorToken = deck.colorToken,
                tags = deck.tags,
                favorite = deck.favorite,
                isStem = deck.isStem,
                needsEquations = deck.needsEquations,
                needsGraphs = deck.needsGraphs,
                createdAtMs = deck.createdAtMs,
                lastStudiedAtMs = deck.lastStudiedAtMs,
                payloadJson = deck.payloadJson,
                questions = staged.questions.map {
                    ExportQuestionInput(it.questionId, it.payloadJson)
                },
                srs = emptyList(),
            ),
        )
        assertNotNull(json)
        val reparsed = StrictImportParser.parse(json!!.toPrettyJsonText())
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        assertEquals(3, reparsed.deck!!.questions.size)
        assertEquals("Science 10 Essentials", reparsed.deck!!.title)
    }

    @Test fun strictDeckExportInterleavesPreservedAtAuthoredPositions() {
        fun native(id: String) = ExportQuestionInput(
            id,
            """{"id":"$id","type":"flashcard","question":"Q $id?",
                "answer":"A"}""",
        )
        fun exam(id: String?, position: Int, text: String) =
            parseJsonObjectOrNull(
                """{"container":"deck","containerId":"d1",
                    "position":$position,
                    "question":{${if (id == null) "" else "\"id\":\"$id\","}
                      "type":"computation","question":"$text",
                      "answer":"42","numeric":{"value":42}}}""",
            )!!
        val json = deckToStrictJson(
            ExportDeckInput(
                deckId = "d1", title = "Mixed", subject = "Math",
                description = null, colorToken = null, tags = emptyList(),
                favorite = false, isStem = null, needsEquations = null,
                needsGraphs = null, createdAtMs = 0L,
                lastStudiedAtMs = null, payloadJson = null,
                questions = listOf(native("n0"), native("n2"), native("n4")),
                srs = emptyList(),
            ),
            preservedExamQuestions = listOf(
                exam("e1", 1, "6*7?"),
                // Blank-id exam-grade question: minted, not dropped
                // or collapsed.
                exam(null, 3, "6*8?"),
                // Exact duplicate of e1 must not resurrect.
                exam("e1", 1, "6*7?"),
            ),
        )
        assertNotNull(json)
        val questions = (json!!["questions"]
            as kotlinx.serialization.json.JsonArray)
            .map { it as kotlinx.serialization.json.JsonObject }
        assertEquals(
            listOf("n0", "e1", "n2", "d1-exam-4", "n4"),
            questions.map { it.stringOrNull("id") },
        )
        assertTrue(
            questions.none { "__knowlyAuthoredPosition" in it },
        )
        // The exported file re-imports whole through strict import.
        val reparsed = StrictImportParser.parse(json.toPrettyJsonText())
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        assertEquals(3, reparsed.deck!!.questions.size)
        assertEquals(2, reparsed.deck!!.preservedExamQuestions.size)
    }

    @Test fun strictDeckExportWithLearningPathOverExamGradeReimports() {
        // The exported learningPath rides verbatim while the pool
        // interleaves native + preserved; its index/id references
        // into the exam-grade slot must still resolve on re-import
        // (index 2 = e1, index 3 exists past the native count).
        val json = deckToStrictJson(
            ExportDeckInput(
                deckId = "d1", title = "Mixed", subject = "Math",
                description = null, colorToken = null, tags = emptyList(),
                favorite = false, isStem = null, needsEquations = null,
                needsGraphs = null, createdAtMs = 0L,
                lastStudiedAtMs = null,
                payloadJson = """{"title":"Mixed","learningPath":{
                    "title":"Path","reinforcementQuestionIds":["e1"],
                    "stages":[{"title":"S1","purpose":"mastery",
                      "activities":[{"type":"quiz","title":"Check",
                        "questions":[2,3]}]}]}}""",
                questions = listOf(
                    ExportQuestionInput(
                        "n0",
                        """{"id":"n0","type":"flashcard",
                            "question":"First?","answer":"A"}""",
                    ),
                    ExportQuestionInput(
                        "n2",
                        """{"id":"n2","type":"flashcard",
                            "question":"Third?","answer":"A"}""",
                    ),
                ),
                srs = emptyList(),
            ),
            preservedExamQuestions = listOf(
                parseJsonObjectOrNull(
                    """{"container":"deck","containerId":"d1",
                        "position":1,
                        "question":{"id":"e1","type":"computation",
                          "question":"6*7?","answer":"42",
                          "numeric":{"value":42}}}""",
                )!!,
            ),
        )
        assertNotNull(json)
        val reparsed = StrictImportParser.parse(json!!.toPrettyJsonText())
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        assertEquals(2, reparsed.deck!!.questions.size)
        assertEquals(1, reparsed.deck!!.preservedExamQuestions.size)
        assertNotNull(reparsed.deck!!.learningPathRaw)
    }

    @Test fun backupPreservedBlobBlankIdsDoNotCollapse() {
        // Two distinct blank-id exam-grade questions in the stored
        // side channel, plus an exact duplicate of the first.
        val withPreserved = backupJson.replace(
            "\"futureStateField\": {\"nested\": [1, 2, 3]}",
            """
            "futureStateField": {"nested": [1, 2, 3]},
            "__knowlyPreservedExamQuestions": [
              {"container":"deck","containerId":"deck-1","position":1,
               "question":{"type":"computation","question":"6*7?",
                 "answer":"42","numeric":{"value":42}}},
              {"container":"deck","containerId":"deck-1","position":2,
               "question":{"id":"","type":"computation",
                 "question":"6*8?","answer":"48",
                 "numeric":{"value":48}}},
              {"container":"deck","containerId":"deck-1","position":1,
               "question":{"type":"computation","question":"6*7?",
                 "answer":"42","numeric":{"value":42}}}
            ]
            """.trimIndent(),
        )
        val parsed = BackupParser.parse(withPreserved)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        val blob = staged.opaqueBlobs
            .first { it.blobKey == "state:__knowlyPreservedExamQuestions" }
        val entries = (parseJsonOrNull(blob.blobJson)
            as kotlinx.serialization.json.JsonArray)
            .map { it as kotlinx.serialization.json.JsonObject }
        assertEquals(2, entries.size)
        assertEquals(
            listOf("deck-1-exam-2", "deck-1-exam-3"),
            entries.map {
                (it["question"]
                    as kotlinx.serialization.json.JsonObject)
                    .stringOrNull("id")
            },
        )
        // Re-staging the same backup mints the same ids (no drift,
        // no duplicates on re-import).
        val again = parsedBackupToStagedImport(
            BackupParser.parse(withPreserved).backup!!,
        )
        assertEquals(
            blob.blobJson,
            again.opaqueBlobs
                .first {
                    it.blobKey == "state:__knowlyPreservedExamQuestions"
                }.blobJson,
        )
    }

    @Test fun strictDeckExportNullWhenNoQuestions() {
        val json = deckToStrictJson(
            ExportDeckInput(
                deckId = "d1", title = "Empty", subject = "General",
                description = null, colorToken = null, tags = emptyList(),
                favorite = false, isStem = null, needsEquations = null,
                needsGraphs = null, createdAtMs = 0L, lastStudiedAtMs = null,
                payloadJson = null, questions = emptyList(), srs = emptyList(),
            ),
        )
        assertNull(json)
    }

    // ------------------------------------------------------------ demo + model

    @Test fun demoSeedMapsTolerantly() {
        val seed = """
            {"kind": "knowly-demo-decks", "version": 1, "decks": [
              {"id": "demo-1", "title": "Demo One", "subject": "Science",
               "description": "Starter.", "color": "var(--deck-1)",
               "tags": ["demo"], "favorite": false,
               "questions": [
                 {"id": "dq1", "type": "multiple-choice", "question": "Q?",
                  "answer": "A", "options": ["A", "B"]},
                 {"id": "dq1", "type": "flashcard", "question": "Dup?",
                  "answer": "X"},
                 {"id": "dq2", "type": "essay", "question": "Bad?",
                  "answer": "Y"}
               ]},
              {"title": "No id deck", "questions": []},
              "garbage"
            ]}
        """.trimIndent()
        val staged = demoSeedToStagedImport(seed)
        assertEquals(emptyList<String>(), validateStagedImport(staged))
        assertEquals("demo", staged.profileId)
        assertEquals(1, staged.decks.size)
        // Duplicate question id is suffixed, content kept (H1); the
        // unknown-type question is still dropped.
        assertEquals(2, staged.questions.size)
        assertEquals(listOf("dq1", "dq1-2"), staged.questions.map { it.questionId })
    }

    @Test fun questionPayloadReconstructsModel() {
        val parsed = StrictImportParser.parse(strictDeckJson)
        val staged = deckDtoToStagedImport(parsed.deck!!)
        val row = staged.questions[0]
        val model = questionPayloadToModel(
            payloadJson = row.payloadJson,
            questionId = row.questionId,
            typeWireName = row.type,
            promptText = row.promptText,
            answerText = row.answerText,
            difficultyWireName = row.difficulty,
            concept = row.concept,
        )
        assertEquals("q1", model.id.value)
        assertEquals(listOf("Acidic", "Neutral", "Basic"), model.options)
        assertEquals("pH below 7 is acidic.", model.tutor?.whyCorrect)
        assertEquals(2, model.tutor?.whyWrong?.size)
    }

    @Test fun backupIdMintingNeverStealsLaterAuthoredIds() {
        // Deck ids [d, d, d-2] and history ids
        // [history-2, blank, s, s, s-2]: minted/suffixed ids must
        // skip authored ids, or references to d-2 / s-2 / history-2
        // would point at the duplicate/fallback entry instead.
        val parsed = BackupParser.parse(
            """{"kind":"knowly-backup","version":2,"state":{
              "decks":[
                {"id":"d","title":"First","questions":[]},
                {"id":"d","title":"Duplicate","questions":[]},
                {"id":"d-2","title":"Authored suffix","questions":[]}
              ],
              "settings":{},
              "history":[
                {"id":"history-2"},
                {},
                {"id":"s"},
                {"id":"s"},
                {"id":"s-2"}
              ]},
              "notes":{"notebooks":[],"pages":[]},
              "localContent":{"restorePoints":[],
                "modulePrintPages":{}}}""",
        )
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        assertEquals(
            listOf("d", "d-3", "d-2"),
            staged.decks.map { it.deckId },
        )
        assertEquals(
            listOf("history-2", "history-2-2", "s", "s-3", "s-2"),
            staged.sessionSummaries.map { it.sessionId },
        )
    }

    @Test fun stripPotatoModeIsRecursive() {
        val obj = parseJsonObjectOrNull(
            """{"potatoMode": true, "nested": {"potatoMode": false, "keep": 1},
               "list": [{"potatoMode": true}]}""",
        )!!
        val stripped = stripPotatoModeFromObject(obj).toJsonText()
        assertFalse(stripped.contains("potatoMode"))
        assertTrue(stripped.contains("keep"))
    }
}
