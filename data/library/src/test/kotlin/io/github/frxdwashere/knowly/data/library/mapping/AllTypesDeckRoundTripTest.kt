package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.BackupParser
import io.github.frxdwashere.knowly.core.contracts.StrictImportParser
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.importing.validateStagedImport
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unification step-3 gate (docs/QUESTION-TYPE-UNIFICATION.md): a deck
 * carrying all 29 question types — the nine native types plus the
 * twenty exam-grade types in the preserved side channel, interleaved
 * at authored positions — round-trips through strict import, staging,
 * strict deck export, and backup export/re-import with no type, id,
 * position, or payload loss. Widening `QuestionType` must not start
 * until this stays green.
 */
class AllTypesDeckRoundTripTest {

    /** One valid question per native type, web wire shape. */
    private val nativeJson = listOf(
        """{"id":"n-flashcard","type":"flashcard","question":"Capital of France?","answer":"Paris"}""",
        """{"id":"n-multiple-choice","type":"multiple-choice","question":"2+2?","answer":"4","options":["3","4","5"],"tutor":{"whyCorrect":"2+2 is 4.","whyWrong":[{"option":"3","why":"Too small."},{"option":"5","why":"Too big."}]}}""",
        """{"id":"n-multiple-select","type":"multiple-select","question":"Which are prime?","options":["2","4","5"],"correctOptions":["2","5"],"tutor":{"whyCorrect":"2 and 5 are prime.","whyWrong":[{"option":"4","why":"4 = 2 x 2."}]}}""",
        """{"id":"n-true-false","type":"true-false","question":"The sun is a star.","answer":"true","tutor":{"whyCorrect":"It fuses hydrogen.","whyWrong":[{"option":"false","why":"It is not a planet."}]}}""",
        """{"id":"n-fill-blank","type":"fill-blank","question":"Water is ___ in chemical symbols.","answer":"H2O"}""",
        """{"id":"n-short-answer","type":"short-answer","question":"Name the powerhouse of the cell.","answer":"mitochondrion"}""",
        """{"id":"n-ordering","type":"ordering","question":"Order the water cycle.","items":["Evaporation","Condensation","Precipitation"]}""",
        """{"id":"n-matching","type":"matching","question":"Match each symbol.","pairs":[{"left":"H","right":"Hydrogen"},{"left":"O","right":"Oxygen"}]}""",
        """{"id":"n-word-bank","type":"word-bank","question":"The ___ orbits the ___.","blanks":["Earth","Sun"],"wordBank":["Earth","Sun","Moon","Star"]}""",
    )

    /** One valid question per exam-grade type, web wire shape. */
    private val examGradeJson = listOf(
        """{"id":"e-passage-set","type":"passage-set","question":"Read the passage.","stimulus":"Plants make food.","parts":[{"label":"a","question":"What do plants make?","answer":"food","points":1},{"label":"b","question":"Pick one.","answer":"sunlight","options":["sunlight","moonlight"],"points":1}],"points":2}""",
        """{"id":"e-cloze-passage","type":"cloze-passage","question":"Fill the blanks.","stimulus":"The ___ rises and the ___ sets.","blanks":["sun","moon"],"points":2}""",
        """{"id":"e-table-interpretation","type":"table-interpretation","question":"Which day was hottest?","stimulusTable":{"columns":["Day","Temp"],"rows":[["Mon","30"],["Tue","32"]]},"options":["Mon","Tue"],"answer":"Tue","points":1}""",
        """{"id":"e-chart-reading","type":"chart-reading","question":"Which bar is tallest?","stimulusChart":{"chartType":"bar","labels":["A","B"],"values":[3,7],"unit":"cm"},"options":["A","B"],"answer":"B","points":1}""",
        """{"id":"e-multi-part","type":"multi-part","question":"Work it out.","parts":[{"label":"a","question":"2+2?","answer":"4"},{"label":"b","question":"3+3?","answer":"6"}],"points":2}""",
        """{"id":"e-computation","type":"computation","question":"180 km in 2.5 h. Speed?","answer":"72","numeric":{"value":72,"tolerance":0.5,"unit":"km/h"},"points":2}""",
        """{"id":"e-error-spotting","type":"error-spotting","question":"Find the error.","options":["She","dont","like","apples"],"answer":"dont","points":1}""",
        """{"id":"e-sentence-correction","type":"sentence-correction","question":"Correct: She dont like apples.","answer":"She doesn't like apples.","points":1}""",
        """{"id":"e-assertion-reason","type":"assertion-reason","question":"Judge both.","assertion":"Ice floats.","reason":"Ice is less dense than water.","answer":"Both true, and the reason correctly explains the assertion","points":1}""",
        """{"id":"e-case-set","type":"case-set","question":"Read the case.","stimulus":"A patient has a fever.","parts":[{"label":"a","question":"Symptom?","answer":"fever"},{"label":"b","question":"Next step?","answer":"rest","options":["rest","run"]}],"points":2}""",
        """{"id":"e-source-analysis","type":"source-analysis","question":"Analyse the source.","stimulus":"We hold these truths.","parts":[{"label":"a","question":"Who?","answer":"the authors"},{"label":"b","question":"Claim?","answer":"equality"}],"points":2}""",
        """{"id":"e-diagram-labelling","type":"diagram-labelling","question":"Label the cell.","diagram":"A cell with parts A and B.","pairs":[{"left":"A","right":"nucleus"},{"left":"B","right":"membrane"}],"points":2}""",
        """{"id":"e-odd-one-out","type":"odd-one-out","question":"Which is the odd one out?","options":["apple","banana","carrot"],"answer":"carrot","explanation":"carrot is a vegetable","points":1}""",
        """{"id":"e-ranking","type":"ranking","question":"Rank smallest first.","items":["Atom","Molecule","Cell"],"points":2}""",
        """{"id":"e-two-tier","type":"two-tier","question":"Does ice float?","options":["Yes","No"],"answer":"Yes","tier2":{"question":"Why?","options":["Less dense","Heavier"],"answer":"Less dense"},"points":2}""",
        """{"id":"e-confidence-mc","type":"confidence-mc","question":"Red planet?","options":["Mars","Venus"],"answer":"Mars","points":1}""",
        """{"id":"e-grid-selection","type":"grid-selection","question":"Tick the mammals.","grid":{"rows":["Whale","Shark"],"columns":["Mammal","Fish"],"correct":["Whale × Mammal","Shark × Fish"]},"points":2}""",
        """{"id":"e-short-response","type":"short-response","question":"Define osmosis.","answer":"Water moves across a membrane.","rubric":[{"criterion":"Mentions membrane","points":1}],"points":2}""",
        """{"id":"e-essay","type":"essay","question":"Discuss photosynthesis.","answer":"Model answer.","rubric":[{"criterion":"Names light reactions","points":2},{"criterion":"Clear structure","points":1}],"points":5}""",
        """{"id":"e-practical-task","type":"practical-task","question":"Measure the leaf.","checklist":[{"step":"Set up ruler","points":1},{"step":"Record length","points":2}],"points":3}""",
    )

    /**
     * Authored pool: exam-grade and native interleaved (E E N …) so a
     * round trip that appends the preserved pool instead of
     * interleaving at authored positions fails the order assertion.
     */
    private val authoredJson: List<String> = run {
        val out = mutableListOf<String>()
        var n = 0
        examGradeJson.forEachIndexed { index, question ->
            out += question
            if (index % 2 == 1 && n < nativeJson.size) out += nativeJson[n++]
        }
        while (n < nativeJson.size) out += nativeJson[n++]
        out
    }

    private val deckJson: String =
        """{"title":"All Types","subject":"Mixed","questions":[""" +
            authoredJson.joinToString(",") + "]}"

    private fun authoredField(field: String): List<String?> =
        authoredJson.map { parseJsonObjectOrNull(it)!!.stringOrNull(field) }

    private fun preservedEntries(
        blobs: List<io.github.frxdwashere.knowly.data.library.importing.StagedOpaqueBlob>,
    ): List<JsonObject> {
        val blob = blobs.first {
            it.blobKey == "state:__knowlyPreservedExamQuestions"
        }
        return (parseJsonOrNull(blob.blobJson) as JsonArray)
            .map { it as JsonObject }
    }

    @Test fun fixtureCoversAll29TypesExactlyOnce() {
        assertEquals(29, authoredJson.size)
        assertEquals(
            ExamQuestionType.entries.map { it.wireName }.toSet(),
            authoredField("type").toSet(),
        )
        assertEquals(29, authoredField("id").toSet().size)
    }

    @Test fun strictDeckRoundTripsAll29TypesInAuthoredOrder() {
        val parsed = StrictImportParser.parse(deckJson)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val deck = parsed.deck!!
        assertEquals(9, deck.questions.size)
        assertEquals(20, deck.preservedExamQuestions.size)
        assertEquals(
            ExamQuestionType.examGradeTypes.map { it.wireName }.toSet(),
            deck.preservedExamQuestions
                .map { it.stringOrNull("type") }.toSet(),
        )

        val staged = deckDtoToStagedImport(deck, nowMs = 1000L)
        assertEquals(emptyList<String>(), validateStagedImport(staged))
        assertEquals(9, staged.questions.size)
        val entries = preservedEntries(staged.opaqueBlobs)
        assertEquals(20, entries.size)
        // Every preserved entry knows its authored pool position.
        val positions = entries.map {
            (it["position"] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.toInt()
        }
        assertTrue(positions.toString(), positions.none { it == null })
        assertEquals(20, positions.toSet().size)

        val stagedDeck = staged.decks.single()
        val exported = deckToStrictJson(
            ExportDeckInput(
                deckId = stagedDeck.deckId,
                title = stagedDeck.title,
                subject = stagedDeck.subject,
                description = stagedDeck.description,
                colorToken = stagedDeck.colorToken,
                tags = stagedDeck.tags,
                favorite = stagedDeck.favorite,
                isStem = stagedDeck.isStem,
                needsEquations = stagedDeck.needsEquations,
                needsGraphs = stagedDeck.needsGraphs,
                createdAtMs = stagedDeck.createdAtMs,
                lastStudiedAtMs = stagedDeck.lastStudiedAtMs,
                payloadJson = stagedDeck.payloadJson,
                questions = staged.questions.map {
                    ExportQuestionInput(it.questionId, it.payloadJson)
                },
                srs = emptyList(),
            ),
            preservedExamQuestions = entries,
        )
        assertNotNull(exported)
        val exportedQuestions = (exported!!["questions"] as JsonArray)
            .map { it as JsonObject }
        // Authored order, ids, and types survive exactly; the
        // internal position mirror never leaks into the file.
        assertEquals(
            authoredField("id"),
            exportedQuestions.map { it.stringOrNull("id") },
        )
        assertEquals(
            authoredField("type"),
            exportedQuestions.map { it.stringOrNull("type") },
        )
        assertTrue(
            exportedQuestions.none {
                "__knowlyAuthoredPosition" in it
            },
        )
        // Structured payloads survive, not just id/type shells:
        // every authored field is present with the same value,
        // except fields export canonicalizes (answer derivation).
        val authoredById = authoredJson.associateBy {
            parseJsonObjectOrNull(it)!!.stringOrNull("id")
        }
        for (question in exportedQuestions) {
            val authored = parseJsonObjectOrNull(
                authoredById.getValue(question.stringOrNull("id")),
            )!!
            for ((key, value) in authored) {
                if (key == "answer") continue
                assertEquals(
                    "${question.stringOrNull("id")}.$key",
                    value, question[key],
                )
            }
        }

        // The exported file re-imports whole, and re-staging it
        // mints the same deck id (replace, never a duplicate deck).
        val reparsed = StrictImportParser.parse(
            exported.toPrettyJsonText(),
        )
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        assertEquals(9, reparsed.deck!!.questions.size)
        assertEquals(20, reparsed.deck!!.preservedExamQuestions.size)
        assertEquals(
            stagedDeck.deckId,
            deckDtoToStagedImport(reparsed.deck!!).decks.single().deckId,
        )
    }

    @Test fun backupRoundTripsAll29TypesInDeck() {
        val parsed = StrictImportParser.parse(deckJson)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = deckDtoToStagedImport(parsed.deck!!, nowMs = 1000L)
        val stagedDeck = staged.decks.single()

        val text = buildBackupExportText(
            BackupExportInput(
                decks = listOf(
                    ExportDeckInput(
                        deckId = stagedDeck.deckId,
                        title = stagedDeck.title,
                        subject = stagedDeck.subject,
                        description = stagedDeck.description,
                        colorToken = stagedDeck.colorToken,
                        tags = stagedDeck.tags,
                        favorite = stagedDeck.favorite,
                        isStem = stagedDeck.isStem,
                        needsEquations = stagedDeck.needsEquations,
                        needsGraphs = stagedDeck.needsGraphs,
                        createdAtMs = stagedDeck.createdAtMs,
                        lastStudiedAtMs = stagedDeck.lastStudiedAtMs,
                        payloadJson = stagedDeck.payloadJson,
                        questions = staged.questions.map {
                            ExportQuestionInput(
                                it.questionId, it.payloadJson,
                            )
                        },
                        srs = emptyList(),
                    ),
                ),
                progress = Progress(),
                progressPayloadJson = null,
                settingsJson = null,
                opaqueBlobs = staged.opaqueBlobs
                    .associate { it.blobKey to it.blobJson },
                historyEntryJson = emptyList(),
                appVersion = "0.1.0-dev",
                createdAtIso = "2026-12-24T00:00:00Z",
                structured = staged.structured,
            ),
        )
        assertTrue(
            "position mirror leaked into backup",
            !text.contains("__knowlyAuthoredPosition"),
        )

        val reparsed = BackupParser.parse(text)
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        val restaged = parsedBackupToStagedImport(reparsed.backup!!)
        assertEquals(emptyList<String>(), validateStagedImport(restaged))
        assertEquals(
            staged.questions.map { it.questionId to it.type }.toSet(),
            restaged.questions.map { it.questionId to it.type }.toSet(),
        )

        val before = preservedEntries(staged.opaqueBlobs)
        val after = preservedEntries(restaged.opaqueBlobs)
        fun signature(entries: List<JsonObject>) = entries.map { entry ->
            val question = entry["question"] as JsonObject
            Triple(
                question.stringOrNull("id"),
                question.stringOrNull("type"),
                (entry["position"]
                    as? kotlinx.serialization.json.JsonPrimitive)
                    ?.content,
            )
        }.toSet()
        assertEquals(20, after.size)
        assertEquals(signature(before), signature(after))
        // Payloads, not just signatures: each preserved question
        // object is byte-equivalent as parsed JSON.
        val beforeById = before.associateBy {
            (it["question"] as JsonObject).stringOrNull("id")
        }
        for (entry in after) {
            val question = entry["question"] as JsonObject
            val original = beforeById.getValue(
                question.stringOrNull("id"),
            )["question"] as JsonObject
            assertEquals(
                question.stringOrNull("id"),
                original.withoutKeys(
                    setOf("__knowlyAuthoredPosition"),
                ),
                question.withoutKeys(
                    setOf("__knowlyAuthoredPosition"),
                ),
            )
        }
    }
}
