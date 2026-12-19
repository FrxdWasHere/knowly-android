package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsConfig
import io.github.frxdwashere.knowly.core.model.SrsGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Golden vectors transcribed from `fixtures/golden-vectors.json` (web pinned
 * e12f1dc; grading/SRS/XP executed against the real web code, streak
 * code-read, seeded shuffle Android-proposed). Cases are embedded here so
 * tests never read files at runtime. Flat `given` strings from the fixture
 * are transcribed into structured submissions, as the UI builds them.
 */
class GoldenVectorsTest {

    @Test fun gradingVectors() {
        // G-FLASH-01 // flashcard never auto-passed by typed answer
        assertEquals("G-FLASH-01", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.FLASHCARD, question = "Synthetic vector", answer = "Maynila", difficulty = Difficulty.EASY), AnswerSubmission.Text("Maynila")).correct)
        // G-FLASH-02
        assertEquals("G-FLASH-02", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.FLASHCARD, question = "Synthetic vector", answer = "Maynila", difficulty = Difficulty.EASY), AnswerSubmission.Text("")).correct)
        // G-MC-01 // case+trim+period stripped
        assertEquals("G-MC-01", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_CHOICE, question = "Synthetic vector", answer = "H2O", difficulty = Difficulty.EASY, options = listOf("H2O", "CO2")), AnswerSubmission.Text("  h2o. ")).correct)
        // G-MC-02 // diacritic NOT stripped
        assertEquals("G-MC-02", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_CHOICE, question = "Synthetic vector", answer = "José Rizal", difficulty = Difficulty.EASY, options = listOf("José Rizal", "Jose Rizal")), AnswerSubmission.Text("Jose Rizal")).correct)
        // G-MC-03 // hyphen kept
        assertEquals("G-MC-03", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_CHOICE, question = "Synthetic vector", answer = "well-known", difficulty = Difficulty.EASY, options = listOf("well-known", "well known")), AnswerSubmission.Text("well known")).correct)
        // G-MC-04
        assertEquals("G-MC-04", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_CHOICE, question = "Synthetic vector", answer = "CO2", difficulty = Difficulty.EASY, options = listOf("H2O", "CO2")), AnswerSubmission.Text("H2O")).correct)
        // G-MC-05 // empty given
        assertEquals("G-MC-05", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_CHOICE, question = "Synthetic vector", answer = "H2O", difficulty = Difficulty.EASY, options = listOf("H2O", "CO2")), AnswerSubmission.Text("")).correct)
        // G-MC-06 // internal ws collapsed, ! stripped
        assertEquals("G-MC-06", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_CHOICE, question = "Synthetic vector", answer = "Ang  Tubig", difficulty = Difficulty.EASY, options = listOf("Ang  Tubig")), AnswerSubmission.Text("ang tubig!")).correct)
        // G-TF-01
        assertEquals("G-TF-01", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.TRUE_FALSE, question = "Synthetic vector", answer = "true", difficulty = Difficulty.EASY, options = listOf("true", "false")), AnswerSubmission.Text("True")).correct)
        // G-TF-02
        assertEquals("G-TF-02", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.TRUE_FALSE, question = "Synthetic vector", answer = "true", difficulty = Difficulty.EASY, options = listOf("true", "false")), AnswerSubmission.Text("false")).correct)
        // G-TF-03
        assertEquals("G-TF-03", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.TRUE_FALSE, question = "Synthetic vector", answer = "false", difficulty = Difficulty.EASY, options = listOf("true", "false")), AnswerSubmission.Text(" FALSE. ")).correct)
        // G-FILL-01
        assertEquals("G-FILL-01", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.FILL_BLANK, question = "Synthetic vector", answer = "Maynila", difficulty = Difficulty.EASY), AnswerSubmission.Text("maynila")).correct)
        // G-FILL-02 // similarity 4/5=0.8 boundary
        assertEquals("G-FILL-02", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.FILL_BLANK, question = "Synthetic vector", answer = "sikat ng araw tubig halaman", difficulty = Difficulty.EASY), AnswerSubmission.Text("sikat ng araw tubig")).correct)
        // G-FILL-03 // similarity 3/4=0.75 <0.8
        assertEquals("G-FILL-03", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.FILL_BLANK, question = "Synthetic vector", answer = "sikat ng araw tubig", difficulty = Difficulty.EASY), AnswerSubmission.Text("sikat ng araw")).correct)
        // G-FILL-04 // ? stripped
        assertEquals("G-FILL-04", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.FILL_BLANK, question = "Synthetic vector", answer = "H2O", difficulty = Difficulty.EASY), AnswerSubmission.Text("h2o?")).correct)
        // G-FILL-05 // diacritics kept
        assertEquals("G-FILL-05", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.FILL_BLANK, question = "Synthetic vector", answer = "ñandú", difficulty = Difficulty.EASY), AnswerSubmission.Text("nandu")).correct)
        // G-SHORT-01 // 5/7=0.714
        assertEquals("G-SHORT-01", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.SHORT_ANSWER, question = "Synthetic vector", answer = "ginagamit ng halaman ang sikat ng araw", difficulty = Difficulty.EASY), AnswerSubmission.Text("ginagamit ng halaman ang araw")).correct)
        // G-SHORT-02 // 6/11=0.545 <0.55
        assertEquals("G-SHORT-02", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.SHORT_ANSWER, question = "Synthetic vector", answer = "a b c d e f g h i j k", difficulty = Difficulty.EASY), AnswerSubmission.Text("a b c d e f")).correct)
        // G-SHORT-03 // 6/10=0.6; also test exact 0.55 in similarity vectors
        assertEquals("G-SHORT-03", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.SHORT_ANSWER, question = "Synthetic vector", answer = "a b c d e f g h i j", difficulty = Difficulty.EASY), AnswerSubmission.Text("a b c d e f")).correct)
        // G-SHORT-04 // punctuation stripped
        assertEquals("G-SHORT-04", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.SHORT_ANSWER, question = "Synthetic vector", answer = "Ang tubig ay mahalaga.", difficulty = Difficulty.EASY), AnswerSubmission.Text("ang tubig ay mahalaga")).correct)
        // G-SHORT-05 // token split changes tokens; similarity 0
        assertEquals("G-SHORT-05", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.SHORT_ANSWER, question = "Synthetic vector", answer = "photosynthesis", difficulty = Difficulty.EASY), AnswerSubmission.Text("photo synthesis")).correct)
        // G-MS-01 // order-independent
        assertEquals("G-MS-01", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_SELECT, question = "Synthetic vector", answer = "", difficulty = Difficulty.EASY, options = listOf("Pula", "Asul", "Dilaw", "Berde"), correctOptions = listOf("Pula", "Asul", "Dilaw")), AnswerSubmission.Selection(listOf("Dilaw", "Pula", "Asul"))).correct)
        // G-MS-02 // subset: no partial correctness
        assertEquals("G-MS-02", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_SELECT, question = "Synthetic vector", answer = "", difficulty = Difficulty.EASY, options = listOf("Pula", "Asul", "Dilaw", "Berde"), correctOptions = listOf("Pula", "Asul", "Dilaw")), AnswerSubmission.Selection(listOf("Pula", "Asul"))).correct)
        // G-MS-03 // superset
        assertEquals("G-MS-03", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_SELECT, question = "Synthetic vector", answer = "", difficulty = Difficulty.EASY, options = listOf("Pula", "Asul", "Dilaw", "Berde"), correctOptions = listOf("Pula", "Asul", "Dilaw")), AnswerSubmission.Selection(listOf("Pula", "Asul", "Dilaw", "Berde"))).correct)
        // G-MS-04 // case/trim norm
        assertEquals("G-MS-04", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_SELECT, question = "Synthetic vector", answer = "", difficulty = Difficulty.EASY, options = listOf("Pula", "Asul", "Dilaw", "Berde"), correctOptions = listOf("Pula", "Asul", "Dilaw")), AnswerSubmission.Selection(listOf(" pula ", "ASUL", "Dilaw"))).correct)
        // G-MS-05 // interactive norm keeps period
        assertEquals("G-MS-05", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_SELECT, question = "Synthetic vector", answer = "", difficulty = Difficulty.EASY, options = listOf("Pula", "Asul", "Dilaw", "Berde"), correctOptions = listOf("Pula", "Asul", "Dilaw")), AnswerSubmission.Selection(listOf("Pula.", "Asul", "Dilaw"))).correct)
        // G-MS-06 // duplicate selected rejected
        assertEquals("G-MS-06", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_SELECT, question = "Synthetic vector", answer = "", difficulty = Difficulty.EASY, options = listOf("Pula", "Asul", "Dilaw", "Berde"), correctOptions = listOf("Pula", "Asul", "Dilaw")), AnswerSubmission.Selection(listOf("Pula", "Pula", "Asul"))).correct)
        // G-MS-07 // unparseable given -> []
        assertEquals("G-MS-07", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_SELECT, question = "Synthetic vector", answer = "", difficulty = Difficulty.EASY, options = listOf("Pula", "Asul", "Dilaw", "Berde"), correctOptions = listOf("Pula", "Asul", "Dilaw")), AnswerSubmission.Selection(emptyList())).correct)
        // G-MS-08 // empty
        assertEquals("G-MS-08", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MULTIPLE_SELECT, question = "Synthetic vector", answer = "", difficulty = Difficulty.EASY, options = listOf("Pula", "Asul", "Dilaw", "Berde"), correctOptions = listOf("Pula", "Asul", "Dilaw")), AnswerSubmission.Selection(emptyList())).correct)
        // G-ORD-01
        assertEquals("G-ORD-01", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.ORDERING, question = "Synthetic vector", answer = "yelo | tubig | singaw", difficulty = Difficulty.EASY, items = listOf("yelo", "tubig", "singaw")), AnswerSubmission.Sequence(listOf("yelo", "tubig", "singaw"))).correct)
        // G-ORD-02 // adjacent swap incorrect (binary)
        assertEquals("G-ORD-02", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.ORDERING, question = "Synthetic vector", answer = "yelo | tubig | singaw", difficulty = Difficulty.EASY, items = listOf("yelo", "tubig", "singaw")), AnswerSubmission.Sequence(listOf("tubig", "yelo", "singaw"))).correct)
        // G-ORD-03 // case/trim per item
        assertEquals("G-ORD-03", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.ORDERING, question = "Synthetic vector", answer = "yelo | tubig | singaw", difficulty = Difficulty.EASY, items = listOf("yelo", "tubig", "singaw")), AnswerSubmission.Sequence(listOf(" YELO", "Tubig", "singaw "))).correct)
        // G-ORD-04 // incomplete
        assertEquals("G-ORD-04", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.ORDERING, question = "Synthetic vector", answer = "yelo | tubig | singaw", difficulty = Difficulty.EASY, items = listOf("yelo", "tubig", "singaw")), AnswerSubmission.Sequence(listOf("yelo", "tubig"))).correct)
        // G-ORD-05 // reversed
        assertEquals("G-ORD-05", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.ORDERING, question = "Synthetic vector", answer = "yelo | tubig | singaw", difficulty = Difficulty.EASY, items = listOf("yelo", "tubig", "singaw")), AnswerSubmission.Sequence(listOf("singaw", "tubig", "yelo"))).correct)
        // G-MATCH-01 // pair order independent
        assertEquals("G-MATCH-01", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MATCHING, question = "Synthetic vector", answer = "H => Hydrogen | O => Oxygen", difficulty = Difficulty.EASY, pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen"))), AnswerSubmission.Pairs(listOf(MatchPair("O", "Oxygen"), MatchPair("H", "Hydrogen")))).correct)
        // G-MATCH-02 // swapped
        assertEquals("G-MATCH-02", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MATCHING, question = "Synthetic vector", answer = "H => Hydrogen | O => Oxygen", difficulty = Difficulty.EASY, pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen"))), AnswerSubmission.Pairs(listOf(MatchPair("H", "Oxygen"), MatchPair("O", "Hydrogen")))).correct)
        // G-MATCH-03 // incomplete
        assertEquals("G-MATCH-03", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MATCHING, question = "Synthetic vector", answer = "H => Hydrogen | O => Oxygen", difficulty = Difficulty.EASY, pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen"))), AnswerSubmission.Pairs(listOf(MatchPair("H", "Hydrogen")))).correct)
        // G-MATCH-04 // case norm
        assertEquals("G-MATCH-04", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MATCHING, question = "Synthetic vector", answer = "H => Hydrogen | O => Oxygen", difficulty = Difficulty.EASY, pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen"))), AnswerSubmission.Pairs(listOf(MatchPair("h", "hydrogen"), MatchPair("o", "oxygen")))).correct)
        // G-MATCH-05 // extra pair
        assertEquals("G-MATCH-05", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.MATCHING, question = "Synthetic vector", answer = "H => Hydrogen | O => Oxygen", difficulty = Difficulty.EASY, pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen"))), AnswerSubmission.Pairs(listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen"), MatchPair("Na", "Sodium")))).correct)
        // G-WB-01
        assertEquals("G-WB-01", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.WORD_BANK, question = "Ang ___ ay kabisera ng ___.", answer = "Maynila | Pilipinas", difficulty = Difficulty.EASY, blanks = listOf("Maynila", "Pilipinas"), wordBank = listOf("Maynila", "Pilipinas", "Cebu")), AnswerSubmission.Sequence(listOf("Maynila", "Pilipinas"))).correct)
        // G-WB-02 // swapped blanks
        assertEquals("G-WB-02", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.WORD_BANK, question = "Ang ___ ay kabisera ng ___.", answer = "Maynila | Pilipinas", difficulty = Difficulty.EASY, blanks = listOf("Maynila", "Pilipinas"), wordBank = listOf("Maynila", "Pilipinas", "Cebu")), AnswerSubmission.Sequence(listOf("Pilipinas", "Maynila"))).correct)
        // G-WB-03 // case norm
        assertEquals("G-WB-03", true, grade(Question(id = QuestionId("q-vector"), type = QuestionType.WORD_BANK, question = "Ang ___ ay kabisera ng ___.", answer = "Maynila | Pilipinas", difficulty = Difficulty.EASY, blanks = listOf("Maynila", "Pilipinas"), wordBank = listOf("Maynila", "Pilipinas", "Cebu")), AnswerSubmission.Sequence(listOf("maynila", "pilipinas"))).correct)
        // G-WB-04 // distractor used
        assertEquals("G-WB-04", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.WORD_BANK, question = "Ang ___ ay kabisera ng ___.", answer = "Maynila | Pilipinas", difficulty = Difficulty.EASY, blanks = listOf("Maynila", "Pilipinas"), wordBank = listOf("Maynila", "Pilipinas", "Cebu")), AnswerSubmission.Sequence(listOf("Maynila", "Cebu"))).correct)
        // G-WB-05 // incomplete
        assertEquals("G-WB-05", false, grade(Question(id = QuestionId("q-vector"), type = QuestionType.WORD_BANK, question = "Ang ___ ay kabisera ng ___.", answer = "Maynila | Pilipinas", difficulty = Difficulty.EASY, blanks = listOf("Maynila", "Pilipinas"), wordBank = listOf("Maynila", "Pilipinas", "Cebu")), AnswerSubmission.Sequence(listOf("Maynila"))).correct)
    }

    @Test fun similarityVectors() {
        assertEquals("SIM-01", 0.55, tokenSimilarity("a b c d e f g h i j k l m n o p q r s t", "a b c d e f g h i j k"), 1e-9)
        assertEquals("SIM-02", 0.0, tokenSimilarity("", "tubig"), 1e-9)
        assertEquals("SIM-03", 1.0, tokenSimilarity("tubig tubig tubig", "tubig"), 1e-9)
        assertEquals("SIM-04", 1.0, tokenSimilarity("Ang Tubig!", "ang tubig"), 1e-9)
    }

    @Test fun srsVectors() {
        // SRS-new-again
        assertEquals("SRS-new-again preview", 0.0, previewIntervalDays(null, SrsGrade.AGAIN, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-new-again", SrsCard(ease = 2.3, intervalDays = 0.0, dueMs = 1797639000000L, reps = 1, lapses = 1, lastReviewedMs = 1797638400000L, streak = 0), schedule(null, SrsGrade.AGAIN, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-new-hard
        assertEquals("SRS-new-hard preview", 1.0, previewIntervalDays(null, SrsGrade.HARD, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-new-hard", SrsCard(ease = 2.35, intervalDays = 1.0, dueMs = 1797724800000L, reps = 1, lapses = 0, lastReviewedMs = 1797638400000L, streak = 1), schedule(null, SrsGrade.HARD, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-new-good
        assertEquals("SRS-new-good preview", 1.0, previewIntervalDays(null, SrsGrade.GOOD, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-new-good", SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1797724800000L, reps = 1, lapses = 0, lastReviewedMs = 1797638400000L, streak = 1), schedule(null, SrsGrade.GOOD, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-new-easy
        assertEquals("SRS-new-easy preview", 3.0, previewIntervalDays(null, SrsGrade.EASY, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-new-easy", SrsCard(ease = 2.62, intervalDays = 3.0, dueMs = 1797897600000L, reps = 1, lapses = 0, lastReviewedMs = 1797638400000L, streak = 1), schedule(null, SrsGrade.EASY, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-young-interval1-again
        assertEquals("SRS-young-interval1-again preview", 0.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1797638400000L, reps = 1, lapses = 0, lastReviewedMs = 1797552000000L, streak = 1), SrsGrade.AGAIN, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-young-interval1-again", SrsCard(ease = 2.3, intervalDays = 0.0, dueMs = 1797639000000L, reps = 2, lapses = 1, lastReviewedMs = 1797638400000L, streak = 0), schedule(SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1797638400000L, reps = 1, lapses = 0, lastReviewedMs = 1797552000000L, streak = 1), SrsGrade.AGAIN, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-young-interval1-hard
        assertEquals("SRS-young-interval1-hard preview", 1.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1797638400000L, reps = 1, lapses = 0, lastReviewedMs = 1797552000000L, streak = 1), SrsGrade.HARD, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-young-interval1-hard", SrsCard(ease = 2.35, intervalDays = 1.0, dueMs = 1797724800000L, reps = 2, lapses = 0, lastReviewedMs = 1797638400000L, streak = 2), schedule(SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1797638400000L, reps = 1, lapses = 0, lastReviewedMs = 1797552000000L, streak = 1), SrsGrade.HARD, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-young-interval1-good
        assertEquals("SRS-young-interval1-good preview", 3.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1797638400000L, reps = 1, lapses = 0, lastReviewedMs = 1797552000000L, streak = 1), SrsGrade.GOOD, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-young-interval1-good", SrsCard(ease = 2.5, intervalDays = 3.0, dueMs = 1797897600000L, reps = 2, lapses = 0, lastReviewedMs = 1797638400000L, streak = 2), schedule(SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1797638400000L, reps = 1, lapses = 0, lastReviewedMs = 1797552000000L, streak = 1), SrsGrade.GOOD, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-young-interval1-easy
        assertEquals("SRS-young-interval1-easy preview", 5.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1797638400000L, reps = 1, lapses = 0, lastReviewedMs = 1797552000000L, streak = 1), SrsGrade.EASY, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-young-interval1-easy", SrsCard(ease = 2.62, intervalDays = 5.0, dueMs = 1798070400000L, reps = 2, lapses = 0, lastReviewedMs = 1797638400000L, streak = 2), schedule(SrsCard(ease = 2.5, intervalDays = 1.0, dueMs = 1797638400000L, reps = 1, lapses = 0, lastReviewedMs = 1797552000000L, streak = 1), SrsGrade.EASY, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-mature-interval10-again
        assertEquals("SRS-mature-interval10-again preview", 0.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.AGAIN, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-mature-interval10-again", SrsCard(ease = 2.3, intervalDays = 0.0, dueMs = 1797639000000L, reps = 6, lapses = 2, lastReviewedMs = 1797638400000L, streak = 0), schedule(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.AGAIN, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-mature-interval10-hard
        assertEquals("SRS-mature-interval10-hard preview", 12.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.HARD, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-mature-interval10-hard", SrsCard(ease = 2.35, intervalDays = 12.0, dueMs = 1798675200000L, reps = 6, lapses = 1, lastReviewedMs = 1797638400000L, streak = 4), schedule(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.HARD, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-mature-interval10-good
        assertEquals("SRS-mature-interval10-good preview", 25.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.GOOD, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-mature-interval10-good", SrsCard(ease = 2.5, intervalDays = 25.0, dueMs = 1799798400000L, reps = 6, lapses = 1, lastReviewedMs = 1797638400000L, streak = 4), schedule(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.GOOD, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-mature-interval10-easy
        assertEquals("SRS-mature-interval10-easy preview", 31.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.EASY, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-mature-interval10-easy", SrsCard(ease = 2.62, intervalDays = 31.0, dueMs = 1800316800000L, reps = 6, lapses = 1, lastReviewedMs = 1797638400000L, streak = 4), schedule(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.EASY, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-ease-floor
        assertEquals("SRS-ease-floor preview", 0.0, previewIntervalDays(SrsCard(ease = 1.35, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.AGAIN, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-ease-floor", SrsCard(ease = 1.3, intervalDays = 0.0, dueMs = 1797639000000L, reps = 6, lapses = 2, lastReviewedMs = 1797638400000L, streak = 0), schedule(SrsCard(ease = 1.35, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.AGAIN, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-ease-ceiling
        assertEquals("SRS-ease-ceiling preview", 37.0, previewIntervalDays(SrsCard(ease = 2.95, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.EASY, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-ease-ceiling", SrsCard(ease = 3.0, intervalDays = 37.0, dueMs = 1800835200000L, reps = 6, lapses = 1, lastReviewedMs = 1797638400000L, streak = 4), schedule(SrsCard(ease = 2.95, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.EASY, 1797638400000L, SrsConfig.DEFAULT))
        // SRS-config-clamp-low
        assertEquals("SRS-config-clamp-low preview", 13.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.GOOD, SrsConfig(learningStepMinutes = 0.0, easyBonus = 0.0, intervalModifier = 0.0, maxIntervalDays = 0.0, dailyNewCardCap = -5)), 1e-9)
        assertEquals("SRS-config-clamp-low", SrsCard(ease = 2.5, intervalDays = 13.0, dueMs = 1798761600000L, reps = 6, lapses = 1, lastReviewedMs = 1797638400000L, streak = 4), schedule(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.GOOD, 1797638400000L, SrsConfig(learningStepMinutes = 0.0, easyBonus = 0.0, intervalModifier = 0.0, maxIntervalDays = 0.0, dailyNewCardCap = -5)))
        // SRS-config-clamp-high
        assertEquals("SRS-config-clamp-high preview", 80.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.EASY, SrsConfig(learningStepMinutes = 999.0, easyBonus = 99.0, intervalModifier = 99.0, maxIntervalDays = 9999.0, dailyNewCardCap = 999)), 1e-9)
        assertEquals("SRS-config-clamp-high", SrsCard(ease = 2.62, intervalDays = 80.0, dueMs = 1804550400000L, reps = 6, lapses = 1, lastReviewedMs = 1797638400000L, streak = 4), schedule(SrsCard(ease = 2.5, intervalDays = 10.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.EASY, 1797638400000L, SrsConfig(learningStepMinutes = 999.0, easyBonus = 99.0, intervalModifier = 99.0, maxIntervalDays = 9999.0, dailyNewCardCap = 999)))
        // SRS-max-interval-cap
        assertEquals("SRS-max-interval-cap preview", 365.0, previewIntervalDays(SrsCard(ease = 2.5, intervalDays = 300.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.GOOD, SrsConfig.DEFAULT), 1e-9)
        assertEquals("SRS-max-interval-cap", SrsCard(ease = 2.5, intervalDays = 365.0, dueMs = 1829174400000L, reps = 6, lapses = 1, lastReviewedMs = 1797638400000L, streak = 4), schedule(SrsCard(ease = 2.5, intervalDays = 300.0, dueMs = 1797638400000L, reps = 5, lapses = 1, lastReviewedMs = 1796774400000L, streak = 3), SrsGrade.GOOD, 1797638400000L, SrsConfig.DEFAULT))
    }

    @Test fun gradeFromOutcomeVectors() {
        assertNull("GFO-01", gradeFromOutcome(AnswerOutcome.SKIP, timeMs = 100L, type = QuestionType.FLASHCARD, hintUsed = false))
        assertEquals("GFO-02", SrsGrade.AGAIN, gradeFromOutcome(AnswerOutcome.INCORRECT, timeMs = 100L, type = QuestionType.FLASHCARD, hintUsed = false))
        assertEquals("GFO-03", SrsGrade.EASY, gradeFromOutcome(AnswerOutcome.CORRECT, timeMs = 5999L, type = QuestionType.FLASHCARD, hintUsed = false))
        assertEquals("GFO-04", SrsGrade.GOOD, gradeFromOutcome(AnswerOutcome.CORRECT, timeMs = 6000L, type = QuestionType.FLASHCARD, hintUsed = false))
        assertEquals("GFO-05", SrsGrade.GOOD, gradeFromOutcome(AnswerOutcome.CORRECT, timeMs = 100L, type = QuestionType.MULTIPLE_CHOICE, hintUsed = false))
        assertEquals("GFO-06", SrsGrade.GOOD, gradeFromOutcome(AnswerOutcome.CORRECT, timeMs = 100L, type = QuestionType.SHORT_ANSWER, hintUsed = true))
        assertEquals("GFO-07", SrsGrade.EASY, gradeFromOutcome(AnswerOutcome.CORRECT, timeMs = 100L, type = QuestionType.SHORT_ANSWER, hintUsed = false))
        assertEquals("GFO-08", SrsGrade.GOOD, gradeFromOutcome(AnswerOutcome.CORRECT, timeMs = null, type = null, hintUsed = false))
    }

    @Test fun xpForAnswerVectors() {
        assertEquals("XP-easy-combo0", 10, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 0))
        assertEquals("XP-easy-combo2", 10, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 2))
        assertEquals("XP-easy-combo3", 15, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 3))
        assertEquals("XP-easy-combo4", 15, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 4))
        assertEquals("XP-easy-combo5", 20, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 5))
        assertEquals("XP-easy-combo9", 20, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 9))
        assertEquals("XP-easy-combo10", 25, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 10))
        assertEquals("XP-easy-combo14", 25, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 14))
        assertEquals("XP-easy-combo15", 30, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 15))
        assertEquals("XP-easy-combo30", 30, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.EASY, combo = 30))
        assertEquals("XP-medium-combo0", 12, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 0))
        assertEquals("XP-medium-combo2", 12, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 2))
        assertEquals("XP-medium-combo3", 18, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 3))
        assertEquals("XP-medium-combo4", 18, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 4))
        assertEquals("XP-medium-combo5", 24, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 5))
        assertEquals("XP-medium-combo9", 24, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 9))
        assertEquals("XP-medium-combo10", 30, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 10))
        assertEquals("XP-medium-combo14", 30, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 14))
        assertEquals("XP-medium-combo15", 36, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 15))
        assertEquals("XP-medium-combo30", 36, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.MEDIUM, combo = 30))
        assertEquals("XP-hard-combo0", 14, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 0))
        assertEquals("XP-hard-combo2", 14, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 2))
        assertEquals("XP-hard-combo3", 21, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 3))
        assertEquals("XP-hard-combo4", 21, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 4))
        assertEquals("XP-hard-combo5", 28, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 5))
        assertEquals("XP-hard-combo9", 28, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 9))
        assertEquals("XP-hard-combo10", 35, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 10))
        assertEquals("XP-hard-combo14", 35, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 14))
        assertEquals("XP-hard-combo15", 42, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 15))
        assertEquals("XP-hard-combo30", 42, xpForAnswer(correct = true, skipped = false, difficulty = Difficulty.HARD, combo = 30))
        assertEquals("XP-wrong", 0, xpForAnswer(correct = false, skipped = false, difficulty = Difficulty.HARD, combo = 15))
        assertEquals("XP-skipped", 0, xpForAnswer(correct = true, skipped = true, difficulty = Difficulty.HARD, combo = 15))
    }

    @Test fun xpForReviewGradeVectors() {
        assertEquals("XP-review-again-easy", 0, xpForReviewGrade(SrsGrade.AGAIN, Difficulty.EASY))
        assertEquals("XP-review-again-hard", 0, xpForReviewGrade(SrsGrade.AGAIN, Difficulty.HARD))
        assertEquals("XP-review-hard-easy", 5, xpForReviewGrade(SrsGrade.HARD, Difficulty.EASY))
        assertEquals("XP-review-hard-hard", 7, xpForReviewGrade(SrsGrade.HARD, Difficulty.HARD))
        assertEquals("XP-review-good-easy", 10, xpForReviewGrade(SrsGrade.GOOD, Difficulty.EASY))
        assertEquals("XP-review-good-hard", 14, xpForReviewGrade(SrsGrade.GOOD, Difficulty.HARD))
        assertEquals("XP-review-easy-easy", 12, xpForReviewGrade(SrsGrade.EASY, Difficulty.EASY))
        assertEquals("XP-review-easy-hard", 16, xpForReviewGrade(SrsGrade.EASY, Difficulty.HARD))
    }

    @Test fun levelVectors() {
        run { val info = levelFromXp(0L); assertEquals("LEVEL-0 level", 1, info.level); assertEquals("LEVEL-0 into", 0L, info.intoLevel); assertEquals("LEVEL-0 needed", 100L, info.needed); assertEquals("LEVEL-0 pct", 0.0, info.pct, 1e-9) }
        run { val info = levelFromXp(99L); assertEquals("LEVEL-99 level", 1, info.level); assertEquals("LEVEL-99 into", 99L, info.intoLevel); assertEquals("LEVEL-99 needed", 100L, info.needed); assertEquals("LEVEL-99 pct", 99.0, info.pct, 1e-9) }
        run { val info = levelFromXp(100L); assertEquals("LEVEL-100 level", 2, info.level); assertEquals("LEVEL-100 into", 0L, info.intoLevel); assertEquals("LEVEL-100 needed", 255L, info.needed); assertEquals("LEVEL-100 pct", 0.0, info.pct, 1e-9) }
        run { val info = levelFromXp(101L); assertEquals("LEVEL-101 level", 2, info.level); assertEquals("LEVEL-101 into", 1L, info.intoLevel); assertEquals("LEVEL-101 needed", 255L, info.needed); assertEquals("LEVEL-101 pct", 0.39215686274509803, info.pct, 1e-9) }
        run { val info = levelFromXp(354L); assertEquals("LEVEL-354 level", 2, info.level); assertEquals("LEVEL-354 into", 254L, info.intoLevel); assertEquals("LEVEL-354 needed", 255L, info.needed); assertEquals("LEVEL-354 pct", 99.6078431372549, info.pct, 1e-9) }
        run { val info = levelFromXp(355L); assertEquals("LEVEL-355 level", 3, info.level); assertEquals("LEVEL-355 into", 0L, info.intoLevel); assertEquals("LEVEL-355 needed", 441L, info.needed); assertEquals("LEVEL-355 pct", 0.0, info.pct, 1e-9) }
        run { val info = levelFromXp(356L); assertEquals("LEVEL-356 level", 3, info.level); assertEquals("LEVEL-356 into", 1L, info.intoLevel); assertEquals("LEVEL-356 needed", 441L, info.needed); assertEquals("LEVEL-356 pct", 0.22675736961451248, info.pct, 1e-9) }
        run { val info = levelFromXp(1000L); assertEquals("LEVEL-1000 level", 4, info.level); assertEquals("LEVEL-1000 into", 204L, info.intoLevel); assertEquals("LEVEL-1000 needed", 650L, info.needed); assertEquals("LEVEL-1000 pct", 31.384615384615383, info.pct, 1e-9) }
    }

    @Test fun streakVectors() {
        assertEquals("STREAK-same-day", 3, nextStreak("2026-12-19", "2026-12-19", "2026-12-18", 3))
        assertEquals("STREAK-yesterday", 4, nextStreak("2026-12-18", "2026-12-19", "2026-12-18", 3))
        assertEquals("STREAK-gap", 1, nextStreak("2026-12-17", "2026-12-19", "2026-12-18", 3))
        assertEquals("STREAK-first-ever", 1, nextStreak(null, "2026-12-19", "2026-12-18", 0))
        assertEquals("STREAK-future-last-day", 1, nextStreak("2026-12-20", "2026-12-19", "2026-12-18", 3))
    }

    @Test fun seededShuffleVectors() {
        assertEquals("SHUFFLE-seed0-n2", listOf("item-1", "item-0"), listOf("item-0", "item-1").seededShuffled(0))
        assertEquals("SHUFFLE-seed0-n4", listOf("item-3", "item-2", "item-0", "item-1"), listOf("item-0", "item-1", "item-2", "item-3").seededShuffled(0))
        assertEquals("SHUFFLE-seed0-n9", listOf("item-5", "item-3", "item-6", "item-4", "item-8", "item-7", "item-1", "item-0", "item-2"), listOf("item-0", "item-1", "item-2", "item-3", "item-4", "item-5", "item-6", "item-7", "item-8").seededShuffled(0))
        assertEquals("SHUFFLE-seed1-n2", listOf("item-0", "item-1"), listOf("item-0", "item-1").seededShuffled(1))
        assertEquals("SHUFFLE-seed1-n4", listOf("item-3", "item-1", "item-0", "item-2"), listOf("item-0", "item-1", "item-2", "item-3").seededShuffled(1))
        assertEquals("SHUFFLE-seed1-n9", listOf("item-7", "item-2", "item-6", "item-1", "item-4", "item-8", "item-3", "item-0", "item-5"), listOf("item-0", "item-1", "item-2", "item-3", "item-4", "item-5", "item-6", "item-7", "item-8").seededShuffled(1))
        assertEquals("SHUFFLE-seed42-n2", listOf("item-0", "item-1"), listOf("item-0", "item-1").seededShuffled(42))
        assertEquals("SHUFFLE-seed42-n4", listOf("item-0", "item-3", "item-1", "item-2"), listOf("item-0", "item-1", "item-2", "item-3").seededShuffled(42))
        assertEquals("SHUFFLE-seed42-n9", listOf("item-7", "item-1", "item-6", "item-2", "item-0", "item-4", "item-8", "item-3", "item-5"), listOf("item-0", "item-1", "item-2", "item-3", "item-4", "item-5", "item-6", "item-7", "item-8").seededShuffled(42))
        assertEquals("SHUFFLE-seed20261219-n2", listOf("item-0", "item-1"), listOf("item-0", "item-1").seededShuffled(20261219))
        assertEquals("SHUFFLE-seed20261219-n4", listOf("item-1", "item-3", "item-0", "item-2"), listOf("item-0", "item-1", "item-2", "item-3").seededShuffled(20261219))
        assertEquals("SHUFFLE-seed20261219-n9", listOf("item-3", "item-7", "item-0", "item-8", "item-5", "item-4", "item-2", "item-1", "item-6"), listOf("item-0", "item-1", "item-2", "item-3", "item-4", "item-5", "item-6", "item-7", "item-8").seededShuffled(20261219))
    }
}
